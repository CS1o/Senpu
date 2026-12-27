// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.cs1o.senpu.R

/** Dialog nach Material 3 in den Farben des Launchers. Bedient sich wie AlertDialog.Builder. */
class Popup(private val c: Context) {
    private val p = Palette(c)
    /** Ein Tipp daneben schließt, solange das nicht ausdrücklich abgeschaltet ist. */
    private val dialog = Dialog(c, R.style.Popup).apply { setCanceledOnTouchOutside(true) }
    private val card = c.column {
        background = rounded(p.card, dp(28f).toFloat())
        setPadding(0, dp(24), 0, dp(12))
        clipToOutline = true
    }
    private val content = c.column()
    private val buttons = c.row {
        gravity = Gravity.END
        setPadding(dp(16), dp(12), dp(16), 0)
    }
    private var hasTitle = false

    /** Baut sich das Fenster darunter neu auf, verschwindet der Dialog mit. */
    private val closer = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityResumed(a: Activity) = Unit
        override fun onActivityPaused(a: Activity) = Unit
        override fun onActivityStopped(a: Activity) = Unit
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        override fun onActivityDestroyed(a: Activity) {
            if (dialog.isShowing) dialog.dismiss()
        }
    }

    fun setTitle(id: Int) = setTitle(c.getString(id))
    fun setTitle(t: CharSequence) = apply {
        hasTitle = true
        card.addView(c.label(t, 22f, p.text, true).apply { setPadding(dp(24), 0, dp(24), dp(12)) })
    }

    /** Logo über dem Titel, nur für die Begrüßung. */
    fun setLogo() = apply {
        val swirl = SwirlDrawable(p.ramp)
        card.addView(android.widget.ImageView(c).apply { setImageDrawable(swirl) }, 0, LinearLayout.LayoutParams(c.dp(72), c.dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = c.dp(16) })
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            startDelay = 150
            interpolator = EASE_OUT
            addUpdateListener { swirl.grow = it.animatedValue as Float }
            start()
        }
    }

    fun setMessage(id: Int) = setMessage(c.getString(id))
    fun setMessage(t: CharSequence) = apply {
        content.addView(c.label(t, 15f, p.textDim).apply { setPadding(dp(24), 0, dp(24), dp(4)); setLineSpacing(0f, 1.15f) })
    }

    fun setView(v: View) = apply { content.addView(v) }

    /** [secondary] steht kleiner unter dem Eintrag. */
    fun setItems(items: Array<out CharSequence>, secondary: List<String>? = null, click: (DialogInterface, Int) -> Unit) = apply {
        items.forEachIndexed { i, t -> row(t, secondary?.getOrNull(i), null) { dialog.dismiss(); click(dialog, i) } }
    }

    fun setSingleChoiceItems(items: Array<out CharSequence>, selected: Int, click: (DialogInterface, Int) -> Unit) = apply {
        items.forEachIndexed { i, t ->
            row(t, null, Mark(c, p, true).apply { on = i == selected }) { click(dialog, i) }.also { if (i == selected) focus = it }
        }
    }

    fun setMultiChoiceItems(items: Array<out CharSequence>, checked: BooleanArray, click: (DialogInterface, Int, Boolean) -> Unit) = apply {
        items.forEachIndexed { i, t ->
            val m = Mark(c, p, false).apply { on = checked[i] }
            row(t, null, m) { m.on = !m.on; click(dialog, i, m.on) }
        }
    }

    fun setPositiveButton(id: Int, click: ((DialogInterface, Int) -> Unit)?) = apply { button(id, true, click, buttons.childCount) }
    fun setNegativeButton(id: Int, click: ((DialogInterface, Int) -> Unit)?) = apply { button(id, false, click, 0) }
    fun setOnDismissListener(l: () -> Unit) = apply { dialog.setOnDismissListener { l() } }
    fun setCancelable(on: Boolean) = apply { dialog.setCancelable(on); dialog.setCanceledOnTouchOutside(on) }

    /** Öffnet die Tastatur gleich mit. */
    fun withKeyboard() = apply { dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }

    private var focus: View? = null

    private fun row(t: CharSequence, below: String?, mark: Mark?, click: () -> Unit): View {
        val r = c.row {
            minimumHeight = dp(52)
            setPadding(dp(24), dp(8), dp(24), dp(8))
            background = ripple(null, p.text.alpha(0.1f), 0f)
            mark?.let { addView(it, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) }) }
            addView(c.column {
                addView(c.label(t, 16f, p.text).apply { if (mark != null) gravity = Gravity.LEFT })
                if (below != null) addView(c.label(below, 13f, p.textDim).apply { setPadding(0, dp(2), 0, 0) })
            }, weight())
            setOnClickListener { click() }
        }
        content.addView(r)
        return r
    }

    private fun button(id: Int, main: Boolean, click: ((DialogInterface, Int) -> Unit)?, at: Int) {
        val run = { dialog.dismiss(); click?.invoke(dialog, 0); Unit }
        val b = if (main) c.mainPill(c.getString(id), p, run) else c.pill(c.getString(id), 0, p.accent, run)
        buttons.addView(b, at, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = c.dp(8) })
    }

    fun show(): Dialog {
        if (!hasTitle && buttons.childCount == 0) card.setPadding(0, c.dp(12), 0, c.dp(12))
        val scroll = ScrollView(c).apply {
            addView(content)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            // Sonst legt Android ohne Berührung einen grauen Fokus-Schleier darüber
            isFocusable = false
            defaultFocusHighlightEnabled = false
        }
        card.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP, 1f))
        if (buttons.childCount > 0) card.addView(buttons)
        dialog.setContentView(card, ViewGroup.LayoutParams(MATCH, MATCH))
        (c as? Activity)?.registerActivityLifecycleCallbacks(closer)
        dialog.show()
        val screen = c.resources.displayMetrics
        val w = minOf(screen.widthPixels - c.dp(40), c.dp(480))
        // Lange Listen scrollen, statt den ganzen Bildschirm zu füllen
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val max = (screen.heightPixels * 0.76f).toInt()
        dialog.window?.setLayout(w, if (card.measuredHeight > max) max else WRAP)
        focus?.let { f -> scroll.post { scroll.scrollTo(0, maxOf(0, f.top - scroll.height / 2)) } }
        return dialog
    }
}

/** Auswahlpunkt oder Haken. */
@SuppressLint("ViewConstructor")
class Mark(c: Context, private val p: Palette, private val round: Boolean) : View(c) {
    var on = false
        set(v) {
            field = v
            stateDescription = context.getString(if (v) R.string.on else R.string.off)
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    override fun onDraw(c: Canvas) {
        val w = dp(2f).toFloat()
        val m = dp(3f).toFloat()
        paint.color = if (on) p.mark else p.textDim
        paint.strokeWidth = w
        if (round) {
            paint.style = Paint.Style.STROKE
            c.drawCircle(width / 2f, height / 2f, width / 2f - m, paint)
            paint.style = Paint.Style.FILL
            if (on) c.drawCircle(width / 2f, height / 2f, width / 2f - m - w * 2, paint)
        } else {
            paint.style = if (on) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
            val r = dp(3f).toFloat()
            c.drawRoundRect(m + 1, m + 1, width - m - 1, height - m - 1, r, r, paint)
            if (on) {
                paint.style = Paint.Style.STROKE
                paint.color = p.onMark
                c.drawLines(floatArrayOf(width * 0.30f, height * 0.52f, width * 0.44f, height * 0.66f, width * 0.44f, height * 0.66f, width * 0.71f, height * 0.36f), paint)
            }
        }
    }
}

/** Schalter nach Material 3. Angetippt wird die ganze Zeile, der Schalter zeigt nur den Zustand. */
@SuppressLint("ViewConstructor")
class Toggle(c: Context, private val p: Palette, start: Boolean) : View(c) {
    var on = start
        set(v) {
            if (field == v) return
            field = v
            android.animation.ValueAnimator.ofFloat(at, if (v) 1f else 0f).apply {
                duration = 180
                interpolator = EASE
                addUpdateListener { at = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    private var at = if (start) 1f else 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(52), dp(32))

    override fun onDraw(c: Canvas) {
        val r = height / 2f
        val line = dp(2f).toFloat()
        paint.style = Paint.Style.FILL
        paint.color = p.raised
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, p.primary, null, Shader.TileMode.CLAMP)
        paint.alpha = (255 * at).toInt()
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        paint.shader = null
        if (at < 1f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            paint.color = p.textDim.alpha(1f - at)
            c.drawRoundRect(line / 2, line / 2, width - line / 2, height - line / 2, r, r, paint)
        }
        val x = lerp(r, width - r, at)
        val size = lerp(dp(8f).toFloat(), dp(12f).toFloat(), at)
        paint.style = Paint.Style.FILL
        paint.color = mix(p.textDim, p.onPrimary, at)
        c.drawCircle(x, r, size, paint)
        if (at > 0.5f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            paint.color = p.primary[1].alpha((at - 0.5f) * 2)
            val s = dp(4f).toFloat()
            c.drawLines(floatArrayOf(x - s, r + s * 0.1f, x - s * 0.25f, r + s * 0.85f, x - s * 0.25f, r + s * 0.85f, x + s, r - s * 0.75f), paint)
        }
    }
}

fun mix(a: Int, b: Int, t: Float): Int = android.animation.ArgbEvaluator().evaluate(t, a, b) as Int
