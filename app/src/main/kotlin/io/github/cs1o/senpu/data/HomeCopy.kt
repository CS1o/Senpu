// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Baut aus dem, was auf einem fremden Startbildschirm zu sehen war, ein eigenes Layout.
 * Reine Rechenlogik ohne Android, damit sie sich einfach testen lässt.
 */
object HomeCopy {
    /**
     * Ein gesehenes Icon oder ein Ordner. [x] und [y] sind die Mitte in Pixeln. Ohne [apps] stand dort etwas
     * Unbekanntes, oder bei [drawer] der alte Knopf für alle Apps.
     */
    class Seen(val x: Int, val y: Int, val w: Int, val h: Int, val apps: List<String>, val title: String? = null, val drawer: Boolean = false) {
        val folder get() = title != null
    }

    class Result(val layout: Layout, val cols: Int, val rows: Int, val dock: Int, val apps: Int, val folders: Int)

    /** [pages]: alles je Seite, auch das Dock, das auf jeder Seite gleich aussieht. */
    fun build(pages: List<List<Seen>>, main: Int, width: Int, height: Int): Result {
        val dock = dockOf(pages, height)
        val dockTop = dock.minOfOrNull { it.y - it.h / 2 } ?: height
        val free = pages.map { p -> p.filter { s -> dock.none { same(it, s) } && s.y < dockTop } }
        val all = free.flatten()

        // Spaltenbreite: kleinster Abstand zwischen zwei Icon-Mitten, sonst die Breite des Icons selbst
        val iconW = median(all.map { it.w }) ?: (width / 5)
        val iconH = median(all.map { it.h }) ?: (height / 8)
        val dockGap = smallestGap(dock.map { it.x }, iconW / 3)
        val seenX = free.mapNotNull { p -> smallestGap(p.map { it.x }, iconW / 3) }.minOrNull()
        val gapX = when {
            seenX == null -> dockGap ?: iconW
            // Bei wenigen Icons kann eine Spalte dazwischen leer sein. Das Dock verrät dann die wahre Breite
            seenX > iconW * 1.7f -> {
                val fromDock = dockGap?.let { d -> (seenX.toFloat() / d).roundToInt().takeIf { it >= 1 && abs(seenX / it - d) < d * 0.12f } }
                seenX / (fromDock ?: if (iconW > width / 6.5f) (seenX.toFloat() / (iconW * 1.1f)).roundToInt().coerceAtLeast(1) else 1)
            }
            else -> seenX
        }
        val cols = (width * 0.97f / maxOf(gapX, width / 9)).roundToInt().coerceIn(3, 8)
        val seenY = free.mapNotNull { p -> smallestGap(p.map { it.y }, iconH / 3) }.minOrNull()
        val gapY = seenY?.let { it / (it / (iconH * 1.1f)).roundToInt().coerceAtLeast(1) } ?: (iconH * 1.05f).toInt().coerceAtLeast(1)
        val top = height * 0.04f
        val rows = ((dockTop - top) / gapY).toInt().coerceIn(3, 10)
        val bottomRow = all.maxOfOrNull { it.y } ?: 0

        val l = Layout()
        l.pageCount = maxOf(1, free.size)
        l.mainPage = main.coerceIn(0, l.pageCount - 1)
        fun put(s: Seen): Item? {
            val kids = s.apps.map { k -> l.newItem(Kind.APP).also { it.target = k } }
            if (kids.isEmpty()) return null
            // Ein Ordner mit nur einer bekannten App wird zur App
            if (!s.folder || kids.size == 1) return kids[0]
            return l.newItem(Kind.FOLDER).also { f ->
                f.title = s.title.orEmpty()
                kids.forEach { it.page = Item.IN_FOLDER }
                f.children += kids
            }
        }
        fun drawer() = l.newItem(Kind.ACTION).also { it.extra = Actions.DRAWER }
        // Von der untersten Reihe aus gezählt, denn oben sitzen oft Widgets und Suchleisten
        val lastRow = minOf(rows - 1, ((bottomRow - top) / gapY).toInt())
        free.forEachIndexed { page, list ->
            for (s in list) {
                val i = put(s) ?: continue
                val x = (s.x.toFloat() / width * cols).toInt().coerceIn(0, cols - 1)
                val y = (lastRow - ((bottomRow - s.y).toFloat() / gapY).roundToInt()).coerceIn(0, rows - 1)
                i.place(page, x, y)
                l.items += i
            }
        }
        // So viele Plätze wie bisher, damit im Dock keine Lücke entsteht, wo vorher keine war
        val slots = maxOf(dock.size, if (dock.size < 3) cols else 3, dockGap?.let { (width * 0.95f / it).roundToInt() } ?: 0).coerceAtMost(7)
        val used = HashSet<Int>()
        for (s in dock.sortedBy { it.x }) {
            var x = (s.x.toFloat() / width * slots).toInt().coerceIn(0, slots - 1)
            while (x in used && x < slots - 1) x++
            if (!used.add(x)) x = (0 until slots).firstOrNull { it !in used } ?: continue
            used += x
            val i = if (s.drawer) drawer() else put(s) ?: continue
            i.place(Item.DOCK, x, 0)
            l.items += i
        }
        // Nur ein Platz, der schon vorher leer war, bekommt den Knopf für alle Apps. Ersetzt wird nie etwas
        if (dock.none { it.drawer }) (0 until slots).sortedBy { abs(it - slots / 2) }.firstOrNull { it !in used }?.let { x ->
            l.items += drawer().also { it.place(Item.DOCK, x, 0) }
        }
        Grid.refit(l, cols, rows)
        val g = Grid(cols, rows, l.on(l.mainPage))
        if (g.isFree(0, 0, cols, 2)) l.items += l.newItem(Kind.CLOCK).also { it.w = cols; it.h = 2; it.place(l.mainPage, 0, 0) }
        val apps = l.items.count { it.kind == Kind.APP } + l.items.sumOf { it.children.size }
        return Result(l, cols, rows, slots, apps, l.items.count { it.kind == Kind.FOLDER })
    }

    /** Dock ist, was auf allen Seiten an derselben Stelle liegt. Bei nur einer Seite die unterste Reihe. */
    private fun dockOf(pages: List<List<Seen>>, height: Int): List<Seen> {
        val low = pages.map { p -> p.filter { it.y > height * 0.72f } }
        val first = low.firstOrNull().orEmpty()
        if (first.isEmpty()) return emptyList()
        val fixed = first.filter { s -> low.drop(1).all { p -> p.any { same(it, s) } } }
        if (pages.size > 1) return fixed
        val y = first.maxOf { it.y }
        val row = first.filter { abs(it.y - y) < it.h / 3 }
        // Ist der Abstand zur Reihe darüber nicht größer als sonst, gehört sie wohl zur Seite
        return if (y > height * 0.80f) row else emptyList()
    }

    private fun same(a: Seen, b: Seen) = abs(a.x - b.x) < a.w / 4 && abs(a.y - b.y) < a.h / 4 && a.apps == b.apps && a.drawer == b.drawer

    private fun median(v: List<Int>) = v.sorted().getOrNull(v.size / 2)

    /** Kleinster Abstand zwischen verschiedenen Werten. Fast gleiche gelten als einer. */
    private fun smallestGap(v: List<Int>, tolerance: Int): Int? {
        val s = v.sorted()
        var last: Int? = null
        var best: Int? = null
        for (n in s) {
            val l = last
            if (l == null) last = n
            else if (n - l > maxOf(tolerance, 1)) {
                best = minOf(best ?: Int.MAX_VALUE, n - l)
                last = n
            }
        }
        return best
    }
}
