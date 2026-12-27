// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Der Wirbel aus dem Logo. Dieselbe Klinge steckt im App-Symbol, im Fächer, in den Seitenpunkten und im Hintergrundbild. */
object Swirl {
    const val BLADES = 7

    /** Klinge des Logos: beginnt an der Nabe und läuft als Spitze hinterher. Winkel in Grad, 90 zeigt nach oben. */
    fun blade(out: Path, cx: Float, cy: Float, hub: Float, r: Float, a: Float) {
        out.rewind()
        curve(out, cx, cy, hub, r, a, 6f, 16f, -18f, -62f, -50f, -44f, -38f)
    }

    /** Schlanker und länger, zwölf davon ergeben die Scheibe des Fächers. */
    fun fanBlade(out: Path, cx: Float, cy: Float, hub: Float, r: Float, a: Float) {
        out.rewind()
        curve(out, cx, cy, hub, r, a, 3f, 9f, -10f, -44f, -35f, -28f, -22f)
    }

    private fun curve(o: Path, cx: Float, cy: Float, h: Float, r: Float, a: Float, a0: Float, a1: Float, a2: Float, tip: Float, b1: Float, b2: Float, b3: Float) {
        fun x(d: Float, q: Float) = cx + d * cos((a + q) * PI / 180).toFloat()
        fun y(d: Float, q: Float) = cy - d * sin((a + q) * PI / 180).toFloat()
        o.moveTo(x(h, a0), y(h, a0))
        o.cubicTo(x(r * 0.62f, a1), y(r * 0.62f, a1), x(r * 0.98f, a2), y(r * 0.98f, a2), x(r, tip), y(r, tip))
        o.cubicTo(x(r * 0.80f, b1), y(r * 0.80f, b1), x(r * 0.48f, b2), y(r * 0.48f, b2), x(h, b3), y(h, b3))
        o.close()
    }

    /** Farbe an der Stelle [t] (0 bis 1) eines Verlaufs. */
    fun shade(colors: IntArray, t: Float): Int {
        val x = t.coerceIn(0f, 1f) * (colors.size - 1)
        val i = x.toInt().coerceAtMost(colors.size - 2)
        return mix(colors[i], colors[i + 1], x - i)
    }

    /**
     * Zeichnet den ganzen Wirbel mit Radius [r]. [spin] dreht ihn, [grow] lässt die Klingen nacheinander wachsen.
     */
    fun draw(c: Canvas, paint: Paint, path: Path, cx: Float, cy: Float, r: Float, spin: Float = 0f, grow: Float = 1f, color: (Float) -> Int) {
        for (i in 0 until BLADES) {
            val t = i / (BLADES - 1f)
            val g = (grow * (1f + 0.6f) - 0.6f * t).coerceIn(0f, 1f)
            if (g <= 0f) continue
            val full = r * (0.54f + 0.46f * t)
            blade(path, cx, cy, r * 0.197f * g, full * g, 250f - i * 360f / BLADES - spin + (1 - g) * 90f)
            paint.color = color(t)
            c.drawPath(path, paint)
        }
    }

    /** Hintergrundbild passend zum Logo: Nacht, ein großer Wirbel unten rechts, oben bleibt es ruhig für die Uhr. */
    fun wallpaper(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val s = maxOf(w * 0.9f, h * 0.55f)
        val cx = w * 0.62f
        val cy = h * 0.66f
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF0B0A1F.toInt(), 0xFF14103A.toInt(), 0xFF0B0A1F.toInt()), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = RadialGradient(cx, cy, s, intArrayOf(0x663F2FB8, 0x223F2FB8, 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        val path = Path()
        // Zwei große matte Lagen, darüber der Wirbel selbst
        draw(c, p, path, cx, cy, s * 1.25f, 24f) { t -> shade(Palette.NIGHT_RAMP, t).alpha(0.07f) }
        draw(c, p, path, cx, cy, s * 0.86f, 12f) { t -> shade(Palette.NIGHT_RAMP, t).alpha(0.13f) }
        draw(c, p, path, cx, cy, s * 0.5f) { t -> shade(Palette.NIGHT_RAMP, t * 0.82f).alpha(0.62f) }
        return b
    }
}

/** Das Logo als Zeichnung für beliebige Größen. */
class SwirlDrawable(private val colors: IntArray) : Drawable() {
    var spin = 0f
        set(v) { field = v; invalidateSelf() }
    var grow = 1f
        set(v) { field = v; invalidateSelf() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun draw(c: Canvas) {
        val r = minOf(bounds.width(), bounds.height()) / 2f
        Swirl.draw(c, paint, path, bounds.exactCenterX(), bounds.exactCenterY(), r, spin, grow) { Swirl.shade(colors, it) }
    }

    override fun setAlpha(a: Int) = Unit
    override fun setColorFilter(f: ColorFilter?) = Unit
    @Deprecated("Wird von Android nicht mehr ausgewertet", ReplaceWith("PixelFormat.TRANSLUCENT"))
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
