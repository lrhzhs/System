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

/** Touching a letter on home brings the app list, already at that letter. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeRailTest {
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

    private val list = LazyListState()
    private lateinit var pager: androidx.compose.foundation.pager.PagerState
    private var launched = 0

    private val apps = ('A'..'Z').flatMap { l -> (1..3).map { i ->
        AppEntry("$l$i/.a@0", "$l app $i", ComponentName("$l$i", ".a"), android.os.Process.myUserHandle(), false)
    } }

    private fun show(settings: LauncherSettings = LauncherSettings()) {
        compose.setContent {
            pager = rememberPagerState(initialPage = Pages.HOME) { Pages.COUNT }
            LauncherContent(
                state = UiState(loaded = true, settings = settings, apps = apps, homeItems = apps.take(12).map { HomeItem.App(it) }),
                query = "", onQueryChange = {}, loadIcon = { _, _, _ -> null },
                actions = fake<LauncherActions> { if (it == "launch") launched++; if (it == "openNotificationShade") opened++ },
                edits = fake<LauncherEdits>(), widgets = fake<WidgetController>(),
                pagerState = pager, overlay = null, onOverlayChange = {}, battery = null,
                allAppsListState = list, sceneTime = STILL_TIME,
            )
        }
        compose.waitForIdle()
    }

    private fun slide(x: Float, from: Float, to: Float) {
        compose.onRoot().performTouchInput {
            down(Offset(width * x, height * from))
            repeat(20) { moveBy(Offset(0f, height * (to - from) / 20)); advanceEventTime(16) }
            up()
        }
        compose.waitForIdle()
    }
    private fun topLetter() = apps[list.firstVisibleItemIndex - 1].letter

    @Test fun slidingDownTheLettersOpensTheListThere() {
        show(); slide(0.97f, 0.3f, 0.6f)
        assertEquals(Pages.ALL_APPS, pager.currentPage)
        org.junit.Assert.assertTrue(topLetter(), topLetter() in "M".."T")
        assertEquals(0, opened); assertEquals(0, launched)
    }
    @Test fun alsoOnTheLeft() { show(LauncherSettings(railLeft = true)); slide(0.03f, 0.3f, 0.5f); assertEquals(Pages.ALL_APPS, pager.currentPage) }
    @Test fun switchedOffHomeStaysHome() { show(LauncherSettings(railOnHome = false)); slide(0.97f, 0.5f, 0.3f); assertEquals(Pages.HOME, pager.currentPage) }
    @Test fun pullingDownBesideItStillOpensNotifications() { show(); slide(0.5f, 0.05f, 0.4f); assertEquals(1, opened); assertEquals(Pages.HOME, pager.currentPage) }
    @Test fun swipingPagesStillWorks() {
        show()
        compose.onRoot().performTouchInput { down(center); repeat(12) { moveBy(Offset(-width * 0.06f, 0f)); advanceEventTime(8) }; up() }
        compose.waitForIdle(); assertEquals(Pages.ALL_APPS, pager.currentPage)
    }
}
