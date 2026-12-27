// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.annotation.SuppressLint
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.graphics.drawable.Drawable
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.Tools
import io.github.cs1o.senpu.screen.WallpaperActivity
import io.github.cs1o.senpu.ui.EASE_OUT
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.WRAP
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.column
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.glyph
import io.github.cs1o.senpu.ui.iconButton
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.pill
import io.github.cs1o.senpu.ui.ripple
import io.github.cs1o.senpu.ui.rounded
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.weight
import java.util.concurrent.Executors

/** Karte am unteren Rand. */
@SuppressLint("ViewConstructor")
abstract class Card(host: Launcher) : Overlay(host) {
    protected val card = host.column {
        background = rounded(p.surface, dp(32f).toFloat())
        isClickable = true
        setPadding(dp(20), dp(20), dp(20), dp(20))
    }

    init {
        setOnClickListener { close() }
        addView(card, LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
    }

    override fun enter() {
        alpha = 0f
        card.translationY = dp(120f).toFloat()
        animate().alpha(1f).setDuration(140).start()
        card.animate().translationY(0f).setDuration(280).setInterpolator(EASE_OUT).start()
    }
}

/** Bedienfeld: Helligkeit, Drehen, Taschenlampe. */
@SuppressLint("ViewConstructor")
class PanelOverlay(host: Launcher) : Card(host) {
    private val tools: Tools = Tools(host) { update() }
    private val slider = SeekBar(host).apply {
        max = 1000
        contentDescription = host.getString(R.string.brightness)
        progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
        thumbTintList = android.content.res.ColorStateList.valueOf(p.accent)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) { if (user) { tools.brightness = v / 1000f; paint(auto, false) } }
            override fun onStartTrackingTouch(s: SeekBar) { if (!tools.canWrite()) close() }
            override fun onStopTrackingTouch(s: SeekBar) = update()
        })
    }
    private val auto: LinearLayout
    private val rotate: LinearLayout
    private val torch: LinearLayout

    init {
        card.addView(host.row {
            addView(host.glyph(R.drawable.ic_sun, p.textDim), LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(slider, weight(1f, dp(48)))
        })
        val row = host.row()
        fun tile(icon: Int, text: Int, click: () -> Unit) = host.column {
            gravity = Gravity.CENTER
            addView(host.glyph(icon, p.text), LinearLayout.LayoutParams(dp(26), dp(26)))
            addView(host.label(host.getString(text), 12f, p.text).apply { gravity = Gravity.CENTER; maxLines = 2 }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
            setPadding(dp(6), 0, dp(6), 0)
            setOnClickListener { click() }
        }.also { row.addView(it, weight(1f, dp(96)).apply { setMargins(dp(4), dp(12), dp(4), dp(12)) }) }
        auto = tile(R.drawable.ic_sun_auto, R.string.auto_brightness) { if (!tools.toggleAutoBrightness()) close() }
        rotate = tile(R.drawable.ic_rotate, R.string.rotation) { if (!tools.toggleRotation()) close() }
        torch = tile(R.drawable.ic_torch, R.string.torch) { tools.toggleTorch() }
        card.addView(row)
        card.addView(host.row {
            addView(host.pill(host.getString(R.string.launcher_settings), p.raised, p.text) { host.perform(Actions.SETTINGS) }, weight().apply { marginEnd = dp(6) })
            addView(host.pill(host.getString(R.string.system_settings), p.raised, p.text) { host.open(Intent(Settings.ACTION_SETTINGS)) }, weight().apply { marginStart = dp(6) })
        })
        update()
    }

    private fun paint(tile: LinearLayout, on: Boolean) {
        val r = dp(24f).toFloat()
        val ink = if (on) p.onPrimary else p.text
        tile.background = ripple(if (on) p.primary(r) else rounded(p.card, r), ink.alpha(0.2f), r)
        (tile.getChildAt(0) as ImageView).imageTintList = android.content.res.ColorStateList.valueOf(ink)
        (tile.getChildAt(1) as TextView).setTextColor(ink)
        tile.stateDescription = host.getString(if (on) R.string.on else R.string.off)
    }

    private fun update() {
        slider.progress = (tools.brightness * 1000).toInt()
        paint(auto, tools.autoBrightness)
        paint(rotate, tools.rotation)
        paint(torch, tools.torch)
    }

    override fun enter() {
        super.enter()
        tools.start()
    }

    override fun onDetachedFromWindow() {
        tools.stop()
        super.onDetachedFromWindow()
    }
}

/** Kurzes Menü mit den wichtigsten Wegen. */
@SuppressLint("ViewConstructor")
class MenuOverlay(host: Launcher) : Card(host) {
    init {
        val rows = listOf(
            listOf(
                Triple(R.drawable.ic_widgets, R.string.widgets) { host.enterEdit(0) },
                Triple(R.drawable.ic_image, R.string.wallpaper) { host.enterEdit(2) },
                Triple(R.drawable.ic_effect, R.string.effects) { host.enterEdit(3) },
            ),
            listOf(
                Triple(R.drawable.ic_eye_off, R.string.hidden_apps) { host.perform(Actions.HIDDEN) },
                Triple(R.drawable.ic_settings, R.string.settings) { host.perform(Actions.SETTINGS) },
                Triple(R.drawable.ic_sliders, R.string.panel) { host.perform(Actions.PANEL) },
            )
        )
        for (r in rows) card.addView(host.row {
            r.forEach { (icon, text, run) ->
                addView(host.column {
                    gravity = Gravity.CENTER
                    addView(host.glyph(icon, p.accent), LinearLayout.LayoutParams(dp(28), dp(28)))
                    addView(host.label(host.getString(text), 13f, p.text).apply { gravity = Gravity.CENTER; maxLines = 2 }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
                    background = ripple(null, p.text.alpha(0.12f), dp(20f).toFloat())
                    setOnClickListener { close(); run() }
                }, weight(1f, dp(92)))
            }
        })
    }
}

/** Widgets aller Apps mit Vorschau. */
@SuppressLint("ViewConstructor")
class WidgetPicker(host: Launcher) : Sheet(host) {
    private class Group(val label: String, val icon: Drawable?, val widgets: List<AppWidgetProviderInfo>)

    private val list = ListView(host).apply {
        divider = null
        selector = android.graphics.drawable.ColorDrawable(0)
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
    }
    override val scroller: View get() = list
    private val worker = Executors.newSingleThreadExecutor()
    private var groups: List<Group> = emptyList()

    init {
        header(host.getString(R.string.system_widgets), host.iconButton(R.drawable.ic_close, R.string.close, p.text) { close() })
        body.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val pm = host.packageManager
        worker.execute {
            val found = host.widgets.getInstalledProvidersForProfile(Process.myUserHandle())
                .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 && it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }
                .groupBy { it.provider.packageName }
                .map { (pkg, w) ->
                    val info = try {
                        pm.getApplicationInfo(pkg, 0)
                    } catch (_: Exception) {
                        null
                    }
                    Group(info?.loadLabel(pm)?.toString() ?: pkg, info?.loadIcon(pm), w)
                }.sortedBy { it.label.lowercase() }
            host.runOnUiThread {
                groups = found
                list.adapter = Rows()
            }
        }
    }

    override fun onDetachedFromWindow() {
        worker.shutdownNow()
        super.onDetachedFromWindow()
    }

    private inner class Rows : BaseAdapter() {
        override fun getCount() = groups.size
        override fun getItem(i: Int) = groups[i]
        override fun getItemId(i: Int) = i.toLong()

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val g = groups[i]
            val v = host.column { setPadding(0, dp(8), 0, dp(12)) }
            v.addView(host.row {
                setPadding(dp(20), 0, dp(20), dp(8))
                addView(ImageView(host).apply { setImageDrawable(g.icon) }, LinearLayout.LayoutParams(dp(28), dp(28)))
                addView(host.label(g.label, 15f, p.text, true), weight().apply { marginStart = dp(12) })
            })
            val strip = host.row { setPadding(dp(14), 0, dp(14), 0) }
            g.widgets.forEach { w -> strip.addView(tile(w), LinearLayout.LayoutParams(dp(164), WRAP).apply { setMargins(dp(6), 0, dp(6), 0) }) }
            v.addView(HorizontalScrollView(host).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
            return v
        }

        private fun tile(w: AppWidgetProviderInfo): View {
            val image = ImageView(host).apply { scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = false }
            val (sx, sy) = host.home.spanFor(w)
            val name = w.loadLabel(host.packageManager)
            val r = dp(20f).toFloat()
            val t = host.column {
                background = ripple(rounded(p.card, r), p.text.alpha(0.12f), r)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                addView(image, LinearLayout.LayoutParams(MATCH, dp(104)))
                addView(host.label(name, 13f, p.text).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
                addView(host.label("$sx × $sy", 12f, p.textDim))
                setOnClickListener {
                    close()
                    host.addWidget(w)
                }
            }
            if (!worker.isShutdown) worker.execute {
                val d = try {
                    w.loadPreviewImage(host, 0) ?: w.loadIcon(host, 0)
                } catch (_: Exception) {
                    null
                }
                host.runOnUiThread { image.setImageDrawable(d) }
            }
            return t
        }
    }
}

/** Verknüpfungen, die Apps selbst anbieten, zum Beispiel ein direkter Kontakt. */
@SuppressLint("ViewConstructor")
class ShortcutPicker(host: Launcher) : Sheet(host) {
    private val list = ListView(host).apply { divider = null; overScrollMode = OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false }
    override val scroller: View get() = list
    private val entries: List<LauncherActivityInfo> = try {
        host.apps.launcherApps.getShortcutConfigActivityList(null, host.apps.user).sortedBy { it.label.toString().lowercase() }
    } catch (_: RuntimeException) {
        emptyList()
    }

    init {
        header(host.getString(R.string.app_shortcuts), host.iconButton(R.drawable.ic_close, R.string.close, p.text) { close() })
        if (entries.isEmpty()) body.addView(host.label(host.getString(R.string.shortcuts_none), 15f, p.textDim).apply { setPadding(dp(20), dp(20), dp(20), 0) })
        body.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        list.adapter = object : BaseAdapter() {
            override fun getCount() = entries.size
            override fun getItem(i: Int) = entries[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val e = entries[i]
                return host.row {
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                    addView(ImageView(host).apply { setImageDrawable(e.getIcon(0)) }, LinearLayout.LayoutParams(dp(40), dp(40)))
                    addView(host.label(e.label, 16f, p.text), weight().apply { marginStart = dp(16) })
                }
            }
        }
        list.setOnItemClickListener { _, _, i, _ ->
            close()
            host.pickShortcut(entries[i])
        }
    }
}
