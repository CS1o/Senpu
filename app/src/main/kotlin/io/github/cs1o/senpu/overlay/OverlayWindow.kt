// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.ui.EASE_OUT
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.TouchRoot
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.dp

/** Eine Ebene über dem Startbildschirm. */
@SuppressLint("ViewConstructor")
abstract class Overlay(val host: Launcher) : FrameLayout(host) {
    protected val p = host.palette
    /** Wie stark der Hintergrund abdunkelt. */
    open val dim = 0.35f
    /** Dunkle Symbole in der Statusleiste, wenn die Ebene hell ist. */
    open val lightBars = false

    init {
        isClickable = true
    }

    open fun enter() {
        alpha = 0f
        animate().alpha(1f).setDuration(180).start()
    }

    open fun exit(end: () -> Unit) {
        animate().alpha(0f).setDuration(140).withEndAction(end).start()
    }

    /** Apps, Icons oder Zähler haben sich geändert. */
    open fun refresh() {}
    open fun onInsets(i: Rect, keyboard: Int) = setPadding(i.left, i.top, i.right, maxOf(i.bottom, keyboard))
    /** true, wenn die Ebene „Zurück“ selbst verbraucht. */
    open fun back() = false
    fun close() = host.overlays.close(this)
}

/**
 * Eigenes Fenster für alle Ebenen. Nur so kann Android das Hintergrundbild samt Icons
 * dahinter weichzeichnen.
 */
class OverlayWindow(private val host: Launcher) {
    private var dialog: Dialog? = null
    var root: TouchRoot? = null
        private set
    private val stack = ArrayList<Overlay>()
    private var shade = 0f
    private var shadeAnimator: ValueAnimator? = null
    private var aside = false
    private val insets = Rect()
    private var keyboard = 0

    val isEmpty get() = stack.isEmpty()
    val top: Overlay? get() = stack.lastOrNull()
    val blurs get() = host.prefs.folderBlur && host.windowManager.isCrossWindowBlurEnabled

    fun show(o: Overlay) {
        if (host.isFinishing || host.isDestroyed || host.drag.active) return
        val r = root ?: open()
        o.onInsets(insets, keyboard)
        stack.lastOrNull()?.let { under ->
            under.animate().cancel()
            under.animate().alpha(0f).setDuration(120).withEndAction { under.visibility = View.INVISIBLE }.start()
        }
        stack += o
        r.addView(o, FrameLayout.LayoutParams(MATCH, MATCH))
        o.enter()
        shadeTo(o.dim)
        bars(o)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun open(): TouchRoot {
        val r = TouchRoot(host, host.drag)
        insets.set(host.insets)
        keyboard = 0
        aside = false
        val d = object : Dialog(host, R.style.Overlay) {
            @Deprecated("Wird von Dialog auf allen Versionen aufgerufen")
            override fun onBackPressed() {
                this@OverlayWindow.back()
            }
        }
        d.setCanceledOnTouchOutside(false)
        val w = d.window!!
        w.setDecorFitsSystemWindows(false)
        w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.setContentView(r)
        w.setLayout(MATCH, MATCH)
        w.isNavigationBarContrastEnforced = false
        r.setOnApplyWindowInsetsListener { _, wi ->
            val i = wi.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insets.set(i.left, i.top, i.right, i.bottom)
            keyboard = wi.getInsets(WindowInsets.Type.ime()).bottom
            stack.forEach { it.onInsets(insets, keyboard) }
            wi
        }
        dialog = d
        root = r
        d.show()
        return r
    }

    private fun bars(o: Overlay) = light(o.lightBars)

    private fun light(on: Boolean) {
        val both = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        dialog?.window?.insetsController?.setSystemBarsAppearance(if (on) both else 0, both)
    }

    private fun shadeTo(target: Float, end: (() -> Unit)? = null) {
        shadeAnimator?.cancel()
        val w = dialog?.window ?: return
        val r = root ?: return
        val blur = blurs
        val max = host.dp(32)
        shadeAnimator = ValueAnimator.ofFloat(shade, target).apply {
            duration = 220
            interpolator = EASE_OUT
            addUpdateListener {
                shade = it.animatedValue as Float
                r.setBackgroundColor(Color.BLACK.alpha(if (blur) shade * 0.7f else shade * 1.5f))
                if (blur) w.setBackgroundBlurRadius((max * (shade / 0.35f).coerceAtMost(1f)).toInt())
            }
            if (end != null) addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = end()
            })
            start()
        }
    }

    fun close(o: Overlay, animate: Boolean = true) {
        if (!stack.remove(o)) return
        root?.closeMenu()
        o.clearFocus()
        host.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(o.windowToken, 0)
        val r = root
        if (stack.isEmpty()) {
            if (animate) {
                o.exit { if (stack.isEmpty() && root === r) dismiss() else r?.removeView(o) }
                shadeTo(0f)
            } else dismiss()
        } else {
            if (animate) o.exit { r?.removeView(o) } else r?.removeView(o)
            stack.last().let { top ->
                top.animate().cancel()
                top.visibility = View.VISIBLE
                top.animate().alpha(1f).setDuration(160).start()
                shadeTo(top.dim)
                bars(top)
            }
        }
    }

    fun back(): Boolean {
        if (root?.menu != null) {
            root?.closeMenu()
            return true
        }
        val top = stack.lastOrNull() ?: return false
        if (!top.back()) close(top)
        return true
    }

    fun closeAll(animate: Boolean) {
        if (stack.isEmpty()) {
            if (!animate && !host.drag.active) dismiss()
            return
        }
        val top = stack.last()
        stack.dropLast(1).forEach { stack.remove(it); root?.removeView(it) }
        close(top, animate)
    }

    private fun dismiss() {
        shadeAnimator?.cancel()
        shadeAnimator = null
        shade = 0f
        aside = false
        stack.clear()
        val d = dialog
        dialog = null
        root = null
        try {
            d?.dismiss()
        } catch (_: IllegalArgumentException) {
            // Fenster war schon weg, weil die Activity gerade endet
        }
    }

    // --- Ziehen aus einer Ebene auf den Startbildschirm ------------------------------------

    /** Blendet alle Ebenen aus. Das Fenster bleibt, weil es noch die Berührung empfängt. */
    fun stepAside() {
        if (stack.isEmpty()) return
        aside = true
        stack.forEach { o -> o.animate().alpha(0f).setDuration(140).withEndAction { o.visibility = View.INVISIBLE }.start() }
        shadeTo(0f)
        light(!host.style.shadow)
    }

    fun finishDrag() {
        if (aside) dismiss()
    }

    fun refresh() = stack.toList().forEach { it.refresh() }
    fun destroy() = dismiss()
}
