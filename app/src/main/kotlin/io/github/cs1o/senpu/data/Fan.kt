// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Geometrie des Fächers. Winkel in Grad, 0 liegt waagerecht, 90 senkrecht nach oben.
 * Maße in dp, die Ecke ist der Ursprung, y zeigt nach oben.
 */
object Fan {
    const val HUB = 64f
    const val LABELS = 90f
    const val RING_1 = 164f
    const val RING_2 = 252f
    const val EDGE = 306f
    const val FIRST = 4
    const val MAX = 9

    /** Lage von Icon [i] im Bereich mit Abstand [away] zum gerade sichtbaren (0 = sichtbar). */
    fun spot(i: Int, away: Float, size: Float = 1f): Pair<Float, Float> {
        return polar(angle(i, away), (if (i < FIRST) RING_1 else RING_2) * size)
    }

    private fun angle(i: Int, away: Float): Float {
        val inner = i < FIRST
        val n = if (inner) FIRST else MAX - FIRST
        val k = if (inner) i else i - FIRST
        // Das erste Icon oben, wie man liest
        return 90f - 90f * (k + 0.5f) / n - away * 90f
    }

    /** Sichtbarkeit beim Drehen: 0 unterhalb der Waagerechten, 1 darüber. */
    fun seen(i: Int, away: Float) = ((angle(i, away) + 5f) / 9f).coerceIn(0f, 1f)

    fun labelAngle(away: Float) = 45f - away * 52f

    fun polar(angle: Float, r: Float): Pair<Float, Float> {
        val a = angle * PI / 180
        return (r * cos(a)).toFloat() to (r * sin(a)).toFloat()
    }

    fun angleOf(x: Float, y: Float) = (atan2(y, x) * 180 / PI).toFloat()
    fun radiusOf(x: Float, y: Float) = hypot(x, y)

    /** Abstand auf dem kürzeren Weg, bei [count] Bereichen im Kreis. */
    fun away(section: Int, turn: Float, count: Int): Float {
        val d = section - turn
        return d - count * floor(d / count + 0.5f)
    }
}
