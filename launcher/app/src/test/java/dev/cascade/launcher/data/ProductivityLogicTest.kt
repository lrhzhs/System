package dev.cascade.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProductivityLogicTest {
    private val min = 60_000L
    private val t0 = 1_000_000_000L
    private val session = FocusSession(startedAt = t0, focusMin = 25, breakMin = 5, rounds = 4, task = "Tax report")

    // ---- Pomodoro phases ----------------------------------------------------------------

    @Test
    fun phasesFollowFocusAndBreak() {
        session.phaseAt(t0 + 10 * min).let {
            assertEquals(FocusPhase.Kind.FOCUS, it.kind)
            assertEquals(1, it.round)
            assertEquals(15 * min, it.remainingMs)
            assertEquals(10 * min, it.focusedMs)
            assertEquals(0, it.completedRounds)
        }
        session.phaseAt(t0 + 27 * min).let {
            assertEquals(FocusPhase.Kind.BREAK, it.kind)
            assertEquals(1, it.round)
            assertEquals(3 * min, it.remainingMs)
            assertEquals(25 * min, it.focusedMs)
            assertEquals(1, it.completedRounds)
        }
        session.phaseAt(t0 + 31 * min).let {
            assertEquals(FocusPhase.Kind.FOCUS, it.kind)
            assertEquals(2, it.round)
            assertEquals(26 * min, it.focusedMs)
        }
    }

    @Test
    fun sessionEndsAfterLastFocusWithoutFinalBreak() {
        // 4 × 25 + 3 × 5 = 115 min.
        assertEquals(115 * min, session.totalMs)
        assertEquals(FocusPhase.Kind.FOCUS, session.phaseAt(t0 + 114 * min).kind)
        session.phaseAt(t0 + 115 * min).let {
            assertEquals(FocusPhase.Kind.DONE, it.kind)
            assertEquals(4, it.completedRounds)
            assertEquals(100 * min, it.focusedMs)
        }
        assertNull(session.nextBoundary(t0 + 120 * min))
    }

    @Test
    fun nextBoundaryIsEndOfCurrentPhase() {
        assertEquals(t0 + 25 * min, session.nextBoundary(t0 + 3 * min))
        assertEquals(t0 + 30 * min, session.nextBoundary(t0 + 26 * min))
    }

    @Test
    fun pausedTimeDoesNotCount() {
        val paused = session.pause(t0 + 10 * min)
        assertTrue(paused.paused)
        assertNull(paused.nextBoundary(t0 + 40 * min))
        // 30 minutes later it still shows 15 min left.
        assertEquals(15 * min, paused.phaseAt(t0 + 40 * min).remainingMs)
        val resumed = paused.resume(t0 + 40 * min)
        assertFalse(resumed.paused)
        assertEquals(30 * min, resumed.pausedMs)
        assertEquals(5 * min, resumed.phaseAt(t0 + 50 * min).remainingMs)
    }

    @Test
    fun focusOnlyHoldsNotificationsDuringFocusPhases() {
        val s = LauncherSettings(focusSession = session)
        assertTrue(s.focusActive(t0 + 5 * min))
        assertFalse(s.focusActive(t0 + 27 * min))
        assertFalse(s.copy(focusSession = session.pause(t0)).focusActive(t0 + 5 * min))
    }

    @Test
    fun endingASessionBooksFocusTime() {
        val day = "2026-12-08"
        val s = LauncherSettings(focusSession = session, focusLog = mapOf(day to 10), focusRoundsLog = mapOf(day to 1))
        val ended = s.endFocusSession(t0 + 62 * min, day)
        assertNull(ended.focusSession)
        // 2 full rounds (50) + 2 min of the third.
        assertEquals(10 + 52, ended.focusLog[day])
        assertEquals(1 + 2, ended.focusRoundsLog[day])
        assertEquals(62, s.focusMinutesToday(day, t0 + 62 * min))
    }

    // ---- streaks ---------------------------------------------------------------------

    @Test
    fun frogStreakCountsBackFromTodayOrYesterday() {
        val today = LocalDate.of(2026, 12, 8)
        val days = setOf("2026-12-05", "2026-12-06", "2026-12-07")
        // Not done yet today: the streak from yesterday still counts.
        assertEquals(3, dayStreak(days, today))
        assertEquals(4, dayStreak(days + "2026-12-08", today))
        assertEquals(0, dayStreak(setOf("2026-12-01"), today))
    }

    @Test
    fun frogDoneUpdatesStreakDays() {
        val s = LauncherSettings().withFrogDone("2026-12-08", true)
        assertTrue("2026-12-08" in s.frogDays)
        assertFalse("2026-12-08" in s.withFrogDone("2026-12-08", false).frogDays)
    }

    @Test
    fun underGoalStreak() {
        val goal = 120 * min
        assertEquals(4, underGoalStreak(listOf(300, 90, 100, 110, 60).map { it * min }, goal))
        // Today already over the goal: broken.
        assertEquals(0, underGoalStreak(listOf(90, 90, 200).map { it * min }, goal))
        // A day without data stops it.
        assertEquals(2, underGoalStreak(listOf(90, 0, 90, 30).map { it * min }, goal))
        assertEquals(0, underGoalStreak(listOf(90L * min), 0))
    }

    // ---- tomorrow's plan, capture, wind-down ---------------------------------------------

    @Test
    fun planBecomesTodayAtMidnight() {
        val s = LauncherSettings(goals = listOf(Goal("old")), goalsDate = "2026-12-08")
            .addToPlan("Write chapter 2", frog = true, tomorrow = "2026-12-09", maxImportant = 2)
            .addToPlan("Pay rent", frog = false, tomorrow = "2026-12-09", maxImportant = 2)
        assertEquals(listOf("old"), s.goalsFor("2026-12-08").map { it.text })
        val next = s.goalsFor("2026-12-09")
        assertEquals(listOf("Write chapter 2", "Pay rent"), next.map { it.text })
        assertTrue(next.first().frog)
        // Two days later the plan is gone.
        assertTrue(s.goalsFor("2026-12-10").isEmpty())
    }

    @Test
    fun planKeepsOneFrogAndTwoImportant() {
        var s = LauncherSettings()
        listOf("a", "b", "c").forEach { s = s.addToPlan(it, frog = false, tomorrow = "d", maxImportant = 2) }
        s = s.addToPlan("frog1", frog = true, tomorrow = "d", maxImportant = 2)
        s = s.addToPlan("frog2", frog = true, tomorrow = "d", maxImportant = 2)
        assertEquals(listOf("frog1", "a", "b"), s.planFor("d").map { it.text })
    }

    @Test
    fun carryOverMovesUndoneTasks() {
        val s = LauncherSettings(
            goals = listOf(Goal("Frog", frog = true), Goal("Done", done = true), Goal("Call")),
            goalsDate = "t",
        ).carryOverUndone("t", "tm", 2)
        assertEquals(listOf("Frog", "Call"), s.planFor("tm").map { it.text })
        assertTrue(s.planFor("tm").first().frog)
    }

    @Test
    fun captureFillsFrogThenImportantThenInbox() {
        var s = LauncherSettings()
        val targets = (1..5).map { i -> s.captureTask("task $i", "t", 2).also { s = it.first }.second }
        assertEquals(
            listOf(CaptureTarget.FROG, CaptureTarget.IMPORTANT, CaptureTarget.IMPORTANT, CaptureTarget.INBOX, CaptureTarget.INBOX),
            targets,
        )
        assertEquals(listOf("task 4", "task 5"), s.inbox)
        assertEquals(CaptureTarget.NONE, s.captureTask("   ", "t", 2).second)
    }

    @Test
    fun windDownWrapsPastMidnight() {
        assertTrue(inWindDown(22 * 60 + 30, 6 * 60, 23 * 60))
        assertTrue(inWindDown(22 * 60 + 30, 6 * 60, 2 * 60))
        assertFalse(inWindDown(22 * 60 + 30, 6 * 60, 6 * 60))
        assertFalse(inWindDown(22 * 60 + 30, 6 * 60, 15 * 60))
        assertFalse(inWindDown(-1, 6 * 60, 23 * 60))
    }
}
