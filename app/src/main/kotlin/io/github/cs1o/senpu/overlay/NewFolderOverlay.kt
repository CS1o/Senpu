// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.annotation.SuppressLint
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.App
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.data.Topic
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.WRAP
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.mainPill
import io.github.cs1o.senpu.ui.glyph
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.pill
import io.github.cs1o.senpu.ui.ripple
import io.github.cs1o.senpu.ui.rounded
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.toast
import io.github.cs1o.senpu.ui.weight

/** Neuer Ordner: Name, Vorschläge nach Thema und alle Apps zum Antippen. */
@SuppressLint("ViewConstructor")
class NewFolderOverlay(host: Launcher) : Sheet(host) {
    private val chosen = LinkedHashSet<String>()
    private val active = LinkedHashSet<Topic>()
    private var topics: Map<String, Topic> = emptyMap()
    private val names = host.resources.getStringArray(R.array.topics)

    /** Apps, die schon in einem Ordner liegen, werden nicht noch einmal vorgeschlagen. */
    private val sorted = host.layout.folders().flatMap { it.children }.filter { it.kind == Kind.APP }.map { it.target }.toSet()

    private val grid = AppGrid(host, host.prefs.cols, true)
    private val bar = LetterBar(host) { grid.jumpTo(it) }
    private val chips = host.row { setPadding(dp(16), 0, dp(16), 0) }
    private val count = host.label("", 13f, p.textDim, true)
    private val done = host.mainPill(host.getString(R.string.done), p) { create() }
    override val letterBar get() = true
    override val scroller: View get() = grid

    /** Wer schon etwas ausgewählt hat, soll es nicht durch Wischen verlieren. */
    override val pullToClose get() = chosen.isEmpty()

    /** Zuletzt vorgeschlagener Name. Solange er unverändert im Feld steht, darf er ersetzt werden. */
    private var suggested = ""
    private val input = EditText(host).apply {
        hint = host.getString(R.string.folder_name)
        setTextColor(p.text)
        setHintTextColor(p.textDim)
        textSize = 17f
        background = null
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        filters = arrayOf(InputFilter.LengthFilter(40))
        setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
    }

    init {
        // Sonst springt der Cursor beim Öffnen sofort ins Namensfeld
        body.isFocusableInTouchMode = true
        header(host.getString(R.string.new_folder), done)
        body.addView(host.row {
            background = rounded(p.card.alpha(0.9f), dp(28f).toFloat())
            setPadding(dp(16), 0, dp(16), 0)
            addView(host.glyph(R.drawable.ic_folder, p.textDim), LinearLayout.LayoutParams(dp(22), dp(22)))
            addView(input, weight(1f, MATCH).apply { marginStart = dp(12) })
        }, LinearLayout.LayoutParams(MATCH, dp(56)).apply { setMargins(dp(16), dp(8), dp(16), dp(10)) })
        body.addView(HorizontalScrollView(host).apply { isHorizontalScrollBarEnabled = false; addView(chips, LayoutParams(WRAP, MATCH)) }, LinearLayout.LayoutParams(MATCH, dp(44)))
        body.addView(count, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(20), dp(10), dp(20), dp(2)) })
        grid.draggable = false
        grid.checked = { it.key in chosen }
        grid.onClick = { a, _ ->
            hideKeyboard()
            if (!chosen.remove(a.key)) chosen += a.key
            grid.rebind()
            update()
        }
        grid.setPadding(dp(4), dp(4), dp(26), dp(24))
        val area = FrameLayout(host)
        area.addView(grid, LayoutParams(MATCH, MATCH))
        area.addView(bar, LayoutParams(dp(96), MATCH, Gravity.END))
        body.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        refresh()
        update()
    }

    private fun apps() = host.apps.visible(false)

    private fun of(t: Topic): List<App> = apps().filter { topics[it.key] == t && it.key !in sorted }

    override fun refresh() {
        fill()
        host.core.topics.sort(apps()) {
            if (it != topics) {
                topics = it
                fillChips()
                fill()
            }
        }
    }

    /** Vorgeschlagene Apps stehen oben, damit du sie nicht im Alphabet zusammensuchen musst. */
    private fun fill() {
        grid.show(apps(), active.flatMap { of(it) })
        bar.letters = grid.letters
    }

    private fun fillChips() {
        chips.removeAllViews()
        for (t in Topic.entries) {
            val n = of(t).size
            // Ein Ordner braucht mindestens zwei Apps
            if (n < 2 && t !in active) continue
            val on = t in active
            val ink = if (on) p.onPrimary else p.text
            val r = dp(20f).toFloat()
            chips.addView(TextView(host).apply {
                text = context.getString(R.string.topic_count, names[t.ordinal], n)
                textSize = 14f
                setTextColor(ink)
                gravity = Gravity.CENTER
                setPadding(dp(16), 0, dp(16), 0)
                background = ripple(if (on) p.primary(r) else rounded(p.card.alpha(0.9f), r), ink.alpha(0.2f), r)
                isSelected = on
                setOnClickListener { toggle(t) }
            }, LinearLayout.LayoutParams(WRAP, dp(40)).apply { marginEnd = dp(8) })
        }
    }

    private fun toggle(t: Topic) {
        hideKeyboard()
        val keys = of(t).map { it.key }
        if (active.remove(t)) chosen -= keys.toSet() else {
            active += t
            chosen += keys
        }
        val name = active.take(2).joinToString(" & ") { names[it.ordinal] }
        if (input.text.toString() == suggested) input.setText(name)
        suggested = name
        fillChips()
        fill()
        grid.setSelection(0)
        update()
    }

    private fun update() {
        count.text = if (chosen.isEmpty()) host.getString(R.string.pick_hint) else host.getString(R.string.picked, chosen.size)
        done.alpha = if (chosen.size < 2) 0.4f else 1f
    }

    private fun hideKeyboard() {
        if (!input.hasFocus()) return
        body.requestFocus()
        host.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }

    private fun create() {
        val keys = apps().map { it.key }.filter { it in chosen }
        if (keys.size < 2) return host.toast(R.string.pick_two)
        val folder = host.layout.newItem(Kind.FOLDER)
        folder.title = input.text.toString().trim()
        keys.forEach { k -> folder.children += host.layout.newItem(Kind.APP).also { it.target = k; it.page = Item.IN_FOLDER } }
        close()
        val page = host.home.workspace.current
        host.addToHome(folder)
        if (folder.page != page) host.toast(R.string.page_full, folder.page + 1)
    }
}
