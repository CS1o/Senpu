// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.Palette
import io.github.cs1o.senpu.ui.column
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.iconButton
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.weight

/** Gemeinsamer Rahmen der eigenständigen Bildschirme: Farben, Ränder, Titelzeile. */
@SuppressLint("Registered")
abstract class Screen : Activity() {
    protected lateinit var p: Palette
    protected lateinit var body: LinearLayout

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(io.github.cs1o.senpu.Languages.wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        p = Palette(this)
        body = column { setBackgroundColor(p.surface) }
        window.setDecorFitsSystemWindows(false)
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        setContentView(body)
        window.insetsController?.setSystemBarsAppearance(if (p.dark) 0 else bars, bars)
        body.setOnApplyWindowInsetsListener { v, wi ->
            val i = wi.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsets.CONSUMED
        }
    }

    protected fun header(title: String, vararg end: View) = body.addView(row {
        setPadding(dp(8), dp(8), dp(12), dp(8))
        addView(iconButton(R.drawable.ic_back, R.string.back, p.text) { finish() })
        addView(label(title, 26f, p.text, true).apply {
            // Lange Titel werden kleiner statt unter den Knopf zu laufen
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(15, 26, 1, TypedValue.COMPLEX_UNIT_SP)
        }, weight().apply { marginStart = dp(8) })
        end.forEach { addView(it) }
    }, LinearLayout.LayoutParams(MATCH, -2))
}
