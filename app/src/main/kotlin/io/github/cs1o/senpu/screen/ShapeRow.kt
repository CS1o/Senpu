// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.ui.IconShape
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.WRAP
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.ripple

/** Auswahl der Symbolform. Jede Kachel zeigt die Form selbst. */
@SuppressLint("ViewConstructor")
class ShapeRow(c: Context, private val p: Palette, private var chosen: Int, private val pick: (Int) -> Unit) : HorizontalScrollView(c) {
    private val row = LinearLayout(c).apply { setPadding(dp(12), dp(4), dp(12), dp(12)) }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(row, LayoutParams(WRAP, MATCH))
        resources.getStringArray(R.array.icon_shapes).forEachIndexed { i, name ->
            row.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(8), 0, dp(8))
                contentDescription = name
                background = ripple(null, p.text.alpha(0.1f), dp(16f).toFloat())
                addView(Tile(c, i), LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(c.label(name, 12f, p.text).apply { gravity = Gravity.CENTER; maxLines = 2 }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
                setOnClickListener { select(i) }
            }, LinearLayout.LayoutParams(dp(82), WRAP))
        }
        mark()
    }

    private fun select(i: Int) {
        chosen = i
        mark()
        pick(i)
    }

    private fun mark() {
        for (i in 0 until row.childCount) (row.getChildAt(i) as LinearLayout).run {
            isSelected = i == chosen
            getChildAt(0).invalidate()
        }
    }

    private inner class Tile(c: Context, private val shape: Int) : View(c) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(c: Canvas) {
            val box = RectF(dp(2f).toFloat(), dp(2f).toFloat(), width - dp(2f).toFloat(), height - dp(2f).toFloat())
            val path = IconShape.path(shape, box) ?: AdaptiveIconDrawable(ColorDrawable(0), null).let {
                it.setBounds(0, 0, 100, 100)
                IconShape.fit(it.iconMask, box)
            }
            fill.shader = if (shape == chosen) LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), p.primary, null, Shader.TileMode.CLAMP) else null
            fill.color = if (shape == chosen) p.accent else p.accentSoft
            c.drawPath(path, fill)
        }
    }
}
