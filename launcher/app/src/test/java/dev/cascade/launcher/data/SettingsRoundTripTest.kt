package dev.cascade.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** What is written must come back the same, and settings of older versions must still open. */
class SettingsRoundTripTest {
    @Test
    fun theLookSurvivesSavingAndLoading() {
        val s = LauncherSettings(
            iconStyle = IconStyle.GLASS, iconShape = IconShape.LEAF, font = FontStyle.SERIF,
            clockStyle = ClockStyle.WORDS, homeLayout = HomeLayout.GRID,
            tiltScene = false,
            ownLooks = listOf(BUILT_IN_LOOKS[1].copy(id = "own-1", name = "Meiner")),
            autoLooks = true, dayLook = "paper", nightLook = "own-1", nightLookFrom = 20 * 60, autoPhase = "day",
            appNames = mapOf("a" to "Post"), appIcons = mapOf("a" to "🌿"),
            swipeDown = HomeGesture.TASKS, doubleTap = HomeGesture.NEXT_LOOK, setupHidden = true,
            digestCard = false, summarySetupDone = true,
        )
        assertEquals(s, decodeSettings(encodeSettings(s)))
    }

    @Test
    fun settingsFromBeforeLooksGetTheDefaults() {
        assertEquals(LauncherSettings(), decodeSettings(org.json.JSONObject()))
    }
}
