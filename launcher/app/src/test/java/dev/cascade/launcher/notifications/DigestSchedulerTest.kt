package dev.cascade.launcher.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class DigestSchedulerTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(h: Int, m: Int, day: Int = 26) =
        LocalDateTime.of(2026, 11, day, h, m).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun picksNextTimeToday() {
        assertEquals(at(18, 0), DigestScheduler.nextTrigger(listOf(12 * 60, 18 * 60), at(13, 5), zone))
    }

    @Test
    fun wrapsToTomorrow() {
        assertEquals(at(12, 0, day = 27), DigestScheduler.nextTrigger(listOf(12 * 60, 18 * 60), at(18, 0), zone))
    }

    @Test
    fun noTimesMeansNoAlarm() {
        assertNull(DigestScheduler.nextTrigger(emptyList(), at(9, 0), zone))
    }
}
