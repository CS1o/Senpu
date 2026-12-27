// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.screen

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.core
import io.github.cs1o.senpu.data.IconPack
import io.github.cs1o.senpu.data.Icons
import io.github.cs1o.senpu.ui.MATCH
import io.github.cs1o.senpu.ui.dp
import io.github.cs1o.senpu.ui.label
import io.github.cs1o.senpu.ui.mainPill
import io.github.cs1o.senpu.ui.pill
import io.github.cs1o.senpu.ui.row
import io.github.cs1o.senpu.ui.toast
import java.util.concurrent.Executors

/** Einzelnes Icon austauschen: aus einem Icon-Pack oder aus einem eigenen Bild. */
class IconActivity : Screen() {
    private lateinit var key: String
    private var pack: IconPack? = null
    private var names: List<String> = emptyList()
    private lateinit var grid: GridView
    private val worker = Executors.newFixedThreadPool(2)
    private val cache = android.util.LruCache<String, Bitmap>(200)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        key = intent.getStringExtra("key").orEmpty()
        val app = core.apps.find(key) ?: return finish()
        header(app.label)
        body.addView(row {
            setPadding(dp(16), dp(4), dp(16), dp(8))
            addView(mainPill(getString(R.string.own_picture), p) { pickImage() })
            addView(pill(getString(R.string.original), p.raised, p.text) { save(null) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        })
        val packs = IconPack.installed(this)
        if (packs.isEmpty()) {
            body.addView(label(getString(R.string.packs_missing), 15f, p.textDim).apply { setPadding(dp(24), dp(16), dp(24), 0) })
            return
        }
        body.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row {
                setPadding(dp(16), 0, dp(16), dp(8))
                packs.forEach { (pkg, name) -> addView(pill(name, p.card, p.text) { show(pkg) }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) }) }
            })
        })
        body.addView(EditText(this).apply {
            hint = getString(R.string.search)
            setSingleLine()
            setTextColor(p.text)
            setHintTextColor(p.textDim)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = filter(s.toString())
            })
        }, LinearLayout.LayoutParams(MATCH, -2).apply { setMargins(dp(20), 0, dp(20), dp(8)) })
        grid = GridView(this).apply {
            numColumns = 5
            verticalSpacing = dp(12)
            setPadding(dp(12), dp(4), dp(12), dp(24))
            clipToPadding = false
            adapter = Cells()
            setOnItemClickListener { _, _, i, _ -> save("pack:${pack!!.pkg}/${names[i]}") }
        }
        body.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        show(packs.firstOrNull { it.first == core.prefs.iconPack }?.first ?: packs[0].first)
    }

    private fun show(pkg: String) {
        pack = core.icons.pack(pkg)
        cache.evictAll()
        filter("")
        if (pack == null) toast(R.string.pack_broken)
    }

    private fun filter(text: String) {
        val q = text.trim().lowercase().replace(' ', '_')
        names = pack?.names.orEmpty().filter { q.isEmpty() || it.contains(q) }
        (grid.adapter as BaseAdapter).notifyDataSetChanged()
    }

    private inner class Cells : BaseAdapter() {
        override fun getCount() = names.size
        override fun getItem(i: Int) = names[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val v = old as? ImageView ?: ImageView(this@IconActivity).apply { layoutParams = android.widget.AbsListView.LayoutParams(MATCH, dp(56)) }
            val name = names[i]
            v.tag = name
            v.contentDescription = name.replace('_', ' ')
            val ready = cache.get(name)
            v.setImageBitmap(ready)
            val from = pack
            if (ready == null && from != null) worker.execute {
                val b = try {
                    from.drawable(name)?.let { core.icons.plain(it) }
                } catch (_: Exception) {
                    null
                } ?: return@execute
                runOnUiThread {
                    if (from === pack) cache.put(name, b)
                    if (v.tag == name) v.setImageBitmap(b)
                }
            }
            return v
        }
    }

    @Suppress("DEPRECATION")
    private fun pickImage() = try {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 1)
    } catch (_: ActivityNotFoundException) {
        toast(R.string.app_missing)
    }

    @Deprecated("Ohne Zusatzbibliothek gibt es dafür keinen Ersatz")
    override fun onActivityResult(request: Int, code: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (code != RESULT_OK) return
        try {
            val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val small = minOf(info.size.width, info.size.height)
                val s = maxOf(1, small / 512)
                d.setTargetSampleSize(s)
            }
            val name = "i_" + Integer.toHexString(key.hashCode()) + "_" + System.currentTimeMillis().toString(36) + ".png"
            core.icons.saveImage(name, Icons.scaled(b, core.icons.size))
            save("file:$name")
        } catch (_: Exception) {
            toast(R.string.picture_failed)
        }
    }

    private fun save(value: String?) {
        core.prefs.iconOverride(key)?.takeIf { it.startsWith("file:") }?.let { java.io.File(core.store.images, java.io.File(it.substring(5)).name).delete() }
        core.prefs.setIconOverride(key, value)
        core.iconsChanged = true
        finish()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        fun intent(c: Context, key: String): Intent = Intent(c, IconActivity::class.java).putExtra("key", key)
    }
}
