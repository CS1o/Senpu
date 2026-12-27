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
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.time.LocalDate
import io.github.cs1o.senpu.ui.IconShape
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.PathParser

/** Ein installiertes Icon-Pack im ADW- oder GO-Format. */
class IconPack(context: Context, val pkg: String) {
    private val res: Resources = context.packageManager.getResourcesForApplication(pkg)
    private val map = HashMap<String, String>()
    private val back = ArrayList<String>()
    private var mask: String? = null
    private var upon: String? = null
    /** Umriss, den das Pack für Apps ohne eigenes Icon vorgibt (OnePlus). */
    var outline: Path? = null
        private set
    /** Kalender: Komponente zum Namensanfang, dahinter steht der Tag. */
    private val calendars = HashMap<String, String>()
    /** Icons, die sich aus einer Beschreibung in res/raw zusammensetzen (OnePlus). */
    private val dynamic = HashMap<String, String>()
    var scale = 1f
        private set

    init {
        parse()
    }

    /** Alle Icon-Namen für die Einzelauswahl. */
    val names: List<String> by lazy { (map.values + extraNames()).distinct().sorted() }

    private fun parse() {
        val id = filterId(res, pkg)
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
                    val xml = parser.getAttributeValue(null, "xml")
                    if (component != null) key(component)?.let { k ->
                        if (drawable != null) map.putIfAbsent(k, drawable)
                        if (xml != null) dynamic.putIfAbsent(k, xml)
                    }
                }
                "calendar" -> {
                    val prefix = parser.getAttributeValue(null, "prefix")
                    if (prefix != null) parser.getAttributeValue(null, "component")?.let { key(it) }?.let { calendars[it] = prefix }
                }
                "adaptive_path" -> outline = parser.getAttributeValue(null, "value")?.let { PathParser.parse(it) }
                "iconback" -> for (i in 0 until parser.attributeCount) parser.getAttributeValue(i)?.let { back += it }
                "iconmask" -> if (parser.attributeCount > 0) mask = parser.getAttributeValue(0)
                "iconupon" -> if (parser.attributeCount > 0) upon = parser.getAttributeValue(0)
                "scale" -> scale = parser.getAttributeValue(null, "factor")?.toFloatOrNull()?.coerceIn(0.3f, 1.5f) ?: 1f
            }
            event = parser.next()
        }
    }

    /** Icons, die keiner App zugeordnet sind, stehen nur in der Liste für die Auswahl. */
    private fun extraNames(): List<String> = try {
        val id = res.getIdentifier("drawable", "xml", pkg)
        val parser: XmlPullParser = if (id != 0) res.getXml(id) else XmlPullParserFactory.newInstance().newPullParser().apply { setInput(res.assets.open("drawable.xml"), "utf-8") }
        val out = ArrayList<String>()
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") parser.getAttributeValue(null, "drawable")?.let { out += it }
            parser.next()
        }
        out.filter { res.getIdentifier(it, "drawable", pkg) != 0 }
    } catch (_: Exception) {
        emptyList()
    }

    /** „ComponentInfo{paket/klasse}“ zu „paket/klasse“ mit vollem Klassennamen. */
    private fun key(component: String): String? {
        val inner = component.substringAfter('{', "").substringBefore('}')
        return ComponentName.unflattenFromString(inner)?.flattenToString()
    }

    fun drawable(name: String): Drawable? {
        val id = res.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: res.getIdentifier(name, "mipmap", pkg)
        return if (id == 0) null else try {
            res.getDrawable(id, null)
        } catch (_: Exception) {
            null
        }
    }

    /** Pakete, für die das Pack genau ein Icon kennt. Hilft, wenn eine App ihren Startpunkt umbenannt hat. */
    private val byPackage: Map<String, String> by lazy {
        map.entries.groupBy({ it.key.substringBefore('/') }, { it.value }).filterValues { it.distinct().size == 1 }.mapValues { it.value[0] }
    }

    /** Zeigt das Icon den Tag, muss es um Mitternacht neu gezeichnet werden. */
    fun isDaily(c: ComponentName) = c.flattenToString().let { it in calendars || it in dynamic }

    fun forComponent(c: ComponentName): Drawable? {
        val k = c.flattenToString()
        val day = LocalDate.now().dayOfMonth
        calendars[k]?.let { drawable(it + day) }?.let { return it }
        dynamic[k]?.let { dayIcon(it, day) }?.let { return it }
        return static(c)
    }

    /** Hintergrund mit dem Tag darauf. Andere bewegte Icons wie Wetter oder Uhrzeiger bleiben beim festen Bild. */
    private fun dayIcon(name: String, day: Int): Drawable? = try {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        var back: String? = null
        var size = 0f
        res.openRawResource(res.getIdentifier(name, "raw", pkg)).use { stream ->
            parser.setInput(stream, "utf-8")
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) when {
                    parser.name == "drawable" && back == null -> back = parser.getAttributeValue(null, "res")
                    parser.name == "item" && parser.getAttributeValue(null, "key") == "day" -> size = parser.getAttributeValue(null, "textSize")?.removeSuffix("dp")?.toFloatOrNull() ?: 20f
                }
                parser.next()
            }
        }
        if (size == 0f) null else back?.let { drawable(it) }?.let { DayDrawable(it, day.toString(), size / 54f) }
    } catch (_: Exception) {
        null
    }

    /** Für System-Apps ohne Eintrag: Bild mit einem üblichen Namen, zum Beispiel für die Telefon-App. */
    fun forRole(names: List<String>): Drawable? = names.firstNotNullOfOrNull { drawable(it) }

    private fun static(c: ComponentName): Drawable? = (map[c.flattenToString()] ?: byPackage[c.packageName])?.let { drawable(it) }

    val hasFrame get() = back.isNotEmpty() || mask != null || upon != null
    fun backFor(c: ComponentName) = if (back.isEmpty()) null else drawable(back[(c.hashCode() and 0x7fffffff) % back.size])
    fun mask() = mask?.let { drawable(it) }
    fun upon() = upon?.let { drawable(it) }

    companion object {
        private val ACTIONS = listOf("org.adw.launcher.icons.ACTION_PICK_ICON", "org.adw.launcher.THEMES", "com.gau.go.launcherex.theme", "com.novalauncher.THEME",
            "net.oneplus.launcher.icons.ACTION_PICK_ICON", "com.anddoes.launcher.THEME", "com.teslacoilsw.launcher.THEME", "com.fede.launcher.THEME_ICONPACK",
            "ch.deletescape.lawnchair.ICONPACK", "com.dlto.atom.launcher.THEME", "com.phonemetra.turbo.launcher.icons.ACTION_PICK_ICON")

        private fun filterId(res: Resources, pkg: String) = res.getIdentifier("appfilter", "xml", pkg)

        private fun hasFilter(pm: PackageManager, pkg: String) = try {
            val res = pm.getResourcesForApplication(pkg)
            filterId(res, pkg) != 0 || "appfilter.xml" in res.assets.list("").orEmpty()
        } catch (_: Exception) {
            false
        }

        /** Paketname zu Anzeigename. */
        fun installed(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            val declared = ACTIONS.flatMap { pm.queryIntentActivities(Intent(it), 0) }.map { it.activityInfo.applicationInfo }
            // Packs der Hersteller melden sich nicht immer an, zu erkennen sind sie an ihrer Zuordnungsliste
            val quiet = pm.getInstalledApplications(0).filter { "icon" in it.packageName.lowercase() && it.packageName != context.packageName && hasFilter(pm, it.packageName) }
            return (declared + quiet).distinctBy { it.packageName }
                .map { it.packageName to it.loadLabel(pm).toString() }
                .sortedBy { it.second.lowercase() }
        }
    }
}

/** Kalenderblatt eines Icon-Packs mit dem heutigen Tag. */
private class DayDrawable(private val back: Drawable, private val day: String, private val share: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }

    override fun draw(c: Canvas) {
        back.bounds = bounds
        back.draw(c)
        paint.textSize = bounds.height() * share
        c.drawText(day, bounds.exactCenterX(), bounds.exactCenterY() - (paint.ascent() + paint.descent()) / 2, paint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(f: android.graphics.ColorFilter?) = Unit
    @Deprecated("Von Android vorgegeben")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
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
            roles[app.pkg]?.let { pack.forRole(it) }?.let { return plain(it) }
            if (pack.hasFrame) return framed(pack, app.component, original)
        }
        if (prefs.themedIcons) themed(original)?.let { return it }
        val box = box()
        val path = IconShape.path(prefs.iconShape, box) ?: pack?.outline?.let { IconShape.fit(it, box) }
        return if (path == null) plain(original) else shaped(original, path, box)
    }

    /** Hat das gewählte Pack für diese App ein Icon, das sich täglich ändert? */
    fun isDaily(app: App): Boolean = prefs.iconPack.isNotEmpty() && pack(prefs.iconPack)?.isDaily(app.component) == true

    /** Aufgabe mancher vorinstallierter Apps mit üblichen Bildnamen in Icon-Packs. Jeder Hersteller hat andere Apps dafür. */
    private val roles: Map<String, List<String>> by lazy {
        val pm = context.packageManager
        val main = Intent.ACTION_MAIN
        listOf(
            Intent(Intent.ACTION_DIAL) to "phone dialer",
            Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:")) to "message messages messaging sms",
            Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA) to "camera",
            Intent(main).addCategory(Intent.CATEGORY_APP_CONTACTS) to "contact contacts people",
            Intent(main).addCategory(Intent.CATEGORY_APP_GALLERY) to "gallery",
            Intent(main).addCategory(Intent.CATEGORY_APP_CALCULATOR) to "calculator",
            Intent(main).addCategory(Intent.CATEGORY_APP_CALENDAR) to "calendar",
            Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS) to "clock",
            Intent(android.provider.Settings.ACTION_SETTINGS) to "setting settings",
            Intent(main).setPackage("com.google.android.documentsui") to "filemanager files",
            Intent(main).setPackage("com.android.documentsui") to "filemanager files",
        ).mapNotNull { (intent, names) ->
            val info = pm.resolveActivity(intent, 0)?.activityInfo?.applicationInfo ?: return@mapNotNull null
            // Selbst installierte Apps behalten ihr Gesicht, und Google Fotos ist mehr als eine Galerie
            if (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0 || info.packageName == "android" || info.packageName == "com.google.android.apps.photos") null
            else info.packageName to names.split(' ').flatMap { listOf("ic_$it", it) }
        }.reversed().toMap()
    }

    private fun box(): RectF = (size / 24f).let { RectF(it, it, size - it, size - it) }

    /**
     * Schneidet ein Icon auf [path] zu. Bei neuen Icons sind Vorder- und Hintergrund größer als die sichtbare Fläche,
     * alte bekommen einen weißen Grund, außer sie füllen ihr Quadrat schon selbst.
     */
    private fun shaped(d: Drawable, path: Path, box: RectF): Bitmap {
        val content = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(content)
        fun Drawable.fill(grow: Float) {
            val g = box.width() * grow
            setBounds((box.left - g).toInt(), (box.top - g).toInt(), Math.round(box.right + g), Math.round(box.bottom + g))
            draw(c)
        }
        if (d is AdaptiveIconDrawable) {
            // 108 breit, sichtbar sind die mittleren 72
            d.background?.fill(0.25f)
            d.foreground?.fill(0.25f)
        } else {
            d.fill(0f)
            val near = (box.left + box.width() * 0.04f).toInt()
            val far = size - 1 - near
            val full = listOf(near to near, far to near, near to far, far to far).all { (x, y) -> content.getPixel(x, y) ushr 24 > 200 }
            if (!full) {
                content.eraseColor(android.graphics.Color.WHITE)
                d.fill(-0.13f)
            }
        }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        // Als Farbe des Umrisses gezeichnet bleiben die Kanten glatt, ein Zuschnitt wäre treppig
        Canvas(out).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.BitmapShader(content, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        })
        return out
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
        val path = IconShape.path(prefs.iconShape, box()) ?: Path(icon.iconMask).also { it.offset(inset - boundsLeft(it), inset - boundsTop(it)) }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accentSoft })
        // Die Vorlage ist 108 breit, sichtbar sind die mittleren 72
        val extra = inner / 4
        mono.setBounds(inset - extra, inset - extra, size - inset + extra, size - inset + extra)
        mono.setTint(palette.onAccentSoft)
        c.clipPath(path)
        mono.draw(c)
        return b
    }

    private val measure = RectF()
    private fun boundsLeft(p: Path): Float { p.computeBounds(measure, true); return measure.left }
    private fun boundsTop(p: Path): Float { p.computeBounds(measure, true); return measure.top }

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
