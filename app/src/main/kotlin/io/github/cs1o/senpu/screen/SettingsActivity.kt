// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.Languages
import io.github.cs1o.senpu.OldHome
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.core
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.Gesture
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.data.IconPack
import io.github.cs1o.senpu.data.Prefs
import io.github.cs1o.senpu.service.Badges
import io.github.cs1o.senpu.service.ImportService
import io.github.cs1o.senpu.service.LockService
import io.github.cs1o.senpu.ui.ClockView
import io.github.cs1o.senpu.ui.Toggle
import io.github.cs1o.senpu.ui.glyph
import io.github.cs1o.senpu.ui.Popup
import io.github.cs1o.senpu.ui.IconStyle
import io.github.cs1o.senpu.ui.IconView
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.WRAP
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.column
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.rounded
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.toast
import io.github.cs1o.senpu.ui.weight
import java.time.LocalDate

/** Einstellungen: eine Übersicht und je Thema eine Unterseite, wie in den Android-Einstellungen. */
class SettingsActivity : Screen() {
    private val prefs get() = core.prefs
    private lateinit var list: LinearLayout
    private var group: LinearLayout? = null
    private lateinit var scroll: ScrollView
    private val page get() = intent.getStringExtra("page").orEmpty()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        header(getString(TITLES[page] ?: R.string.settings))
        list = column { setPadding(dp(16), 0, dp(16), dp(32)) }
        scroll = ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false }
        body.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    override fun onResume() {
        super.onResume()
        // Farben oder Sprache wurden auf einer Unterseite geändert
        if (look != lookNow()) return recreate()
        build()
    }

    private val look by lazy { lookNow() }
    private fun lookNow() = listOf(prefs.dynamicColors, prefs.oled, prefs.theme, prefs.language).joinToString()

    /** Merkt sich, dass der Startbildschirm beim Zurückkehren neu zeichnen muss. */
    private fun touched(icons: Boolean = false) {
        core.settingsChanged = true
        if (icons) core.iconsChanged = true
    }

    private fun restyled() {
        core.recreate = true
        touched(true)
        recreate()
    }

    private fun build() {
        look
        val y = scroll.scrollY
        list.removeAllViews()
        group = null
        when (page) {
            LOOK -> look()
            HOME -> home()
            CLOCK -> clock()
            ICONS -> icons()
            APPS -> apps()
            GESTURES -> gestures()
            FAN -> fan()
            WALLPAPER -> wallpaper()
            SYSTEM -> system()
            ABOUT -> about()
            GPL -> legal(R.raw.gpl)
            APACHE -> legal(R.raw.apache)
            else -> overview()
        }
        shape()
        scroll.post { scroll.scrollTo(0, y) }
    }

    // --- Seiten ------------------------------------------------------------------------------

    private fun isDefault() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

    private fun overview() {
        section(0)
        add(Hero(this, p, packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()), dp(148))
        if (!isDefault()) {
            section(0)
            entry(R.drawable.ic_home, R.string.set_default, getString(R.string.set_default_text)) { open(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }
        section(0)
        fun sub(icon: Int, id: String, text: Int) = entry(icon, TITLES[id]!!, getString(text)) { startActivity(page(this, id)) }
        sub(R.drawable.ic_palette, LOOK, R.string.look_text)
        sub(R.drawable.ic_home, HOME, R.string.home_text)
        sub(R.drawable.ic_clock, CLOCK, R.string.clock_text)
        sub(R.drawable.ic_apps, ICONS, R.string.icons_text)
        sub(R.drawable.ic_folder, APPS, R.string.apps_text)
        sub(R.drawable.ic_touch, GESTURES, R.string.gestures_text)
        sub(R.drawable.ic_fan, FAN, R.string.fan_page_text)
        sub(R.drawable.ic_image, WALLPAPER, R.string.wallpaper_text)
        section(0)
        entry(R.drawable.ic_globe, R.string.language, Languages.current(this).let { if (it.isEmpty()) getString(R.string.language_system) else Languages.name(it) }) { languageDialog() }
        sub(R.drawable.ic_settings, SYSTEM, R.string.system_text)
        section(0)
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        entry(R.drawable.ic_info, R.string.about, getString(R.string.about_text, version)) { startActivity(page(this, ABOUT)) }
    }

    private fun look() {
        section(0)
        pick(R.string.theme, resources.getStringArray(R.array.themes).toList(), prefs.theme) {
            prefs.theme = it
            core.recreate = true
            touched(true)
            core.applyTheme()
        }
        toggle(R.string.oled, R.string.oled_text, prefs.oled) { prefs.oled = it; restyled() }
        toggle(R.string.dynamic_colors, R.string.dynamic_colors_text, prefs.dynamicColors) { prefs.dynamicColors = it; restyled() }
        section(0)
        val canBlur = windowManager.isCrossWindowBlurEnabled
        toggle(R.string.blur, if (canBlur) R.string.blur_text else R.string.blur_missing, prefs.folderBlur) { prefs.folderBlur = it }
    }

    private fun home() {
        section(0)
        choice(R.string.grid, "${prefs.cols} × ${prefs.rows}") { gridDialog() }
        pick(R.string.effect, resources.getStringArray(R.array.effects).toList(), prefs.effect) { prefs.effect = it; touched() }
        toggle(R.string.loop, R.string.loop_text, prefs.loop) { prefs.loop = it; touched() }
        toggle(R.string.lock_icons, R.string.lock_icons_text, prefs.locked) { prefs.locked = it }
        toggle(R.string.new_apps, R.string.new_apps_text, prefs.newApps) { prefs.newApps = it; core.noteNewApps() }
        section(R.string.search)
        toggle(R.string.search_bar, 0, prefs.searchBar) { prefs.searchBar = it; touched(); build() }
        if (prefs.searchBar) toggle(R.string.search_low, R.string.search_low_text, prefs.searchLow) { prefs.searchLow = it; touched() }
        toggle(R.string.t9, R.string.t9_text, prefs.t9) { prefs.t9 = it; touched() }
        section(R.string.dock)
        slider(R.string.dock_slots, 3, 7, prefs.dockSlots, "") { prefs.dockSlots = it; touched() }
        toggle(R.string.dock_labels, 0, prefs.dockLabels) { prefs.dockLabels = it; touched() }
        section(R.string.widgets)
        slider(R.string.widget_corners, 0, 40, prefs.widgetCorners, "", R.string.widget_corners_text) { prefs.widgetCorners = it; touched() }
        section(R.string.move)
        OldHome.find(this)?.let { old ->
            action(R.string.start_import, getString(R.string.start_import_text, OldHome.label(this, old))) {
                val all = OldHome.all(this)
                if (all.size < 2) ImportService.ask(this, old)
                else Popup(this).setTitle(R.string.import_from).setItems(all.map { OldHome.label(this, it) }.toTypedArray()) { _, i -> ImportService.ask(this, all[i]) }.show()
            }
        }
    }

    private fun clock() {
        section(0)
        val style = IconStyle(this).apply { labelColor = p.text; shadow = false }
        val sample = ClockView(this, style, {}, {}).apply { isLongClickable = false }
        add(sample, dp(190))
        val fonts = resources.getStringArray(R.array.clock_fonts).toList()
        val weights = resources.getStringArray(R.array.font_weights).toList()
        fun weightOf(v: Int) = ClockView.WEIGHTS.indexOf(ClockView.WEIGHTS.minBy { kotlin.math.abs(it - v) })
        fun changed() { sample.restyle(); touched() }
        section(R.string.clock_time)
        pick(R.string.font, fonts, prefs.clockFont) { prefs.clockFont = it; changed() }
        pick(R.string.font_weight, weights, weightOf(prefs.clockWeight)) { prefs.clockWeight = ClockView.WEIGHTS[it]; changed() }
        section(R.string.clock_date)
        pick(R.string.font, fonts, prefs.dateFont) { prefs.dateFont = it; changed() }
        pick(R.string.font_weight, weights, weightOf(prefs.dateWeight)) { prefs.dateWeight = ClockView.WEIGHTS[it]; changed() }
        note(R.string.font_note)
    }

    private fun icons() {
        section(0)
        preview()
        slider(R.string.icon_size, 70, 140, prefs.iconScale, " %") { prefs.iconScale = it; touched(); updatePreview() }
        slider(R.string.label_size, 0, 140, prefs.labelScale, " %") { prefs.labelScale = it; touched(); updatePreview() }
        section(R.string.icon_shape)
        add(ShapeRow(this, p, prefs.iconShape) { prefs.iconShape = it; touched(true); redraw() })
        section(0)
        val packs = listOf("" to getString(R.string.pack_none)) + IconPack.installed(this)
        pick(R.string.icon_pack, packs.map { it.second }, packs.indexOfFirst { it.first == prefs.iconPack }.coerceAtLeast(0)) { prefs.iconPack = packs[it].first; touched(true); redraw() }
        if (Build.VERSION.SDK_INT >= 33) toggle(R.string.themed_icons, R.string.themed_icons_text, prefs.themedIcons) { prefs.themedIcons = it; touched(true); redraw() }
        pick(R.string.label_color, resources.getStringArray(R.array.label_colors).toList(), prefs.labelColor) { prefs.labelColor = it; touched() }
        toggle(R.string.badges, if (Badges.allowed(this)) R.string.badges_text else R.string.badges_permission, prefs.badges && Badges.allowed(this)) {
            prefs.badges = it
            touched()
            if (it && !Badges.allowed(this)) Badges.openSettings(this)
        }
    }

    private fun apps() {
        section(R.string.all_apps)
        pick(R.string.drawer_style, resources.getStringArray(R.array.drawer_styles).toList(), prefs.drawerStyle) { prefs.drawerStyle = it }
        section(R.string.folders)
        pick(R.string.folder_preview, listOf("2 × 2", "3 × 3"), prefs.folderPreview - 2) { prefs.folderPreview = it + 2; touched() }
        slider(R.string.folder_cols, 3, 6, prefs.folderCols, "") { prefs.folderCols = it; touched() }
        toggle(R.string.folder_loop, R.string.folder_loop_text, prefs.folderLoop) { prefs.folderLoop = it }
        section(R.string.hidden_apps)
        action(R.string.hide_apps, resources.getQuantityString(R.plurals.hidden_count, prefs.hidden.size, prefs.hidden.size)) { hiddenDialog() }
        toggle(R.string.hidden_lock, R.string.hidden_lock_text, prefs.hiddenLock) { on ->
            // Ausschalten nur mit derselben Prüfung, sonst wäre der Schutz wertlos
            if (on && !Auth.available(this)) { toast(R.string.auth_missing); build() }
            else if (on) prefs.hiddenLock = true
            else Auth.ask(this) { prefs.hiddenLock = false; build() }
            if (!on) build()
        }
        toggle(R.string.hidden_in_drawer, 0, prefs.hiddenInDrawer) { v -> guardHidden { prefs.hiddenInDrawer = v } }
        toggle(R.string.hidden_in_search, 0, prefs.hiddenInSearch) { v -> guardHidden { prefs.hiddenInSearch = v } }
    }

    private fun gestures() {
        section(0)
        for ((g, title) in listOf(Gesture.UP to R.string.swipe_up, Gesture.DOWN to R.string.swipe_down, Gesture.DOUBLE_TAP to R.string.double_tap, Gesture.LONG_PRESS to R.string.long_press)) {
            choice(title, Launcher.actionName(this, prefs.gesture(g))) { gestureDialog(g, title) }
        }
        section(0)
        toggle(R.string.two_finger, R.string.two_finger_text, prefs.twoFinger) { prefs.twoFinger = it }
        action(R.string.fan, getString(R.string.fan_page_text)) { startActivity(page(this, FAN)) }
        section(0)
        action(R.string.lock_permission, getString(if (LockService.enabled) R.string.on else R.string.lock_permission_text)) { LockService.openSettings(this) }
    }

    private var zone: ZoneView? = null

    private fun fan() {
        section(0)
        toggle(R.string.fan, R.string.fan_text, prefs.fan) { prefs.fan = it; touched() }
        toggle(R.string.fan_labels, R.string.fan_labels_text, prefs.fanLabels) { prefs.fanLabels = it; touched() }
        section(R.string.favorites)
        for ((title, left) in listOf(R.string.fan_favorites_left to true, R.string.fan_favorites_right to false)) {
            val names = prefs.favorites(left).mapNotNull { core.apps.find(it)?.label }
            action(title, names.joinToString().ifEmpty { getString(R.string.fan_favorites_none) }) { startActivity(FavoritesActivity.intent(this, left)) }
        }
        val z = zone ?: ZoneView(this, p).also {
            zone = it
            addContentView(it, android.view.ViewGroup.LayoutParams(MATCH, MATCH))
        }
        section(0)
        slider(R.string.fan_area, 40, 200, prefs.fanArea, "", R.string.fan_area_text, { z.show(it) }) { prefs.fanArea = it; z.area = it; touched() }
        slider(R.string.fan_travel, 8, 120, prefs.fanTravel, "", R.string.fan_travel_text, { z.show(it) }) { prefs.fanTravel = it; z.travel = it; touched() }
        action(R.string.fan_reset, getString(R.string.fan_reset_text, Prefs.FAN_AREA, Prefs.FAN_TRAVEL)) {
            prefs.fanArea = Prefs.FAN_AREA
            prefs.fanTravel = Prefs.FAN_TRAVEL
            touched()
            build()
        }
        z.area = prefs.fanArea
        z.travel = prefs.fanTravel
        z.flash()
    }

    private fun wallpaper() {
        section(0)
        action(R.string.own_wallpaper, getString(R.string.own_wallpaper_text)) { startActivity(Intent(this, WallpaperActivity::class.java).putExtra(WallpaperActivity.OWN, true)) }
        action(R.string.change_wallpaper, getString(R.string.change_wallpaper_text)) { startActivity(Intent(this, WallpaperActivity::class.java)) }
        pick(R.string.wallpaper_scroll, resources.getStringArray(R.array.wallpaper_modes).toList(), prefs.wallpaperScroll) { prefs.wallpaperScroll = it; touched() }
    }

    private fun system() {
        section(R.string.backup_title)
        action(R.string.backup, getString(R.string.backup_text)) {
            result(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "senpu-${LocalDate.now()}.json"), REQ_SAVE)
        }
        action(R.string.restore, getString(R.string.restore_text)) { result(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_LOAD) }
        section(R.string.default_launcher)
        val old = OldHome.find(this)
        if (isDefault() && old != null) action(R.string.switch_back, getString(R.string.switch_back_text, OldHome.label(this, old))) {
            open(Intent(Settings.ACTION_HOME_SETTINGS))
        } else action(R.string.set_default, getString(R.string.set_default_text)) { open(Intent(Settings.ACTION_HOME_SETTINGS)) }
        action(R.string.app_info, getString(R.string.app_info_text)) { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }

    private fun about() {
        section(0)
        add(Hero(this, p, packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()), dp(148))
        section(0)
        line("Copyright © 2026 CS1o", getString(R.string.license_text), null, null, null)
        action(R.string.source_code, SOURCE.removePrefix("https://")) { open(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE))) }
        section(R.string.licenses)
        line("Senpu", "GNU General Public License 3.0", null, null) { startActivity(page(this, GPL)) }
        // Der einzige fremde Code in der App
        line("Kotlin Standard Library", "Apache License 2.0", null, null) { startActivity(page(this, APACHE)) }
    }

    /** Lizenztext. Die festen Zeilenumbrüche der Vorlage passen nicht aufs Handy und fallen innerhalb der Absätze weg. */
    private fun legal(res: Int) {
        section(0)
        val text = resources.openRawResource(res).bufferedReader().use { it.readText() }
            .split(Regex("\n\\s*\n")).joinToString("\n\n") { part -> part.lines().joinToString(" ") { it.trim() }.trim() }.trim()
        add(label(text, 13f, p.text).apply { setPadding(dp(20), dp(20), dp(20), dp(20)); textDirection = View.TEXT_DIRECTION_LTR })
    }

    private fun languageDialog() {
        val tags = listOf("") + Languages.TAGS
        val names = tags.map { if (it.isEmpty()) getString(R.string.language_system) else Languages.name(it) }
        Popup(this).setTitle(R.string.language).setSingleChoiceItems(names.toTypedArray(), tags.indexOf(Languages.current(this))) { d, i ->
            d.dismiss()
            if (Languages.choose(this, tags[i])) {
                core.recreate = true
                touched()
                recreate()
            }
        }.show()
    }

    private fun guardHidden(change: () -> Unit) {
        if (prefs.hiddenLock) {
            build()
            Auth.ask(this) { change(); build() }
        } else change()
    }

    // --- Bausteine ---------------------------------------------------------------------------

    /** Zeilen eines Abschnitts sind eigene Karten mit schmalen Fugen, außen stark und innen leicht gerundet. */
    private fun section(title: Int) {
        list.addView(if (title != 0) label(getString(title), 14f, p.accent, true).apply { setPadding(dp(16), dp(22), dp(16), dp(8)) } else View(this).apply { minimumHeight = dp(14) }, LinearLayout.LayoutParams(MATCH, if (title != 0) WRAP else dp(14)))
        group = column().also { list.addView(it, LinearLayout.LayoutParams(MATCH, WRAP)) }
    }

    private fun add(v: View, height: Int = WRAP) = group!!.addView(v, LinearLayout.LayoutParams(MATCH, height))

    private fun note(text: Int) = list.addView(label(getString(text), 13f, p.textDim).apply { setPadding(dp(16), dp(12), dp(16), 0) })

    private fun shape() {
        for (g in 0 until list.childCount) {
            val box = list.getChildAt(g) as? LinearLayout ?: continue
            val n = box.childCount
            for (i in 0 until n) {
                val v = box.getChildAt(i)
                val big = dp(24f).toFloat()
                val small = dp(5f).toFloat()
                val t = if (i == 0) big else small
                val b = if (i == n - 1) big else small
                val radii = floatArrayOf(t, t, t, t, b, b, b, b)
                val fill = GradientDrawable().apply { setColor(p.card); cornerRadii = radii }
                val mask = GradientDrawable().apply { setColor(-1); cornerRadii = radii }
                if (v !is Hero) v.background = RippleDrawable(ColorStateList.valueOf(p.text.alpha(0.1f)), fill, mask)
                (v.layoutParams as LinearLayout.LayoutParams).topMargin = if (i == 0) 0 else dp(2)
            }
        }
    }

    private fun line(title: String, text: String?, start: View?, end: View?, click: (() -> Unit)?): LinearLayout {
        val r = row {
            minimumHeight = dp(68)
            setPadding(dp(if (start == null) 20 else 16), dp(12), dp(16), dp(12))
            start?.let { addView(it, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) }) }
            addView(column {
                addView(label(title, 16f, p.text))
                if (!text.isNullOrEmpty()) addView(label(text, 13f, p.textDim).apply { setPadding(0, dp(2), 0, 0) })
            }, weight())
            end?.let { addView(it, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(12) }) }
            if (click != null) setOnClickListener { click() }
        }
        add(r)
        return r
    }

    private fun entry(icon: Int, title: Int, text: String, click: () -> Unit) = line(getString(title), text, glyph(icon, p.onAccentSoft).apply {
        background = rounded(p.accentSoft, dp(20f).toFloat())
        val m = dp(9)
        setPadding(m, m, m, m)
    }, null, click)

    private fun toggle(title: Int, text: Int, on: Boolean, change: (Boolean) -> Unit) {
        val s = Toggle(this, p, on)
        lateinit var row: LinearLayout
        fun state() { row.stateDescription = getString(if (s.on) R.string.on else R.string.off) }
        row = line(getString(title), if (text == 0) null else getString(text), null, s) {
            s.on = !s.on
            state()
            change(s.on)
        }
        state()
    }

    private fun choice(title: Int, value: String, click: () -> Unit) = line(getString(title), value, null, null, click)
    private fun action(title: Int, text: String?, click: () -> Unit) = line(getString(title), text, null, null, click)

    private fun pick(title: Int, options: List<String>, selected: Int, change: (Int) -> Unit) {
        var now = selected.coerceIn(0, options.size - 1)
        lateinit var row: LinearLayout
        row = choice(title, options[now]) {
            Popup(this).setTitle(title).setSingleChoiceItems(options.toTypedArray(), now) { d, i ->
                now = i
                change(i)
                ((row.getChildAt(0) as LinearLayout).getChildAt(1) as TextView).text = options[i]
                d.dismiss()
            }.show()
        }
    }

    private fun slider(title: Int, min: Int, max: Int, value: Int, unit: String, text: Int = 0, touch: (Boolean) -> Unit = {}, change: (Int) -> Unit) {
        val shown = label("$value$unit", 14f, p.textDim)
        add(column {
            setPadding(dp(20), dp(14), dp(20), dp(6))
            addView(row { addView(label(getString(title), 16f, p.text), weight()); addView(shown) })
            if (text != 0) addView(label(getString(text), 13f, p.textDim).apply { setPadding(0, dp(2), 0, 0) })
            addView(SeekBar(this@SettingsActivity).apply {
                this.min = min
                this.max = max
                progress = value
                contentDescription = getString(title)
                progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
                thumbTintList = android.content.res.ColorStateList.valueOf(p.accent)
                setPadding(dp(8), dp(12), dp(8), dp(12))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                        shown.text = "$v$unit"
                        if (user) change(v)
                    }
                    override fun onStartTrackingTouch(s: SeekBar) = touch(true)
                    override fun onStopTrackingTouch(s: SeekBar) = touch(false)
                })
            })
        })
    }

    // --- Vorschau für Icon- und Textgröße ------------------------------------------------------

    private val previewStyle by lazy { IconStyle(this) }
    private var previewRow: LinearLayout? = null

    private fun preview() {
        val r = row {
            setPadding(dp(12), dp(12), dp(12), dp(8))
            // Farbiger Grund, sonst verschwindet die Form weißer Icons auf der weißen Karte
            background = android.graphics.drawable.InsetDrawable(rounded(p.accentSoft, dp(20f).toFloat()), dp(10))
        }
        core.apps.all.take(4).forEach { a ->
            r.addView(IconView(this, previewStyle).apply {
                surfaceColor = p.text
                label = a.label
                bitmap = (if (core.iconsChanged) null else core.apps.icon(a.key)) ?: core.icons.forApp(a)
                isClickable = false
                isLongClickable = false
            }, LinearLayout.LayoutParams(0, dp(112), 1f))
        }
        previewRow = r
        add(r)
        updatePreview()
    }

    /** Die Vorschau zeigt Pack und Form sofort, der Startbildschirm lädt sie beim Zurückkehren. */
    private fun redraw() {
        core.icons.reset()
        val shown = core.apps.all.take(4)
        previewRow?.let { r -> for (i in 0 until minOf(r.childCount, shown.size)) (r.getChildAt(i) as IconView).bitmap = core.icons.forApp(shown[i]) }
    }

    private fun updatePreview() {
        previewStyle.apply(prefs.iconScale, prefs.labelScale)
        previewRow?.let { r -> for (i in 0 until r.childCount) r.getChildAt(i).invalidate() }
    }

    // --- Dialoge --------------------------------------------------------------------------------

    private fun gridDialog() {
        val fixed = listOf(4 to 4, 4 to 5, 5 to 5, 4 to 6, 5 to 6)
        val names = fixed.map { "${it.first} × ${it.second}" } + getString(R.string.custom)
        Popup(this).setTitle(R.string.grid).setSingleChoiceItems(names.toTypedArray(), fixed.indexOf(prefs.cols to prefs.rows)) { d, i ->
            d.dismiss()
            if (i < fixed.size) setGrid(fixed[i].first, fixed[i].second) else customGrid()
        }.show()
    }

    private fun customGrid() {
        var c = prefs.cols
        var r = prefs.rows
        val box = column { setPadding(dp(8), dp(8), dp(8), 0) }
        val keep = group
        group = box
        slider(R.string.columns, 3, 8, c, "") { c = it }
        slider(R.string.rows, 3, 10, r, "") { r = it }
        group = keep
        Popup(this).setTitle(R.string.grid).setView(box).setPositiveButton(android.R.string.ok) { _, _ -> setGrid(c, r) }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun setGrid(c: Int, r: Int) {
        // Eine Uhr über die ganze Breite bleibt auch im neuen Raster so breit
        core.layout.items.forEach { if (it.kind == Kind.CLOCK && it.w == prefs.cols) it.w = c }
        prefs.cols = c
        prefs.rows = r
        touched()
        build()
    }

    private fun gestureDialog(g: Gesture, title: Int) {
        val names = Actions.ALL.map { Launcher.actionName(this, it) } + getString(R.string.open_app)
        Popup(this).setTitle(title).setSingleChoiceItems(names.toTypedArray(), Actions.ALL.indexOf(prefs.gesture(g))) { d, i ->
            d.dismiss()
            if (i < Actions.ALL.size) {
                prefs.setGesture(g, Actions.ALL[i])
                build()
            } else {
                val apps = core.apps.visible(false)
                Popup(this).setTitle(R.string.open_app).setItems(apps.map { it.label }.toTypedArray()) { _, n ->
                    prefs.setGesture(g, Actions.APP + apps[n].key)
                    build()
                }.show()
            }
        }.show()
    }

    private var secret: android.app.Dialog? = null

    override fun onStop() {
        if (prefs.hiddenLock) secret?.dismiss()
        super.onStop()
    }

    private fun hiddenDialog() {
        val show = {
            val apps = core.apps.all
            val chosen = prefs.hidden.toMutableSet()
            secret = Popup(this).setTitle(R.string.hide_apps)
                .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), BooleanArray(apps.size) { apps[it].key in chosen }) { _, i, on -> if (on) chosen += apps[i].key else chosen -= apps[i].key }
                .setPositiveButton(R.string.done) { _, _ -> prefs.hidden = chosen; touched(); build() }
                .setNegativeButton(android.R.string.cancel, null).show()
            // Weder als Vorschaubild noch beim Zurückkehren darf die Liste ohne Prüfung sichtbar sein
            if (prefs.hiddenLock) secret?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            Unit
        }
        if (prefs.hiddenLock) Auth.ask(this, show) else show()
    }

    // --- Sichern und Wiederherstellen --------------------------------------------------------------

    private fun open(i: Intent) = try {
        startActivity(i)
    } catch (_: ActivityNotFoundException) {
        toast(R.string.app_missing)
    }

    @Suppress("DEPRECATION")
    private fun result(i: Intent, code: Int) = try {
        startActivityForResult(i, code)
    } catch (_: ActivityNotFoundException) {
        toast(R.string.app_missing)
    }

    @Deprecated("Ohne Zusatzbibliothek gibt es dafür keinen Ersatz")
    override fun onActivityResult(request: Int, code: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (code != RESULT_OK) return
        if (request == REQ_SAVE) {
            try {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(core.store.backup(core.layout, prefs).toByteArray(Charsets.UTF_8)) }
                toast(R.string.backup_done)
            } catch (_: Exception) {
                toast(R.string.backup_failed)
            }
        } else if (request == REQ_LOAD) Popup(this).setTitle(R.string.restore).setMessage(R.string.restore_warning)
            .setPositiveButton(R.string.restore) { _, _ -> restore(uri) }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun restore(uri: Uri) {
        try {
            val out = java.io.ByteArrayOutputStream()
            contentResolver.openInputStream(uri)!!.use { s ->
                val part = ByteArray(64 * 1024)
                while (true) {
                    val n = s.read(part)
                    if (n < 0) break
                    out.write(part, 0, n)
                    require(out.size() <= MAX_BACKUP)
                }
            }
            val text = String(out.toByteArray(), Charsets.UTF_8)
            core.replaceLayout(core.store.restore(text, prefs))
            core.layoutReplaced = true
            // Namen und Sichtbarkeit stammen jetzt aus der Sicherung
            core.apps.reload(null)
            touched(true)
            toast(R.string.restore_done)
            build()
        } catch (_: Exception) {
            toast(R.string.restore_failed)
        }
    }

    companion object {
        const val LOOK = "look"
        const val HOME = "home"
        const val CLOCK = "clock"
        const val ICONS = "icons"
        const val APPS = "apps"
        const val GESTURES = "gestures"
        const val FAN = "fan"
        const val WALLPAPER = "wallpaper"
        const val SYSTEM = "system"
        const val ABOUT = "about"
        const val GPL = "gpl"
        const val APACHE = "apache"
        const val SOURCE = "https://github.com/CS1o/Senpu"
        private val TITLES = mapOf(
            LOOK to R.string.look, HOME to R.string.home_screen, CLOCK to R.string.clock, ICONS to R.string.icons,
            APPS to R.string.apps_title, GESTURES to R.string.gestures, FAN to R.string.fan, WALLPAPER to R.string.wallpaper, SYSTEM to R.string.system_title,
            ABOUT to R.string.about, GPL to R.string.licenses, APACHE to R.string.licenses,
        )

        fun page(c: Context, page: String): Intent = Intent(c, SettingsActivity::class.java).putExtra("page", page)

        /**
         * Vom Startbildschirm aus. Dessen eigene Aufgabe steht nie unter „Kürzlich geöffnet“,
         * deshalb bekommen die Einstellungen eine eigene und sind von dort wieder erreichbar.
         */
        fun Intent.ownTask(): Intent = addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

        private const val REQ_SAVE = 1
        private const val REQ_LOAD = 2
        private const val MAX_BACKUP = 32 * 1024 * 1024
    }
}
