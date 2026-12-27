// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.Settings
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.ui.toast

/** Schalter, die Android einem Launcher noch erlaubt. */
class Tools(private val context: Context, private val onChange: () -> Unit) {
    private val camera = context.getSystemService(CameraManager::class.java)
    private val torchId: String? = try {
        camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    } catch (_: Exception) {
        null
    }
    var torch = false
        private set
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, on: Boolean) {
            if (id == torchId && torch != on) {
                torch = on
                onChange()
            }
        }
    }

    fun start() = camera.registerTorchCallback(torchCallback, null)
    fun stop() = camera.unregisterTorchCallback(torchCallback)

    fun toggleTorch() {
        val id = torchId ?: return context.toast(R.string.no_torch)
        try {
            camera.setTorchMode(id, !torch)
        } catch (_: Exception) {
            context.toast(R.string.torch_busy)
        }
    }

    private fun get(name: String, default: Int) = Settings.System.getInt(context.contentResolver, name, default)

    /** Beim ersten Mal führt Android zur Freigabe „Systemeinstellungen ändern“. */
    private fun put(name: String, value: Int): Boolean {
        if (!canWrite()) return false
        Settings.System.putInt(context.contentResolver, name, value)
        onChange()
        return true
    }

    fun canWrite(): Boolean {
        if (Settings.System.canWrite(context)) return true
        context.toast(R.string.allow_write)
        try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: android.content.ActivityNotFoundException) {
        }
        return false
    }

    val rotation get() = get(Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    fun toggleRotation() = put(Settings.System.ACCELEROMETER_ROTATION, if (rotation) 0 else 1)

    val autoBrightness get() = get(Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    fun toggleAutoBrightness() = put(
        Settings.System.SCREEN_BRIGHTNESS_MODE,
        if (autoBrightness) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    )

    /** 0 bis 1. Quadratisch, weil das Auge dunkle Stufen feiner unterscheidet. */
    var brightness: Float
        get() = kotlin.math.sqrt((get(Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0f, 1f))
        set(v) {
            if (!Settings.System.canWrite(context)) return
            if (autoBrightness) Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * v * 254).toInt() + 1)
        }
}
