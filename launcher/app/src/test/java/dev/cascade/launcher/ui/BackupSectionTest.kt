package dev.cascade.launcher.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.scene.STILL_TIME
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/** Settings → Info → Backup: a typo in the password must not lock the user out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupSectionTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<Pair<String, Any?>>()

    private inline fun <reified T> fake(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, a ->
        if (m.name.endsWith("Backup")) calls += m.name to a?.firstOrNull()
        when (m.returnType) {
            Boolean::class.javaPrimitiveType -> false
            Int::class.javaPrimitiveType -> 0
            List::class.java -> emptyList<Any>()
            else -> null
        }
    } as T

    @Before fun show() = compose.setContent {
        LauncherContent(
            state = UiState(settings = LauncherSettings()), query = "", onQueryChange = {}, loadIcon = { _, _, _ -> null },
            actions = fake<LauncherActions>(), edits = fake<LauncherEdits>(), widgets = fake<WidgetController>(),
            pagerState = rememberPagerState(initialPage = Pages.HOME) { Pages.COUNT },
            overlay = Overlay.Settings(SettingsPage.ABOUT), onOverlayChange = {}, battery = null,
            allAppsListState = LazyListState(), sceneTime = STILL_TIME,
        )
    }

    private fun type(field: String, text: String) = compose.onNodeWithContentDescription(field).performTextInput(text)

    @Test fun savingNeedsTheSamePasswordTwice() {
        compose.onNodeWithText("Save").performClick()
        val go = compose.onNodeWithText("Choose place…")
        go.assertIsNotEnabled()
        type("Password", "forestwalk"); type("Password again", "forestwalc")
        go.assertIsNotEnabled()
        compose.onNodeWithText("The two passwords are different.").assertExists()
        compose.onNodeWithContentDescription("Password again").performTextReplacement("forestwalk")
        go.assertIsEnabled()
        go.performClick()
        assertEquals(listOf<Pair<String, Any?>>("saveBackup" to "forestwalk"), calls)
        // Nothing of the password stays on screen.
        assertEquals(0, compose.onAllNodesWithText("forestwalk").fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Password").assertDoesNotExist()
    }

    @Test fun shortPasswordsAreRefused() {
        compose.onNodeWithText("Save").performClick()
        type("Password", "forest1"); type("Password again", "forest1")
        compose.onNodeWithText("Choose place…").assertIsNotEnabled()
    }

    @Test fun loadingAsksOnce() {
        compose.onNodeWithText("Load").performClick()
        type("Password", "forestwalk")
        compose.onNodeWithText("Choose file…").performClick()
        assertEquals(listOf<Pair<String, Any?>>("loadBackup" to "forestwalk"), calls)
    }
}
