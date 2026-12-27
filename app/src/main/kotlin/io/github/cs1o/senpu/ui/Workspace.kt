// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.content.Context
import kotlin.math.abs

/** Die Seiten des Startbildschirms mit Übergangseffekt. */
class Workspace(context: Context) : Pager(context) {
    var effect = Effect.CLASSIC
        set(v) { field = v; active = if (v == Effect.RANDOM) Effect.CLASSIC else v; onScroll() }
    private var active = Effect.CLASSIC
    /** Im Bearbeitungsmodus stören Effekte nur. */
    var plain = false
        set(v) { field = v; onScroll() }
    private val x = Xform()

    init {
        clipChildren = false
        clipToPadding = false
    }

    val cells: List<CellLayout> get() = pages.filterIsInstance<CellLayout>()

    override fun beginDrag() {
        super.beginDrag()
        if (effect == Effect.RANDOM && pos == Math.round(pos).toFloat()) {
            active = Effect.entries.filter { it != Effect.RANDOM && it != active }.random()
        }
    }

    override fun onScroll() {
        val e = if (plain) Effect.CLASSIC else active
        val resting = pos == Math.round(pos).toFloat()
        val far = 20000 * resources.displayMetrics.density
        for (i in 0 until childCount) {
            val v = getChildAt(i) as? CellLayout ?: continue
            val d = delta(i)
            // Auch Seiten, die gerade aus dem Bild sind, müssen zurück. Sonst fehlen beim nächsten Besuch die Icons.
            if (v.bent && (resting || !e.perIcon)) straighten(v)
            val near = abs(d) < 1f || (plain && abs(d) < 1.6f)
            v.visibility = if (near) VISIBLE else INVISIBLE
            if (!near) continue
            e.page(d, x.reset())
            v.cameraDistance = far
            v.translationX = x.tx * width
            v.translationY = x.ty * height
            v.pivotX = x.pivotX * width
            v.pivotY = x.pivotY * height
            v.scaleX = x.sx
            v.scaleY = x.sy
            v.rotation = x.rot
            v.rotationX = x.rotX
            v.rotationY = x.rotY
            v.alpha = x.alpha.coerceIn(0f, 1f)
            // Links liegende Seiten decken rechts liegende ab, das braucht der Stapel
            v.translationZ = if (e == Effect.STACK) -d else 0f
            if (e.perIcon && !resting) icons(v, d, e, far)
        }
        onPosition?.invoke(pos)
    }

    private fun icons(page: CellLayout, d: Float, e: Effect, far: Float) {
        if (width == 0 || height == 0) return
        page.bent = true
        for (n in 0 until page.childCount) {
            val v = page.getChildAt(n)
            val cx = (v.left + v.width / 2f) / width
            val cy = (v.top + v.height / 2f) / height
            e.icon(d, cx, cy, n, page.cols, page.rows, x.reset())
            v.cameraDistance = far / 4
            v.translationX = x.tx * width
            v.translationY = x.ty * height
            v.scaleX = x.sx
            v.scaleY = x.sy
            v.rotationY = x.rotY
            v.alpha = x.alpha.coerceIn(0f, 1f)
        }
    }

    private fun straighten(page: CellLayout) {
        page.bent = false
        for (n in 0 until page.childCount) page.getChildAt(n).apply {
            translationX = 0f; translationY = 0f; scaleX = 1f; scaleY = 1f; rotationY = 0f; alpha = 1f
        }
    }
}
