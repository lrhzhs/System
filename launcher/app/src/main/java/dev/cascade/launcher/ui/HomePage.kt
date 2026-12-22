package dev.cascade.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.HomeItem
import dev.cascade.launcher.data.AppEntry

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
) {
    // Re-checked every minute, so the evening card and wind-down appear on time.
    val minute = rememberMinuteOfDay()
    val windDown = state.settings.windDownAt(minute)
    val evening = state.settings.eveningReview && minute >= EVENING_HOUR * 60
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = 112.dp)) {
            item(key = "clock") {
                Box(Modifier.entrance(0)) {
                    ClockHeader(battery = battery, onClick = actions::openClock, onLongClick = onOpenSettings)
                }
            }
            item(key = "chips") {
                Row(
                    Modifier.entrance(1).padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.digest.delivered.isNotEmpty()) DigestChip(state.digest.delivered.size, onOpenDigest)
                    FocusChip(state.settings, edits)
                    // Hidden at wind-down time: no numbers before sleep.
                    if (state.usageAccess && !windDown) {
                        ScreenTimeChip((state.usage.values.sum() / 60_000L).toInt(), state.settings.screenGoal, onOpenUsage)
                    }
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
            if (evening) {
                item(key = "review") {
                    EveningCard({ onOpen(Overlay.Review) }, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                }
            }
            if (state.loaded && state.homeItems.isEmpty()) {
                item(key = "empty") {
                    BodyText(stringResource(R.string.favorites_empty), Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                }
            }
            itemsIndexed(state.homeItems, key = { _, item -> item.key }, contentType = { _, item -> item::class }) { index, item ->
                when (item) {
                    is HomeItem.App -> AppRow(
                        app = item.app,
                        large = true,
                        loadIcon = loadIcon,
                        onClick = { actions.launch(item.app) },
                        menu = menuFor(item.app, index),
                        modifier = Modifier.entrance(3 + index),
                    )
                    is HomeItem.FolderItem -> FolderRow(
                        folder = item.folder,
                        apps = item.apps,
                        loadIcon = loadIcon,
                        onOpen = { onOpenFolder(item.folder.id) },
                        onEdit = { onEditFolder(item.folder.id) },
                        onMoveUp = if (index > 0) ({ edits.moveHomeItem(item.key, -1) }) else null,
                        onMoveDown = if (index < state.homeItems.lastIndex) ({ edits.moveHomeItem(item.key, +1) }) else null,
                        onDissolve = { edits.deleteFolder(item.folder.id) },
                        dot = item.apps.any { it.component.packageName in state.dots },
                        modifier = Modifier.entrance(3 + index),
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
    }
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
