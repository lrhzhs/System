package dev.cascade.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.cascade.launcher.data.Habit
import dev.cascade.launcher.data.frogIndex
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.MAX_IMPORTANT
import dev.cascade.launcher.R
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.Goal
import kotlinx.coroutines.delay

/**
 * "Heute" on the home screen: the frog (the hardest, most important task, done first, as in
 * "Eat That Frog"), at most two other important tasks, and the daily routines as small tokens.
 * Few on purpose: three things you actually finish beat a long list. Tap = done / not done;
 * long-press or "Aufgaben" opens the full list, where tasks can be edited, moved and removed.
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
    onOpenTasks: () -> Unit = {},
    onOpenLater: () -> Unit = onOpenTasks,
    /** Length of a focus phase, for the frog's start button. */
    focusMinutes: Int = 25,
    habits: List<Habit> = emptyList(),
) {
    val haptics = LocalHapticFeedback.current
    val done = goals.count { it.done }
    val frogIndex = goals.frogIndex(MAX_IMPORTANT)
    val importantIndices = goals.indices.filter { it != frogIndex }.take(MAX_IMPORTANT)
    val frog = goals.getOrNull(frogIndex)
    val allDone = goals.isNotEmpty() && done == goals.size
    val toggle = { i: Int -> haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); edits.toggleGoal(i) }

    Box(modifier) {
        TodayFrame(Modifier) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpenTasks),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TaskRing(done, goals.size, 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.today_title),
                        style = TextStyle(color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
                    )
                    Text(
                        stringResource(taskHeadline(goals, frog)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Dim, fontSize = 13.sp),
                    )
                }
                if (frogStreak >= 2) {
                    Text("🔥 $frogStreak", style = TextStyle(color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (inboxCount > 0) stringResource(R.string.today_later_count, inboxCount) else stringResource(R.string.tasks_all),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Ink.copy(alpha = 0.10f))
                        .clickable(onClick = if (inboxCount > 0) onOpenLater else onOpenTasks)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    style = TextStyle(color = Ink, fontSize = 13.sp),
                )
            }
            Spacer(Modifier.height(12.dp))

            // 1) The frog, on its own soft green ground.
            FrogGround(done = frog?.done == true) {
                if (frog != null) {
                    TaskLine(
                        goal = frog,
                        marker = GoalMarker.FROG,
                        onToggle = { toggle(frogIndex) },
                        onLongPress = onOpenTasks,
                        trailing = if (!frog.done && !focusActive) {
                            { StartButton(focusMinutes) { edits.startFocusSession(frog.text, null) } }
                        } else null,
                    )
                } else {
                    AddGoalField(GoalMarker.FROG, stringResource(R.string.today_frog_hint)) { edits.addGoal(it, frog = true) }
                }
            }
            Spacer(Modifier.height(4.dp))

            // 2) Up to two important tasks.
            importantIndices.forEach { i ->
                TaskLine(goals[i], GoalMarker.IMPORTANT, { toggle(i) }, onOpenTasks, Modifier.padding(horizontal = 12.dp))
            }
            if (importantIndices.size < MAX_IMPORTANT) {
                AddGoalField(
                    GoalMarker.IMPORTANT, stringResource(R.string.today_important_hint), Modifier.padding(horizontal = 12.dp),
                ) { edits.addGoal(it, frog = false) }
            }

            // 3) Routines as tokens.
            if (habits.isNotEmpty()) {
                val today = todayIso()
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    habits.forEach { h ->
                        HabitToken(h, done = today in h.days, size = 44.dp) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            edits.toggleHabit(h.id)
                        }
                    }
                }
            }
        }
        Celebration(allDone, Modifier.matchParentSize())
    }
}

/** One calm line about where the day stands. */
internal fun taskHeadline(goals: List<Goal>, frog: Goal?): Int = when {
    goals.isEmpty() -> R.string.tasks_head_empty
    goals.all { it.done } -> R.string.tasks_head_all
    frog != null && !frog.done -> R.string.tasks_head_frog
    frog != null -> R.string.tasks_head_rest
    else -> R.string.tasks_head_open
}

/** Finished / planned as a ring that fills up. */
@Composable
internal fun TaskRing(done: Int, total: Int, size: Dp, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(
        if (total == 0) 0f else done.toFloat() / total, tween(700, easing = FastOutSlowInEasing), label = "ring",
    )
    val track = Ink.copy(alpha = 0.12f)
    val accent = Accent
    Box(
        modifier.size(size).drawBehind {
            val w = this.size.minDimension * 0.095f
            val area = Size(this.size.width - w, this.size.height - w)
            val at = Offset(w / 2, w / 2)
            drawArc(track, 0f, 360f, false, at, area, style = Stroke(w))
            if (progress > 0f) {
                drawArc(
                    Brush.linearGradient(listOf(accent, lerp(accent, FrogGreen, 0.55f))),
                    -90f, 360f * progress, false, at, area, style = Stroke(w, cap = StrokeCap.Round),
                )
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (total == 0) "·" else "$done/$total",
            style = TextStyle(color = Ink, fontSize = (size.value * 0.27f).sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        )
    }
}

/** Soft green ground under the frog, so the one thing that matters most stands out. */
@Composable
internal fun FrogGround(done: Boolean, content: @Composable () -> Unit) {
    val strength by animateFloatAsState(if (done) 0.5f else 1f, tween(400), label = "ground")
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .drawBehind {
                drawRect(
                    Brush.horizontalGradient(
                        listOf(FrogGreen.copy(alpha = 0.24f * strength), FrogGreen.copy(alpha = 0.07f * strength)),
                    ),
                )
            }
            .border(1.dp, FrogGreen.copy(alpha = 0.22f), shape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) { content() }
}

/** "▶ 25": starts a focus round for the frog. */
@Composable
private fun StartButton(minutes: Int, onClick: () -> Unit) {
    val label = stringResource(R.string.today_focus_min, minutes)
    Text(
        "▶  $minutes min",
        modifier = Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(50))
            .background(FrogGreen)
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        maxLines = 1,
        style = TextStyle(color = OnFrog, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    )
}

/** A routine as a round token: its emoji (or first letter), filled once it is done today. */
@Composable
internal fun HabitToken(habit: Habit, done: Boolean, size: Dp, onClick: () -> Unit) {
    val fill by animateFloatAsState(if (done) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "token")
    val accent = Accent
    val ink = Ink
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.07f))
            .drawBehind {
                // Fills from the middle; a ring marks it as done.
                drawCircle(accent.copy(alpha = 0.32f), radius = this.size.minDimension / 2 * fill.coerceAtLeast(0f))
                val w = 2.dp.toPx()
                drawCircle(accent.copy(alpha = fill.coerceIn(0f, 1f)), radius = this.size.minDimension / 2 - w / 2, style = Stroke(w))
            }
            .clickable(onClickLabel = habit.label, onClick = onClick)
            .semantics { contentDescription = habit.label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            habit.emoji ?: habit.label.take(1).uppercase(),
            style = TextStyle(color = ink, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Medium),
        )
    }
}

/**
 * Leaves and sparks rising once when [play] turns true (all tasks done). Draws nothing at rest
 * and never when the card is opened already finished.
 */
@Composable
internal fun Celebration(play: Boolean, modifier: Modifier = Modifier) {
    val enabled = rememberAnimationsEnabled()
    val progress = remember { Animatable(1f) }
    var before by remember { mutableStateOf(play) }
    LaunchedEffect(play) {
        if (play && !before && enabled) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(1900, easing = LinearOutSlowInEasing))
        }
        before = play
    }
    val colors = listOf(FrogGreen, Accent, Color(0xFFFFD27A), Color(0xFFFF9FB2))
    val bits = remember { List(30) { FloatArray(5) { Random.nextFloat() } } }
    Canvas(modifier) {
        val f = progress.value
        if (f >= 1f) return@Canvas
        bits.forEachIndexed { i, b ->
            val x = size.width * (0.08f + 0.84f * b[0]) + sin((f * 5f + b[3]) * 6.28f) * 10.dp.toPx()
            val y = size.height * (0.95f - f * (0.55f + 0.75f * b[1]))
            val s = (3f + 5f * b[2]).dp.toPx()
            rotate(360f * (b[4] + f * 1.6f), Offset(x, y)) {
                drawOval(colors[i % colors.size].copy(alpha = (1f - f) * 0.95f), Offset(x - s, y - s * 0.45f), Size(2 * s, s * 0.9f))
            }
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
            .glass(RoundedCornerShape(28.dp))
            .padding(14.dp),
        content = content,
    )
}

internal enum class GoalMarker { FROG, IMPORTANT }


internal val FrogGreen = Color(0xFF7BD88F)
internal val OnFrog = Color(0xFF06210F)

/**
 * Round check box; the frog's is green with a frog, important ones carry a star. Ticking it
 * draws the check mark stroke by stroke and throws a few sparks.
 */
@Composable
internal fun GoalCheck(marker: GoalMarker, done: Boolean, size: Dp = 26.dp) {
    val frog = marker == GoalMarker.FROG
    val tone = if (frog) FrogGreen else Accent
    val ring = if (frog) FrogGreen else Ink.copy(alpha = 0.45f)
    val onTone = if (frog) OnFrog else OnAccent
    val tick by animateFloatAsState(if (done) 1f else 0f, tween(320, easing = FastOutSlowInEasing), label = "tick")
    val enabled = rememberAnimationsEnabled()
    val burst = remember { Animatable(1f) }
    var before by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        if (done && !before && enabled) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(620, easing = LinearOutSlowInEasing))
        }
        before = done
    }
    Box(
        Modifier.size(size).drawBehind {
            val r = this.size.minDimension / 2
            val line = 1.6.dp.toPx()
            drawCircle(tone.copy(alpha = if (frog) 0.18f else 0f))
            drawCircle(ring, r - line / 2, style = Stroke(line))
            drawCircle(tone, r * tick)
            if (tick > 0f) {
                // Check mark as two strokes, drawn along with the fill.
                val a = Offset(r * 0.56f, r * 1.04f); val b = Offset(r * 0.88f, r * 1.36f); val c = Offset(r * 1.46f, r * 0.70f)
                val w = r * 0.21f
                val first = (tick / 0.4f).coerceIn(0f, 1f)
                drawLine(onTone, a, androidx.compose.ui.geometry.lerp(a, b, first), w, StrokeCap.Round)
                val second = ((tick - 0.4f) / 0.6f).coerceIn(0f, 1f)
                if (second > 0f) drawLine(onTone, b, androidx.compose.ui.geometry.lerp(b, c, second), w, StrokeCap.Round)
            }
            val f = burst.value
            if (f < 1f) {
                repeat(8) { i ->
                    val angle = i * 0.785f
                    val d = r * (1.1f + 1.0f * f)
                    drawCircle(tone.copy(alpha = 1f - f), r * 0.13f * (1f - f * 0.5f), Offset(center.x + cos(angle) * d, center.y + sin(angle) * d))
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (!done) {
            Text(
                if (frog) "🐸" else "★",
                style = TextStyle(color = Ink.copy(alpha = 0.5f), fontSize = (size.value * if (frog) 0.54f else 0.42f).sp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskLine(
    goal: Goal,
    marker: GoalMarker,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
                onLongClick = onLongPress,
            )
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GoalCheck(marker, goal.done)
        Spacer(Modifier.width(12.dp))
        TaskText(goal, marker, Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** A task's text; when it gets done, a line runs through it from left to right. */
@Composable
internal fun TaskText(goal: Goal, marker: GoalMarker, modifier: Modifier = Modifier) {
    val struck by animateFloatAsState(if (goal.done) 1f else 0f, tween(380, easing = FastOutSlowInEasing), label = "struck")
    val dim = Dim
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        goal.text,
        modifier = modifier.drawWithContent {
            drawContent()
            val l = layout ?: return@drawWithContent
            if (struck <= 0f) return@drawWithContent
            val total = (0 until l.lineCount).sumOf { (l.getLineRight(it) - l.getLineLeft(it)).toDouble() }.toFloat()
            var left = total * struck
            for (i in 0 until l.lineCount) {
                val width = l.getLineRight(i) - l.getLineLeft(i)
                val w = left.coerceIn(0f, width)
                if (w <= 0f) break
                val y = l.getLineTop(i) + (l.getLineBottom(i) - l.getLineTop(i)) * 0.54f
                drawLine(dim, Offset(l.getLineLeft(i), y), Offset(l.getLineLeft(i) + w, y), 1.4.dp.toPx(), StrokeCap.Round)
                left -= width
            }
        },
        onTextLayout = { layout = it },
        style = TextStyle(
            color = if (goal.done) dim else Ink,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = if (marker == GoalMarker.FROG) FontWeight.SemiBold else FontWeight.Normal,
        ),
    )
}

@Composable
internal fun AddGoalField(marker: GoalMarker, hint: String, modifier: Modifier = Modifier, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) onAdd(text)
        text = ""
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(26.dp)
                .border(1.5.dp, if (marker == GoalMarker.FROG) FrogGreen.copy(alpha = 0.6f) else Ink.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (marker == GoalMarker.FROG) "🐸" else "+", style = TextStyle(color = Dim, fontSize = 13.sp))
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
            if (text.isEmpty()) Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Dim, fontSize = 16.sp))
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
        // A visible way to save, not only the keyboard's "done" key.
        if (text.isNotBlank()) RoundMini("↑", stringResource(R.string.save), filled = true, onClick = submit)
    }
}

/** Small round button with one glyph. */
@Composable
internal fun RoundMini(glyph: String, description: String, filled: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (filled) Accent else Color.Transparent)
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = TextStyle(color = if (filled) OnAccent else Dim, fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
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
            .pauseBackdrop()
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
