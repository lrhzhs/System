package dev.cascade.launcher.ui

import dev.cascade.launcher.data.AppEntry
import kotlin.math.roundToInt

/** Where each letter starts in the all-apps list (row 0 is the heading, then one row per app). */
internal class LetterIndex(apps: List<AppEntry>) {
    private val start = LinkedHashMap<String, Int>()
    private val end = HashMap<String, Int>()

    init {
        apps.forEachIndexed { i, app ->
            start.getOrPut(app.letter) { i + 1 }
            end[app.letter] = i + 1
        }
    }

    val letters: List<String> = start.keys.toList()

    /** The row for a finger that is [fraction] (0..1) of the way through [letter]. */
    fun row(letter: String, fraction: Float): Int? {
        val from = start[letter] ?: return null
        return from + ((end.getValue(letter) - from) * fraction).roundToInt()
    }
}
