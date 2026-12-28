// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** Alle Einstellungen. Liegt nur auf dem Gerät. */
class Prefs(context: Context) {
    val raw: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var cols by IntPref("cols", 5)
    var rows by IntPref("rows", 6)
    var dockSlots by IntPref("dockSlots", 5)
    var dockLabels by BoolPref("dockLabels", false)
    var loop by BoolPref("loop", false)
    var effect by IntPref("effect", 0)
    var locked by BoolPref("locked", false)
    var searchBar by BoolPref("searchBar", true)
    /** Suchleiste unter dem Dock statt oben. */
    var searchLow by BoolPref("searchLow", false)
    var t9 by BoolPref("t9", false)

    /** 0 wie das System, 1 hell, 2 dunkel. */
    var theme by IntPref("theme", 0)
    var oled by BoolPref("oled", false)
    var dynamicColors by BoolPref("dynamicColors", false)

    /** Nur für Android 12. Ab Android 13 merkt sich das System die Sprache der App. */
    var language by StringPref("language", "")

    var clockFont by IntPref("clockFont", 0)
    var clockWeight by IntPref("clockWeight", 100)
    var dateFont by IntPref("dateFont", 0)
    var dateWeight by IntPref("dateWeight", 400)

    /** Launcher, der vor diesem Standard war. */
    var oldHome by StringPref("oldHome", "")
    /** Ein Umzug wurde bestätigt und wartet auf die Freigabe. */
    var importPending by BoolPref("importPending", false)
    var folderBlur by BoolPref("folderBlur", true)
    var folderPreview by IntPref("folderPreview", 3)

    /** Apps nebeneinander im offenen Ordner. */
    var folderCols by IntPref("folderCols", 4)

    /** Neu installierte Apps landen von selbst auf dem Startbildschirm. */
    var newApps by BoolPref("newApps", false)

    /** Schon bekannte Pakete. Fehlt die Liste, ist noch nichts verglichen worden. Gehört zum Gerät, nicht in die Sicherung. */
    var knownPackages: Set<String>?
        get() = raw.getStringSet(KNOWN, null)?.toSet()
        set(v) = raw.edit().apply { if (v == null) remove(KNOWN) else putStringSet(KNOWN, v) }.apply()

    var folderLoop by BoolPref("folderLoop", false)

    /** Gilt für alle Ordner: Inhalt oben (false) oder in Daumennähe (true). */
    var folderLow by BoolPref("folderLow", false)

    var drawerStyle by IntPref("drawerStyle", 0)
    var hiddenInDrawer by BoolPref("hiddenInDrawer", false)
    var hiddenInSearch by BoolPref("hiddenInSearch", false)
    var hiddenLock by BoolPref("hiddenLock", false)
    var iconScale by IntPref("iconScale", 100)
    var labelScale by IntPref("labelScale", 100)
    var labelColor by IntPref("labelColor", 0)
    var iconPack by StringPref("iconPack", "")
    /** Form der App-Symbole, siehe IconShape. */
    var iconShape by IntPref("iconShape", 0)
    var themedIcons by BoolPref("themedIcons", false)
    var wallpaperScroll by IntPref("wallpaperScroll", 2)
    var wallpaperWide by BoolPref("wallpaperWide", false)
    var badges by BoolPref("badges", true)
    /** Eckige Widgets abrunden, in dp. 0 lässt sie, wie sie sind. */
    var widgetCorners by IntPref("widgetCorners", 20)
    var fan by BoolPref("fan", true)
    /** So weit um die Ecke darf der Finger aufsetzen, in dp. */
    var fanArea by IntPref("fanArea", FAN_AREA)
    /** So weit muss er wischen, bis der Fächer aufgeht, in dp. */
    var fanTravel by IntPref("fanTravel", FAN_TRAVEL)
    /** App-Namen im Fächer zeigen. Aus spart Platz, wenn der Platz knapp ist und die Namen sich überlappen. */
    var fanLabels by BoolPref("fanLabels", true)
    private var favoritesLeft by StringPref("favoritesLeft", "")
    private var favoritesRight by StringPref("favoritesRight", "")

    /** Favoriten im Fächer, je Seite eigene. Die Reihenfolge ist der Platz im Fächer. */
    fun favorites(left: Boolean) = (if (left) favoritesLeft else favoritesRight).split('\n').filter { it.isNotEmpty() }
    fun setFavorites(left: Boolean, keys: List<String>) = keys.joinToString("\n").let { if (left) favoritesLeft = it else favoritesRight = it }

    var fanSection by IntPref("fanSection", 0)
    var twoFinger by BoolPref("twoFinger", true)
    var welcomed by BoolPref("welcomed", false)

    fun gesture(g: Gesture): String = raw.getString("gesture_" + g.name, null) ?: g.default
    fun setGesture(g: Gesture, action: String) = raw.edit().putString("gesture_" + g.name, action).apply()

    var hidden: Set<String>
        get() = raw.getStringSet("hidden", emptySet())!!.toSet()
        set(v) = raw.edit().putStringSet("hidden", v).apply()

    /** Einzeln ausgetauschte Icons: Komponente zu „pack:paket/name“ oder „file:name“. */
    fun iconOverride(component: String): String? = raw.getString("icon_$component", null)
    fun setIconOverride(component: String, value: String?) =
        raw.edit().apply { if (value == null) remove("icon_$component") else putString("icon_$component", value) }.apply()

    /** Selbst vergebener Name einer App oder null. */
    fun appName(component: String): String? = raw.getString("name_$component", null)
    fun setAppName(component: String, value: String?) =
        raw.edit().apply { if (value.isNullOrBlank()) remove("name_$component") else putString("name_$component", value) }.apply()

    fun toJson() = JSONObject().also { o ->
        raw.all.forEach { (k, v) ->
            if (k == KNOWN) return@forEach
            when (v) {
                is Set<*> -> o.put(k, org.json.JSONArray().also { a -> v.forEach { e -> a.put(e) } })
                else -> o.put(k, v)
            }
        }
    }

    /** Übernimmt nur Werte mit bekanntem Typ. Zahlen bleiben Zahlen. */
    fun fromJson(o: JSONObject) {
        val e = raw.edit().clear()
        for (k in o.keys()) {
            if (k == KNOWN) continue
            when (val v = o.get(k)) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is String -> e.putString(k, v)
                is org.json.JSONArray -> e.putStringSet(k, (0 until v.length()).map { v.getString(it) }.toSet())
            }
        }
        e.commit()
        // Werte aus einer Datei nie ungeprüft übernehmen
        cols = cols.coerceIn(3, 8)
        rows = rows.coerceIn(3, 10)
        dockSlots = dockSlots.coerceIn(3, 7)
        folderPreview = folderPreview.coerceIn(2, 3)
        folderCols = folderCols.coerceIn(3, 6)
        iconScale = iconScale.coerceIn(70, 140)
        labelScale = labelScale.coerceIn(0, 140)
        theme = theme.coerceIn(0, 2)
        iconShape = iconShape.coerceIn(0, 6)
        widgetCorners = widgetCorners.coerceIn(0, 40)
        fanArea = fanArea.coerceIn(40, 200)
        fanTravel = fanTravel.coerceIn(8, 120)
        clockWeight = clockWeight.coerceIn(100, 900)
        dateWeight = dateWeight.coerceIn(100, 900)
        importPending = false
    }

    private inner class IntPref(val key: String, val def: Int) {
        operator fun getValue(t: Any?, p: Any?): Int = raw.getInt(key, def)
        operator fun setValue(t: Any?, p: Any?, v: Int) = raw.edit().putInt(key, v).apply()
    }

    private inner class BoolPref(val key: String, val def: Boolean) {
        operator fun getValue(t: Any?, p: Any?): Boolean = raw.getBoolean(key, def)
        operator fun setValue(t: Any?, p: Any?, v: Boolean) = raw.edit().putBoolean(key, v).apply()
    }

    private inner class StringPref(val key: String, val def: String) {
        operator fun getValue(t: Any?, p: Any?): String = raw.getString(key, def)!!
        operator fun setValue(t: Any?, p: Any?, v: String) = raw.edit().putString(key, v).apply()
    }
    companion object {
        private const val KNOWN = "knownPackages"
        const val FAN_AREA = 110
        const val FAN_TRAVEL = 12
    }
}

/** Frei belegbare Gesten mit ihrer Grundeinstellung. */
enum class Gesture(val default: String) {
    UP(Actions.DRAWER),
    DOWN(Actions.NOTIFICATIONS),
    DOUBLE_TAP(Actions.LOCK),
    LONG_PRESS(Actions.EDIT),
}

/** Namen der eingebauten Aktionen. „app:…“ startet eine App. */
object Actions {
    const val NONE = "none"
    const val DRAWER = "drawer"
    const val T9 = "t9"
    const val SEARCH = "search"
    const val EDIT = "edit"
    const val MENU = "menu"
    const val LOCK = "lock"
    const val NOTIFICATIONS = "notifications"
    const val PANEL = "panel"
    const val FAN = "fan"
    const val HIDDEN = "hidden"
    const val SETTINGS = "settings"
    const val APP = "app:"

    val ALL = listOf(NONE, DRAWER, T9, SEARCH, NOTIFICATIONS, LOCK, EDIT, MENU, PANEL, FAN, HIDDEN, SETTINGS)
}
