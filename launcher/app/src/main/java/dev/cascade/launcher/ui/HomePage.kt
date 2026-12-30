package dev.cascade.launcher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.HomeItem
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.HomeGesture
import dev.cascade.launcher.data.HomeLayout
import kotlin.math.abs
import kotlinx.coroutines.delay

/** Home page: clock, date, battery, the summary (if any) and favorites only. */
@Composable
internal fun HomePage(
    state: UiState,
    battery: BatteryInfo?,
    loadIcon: IconLoader,
    actions: LauncherActions,
    edits: LauncherEdits,
    widgets: WidgetController,
    onPickTodayWidget: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onEditFolder: (String) -> Unit,
    menuFor: (AppEntry, Int) -> AppMenu,
    onOpenSettings: () -> Unit,
    onOpenQuick: () -> Unit,
    onChangeQuick: () -> Unit,
    onOpenDigest: () -> Unit,
    /** Opens a layer (review, inbox, …). */
    onOpen: (Overlay) -> Unit,
    onGesture: (HomeGesture) -> Unit = {},
) {
    // Re-checked every minute, so the evening card and wind-down appear on time.
    val minute = rememberMinuteOfDay()
    val windDown = state.settings.windDownAt(minute)
    val evening = state.settings.eveningReview && minute >= EVENING_HOUR * 60
    val gesture by rememberUpdatedState(onGesture)
    val settings by rememberUpdatedState(state.settings)
    val columns = if (state.settings.homeLayout == HomeLayout.GRID) GRID_COLUMNS else 1
    val listState = rememberLazyListState()
    val drag = rememberHomeDrag(listState, columns, state.homeItems, edits::moveHomeItem)
    val homeItems = drag.order ?: state.homeItems
    val summary = remember(state.digest.delivered, state.settings.hidden) { state.digestOnHome() }
    val summaryCard = state.settings.digestCard && summary.isNotEmpty()
    CompositionLocalProvider(LocalHomeDrag provides drag) { Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // Only empty places: apps and cards take their own taps.
            detectTapGestures(onDoubleTap = { gesture(settings.doubleTap) })
        },
    ) {
        // Room for the A–Z rail, so it never lies over the buttons of a card.
        val rail = if (state.settings.railOnHome) RAIL_ROOM else 0.dp
        with(LocalDensity.current) {
            drag.left = if (state.settings.railLeft) rail.toPx() else 0f
            drag.right = if (state.settings.railLeft) 0f else rail.toPx()
        }
        LazyColumn(
            Modifier.fillMaxSize().imePadding().homeDrag(drag),
            state = listState,
            contentPadding = PaddingValues(
                start = if (state.settings.railLeft) rail else 0.dp,
                end = if (state.settings.railLeft) 0.dp else rail,
                bottom = 112.dp,
            ),
        ) {
            item(key = "clock") {
                Box(Modifier.entrance(0)) {
                    ClockHeader(style = state.settings.clockStyle, battery = battery, onClick = actions::openClock, onLongClick = onOpenSettings)
                }
            }
            item(key = "chips") {
                // Beside the rail there is less room: a chip that doesn't fit moves to a second row in one piece.
                FlowRow(
                    Modifier.entrance(1).padding(start = 24.dp, end = 16.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.digest.delivered.isNotEmpty() && !summaryCard) DigestChip(state.digest.delivered.size, onOpenDigest)
                    FocusChip(state.settings, edits)
                    // Hidden at wind-down time: no numbers before sleep.
                    if (state.usageAccess && !windDown) {
                        ScreenTimeChip((state.usage.values.sum() / 60_000L).toInt(), state.settings.screenGoal, onOpenUsage)
                    }
                }
            }
            if (!state.settings.setupHidden && (!state.isDefaultHome || !state.wallpaperActive)) {
                item(key = "setup") {
                    SetupCard(state, { onOpen(Overlay.Setup) }, { edits.change { it.copy(setupHidden = true) } }, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                }
            }
            if (windDown) {
                item(key = "winddown") {
                    WindDownBanner(state.settings.windDownEnd, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                }
            }
            state.settings.focusSession?.let { session ->
                item(key = "focus") {
                    FocusSessionCard(session, edits, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                }
            }
            if (state.settings.showGoals) {
                item(key = "today") {
                    val cardModifier = Modifier.entrance(2).padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                    if (state.settings.todayWidget != 0) {
                        TodayWidgetCard(state.settings.todayWidget, widgets, onPickTodayWidget, cardModifier)
                    } else {
                        TodayCard(
                            goals = state.settings.goalsFor(todayIso()),
                            edits = edits,
                            focusActive = state.settings.focusSession != null || state.settings.focusUntil > LocalClock.current(),
                            modifier = cardModifier,
                            frogStreak = frogStreak(state),
                            inboxCount = state.settings.inbox.size,
                            onOpenTasks = { onOpen(Overlay.Tasks()) },
                            onOpenLater = { onOpen(Overlay.Tasks(later = true)) },
                            habits = state.settings.habits,
                            focusMinutes = state.settings.focusPreset.focusMin,
                        )
                    }
                }
            }
            if (summaryCard) {
                item(key = "digest") {
                    DigestCard(
                        summary, state, loadIcon, actions, edits, onOpenDigest,
                        Modifier.entrance(2).padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    )
                }
            }
            if (evening) {
                item(key = "review") {
                    EveningCard({ onOpen(Overlay.Review) }, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                }
            }
            if (state.loaded && homeItems.isEmpty()) {
                item(key = "empty") {
                    BodyText(stringResource(R.string.favorites_empty), Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                }
            }
            if (state.settings.homeLayout == HomeLayout.GRID) {
                homeGrid(state, homeItems, loadIcon, actions, edits, menuFor, onOpenFolder, onEditFolder)
                return@LazyColumn
            }
            itemsIndexed(homeItems, key = { _, item -> item.key }, contentType = { _, item -> item::class }) { index, item ->
                val place = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).dragSource(item.key).entrance(3 + index)
                when (item) {
                    is HomeItem.App -> AppRow(
                        app = item.app,
                        large = true,
                        loadIcon = loadIcon,
                        onClick = { actions.launch(item.app) },
                        menu = menuFor(item.app, index),
                        modifier = place,
                    )
                    is HomeItem.FolderItem -> FolderRow(
                        folder = item.folder,
                        apps = item.apps,
                        loadIcon = loadIcon,
                        onOpen = { onOpenFolder(item.folder.id) },
                        onEdit = { onEditFolder(item.folder.id) },
                        onMoveUp = if (index > 0) ({ edits.moveHomeItem(item.key, -1) }) else null,
                        onMoveDown = if (index < homeItems.lastIndex) ({ edits.moveHomeItem(item.key, +1) }) else null,
                        onDissolve = { edits.deleteFolder(item.folder.id) },
                        dot = item.apps.any { it.component.packageName in state.dots },
                        modifier = place,
                    )
                }
            }
        }

        QuickButton(
            onClick = onOpenQuick,
            onLongClick = onChangeQuick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 24.dp),
        )
        DraggedItem(drag, loadIcon)
    } }
}

@Composable
private fun DigestChip(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .glass(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Notifications, contentDescription = null, tint = Accent, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(7.dp))
        Text(stringResource(R.string.digest_chip, count), style = TextStyle(color = Ink, fontSize = 14.sp))
    }
}

/** Round button bottom-right: tap opens the quick widget (e.g. a calendar), long-press changes it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickButton(onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, Motion.press, label = "quick")
    Box(
        modifier
            .size(60.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .glass(CircleShape, elevation = 8.dp)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Default.DateRange,
            contentDescription = stringResource(R.string.quick_widget_title),
            tint = Ink,
            modifier = Modifier.size(26.dp),
        )
    }
}

/** Favorites as a grid: four in a row, icon above name. */
private fun LazyListScope.homeGrid(
    state: UiState,
    homeItems: List<HomeItem>,
    loadIcon: IconLoader,
    actions: LauncherActions,
    edits: LauncherEdits,
    menuFor: (AppEntry, Int) -> AppMenu,
    onOpenFolder: (String) -> Unit,
    onEditFolder: (String) -> Unit,
) {
    val rows = homeItems.chunked(GRID_COLUMNS)
    items(rows.size, key = { r -> HomeDrag.GRID_ROW + r }, contentType = { "grid" }) { r ->
        Row(Modifier.entrance(3 + r).fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)) {
            rows[r].forEachIndexed { c, item -> key(item.key) {
                val index = r * GRID_COLUMNS + c
                when (item) {
                    is HomeItem.App -> {
                        val menu = menuFor(item.app, index)
                        HomeTile(
                            label = item.app.label,
                            dot = menu.dot,
                            onClick = { actions.launch(item.app) },
                            menu = { open, dismiss -> AppMenuPopup(item.app, menu, open, dismiss) },
                            modifier = Modifier.weight(1f).dragSource(item.key),
                        ) { AppIcon(item.app, TILE, loadIcon) }
                    }
                    is HomeItem.FolderItem -> {
                        val origins = LocalFolderOrigins.current
                        HomeTile(
                            label = item.folder.name.ifBlank { stringResource(R.string.folder_default_name) },
                            dot = item.apps.any { it.component.packageName in state.dots },
                            onClick = { onOpenFolder(item.folder.id) },
                            menu = { open, dismiss ->
                                FolderMenu(
                                    open, dismiss,
                                    onEdit = { onEditFolder(item.folder.id) },
                                    onMoveUp = if (index > 0) ({ edits.moveHomeItem(item.key, -1) }) else null,
                                    onMoveDown = if (index < homeItems.lastIndex) ({ edits.moveHomeItem(item.key, +1) }) else null,
                                    onDissolve = { edits.deleteFolder(item.folder.id) },
                                )
                            },
                            modifier = Modifier.weight(1f).dragSource(item.key),
                        ) {
                            FolderTile(item.apps, loadIcon, TILE, Modifier.onGloballyPositioned { origins[item.folder.id] = it.boundsInRoot().center })
                        }
                    }
                }
            } }
            repeat(GRID_COLUMNS - rows[r].size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeTile(
    label: String,
    dot: Boolean,
    onClick: () -> Unit,
    menu: @Composable (Boolean, () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var open by rememberMenuOpen()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.90f else 1f, Motion.press, label = "tile")
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); open = true },
                )
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                icon()
                Box(Modifier.align(Alignment.TopEnd)) { NotificationDot(dot) }
            }
            Text(
                label,
                Modifier.padding(top = 7.dp, start = 3.dp, end = 3.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    // Small text can sit on snow or the sun: a tighter, darker shadow than elsewhere.
                    shadow = if (LocalPalette.current.isLight) null else Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 1.5f), 7f),
                ),
            )
        }
        menu(open) { open = false }
    }
}

/**
 * Pulling down where there is nothing left to scroll, on any page; fires once per touch.
 * A page that had to scroll up first asks for a longer pull, so scrolling back opens nothing.
 * Starting right below the status bar always counts, however far the page is scrolled.
 */
@Composable
internal fun Modifier.pullGesture(onPull: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val fire by rememberUpdatedState(onPull)
    var fromEdge by remember { mutableStateOf(false) }
    val connection = remember(density) {
        val short = with(density) { 56.dp.toPx() }
        val long = with(density) { 120.dp.toPx() }
        val wobble = with(density) { 40.dp.toPx() }
        object : NestedScrollConnection {
            private var pulled = 0f
            private var scrolled = 0f
            private var fired = false

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || fired) return Offset.Zero
                if (consumed.y != 0f && !fromEdge) {
                    scrolled += abs(consumed.y)
                    pulled = 0f
                }
                pulled = (pulled + available.y + if (fromEdge) consumed.y else 0f).coerceAtLeast(0f)
                if (pulled > if (scrolled > wobble && !fromEdge) long else short) {
                    fired = true
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    fire()
                }
                return Offset.Zero
            }

            // The finger is lifted.
            override suspend fun onPreFling(available: Velocity): Velocity {
                pulled = 0f
                scrolled = 0f
                fired = false
                return Velocity.Zero
            }
        }
    }
    return nestedScroll(connection).pointerInput(Unit) {
        awaitEachGesture {
            fromEdge = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position.y < TOP_EDGE.toPx()
        }
    }
}

/** The status bar and a finger's width below it. */
private val TOP_EDGE = 72.dp

private const val GRID_COLUMNS = 4

/** With the 16 dp every card keeps to the edge, this clears the 44 dp wide rail. */
private val RAIL_ROOM = 28.dp
private val TILE = 60.dp
