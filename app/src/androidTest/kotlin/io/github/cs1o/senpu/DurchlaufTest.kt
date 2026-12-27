// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.Fan
import io.github.cs1o.senpu.data.Gesture
import io.github.cs1o.senpu.data.Grid
import io.github.cs1o.senpu.data.IconPack
import io.github.cs1o.senpu.data.Item
import io.github.cs1o.senpu.data.Kind
import io.github.cs1o.senpu.data.Topic
import io.github.cs1o.senpu.overlay.FanOverlay
import io.github.cs1o.senpu.overlay.FolderOverlay
import io.github.cs1o.senpu.overlay.SearchOverlay
import io.github.cs1o.senpu.screen.FavoritesActivity
import io.github.cs1o.senpu.screen.IconActivity
import io.github.cs1o.senpu.screen.SettingsActivity
import io.github.cs1o.senpu.screen.WallpaperActivity
import io.github.cs1o.senpu.service.Badges
import io.github.cs1o.senpu.service.LockService
import io.github.cs1o.senpu.ui.Effect
import io.github.cs1o.senpu.ui.IconShape
import io.github.cs1o.senpu.ui.WidgetView
import org.junit.Assume
import org.junit.Test
import java.io.File

/**
 * Bedient den Launcher wie ein Mensch, macht von jedem Schritt ein Bild und schreibt ein Protokoll.
 * Läuft nur im Emulator, weil dabei Einstellungen des Geräts geändert werden.
 * Ergebnisse: app/build/outputs/connected_android_test_additional_output
 */
class DurchlaufTest {
    private val ins: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui: UiAutomation = ins.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val app = ins.targetContext
    private val core get() = app.core
    private val out: File = (InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let { File(it) }
        ?: app.externalMediaDirs.first()).apply { mkdirs() }
    private val log = File(out, "protokoll.txt")
    private var shots = 0
    private val w get() = app.resources.displayMetrics.widthPixels
    private val h by lazy { ui.takeScreenshot().height }

    @Test
    fun durchlauf() {
        val emulator = Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish") || Build.FINGERPRINT.contains("generic")
        Assume.assumeTrue("Nur im Emulator", emulator)
        log.writeText("Gerät ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${w}x$h\n")
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            note("ABSTURZ in ${t.name}\n" + e.stackTraceToString())
            old?.uncaughtException(t, e)
        }
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        val steps: List<Pair<String, () -> Unit>> = listOf(
            "start" to ::start, "effekte" to ::effects, "uebersicht" to ::drawer, "t9" to ::t9, "suche" to ::search,
            "neuerordner" to ::newFolder, "ordner" to ::folders, "ziehen" to ::dragging, "iconmenue" to ::iconMenu, "bearbeiten" to ::edit, "widgets" to ::widgets, "ecken" to ::corners, "kuerzlich" to ::recents,
            "ordnerbreite" to ::folderWidth, "neueapps" to ::newApps, "iconpack" to ::iconPack,
            "umbenennen" to ::renaming, "formen" to ::shapes, "sucheunten" to ::searchLow,
            "faecher" to ::fan, "bedienfeld" to ::panel, "versteckt" to ::hidden, "einstellungen" to ::settings, "hintergrund" to ::wallpaper,
            "zaehler" to ::badges, "sicherung" to ::backup, "dunkel" to ::dark, "umzug" to ::moving, "sprachen" to ::languages, "sperren" to ::lock, "affe" to ::monkey,
        )
        var bad = 0
        for ((name, run) in steps) {
            val t = SystemClock.uptimeMillis()
            try {
                home()
                run()
                note("OK      $name (${SystemClock.uptimeMillis() - t} ms)")
            } catch (e: Throwable) {
                bad++
                note("FEHLER  $name: " + e.stackTraceToString().lines().take(12).joinToString("\n    "))
                shot("FEHLER_$name")
            }
        }
        note("Fertig, $bad Schritte mit Fehler")
        check(bad == 0) { "$bad Schritte mit Fehler, siehe protokoll.txt" }
    }

    // --- Schritte ---------------------------------------------------------------------------

    private fun start() {
        shell("cmd locale set-app-locales ${app.packageName} --user 0 --locales de-DE")
        pause(500)
        val first = Intent(app, Launcher::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(first)
        pause(2500)
        shot("willkommen")
        expect(find(app.getString(R.string.start_import)) != null, "Beim ersten Start gibt es die Wahl")
        tap(app.getString(R.string.start_clean))
        pause(1500)
        shot("standard_frage")
        shell("cmd role add-role-holder --user 0 android.app.role.HOME ${app.packageName}")
        pause(1500)
        home()
        pause(1500)
        shot("start")
        val l = launcher() ?: error("Launcher ist nicht im Vordergrund")
        expect(l.isDefault(), "ist Standard-Launcher")
        expect(core.apps.all.size > 5, "Apps gefunden: ${core.apps.all.size}")
        expect(core.apps.all.all { core.apps.icon(it.key) != null }, "alle Icons geladen")
        expect(core.prefs.cols == 5 && core.prefs.rows == 6, "Raster startet mit 5 x 6")
        expect(find(app.getString(R.string.t9)) == null, "T9 ist aus")
        val self = core.apps.all.firstOrNull { it.pkg == app.packageName }
        expect(self != null, "Der Launcher steht selbst in der App-Liste")
        main { l.launch(self!!, null) }
        pause(1200)
        shot("eigener_eintrag")
        expect(resumed() is SettingsActivity, "Sein Eintrag öffnet die Einstellungen")
        home()
        main { core.layout.pageCount = 2 }
        note("Einträge: " + core.layout.items.joinToString { "${it.kind}@${it.page}/${it.x},${it.y} ${l.labelOf(it)}" })
        // Zweite Seite mit Icons füllen, damit Effekte etwas zu zeigen haben
        main {
            core.apps.all.take(14).forEachIndexed { n, a ->
                core.layout.items += core.layout.newItem(Kind.APP).also { it.target = a.key; it.place(1, n % 4, n / 4) }
            }
            core.apps.all.drop(3).take(8).forEachIndexed { n, a ->
                core.layout.items += core.layout.newItem(Kind.APP).also { it.target = a.key; it.place(0, n % 4, 2 + n / 4) }
            }
            core.layout.items.removeAll { it.page == 0 && it.kind == Kind.APP && it.y == core.prefs.rows - 1 }
            l.changed()
        }
        pause(500)
        shot("start_gefuellt")
    }

    private fun effects() {
        val l = launcher()!!
        for (e in Effect.entries) {
            main { core.prefs.effect = e.ordinal; l.home.workspace.effect = e; l.home.workspace.goTo(0, false) }
            pause(150)
            val t = down(w * 0.9f, h * 0.5f)
            glide(t, w * 0.9f, h * 0.5f, w * 0.48f, h * 0.5f, 250)
            shot("effekt_" + e.name.lowercase())
            glide(t, w * 0.48f, h * 0.5f, w * 0.15f, h * 0.5f, 120)
            up(t, w * 0.15f, h * 0.5f)
            pause(550)
            expect(on(l) { l.home.workspace.current } == 1, "$e führt zu Seite 2")
            main { l.home.workspace.goTo(0) }
            pause(650)
            expect(on(l) { l.home.workspace.cells.all { c -> (0 until c.childCount).all { n -> c.getChildAt(n).let { it.translationX == 0f && it.scaleX == 1f && it.alpha == 1f } } } }, "$e lässt alle Icons an ihrem Platz")
            main { l.home.workspace.goTo(1, false) }
        }
        shot("effekt_ruhe")
        main { core.prefs.effect = 0; core.prefs.loop = true; l.applySettings() }
        swipe(w * 0.9f, h * 0.5f, w * 0.1f, h * 0.5f, 150)
        pause(600)
        expect(on(l) { l.home.workspace.current } == 0, "Endlos-Scrollen von 2 nach 1")
        main { core.prefs.loop = false; l.applySettings() }
    }

    private fun drawer() {
        swipe(w * 0.5f, h * 0.62f, w * 0.5f, h * 0.35f, 150)
        pause(900)
        shot("uebersicht")
        expect(!launcher()!!.overlays.isEmpty, "Übersicht offen")
        tap(app.getString(R.string.search_apps))
        pause(900)
        shell("input text ma")
        pause(700)
        shot("uebersicht_suche")
        expect(find("Maps") != null && find("Chrome") == null, "Suchfeld filtert die Apps")
        main { launcher()!!.overlays.back() }
        pause(500)
        expect(find("Chrome") != null && !launcher()!!.overlays.isEmpty, "Zurück leert erst die Suche")
        back()
        pause(700)
        if (launcher()!!.overlays.isEmpty) main { launcher()!!.perform(Actions.DRAWER) }
        pause(900)
        val t = down(w - 20f, h * 0.45f)
        glide(t, w - 20f, h * 0.45f, w - 20f, h * 0.6f, 200)
        shot("uebersicht_buchstabe")
        up(t, w - 20f, h * 0.6f)
        expect(!launcher()!!.overlays.isEmpty, "Buchstabenleiste lässt die Übersicht offen")
        swipe(w * 0.5f, h * 0.7f, w * 0.5f, h * 0.3f, 200)
        pause(500)
        back()
        pause(500)
        expect(launcher()!!.overlays.isEmpty, "Zurück schließt die Übersicht")
        swipe(w * 0.5f, h * 0.62f, w * 0.5f, h * 0.35f, 150)
        pause(800)
        swipe(w * 0.5f, h * 0.35f, w * 0.5f, h * 0.8f, 250)
        pause(600)
        expect(launcher()!!.overlays.isEmpty, "Herunterwischen schließt die Übersicht")
        main { core.prefs.drawerStyle = 1; launcher()!!.perform(Actions.DRAWER) }
        pause(800)
        shot("uebersicht_raster")
        main { core.prefs.drawerStyle = 0 }
    }

    private fun t9() {
        main { core.prefs.t9 = true; launcher()!!.applySettings(); launcher()!!.perform(Actions.DRAWER) }
        pause(800)
        shot("t9_angeschaltet")
        expect(find(app.getString(R.string.t9)) != null, "T9-Knopf erscheint in der Übersicht")
        back()
        pause(500)
        expect(find(app.getString(R.string.t9)) != null, "T9-Knopf erscheint in der Suchleiste")
        main { launcher()!!.perform(Actions.T9) }
        pause(700)
        tap("7"); tap("3")
        pause(400)
        shot("t9")
        tap("9"); tap("9"); tap("9")
        pause(300)
        shot("t9_leer")
    }

    private fun search() {
        main { launcher()!!.perform(Actions.SEARCH) }
        pause(1200)
        shell("input text cal")
        pause(900)
        shot("suche")
    }

    private fun newFolder() {
        val l = launcher()!!
        val wait = java.util.concurrent.CountDownLatch(1)
        var found: Map<String, Topic> = emptyMap()
        main { core.topics.sort(core.apps.all) { found = it; wait.countDown() } }
        wait.await(20, java.util.concurrent.TimeUnit.SECONDS)
        note("Themen: " + core.apps.all.joinToString { "${it.label}=${found[it.key]}" })
        main { l.home.workspace.goTo(1, false) }
        pause(400)
        val spot = free(l)
        val t = down(spot.first, spot.second)
        pause(800)
        up(t, spot.first, spot.second)
        pause(700)
        shot("neuerordner_menue")
        expect(l.editing && on(l) { l.home.workspace.current } == 1, "Langer Druck öffnet das Menü auf Seite 2")
        tap(app.getString(R.string.new_folder))
        pause(1200)
        shot("neuerordner_leer")
        val topic = Topic.entries.maxBy { t2 -> found.values.count { it == t2 } }
        val mine = core.apps.all.filter { found[it.key] == topic }
        val title = app.resources.getStringArray(R.array.topics)[topic.ordinal]
        val chip = app.getString(R.string.topic_count, title, mine.size)
        tap(chip)
        pause(700)
        shot("neuerordner_vorschlag")
        expect(find(title) != null, "Name „$title“ wird vorgeschlagen")
        expect(find(app.getString(R.string.picked, mine.size)) != null, "${mine.size} Apps vorausgewählt")
        tap(mine[0].label)
        pause(300)
        val extra = core.apps.all.first { found[it.key] != topic }
        tap(extra.label)
        pause(400)
        shot("neuerordner_angepasst")
        val want = (mine.drop(1) + extra).map { it.key }.toSet()
        val page = core.layout.items.size
        tap(app.getString(R.string.done))
        pause(900)
        shot("neuerordner_fertig")
        val f = core.layout.items.lastOrNull { it.kind == Kind.FOLDER } ?: error("kein Ordner entstanden")
        expect(core.layout.items.size == page + 1 && f.page == 1 && f.title == title, "Ordner „${f.title}“ liegt auf Seite ${f.page + 1}")
        expect(f.children.map { it.target }.toSet() == want, "Genau die markierten Apps sind drin: ${f.children.size}")
        // Noch einer, diesmal von Hand
        tap(app.getString(R.string.new_folder))
        pause(1000)
        expect(find(chip) == null, "Schon einsortierte Apps werden nicht noch einmal vorgeschlagen")
        tap(app.getString(R.string.folder_name))
        pause(900)
        shell("input text Handarbeit")
        pause(600)
        shot("neuerordner_tastatur")
        tap(core.apps.all[0].label)
        pause(700)
        tap(app.getString(R.string.done))
        pause(500)
        expect(!l.overlays.isEmpty, "Mit nur einer App bleibt die Auswahl offen")
        tap(core.apps.all[1].label)
        pause(300)
        shot("neuerordner_vonhand")
        tap(app.getString(R.string.done))
        pause(900)
        val g = core.layout.items.last { it.kind == Kind.FOLDER }
        expect(g !== f && g.title == "Handarbeit" && g.children.size == 2, "Eigener Ordner „${g.title}“ mit ${g.children.size} Apps")
        tap(app.getString(R.string.done))
        pause(600)
        shot("neuerordner_ende")
        expect(!l.editing, "Bearbeiten beendet")
        main { core.layout.items -= g; l.changed() }
    }

    private fun folders() {
        val l = launcher()!!
        main {
            val apps = core.apps.all
            for ((n, name) in listOf("Alltag", "Medien und mehr").withIndex()) core.layout.items += core.layout.newItem(Kind.FOLDER).also { f ->
                f.title = name
                f.place(0, n, 4)
                apps.drop(n * 5).take(if (n == 0) 7 else 5).forEach { a -> f.children += core.layout.newItem(Kind.APP).also { it.target = a.key; it.page = Item.IN_FOLDER } }
            }
            l.changed()
        }
        pause(400)
        shot("ordner_geschlossen")
        tap("Alltag")
        pause(900)
        shot("ordner_offen")
        swipe(w * 0.5f, h * 0.35f, w * 0.5f, h * 0.65f, 250)
        pause(700)
        shot("ordner_unten")
        expect(core.prefs.folderLow, "Ordnerinhalt bleibt unten")
        val all = core.layout.folders()
        val first = all.first { it.title == "Alltag" }
        val second = all.first { it.title == "Medien und mehr" }
        // Unterkante der Icons eines offenen Ordners
        fun edges(f: Item) = f.children.mapNotNull { c -> find(l.labelOf(c))?.let(::bounds) }.let { b -> b.minOf { it.top } to b.maxOf { it.bottom } }
        val low = edges(first)
        expect(low.second > h * 0.85f, "Apps stehen unten: $low")
        swipe(w * 0.9f, h * 0.7f, w * 0.15f, h * 0.7f, 200)
        pause(700)
        shot("ordner_naechster")
        expect(find("Medien und mehr") != null, "Nächster Ordner offen")
        expect(edges(second).second == low.second, "Auch dort stehen sie unten: ${edges(second)}")
        swipe(w * 0.5f, h * 0.8f, w * 0.5f, h * 0.45f, 250)
        pause(700)
        val top = edges(second)
        expect(!core.prefs.folderLow && top.first < h * 0.3f, "Wieder nach oben: $top")
        swipe(w * 0.15f, h * 0.7f, w * 0.9f, h * 0.7f, 200)
        pause(700)
        shot("ordner_zurueck_oben")
        expect(edges(first).first == top.first, "Der vorige Ordner steht jetzt auch oben: ${edges(first)}")
        val button = bounds(find(app.getString(R.string.add_apps))!!)
        expect(button.top > bounds(find("Alltag")!!).top && button.bottom <= top.first, "Knöpfe liegen zwischen Name und Apps: $button")
        // Apps stehen schon oben: noch einmal hochwischen schließt
        swipe(w * 0.5f, h * 0.8f, w * 0.5f, h * 0.77f, 250)
        pause(500)
        expect(!l.overlays.isEmpty, "Kurzes Zucken nach oben schließt nicht")
        swipe(w * 0.5f, h * 0.8f, w * 0.5f, h * 0.5f, 200)
        pause(700)
        expect(l.overlays.isEmpty, "Noch einmal hochwischen schließt den Ordner")
        tap("Alltag")
        pause(900)
        swipe(w * 0.5f, h * 0.45f, w * 0.5f, h * 0.88f, 250)
        pause(700)
        expect(core.prefs.folderLow, "Apps wieder unten")
        swipe(w * 0.5f, h * 0.8f, w * 0.5f, h * 0.5f, 200)
        pause(700)
        expect(!l.overlays.isEmpty && !core.prefs.folderLow, "Von unten geht es erst nach oben, der Ordner bleibt offen")
        // Mitten im Wischen
        val t0 = down(w * 0.8f, h * 0.7f)
        glide(t0, w * 0.8f, h * 0.7f, w * 0.5f, h * 0.7f, 200)
        shot("ordner_mitten_im_wischen")
        glide(t0, w * 0.5f, h * 0.7f, w * 0.8f, h * 0.7f, 200)
        up(t0, w * 0.8f, h * 0.7f)
        pause(600)
        // Endlos
        back()
        pause(500)
        for (loop in listOf(false, true)) {
            main { core.prefs.folderLoop = loop; l.overlays.show(FolderOverlay(l, all.last())) }
            pause(700)
            swipe(w * 0.9f, h * 0.7f, w * 0.15f, h * 0.7f, 200)
            pause(700)
            val want = if (loop) all.first() else all.last()
            expect(find(l.labelOf(want)) != null, "Hinter dem letzten Ordner, endlos $loop: ${l.labelOf(want)}")
            if (loop) {
                shot("ordner_endlos")
                swipe(w * 0.15f, h * 0.7f, w * 0.9f, h * 0.7f, 200)
                pause(700)
                expect(find(l.labelOf(all.last())) != null, "Und vor dem ersten wieder der letzte")
            }
            back()
            pause(500)
        }
        main { core.prefs.folderLoop = false }
        tap("Alltag")
        pause(900)
        tap("Sortieren", "Sort")
        pause(600)
        shot("ordner_sortieren")
        back()
        pause(300)
        tap(app.getString(R.string.add_apps))
        pause(800)
        shot("ordner_auswahl")
        val name = l.labelOf(first.children[0])
        fun marks() = nodes().filter { it.contentDescription?.toString() == name }.map { it.isSelected }
        val count = first.children.size
        expect(find(app.getString(R.string.all_apps)) != null && marks().firstOrNull() == true, "Ordner-Apps stehen oben, darunter alle Apps: $name ${marks()}")
        tap(name)
        pause(400)
        shot("ordner_auswahl_abgewaehlt")
        expect(marks().isNotEmpty() && marks().none { it }, "Abgewählt, aber noch sichtbar: ${marks()}")
        tap(app.getString(R.string.done))
        pause(700)
        shot("ordner_nach_auswahl")
        expect(first.children.size == count - 1 && first.children.none { l.labelOf(it) == name }, "$name ist aus dem Ordner")
        main { core.prefs.folderLow = false }
        back()
        pause(500)
        expect(l.overlays.isEmpty, "Ordner geschlossen")
    }

    private fun dragging() {
        val l = launcher()!!
        val before = core.layout.folders().size
        val items = on(l) { core.layout.on(0).filter { it.kind == Kind.APP } }
        val a = center(l, items[0])
        val b = center(l, items[1])
        var t = down(a.first, a.second)
        pause(700)
        shot("ziehen_menue")
        glide(t, a.first, a.second, b.first, b.second, 500)
        pause(250)
        shot("ziehen_ueber_icon")
        up(t, b.first, b.second)
        pause(700)
        expect(core.layout.folders().size == before + 1, "Aus zwei Icons wurde ein Ordner")
        shot("ziehen_neuer_ordner")
        // Auf eine belegte Stelle zwischen zwei Icons: die anderen rücken
        val c = on(l) { core.layout.on(0).first { it.kind == Kind.APP } }
        val p = center(l, c)
        t = down(p.first, p.second)
        pause(700)
        glide(t, p.first, p.second, w * 0.5f, h * 0.5f, 400)
        shot("ziehen_rand_ruhe")
        glide(t, w * 0.5f, h * 0.5f, w - 8f, h * 0.5f, 300)
        pause(200)
        shot("ziehen_rand_aktiv")
        // Nicht länger am Rand bleiben als nötig, sonst blättert er noch einmal
        for (i in 0 until 40) if (on(l) { l.home.workspace.current } == 0) pause(50)
        shot("ziehen_naechste_seite")
        expect(on(l) { l.home.workspace.current } == 1, "Am Rand wechselt die Seite")
        glide(t, w - 8f, h * 0.5f, w * 0.5f, h * 0.7f, 300)
        up(t, w * 0.5f, h * 0.7f)
        pause(700)
        expect(c.page == 1, "Icon liegt auf Seite 2, tatsächlich ${c.page}")
        // Zehnmal hin und her, dabei nicht ganz am Rand
        var hits = 0
        for (n in 0 until 10) {
            val from = on(l) { l.home.workspace.current }
            val right = from == 0
            val item = on(l) { core.layout.on(from).first { it.kind == Kind.APP } }
            val s = center(l, item)
            t = down(s.first, s.second)
            pause(650)
            glide(t, s.first, s.second, w * 0.5f, h * 0.45f, 200)
            val x = if (right) w - 70f else 70f
            glide(t, w * 0.5f, h * 0.45f, x, h * 0.45f, 250)
            pause(900)
            glide(t, x, h * 0.45f, w * 0.5f, h * 0.75f, 250)
            up(t, w * 0.5f, h * 0.75f)
            pause(600)
            if (item.page != from) hits++
        }
        expect(hits == 10, "Verschieben zwischen Seiten klappt $hits von 10 Mal")
        // Am rechten Rand der letzten Seite entsteht eine neue
        main { l.home.workspace.goTo(1, false) }
        val count0 = core.layout.pageCount
        val far = on(l) { core.layout.on(1).first { it.kind == Kind.APP } }
        val f0 = center(l, far)
        t = down(f0.first, f0.second)
        pause(650)
        glide(t, f0.first, f0.second, w - 20f, h * 0.5f, 400)
        pause(200)
        shot("ziehen_neue_seite")
        pause(800)
        glide(t, w - 20f, h * 0.5f, w * 0.5f, h * 0.5f, 250)
        up(t, w * 0.5f, h * 0.5f)
        pause(700)
        expect(core.layout.pageCount == count0 + 1 && far.page == count0, "Neue Seite entsteht beim Ziehen")
        // Wieder leer räumen: Die Seite bleibt, bis man sie löscht. Mit Endlos-Scrollen ebenso
        main { far.place(0, 0, 3); core.prefs.loop = true; core.tidy(); l.applySettings() }
        val again = on(l) { core.layout.on(0).first { it.kind == Kind.APP } }
        val g0 = center(l, again)
        t = down(g0.first, g0.second)
        pause(650)
        glide(t, g0.first, g0.second, w * 0.5f, h * 0.7f, 300)
        up(t, w * 0.5f, h * 0.7f)
        pause(600)
        main { l.enterEdit() }
        pause(500)
        main { l.leaveEdit() }
        pause(500)
        expect(core.layout.pageCount == count0 + 1, "Leere Seiten bleiben erhalten")
        main { core.prefs.loop = false; core.layout.removePage(core.layout.pageCount - 1); l.applySettings(); l.home.workspace.goTo(1, false) }
        // Aus der Übersicht auf den Startbildschirm
        home()
        pause(500)
        val count = core.layout.items.size
        main { l.perform(Actions.DRAWER) }
        pause(900)
        val n = nodes().firstOrNull { it.isLongClickable && !it.contentDescription.isNullOrEmpty() && bounds(it).top > h * 0.3f && bounds(it).left > w * 0.3f } ?: error("kein Icon in der Übersicht")
        val r = bounds(n)
        t = down(r.exactCenterX(), r.exactCenterY())
        pause(700)
        glide(t, r.exactCenterX(), r.exactCenterY(), w * 0.6f, h * 0.55f, 500)
        pause(300)
        shot("ziehen_aus_uebersicht")
        up(t, w * 0.6f, h * 0.55f)
        pause(700)
        shot("ziehen_abgelegt")
        note("Einträge vorher $count, nachher ${core.layout.items.size}")
        // Nach oben zum Entfernen
        val d = on(l) { core.layout.on(0).first { it.kind == Kind.APP } }
        val q = center(l, d)
        t = down(q.first, q.second)
        pause(700)
        glide(t, q.first, q.second, w * 0.5f, h * 0.06f, 500)
        pause(200)
        shot("ziehen_entfernen")
        // Der linke Knopf entfernt nur vom Startbildschirm, mittig liegt er allein oder neben „Deinstallieren“
        val sys = core.apps.find(d.target)!!.info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
        val x = if (sys) w * 0.5f else w * 0.3f
        glide(t, w * 0.5f, h * 0.06f, x, h * 0.06f, 100)
        up(t, x, h * 0.06f)
        pause(600)
        expect(d !in core.layout.items, "Icon entfernt")
    }

    private fun iconMenu() {
        val l = launcher()!!
        val withShortcuts = core.apps.all.firstOrNull { a -> on(l) { l.shortcutsFor(a.pkg) }.isNotEmpty() }
        note("App mit Aktionen: ${withShortcuts?.label}")
        main {
            withShortcuts?.let { a -> l.addToHome(core.layout.newItem(Kind.APP).also { it.target = a.key }) }
        }
        pause(500)
        val i = on(l) { core.layout.items.last { it.kind == Kind.APP } }
        val p = center(l, i)
        val t = down(p.first, p.second)
        pause(800)
        up(t, p.first, p.second)
        pause(300)
        shot("iconmenue")
        back()
        pause(300)
        expect(l.root.menu == null, "Zurück schließt das Menü")
    }

    private fun edit() {
        val l = launcher()!!
        val spot = free(l)
        val t = down(spot.first, spot.second)
        pause(800)
        up(t, spot.first, spot.second)
        pause(700)
        shot("bearbeiten_widgets")
        expect(l.editing, "Langer Druck öffnet den Bearbeitungsmodus")
        for ((n, s) in listOf(R.string.shortcuts, R.string.wallpaper, R.string.effects).withIndex()) {
            tap(app.getString(s))
            pause(350)
            shot("bearbeiten_${n + 2}")
        }
        val had = core.layout.items.toSet()
        tap(app.getString(R.string.add))
        pause(350)
        shot("bearbeiten_hinzufuegen")
        val low = nodes().filter { bounds(it).top > h * 0.7f }.mapNotNull { it.text?.toString() }
        expect(app.getString(R.string.panel) !in low && app.getString(R.string.fan) !in low, "Bedienfeld und Fächermenü stehen nicht mehr unter Hinzufügen")
        // Gleiche Abstände zwischen den vier Reitern
        val tabs = listOf(R.string.add, R.string.shortcuts, R.string.wallpaper, R.string.effects).map { s -> nodes().filter { it.text?.toString() == app.getString(s) }.map(::bounds).maxBy { it.bottom } }
        val paint = android.text.TextPaint().apply { textSize = 13 * app.resources.displayMetrics.scaledDensity; typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false) }
        val gaps = tabs.zip(listOf(R.string.add, R.string.shortcuts, R.string.wallpaper, R.string.effects)).zipWithNext { (a, s), (b, t) -> b.exactCenterX() - a.exactCenterX() - (paint.measureText(app.getString(s)) + paint.measureText(app.getString(t))) / 2 }
        expect(gaps.max() - gaps.min() < 8, "Abstände zwischen den Reitern sind gleich: ${gaps.map { it.toInt() }}")
        // Auf dem Startbildschirm liegt auch eine Uhr, gemeint ist die Kachel ganz unten
        val tile = nodes().filter { it.text?.toString() == app.getString(R.string.clock) || it.contentDescription?.toString() == app.getString(R.string.clock) }.map(::bounds).maxBy { it.top }
        up(down(tile.exactCenterX(), tile.exactCenterY()), tile.exactCenterX(), tile.exactCenterY())
        pause(900)
        shot("bearbeiten_uhr")
        val clock = core.layout.items.single { it !in had }
        expect(clock.kind == Kind.CLOCK && clock.w == core.prefs.cols && clock.x == 0, "Neue Uhr geht über alle ${clock.w} Spalten")
        main { core.layout.items -= clock; l.changed() }
        pause(300)
        tap(app.getString(R.string.add_page))
        pause(600)
        shot("bearbeiten_neue_seite")
        tap(app.getString(R.string.done))
        pause(600)
        expect(!l.editing, "Fertig beendet das Bearbeiten")
        shot("bearbeiten_ende")
        main { l.perform(Actions.MENU) }
        pause(500)
        shot("menue")
    }

    private fun widgets() {
        val l = launcher()!!
        shell("appwidget grantbind --package ${app.packageName} --user 0")
        main { l.pickWidget() }
        pause(2500)
        shot("widget_auswahl")
        back()
        pause(400)
        val info = on(l) { l.widgets.getInstalledProvidersForProfile(android.os.Process.myUserHandle()).firstOrNull { it.configure == null } }
        note("Widget: ${info?.provider}")
        if (info != null) {
            main { l.addWidget(info) }
            pause(2000)
            shot("widget_da")
            val i = core.layout.items.lastOrNull { it.kind == Kind.WIDGET }
            expect(i != null, "Widget liegt im Layout")
            val p = center(l, i!!)
            val t = down(p.first, p.second)
            pause(900)
            up(t, p.first, p.second)
            pause(300)
            shot("widget_menue")
            tap(app.getString(R.string.resize))
            pause(400)
            shot("widget_groesse")
            back()
            pause(300)
        }
    }

    /** Eckige Fläche wird rund, durchsichtiges Widget bleibt unangetastet, 0 schaltet ab. Auch als Bild beim Ziehen. */
    private fun corners() {
        val l = launcher()!!
        fun corner(dp: Int, inset: Int, solid: Boolean): Pair<Int, Int> = on(l) {
            core.prefs.widgetCorners = dp
            val v = WidgetView(l)
            val inner = android.widget.FrameLayout(l)
            // Ohne Fläche: zwei Punkte in den Ecken, die nicht verschwinden dürfen
            if (solid) inner.setBackgroundColor(android.graphics.Color.RED)
            else inner.addView(object : android.view.View(l) {
                override fun onDraw(c: android.graphics.Canvas) = c.drawColor(android.graphics.Color.RED)
            })
            v.addView(inner, android.widget.FrameLayout.LayoutParams(-1, -1).apply { setMargins(inset, inset, inset, inset) })
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 400, 400)
            val b = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(b))
            b.getPixel(inset + 2, inset + 2) to b.getPixel(200, inset + 2)
        }
        val red = android.graphics.Color.RED
        val before = core.prefs.widgetCorners
        expect(before == 20, "Voreinstellung 20")
        expect(corner(20, 0, true) == (0 to red), "Eckiges Widget wird rund")
        expect(corner(20, 40, true) == (0 to red), "Auch mit Rand außen herum")
        expect(corner(20, 0, false) == (red to red), "Ohne eigene Fläche wird nichts abgeschnitten")
        expect(corner(0, 0, true) == (red to red), "0 lässt es eckig")
        main { core.prefs.widgetCorners = 40; l.applySettings() }
        pause(600)
        main { core.layout.items.lastOrNull { it.kind == Kind.WIDGET }?.let { l.home.workspace.goTo(it.page, false) } }
        pause(600)
        shot("widget_ecken_40")
        main { core.prefs.widgetCorners = 0; l.applySettings() }
        pause(600)
        shot("widget_ecken_0")
        main { core.prefs.widgetCorners = before; l.applySettings() }
    }

    /** Die Einstellungen stehen als eigene Karte unter „Kürzlich geöffnet“ und kommen dort zurück, wo man war. */
    private fun recents() {
        fun tasks() = app.getSystemService(android.app.ActivityManager::class.java).appTasks.map { it.taskInfo }
            .filter { it.baseIntent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS == 0 && it.baseActivity?.className == SettingsActivity::class.java.name }
        main { launcher()!!.perform(Actions.SETTINGS) }
        pause(1500)
        tap(app.getString(R.string.fan))
        pause(1200)
        home()
        expect(launcher() != null, "Startbildschirm ist vorn")
        expect(tasks().size == 1, "Einstellungen sind eine eigene Aufgabe")
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        pause(2500)
        shot("kuerzlich")
        val m = app.resources.displayMetrics
        val t = down(m.widthPixels / 2f, m.heightPixels * 0.45f)
        up(t, m.widthPixels / 2f, m.heightPixels * 0.45f)
        pause(1500)
        shot("kuerzlich_zurueck")
        expect(resumed() is SettingsActivity, "Antippen führt zurück in die Einstellungen")
        expect(find(app.getString(R.string.fan_area)) != null, "Und zwar auf dieselbe Seite")
        // Zurücksetzen
        main { core.prefs.fanArea = 40; core.prefs.fanTravel = 120 }
        tap(app.getString(R.string.fan_reset))
        pause(500)
        shot("faecher_zurueckgesetzt")
        expect(core.prefs.fanArea == 110 && core.prefs.fanTravel == 12, "Radius und Wischweg wieder wie am Anfang")
        // Lizenz
        main { app.startActivity(SettingsActivity.page(app, SettingsActivity.ABOUT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
        pause(1500)
        shot("ueber_senpu")
        tap("GNU General Public License 3.0")
        pause(1200)
        shot("lizenz_gpl")
        expect(nodes().any { it.text?.contains("GNU GENERAL PUBLIC LICENSE") == true }, "Lizenztext öffnet sich")
        home()
        main { launcher()!!.perform(Actions.SETTINGS) }
        pause(1200)
        expect(find(app.getString(R.string.look)) != null, "Vom Startbildschirm aus beginnt es bei der Übersicht")
        expect(tasks().size == 1, "Es bleibt bei einer Karte")
        home()
    }

    private fun folderWidth() {
        val l = launcher()!!
        val f = core.layout.folders().first()
        val before = f.children.toList()
        main {
            val had = before.map { it.target }
            core.apps.all.filter { it.key !in had }.take(12 - before.size).forEach { a -> f.children += core.layout.newItem(Kind.APP).also { it.target = a.key; it.page = Item.IN_FOLDER } }
            l.changed()
        }
        for (n in listOf(4, 5, 6)) {
            main { core.prefs.folderCols = n; l.overlays.show(FolderOverlay(l, f)) }
            pause(900)
            shot("ordner_breite_$n")
            val names = f.children.map { l.labelOf(it) }
            val cell = (w - 24 * app.resources.displayMetrics.density) / n
            val row = nodes().filter { it.contentDescription?.toString() in names }.map(::bounds).filter { kotlin.math.abs(it.width() - cell) < 4 }.groupBy { it.top }.values.maxOfOrNull { it.size } ?: 0
            expect(row == n, "$n Apps nebeneinander, gezählt $row")
            back()
            pause(500)
        }
        main { core.prefs.folderCols = 4; f.children.clear(); f.children += before; l.changed() }
        app.startActivity(SettingsActivity.page(app, SettingsActivity.APPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(900)
        expect(find(app.getString(R.string.folder_cols)) != null, "Regler steht bei den Ordnern")
        shot("ordner_breite_einstellung")
    }

    /** YouTube wird wirklich entfernt und wieder installiert, mit ausgeschalteter und eingeschalteter Einstellung. */
    private fun newApps() {
        val pkg = "com.google.android.youtube"
        fun onHome() = (core.layout.items + core.layout.items.flatMap { it.children }).count { it.target.startsWith("$pkg/") }
        fun again() {
            shell("pm uninstall --user 0 $pkg")
            pause(2500)
            expect(core.apps.all.none { it.pkg == pkg }, "App ist weg")
            shell("cmd package install-existing --user 0 $pkg")
            pause(3500)
            expect(core.apps.all.any { it.pkg == pkg }, "App ist wieder da")
        }
        expect(!core.prefs.newApps, "Voreinstellung ist aus")
        again()
        expect(onHome() == 0, "Ausgeschaltet kommt nichts auf den Startbildschirm")
        val had = core.layout.items.size
        main { core.prefs.newApps = true; core.noteNewApps() }
        expect(core.layout.items.size == had, "Einschalten legt nichts Altes ab")
        again()
        expect(onHome() == 1, "Eingeschaltet liegt die neue App auf dem Startbildschirm")
        shot("neue_app")
        main { core.apps.reload(null) }
        pause(1000)
        expect(onHome() == 1 && core.layout.items.size == had + 1, "Sie kommt nicht doppelt")
        main {
            core.layout.items.removeAll { it.target.startsWith("$pkg/") }
            launcher()!!.changed()
            core.apps.reload(null)
        }
        pause(1000)
        expect(onHome() == 0, "Weggenommen bleibt sie weg")
        expect(!core.prefs.toJson().has("knownPackages"), "Die Paketliste geht nicht mit in die Sicherung")
        main { core.prefs.newApps = false; core.noteNewApps() }
    }

    private fun iconPack() {
        val pkg = ins.context.packageName
        expect(IconPack.installed(app).any { it.first == pkg }, "Pack im Format von OnePlus wird erkannt: ${IconPack.installed(app)}")
        main { core.prefs.iconPack = pkg; core.apps.resetIcons() }
        pause(3000)
        val gmail = core.apps.all.first { it.pkg == "com.google.android.gm" }
        val b = core.apps.icon(gmail.key)!!
        expect(b.getPixel(b.width / 2, b.height / 2) == android.graphics.Color.GREEN, "Icon aus dem Pack, auch bei umbenanntem Startpunkt")
        main { core.prefs.iconPack = ""; core.apps.resetIcons() }
        pause(2000)
        realPack()
    }

    /** Nur wenn lokal ein echtes Pack in androidTest/assets liegt. Es gehört nicht ins Projekt. */
    private fun realPack() {
        if ("pack.apk" !in ins.context.assets.list("").orEmpty()) return note("   --    Kein echtes Icon-Pack zum Testen dabei")
        val pkg = "com.oneplus.iconpack.onepluso2"
        val file = java.io.File(app.getExternalFilesDir(null), "pack.apk")
        ins.context.assets.open("pack.apk").use { i -> file.outputStream().use { i.copyTo(it) } }
        shell("cp ${file.path} /data/local/tmp/pack.apk")
        note("   --    " + shell("pm install -r /data/local/tmp/pack.apk").trim())
        file.delete()
        pause(2500)
        expect(IconPack.installed(app).any { it.first == pkg }, "OnePlus-Pack wird gefunden: ${IconPack.installed(app)}")
        val pack = core.icons.pack(pkg)!!
        expect(pack.outline != null && pack.names.size > 900 && "ic_phone" in pack.names, "Umriss gelesen, ${pack.names.size} Icons zur Auswahl")
        main { launcher()!!.home.workspace.goTo(0, false); core.prefs.iconPack = pkg; core.apps.resetIcons() }
        pause(3500)
        shot("oneplus_start")
        val none = core.apps.all.filter { core.apps.icon(it.key) == null }
        expect(none.isEmpty(), "Jede App hat ein Icon")
        val gmail = core.apps.icon(core.apps.all.first { it.pkg == "com.google.android.gm" }.key)!!
        expect(gmail.getPixel(gmail.width / 8, gmail.height / 8) ushr 24 == 0 && gmail.getPixel(gmail.width / 2, gmail.height / 14) ushr 24 > 200, "Apps ohne eigenes Icon werden rund wie das Pack")
        main { launcher()!!.perform(Actions.DRAWER) }
        pause(1200)
        shot("oneplus_uebersicht")
        home()
        pause(800)
        app.startActivity(SettingsActivity.page(app, SettingsActivity.ICONS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(1200)
        tap(app.getString(R.string.icon_pack))
        pause(700)
        shot("oneplus_auswahl")
        expect(find("OnePlus Oxygen Icon Pack") != null, "Steht in den Einstellungen zur Wahl")
        back()
        main { core.prefs.iconPack = ""; core.apps.resetIcons() }
        shell("pm uninstall $pkg")
        pause(2000)
        home()
    }

    /** Über das Menü wie ein Mensch, dazu Suche unter beiden Namen und zurück zum alten. */
    private fun renaming() {
        val l = launcher()!!
        val a = core.apps.all.first { it.pkg == "com.google.android.gm" }
        fun type(text: String) {
            main { l.rename(core.layout.newItem(Kind.APP).also { it.target = a.key }) }
            pause(900)
            val field = nodes().first { it.isEditable }
            field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
            pause(400)
            shot("umbenennen_${text.ifEmpty { "leer" }}")
            tap(app.getString(android.R.string.ok))
            pause(1500)
        }
        type("Posteingang")
        expect(core.apps.find(a.key)!!.label == "Posteingang", "Neuer Name gilt")
        expect(core.apps.search("postein", false).any { it.key == a.key } && core.apps.search("gmai", false).any { it.key == a.key }, "Suche findet alten und neuen Namen")
        main { l.perform(Actions.DRAWER) }
        pause(1000)
        shot("umbenannt_uebersicht")
        back()
        pause(400)
        type("")
        expect(core.apps.find(a.key)!!.label == a.original, "Leer führt zum alten Namen zurück")
    }

    private fun shapes() {
        val l = launcher()!!
        val names = app.resources.getStringArray(R.array.icon_shapes)
        expect(names.size == IconShape.COUNT, "Zu jeder Form gibt es einen Namen")
        val gmail = core.apps.all.first { it.pkg == "com.google.android.gm" }
        main { l.home.workspace.goTo(0, false) }
        for (n in 1 until IconShape.COUNT) {
            main { core.prefs.iconShape = n; l.applySettings(); core.apps.resetIcons() }
            pause(2200)
            val b = core.apps.icon(gmail.key)!!
            val corner = b.getPixel(b.width / 9, b.height / 9) ushr 24
            val middle = b.getPixel(b.width / 2, b.height / 14) ushr 24
            expect(middle > 200 && (if (n == IconShape.SQUARE) corner > 200 else if (n == IconShape.ROUND) corner == 0 else true), "Form ${names[n]}: Ecke $corner, Mitte $middle")
            shot("form_$n")
        }
        main { core.prefs.iconShape = 0; l.applySettings(); core.apps.resetIcons() }
        app.startActivity(SettingsActivity.page(app, SettingsActivity.ICONS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(1200)
        tap(names[IconShape.SOFT])
        pause(700)
        shot("form_einstellung")
        expect(core.prefs.iconShape == IconShape.SOFT, "Antippen wählt die Form")
        tap(names[0])
        pause(400)
        home()
        pause(1500)
    }

    private fun searchLow() {
        val l = launcher()!!
        val d = app.resources.displayMetrics.density
        fun bar() = nodes().filter { it.contentDescription?.toString() == app.getString(R.string.search) }.map(::bounds).maxBy { it.width() }
        expect(bar().top < h / 4, "Suchleiste steht oben")
        main { core.prefs.searchLow = true; l.applySettings() }
        pause(700)
        shot("suchleiste_unten")
        expect(bar().top > h * 0.85f && bar().bottom <= h - l.insets.bottom, "Suchleiste steht unten: ${bar()}")
        val y = bar().exactCenterY()
        val t = down(24 * d, y)
        glide(t, 24 * d, y, 100 * d, y - 90 * d, 180)
        up(t, 100 * d, y - 90 * d)
        pause(800)
        shot("suchleiste_unten_faecher")
        expect(l.overlays.top is FanOverlay, "Der Fächer geht auch über der Suchleiste auf")
        back()
        pause(500)
        val m = bar()
        up(down(m.exactCenterX(), m.exactCenterY()), m.exactCenterX(), m.exactCenterY())
        pause(1000)
        shot("suchleiste_unten_suche")
        expect(l.overlays.top is SearchOverlay, "Antippen öffnet die Suche")
        back()
        pause(300)
        home()
        main { core.prefs.searchLow = false; l.applySettings() }
        pause(500)
    }

    private fun fan() {
        val l = launcher()!!
        val d = app.resources.displayMetrics.density
        val unit = d * minOf(1f, app.resources.configuration.screenWidthDp / 340f)
        core.apps.all.take(9).forEachIndexed { n, a -> repeat(n + 1) { core.apps.countLaunch(a.key) } }
        fun base() = h - l.fanBase.toFloat()
        /** Wischt aus der Ecke, Maße in dp. [slow] endet mit ruhigem Finger. */
        fun pull(left: Boolean, x: Float, y: Float, dx: Float, dy: Float, slow: Boolean = false) {
            fun px(v: Float) = if (left) v * d else w - v * d
            val t = down(px(x), base() - y * d)
            glide(t, px(x), base() - y * d, px(x + dx), base() - (y + dy) * d, 200)
            if (slow) pause(250).also { glide(t, px(x + dx), base() - (y + dy) * d, px(x + dx), base() - (y + dy) * d, 60) }
            up(t, px(x + dx), base() - (y + dy) * d)
            pause(700)
        }
        fun open(left: Boolean) = pull(left, 20f, 20f, 80f, 90f)
        fun shut() { if (!l.overlays.isEmpty) { back(); pause(500) } }

        // Ohne Favoriten lädt der Fächer zum Auswählen ein
        main { core.prefs.setFavorites(true, emptyList()); core.prefs.setFavorites(false, emptyList()); core.prefs.fanSection = 1 }
        open(true)
        shot("faecher_favoriten_leer")
        val hint = down(170 * unit, base() - 190 * unit)
        up(hint, 170 * unit, base() - 190 * unit)
        pause(1200)
        shot("favoriten_auswahl")
        expect(resumed() is FavoritesActivity, "Tippen auf den leeren Bereich öffnet die Auswahl")
        val seen = nodes().filter { it.isClickable && core.apps.all.any { a -> a.label == it.contentDescription?.toString() } }.map { it.contentDescription.toString() }.distinct()
        val leftNames = listOf(seen[3], seen[0], seen[5])
        leftNames.forEach { tap(it); pause(150) }
        shot("favoriten_gewaehlt")
        back()
        pause(700)
        expect(core.prefs.favorites(true).map { core.apps.find(it)!!.label } == leftNames, "Links gewählt, in dieser Reihenfolge: $leftNames")
        expect(core.prefs.favorites(false).isEmpty(), "Rechts bleibt davon unberührt")
        app.startActivity(FavoritesActivity.intent(app, false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        pause(1000)
        val rightNames = seen.drop(1).take(10)
        rightNames.forEach { tap(it); pause(120) }
        expect(core.prefs.favorites(false).isEmpty() && resumed() is FavoritesActivity, "Auswahl noch offen")
        shot("favoriten_voll")
        tap(app.getString(R.string.done))
        pause(900)
        expect(core.prefs.favorites(false).size == 9, "Mehr als 9 passen nicht")
        home()

        // Beide Arten der Navigation: Die Icons müssen dort liegen, wo getippt wird
        val gestures = "com.android.internal.systemui.navbar.gestural"
        val buttons = "com.android.internal.systemui.navbar.threebutton"
        for (mode in listOf(buttons, gestures)) {
            shell("cmd overlay enable-exclusive --category $mode")
            pause(3500)
            home()
            pause(800)
            val now = launcher()!!
            note("$mode: Leiste ${(now.insets.bottom / d).toInt()} dp, Fächer beginnt bei ${(now.fanBase / d).toInt()} dp")
            for (left in listOf(true, false)) {
                main { core.prefs.fanSection = 1 }
                val t = down(if (left) 20 * d else w - 20 * d, h - now.fanBase - 20 * d)
                glide(t, if (left) 20 * d else w - 20 * d, h - now.fanBase - 20 * d, if (left) 100 * d else w - 100 * d, h - now.fanBase - 110 * d, 180)
                up(t, if (left) 100 * d else w - 100 * d, h - now.fanBase - 110 * d)
                pause(800)
                shot("faecher_${if (left) "links" else "rechts"}_${if (mode == buttons) "tasten" else "gesten"}")
                expect(!now.overlays.isEmpty, "Fächer offen, links=$left")
                // Das unterste Icon des inneren Rings liegt der Leiste am nächsten
                val list = core.prefs.favorites(left)
                val at = minOf(3, list.size - 1)
                val (x, y) = Fan.spot(at, 0f)
                val before = core.apps.launches(list[at])
                val py = h - now.fanBase - 6 * unit - y * unit - 4 * unit
                expect(py + 38 * unit < h - now.insets.bottom + 6 * unit, "Icon samt Name liegt über der Leiste: ${(h - py).toInt()} px vom Rand")
                val tt = down(if (left) x * unit else w - x * unit, py)
                up(tt, if (left) x * unit else w - x * unit, py)
                pause(1500)
                expect(core.apps.launches(list[at]) == before + 1, "Favorit ${at + 1} startet, links=$left")
                home()
                pause(500)
            }
        }

        val l2 = launcher()!!
        expect(l2 === l || !l2.isDestroyed, "Launcher lebt nach dem Wechsel")
        faltTest(l2, d, unit)
    }

    private fun faltTest(l: Launcher, d: Float, unit: Float) {
        fun base() = h - l.fanBase.toFloat()
        fun pull(x: Float, y: Float, dx: Float, dy: Float) {
            swipe(x * d, base() - y * d, (x + dx) * d, base() - (y + dy) * d, 200)
            pause(700)
        }
        fun shut() { if (!l.overlays.isEmpty) { back(); pause(500) } }
        main { core.prefs.fanSection = 0 }
        pull(20f, 20f, 80f, 90f)
        shot("faecher_zuletzt")
        // Quer drehen
        swipe(w * 0.25f, h - 700f, w * 0.7f, h - 200f, 300)
        pause(700)
        shot("faecher_gedreht")
        expect(!l.overlays.isEmpty, "Drehen klappt nicht ein")
        // Ein Stück zur Ecke und zurück
        val a = 200 * unit
        val t = down(a, base() - a)
        glide(t, a, base() - a, a - 40 * unit, base() - a + 40 * unit, 250)
        shot("faecher_folgt_dem_finger")
        pause(200)
        glide(t, a - 40 * unit, base() - a + 40 * unit, a - 30 * unit, base() - a + 30 * unit, 150)
        up(t, a - 30 * unit, base() - a + 30 * unit)
        pause(600)
        expect(!l.overlays.isEmpty, "Kurz angestoßen springt er wieder auf")
        swipe(a, base() - a, a - 110 * unit, base() - a + 110 * unit, 160)
        pause(700)
        expect(l.overlays.isEmpty, "Zur Ecke wischen klappt ihn ein")

        // Radius: innen reagiert er, außen nicht
        fun setting(area: Int, travel: Int) = main { core.prefs.fanArea = area; core.prefs.fanTravel = travel; l.applySettings() }
        setting(60, 12)
        pull(65f, 65f, 40f, 40f)
        expect(l.overlays.isEmpty, "Radius 60: 92 dp von der Ecke ist zu weit weg")
        setting(150, 12)
        pull(65f, 65f, 40f, 40f)
        expect(!l.overlays.isEmpty, "Radius 150: dieselbe Stelle reicht")
        shut()
        // Wischweg
        setting(110, 100)
        pull(25f, 25f, 40f, 40f)
        expect(l.overlays.isEmpty, "Wischweg 100: 57 dp sind zu kurz")
        expect(l.hasWindowFocus(), "Der abgebrochene Wisch öffnet nicht das Icon darunter")
        pull(25f, 25f, 80f, 80f)
        expect(!l.overlays.isEmpty, "Wischweg 100: 113 dp reichen")
        shut()
        // In der Fläche gehen die anderen Gesten weiter
        setting(150, 12)
        pull(90f, 40f, 0f, 220f)
        shot("ecke_nach_oben")
        expect(find(app.getString(R.string.search_apps)) != null || !l.overlays.isEmpty, "Gerade nach oben öffnet weiter die Übersicht")
        shut()
        val page = l.home.workspace.current
        swipe(w - 90 * d, base() - 60 * d, w - 330 * d, base() - 62 * d, 180)
        pause(900)
        expect(l.overlays.isEmpty && (l.layout.pageCount < 2 || l.home.workspace.current != page), "Waagerecht blättert weiter")
        setting(110, 12)
        app.startActivity(SettingsActivity.page(app, SettingsActivity.FAN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(1200)
        shot("einstellungen_faecher")
        home()
    }

    private fun panel() {
        shell("appops set ${app.packageName} WRITE_SETTINGS allow")
        main { launcher()!!.perform(Actions.PANEL) }
        pause(700)
        tap(app.getString(R.string.rotation))
        tap(app.getString(R.string.torch))
        pause(500)
        shot("bedienfeld")
        tap(app.getString(R.string.rotation))
    }

    private fun hidden() {
        val l = launcher()!!
        main { l.hide(core.apps.all[2]); l.hide(core.apps.all[4]) }
        pause(2500)
        home()
        twoFingersUp()
        pause(900)
        shot("versteckt")
        expect(!l.overlays.isEmpty, "Zwei Finger öffnen versteckte Apps")
        expect(core.apps.visible(false).size == core.apps.all.size - 2, "Zwei Apps fehlen in der Übersicht")
        main { core.prefs.hidden = emptySet() }
    }

    private fun settings() {
        main { launcher()!!.perform(Actions.SETTINGS) }
        pause(1200)
        shot("einstellungen")
        expect(!core.prefs.dynamicColors, "Eigene Farben sind die Voreinstellung")
        for (p in listOf(SettingsActivity.LOOK, SettingsActivity.HOME, SettingsActivity.CLOCK, SettingsActivity.ICONS, SettingsActivity.APPS, SettingsActivity.GESTURES, SettingsActivity.FAN, SettingsActivity.WALLPAPER, SettingsActivity.SYSTEM)) {
            app.startActivity(SettingsActivity.page(app, p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            pause(900)
            shot("einstellungen_$p")
        }
        app.startActivity(SettingsActivity.page(app, "").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(1000)
        tap(app.getString(R.string.language))
        pause(700)
        shot("einstellungen_sprachen")
        back()
        pause(400)
        app.startActivity(SettingsActivity.page(app, SettingsActivity.APPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(900)
        tap(app.getString(R.string.folder_loop))
        pause(400)
        expect(core.prefs.folderLoop, "Endlos durch Ordner lässt sich einschalten")
        tap(app.getString(R.string.folder_loop))
        pause(400)
        tap(app.getString(R.string.folder_preview))
        pause(600)
        shot("popup_offen")
        expect(find("2 × 2") != null, "Auswahl ist offen")
        val out0 = down(w * 0.5f, h * 0.12f)
        up(out0, w * 0.5f, h * 0.12f)
        pause(600)
        shot("popup_zu")
        expect(find("2 × 2") == null && find(app.getString(R.string.folder_loop)) != null, "Tipp daneben schließt nur die Auswahl")
        app.startActivity(SettingsActivity.page(app, SettingsActivity.CLOCK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(900)
        tap(app.getString(R.string.font))
        pause(500)
        shot("uhr_schriften")
        tap(app.resources.getStringArray(R.array.clock_fonts)[2])
        pause(400)
        main { core.prefs.clockWeight = 700; core.prefs.dateFont = 5; core.settingsChanged = true }
        home()
        pause(900)
        shot("uhr_angepasst")
        main { core.prefs.clockFont = 0; core.prefs.clockWeight = 100; core.prefs.dateFont = 0; core.settingsChanged = true }
        val l = launcher()!!
        main { core.prefs.cols = 4; core.prefs.rows = 6; core.prefs.iconScale = 85; core.prefs.dockLabels = true; l.applySettings() }
        pause(500)
        shot("raster_4x6")
        main { core.prefs.cols = 5; core.prefs.rows = 6; core.prefs.iconScale = 100; core.prefs.dockLabels = false; core.prefs.themedIcons = true; l.applySettings(); core.apps.resetIcons() }
        pause(1500)
        shot("thematische_icons")
        main { core.prefs.themedIcons = false; core.apps.resetIcons() }
        val key = core.apps.all[0].key
        app.startActivity(IconActivity.intent(app, key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        pause(900)
        shot("icon_aendern")
    }

    private fun wallpaper() {
        val b = Bitmap.createBitmap(2400, 1800, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 2400f, 1800f, intArrayOf(0xFF153B50.toInt(), 0xFFE07A5F.toInt(), 0xFFF2CC8F.toInt()), null, android.graphics.Shader.TileMode.CLAMP) })
        for (i in 0..11) c.drawCircle(i * 220f, 900f + 300 * kotlin.math.sin(i.toFloat()), 90f, android.graphics.Paint(1).apply { color = 0x66FFFFFF })
        val uri = app.contentResolver.insert(
            android.net.Uri.parse("content://media/external/images/media"),
            android.content.ContentValues().apply { put("_display_name", "senputest.png"); put("mime_type", "image/png") }
        )!!
        app.contentResolver.openOutputStream(uri)!!.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val monitor = ins.addMonitor(
            IntentFilter(Intent.ACTION_GET_CONTENT).apply { addCategory(Intent.CATEGORY_OPENABLE); addDataType("image/*") },
            Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true
        )
        app.startActivity(Intent(app, WallpaperActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        pause(2500)
        shot("hintergrund_fest")
        tap(app.getString(R.string.crop_wide))
        pause(400)
        shot("hintergrund_breit")
        tap(app.getString(R.string.apply))
        pause(600)
        tap(app.resources.getStringArray(R.array.wallpaper_targets)[0])
        pause(4000)
        ins.removeMonitor(monitor)
        home()
        pause(1200)
        shot("hintergrund_gesetzt")
        swipe(w * 0.9f, h * 0.5f, w * 0.1f, h * 0.5f, 150)
        pause(700)
        shot("hintergrund_seite_2")
        app.contentResolver.delete(uri, null, null)
    }

    private fun badges() {
        shell("cmd notification allow_listener ${ComponentName(app, "io.github.cs1o.senpu.service.BadgeService").flattenToString()}")
        pause(1500)
        shell("cmd notification post -t Hallo senpu Testnachricht")
        pause(1500)
        expect(Badges.allowed(app), "Benachrichtigungszugriff erteilt")
        expect(Badges.count("com.android.shell") == 1, "Zähler steht auf 1, tatsächlich ${Badges.count("com.android.shell")}")
        val some = core.layout.items.filter { it.kind == Kind.APP }.take(3).map { it.target.substringBefore('/') }
        Badges.publish(some.mapIndexed { n, p -> p to listOf(1, 12, 120)[n] }.toMap())
        pause(500)
        shot("zaehler")
    }

    private fun backup() {
        val l = launcher()!!
        main { l.enterEdit(); l.leaveEdit() }
        pause(500)
        val text = core.store.backup(core.layout, core.prefs)
        val items = core.layout.items.size
        main { core.prefs.cols = 6; core.layout.items.clear(); l.changed() }
        expect(core.layout.items.isEmpty(), "Layout geleert")
        // Sicherungen aus der Zeit vor der Umbenennung
        val old = text.replace("senpu-launcher", "faecher-launcher").replace(app.packageName, "app.faecher.launcher")
        expect(old.contains("app.faecher.launcher") || core.layout.items.isEmpty(), "Alte Sicherung nachgestellt")
        main { core.replaceLayout(core.store.restore(old, core.prefs)); core.layoutReplaced = true; core.settingsChanged = true; core.iconsChanged = true }
        app.startActivity(Intent(app, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        pause(900)
        home()
        pause(1500)
        dateIsGerman()
        expect(core.layout.items.size == items && core.prefs.cols == 5, "Sicherung vollständig zurück: ${core.layout.items.size} von $items")
        shot("sicherung_zurueck")
        val broken = try {
            core.store.restore("{\"format\":\"fremd\"}", core.prefs)
            false
        } catch (_: Exception) {
            true
        }
        expect(broken, "Fremde Datei wird abgelehnt")
    }

    private fun dateIsGerman() {
        val de = java.util.Locale.GERMANY
        val today = java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(de, "EEEEdMMMM"), de).format(java.util.Date())
        expect(find(today) != null, "Datum in der Sprache der App: $today")
    }

    private fun dark() {
        // Eigener Hintergrund mit Startbildschirm, hell und dunkel
        app.startActivity(Intent(app, WallpaperActivity::class.java).putExtra(WallpaperActivity.OWN, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        pause(1800)
        shot("senpu_hintergrund")
        tap(app.getString(R.string.apply))
        pause(600)
        tap(app.resources.getStringArray(R.array.wallpaper_targets)[0])
        pause(4000)
        home()
        pause(1000)
        shot("senpu_start_hell")
        shell("cmd uimode night yes")
        pause(3000)
        home()
        pause(1000)
        main { launcher()!!.perform(Actions.DRAWER) }
        pause(1000)
        shot("dunkel_uebersicht")
        back()
        pause(500)
        shot("senpu_start_dunkel")
        for ((name, dynamic) in listOf("dunkel_ordner" to false, "dunkel_ordner_dynamisch" to true)) {
            main { core.prefs.dynamicColors = dynamic; launcher()!!.recreate() }
            pause(2500)
            tap("Alltag")
            pause(900)
            shot(name)
            back()
            pause(500)
        }
        main { core.prefs.dynamicColors = false; launcher()!!.recreate() }
        pause(2500)
        val l0 = launcher()!!
        main { core.prefs.fanSection = 1; l0.perform(Actions.FAN) }
        pause(900)
        shot("dunkel_faecher")
        back()
        pause(500)
        main { core.prefs.fanSection = 2; l0.perform(Actions.FAN) }
        pause(900)
        shot("dunkel_faecher_werkzeuge")
        back()
        pause(500)
        app.startActivity(SettingsActivity.page(app, "").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(1500)
        shot("dunkel_einstellungen")
        home()
        main { launcher()!!.perform(Actions.DRAWER) }
        pause(800)
        back()
        pause(600)
        main { launcher()!!.perform(Actions.PANEL) }
        pause(700)
        shot("dunkel_bedienfeld")
        back()
        pause(500)
        // OLED-Schwarz ohne dynamische Farben
        main { core.prefs.oled = true; core.prefs.dynamicColors = false; core.recreate = true; core.iconsChanged = true }
        app.startActivity(SettingsActivity.page(app, SettingsActivity.LOOK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(1200)
        shot("oled_einstellungen")
        home()
        pause(1500)
        main { launcher()!!.perform(Actions.DRAWER) }
        pause(1000)
        shot("oled_uebersicht")
        fun dot() = ui.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false).getPixel(w / 2, (h * 0.93f).toInt()) and 0xFFFFFF
        val blurs = launcher()!!.overlays.blurs
        expect(!blurs || dot() != 0, "OLED mit Unschärfe ($blurs) scheint durch: ${Integer.toHexString(dot())}")
        back()
        pause(500)
        main { core.prefs.folderBlur = false; launcher()!!.perform(Actions.DRAWER) }
        pause(1000)
        shot("oled_ohne_unschaerfe")
        expect(dot() == 0, "Ohne Unschärfe ist es echtes Schwarz: ${Integer.toHexString(dot())}")
        back()
        main { core.prefs.folderBlur = true }
        pause(500)
        main { launcher()!!.enterEdit() }
        pause(700)
        shot("oled_bearbeiten")
        home()
        shell("cmd uimode night no")
        pause(3000)
        app.startActivity(SettingsActivity.page(app, "").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        pause(1200)
        shot("feste_farben_hell")
        main { core.prefs.theme = 2; core.applyTheme() }
        pause(2000)
        shot("dunkel_erzwungen")
        expect(app.resources.configuration.uiMode and 0x30 == 0x20, "Dunkles Design trotz hellem System")
        main { core.prefs.theme = 0; core.applyTheme(); core.prefs.oled = false; core.prefs.dynamicColors = true; core.recreate = true; core.iconsChanged = true }
        pause(1500)
        home()
        pause(1200)
        main { launcher()!!.perform(Actions.FAN) }
        pause(900)
        shot("dynamische_farben_faecher")
        back()
        main { core.prefs.dynamicColors = false; core.recreate = true; core.iconsChanged = true }
        pause(1500)
        home()
        pause(1500)
    }

    /** Baut im alten Launcher einen Ordner und lässt Senpu dann alles übernehmen. */
    private fun moving() {
        val old = OldHome.find(app) ?: return note("kein anderer Launcher da")
        note("Alter Launcher: ${old.flattenToShortString()}, gemerkt: ${core.prefs.oldHome}")
        app.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(old).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        pause(2500)
        val seen = nodes().filter { it.isLongClickable && !it.text.isNullOrEmpty() }
        note("Dort zu sehen: " + seen.joinToString { "${it.text} ${bounds(it).toShortString()}" })
        val hasFolder = { nodes().any { it.contentDescription?.toString()?.startsWith("Folder") == true } }
        // Ordner bauen: Icon genau auf ein anderes legen, kurz warten, loslassen
        for (drop in listOf(0, -40, -70)) {
            if (hasFolder()) break
            val a = nodes().firstOrNull { it.text?.toString() == "Gmail" } ?: break
            val b = nodes().firstOrNull { it.text?.toString() == "YouTube" } ?: break
            val p = bounds(a)
            val q = bounds(b)
            val t = down(p.exactCenterX(), p.exactCenterY())
            pause(900)
            glide(t, p.exactCenterX(), p.exactCenterY(), q.exactCenterX(), q.exactCenterY() + drop, 350)
            pause(450)
            up(t, q.exactCenterX(), q.exactCenterY() + drop)
            pause(1500)
        }
        val folder = hasFolder()
        note("Ordner im alten Launcher: $folder")
        fillOldHome()
        shot("umzug_vorher")
        home()
        val before = core.layout.items.size
        main { core.prefs.importPending = true }
        val service = ComponentName(app, "io.github.cs1o.senpu.service.ImportService").flattenToString()
        shell("settings put secure enabled_accessibility_services $service")
        shell("settings put secure accessibility_enabled 1")
        pause(3500)
        shot("umzug_laeuft")
        for (i in 0 until 80) {
            pause(500)
            if (launcher() != null && core.importReport != null) break
        }
        pause(1500)
        note("Fenster: ${ui.rootInActiveWindow?.packageName}, Ergebnis ${core.importReport?.apps} Apps, ${core.importReport?.folders} Ordner")
        shot("umzug_ergebnis")
        note("Übernommen: Raster ${core.prefs.cols}x${core.prefs.rows}, Dock ${core.prefs.dockSlots}, Seiten ${core.layout.pageCount}: " +
            core.layout.items.joinToString { "${it.kind}@${it.page}/${it.x},${it.y} ${it.title}${it.children.map { c -> c.target.substringBefore('/') }}${it.target.substringBefore('/')}" })
        expect((core.importReport?.apps ?: 0) > 0, "Umzug fertig gemeldet")
        expect(core.layout.items.count { it.kind == Kind.APP } >= 5, "Apps übernommen")
        note("Seite von Fotos: ${core.layout.items.firstOrNull { it.target.startsWith("com.google.android.apps.photos/") }?.page}")
        if (folder) expect(core.layout.items.any { it.kind == Kind.FOLDER && it.children.size == 2 }, "Ordner übernommen")
        val oldDock = seen.filter { bounds(it).centerY() > h * 0.78f && bounds(it).centerY() < h * 0.87f }.map { it.text.toString() }
        expect(core.layout.items.count { it.inDock } == oldDock.size && core.layout.items.none { it.inDock && it.kind == Kind.ACTION }, "Hauptleiste unverändert, kein Knopf dazwischen: $oldDock")
        expect(service !in shell("settings get secure enabled_accessibility_services"), "Dienst hat sich abgeschaltet")
        main { core.importReport = null; launcher()!!.recreate() }
        pause(1500)
        shot("umzug_startbildschirm")
        main { core.undoImport(); launcher()!!.recreate() }
        pause(1500)
        expect(core.layout.items.size == before && core.prefs.cols == 5, "Rückgängig stellt alles wieder her")
    }

    /** Füllt den alten Startbildschirm, bis eine zweite Seite entsteht. Das bleibt, beim nächsten Lauf entfällt es. */
    private fun fillOldHome() {
        fun add(n: AccessibilityNodeInfo) = n.actionList.firstOrNull { it.label?.toString()?.contains("Add to home", true) == true }
        for (i in 0 until 22) {
            ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            pause(300)
            val more = nodes().any { n -> n.isScrollable && n.actionList.any { it == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD } }
            if (more) return note("Alter Launcher hat mehrere Seiten, $i Icons dazugelegt")
            swipe(w * 0.5f, h * 0.62f, w * 0.5f, h * 0.15f, 200)
            pause(900)
            val apps = nodes().filter { it.isLongClickable && !it.text.isNullOrEmpty() && add(it) != null }
            if (i == 0) shot("umzug_alle_apps")
            val n = apps.getOrNull(i % maxOf(1, apps.size)) ?: return note("keine Hinzufügen-Aktion: " + nodes().firstOrNull { it.isLongClickable }?.actionList?.map { it.label ?: it.id })
            n.performAction(add(n)!!.id)
            pause(900)
        }
    }

    private fun languages() {
        for (tag in Languages.TAGS) {
            shell("cmd locale set-app-locales ${app.packageName} --user 0 --locales $tag")
            pause(1200)
            app.startActivity(SettingsActivity.page(app, "").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            pause(1000)
            shot("sprache_$tag")
        }
        shell("cmd locale set-app-locales ${app.packageName} --user 0 --locales de-DE")
        pause(1500)
        home()
    }

    private fun lock() {
        val service = ComponentName(app, "io.github.cs1o.senpu.service.LockService").flattenToString()
        shell("settings put secure enabled_accessibility_services $service")
        shell("settings put secure accessibility_enabled 1")
        pause(2500)
        expect(LockService.enabled, "Sperrdienst läuft")
        val l = launcher()!!
        main { core.prefs.setGesture(Gesture.DOUBLE_TAP, Actions.LOCK) }
        swipe(w * 0.5f, h * 0.35f, w * 0.5f, h * 0.62f, 150)
        pause(1200)
        shot("benachrichtigungen")
        back()
        pause(800)
        val p = free(l)
        repeat(2) { val t = down(p.first, p.second); up(t, p.first, p.second); pause(60) }
        val t0 = SystemClock.uptimeMillis()
        while (app.getSystemService(PowerManager::class.java).isInteractive && SystemClock.uptimeMillis() - t0 < 2000) pause(10)
        note("Display aus nach ${SystemClock.uptimeMillis() - t0} ms")
        pause(1500)
        val power = app.getSystemService(PowerManager::class.java)
        expect(!power.isInteractive, "Doppeltipp schaltet den Bildschirm aus")
        shell("input keyevent KEYCODE_WAKEUP")
        pause(800)
        shell("wm dismiss-keyguard")
        pause(1500)
    }

    /** Zufällige Eingaben. Findet Abstürze, an die niemand gedacht hat. */
    private fun monkey() {
        // Ohne Sperrdienst, sonst schaltet ein zufälliger Doppeltipp den Bildschirm aus und der Rest hängt
        main { core.prefs.setGesture(Gesture.DOUBLE_TAP, Gesture.DOUBLE_TAP.default) }
        shell("settings delete secure enabled_accessibility_services")
        shell("settings put secure accessibility_enabled 0")
        pause(1000)
        val r = shell("monkey -p ${app.packageName} -c android.intent.category.HOME -c android.intent.category.LAUNCHER -s 42 --throttle 15 --pct-syskeys 0 --pct-appswitch 5 --kill-process-after-error 4000")
        note("Affe: " + r.lines().takeLast(6).joinToString(" | "))
        shell("input keyevent KEYCODE_WAKEUP")
        home()
        pause(1000)
        shot("affe_danach")
        if (core.layout.on(core.layout.mainPage).any { it.kind == Kind.CLOCK }) dateIsGerman()
        expect("// CRASH" !in r && "// NOT RESPONDING" !in r, "Kein Absturz bei 4000 Zufallseingaben")
    }

    // --- Werkzeug ------------------------------------------------------------------------------

    private fun note(s: String) = log.appendText(s + "\n")
    private fun pause(ms: Long) = SystemClock.sleep(ms)
    private val onMain get() = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
    private fun main(block: () -> Unit) = if (onMain) block() else ins.runOnMainSync(block)
    private fun <T> on(l: Launcher, block: () -> T): T {
        var r: Result<T>? = null
        main { r = runCatching(block) }
        return r!!.getOrThrow()
    }

    private fun expect(ok: Boolean, what: String) {
        note((if (ok) "   ja    " else "   NEIN  ") + what)
        if (!ok) error("Erwartet: $what")
    }

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd)).use { String(it.readBytes()) }

    private fun shot(name: String) {
        val b = ui.takeScreenshot() ?: return note("kein Bild: $name")
        // Halbe Größe reicht zum Ansehen
        val s = Bitmap.createScaledBitmap(b.copy(Bitmap.Config.ARGB_8888, false), b.width / 2, b.height / 2, true)
        File(out, "%02d_%s.png".format(++shots, name)).outputStream().use { s.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun home() {
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        pause(700)
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        pause(700)
    }

    private fun back() = ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)

    private fun resumed(): Activity? {
        var r: Activity? = null
        main { r = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return r
    }

    private fun launcher(): Launcher? {
        var r: Launcher? = null
        main { r = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<Launcher>().firstOrNull() }
        return r
    }

    private fun nodes(): List<AccessibilityNodeInfo> {
        val all = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            all += n
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(ui.rootInActiveWindow)
        return all.filter { it.isVisibleToUser }
    }

    private fun find(vararg texts: String): AccessibilityNodeInfo? =
        nodes().firstOrNull { n -> texts.any { it.equals(n.text?.toString(), true) || it.equals(n.contentDescription?.toString(), true) } }

    private fun bounds(n: AccessibilityNodeInfo) = Rect().also { n.getBoundsInScreen(it) }

    private fun tap(vararg texts: String) {
        var n: AccessibilityNodeInfo? = null
        for (i in 0..9) {
            n = find(*texts)
            if (n != null) break
            pause(200)
        }
        val r = bounds(n ?: error("Nicht auf dem Bildschirm: ${texts.joinToString()}. Zu sehen: " + nodes().mapNotNull { it.text ?: it.contentDescription }.take(40)))
        val t = down(r.exactCenterX(), r.exactCenterY())
        up(t, r.exactCenterX(), r.exactCenterY())
        pause(120)
    }

    private fun center(l: Launcher, i: Item): Pair<Float, Float> {
        if (!i.inDock && on(l) { l.home.workspace.current } != i.page) {
            main { l.home.workspace.goTo(i.page, false) }
            pause(300)
        }
        return on(l) {
            // findViewWithTag überspringt Widgets
            val v = (listOf(l.home.workspace.cells.getOrNull(i.page)) + l.home.dockCells).firstNotNullOfOrNull { it?.viewFor(i) } ?: error("Keine Ansicht für ${l.labelOf(i)}")
            val p = IntArray(2)
            v.getLocationOnScreen(p)
            p[0] + v.width / 2f to p[1] + v.height / 2f
        }
    }

    /** Freie Stelle auf der aktuellen Seite. */
    private fun free(l: Launcher): Pair<Float, Float> = on(l) {
        val ws = l.home.workspace
        val c = ws.cells[ws.current]
        val (x, y) = Grid(c.cols, c.rows, core.layout.on(ws.current)).firstFree() ?: error("Seite ist voll")
        val r = c.rectOf(x, y, 1, 1)
        val p = IntArray(2)
        c.getLocationOnScreen(p)
        p[0] + r.centerX() to p[1] + r.centerY()
    }

    private fun send(t: Long, action: Int, vararg pts: Pair<Float, Float>) {
        val props = Array(pts.size) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(pts.size) { MotionEvent.PointerCoords().apply { x = pts[it].first; y = pts[it].second; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        ui.injectInputEvent(e, true)
        e.recycle()
    }

    private fun down(x: Float, y: Float): Long = SystemClock.uptimeMillis().also { send(it, MotionEvent.ACTION_DOWN, x to y) }
    private fun up(t: Long, x: Float, y: Float) = send(t, MotionEvent.ACTION_UP, x to y)

    private fun glide(t: Long, x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val n = (ms / 12).toInt().coerceAtLeast(3)
        for (i in 1..n) {
            val f = i.toFloat() / n
            send(t, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * f to y1 + (y2 - y1) * f)
            pause(8)
        }
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val t = down(x1, y1)
        glide(t, x1, y1, x2, y2, ms)
        up(t, x2, y2)
    }

    private fun twoFingersUp() {
        val a = w * 0.35f
        val b = w * 0.65f
        var y = h * 0.65f
        val t = down(a, y)
        send(t, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), a to y, b to y)
        repeat(20) {
            y -= h * 0.015f
            send(t, MotionEvent.ACTION_MOVE, a to y, b to y)
            pause(8)
        }
        send(t, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), a to y, b to y)
        up(t, a, y)
    }
}
