// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.core
import io.github.cs1o.senpu.data.Grid
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.ui.Popup
import io.github.cs1o.senpu.ui.toast

/** Eine andere App möchte eine Verknüpfung oder ein Widget ablegen. Das passiert nur nach deiner Zustimmung. */
class PinActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(io.github.cs1o.senpu.Languages.wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val apps = getSystemService(LauncherApps::class.java)
        val request = apps.getPinItemRequest(intent)
        if (request == null || !request.isValid) return finish()
        val s = request.shortcutInfo
        val w = request.getAppWidgetProviderInfo(this)
        val name = (s?.shortLabel ?: s?.longLabel ?: w?.loadLabel(packageManager) ?: return finish()).toString()
        val pkg = s?.`package` ?: w!!.provider.packageName
        val from = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0))
        } catch (_: Exception) {
            pkg
        }
        Popup(this).setTitle(R.string.pin_title).setMessage(getString(R.string.pin_text, from, name))
            .setPositiveButton(R.string.add) { _, _ ->
                if (s != null) {
                    if (request.accept()) add(s, apps)
                } else {
                    val host = io.github.cs1o.senpu.ui.WidgetHost(applicationContext)
                    val id = host.allocateAppWidgetId()
                    val ok = AppWidgetManager.getInstance(this).bindAppWidgetIdIfAllowed(id, w!!.profile, w.provider, null)
                    if (ok && request.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) })) {
                        place(core.layout.newItem(Kind.WIDGET).also {
                            it.widgetId = id
                            it.target = w.provider.flattenToShortString()
                            it.w = w.targetCellWidth.coerceIn(1, core.prefs.cols).let { c -> if (w.targetCellWidth > 0) c else minOf(2, core.prefs.cols) }
                            it.h = w.targetCellHeight.coerceIn(1, core.prefs.rows).let { c -> if (w.targetCellHeight > 0) c else 2 }
                        })
                    } else {
                        host.deleteAppWidgetId(id)
                        toast(R.string.not_allowed)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    private fun add(s: android.content.pm.ShortcutInfo, apps: LauncherApps) {
        val item = core.layout.newItem(Kind.SHORTCUT).also {
            it.target = s.`package`
            it.extra = s.id
            it.title = (s.shortLabel ?: s.longLabel ?: "").toString()
        }
        try {
            apps.getShortcutBadgedIconDrawable(s, resources.displayMetrics.densityDpi)?.let { core.icons.saveImage("s_${item.id}.png", core.icons.plain(it)) }
        } catch (_: RuntimeException) {
        }
        place(item)
    }

    private fun place(item: Item) {
        val l = core.layout
        Grid.addAnywhere(l, item, core.prefs.cols, core.prefs.rows, l.mainPage)
        core.save()
        core.settingsChanged = true
        toast(R.string.added)
    }
}
