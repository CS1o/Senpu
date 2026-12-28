// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Grid
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.ui.Popup
import io.github.cs1o.senpu.ui.DropTarget
import io.github.cs1o.senpu.ui.EASE_OUT
import io.github.cs1o.senpu.ui.IconView
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.Pager
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.column
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.pill
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/** Offene Ordner. Seitlich wischen führt zum nächsten Ordner, herunterziehen holt die Icons zum Daumen, und zwar in allen Ordnern. */
@SuppressLint("ViewConstructor")
class FolderOverlay(host: Launcher, start: Item) : Overlay(host), DropTarget {
    // Gleiche Tönung wie die App-Übersicht, damit beide gleich durchscheinen
    override val dim = 0.2f
    private var folders = host.layout.folders()
    private val titles = FolderTitle(host, p) { rename() }
    private val pager = Pager(host).apply { selfTouch = true; loop = host.prefs.folderLoop }
    private val pageOf get() = pager.pages.getOrNull(pager.current) as? FolderPage
    private val current get() = folders.getOrNull(pager.current)

    init {
        setOnClickListener { close() }
        setBackgroundColor(p.surface.alpha(p.overlayTint(host.overlays.blurs)))
        val body = host.column()
        body.addView(titles, LinearLayout.LayoutParams(MATCH, dp(60)).apply { topMargin = dp(28) })
        val buttons = host.row {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            fun b(text: Int, click: () -> Unit) = addView(host.pill(host.getString(text), p.accentSoft, p.onAccentSoft) { click() }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(5), 0, dp(5), 0) })
            b(R.string.add_apps) { addApps() }
            b(R.string.sort) { sort() }
            b(R.string.dissolve) { confirmDissolve() }
        }
        // Lange Übersetzungen passen nicht immer nebeneinander, dann lässt sich die Reihe schieben
        body.addView(HorizontalScrollView(host).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            addView(buttons, LayoutParams(-2, MATCH))
        }, LinearLayout.LayoutParams(MATCH, dp(56)).apply { bottomMargin = dp(12) })
        body.addView(pager, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { bottomMargin = dp(16) })
        addView(body, LayoutParams(MATCH, MATCH))
        pager.onPosition = { titles.position = it }
        build()
        pager.goTo(folders.indexOf(start).coerceAtLeast(0), false)
    }

    private fun build() {
        pager.removeAllViews()
        folders.forEach { pager.addView(FolderPage(host, it, this)) }
        titles.titles = folders.map { host.labelOf(it) }
        titles.position = pager.pos
    }

    override fun enter() {
        alpha = 0f
        pager.scaleX = 0.85f
        pager.scaleY = 0.85f
        animate().alpha(1f).setDuration(160).start()
        pager.animate().scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(EASE_OUT).start()
    }

    override fun refresh() {
        val keep = current
        val now = host.layout.folders()
        if (now.isEmpty() || keep == null || keep !in now) {
            if (now.isEmpty() || !host.drag.active) close()
            return
        }
        if (now != folders) {
            folders = now
            build()
            pager.goTo(folders.indexOf(keep), false)
        } else {
            titles.titles = folders.map { host.labelOf(it) }
            pager.pages.forEach { (it as FolderPage).bind() }
        }
    }

    /** Oben oder unten gilt für alle Ordner. Die anderen stehen schon richtig, bevor man zu ihnen wischt. */
    fun rest(low: Boolean) {
        host.prefs.folderLow = low
        pager.pages.forEach { if (it !== pageOf) (it as FolderPage).place() }
    }

    private fun rename() {
        host.rename(current ?: return)
    }

    private fun sort() {
        val f = current ?: return
        Popup(host).setItems(arrayOf(host.getString(R.string.sort_name), host.getString(R.string.sort_usage))) { _, which ->
            val collator = java.text.Collator.getInstance()
            val byName = Comparator<Item> { a, b -> collator.compare(host.labelOf(a), host.labelOf(b)) }
            if (which == 0) f.children.sortWith(byName)
            else f.children.sortWith(compareByDescending<Item> { host.apps.launches(it.target) }.then(byName))
            host.changed()
        }.show()
    }

    private fun addApps() {
        val f = current ?: return
        val inside = f.children.filter { it.kind == Kind.APP }.map { it.target }.toSet()
        host.overlays.show(AppChooser(host, host.labelOf(f), inside, { host.apps.visible(false) }) { chosen ->
            // Versteckte Apps stehen nicht zur Auswahl, sie bleiben im Ordner
            f.children.removeAll { it.kind == Kind.APP && it.target !in chosen }
            (chosen - inside).forEach { key ->
                f.children += host.layout.newItem(Kind.APP).also { it.target = key; it.page = Item.IN_FOLDER }
            }
            host.layout.collapseFolders()
            host.changed()
        })
    }

    /** Erst nachfragen, damit ein Fehlklick den Ordner nicht gleich auflöst. */
    private fun confirmDissolve() {
        val f = current ?: return
        Popup(host)
            .setTitle(R.string.dissolve)
            .setMessage(R.string.dissolve_confirm)
            .setPositiveButton(R.string.dissolve) { _, _ -> close(); dissolve(host, f) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // --- Umsortieren per Ziehen -------------------------------------------------------------

    override fun hover(item: Item, x: Float, y: Float): Boolean {
        val page = pageOf ?: return false
        return page.hover(item, x, y - pager.top - paddingTop)
    }

    override fun leave() {
        pageOf?.settle()
    }

    override fun drop(item: Item, x: Float, y: Float): RectF? {
        val page = pageOf ?: return null
        val r = page.commit(item)
        host.core.save()
        host.home.refresh()
        r?.offset(0f, (pager.top + paddingTop).toFloat())
        return r
    }

    companion object {
        /** Verteilt den Inhalt auf freie Plätze des Startbildschirms. */
        fun dissolve(host: Launcher, folder: Item) {
            val l = host.layout
            l.items -= folder
            val from = if (folder.inDock) host.home.workspace.current else folder.page
            folder.children.forEachIndexed { n, c ->
                if (n == 0 && folder.inDock) {
                    c.place(Item.DOCK, folder.x, 0)
                    l.items += c
                } else Grid.addAnywhere(l, c, host.prefs.cols, host.prefs.rows, from)
            }
            folder.children.clear()
            host.changed()
        }
    }
}

/** Inhalt eines Ordners. Rutscht als Ganzes nach oben oder unten und scrollt, wenn er zu lang ist. */
@SuppressLint("ViewConstructor")
private class FolderPage(private val host: Launcher, private val folder: Item, private val owner: FolderOverlay) : ViewGroup(host) {
    private val columns get() = host.prefs.folderCols
    private val cellH = host.style.iconSize + (host.style.textSize * 1.4f).toInt() + dp(30)
    private var offset = Float.NaN
    private var order = ArrayList<Item>()
    private val slop = ViewConfiguration.get(host).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startOffset = 0f
    private var pulling = false
    /** Wohin die laufende Bewegung will. So zählt auch ein schnelles zweites Wischen schon als „steht oben“. */
    private var goal = 0f
    private var startedAtEnd = false
    private var fingerY = 0f
    private var tracker: VelocityTracker? = null
    private var animator: ValueAnimator? = null

    // Weicher Rand oben und unten, damit Icons beim Scrollen und Überziehen ausblenden statt hart abzuschneiden
    private val fadeH = dp(30).toFloat()
    private val eraser = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    private val topFadePaint = Paint()
    private val bottomFadePaint = Paint()

    init {
        bind()
        setWillNotDraw(false)
    }

    private val rowsNeeded get() = (order.size + columns - 1) / columns
    private val contentH get() = rowsNeeded * cellH
    private val low get() = maxOf(0f, (height - contentH).toFloat())
    private val high get() = minOf(0f, (height - contentH).toFloat())

    fun bind() {
        order = ArrayList(folder.children)
        val old = (0 until childCount).map { getChildAt(it) as IconView }.associateBy { (it.tag as Item).id }
        removeAllViews()
        for (i in order) {
            val v = old[i.id] ?: IconView(host, host.style).apply {
                surfaceColor = Color.WHITE
                setOnClickListener { host.click(tag as Item, this) }
                setOnLongClickListener {
                    if (!host.prefs.locked) host.drag.firstTarget = owner
                    host.longPress(this, tag as Item, false, host.overlays.root!!)
                    true
                }
            }
            v.tag = i
            v.visibility = VISIBLE
            host.bind(v, i)
            addView(v)
        }
        requestLayout()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        val cw = (measuredWidth - dp(24)) / columns
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (!pulling && animator?.isRunning != true) offset = home()
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val at = slot(order.indexOf(v.tag as Item))
            v.layout(at.left.toInt(), at.top.toInt(), at.left.toInt() + v.measuredWidth, at.top.toInt() + v.measuredHeight)
            v.translationY = offset
        }
    }

    /** Ruhelage. Kurze Ordner stehen ganz oben oder ganz unten, lange bleiben, wo sie sind. */
    private fun home() = when {
        contentH <= height -> if (host.prefs.folderLow) low else 0f
        offset.isNaN() -> 0f
        else -> offset.coerceIn(high, low)
    }

    /** Ohne Animation in die Ruhelage. */
    fun place() {
        if (height == 0) return
        animator?.cancel()
        slide(home())
    }

    private fun slot(i: Int): RectF {
        val cw = (width - dp(24)).toFloat() / columns
        val x = dp(12) + (i % columns) * cw
        val y = (i / columns * cellH).toFloat()
        return RectF(x, y, x + cw, y + cellH)
    }

    private fun slide(v: Float) {
        offset = v
        for (i in 0 until childCount) getChildAt(i).translationY = v
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        topFadePaint.shader = LinearGradient(0f, 0f, 0f, fadeH, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP).also { topFadePaint.xfermode = eraser }
        bottomFadePaint.shader = LinearGradient(0f, h - fadeH, 0f, h.toFloat(), Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP).also { bottomFadePaint.xfermode = eraser }
    }

    /** Wie weit oben bzw. unten noch Inhalt verdeckt ist, von dort blendet er aus. */
    private fun topFade() = if (offset.isNaN()) 0f else (-offset / fadeH).coerceIn(0f, 1f)
    private fun bottomFade() = if (offset.isNaN()) 0f else ((offset + contentH - height) / fadeH).coerceIn(0f, 1f)

    override fun dispatchDraw(canvas: Canvas) {
        val top = topFade()
        val bottom = bottomFade()
        if (top <= 0f && bottom <= 0f) {
            super.dispatchDraw(canvas)
            return
        }
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        super.dispatchDraw(canvas)
        if (top > 0f) {
            topFadePaint.alpha = (top * 255).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), fadeH, topFadePaint)
        }
        if (bottom > 0f) {
            bottomFadePaint.alpha = (bottom * 255).toInt()
            canvas.drawRect(0f, height - fadeH, width.toFloat(), height.toFloat(), bottomFadePaint)
        }
        canvas.restoreToCount(layer)
    }

    override fun canScrollVertically(direction: Int) = true

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(ev)
            MotionEvent.ACTION_MOVE -> check(ev)
        }
        return pulling
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        tracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (tracker == null) down(ev)
            MotionEvent.ACTION_MOVE -> {
                check(ev)
                if (pulling) {
                    val raw = startOffset + ev.y - downY
                    slide(if (raw > low) low + (raw - low) * 0.3f else if (raw < high) high + (raw - high) * 0.3f else raw)
                }
            }
            MotionEvent.ACTION_UP -> {
                if (pulling) {
                    tracker?.computeCurrentVelocity(1000)
                    val speed = tracker?.yVelocity ?: 0f
                    // Weiter hoch geht es nicht: Noch einmal hochwischen schließt den Ordner
                    if (startedAtEnd && speed < dp(100) && (speed < -dp(300) || ev.y - fingerY < -dp(56))) owner.close()
                    else rest(speed)
                } else if (abs(ev.x - downX) < slop && abs(ev.y - downY) < slop) owner.close()
                else glide(home())
                up()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (pulling) rest(0f) else glide(home())
                up()
            }
        }
        return true
    }

    private fun down(ev: MotionEvent) {
        startedAtEnd = (if (animator?.isRunning == true) goal else offset) <= high + 1
        animator?.cancel()
        downX = ev.x
        downY = ev.y
        fingerY = ev.y
        startOffset = offset
        pulling = false
        tracker?.recycle()
        tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
    }

    private fun check(ev: MotionEvent) {
        val dy = ev.y - downY
        if (!pulling && abs(dy) > slop && abs(dy) > abs(ev.x - downX)) {
            pulling = true
            downY = ev.y
            parent.requestDisallowInterceptTouchEvent(true)
        }
    }

    private fun up() {
        pulling = false
        tracker?.recycle()
        tracker = null
    }

    /** Kurze Ordner rasten oben oder unten ein, lange scrollen aus. */
    private fun rest(velocity: Float) {
        val target = if (contentH <= height) {
            val toLow = if (abs(velocity) > dp(300)) velocity > 0 else offset > low / 2
            owner.rest(toLow)
            if (toLow) low else 0f
        } else (offset + velocity * 0.25f).coerceIn(high, low)
        glide(target)
    }

    private fun glide(target: Float) {
        animator?.cancel()
        goal = target
        if (offset == target) return
        animator = ValueAnimator.ofFloat(offset, target).apply {
            duration = 320
            interpolator = EASE_OUT
            addUpdateListener { slide(it.animatedValue as Float) }
            start()
        }
    }

    fun hover(item: Item, x: Float, y: Float): Boolean {
        if (item !in order) return false
        val top = offset - dp(36)
        val bottom = offset + contentH + dp(48)
        if (y < top || y > bottom || x < 0 || x > width) return false
        val cw = (width - dp(24)).toFloat() / columns
        val col = ((x - dp(12)) / cw).toInt().coerceIn(0, columns - 1)
        val row = ((y - offset) / cellH).toInt().coerceIn(0, maxOf(0, rowsNeeded - 1))
        val index = (row * columns + col).coerceAtMost(order.size - 1)
        if (order[index] !== item) {
            order.remove(item)
            order.add(index, item)
            for (i in 0 until childCount) {
                val v = getChildAt(i)
                val at = slot(order.indexOf(v.tag as Item))
                v.animate().x(at.left).setDuration(180).start()
                v.animate().y(at.top + offset).start()
            }
        }
        return true
    }

    fun commit(item: Item): RectF? {
        folder.children.clear()
        folder.children += order
        settle()
        val i = order.indexOf(item)
        return if (i < 0) null else slot(i).apply { offset(0f, this@FolderPage.offset) }
    }

    fun settle() {
        for (i in 0 until childCount) getChildAt(i).apply { animate().cancel(); translationX = 0f }
        order = ArrayList(folder.children)
        requestLayout()
    }
}

/** Name des aktuellen Ordners auf einer Fläche in den Farben der App, lesbar auf jedem Hintergrundbild. Beim Wischen blendet er aus und der nächste ein, Nachbarn stehen nie daneben. */
@SuppressLint("ViewConstructor")
private class FolderTitle(context: Context, private val p: Palette, onTap: () -> Unit) : View(context) {
    var titles: List<String> = emptyList()
        set(v) { field = v; contentDescription = current; invalidate() }
    var position = 0f
        set(v) { field = v; contentDescription = current; invalidate() }
    /** Bei Endlos-Wechsel läuft die Position über den Rand hinaus. */
    private val current get() = if (titles.isEmpty()) "" else titles[Math.floorMod(position.roundToInt(), titles.size)]
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = context.sp(24f)
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setOnClickListener { onTap() }
    }

    override fun onDraw(c: Canvas) {
        val d = position.roundToInt() - position
        val seen = (1f - 2f * abs(d)).coerceIn(0f, 1f)
        val text = TextUtils.ellipsize(current, paint, (width - dp(96)).toFloat(), TextUtils.TruncateAt.END)
        if (text.isEmpty()) return
        val x = width / 2f + d * width * 0.4f
        val half = paint.measureText(text, 0, text.length) / 2f + dp(22)
        val h = minOf(height / 2f, context.sp(24f))
        fill.color = p.card.alpha(seen)
        c.drawRoundRect(x - half, height / 2f - h, x + half, height / 2f + h, h, h, fill)
        paint.color = p.accent.alpha(seen)
        c.drawText(text, 0, text.length, x, height / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
    }
}
