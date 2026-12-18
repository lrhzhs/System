package dev.cascade.launcher.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.FocusPhase
import dev.cascade.launcher.data.FocusPreset
import dev.cascade.launcher.data.FocusSession
import dev.cascade.launcher.data.LauncherSettings
import kotlinx.coroutines.delay

/** Calm teal for breaks, so focus (accent) and break are told apart at a glance. */
internal val BreakColor = Color(0xFF7FD6C2)
private val AmberColor = Color(0xFFFFC266)
private val OverGoalColor = Color(0xFFFF8A80)

/** Ticks once a second while [running]; reads the time from [LocalClock]. */
@Composable
internal fun rememberSecondTicker(running: Boolean): Long {
    val clock = LocalClock.current
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(running, clock) {
        now = clock()
        while (running) {
            delay(1_000 - now % 1_000)
            now = clock()
        }
    }
    return now
}

internal fun formatClock(ms: Long): String {
    val total = ((ms + 999) / 1_000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/**
 * The running focus session on home: a ring that empties with the phase, the time left, the
 * task, the rounds as dots, and pause / stop.
 */
@Composable
internal fun FocusSessionCard(session: FocusSession, edits: LauncherEdits, modifier: Modifier = Modifier) {
    val now = rememberSecondTicker(!session.paused)
    val phase = session.phaseAt(now)
    val onBreak = phase.kind == FocusPhase.Kind.BREAK
    val color by animateColorAsState(if (onBreak) BreakColor else Accent, tween(600), label = "phaseColor")
    val progress by animateFloatAsState(phase.progress, tween(900), label = "ring")

    TodayFrame(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                val track = Ink.copy(alpha = 0.10f)
                Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                    val stroke = 7.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                    // What is left of the phase, shrinking clockwise from 12 o'clock.
                    drawArc(
                        color, -90f + 360f * progress, 360f * (1f - progress), false,
                        Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        formatClock(phase.remainingMs),
                        style = TextStyle(color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Light, letterSpacing = 0.5.sp),
                    )
                    Text(
                        stringResource(
                            when {
                                session.paused -> R.string.focus_paused
                                onBreak -> R.string.focus_phase_break
                                else -> R.string.focus_phase_focus
                            },
                        ).uppercase(),
                        style = TextStyle(color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.focus_round, phase.round, session.rounds).uppercase(),
                    style = TextStyle(color = Dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
                )
                Text(
                    session.task.ifBlank { stringResource(R.string.focus_no_task) },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                    style = TextStyle(color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium),
                )
                RoundDots(session.rounds, phase.completedRounds, color, Modifier.padding(top = 8.dp))
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (session.paused) {
                        Pill(stringResource(R.string.focus_resume), selected = true, onClick = edits::resumeFocusSession)
                    } else {
                        Pill(stringResource(R.string.focus_pause), onClick = edits::pauseFocusSession)
                    }
                    Pill(stringResource(R.string.focus_stop), onClick = edits::stopFocusSession)
                }
            }
        }
    }
}

@Composable
private fun RoundDots(rounds: Int, done: Int, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(rounds) { i ->
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (i < done) color else Color.Transparent)
                    .border(1.dp, if (i < done) color else Ink.copy(alpha = 0.3f), CircleShape),
            )
        }
    }
}

/**
 * The "Fokus" chip: picks the session length (25 | 5, 50 | 10, 90 | 15) and starts it. Hidden
 * while a session runs (the ring card shows it); a timed focus from older versions still shows
 * "until 16:30 ✕".
 */
@Composable
internal fun FocusChip(settings: LauncherSettings, edits: LauncherEdits) {
    if (settings.focusSession != null) return
    val clock = LocalClock.current
    var now by remember { mutableLongStateOf(clock()) }
    val until = settings.focusUntil
    LaunchedEffect(until) {
        while (true) {
            now = clock()
            if (until <= now) break
            delay((until - now).coerceAtMost(30_000))
        }
    }
    var choosing by remember { mutableStateOf(false) }
    when {
        until > now -> Pill(
            stringResource(R.string.focus_until, formatClockTime(until)) + "  ✕",
            selected = true,
            onClick = edits::stopFocus,
        )
        choosing -> {
            FocusPreset.entries.forEach { p ->
                Pill("${p.focusMin} | ${p.breakMin}", selected = p == settings.focusPreset) {
                    choosing = false
                    edits.startFocusSession("", p)
                }
            }
            Pill("✕") { choosing = false }
        }
        else -> Pill("▶  " + stringResource(R.string.focus)) { choosing = true }
    }
}

internal fun formatClockTime(millis: Long): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(millis))

/**
 * "⏱ 1 h 20 min": today's screen time. With a daily goal it fills up like a bar and turns
 * amber from 80 % and red above the goal.
 */
@Composable
internal fun ScreenTimeChip(totalMinutes: Int, goalMinutes: Int, onClick: () -> Unit) {
    if (goalMinutes <= 0) {
        Pill("⏱ " + formatDuration(totalMinutes), onClick = onClick)
        return
    }
    val ratio = totalMinutes.toFloat() / goalMinutes
    val color = when {
        ratio > 1f -> OverGoalColor
        ratio >= 0.8f -> AmberColor
        else -> Accent
    }
    val fill by animateFloatAsState(ratio.coerceIn(0f, 1f), tween(700), label = "goal")
    Column(
        Modifier
            .glass(RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Text(
            stringResource(R.string.screen_goal_chip, formatDuration(totalMinutes), formatDuration(goalMinutes)),
            style = TextStyle(color = if (ratio > 1f) OverGoalColor else Ink, fontSize = 13.sp),
            maxLines = 1,
            softWrap = false,
        )
        Box(
            Modifier
                .padding(top = 3.dp)
                .width(72.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(Ink.copy(alpha = 0.12f)),
        ) {
            Box(Modifier.fillMaxWidth(fill).height(3.dp).background(color))
        }
    }
}

/** "Schlafenszeit" on home: a soft card instead of the busy chips. */
@Composable
internal fun WindDownBanner(endMinute: Int, modifier: Modifier = Modifier) {
    TodayFrame(modifier) {
        Text(stringResource(R.string.winddown_title), style = TextStyle(color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Medium))
        BodyText(stringResource(R.string.winddown_text, formatMinuteOfDay(endMinute)), Modifier.padding(top = 4.dp))
    }
}

/**
 * Opening a distracting app (one with a limit or a pause) during focus: a calm reminder first.
 * "Back to focus" counts as resisted; "Open anyway" unlocks after a short wait.
 */
@Composable
internal fun FocusBlockScreen(
    app: AppEntry,
    settings: LauncherSettings,
    onBack: () -> Unit,
    onOpen: () -> Unit,
) {
    var wait by remember(app.key) { mutableIntStateOf(FOCUS_BLOCK_WAIT_SECONDS) }
    LaunchedEffect(app.key) {
        while (wait > 0) {
            delay(1000)
            wait--
        }
    }
    val now = rememberSecondTicker(true)
    val session = settings.focusSession
    val left = session?.phaseAt(now)?.remainingMs ?: (settings.focusUntil - now).coerceAtLeast(0)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.9f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text("🎯", style = TextStyle(fontSize = 56.sp))
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.focus_block_title),
                textAlign = TextAlign.Center,
                style = TextStyle(color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Light),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.focus_block_text, formatClock(left), app.label),
                textAlign = TextAlign.Center,
                style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp, lineHeight = 22.sp),
            )
            if (!session?.task.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.focus_block_task, session!!.task),
                    textAlign = TextAlign.Center,
                    style = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium),
                )
            }
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(stringResource(R.string.focus_block_back), selected = true, onClick = onBack)
                Pill(
                    if (wait > 0) stringResource(R.string.focus_block_open_wait, wait) else stringResource(R.string.focus_block_open),
                    enabled = wait == 0,
                    onClick = onOpen,
                )
            }
        }
    }
}

private const val FOCUS_BLOCK_WAIT_SECONDS = 10

/** No app name starts with the text (or one of its words does): it's not an app search. */
internal fun isWeakMatch(results: List<AppEntry>, query: String): Boolean {
    val q = dev.cascade.launcher.data.normalize(query)
    if (q.contains(' ')) return true
    return results.none { app ->
        app.searchKey.startsWith(q) || app.searchKey.split(' ', '-', '.', '_').any { it.startsWith(q) }
    }
}

/** "＋ Als Aufgabe: …" and "▶ Fokus 25 min: …" for the search text. */
@Composable
internal fun QuickCaptureRows(text: String, focusMinutes: Int, onCaptureTask: (String) -> Unit, onFocusOn: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        CaptureRow("＋", stringResource(R.string.capture_task, text), primary = true) { onCaptureTask(text) }
        Spacer(Modifier.height(6.dp))
        CaptureRow("▶", stringResource(R.string.capture_focus, focusMinutes, text), primary = false) { onFocusOn(text) }
    }
}

@Composable
private fun CaptureRow(glyph: String, label: String, primary: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (primary) Accent.copy(alpha = 0.16f) else Ink.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (primary) Accent else Ink.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, style = TextStyle(color = if (primary) OnAccent else Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Ink, fontSize = 16.sp))
    }
}
