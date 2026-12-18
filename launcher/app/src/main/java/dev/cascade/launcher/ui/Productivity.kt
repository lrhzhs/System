package dev.cascade.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.MAX_IMPORTANT
import dev.cascade.launcher.R
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.Goal
import kotlinx.coroutines.delay

/**
 * "Heute": the frog (the hardest, most important task, done first, as in "Eat That Frog")
 * plus at most two other important tasks. Few on purpose: three things you actually finish
 * beat a long list. They reset at midnight. Tap = done / not done, long-press = remove.
 * The frog row can start focus mode directly.
 */
@Composable
internal fun TodayCard(
    goals: List<Goal>,
    edits: LauncherEdits,
    focusActive: Boolean,
    modifier: Modifier = Modifier,
    /** Days in a row with the frog done (shown as 🔥 from 2). */
    frogStreak: Int = 0,
    /** Items waiting in "Später". */
    inboxCount: Int = 0,
    onOpenInbox: (() -> Unit)? = null,
    /** Length of a focus phase, for the frog's start button. */
    focusMinutes: Int = 25,
) {
    val haptics = LocalHapticFeedback.current
    val done = goals.count { it.done }
    val progress by animateFloatAsState(
        if (goals.isEmpty()) 0f else done.toFloat() / goals.size,
        tween(500, easing = FastOutSlowInEasing),
        label = "progress",
    )
    // Tasks from before frogs existed: with three of them, the first one counts as the frog.
    val frogIndex = goals.indexOfFirst { it.frog }.takeIf { it >= 0 } ?: if (goals.size > MAX_IMPORTANT) 0 else -1
    val importantIndices = goals.indices.filter { it != frogIndex }.take(MAX_IMPORTANT)
    val frog = goals.getOrNull(frogIndex)
    val accent = Accent

    TodayFrame(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.today_title).uppercase(),
                style = TextStyle(color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp),
            )
            // Streak of eaten frogs: a small reason to do it first again tomorrow.
            Text(
                if (frogStreak >= 2) "   🔥 $frogStreak" else "",
                modifier = Modifier.weight(1f),
                style = TextStyle(color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            )
            if (goals.isNotEmpty()) {
                Text(stringResource(R.string.today_progress, done, goals.size), style = TextStyle(color = Dim, fontSize = 12.sp))
            }
            if (onOpenInbox != null) {
                Spacer(Modifier.width(10.dp))
                Text(
                    if (inboxCount > 0) stringResource(R.string.today_later_count, inboxCount) else stringResource(R.string.inbox_title),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Ink.copy(alpha = 0.08f))
                        .clickable(onClick = onOpenInbox)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    style = TextStyle(color = Ink, fontSize = 12.sp),
                )
            }
        }
        // Progress line that fills as tasks get done.
        Box(
            Modifier
                .padding(top = 10.dp, bottom = 6.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(Ink.copy(alpha = 0.10f))
                .drawBehind {
                    drawRect(
                        Brush.horizontalGradient(listOf(accent.copy(alpha = 0.6f), accent)),
                        size = size.copy(width = size.width * progress),
                    )
                },
        )

        val toggle = { i: Int -> haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); edits.toggleGoal(i) }
        val remove = { i: Int -> haptics.performHapticFeedback(HapticFeedbackType.LongPress); edits.removeGoal(i) }

        // 1) The frog.
        if (frog != null) {
            GoalRow(
                goal = frog,
                marker = GoalMarker.FROG,
                onToggle = { toggle(frogIndex) },
                onRemove = { remove(frogIndex) },
                trailing = if (!frog.done && !focusActive) {
                    { Pill(stringResource(R.string.today_focus_min, focusMinutes)) { edits.startFocusSession(frog.text, null) } }
                } else null,
            )
        } else {
            AddGoalField(GoalMarker.FROG, stringResource(R.string.today_frog_hint)) { edits.addGoal(it, frog = true) }
        }
        AnimatedVisibility(frog?.done == true && done < goals.size, enter = fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(R.string.today_frog_done),
                modifier = Modifier.padding(start = 36.dp, bottom = 2.dp),
                style = TextStyle(color = Accent, fontSize = 13.sp),
            )
        }

        // 2) Up to two important tasks.
        importantIndices.forEach { i ->
            GoalRow(goal = goals[i], marker = GoalMarker.IMPORTANT, onToggle = { toggle(i) }, onRemove = { remove(i) })
        }
        if (importantIndices.size < MAX_IMPORTANT) {
            AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.today_important_hint)) { edits.addGoal(it, frog = false) }
        }

        AnimatedVisibility(goals.isNotEmpty() && done == goals.size, enter = fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(R.string.today_done),
                modifier = Modifier.padding(top = 6.dp),
                style = TextStyle(color = Accent, fontSize = 15.sp),
            )
        }
    }
}

/**
 * The Today card showing another app's widget instead (e.g. ForestTask's frog / important
 * list), so the tasks stay in that app and are always current.
 */
@Composable
internal fun TodayWidgetCard(
    id: Int,
    widgets: WidgetController,
    onChange: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TodayFrame(modifier) {
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.today_title).uppercase(),
                style = TextStyle(color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp),
            )
            Text(
                widgets.label(id)?.let { "  ·  $it" }.orEmpty(),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                style = TextStyle(color = Dim, fontSize = 12.sp),
            )
            if (widgets.canConfigure(id)) {
                Pill(stringResource(R.string.today_widget_filter), onClick = { widgets.configure(id) })
                Spacer(Modifier.width(6.dp))
            }
            Pill(stringResource(R.string.change), onClick = onChange)
        }
        WidgetCard(id, widgets.defaultHeightDp(id).coerceIn(140, 320), widgets)
    }
}

@Composable
internal fun TodayFrame(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Ink.copy(alpha = if (LocalPalette.current.shadowed) 0.12f else 0.07f))
            .border(1.dp, Ink.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        content = content,
    )
}

internal enum class GoalMarker { FROG, IMPORTANT }


/** Round check box; the frog's is green with a frog, important ones carry a star. */
@Composable
internal fun GoalCheck(marker: GoalMarker, done: Boolean) {
    val ring = if (marker == GoalMarker.FROG) FrogGreen else Ink.copy(alpha = 0.5f)
    val fill by animateColorAsState(
        when {
            done && marker == GoalMarker.FROG -> FrogGreen
            done -> Accent
            marker == GoalMarker.FROG -> FrogGreen.copy(alpha = 0.18f)
            else -> Color.Transparent
        },
        label = "check",
    )
    Box(
        Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.5.dp, if (done && marker != GoalMarker.FROG) Accent else ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            when {
                done -> "✓"
                marker == GoalMarker.FROG -> "🐸"
                else -> "★"
            },
            style = TextStyle(
                color = if (done) (if (marker == GoalMarker.FROG) Color(0xFF06210F) else OnAccent) else Dim,
                fontSize = if (!done && marker == GoalMarker.FROG) 13.sp else 12.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GoalRow(
    goal: Goal,
    marker: GoalMarker,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onToggle, onLongClick = onRemove)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GoalCheck(marker, goal.done)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (marker == GoalMarker.FROG) {
                Text(
                    stringResource(R.string.today_frog_label).uppercase(),
                    style = TextStyle(color = FrogGreen, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
                )
            }
            Text(
                goal.text,
                style = TextStyle(
                    color = if (goal.done) Dim else Ink,
                    fontSize = if (marker == GoalMarker.FROG) 19.sp else 17.sp,
                    fontWeight = if (marker == GoalMarker.FROG && !goal.done) FontWeight.Medium else FontWeight.Normal,
                    textDecoration = if (goal.done) TextDecoration.LineThrough else null,
                ),
            )
        }
        trailing?.invoke()
    }
}

private val FrogGreen = Color(0xFF7BD88F)

@Composable
internal fun AddGoalField(marker: GoalMarker, hint: String, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) onAdd(text)
        text = ""
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(24.dp)
                .border(1.5.dp, if (marker == GoalMarker.FROG) FrogGreen.copy(alpha = 0.6f) else Ink.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (marker == GoalMarker.FROG) "🐸" else "+", style = TextStyle(color = Dim, fontSize = 12.sp))
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
            if (text.isEmpty()) Text(hint, style = TextStyle(color = Dim, fontSize = 16.sp))
            BasicTextField(
                value = text,
                onValueChange = { text = it.take(80) },
                singleLine = true,
                textStyle = TextStyle(color = Ink, fontSize = 17.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * "Bewusst öffnen": before an app the user marked opens, a breathing circle and five seconds.
 * Enough to notice "I'm opening this out of habit", short enough not to annoy. Choosing
 * "Not now" is counted, a small win shown here.
 */
@Composable
internal fun MindfulPause(app: AppEntry, resistedToday: Int, onOpen: () -> Unit, onCancel: () -> Unit) {
    var left by remember(app.key) { mutableIntStateOf(MINDFUL_SECONDS) }
    LaunchedEffect(app.key) {
        while (left > 0) {
            delay(1000)
            left--
        }
    }
    val breath = rememberInfiniteTransition(label = "breath")
    // 4 s in, 4 s out: slow enough to actually breathe along.
    val scale by breath.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "scale",
    )
    val accent = Accent
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text(
                stringResource(R.string.mindful_title),
                style = TextStyle(color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.mindful_text, app.label),
                textAlign = TextAlign.Center,
                style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp),
            )
            Box(Modifier.size(240.dp).padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(190.dp)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .drawBehind {
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.18f), Color.Transparent),
                                    center = Offset(size.width / 2, size.height / 2),
                                    radius = size.minDimension / 2,
                                ),
                            )
                            drawCircle(accent.copy(alpha = 0.5f), radius = size.minDimension / 2 * 0.98f, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                        },
                )
                Text(
                    if (left > 0) "$left" else "✓",
                    style = TextStyle(color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraLight),
                )
            }
            Text(
                stringResource(R.string.mindful_wait, left),
                style = TextStyle(color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp),
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(stringResource(R.string.mindful_cancel), selected = true, onClick = onCancel)
                Pill(stringResource(R.string.mindful_open), enabled = left == 0, onClick = onOpen)
            }
            if (resistedToday > 0) {
                Spacer(Modifier.height(20.dp))
                Text(
                    stringResource(R.string.mindful_resisted, resistedToday),
                    style = TextStyle(color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp),
                )
            }
        }
    }
}

private const val MINDFUL_SECONDS = 5
