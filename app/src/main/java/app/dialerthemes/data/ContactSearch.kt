package app.dialerthemes.data

import java.text.Normalizer

/** One keypad search result. The ranges mark what matched, for highlighting. */
data class Suggestion(
    val contact: ContactMatch,
    val nameMatch: IntRange?,
    val numberMatch: IntRange?,
    val exact: Boolean,
)

/**
 * Keypad search like Google Phone's: typed digits match a contact's number anywhere, or its
 * name through the letters on the keys (2 = ABC, 3 = DEF, ...), at the start of any word or
 * as initials.
 */
class ContactSearch(contacts: List<ContactMatch>) {

    private class Entry(
        val c: ContactMatch,
        val digits: String,
        val digitPos: IntArray,
        val words: List<Pair<Int, String>>,
        val initials: String,
    )

    private val entries: List<Entry> = contacts.filter { it.number.isNotBlank() }.map { c ->
        val pos = ArrayList<Int>()
        val d = StringBuilder()
        c.number.forEachIndexed { i, ch -> if (ch.isDigit()) { d.append(ch); pos += i } }
        val words = ArrayList<Pair<Int, String>>()
        var i = 0
        val name = c.name
        while (i < name.length) {
            while (i < name.length && !name[i].isLetterOrDigit()) i++
            val start = i
            val keys = StringBuilder()
            while (i < name.length && name[i].isLetterOrDigit()) { keyOf(name[i])?.let { keys.append(it) }; i++ }
            if (keys.isNotEmpty()) words += start to keys.toString()
        }
        Entry(c, d.toString(), pos.toIntArray(), words, words.joinToString("") { it.second.take(1) })
    }

    fun search(query: String, limit: Int = 40): List<Suggestion> {
        val q = query.filter(Char::isDigit)
        if (q.isEmpty() || query.any { it == '*' || it == '#' }) return emptyList()
        val scored = ArrayList<Pair<Int, Suggestion>>()
        for (e in entries) {
            var score = Int.MAX_VALUE
            var nameRange: IntRange? = null
            var numRange: IntRange? = null

            val tail = e.digits.takeLast(10)
            val exact = q.length >= 7 && tail.isNotEmpty() && q.takeLast(10) == tail
            val at = e.digits.indexOf(q)
            if (at >= 0) {
                numRange = e.digitPos[at]..e.digitPos[at + q.length - 1]
                score = if (exact) 0 else if (at == 0 || tail.startsWith(q)) 1 else 5
            }
            // First name word scores better than a later word.
            val word = e.words.withIndex().firstOrNull { it.value.second.startsWith(q) }
            if (word != null) {
                val start = word.value.first
                nameRange = start until endOfKeys(e.c.name, start, q.length)
                score = minOf(score, if (word.index == 0) 2 else 3)
            }
            if (nameRange == null && q.length >= 2 && e.initials.startsWith(q)) score = minOf(score, 4)
            if (score != Int.MAX_VALUE) scored += score to Suggestion(e.c, nameRange, numRange, exact)
        }
        return scored
            .sortedWith(compareBy<Pair<Int, Suggestion>> { it.first }.thenBy { it.second.contact.name.lowercase() })
            .map { it.second }
            .distinctBy { it.contact.name + "|" + it.contact.number.filter(Char::isDigit).takeLast(10) }
            .take(limit)
    }

    private fun endOfKeys(name: String, start: Int, count: Int): Int {
        var n = 0
        var i = start
        while (i < name.length && n < count) {
            if (keyOf(name[i]) != null) n++
            i++
        }
        return i
    }

    companion object {
        fun keyOf(ch: Char): Char? {
            if (ch in '0'..'9') return ch
            val base = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD).firstOrNull()?.lowercaseChar() ?: return null
            return when (base) {
                in 'a'..'c' -> '2'; in 'd'..'f' -> '3'; in 'g'..'i' -> '4'; in 'j'..'l' -> '5'
                in 'm'..'o' -> '6'; in 'p'..'s' -> '7'; in 't'..'v' -> '8'; in 'w'..'z' -> '9'
                else -> null
            }
        }
    }
}
