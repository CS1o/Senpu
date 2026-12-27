// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

/** Reine Rasterlogik ohne Android-Bezug, damit sie sich einfach testen lässt. */
class Grid(val cols: Int, val rows: Int, items: Collection<Item> = emptyList()) {
    private val cells = arrayOfNulls<Item>(cols * rows)

    init {
        items.forEach { put(it) }
    }

    fun inside(x: Int, y: Int, w: Int, h: Int) = x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= cols && y + h <= rows

    fun at(x: Int, y: Int): Item? = if (inside(x, y, 1, 1)) cells[y * cols + x] else null

    fun put(item: Item) {
        for (cy in item.y until item.y + item.h) for (cx in item.x until item.x + item.w) {
            if (inside(cx, cy, 1, 1)) cells[cy * cols + cx] = item
        }
    }

    fun remove(item: Item) {
        for (i in cells.indices) if (cells[i] === item) cells[i] = null
    }

    fun isFree(x: Int, y: Int, w: Int, h: Int): Boolean {
        if (!inside(x, y, w, h)) return false
        for (cy in y until y + h) for (cx in x until x + w) if (cells[cy * cols + cx] != null) return false
        return true
    }

    /** Erste freie Stelle in Leserichtung. */
    fun firstFree(w: Int = 1, h: Int = 1): Pair<Int, Int>? {
        for (y in 0..rows - h) for (x in 0..cols - w) if (isFree(x, y, w, h)) return x to y
        return null
    }

    /** Freie Stelle, die (x, y) am nächsten liegt. */
    fun nearestFree(x: Int, y: Int, w: Int = 1, h: Int = 1): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestDistance = Int.MAX_VALUE
        for (cy in 0..rows - h) for (cx in 0..cols - w) {
            val d = (cx - x) * (cx - x) + (cy - y) * (cy - y)
            if (d < bestDistance && isFree(cx, cy, w, h)) {
                bestDistance = d
                best = cx to cy
            }
        }
        return best
    }

    /**
     * Macht an (x, y) Platz, indem die Einträge dort auf die nächste freie Stelle rücken.
     * Liefert die Verschiebungen oder null, wenn es nicht passt. Verändert die Einträge selbst nicht.
     */
    fun makeRoom(x: Int, y: Int, w: Int, h: Int): Map<Item, Pair<Int, Int>>? {
        if (!inside(x, y, w, h)) return null
        val movers = LinkedHashSet<Item>()
        for (cy in y until y + h) for (cx in x until x + w) at(cx, cy)?.let { movers += it }
        if (movers.isEmpty()) return emptyMap()
        val rest = cells.filterNotNull().distinct().filter { it !in movers }
        val trial = Grid(cols, rows, rest)
        val blocker = Item(-1, Kind.APP).also { it.x = x; it.y = y; it.w = w; it.h = h }
        trial.put(blocker)
        val result = LinkedHashMap<Item, Pair<Int, Int>>()
        for (m in movers.sortedByDescending { it.w * it.h }) {
            val spot = trial.nearestFree(m.x, m.y, m.w, m.h) ?: return null
            result[m] = spot
            trial.put(Item(-1, Kind.APP).also { it.x = spot.first; it.y = spot.second; it.w = m.w; it.h = m.h })
        }
        return result
    }

    companion object {
        /**
         * Passt ein Layout an eine neue Rastergröße an. Was nicht mehr passt, rückt auf
         * die nächste freie Stelle oder auf eine neue Seite. Nichts geht verloren.
         */
        fun refit(layout: Layout, cols: Int, rows: Int) {
            val homeless = ArrayList<Item>()
            for (page in 0 until layout.pageCount) {
                val grid = Grid(cols, rows)
                for (i in layout.on(page).sortedWith(compareBy({ it.y }, { it.x }))) {
                    i.w = i.w.coerceAtMost(cols)
                    i.h = i.h.coerceAtMost(rows)
                    if (grid.isFree(i.x, i.y, i.w, i.h)) {
                        grid.put(i)
                    } else {
                        val spot = grid.nearestFree(i.x, i.y, i.w, i.h)
                        if (spot == null) homeless += i else {
                            i.place(page, spot.first, spot.second)
                            grid.put(i)
                        }
                    }
                }
            }
            homeless.forEach { layout.items.remove(it) }
            homeless.forEach { addAnywhere(layout, it, cols, rows, 0) }
        }

        /** Legt [item] auf die erste freie Stelle ab Seite [fromPage], notfalls auf eine neue Seite. */
        fun addAnywhere(layout: Layout, item: Item, cols: Int, rows: Int, fromPage: Int) {
            for (page in fromPage until layout.pageCount) {
                val spot = Grid(cols, rows, layout.on(page)).firstFree(item.w, item.h) ?: continue
                item.place(page, spot.first, spot.second)
                layout.items += item
                return
            }
            item.place(layout.pageCount, 0, 0)
            layout.pageCount++
            layout.items += item
        }
    }
}
