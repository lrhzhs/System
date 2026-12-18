package dev.cascade.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.MAX_IMPORTANT
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.FocusPreset
import dev.cascade.launcher.data.dayStreak
import dev.cascade.launcher.data.focusMinutesToday
import dev.cascade.launcher.data.focusRoundsToday
import dev.cascade.launcher.data.underGoalStreak
import java.time.Instant
import java.time.ZoneId

/** Hour from which the evening card shows on home. */
internal const val EVENING_HOUR = 19

/** Minute of the day from [LocalClock], updated when the minute changes. */
@Composable
internal fun rememberMinuteOfDay(): Int {
    val clock = LocalClock.current
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(clock) {
        while (true) {
            delay(60_000 - now % 60_000)
            now = clock()
        }
    }
    return Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
}

@Composable
internal fun tomorrowIso(): String =
    Instant.ofEpochMilli(LocalClock.current()).atZone(ZoneId.systemDefault()).toLocalDate().plusDays(1).toString()

/** Frog streak (days in a row with the frog done). */
@Composable
internal fun frogStreak(state: UiState): Int =
    dayStreak(state.settings.frogDays, Instant.ofEpochMilli(LocalClock.current()).atZone(ZoneId.systemDefault()).toLocalDate())

/** Small card on home in the evening: opens the day's review. */
@Composable
internal fun EveningCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Ink.copy(alpha = if (LocalPalette.current.shadowed) 0.12f else 0.07f))
            .clickable(onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.review_card_title), style = TextStyle(color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Medium))
            BodyText(stringResource(R.string.review_card_text), Modifier.padding(top = 2.dp))
        }
        Text("›", style = TextStyle(color = Dim, fontSize = 26.sp))
    }
}

/**
 * "Tagesrückblick": how the day went (tasks, frog, focus, screen time against the average and
 * the goal, most used apps, resisted) and then "Morgen planen": tomorrow's frog and important
 * tasks, which appear on Today the next morning.
 */
@Composable
internal fun ReviewScreen(state: UiState, edits: LauncherEdits, onClose: () -> Unit) {
    val s = state.settings
    val today = todayIso()
    val tomorrow = tomorrowIso()
    val now = LocalClock.current()
    val goals = s.goalsFor(today)
    val done = goals.count { it.done }
    val frog = goals.firstOrNull { it.frog }
    val focusMin = s.focusMinutesToday(today, now)
    val rounds = s.focusRoundsToday(today, now)
    val screenMin = (state.usage.values.sum() / 60_000L).toInt()
    // Average of the past full days that have data (today is still running).
    val past = state.usageWeek.dropLast(1).filter { it > 0 }
    val avgMin = if (past.isEmpty()) null else (past.average() / 60_000.0).toInt()
    val streak = frogStreak(state)
    val goalStreak = underGoalStreak(state.usageWeek, s.screenGoal * 60_000L)
    val topApps = remember(state.usage, state.apps) {
        val labels = state.apps.associate { it.component.packageName to it.label }
        state.usage.entries.sortedByDescending { it.value }.take(3).mapNotNull { (p, ms) -> labels[p]?.let { it to (ms / 60_000L).toInt() } }
    }
    val plan = s.planFor(tomorrow)
    val undone = goals.count { !it.done && plan.none { p -> p.text == it.text } }

    FullScreenOverlay(title = stringResource(R.string.review_title), onClose = onClose) {
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(
                        label = stringResource(R.string.review_tasks),
                        value = if (goals.isEmpty()) "–" else "$done / ${goals.size}",
                        sub = when {
                            frog?.done == true -> stringResource(R.string.review_frog_eaten)
                            frog != null -> stringResource(R.string.review_frog_open)
                            else -> stringResource(R.string.review_no_tasks)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = stringResource(R.string.review_focus),
                        value = formatDuration(focusMin),
                        sub = stringResource(R.string.review_rounds, rounds),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(
                        label = stringResource(R.string.usage_title),
                        value = if (state.usageAccess) formatDuration(screenMin) else "–",
                        sub = listOfNotNull(
                            avgMin?.let { stringResource(R.string.review_avg, formatDuration(it)) },
                            s.screenGoal.takeIf { it > 0 }?.let { stringResource(R.string.review_goal, formatDuration(it)) },
                        ).joinToString("  ·  ").ifEmpty { " " },
                        valueColor = if (s.screenGoal > 0 && screenMin > s.screenGoal) Color(0xFFFF8A80) else null,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = stringResource(R.string.review_resisted),
                        value = "${s.resistedFor(today)}×",
                        sub = if (streak > 0) stringResource(R.string.review_streak, streak) else " ",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            // One honest sentence about the day.
            item {
                val lines = buildList {
                    when {
                        frog?.done == true -> add(stringResource(R.string.review_msg_frog))
                        frog != null -> add(stringResource(R.string.review_msg_no_frog))
                    }
                    if (avgMin != null && avgMin > 0 && state.usageAccess) {
                        val diff = ((screenMin - avgMin) * 100f / avgMin).toInt()
                        if (diff <= -10) add(stringResource(R.string.review_msg_less, -diff))
                        if (diff >= 10) add(stringResource(R.string.review_msg_more, diff))
                    }
                    if (goalStreak >= 2) add(stringResource(R.string.screen_goal_streak, goalStreak))
                }
                if (lines.isNotEmpty()) {
                    Text(
                        lines.joinToString("\n"),
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp),
                        style = TextStyle(color = Ink, fontSize = 17.sp, lineHeight = 25.sp),
                    )
                }
            }
            if (topApps.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.review_top_apps)) }
                itemsIndexed(topApps) { _, (label, minutes) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Ink, fontSize = 17.sp))
                        Text(formatDuration(minutes), style = TextStyle(color = Dim, fontSize = 15.sp))
                    }
                }
            }

            // ---- tomorrow ----
            item { SectionHeader(stringResource(R.string.review_plan)) }
            item {
                TodayFrame(Modifier.padding(horizontal = 16.dp)) {
                    plan.forEachIndexed { i, g ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            GoalCheck(if (g.frog) GoalMarker.FROG else GoalMarker.IMPORTANT, done = false)
                            Spacer(Modifier.width(12.dp))
                            Text(g.text, modifier = Modifier.weight(1f), style = TextStyle(color = Ink, fontSize = 17.sp))
                            Text(
                                "✕",
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { edits.removePlan(i) }.padding(10.dp),
                                style = TextStyle(color = Dim, fontSize = 14.sp),
                            )
                        }
                    }
                    if (plan.none { it.frog }) {
                        AddGoalField(GoalMarker.FROG, stringResource(R.string.review_plan_frog_hint)) { edits.addPlan(it, frog = true) }
                    }
                    if (plan.count { !it.frog } < MAX_IMPORTANT) {
                        AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.review_plan_important_hint)) { edits.addPlan(it, frog = false) }
                    }
                }
            }
            if (undone > 0) {
                item {
                    Pill(
                        stringResource(R.string.review_carry_over, undone),
                        modifier = Modifier.padding(top = 12.dp, start = 20.dp),
                        onClick = edits::carryOverUndone,
                    )
                }
            }
            item { BodyText(stringResource(R.string.review_plan_help), Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp)) }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, sub: String, modifier: Modifier = Modifier, valueColor: Color? = null) {
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Ink.copy(alpha = if (LocalPalette.current.shadowed) 0.12f else 0.07f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(label.uppercase(), maxLines = 1, style = TextStyle(color = Dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp))
        Text(
            value,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
            style = TextStyle(color = valueColor ?: Ink, fontSize = 26.sp, fontWeight = FontWeight.Light),
        )
        Text(sub, maxLines = 2, style = TextStyle(color = Dim, fontSize = 13.sp, lineHeight = 17.sp))
    }
}

/**
 * "Später": ideas and tasks that are not for today (from search or typed here). 🐸 / ★ moves
 * one onto Today when there is room.
 */
@Composable
internal fun InboxScreen(state: UiState, edits: LauncherEdits, onClose: () -> Unit) {
    val s = state.settings
    val goals = s.goalsFor(todayIso())
    val frogFree = goals.none { it.frog }
    val importantFree = goals.count { !it.frog } < MAX_IMPORTANT
    FullScreenOverlay(title = stringResource(R.string.inbox_title), onClose = onClose) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
            item {
                TodayFrame(Modifier) {
                    AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.inbox_hint), edits::addToInbox)
                }
            }
            item { BodyText(stringResource(R.string.inbox_help), Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) }
            if (s.inbox.isEmpty()) {
                item { BodyText(stringResource(R.string.inbox_empty), Modifier.padding(horizontal = 8.dp, vertical = 16.dp)) }
            }
            itemsIndexed(s.inbox, key = { i, t -> "$i:$t" }) { i, text ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp))
                        .background(Ink.copy(alpha = 0.05f)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text, modifier = Modifier.weight(1f), style = TextStyle(color = Ink, fontSize = 17.sp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("🐸", enabled = frogFree) { edits.promoteInbox(i, frog = true) }
                        Pill("★", enabled = importantFree) { edits.promoteInbox(i, frog = false) }
                        Pill("✕") { edits.removeInbox(i) }
                    }
                }
            }
        }
    }
}

// ---- settings (Einstellungen → Produktivität) -------------------------------------------

internal fun LazyListScope.focusSettingsItems(state: UiState, edits: LauncherEdits) {
    item { SectionHeader(stringResource(R.string.focus_settings)) }
    item {
        OptionRow(stringResource(R.string.focus_length)) {
            FocusPreset.entries.forEach { p ->
                Pill("${p.focusMin} | ${p.breakMin} min", selected = state.settings.focusPreset == p) { edits.setFocusPreset(p) }
            }
        }
    }
    item {
        OptionRow(stringResource(R.string.focus_rounds)) {
            listOf(2, 3, 4, 6).forEach { r ->
                Pill("$r", selected = state.settings.focusRounds == r) { edits.setFocusRounds(r) }
            }
        }
    }
    item { BodyText(stringResource(R.string.focus_help), Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)) }
}

internal fun LazyListScope.screenGoalItems(state: UiState, edits: LauncherEdits) {
    item {
        OptionRow(stringResource(R.string.screen_goal)) {
            listOf(0, 60, 90, 120, 180, 240).forEach { m ->
                Pill(if (m == 0) stringResource(R.string.off) else formatDuration(m), selected = state.settings.screenGoal == m) {
                    edits.setScreenGoal(m)
                }
            }
        }
    }
    item { BodyText(stringResource(R.string.screen_goal_help), Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)) }
}

internal fun LazyListScope.reviewSettingsItems(state: UiState, edits: LauncherEdits, onOpenReview: () -> Unit) {
    item { SectionHeader(stringResource(R.string.review_title)) }
    item {
        Column(Modifier.padding(horizontal = 24.dp)) {
            SwitchRow(stringResource(R.string.review_settings_switch), state.settings.eveningReview, edits::setEveningReview)
            Pill(stringResource(R.string.review_open_now), modifier = Modifier.padding(top = 4.dp), onClick = onOpenReview)
        }
    }
}

internal fun LazyListScope.windDownItems(state: UiState, edits: LauncherEdits) {
    val s = state.settings
    item { SectionHeader(stringResource(R.string.winddown)) }
    item {
        OptionRow(stringResource(R.string.winddown_start)) {
            Pill(stringResource(R.string.off), selected = s.windDownStart < 0) { edits.setWindDown(-1, s.windDownEnd) }
            listOf(21 * 60 + 30, 22 * 60, 22 * 60 + 30, 23 * 60, 23 * 60 + 30).forEach { m ->
                Pill(formatMinuteOfDay(m), selected = s.windDownStart == m) { edits.setWindDown(m, s.windDownEnd) }
            }
        }
    }
    if (s.windDownStart >= 0) {
        item {
            OptionRow(stringResource(R.string.winddown_end)) {
                listOf(5 * 60 + 30, 6 * 60, 6 * 60 + 30, 7 * 60, 7 * 60 + 30, 8 * 60).forEach { m ->
                    Pill(formatMinuteOfDay(m), selected = s.windDownEnd == m) { edits.setWindDown(s.windDownStart, m) }
                }
            }
        }
    }
    item { BodyText(stringResource(R.string.winddown_help), Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)) }
    item { Spacer(Modifier.height(4.dp)) }
}
