package dev.cascade.launcher.data

import dev.cascade.launcher.data.UsageEvent.Type.START
import dev.cascade.launcher.data.UsageEvent.Type.STOP
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTimeTest {
    private val min = 60_000L

    private fun ev(pkg: String, type: UsageEvent.Type, minute: Long) = UsageEvent(pkg, type, minute * min)

    @Test
    fun addsUpSessions() {
        val t = foregroundTime(
            listOf(ev("a", START, 10), ev("a", STOP, 25), ev("b", START, 25), ev("b", STOP, 30), ev("a", START, 40), ev("a", STOP, 45)),
            start = 0, end = 60 * min,
        )
        assertEquals(mapOf("a" to 20 * min, "b" to 5 * min), t)
    }

    @Test
    fun appOpenAtMidnightCountsFromStart() {
        val t = foregroundTime(listOf(ev("a", STOP, 7)), start = 0, end = 60 * min)
        assertEquals(mapOf("a" to 7 * min), t)
    }

    @Test
    fun appStillOpenCountsUntilNow() {
        val t = foregroundTime(listOf(ev("a", START, 50)), start = 0, end = 60 * min)
        assertEquals(mapOf("a" to 10 * min), t)
    }

    @Test
    fun overlappingActivitiesOfOneAppCountOnce() {
        // Second activity resumes before the first one pauses.
        val t = foregroundTime(
            listOf(ev("a", START, 0), ev("a", START, 5), ev("a", STOP, 6), ev("a", STOP, 10)),
            start = 0, end = 60 * min,
        )
        assertEquals(mapOf("a" to 10 * min), t)
    }
}
