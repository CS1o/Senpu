// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.cs1o.senpu.core
import io.github.cs1o.senpu.data.Prefs

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

val EASE_OUT = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
val EASE = PathInterpolator(0.2f, 0f, 0f, 1f)

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())
fun View.dp(v: Float): Int = context.dp(v)
fun View.dp(v: Int): Int = context.dp(v)
fun Context.sp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

fun Context.toast(id: Int, vararg args: Any) = Toast.makeText(this, getString(id, *args), Toast.LENGTH_SHORT).show()


/**
 * Farben. Von Haus aus die Nacht- und Wirbelfarben des Logos, auf Wunsch die dynamischen
 * Farben des Systems, jeweils hell, dunkel oder mit echtem Schwarz.
 */
class Palette(c: Context, prefs: Prefs = c.core.prefs) {
    val dark = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val oled = dark && prefs.oled
    /** Eigene Farben statt der Farben des Systems. */
    val own = !prefs.dynamicColors
    private fun pick(c: Context, light: Int, night: Int, ownLight: Long, ownNight: Long) =
        if (!own) c.getColor(if (dark) night else light) else (if (dark) ownNight else ownLight).toInt()
    /** Zieht Flächen auf OLED Richtung Schwarz, damit sie sich gerade noch abheben. */
    private fun Int.deep(keep: Float) = if (!oled) this else Color.rgb((Color.red(this) * keep).toInt(), (Color.green(this) * keep).toInt(), (Color.blue(this) * keep).toInt())
    val surface = pick(c, android.R.color.system_neutral1_50, android.R.color.system_neutral1_900, 0xFFF5F3FE, 0xFF0F0D22).deep(0f)
    val card = pick(c, android.R.color.system_neutral1_0, android.R.color.system_neutral1_800, 0xFFFFFFFF, 0xFF1C1938).deep(0.55f)
    val raised = pick(c, android.R.color.system_neutral2_100, android.R.color.system_neutral2_700, 0xFFE2DDF6, 0xFF322C5A).deep(0.6f)
    val text = pick(c, android.R.color.system_neutral1_900, android.R.color.system_neutral1_50, 0xFF17132B, 0xFFECEAFB)
    val textDim = pick(c, android.R.color.system_neutral2_600, android.R.color.system_neutral2_300, 0xFF565070, 0xFFBDB7DC)
    val accent = pick(c, android.R.color.system_accent1_600, android.R.color.system_accent1_200, 0xFF5B3FE0, 0xFFB3A6FF)
    val onAccent = pick(c, android.R.color.system_accent1_0, android.R.color.system_accent1_800, 0xFFFFFFFF, 0xFF1F1266)
    val accentSoft = pick(c, android.R.color.system_accent1_100, android.R.color.system_accent2_700, 0xFFE4DEFF, 0xFF332A73)
    val onAccentSoft = pick(c, android.R.color.system_accent1_900, android.R.color.system_accent1_100, 0xFF1E1060, 0xFFE3DDFF)

    /** Tönung der großen Ebenen (App-Übersicht und Ordner), damit beide gleich wirken: dunkles Theme kräftiger, helles luftiger. Ohne Weichzeichner deckend, damit der Text lesbar bleibt. */
    fun overlayTint(blur: Boolean): Float = when {
        !blur -> if (oled) 1f else 0.97f
        oled -> 0.62f
        dark -> 0.80f
        else -> 0.42f
    }

    /** Farben der Klingen, von der kürzesten bis zur längsten. */
    val ramp: IntArray = when {
        own && dark -> NIGHT_RAMP
        own -> intArrayOf(0xFF4A36B0.toInt(), 0xFF6A4CF0.toInt(), 0xFF4F8CFF.toInt(), 0xFF7CC8FF.toInt())
        else -> intArrayOf(c.getColor(android.R.color.system_accent1_700), c.getColor(android.R.color.system_accent1_500), c.getColor(android.R.color.system_accent1_300), c.getColor(android.R.color.system_accent1_100))
    }
    /** Füllung für das Wichtigste auf dem Bildschirm: Hauptknopf, eingeschalteter Schalter, aktiver Bereich. */
    val primary: IntArray = if (own) intArrayOf(0xFF6A4CF0.toInt(), 0xFF3A6FE8.toInt()) else intArrayOf(accent, accent)
    val onPrimary = if (own) Color.WHITE else onAccent
    fun primary(radius: Float) = GradientDrawable(GradientDrawable.Orientation.TL_BR, primary).apply { cornerRadius = radius }

    /** Kräftige Farbe für Ausgewähltes. Aus einem grauen Hintergrundbild macht Android graue Akzente, dann springt Blau ein. */
    val mark: Int
    val onMark: Int

    init {
        val hsv = FloatArray(3)
        Color.colorToHSV(accent, hsv)
        mark = if (own) (if (dark) 0xFF4FB4FF else 0xFF5B3FE0).toInt()
        else Color.HSVToColor(floatArrayOf(if (hsv[1] < 0.15f) 205f else hsv[0], if (dark) 0.68f else 0.85f, if (dark) 0.95f else 0.62f))
        onMark = if (Color.luminance(mark) > 0.36f) Color.BLACK else Color.WHITE
    }

    companion object {
        val NIGHT_RAMP = intArrayOf(0xFF4A36B0.toInt(), 0xFF6A4CF0.toInt(), 0xFF4FB4FF.toInt(), 0xFFE9FBFF.toInt())
        const val NIGHT = 0xFF0B0A1F.toInt()
        const val NIGHT_GLOW = 0xFF221A58.toInt()
    }
}

fun Int.alpha(a: Float): Int = Color.argb((255 * a).toInt().coerceIn(0, 255), Color.red(this), Color.green(this), Color.blue(this))

fun rounded(fill: Int, radius: Float) = GradientDrawable().apply { setColor(fill); cornerRadius = radius }

fun ripple(content: Drawable?, color: Int, radius: Float): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(color), content, rounded(Color.WHITE, radius))

fun View.clipRound(radius: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius)
    }
    clipToOutline = true
}

fun Context.label(text: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
    if (bold) typeface = Typeface.create(Typeface.DEFAULT, 600, false)
}

fun Context.glyph(res: Int, color: Int) = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(color)
    scaleType = ImageView.ScaleType.CENTER_INSIDE
}

/** Runder Knopf nur mit Symbol. */
fun Context.iconButton(res: Int, description: Int, color: Int, onClick: () -> Unit) = glyph(res, color).apply {
    contentDescription = getString(description)
    background = ripple(null, color.alpha(0.2f), dp(24f).toFloat())
    val p = dp(12)
    setPadding(p, p, p, p)
    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    setOnClickListener { onClick() }
}

fun Context.pill(text: CharSequence, fill: Int, color: Int, onClick: () -> Unit) = label(text, 14f, color, true).apply {
    gravity = Gravity.CENTER
    minHeight = dp(44)
    setPadding(dp(20), dp(8), dp(20), dp(8))
    background = ripple(rounded(fill, dp(22f).toFloat()), color.alpha(0.2f), dp(22f).toFloat())
    setOnClickListener { onClick() }
}

/** Hauptknopf. Davon gibt es je Bildschirm nur einen. */
fun Context.mainPill(text: CharSequence, p: Palette, onClick: () -> Unit) = pill(text, 0, p.onPrimary, onClick).apply {
    background = ripple(p.primary(dp(22f).toFloat()), p.onPrimary.alpha(0.2f), dp(22f).toFloat())
}

fun Context.column(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; block() }
fun Context.row(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    block()
}

fun weight(w: Float = 1f, height: Int = WRAP) = LinearLayout.LayoutParams(0, height, w)

fun View.removeSelf() = (parent as? ViewGroup)?.removeView(this)
