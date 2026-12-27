// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Der Launcher, der vor Senpu da war: für den Umzug und für den Weg zurück. */
object OldHome {
    private val home get() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    /** Merkt sich den Standard, solange Senpu es selbst noch nicht ist. */
    fun remember(c: Context) {
        if (c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)) return
        val now = c.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return
        val name = ComponentName(now.packageName, now.name)
        if (name in all(c)) c.core.prefs.oldHome = name.flattenToString()
    }

    /** Alle anderen Launcher. Der Notfall-Startbildschirm der Einstellungen zählt nicht. */
    fun all(c: Context): List<ComponentName> = c.packageManager.queryIntentActivities(home, 0)
        .filter { it.activityInfo.packageName != c.packageName && it.activityInfo.packageName != "com.android.settings" && it.priority > -1000 }
        // Vorinstallierte zuerst, meist war das der bisherige
        .sortedByDescending { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM }
        .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }

    fun find(c: Context): ComponentName? {
        val list = all(c)
        return ComponentName.unflattenFromString(c.core.prefs.oldHome)?.takeIf { it in list } ?: list.firstOrNull()
    }

    fun label(c: Context, name: ComponentName): String = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(name.packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        name.packageName
    }
}
