// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import io.github.cs1o.senpu.ui.Palette

/** Ein installiertes Icon-Pack im ADW- oder GO-Format. */
class IconPack(context: Context, val pkg: String) {
    private val res: Resources = context.packageManager.getResourcesForApplication(pkg)
    private val map = HashMap<String, String>()
    private val back = ArrayList<String>()
    private var mask: String? = null
    private var upon: String? = null
    var scale = 1f
        private set

    init {
        parse()
    }

    /** Alle Icon-Namen für die Einzelauswahl. */
    val names: List<String> by lazy { map.values.distinct().sorted() }

    private fun parse() {
        val id = res.getIdentifier("appfilter", "xml", pkg)
        val parser: XmlPullParser
        if (id != 0) {
            parser = res.getXml(id)
        } else {
            val stream = try {
                res.assets.open("appfilter.xml")
            } catch (_: Exception) {
                return
            }
            parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(stream, "utf-8")
        }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) when (parser.name) {
                "item" -> {
                    val component = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    if (component != null && drawable != null) key(component)?.let { map.putIfAbsent(it, drawable) }
                }
                "iconback" -> for (i in 0 until parser.attributeCount) parser.getAttributeValue(i)?.let { back += it }
                "iconmask" -> if (parser.attributeCount > 0) mask = parser.getAttributeValue(0)
                "iconupon" -> if (parser.attributeCount > 0) upon = parser.getAttributeValue(0)
                "scale" -> scale = parser.getAttributeValue(null, "factor")?.toFloatOrNull()?.coerceIn(0.3f, 1.5f) ?: 1f
            }
            event = parser.next()
        }
    }

    /** „ComponentInfo{paket/klasse}“ zu „paket/klasse“ mit vollem Klassennamen. */
    private fun key(component: String): String? {
        val inner = component.substringAfter('{', "").substringBefore('}')
        return ComponentName.unflattenFromString(inner)?.flattenToString()
    }

    fun drawable(name: String): Drawable? {
        val id = res.getIdentifier(name, "drawable", pkg)
        return if (id == 0) null else try {
            res.getDrawable(id, null)
        } catch (_: Exception) {
            null
        }
    }

    fun forComponent(c: ComponentName): Drawable? = map[c.flattenToString()]?.let { drawable(it) }

    val hasFrame get() = back.isNotEmpty() || mask != null || upon != null
    fun backFor(c: ComponentName) = if (back.isEmpty()) null else drawable(back[(c.hashCode() and 0x7fffffff) % back.size])
    fun mask() = mask?.let { drawable(it) }
    fun upon() = upon?.let { drawable(it) }

    companion object {
        private val ACTIONS = listOf("org.adw.launcher.icons.ACTION_PICK_ICON", "org.adw.launcher.THEMES", "com.gau.go.launcherex.theme", "com.novalauncher.THEME")

        /** Paketname zu Anzeigename. */
        fun installed(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            return ACTIONS.flatMap { pm.queryIntentActivities(Intent(it), PackageManager.GET_META_DATA) }
                .distinctBy { it.activityInfo.packageName }
                .map { it.activityInfo.packageName to it.activityInfo.applicationInfo.loadLabel(pm).toString() }
                .sortedBy { it.second.lowercase() }
        }
    }
}

/** Zeichnet App-Icons in einheitlicher Größe als Bitmap. */
class Icons(private val context: Context, private val prefs: Prefs, private val imageDir: File) {
    /** Feste, großzügige Kantenlänge. Die Anzeige skaliert herunter. */
    val size: Int = (72 * context.resources.displayMetrics.density).toInt()
    private val packs = HashMap<String, IconPack?>()

    @Synchronized
    fun reset() = packs.clear()

    @Synchronized
    fun pack(pkg: String): IconPack? = packs.getOrPut(pkg) {
        try {
            IconPack(context, pkg)
        } catch (_: Exception) {
            null
        }
    }

    fun forApp(app: App): Bitmap {
        prefs.iconOverride(app.key)?.let { o -> override(o)?.let { return it } }
        val density = context.resources.displayMetrics.densityDpi
        val original by lazy { app.info.getIcon((density * 1.5f).toInt()) ?: context.packageManager.defaultActivityIcon }
        val pack = prefs.iconPack.takeIf { it.isNotEmpty() }?.let { pack(it) }
        if (pack != null) {
            pack.forComponent(app.component)?.let { return plain(it) }
            if (pack.hasFrame) return framed(pack, app.component, original)
        }
        if (prefs.themedIcons) themed(original)?.let { return it }
        return plain(original)
    }

    private fun override(value: String): Bitmap? = when {
        value.startsWith("file:") -> image(value.substring(5))
        value.startsWith("pack:") -> {
            val (pkg, name) = value.substring(5).split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            pack(pkg)?.drawable(name)?.let { plain(it) }
        }
        else -> null
    }

    fun image(name: String): Bitmap? = File(imageDir, File(name).name).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    fun saveImage(name: String, bitmap: Bitmap) {
        File(imageDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun plain(d: Drawable): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        // Adaptive Icons füllen die Fläche, ein kleiner Rand hält sie optisch gleich groß wie alte Icons
        val inset = if (d is AdaptiveIconDrawable) size / 24 else 0
        d.setBounds(inset, inset, size - inset, size - inset)
        d.draw(c)
        return b
    }

    private fun framed(pack: IconPack, component: ComponentName, icon: Drawable): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val full = { d: Drawable -> d.setBounds(0, 0, size, size); d }
        val layer = c.saveLayer(0f, 0f, size.toFloat(), size.toFloat(), null)
        val m = (size * (1 - pack.scale) / 2).toInt()
        icon.setBounds(m, m, size - m, size - m)
        icon.draw(c)
        pack.mask()?.let {
            // In der Maske ist undurchsichtig, was wegfällt
            val cut = c.saveLayer(0f, 0f, size.toFloat(), size.toFloat(), Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
            full(it).draw(c)
            c.restoreToCount(cut)
        }
        pack.backFor(component)?.let {
            val under = c.saveLayer(0f, 0f, size.toFloat(), size.toFloat(), Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER) })
            full(it).draw(c)
            c.restoreToCount(under)
        }
        c.restoreToCount(layer)
        pack.upon()?.let { full(it).draw(c) }
        return b
    }

    /** Einfarbiges Icon in den Farben des Hintergrundbilds, ab Android 13 und nur wenn die App eines mitbringt. */
    private fun themed(icon: Drawable): Bitmap? {
        if (Build.VERSION.SDK_INT < 33 || icon !is AdaptiveIconDrawable) return null
        val mono = icon.monochrome?.mutate() ?: return null
        val palette = Palette(context, prefs)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val inset = size / 24
        val inner = size - 2 * inset
        icon.setBounds(inset, inset, size - inset, size - inset)
        val path = android.graphics.Path(icon.iconMask)
        path.offset(inset - boundsLeft(path), inset - boundsTop(path))
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accentSoft })
        // Die Vorlage ist 108 breit, sichtbar sind die mittleren 72
        val extra = inner / 4
        mono.setBounds(inset - extra, inset - extra, size - inset + extra, size - inset + extra)
        mono.setTint(palette.onAccentSoft)
        c.clipPath(path)
        mono.draw(c)
        return b
    }

    private val box = android.graphics.RectF()
    private fun boundsLeft(p: android.graphics.Path): Float { p.computeBounds(box, true); return box.left }
    private fun boundsTop(p: android.graphics.Path): Float { p.computeBounds(box, true); return box.top }

    companion object {
        fun scaled(b: Bitmap, size: Int): Bitmap {
            val s = size.toFloat() / minOf(b.width, b.height)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val m = Matrix().apply { setScale(s, s); postTranslate((size - b.width * s) / 2, (size - b.height * s) / 2) }
            Canvas(out).drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            return out
        }
    }
}
