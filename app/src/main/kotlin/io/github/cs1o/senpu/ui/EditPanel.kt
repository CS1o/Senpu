// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.cs1o.senpu.ActionIcons
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.overlay.NewFolderOverlay
import io.github.cs1o.senpu.overlay.ShortcutPicker
import io.github.cs1o.senpu.screen.SettingsActivity.Companion.ownTask
import io.github.cs1o.senpu.screen.WallpaperActivity

/** Leiste im Bearbeitungsmodus: Seiten verwalten, Widgets, Verknüpfungen, Hintergrund und Effekte. */
@SuppressLint("ViewConstructor")
class EditPanel(private val host: Launcher, start: Int) : FrameLayout(host) {
    private val p = host.palette
    private val content = HorizontalScrollView(host).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        // Passt alles nebeneinander, gibt es auch nichts zu ziehen
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
    }
    private val tabs = ArrayList<TextView>()
    private val card = host.column()
    private val mainButton = host.iconButton(R.drawable.ic_home, R.string.make_main, p.text) { makeMain() }
    private val removeButton = host.iconButton(R.drawable.ic_delete, R.string.delete_page, p.text) { deletePage() }

    init {
        layoutParams = LayoutParams(MATCH, WRAP, Gravity.BOTTOM)
        isClickable = true
        card.background = rounded(p.surface, dp(28f).toFloat()).apply { cornerRadii = floatArrayOf(dp(28f).toFloat(), dp(28f).toFloat(), dp(28f).toFloat(), dp(28f).toFloat(), 0f, 0f, 0f, 0f) }
        val bar = host.row()
        bar.setPadding(dp(8), dp(6), dp(8), 0)
        bar.addView(mainButton)
        bar.addView(removeButton)
        bar.addView(host.iconButton(R.drawable.ic_add, R.string.add_page, p.text) { addPage() })
        bar.addView(host.iconButton(R.drawable.ic_settings, R.string.settings, p.text) { host.perform(Actions.SETTINGS) })
        bar.addView(View(host), weight(1f, 1))
        bar.addView(host.mainPill(host.getString(R.string.done), p) { host.leaveEdit() })
        card.addView(bar)
        card.addView(content, LinearLayout.LayoutParams(MATCH, dp(112)))
        val row = host.row()
        listOf(R.string.add, R.string.shortcuts, R.string.wallpaper, R.string.effects).forEachIndexed { n, s ->
            val t = host.label(host.getString(s), 13f, p.textDim, true).apply {
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(4), 0, dp(4), 0)
                setOnClickListener { select(n) }
            }
            tabs += t
            // Nach Textlänge verteilt, damit die Abstände zwischen den Wörtern gleich sind
            row.addView(t, LinearLayout.LayoutParams(WRAP, dp(48), 1f))
        }
        card.addView(row)
        addView(card)
        onInsets()
        select(start)
        updateButtons()
        host.home.onEditPage = { updateButtons() }
        translationY = dp(260f).toFloat()
        animate().translationY(0f).setDuration(280).setInterpolator(EASE_OUT).start()
    }

    fun onInsets() = card.setPadding(0, 0, 0, host.insets.bottom)

    fun dismiss() {
        host.home.onEditPage = null
        host.changed()
        animate().translationY(height.toFloat()).setDuration(200).withEndAction { removeSelf() }.start()
    }

    private val page get() = host.home.workspace.current

    private fun updateButtons() {
        mainButton.imageTintList = android.content.res.ColorStateList.valueOf(if (page == host.layout.mainPage) p.accent else p.text)
        removeButton.alpha = if (host.layout.pageCount > 1) 1f else 0.3f
    }

    private fun makeMain() {
        host.layout.mainPage = page
        host.changed()
        updateButtons()
        host.toast(R.string.main_set)
    }

    private fun addPage() {
        host.layout.insertPage(page + 1)
        host.changed()
        host.home.workspace.goTo(page + 1)
        updateButtons()
    }

    private fun deletePage() {
        if (host.layout.pageCount < 2) return
        val index = page
        val go = {
            host.layout.on(index).toList().forEach { host.remove(it) }
            host.layout.removePage(index)
            host.changed()
            host.home.workspace.goTo(minOf(index, host.layout.pageCount - 1), false)
            updateButtons()
        }
        if (host.layout.on(index).isEmpty()) go() else Popup(host)
            .setTitle(R.string.delete_page)
            .setMessage(R.string.delete_page_text)
            .setPositiveButton(R.string.delete) { _, _ -> go() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun select(n: Int) {
        tabs.forEachIndexed { i, t -> t.setTextColor(if (i == n) p.accent else p.textDim) }
        val row = host.row { setPadding(dp(12), dp(8), dp(12), dp(4)) }
        fun tile(icon: Int, text: String, on: Boolean = false, click: () -> Unit) {
            val t = host.column { gravity = Gravity.CENTER_HORIZONTAL }
            t.addView(host.glyph(icon, if (on) p.onPrimary else p.onAccentSoft).apply {
                background = if (on) p.primary(dp(18f).toFloat()) else rounded(p.accentSoft, dp(18f).toFloat())
                val m = dp(14)
                setPadding(m, m, m, m)
            }, LinearLayout.LayoutParams(dp(56), dp(56)))
            t.addView(host.label(text, 12f, p.text).apply { gravity = Gravity.CENTER; maxLines = 2 }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
            t.setOnClickListener { click() }
            t.background = ripple(null, p.text.alpha(0.1f), dp(16f).toFloat())
            row.addView(t, LinearLayout.LayoutParams(dp(77), MATCH))
        }
        fun own(action: String) = tile(ActionIcons.glyph(action), host.actionName(action)) {
            host.addToHome(host.layout.newItem(Kind.ACTION).also { it.extra = action })
        }
        when (n) {
            0 -> {
                tile(R.drawable.ic_folder_add, host.getString(R.string.new_folder)) { host.overlays.show(NewFolderOverlay(host)) }
                tile(R.drawable.ic_widgets, host.getString(R.string.system_widgets)) { host.pickWidget() }
                tile(R.drawable.ic_clock, host.getString(R.string.clock)) {
                    host.addToHome(host.layout.newItem(Kind.CLOCK).also { it.w = host.prefs.cols; it.h = 2 })
                }
            }
            1 -> {
                tile(R.drawable.ic_link, host.getString(R.string.app_shortcuts)) { host.overlays.show(ShortcutPicker(host)) }
                listOfNotNull(Actions.DRAWER, Actions.T9.takeIf { host.prefs.t9 }, Actions.SEARCH, Actions.LOCK, Actions.HIDDEN, Actions.SETTINGS).forEach { own(it) }
            }
            2 -> {
                tile(R.drawable.ic_image, host.getString(R.string.own_picture)) { host.startActivity(Intent(host, WallpaperActivity::class.java).ownTask()) }
                tile(R.drawable.ic_layers, host.getString(R.string.system_wallpaper)) {
                    host.guarded { host.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), host.getString(R.string.wallpaper))) }
                }
            }
            3 -> effects().forEachIndexed { i, name ->
                tile(R.drawable.ic_effect, name, host.prefs.effect == i) {
                    host.prefs.effect = i
                    host.home.workspace.effect = Effect.entries[i]
                    val at = content.scrollX
                    select(3)
                    content.post { content.scrollTo(at, 0) }
                    demo()
                }
            }
        }
        content.removeAllViews()
        content.addView(row, FrameLayout.LayoutParams(WRAP, MATCH))
        content.scrollTo(0, 0)
    }

    private fun effects() = host.resources.getStringArray(R.array.effects)

    /** Zeigt den gewählten Effekt einmal hin und zurück. */
    private fun demo() {
        val w = host.home.workspace
        if (w.childCount < 2) return
        val from = page
        val to = if (from + 1 < w.childCount) from + 1 else from - 1
        w.plain = false
        w.beginDrag()
        w.goTo(to)
        postDelayed({ w.beginDrag(); w.goTo(from) }, 700)
        postDelayed({ if (host.editing) w.plain = true }, 1300)
    }
}
