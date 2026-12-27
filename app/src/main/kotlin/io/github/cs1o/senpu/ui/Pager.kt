// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Waagerecht wischbare Seiten. Alle Seiten liegen übereinander und werden nur verschoben. */
open class Pager(context: Context) : ViewGroup(context) {
    var loop = false
    /** Aktuelle Position, bei Endlos-Scrollen darf sie über den Rand hinauslaufen. */
    var pos = 0f
        set(v) { field = v; onScroll() }
    var onPageSettled: ((Int) -> Unit)? = null
    var onPosition: ((Float) -> Unit)? = null
    /** Ob der Pager selbst auf Wischen reagiert. Der Startbildschirm steuert seinen von außen. */
    var selfTouch = false

    private var animator: ValueAnimator? = null
    private var dragStart = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var tracker: VelocityTracker? = null
    private var dragging = false

    val pages: List<View> get() = (0 until childCount).map { getChildAt(it) }
    val current: Int get() = wrap(pos.roundToInt())
    private val looping get() = loop && childCount > 1

    fun wrap(i: Int): Int = if (childCount == 0) 0 else if (looping) Math.floorMod(i, childCount) else i.coerceIn(0, childCount - 1)

    /** Abstand der Seite zur Bildmitte in Seitenbreiten. */
    fun delta(i: Int): Float {
        val d = i - pos
        if (!looping) return d
        val n = childCount
        return d - n * floor(d / n + 0.5f)
    }

    protected open fun onScroll() {
        for (i in 0 until childCount) {
            val d = delta(i)
            val v = getChildAt(i)
            v.visibility = if (abs(d) < 1f) VISIBLE else INVISIBLE
            v.translationX = d * width
        }
        onPosition?.invoke(pos)
    }

    override fun onMeasure(w: Int, h: Int) {
        val ww = MeasureSpec.getSize(w)
        val hh = MeasureSpec.getSize(h)
        setMeasuredDimension(ww, hh)
        for (i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec(ww, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(hh, MeasureSpec.EXACTLY)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) getChildAt(i).layout(0, 0, r - l, b - t)
        onScroll()
    }

    open fun beginDrag() {
        animator?.cancel()
        dragStart = pos
    }

    fun dragBy(dx: Float) {
        if (width == 0) return
        var p = dragStart - dx / width
        if (!looping) {
            val max = (childCount - 1).toFloat()
            // Am Rand federt es, statt hart zu stoppen
            if (p < 0) p *= 0.3f else if (p > max) p = max + (p - max) * 0.3f
        }
        pos = p
    }

    fun endDrag(velocityX: Float) {
        val from = dragStart.roundToInt()
        val moved = pos - from
        val fling = 400 * resources.displayMetrics.density
        var target = when {
            velocityX < -fling && moved > 0 -> from + 1
            velocityX > fling && moved < 0 -> from - 1
            else -> pos.roundToInt()
        }
        if (!looping) target = target.coerceIn(0, maxOf(0, childCount - 1))
        animateTo(target)
    }

    /** Eine Seite weiter in genau diese Richtung, bei Endlos-Scrollen auch über den Rand. */
    fun step(direction: Int) {
        val target = pos.roundToInt() + direction
        if (looping || target in 0 until childCount) animateTo(target)
    }

    /** Springt auf dem kürzeren Weg zu Seite [page]. */
    fun goTo(page: Int, animate: Boolean = true) {
        if (childCount == 0) return
        val target = if (looping) (pos + delta(wrap(page))).roundToInt() else wrap(page)
        if (animate && isLaidOut) animateTo(target) else {
            animator?.cancel()
            pos = wrap(target).toFloat()
            onPageSettled?.invoke(current)
        }
    }

    private fun animateTo(target: Int) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(pos, target.toFloat()).apply {
            duration = (180 + 170 * abs(target - pos)).toLong().coerceAtMost(500)
            interpolator = EASE_OUT
            addUpdateListener { pos = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: Animator) { cancelled = true }
                override fun onAnimationEnd(a: Animator) {
                    if (cancelled) return
                    pos = wrap(target).toFloat()
                    onPageSettled?.invoke(current)
                }
            })
            start()
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!selfTouch) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> track(ev)
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy)) {
                    dragging = true
                    downX = ev.x
                    beginDrag()
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
        tracker?.addMovement(ev)
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!selfTouch) return false
        tracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (tracker == null) track(ev)
            MotionEvent.ACTION_MOVE -> {
                if (dragging) dragBy(ev.x - downX)
                else if (abs(ev.x - downX) > slop && abs(ev.x - downX) > abs(ev.y - downY)) {
                    dragging = true
                    downX = ev.x
                    beginDrag()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    tracker?.computeCurrentVelocity(1000)
                    endDrag(if (ev.actionMasked == MotionEvent.ACTION_UP) tracker?.xVelocity ?: 0f else 0f)
                }
                release()
            }
        }
        return true
    }

    private fun track(ev: MotionEvent) {
        downX = ev.x
        downY = ev.y
        dragging = false
        tracker?.recycle()
        tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
    }

    private fun release() {
        dragging = false
        tracker?.recycle()
        tracker = null
    }
}
