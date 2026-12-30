package dev.cascade.launcher.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.Goal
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

/** One swipe on a task does one thing, once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TaskSwipeTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T> fake(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, args ->
        if (m.name in setOf("toggleGoal", "removeGoal")) calls += m.name + args.orEmpty().toList()
        if (m.name == "toggleGoal") goals = goals.mapIndexed { i, g -> if (i == args[0]) g.copy(done = !g.done) else g }
        if (m.name == "removeGoal") goals = goals.filterIndexed { i, _ -> i != args[0] }
        when (m.returnType) {
            Boolean::class.javaPrimitiveType -> false
            Int::class.javaPrimitiveType -> 0
            List::class.java -> emptyList<Any>()
            else -> null
        }
    } as T

    private var goals by mutableStateOf(listOf(Goal("First", false), Goal("Second", false), Goal("Third", false)))

    private fun show() {
        compose.setContent {
            LauncherContent(
                state = UiState(loaded = true, settings = LauncherSettings(goals = goals, goalsDate = todayIso(), showGoals = false)),
                query = "", onQueryChange = {}, loadIcon = { _, _, _ -> null },
                actions = fake<LauncherActions>(), edits = fake<LauncherEdits>(), widgets = fake<WidgetController>(),
                pagerState = rememberPagerState(initialPage = Pages.HOME) { Pages.COUNT }, overlay = Overlay.Tasks(), onOverlayChange = {}, battery = null,
                allAppsListState = LazyListState(), sceneTime = STILL_TIME,
            )
        }
        compose.waitForIdle()
    }

    @Test fun swipingRightTicksOffOnce() {
        show(); compose.onAllNodesWithText("Second").onLast().performTouchInput { swipeRight() }; compose.waitForIdle()
        assertEquals(listOf("toggleGoal[1]"), calls); assertEquals(listOf(false, true, false), goals.map { it.done })
    }
    @Test fun swipingLeftRemovesOneTask() {
        show(); compose.onAllNodesWithText("Second").onLast().performTouchInput { swipeLeft() }; compose.waitForIdle()
        assertEquals(listOf("removeGoal[1]"), calls); assertEquals(listOf("First", "Third"), goals.map { it.text })
    }
    @Test fun aTaskBroughtBackStaysAndCanBeSwipedAgain() {
        swipingLeftRemovesOneTask()
        goals = listOf(Goal("First", false), Goal("Second", false), Goal("Third", false)); compose.waitForIdle()
        assertEquals(3, goals.size)
        compose.onAllNodesWithText("Second").onLast().performTouchInput { swipeRight() }; compose.waitForIdle()
        assertEquals(listOf("removeGoal[1]", "toggleGoal[1]"), calls)
    }
}
