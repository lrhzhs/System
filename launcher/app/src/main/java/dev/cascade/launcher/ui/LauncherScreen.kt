package dev.cascade.launcher.ui

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cascade.launcher.LauncherViewModel
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.NotificationMode
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.IconStyle
import dev.cascade.launcher.data.TextSize
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

interface LauncherActions {
    fun launch(app: AppEntry)
    fun launchPackage(packageName: String)
    fun openAppInfo(app: AppEntry)
    fun uninstall(app: AppEntry)
    fun webSearch(query: String)
    fun openClock()
    fun requestUnlockHidden()
    fun openNotificationAccess()
    fun requestPostNotifications()
    fun openAppNotificationSettings(packageName: String)
    fun pickDigestTime()
}

/** Edits the user can make from menus and settings. */
interface LauncherEdits {
    fun toggleFavorite(app: AppEntry)
    fun moveFavorite(app: AppEntry, delta: Int)
    fun setHidden(app: AppEntry, hidden: Boolean)
    fun lockHidden()
    fun moveWidget(id: Int, delta: Int)
    fun setWidgetHeight(id: Int, heightDp: Int)
    fun setNotificationMode(packageName: String, mode: NotificationMode)
    fun removeDigestTime(minuteOfDay: Int)
    fun clearDigest()
    fun dismissDigestItem(id: Long)
    fun dismissDigestApp(packageName: String)
    fun deliverDigestNow()
    fun startFocus(minutes: Int)
    fun stopFocus()
    fun setTheme(theme: AppTheme)
    fun setIconStyle(style: IconStyle)
    fun setTextSize(size: TextSize)
}

/** One widget another app offers. [info] is null only in tests. */
class WidgetProviderEntry(
    val key: String,
    val appLabel: String,
    val label: String,
    val widthDp: Int,
    val heightDp: Int,
    val info: AppWidgetProviderInfo?,
)

/** Hosting of other apps' widgets (implemented by MainActivity's AppWidgetHost). */
interface WidgetController {
    fun providers(): List<WidgetProviderEntry>
    fun add(entry: WidgetProviderEntry, quick: Boolean)
    fun remove(id: Int)
    fun createView(context: Context, id: Int): View?
    fun label(id: Int): String?
    fun defaultHeightDp(id: Int): Int
    fun resize(id: Int, widthDp: Int, heightDp: Int)
}

/** Full-screen layers on top of the pages. */
sealed interface Overlay {
    data object Settings : Overlay
    data class WidgetPicker(val quick: Boolean) : Overlay
    data object QuickWidget : Overlay
    data object Digest : Overlay
}

/** Swipe right from Home = Widgets (left page); swipe left from Home = All apps. */
object Pages {
    const val WIDGETS = 0
    const val HOME = 1
    const val ALL_APPS = 2
    const val COUNT = 3
}

@Composable
fun LauncherScreen(
    vm: LauncherViewModel,
    homeEvents: Flow<Unit>,
    actions: LauncherActions,
    widgets: WidgetController,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val digestRequested by vm.digestRequested.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = Pages.HOME) { Pages.COUNT }
    val allAppsList = rememberLazyListState()
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val edits = remember(vm) {
        object : LauncherEdits {
            override fun toggleFavorite(app: AppEntry) = vm.toggleFavorite(app)
            override fun moveFavorite(app: AppEntry, delta: Int) = vm.moveFavorite(app, delta)
            override fun setHidden(app: AppEntry, hidden: Boolean) = vm.setHidden(app, hidden)
            override fun lockHidden() = vm.lockHidden()
            override fun moveWidget(id: Int, delta: Int) = vm.moveWidget(id, delta)
            override fun setWidgetHeight(id: Int, heightDp: Int) = vm.setWidgetHeight(id, heightDp)
            override fun setNotificationMode(packageName: String, mode: NotificationMode) =
                vm.setNotificationMode(packageName, mode)
            override fun removeDigestTime(minuteOfDay: Int) = vm.removeDigestTime(minuteOfDay)
            override fun clearDigest() = vm.clearDigest()
            override fun dismissDigestItem(id: Long) = vm.dismissDigestItem(id)
            override fun dismissDigestApp(packageName: String) = vm.dismissDigestApp(packageName)
            override fun deliverDigestNow() = vm.deliverDigestNow()
            override fun startFocus(minutes: Int) = vm.startFocus(minutes)
            override fun stopFocus() = vm.stopFocus()
            override fun setTheme(theme: AppTheme) = vm.setTheme(theme)
            override fun setIconStyle(style: IconStyle) = vm.setIconStyle(style)
            override fun setTextSize(size: TextSize) = vm.setTextSize(size)
        }
    }

    LaunchedEffect(digestRequested) {
        if (digestRequested) {
            overlay = Overlay.Digest
            vm.consumeDigestRequest()
            pagerState.scrollToPage(Pages.HOME)
        }
    }

    LaunchedEffect(homeEvents) {
        homeEvents.collect {
            overlay = null
            vm.setQuery("")
            vm.lockHidden()
            focusManager.clearFocus()
            allAppsList.scrollToItem(0)
            pagerState.animateScrollToPage(Pages.HOME)
        }
    }

    // Registered after the activity's callback, so these win: Back closes the overlay,
    // then returns to the home page.
    BackHandler(enabled = overlay == null && pagerState.currentPage != Pages.HOME) {
        scope.launch { pagerState.animateScrollToPage(Pages.HOME) }
    }
    BackHandler(enabled = overlay != null) { overlay = null }

    LauncherContent(
        state = state,
        query = query,
        onQueryChange = vm::setQuery,
        loadIcon = vm::icon,
        actions = actions,
        edits = edits,
        widgets = widgets,
        pagerState = pagerState,
        overlay = overlay,
        onOverlayChange = { overlay = it },
        allAppsListState = allAppsList,
    )
}

/** Stateless UI: everything comes in as parameters (also used for screenshot tests). */
@Composable
fun LauncherContent(
    state: UiState,
    query: String,
    onQueryChange: (String) -> Unit,
    loadIcon: IconLoader,
    actions: LauncherActions,
    edits: LauncherEdits,
    widgets: WidgetController,
    pagerState: PagerState,
    overlay: Overlay?,
    onOverlayChange: (Overlay?) -> Unit,
    battery: BatteryInfo? = rememberBattery(),
    allAppsListState: LazyListState = rememberLazyListState(),
    initialActiveLetter: String? = null,
) {
    CascadeTheme(state.settings.theme, state.settings.iconStyle, state.settings.textSize) {
        LauncherLayers(
            state, query, onQueryChange, loadIcon, actions, edits, widgets, pagerState,
            overlay, onOverlayChange, battery, allAppsListState, initialActiveLetter,
        )
    }
}

@Composable
private fun LauncherLayers(
    state: UiState,
    query: String,
    onQueryChange: (String) -> Unit,
    loadIcon: IconLoader,
    actions: LauncherActions,
    edits: LauncherEdits,
    widgets: WidgetController,
    pagerState: PagerState,
    overlay: Overlay?,
    onOverlayChange: (Overlay?) -> Unit,
    battery: BatteryInfo?,
    allAppsListState: LazyListState,
    initialActiveLetter: String?,
) {
    val menuFor: (AppEntry, Int) -> AppMenu = { app, favIndex ->
        val isHidden = state.hiddenApps.any { it.key == app.key }
        AppMenu(
            isFavorite = app.key in state.favoriteKeys,
            isHidden = isHidden,
            onToggleFavorite = { edits.toggleFavorite(app) },
            onMoveUp = if (favIndex > 0) ({ edits.moveFavorite(app, -1) }) else null,
            onMoveDown = if (favIndex >= 0 && favIndex < state.favorites.lastIndex) ({ edits.moveFavorite(app, +1) }) else null,
            onToggleHidden = { edits.setHidden(app, !isHidden) },
            onAppInfo = { actions.openAppInfo(app) },
            // Uninstall via ACTION_DELETE only works for the current user's apps;
            // work-profile apps go through App info instead.
            onUninstall = if (!app.isWorkProfile) ({ actions.uninstall(app) }) else null,
        )
    }
    val openQuick = {
        onOverlayChange(if (state.settings.quickWidget != 0) Overlay.QuickWidget else Overlay.WidgetPicker(quick = true))
    }

    Box(
        Modifier
            .fillMaxSize()
            // Pure black: OLED pixels switch off completely, which saves battery.
            .background(Paper),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().systemBarsPadding(),
            beyondViewportPageCount = 1,
            key = { it },
        ) { page ->
            when (page) {
                Pages.WIDGETS -> WidgetsPage(
                    settings = state.settings,
                    widgets = widgets,
                    edits = edits,
                    onAdd = { onOverlayChange(Overlay.WidgetPicker(quick = false)) },
                )
                Pages.HOME -> HomePage(
                    state = state,
                    battery = battery,
                    loadIcon = loadIcon,
                    actions = actions,
                    menuFor = menuFor,
                    onOpenSettings = { onOverlayChange(Overlay.Settings) },
                    onOpenQuick = openQuick,
                    onChangeQuick = { onOverlayChange(Overlay.WidgetPicker(quick = true)) },
                    onOpenDigest = { onOverlayChange(Overlay.Digest) },
                    onStartFocus = edits::startFocus,
                    onStopFocus = edits::stopFocus,
                )
                else -> AllAppsPage(
                    state = state,
                    query = query,
                    onQueryChange = onQueryChange,
                    listState = allAppsListState,
                    loadIcon = loadIcon,
                    actions = actions,
                    menuFor = menuFor,
                    onLockHidden = edits::lockHidden,
                    onOpenSettings = { onOverlayChange(Overlay.Settings) },
                    initialActiveLetter = initialActiveLetter,
                )
            }
        }

        when (val o = overlay) {
            null -> Unit
            Overlay.Settings -> SettingsScreen(
                state = state,
                actions = actions,
                edits = edits,
                widgets = widgets,
                onChangeQuick = { onOverlayChange(Overlay.WidgetPicker(quick = true)) },
                onClose = { onOverlayChange(null) },
            )
            is Overlay.WidgetPicker -> WidgetPickerScreen(
                widgets = widgets,
                quick = o.quick,
                onClose = { onOverlayChange(null) },
            )
            Overlay.QuickWidget -> QuickWidgetPopup(
                id = state.settings.quickWidget,
                widgets = widgets,
                onChange = { onOverlayChange(Overlay.WidgetPicker(quick = true)) },
                onClose = { onOverlayChange(null) },
            )
            Overlay.Digest -> DigestSheet(
                digest = state.digest,
                actions = actions,
                edits = edits,
                onClear = { edits.clearDigest(); onOverlayChange(null) },
                onClose = { onOverlayChange(null) },
            )
        }
    }
}
