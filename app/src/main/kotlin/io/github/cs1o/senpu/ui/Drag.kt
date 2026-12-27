// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.annotation.SuppressLint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.overlay.IconMenu
import kotlin.math.abs
import kotlin.math.hypot

/** Nimmt gezogene Einträge an. Koordinaten beziehen sich auf den ganzen Bildschirm der App. */
interface DropTarget {
    /** Liefert false, wenn der Finger das Ziel verlassen hat. */
    fun hover(item: Item, x: Float, y: Float): Boolean
    fun leave()
    /** Liefert den Zielbereich für die Schlussanimation oder null, wenn nichts passiert ist. */
    fun drop(item: Item, x: Float, y: Float): RectF?
}

/**
 * Oberste Ebene eines Fensters. Sobald ein Icon angehoben ist, gehen alle Berührungen
 * an [Drag] und nicht mehr an die Ansichten darunter.
 */
@SuppressLint("ViewConstructor")
class TouchRoot(private val host: Launcher, private val drag: Drag) : FrameLayout(host) {
    var menu: IconMenu? = null
        private set
    private var stolen = false
    var lastX = 0f
        private set
    var lastY = 0f
        private set

    init {
        clipChildren = false
    }

    fun openMenu(m: IconMenu) {
        closeMenu()
        menu = m
        addView(m, LayoutParams(MATCH, MATCH))
    }

    fun closeMenu() {
        val m = menu ?: return
        menu = null
        m.dismiss()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastX = ev.x
        lastY = ev.y
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) stolen = false
        if (drag.waiting && drag.root === this) {
            if (!stolen) {
                stolen = true
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            drag.touch(ev)
            return true
        }
        // Der Rest einer Geste, die mit Ziehen begann, geht niemanden mehr etwas an
        if (stolen) return true
        return super.dispatchTouchEvent(ev)
    }
}

/** Ziehen und Ablegen von Icons, Ordnern und Widgets. */
class Drag(private val host: Launcher) {
    var root: TouchRoot? = null
        private set
    /** Icon ist angehoben, Finger liegt noch still oder bewegt sich schon. */
    var waiting = false
        private set
    var active = false
        private set
    private var item: Item? = null
    private var source: View? = null
    private var isNew = false
    private var float: ImageView? = null
    private var zones: DropZones? = null
    private var startX = 0f
    private var startY = 0f
    private var grabX = 0f
    private var grabY = 0f
    /** Zuerst gefragtes Ziel, zum Beispiel ein offener Ordner. */
    var firstTarget: DropTarget? = null
    private var target: DropTarget? = null
    private val slop = ViewConfiguration.get(host).scaledTouchSlop

    fun arm(v: View, i: Item, new: Boolean, r: TouchRoot) {
        if (waiting) return
        waiting = true
        root = r
        item = i
        source = v
        isNew = new
        startX = r.lastX
        startY = r.lastY
    }

    fun touch(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!active && hypot(ev.x - startX, ev.y - startY) > slop) begin()
                if (active) move(ev.x, ev.y)
            }
            MotionEvent.ACTION_UP -> if (active) finish(ev.x, ev.y) else clear()
            MotionEvent.ACTION_CANCEL -> cancel()
        }
    }

    private fun begin() {
        val v = source ?: return
        val i = item ?: return
        val r = root ?: return
        active = true
        r.closeMenu()
        val at = place(v)
        grabX = startX - at.centerX()
        grabY = startY - at.centerY()
        val image = ImageView(host)
        image.setImageBitmap(if (v is IconView) v.snapshot() else picture(v))
        image.elevation = host.dp(8f).toFloat()
        float = image
        r.addView(image, FrameLayout.LayoutParams(v.width, v.height, Gravity.TOP or Gravity.START))
        image.x = at.left
        image.y = at.top
        image.animate().scaleX(1.08f).scaleY(1.08f).setDuration(150).start()
        if (!isNew) v.visibility = View.INVISIBLE
        val canUninstall = i.kind == Kind.APP && host.apps.find(i.target)?.let { it.info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0 } == true
        zones = DropZones(host, !isNew, canUninstall).also { r.addView(it, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP)) }
        host.home.hideSearch(true)
        host.home.beginEdges(startX)
        r.addView(host.home.edges.apply { removeSelf() }, FrameLayout.LayoutParams(MATCH, MATCH))
        image.bringToFront()
        if (firstTarget == null) host.overlays.stepAside()
    }

    private fun place(v: View): RectF {
        val a = IntArray(2)
        val b = IntArray(2)
        v.getLocationInWindow(a)
        root!!.getLocationInWindow(b)
        val x = (a[0] - b[0]).toFloat()
        val y = (a[1] - b[1]).toFloat()
        return RectF(x, y, x + v.width, y + v.height)
    }

    private fun picture(v: View): android.graphics.Bitmap {
        val b = android.graphics.Bitmap.createBitmap(maxOf(1, v.width), maxOf(1, v.height), android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        return b
    }

    private fun move(x: Float, y: Float) {
        val i = item ?: return
        val f = float ?: return
        val cx = x - grabX
        val cy = y - grabY
        f.x = cx - f.width / 2f
        f.y = cy - f.height / 2f
        if (zones?.hover(x, y) == true) {
            target?.leave()
            target = null
            return
        }
        firstTarget?.let { t ->
            if (t.hover(i, cx, cy)) {
                target = t
                return
            }
            t.leave()
            firstTarget = null
            host.overlays.stepAside()
        }
        target = host.home
        host.home.hover(i, cx, cy)
        host.home.edge(x)
    }

    private fun finish(x: Float, y: Float) {
        val i = item!!
        val f = float!!
        val zone = zones?.hit(x, y)
        val end: RectF?
        when (zone) {
            DropZones.REMOVE -> {
                if (!isNew) host.remove(i)
                end = null
            }
            DropZones.UNINSTALL -> {
                host.uninstall(i.target.substringBefore('/'))
                end = null
            }
            else -> end = target?.drop(i, x - grabX, y - grabY)
        }
        target?.leave()
        root?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val view = source
        val done = {
            f.removeSelf()
            view?.visibility = View.VISIBLE
            host.home.showAll()
            host.overlays.finishDrag()
        }
        if (end != null) {
            f.animate().x(end.centerX() - f.width / 2f).y(end.centerY() - f.height / 2f).scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(EASE_OUT).withEndAction(done).start()
            // Falls die Animation durch Bildschirmsperre o. Ä. nie endet, räumt clear() trotzdem auf
        } else {
            f.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f).setDuration(140).withEndAction(done).start()
        }
        float = null
        clear()
    }

    fun cancel() {
        if (!waiting) return
        val wasActive = active
        target?.leave()
        source?.visibility = View.VISIBLE
        clear()
        if (wasActive) {
            host.home.rebuild()
            host.overlays.finishDrag()
        }
    }

    private fun clear() {
        zones?.let {
            it.leave()
            host.home.hideSearch(false)
            host.home.endEdges()
        }
        zones = null
        float?.removeSelf()
        float = null
        waiting = false
        active = false
        item = null
        source = null
        target = null
        firstTarget = null
    }
}

/** Leiste oben zum Entfernen und Deinstallieren. */
private class DropZones(host: Launcher, remove: Boolean, uninstall: Boolean) : FrameLayout(host) {
    private val zones = ArrayList<Pair<Int, TextView>>()
    private val palette = host.palette

    init {
        val row = host.row()
        fun zone(id: Int, text: Int, icon: Int) {
            val t = host.label(host.getString(text), 14f, palette.text, true).apply {
                gravity = Gravity.CENTER
                val d = host.getDrawable(icon)!!.mutate()
                d.setTint(palette.text)
                d.setBounds(0, 0, dp(20), dp(20))
                setCompoundDrawables(d, null, null, null)
                compoundDrawablePadding = dp(8)
                setPadding(dp(18), dp(12), dp(18), dp(12))
                background = rounded(palette.card.alpha(0.94f), dp(24f).toFloat())
            }
            row.addView(t, android.widget.LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(6), 0, dp(6), 0) })
            zones += id to t
        }
        if (remove) zone(REMOVE, R.string.remove, R.drawable.ic_close)
        if (uninstall) zone(UNINSTALL, R.string.uninstall, R.drawable.ic_delete)
        addView(row, LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL))
        setPadding(0, host.insets.top + dp(8), 0, 0)
        alpha = 0f
        translationY = -dp(40f).toFloat()
        animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(EASE_OUT).start()
    }

    fun hit(x: Float, y: Float): Int? {
        val a = IntArray(2)
        val b = IntArray(2)
        getLocationInWindow(b)
        for ((id, v) in zones) {
            v.getLocationInWindow(a)
            val l = (a[0] - b[0]).toFloat()
            val pad = dp(10)
            if (x > l - pad / 2 && x < l + v.width + pad / 2 && y < paddingTop + v.height + pad) return id
        }
        return null
    }

    private var over: Int? = null

    fun hover(x: Float, y: Float): Boolean {
        val now = hit(x, y)
        if (now != over) {
            over = now
            for ((id, v) in zones) {
                val on = id == now
                v.background = if (on) palette.primary(dp(24f).toFloat()) else rounded(palette.card.alpha(0.94f), dp(24f).toFloat())
                v.setTextColor(if (on) palette.onPrimary else palette.text)
                v.compoundDrawables[0]?.setTint(if (on) palette.onPrimary else palette.text)
            }
            if (now != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        return now != null
    }

    fun leave() {
        animate().alpha(0f).translationY(-dp(40f).toFloat()).setDuration(150).withEndAction { removeSelf() }.start()
    }

    companion object {
        const val REMOVE = 1
        const val UNINSTALL = 2
    }
}
