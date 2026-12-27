// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.App
import io.github.cs1o.senpu.data.T9
import io.github.cs1o.senpu.ui.EASE_OUT
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.WRAP
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.column
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.mainPill
import io.github.cs1o.senpu.ui.glyph
import io.github.cs1o.senpu.ui.iconButton
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.pill
import io.github.cs1o.senpu.ui.ripple
import io.github.cs1o.senpu.ui.rounded
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.weight

/** Vollflächige Ebene mit getöntem Grund, die sich nach unten wegwischen lässt. */
@SuppressLint("ViewConstructor")
abstract class Sheet(host: Launcher) : Overlay(host) {
    override val dim = 0.2f
    override val lightBars = !host.palette.dark
    protected val body = host.column()
    private var downX = 0f
    private var downY = 0f
    private var pullable = false
    /** Am rechten Rand liegt eine Buchstabenleiste, dort bedeutet Ziehen etwas anderes. */
    protected open val letterBar = false
    protected open val pullToClose get() = true

    init {
        setBackgroundColor(p.surface.alpha(if (!host.overlays.blurs) (if (p.oled) 1f else 0.97f) else if (p.oled) 0.62f else 0.80f))
        addView(body, LayoutParams(MATCH, MATCH))
    }

    /** Liste, die ganz oben stehen muss, damit Wischen nach unten schließt. */
    protected abstract val scroller: View

    protected fun header(title: String, vararg buttons: View) {
        body.addView(host.row {
            setPadding(dp(20), dp(8), dp(8), dp(4))
            addView(host.label(title, 22f, p.text, true).apply { setSingleLine() }, weight())
            buttons.forEach { addView(it) }
        })
    }

    override fun enter() {
        alpha = 0f
        body.translationY = dp(60f).toFloat()
        animate().alpha(1f).setDuration(160).start()
        body.animate().translationY(0f).setDuration(280).setInterpolator(EASE_OUT).start()
    }

    /** Beobachtet nur mit. Listen lassen sich Berührungen beim Scrollen nämlich nicht mehr abnehmen. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                pullable = pullToClose && !scroller.canScrollVertically(-1) && !(letterBar && ev.x > width - dp(30))
            }
            MotionEvent.ACTION_POINTER_DOWN -> pullable = false
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - downY
                if (dy < -dp(8)) pullable = false
                if (pullable && dy > dp(72) && dy > 2 * kotlin.math.abs(ev.x - downX)) {
                    pullable = false
                    val cancel = MotionEvent.obtain(ev)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    close()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

/** Alle Apps von A bis Z. */
@SuppressLint("ViewConstructor")
class DrawerOverlay(host: Launcher) : Sheet(host) {
    private val lettered = host.prefs.drawerStyle == 0
    override val letterBar get() = lettered
    private val grid = AppGrid(host, host.prefs.cols, lettered)
    private val bar = LetterBar(host) { grid.jumpTo(it) }

    private val results = AppGrid(host, host.prefs.cols, false).apply { visibility = GONE }
    private val none = host.label(host.getString(R.string.nothing_found), 15f, p.textDim).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(48), 0, 0); visibility = GONE }
    override val scroller: View get() = if (results.visibility == VISIBLE) results else grid
    private val clear = host.iconButton(R.drawable.ic_close, R.string.close, p.textDim) { input.setText("") }.apply { visibility = GONE }
    private val input: EditText = EditText(host).apply {
        hint = host.getString(R.string.search_apps)
        setTextColor(p.text)
        setHintTextColor(p.textDim)
        textSize = 16f
        background = null
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = search()
        })
        setOnEditorActionListener { _, _, _ ->
            query().takeIf { it.isNotEmpty() }?.let { q -> host.apps.search(q, false).firstOrNull()?.let { host.launch(it, null) } }
            true
        }
    }

    init {
        // Sonst springt der Cursor beim Öffnen ins Suchfeld und die Tastatur kommt mit
        body.isFocusableInTouchMode = true
        body.addView(host.row {
            setPadding(dp(16), dp(8), dp(4), dp(8))
            addView(host.row {
                background = rounded(p.card.alpha(0.92f), dp(26f).toFloat())
                setPadding(dp(16), 0, dp(2), 0)
                addView(host.glyph(R.drawable.ic_search, p.textDim), LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(input, weight(1f, MATCH).apply { marginStart = dp(12) })
                addView(clear)
                if (host.prefs.t9) addView(host.iconButton(R.drawable.ic_dialpad, R.string.t9, p.textDim) { host.perform(Actions.T9) })
            }, weight(1f, dp(52)))
            addView(host.iconButton(R.drawable.ic_settings, R.string.settings, p.text) { host.perform(Actions.SETTINGS) })
        })
        val area = FrameLayout(host)
        grid.setPadding(dp(4), 0, if (lettered) dp(26) else dp(4), dp(24))
        results.setPadding(dp(4), 0, dp(4), dp(24))
        area.addView(grid, LayoutParams(MATCH, MATCH))
        area.addView(results, LayoutParams(MATCH, MATCH))
        area.addView(none, LayoutParams(MATCH, MATCH))
        if (lettered) area.addView(bar, LayoutParams(dp(96), MATCH, Gravity.END))
        body.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fill()
    }

    private fun query() = input.text.toString().trim()

    private fun search() {
        val q = query()
        val on = q.isNotEmpty()
        clear.visibility = if (input.text.isEmpty()) GONE else VISIBLE
        grid.visibility = if (on) INVISIBLE else VISIBLE
        bar.visibility = grid.visibility
        results.visibility = if (on) VISIBLE else GONE
        val found = if (on) host.apps.search(q, false) else emptyList()
        results.show(found)
        none.visibility = if (on && found.isEmpty()) VISIBLE else GONE
    }

    /** Erst die Suche leeren, dann schließen. */
    override fun back(): Boolean {
        if (input.text.isEmpty()) return false
        input.setText("")
        return true
    }

    private fun fill() {
        grid.show(host.apps.visible(host.prefs.hiddenInDrawer))
        bar.letters = grid.letters
        search()
    }

    override fun refresh() = fill()
}

/** Apps über eine Telefontastatur finden. */
@SuppressLint("ViewConstructor")
class T9Overlay(host: Launcher) : Sheet(host) {
    private val grid = AppGrid(host, host.prefs.cols, false)
    override val scroller: View get() = grid
    private var digits = ""
    private val shown = host.label("", 28f, p.text).apply { gravity = Gravity.CENTER; letterSpacing = 0.15f; setSingleLine() }
    private val none = host.label(host.getString(R.string.nothing_found), 15f, p.textDim).apply { gravity = Gravity.CENTER; visibility = GONE }

    init {
        val area = FrameLayout(host)
        grid.setPadding(dp(4), dp(12), dp(4), 0)
        // Treffer sitzen unten, direkt über den Tasten
        grid.isStackFromBottom = false
        area.addView(grid, LayoutParams(MATCH, MATCH))
        area.addView(none, LayoutParams(MATCH, MATCH))
        body.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        body.addView(shown, LinearLayout.LayoutParams(MATCH, dp(48)))
        val keys = GridLayout(host).apply { columnCount = 3; setPadding(dp(16), 0, dp(16), dp(8)) }
        for (n in 1..9) key(keys, n.toString(), T9.KEYS[n - 1]) { type(n.toString()) }
        key(keys, null, null, R.drawable.ic_close, R.string.close) { close() }
        key(keys, "0", "") { type("0") }
        val back = key(keys, null, null, R.drawable.ic_backspace, R.string.delete) { if (digits.isNotEmpty()) { digits = digits.dropLast(1); fill() } }
        back.setOnLongClickListener { digits = ""; fill(); true }
        body.addView(keys)
        fill()
    }

    private fun key(parent: GridLayout, digit: String?, letters: String?, icon: Int = 0, description: Int = 0, click: () -> Unit): View {
        val v = host.column { gravity = Gravity.CENTER }
        if (digit != null) {
            v.addView(host.label(digit, 24f, p.text).apply { gravity = Gravity.CENTER; includeFontPadding = false })
            if (!letters.isNullOrEmpty()) v.addView(host.label(letters.uppercase(), 11f, p.textDim).apply { gravity = Gravity.CENTER; letterSpacing = 0.1f; includeFontPadding = false })
        } else {
            v.addView(host.glyph(icon, p.textDim), LinearLayout.LayoutParams(dp(24), dp(24)))
            v.contentDescription = host.getString(description)
        }
        val r = dp(20f).toFloat()
        v.background = ripple(if (digit != null) rounded(p.card.alpha(0.75f), r) else null, p.text.alpha(0.15f), r)
        v.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            click()
        }
        parent.addView(v, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
            width = 0
            height = dp(62)
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
        return v
    }

    private fun type(d: String) {
        digits += d
        fill()
    }

    private fun fill() {
        shown.text = digits
        val found = if (digits.isEmpty()) host.apps.frequent(host.prefs.cols * 2) else host.apps.search(digits, true)
        grid.show(found)
        none.visibility = if (found.isEmpty() && digits.isNotEmpty()) VISIBLE else GONE
    }

    override fun refresh() = fill()
}

/** Apps suchen, Webbegriffe gehen an den Browser. */
@SuppressLint("ViewConstructor")
class SearchOverlay(host: Launcher) : Sheet(host) {
    private val grid = AppGrid(host, host.prefs.cols, false)
    override val scroller: View get() = grid
    private val web = host.row()
    private val webText = host.label("", 15f, p.text).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
    private val section = host.label("", 13f, p.textDim, true)
    private val input = EditText(host).apply {
        hint = host.getString(R.string.search_hint)
        setTextColor(p.text)
        setHintTextColor(p.textDim)
        textSize = 17f
        background = null
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = fill()
        })
        setOnEditorActionListener { _, _, _ ->
            val q = text.toString().trim()
            val first = if (q.isEmpty()) null else host.apps.search(q, false).firstOrNull()
            if (first != null) host.launch(first, null) else if (q.isNotEmpty()) searchWeb(q)
            true
        }
    }

    init {
        val r = dp(28f).toFloat()
        body.addView(host.row {
            background = rounded(p.card.alpha(0.9f), r)
            setPadding(dp(16), 0, dp(4), 0)
            addView(host.glyph(R.drawable.ic_search, p.textDim), LinearLayout.LayoutParams(dp(22), dp(22)))
            addView(input, weight(1f, MATCH).apply { marginStart = dp(12) })
            addView(host.iconButton(R.drawable.ic_close, R.string.close, p.textDim) { if (input.text.isEmpty()) close() else input.setText("") })
        }, LinearLayout.LayoutParams(MATCH, dp(56)).apply { setMargins(dp(16), dp(12), dp(16), dp(8)) })
        web.addView(host.glyph(R.drawable.ic_globe, p.accent), LinearLayout.LayoutParams(dp(24), dp(24)))
        web.addView(webText, weight().apply { marginStart = dp(16) })
        web.setPadding(dp(24), dp(14), dp(24), dp(14))
        web.background = ripple(null, p.text.alpha(0.12f), 0f)
        web.setOnClickListener { searchWeb(input.text.toString().trim()) }
        body.addView(web)
        body.addView(section, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(24), dp(12), dp(24), dp(4)) })
        grid.setPadding(dp(4), 0, dp(4), dp(16))
        body.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fill()
    }

    override fun enter() {
        super.enter()
        input.requestFocus()
        input.postDelayed({ host.getSystemService(InputMethodManager::class.java).showSoftInput(input, 0) }, 120)
    }

    private fun fill() {
        val q = input.text.toString().trim()
        web.visibility = if (q.isEmpty()) GONE else VISIBLE
        webText.text = host.getString(R.string.search_web, q)
        val found = if (q.isEmpty()) host.apps.recent(host.prefs.cols * 2) else host.apps.search(q, false)
        section.setText(if (q.isEmpty()) R.string.recent else R.string.apps)
        section.visibility = if (found.isEmpty()) GONE else VISIBLE
        grid.show(found)
    }

    /** Die Suche übernimmt der Browser. Der Launcher selbst hat kein Internetrecht. */
    private fun searchWeb(q: String) {
        if (q.isEmpty()) return
        val address = Regex("(https?://)?[\\w-]+(\\.[\\w-]+)*\\.[a-zA-Z]{2,}(/\\S*)?").matches(q)
        val intent = if (address) Intent(Intent.ACTION_VIEW, Uri.parse(if (q.startsWith("http")) q else "https://$q"))
        else Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
        if (!address && intent.resolveActivity(host.packageManager) == null) {
            host.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(q))))
        } else host.open(intent)
    }

    override fun refresh() = fill()
}

/** Versteckte Apps, geöffnet mit zwei Fingern nach oben. */
@SuppressLint("ViewConstructor")
class HiddenOverlay(host: Launcher) : Sheet(host) {
    private val grid = AppGrid(host, host.prefs.cols, false)
    override val scroller: View get() = grid

    init {
        header(host.getString(R.string.hidden_apps), host.iconButton(R.drawable.ic_edit, R.string.manage, p.text) { host.overlays.show(hideChooser(host)) })
        grid.setPadding(dp(4), dp(8), dp(4), dp(24))
        body.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        refresh()
    }

    override fun refresh() = grid.show(host.apps.hiddenApps())

    companion object {
        fun hideChooser(host: Launcher) = AppChooser(host, host.getString(R.string.hide_apps), host.prefs.hidden, { host.apps.all }) { chosen ->
            host.prefs.hidden = chosen
            host.core.tidy()
            host.changed()
        }
    }
}

/** Mehrere Apps auf einmal auswählen. Was anfangs gewählt war, steht oben und bleibt dort auch nach dem Abwählen stehen. */
@SuppressLint("ViewConstructor")
class AppChooser(host: Launcher, title: String, private val start: Set<String>, private val source: () -> List<App>, private val done: (Set<String>) -> Unit) : Sheet(host) {
    private val chosen = LinkedHashSet(start)
    override val letterBar get() = true
    private val grid = AppGrid(host, host.prefs.cols, true)
    private val bar = LetterBar(host) { grid.jumpTo(it) }
    override val scroller: View get() = grid

    init {
        header(title, host.mainPill(host.getString(R.string.done), p) { done(chosen); close() })
        grid.draggable = false
        grid.checked = { it.key in chosen }
        grid.onClick = { a, _ ->
            if (!chosen.remove(a.key)) chosen += a.key
            grid.rebind()
        }
        grid.setPadding(dp(4), dp(8), dp(26), dp(24))
        val area = FrameLayout(host)
        area.addView(grid, LayoutParams(MATCH, MATCH))
        area.addView(bar, LayoutParams(dp(96), MATCH, Gravity.END))
        body.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        refresh()
    }

    override fun refresh() {
        val apps = source()
        val known = apps.associateBy { it.key }
        grid.show(apps, start.mapNotNull { known[it] })
        bar.letters = grid.letters
    }
}
