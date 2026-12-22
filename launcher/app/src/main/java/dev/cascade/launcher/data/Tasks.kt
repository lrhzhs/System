package dev.cascade.launcher.data

import java.time.LocalDate

/**
 * A small daily routine ("drink water", "10 pages"). Unlike a task it comes back every day;
 * [days] holds the ISO dates it was done on.
 */
data class Habit(val id: String, val name: String, val days: Set<String> = emptySet()) {
    /** The emoji the name starts with, or null: it becomes the routine's symbol. */
    val emoji: String?
        get() = name.trim().substringBefore(' ').takeIf { first ->
            first.isNotEmpty() && first.length <= 8 && first.none { it.isLetterOrDigit() || it in "-–—*#+." }
        }

    /** The name without its leading emoji. */
    val label: String
        get() = emoji?.let { name.trim().removePrefix(it).trim() }?.ifEmpty { null } ?: name.trim()
}

/** Few on purpose: routines only stick when there aren't many. */
const val MAX_HABITS = 6

private const val HABIT_DAYS_KEPT = 120
private const val TASK_LOG_DAYS = 14
private const val TASK_LENGTH = 80

/** Index of the frog (tasks from before frogs existed: with three of them, the first), or -1. */
fun List<Goal>.frogIndex(maxImportant: Int): Int =
    indexOfFirst { it.frog }.takeIf { it >= 0 } ?: if (size > maxImportant) 0 else -1

/**
 * Starts a new day: today's list becomes what was planned for it, and tasks left unfinished on
 * the last day move to "Später" instead of disappearing. Does nothing while the day is the same.
 */
fun LauncherSettings.rollOver(today: String): LauncherSettings {
    if (goalsDate == today) return this
    val next = planFor(today)
    val open = goals.filter { !it.done && it.text.isNotBlank() && next.none { p -> p.text == it.text } }
    var s = this
    open.sortedByDescending { it.frog }.forEach { s = s.addToInbox(it.text) }
    return s.copy(goals = next, goalsDate = today)
}

/** Ticks a task on or off, keeping the frog streak and the week's count in step. */
fun LauncherSettings.toggleTask(index: Int, today: String): LauncherSettings {
    val s = rollOver(today)
    val g = s.goals.getOrNull(index)?.let { it.copy(done = !it.done) } ?: return this
    val count = ((s.taskLog[today] ?: 0) + if (g.done) 1 else -1).coerceAtLeast(0)
    val next = s.copy(
        goals = s.goals.mapIndexed { i, old -> if (i == index) g else old },
        taskLog = (s.taskLog + (today to count)).filterValues { it > 0 }
            .entries.sortedByDescending { it.key }.take(TASK_LOG_DAYS).associate { it.key to it.value },
    )
    return if (g.frog) next.withFrogDone(today, g.done) else next
}

fun LauncherSettings.editTask(index: Int, text: String, today: String): LauncherSettings {
    val s = rollOver(today)
    val t = text.trim().take(TASK_LENGTH)
    if (t.isEmpty() || index !in s.goals.indices) return this
    return s.copy(goals = s.goals.mapIndexed { i, g -> if (i == index) g.copy(text = t) else g })
}

/** Makes one of today's tasks the frog; the old frog becomes an important task. */
fun LauncherSettings.makeFrog(index: Int, today: String): LauncherSettings {
    val s = rollOver(today)
    val chosen = s.goals.getOrNull(index) ?: return this
    val rest = s.goals.filterIndexed { i, _ -> i != index }.map { it.copy(frog = false) }
    return s.copy(goals = listOf(chosen.copy(frog = true)) + rest).withFrogDone(today, chosen.done)
}

/** Moves one of today's tasks to "Später". */
fun LauncherSettings.postponeTask(index: Int, today: String): LauncherSettings {
    val s = rollOver(today)
    val g = s.goals.getOrNull(index) ?: return this
    return s.addToInbox(g.text).copy(goals = s.goals.filterIndexed { i, _ -> i != index })
}

/** Puts a removed task back where it was (undo), if there is still room. */
fun LauncherSettings.restoreTask(index: Int, goal: Goal, today: String, maxImportant: Int): LauncherSettings {
    val s = rollOver(today)
    val full = if (goal.frog) s.goals.any { it.frog } else s.goals.count { !it.frog } >= maxImportant
    if (full) return s.addToInbox(goal.text)
    return s.copy(goals = s.goals.toMutableList().apply { add(index.coerceIn(0, size), goal) })
}

fun LauncherSettings.editInbox(index: Int, text: String): LauncherSettings {
    val t = text.trim().take(TASK_LENGTH)
    if (t.isEmpty() || index !in inbox.indices || t in inbox) return this
    return copy(inbox = inbox.mapIndexed { i, old -> if (i == index) t else old })
}

fun LauncherSettings.restoreInbox(index: Int, text: String): LauncherSettings =
    if (text in inbox) this else copy(inbox = inbox.toMutableList().apply { add(index.coerceIn(0, size), text) })

fun LauncherSettings.addHabit(id: String, name: String): LauncherSettings {
    val n = name.trim().take(40)
    if (n.isEmpty() || habits.size >= MAX_HABITS || habits.any { it.name.equals(n, ignoreCase = true) }) return this
    return copy(habits = habits + Habit(id, n))
}

fun LauncherSettings.toggleHabit(id: String, day: String): LauncherSettings = copy(
    habits = habits.map { h ->
        if (h.id != id) h
        else h.copy(days = if (day in h.days) h.days - day else (h.days + day).sortedDescending().take(HABIT_DAYS_KEPT).toSet())
    },
)

fun LauncherSettings.removeHabit(id: String): LauncherSettings = copy(habits = habits.filter { it.id != id })

fun LauncherSettings.restoreHabit(index: Int, habit: Habit): LauncherSettings =
    if (habits.any { it.id == habit.id } || habits.size >= MAX_HABITS) this
    else copy(habits = habits.toMutableList().apply { add(index.coerceIn(0, size), habit) })

/** Finished tasks per day for the last 7 days, oldest first, today last. */
fun LauncherSettings.taskWeek(today: LocalDate): List<Int> =
    (6 downTo 0).map { taskLog[today.minusDays(it.toLong()).toString()] ?: 0 }
