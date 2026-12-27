// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.SizeF
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.Fan
import io.github.cs1o.senpu.data.Gesture
import io.github.cs1o.senpu.data.Grid
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.overlay.FanOverlay
import kotlin.math.abs
import kotlin.math.ceil

/** Suchleiste, Seiten, Punkte und Dock samt allen Gesten darauf. */
@SuppressLint("ViewConstructor")
class Home(private val host: Launcher) : FrameLayout(host), DropTarget {
    val workspace = Workspace(host)
    private val column = host.column()
    private val dock = CellLayout(host, host.prefs.dockSlots, 1)
    private val indicator = PageIndicator(host, host.style)
    private val searchBar = SearchBar(host)
    private val views = HashMap<Long, View>()
    /** Leichter Schatten oben, damit Uhrzeit und Akku auf hellen Bildern lesbar bleiben. */
    private val topShade = View(host).apply {
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x73000000, 0x33000000, 0))
    }
    private var editing = false

    init {
        clipChildren = false
        column.clipChildren = false
        column.clipToPadding = false
        column.addView(workspace, LinearLayout.LayoutParams(MATCH, 0, 1f))
        column.addView(indicator, LinearLayout.LayoutParams(MATCH, dp(18)))
        column.addView(dock, LinearLayout.LayoutParams(MATCH, dp(84)))
        placeSearch()
        addView(topShade, LayoutParams(MATCH, 0, Gravity.TOP))
        addView(column, LayoutParams(MATCH, MATCH))
        workspace.onPosition = { onPosition(it) }
        workspace.onPageSettled = { host.takeIf { editing }?.let { onEditPage?.invoke() } }
        dock.setPadding(dp(10), 0, dp(10), 0)
        dock.hintColor = host.style.labelColor
    }

    /** Oben über den Seiten oder ganz unten unter dem Dock. */
    private fun placeSearch() {
        val low = host.prefs.searchLow
        if (searchBar.parent != null && column.indexOfChild(searchBar) == (if (low) column.childCount - 1 else 0)) return
        searchBar.removeSelf()
        column.addView(searchBar, if (low) -1 else 0, LinearLayout.LayoutParams(MATCH, dp(48)).apply { setMargins(dp(16), if (low) dp(4) else dp(8), dp(16), if (low) dp(10) else dp(4)) })
    }

    var onEditPage: (() -> Unit)? = null

    fun onInsets() {
        column.setPadding(0, host.insets.top, 0, host.insets.bottom)
        topShade.layoutParams = LayoutParams(MATCH, host.insets.top * 7 / 4, Gravity.TOP)
        exclusion()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        exclusion()
    }

    /** In den unteren Ecken soll das Fächermenü statt der Zurück-Geste reagieren. */
    private fun exclusion() {
        if (height == 0) return
        val side = dp(40)
        val bottom = height - host.fanBase
        val zone = dp(host.prefs.fanArea)
        systemGestureExclusionRects = if (!host.prefs.fan) emptyList() else listOf(
            Rect(0, bottom - zone, side, bottom), Rect(width - side, bottom - zone, width, bottom)
        )
    }

    private fun onPosition(p: Float) {
        indicator.position = p
        val n = workspace.childCount
        if (n < 2) {
            host.wallpaperOffset(0.5f, 1)
            return
        }
        val m = ((p % n) + n) % n
        host.wallpaperOffset(if (m <= n - 1) m / (n - 1) else 1f - (m - (n - 1)), n)
    }

    // --- Aufbau -------------------------------------------------------------------------

    fun applySettings() {
        val p = host.prefs
        workspace.loop = p.loop
        workspace.effect = Effect.entries.getOrElse(p.effect) { Effect.CLASSIC }
        searchBar.visibility = if (p.searchBar) VISIBLE else GONE
        searchBar.t9 = p.t9
        placeSearch()
        dock.cols = p.dockSlots
        dock.layoutParams = (dock.layoutParams as LinearLayout.LayoutParams).apply {
            height = host.style.iconSize + dp(22) + if (p.dockLabels) (host.style.textSize * 1.4f).toInt() + host.style.gap else 0
        }
        exclusion()
        rebuild()
        views.values.forEach { (it as? WidgetView)?.corners() }
    }

    fun restyle() {
        topShade.visibility = if (host.style.shadow) VISIBLE else INVISIBLE
        searchBar.restyle()
        dock.hintColor = host.style.labelColor
        workspace.cells.forEach { it.hintColor = host.style.labelColor }
        views.values.forEach { if (it is ClockView) it.restyle() else it.invalidate() }
        indicator.invalidate()
    }

    /** Baut die Seiten aus dem Layout auf. Vorhandene Ansichten werden wiederverwendet, Widgets laden nicht neu. */
    fun rebuild() {
        val layout = host.layout
        val keep = workspace.current
        while (workspace.childCount > layout.pageCount) workspace.removeViewAt(workspace.childCount - 1)
        while (workspace.childCount < layout.pageCount) workspace.addView(CellLayout(host, host.prefs.cols, host.prefs.rows).apply { setPadding(dp(8), dp(4), dp(8), dp(4)) })
        val used = HashSet<Long>()
        val cells = workspace.cells
        for (c in cells + dock) {
            c.removeAllViews()
            c.showHint(null)
        }
        for (i in layout.items) {
            val parent = if (i.inDock) dock else cells.getOrNull(i.page) ?: continue
            val v = views.getOrPut(i.id) { create(i) }
            used += i.id
            v.removeSelf()
            v.tag = i
            v.visibility = VISIBLE
            if (v is IconView) {
                v.showLabel = !i.inDock || host.prefs.dockLabels
                v.folderTarget = false
                host.bind(v, i)
            }
            parent.addView(v)
        }
        views.keys.retainAll(used)
        cells.forEach {
            it.cols = host.prefs.cols
            it.rows = host.prefs.rows
            it.hintColor = host.style.labelColor
            it.framed = editing
            it.requestLayout()
        }
        indicator.count = layout.pageCount
        indicator.main = layout.mainPage
        if (keep != workspace.current || workspace.pos > layout.pageCount - 1 && !workspace.loop) workspace.goTo(keep, false)
        workspace.onScrollRefresh()
        workspace.requestLayout()
        dock.requestLayout()
    }

    private fun Workspace.onScrollRefresh() { pos = pos }

    private fun create(i: Item): View = when (i.kind) {
        Kind.CLOCK -> ClockView(host, host.style, host::openClock, host::openCalendar)
        Kind.WIDGET -> widgetView(i)
        else -> IconView(host, host.style).apply { setOnClickListener { host.click(tag as Item, this) } }
    }.apply { setOnLongClickListener { host.longPress(this, tag as Item, false, host.root); true } }

    private fun widgetView(i: Item): View {
        val info = host.widgets.getAppWidgetInfo(i.widgetId)
        if (info == null) return host.label(host.getString(R.string.widget_missing), 13f, host.style.labelColor).apply {
            gravity = Gravity.CENTER
            isClickable = true
            background = rounded(0x33000000, dp(16f).toFloat())
        }
        return host.widgetHost.createView(host.applicationContext, i.widgetId, info).apply {
            addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) tellSize(v as AppWidgetHostView, r - l, b - t) }
        }
    }

    private fun tellSize(v: AppWidgetHostView, w: Int, h: Int) {
        if (w == 0 || h == 0) return
        val d = resources.displayMetrics.density
        v.updateAppWidgetSize(Bundle(), listOf(SizeF(w / d, h / d)))
    }

    fun forgetWidget(id: Int) {
        views.values.removeAll { it is AppWidgetHostView && it.appWidgetId == id }
    }

    fun forgetAll() = views.clear()
    val dockCells get() = dock

    /** Aktualisiert Icons, Namen und Zähler, ohne die Seiten neu aufzubauen. */
    fun refresh() = views.values.forEach { v -> if (v is IconView) host.bind(v, v.tag as Item) }

    fun showAll() = views.values.forEach { it.visibility = VISIBLE }

    fun spanFor(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val cell = workspace.cells.firstOrNull() ?: return 2 to 2
        val cols = host.prefs.cols
        val rows = host.prefs.rows
        val w = if (info.targetCellWidth > 0) info.targetCellWidth else ceil(info.minWidth / cell.cellW.coerceAtLeast(1f)).toInt()
        val h = if (info.targetCellHeight > 0) info.targetCellHeight else ceil(info.minHeight / cell.cellH.coerceAtLeast(1f)).toInt()
        return w.coerceIn(1, cols) to h.coerceIn(1, rows)
    }

    // --- Bearbeiten ---------------------------------------------------------------------

    fun setEditing(on: Boolean) {
        editing = on
        workspace.plain = on
        val s = if (on) 0.78f else 1f
        workspace.pivotX = width / 2f
        workspace.pivotY = 0f
        workspace.animate().scaleX(s).scaleY(s).setDuration(260).setInterpolator(EASE).start()
        for (v in listOf(dock, searchBar)) v.animate().alpha(if (on) 0f else 1f).setDuration(180).start()
        dock.visibility = if (on) INVISIBLE else VISIBLE
        searchBar.visibility = if (!host.prefs.searchBar) GONE else if (on) INVISIBLE else VISIBLE
        workspace.cells.forEach { it.framed = on }
    }

    /** Beim Ziehen liegen „Entfernen“ und „Deinstallieren“ über der Suchleiste. */
    fun hideSearch(on: Boolean) {
        if (!editing && !host.prefs.searchLow) searchBar.animate().alpha(if (on) 0f else 1f).setDuration(150).start()
    }

    // --- Gesten --------------------------------------------------------------------------

    private enum class Mode { NONE, PAGE, DONE, FAN }

    private val slop = ViewConfiguration.get(host).scaledTouchSlop
    private val trigger = dp(48f)
    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var secondY = 0f
    private var twoFingers = false
    private var verticalOk = true
    private var corner = 0
    private var fanFrom = 0f
    private var fanTo = 90f
    /** Der Finger zieht schon den Fächer auf, ist aber noch nicht weit genug. Loslassen darf dann kein Icon mehr öffnen. */
    private var pulling = false
    private var tracker: VelocityTracker? = null

    private val taps = GestureDetector(host, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!editing) host.gesture(Gesture.DOUBLE_TAP)
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            if (mode != Mode.NONE || twoFingers) return
            if (editing) return
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            mode = Mode.DONE
            host.perform(host.prefs.gesture(Gesture.LONG_PRESS))
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (editing) host.leaveEdit()
            return true
        }
    })

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(ev)
            MotionEvent.ACTION_POINTER_DOWN -> second(ev)
            MotionEvent.ACTION_MOVE -> decide(ev)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> end()
        }
        tracker?.addMovement(ev)
        return mode != Mode.NONE || pulling
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        tracker?.addMovement(ev)
        if (mode == Mode.NONE && !pulling) taps.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> second(ev)
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE) {
                    decide(ev)
                    if (mode != Mode.NONE || pulling) {
                        val c = MotionEvent.obtain(ev)
                        c.action = MotionEvent.ACTION_CANCEL
                        taps.onTouchEvent(c)
                        c.recycle()
                    }
                }
                if (mode == Mode.PAGE) workspace.dragBy((ev.x - downX) / workspace.scaleX)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (mode == Mode.PAGE) {
                    tracker?.computeCurrentVelocity(1000)
                    workspace.endDrag(if (ev.actionMasked == MotionEvent.ACTION_UP) tracker?.xVelocity ?: 0f else 0f)
                }
                end()
            }
        }
        return true
    }

    private fun begin(ev: MotionEvent) {
        mode = Mode.NONE
        pulling = false
        twoFingers = false
        downX = ev.x
        downY = ev.y
        tracker?.recycle()
        tracker = VelocityTracker.obtain()
        verticalOk = !scrollsVertically(workspace, ev.x - left - workspace.left, ev.y - workspace.top)
        val zone = dp(host.prefs.fanArea)
        val up = (height - host.fanBase - ev.y).coerceAtLeast(0f)
        corner = when {
            !host.prefs.fan || editing -> 0
            Fan.radiusOf(ev.x, up) < zone -> -1
            Fan.radiusOf(width - ev.x, up) < zone -> 1
            else -> 0
        }
        // Direkt am Rand ist fast jede Richtung gemeint, weiter innen liegen auch Seitenwechsel und App-Übersicht nahe
        val atEdge = minOf(ev.x, width - ev.x) < dp(40)
        fanFrom = if (atEdge) 12f else 24f
        fanTo = if (atEdge) 82f else 66f
    }

    private fun second(ev: MotionEvent) {
        if (mode != Mode.NONE || ev.pointerCount != 2) return
        twoFingers = true
        downY = ev.getY(0)
        secondY = ev.getY(1)
    }

    private fun decide(ev: MotionEvent) {
        if (mode != Mode.NONE) return
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (twoFingers) {
            if (ev.pointerCount >= 2 && host.prefs.twoFinger && !editing && dy < -trigger && ev.getY(1) - secondY < -trigger) {
                mode = Mode.DONE
                host.perform(Actions.HIDDEN)
            }
            return
        }
        if (corner != 0) {
            val angle = Fan.angleOf(-corner * dx, -dy)
            val far = Fan.radiusOf(dx, dy)
            if (angle in fanFrom..fanTo) {
                if (far < maxOf(slop, dp(host.prefs.fanTravel))) {
                    if (far > slop) pulling = true
                    return
                }
                mode = Mode.DONE
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                host.overlays.show(FanOverlay(host, corner < 0))
                return
            }
            if (far < 3 * slop) return
        }
        if (abs(dx) > slop && (abs(dx) > abs(dy) * 1.2f || corner != 0 && abs(dx) > abs(dy))) {
            mode = Mode.PAGE
            downX = ev.x
            workspace.beginDrag()
            return
        }
        if (!editing && verticalOk && abs(dy) > trigger && abs(dy) > abs(dx) * 1.5f) {
            mode = Mode.DONE
            host.gesture(if (dy < 0) Gesture.UP else Gesture.DOWN)
        }
    }

    private fun end() {
        tracker?.recycle()
        tracker = null
        if (mode != Mode.DONE) mode = Mode.NONE
        pulling = false
    }

    // --- Ablegen ---------------------------------------------------------------------------

    private var hoverIcon: IconView? = null
    /** Streifen links und rechts, solange etwas gezogen wird. */
    val edges = EdgeHints(host)
    private var flipDirection = 0
    /** Beim Ziehen am Rand entstandene Seite. Bleibt sie leer, verschwindet sie danach wieder. */
    private var fresh = -1
    /** Wer am Rand anfasst, will nicht sofort blättern. Der Finger muss den Rand erst verlassen oder weiter hinaus. */
    private var startEdge = 0
    private var startX = 0f

    private fun edgeKind(direction: Int): EdgeHints.Kind {
        val l = host.layout
        val last = l.pageCount - 1
        val at = workspace.current
        return when {
            direction < 0 -> if (at > 0 || workspace.loop && last > 0) EdgeHints.Kind.PAGE else EdgeHints.Kind.NONE
            at < last -> EdgeHints.Kind.PAGE
            l.on(last).isNotEmpty() && l.pageCount < 30 -> EdgeHints.Kind.NEW
            workspace.loop && last > 0 -> EdgeHints.Kind.PAGE
            else -> EdgeHints.Kind.NONE
        }
    }

    private fun zoneOf(x: Float): Int {
        // Im Bearbeitungsmodus ist die Seite schmaler, da zählt der ganze freie Streifen daneben
        val zone = if (editing) width * (1 - workspace.scaleX) / 2 else dp(36f).toFloat()
        return if (x < zone) -1 else if (x > width - zone) 1 else 0
    }

    fun beginEdges(x: Float) {
        startX = x
        startEdge = zoneOf(x)
        fresh = -1
        edges.reset()
        edges.show(edgeKind(-1), edgeKind(1))
    }

    /** [finger] zählt, nicht die Mitte des Icons. So ist der Rand überall gleich gut zu treffen. */
    fun edge(finger: Float) {
        var dir = zoneOf(finger)
        if (startEdge != 0) {
            if (dir == startEdge && (finger - startX) * startEdge < dp(10)) dir = 0 else startEdge = 0
        }
        if (dir != 0 && edgeKind(dir) == EdgeHints.Kind.NONE) dir = 0
        if (dir == flipDirection) return
        flipDirection = dir
        removeCallbacks(flip)
        edges.activate(dir, FLIP_FIRST)
        if (dir != 0) {
            edges.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            postDelayed(flip, FLIP_FIRST)
        }
    }

    private val flip = object : Runnable {
        override fun run() {
            val dir = flipDirection
            if (dir == 0) return
            when (edgeKind(dir)) {
                EdgeHints.Kind.NONE -> return
                EdgeHints.Kind.NEW -> {
                    host.layout.pageCount++
                    fresh = host.layout.pageCount - 1
                    rebuildPagesOnly()
                    workspace.step(1)
                }
                EdgeHints.Kind.PAGE -> workspace.step(dir)
            }
            edges.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            // Erst nach dem Blättern ist klar, was auf der neuen Seite links und rechts liegt
            postDelayed({
                if (host.drag.active) {
                    edges.show(edgeKind(-1), edgeKind(1))
                    if (flipDirection == dir) {
                        if (edgeKind(dir) == EdgeHints.Kind.NONE) edges.activate(0, 0) else edges.activate(dir, FLIP_NEXT)
                    }
                }
            }, 380)
            postDelayed(this, 380 + FLIP_NEXT)
        }
    }

    /** Nach dem Ziehen: Eine neu entstandene, aber leer gebliebene Seite geht wieder. Eigene leere Seiten bleiben. */
    private fun dropFreshPage() {
        val l = host.layout
        val f = fresh
        fresh = -1
        if (f <= 0 || f != l.pageCount - 1 || l.on(f).isNotEmpty() || f == l.mainPage) return
        if (workspace.current == f) workspace.goTo(f - 1, false)
        l.removePage(f)
    }

    fun endEdges() {
        flipDirection = 0
        removeCallbacks(flip)
        edges.removeSelf()
        if (fresh >= 0) {
            val before = host.layout.pageCount
            dropFreshPage()
            if (host.layout.pageCount != before) host.changed()
        }
    }

    private fun rebuildPagesOnly() {
        workspace.addView(CellLayout(host, host.prefs.cols, host.prefs.rows).apply { setPadding(dp(8), dp(4), dp(8), dp(4)); hintColor = host.style.labelColor; framed = editing })
        indicator.count = host.layout.pageCount
    }

    private class Spot(val cells: CellLayout, val page: Int, val x: Int, val y: Int, val onto: Item?)

    /** Übersetzt Bildschirmkoordinaten in eine Zelle. [onto]: Icon, mit dem ein Ordner entstehen würde. */
    private fun locate(i: Item, px: Float, py: Float): Spot? {
        val single = i.w == 1 && i.h == 1
        val foldable = i.kind == Kind.APP || i.kind == Kind.SHORTCUT || i.kind == Kind.LEGACY_SHORTCUT || i.kind == Kind.ACTION
        val inDock = dock.visibility == VISIBLE && py > dock.top + column.top
        if (inDock && !single) return null
        val cells = if (inDock) dock else workspace.cells.getOrNull(workspace.current) ?: return null
        val s = if (inDock) 1f else workspace.scaleX
        val lx = if (inDock) px else width / 2f + (px - width / 2f) / s
        val ly = if (inDock) py - dock.top else (py - workspace.top) / s
        val (cx, cy) = cells.cellFor(lx, ly, i.w, i.h)
        val page = if (inDock) Item.DOCK else workspace.current
        val under = host.layout.on(page).firstOrNull { it !== i && cx >= it.x && cx < it.x + it.w && cy >= it.y && cy < it.y + it.h }
        var onto: Item? = null
        if (single && foldable && under != null && under.w == 1 && under.h == 1 && under.kind != Kind.CLOCK && under.kind != Kind.WIDGET) {
            val r = cells.rectOf(cx, cy, 1, 1)
            if (abs(lx - r.centerX()) < r.width() * 0.26f && abs(ly - r.centerY()) < r.height() * 0.3f) onto = under
        }
        return Spot(cells, page, cx, cy, onto)
    }

    override fun hover(item: Item, x: Float, y: Float): Boolean {
        val s = locate(item, x, y)
        for (c in workspace.cells + dock) c.showHint(if (s != null && s.onto == null && c === s.cells) c.rectOf(s.x, s.y, item.w, item.h) else null)
        val icon = s?.onto?.let { s.cells.viewFor(it) as? IconView }
        if (icon !== hoverIcon) {
            hoverIcon?.folderTarget = false
            icon?.folderTarget = true
            icon?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            hoverIcon = icon
        }
        return true
    }

    override fun leave() {
        flipDirection = 0
        removeCallbacks(flip)
        edges.activate(0, 0)
        for (c in workspace.cells + dock) c.showHint(null)
        hoverIcon?.folderTarget = false
        hoverIcon = null
    }

    override fun drop(item: Item, x: Float, y: Float): RectF? {
        val layout = host.layout
        val s = locate(item, x, y)
        var done = false
        if (s != null) {
            if (s.onto != null) {
                layout.detach(item)
                val folder = if (s.onto.kind == Kind.FOLDER) s.onto else layout.newItem(Kind.FOLDER).also { f ->
                    f.place(s.onto.page, s.onto.x, s.onto.y)
                    layout.items -= s.onto
                    s.onto.page = Item.IN_FOLDER
                    f.children += s.onto
                    layout.items += f
                }
                item.page = Item.IN_FOLDER
                folder.children += item
                done = true
            } else {
                val grid = Grid(s.cells.cols, s.cells.rows, layout.on(s.page).filter { it !== item })
                val moves = grid.makeRoom(s.x, s.y, item.w, item.h)
                if (moves != null) {
                    moves.forEach { (i, at) -> i.x = at.first; i.y = at.second }
                    layout.detach(item)
                    item.place(s.page, s.x, s.y)
                    layout.items += item
                    done = true
                }
            }
        }
        if (!done) host.toast(R.string.no_room)
        layout.collapseFolders()
        dropFreshPage()
        host.changed()
        if (!done || s == null) return null
        val at = if (s.onto != null) s.onto.let { o -> layout.folderOf(o) ?: o } else item
        val r = s.cells.rectOf(at.x, at.y, at.w, at.h)
        if (s.cells === dock) r.offset(0f, dock.top.toFloat()) else {
            val k = workspace.scaleX
            r.set(width / 2f + (r.left - width / 2f) * k, r.top * k + workspace.top, width / 2f + (r.right - width / 2f) * k, r.bottom * k + workspace.top)
        }
        // Bis das schwebende Icon ankommt, bleibt der Platz leer
        if (s.onto == null) s.cells.viewFor(item)?.visibility = INVISIBLE
        return r
    }

    private companion object {
        const val FLIP_FIRST = 420L
        const val FLIP_NEXT = 650L
    }
}

/** Suchleiste auf dem Startbildschirm. */
@SuppressLint("ViewConstructor")
class SearchBar(private val host: Launcher) : LinearLayout(host) {
    private val icon = host.glyph(R.drawable.ic_search, 0)
    private val text = host.label(host.getString(R.string.search_hint), 15f, 0)
    private val pad = host.glyph(R.drawable.ic_dialpad, 0).apply {
        contentDescription = host.getString(R.string.t9)
        val p = dp(12)
        setPadding(p, p, p, p)
        setOnClickListener { host.perform(Actions.T9) }
    }

    var t9 = false
        set(v) { field = v; pad.visibility = if (v) VISIBLE else GONE }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(icon, LayoutParams(dp(22), dp(22)).apply { marginStart = dp(16); marginEnd = dp(12) })
        addView(text, weight())
        addView(pad, LayoutParams(dp(48), dp(48)))
        t9 = false
        contentDescription = host.getString(R.string.search)
        setOnClickListener { host.perform(Actions.SEARCH) }
    }

    fun restyle() {
        val c = host.style.labelColor
        val light = c != android.graphics.Color.WHITE
        val r = dp(24f).toFloat()
        background = ripple(rounded(if (light) android.graphics.Color.WHITE.alpha(0.55f) else android.graphics.Color.BLACK.alpha(0.28f), r), c.alpha(0.2f), r)
        icon.imageTintList = android.content.res.ColorStateList.valueOf(c)
        pad.imageTintList = android.content.res.ColorStateList.valueOf(c)
        text.setTextColor(c.alpha(0.85f))
    }
}
