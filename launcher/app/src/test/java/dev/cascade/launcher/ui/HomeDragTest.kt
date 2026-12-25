package dev.cascade.launcher.ui

import android.content.ComponentName
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import dev.cascade.launcher.HomeItem
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.Folder
import dev.cascade.launcher.data.HomeLayout
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.scene.STILL_TIME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/** Hold a favorite and pull it somewhere else, with real finger movements. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeDragTest {
    @get:Rule val compose = createComposeRule()

    private var state by mutableStateOf(UiState())
    private val moves = mutableListOf<Pair<String, Int>>()
    private var launched = 0
    private var shade = 0

    private inline fun <reified T> fake(crossinline on: (String, Array<Any?>) -> Unit): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, args ->
            on(m.name, args ?: emptyArray())
            when (m.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                List::class.java, Any::class.java -> emptyList<Any>() // Any: suspend functions
                else -> null
            }
        } as T

    private fun app(i: Int) = HomeItem.App(AppEntry("p$i/.a@0", "App $i", ComponentName("p$i", ".a"), android.os.Process.myUserHandle(), false))

    private fun show(count: Int, layout: HomeLayout = HomeLayout.LIST, folderAt: Int? = null) {
        val items: List<HomeItem> = (1..count).map { if (it == folderAt) HomeItem.FolderItem(Folder("f", "App $it", listOf("x")), listOf(app(99).app)) else app(it) }
        state = UiState(loaded = true, settings = LauncherSettings(homeLayout = layout, showGoals = false), homeItems = items)
        compose.setContent {
            LauncherContent(
                state = state, query = "", onQueryChange = {}, loadIcon = { _, _, _ -> null },
                actions = fake<LauncherActions> { n, _ -> if (n == "launch") launched++; if (n == "openNotificationShade") shade++ },
                edits = fake<LauncherEdits> { n, a ->
                    if (n == "moveHomeItem") {
                        val key = a[0] as String; val by = a[1] as Int
                        moves += key to by
                        val now = state.homeItems.toMutableList()
                        val at = now.indexOfFirst { it.key == key }
                        state = state.copy(homeItems = now.apply { add(at + by, removeAt(at)) })
                    }
                },
                widgets = fake<WidgetController> { _, _ -> },
                pagerState = rememberPagerState(initialPage = Pages.HOME) { Pages.COUNT },
                overlay = null, onOverlayChange = {}, battery = null,
                allAppsListState = LazyListState(), sceneTime = STILL_TIME,
            )
        }
        compose.waitForIdle()
    }

    private fun center(name: String): Offset =
        compose.onAllNodesWithText(name).onFirst().fetchSemanticsNode().boundsInRoot.center

    /** The page itself, not the menu window that opens meanwhile. */
    private fun page() = compose.onAllNodes(androidx.compose.ui.test.isRoot()).onFirst()

    private fun hold(at: Offset) { compose.mainClock.autoAdvance = false; page().performTouchInput { down(at) }; compose.mainClock.advanceTimeBy(700) }
    private fun pull(from: Offset, to: Offset) = repeat(20) { i ->
        page().performTouchInput { moveTo(from + (to - from) * ((i + 1) / 20f)) }
        compose.mainClock.advanceTimeBy(16)
    }
    private fun letGo() { page().performTouchInput { up() }; compose.mainClock.autoAdvance = true; compose.waitForIdle() }

    private fun move(name: String, to: Offset) { val from = center(name); hold(from); pull(from, to); letGo() }
    private fun order() = state.homeItems.map { (it as? HomeItem.App)?.app?.label ?: "Folder" }

    @Test fun down() { show(5); move("App 1", center("App 3")); assertEquals(listOf("p1/.a@0" to 2), moves); assertEquals(listOf("App 2", "App 3", "App 1", "App 4", "App 5"), order()) }
    @Test fun up() { show(5); move("App 4", center("App 1")); assertEquals(listOf("p4/.a@0" to -3), moves) }
    @Test fun folder() { show(4, folderAt = 2); move("App 2", center("App 4")); assertEquals(listOf("folder:f" to 2), moves) }
    @Test fun grid() { show(8, HomeLayout.GRID); move("App 1", center("App 7")); assertEquals(listOf("p1/.a@0" to 6), moves) }
    @Test fun gridSideways() { show(8, HomeLayout.GRID); move("App 4", center("App 2")); assertEquals(listOf("p4/.a@0" to -2), moves) }

    @Test fun screenShowsTheNewOrder() {
        show(3); move("App 1", center("App 3"))
        assertTrue(center("App 1").y > center("App 3").y && center("App 3").y > center("App 2").y)
    }

    @Test fun backToTheOldPlaceChangesNothing() {
        show(4); val a = center("App 1"); val b = center("App 3")
        hold(a); pull(a, b); pull(b, a); letGo()
        assertEquals(emptyList<Any>(), moves)
    }

    @Test fun holdingOpensTheMenuAndPullingClosesIt() {
        show(4); val a = center("App 1")
        hold(a)
        assertEquals(1, compose.onAllNodes(isPopup()).fetchSemanticsNodes().size)
        pull(a, center("App 3")); letGo()
        assertEquals(0, compose.onAllNodes(isPopup()).fetchSemanticsNodes().size)
    }

    @Test fun holdingWithoutPullingMovesNothing() { show(4); hold(center("App 2")); letGo(); assertEquals(emptyList<Any>(), moves) }

    @Test fun scrollingAndTappingStayTheSame() {
        show(16)
        val a = center("App 3")
        page().performTouchInput { down(a); repeat(12) { moveBy(Offset(0f, -30f)); advanceEventTime(8) }; up() }
        compose.waitForIdle()
        assertTrue(center("App 3").y < a.y - 100)
        page().performTouchInput { down(center("App 5")); advanceEventTime(40); up() }
        compose.waitForIdle()
        assertEquals(1, launched); assertEquals(emptyList<Any>(), moves)
    }

    @Test fun pullingDownWhileMovingOpensNoNotifications() { show(16); val a = center("App 1"); move("App 1", a + Offset(0f, 900f)); assertEquals(0, shade); assertEquals(1, moves.size) }

    @Test fun atTheEdgeTheListScrollsAlong() {
        show(20); val a = center("App 2")
        val bottom = Offset(a.x, compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom - 90f)
        hold(a); pull(a, bottom); compose.mainClock.advanceTimeBy(6_000); letGo()
        assertEquals("p2/.a@0" to 18, moves.single())
    }
}
