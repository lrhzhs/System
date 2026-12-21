package dev.cascade.launcher.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameStatsTest {
    private val ms = 1_000_000L
    private val budget = 16_666_667L // 60 Hz

    @Test
    fun emptyStatsAreZero() {
        val s = FrameStats().snapshot()
        assertEquals(0, s.frames)
        assertEquals(0, s.p99)
        assertEquals(0f, s.slowPercent, 0f)
    }

    @Test
    fun exactMillisecondsAreNotRoundedUp() {
        val stats = FrameStats()
        repeat(10) { stats.add(5 * ms, budget) }
        val s = stats.snapshot()
        assertEquals(5, s.p50)
        assertEquals(5, s.p99)
        assertEquals(5, s.worst)
    }

    @Test
    fun countsSlowAndBadFramesAndPercentiles() {
        val stats = FrameStats()
        repeat(90) { stats.add(8 * ms, budget) }   // fine
        repeat(8) { stats.add(20 * ms, budget) }   // late (slow), but under 2x budget
        repeat(2) { stats.add(40 * ms, budget) }   // more than 2x budget (bad)
        val s = stats.snapshot()
        assertEquals(100, s.frames)
        assertEquals(10, s.slow)
        assertEquals(2, s.bad)
        assertEquals(10f, s.slowPercent, 0.001f)
        assertEquals(2f, s.badPercent, 0.001f)
        assertEquals(8, s.p50)
        assertEquals(8, s.p90)
        assertEquals(40, s.p99)
        assertEquals(40, s.worst)
    }

    @Test
    fun theFrameBudgetCanDifferPerFrame() {
        // 120 Hz: a 12 ms frame is late there, but not at 60 Hz.
        val stats = FrameStats()
        stats.add(12 * ms, 8_333_333L)
        stats.add(12 * ms, budget)
        val s = stats.snapshot()
        assertEquals(1, s.slow)
        assertEquals(0, s.bad)
    }

    @Test
    fun hugeFramesLandInTheLastBucketButKeepTheTrueWorstTime() {
        val stats = FrameStats()
        stats.add(900 * ms, budget)
        val s = stats.snapshot()
        assertEquals(FrameStats.MAX_MS + 1, s.p99)
        assertEquals(900, s.worst)
    }

    @Test
    fun ignoresNonPositiveDurationsAndResets() {
        val stats = FrameStats()
        stats.add(0, budget)
        stats.add(-5, budget)
        assertEquals(0, stats.snapshot().frames)
        stats.add(10 * ms, budget)
        stats.reset()
        assertEquals(0, stats.snapshot().frames)
        assertEquals(0, stats.snapshot().worst)
    }
}
