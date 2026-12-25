package dev.cascade.launcher.ui

import android.content.ComponentName
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import dev.cascade.launcher.HomeItem
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.scene.STILL_TIME
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/** Real finger movements on the home page: does pulling down open the notifications? */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeGestureTest {
    @get:Rule val compose = createComposeRule()

    private var opened = 0

    private inline fun <reified T> fake(crossinline on: (String) -> Unit = {}): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, _ ->
            on(m.name)
            when (m.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                List::class.java -> emptyList<Any>()
                else -> null
            }
        } as T

    /** Enough favorites that the page scrolls, like on a phone in daily use. */
    private val long = (1..16).map { i ->
        AppEntry("p$i/.a@0", "App $i", ComponentName("p$i", ".a"), android.os.Process.myUserHandle(), false)
    }.let { UiState(settings = LauncherSettings(), apps = it, homeItems = it.map { a -> HomeItem.App(a) }) }

    private fun show(state: UiState = UiState(settings = LauncherSettings()), page: Int = Pages.HOME) {
        compose.mainClock.autoAdvance = true
        compose.setContent {
            LauncherContent(
                state = state, query = "", onQueryChange = {}, loadIcon = { _, _, _ -> null },
                actions = fake<LauncherActions> { if (it == "openNotificationShade") opened++ },
                edits = fake<LauncherEdits>(), widgets = fake<WidgetController>(),
                pagerState = rememberPagerState(initialPage = page) { Pages.COUNT },
                overlay = null, onOverlayChange = {}, battery = null,
                allAppsListState = LazyListState(), sceneTime = STILL_TIME,
            )
        }
    }

    private fun drag(fromY: Float, vararg steps: Float) = compose.onRoot().performTouchInput {
        down(Offset(centerX, height * fromY))
        for (s in steps) repeat(12) { moveBy(Offset(0f, height * s / 12)) ; advanceEventTime(8) }
        up()
    }

    @Test fun pullFromTheMiddle() { show(); drag(0.5f, 0.3f); assertEquals(1, opened) }
    @Test fun pullFromJustBelowTheStatusBar() { show(); drag(0.04f, 0.3f); assertEquals(1, opened) }
    @Test fun pullOverTheClock() { show(); drag(0.12f, 0.3f); assertEquals(1, opened) }
    @Test fun twice() { show(); drag(0.5f, 0.3f); drag(0.5f, 0.3f); assertEquals(2, opened) }
    @Test fun aSmallWobbleUpFirst() { show(); drag(0.5f, -0.04f, 0.35f); assertEquals(1, opened) }

    // A page that scrolls.
    @Test fun longPagePull() { show(long); drag(0.5f, 0.3f); assertEquals(1, opened) }
    @Test fun longPageWobbleUpFirst() { show(long); drag(0.5f, -0.04f, 0.35f); assertEquals(1, opened) }
    @Test fun longPageSlowPull() { show(long); drag(0.5f, 0.05f, 0.05f, 0.05f, 0.05f); assertEquals(1, opened) }
    @Test fun longPageScrolledDownABit() { show(long); drag(0.6f, -0.08f); compose.waitForIdle(); drag(0.4f, 0.4f); assertEquals(1, opened) }
    @Test fun longPageFromTheTopEdgeAfterScrolling() { show(long); drag(0.8f, -0.3f); compose.waitForIdle(); drag(0.05f, 0.5f); assertEquals(1, opened) }
    @Test fun scrollingBackUpOpensNothing() { show(long); drag(0.8f, -0.3f); compose.waitForIdle(); drag(0.4f, 0.2f); assertEquals(0, opened) }
    @Test fun allAppsPage() { show(long, Pages.ALL_APPS); drag(0.3f, 0.3f); assertEquals(1, opened) }
    @Test fun widgetsPage() { show(long, Pages.WIDGETS); drag(0.3f, 0.3f); assertEquals(1, opened) }

    // Other movements stay what they are.
    @Test fun scrollingUpFromTheTopEdgeOpensNothing() { show(long); drag(0.06f, -0.05f); assertEquals(0, opened) }
    @Test fun aTinyPullOpensNothing() { show(long); drag(0.5f, 0.04f); assertEquals(0, opened) }
    @Test fun swipingPagesOpensNothing() {
        show(long)
        compose.onRoot().performTouchInput {
            down(center)
            repeat(12) { moveBy(Offset(-width * 0.05f, height * 0.01f)); advanceEventTime(8) }
            up()
        }
        assertEquals(0, opened)
    }
}
