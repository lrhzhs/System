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
import dev.cascade.launcher.MAX_GOALS
import dev.cascade.launcher.R
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.Goal
import kotlinx.coroutines.delay

/**
 * "Heute": at most three goals for today, right on the home screen. Few on purpose: three
 * things you actually finish beat a long list. They reset at midnight.
 * Tap = done / not done, long-press = remove.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TodayCard(goals: List<Goal>, edits: LauncherEdits, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val done = goals.count { it.done }
    val progress by animateFloatAsState(
        if (goals.isEmpty()) 0f else done.toFloat() / goals.size,
        tween(500, easing = FastOutSlowInEasing),
        label = "progress",
    )
    val accent = Accent
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Ink.copy(alpha = if (LocalPalette.current.shadowed) 0.12f else 0.07f))
            .border(1.dp, Ink.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.today_title).uppercase(),
                modifier = Modifier.weight(1f),
                style = TextStyle(color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp),
            )
            if (goals.isNotEmpty()) {
                Text(
                    stringResource(R.string.today_progress, done, goals.size),
                    style = TextStyle(color = Dim, fontSize = 12.sp),
                )
            }
        }
        // Progress line that fills as goals get done.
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

        goals.forEachIndexed { index, goal ->
            GoalRow(
                goal = goal,
                onToggle = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    edits.toggleGoal(index)
                },
                onRemove = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    edits.removeGoal(index)
                },
            )
        }

        AnimatedVisibility(goals.isNotEmpty() && done == goals.size, enter = fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(R.string.today_done),
                modifier = Modifier.padding(top = 6.dp),
                style = TextStyle(color = Accent, fontSize = 15.sp),
            )
        }
        if (goals.size < MAX_GOALS) {
            AddGoalField(
                hint = stringResource(if (goals.isEmpty()) R.string.today_hint else R.string.today_add),
                onAdd = edits::addGoal,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GoalRow(goal: Goal, onToggle: () -> Unit, onRemove: () -> Unit) {
    val fill by animateColorAsState(if (goal.done) Accent else Color.Transparent, label = "check")
    val checkScale by animateFloatAsState(if (goal.done) 1f else 0f, tween(250), label = "tick")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onToggle, onLongClick = onRemove)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(fill)
                .border(1.5.dp, if (goal.done) Accent else Ink.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "✓",
                modifier = Modifier.graphicsLayer { scaleX = checkScale; scaleY = checkScale },
                style = TextStyle(color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold),
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            goal.text,
            style = TextStyle(
                color = if (goal.done) Dim else Ink,
                fontSize = 18.sp,
                textDecoration = if (goal.done) TextDecoration.LineThrough else null,
            ),
        )
    }
}

@Composable
private fun AddGoalField(hint: String, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val submit = {
        if (text.isNotBlank()) onAdd(text)
        text = ""
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(22.dp).border(1.5.dp, Ink.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("+", style = TextStyle(color = Dim, fontSize = 15.sp))
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
            if (text.isEmpty()) Text(hint, style = TextStyle(color = Dim, fontSize = 17.sp))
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
