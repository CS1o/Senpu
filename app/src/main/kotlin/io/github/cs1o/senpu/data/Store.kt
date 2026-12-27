// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Speichert das Layout als JSON-Datei und erstellt Sicherungen. */
class Store(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "layout.json"))
    val images = File(context.filesDir, "img").apply { mkdirs() }
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun load(): Layout? = try {
        decode(JSONObject(String(file.readFully(), Charsets.UTF_8)))
    } catch (_: Exception) {
        null
    }

    /** Sammelt schnelle Änderungen und schreibt sie zusammen. */
    fun save(layout: Layout) {
        pending?.let { handler.removeCallbacks(it) }
        pending = Runnable { flush(layout) }.also { handler.postDelayed(it, 250) }
    }

    fun flush(layout: Layout) {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        val out = file.startWrite()
        try {
            out.write(encode(layout).toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }

    fun backup(layout: Layout, prefs: Prefs): String = JSONObject()
        .put("format", FORMAT)
        .put("version", 1)
        .put("layout", encode(layout))
        .put("settings", prefs.toJson())
        .put("images", JSONObject().also { o ->
            images.listFiles()?.forEach { o.put(it.name, Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
        })
        .toString(1)

    /** Liest eine Sicherung ein. Wirft bei fremden oder kaputten Dateien, bevor etwas geändert wird. */
    fun restore(text: String, prefs: Prefs): Layout {
        val o = JSONObject(text.replace(OLD_PACKAGE, context.packageName))
        require(o.optString("format") in setOf(FORMAT, OLD_FORMAT))
        val layout = decode(o.getJSONObject("layout"))
        val settings = o.getJSONObject("settings")
        val pics = o.optJSONObject("images")?.let { i ->
            i.keys().asSequence().filter { SAFE_NAME.matches(it) }.associateWith { Base64.decode(i.getString(it), Base64.NO_WRAP) }
        } ?: emptyMap()
        prefs.fromJson(settings)
        images.listFiles()?.forEach { it.delete() }
        pics.forEach { (name, data) -> File(images, name).writeBytes(data) }
        flush(layout)
        return layout
    }

    companion object {
        private const val FORMAT = "senpu-launcher"
        /** Bis Version 1.4 hieß der Launcher anders. Seine Sicherungen passen weiterhin. */
        private const val OLD_FORMAT = "faecher-launcher"
        private const val OLD_PACKAGE = "app.faecher.launcher"
        private val SAFE_NAME = Regex("[A-Za-z0-9_-]{1,64}\\.png")

        fun encode(l: Layout): JSONObject = JSONObject()
            .put("pages", l.pageCount)
            .put("main", l.mainPage)
            .put("items", JSONArray().also { a -> l.items.forEach { a.put(encode(it)) } })

        private fun encode(i: Item): JSONObject = JSONObject().put("id", i.id).put("kind", i.kind.name)
            .put("page", i.page).put("x", i.x).put("y", i.y).put("w", i.w).put("h", i.h).also { o ->
                if (i.target.isNotEmpty()) o.put("target", i.target)
                if (i.extra.isNotEmpty()) o.put("extra", i.extra)
                if (i.title.isNotEmpty()) o.put("title", i.title)
                if (i.widgetId >= 0) o.put("widget", i.widgetId)
                if (i.children.isNotEmpty()) o.put("children", JSONArray().also { a -> i.children.forEach { a.put(encode(it)) } })
            }

        fun decode(o: JSONObject): Layout = Layout().apply {
            pageCount = o.getInt("pages").coerceIn(1, 50)
            val a = o.optJSONArray("items") ?: JSONArray()
            for (n in 0 until a.length()) item(a.getJSONObject(n))?.let { items += it }
            pageCount = maxOf(pageCount, (items.maxOfOrNull { it.page } ?: 0) + 1).coerceAtMost(50)
            items.removeAll { it.page >= pageCount || it.page < Item.DOCK }
            mainPage = o.optInt("main").coerceIn(0, pageCount - 1)
        }

        private fun item(o: JSONObject): Item? {
            val kind = Kind.entries.firstOrNull { it.name == o.optString("kind") } ?: return null
            return Item(o.getLong2("id"), kind).apply {
                page = o.optInt("page")
                x = o.optInt("x").coerceAtLeast(0)
                y = o.optInt("y").coerceAtLeast(0)
                w = o.optInt("w", 1).coerceAtLeast(1)
                h = o.optInt("h", 1).coerceAtLeast(1)
                target = o.optString("target")
                extra = o.optString("extra")
                title = o.optString("title")
                widgetId = o.optInt("widget", -1)
                o.optJSONArray("children")?.let { a ->
                    for (n in 0 until a.length()) item(a.getJSONObject(n))?.let { it.page = Item.IN_FOLDER; children += it }
                }
            }
        }

        private fun JSONObject.getLong2(key: String) = optLong(key, 0)
    }
}
