// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu

import android.app.Activity
import android.app.ActivityOptions
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.App
import io.github.cs1o.senpu.data.Apps
import io.github.cs1o.senpu.data.Gesture
import io.github.cs1o.senpu.data.Grid
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.overlay.DrawerOverlay
import io.github.cs1o.senpu.overlay.FanOverlay
import io.github.cs1o.senpu.overlay.FolderOverlay
import io.github.cs1o.senpu.overlay.HiddenOverlay
import io.github.cs1o.senpu.overlay.IconMenu
import io.github.cs1o.senpu.overlay.MenuOverlay
import io.github.cs1o.senpu.overlay.OverlayWindow
import io.github.cs1o.senpu.overlay.PanelOverlay
import io.github.cs1o.senpu.overlay.ResizeFrame
import io.github.cs1o.senpu.overlay.SearchOverlay
import io.github.cs1o.senpu.overlay.T9Overlay
import io.github.cs1o.senpu.overlay.WidgetPicker
import io.github.cs1o.senpu.screen.Auth
import io.github.cs1o.senpu.screen.SettingsActivity
import io.github.cs1o.senpu.screen.SettingsActivity.Companion.ownTask
import io.github.cs1o.senpu.service.Badges
import io.github.cs1o.senpu.service.LockService
import io.github.cs1o.senpu.service.ImportService
import io.github.cs1o.senpu.ui.Popup
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.Drag
import io.github.cs1o.senpu.ui.EditPanel
import io.github.cs1o.senpu.ui.Home
import io.github.cs1o.senpu.ui.IconStyle
import io.github.cs1o.senpu.ui.IconView
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.TouchRoot
import io.github.cs1o.senpu.ui.WidgetHost
import io.github.cs1o.senpu.ui.toast

/** Der Startbildschirm. Verbindet Zustand, Oberfläche und System. */
class Launcher : Activity(), Apps.Listener {
    lateinit var core: Core
        private set
    lateinit var palette: Palette
        private set
    lateinit var style: IconStyle
        private set
    lateinit var root: TouchRoot
        private set
    lateinit var home: Home
        private set
    lateinit var drag: Drag
        private set
    lateinit var overlays: OverlayWindow
        private set
    lateinit var widgetHost: WidgetHost
        private set
    lateinit var widgets: AppWidgetManager
        private set
    val insets = Rect()
    private var gestureBottom = 0
    /** Höhe der drei Android-Knöpfe, 0 bei Gesten. */
    var buttonBar = 0
        private set
    /** Darüber beginnt der Fächer: über den drei Knöpfen oder über dem Streifen für die Home-Geste. */
    val fanBase get() = maxOf(insets.bottom, gestureBottom)
    val prefs get() = core.prefs
    val apps get() = core.apps
    val layout get() = core.layout
    private var editPanel: EditPanel? = null
    private lateinit var wallpaper: WallpaperManager
    private var pendingWidget: PendingWidget? = null
    /** Bleibt beim Druck auf Home wahr, denn dabei pausiert Android den Launcher nur kurz. */
    private var visible = false

    private class PendingWidget(val id: Int, val info: AppWidgetProviderInfo)

    private val colorListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) updateColors(colors)
    }
    private val badgeListener = { home.refresh(); overlays.refresh() }

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(Languages.wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        core = applicationContext.core
        OldHome.remember(this)
        palette = Palette(this)
        style = IconStyle(this)
        style.badgeColor = if (palette.own) palette.primary[0] else palette.accent
        style.badgeText = palette.onPrimary
        style.mark = palette.mark
        style.onMark = palette.onMark
        widgets = AppWidgetManager.getInstance(this)
        widgetHost = WidgetHost(applicationContext)
        wallpaper = WallpaperManager.getInstance(this)
        drag = Drag(this)
        root = TouchRoot(this, drag)
        overlays = OverlayWindow(this)
        home = Home(this)
        root.addView(home)
        setContentView(root)
        window.setDecorFitsSystemWindows(false)
        window.navigationBarColor = Color.TRANSPARENT
        window.statusBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        root.setOnApplyWindowInsetsListener { _, wi ->
            val i = wi.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val now = Rect(i.left, i.top, i.right, i.bottom)
            // Bei Gesten ist der Streifen des Systems höher als die Leiste, und die lässt sich auch ganz ausblenden
            val swipe = wi.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
            buttonBar = wi.getInsets(WindowInsets.Type.tappableElement()).bottom
            if (now != insets || swipe != gestureBottom) {
                insets.set(now)
                gestureBottom = swipe
                home.onInsets()
                editPanel?.onInsets()
            }
            wi
        }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        apps.listener = this
        Badges.listeners += badgeListener
        wallpaper.addOnColorsChangedListener(colorListener, root.handler ?: android.os.Handler(mainLooper))
        core.repairComponents()
        core.noteNewApps()
        applySettings()
        home.workspace.goTo(layout.mainPage, false)
        state?.getInt("widget", -1)?.takeIf { it >= 0 }?.let { id -> widgets.getAppWidgetInfo(id)?.let { pendingWidget = PendingWidget(id, it) } }
        if (!prefs.welcomed) root.post { welcome() }
    }

    override fun onStart() {
        super.onStart()
        // Ein einzelnes defektes Widget darf den Launcher nicht mitreißen
        try {
            widgetHost.startListening()
        } catch (_: RuntimeException) {
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (core.iconsChanged) {
            core.iconsChanged = false
            apps.resetIcons()
        }
        if (core.layoutReplaced) {
            core.layoutReplaced = false
            home.forgetAll()
            actionIcons.clear()
            core.repairComponents()
            (layout.items + layout.items.flatMap { it.children }).filter { it.kind == Kind.SHORTCUT }.map { it.target }.distinct().forEach { repin(it) }
        }
        if (core.settingsChanged) {
            core.settingsChanged = false
            overlays.closeAll(false)
            applySettings()
        }
        if (core.recreate) {
            core.recreate = false
            recreate()
            return
        }
        apps.checkDay()
        home.refresh()
        root.post { importResult() }
    }

    override fun onStop() {
        super.onStop()
        visible = false
        try {
            widgetHost.stopListening()
        } catch (_: RuntimeException) {
        }
        core.store.flush(layout)
        overlays.closeAll(false)
        drag.cancel()
    }

    override fun onDestroy() {
        if (apps.listener === this) apps.listener = null
        Badges.listeners -= badgeListener
        wallpaper.removeOnColorsChangedListener(colorListener)
        overlays.destroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        pendingWidget?.let { out.putInt("widget", it.id) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            val clean = overlays.isEmpty && root.menu == null && editPanel == null
            overlays.closeAll(visible)
            root.closeMenu()
            leaveEdit()
            if (clean || !visible) home.workspace.goTo(layout.mainPage, visible)
        }
    }

    @Deprecated("Nur für Android 12, danach übernimmt der OnBackInvokedDispatcher")
    override fun onBackPressed() = back()

    private fun back() {
        when {
            root.menu != null -> root.closeMenu()
            root.findViewWithTag<View>(ResizeFrame.TAG) != null -> root.findViewWithTag<View>(ResizeFrame.TAG).performClick()
            overlays.back() -> {}
            editPanel != null -> leaveEdit()
            home.workspace.current != layout.mainPage -> home.workspace.goTo(layout.mainPage)
        }
    }

    // --- Aussehen ---------------------------------------------------------------------

    fun applySettings() {
        core.tidy()
        style.apply(prefs.iconScale, prefs.labelScale)
        style.folderGrid = prefs.folderPreview
        style.badges = prefs.badges
        if (style.shape != prefs.iconShape) {
            style.shape = prefs.iconShape
            actionIcons.clear()
        }
        updateColors(wallpaper.getWallpaperColors(WallpaperManager.FLAG_SYSTEM))
        home.applySettings()
        core.save()
    }

    private fun updateColors(colors: WallpaperColors?) {
        val dark = when (prefs.labelColor) {
            1 -> true
            2 -> false
            else -> colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        }
        style.labelColor = if (dark) 0xFF1B1B1B.toInt() else Color.WHITE
        style.shadow = !dark
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) bars else 0, bars)
        home.restyle()
    }

    /** Verschiebt das Hintergrundbild passend zur Seite. */
    fun wallpaperOffset(fraction: Float, pages: Int) {
        val token = root.windowToken ?: return
        val scroll = when (prefs.wallpaperScroll) {
            0 -> false
            1 -> true
            else -> prefs.wallpaperWide
        }
        wallpaper.setWallpaperOffsetSteps(if (pages > 1) 1f / (pages - 1) else 1f, 0f)
        wallpaper.setWallpaperOffsets(token, if (scroll && pages > 1) fraction.coerceIn(0f, 1f) else 0.5f, 0.5f)
    }

    override fun onAppsChanged(removedPackage: String?) {
        removedPackage?.let { core.dropPackage(it) }
        core.repairComponents()
        core.noteNewApps()
        home.rebuild()
        overlays.refresh()
    }

    override fun onIconsChanged() {
        home.refresh()
        overlays.refresh()
    }

    // --- Einträge ---------------------------------------------------------------------

    fun labelOf(i: Item): String = i.title.ifEmpty {
        when (i.kind) {
            Kind.APP -> apps.find(i.target)?.label ?: ""
            Kind.FOLDER -> getString(R.string.folder)
            Kind.ACTION -> actionName(i.extra)
            Kind.CLOCK -> getString(R.string.clock)
            else -> ""
        }
    }

    private val actionIcons = HashMap<String, Bitmap>()

    fun bitmapOf(i: Item): Bitmap? = when (i.kind) {
        Kind.APP -> apps.icon(i.target)
        Kind.ACTION -> actionIcons.getOrPut(i.extra) { ActionIcons.bitmap(this, palette, i.extra, core.icons.size) }
        Kind.SHORTCUT, Kind.LEGACY_SHORTCUT -> actionIcons.getOrPut("item" + i.id) { core.icons.image("s_${i.id}.png") ?: ActionIcons.bitmap(this, palette, "", core.icons.size) }
        else -> null
    }

    fun badgeOf(i: Item): Int = if (!prefs.badges) 0 else when (i.kind) {
        Kind.APP -> Badges.count(i.target.substringBefore('/'))
        Kind.FOLDER -> i.children.filter { it.kind == Kind.APP }.map { it.target.substringBefore('/') }.distinct().sumOf { Badges.count(it) }
        else -> 0
    }

    fun bind(v: IconView, i: Item) {
        v.label = labelOf(i)
        v.badge = badgeOf(i)
        if (i.kind == Kind.FOLDER) {
            v.preview = i.children.take(style.folderGrid * style.folderGrid).map { bitmapOf(it) }
        } else {
            v.preview = null
            v.bitmap = bitmapOf(i)
        }
    }

    fun click(i: Item, v: View) {
        if (editing) {
            leaveEdit()
            return
        }
        when (i.kind) {
            Kind.APP -> apps.find(i.target)?.let { launch(it, v) } ?: toast(R.string.app_missing)
            Kind.FOLDER -> overlays.show(FolderOverlay(this, i))
            Kind.ACTION -> perform(i.extra)
            Kind.SHORTCUT -> guarded { apps.launcherApps.startShortcut(i.target, i.extra, v.clipBounds, reveal(v), apps.user) }
            Kind.LEGACY_SHORTCUT -> guarded { startActivity(safeIntent(i.extra), reveal(v)) }
            else -> {}
        }
    }

    /** Verknüpfungen dürfen nur fremde, frei zugängliche Ziele öffnen und keine Rechte weitergeben. */
    private fun safeIntent(uri: String): Intent {
        val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
        intent.selector = null
        intent.clipData = null
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val target = intent.resolveActivityInfo(packageManager, 0)
        if (target == null || !target.exported || target.packageName == packageName) throw ActivityNotFoundException()
        return intent
    }

    fun launch(app: App, v: View?) {
        // Der eigene Eintrag in der App-Liste führt in die Einstellungen, denn der Launcher ist ja schon offen
        if (app.pkg == packageName) return perform(Actions.SETTINGS)
        apps.countLaunch(app.key)
        val r = v?.let { val p = IntArray(2); it.getLocationOnScreen(p); Rect(p[0], p[1], p[0] + it.width, p[1] + it.height) }
        guarded { apps.launcherApps.startMainActivity(app.component, apps.user, r, v?.let { reveal(it) }) }
    }

    private fun reveal(v: View): Bundle = ActivityOptions.makeClipRevealAnimation(v, 0, 0, v.width, v.height).toBundle()

    fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            toast(R.string.app_missing)
        } catch (_: SecurityException) {
            toast(R.string.not_allowed)
        } catch (_: IllegalStateException) {
            toast(R.string.not_allowed)
        } catch (_: java.net.URISyntaxException) {
            toast(R.string.app_missing)
        }
    }

    fun open(intent: Intent) = guarded { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    fun openClock() = open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    fun openCalendar() = open(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(System.currentTimeMillis().toString()).build()))

    // --- Aktionen und Gesten ----------------------------------------------------------

    fun gesture(g: Gesture) {
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        perform(prefs.gesture(g))
    }

    fun perform(action: String) {
        when (action) {
            Actions.DRAWER -> overlays.show(DrawerOverlay(this))
            Actions.T9 -> overlays.show(T9Overlay(this))
            Actions.SEARCH -> overlays.show(SearchOverlay(this))
            Actions.EDIT -> enterEdit()
            Actions.MENU -> overlays.show(MenuOverlay(this))
            Actions.LOCK -> LockService.lock(this)
            Actions.NOTIFICATIONS -> LockService.notifications(this)
            Actions.PANEL -> overlays.show(PanelOverlay(this))
            Actions.FAN -> overlays.show(FanOverlay(this, false))
            Actions.HIDDEN -> openHidden()
            Actions.SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java).ownTask())
            else -> if (action.startsWith(Actions.APP)) apps.find(action.substring(Actions.APP.length))?.let { launch(it, null) } ?: toast(R.string.app_missing)
        }
    }

    fun openHidden() {
        if (prefs.hidden.isEmpty()) {
            toast(R.string.hidden_empty)
            return
        }
        if (prefs.hiddenLock) Auth.ask(this) { overlays.show(HiddenOverlay(this)) } else overlays.show(HiddenOverlay(this))
    }

    fun actionName(action: String): String = actionName(this, action)

    // --- Langer Druck -------------------------------------------------------------------

    /** Zeigt das Menü zum Icon und hält es zum Ziehen bereit. [isNew]: kommt aus der App-Übersicht. */
    fun longPress(v: View, item: Item, isNew: Boolean, root: TouchRoot) {
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        if (editPanel == null || item.kind == Kind.WIDGET || item.kind == Kind.CLOCK) root.openMenu(IconMenu(this, root, v, item, isNew))
        if (!prefs.locked && !(isNew && item.target in prefs.hidden)) drag.arm(v, item, isNew, root)
    }

    fun shortcutsFor(pkg: String): List<ShortcutInfo> {
        if (!apps.launcherApps.hasShortcutHostPermission()) return emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(pkg)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        return try {
            apps.launcherApps.getShortcuts(q, apps.user).orEmpty().filter { it.isEnabled }.sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank })).take(4)
        } catch (_: IllegalStateException) {
            emptyList()
        }
    }

    fun remove(i: Item) {
        if (i.kind == Kind.WIDGET && i.widgetId >= 0) {
            widgetHost.deleteAppWidgetId(i.widgetId)
            home.forgetWidget(i.widgetId)
        }
        for (s in listOf(i) + i.children) if (s.kind == Kind.SHORTCUT || s.kind == Kind.LEGACY_SHORTCUT) java.io.File(core.store.images, "s_${s.id}.png").delete()
        layout.detach(i)
        layout.collapseFolders()
        if (i.kind == Kind.SHORTCUT) repin(i.target)
        changed()
    }

    /** Meldet Android, welche Shortcuts einer App noch gebraucht werden. */
    private fun repin(pkg: String) {
        val ids = (layout.items + layout.items.flatMap { it.children }).filter { it.kind == Kind.SHORTCUT && it.target == pkg }.map { it.extra }
        guarded { apps.launcherApps.pinShortcuts(pkg, ids, apps.user) }
    }

    fun changed() {
        core.save()
        home.rebuild()
        overlays.refresh()
    }

    fun uninstall(pkg: String) = open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)))
    fun appInfo(component: ComponentName) = guarded { apps.launcherApps.startAppDetailsActivity(component, apps.user, null, null) }

    /** Eigener Name für eine App, gilt überall im Launcher, oder für einen Ordner. */
    fun rename(i: Item) {
        val app = if (i.kind == Kind.APP) apps.find(i.target) ?: return else null
        val input = android.widget.EditText(this).apply {
            setText(app?.label ?: i.title)
            hint = app?.original ?: getString(R.string.folder)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(android.text.InputFilter.LengthFilter(40))
            setSelection(text.length)
        }
        val box = android.widget.FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        val popup = Popup(this).setTitle(R.string.rename)
        if (app != null) popup.setMessage(R.string.rename_app_text)
        popup.setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (app == null) {
                    i.title = name
                    changed()
                } else {
                    prefs.setAppName(app.key, name.takeIf { it != app.original })
                    apps.reload(null)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .withKeyboard().show()
        input.requestFocus()
    }

    fun hide(app: App) {
        prefs.hidden = prefs.hidden + app.key
        core.tidy()
        changed()
        toast(R.string.hidden_done)
    }

    // --- Bearbeiten -------------------------------------------------------------------------

    val editing get() = editPanel != null

    fun enterEdit(tab: Int = 0) {
        overlays.closeAll(true)
        if (editPanel != null) return
        editPanel = EditPanel(this, tab).also { root.addView(it) }
        home.setEditing(true)
        // Vorarbeit für die Ordnervorschläge, damit sie beim Öffnen gleich da sind
        core.topics.sort(apps.visible(false))
    }

    fun leaveEdit() {
        val p = editPanel ?: return
        editPanel = null
        home.setEditing(false)
        p.dismiss()
    }

    /** Legt einen neuen Eintrag auf die aktuelle Seite, notfalls auf die nächste mit Platz. */
    fun addToHome(i: Item) {
        val page = home.workspace.current
        Grid.addAnywhere(layout, i, prefs.cols, prefs.rows, page)
        changed()
        if (i.page != page) home.workspace.goTo(i.page)
    }

    // --- Widgets und Verknüpfungen --------------------------------------------------------

    fun pickWidget() = overlays.show(WidgetPicker(this))

    fun addWidget(info: AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        val p = PendingWidget(id, info)
        pendingWidget = p
        if (widgets.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) configure(p) else {
            val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            guarded { startActivityForResult(ask, REQ_BIND) }
        }
    }

    private fun configure(p: PendingWidget) {
        val optional = p.info.widgetFeatures and
            (AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) ==
            (AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE)
        if (p.info.configure == null || optional) {
            finishWidget(p)
            return
        }
        try {
            widgetHost.startAppWidgetConfigureActivityForResult(this, p.id, 0, REQ_CONFIGURE, null)
        } catch (_: ActivityNotFoundException) {
            finishWidget(p)
        } catch (_: SecurityException) {
            finishWidget(p)
        }
    }

    private fun finishWidget(p: PendingWidget) {
        pendingWidget = null
        val (w, h) = home.spanFor(p.info)
        val item = layout.newItem(Kind.WIDGET).also {
            it.widgetId = p.id
            it.target = p.info.provider.flattenToShortString()
            it.w = w
            it.h = h
        }
        addToHome(item)
    }

    fun pickShortcut(info: LauncherActivityInfo) {
        val sender = apps.launcherApps.getShortcutConfigActivityIntent(info) ?: return toast(R.string.not_allowed)
        try {
            startIntentSenderForResult(sender, REQ_SHORTCUT, null, 0, 0, 0)
        } catch (_: Exception) {
            toast(R.string.app_missing)
        }
    }

    @Deprecated("Ohne Zusatzbibliothek gibt es dafür keinen Ersatz")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        when (request) {
            REQ_BIND, REQ_CONFIGURE -> {
                val p = pendingWidget ?: return
                if (result != RESULT_OK) {
                    pendingWidget = null
                    widgetHost.deleteAppWidgetId(p.id)
                } else if (request == REQ_BIND) configure(p) else finishWidget(p)
            }
            REQ_SHORTCUT -> if (result == RESULT_OK && data != null) shortcutResult(data)
            REQ_ROLE -> if (result != RESULT_OK) toast(R.string.default_later)
        }
    }

    @Suppress("DEPRECATION")
    private fun shortcutResult(data: Intent) {
        apps.launcherApps.getPinItemRequest(data)?.let { r ->
            val s = r.shortcutInfo
            if (r.isValid && s != null && r.accept()) addShortcut(s)
            return
        }
        val target = data.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT) ?: return
        val item = layout.newItem(Kind.LEGACY_SHORTCUT)
        item.title = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME).orEmpty()
        item.extra = target.toUri(Intent.URI_INTENT_SCHEME)
        val icon = data.getParcelableExtra<Bitmap>(Intent.EXTRA_SHORTCUT_ICON)
            ?: data.getParcelableExtra<Intent.ShortcutIconResource>(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)?.let { r ->
                try {
                    val res = packageManager.getResourcesForApplication(r.packageName)
                    core.icons.plain(res.getDrawable(res.getIdentifier(r.resourceName, null, null), null))
                } catch (_: Exception) {
                    null
                }
            }
        icon?.let { core.icons.saveImage("s_${item.id}.png", io.github.cs1o.senpu.data.Icons.scaled(it, core.icons.size)) }
        addToHome(item)
    }

    fun shortcutItem(s: ShortcutInfo): Item = layout.newItem(Kind.SHORTCUT).also { i ->
        i.target = s.`package`
        i.extra = s.id
        i.title = (s.shortLabel ?: s.longLabel ?: "").toString()
        try {
            apps.launcherApps.getShortcutBadgedIconDrawable(s, resources.displayMetrics.densityDpi)?.let { core.icons.saveImage("s_${i.id}.png", core.icons.plain(it)) }
        } catch (_: RuntimeException) {
        }
    }

    fun addShortcut(s: ShortcutInfo) = addToHome(shortcutItem(s))

    // --- Standard-Launcher ------------------------------------------------------------------

    fun isDefault() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

    fun askDefault() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME)) guarded { startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE) }
        else open(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    /** Beim ersten Start: alte Anordnung nachbauen oder leer beginnen. */
    private fun welcome() {
        prefs.welcomed = true
        if (isFinishing) return
        val old = OldHome.find(this)
        val default = { if (!isDefault()) askDefault() }
        if (old == null) {
            if (isDefault()) return
            Popup(this).setTitle(R.string.welcome_title).setLogo().setMessage(R.string.welcome_text)
                .setPositiveButton(R.string.set_default) { _, _ -> default() }
                .setNegativeButton(R.string.later, null).show()
            return
        }
        Popup(this).setTitle(R.string.welcome_title).setLogo()
            .setMessage(R.string.welcome_choice)
            .setItems(
                arrayOf(getString(R.string.start_import), getString(R.string.restore), getString(R.string.start_clean)),
                listOf(getString(R.string.start_import_text, OldHome.label(this, old)), getString(R.string.restore_text), getString(R.string.start_clean_text)),
            ) { _, i ->
                when (i) {
                    0 -> ImportService.ask(this, old)
                    1 -> startActivity(SettingsActivity.page(this, SettingsActivity.SYSTEM).ownTask())
                    else -> default()
                }
            }
            .show()
    }

    private var importShown = false

    /** Nach dem Umzug: Ergebnis zeigen und Rückweg anbieten. Bleibt stehen, bis du dich entschieden hast. */
    private fun importResult() {
        val r = core.importReport ?: return
        if (importShown || isFinishing || isDestroyed) return
        importShown = true
        val default = { if (!isDefault()) askDefault() }
        if (r.apps == 0) {
            Popup(this).setTitle(R.string.import_failed).setMessage(R.string.import_failed_text)
                .setPositiveButton(android.R.string.ok) { _, _ -> core.importReport = null; default() }.setCancelable(false).show()
            return
        }
        Popup(this).setTitle(R.string.import_done)
            .setMessage(getString(R.string.import_done_text, r.apps, r.folders, r.pages))
            .setPositiveButton(R.string.keep) { _, _ -> core.importReport = null; default() }
            .setNegativeButton(R.string.undo) { _, _ -> core.importReport = null; core.undoImport(); recreate() }
            .setCancelable(false).show()
    }

    companion object {
        private const val REQ_BIND = 1
        private const val REQ_CONFIGURE = 2
        private const val REQ_SHORTCUT = 3
        private const val REQ_ROLE = 4

        fun actionName(c: android.content.Context, action: String): String = when (action) {
            Actions.DRAWER -> c.getString(R.string.all_apps)
            Actions.T9 -> c.getString(R.string.t9)
            Actions.SEARCH -> c.getString(R.string.search)
            Actions.EDIT -> c.getString(R.string.edit_home)
            Actions.MENU -> c.getString(R.string.menu)
            Actions.LOCK -> c.getString(R.string.lock_screen)
            Actions.NOTIFICATIONS -> c.getString(R.string.notifications)
            Actions.PANEL -> c.getString(R.string.panel)
            Actions.FAN -> c.getString(R.string.fan)
            Actions.HIDDEN -> c.getString(R.string.hidden_apps)
            Actions.SETTINGS -> c.getString(R.string.settings)
            Actions.NONE -> c.getString(R.string.no_action)
            else -> if (action.startsWith(Actions.APP)) c.core.apps.find(action.substring(Actions.APP.length))?.label ?: c.getString(R.string.app_missing) else ""
        }
    }
}
