package dev.cascade.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.DigestApp
import dev.cascade.launcher.data.DigestThread
import dev.cascade.launcher.data.byApp
import java.text.DateFormat
import java.util.Date

private const val CARD_LINES = 3
private const val COLLAPSED_THREADS = 3
private const val COLLAPSED_MESSAGES = 2
private const val EXPANDED_MESSAGES = 20

private fun clockTime(time: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time))

/** Opens the chat or article; what was opened that way is read, so it leaves the summary. */
private fun open(app: DigestApp, thread: DigestThread, actions: LauncherActions, edits: LauncherEdits) {
    if (actions.openNotification(app.packageName, thread.latest.key)) edits.dismissDigestItems(thread.ids)
}

/** What the home card may show: nothing of apps the user has hidden. */
internal fun UiState.digestOnHome(): List<DigestApp> {
    val hidden = settings.hidden.mapTo(HashSet()) { it.substringBefore('/') }
    return digest.delivered.filter { it.packageName !in hidden }.byApp()
}

/** The delivered summary on the home page: the newest chats, one line each. */
@Composable
internal fun DigestCard(
    groups: List<DigestApp>,
    state: UiState,
    loadIcon: IconLoader,
    actions: LauncherActions,
    edits: LauncherEdits,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = remember(groups) {
        groups.flatMap { app -> app.threads.map { app to it } }.sortedByDescending { it.second.latest.time }.take(CARD_LINES)
    }
    TodayFrame(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen).padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Notifications, contentDescription = null, tint = Accent, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.digest_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
                )
                Text(
                    pluralStringResource(R.plurals.digest_from, groups.size, groups.sumOf { it.count }, groups.size),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Dim, fontSize = 13.sp),
                )
            }
            Pill(stringResource(R.string.digest_all), onClick = onOpen)
        }
        lines.forEach { (app, thread) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .clickable { open(app, thread, actions, edits) }
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PackageIcon(app, state, 30.dp, loadIcon)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        thread.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    )
                    MessageText(thread, thread.items.size - 1, 1)
                }
                Spacer(Modifier.width(8.dp))
                CountBadge(thread.items.size)
            }
        }
    }
}

/** The summary window: a card per app, inside it one block per chat. */
@Composable
internal fun DigestSheet(
    state: UiState,
    loadIcon: IconLoader,
    actions: LauncherActions,
    edits: LauncherEdits,
    onClear: () -> Unit,
    onSetUp: () -> Unit,
    onClose: () -> Unit,
) {
    val digest = state.digest
    val groups = remember(digest.delivered) { digest.delivered.byApp() }
    var expanded by remember { mutableStateOf(emptySet<String>()) }

    FullScreenOverlay(title = stringResource(R.string.digest_title), onClose = onClose) {
        LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)) {
            if (digest.pending.isNotEmpty()) {
                item(key = "waiting") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BodyText(stringResource(R.string.digest_waiting, digest.pending.size), Modifier.weight(1f).padding(end = 12.dp))
                        Pill(stringResource(R.string.show_now), onClick = edits::deliverDigestNow)
                    }
                }
            }
            if (groups.isEmpty()) {
                item(key = "empty") {
                    SheetGroup {
                        BodyText(stringResource(R.string.digest_empty))
                        Pill(stringResource(R.string.digest_choose_apps), selected = true, onClick = onSetUp)
                    }
                }
                return@LazyColumn
            }
            item(key = "head") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            pluralStringResource(R.plurals.digest_from, groups.size, groups.sumOf { it.count }, groups.size) +
                                "  ·  " + clockTime(digest.deliveredAt),
                            style = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                        )
                        Text(stringResource(R.string.digest_swipe_hint), style = TextStyle(color = Dim, fontSize = 13.sp, lineHeight = 18.sp))
                    }
                    Pill(stringResource(R.string.clear), selected = true, onClick = onClear)
                }
            }
            items(groups, key = { "app:${it.packageName}" }) { app ->
                val open = app.packageName in expanded
                AppCard(
                    app, open, state, loadIcon, actions, edits,
                    onToggle = { expanded = if (open) expanded - app.packageName else expanded + app.packageName },
                    modifier = Modifier.animateItem(fadeInSpec = null),
                )
            }
        }
    }
}

@Composable
private fun AppCard(
    app: DigestApp,
    expanded: Boolean,
    state: UiState,
    loadIcon: IconLoader,
    actions: LauncherActions,
    edits: LauncherEdits,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val threads = if (expanded) app.threads else app.threads.take(COLLAPSED_THREADS)
    val perThread = if (expanded) EXPANDED_MESSAGES else COLLAPSED_MESSAGES
    val shown = threads.sumOf { minOf(it.items.size, perThread) }
    Column(
        modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp).fillMaxWidth()
            .clip(RoundedCornerShape(26.dp)).glass(RoundedCornerShape(26.dp)).padding(vertical = 8.dp),
    ) {
        Swipeable(onDismiss = { edits.dismissDigestApp(app.packageName) }) {
            Row(
                Modifier.fillMaxWidth().clickable { actions.openNotification(app.packageName, "") }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PackageIcon(app, state, 32.dp, loadIcon)
                Spacer(Modifier.width(12.dp))
                Text(
                    app.label,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
                CountBadge(app.count)
            }
        }
        threads.forEach { thread ->
            // A key of its own: a swiped-away chat must not hand its position to the next one.
            androidx.compose.runtime.key(thread.items.first().id) {
                Swipeable(onDismiss = { edits.dismissDigestItems(thread.ids) }) {
                    ThreadBlock(thread, perThread) { open(app, thread, actions, edits) }
                }
            }
        }
        if (shown < app.count || expanded && app.count > COLLAPSED_MESSAGES) {
            Text(
                if (expanded) stringResource(R.string.show_less) else stringResource(R.string.show_more, app.count - shown),
                modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 60.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                style = TextStyle(color = Accent, fontSize = 14.sp),
            )
        }
    }
}

@Composable
private fun ThreadBlock(thread: DigestThread, limit: Int, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 60.dp, end = 16.dp, top = 7.dp, bottom = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                thread.title,
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium),
            )
            Text(clockTime(thread.latest.time), style = TextStyle(color = Dim, fontSize = 12.sp))
        }
        val from = (thread.items.size - limit).coerceAtLeast(0)
        val lines = when {
            limit > COLLAPSED_MESSAGES -> 6
            thread.items.size == 1 -> 2
            else -> 1
        }
        for (i in from until thread.items.size) MessageText(thread, i, lines)
    }
}

/** One message; in a group with its sender in front. */
@Composable
private fun MessageText(thread: DigestThread, index: Int, maxLines: Int) {
    val item = thread.items[index]
    if (item.text.isBlank()) return
    val sender = if (item.isMessage && item.title.isNotBlank() && item.title != thread.title) item.title + ": " else ""
    Text(
        sender + item.text,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = Dim, fontSize = 14.sp, lineHeight = 19.sp),
    )
}

@Composable
private fun CountBadge(count: Int) {
    if (count < 2) return
    Text(
        count.toString(),
        modifier = Modifier.clip(CircleShape).background(Accent.copy(alpha = 0.16f)).padding(horizontal = 9.dp, vertical = 2.dp),
        style = TextStyle(color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    )
}

/** The app's icon in the chosen style; its first letter when it is hidden or no longer installed. */
@Composable
private fun PackageIcon(app: DigestApp, state: UiState, size: Dp, loadIcon: IconLoader) {
    val entry = remember(state.apps, state.hiddenApps, app.packageName) {
        (state.apps + state.hiddenApps).firstOrNull { it.component.packageName == app.packageName }
    }
    if (entry != null) return AppIcon(entry, size, loadIcon)
    Box(Modifier.size(size).clip(CircleShape).background(Ink.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Text(app.label.take(1).uppercase(), style = TextStyle(color = Ink, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Medium))
    }
}

/** Swipe left or right to clear. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Swipeable(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // A new message may have joined the chat since: always clear what is shown now.
    val dismiss by rememberUpdatedState(onDismiss)
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        onDismiss = { dismiss() },
        backgroundContent = {
            val direction = state.dismissDirection
            if (direction == SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
            Box(
                // Fades in as the text makes room for it.
                Modifier.fillMaxSize().padding(horizontal = 24.dp).graphicsLayer { alpha = (state.progress * 3f - 0.4f).coerceIn(0f, 1f) },
                contentAlignment = if (direction == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Text(stringResource(R.string.clear), style = TextStyle(color = Dim, fontSize = 14.sp))
            }
        },
    ) { content() }
}
