package dev.cascade.launcher.data

import dev.cascade.launcher.scene.Daylight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TasksTest {
    private val mon = "2026-12-07"
    private val tue = "2026-12-08"
    private val monday = LauncherSettings(
        goals = listOf(Goal("Tax report", frog = true), Goal("Read", done = true), Goal("Call Mum")),
        goalsDate = mon,
    )

    @Test
    fun unfinishedTasksMoveToLaterOnANewDay() {
        val s = monday.rollOver(tue)
        assertEquals(emptyList<Goal>(), s.goals)
        assertEquals(tue, s.goalsDate)
        // Not lost, the frog first; the finished one is gone.
        assertEquals(listOf("Tax report", "Call Mum"), s.inbox)
        assertEquals("the same day changes nothing", s, s.rollOver(tue))
    }

    @Test
    fun thePlanBecomesTodayAndIsNotDoubledInLater() {
        val s = monday.copy(plan = listOf(Goal("Tax report", frog = true)), planDate = tue).rollOver(tue)
        assertEquals(listOf(Goal("Tax report", frog = true)), s.goals)
        assertEquals(listOf("Call Mum"), s.inbox)
    }

    @Test
    fun tickingCountsForTheWeekAndTheStreak() {
        val done = monday.toggleTask(0, mon)
        assertTrue(done.goals[0].done)
        assertEquals(1, done.taskLog[mon])
        assertTrue(mon in done.frogDays)
        val open = done.toggleTask(0, mon)
        assertNull(open.taskLog[mon])
        assertTrue(mon !in open.frogDays)
        assertEquals("out of range is ignored", monday, monday.toggleTask(9, mon))
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 0), done.taskWeek(LocalDate.parse(tue)))
    }

    @Test
    fun aNewFrogReplacesTheOldOne() {
        val s = monday.makeFrog(2, mon)
        assertEquals(listOf("Call Mum", "Tax report", "Read"), s.goals.map { it.text })
        assertEquals(1, s.goals.count { it.frog })
        assertTrue(s.goals[0].frog)
    }

    @Test
    fun postponeEditAndUndo() {
        val later = monday.postponeTask(2, mon)
        assertEquals(2, later.goals.size)
        assertEquals(listOf("Call Mum"), later.inbox)

        assertEquals("Call Dad", monday.editTask(2, " Call Dad ", mon).goals[2].text)
        assertEquals("empty text keeps the old one", monday, monday.editTask(2, "  ", mon))

        val removed = monday.copy(goals = monday.goals.drop(1))
        assertEquals(monday.goals, removed.restoreTask(0, monday.goals[0], mon, 2).goals)
        // No room any more: it goes to "Später" rather than getting lost.
        assertEquals(listOf("Other frog"), monday.restoreTask(0, Goal("Other frog", frog = true), mon, 2).inbox)
    }

    @Test
    fun habitsToggleAndStayFew() {
        var s = LauncherSettings().addHabit("a", "💧 Water").addHabit("b", "Guitar").addHabit("c", "guitar")
        assertEquals(2, s.habits.size)
        s = s.toggleHabit("a", mon).toggleHabit("a", tue)
        assertEquals(2, dayStreak(s.habits[0].days, LocalDate.parse(tue)))
        assertEquals(setOf(mon), s.toggleHabit("a", tue).habits[0].days)
        repeat(10) { s = s.addHabit("x$it", "Habit $it") }
        assertEquals(MAX_HABITS, s.habits.size)
        val gone = s.habits[1]
        assertEquals(s.habits, s.removeHabit("b").restoreHabit(1, gone).habits)
    }

    @Test
    fun habitEmojiIsItsSymbol() {
        assertEquals("💧", Habit("a", "💧 Water").emoji)
        assertEquals("Water", Habit("a", "💧 Water").label)
        assertNull(Habit("a", "Guitar solo").emoji)
        assertNull(Habit("a", "10 pages").emoji)
        assertEquals("💧", Habit("a", "💧").label)
    }

    @Test
    fun daylightIsClearByDayAndDarkAtNight() {
        assertEquals(0, Daylight.tint(12 * 60) ushr 24)
        assertTrue((Daylight.tint(2 * 60) ushr 24) > 0x50)
        assertEquals("no jump at midnight", Daylight.tint(0), Daylight.tint(24 * 60))
        for (m in 1..24 * 60) {
            val step = kotlin.math.abs((Daylight.tint(m) ushr 24) - (Daylight.tint(m - 1) ushr 24))
            assertTrue("smooth at $m", step <= 2)
        }
    }
}
