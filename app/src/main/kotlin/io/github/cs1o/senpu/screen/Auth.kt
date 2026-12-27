// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.ui.toast

/** Fingerabdruck, Gesicht oder Geräte-PIN. Der Launcher selbst sieht und speichert davon nichts. */
object Auth {
    private const val KINDS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    fun available(a: Activity) = a.getSystemService(BiometricManager::class.java).canAuthenticate(KINDS) == BiometricManager.BIOMETRIC_SUCCESS

    fun ask(a: Activity, ok: () -> Unit) {
        if (!available(a)) {
            a.toast(R.string.auth_missing)
            return
        }
        BiometricPrompt.Builder(a).setTitle(a.getString(R.string.hidden_apps)).setSubtitle(a.getString(R.string.auth_text))
            .setAllowedAuthenticators(KINDS).setConfirmationRequired(false).build()
            .authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = ok()
            })
    }
}
