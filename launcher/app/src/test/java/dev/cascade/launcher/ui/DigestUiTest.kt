package dev.cascade.launcher.ui

import android.content.ComponentName
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.DigestData
import dev.cascade.launcher.data.DigestItem
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.scene.STILL_TIME
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Tapping and swiping in the summary, on the home card and in the window. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DigestUiTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private var exact = true
    private var overlay by mutableStateOf<Overlay?>(null)

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> fake(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, args ->
        if (m.name in setOf("openNotification", "dismissDigestItems", "dismissDigestApp")) calls += m.name + args.orEmpty().toList()
        when (m.returnType) {
            Boolean::class.javaPrimitiveType -> exact
            Int::class.javaPrimitiveType -> 0
            List::class.java -> emptyList<Any>()
            else -> null
        }
    } as T

    private val chat = AppEntry("chat/.a@0", "Chat", ComponentName("chat", ".a"), android.os.Process.myUserHandle(), false)
    private fun msg(id: Long, who: String, text: String) = DigestItem(id, "chat", "Chat", who, text, id, "key-$who", who)

    private fun show(settings: LauncherSettings = LauncherSettings(), window: Boolean = false, usage: Map<String, Long> = emptyMap()) {
        overlay = if (window) Overlay.Digest else null
        val digest = DigestData(delivered = listOf(msg(1, "Anna", "Hi"), msg(2, "Anna", "Tonight?"), msg(3, "Leo", "Match?")), deliveredAt = 4)
        val hidden = chat.key in settings.hidden
        compose.setContent {
            LauncherContent(
                state = UiState(loaded = true, settings = settings, apps = if (hidden) emptyList() else listOf(chat), digest = digest, usage = usage),
                query = "", onQueryChange = {}, loadIcon = { _, _, _ -> null },
                actions = fake<LauncherActions>(), edits = fake<LauncherEdits>(), widgets = fake<WidgetController>(),
                pagerState = rememberPagerState(initialPage = Pages.HOME) { Pages.COUNT }, overlay = overlay, onOverlayChange = { overlay = it }, battery = null,
                allAppsListState = LazyListState(), sceneTime = STILL_TIME,
            )
        }
        compose.waitForIdle()
    }

    @Test fun tappingAChatOnTheCardOpensItAndTakesItOut() {
        show(); compose.onNodeWithText("Anna").performClick(); compose.waitForIdle()
        assertEquals(listOf("openNotification[chat, key-Anna]", "dismissDigestItems[[1, 2]]"), calls)
    }
    @Test fun ifOnlyTheAppOpensTheMessagesStay() {
        exact = false
        show(); compose.onNodeWithText("Leo").performClick(); compose.waitForIdle()
        assertEquals(listOf("openNotification[chat, key-Leo]"), calls)
    }
    @Test fun aUsedUpDailyLimitAlsoHoldsHere() {
        show(LauncherSettings(usageLimits = mapOf("chat" to 10)), usage = mapOf("chat" to 20 * 60_000L))
        compose.onNodeWithText("Anna").performClick(); compose.waitForIdle()
        assertEquals(emptyList<String>(), calls); assertEquals(Overlay.LimitReached(chat), overlay)
    }
    @Test fun messagesOfHiddenAppsAreNotReadableOnHome() {
        show(LauncherSettings(hidden = setOf(chat.key))); compose.onAllNodesWithText("Anna").assertCountEquals(0)
    }
    @Test fun switchedOffThereIsNothingToReadAlong() {
        show(LauncherSettings(digestCard = false)); compose.onAllNodesWithText("Anna").assertCountEquals(0)
    }
    @Test fun swipingAChatInTheWindowClearsOnlyThatChat() {
        show(LauncherSettings(digestCard = false), window = true)
        compose.onNodeWithText("Leo").performTouchInput { swipeLeft() }; compose.waitForIdle()
        assertEquals(listOf("dismissDigestItems[[3]]"), calls)
    }
    @Test fun swipingTheAppClearsAllOfIt() {
        show(LauncherSettings(digestCard = false), window = true)
        compose.onAllNodesWithText("Chat")[1].performTouchInput { swipeLeft() }; compose.waitForIdle()
        assertEquals(listOf("dismissDigestApp[chat]"), calls)
    }
}
