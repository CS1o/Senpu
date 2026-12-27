// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.annotation.SuppressLint
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.screen.IconActivity
import io.github.cs1o.senpu.screen.SettingsActivity
import io.github.cs1o.senpu.screen.SettingsActivity.Companion.ownTask
import io.github.cs1o.senpu.ui.EASE_OUT
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.TouchRoot
import io.github.cs1o.senpu.ui.WRAP
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.glyph
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.removeSelf
import io.github.cs1o.senpu.ui.ripple
import io.github.cs1o.senpu.ui.rounded
import io.github.cs1o.senpu.ui.toast
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.weight

/** Menü beim langen Druck: Aktionen der App, darunter Aktionen des Launchers. */
@SuppressLint("ViewConstructor")
class IconMenu(private val host: Launcher, private val root: TouchRoot, anchor: View, private val item: Item, isNew: Boolean) : FrameLayout(host) {
    private val p = host.palette
    private val list = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private val card = ScrollView(host).apply {
        background = rounded(p.card, dp(24f).toFloat())
        elevation = dp(12f).toFloat()
        clipToOutline = true
        isVerticalScrollBarEnabled = false
        addView(list)
    }
    private val app = if (item.kind == Kind.APP) host.apps.find(item.target) else null

    init {
        setOnClickListener { root.closeMenu() }
        list.setPadding(0, dp(8), 0, dp(8))
        app?.let { a ->
            val shortcuts = host.shortcutsFor(a.pkg)
            shortcuts.forEach { addShortcut(it) }
            if (shortcuts.isNotEmpty()) list.addView(View(host).apply { setBackgroundColor(p.text.alpha(0.1f)) }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { setMargins(dp(16), dp(6), dp(16), dp(6)) })
        }
        when (item.kind) {
            Kind.APP -> app?.let { a ->
                entry(R.drawable.ic_info, R.string.app_info) { host.appInfo(a.component) }
                entry(R.drawable.ic_edit, R.string.rename) { host.rename(item) }
                entry(R.drawable.ic_image, R.string.change_icon) { host.startActivity(IconActivity.intent(host, a.key)) }
                if (a.key in host.prefs.hidden) entry(R.drawable.ic_eye, R.string.unhide) { host.prefs.hidden = host.prefs.hidden - a.key; host.changed() }
                else entry(R.drawable.ic_eye_off, R.string.hide) { host.hide(a) }
                if (isNew) entry(R.drawable.ic_home, R.string.to_home) { host.addToHome(item); host.toast(R.string.added) }
            }
            Kind.FOLDER -> {
                entry(R.drawable.ic_edit, R.string.rename) { host.rename(item) }
                entry(R.drawable.ic_layers, R.string.dissolve) { FolderOverlay.dissolve(host, item) }
            }
            Kind.WIDGET, Kind.CLOCK -> {
                if (item.kind == Kind.CLOCK) entry(R.drawable.ic_edit, R.string.clock_look) { host.startActivity(SettingsActivity.page(host, SettingsActivity.CLOCK).ownTask()) }
                entry(R.drawable.ic_resize, R.string.resize) { root.addView(ResizeFrame(host, item), LayoutParams(MATCH, MATCH)) }
                val info = if (item.kind == Kind.WIDGET) host.widgets.getAppWidgetInfo(item.widgetId) else null
                if (info?.configure != null && info.widgetFeatures and android.appwidget.AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0) {
                    entry(R.drawable.ic_settings, R.string.configure) { host.guarded { host.widgetHost.startAppWidgetConfigureActivityForResult(host, item.widgetId, 0, 0, null) } }
                }
            }
            else -> {}
        }
        if (!isNew && !host.prefs.locked) entry(R.drawable.ic_close, R.string.remove) { host.remove(item) }
        app?.let { a ->
            if (a.info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0) entry(R.drawable.ic_delete, R.string.uninstall) { host.uninstall(a.pkg) }
        }
        addView(card, LayoutParams(dp(232), WRAP))
        position(anchor)
    }

    private fun addShortcut(s: ShortcutInfo) {
        val icon: Drawable? = try {
            host.apps.launcherApps.getShortcutIconDrawable(s, resources.displayMetrics.densityDpi)
        } catch (_: RuntimeException) {
            null
        }
        val v = ImageView(host).apply { setImageDrawable(icon) }
        val r = line(v, (s.shortLabel ?: s.longLabel ?: "").toString()) {
            host.guarded { host.apps.launcherApps.startShortcut(s, null, null) }
        }
        // Als eigenes Icon auf den Startbildschirm
        r.addView(host.glyph(R.drawable.ic_add, p.textDim).apply {
            contentDescription = host.getString(R.string.pin_shortcut)
            val m = dp(12)
            setPadding(m, m, m, m)
            setOnClickListener {
                root.closeMenu()
                host.guarded {
                    val pinned = (host.layout.items + host.layout.items.flatMap { it.children }).filter { it.kind == Kind.SHORTCUT && it.target == s.`package` }.map { it.extra }
                    host.apps.launcherApps.pinShortcuts(s.`package`, (pinned + s.id).distinct(), host.apps.user)
                    host.addShortcut(s)
                }
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun entry(icon: Int, text: Int, click: () -> Unit) = line(host.glyph(icon, p.textDim), host.getString(text), click)

    private fun line(icon: View, text: String, click: () -> Unit): LinearLayout {
        val r = host.row {
            minimumHeight = dp(48)
            setPadding(dp(16), 0, dp(4), 0)
            background = ripple(null, p.text.alpha(0.12f), 0f)
            addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(host.label(text, 15f, p.text).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }, weight().apply { marginStart = dp(14) })
            setOnClickListener {
                root.closeMenu()
                click()
            }
        }
        list.addView(r)
        return r
    }

    private fun position(anchor: View) {
        val a = IntArray(2)
        val b = IntArray(2)
        anchor.getLocationInWindow(a)
        root.getLocationInWindow(b)
        val x = a[0] - b[0]
        val y = a[1] - b[1]
        val top = host.insets.top + dp(8)
        val bottom = root.height - host.insets.bottom - dp(8)
        val w = dp(232)
        val above = y - top - dp(6)
        val below = bottom - (y + anchor.height) - dp(6)
        val up = above > below
        val room = maxOf(dp(120), if (up) above else below)
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(room, View.MeasureSpec.AT_MOST))
        val h = card.measuredHeight
        val left = (x + anchor.width / 2 - w / 2).coerceIn(dp(12), maxOf(dp(12), root.width - w - dp(12)))
        card.layoutParams = LayoutParams(w, h, Gravity.TOP or Gravity.START).apply {
            leftMargin = left
            topMargin = (if (up) y - h - dp(6) else y + anchor.height + dp(6)).coerceIn(top, maxOf(top, bottom - h))
        }
        card.pivotX = (x + anchor.width / 2 - left).toFloat()
        card.pivotY = if (up) h.toFloat() else 0f
        card.scaleX = 0.7f
        card.scaleY = 0.7f
        card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200).setInterpolator(EASE_OUT).start()
    }

    fun dismiss() {
        isClickable = false
        card.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(120).withEndAction { removeSelf() }.start()
    }
}

/** Rahmen mit Griffen, um ein Widget zu vergrößern oder zu verkleinern. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class ResizeFrame(private val host: Launcher, private val item: Item) : FrameLayout(host) {
    private val frame = View(host)
    private val ink = host.palette.accent
    private val cells = host.home.workspace.cells.getOrNull(item.page)
    private var x0 = item.x
    private var y0 = item.y
    private var x1 = item.x + item.w
    private var y1 = item.y + item.h
    private val handles = ArrayList<View>()

    init {
        tag = TAG
        setOnClickListener { finish() }
        frame.background = android.graphics.drawable.GradientDrawable().apply { setStroke(dp(3), ink); cornerRadius = dp(20f).toFloat(); setColor(ink.alpha(0.12f)) }
        addView(frame)
        for (side in 0..3) {
            val h = View(host).apply {
                background = android.graphics.drawable.InsetDrawable(rounded(ink, dp(12f).toFloat()), dp(12))
                contentDescription = host.getString(R.string.resize)
                setOnTouchListener { _, ev -> pull(side, ev); true }
            }
            handles += h
            addView(h, LayoutParams(dp(44), dp(44)))
        }
        post { arrange() }
    }

    private fun pull(side: Int, ev: android.view.MotionEvent) {
        val c = cells ?: return
        if (ev.actionMasked != android.view.MotionEvent.ACTION_MOVE) return
        val here = IntArray(2)
        c.getLocationInWindow(here)
        val top = IntArray(2)
        getLocationOnScreen(top)
        val gx = ((ev.rawX - top[0] - here[0] - c.paddingLeft) / c.cellW).let { Math.round(it) }
        val gy = ((ev.rawY - top[1] - here[1] - c.paddingTop) / c.cellH).let { Math.round(it) }
        val old = intArrayOf(x0, y0, x1, y1)
        when (side) {
            0 -> x0 = gx.coerceIn(0, x1 - 1)
            1 -> y0 = gy.coerceIn(0, y1 - 1)
            2 -> x1 = gx.coerceIn(x0 + 1, c.cols)
            3 -> y1 = gy.coerceIn(y0 + 1, c.rows)
        }
        val grid = io.github.cs1o.senpu.data.Grid(c.cols, c.rows, host.layout.on(item.page).filter { it !== item })
        if (!grid.isFree(x0, y0, x1 - x0, y1 - y0)) {
            x0 = old[0]; y0 = old[1]; x1 = old[2]; y1 = old[3]
            return
        }
        if (old[0] != x0 || old[1] != y0 || old[2] != x1 || old[3] != y1) {
            item.x = x0; item.y = y0; item.w = x1 - x0; item.h = y1 - y0
            c.requestLayout()
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            arrange()
        }
    }

    private fun arrange() {
        val c = cells ?: return finish()
        val here = IntArray(2)
        val me = IntArray(2)
        c.getLocationInWindow(here)
        getLocationInWindow(me)
        val r = c.rectOf(x0, y0, x1 - x0, y1 - y0)
        r.offset((here[0] - me[0]).toFloat(), (here[1] - me[1]).toFloat())
        frame.layoutParams = LayoutParams(r.width().toInt(), r.height().toInt())
        frame.x = r.left
        frame.y = r.top
        val half = dp(22)
        val at = listOf(r.left to r.centerY(), r.centerX() to r.top, r.right to r.centerY(), r.centerX() to r.bottom)
        handles.forEachIndexed { i, h -> h.x = at[i].first - half; h.y = at[i].second - half }
    }

    private fun finish() {
        (parent as? ViewGroup)?.removeView(this)
        host.changed()
    }

    companion object {
        const val TAG = "resize"
    }
}
