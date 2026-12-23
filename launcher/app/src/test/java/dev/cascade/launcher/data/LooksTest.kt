package dev.cascade.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LooksTest {
    private val base = LauncherSettings(goals = listOf(Goal("Tax")), favorites = listOf("a", "b"))

    @Test
    fun aLookChangesOnlyTheAppearance() {
        val look = BUILT_IN_LOOKS.first { it.id == "rain" }
        val s = base.withLook(look)
        assertEquals(look, s.currentLook)
        assertEquals(base.goals, s.goals)
        assertEquals(base.favorites, s.favorites)
        assertNull("changed by hand", s.copy(font = FontStyle.HAND).currentLook)
    }

    @Test
    fun looksAreDistinctAndNextGoesRound() {
        assertEquals(BUILT_IN_LOOKS.size, BUILT_IN_LOOKS.map { it.copy(id = "") }.distinct().size)
        var s = base.withLook(BUILT_IN_LOOKS[0])
        repeat(BUILT_IN_LOOKS.size) { s = s.nextLook() }
        assertEquals(BUILT_IN_LOOKS[0], s.currentLook)
    }

    @Test
    fun ownLooksAreKeptAndDeletedSafely() {
        val mixed = base.withLook(BUILT_IN_LOOKS[0]).copy(font = FontStyle.HAND)
        val saved = mixed.saveLook("1", "  Meiner ")
        assertEquals("Meiner", saved.currentLook?.name)
        assertEquals("a name is needed", mixed, mixed.saveLook("2", " "))
        val used = saved.copy(nightLook = saved.ownLooks[0].id).deleteLook(saved.ownLooks[0].id)
        assertEquals(emptyList<Look>(), used.ownLooks)
        assertNotNull("the evening still has a look", used.lookById(used.nightLook))
        var many = mixed
        repeat(9) { many = many.saveLook("n$it", "L$it") }
        assertEquals(MAX_OWN_LOOKS, many.ownLooks.size)
    }

    @Test
    fun dayAndEveningSwitchOnceEach() {
        val s = base.copy(autoLooks = true, dayLook = "paper", nightLook = "cabin", nightLookFrom = 19 * 60)
        val day = s.autoLook(8 * 60)
        assertEquals("paper", day.currentLook?.id)
        val byHand = day.withLook(BUILT_IN_LOOKS.first { it.id == "space" })
        assertEquals("a choice by hand stays", byHand, byHand.autoLook(15 * 60))
        assertEquals("cabin", byHand.autoLook(19 * 60).currentLook?.id)
        assertEquals("also after midnight", "cabin", day.autoLook(2 * 60).currentLook?.id)
        assertEquals("off changes nothing", base, base.autoLook(20 * 60))
    }

    @Test
    fun ownNamesAndIcons() {
        val s = base.renameApp("a", " Post ").setAppIcon("a", "\uD83C\uDF3F")
        assertEquals("Post", s.appNames["a"])
        assertTrue(s.renameApp("a", "").appNames.isEmpty())
        assertTrue(s.setAppIcon("a", null).appIcons.isEmpty())
    }

    @Test
    fun timeInWords() {
        assertEquals("drei Uhr", timeInWords(15, 1, true))
        assertEquals("ein Uhr", timeInWords(13, 0, true))
        assertEquals("Viertel nach drei", timeInWords(3, 14, true))
        assertEquals("fünf vor halb vier", timeInWords(15, 25, true))
        assertEquals("halb eins", timeInWords(0, 30, true))
        assertEquals("fünf vor vier", timeInWords(15, 55, true))
        assertEquals("rounds up into the next hour", "zwölf Uhr", timeInWords(23, 59, true))
        assertEquals("ein Uhr", timeInWords(0, 58, true))
        assertEquals("quarter to four", timeInWords(15, 45, false))
        assertEquals("twelve o’clock", timeInWords(0, 0, false))
        for (h in 0..23) for (m in 0..59) assertTrue(timeInWords(h, m, true).length > 5)
    }
}
