package dev.cascade.launcher.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltFilterTest {
    private fun TiltFilter.hold(x: Float, y: Float, seconds: Int) = repeat(seconds * 50) { add(x, y) }

    @Test
    fun `a phone held still stays in the middle, however it is held`() {
        for ((x, y) in listOf(0f to 9.81f, 0f to 0f, 9.81f to 0f, -4f to 6f)) {
            val f = TiltFilter()
            f.hold(x, y, 3)
            assertEquals(0f, f.x, 0.001f)
            assertEquals(0f, f.y, 0.001f)
        }
    }

    @Test
    fun `tilting moves, and holding it returns to the middle`() {
        val f = TiltFilter()
        f.hold(0f, 6f, 1)
        repeat(20) { f.add(2f, 6f) } // about 12 degrees to the side
        assertTrue("moved ${f.x}", f.x > 0.25f)
        assertEquals(0f, f.y, 0.01f)
        f.hold(2f, 6f, 30)
        assertEquals(0f, f.x, 0.01f)
    }

    @Test
    fun `shaking never leaves the range and never jumps`() {
        val f = TiltFilter()
        var last = 0f
        repeat(500) {
            f.add(if (it / 7 % 2 == 0) 25f else -25f, 30f)
            assertTrue(f.x in -1f..1f && f.y in -1f..1f)
            if (it > 0) assertTrue(kotlin.math.abs(f.x - last) <= 2f)
            last = f.x
        }
    }
}
