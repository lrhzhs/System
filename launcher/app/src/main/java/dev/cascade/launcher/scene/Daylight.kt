package dev.cascade.launcher.scene

import java.time.Instant
import java.time.ZoneId

/**
 * The light over a landscape at a time of day: warm early in the morning and around sunset,
 * untouched during the day, darker and bluer at night (easier on tired eyes).
 */
object Daylight {
    // Minute of the day → colour laid over the picture (alpha 0 = none).
    private val minutes = intArrayOf(0, 4 * 60 + 30, 6 * 60 + 30, 9 * 60, 16 * 60 + 30, 19 * 60, 21 * 60 + 30, 23 * 60, 24 * 60)
    private val colors = intArrayOf(
        0x66040818, 0x66040818, 0x24FFA868, 0x00FFA868, 0x00FF8848, 0x1CFF8848, 0x380A0E24, 0x66040818, 0x66040818,
    )

    fun tint(minuteOfDay: Int): Int {
        val m = minuteOfDay.coerceIn(0, 24 * 60)
        val i = (1 until minutes.size).first { m <= minutes[it] }
        val f = (m - minutes[i - 1]).toFloat() / (minutes[i] - minutes[i - 1])
        return mix(colors[i - 1], colors[i], f)
    }

    fun tintAt(millis: Long): Int =
        tint(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute })

    private fun mix(a: Int, b: Int, f: Float): Int {
        var out = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val x = a ushr shift and 0xFF
            val y = b ushr shift and 0xFF
            out = out or ((x + (y - x) * f).toInt().coerceIn(0, 255) shl shift)
        }
        return out
    }
}
