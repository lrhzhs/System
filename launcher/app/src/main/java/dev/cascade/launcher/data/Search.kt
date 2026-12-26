package dev.cascade.launcher.data

import kotlin.math.abs
import kotlin.math.min

/**
 * Finds apps for [query]: start of the name, then start of a word, initials ("gm" → Google
 * Maps), anywhere in the name, and last — only when nothing else fits — names one typo away.
 * Within a kind, the apps opened most today ([opens], per package) come first.
 *
 * Cheap enough for every key press: everything about the names is prepared in [AppEntry].
 */
fun searchApps(candidates: List<AppEntry>, query: String, opens: Map<String, Int> = emptyMap()): List<AppEntry> {
    val q = normalize(query)
    if (q.isEmpty()) return emptyList()
    val order = compareBy<Pair<AppEntry, Int>> { it.second }.thenByDescending { opens[it.first.component.packageName] ?: 0 }
    val exact = candidates.mapNotNull { app -> app.names.mapNotNull { rank(it, q) }.minOrNull()?.let { app to it } }
    // Sorting is stable: what is equal stays alphabetical.
    if (exact.isNotEmpty() || q.length < MIN_TYPO_LENGTH) return exact.sortedWith(order).map { it.first }
    val allowed = if (q.length >= 8) 2 else 1
    return candidates
        .mapNotNull { app -> app.names.minOf { typos(it, q, allowed) }.takeIf { it <= allowed }?.let { app to it } }
        .sortedWith(order)
        .map { it.first }
}

/** A name prepared for searching. */
class SearchName(val text: String) {
    val words: List<String> = text.split(' ', '-', '.', '_').filter { it.isNotEmpty() }
    val initials: String = words.joinToString("") { it.take(1) }
}

/** The ways to write [label]: without accents ("ubersetzer") and, for umlauts, "uebersetzer". */
internal fun searchNames(label: String): List<SearchName> {
    val spelledOut = label.lowercase().replace("ä", "ae").replace("ö", "oe").replace("ü", "ue")
    return listOf(normalize(label), normalize(spelledOut)).distinct().map(::SearchName)
}

private const val MIN_TYPO_LENGTH = 4

private fun rank(name: SearchName, q: String): Int? = when {
    name.text.startsWith(q) -> 0
    name.words.any { it.startsWith(q) } -> 1
    name.initials.startsWith(q) -> 2
    name.text.contains(q) -> 3
    else -> null
}

/** Fewest typos that turn [q] into the beginning of the name or of one of its words. */
private fun typos(name: SearchName, q: String, limit: Int): Int {
    var best = prefixDistance(name.text, q, limit)
    for (w in name.words) if (best > 1) best = min(best, prefixDistance(w, q, limit))
    return best
}

/**
 * Edit distance (missing, extra, wrong and swapped letters) between [q] and the best-fitting
 * beginning of [word]; more than [limit] is reported as limit + 1.
 */
private fun prefixDistance(word: String, q: String, limit: Int): Int {
    val none = limit + 1
    // The first letter is almost never the wrong one; asking for it keeps out odd guesses.
    if (word.isEmpty() || (word[0] != q[0] && !(q.length > 1 && word[0] == q[1]))) return none
    val target = word.take(q.length + limit)
    if (target.length < q.length - limit) return none
    var before = IntArray(target.length + 1)
    var last = IntArray(target.length + 1) { it }
    var row = IntArray(target.length + 1)
    for (i in 1..q.length) {
        row[0] = i
        for (j in 1..target.length) {
            var d = min(min(last[j], row[j - 1]) + 1, last[j - 1] + if (q[i - 1] == target[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && q[i - 1] == target[j - 2] && q[i - 2] == target[j - 1]) d = min(d, before[j - 2] + 1)
            row[j] = d
        }
        val spare = before
        before = last
        last = row
        row = spare
    }
    var best = none
    for (j in last.indices) if (abs(j - q.length) <= limit) best = min(best, last[j])
    return best
}
