package dev.cascade.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CrashLogTest {
    @get:Rule val dir = TemporaryFolder()

    @Test fun keepsTheNewestThree() {
        val log = CrashLog(File(dir.root, "c.txt"))
        assertEquals(emptyList<String>(), log.entries())
        for (i in 1..5) log.add(IllegalStateException("number $i"), "main", "5.1.0", i * 86_400_000L)
        val e = log.entries()
        assertEquals(3, e.size)
        assertTrue(e[0].contains("number 5") && e[2].contains("number 3"))
        assertTrue(log.lastTime()!!.startsWith("1970-01-0"))
        log.clear()
        assertEquals(null, log.lastTime())
    }

    @Test fun androidStillGetsTheCrash() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        var passedOn: Throwable? = null
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, e -> passedOn = e }
            val log = CrashLog(File(dir.root, "c.txt")).apply { install("5.1.0") }
            Thread { error("boom") }.apply { start(); join() }
            assertEquals("boom", passedOn?.message)
            assertTrue(log.entries().single().contains("boom"))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }
}
