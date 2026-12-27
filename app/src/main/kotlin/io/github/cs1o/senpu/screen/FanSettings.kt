// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.core
import io.github.cs1o.senpu.data.App
import io.github.cs1o.senpu.data.Fan
import io.github.cs1o.senpu.data.T9
import io.github.cs1o.senpu.ui.EASE_OUT
import io.github.cs1o.senpu.ui.IconStyle
import io.github.cs1o.senpu.ui.IconView
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.SwirlDrawable
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.mainPill
import io.github.cs1o.senpu.ui.rounded
import io.github.cs1o.senpu.ui.sp
import io.github.cs1o.senpu.ui.toast

/** Favoriten für einen der beiden Fächer. Die Zahl am Icon ist der Platz im Fächer. */
class FavoritesActivity : Screen() {
    private val left get() = intent.getBooleanExtra("left", true)
    private lateinit var chosen: ArrayList<String>
    private lateinit var all: List<App>
    private var shown: List<App> = emptyList()
    private lateinit var style: IconStyle
    private lateinit var count: TextView
    private val cells = Cells()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val apps = core.apps.visible(false)
        val known = apps.map { it.key }.toSet()
        chosen = ArrayList(state?.getStringArrayList("chosen") ?: core.prefs.favorites(left).filter { it in known })
        // Was schon gewählt ist, steht vorn. Beim Antippen springt nichts um
        all = chosen.mapNotNull { core.apps.find(it) } + apps.filter { it.key !in chosen }
        style = IconStyle(this).apply { labelColor = p.text; shadow = false; mark = p.mark; onMark = p.onMark; badges = false }
        header(getString(if (left) R.string.fan_favorites_left else R.string.fan_favorites_right), mainPill(getString(R.string.done), p) { save(); finish() })
        count = label("", 14f, p.textDim).apply { setPadding(dp(24), 0, dp(24), dp(8)) }
        body.addView(count)
        body.addView(EditText(this).apply {
            hint = getString(R.string.search)
            setSingleLine()
            setTextColor(p.text)
            setHintTextColor(p.textDim)
            background = rounded(p.card, dp(24f).toFloat())
            setPadding(dp(20), dp(12), dp(20), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = filter(s.toString())
            })
        }, LinearLayout.LayoutParams(MATCH, -2).apply { setMargins(dp(16), 0, dp(16), dp(8)) })
        body.addView(GridView(this).apply {
            numColumns = 4
            setPadding(dp(8), dp(4), dp(8), dp(24))
            clipToPadding = false
            selector = android.graphics.drawable.ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            adapter = cells
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        // Ohne das springt gleich die Tastatur auf
        body.isFocusableInTouchMode = true
        body.requestFocus()
        filter("")
        update()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList("chosen", chosen)
    }

    /** Auch „Zurück“ übernimmt die Auswahl, verloren geht hier nichts. */
    override fun onPause() {
        save()
        super.onPause()
    }

    private fun save() = core.prefs.setFavorites(left, chosen)

    private fun filter(text: String) {
        val q = T9.fold(text).trim()
        shown = all.filter { q.isEmpty() || T9.fold(it.label).contains(q) }
        cells.notifyDataSetChanged()
    }

    private fun update() {
        count.text = getString(R.string.fan_pick_text, chosen.size, Fan.MAX)
        cells.notifyDataSetChanged()
    }

    private fun toggle(a: App) {
        if (!chosen.remove(a.key)) {
            if (chosen.size >= Fan.MAX) return toast(R.string.fan_full)
            chosen += a.key
        }
        update()
    }

    private inner class Cells : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val v = old as? IconView ?: IconView(this@FavoritesActivity, style).apply {
                surfaceColor = p.text
                layoutParams = AbsListView.LayoutParams(MATCH, style.iconSize + dp(52))
            }
            val a = shown[i]
            v.label = a.label
            v.bitmap = core.apps.icon(a.key)
            v.place = chosen.indexOf(a.key) + 1
            v.checked = v.place > 0
            v.setOnClickListener { toggle(a) }
            return v
        }
    }

    companion object {
        fun intent(c: Context, left: Boolean): Intent = Intent(c, FavoritesActivity::class.java).putExtra("left", left)
    }
}

/** Kopf der Einstellungen mit dem Logo. Antippen lässt den Wirbel drehen. */
@SuppressLint("ViewConstructor")
class Hero(c: Context, p: Palette, private val version: String) : View(c) {
    private val swirl = SwirlDrawable(Palette.NIGHT_RAMP)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1f).toFloat(); color = if (p.dark) p.raised else 0 }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val name = c.getString(R.string.app_name)

    init {
        contentDescription = "$name $version"
        setOnClickListener { turn(720f, 1400) }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = EASE_OUT
            addUpdateListener { swirl.grow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun turn(by: Float, time: Long) = ValueAnimator.ofFloat(0f, by).apply {
        duration = time
        interpolator = EASE_OUT
        addUpdateListener { swirl.spin = it.animatedValue as Float; invalidate() }
        start()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        fill.shader = RadialGradient(h / 2f, h / 2f, w * 0.75f, Palette.NIGHT_GLOW, Palette.NIGHT, Shader.TileMode.CLAMP)
        val s = dp(104)
        val m = (h - s) / 2
        swirl.setBounds(m, m, m + s, m + s)
    }

    override fun onDraw(c: Canvas) {
        val r = dp(28f).toFloat()
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, fill)
        if (line.color != 0) c.drawRoundRect(1f, 1f, width - 1f, height - 1f, r, r, line)
        swirl.draw(c)
        val x = swirl.bounds.right + dp(20f).toFloat()
        text.color = Color.WHITE
        text.textSize = context.sp(38f)
        text.typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        text.letterSpacing = -0.02f
        c.drawText(name, x, height / 2f + context.sp(6f), text)
        text.color = 0xFFBDB7DC.toInt()
        text.textSize = context.sp(14f)
        text.typeface = Typeface.DEFAULT
        text.letterSpacing = 0f
        c.drawText(version, x + dp(2), height / 2f + context.sp(28f), text)
    }
}

/** Zeigt beim Einstellen an den echten Ecken, wo der Fächer reagiert und wie weit man wischen muss. */
@SuppressLint("ViewConstructor")
class ZoneView(c: Context, private val p: Palette) : View(c) {
    var area = 0
        set(v) { field = v; invalidate() }
    var travel = 0
        set(v) { field = v; invalidate() }
    private var base = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val hide = Runnable { animate().alpha(0f).setDuration(350).start() }

    init {
        alpha = 0f
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnApplyWindowInsetsListener { _, wi -> read(wi); wi }
    }

    private fun read(wi: WindowInsets) {
        base = maxOf(wi.getInsets(WindowInsets.Type.systemBars()).bottom, wi.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rootWindowInsets?.let { read(it) }
    }

    fun show(on: Boolean) {
        removeCallbacks(hide)
        if (on) animate().alpha(1f).setDuration(120).start() else postDelayed(hide, 900)
    }

    /** Beim Öffnen der Seite einmal kurz zeigen. */
    fun flash() {
        show(true)
        postDelayed(hide, 1600)
    }

    override fun onDraw(c: Canvas) {
        val y = height - base.toFloat()
        val r = dp(area).toFloat()
        c.save()
        c.clipRect(0f, 0f, width.toFloat(), y)
        for (x in listOf(0f, width.toFloat())) {
            paint.style = Paint.Style.FILL
            paint.color = p.mark.alpha(0.24f)
            c.drawCircle(x, y, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2f).toFloat()
            paint.color = p.mark
            c.drawCircle(x, y, r, paint)
            // Pfeil aus der Mitte der Fläche, so lang wie der Wischweg
            val dir = if (x == 0f) 1 else -1
            val from = r * 0.3f
            val way = dp(travel) * 0.7071f
            val x1 = x + dir * from
            val y1 = y - from
            val x2 = x1 + dir * way
            val y2 = y1 - way
            paint.strokeWidth = dp(4f).toFloat()
            paint.shader = LinearGradient(x1, y1, x2, y2, p.primary, null, Shader.TileMode.CLAMP)
            c.drawLine(x1, y1, x2, y2, paint)
            paint.shader = null
            paint.color = p.primary[1]
            val h = dp(9f)
            c.drawLine(x2, y2, x2 - dir * h, y2, paint)
            c.drawLine(x2, y2, x2, y2 + h, paint)
        }
        c.restore()
    }
}
