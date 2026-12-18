package dev.cascade.launcher.data

import java.time.LocalDate

/**
 * Pure productivity logic (no Android): focus sessions (Pomodoro), streaks, tomorrow's plan,
 * quick capture and wind-down time. Kept separate so it can be unit-tested.
 */

/** Focus / break lengths in minutes for a focus session. */
enum class FocusPreset(val focusMin: Int, val breakMin: Int) {
    SHORT(25, 5),
    LONG(50, 10),
    DEEP(90, 15),
}

/**
 * A running focus session: [rounds] focus phases of [focusMin] with a [breakMin] break between
 * them (no break after the last). Time spent paused does not count.
 */
data class FocusSession(
    val startedAt: Long,
    val focusMin: Int,
    val breakMin: Int,
    val rounds: Int = DEFAULT_FOCUS_ROUNDS,
    /** What the session is for, e.g. the frog; may be empty. */
    val task: String = "",
    /** Moment it was paused; 0 = running. */
    val pausedAt: Long = 0,
    /** Paused time so far, in ms. */
    val pausedMs: Long = 0,
) {
    val paused: Boolean get() = pausedAt > 0

    private val focusMs get() = focusMin * 60_000L
    private val breakMs get() = breakMin * 60_000L

    /** Counted time since the start (pauses excluded). */
    fun elapsed(now: Long): Long = ((if (paused) pausedAt else now) - startedAt - pausedMs).coerceAtLeast(0)

    /** Whole session length without pauses. */
    val totalMs: Long get() = rounds * focusMs + (rounds - 1).coerceAtLeast(0) * breakMs

    fun phaseAt(now: Long): FocusPhase {
        val e = elapsed(now)
        if (e >= totalMs || rounds <= 0) {
            return FocusPhase(FocusPhase.Kind.DONE, rounds, 0, 0, rounds * focusMs, rounds)
        }
        val cycle = focusMs + breakMs
        val index = (e / cycle).toInt()
        val within = e % cycle
        return if (within < focusMs) {
            FocusPhase(FocusPhase.Kind.FOCUS, index + 1, focusMs - within, focusMs, index * focusMs + within, index)
        } else {
            FocusPhase(FocusPhase.Kind.BREAK, index + 1, cycle - within, breakMs, (index + 1) * focusMs, index + 1)
        }
    }

    /** When the current phase ends (epoch ms), or null while paused or when done. */
    fun nextBoundary(now: Long): Long? {
        if (paused) return null
        val p = phaseAt(now)
        return if (p.kind == FocusPhase.Kind.DONE) null else now + p.remainingMs
    }

    fun pause(now: Long): FocusSession = if (paused) this else copy(pausedAt = now)

    fun resume(now: Long): FocusSession =
        if (!paused) this else copy(pausedMs = pausedMs + (now - pausedAt).coerceAtLeast(0), pausedAt = 0)
}

/**
 * Where a session stands. [round] is 1-based; [focusedMs] is the focus time so far and
 * [completedRounds] the focus phases finished.
 */
data class FocusPhase(
    val kind: Kind,
    val round: Int,
    val remainingMs: Long,
    val phaseMs: Long,
    val focusedMs: Long,
    val completedRounds: Int,
) {
    enum class Kind { FOCUS, BREAK, DONE }

    /** 0..1 of the current phase that has passed. */
    val progress: Float get() = if (phaseMs <= 0) 1f else 1f - remainingMs.toFloat() / phaseMs
}

const val DEFAULT_FOCUS_ROUNDS = 4

/** How many days of focus statistics are kept. */
private const val LOG_DAYS = 14

/** Days that count for a streak are ISO dates. */
private const val STREAK_DAYS_KEPT = 120

/**
 * Days in a row in [days] ending today — or yesterday, so a streak isn't "lost" in the
 * morning before today's frog is done.
 */
fun dayStreak(days: Set<String>, today: LocalDate): Int {
    var d = if (today.toString() in days) today else today.minusDays(1)
    var n = 0
    while (d.toString() in days) {
        n++
        d = d.minusDays(1)
    }
    return n
}

/**
 * Days in a row at or under the screen-time goal. [week] holds total ms per day, oldest first,
 * today last. Today counts while it is still under the goal; a day without data (0) ends the
 * streak, since it was probably before usage access was granted.
 */
fun underGoalStreak(week: List<Long>, goalMs: Long): Int {
    if (goalMs <= 0 || week.isEmpty()) return 0
    val today = week.last()
    if (today > goalMs) return 0
    var n = if (today > 0) 1 else 0
    for (i in week.lastIndex - 1 downTo 0) {
        val day = week[i]
        if (day <= 0 || day > goalMs) break
        n++
    }
    return n
}

/** Wind-down from [start] to [end] (minutes of the day; may wrap past midnight); start < 0 = off. */
fun inWindDown(start: Int, end: Int, minuteOfDay: Int): Boolean = when {
    start < 0 || start == end -> false
    start < end -> minuteOfDay in start until end
    else -> minuteOfDay >= start || minuteOfDay < end
}

/** Where a captured task went. */
enum class CaptureTarget { FROG, IMPORTANT, INBOX, NONE }

private fun <V> Map<String, V>.lastDays(): Map<String, V> =
    if (size <= LOG_DAYS) this else entries.sortedByDescending { it.key }.take(LOG_DAYS).associate { it.key to it.value }

/** Frog done/undone today: keeps the streak days in sync. */
fun LauncherSettings.withFrogDone(today: String, done: Boolean): LauncherSettings {
    val days = if (done) frogDays + today else frogDays - today
    return copy(frogDays = if (days.size > STREAK_DAYS_KEPT) days.sortedDescending().take(STREAK_DAYS_KEPT).toSet() else days)
}

/**
 * Puts [text] into the next free slot of today — frog first, then the important tasks — or,
 * when today is full, into the "Später" inbox.
 */
fun LauncherSettings.captureTask(text: String, today: String, maxImportant: Int): Pair<LauncherSettings, CaptureTarget> {
    val t = text.trim().take(80)
    if (t.isEmpty()) return this to CaptureTarget.NONE
    val current = goalsFor(today)
    return when {
        current.none { it.frog } -> copy(goals = current + Goal(t, frog = true), goalsDate = today) to CaptureTarget.FROG
        current.count { !it.frog } < maxImportant -> copy(goals = current + Goal(t), goalsDate = today) to CaptureTarget.IMPORTANT
        else -> addToInbox(t) to CaptureTarget.INBOX
    }
}

fun LauncherSettings.addToInbox(text: String): LauncherSettings {
    val t = text.trim().take(80)
    if (t.isEmpty() || t in inbox) return this
    return copy(inbox = (inbox + t).takeLast(MAX_INBOX))
}

const val MAX_INBOX = 30

/** Adds to tomorrow's plan (one frog + [maxImportant] important). */
fun LauncherSettings.addToPlan(text: String, frog: Boolean, tomorrow: String, maxImportant: Int): LauncherSettings {
    val t = text.trim().take(80)
    val current = planFor(tomorrow)
    val full = if (frog) current.any { it.frog } else current.count { !it.frog } >= maxImportant
    if (t.isEmpty() || full) return this
    // The frog always comes first.
    val next = if (frog) listOf(Goal(t, frog = true)) + current else current + Goal(t)
    return copy(plan = next, planDate = tomorrow)
}

/** Moves today's unfinished tasks into tomorrow's plan, as far as there is room. */
fun LauncherSettings.carryOverUndone(today: String, tomorrow: String, maxImportant: Int): LauncherSettings {
    var s = this
    goalsFor(today).filter { !it.done }.sortedByDescending { it.frog }.forEach { g ->
        val wantsFrog = g.frog && s.planFor(tomorrow).none { it.frog }
        if (s.planFor(tomorrow).any { it.text == g.text }) return@forEach
        s = s.addToPlan(g.text, wantsFrog, tomorrow, maxImportant)
    }
    return s
}

/** Ends the running session and books its focus time and finished rounds on [today]. */
fun LauncherSettings.endFocusSession(now: Long, today: String): LauncherSettings {
    val session = focusSession ?: return this
    val phase = session.phaseAt(now)
    val minutes = (phase.focusedMs / 60_000L).toInt()
    return copy(
        focusSession = null,
        focusLog = (focusLog + (today to (focusLog[today] ?: 0) + minutes)).filterValues { it > 0 }.lastDays(),
        focusRoundsLog = (focusRoundsLog + (today to (focusRoundsLog[today] ?: 0) + phase.completedRounds))
            .filterValues { it > 0 }.lastDays(),
    )
}

/** Focus minutes today, including the running session. */
fun LauncherSettings.focusMinutesToday(today: String, now: Long): Int =
    (focusLog[today] ?: 0) + ((focusSession?.phaseAt(now)?.focusedMs ?: 0L) / 60_000L).toInt()

fun LauncherSettings.focusRoundsToday(today: String, now: Long): Int =
    (focusRoundsLog[today] ?: 0) + (focusSession?.phaseAt(now)?.completedRounds ?: 0)
