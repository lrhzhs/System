package dev.cascade.launcher.ui

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cascade.launcher.HomeItem
import dev.cascade.launcher.LauncherViewModel
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.AppShortcut
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.FocusPreset
import dev.cascade.launcher.data.Goal
import dev.cascade.launcher.data.Habit
import dev.cascade.launcher.data.HomeGesture
import dev.cascade.launcher.data.IconStyle
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.data.NotificationMode
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.TextSize
import dev.cascade.launcher.data.WidgetSlot
import dev.cascade.launcher.data.nextLook
import dev.cascade.launcher.scene.SceneBackground
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

interface LauncherActions {
    fun launch(app: AppEntry)
    fun launchPackage(packageName: String)
    /** Opens what the notification [key] led to (true), or else the app itself (false). */
    fun openNotification(packageName: String, key: String): Boolean
    fun openAppInfo(app: AppEntry)
    fun uninstall(app: AppEntry)
    fun webSearch(query: String)
    fun openClock()
    fun requestUnlockHidden()
    fun openNotificationAccess()
    fun requestPostNotifications()
    fun openAppNotificationSettings(packageName: String)
    fun pickDigestTime()
    fun setLiveWallpaper()
    fun requestDefaultHome()
    fun openNotificationShade()
    suspend fun shortcuts(app: AppEntry): List<AppShortcut>
    fun launchShortcut(app: AppEntry, shortcut: AppShortcut)
    fun openUsageAccess()
    /** Asks where to, then writes all settings into a file locked with [password]. */
    fun saveBackup(password: String)
    fun loadBackup(password: String)
}

/** Edits the user can make from menus and settings. */
interface LauncherEdits {
    fun toggleFavorite(app: AppEntry)
    /** Moves an app or folder on home ([key] = app key or "folder:<id>"). */
    fun moveHomeItem(key: String, delta: Int)
    fun saveFolder(id: String?, name: String, apps: List<String>)
    fun addToFolder(id: String, appKey: String)
    fun deleteFolder(id: String)
    fun setHidden(app: AppEntry, hidden: Boolean)
    fun lockHidden()
    fun moveWidget(id: Int, delta: Int)
    fun setWidgetHeight(id: Int, heightDp: Int)
    fun setNotificationMode(packageName: String, mode: NotificationMode)
    fun removeDigestTime(minuteOfDay: Int)
    fun clearDigest()
    fun dismissDigestItems(ids: Set<Long>)
    fun dismissDigestApp(packageName: String)
    fun deliverDigestNow()
    fun startFocus(minutes: Int)
    fun stopFocus()
    /** Any change to the look; the rules are in data/Looks.kt. */
    fun change(transform: (LauncherSettings) -> LauncherSettings)
    fun setScene(scene: Scene)
    fun setAnimateScene(animate: Boolean)
    fun addGoal(text: String, frog: Boolean)
    fun toggleGoal(index: Int)
    fun removeGoal(index: Int)
    fun editGoal(index: Int, text: String)
    /** This task becomes the frog; the old frog an important task. */
    fun makeFrog(index: Int)
    /** Today → "Später". */
    fun postponeGoal(index: Int)
    /** Undo of [removeGoal]. */
    fun restoreGoal(index: Int, goal: Goal)
    fun editInbox(index: Int, text: String)
    fun restoreInbox(index: Int, text: String)
    fun addHabit(name: String)
    fun toggleHabit(id: String)
    fun removeHabit(id: String)
    fun restoreHabit(index: Int, habit: Habit)
    fun setSceneDaylight(on: Boolean)
    fun setNotificationDots(on: Boolean)
    fun setShowGoals(show: Boolean)
    fun setRailLeft(left: Boolean)
    fun setSceneAccent(on: Boolean)
    fun toggleMindful(packageName: String)
    fun recordResisted()
    fun setUsageLimit(packageName: String, minutes: Int)
    fun addExtraMinutes(packageName: String, minutes: Int)

    // 3.0 productivity
    /** Focus session for [task]; [preset] null = the length chosen in settings. */
    fun startFocusSession(task: String, preset: FocusPreset?)
    fun pauseFocusSession()
    fun resumeFocusSession()
    fun stopFocusSession()
    fun setFocusPreset(preset: FocusPreset)
    fun setFocusRounds(rounds: Int)
    fun setScreenGoal(minutes: Int)
    fun setWindDown(start: Int, end: Int)
    fun setEveningReview(on: Boolean)
    /** Search text → next free Today slot, else "Später". */
    fun captureTask(text: String)
    fun addToInbox(text: String)
    fun removeInbox(index: Int)
    fun promoteInbox(index: Int, frog: Boolean)
    fun addPlan(text: String, frog: Boolean)
    fun removePlan(index: Int)
    fun carryOverUndone()
}

/** One widget another app offers. [info] is null only in tests. */
class WidgetProviderEntry(
    val key: String,
    val appLabel: String,
    val label: String,
    val widthDp: Int,
    val heightDp: Int,
    val info: AppWidgetProviderInfo?,
    /** Has its own setup screen (e.g. choose a list or "only important"). */
    val configurable: Boolean = false,
)

/** Hosting of other apps' widgets (implemented by MainActivity's AppWidgetHost). */
interface WidgetController {
    fun providers(): List<WidgetProviderEntry>
    fun add(entry: WidgetProviderEntry, slot: WidgetSlot)
    fun remove(id: Int)
    fun createView(context: Context, id: Int): View?
    fun label(id: Int): String?
    fun defaultHeightDp(id: Int): Int
    fun resize(id: Int, widthDp: Int, heightDp: Int)
    /** Whether the widget has a setup screen that can be opened again. */
    fun canConfigure(id: Int): Boolean
    /** Opens the widget's own setup screen again (e.g. to filter to important tasks). */
    fun configure(id: Int)
}

/** Full-screen layers on top of the pages. */
sealed interface Overlay {
    data class Settings(val page: SettingsPage? = null) : Overlay
    data class WidgetPicker(val slot: WidgetSlot) : Overlay
    data object QuickWidget : Overlay
    data object Digest : Overlay
    /** Breathing pause before a "mindful" app opens. */
    data class Mindful(val app: AppEntry) : Overlay
    /** Screen time today and daily limits; [focus] scrolls to / opens one app's limit. */
    data class Usage(val focus: String? = null) : Overlay
    /** An opened folder ("box") on the home screen. */
    data class Folder(val id: String) : Overlay
    /** Create ([id] null, starting with [initialApp]) or edit a folder. */
    data class FolderEdit(val id: String?, val initialApp: String? = null) : Overlay
    /** The app's daily limit is used up. */
    data class LimitReached(val app: AppEntry) : Overlay
    /** A distracting app during a focus phase. */
    data class FocusBlock(val app: AppEntry) : Overlay
    /** "Tagesrückblick" with "Morgen planen". */
    data object Review : Overlay
    /** "Aufgaben": today, routines and "Später"; [later] opens it at the later list. */
    data class Tasks(val later: Boolean = false) : Overlay
    /** Own name and icon for an app. */
    data class AppEdit(val key: String) : Overlay
    /** The steps that make Cascade the theme of the whole phone. */
    data object Setup : Overlay
}

/** Shown as a window ([FullScreenOverlay]); the others are popups or full-screen pauses. */
internal val Overlay?.isSheet: Boolean
    get() = when (this) {
        is Overlay.Settings, is Overlay.WidgetPicker, Overlay.Digest, is Overlay.Usage,
        is Overlay.FolderEdit, Overlay.Review, is Overlay.Tasks, is Overlay.AppEdit, Overlay.Setup -> true
        else -> false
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
    // Start-up measurement: the launcher is usable once the app list is there.
    val appsReady = state.apps.isNotEmpty()
    LaunchedEffect(appsReady) { if (appsReady) dev.cascade.launcher.perf.PerfMonitor.onAppsLoaded() }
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
            override fun moveHomeItem(key: String, delta: Int) = vm.moveHomeItem(key, delta)
            override fun saveFolder(id: String?, name: String, apps: List<String>) = vm.saveFolder(id, name, apps)
            override fun addToFolder(id: String, appKey: String) = vm.addToFolder(id, appKey)
            override fun deleteFolder(id: String) = vm.deleteFolder(id)
            override fun setHidden(app: AppEntry, hidden: Boolean) = vm.setHidden(app, hidden)
            override fun lockHidden() = vm.lockHidden()
            override fun moveWidget(id: Int, delta: Int) = vm.moveWidget(id, delta)
            override fun setWidgetHeight(id: Int, heightDp: Int) = vm.setWidgetHeight(id, heightDp)
            override fun setNotificationMode(packageName: String, mode: NotificationMode) =
                vm.setNotificationMode(packageName, mode)
            override fun removeDigestTime(minuteOfDay: Int) = vm.removeDigestTime(minuteOfDay)
            override fun clearDigest() = vm.clearDigest()
            override fun dismissDigestItems(ids: Set<Long>) = vm.dismissDigestItems(ids)
            override fun dismissDigestApp(packageName: String) = vm.dismissDigestApp(packageName)
            override fun deliverDigestNow() = vm.deliverDigestNow()
            override fun startFocus(minutes: Int) = vm.startFocus(minutes)
            override fun stopFocus() = vm.stopFocus()
            override fun change(transform: (LauncherSettings) -> LauncherSettings) = vm.change(transform)
            override fun setScene(scene: Scene) = vm.setScene(scene)
            override fun setAnimateScene(animate: Boolean) = vm.setAnimateScene(animate)
            override fun addGoal(text: String, frog: Boolean) = vm.addGoal(text, frog)
            override fun toggleGoal(index: Int) = vm.toggleGoal(index)
            override fun removeGoal(index: Int) = vm.removeGoal(index)
            override fun editGoal(index: Int, text: String) = vm.editGoal(index, text)
            override fun makeFrog(index: Int) = vm.makeFrog(index)
            override fun postponeGoal(index: Int) = vm.postponeGoal(index)
            override fun restoreGoal(index: Int, goal: Goal) = vm.restoreGoal(index, goal)
            override fun editInbox(index: Int, text: String) = vm.editInbox(index, text)
            override fun restoreInbox(index: Int, text: String) = vm.restoreInbox(index, text)
            override fun addHabit(name: String) = vm.addHabit(name)
            override fun toggleHabit(id: String) = vm.toggleHabit(id)
            override fun removeHabit(id: String) = vm.removeHabit(id)
            override fun restoreHabit(index: Int, habit: Habit) = vm.restoreHabit(index, habit)
            override fun setSceneDaylight(on: Boolean) = vm.setSceneDaylight(on)
            override fun setNotificationDots(on: Boolean) = vm.setNotificationDots(on)
            override fun setShowGoals(show: Boolean) = vm.setShowGoals(show)
            override fun setRailLeft(left: Boolean) = vm.setRailLeft(left)
            override fun setSceneAccent(on: Boolean) = vm.setSceneAccent(on)
            override fun toggleMindful(packageName: String) = vm.toggleMindful(packageName)
            override fun recordResisted() = vm.recordResisted()
            override fun setUsageLimit(packageName: String, minutes: Int) = vm.setUsageLimit(packageName, minutes)
            override fun addExtraMinutes(packageName: String, minutes: Int) = vm.addExtraMinutes(packageName, minutes)
            override fun startFocusSession(task: String, preset: FocusPreset?) = vm.startFocusSession(task, preset)
            override fun pauseFocusSession() = vm.pauseFocusSession()
            override fun resumeFocusSession() = vm.resumeFocusSession()
            override fun stopFocusSession() = vm.stopFocusSession()
            override fun setFocusPreset(preset: FocusPreset) = vm.setFocusPreset(preset)
            override fun setFocusRounds(rounds: Int) = vm.setFocusRounds(rounds)
            override fun setScreenGoal(minutes: Int) = vm.setScreenGoal(minutes)
            override fun setWindDown(start: Int, end: Int) = vm.setWindDown(start, end)
            override fun setEveningReview(on: Boolean) = vm.setEveningReview(on)
            override fun captureTask(text: String) = vm.captureTask(text)
            override fun addToInbox(text: String) = vm.addToInbox(text)
            override fun removeInbox(index: Int) = vm.removeInbox(index)
            override fun promoteInbox(index: Int, frog: Boolean) = vm.promoteInbox(index, frog)
            override fun addPlan(text: String, frog: Boolean) = vm.addPlan(text, frog)
            override fun removePlan(index: Int) = vm.removePlan(index)
            override fun carryOverUndone() = vm.carryOverUndone()
        }
    }

    // Fresh numbers whenever the screen-time page opens.
    LaunchedEffect(overlay) {
        if (overlay is Overlay.Usage || overlay is Overlay.Review) vm.refreshUsage(withHistory = true)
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

    AutoLook(vm)
    CompositionLocalProvider(LocalIconPeek provides vm::cachedIcon) {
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
}

/** Looks at the clock once a minute; its own composable, so nothing else recomposes. */
@Composable
private fun AutoLook(vm: LauncherViewModel) {
    val minute = rememberMinuteOfDay()
    LaunchedEffect(minute) { vm.checkAutoLook() }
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
    sceneTime: Float? = null,
) {
    val s = state.settings
    CascadeTheme(s.theme, s.scene, s.iconStyle, s.iconShape, s.font, s.textSize, s.sceneAccent) {
        LauncherLayers(
            state, query, onQueryChange, loadIcon, actions, edits, widgets, pagerState,
            overlay, onOverlayChange, battery, allAppsListState, initialActiveLetter, sceneTime,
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
    sceneTime: Float?,
) {
    val mindfulApps = state.settings.mindfulApps
    val today = todayIso()
    val clock = LocalClock.current
    val scope = rememberCoroutineScope()
    // Apps whose daily limit is used up show the limit screen; during focus, distracting apps
    // (with a limit or a pause) show the focus reminder; apps marked "pause before opening" —
    // and, during wind-down, every distracting app — go through the breathing overlay first.
    // Reads the state when tapped; so it never has to be made anew and rows stay as they are.
    val latest by rememberUpdatedState(state)
    val gated = remember(actions, today, clock) {
        object : LauncherActions by actions {
            override fun launch(app: AppEntry) {
                val state = latest
                val pkg = app.component.packageName
                val s = state.settings
                val now = clock()
                val distracting = pkg in s.mindfulApps || pkg in s.usageLimits
                val minute = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
                when {
                    state.minutesLeft(pkg, today) == 0 -> onOverlayChange(Overlay.LimitReached(app))
                    distracting && s.focusActive(now) -> onOverlayChange(Overlay.FocusBlock(app))
                    pkg in s.mindfulApps || (distracting && s.windDownAt(minute)) -> onOverlayChange(Overlay.Mindful(app))
                    else -> actions.launch(app)
                }
            }

            /** A shortcut into an app that is blocked right now meets the same screen as the app. */
            override fun launchShortcut(app: AppEntry, shortcut: AppShortcut) {
                val state = latest
                val pkg = app.component.packageName
                if (state.opensFreely(pkg)) actions.launchShortcut(app, shortcut) else launch(app)
            }

            /** The same for a chat in the summary: a limit is a limit. */
            override fun openNotification(packageName: String, key: String): Boolean {
                val state = latest
                val app = (state.apps + state.hiddenApps).firstOrNull { it.component.packageName == packageName }
                if (app == null || state.opensFreely(packageName)) return actions.openNotification(packageName, key)
                launch(app)
                return false
            }

            private fun UiState.opensFreely(pkg: String) = minutesLeft(pkg, today) != 0 && pkg !in settings.mindfulApps &&
                !(pkg in settings.usageLimits && settings.focusActive(clock()))
        }
    }
    val minLeftText = stringResource(R.string.usage_left)
    val limitDoneText = stringResource(R.string.usage_limit_done)
    // Only what a row or its menu really shows: a new minute of screen time or a ticked-off task
    // must not make every visible row look "changed".
    val hiddenKeys = remember(state.hiddenApps) { state.hiddenApps.mapTo(HashSet()) { it.key } }
    val minutesLeft = state.settings.usageLimits.keys.associateWith { state.minutesLeft(it, today) }
    val lastHomeIndex = state.homeItems.lastIndex
    val folders = state.settings.folders
    val menuFor: (AppEntry, Int) -> AppMenu = remember(
        hiddenKeys, state.favoriteKeys, lastHomeIndex, folders, minutesLeft, state.dots,
        actions, gated, edits, onOverlayChange, mindfulApps, minLeftText, limitDoneText,
    ) { { app: AppEntry, favIndex: Int ->
        val isHidden = app.key in hiddenKeys
        val left = minutesLeft[app.component.packageName]
        AppMenu(
            isFavorite = app.key in state.favoriteKeys,
            isHidden = isHidden,
            onToggleFavorite = { edits.toggleFavorite(app) },
            onMoveUp = if (favIndex > 0) ({ edits.moveHomeItem(app.key, -1) }) else null,
            onMoveDown = if (favIndex >= 0 && favIndex < lastHomeIndex) ({ edits.moveHomeItem(app.key, +1) }) else null,
            onToggleHidden = { edits.setHidden(app, !isHidden) },
            onAppInfo = { actions.openAppInfo(app) },
            // Uninstall via ACTION_DELETE only works for the current user's apps;
            // work-profile apps go through App info instead.
            onUninstall = if (!app.isWorkProfile) ({ actions.uninstall(app) }) else null,
            isMindful = app.component.packageName in mindfulApps,
            onToggleMindful = { edits.toggleMindful(app.component.packageName) },
            folders = folders.filter { app.key !in it.apps }.map { it.id to it.name },
            onAddToFolder = { id ->
                if (id == null) onOverlayChange(Overlay.FolderEdit(null, app.key)) else edits.addToFolder(id, app.key)
            },
            onCustomize = { onOverlayChange(Overlay.AppEdit(app.key)) },
            shortcuts = { actions.shortcuts(app) },
            onShortcut = { gated.launchShortcut(app, it) },
            onSetLimit = { onOverlayChange(Overlay.Usage(focus = app.component.packageName)) },
            note = left?.let { if (it == 0) limitDoneText else minLeftText.format(it) },
            dot = app.component.packageName in state.dots,
            noteWarning = left != null && left <= 5,
        )
    } }
    val openQuick = {
        onOverlayChange(if (state.settings.quickWidget != 0) Overlay.QuickWidget else Overlay.WidgetPicker(WidgetSlot.QUICK))
    }

    val scene = state.settings.scene
    // -1 (widgets) .. 0 (home) .. +1 (all apps), follows the finger while swiping.
    val pageOffset = { (pagerState.currentPage - Pages.HOME) + pagerState.currentPageOffsetFraction }
    // Under any layer the picture holds still: nobody watches it, and blurring a moving one costs.
    val sceneCovered = overlay != null
    // A window pushes the home screen back a little; a popup puts it out of focus.
    val canBlur = canBlurBehind()
    val sheetDrag = remember { mutableFloatStateOf(0f) }
    val behindSheet = animateFloatAsState(
        if (overlay.isSheet) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 380f), label = "behindSheet",
    )
    val behindPopup = animateFloatAsState(if (overlay != null && !overlay.isSheet) 1f else 0f, tween(260), label = "behindPopup")

    // Home items stagger in when the home page comes back into view (swiping back, or
    // returning from an app with the Home button).
    // The state object itself is handed down; only the items that fade in read its value, so a
    // new signal no longer recomposes the whole screen.
    val entrance = remember { mutableStateOf(EntranceSignal(SystemClock.uptimeMillis())) }
    fun signalEntrance() {
        val now = SystemClock.uptimeMillis()
        if (now - entrance.value.at > 600) entrance.value = EntranceSignal(now)
    }
    LaunchedEffect(pagerState) {
        var last = pagerState.settledPage
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (page == Pages.HOME && last != Pages.HOME) signalEntrance()
            last = page
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (pagerState.currentPage == Pages.HOME) signalEntrance()
    }
    val folderOrigins = remember { FolderOrigins() }
    // Counts up when a gesture asks for the search field.
    var searchRequests by remember { mutableIntStateOf(0) }
    val onGesture: (HomeGesture) -> Unit = { gesture ->
        when (gesture) {
            HomeGesture.NONE -> Unit
            HomeGesture.NOTIFICATIONS -> actions.openNotificationShade()
            HomeGesture.TASKS -> onOverlayChange(Overlay.Tasks())
            HomeGesture.NEXT_LOOK -> edits.change { it.nextLook() }
            HomeGesture.SEARCH -> {
                searchRequests++
                scope.launch { pagerState.animateScrollToPage(Pages.ALL_APPS) }
            }
        }
    }

    CompositionLocalProvider(LocalEntrance provides entrance, LocalFolderOrigins provides folderOrigins, LocalSheetDrag provides sheetDrag, LocalIconLoader provides loadIcon) {
    Box(
        Modifier
            .fillMaxSize()
            // Pure black: OLED pixels switch off completely, which saves battery.
            .background(Paper),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val b = behindSheet.value * (1f - sheetDrag.floatValue)
                    if (b > 0.001f) {
                        val s = 1f - 0.075f * b
                        scaleX = s
                        scaleY = s
                        translationY = -size.height * 0.026f * b
                        shape = RoundedCornerShape(36.dp * b)
                        clip = true
                    }
                    val blur = behindPopup.value * 24.dp.toPx()
                    if (canBlur && blur > 1f) {
                        renderEffect = BlurEffect(blur, blur, TileMode.Clamp)
                    }
                }
                .drawWithContent {
                    drawContent()
                    val b = behindSheet.value * (1f - sheetDrag.floatValue)
                    if (b > 0.001f) drawRect(Color.Black.copy(alpha = 0.5f * b))
                },
        ) {
        if (scene != Scene.NONE) {
            SceneBackground(
                scene = scene,
                animate = state.settings.animateScene && !sceneCovered,
                parallax = pageOffset,
                fixedTime = sceneTime,
                daylight = state.settings.sceneDaylight,
                tilt = state.settings.tiltScene,
            )
            // The side pages are busier (lists, widgets): dim the scene there.
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val a = (abs(pageOffset()) * 0.5f).coerceIn(0f, 0.5f)
                    drawRect(Color.Black.copy(alpha = a))
                },
            )
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().pullGesture { onGesture(state.settings.swipeDown) }.systemBarsPadding(),
            beyondViewportPageCount = 1,
            key = { it },
            // A short flick is enough to change page; settles quickly without bouncing.
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                snapPositionalThreshold = 0.35f,
                snapAnimationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f),
            ),
        ) { page ->
            when (page) {
                Pages.WIDGETS -> WidgetsPage(
                    settings = state.settings,
                    widgets = widgets,
                    edits = edits,
                    onAdd = { onOverlayChange(Overlay.WidgetPicker(WidgetSlot.PAGE)) },
                )
                Pages.HOME -> HomePage(
                    state = state,
                    battery = battery,
                    loadIcon = loadIcon,
                    actions = gated,
                    edits = edits,
                    widgets = widgets,
                    onPickTodayWidget = { onOverlayChange(Overlay.WidgetPicker(WidgetSlot.TODAY)) },
                    onOpenUsage = { onOverlayChange(Overlay.Usage()) },
                    onOpenFolder = { onOverlayChange(Overlay.Folder(it)) },
                    onEditFolder = { onOverlayChange(Overlay.FolderEdit(it)) },
                    menuFor = menuFor,
                    onOpenSettings = { onOverlayChange(Overlay.Settings()) },
                    onOpenQuick = openQuick,
                    onChangeQuick = { onOverlayChange(Overlay.WidgetPicker(WidgetSlot.QUICK)) },
                    onOpenDigest = { onOverlayChange(Overlay.Digest) },
                    onOpen = onOverlayChange,
                    onGesture = onGesture,
                )
                else -> AllAppsPage(
                    state = state,
                    query = query,
                    onQueryChange = onQueryChange,
                    listState = allAppsListState,
                    loadIcon = loadIcon,
                    actions = gated,
                    menuFor = menuFor,
                    onLockHidden = edits::lockHidden,
                    onOpenSettings = { onOverlayChange(Overlay.Settings()) },
                    searchRequests = searchRequests,
                    // Quick capture from search lands on home, where the result is visible.
                    onCaptureTask = { text ->
                        edits.captureTask(text)
                        onQueryChange("")
                        scope.launch { pagerState.animateScrollToPage(Pages.HOME) }
                    },
                    onFocusOn = { text ->
                        edits.startFocusSession(text, null)
                        onQueryChange("")
                        scope.launch { pagerState.animateScrollToPage(Pages.HOME) }
                    },
                )
            }
        }

        // One rail for both pages: a finger that starts on home simply carries on in the list.
        if (query.isBlank()) {
            HomeAndListRail(state, pagerState, pageOffset, allAppsListState, initialActiveLetter)
        }

        PageDots(
            position = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp)
                // Out of the way of the window's handle.
                .graphicsLayer { alpha = (1f - 2f * behindSheet.value * (1f - sheetDrag.floatValue)).coerceIn(0f, 1f) },
        )
        }

        AnimatedContent(
            targetState = overlay,
            contentKey = { it?.let { o -> o::class } },
            transitionSpec = { with(Motion) { overlay(initialState, targetState) } },
            label = "overlay",
        ) { o ->
            when (o) {
                null -> Box(Modifier.fillMaxSize())
                is Overlay.Settings -> SettingsScreen(
                    initialPage = o.page,
                    state = state,
                    actions = actions,
                    edits = edits,
                    widgets = widgets,
                    onChangeQuick = { onOverlayChange(Overlay.WidgetPicker(WidgetSlot.QUICK)) },
                    onPickTodayWidget = { onOverlayChange(Overlay.WidgetPicker(WidgetSlot.TODAY)) },
                    onOpenUsage = { onOverlayChange(Overlay.Usage()) },
                    onOpenReview = { onOverlayChange(Overlay.Review) },
                    onOpenSetup = { onOverlayChange(Overlay.Setup) },
                    onClose = { onOverlayChange(null) },
                )
                is Overlay.WidgetPicker -> WidgetPickerScreen(
                    widgets = widgets,
                    slot = o.slot,
                    onClose = { onOverlayChange(null) },
                )
                Overlay.QuickWidget -> QuickWidgetPopup(
                    id = state.settings.quickWidget,
                    widgets = widgets,
                    onChange = { onOverlayChange(Overlay.WidgetPicker(WidgetSlot.QUICK)) },
                    onClose = { onOverlayChange(null) },
                )
                Overlay.Digest -> DigestSheet(
                    state = state,
                    loadIcon = loadIcon,
                    actions = gated,
                    edits = edits,
                    onSetUp = { onOverlayChange(Overlay.Settings(SettingsPage.NOTIFICATIONS)) },
                    onClear = { edits.clearDigest(); onOverlayChange(null) },
                    onClose = { onOverlayChange(null) },
                )
                is Overlay.Folder -> {
                    val item = state.homeItems.firstOrNull { it is HomeItem.FolderItem && it.folder.id == o.id } as HomeItem.FolderItem?
                    if (item == null) {
                        LaunchedEffect(Unit) { onOverlayChange(null) }
                    } else {
                        FolderPopup(
                            folder = item.folder,
                            apps = item.apps,
                            loadIcon = loadIcon,
                            onLaunch = { onOverlayChange(null); gated.launch(it) },
                            onEdit = { onOverlayChange(Overlay.FolderEdit(o.id)) },
                            onClose = { onOverlayChange(null) },
                        )
                    }
                }
                is Overlay.FolderEdit -> FolderEditScreen(
                    folder = o.id?.let { state.settings.folder(it) },
                    initialApp = o.initialApp,
                    allApps = state.apps,
                    loadIcon = loadIcon,
                    onSave = { name, apps -> edits.saveFolder(o.id, name, apps); onOverlayChange(null) },
                    onDelete = o.id?.let { id -> { edits.deleteFolder(id); onOverlayChange(null) } },
                    onClose = { onOverlayChange(null) },
                )
                is Overlay.Usage -> UsageScreen(
                    state = state,
                    focus = o.focus,
                    actions = actions,
                    edits = edits,
                    onClose = { onOverlayChange(null) },
                )
                is Overlay.LimitReached -> {
                    val pkg = o.app.component.packageName
                    LimitReachedScreen(
                        app = o.app,
                        usedMinutes = state.usedMinutes(pkg),
                        limitMinutes = (state.settings.usageLimits[pkg] ?: 0) + state.settings.extraFor(today, pkg),
                        onMore = {
                            edits.addExtraMinutes(pkg, EXTRA_MINUTES)
                            onOverlayChange(null)
                            actions.launch(o.app)
                        },
                        onClose = { edits.recordResisted(); onOverlayChange(null) },
                    )
                }
                is Overlay.FocusBlock -> FocusBlockScreen(
                    app = o.app,
                    settings = state.settings,
                    onBack = { edits.recordResisted(); onOverlayChange(null) },
                    onOpen = { onOverlayChange(null); actions.launch(o.app) },
                )
                is Overlay.AppEdit -> {
                    val app = remember(state.apps, state.hiddenApps, o.key) { (state.apps + state.hiddenApps).firstOrNull { it.key == o.key } }
                    if (app == null) LaunchedEffect(Unit) { onOverlayChange(null) }
                    else AppEditScreen(app, state.settings, edits, onClose = { onOverlayChange(null) })
                }
                Overlay.Setup -> SetupScreen(state, actions, edits, onLooks = { onOverlayChange(Overlay.Settings(SettingsPage.LOOKS)) }, onClose = { onOverlayChange(null) })
                Overlay.Review -> ReviewScreen(state = state, edits = edits, onClose = { onOverlayChange(null) })
                is Overlay.Tasks -> TasksScreen(
                    state = state,
                    edits = edits,
                    startAtLater = o.later,
                    onPlan = { onOverlayChange(Overlay.Review) },
                    onClose = { onOverlayChange(null) },
                )
                is Overlay.Mindful -> MindfulPause(
                    app = o.app,
                    resistedToday = state.settings.resistedFor(todayIso()),
                    onOpen = { onOverlayChange(null); actions.launch(o.app) },
                    onCancel = { edits.recordResisted(); onOverlayChange(null) },
                )
            }
        }
        // Live frame read-out (only visible when switched on in Settings → About).
        PerfOverlay(Modifier.align(Alignment.TopEnd))
    }
    }
}

/**
 * The A–Z rail beside the app list and, if wanted, on home: touching a letter there slides the
 * list in, already at that letter, without lifting the finger.
 */
@Composable
private fun HomeAndListRail(
    state: UiState,
    pagerState: PagerState,
    pageOffset: () -> Float,
    listState: LazyListState,
    initialActiveLetter: String?,
) {
    val index = remember(state.apps) { LetterIndex(state.apps) }
    if (index.letters.size < 2) return
    val onHome = state.settings.railOnHome
    val left = state.settings.railLeft
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf(initialActiveLetter) }
    // 0 = away. Fades with the swipe towards the widgets (or home, if it isn't wanted there).
    val shown = { (if (onHome) 1f + pageOffset() * 1.6f else pageOffset() * 1.6f - 0.6f).coerceIn(0f, 1f) }
    val present by remember(onHome) { derivedStateOf { shown() > 0.05f } }
    if (!present) return
    Box(
        // Above the search field and the round button.
        Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(bottom = 92.dp),
        contentAlignment = if (left) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        AlphabetRail(
            letters = index.letters,
            active = active,
            onActiveChange = { letter ->
                if (letter != null && active == null && pagerState.currentPage != Pages.ALL_APPS) {
                    scope.launch { pagerState.animateScrollToPage(Pages.ALL_APPS, animationSpec = spring(dampingRatio = 1f, stiffness = 900f)) }
                }
                active = letter
            },
            // Glide through the apps of a letter as the finger moves, instead of jumping per letter.
            onScrub = { letter, fraction ->
                val row = index.row(letter, fraction)
                // Takes effect with the next frame: no queue of jumps behind a fast finger.
                if (row != null && row != listState.firstVisibleItemIndex) listState.requestScrollToItem(row)
            },
            modifier = Modifier.fillMaxHeight(0.86f).graphicsLayer { alpha = shown() },
            onLeft = left,
        )
    }
}

/**
 * Where am I (widgets · home · all apps): small dots with a pill on the current page. While
 * you swipe, the pill follows the finger and stretches across to the next dot like a worm.
 * Only the draw phase reads [position], so swiping never recomposes it.
 */
@Composable
private fun PageDots(position: () -> Float, modifier: Modifier = Modifier) {
    val ink = Ink
    val shadowed = LocalPalette.current.shadowed
    val step = 14.dp
    val pill = 18.dp
    val dot = 6.dp
    Canvas(modifier.size(width = step * (Pages.COUNT - 1) + pill, height = dot)) {
        val stepPx = step.toPx()
        val r = dot.toPx() / 2f
        val half = pill.toPx() / 2f
        val center = { i: Float -> half + i * stepPx }
        repeat(Pages.COUNT) { i ->
            if (shadowed) drawCircle(Color.Black.copy(alpha = 0.25f), r + 1.5f, Offset(center(i.toFloat()), r))
            drawCircle(ink.copy(alpha = 0.35f), r, Offset(center(i.toFloat()), r))
        }
        val p = position().coerceIn(0f, (Pages.COUNT - 1).toFloat())
        val base = kotlin.math.floor(p)
        val f = p - base
        // The head runs ahead in the first half of the swipe, the tail catches up in the second.
        val head = base + (2f * f).coerceAtMost(1f)
        val tail = base + (2f * f - 1f).coerceAtLeast(0f)
        drawRoundRect(
            color = ink.copy(alpha = 0.9f),
            topLeft = Offset(center(tail) - half, 0f),
            size = Size(center(head) - center(tail) + 2 * half, 2 * r),
            cornerRadius = CornerRadius(r, r),
        )
    }
}
