// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/** Sprache der App. Ab Android 13 verwaltet sie das System, davor merkt sie sich der Launcher selbst. */
object Languages {
    /** Muss zu res/xml/locales.xml und den Ordnern values-… passen. */
    val TAGS = listOf("de", "en", "ar", "es", "fr", "hi", "id", "it", "ja", "ko", "nl", "pl", "pt", "ru", "tr", "zh-CN")

    /** Name in der Sprache selbst, damit man sie auch in einer fremden Oberfläche findet. */
    fun name(tag: String): String {
        val l = Locale.forLanguageTag(tag)
        return (if (tag.contains('-')) l.getDisplayName(l) else l.getDisplayLanguage(l)).replaceFirstChar { it.titlecase(l) }
    }

    /** Leer bedeutet: wie das System. */
    fun current(c: Context): String {
        val tag = if (Build.VERSION.SDK_INT >= 33) c.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags() else c.core.prefs.language
        if (tag.isEmpty()) return ""
        val first = tag.substringBefore(',')
        return TAGS.firstOrNull { it == first } ?: TAGS.firstOrNull { it.substringBefore('-') == first.substringBefore('-') } ?: ""
    }

    /** Liefert true, wenn der Aufrufer seine Oberfläche selbst neu aufbauen muss. */
    fun choose(c: Context, tag: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
            return false
        }
        c.core.prefs.language = tag
        return true
    }

    /** Texte in der Sprache der App, auch in Diensten. Die laufen sonst in der Systemsprache. */
    fun of(c: Context): Context {
        val tag = current(c)
        return if (tag.isEmpty()) c else c.createConfigurationContext(Configuration(c.resources.configuration).apply { setLocales(LocaleList.forLanguageTags(tag)) })
    }

    /** Für Android 12: legt die gewählte Sprache über den Kontext eines Fensters. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("language", "").orEmpty()
        if (tag.isEmpty()) return base
        return base.createConfigurationContext(Configuration(base.resources.configuration).apply { setLocales(LocaleList.forLanguageTags(tag)) })
    }
}
