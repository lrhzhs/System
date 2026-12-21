package dev.cascade.launcher.perf

/** Result of a measurement; times in milliseconds. */
data class FrameSnapshot(
    val frames: Int,
    /** Frames that missed their deadline (visible as a tiny hitch). */
    val slow: Int,
    /** Frames that took more than twice their budget (visible as a clear stutter). */
    val bad: Int,
    val p50: Int,
    val p90: Int,
    val p99: Int,
    val worst: Int,
) {
    val slowPercent: Float get() = if (frames == 0) 0f else 100f * slow / frames
    val badPercent: Float get() = if (frames == 0) 0f else 100f * bad / frames
}

/**
 * Collects frame durations without allocating: a histogram with 1 ms buckets (the last bucket
 * holds everything above [MAX_MS]). Percentiles are read from the histogram.
 * Not thread-safe: use it from one thread (the perf handler).
 */
class FrameStats {
    private val buckets = IntArray(MAX_MS + 2)
    private var frames = 0
    private var slow = 0
    private var bad = 0
    private var worstNanos = 0L

    /** @param budgetNanos time this frame had before it would be late (e.g. 16.6 ms at 60 Hz). */
    fun add(durationNanos: Long, budgetNanos: Long) {
        if (durationNanos <= 0L) return
        frames++
        if (durationNanos > budgetNanos) slow++
        if (durationNanos > 2 * budgetNanos) bad++
        if (durationNanos > worstNanos) worstNanos = durationNanos
        // Bucket = duration rounded UP to whole ms, so exactly 5 ms reads as 5 (never as 6).
        buckets[((durationNanos + 999_999L) / 1_000_000L).toInt().coerceAtMost(MAX_MS + 1)]++
    }

    fun reset() {
        buckets.fill(0)
        frames = 0
        slow = 0
        bad = 0
        worstNanos = 0L
    }

    /** The [p]-th percentile (0..1) in whole milliseconds (rounded up). */
    private fun percentile(p: Double): Int {
        if (frames == 0) return 0
        val rank = kotlin.math.ceil(p * frames).toInt().coerceAtLeast(1)
        var seen = 0
        for (ms in buckets.indices) {
            seen += buckets[ms]
            if (seen >= rank) return ms
        }
        return MAX_MS + 1
    }

    fun snapshot() = FrameSnapshot(
        frames = frames,
        slow = slow,
        bad = bad,
        p50 = percentile(0.50),
        p90 = percentile(0.90),
        p99 = percentile(0.99),
        worst = ((worstNanos + 999_999L) / 1_000_000L).toInt(),
    )

    companion object {
        const val MAX_MS = 200
    }
}
