// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.data

import java.text.Normalizer
import java.util.Locale

/** Suche nach Apps über Text und über die Ziffern einer Telefontastatur. */
object T9 {
    val KEYS = listOf("", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz")

    /** Kleinbuchstaben ohne Akzente: „Größe“ wird zu „grosse“, „Ärzte“ zu „arzte“. */
    fun fold(text: String): String {
        val lower = text.lowercase(Locale.ROOT).replace("ß", "ss")
        return Normalizer.normalize(lower, Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
    }

    fun digit(c: Char): Char = when (c) {
        in 'a'..'z' -> '1' + KEYS.indexOfFirst { c in it }
        in '0'..'9' -> c
        else -> ' '
    }

    /** „Google Maps“ wird zu „466453 6277“. */
    fun digits(folded: String) = buildString { folded.forEach { append(digit(it)) } }

    /**
     * Treffergüte, kleiner ist besser, -1 heißt kein Treffer.
     * 0: Name beginnt so. 1: ein Wort beginnt so. 2: Anfangsbuchstaben. 3: irgendwo im Namen.
     */
    fun rank(haystack: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        val solid = haystack.replace(" ", "")
        if (haystack.startsWith(needle) || solid.startsWith(needle)) return 0
        val words = haystack.split(' ', '-', '.', '_').filter { it.isNotEmpty() }
        if (words.any { it.startsWith(needle) }) return 1
        if (words.size > 1 && words.joinToString("") { it.take(1) }.startsWith(needle)) return 2
        return if (solid.contains(needle)) 3 else -1
    }
}
