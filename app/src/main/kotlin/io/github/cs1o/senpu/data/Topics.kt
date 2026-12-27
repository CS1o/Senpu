// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/** Themen für Ordnervorschläge. Die Reihenfolge entspricht der Namensliste „topics“ in den Texten. */
enum class Topic { MEDIA, GAMES, TOOLS, CHAT, SOCIAL, PHOTO, OFFICE, SHOPPING, FINANCE, TRAVEL, NEWS, HEALTH, SMART_HOME, LEARN }

/**
 * Ordnet Apps einem Thema zu, ganz ohne Internet. Der Reihe nach zählen:
 * 1. eindeutige Paketnamen, 2. ob sich die App selbst als Spiel ausgibt, 3. bekannte Namen,
 * 4. die Kategorie, die der Entwickler hinterlegt hat, 5. wofür Android die App nutzt,
 * 6. eine mitgelieferte Spiele-Engine, 7. Wörter im Namen.
 */
class Topics(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Schlüssel ist der Speicherort. Der ändert sich bei jedem Update, dann wird neu geprüft. */
    private val cache = HashMap<String, Topic?>()

    /** [done] läuft im Hauptthread und bekommt App-Schlüssel und Thema. Apps ohne Thema fehlen. */
    fun sort(apps: List<App>, done: (Map<String, Topic>) -> Unit = {}) {
        worker.execute {
            val result = HashMap<String, Topic>()
            var roles: Map<String, Topic>? = null
            for (a in apps) {
                if (a.pkg == context.packageName) continue
                val info = a.info.applicationInfo
                // Eine App kann mehrere Startsymbole mit verschiedenen Namen haben
                val id = "${info.sourceDir}|${a.key}|${a.original}"
                if (id !in cache) {
                    val r = roles ?: roles().also { roles = it }
                    cache[id] = try {
                        find(a, info, r)
                    } catch (_: Exception) {
                        null
                    }
                }
                cache[id]?.let { result[a.key] = it }
            }
            main.post { done(result) }
        }
    }

    private fun find(a: App, info: ApplicationInfo, roles: Map<String, Topic>): Topic? {
        TopicNames.byPackage(a.pkg)?.let { return it }
        if (saysGame(info)) return Topic.GAMES
        TopicNames.byBrand(a.pkg, a.foldedOriginal ?: a.folded)?.let { return it }
        when (info.category) {
            ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> return Topic.MEDIA
            ApplicationInfo.CATEGORY_IMAGE -> return Topic.PHOTO
            ApplicationInfo.CATEGORY_SOCIAL -> return Topic.SOCIAL
            ApplicationInfo.CATEGORY_NEWS -> return Topic.NEWS
            ApplicationInfo.CATEGORY_MAPS -> return Topic.TRAVEL
        }
        roles[a.pkg]?.let { return it }
        if (hasEngine(info)) return Topic.GAMES
        TopicNames.byWord(a.pkg, a.foldedOriginal ?: a.folded)?.let { return it }
        // Diese beiden Angaben sind sehr dehnbar, deshalb zuletzt
        return when (info.category) {
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> Topic.OFFICE
            ApplicationInfo.CATEGORY_ACCESSIBILITY -> Topic.TOOLS
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun saysGame(info: ApplicationInfo): Boolean {
        if (info.category == ApplicationInfo.CATEGORY_GAME || info.flags and ApplicationInfo.FLAG_IS_GAME != 0) return true
        // Anmeldung bei Google Play Spiele
        val meta = try {
            context.packageManager.getApplicationInfo(info.packageName, PackageManager.GET_META_DATA).metaData
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        return meta?.containsKey("com.google.android.gms.games.APP_ID") == true
    }

    /** Spiele bringen ihre Engine als Bibliothek mit. Geöffnet wird nur das Inhaltsverzeichnis der APK. */
    private fun hasEngine(info: ApplicationInfo): Boolean {
        if (info.flags and ApplicationInfo.FLAG_SYSTEM != 0) return false
        if (info.nativeLibraryDir?.let { File(it).list() }?.any { it in ENGINES } == true) return true
        val files = listOfNotNull(info.sourceDir) + info.splitSourceDirs.orEmpty()
        return files.any { f ->
            try {
                ZipFile(f).use { z -> ABIS.any { abi -> ENGINES.any { z.getEntry("lib/$abi/$it") != null } } }
            } catch (_: Exception) {
                false
            }
        }
    }

    /** Welche Apps sich für Musik, Karten, Rechner und so weiter anmelden. */
    private fun roles(): Map<String, Topic> {
        val m = HashMap<String, Topic>()
        fun add(t: Topic, i: Intent) {
            try {
                context.packageManager.queryIntentActivities(i, 0).forEach { m.putIfAbsent(it.activityInfo.packageName, t) }
            } catch (_: RuntimeException) {
            }
        }
        fun role(t: Topic, name: String) = add(t, Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_$name"))
        role(Topic.CHAT, "MESSAGING")
        role(Topic.CHAT, "EMAIL")
        role(Topic.CHAT, "CONTACTS")
        role(Topic.PHOTO, "GALLERY")
        role(Topic.MEDIA, "MUSIC")
        role(Topic.TRAVEL, "MAPS")
        role(Topic.OFFICE, "CALENDAR")
        role(Topic.HEALTH, "FITNESS")
        for (r in listOf("CALCULATOR", "FILES", "MARKET", "BROWSER", "WEATHER")) role(Topic.TOOLS, r)
        add(Topic.CHAT, Intent(Intent.ACTION_DIAL))
        add(Topic.PHOTO, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        return m
    }

    private companion object {
        val ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        val ENGINES = setOf(
            "libunity.so", "libil2cpp.so", "libUE4.so", "libUnreal.so", "libgodot_android.so", "libcocos2dcpp.so",
            "libcocos2djs.so", "libcocos2dlua.so", "libcocos.so", "libgdx.so", "libyoyo.so", "libcorona.so",
        )
    }
}

/** Bekannte Apps und Wörter. Reine Textsuche ohne Android, damit sie sich einfach testen lässt. */
object TopicNames {
    private fun list(s: String) = s.trim().split(Regex("\\s+"))

    /** Paketnamen oder ihr Anfang. Nur nötig, wo der Name allein in die Irre führt. */
    private val packages: Map<String, Topic> = buildMap {
        fun put(t: Topic, s: String) = list(s).forEach { put(it, t) }
        put(Topic.MEDIA, """
            com.amazon.mp3 com.amazon.avod com.audible com.google.android.youtube com.google.android.apps.youtube
            com.google.android.videos com.google.android.music com.google.android.apps.podcasts com.google.android.apps.tv
            com.apple.android.music com.apple.atve com.samsung.android.video com.sec.android.app.music com.sec.android.app.voicenote
            com.sony.playmemories de.zdf de.ard com.zdf de.swr de.wdr de.br de.ndr org.videolan
        """)
        put(Topic.GAMES, """
            com.supercell com.king com.rovio com.zeptolab com.lima com.mojang com.ea com.gameloft com.nianticlabs com.innersloth
            com.mihoyo com.hoyoverse com.activision com.epicgames com.roblox com.playrix com.outfit7 com.kiloo com.sybogames com.imangi
            com.halfbrick com.miniclip com.zynga com.nintendo com.square_enix com.squareenix com.blizzard com.valvesoftware
            com.ubisoft com.tencent.ig com.dts com.scopely com.peakgames com.dreamgames com.moonactive com.chess org.lichess
            com.easybrain com.fingersoft com.nekki com.bandainamcoent com.netmarble com.etermax com.ninjakiwi com.popcap com.sega
            com.rockstargames com.devolverdigital com.playdigious com.plarium com.igg com.lilithgames com.pixonic com.wargaming net.wargaming
            com.google.android.play.games com.playstation com.scee com.microsoft.xboxone com.gog org.ppsspp com.retroarch org.dolphinemu
            io.voodoo com.ketchapp com.sgn com.playgendary com.crazylabs com.azurgames com.tapblaze com.habby com.konami com.capcom
        """)
        put(Topic.TOOLS, """
            com.android.vending com.android.settings com.android.chrome com.google.android.calculator com.google.android.deskclock
            com.google.android.apps.nbu.files com.google.android.googlequicksearchbox com.google.android.apps.translate com.google.ar.lens
            com.google.android.apps.authenticator2 com.google.android.apps.adm com.google.android.apps.recorder com.google.android.apps.safetyhub
            com.google.android.apps.walletnfcrel com.google.android.apps.chromecast.setup com.sec.android.app.myfiles com.sec.android.app.popupcalculator
            com.sec.android.app.clockpackage com.sec.android.app.sbrowser com.sec.android.app.samsungapps com.sec.android.daemonapp
            com.azure.authenticator com.amazon.venezia com.microsoft.emmx org.fdroid com.android.stk
        """)
        put(Topic.CHAT, """
            com.google.android.apps.messaging com.google.android.dialer com.google.android.contacts com.google.android.gm
            com.google.android.apps.tachyon com.google.android.apps.dynamite com.google.android.apps.meetings
            com.samsung.android.messaging com.samsung.android.dialer com.samsung.android.app.contacts com.samsung.android.email
            com.facebook.orca com.facebook.mlite com.microsoft.office.outlook com.microsoft.teams
            org.thoughtcrime.securesms jp.naver.line com.wire im.vector network.loki com.slack com.android.mms com.android.contacts com.android.dialer com.android.phone us.zoom
        """)
        put(Topic.SOCIAL, "com.facebook.katana com.facebook.lite com.twitter com.instagram com.zhiliaoapp com.ss.android.ugc.trill org.joinmastodon com.xing com.linkedin")
        put(Topic.PHOTO, """
            com.google.android.apps.photos com.google.android.googlecamera com.sec.android.gallery3d com.sec.android.app.camera
            com.niksoftware.snapseed com.adobe.lrmobile com.adobe.psmobile com.instagram.layout
            com.google.android.apps.photosgo com.lemon.lvoverseas com.gopro
        """)
        put(Topic.OFFICE, """
            com.google.android.calendar com.google.android.keep com.google.android.apps.docs com.google.android.apps.tasks
            com.microsoft.office com.microsoft.skydrive com.microsoft.todos com.samsung.android.calendar com.samsung.android.app.notes
            com.samsung.android.app.reminder com.adobe.reader com.openai.chatgpt com.anthropic.claude
            com.google.android.apps.bard com.microsoft.copilot ai.perplexity
        """)
        put(Topic.SHOPPING, "com.amazon.mshop com.amazon.windowshop com.ebay com.ebaykleinanzeigen com.zzkko com.einnovation.temu de.netto")
        put(Topic.FINANCE, "com.google.android.apps.nbu.paisa de.number26 com.db.pwcc com.revolut de.traderepublic com.paypal com.starfinanz")
        put(Topic.TRAVEL, "com.google.android.apps.maps com.google.earth de.hafas de.bahn com.google.android.apps.travel com.waze com.ubercab com.airbnb com.booking net.osmand")
        put(Topic.NEWS, "com.amazon.kindle com.google.android.apps.magazines com.google.android.apps.books com.netbiscuits.bild de.zeit de.welt de.focus com.guardian com.ideashower de.spiegel de.stern com.tolino")
        put(Topic.HEALTH, "com.google.android.apps.fitness com.google.android.apps.healthdata com.sec.android.app.shealth com.samsung.android.app.watchmanager com.google.android.apps.wear com.fitbit com.garmin de.tk de.aok com.calm org.iggymedia de.barmer")
        put(Topic.SMART_HOME, "com.google.android.apps.chromecast.app com.amazon.dee.app com.samsung.android.oneconnect com.philips.lighting com.signify de.avm com.ikea.tradfri com.ikea.inter com.tuya io.homeassistant com.ring com.sonos com.tplink de.eq3")
        put(Topic.LEARN, "com.google.android.apps.classroom com.google.android.apps.education")
    }

    /** Namen, die für sich sprechen. Verglichen wird mit App-Name und Paketname. „=“ heißt: nur wenn die App genau so heißt. */
    private val brands: Map<Topic, List<String>> = mapOf(
        Topic.MEDIA to list("""
            spotify youtube twitch netflix disneyplus primevideo =joyn rtlplus tvnow dazn skygo wowtv magentatv zattoo waipu soundcloud
            deezer =tidal qobuz napster shazam audible bookbeat storytel pocketcasts antennapod castbox podimo tunein radioplayer radiode
            plexapp jellyfin =emby kodi vlc musicolet poweramp mxplayer crunchyroll paramount audiothek mediathek ardmediathek vimeo
            bandcamp newpipe stremio imdb letterboxd hbomax rakutentv plutotv beatport symfonium
        """),
        Topic.GAMES to list("""
            minecraft roblox pokemon fortnite angrybirds cuttherope doodlejump candycrush clashofclans clashroyale brawlstars subwaysurf
            templerun amongus geometrydash hillclimb fruitninja jetpackjoyride plantsvszombies stardew terraria genshin honkai wordle
            sudoku solitaire solitair mahjong tetris pacman 2048 quizduell skribbl =monopoly scrabble hearthstone callofduty
            pubg freefire coinmaster royalmatch gardenscapes homescapes asphalt realracing fifamobile balatro slaythespire vampiresurvivors
        """),
        Topic.TOOLS to list("""
            firefox =opera =brave vivaldi duckduckgo ecosia kiwibrowser bitwarden 1password keepass keepassdx lastpass aegis authenticator speedtest wifianalyzer
            solidexplorer totalcommander cxfile fdroid aurorastore termux tasker macrodroid nordvpn expressvpn protonvpn mullvad surfshark
            wireguard teamviewer anydesk rustdesk deepl accuweather wetteronline wetterapp wetter.com dwd warnwetter weatherapp ccleaner adguard blokada
            localsend tailscale openvpn shizuku nfctools phyphox
        """),
        Topic.CHAT to list("""
            whatsapp telegram =signal threema discord viber skype wechat =element =wire =messenger =line kakaotalk =slack gmail protonmail thunderbird
            k9mail fairemail bluemail gmx webde tutanota tuta aquamail =zoom webex jitsi =matrix teamspeak googlemeet simplex =session
        """),
        Topic.SOCIAL to list("""
            facebook instagram snapchat tiktok twitter =threads bereal pinterest tumblr reddit mastodon bluesky linkedin xing jodel nebenan
            tinder bumble =hinge badoo lovoo onlyfans patreon vkontakte quora 9gag tusky infinityforreddit parship okcupid grindr
        """),
        Topic.PHOTO to list("""
            snapseed lightroom photoshop picsart vsco canva capcut inshot remini facetune kinemaster opencamera gcam
            simplegallery fossify.gallery immich polarr youcam retrica b612 cewe
        """),
        Topic.OFFICE to list("""
            evernote notion onenote todoist trello asana dropbox onedrive nextcloud owncloud googledrive googledocs docusign adobeacrobat
            camscanner microsoft365 libreoffice wpsoffice obsidian joplin ticktick simplenote clickup monday jira confluence
            chatgpt claude gemini copilot perplexity github gitlab personio elster googlekeep
        """),
        Topic.SHOPPING to list("""
            amazon ebay kleinanzeigen vinted zalando =otto aliexpress temu shein etsy lidl aldi rewe edeka kaufland penny =netto rossmann
            dmapp mydm ikea mediamarkt =saturn decathlon aboutyou hm payback idealo geizhals mydealz lieferando wolt ubereats
            mcdonalds burgerking toogoodtogo flink gorillas dhl hermes dpd deutschepost postdhl asos =wish willhaben bringeinkaufsliste
            tchibo =obi bauhaus hornbach toom alternate
        """),
        Topic.FINANCE to list("""
            paypal sparkasse pushtan volksbank vrbanking commerzbank deutschebank postbank comdirect consorsbank dkb ingdiba n26 bunq revolut
            klarna traderepublic scalable coinbase binance bitpanda kraken cryptocom metamask =wise finanzguru outbank starfinanz
            securego phototan targobank norisbank santander hypovereinsbank unicredit wiso taxfix smartsteuer sumup metatrader etoro
        """),
        Topic.TRAVEL to list("""
            googlemaps waze hereweego osmand organicmaps komoot dbnavigator =navigator flixbus uber =bolt freenow =lime =tier =voi =bird
            sharenow =miles blablacar airbnb booking tripadvisor skyscanner expedia trivago ryanair lufthansa eurowings easyjet
            adac tanken clevertanken parknow easypark bvg mvg hvv vbb rmv vrr vvs oebb sbb bahnhof =trainline omio checkmytrip
            opentopo =locus outdooractive flightradar24 enbwmobility
        """),
        Topic.NEWS to list("""
            tagesschau spiegel zeitonline faz sueddeutsche ntv =focus heise =golem kicker bildzeitung bbcnews cnn nytimes =guardian
            flipboard feedly inoreader =pocket upday kindle tolino onleihe libby wattpad webtoon goodreads computerbase
            chefkoch zeitung t-online handelsblatt sportschau onefootball transfermarkt readera moonreader
        """),
        Topic.HEALTH to list("""
            fitbit garmin strava adidasrunning runtastic runkeeper nikerun yazio myfitnesspal fddb lifesum headspace =calm 7mind samsunghealth
            mifitness sleepasandroid doctolib teladoc jameda =drip =clue =flo urbansportsclub mcfit fitx freeletics gymondo
            withings =oura =whoop polarflow coronawarn erezept zepplife hevy strongapp
        """),
        Topic.SMART_HOME to list("""
            philipshue smartlife tuya fritzapp myfritz smartthings homeassistant tapo kasa tado netatmo homematic shelly govee
            nanoleaf alexa sonos roborock dreamehome ecovacs irobot homeconnect mihome xiaomihome ewelink wled boschsmarthome aqara eufy reolink =blink =ring
        """),
        Topic.LEARN to list("duolingo babbel busuu anki ankidroid quizlet wikipedia khanacademy coursera udemy simpleclub =anton sofatutor blinkist leodict dictcc photomath brilliant =moodle memrise =pons langenscheidt skillshare geogebra"),
    )

    /** Allgemeine Wörter, schwächer als Namen. */
    private val words: Map<Topic, List<String>> = linkedMapOf(
        Topic.TOOLS to list("""
            taschenlampe flashlight torch rechner taschenrechner calculator calc qr qrcode barcode scanner scan kompass compass wasserwaage
            lineal einheiten umrechner converter uhr clock wecker alarm timer stoppuhr stopwatch wetter weather regenradar vpn browser
            datei dateien files filemanager dateimanager explorer backup cleaner reiniger launcher tastatur keyboard translate ubersetzer
            passwort password authentifizierung remote fernbedienung recorder rekorder diktiergerat einstellungen settings store
            download bluetooth wifi wlan netzwerk network battery akku tools tool werkzeuge utility sensor widget
        """),
        Topic.GAMES to list("game games spiel spiele puzzle arcade racing chess schach ludo quiz poker casino slots tycoon simulator rpg shooter jump runner bubble blocks zombie"),
        Topic.MEDIA to list("musik music player video videos film filme movie movies tv fernsehen stream streaming radio podcast podcasts horbuch horbucher audiobook audiobooks equalizer kino"),
        Topic.CHAT to list("chat sms mail email telefon phone kontakte contacts dialer messages messaging meet meeting"),
        Topic.PHOTO to list("foto fotos photo photos kamera camera galerie gallery bilder collage bildbearbeitung"),
        Topic.FINANCE to list("bank banking konto finanzen finance wallet geld money aktien stocks trading depot borse krypto crypto bitcoin steuer kasse sparen"),
        Topic.HEALTH to list("health gesundheit fitness workout training yoga laufen running schritte steps schrittzahler pedometer schlaf sleep apotheke krankenkasse diat kalorien calorie calories arzt medikamente meditation puls"),
        Topic.TRAVEL to list("maps karten karte navigation navi reise reisen travel hotel hotels flug fluge flight flights bahn bus fahrplan ticket tickets taxi parken parking tankstelle gps wandern hiking"),
        Topic.SHOPPING to list("shop shopping einkaufen einkaufsliste angebote prospekt prospekte deals coupon coupons supermarkt lieferservice pizza versand paket"),
        Topic.NEWS to list("news nachrichten zeitung magazin magazine ebook ebooks reader bucher books rss comic comics manga"),
        Topic.SMART_HOME to list("smarthome smart home thermostat steckdose licht lights lamp"),
        Topic.LEARN to list("lernen learn learning vokabeln vocabulary worterbuch dictionary sprachkurs schule school uni kurs course mathe math lexikon"),
        Topic.OFFICE to list("notizen notes notiz kalender calendar office pdf dokumente documents docs sheets slides todo aufgaben tasks erinnerungen planer planner drive cloud word excel powerpoint"),
        Topic.SOCIAL to list("dating community forum social"),
    )

    private val noise = setOf("com", "de", "org", "net", "io", "android", "google", "app", "apps", "mobile", "client", "free", "pro", "lite", "samsung", "sec", "www", "smart")

    fun byPackage(pkg: String): Topic? {
        // Vom ganzen Namen bis zu den ersten zwei Teilen, damit der genaueste Eintrag gewinnt
        var p = pkg.lowercase()
        while (true) {
            packages[p]?.let { return it }
            val cut = p.lastIndexOf('.')
            if (cut < 0) return null
            p = p.substring(0, cut)
        }
    }

    fun byBrand(pkg: String, folded: String) = best(brands, pkg, folded, 6)

    fun byWord(pkg: String, folded: String) = best(words, pkg, folded, 7)

    /** Kurze Wörter müssen ganz passen, lange dürfen auch in einem anderen stecken: „Wetteronline“. */
    private fun best(table: Map<Topic, List<String>>, pkg: String, folded: String, long: Int): Topic? {
        val name = folded.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val parts = pkg.lowercase().split('.', '_').filter { it !in noise }
        val solid = name.joinToString("")
        // Der sichtbare Name zählt mehr als der Paketname
        for ((t, l) in table) if (l.any { w -> if (w[0] == '=') solid == w.substring(1) else w in name || w == solid || w.length >= long && w in solid }) return t
        for ((t, l) in table) if (l.any { w -> w[0] != '=' && (w in parts || w.length >= long && parts.any { w in it }) }) return t
        return null
    }
}
