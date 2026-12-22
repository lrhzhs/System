package dev.cascade.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.data.DigestData
import dev.cascade.launcher.data.DigestItem
import java.text.DateFormat
import java.util.Date

private const val COLLAPSED_COUNT = 3

/**
 * The notification summary, grouped by app (newest first).
 * - Tap an app or a notification to open the app.
 * - Swipe an app's title to clear all of its notifications, or swipe a single notification.
 * - "Show more" expands apps with many notifications; "Clear" removes everything.
 */
@Composable
internal fun DigestSheet(
    digest: DigestData,
    actions: LauncherActions,
    edits: LauncherEdits,
    onClear: () -> Unit,
    onClose: () -> Unit,
) {
    val groups = remember(digest.delivered) {
        digest.delivered
            .groupBy { it.packageName }
            .entries
            .sortedByDescending { e -> e.value.maxOf { it.time } }
            .map { e -> e.key to e.value.sortedByDescending { it.time } }
    }
    var expanded by remember { mutableStateOf(emptySet<String>()) }

    FullScreenOverlay(title = stringResource(R.string.digest_title), onClose = onClose) {
        if (digest.pending.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BodyText(stringResource(R.string.digest_waiting, digest.pending.size), Modifier.weight(1f))
                Pill(stringResource(R.string.show_now), onClick = edits::deliverDigestNow)
            }
        }
        if (groups.isEmpty()) {
            BodyText(stringResource(R.string.digest_empty), Modifier.padding(24.dp))
            return@FullScreenOverlay
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BodyText(
                    stringResource(
                        R.string.digest_delivered_at,
                        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(digest.deliveredAt)),
                    ),
                )
                BodyText(stringResource(R.string.digest_swipe_hint))
            }
            Pill(stringResource(R.string.clear), selected = true, onClick = onClear)
        }

        LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
            groups.forEach { (pkg, items) ->
                val isExpanded = pkg in expanded
                val visible = if (isExpanded) items else items.take(COLLAPSED_COUNT)

                item(key = "app:$pkg") {
                    Swipeable(onDismiss = { edits.dismissDigestApp(pkg) }) {
                        Text(
                            "${items.first().appLabel}  ·  ${items.size}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { actions.launchPackage(pkg) }
                                .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 6.dp),
                            style = TextStyle(color = Ink, fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        )
                    }
                }
                visible.forEach { item ->
                    item(key = "n:${item.id}") {
                        Swipeable(onDismiss = { edits.dismissDigestItem(item.id) }) {
                            NotificationLine(item, isExpanded) { actions.launchPackage(pkg) }
                        }
                    }
                }
                if (items.size > COLLAPSED_COUNT) {
                    item(key = "more:$pkg") {
                        Text(
                            if (isExpanded) stringResource(R.string.show_less)
                            else stringResource(R.string.show_more, items.size - COLLAPSED_COUNT),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expanded = if (isExpanded) expanded - pkg else expanded + pkg }
                                .padding(horizontal = 24.dp, vertical = 8.dp),
                            style = TextStyle(color = Accent, fontSize = 14.sp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationLine(item: DigestItem, full: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .fillMaxWidth()
            .glass(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.title.ifBlank { item.appLabel },
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Ink.copy(alpha = 0.9f), fontSize = 15.sp),
            )
            Text(
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.time)),
                style = TextStyle(color = Dim, fontSize = 12.sp),
            )
        }
        if (item.text.isNotBlank()) {
            Text(
                item.text,
                maxLines = if (full) 6 else 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Dim, fontSize = 14.sp),
            )
        }
    }
}

/** Swipe left or right to clear. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Swipeable(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value != SwipeToDismissBoxValue.Settled) onDismiss()
            value != SwipeToDismissBoxValue.Settled
        },
    )
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 32.dp),
                contentAlignment = if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                    Alignment.CenterEnd
                } else {
                    Alignment.CenterStart
                },
            ) {
                Text(stringResource(R.string.clear), style = TextStyle(color = Dim, fontSize = 14.sp))
            }
        },
    ) {
        Box(Modifier.background(OverlayColor)) { content() }
    }
}
