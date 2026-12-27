// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.LinearLayout
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.core
import io.github.cs1o.senpu.ui.Popup
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.Swirl
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.mainPill
import io.github.cs1o.senpu.ui.pill
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.toast
import io.github.cs1o.senpu.ui.weight
import java.util.concurrent.Executors

/** Eigenes Bild als Hintergrund wählen, zuschneiden und setzen. */
class WallpaperActivity : Screen() {
    private lateinit var crop: CropView
    private val worker = Executors.newSingleThreadExecutor()
    private var busy = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        header(getString(R.string.wallpaper))
        val screen = windowManager.maximumWindowMetrics.bounds
        crop = CropView(this, screen.width(), screen.height())
        body.addView(crop, LinearLayout.LayoutParams(MATCH, 0, 1f))
        lateinit var wide: android.widget.TextView
        lateinit var fixed: android.widget.TextView
        fun mode(on: Boolean) {
            crop.wide = on
            for ((v, active) in listOf(wide to on, fixed to !on)) {
                v.background = io.github.cs1o.senpu.ui.rounded(if (active) p.accentSoft else p.card, dp(22f).toFloat())
                v.setTextColor(if (active) p.onAccentSoft else p.text)
            }
        }
        fixed = pill(getString(R.string.crop_fixed), p.card, p.text) { mode(false) }
        wide = pill(getString(R.string.crop_wide), p.card, p.text) { mode(true) }
        body.addView(row {
            setPadding(dp(16), dp(12), dp(16), dp(4))
            addView(fixed, weight().apply { marginEnd = dp(4) })
            addView(wide, weight().apply { marginStart = dp(4) })
        })
        body.addView(row {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(4), dp(16), dp(12))
            addView(pill(getString(R.string.other_picture), p.raised, p.text) { pick() }, weight().apply { marginEnd = dp(4) })
            addView(mainPill(getString(R.string.apply), p) { choose() }, weight().apply { marginStart = dp(4) })
        })
        mode(core.prefs.wallpaperWide)
        if (intent.getBooleanExtra(OWN, false)) crop.picture = Swirl.wallpaper((screen.width() * CropView.WIDE).toInt(), screen.height())
        else if (state == null) pick()
    }

    @Suppress("DEPRECATION")
    private fun pick() = try {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 1)
    } catch (_: ActivityNotFoundException) {
        toast(R.string.app_missing)
    }

    @Deprecated("Ohne Zusatzbibliothek gibt es dafür keinen Ersatz")
    override fun onActivityResult(request: Int, code: Int, data: Intent?) {
        val uri = data?.data
        if (code != RESULT_OK || uri == null) {
            if (crop.picture == null) finish()
            return
        }
        load(uri)
    }

    private fun load(uri: Uri) = worker.execute {
        val b = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                // Größer als 4096 bringt auf dem Handy nichts und kostet nur Speicher
                val big = maxOf(info.size.width, info.size.height)
                if (big > 4096) d.setTargetSize(info.size.width * 4096 / big, info.size.height * 4096 / big)
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
        runOnUiThread { if (b == null) toast(R.string.picture_failed) else crop.picture = b }
    }

    private fun choose() {
        if (crop.picture == null || busy) return
        Popup(this).setItems(resources.getStringArray(R.array.wallpaper_targets)) { _, i ->
            set(listOf(WallpaperManager.FLAG_SYSTEM, WallpaperManager.FLAG_LOCK, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)[i])
        }.show()
    }

    private fun set(which: Int) {
        busy = true
        val wide = crop.wide
        val cut = crop.cut() ?: return
        worker.execute {
            val ok = try {
                val wm = WallpaperManager.getInstance(this)
                if (which and WallpaperManager.FLAG_SYSTEM != 0) wm.suggestDesiredDimensions(cut.width, cut.height)
                wm.setBitmap(cut, null, true, which) != 0
            } catch (_: Exception) {
                false
            }
            runOnUiThread {
                busy = false
                if (!ok) toast(R.string.picture_failed) else {
                    if (which and WallpaperManager.FLAG_SYSTEM != 0) {
                        core.prefs.wallpaperWide = wide
                        core.settingsChanged = true
                    }
                    toast(R.string.wallpaper_done)
                    finish()
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        /** Gleich mit dem eigenen Hintergrund beginnen statt mit der Bildauswahl. */
        const val OWN = "own"
    }
}

/** Bild mit Zuschneiderahmen. Schieben und mit zwei Fingern zoomen. */
@SuppressLint("ViewConstructor")
private class CropView(context: Context, private val screenW: Int, private val screenH: Int) : View(context) {
    var picture: Bitmap? = null
        set(v) { field = v; fit() }
    /** Breiter als der Bildschirm, damit das Bild beim Wischen mitläuft. */
    var wide = false
        set(v) { field = v; frame(); fit() }
    private val frame = RectF()
    private var scale = 1f
    private var ox = 0f
    private var oy = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = dp(2f).toFloat() }
    private var lastX = 0f
    private var lastY = 0f
    private var pointers = 0

    private val ratio get() = screenW.toFloat() * (if (wide) WIDE else 1f) / screenH

    private val zoom = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val old = scale
            scale = (scale * d.scaleFactor).coerceIn(minScale(), minScale() * 6)
            ox = d.focusX - (d.focusX - ox) * scale / old
            oy = d.focusY - (d.focusY - oy) * scale / old
            clamp()
            return true
        }
    })

    private fun minScale(): Float = picture?.let { maxOf(frame.width() / it.width, frame.height() / it.height) } ?: 1f

    private fun frame() {
        if (width == 0) return
        val m = dp(20).toFloat()
        val w = minOf(width - 2 * m, (height - 2 * m) * ratio)
        val h = w / ratio
        frame.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    private fun fit() {
        val b = picture ?: return invalidate()
        if (width == 0) return
        scale = minScale()
        ox = frame.centerX() - b.width * scale / 2
        oy = frame.centerY() - b.height * scale / 2
        clamp()
    }

    private fun clamp() {
        val b = picture ?: return
        ox = ox.coerceIn(minOf(frame.left, frame.right - b.width * scale), frame.left)
        oy = oy.coerceIn(minOf(frame.top, frame.bottom - b.height * scale), frame.top)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        frame()
        fit()
    }

    override fun onDraw(c: Canvas) {
        val b = picture ?: return
        c.drawBitmap(b, Matrix().apply { setScale(scale, scale); postTranslate(ox, oy) }, paint)
        c.drawRect(0f, 0f, width.toFloat(), frame.top, shade)
        c.drawRect(0f, frame.bottom, width.toFloat(), height.toFloat(), shade)
        c.drawRect(0f, frame.top, frame.left, frame.bottom, shade)
        c.drawRect(frame.right, frame.top, width.toFloat(), frame.bottom, shade)
        c.drawRect(frame, line)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        zoom.onTouchEvent(ev)
        val n = ev.pointerCount - if (ev.actionMasked == MotionEvent.ACTION_POINTER_UP) 1 else 0
        var x = 0f
        var y = 0f
        for (i in 0 until ev.pointerCount) if (ev.actionMasked != MotionEvent.ACTION_POINTER_UP || i != ev.actionIndex) { x += ev.getX(i); y += ev.getY(i) }
        x /= n
        y /= n
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && n == pointers) {
            ox += x - lastX
            oy += y - lastY
            clamp()
        }
        lastX = x
        lastY = y
        pointers = n
        return true
    }

    fun cut(): Bitmap? {
        val b = picture ?: return null
        val left = ((frame.left - ox) / scale).toInt().coerceAtLeast(0)
        val top = ((frame.top - oy) / scale).toInt().coerceAtLeast(0)
        val w = (frame.width() / scale).toInt().coerceIn(1, b.width - left)
        val h = (frame.height() / scale).toInt().coerceIn(1, b.height - top)
        val outH = minOf(h, screenH)
        val outW = (outH * ratio).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, android.graphics.Rect(left, top, left + w, top + h), RectF(0f, 0f, outW.toFloat(), outH.toFloat()), paint)
        return out
    }

    companion object {
        const val WIDE = 1.6f
    }
}
