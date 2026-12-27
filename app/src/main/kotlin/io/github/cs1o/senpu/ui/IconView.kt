// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.View

/** Gemeinsame Maße und Farben aller Icons, damit sich Änderungen sofort überall auswirken. */
class IconStyle(context: Context) {
    private val baseIcon = context.dp(54f)
    private val baseText = context.sp(12f)
    val gap = context.dp(5)
    var iconSize = baseIcon
    var textSize = baseText
    var labelColor = Color.WHITE
    var shadow = true
    var badges = true
    var folderGrid = 3
    var shape = IconShape.SYSTEM
    var badgeColor = 0
    var badgeText = 0
    var mark = 0
    var onMark = 0

    fun apply(iconScale: Int, labelScale: Int) {
        iconSize = baseIcon * iconScale / 100
        textSize = baseText * labelScale / 100
    }
}

/** Icon mit Name, Zähler und bei Ordnern einer Vorschau. Zeichnet alles selbst, das ist beim Wischen schnell. */
class IconView(context: Context, val style: IconStyle) : View(context) {
    var bitmap: Bitmap? = null
        set(v) { if (field !== v) { field = v; invalidate() } }
    var preview: List<Bitmap?>? = null
        set(v) { field = v; invalidate() }
    var badge = 0
        set(v) { if (field != v) { field = v; describe(); invalidate() } }
    var showLabel = true
    /** Auf Flächen wie der App-Übersicht statt der Farbe für das Hintergrundbild. */
    var surfaceColor: Int? = null
    /** Auswahl: an, aus oder keine (null). */
    var checked: Boolean? = null
        set(v) { field = v; isSelected = v == true; invalidate() }
    /** Statt des Hakens steht diese Zahl im Kreis, wenn die Reihenfolge zählt. */
    var place = 0
        set(v) { field = v; invalidate() }
    /** Heller Ring, wenn hier gleich ein Ordner entsteht. */
    var folderTarget = false
        set(v) { if (field != v) { field = v; animate().scaleX(if (v) 1.12f else 1f).scaleY(if (v) 1.12f else 1f).setDuration(120).start(); invalidate() } }

    var label: String = ""
        set(v) { if (field != v) { field = v; fitted = null; describe(); invalidate() } }
    private var fitted: CharSequence? = null
    private var fittedWidth = 0
    private var fittedSize = 0f

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val src = Rect()

    init {
        isClickable = true
        isLongClickable = true
        isHapticFeedbackEnabled = true
    }

    private fun describe() {
        contentDescription = if (badge > 0) resources.getQuantityString(io.github.cs1o.senpu.R.plurals.badge_description, badge, label, badge) else label
    }

    /** Fläche des Icons innerhalb der Ansicht. */
    fun iconRect(out: RectF = RectF()): RectF {
        val s = style.iconSize.toFloat().coerceAtMost(width * 0.94f)
        val textHeight = if (showLabel && style.textSize > 0) style.gap + style.textSize * 1.25f else 0f
        val size = s.coerceAtMost(height - textHeight - dp(2)).coerceAtLeast(0f)
        val left = (width - size) / 2
        val top = ((height - size - textHeight) / 2).coerceAtLeast(0f)
        out.set(left, top, left + size, top + size)
        return out
    }

    override fun onDraw(c: Canvas) {
        iconRect(box)
        if (checked == true) drawTile(c)
        val p = preview
        if (p != null) drawFolder(c, p) else bitmap?.let {
            src.set(0, 0, it.width, it.height)
            c.drawBitmap(it, src, box, bitmapPaint)
        } ?: run {
            // Platzhalter, bis das Icon geladen ist
            fill.color = (surfaceColor ?: style.labelColor).alpha(0.12f)
            c.drawRoundRect(box, box.width() * 0.3f, box.width() * 0.3f, fill)
        }
        if (folderTarget && p == null) {
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = dp(2.5f).toFloat()
            fill.color = style.labelColor.alpha(0.9f)
            val r = dp(4f).toFloat()
            c.drawRoundRect(box.left - r, box.top - r, box.right + r, box.bottom + r, box.width() * 0.34f, box.width() * 0.34f, fill)
            fill.style = Paint.Style.FILL
        }
        if (showLabel && style.textSize > 0) drawLabel(c)
        if (badge > 0 && style.badges) drawBadge(c)
        checked?.let { drawCheck(c, it) }
    }

    private fun drawFolder(c: Canvas, p: List<Bitmap?>) {
        val dark = surfaceColor == null && style.labelColor != Color.WHITE
        fill.color = if (dark) Color.BLACK.alpha(0.16f) else Color.WHITE.alpha(0.26f)
        val r = box.width() * 0.3f
        val path = IconShape.path(style.shape, box)
        if (path == null) c.drawRoundRect(box, r, r, fill) else c.drawPath(path, fill)
        val n = style.folderGrid
        val pad = box.width() * IconShape.folderPadding(style.shape)
        val gap = box.width() * (if (n == 2) 0.07f else 0.05f)
        val cell = (box.width() - 2 * pad - (n - 1) * gap) / n
        val left = box.left + pad
        val top = box.top + pad
        for (i in 0 until minOf(n * n, p.size)) {
            val b = p[i] ?: continue
            val x = left + (i % n) * (cell + gap)
            val y = top + (i / n) * (cell + gap)
            src.set(0, 0, b.width, b.height)
            c.drawBitmap(b, src, RectF(x, y, x + cell, y + cell), bitmapPaint)
        }
    }

    private fun drawLabel(c: Canvas) {
        textPaint.textSize = style.textSize
        val color = surfaceColor ?: style.labelColor
        textPaint.color = color
        if (surfaceColor == null && style.shadow && color == Color.WHITE) textPaint.setShadowLayer(dp(2.5f).toFloat(), 0f, dp(1f).toFloat(), 0x99000000.toInt())
        else textPaint.clearShadowLayer()
        val w = width - dp(4)
        if (fitted == null || fittedWidth != w || fittedSize != style.textSize) {
            fitted = TextUtils.ellipsize(label, textPaint, w.toFloat(), TextUtils.TruncateAt.END)
            fittedWidth = w
            fittedSize = style.textSize
        }
        val t = fitted!!
        c.drawText(t, 0, t.length, width / 2f, box.bottom + style.gap + style.textSize * 0.95f, textPaint)
    }

    private fun drawBadge(c: Canvas) {
        val text = if (badge > 99) "99+" else badge.toString()
        val h = dp(18f).toFloat()
        textPaint.clearShadowLayer()
        textPaint.textSize = h * 0.62f
        textPaint.isFakeBoldText = true
        val w = maxOf(h, textPaint.measureText(text) + h * 0.6f)
        val right = minOf(width.toFloat(), box.right + h * 0.3f)
        val top = maxOf(0f, box.top - h * 0.25f)
        fill.color = style.badgeColor
        c.drawRoundRect(right - w, top, right, top + h, h / 2, h / 2, fill)
        textPaint.color = style.badgeText
        c.drawText(text, right - w / 2, top + h * 0.72f, textPaint)
        textPaint.isFakeBoldText = false
    }

    /** Farbige Kachel hinter Icon und Name, damit die Auswahl beim Überfliegen auffällt. */
    private fun drawTile(c: Canvas) {
        val m = dp(3f).toFloat()
        val r = dp(16f).toFloat()
        val bottom = box.bottom + (if (showLabel && style.textSize > 0) style.gap + style.textSize * 1.25f else 0f) + dp(6)
        val t = RectF(m, (box.top - dp(9)).coerceAtLeast(m / 2), width - m, bottom.coerceAtMost(height - m / 2))
        fill.color = style.mark.alpha(0.28f)
        c.drawRoundRect(t, r, r, fill)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = dp(2f).toFloat()
        fill.color = style.mark
        c.drawRoundRect(t, r, r, fill)
        fill.style = Paint.Style.FILL
    }

    private fun drawCheck(c: Canvas, on: Boolean) {
        val r = dp(11f).toFloat()
        val x = box.right - r * 0.5f
        val y = box.top + r * 0.5f
        if (on) {
            fill.color = style.mark
            c.drawCircle(x, y, r, fill)
        }
        fill.style = Paint.Style.STROKE
        if (on) {
            fill.color = style.onMark
            if (place > 0) {
                fill.style = Paint.Style.FILL
                fill.textAlign = Paint.Align.CENTER
                fill.textSize = r * 1.35f
                fill.isFakeBoldText = true
                c.drawText(place.toString(), x, y + r * 0.48f, fill)
                return
            }
            fill.strokeWidth = r * 0.24f
            fill.strokeCap = Paint.Cap.ROUND
            c.drawLine(x - r * 0.42f, y + r * 0.02f, x - r * 0.1f, y + r * 0.36f, fill)
            c.drawLine(x - r * 0.1f, y + r * 0.36f, x + r * 0.45f, y - r * 0.32f, fill)
        } else {
            fill.color = (surfaceColor ?: Color.WHITE).alpha(0.4f)
            fill.strokeWidth = dp(1.5f).toFloat()
            c.drawCircle(x, y, r * 0.85f, fill)
        }
        fill.style = Paint.Style.FILL
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        alpha = if (pressed) 0.75f else 1f
    }

    override fun hasOverlappingRendering() = false

    /** Bild für das schwebende Icon beim Ziehen. */
    fun snapshot(): Bitmap {
        val b = Bitmap.createBitmap(maxOf(1, width), maxOf(1, height), Bitmap.Config.ARGB_8888)
        val keep = showLabel
        val n = badge
        showLabel = false
        badge = 0
        // Gleiche Lage wie mit Namen, damit das Icon beim Anheben nicht springt
        showLabel = keep
        draw(Canvas(b))
        badge = n
        return b
    }
}
