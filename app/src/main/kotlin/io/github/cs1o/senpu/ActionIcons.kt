// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import io.github.cs1o.senpu.data.Actions
import io.github.cs1o.senpu.ui.IconShape
import io.github.cs1o.senpu.ui.Palette

/** Icons für die eingebauten Funktionen. */
object ActionIcons {
    private val GLOW = intArrayOf(0xFF9C88FF.toInt(), 0xFF5FBBFF.toInt(), 0xFFE9FBFF.toInt())

    fun glyph(action: String): Int = when (action) {
        Actions.DRAWER -> R.drawable.ic_apps
        Actions.T9 -> R.drawable.ic_dialpad
        Actions.SEARCH -> R.drawable.ic_search
        Actions.EDIT -> R.drawable.ic_edit
        Actions.MENU -> R.drawable.ic_menu
        Actions.LOCK -> R.drawable.ic_lock
        Actions.NOTIFICATIONS -> R.drawable.ic_bell
        Actions.PANEL -> R.drawable.ic_sliders
        Actions.FAN -> R.drawable.ic_fan
        Actions.HIDDEN -> R.drawable.ic_eye_off
        Actions.SETTINGS -> R.drawable.ic_settings
        else -> R.drawable.ic_link
    }

    fun bitmap(c: Context, p: Palette, action: String, size: Int) = bitmap(c, p, glyph(action), false, size)

    /** Mit eigenen Farben wie das Logo: Nacht mit leuchtendem Zeichen, eingeschaltet umgekehrt. */
    fun bitmap(c: Context, p: Palette, glyph: Int, on: Boolean, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        val inset = size / 24f
        val r = size * 0.28f
        val box = RectF(inset, inset, size - inset, size - inset)
        val path = IconShape.path(c.core.prefs.iconShape, box) ?: Path().apply { addRoundRect(box, r, r, Path.Direction.CW) }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            when {
                !p.own -> color = if (on) p.accent else p.accentSoft
                on -> shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), p.primary, null, Shader.TileMode.CLAMP)
                else -> shader = RadialGradient(size / 2f, size * 0.42f, size * 0.75f, Palette.NIGHT_GLOW, Palette.NIGHT, Shader.TileMode.CLAMP)
            }
        })
        val m = (size * 0.27f).toInt()
        val glow = p.own && !on
        val layer = if (glow) canvas.saveLayer(null, null) else 0
        c.getDrawable(glyph)!!.mutate().apply {
            setTint(if (p.own) Color.WHITE else if (on) p.onAccent else p.onAccentSoft)
            setBounds(m, m, size - m, size - m)
            draw(canvas)
        }
        if (glow) {
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint().apply {
                shader = LinearGradient(m.toFloat(), m.toFloat(), (size - m).toFloat(), (size - m).toFloat(), GLOW, null, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            })
            canvas.restoreToCount(layer)
        }
        return b
    }
}
