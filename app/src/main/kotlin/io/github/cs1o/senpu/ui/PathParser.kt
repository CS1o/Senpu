// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.atan2
import kotlin.math.sqrt

/** Liest Umrisse in der Schreibweise von SVG, soweit Icon-Packs sie benutzen. Der von Android ist nicht öffentlich. */
object PathParser {
    private val TOKEN = Regex("[A-Za-z]|[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")

    /** Der Umriss oder null bei unbekannten oder kaputten Angaben. */
    fun parse(text: String): Path? = try {
        read(text)
    } catch (_: RuntimeException) {
        null
    }

    private fun read(text: String): Path? {
        val t = TOKEN.findAll(text).map { it.value }.toList()
        val out = Path()
        var i = 0
        var x = 0f
        var y = 0f
        var startX = 0f
        var startY = 0f
        var command = ' '
        fun next() = t[i++].toFloat()
        while (i < t.size) {
            if (t[i][0].isLetter()) command = t[i++][0]
            val rel = command.isLowerCase()
            fun px() = next() + if (rel) x else 0f
            fun py() = next() + if (rel) y else 0f
            when (command.uppercaseChar()) {
                'M' -> {
                    val nx = px(); val ny = py()
                    x = nx; y = ny
                    startX = x; startY = y
                    out.moveTo(x, y)
                    // Weitere Zahlenpaare nach M sind Linien
                    command = if (rel) 'l' else 'L'
                }
                'L' -> { val nx = px(); val ny = py(); x = nx; y = ny; out.lineTo(x, y) }
                'H' -> { x = px(); out.lineTo(x, y) }
                'V' -> { y = py(); out.lineTo(x, y) }
                'C' -> {
                    val x1 = px(); val y1 = py(); val x2 = px(); val y2 = py(); val nx = px(); val ny = py()
                    out.cubicTo(x1, y1, x2, y2, nx, ny)
                    x = nx; y = ny
                }
                'Q' -> {
                    val x1 = px(); val y1 = py(); val nx = px(); val ny = py()
                    out.quadTo(x1, y1, nx, ny)
                    x = nx; y = ny
                }
                'A' -> {
                    val rx = next(); val ry = next(); next()
                    val large = next() != 0f; val sweep = next() != 0f
                    val nx = px(); val ny = py()
                    arc(out, x, y, nx, ny, rx, ry, large, sweep)
                    x = nx; y = ny
                }
                'Z' -> { out.close(); x = startX; y = startY; command = ' ' }
                else -> return null
            }
        }
        return out.takeIf { !it.isEmpty }
    }

    /** Ellipsenbogen über Endpunkte, umgerechnet auf Mittelpunkt und Winkel. Ohne gedrehte Ellipsen. */
    private fun arc(out: Path, x0: Float, y0: Float, x1: Float, y1: Float, rx0: Float, ry0: Float, large: Boolean, sweep: Boolean) {
        if (rx0 == 0f || ry0 == 0f) return out.lineTo(x1, y1)
        // Auf den Einheitskreis gestaucht ist es ein Kreisbogen
        var rx = rx0.toDouble()
        var ry = ry0.toDouble()
        val half = sqrt(((x0 - x1) / 2 / rx).let { it * it } + ((y0 - y1) / 2 / ry).let { it * it })
        if (half > 1) { rx *= half; ry *= half }
        val ax = x0 / rx; val ay = y0 / ry; val bx = x1 / rx; val by = y1 / ry
        val dx = bx - ax; val dy = by - ay
        val d = sqrt(dx * dx + dy * dy)
        if (d == 0.0) return
        val h = sqrt((1 - d * d / 4).coerceAtLeast(0.0)) * if (large == sweep) -1 else 1
        val cx = (ax + bx) / 2 - h * dy / d
        val cy = (ay + by) / 2 + h * dx / d
        val from = Math.toDegrees(atan2(ay - cy, ax - cx))
        var turn = Math.toDegrees(atan2(by - cy, bx - cx)) - from
        if (sweep && turn < 0) turn += 360 else if (!sweep && turn > 0) turn -= 360
        if (turn == 0.0) turn = if (sweep) 360 - 1e-3 else -(360 - 1e-3)
        out.arcTo(RectF(((cx - 1) * rx).toFloat(), ((cy - 1) * ry).toFloat(), ((cx + 1) * rx).toFloat(), ((cy + 1) * ry).toFloat()), from.toFloat(), turn.toFloat())
    }
}
