package dev.cascade.launcher.data

import android.content.ComponentName
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SearchTest {
    @get:Rule val dir = TemporaryFolder()

    private val apps = listOf("Calculator", "Gmail", "Google Maps", "Instagram", "Kalender", "Maps", "Müller", "Spotify", "Straße", "Übersetzer", "WhatsApp")
        .map { AppEntry("$it/.a@0", it, ComponentName(it, ".a"), android.os.Process.myUserHandle(), false) }
    private fun find(q: String, opens: Map<String, Int> = emptyMap()) = searchApps(apps, q, opens).map { it.label }

    @Test fun beginningThenWordThenAnywhere() {
        assertEquals(listOf("Maps", "Google Maps"), find("ma").take(2))
        assertEquals("Gmail", find("ma").last())
        assertEquals("Google Maps", find("gm").let { it.first { l -> l != "Gmail" } })
    }
    @Test fun umlautsEitherWay() {
        for (q in listOf("über", "uber", "ueber")) assertEquals(listOf("Übersetzer"), find(q))
        assertEquals(listOf("Müller"), find("mueller")); assertEquals(listOf("Straße"), find("strasse"))
    }
    @Test fun oneTypoIsForgiven() {
        assertEquals(listOf("WhatsApp"), find("whatapp")) // missing
        assertEquals(listOf("Spotify"), find("spotfiy")) // swapped
        assertEquals(listOf("Instagram"), find("instergram")) // two in a long word
        assertEquals(listOf("Kalender"), find("kalemder")) // wrong
    }
    @Test fun noOddGuesses() {
        assertEquals(emptyList<String>(), find("xyz")); assertEquals(emptyList<String>(), find("einkaufen")); assertEquals(emptyList<String>(), find("buy a gift")); assertEquals(emptyList<String>(), find("  "))
    }
    @Test fun oftenOpenedFirst() = assertEquals(listOf("Google Maps", "Gmail"), find("g", mapOf("Google Maps" to 5)).take(2))

    @Test fun savedIconsComeBackAndAgeOut() {
        val folder = File(dir.root, "icons"); val bytes = byteArrayOf(1, 2, 3)
        val cache = IconDiskCache(folder)
        assertNull(cache.get("a")); cache.put("a", bytes); assertArrayEquals(bytes, cache.get("a")); assertNull(cache.get("b"))
        folder.listFiles()!!.single().setLastModified(System.currentTimeMillis() - 8 * 86_400_000L)
        assertNull(cache.get("a"))
        repeat(10) { cache.put("k$it", bytes) }; cache.trim(4); assertEquals(4, folder.listFiles()!!.size)
        folder.deleteRecursively(); assertNull(cache.get("k9")) // Android emptied the cache
    }
}
