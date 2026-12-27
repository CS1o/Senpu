// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

/** Was auf dem Startbildschirm oder im Dock liegen kann. */
enum class Kind { APP, SHORTCUT, LEGACY_SHORTCUT, FOLDER, WIDGET, CLOCK, ACTION }

/** Ein Eintrag im Layout. [page] ist [DOCK] für das Dock und [IN_FOLDER] für Ordnerinhalte. */
class Item(val id: Long, val kind: Kind) {
    var page = 0
    var x = 0
    var y = 0
    var w = 1
    var h = 1

    /** App: flacher Komponentenname. Shortcut: Paketname. Widget: Anbieter. */
    var target: String = ""

    /** Shortcut-ID, Aktionsname oder Intent-URI, je nach Art. */
    var extra: String = ""
    var title: String = ""
    var widgetId = -1
    val children = ArrayList<Item>()

    val inDock get() = page == DOCK

    fun place(page: Int, x: Int, y: Int) {
        this.page = page
        this.x = x
        this.y = y
    }

    companion object {
        const val DOCK = -1
        const val IN_FOLDER = -2
    }
}

/** Seiten, Einträge und Hauptseite. */
class Layout {
    val items = ArrayList<Item>()
    var pageCount = 1
    var mainPage = 0
    private var lastId = 0L

    fun newItem(kind: Kind): Item {
        lastId = maxOf(lastId, items.maxOfOrNull { i -> maxOf(i.id, i.children.maxOfOrNull { it.id } ?: 0) } ?: 0) + 1
        return Item(lastId, kind)
    }

    fun on(page: Int) = items.filter { it.page == page }

    fun folders() = items.filter { it.kind == Kind.FOLDER }.sortedWith(
        compareBy({ if (it.inDock) Int.MAX_VALUE else it.page }, { it.y }, { it.x })
    )

    fun folderOf(item: Item) = items.firstOrNull { it.kind == Kind.FOLDER && item in it.children }

    /** Entfernt einen Eintrag, egal ob er frei liegt oder in einem Ordner steckt. */
    fun detach(item: Item) {
        if (items.remove(item)) return
        folderOf(item)?.children?.remove(item)
    }

    /** Ordner mit nur noch einer App werden zur App, leere verschwinden. */
    fun collapseFolders() {
        for (f in items.filter { it.kind == Kind.FOLDER }) {
            when (f.children.size) {
                0 -> items.remove(f)
                1 -> {
                    val only = f.children.removeAt(0)
                    only.place(f.page, f.x, f.y)
                    items.remove(f)
                    items.add(only)
                }
            }
        }
    }

    fun removePage(index: Int) {
        items.removeAll { it.page == index }
        items.forEach { if (it.page > index) it.page-- }
        pageCount = maxOf(1, pageCount - 1)
        if (mainPage > index) mainPage--
        mainPage = mainPage.coerceIn(0, pageCount - 1)
    }

    fun insertPage(index: Int) {
        items.forEach { if (it.page >= index) it.page++ }
        pageCount++
        if (mainPage >= index) mainPage++
    }
}
