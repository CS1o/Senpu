// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import io.github.cs1o.senpu.Core
import io.github.cs1o.senpu.Languages
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.OldHome
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.core
import io.github.cs1o.senpu.data.HomeCopy
import io.github.cs1o.senpu.data.T9
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.Popup
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.rounded

/**
 * Umzug vom alten Launcher. Kein Launcher gibt seine Anordnung freiwillig heraus, deshalb blättert
 * dieser Dienst den alten Startbildschirm einmal durch, liest App-Namen und Positionen und
 * schaltet sich danach selbst wieder ab. Gespeichert wird nur das fertige Layout.
 */
class ImportService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    private var banner: View? = null
    private lateinit var old: ComponentName
    private var names: Map<String, String> = emptyMap()
    private var width = 0
    private var height = 0

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        // Ohne bestätigten Umzug hat der Dienst nichts zu tun
        if (!core.prefs.importPending) return disableSelf()
        core.prefs.importPending = false
        old = OldHome.find(this) ?: return disableSelf()
        if (Build.VERSION.SDK_INT >= 33) setCacheEnabled(false)
        val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        width = b.width()
        height = b.height()
        showBanner()
        worker = Thread {
            val result = try {
                read()
            } catch (_: InterruptedException) {
                null
            } catch (_: RuntimeException) {
                null
            }
            main.post { finish(result) }
        }.also { it.start() }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        worker?.interrupt()
        hideBanner()
        return super.onUnbind(intent)
    }

    private fun finish(r: HomeCopy.Result?) {
        hideBanner()
        if (r != null && r.apps >= 2) core.applyImport(r.layout, r.cols, r.rows, r.dock, Core.ImportReport(r.apps, r.folders, r.layout.pageCount))
        else core.importReport = Core.ImportReport(0, 0, 0)
        startActivity(Intent(this, Launcher::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        disableSelf()
    }

    // --- Lesen -------------------------------------------------------------------------------

    private class Node(val info: AccessibilityNodeInfo, val label: String, val box: Rect, val key: String?)

    private fun read(): HomeCopy.Result? {
        names = appNames()
        if (!openOld()) return null
        val start = signature()
        // Zuerst ganz nach vorn. Bei Launchern mit Endlos-Scrollen endet das, sobald sich die erste Seite wiederholt
        val visited = ArrayList<String>()
        while (visited.size < MAX_PAGES) {
            val now = signature()
            if (now in visited) break
            visited += now
            if (!scroll(false)) break
            Thread.sleep(SETTLE)
            if (signature() == now) break
        }
        val pages = ArrayList<List<HomeCopy.Seen>>()
        val seen = ArrayList<String>()
        var mainPage = 0
        while (pages.size < MAX_PAGES) {
            val now = signature()
            if (now in seen) break
            if (now == start) mainPage = pages.size
            seen += now
            pages += page(pages.size)
            if (!scroll(true)) swipeLeft()
            Thread.sleep(SETTLE)
            if (!inOld() || signature() == now) break
        }
        return HomeCopy.build(pages, mainPage, width, height)
    }

    private fun openOld(): Boolean {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(old).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val until = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < until) {
            Thread.sleep(300)
            if (inOld() && nodes().any { it.key != null }) {
                Thread.sleep(SETTLE)
                return true
            }
        }
        return false
    }

    private fun root(): AccessibilityNodeInfo? =
        rootInActiveWindow?.takeIf { it.packageName == old.packageName } ?: windows.mapNotNull { it.root }.firstOrNull { it.packageName == old.packageName }

    private fun inOld() = rootInActiveWindow?.packageName == old.packageName

    private fun walk(n: AccessibilityNodeInfo?, depth: Int = 0, visit: (AccessibilityNodeInfo) -> Unit) {
        if (n == null || depth > 40) return
        if (n.isVisibleToUser) visit(n)
        for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1, visit)
    }

    /** Alles Beschriftete auf dem Bildschirm. Liegen zwei gleich beschriftete Ansichten übereinander, bleibt die größere. */
    private fun nodes(): List<Node> {
        val all = ArrayList<Node>()
        walk(root()) { n ->
            val label = (n.text?.takeIf { it.isNotBlank() } ?: n.contentDescription)?.toString()?.trim().orEmpty()
            if (label.isEmpty()) return@walk
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (r.width() < dp(24) || r.height() < dp(24) || r.centerX() !in 0..width || r.centerY() !in 0..height) return@walk
            all += Node(n, label, r, keyOf(label))
        }
        return all.sortedByDescending { it.box.width() * it.box.height() }.fold(ArrayList()) { kept, n ->
            if (n.key == null || kept.none { it.key == n.key && it.box.contains(n.box.centerX(), n.box.centerY()) }) kept += n
            kept
        }
    }

    private fun signature() = nodes().map { "${it.label}@${it.box.centerX() / 8},${it.box.centerY() / 8}" }.sorted().joinToString("|")

    private fun page(number: Int): List<HomeCopy.Seen> {
        val all = nodes()
        val folders = all.filter { isFolder(it) }.distinctBy { it.box }
        val icons = all.filter { n -> n.key != null && folders.none { it.box.contains(n.box) } }.filter { (it.info.isClickable || it.info.isLongClickable || it.info.parent?.isClickable == true) }
        // Kleine Knöpfe in Suchleisten heißen manchmal wie eine App. Das Dock zählt für sich, dort fehlen oft die Namen
        fun low(n: Node) = n.box.centerY() > height * 0.72f
        fun usual(l: List<Node>) = l.map { it.box.height() }.sorted().let { it.getOrNull(it.size / 2) } ?: 0
        val high = usual(icons.filterNot(::low))
        val dock = usual(icons.filter(::low))
        val found = icons.filter { it.box.height() > (if (low(it)) dock else high) * 0.55f }.map { HomeCopy.Seen(it.box.centerX(), it.box.centerY(), it.box.width(), it.box.height(), listOf(it.key!!)) }.toMutableList()
        for (f in folders) {
            val (title, apps) = folder(f, number) ?: continue
            if (apps.isNotEmpty()) found += HomeCopy.Seen(f.box.centerX(), f.box.centerY(), f.box.width(), f.box.height(), apps, title)
        }
        return found + strangers(found)
    }

    /**
     * Was sonst noch in der Dock-Reihe steht. Manche Launcher benennen dort Telefon oder Browser anders als die App,
     * oder es ist der Knopf für alle Apps. Bleibt etwas unbekannt, bleibt sein Platz wenigstens frei.
     */
    private fun strangers(found: List<HomeCopy.Seen>): List<HomeCopy.Seen> {
        val row = found.filter { it.y > height * 0.72f }.let { l -> l.maxOfOrNull { it.y }?.let { y -> l.filter { y - it.y < it.h / 2 } } } ?: return emptyList()
        val w = row.map { it.w }.sorted()[row.size / 2]
        val h = row.map { it.h }.sorted()[row.size / 2]
        val y = row.map { it.y }.sorted()[row.size / 2]
        val more = ArrayList<HomeCopy.Seen>()
        walk(root()) { n ->
            if (!n.isClickable && !n.isLongClickable) return@walk
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (kotlin.math.abs(r.centerY() - y) > h / 2 || r.width() !in w / 2..w * 8 / 5 || r.height() !in h / 2..h * 8 / 5) return@walk
            if ((row + more).any { kotlin.math.abs(it.x - r.centerX()) < w / 2 }) return@walk
            val label = T9.fold((n.contentDescription ?: n.text)?.toString().orEmpty()).trim()
            val id = n.viewIdResourceName?.substringAfter('/').orEmpty()
            val drawer = label in DRAWER_WORDS || label == T9.fold(Languages.of(this).getString(R.string.all_apps)) || DRAWER_IDS.any { it in id }
            val key = if (drawer) null else byRole(label)
            more += HomeCopy.Seen(r.centerX(), r.centerY(), r.width(), r.height(), listOfNotNull(key), null, drawer)
        }
        return more
    }

    /** „Browser“ oder „SMS“ heißt keine App, gemeint ist dann die Standard-App dafür. */
    private fun byRole(label: String): String? {
        val intent = ROLES.entries.firstOrNull { label in it.key }?.value?.invoke() ?: return null
        val a = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return null
        val own = core.apps.all.filter { it.pkg == a.packageName }
        return (own.firstOrNull { it.key.endsWith(a.name) } ?: own.firstOrNull())?.key
    }

    /** Geöffnet wird nur, was sich sicher als Ordner zu erkennen gibt. Sonst würde der Umzug Apps starten. */
    private fun isFolder(n: Node): Boolean {
        if (n.box.width() > width / 2 || !(n.info.isClickable || n.info.isLongClickable)) return false
        val text = n.info.contentDescription?.toString()?.lowercase().orEmpty()
        if (FOLDER_WORDS.any { it in text }) return true
        var hit = false
        walk(n.info) { c -> if (c.viewIdResourceName?.substringAfter('/')?.contains("folder", true) == true) hit = true }
        return hit
    }

    private fun folder(f: Node, page: Int): Pair<String, List<String>>? {
        val before = nodes().map { it.label to it.box }.toSet()
        if (!f.info.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return null
        Thread.sleep(SETTLE + 250)
        if (!inOld()) {
            back(page)
            return null
        }
        val apps = LinkedHashSet<String>()
        var title: String? = null
        walk(root()) { n -> if (title == null && n.isEditable) title = n.text?.toString()?.takeIf { n.hintText?.toString() != it } }
        for (n in 0 until 8) {
            // Das Namensfeld heißt manchmal wie eine App, zum Beispiel „Google“
            val shown = nodes().filter { it.key != null && !it.info.isEditable && (it.label to it.box) !in before && (it.info.isClickable || it.info.isLongClickable) }.sortedWith(compareBy({ it.box.centerY() / dp(24) }, { it.box.centerX() }))
            if (!apps.addAll(shown.map { it.key!! })) break
            if (!scroll(true)) break
            Thread.sleep(SETTLE)
        }
        back(page)
        val fromLabel = Regex("^[^:：]*[:：]\\s*(.*?)\\s*[,،、，(（].*$").find(f.info.contentDescription?.toString().orEmpty())?.groupValues?.get(1)
        val name = (title ?: fromLabel ?: f.info.text?.toString()).orEmpty().trim()
        return name.take(40) to apps.toList()
    }

    private fun back(page: Int) {
        performGlobalAction(GLOBAL_ACTION_BACK)
        Thread.sleep(SETTLE)
        if (inOld()) return
        // Aus Versehen woanders gelandet: alten Launcher holen und zur Seite zurückblättern
        if (!openOld()) return
        while (true) {
            val now = signature()
            if (!scroll(false)) break
            Thread.sleep(SETTLE)
            if (signature() == now) break
        }
        repeat(page) { scroll(true); Thread.sleep(SETTLE) }
    }

    /** Größte waagerecht blätterbare Fläche. */
    private fun scroll(forward: Boolean): Boolean {
        val wanted = if (forward) listOf(AccessibilityAction.ACTION_PAGE_RIGHT, AccessibilityAction.ACTION_SCROLL_RIGHT, AccessibilityAction.ACTION_SCROLL_FORWARD)
        else listOf(AccessibilityAction.ACTION_PAGE_LEFT, AccessibilityAction.ACTION_SCROLL_LEFT, AccessibilityAction.ACTION_SCROLL_BACKWARD)
        var best: AccessibilityNodeInfo? = null
        var size = 0
        walk(root()) { n ->
            val r = Rect().also { n.getBoundsInScreen(it) }
            val s = r.width() * r.height()
            if (r.width() > width / 2 && s > size && n.actionList.any { it in wanted }) {
                best = n
                size = s
            }
        }
        val n = best ?: return false
        return wanted.filter { it in n.actionList }.any { n.performAction(it.id) }
    }

    /** Für Launcher, die das Blättern nicht als Aktion anbieten. */
    private fun swipeLeft() {
        val y = height * 0.45f
        val path = Path().apply { moveTo(width * 0.85f, y); lineTo(width * 0.15f, y) }
        dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 220)).build(), null, null)
        Thread.sleep(300)
    }

    // --- App-Namen ---------------------------------------------------------------------------

    /** Der alte Launcher zeigt Namen in der Systemsprache, Senpu vielleicht in einer anderen. Beide zählen. */
    private fun appNames(): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        val system = Configuration(resources.configuration).apply { setLocales(Resources.getSystem().configuration.locales) }
        for (a in core.apps.all) {
            m.putIfAbsent(a.folded, a.key)
            val info = a.info.activityInfo
            val id = if (info.labelRes != 0) info.labelRes else info.applicationInfo.labelRes
            if (id != 0) try {
                m.putIfAbsent(T9.fold(packageManager.getResourcesForApplication(info.applicationInfo, system).getString(id)).trim(), a.key)
            } catch (_: PackageManager.NameNotFoundException) {
            } catch (_: Resources.NotFoundException) {
            }
        }
        return m
    }

    /** „Gmail, 3 Benachrichtigungen“ ist auch Gmail. */
    private fun keyOf(label: String): String? {
        val f = T9.fold(label).trim()
        names[f]?.let { return it }
        // „3 neue Nachrichten, WhatsApp“ und „WhatsApp (3)“ gibt es auch
        val parts = f.split(',', '،', '、', '，', '(', '（').map { it.trim(' ', ')', '）') }
        if (parts.size > 1) {
            names[parts[0]]?.let { return it }
            parts.filter { p -> p.isNotEmpty() && p.none { it.isDigit() } }.singleOrNull()?.let { p -> names[p]?.let { return it } }
        }
        // Lange Namen kürzen manche Launcher selbst
        if (f.length > 6 && f.endsWith("…")) return names.filterKeys { it.startsWith(f.dropLast(1).trim()) }.values.distinct().singleOrNull()
        return null
    }

    // --- Hinweis während des Umzugs ----------------------------------------------------------

    private fun showBanner() {
        val p = Palette(this)
        val v = label(Languages.of(this).getString(R.string.import_running), 15f, p.onPrimary, true).apply {
            background = p.primary(dp(24f).toFloat())
            setPadding(dp(20), dp(12), dp(20), dp(12))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.fitInsetsTypes = 0
        lp.y = getSystemService(WindowManager::class.java).maximumWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top + dp(8)
        try {
            getSystemService(WindowManager::class.java).addView(v, lp)
            banner = v
        } catch (_: RuntimeException) {
        }
    }

    private fun hideBanner() {
        banner?.let { getSystemService(WindowManager::class.java).removeView(it) }
        banner = null
    }

    companion object {
        private const val MAX_PAGES = 20
        private const val SETTLE = 650L
        private val DRAWER_IDS = listOf("all_apps", "allapps", "app_drawer", "drawer_button", "apps_button")
        private val DRAWER_WORDS = listOf(
            "apps", "all apps", "alle apps", "app drawer", "app-drawer", "apps list", "app list", "applications", "menu", "app-ubersicht", "app-übersicht", "anwendungen",
            "apps-liste", "liste der apps", "aplicaciones", "todas las aplicaciones", "toutes les applications", "app", "tutte le app", "aplicativos", "wszystkie aplikacje",
        ).map(T9::fold).toSet()
        private val ROLES: Map<Set<String>, () -> Intent> = mapOf(
            setOf("telefon", "phone", "dialer", "wahlen", "anrufen", "telephone", "telefono", "telefone", "телефон") to { Intent(Intent.ACTION_DIAL) },
            setOf("kontakte", "contacts", "people", "contactos", "contatti", "contatos", "контакты") to { Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI) },
            setOf("nachrichten", "sms", "sms/mms", "messages", "messaging", "messenger", "mensajes", "messaggi", "mensagens", "сообщения") to { Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")) },
            setOf("browser", "internet", "web", "navigateur", "navegador", "браузер") to { Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE) },
            setOf("kamera", "camera", "camara", "appareil photo", "fotocamera", "камера") to { Intent(MediaStore.ACTION_IMAGE_CAPTURE) },
            setOf("e-mail", "email", "mail", "correo", "почта") to { Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) },
            setOf("galerie", "gallery", "fotos", "photos", "galeria", "галерея") to { Intent(Intent.ACTION_VIEW).setType("image/*") },
        )
        private val FOLDER_WORDS = listOf(
            "folder", "ordner", "dossier", "carpeta", "cartella", "pasta", "папка", "klasör", "folderze", "teczka", "mapa:",
            "フォルダ", "폴더", "文件夹", "資料夾", "مجلد", "फ़ोल्डर", "फोल्डर", "map:",
        )

        /** Erklärt, was gleich passiert, und führt zum Schalter. */
        fun ask(a: Activity, old: ComponentName) {
            Popup(a).setTitle(R.string.import_title)
                .setMessage(a.getString(R.string.import_text, OldHome.label(a, old)))
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    a.core.prefs.oldHome = old.flattenToString()
                    a.core.prefs.importPending = true
                    LockService.openSettings(a)
                }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }
}
