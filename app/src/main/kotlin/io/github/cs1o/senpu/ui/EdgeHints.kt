// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import io.github.cs1o.senpu.Launcher

/** Zeigt beim Ziehen links und rechts, wohin es weitergeht, und füllt sich, bis die Seite wechselt. */
@SuppressLint("ViewConstructor")
class EdgeHints(private val host: Launcher) : View(host) {
    enum class Kind { NONE, PAGE, NEW }

    private var left = Kind.NONE
    private var right = Kind.NONE
    private var side = 0
    private var fill = 0f
    /** 0 schmal, 1 breit, getrennt für beide Seiten. */
    private var openLeft = 0f
    private var openRight = 0f
    private var filler: ValueAnimator? = null
    private var opener: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val r = RectF()

    fun show(l: Kind, r: Kind) {
        if (l == left && r == right) return
        left = l
        right = r
        invalidate()
    }

    /** [direction] -1 links, 1 rechts, 0 keine. [time]: so lange dauert es bis zum Seitenwechsel. */
    fun activate(direction: Int, time: Long) {
        filler?.cancel()
        fill = 0f
        if (direction != side) {
            side = direction
            val l = openLeft
            val rr = openRight
            opener?.cancel()
            opener = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 160
                interpolator = EASE_OUT
                addUpdateListener {
                    val t = it.animatedValue as Float
                    openLeft = lerp(l, if (side < 0) 1f else 0f, t)
                    openRight = lerp(rr, if (side > 0) 1f else 0f, t)
                    invalidate()
                }
                start()
            }
        }
        if (direction != 0 && time > 0) filler = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = time
            interpolator = LinearInterpolator()
            addUpdateListener { fill = it.animatedValue as Float; invalidate() }
            start()
        }
        invalidate()
    }

    fun reset() {
        filler?.cancel()
        opener?.cancel()
        side = 0
        fill = 0f
        openLeft = 0f
        openRight = 0f
        left = Kind.NONE
        right = Kind.NONE
    }

    override fun onDraw(c: Canvas) {
        if (left != Kind.NONE) bar(c, -1, left, openLeft)
        if (right != Kind.NONE) bar(c, 1, right, openRight)
    }

    private fun bar(c: Canvas, dir: Int, kind: Kind, open: Float) {
        val w = lerp(dp(16f).toFloat(), dp(44f).toFloat(), open)
        val h = height * lerp(0.26f, 0.5f, open)
        val top = (height - h) / 2
        val round = lerp(dp(10f).toFloat(), dp(22f).toFloat(), open)
        // Die äußere Hälfte liegt außerhalb des Bildschirms, so ist nur die Innenseite rund
        if (dir < 0) r.set(-round, top, w, top + h) else r.set(width - w, top, width + round, top + h)
        val p = host.palette
        val light = host.style.labelColor
        paint.style = Paint.Style.FILL
        paint.color = mix(light.alpha(0.30f), p.accentSoft.alpha(0.96f), open)
        c.drawRoundRect(r, round, round, paint)
        if (open > 0f && fill > 0f) {
            c.save()
            c.clipRect(r.left, r.bottom - h * fill, r.right, r.bottom)
            paint.color = p.accent
            c.drawRoundRect(r, round, round, paint)
            c.restore()
        }
        val x = if (dir < 0) w / 2 else width - w / 2
        val y = height / 2f
        val s = lerp(dp(4f).toFloat(), dp(7f).toFloat(), open)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2.5f).toFloat()
        paint.color = if (open < 0.5f) light else if (fill > 0.5f) p.onAccent else p.onAccentSoft
        if (kind == Kind.NEW) {
            c.drawLine(x - s, y, x + s, y, paint)
            c.drawLine(x, y - s, x, y + s, paint)
        } else {
            c.drawLine(x - dir * s / 2, y - s, x + dir * s / 2, y, paint)
            c.drawLine(x + dir * s / 2, y, x - dir * s / 2, y + s, paint)
        }
    }
}
