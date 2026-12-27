// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.Apps
import io.github.cs1o.senpu.data.Grid
import io.github.cs1o.senpu.data.Icons
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.data.Layout
import io.github.cs1o.senpu.data.Prefs
import io.github.cs1o.senpu.data.Store
import io.github.cs1o.senpu.data.Topics

class LauncherApp : Application() {
    val core by lazy { Core(this) }
}

val Context.core: Core get() = (applicationContext as LauncherApp).core

/** Zustand, der Drehen, Farbwechsel und Neustart der Oberfläche überlebt. */
class Core(private val context: Context) {
    val prefs = Prefs(context)
    val store = Store(context)
    val icons = Icons(context, prefs, store.images)
    val apps = Apps(context, prefs, icons)
    val topics = Topics(context)
    var layout: Layout
        private set

    /** Von den Einstellungen gesetzt, vom Startbildschirm beim Zurückkehren abgeholt. */
    var settingsChanged = false
    var iconsChanged = false

    /** Nach dem Einspielen einer Sicherung sind alle Ansichten veraltet. */
    var layoutReplaced = false

    /** Farben oder Sprache haben gewechselt, der Startbildschirm muss sich neu aufbauen. */
    var recreate = false

    /** Ergebnis eines Umzugs, bis der Startbildschirm es gezeigt hat. */
    var importReport: ImportReport? = null
    private var beforeImport: Triple<String, IntArray, Int>? = null

    class ImportReport(val apps: Int, val folders: Int, val pages: Int)

    /** Ersetzt das Layout durch das nachgebaute. Das bisherige bleibt für „Rückgängig“ erhalten. */
    fun applyImport(l: Layout, cols: Int, rows: Int, dock: Int, report: ImportReport) {
        beforeImport = Triple(Store.encode(layout).toString(), intArrayOf(prefs.cols, prefs.rows), prefs.dockSlots)
        prefs.cols = cols
        prefs.rows = rows
        prefs.dockSlots = dock
        replaceLayout(l)
        store.flush(layout)
        layoutReplaced = true
        settingsChanged = true
        importReport = report
    }

    fun undoImport() {
        val b = beforeImport ?: return
        beforeImport = null
        prefs.cols = b.second[0]
        prefs.rows = b.second[1]
        prefs.dockSlots = b.third
        replaceLayout(Store.decode(org.json.JSONObject(b.first)))
        store.flush(layout)
        layoutReplaced = true
    }

    /** Hell, dunkel oder wie das System. Android merkt sich das und baut offene Fenster neu auf. */
    fun applyTheme() {
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (prefs.theme) { 1 -> UiModeManager.MODE_NIGHT_NO; 2 -> UiModeManager.MODE_NIGHT_YES; else -> UiModeManager.MODE_NIGHT_AUTO }
        )
    }

    init {
        apps.start()
        layout = store.load() ?: firstLayout().also { store.save(it) }
        tidy()
    }

    fun replaceLayout(l: Layout) {
        layout = l
        tidy()
    }

    fun save() = store.save(layout)

    /** Bringt Layout und Rastergröße in Einklang. */
    fun tidy() {
        val hidden = prefs.hidden
        if (hidden.isNotEmpty()) {
            val gone = { i: Item -> i.kind == Kind.APP && i.target in hidden }
            layout.items.filter { it.kind == Kind.FOLDER }.forEach { it.children.removeAll(gone) }
            layout.items.removeAll(gone)
            layout.collapseFolders()
        }
        val slots = prefs.dockSlots
        val extra = ArrayList<Item>()
        val seen = HashSet<Int>()
        for (i in layout.on(Item.DOCK).sortedBy { it.x }) {
            i.w = 1; i.h = 1; i.y = 0
            if (i.x >= slots || !seen.add(i.x)) extra += i
        }
        for (i in extra) {
            val free = (0 until slots).firstOrNull { it !in seen }
            if (free != null) {
                i.x = free
                seen += free
            } else {
                layout.items -= i
                Grid.addAnywhere(layout, i, prefs.cols, prefs.rows, layout.mainPage)
            }
        }
        Grid.refit(layout, prefs.cols, prefs.rows)
    }

    /** Entfernt Einträge deinstallierter Apps und biegt umbenannte Startpunkte gerade. */
    fun dropPackage(pkg: String) {
        fun gone(i: Item) = when (i.kind) {
            Kind.APP, Kind.WIDGET -> i.target.substringBefore('/') == pkg
            Kind.SHORTCUT -> i.target == pkg
            else -> false
        }
        layout.items.filter { it.kind == Kind.FOLDER }.forEach { it.children.removeAll(::gone) }
        layout.items.removeAll(::gone)
        layout.collapseFolders()
        save()
    }

    /**
     * Legt Apps, die seit dem letzten Vergleich dazugekommen sind, auf den Startbildschirm. Der Vergleich mit einer
     * gespeicherten Liste findet auch, was installiert wurde, während Senpu nicht lief. Beim ersten Mal wird nur gemerkt.
     */
    fun noteNewApps(): Boolean {
        if (!prefs.newApps) {
            if (prefs.knownPackages != null) prefs.knownPackages = null
            return false
        }
        val now = apps.all.map { it.pkg }.toSet()
        if (now.isEmpty()) return false
        val known = prefs.knownPackages
        // Bei einem Update oder deaktiviert fehlt eine App kurz in der Liste, neu ist sie danach nicht
        val still = known.orEmpty().filter { it in now || installed(it) }
        val next = still.toSet() + now
        if (next == known) return false
        prefs.knownPackages = next
        if (known == null) return false
        val placed = (layout.items + layout.items.flatMap { it.children }).filter { it.kind == Kind.APP }.map { it.target.substringBefore('/') }.toSet()
        val fresh = apps.visible(false).filter { it.pkg !in known && it.pkg !in placed && it.pkg != context.packageName }.distinctBy { it.pkg }
        fresh.forEach { a -> Grid.addAnywhere(layout, layout.newItem(Kind.APP).also { it.target = a.key }, prefs.cols, prefs.rows, layout.mainPage) }
        if (fresh.isNotEmpty()) save()
        return fresh.isNotEmpty()
    }

    private fun installed(pkg: String) = try {
        context.packageManager.getPackageInfo(pkg, 0) != null
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        false
    }

    fun repairComponents() {
        val pkgs = apps.all.groupBy { it.pkg }
        for (i in layout.items + layout.items.flatMap { it.children }) {
            if (i.kind == Kind.APP && apps.find(i.target) == null) pkgs[i.target.substringBefore('/')]?.firstOrNull()?.let { i.target = it.key }
        }
    }

    // --- Erster Start ---------------------------------------------------------------

    private fun firstLayout() = Layout().apply {
        pageCount = 1
        mainPage = 0
        val used = HashSet<String>()
        fun app(vararg intents: Intent): Item? {
            for (intent in intents) {
                val pkg = context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName ?: continue
                val a = apps.all.firstOrNull { it.pkg == pkg && it.key !in used } ?: continue
                used += a.key
                return newItem(Kind.APP).also { it.target = a.key }
            }
            return null
        }
        val dock = listOfNotNull(
            app(Intent(Intent.ACTION_DIAL)),
            app(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))),
        ).toMutableList()
        items += dock
        val all = newItem(Kind.ACTION).also { it.extra = Actions.DRAWER }
        dock += all
        items += all
        listOfNotNull(
            app(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")), Intent(Intent.ACTION_VIEW, Uri.parse("http://example.org"))),
            app(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), Intent(MediaStore.ACTION_IMAGE_CAPTURE)),
        ).forEach { dock += it; items += it }
        dock.take(prefs.dockSlots).forEachIndexed { n, i -> i.place(Item.DOCK, n, 0) }

        items += newItem(Kind.CLOCK).also { it.w = prefs.cols; it.h = 2; it.place(0, 0, 0) }
        val main = Intent.ACTION_MAIN
        val row = listOfNotNull(
            app(Intent(main).addCategory(Intent.CATEGORY_APP_MARKET)),
            app(Intent(main).addCategory(Intent.CATEGORY_APP_GALLERY)),
            app(Intent(main).addCategory(Intent.CATEGORY_APP_CALENDAR)),
        )
        row.forEachIndexed { n, i -> i.place(0, n % prefs.cols, prefs.rows - 1); if (i !in items) items += i }
    }
}
