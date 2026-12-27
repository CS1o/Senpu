// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Lage einer Seite oder eines Icons. Verschiebungen in Bruchteilen der Seitengröße, Winkel in Grad. */
class Xform {
    var tx = 0f
    var ty = 0f
    var sx = 1f
    var sy = 1f
    var rot = 0f
    var rotX = 0f
    var rotY = 0f
    var alpha = 1f
    var pivotX = 0.5f
    var pivotY = 0.5f

    fun reset(): Xform {
        tx = 0f; ty = 0f; sx = 1f; sy = 1f; rot = 0f; rotX = 0f; rotY = 0f; alpha = 1f; pivotX = 0.5f; pivotY = 0.5f
        return this
    }
}

/**
 * Übergänge beim Seitenwechsel. Reine Mathematik.
 *
 * d ist der Abstand der Seite zur Mitte: 0 heißt genau im Bild, 1 rechts daneben, -1 links daneben.
 * In Ruhe (d = 0) muss jeder Effekt die unveränderte Seite liefern.
 */
enum class Effect(val perIcon: Boolean = false) {
    CLASSIC {
        override fun page(d: Float, o: Xform) { o.tx = d }
    },
    CUBE {
        override fun page(d: Float, o: Xform) {
            o.tx = d
            o.pivotX = if (d < 0) 1f else 0f
            o.rotY = 90f * d
        }
    },
    STACK {
        override fun page(d: Float, o: Xform) {
            if (d <= 0) o.tx = d else {
                val s = 1f - 0.3f * d
                o.sx = s; o.sy = s
                o.alpha = 1f - d
            }
        }
    },
    WHEEL {
        override fun page(d: Float, o: Xform) {
            o.pivotY = 1.6f
            o.rot = 50f * d
            o.alpha = min(1f, 2.5f - 2.5f * abs(d))
        }
    },
    EXTRUSION {
        override fun page(d: Float, o: Xform) {
            o.pivotX = if (d < 0) 0f else 1f
            o.sx = max(0.001f, 1f - abs(d))
        }
    },
    FLIPPY(true) {
        override fun page(d: Float, o: Xform) { o.alpha = if (abs(d) < 1f) 1f else 0f }
        override fun icon(d: Float, cx: Float, cy: Float, index: Int, cols: Int, rows: Int, o: Xform) {
            // Spalten drehen leicht versetzt. Beide Seiten nutzen denselben Versatz, damit Vorder- und Rückseite passen.
            val lag = (cx - 0.5f) * 0.35f * (1f - abs(2 * abs(d) - 1f))
            val a = (d + lag).coerceIn(-1f, 1f)
            o.rotY = 180f * a
            o.alpha = if (abs(a) < 0.5f) 1f else 0f
        }
    },
    COLLECTION(true) {
        override fun page(d: Float, o: Xform) { o.alpha = min(1f, 2f - 2f * abs(d)) }
        override fun icon(d: Float, cx: Float, cy: Float, index: Int, cols: Int, rows: Int, o: Xform) {
            val t = smooth(abs(d))
            o.tx = (0.5f + 0.15f * sign(d) - cx) * t
            o.ty = (0.8f - cy) * t
            val s = 1f - 0.75f * t
            o.sx = s; o.sy = s
        }
    },
    CHORD(true) {
        override fun page(d: Float, o: Xform) { o.tx = d }
        override fun icon(d: Float, cx: Float, cy: Float, index: Int, cols: Int, rows: Int, o: Xform) {
            // Spalten schwingen wie angeschlagene Saiten gegeneinander
            val column = (cx * cols).toInt()
            o.ty = sin(PI * abs(d)).toFloat() * 0.1f * (if (column % 2 == 0) 1 else -1)
        }
    },
    SNAKE(true) {
        override fun page(d: Float, o: Xform) { o.alpha = if (abs(d) < 1f) 1f else 0f }
        override fun icon(d: Float, cx: Float, cy: Float, index: Int, cols: Int, rows: Int, o: Xform) {
            val n = cols * rows
            val row = (cy * rows).toInt().coerceIn(0, rows - 1)
            val col = (cx * cols).toInt().coerceIn(0, cols - 1)
            val own = row * cols + if (row % 2 == 0) col else cols - 1 - col
            val s = own + d * n
            if (s <= -1f || s >= n) { o.alpha = 0f; return }
            val a = floor(s).toInt()
            val f = s - a
            o.tx = lerp(pathX(a, cols), pathX(a + 1, cols), f) - pathX(own, cols)
            o.ty = lerp(pathY(a, cols, rows), pathY(a + 1, cols, rows), f) - pathY(own, cols, rows)
        }
    },
    CYLINDER(true) {
        override fun page(d: Float, o: Xform) { o.alpha = if (abs(d) < 1f) 1f else 0f }
        override fun icon(d: Float, cx: Float, cy: Float, index: Int, cols: Int, rows: Int, o: Xform) {
            val m = lift(d)
            val angle = PI * (cx - 0.5f + d)
            val front = cos(angle).toFloat()
            val round = 0.5f * sin(angle).toFloat()
            // Flach würde das Icon bei cx - 0.5 + d liegen
            o.tx = lerp(d, round - (cx - 0.5f), m)
            val s = lerp(1f, 0.55f + 0.35f * front, m)
            o.sx = s; o.sy = s
            o.ty = (0.5f - cy) * (1f - s)
            o.rotY = (angle * 180 / PI).toFloat().coerceIn(-90f, 90f) * m
            o.alpha = lerp(1f, if (abs(cx - 0.5f + d) < 0.5f) 1f else 0f, min(1f, m * 4))
        }
    },
    SPHERE(true) {
        override fun page(d: Float, o: Xform) { o.alpha = if (abs(d) < 1f) 1f else 0f }
        override fun icon(d: Float, cx: Float, cy: Float, index: Int, cols: Int, rows: Int, o: Xform) {
            val m = lift(d)
            val lon = PI * (cx - 0.5f + d)
            val lat = PI * 0.85 * (cy - 0.5f)
            val x = 0.46f * (cos(lat) * sin(lon)).toFloat()
            val y = 0.32f * sin(lat).toFloat()
            val depth = (cos(lat) * cos(lon)).toFloat()
            o.tx = lerp(d, x - (cx - 0.5f), m)
            o.ty = lerp(0f, y - (cy - 0.5f), m)
            val s = lerp(1f, 0.45f + 0.4f * depth, m)
            o.sx = s; o.sy = s
            o.alpha = lerp(1f, if (abs(cx - 0.5f + d) < 0.5f) 0.35f + 0.65f * max(0f, depth) else 0f, min(1f, m * 4))
        }
    },

    /** Bei jedem Wischen ein anderer Effekt. */
    RANDOM {
        override fun page(d: Float, o: Xform) { o.tx = d }
    };

    abstract fun page(d: Float, o: Xform)

    /** cx und cy: Mitte des Icons auf der Seite, 0 bis 1. */
    open fun icon(d: Float, cx: Float, cy: Float, index: Int, cols: Int, rows: Int, o: Xform) {}

    companion object {
        /** Löst die Icons kurz nach Beginn aus der flachen Lage und legt sie am Ende wieder ab. */
        fun lift(d: Float): Float {
            val a = abs(d).coerceIn(0f, 1f)
            return smooth(min(1f, 4f * min(a, 1f - a)))
        }

        fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        private fun sign(v: Float) = if (v < 0) -1f else 1f

        private fun pathX(i: Int, cols: Int): Float {
            if (i < 0) return (0.5f + i) / cols
            val row = i / cols
            val c = i % cols
            return ((if (row % 2 == 0) c else cols - 1 - c) + 0.5f) / cols
        }

        private fun pathY(i: Int, cols: Int, rows: Int): Float = if (i < 0) 0.5f / rows else (i / cols + 0.5f) / rows
    }
}
