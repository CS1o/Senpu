// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.core
import kotlin.math.abs

/** Hält Widgets anderer Apps und erkennt langes Drücken auch über deren eigenen Knöpfen. */
class WidgetHost(context: Context) : AppWidgetHost(context, 1) {
    override fun onCreateView(context: Context, id: Int, info: AppWidgetProviderInfo?): AppWidgetHostView = WidgetView(context)
}

class WidgetView(context: Context) : AppWidgetHostView(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val longPress = Runnable {
        fired = true
        performLongClick()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                downX = ev.x
                downY = ev.y
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return fired
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    // --- Runde Ecken ---------------------------------------------------------------------

    private val shape = Path()

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        corners()
    }

    override fun updateAppWidget(content: RemoteViews?) {
        super.updateAppWidget(content)
        post { corners() }
    }

    /**
     * Rundet die sichtbare Fläche ab, nicht den Rand der Ansicht, denn viele Widgets lassen außen Platz.
     * Ecken ohne Fläche bleiben frei, sonst würde bei durchsichtigen Widgets Text angeschnitten.
     */
    fun corners() {
        shape.rewind()
        val r = dp(context.core.prefs.widgetCorners).toFloat()
        if (r > 0 && childCount > 0) {
            val solid = ArrayList<Rect>()
            val all = Rect()
            (0 until childCount).forEach { collect(getChildAt(it), all, solid) }
            fun at(x: Int, y: Int) = if (solid.any { s -> abs(x - (if (x == all.left) s.left else s.right)) <= 2 && abs(y - (if (y == all.top) s.top else s.bottom)) <= 2 }) r else 0f
            val radii = listOf(at(all.left, all.top), at(all.right, all.top), at(all.right, all.bottom), at(all.left, all.bottom))
            if (radii.any { it > 0 }) shape.addRoundRect(RectF(all), radii.flatMap { listOf(it, it) }.toFloatArray(), Path.Direction.CW)
        }
        invalidate()
    }

    private fun collect(v: View, all: Rect, solid: MutableList<Rect>) {
        if (v.visibility != VISIBLE || v.width == 0 || v.height == 0) return
        val here = Rect(0, 0, v.width, v.height)
        offsetDescendantRectToMyCoords(v, here)
        if (!here.intersect(0, 0, width, height)) return
        val back = v.background
        val filled = back != null && !(back is ColorDrawable && Color.alpha(back.color) == 0) || v is ImageView && v.drawable != null
        if (filled) solid += Rect(here)
        // Listen scrollen, dort zählt nur ihre eigene Fläche
        if (filled || v !is ViewGroup || v is AdapterView<*> || v is ScrollView) all.union(here)
        if (v is ViewGroup && v !is AdapterView<*> && v !is ScrollView) for (i in 0 until v.childCount) collect(v.getChildAt(i), all, solid)
    }

    override fun dispatchDraw(c: Canvas) {
        if (shape.isEmpty) return super.dispatchDraw(c)
        val s = c.save()
        c.clipPath(shape)
        super.dispatchDraw(c)
        c.restoreToCount(s)
    }
}

/** Eigene Uhr. Tippen auf die Zeit öffnet den Wecker, auf das Datum den Kalender. */
class ClockView(context: Context, private val style: IconStyle, onTime: () -> Unit, onDate: () -> Unit) : LinearLayout(context) {
    private val time = TextClock(context).apply {
        format24Hour = "HH:mm"
        format12Hour = "h:mm"
        includeFontPadding = false
        gravity = Gravity.CENTER
        setSingleLine()
        fontFeatureSettings = "tnum"
        setOnClickListener { onTime() }
        setOnLongClickListener { this@ClockView.performLongClick() }
    }
    private val date = TextView(context).apply {
        gravity = Gravity.CENTER
        setSingleLine()
        setOnClickListener { onDate() }
        setOnLongClickListener { this@ClockView.performLongClick() }
    }

    /** Selbst formatiert: TextClock nimmt die Systemsprache, die von der Sprache der App abweichen kann. */
    private fun showDate() {
        val lang = resources.configuration.locales[0]
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(lang, "EEEEdMMMM")
        val text = java.text.SimpleDateFormat(pattern, lang).format(java.util.Date())
        if (date.text.toString() != text) date.text = text
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        contentDescription = context.getString(R.string.clock)
        addView(time, LayoutParams(WRAP, WRAP))
        addView(date, LayoutParams(WRAP, WRAP))
        // Die Uhr meldet sich jede Minute und nach dem Aufwachen, dann stimmt auch das Datum
        time.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = showDate()
        })
        showDate()
        restyle()
    }

    fun restyle() {
        val prefs = context.core.prefs
        time.typeface = face(prefs.clockFont, prefs.clockWeight)
        date.typeface = face(prefs.dateFont, prefs.dateWeight)
        for (v in listOf(time, date)) {
            v.setTextColor(style.labelColor)
            if (style.shadow) v.setShadowLayer(dp(6f).toFloat(), 0f, dp(1f).toFloat(), 0x66000000) else v.setShadowLayer(0f, 0f, 0f, 0)
        }
    }

    /** Die Schriftgröße folgt dem Platz auf dem Raster. Sie muss vor dem Messen feststehen, sonst wird abgeschnitten. */
    override fun onMeasure(ws: Int, hs: Int) {
        val t = minOf(MeasureSpec.getSize(hs) * 0.52f, MeasureSpec.getSize(ws) * 0.30f)
        val d = (t * 0.2f).coerceIn(dp(11f).toFloat(), dp(22f).toFloat())
        if (time.textSize != t) time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t)
        if (date.textSize != d) date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, d)
        super.onMeasure(ws, hs)
    }

    companion object {
        /** Schriften, die Android selbst mitbringt. Reihenfolge wie „clock_fonts“ in den Texten. */
        private val FAMILIES = listOf("sans-serif", "sans-serif-condensed", "serif", "monospace", "serif-monospace", "casual", "cursive")

        /** Stärken, Reihenfolge wie „font_weights“ in den Texten. */
        val WEIGHTS = listOf(100, 300, 400, 500, 700, 900)

        fun face(font: Int, weight: Int): Typeface =
            Typeface.create(Typeface.create(FAMILIES.getOrElse(font) { FAMILIES[0] }, Typeface.NORMAL), weight.coerceIn(1, 1000), false)
    }
}

/** Punkte unter den Seiten. Die Hauptseite ist eckig. */
class PageIndicator(context: Context, private val style: IconStyle) : View(context) {
    var count = 1
        set(v) { field = v; invalidate() }
    var position = 0f
        set(v) { field = v; invalidate() }
    var main = 0
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = android.graphics.Path()

    override fun onDraw(c: Canvas) {
        if (count < 2) return
        val step = dp(16f).toFloat().coerceAtMost(width.toFloat() / count)
        val y = height / 2f
        var cx = width / 2f - (count - 1) * step / 2
        for (i in 0 until count) {
            var d = abs(i - position)
            d = minOf(d, abs(count - d))
            val on = (1f - d).coerceIn(0f, 1f)
            // Die aktuelle Seite ist ein kleiner Wirbel, der sich beim Wischen dreht
            if (on > 0f) Swirl.draw(c, paint, path, cx, y, dp(7.5f) * on, (position - i) * 220f) { style.labelColor.alpha(on * (0.75f + 0.25f * it)) }
            if (on >= 0.7f) { cx += step; continue }
            paint.color = style.labelColor.alpha(0.45f * (1f - on / 0.7f))
            val r = dp(2.5f).toFloat()
            if (i == main) c.drawRoundRect(cx - r, y - r, cx + r, y + r, r * 0.4f, r * 0.4f, paint) else c.drawCircle(cx, y, r, paint)
            cx += step
        }
    }
}

/** Findet heraus, ob unter dem Finger etwas liegt, das selbst senkrecht scrollt. */
fun scrollsVertically(v: View, x: Float, y: Float): Boolean {
    if (v.visibility != View.VISIBLE) return false
    if (v.canScrollVertically(1) || v.canScrollVertically(-1)) return true
    if (v !is ViewGroup) return false
    for (i in v.childCount - 1 downTo 0) {
        val k = v.getChildAt(i)
        val kx = x + v.scrollX - k.left - k.translationX
        val ky = y + v.scrollY - k.top - k.translationY
        if (kx >= 0 && ky >= 0 && kx < k.width && ky < k.height && scrollsVertically(k, kx, ky)) return true
    }
    return false
}
