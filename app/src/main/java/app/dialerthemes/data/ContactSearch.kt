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
 *
 * Matches are ordered the way Google's dialer orders them (its smart dial sort order): favorites
 * first, then default numbers, then numbers called in the last 3 days, then in the last 30 days,
 * then by how often they were called, then contacts in a visible group, then by name. How well a
 * contact matches what was typed does not change the order. Android no longer gives apps the
 * contact usage counts, so [usage] comes from the call history, keyed by [CallerNames.key].
 */
class ContactSearch(contacts: List<ContactMatch>, usage: Map<String, Usage> = emptyMap()) {

    /** Calls with one number: the latest one and how many. */
    data class Usage(val lastUsed: Long, val times: Int)

    private class Entry(
        val c: ContactMatch,
        val digits: String,
        val digitPos: IntArray,
        val words: List<Pair<Int, String>>,
        val initials: String,
        val usage: Usage?,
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
        Entry(c, d.toString(), pos.toIntArray(), words, words.joinToString("") { it.second.take(1) }, CallerNames.key(c.number)?.let(usage::get))
    }

    fun search(query: String, limit: Int = 40): List<Suggestion> {
        val q = query.filter(Char::isDigit)
        if (q.isEmpty() || query.any { it == '*' || it == '#' }) return emptyList()
        val found = ArrayList<Pair<Entry, Suggestion>>()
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
            if (score != Int.MAX_VALUE) found += e to Suggestion(e.c, nameRange, numRange, exact)
        }
        val now = System.currentTimeMillis()
        // Called in the last 3 days, then in the last 30 days, then earlier or never.
        fun recency(u: Usage?): Int = when {
            u == null -> 2
            now - u.lastUsed < 3 * DAY -> 0
            now - u.lastUsed < 30 * DAY -> 1
            else -> 2
        }
        return found
            .sortedWith(
                compareByDescending<Pair<Entry, Suggestion>> { it.first.c.starred }
                    .thenByDescending { it.first.c.superPrimary }
                    .thenBy { recency(it.first.usage) }
                    .thenByDescending { it.first.usage?.times ?: 0 }
                    .thenByDescending { it.first.c.inVisibleGroup }
                    .thenBy { it.first.c.name }
                    .thenBy { it.first.c.contactId }
                    .thenByDescending { it.first.c.primary },
            )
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
        private const val DAY = 24L * 60 * 60 * 1000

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
