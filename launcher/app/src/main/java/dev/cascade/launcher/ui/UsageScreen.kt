package dev.cascade.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import kotlinx.coroutines.delay

/** Limit choices in minutes; 0 = no limit. */
private val LIMIT_CHOICES = listOf(0, 15, 30, 45, 60, 90, 120, 180)

/** "1 h 5 min", "42 min", "< 1 min". */
@Composable
internal fun formatDuration(minutes: Int): String = when {
    minutes < 1 -> stringResource(R.string.usage_less_than_minute)
    minutes < 60 -> stringResource(R.string.usage_minutes, minutes)
    minutes % 60 == 0 -> stringResource(R.string.usage_hours, minutes / 60)
    else -> stringResource(R.string.usage_hours_minutes, minutes / 60, minutes % 60)
}

private val OverColor = Color(0xFFFF8A80)

/**
 * "Bildschirmzeit": today's minutes per app as bars, and a daily limit per app.
 * Without usage access it explains why and links to the system setting.
 */
@Composable
internal fun UsageScreen(
    state: UiState,
    focus: String?,
    actions: LauncherActions,
    edits: LauncherEdits,
    onClose: () -> Unit,
) {
    val today = todayIso()
    // One row per app: everything used today plus every app with a limit.
    val rows = remember(state.apps, state.hiddenApps, state.usage, state.settings.usageLimits) {
        (state.apps + state.hiddenApps)
            .filter { !it.isWorkProfile }
            .distinctBy { it.component.packageName }
            .filter { (state.usage[it.component.packageName] ?: 0) >= 60_000 || it.component.packageName in state.settings.usageLimits }
            .sortedByDescending { state.usage[it.component.packageName] ?: 0 }
    }
    val maxMs = rows.maxOfOrNull { state.usage[it.component.packageName] ?: 0 }?.coerceAtLeast(60_000) ?: 60_000
    val totalMinutes = (state.usage.values.sum() / 60_000L).toInt()
    var open by remember { mutableStateOf(focus) }
    val listState = rememberLazyListState()
    LaunchedEffect(focus, rows.size) {
        val i = rows.indexOfFirst { it.component.packageName == focus }
        if (i >= 0) listState.scrollToItem(i + 2)
    }

    FullScreenOverlay(title = stringResource(R.string.usage_title), onClose = onClose) {
        if (!state.usageAccess) {
            NoUsageAccess(actions)
        } else {
            UsageList(state, rows, maxMs, totalMinutes, today, open, { open = it }, listState, edits)
        }
    }
}

@Composable
private fun NoUsageAccess(actions: LauncherActions) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        BodyText(stringResource(R.string.usage_access_hint))
        Pill(
            stringResource(R.string.usage_access_grant),
            selected = true,
            modifier = Modifier.padding(top = 16.dp),
            onClick = actions::openUsageAccess,
        )
    }
}

@Composable
private fun UsageList(
    state: UiState,
    rows: List<AppEntry>,
    maxMs: Long,
    totalMinutes: Int,
    today: String,
    open: String?,
    setOpen: (String?) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    edits: LauncherEdits,
) {
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
        item(key = "total") {
            val opens = state.usageOpens.values.sum()
            SheetGroup {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.usage_today), style = TextStyle(color = Dim, fontSize = 14.sp))
                        Text(
                            formatDuration(totalMinutes),
                            style = TextStyle(color = Ink, fontSize = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp),
                        )
                    }
                    if (opens > 0) {
                        Text(
                            stringResource(R.string.usage_opens_total, opens),
                            modifier = Modifier.widthIn(max = 120.dp).padding(bottom = 8.dp),
                            textAlign = TextAlign.End,
                            style = TextStyle(color = Dim, fontSize = 13.sp, lineHeight = 17.sp),
                        )
                    }
                }
                if (state.usageWeek.size >= 2) WeekChart(state.usageWeek)
            }
        }
        item(key = "help") {
            BodyText(stringResource(R.string.usage_help), Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp))
        }
        if (rows.isEmpty()) {
            item(key = "empty") { BodyText(stringResource(R.string.usage_empty), Modifier.padding(24.dp)) }
        }
        items(rows, key = { it.component.packageName }) { app ->
            val pkg = app.component.packageName
            UsageRow(
                app = app,
                usedMs = state.usage[pkg] ?: 0,
                opens = state.usageOpens[pkg] ?: 0,
                maxMs = maxMs,
                limit = state.settings.usageLimits[pkg],
                extra = state.settings.extraFor(today, pkg),
                expanded = open == pkg,
                onClick = { setOpen(if (open == pkg) null else pkg) },
                onLimit = { edits.setUsageLimit(pkg, it) },
            )
        }
    }
}

@Composable
private fun UsageRow(
    app: AppEntry,
    usedMs: Long,
    opens: Int,
    maxMs: Long,
    limit: Int?,
    extra: Int,
    expanded: Boolean,
    onClick: () -> Unit,
    onLimit: (Int) -> Unit,
) {
    val used = (usedMs / 60_000L).toInt()
    val over = limit != null && used >= limit + extra
    val accent = Accent
    val track = Ink.copy(alpha = 0.08f)
    val fraction = (usedMs.toFloat() / maxMs).coerceIn(0.02f, 1f)
    // Where the limit sits on the bar (only if it fits on the scale).
    val limitMark = limit?.let { (it * 60_000f / maxMs).takeIf { f -> f <= 1f } }
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .glass(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                app.label,
                modifier = Modifier.widthIn(max = 170.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Ink, fontSize = 17.sp),
            )
            Text(
                if (opens > 0) "  ·  " + stringResource(R.string.usage_opens, opens) else "",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                style = TextStyle(color = Dim, fontSize = 12.sp),
            )
            Text(
                if (limit != null) "${formatDuration(used)} / ${formatDuration(limit + extra)}" else formatDuration(used),
                style = TextStyle(color = if (over) OverColor else Dim, fontSize = 14.sp),
            )
        }
        Box(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(track)
                .drawBehind {
                    drawRect(if (over) OverColor else accent.copy(alpha = 0.85f), size = size.copy(width = size.width * fraction))
                    limitMark?.let { f ->
                        val x = size.width * f
                        drawRect(Color.White, topLeft = androidx.compose.ui.geometry.Offset(x - 1.dp.toPx(), 0f), size = androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
                    }
                },
        )
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(top = 10.dp)) {
                Text(stringResource(R.string.usage_daily_limit), style = TextStyle(color = Dim, fontSize = 13.sp))
                Row(
                    Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LIMIT_CHOICES.forEach { m ->
                        Pill(
                            if (m == 0) stringResource(R.string.usage_no_limit) else formatDuration(m),
                            selected = (limit ?: 0) == m,
                        ) { onLimit(m) }
                    }
                }
            }
        }
    }
}

/**
 * Last 7 days as bars (today highlighted) with the daily average, so a trend is visible
 * at a glance. Days without data (before usage access was granted) stay empty.
 */
@Composable
private fun WeekChart(days: List<Long>) {
    val maxMs = days.maxOrNull()?.coerceAtLeast(60_000) ?: 60_000
    val counted = days.dropLast(1).filter { it > 0 }
    val average = if (counted.isEmpty()) null else (counted.sum() / counted.size / 60_000L).toInt()
    val accent = Accent
    val other = Ink.copy(alpha = 0.28f)
    val locale = java.util.Locale.getDefault()
    val todayDate = java.time.LocalDate.parse(todayIso())
    Column {
        Row(
            Modifier.fillMaxWidth().height(96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            days.forEachIndexed { i, ms ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight((ms.toFloat() / maxMs).coerceIn(0.03f, 1f))
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (i == days.lastIndex) accent else other),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            days.indices.forEach { i ->
                val date = todayDate.minusDays((days.lastIndex - i).toLong())
                Text(
                    date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale).take(2),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = TextStyle(color = if (i == days.lastIndex) Ink else Dim, fontSize = 12.sp),
                )
            }
        }
        if (average != null) {
            Text(
                stringResource(R.string.usage_average, formatDuration(average)),
                modifier = Modifier.padding(top = 8.dp),
                style = TextStyle(color = Dim, fontSize = 13.sp),
            )
        }
    }
}

/**
 * Shown instead of opening an app whose daily limit is used up. "Close" is the easy way;
 * "5 more minutes" only unlocks after a short wait, so it's a decision, not a reflex.
 */
@Composable
internal fun LimitReachedScreen(
    app: AppEntry,
    usedMinutes: Int,
    limitMinutes: Int,
    onMore: () -> Unit,
    onClose: () -> Unit,
) {
    var wait by remember(app.key) { mutableIntStateOf(EXTRA_WAIT_SECONDS) }
    LaunchedEffect(app.key) {
        while (wait > 0) {
            delay(1000)
            wait--
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .pauseBackdrop()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text("⏳", style = TextStyle(fontSize = 56.sp))
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.limit_title, app.label),
                textAlign = TextAlign.Center,
                style = TextStyle(color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.limit_text, formatDuration(usedMinutes), formatDuration(limitMinutes)),
                textAlign = TextAlign.Center,
                style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp),
            )
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(stringResource(R.string.limit_close), selected = true, onClick = onClose)
                Pill(
                    if (wait > 0) stringResource(R.string.limit_more_wait, wait) else stringResource(R.string.limit_more),
                    enabled = wait == 0,
                    onClick = onMore,
                )
            }
        }
    }
}

private const val EXTRA_WAIT_SECONDS = 10
const val EXTRA_MINUTES = 5
