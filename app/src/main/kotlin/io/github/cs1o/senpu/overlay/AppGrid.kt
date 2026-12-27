// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.App
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.service.Badges
import io.github.cs1o.senpu.ui.IconView
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.column
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.sp

/** Scrollbares App-Raster, wahlweise nach Buchstaben gegliedert. Grundlage für Übersicht, T9, Suche und Auswahl. */
@SuppressLint("ViewConstructor")
class AppGrid(private val host: Launcher, wanted: Int, private val lettered: Boolean) : ListView(host) {
    /** Links stehen Buchstaben, rechts die Leiste. Eine Spalte weniger lässt den Namen genug Platz. */
    private val columns = if (lettered) maxOf(3, wanted - 1) else wanted

    private class Row(val letter: Char?, val apps: List<App>, val divider: Boolean = false)

    private var rows: List<Row> = emptyList()
    var onClick: (App, View) -> Unit = { a, v -> host.launch(a, v) }
    /** Langer Druck öffnet das Menü und erlaubt das Ziehen auf den Startbildschirm. */
    var draggable = true
    var checked: ((App) -> Boolean)? = null
    private val color = host.palette.text

    var letters: List<Char> = emptyList()
        private set

    init {
        divider = null
        dividerHeight = 0
        selector = android.graphics.drawable.ColorDrawable(0)
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        overScrollMode = OVER_SCROLL_NEVER
        adapter = Rows()
    }

    /** [top] steht zusätzlich vor dem Alphabet unter einem Stern, darunter folgen nach einer Linie wieder alle Apps. */
    fun show(apps: List<App>, top: List<App> = emptyList()) {
        fun lines(c: Char, l: List<App>) = l.chunked(columns).mapIndexed { n, r -> Row(if (n == 0) c else null, r) }
        rows = if (!lettered) apps.chunked(columns).map { Row(null, it) }
        else lines('★', top) + (if (top.isEmpty()) emptyList() else listOf(Row(null, emptyList(), true))) + apps.groupBy { it.letter }.toSortedMap(compareBy({ it == '#' }, { it })).flatMap { (c, l) -> lines(c, l) }
        letters = rows.mapNotNull { it.letter }
        (adapter as BaseAdapter).notifyDataSetChanged()
    }

    fun jumpTo(letter: Char) {
        val i = rows.indexOfFirst { it.letter == letter }
        if (i >= 0) setSelection(i)
    }

    fun rebind() = (adapter as BaseAdapter).notifyDataSetChanged()

    private inner class Rows : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun hasStableIds() = false
        override fun isEnabled(i: Int) = false
        override fun areAllItemsEnabled() = false

        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (rows[i].divider) 1 else 0

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            if (rows[i].divider) return old ?: host.column {
                setPadding(dp(16), dp(12), dp(8), dp(4))
                addView(View(host).apply { setBackgroundColor(color.alpha(0.3f)) }, LinearLayout.LayoutParams(MATCH, dp(1)))
                addView(host.label(host.getString(R.string.all_apps), 14f, host.palette.textDim, true).apply { setPadding(0, dp(12), 0, 0) })
                layoutParams = AbsListView.LayoutParams(MATCH, AbsListView.LayoutParams.WRAP_CONTENT)
            }
            val height = host.style.iconSize + (host.style.textSize * 1.4f).toInt() + dp(26)
            val v = old as? LinearLayout ?: LinearLayout(host).apply {
                if (lettered) addView(host.label("", 17f, host.palette.accent, true).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(10), 0, 0) }, LinearLayout.LayoutParams(dp(36), MATCH))
                repeat(columns) { addView(IconView(host, host.style).apply { surfaceColor = color }, LinearLayout.LayoutParams(0, MATCH, 1f)) }
            }
            v.layoutParams = AbsListView.LayoutParams(MATCH, height)
            val row = rows[i]
            val first = if (lettered) 1 else 0
            if (lettered) (v.getChildAt(0) as TextView).text = row.letter?.toString() ?: ""
            for (n in 0 until columns) {
                val icon = v.getChildAt(first + n) as IconView
                val app = row.apps.getOrNull(n)
                icon.visibility = if (app == null) INVISIBLE else VISIBLE
                if (app == null) continue
                icon.label = app.label
                icon.bitmap = host.apps.icon(app.key)
                icon.badge = if (host.prefs.badges && checked == null) Badges.count(app.pkg) else 0
                icon.checked = checked?.invoke(app)
                icon.setOnClickListener { onClick(app, icon) }
                if (draggable) icon.setOnLongClickListener {
                    val item: Item = host.layout.newItem(Kind.APP).also { it.target = app.key }
                    host.longPress(icon, item, true, host.overlays.root!!)
                    true
                } else icon.isLongClickable = false
            }
            return v
        }
    }
}

/** Buchstabenleiste am rechten Rand. */
@SuppressLint("ViewConstructor")
class LetterBar(private val host: Launcher, private val onLetter: (Char) -> Unit) : View(host) {
    var letters: List<Char> = emptyList()
        set(v) { field = v; invalidate() }
    private var active = -1
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = host.sp(11f); isFakeBoldText = true }
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dimmed = host.palette.textDim
    private val accent = host.palette.accent
    private val onAccent = host.palette.onAccent

    private val step get() = (height - paddingTop - paddingBottom).toFloat() / maxOf(1, letters.size)

    override fun onDraw(c: Canvas) {
        val s = step.coerceAtMost(dp(26f).toFloat())
        val top = (height - s * letters.size) / 2
        val x = width - dp(14f).toFloat()
        letters.forEachIndexed { i, ch ->
            val y = top + s * (i + 0.5f)
            paint.color = if (i == active) accent else dimmed
            c.drawText(ch.toString(), x, y + paint.textSize * 0.36f, paint)
        }
        if (active >= 0) {
            val y = (top + s * (active + 0.5f)).coerceIn(dp(28f).toFloat(), height - dp(28f).toFloat())
            val r = dp(26f).toFloat()
            bubble.color = accent
            c.drawCircle(r, y, r, bubble)
            paint.color = onAccent
            val keep = paint.textSize
            paint.textSize = host.sp(22f)
            c.drawText(letters[active].toString(), r, y + paint.textSize * 0.36f, paint)
            paint.textSize = keep
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (letters.isEmpty()) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                // Nur der Randstreifen zählt, die Fläche davor gehört den Icons
                if (ev.actionMasked == MotionEvent.ACTION_DOWN && ev.x < width - dp(30)) return false
                parent.requestDisallowInterceptTouchEvent(true)
                val s = step.coerceAtMost(dp(26f).toFloat())
                val i = ((ev.y - (height - s * letters.size) / 2) / s).toInt().coerceIn(0, letters.size - 1)
                if (i != active) {
                    active = i
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onLetter(letters[i])
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                active = -1
                invalidate()
            }
        }
        return true
    }
}
