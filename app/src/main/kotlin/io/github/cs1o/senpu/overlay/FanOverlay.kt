// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.provider.MediaStore
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import io.github.cs1o.senpu.ActionIcons
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.data.Fan
import io.github.cs1o.senpu.data.Tools
import io.github.cs1o.senpu.screen.FavoritesActivity
import io.github.cs1o.senpu.screen.SettingsActivity.Companion.ownTask
import io.github.cs1o.senpu.ui.EASE_OUT
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.Swirl
import io.github.cs1o.senpu.ui.alpha
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.mix
import io.github.cs1o.senpu.ui.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Das Fächermenü aus der unteren Ecke. Drei Bereiche liegen auf einer Scheibe aus Klingen wie im Logo:
 * Zuletzt, Favoriten und Werkzeuge. Drehen wechselt den Bereich, zur Ecke wischen klappt ihn ein.
 */
@SuppressLint("ViewConstructor")
class FanOverlay(host: Launcher, private val fromLeft: Boolean) : Overlay(host) {
    override val dim = 0.3f
    private val labels = host.prefs.fanLabels
    private class Entry(val label: String, val icon: () -> Bitmap?, val on: () -> Boolean = { false }, val stay: Boolean = false, val run: () -> Unit)

    private val tools = Tools(host) { build(); wheel.invalidate() }
    private val names = listOf(R.string.recent, R.string.favorites, R.string.tools).map { host.getString(it) }
    private var sections: List<List<Entry>> = emptyList()
    private val icons = HashMap<Int, Bitmap>()
    private var turn = host.prefs.fanSection.coerceIn(0, 2).toFloat()
    private var open = 0f
    private var animator: ValueAnimator? = null
    private var opener: ValueAnimator? = null
    private val wheel = Wheel()

    init {
        build()
        addView(wheel, LayoutParams(MATCH, MATCH))
        // Leer nützt „Zuletzt“ niemandem, dann gleich die Werkzeuge zeigen
        if (sections[RECENT].isEmpty() && turn.roundToInt() == RECENT) turn = 2f
    }

    override fun onInsets(i: Rect, keyboard: Int) {}

    private fun build() {
        fun apps(list: List<io.github.cs1o.senpu.data.App>) = list.map { a -> Entry(a.label, { host.apps.icon(a.key) }) { host.launch(a, null) } }
        sections = listOf(apps(host.apps.recent(Fan.MAX)), apps(favorites()), listOf(
            Entry(host.getString(R.string.fan_torch), { glyph(R.drawable.ic_torch, tools.torch) }, { tools.torch }, true) { tools.toggleTorch() },
            Entry(host.getString(R.string.fan_rotation), { glyph(R.drawable.ic_rotate, tools.rotation) }, { tools.rotation }, true) { tools.toggleRotation() },
            Entry(host.getString(R.string.fan_brightness), { glyph(R.drawable.ic_sun, tools.autoBrightness) }, { tools.autoBrightness }, true) { tools.toggleAutoBrightness() },
            Entry(host.getString(R.string.panel), { glyph(R.drawable.ic_sliders, false) }) { host.perform(Actions.PANEL) },
            Entry(host.getString(R.string.camera), { glyph(R.drawable.ic_camera, false) }) { host.open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) },
            Entry(host.getString(R.string.alarm), { glyph(R.drawable.ic_clock, false) }) { host.openClock() },
            if (host.prefs.t9) Entry(host.getString(R.string.t9), { glyph(R.drawable.ic_dialpad, false) }) { host.perform(Actions.T9) }
            else Entry(host.getString(R.string.search), { glyph(R.drawable.ic_search, false) }) { host.perform(Actions.SEARCH) },
            Entry(host.getString(R.string.fan_lock), { glyph(R.drawable.ic_lock, false) }) { host.perform(Actions.LOCK) },
            Entry(host.getString(R.string.settings), { glyph(R.drawable.ic_settings, false) }) { host.perform(Actions.SETTINGS) },
        ))
    }

    private fun favorites() = host.prefs.hidden.let { h -> host.prefs.favorites(fromLeft).filter { it !in h }.mapNotNull { host.apps.find(it) } }.take(Fan.MAX)

    private fun pickFavorites() {
        close()
        host.open(FavoritesActivity.intent(host, fromLeft).ownTask())
    }

    private fun glyph(res: Int, on: Boolean) = icons.getOrPut(if (on) -res else res) { ActionIcons.bitmap(host, p, res, on, host.core.icons.size) }

    override fun enter() {
        tools.start()
        animateOpen(1f)
    }

    override fun exit(end: () -> Unit) {
        host.prefs.fanSection = Math.floorMod(turn.roundToInt(), 3)
        animateOpen(0f, end)
    }

    override fun onDetachedFromWindow() {
        tools.stop()
        super.onDetachedFromWindow()
    }

    private fun animateOpen(to: Float, end: (() -> Unit)? = null) {
        opener?.cancel()
        opener = ValueAnimator.ofFloat(open, to).apply {
            duration = if (to == 0f) 200 else if (open < 0.3f) 460 else 220
            interpolator = EASE_OUT
            addUpdateListener { open = it.animatedValue as Float; wheel.invalidate() }
            if (end != null) addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = end()
            })
            start()
        }
    }

    override fun refresh() {
        build()
        wheel.invalidate()
    }

    private inner class Wheel : View(host) {
        private val unit = resources.displayMetrics.density * minOf(1f, resources.configuration.screenWidthDp / 340f)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val slop = ViewConfiguration.get(host).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startAngle = 0f
        private var startTurn = 0f
        private var mode = Move.NONE
        private var tracker: VelocityTracker? = null
        private var pressed: Entry? = null
        private val box = RectF()

        private val cx get() = if (fromLeft) 0f else width.toFloat()
        /** Über den drei Knöpfen oder dem Streifen für die Home-Geste, damit die untersten Icons frei liegen. */
        private val lift get() = host.fanBase + 6 * unit
        private val cy get() = height - lift
        private fun sx(x: Float) = if (fromLeft) x * unit else width - x * unit
        private fun sy(y: Float) = cy - y * unit
        private fun fx(x: Float) = (if (fromLeft) x else width - x) / unit
        private fun fy(y: Float) = (cy - y) / unit

        private val blade = Path()
        private val back by lazy {
            // Zur Ecke hin heller, wie von innen beleuchtet
            RadialGradient(cx, cy, Fan.EDGE * unit, intArrayOf(if (p.own && p.dark && !p.oled) Palette.NIGHT_GLOW else p.card, p.surface), floatArrayOf(0.2f, 1f), Shader.TileMode.CLAMP)
        }
        private val ring by lazy {
            val r = (Fan.LABELS + 22) * unit
            LinearGradient(cx, cy - r, sx(r / unit), cy, p.primary, null, Shader.TileMode.CLAMP)
        }

        /** Öffnen in Wellen: Was weiter vorn steht, ist früher da. */
        private fun wave(at: Float) = (open * 1.5f - at * 0.5f).coerceIn(0f, 1f)

        override fun onDraw(c: Canvas) {
            val size = 0.25f + 0.75f * open
            fill.shader = back
            fill.alpha = (225 * open).toInt()
            c.drawCircle(cx, cy, Fan.EDGE * unit * size, fill)
            fill.shader = null
            drawBlades(c)
            fill.color = p.surface.alpha(0.82f * open)
            c.drawCircle(cx, cy, (Fan.LABELS + 24) * unit * size, fill)
            // Der aktive Bereich steht immer in der Mitte des Rings
            stroke.shader = ring
            stroke.alpha = (255 * open).toInt()
            stroke.strokeWidth = 32 * unit
            val rr = Fan.LABELS * unit * size
            box.set(cx - rr, cy - rr, cx + rr, cy + rr)
            c.drawArc(box, (if (fromLeft) -45f else -135f) - 21f, 42f, false, stroke)
            sections.forEachIndexed { s2, list ->
                val away = Fan.away(s2, turn, sections.size)
                if (abs(away) < 1.15f) drawIcons(c, s2, list, away)
                drawName(c, names[s2], away)
            }
            shadeButtons(c)
            fill.color = p.surface.alpha(open)
            c.drawCircle(cx, cy, Fan.HUB * unit * size, fill)
            val g = host.getDrawable(R.drawable.ic_close)!!
            g.setTint(p.textDim)
            g.alpha = (255 * open).toInt()
            val r = (11 * unit).toInt()
            val gx = sx(25f).toInt()
            val gy = sy(20f).toInt()
            g.setBounds(gx - r, gy - r, gx + r, gy + r)
            g.draw(c)
        }

        /** Die drei Knöpfe von Android sind hier weiß und brauchen einen ruhigen, dunklen Grund. */
        private fun shadeButtons(c: Canvas) {
            if (host.buttonBar == 0) return
            val top = height - host.buttonBar * 1.5f
            fill.alpha = 255
            fill.shader = LinearGradient(0f, top, 0f, height - host.buttonBar * 0.6f, Palette.NIGHT.alpha(0f), Palette.NIGHT.alpha(0.75f * open), Shader.TileMode.CLAMP)
            c.drawRect(0f, top, width.toFloat(), height.toFloat(), fill)
            fill.shader = null
        }

        /** Zwölf Klingen um die Ecke. Eine Vierteldrehung sind genau drei, so passt es nach jedem Wechsel wieder. */
        private fun drawBlades(c: Canvas) {
            c.save()
            if (!fromLeft) c.scale(-1f, 1f, cx, cy)
            for (i in 0 until 12) {
                val a = i * 30f + turn * 90f
                val tip = Math.floorMod((a - 32f).roundToInt(), 360)
                if (tip in 125..315) continue
                val t = 1f - (if (tip > 180) tip - 360 else tip) / 90f
                val o = wave(t.coerceIn(0f, 1f))
                if (o <= 0f) continue
                Swirl.fanBlade(blade, cx, cy, (Fan.HUB - 6) * unit * o, (Fan.EDGE - 5) * unit * (0.35f + 0.65f * o), a + (1 - o) * 75f)
                fill.color = Swirl.shade(p.ramp, t).alpha((if (p.dark) 0.30f else 0.26f) * o)
                c.drawPath(blade, fill)
            }
            c.restore()
        }

        private fun drawName(c: Canvas, name: String, away: Float) {
            val a = Fan.labelAngle(away)
            if (a < -12 || a > 102) return
            val (x, y) = Fan.polar(a, Fan.LABELS * (0.25f + 0.75f * open))
            val on = (1f - abs(away) * 1.4f).coerceIn(0f, 1f)
            text.textSize = 13f * unit
            text.isFakeBoldText = on > 0.5f
            text.color = mix(p.textDim, p.onPrimary, on).alpha(open)
            c.save()
            c.rotate(if (fromLeft) 90f - a else a - 90f, sx(x), sy(y))
            c.drawText(name, sx(x), sy(y) + 4.5f * unit, text)
            c.restore()
        }

        private fun drawIcons(c: Canvas, section: Int, list: List<Entry>, away: Float) {
            text.isFakeBoldText = false
            text.textSize = 11f * unit
            if (list.isEmpty()) {
                if (abs(away) > 0.3f) return
                val (x, y) = Fan.polar(45f, 205f)
                text.textSize = 14f * unit
                text.color = p.text.alpha(open)
                val hint = host.getString(if (section == FAVORITES) R.string.fan_favorites_tap else R.string.fan_empty)
                val t = StaticLayout.Builder.obtain(hint, 0, hint.length, text, (150 * unit).toInt()).build()
                c.save()
                c.translate(sx(x), sy(y) - t.height / 2f)
                t.draw(c)
                c.restore()
                return
            }
            list.forEachIndexed { i, e ->
                // Jedes Icon kommt mit seiner Klinge aus der Ecke
                val o = wave(i / (Fan.MAX - 1f))
                // Der Nachbarbereich taucht erst auf, wenn er über die Navigationsleiste gedreht ist
                val seen = Fan.seen(i, away)
                if (seen <= 0f) return@forEachIndexed
                val (x, y) = Fan.spot(i, away + (1 - o) * 0.7f, 0.3f + 0.7f * o)
                val px = sx(x)
                val py = sy(y) - 4 * unit
                val r = (if (e === pressed) 21f else 24f) * unit * (0.4f + 0.6f * o)
                e.icon()?.let {
                    box.set(px - r, py - r, px + r, py + r)
                    image.alpha = (255 * o * seen).toInt()
                    c.drawBitmap(it, null, box, image)
                }
                if (labels) {
                    text.color = p.text.alpha(o * o * seen)
                    val t = TextUtils.ellipsize(e.label, text, 66 * unit, TextUtils.TruncateAt.END)
                    c.drawText(t, 0, t.length, px, py + 38 * unit, text)
                }
            }
        }

        private fun entryAt(px: Float, py: Float): Entry? {
            val s = Math.floorMod(turn.roundToInt(), sections.size)
            val list = sections[s]
            val away = Fan.away(s, turn, sections.size)
            return list.withIndex().map { (i, e) ->
                val (x, y) = Fan.spot(i, away)
                e to Fan.radiusOf(px - sx(x), py - (sy(y) + 4 * unit)) / unit
            }.filter { it.second < 36 }.minByOrNull { it.second }?.first
        }

        /** Lange auf die Favoriten drücken öffnet die Auswahl dafür. */
        private val hold = Runnable {
            if (mode == Move.NONE && Math.floorMod(turn.roundToInt(), sections.size) == FAVORITES) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                mode = Move.DONE
                pressed = null
                pickFavorites()
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val angle = Fan.angleOf(fx(ev.x), fy(ev.y))
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    animator?.cancel()
                    downX = ev.x
                    downY = ev.y
                    startAngle = angle
                    startTurn = turn
                    mode = Move.NONE
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                    pressed = entryAt(ev.x, ev.y)
                    val r = Fan.radiusOf(fx(ev.x), fy(ev.y))
                    if (r > Fan.LABELS + 24 && r < Fan.EDGE) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(ev)
                    if (mode == Move.NONE) decide(ev, angle)
                    if (mode == Move.TURN) {
                        val before = turn.roundToInt()
                        turn = startTurn + (angle - startAngle) / 90f
                        if (turn.roundToInt() != before) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        invalidate()
                    } else if (mode == Move.FOLD) {
                        open = 1f - (inward(ev) / FOLD_WAY).coerceIn(0f, 0.9f)
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(hold)
                    when (mode) {
                        Move.TURN -> {
                            val moved = turn - startTurn
                            spin(if (abs(moved) > 0.18f && moved.roundToInt() == 0) startTurn.roundToInt() + (if (moved > 0) 1 else -1) else turn.roundToInt())
                        }
                        Move.FOLD -> {
                            tracker?.computeCurrentVelocity(1000)
                            val speed = toCorner(tracker?.xVelocity ?: 0f, tracker?.yVelocity ?: 0f) / resources.displayMetrics.density
                            // Schnell genug oder weit genug, sonst springt er wieder auf
                            if (speed > 350 || speed > -200 && open < 0.65f) close() else animateOpen(1f)
                        }
                        Move.NONE -> tap(ev.x, ev.y)
                        Move.DONE -> {}
                    }
                    release()
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(hold)
                    if (mode == Move.FOLD) animateOpen(1f)
                    spin(turn.roundToInt())
                    release()
                }
            }
            return true
        }

        private fun release() {
            tracker?.recycle()
            tracker = null
            pressed = null
            invalidate()
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(hold)
            super.onDetachedFromWindow()
        }

        /** Anteil einer Bewegung, der vom Aufsetzpunkt zur Ecke zeigt. */
        private fun toCorner(dx: Float, dy: Float): Float {
            val x = cx - downX
            val y = cy - downY
            return (dx * x + dy * y) / Fan.radiusOf(x, y).coerceAtLeast(1f)
        }

        private fun inward(ev: MotionEvent) = toCorner(ev.x - downX, ev.y - downY) / unit

        /** Zur Ecke hin wird eingeklappt, quer dazu gedreht. */
        private fun decide(ev: MotionEvent, angle: Float) {
            val dx = ev.x - downX
            val dy = ev.y - downY
            val way = Fan.radiusOf(dx, dy)
            if (way <= slop) return
            removeCallbacks(hold)
            pressed = null
            val inward = toCorner(dx, dy)
            val across = sqrt((way * way - inward * inward).coerceAtLeast(0f))
            if (inward > across) {
                mode = Move.FOLD
                opener?.cancel()
            } else if (across > slop && across > -inward && Fan.radiusOf(fx(downX), fy(downY)) < Fan.EDGE) {
                mode = Move.TURN
                startAngle = angle
            } else if (way > slop * 4) mode = Move.DONE
        }

        private fun tap(x: Float, y: Float) {
            val e = pressed
            if (e != null) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (!e.stay) close()
                e.run()
                return
            }
            val r = Fan.radiusOf(fx(x), fy(y))
            if (r > Fan.EDGE || r < Fan.HUB) {
                close()
                return
            }
            if (r > Fan.LABELS + 24 && Math.floorMod(turn.roundToInt(), sections.size) == FAVORITES && sections[FAVORITES].isEmpty()) {
                pickFavorites()
                return
            }
            if (r < Fan.LABELS + 24) {
                val a = Fan.angleOf(fx(x), fy(y))
                val s = sections.indices.minByOrNull { abs(Fan.labelAngle(Fan.away(it, turn, sections.size)) - a) } ?: return
                spin((turn + Fan.away(s, turn, sections.size)).roundToInt())
            }
        }

        private fun spin(target: Int) {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(turn, target.toFloat()).apply {
                duration = 300
                interpolator = EASE_OUT
                addUpdateListener { turn = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    private enum class Move { NONE, TURN, FOLD, DONE }

    private companion object {
        const val RECENT = 0
        const val FAVORITES = 1
        /** Wischweg in dp, nach dem der Fächer ganz eingeklappt wäre. */
        const val FOLD_WAY = 210f
    }
}
