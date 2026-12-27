// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Formen für App-Symbole. Die Reihenfolge entspricht der Liste icon_shapes in den Texten. */
object IconShape {
    const val SYSTEM = 0
    const val ROUND = 1
    const val CUSHION = 2
    const val SOFT = 3
    const val SQUARE = 4
    const val DROP = 5
    const val LEAF = 6
    const val COUNT = 7

    /** Umriss in [box] oder null, wenn die Form des Systems gelten soll. */
    fun path(shape: Int, box: RectF): Path? {
        val s = box.width()
        val p = Path()
        fun corners(tl: Float, tr: Float, br: Float, bl: Float) =
            p.addRoundRect(box, floatArrayOf(tl, tl, tr, tr, br, br, bl, bl).map { it * s }.toFloatArray(), Path.Direction.CW)
        when (shape) {
            ROUND -> p.addOval(box, Path.Direction.CW)
            CUSHION -> {
                // Superellipse: zwischen Kreis und Quadrat, ohne Knick am Übergang der Rundung
                val n = 120
                for (i in 0 until n) {
                    val a = 2 * PI * i / n
                    val x = box.centerX() + s / 2 * sign(cos(a)) * abs(cos(a)).pow(0.62)
                    val y = box.centerY() + s / 2 * sign(sin(a)) * abs(sin(a)).pow(0.62)
                    if (i == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
                }
                p.close()
            }
            SOFT -> corners(0.24f, 0.24f, 0.24f, 0.24f)
            SQUARE -> corners(0.07f, 0.07f, 0.07f, 0.07f)
            DROP -> corners(0.5f, 0.5f, 0.12f, 0.5f)
            LEAF -> corners(0.5f, 0.14f, 0.5f, 0.14f)
            else -> return null
        }
        return p
    }

    /** Bringt einen Umriss aus beliebigen Koordinaten nach [box]. */
    fun fit(path: Path, box: RectF): Path {
        val own = RectF()
        path.computeBounds(own, true)
        return Path(path).apply { transform(Matrix().apply { setRectToRect(own, box, Matrix.ScaleToFit.FILL) }) }
    }

    /** Bei spitzen oder runden Formen müssen die kleinen Icons im Ordner weiter in die Mitte. */
    fun folderPadding(shape: Int) = if (shape == ROUND || shape == DROP || shape == LEAF) 0.19f else 0.13f
}
