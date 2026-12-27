// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import io.github.cs1o.senpu.data.Item

/** Eine Rasterseite. Jede Ansicht trägt ihren [Item] als Tag. */
class CellLayout(context: Context, var cols: Int, var rows: Int) : ViewGroup(context) {
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var hintRect: RectF? = null
    var hintColor = 0
    /** Icons sind gerade durch einen Effekt verschoben und müssen noch zurück an ihren Platz. */
    var bent = false
    /** Rahmen im Bearbeitungsmodus. */
    var framed = false
        set(v) { field = v; invalidate() }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
    }

    val cellW get() = (width - paddingLeft - paddingRight).toFloat() / cols
    val cellH get() = (height - paddingTop - paddingBottom).toFloat() / rows

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val h = MeasureSpec.getSize(hs)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight).toFloat() / cols
        val ch = (h - paddingTop - paddingBottom).toFloat() / rows
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val it = v.tag as Item
            v.measure(
                MeasureSpec.makeMeasureSpec((cw * it.w).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((ch * it.h).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val it = v.tag as Item
            val x = (paddingLeft + it.x * cellW).toInt()
            val y = (paddingTop + it.y * cellH).toInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
    }

    fun rectOf(x: Int, y: Int, w: Int, h: Int) = RectF(
        paddingLeft + x * cellW, paddingTop + y * cellH, paddingLeft + (x + w) * cellW, paddingTop + (y + h) * cellH
    )

    /** Zelle, deren linke obere Ecke zu einem w x h großen Eintrag mit Mitte (px, py) passt. */
    fun cellFor(px: Float, py: Float, w: Int, h: Int): Pair<Int, Int> {
        val x = Math.round((px - paddingLeft) / cellW - w / 2f)
        val y = Math.round((py - paddingTop) / cellH - h / 2f)
        return x.coerceIn(0, maxOf(0, cols - w)) to y.coerceIn(0, maxOf(0, rows - h))
    }

    fun viewFor(item: Item): View? = (0 until childCount).map { getChildAt(it) }.firstOrNull { it.tag === item }

    fun showHint(r: RectF?) {
        if (hintRect == r) return
        hintRect = r
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val radius = dp(20f).toFloat()
        if (framed) {
            hint.color = hintColor.alpha(0.12f)
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, hint)
        }
        hintRect?.let {
            hint.color = hintColor.alpha(0.24f)
            val m = dp(4f).toFloat()
            c.drawRoundRect(it.left + m, it.top + m, it.right - m, it.bottom - m, radius, radius, hint)
        }
    }
}
