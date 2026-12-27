// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import java.text.Collator
import java.util.concurrent.Executors

/** [label] ist der angezeigte Name, [original] der von der App selbst. */
class App(val info: LauncherActivityInfo, val label: String, val original: String = label) {
    val component: ComponentName = info.componentName
    val key: String = component.flattenToShortString()
    val pkg: String = component.packageName
    val folded: String = T9.fold(label)
    val digits: String = T9.digits(folded)
    /** Umbenannte Apps findet die Suche auch unter dem alten Namen. */
    val foldedOriginal: String? = if (original == label) null else T9.fold(original)

    /** Buchstabe für die Leiste rechts. */
    val letter: Char = folded.firstOrNull { it.isLetterOrDigit() }?.let { if (it in 'a'..'z') it.uppercaseChar() else '#' } ?: '#'
}

/** Installierte Apps, ihre Icons und wie oft du sie vom Launcher aus öffnest. */
class Apps(private val context: Context, private val prefs: Prefs, private val icons: Icons) {
    interface Listener {
        fun onAppsChanged(removedPackage: String?)
        fun onIconsChanged()
    }

    val launcherApps: LauncherApps = context.getSystemService(LauncherApps::class.java)
    val user: UserHandle = Process.myUserHandle()
    var listener: Listener? = null

    @Volatile
    var all: List<App> = emptyList()
        private set
    private var byKey: Map<String, App> = emptyMap()
    private val cache = HashMap<String, Bitmap>()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val usage = context.getSharedPreferences("usage", Context.MODE_PRIVATE)
    private var generation = 0

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, u: UserHandle) { if (u == user) reload(packageName) }
        override fun onPackageAdded(packageName: String, u: UserHandle) { if (u == user) reload(null) }
        override fun onPackageChanged(packageName: String, u: UserHandle) {
            if (u != user) return
            cache.keys.removeAll { it.startsWith("$packageName/") }
            reload(null)
        }
        override fun onPackagesAvailable(names: Array<out String>, u: UserHandle, replacing: Boolean) { if (u == user) reload(null) }
        override fun onPackagesUnavailable(names: Array<out String>, u: UserHandle, replacing: Boolean) { if (u == user) reload(null) }
        override fun onShortcutsChanged(p: String, s: MutableList<android.content.pm.ShortcutInfo>, u: UserHandle) {
            if (u == user) listener?.onIconsChanged()
        }
    }

    fun start() {
        all = query()
        byKey = all.associateBy { it.key }
        launcherApps.registerCallback(callback, main)
        loadIcons()
    }

    fun stop() {
        launcherApps.unregisterCallback(callback)
        worker.shutdownNow()
    }

    private fun query(): List<App> {
        val collator = Collator.getInstance()
        return launcherApps.getActivityList(null, user)
            .map { info ->
                val own = info.label?.toString()?.trim().orEmpty().ifEmpty { info.componentName.packageName }
                App(info, prefs.appName(info.componentName.flattenToShortString()) ?: own, own)
            }
            .distinctBy { it.key }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    fun reload(removed: String?) {
        if (worker.isShutdown) return
        worker.execute {
            val fresh = query()
            main.post {
                all = fresh
                byKey = fresh.associateBy { it.key }
                // Bei einem Update meldet Android kurz „entfernt“, obwohl die App bleibt
                val gone = removed?.takeIf { p -> fresh.none { it.pkg == p } }
                listener?.onAppsChanged(gone)
                loadIcons()
            }
        }
    }

    fun find(key: String): App? = byKey[key]

    fun icon(key: String): Bitmap? = cache[key]

    /** Nach Wechsel von Icon-Pack, Farbe oder Größe. */
    fun resetIcons() {
        cache.clear()
        icons.reset()
        loadIcons()
    }

    private var day = java.time.LocalDate.now()

    /** Kalender-Icons mit Tageszahl gelten nur für heute. */
    fun checkDay() {
        val now = java.time.LocalDate.now()
        if (now == day) return
        day = now
        val old = all.filter { icons.isDaily(it) }
        if (old.isEmpty()) return
        old.forEach { cache -= it.key }
        loadIcons()
    }

    private fun loadIcons() {
        val run = ++generation
        val todo = all.filter { it.key !in cache }
        if (todo.isEmpty() || worker.isShutdown) return
        worker.execute {
            var batch = ArrayList<Pair<String, Bitmap>>()
            fun push() {
                val b = batch
                batch = ArrayList()
                main.post {
                    if (run == generation) {
                        b.forEach { cache[it.first] = it.second }
                        listener?.onIconsChanged()
                    }
                }
            }
            for (app in todo) {
                if (run != generation) return@execute
                try {
                    batch += app.key to icons.forApp(app)
                } catch (_: Exception) {
                } catch (_: OutOfMemoryError) {
                }
                if (batch.size >= 24) push()
            }
            if (batch.isNotEmpty()) push()
        }
    }

    // --- Sichtbarkeit -------------------------------------------------------------

    fun visible(includeHidden: Boolean): List<App> {
        if (includeHidden) return all
        val h = prefs.hidden
        return all.filter { it.key !in h }
    }

    fun hiddenApps(): List<App> = prefs.hidden.let { h -> all.filter { it.key in h } }

    fun search(text: String, t9: Boolean): List<App> {
        val needle = if (t9) text else T9.fold(text).trim()
        return visible(prefs.hiddenInSearch)
            .mapNotNull { a ->
                val names = listOfNotNull(a.folded, a.foldedOriginal).map { if (t9) T9.digits(it) else it }
                names.map { T9.rank(it, needle) }.filter { it >= 0 }.minOrNull()?.let { a to it }
            }
            .sortedWith(compareBy({ it.second }, { -launches(it.first.key) }))
            .map { it.first }
    }

    // --- Nutzung ------------------------------------------------------------------

    fun launches(key: String): Int = usage.getInt("n_$key", 0)
    private fun lastUsed(key: String): Long = usage.getLong("t_$key", 0)

    fun countLaunch(key: String) =
        usage.edit().putInt("n_$key", launches(key) + 1).putLong("t_$key", System.currentTimeMillis()).apply()

    fun recent(max: Int): List<App> = visible(false).filter { lastUsed(it.key) > 0 }.sortedByDescending { lastUsed(it.key) }.take(max)
    fun frequent(max: Int): List<App> = visible(false).filter { launches(it.key) > 0 }.sortedByDescending { launches(it.key) }.take(max)
}
