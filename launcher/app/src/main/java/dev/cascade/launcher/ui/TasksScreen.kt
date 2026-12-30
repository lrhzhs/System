package dev.cascade.launcher.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.MAX_IMPORTANT
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.Goal
import dev.cascade.launcher.data.Habit
import dev.cascade.launcher.data.MAX_HABITS
import dev.cascade.launcher.data.dayStreak
import dev.cascade.launcher.data.frogIndex
import dev.cascade.launcher.data.taskWeek
import java.time.LocalDate
import kotlinx.coroutines.delay

/** Something that was just removed and can be brought back for a few seconds. */
private class Undo(val text: String, val restore: () -> Unit)

/**
 * "Aufgaben": the whole picture. On top how the day and the week went, then today's frog and
 * important tasks, the daily routines, and "Später" for everything that isn't for today.
 *
 * Swipe right = done, swipe left = remove (with undo), tap the text = edit, ⋮ = everything else.
 */
@Composable
internal fun TasksScreen(
    state: UiState,
    edits: LauncherEdits,
    startAtLater: Boolean,
    onPlan: () -> Unit,
    onClose: () -> Unit,
) {
    val s = state.settings
    val today = todayIso()
    val date = LocalDate.parse(today)
    val goals = s.goalsFor(today)
    val frogIndex = goals.frogIndex(MAX_IMPORTANT)
    val frog = goals.getOrNull(frogIndex)
    val important = goals.indices.filter { it != frogIndex }
    val frogFree = goals.none { it.frog }
    val importantFree = goals.count { !it.frog } < MAX_IMPORTANT
    val haptics = LocalHapticFeedback.current
    val tick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }

    var undo by remember { mutableStateOf<Undo?>(null) }
    var lastUndo by remember { mutableStateOf<Undo?>(null) }
    LaunchedEffect(undo) {
        if (undo != null) {
            lastUndo = undo
            delay(5_000)
            undo = null
        }
    }
    val listState = rememberLazyListState(if (startAtLater) 3 else 0)

    FullScreenOverlay(title = stringResource(R.string.tasks_title), onClose = onClose) {
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = 4.dp, bottom = 72.dp)) {
                item(key = "overview") { TasksOverview(goals, frog, frogStreak(state), s.taskWeek(date), date) }

                item(key = "today") {
                    SheetGroup(stringResource(R.string.today_title), trailing = { SmallLink(stringResource(R.string.review_plan), onPlan) }) {
                        Column(Modifier.animateContentSize(spring(stiffness = 500f))) {
                            FrogGround(done = frog?.done == true) {
                                if (frog != null) {
                                    key(frog.text) {
                                        TaskItem(
                                            goal = frog,
                                            marker = GoalMarker.FROG,
                                            onToggle = { tick(); edits.toggleGoal(frogIndex) },
                                            onEdit = { edits.editGoal(frogIndex, it) },
                                            onRemove = {
                                                edits.removeGoal(frogIndex)
                                                undo = Undo(frog.text) { edits.restoreGoal(frogIndex, frog) }
                                            },
                                            onLater = { edits.postponeGoal(frogIndex) },
                                            onMakeFrog = null,
                                        )
                                    }
                                } else {
                                    AddGoalField(GoalMarker.FROG, stringResource(R.string.today_frog_hint)) { edits.addGoal(it, frog = true) }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            important.forEach { i ->
                                val g = goals[i]
                                key(g.text) {
                                    Box(Modifier.padding(horizontal = 12.dp)) {
                                        TaskItem(
                                            goal = g,
                                            marker = GoalMarker.IMPORTANT,
                                            onToggle = { tick(); edits.toggleGoal(i) },
                                            onEdit = { edits.editGoal(i, it) },
                                            onRemove = {
                                                edits.removeGoal(i)
                                                undo = Undo(g.text) { edits.restoreGoal(i, g) }
                                            },
                                            onLater = { edits.postponeGoal(i) },
                                            onMakeFrog = { edits.makeFrog(i) },
                                        )
                                    }
                                }
                            }
                            if (importantFree) {
                                AddGoalField(
                                    GoalMarker.IMPORTANT, stringResource(R.string.today_important_hint), Modifier.padding(horizontal = 12.dp),
                                ) { edits.addGoal(it, frog = false) }
                            }
                        }
                    }
                }

                item(key = "habits") {
                    SheetGroup(stringResource(R.string.habits_title)) {
                        s.habits.forEachIndexed { i, h ->
                            key(h.id) {
                                HabitRow(
                                    habit = h,
                                    today = date,
                                    onToggle = { tick(); edits.toggleHabit(h.id) },
                                    onRemove = {
                                        edits.removeHabit(h.id)
                                        undo = Undo(h.name) { edits.restoreHabit(i, h) }
                                    },
                                )
                            }
                        }
                        if (s.habits.isEmpty()) {
                            BodyText(stringResource(R.string.habits_help))
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(R.string.habit_water, R.string.habit_read, R.string.habit_walk, R.string.habit_breathe).forEach { res ->
                                    val name = stringResource(res)
                                    Pill(name) { edits.addHabit(name) }
                                }
                            }
                        }
                        if (s.habits.size < MAX_HABITS) {
                            AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.habits_hint), onAdd = edits::addHabit)
                        }
                    }
                }

                item(key = "later") {
                    SheetGroup(stringResource(R.string.inbox_title)) {
                        Column(Modifier.animateContentSize(spring(stiffness = 500f))) {
                            AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.inbox_hint), onAdd = edits::addToInbox)
                            if (s.inbox.isEmpty()) BodyText(stringResource(R.string.inbox_help), Modifier.padding(top = 4.dp))
                            s.inbox.forEachIndexed { i, text ->
                                key(text) {
                                    GroupDivider(inset = 38.dp)
                                    LaterItem(
                                        text = text,
                                        frogFree = frogFree,
                                        importantFree = importantFree,
                                        onEdit = { edits.editInbox(i, it) },
                                        onToday = { asFrog -> tick(); edits.promoteInbox(i, asFrog) },
                                        onRemove = {
                                            edits.removeInbox(i)
                                            undo = Undo(text) { edits.restoreInbox(i, text) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                undo != null,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = 400f)) { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                UndoBar(lastUndo?.text.orEmpty()) { undo?.restore?.invoke(); undo = null }
            }
        }
    }
}

/** Ring for today, a line of encouragement and the week as bars. */
@Composable
private fun TasksOverview(goals: List<Goal>, frog: Goal?, streak: Int, week: List<Int>, today: LocalDate) {
    val done = goals.count { it.done }
    Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 22.dp)) {
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(30.dp)).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TaskRing(done, goals.size, 78.dp)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(taskHeadline(goals, frog)),
                        style = TextStyle(color = Ink, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
                    )
                    val sum = week.sum()
                    Text(
                        listOfNotNull(
                            if (sum > 0) stringResource(R.string.tasks_week, sum) else stringResource(R.string.tasks_week_none),
                            if (streak >= 2) stringResource(R.string.review_streak, streak) else null,
                        ).joinToString("  ·  "),
                        modifier = Modifier.padding(top = 4.dp),
                        style = TextStyle(color = Dim, fontSize = 14.sp, lineHeight = 19.sp),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            WeekBars(week, today)
        }
        Celebration(goals.isNotEmpty() && done == goals.size, Modifier.matchParentSize())
    }
}

/** Finished tasks per day, today highlighted; a number above each day that has any. */
@Composable
private fun WeekBars(week: List<Int>, today: LocalDate) {
    val max = (week.maxOrNull() ?: 0).coerceAtLeast(MAX_IMPORTANT + 1)
    val locale = java.util.Locale.getDefault()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        week.forEachIndexed { i, n ->
            val isToday = i == week.lastIndex
            val level by animateFloatAsState(n.toFloat() / max, spring(dampingRatio = 0.7f, stiffness = 200f), label = "bar")
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(Ink.copy(alpha = 0.06f)),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(46.dp * level.coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isToday) Accent else Ink.copy(alpha = 0.24f)),
                    )
                    if (n > 0) {
                        Text(
                            "$n",
                            modifier = Modifier.padding(bottom = 1.dp),
                            style = TextStyle(color = if (isToday) OnAccent else Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
                Text(
                    today.minusDays((week.lastIndex - i).toLong()).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale).take(2),
                    modifier = Modifier.padding(top = 6.dp),
                    textAlign = TextAlign.Center,
                    style = TextStyle(color = if (isToday) Ink else Dim, fontSize = 12.sp, fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal),
                )
            }
        }
    }
}

@Composable
private fun TaskItem(
    goal: Goal,
    marker: GoalMarker,
    onToggle: () -> Unit,
    onEdit: (String) -> Unit,
    onRemove: () -> Unit,
    onLater: () -> Unit,
    onMakeFrog: (() -> Unit)?,
) {
    var editing by remember { mutableStateOf(false) }
    SwipeItem(onDone = onToggle, onRemove = onRemove, enabled = !editing) {
        Box(
            Modifier.clip(CircleShape).clickable(onClickLabel = stringResource(R.string.tasks_toggle), onClick = onToggle).padding(vertical = 10.dp),
        ) { GoalCheck(marker, goal.done) }
        Spacer(Modifier.width(12.dp))
        if (editing) {
            InlineEditor(goal.text, Modifier.weight(1f)) { editing = false; if (it != goal.text) onEdit(it) }
        } else {
            Box(Modifier.weight(1f).plainClick { editing = true }.padding(vertical = 8.dp)) { TaskText(goal, marker) }
            RowMenu { close ->
                onMakeFrog?.let { GlassMenuItem(stringResource(R.string.tasks_make_frog), Icons.Default.Star) { close(); it() } }
                GlassMenuItem(stringResource(R.string.edit), Icons.Default.Edit) { close(); editing = true }
                GlassMenuItem(stringResource(R.string.tasks_to_later), Icons.Default.DateRange) { close(); onLater() }
                GlassMenuItem(stringResource(R.string.remove), Icons.Default.Delete, danger = true) { close(); onRemove() }
            }
        }
    }
}

@Composable
private fun LaterItem(
    text: String,
    frogFree: Boolean,
    importantFree: Boolean,
    onEdit: (String) -> Unit,
    onToday: (asFrog: Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    SwipeItem(onDone = null, onRemove = onRemove, enabled = !editing) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Ink.copy(alpha = 0.3f)))
        }
        Spacer(Modifier.width(12.dp))
        if (editing) {
            InlineEditor(text, Modifier.weight(1f)) { editing = false; if (it != text) onEdit(it) }
        } else {
            Text(
                text,
                modifier = Modifier.weight(1f).plainClick { editing = true }.padding(vertical = 12.dp),
                style = TextStyle(color = Ink, fontSize = 16.sp, lineHeight = 21.sp),
            )
            if (importantFree || frogFree) SmallLink(stringResource(R.string.tasks_to_today)) { onToday(!importantFree) }
            RowMenu { close ->
                if (frogFree) GlassMenuItem(stringResource(R.string.tasks_as_frog), Icons.Default.Star) { close(); onToday(true) }
                GlassMenuItem(stringResource(R.string.edit), Icons.Default.Edit) { close(); editing = true }
                GlassMenuItem(stringResource(R.string.remove), Icons.Default.Delete, danger = true) { close(); onRemove() }
            }
        }
    }
}

/** A routine: tap its token when done; the dots show the last seven days. */
@Composable
private fun HabitRow(habit: Habit, today: LocalDate, onToggle: () -> Unit, onRemove: () -> Unit) {
    val streak = dayStreak(habit.days, today)
    SwipeItem(onDone = onToggle, onRemove = onRemove) {
        HabitToken(habit, done = today.toString() in habit.days, size = 42.dp, onClick = onToggle)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(habit.label, maxLines = 1, style = TextStyle(color = Ink, fontSize = 16.sp))
            Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (back in 6 downTo 0) {
                    val hit = today.minusDays(back.toLong()).toString() in habit.days
                    Box(Modifier.size(width = 16.dp, height = 5.dp).clip(RoundedCornerShape(50)).background(if (hit) Accent else Ink.copy(alpha = 0.12f)))
                }
            }
        }
        if (streak >= 2) Text("🔥 $streak", style = TextStyle(color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
        RowMenu { close -> GlassMenuItem(stringResource(R.string.remove), Icons.Default.Delete, danger = true) { close(); onRemove() } }
    }
}

// ---- small parts ------------------------------------------------------------------------

/** Tap without a ripple (text that turns into an editor). */
@Composable
private fun Modifier.plainClick(onClick: () -> Unit): Modifier =
    clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)

@Composable
private fun SmallLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent.copy(alpha = 0.14f)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        style = TextStyle(color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
private fun RowMenu(items: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        RoundMini("⋮", stringResource(R.string.tasks_more)) { open = true }
        GlassMenu(open, onDismiss = { open = false }) { items { open = false } }
    }
}

/** The text of a row as an editor: takes the focus at once, saves on "done" or when left. */
@Composable
private fun InlineEditor(text: String, modifier: Modifier, onFinish: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val focus = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val finish = {
        if (!finished) {
            finished = true
            onFinish(value.text.trim().ifEmpty { text })
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        value = value,
        onValueChange = { if (it.text.length <= 80) value = it },
        singleLine = true,
        textStyle = TextStyle(color = Ink, fontSize = 17.sp).themed(),
        cursorBrush = SolidColor(Accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { finish() }),
        modifier = modifier
            .padding(vertical = 10.dp)
            .focusRequester(focus)
            .onFocusChanged { if (it.isFocused) hadFocus = true else if (hadFocus) finish() },
    )
}

/** Swipe right = done (springs back), swipe left = remove. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeItem(
    onDone: (() -> Unit)?,
    onRemove: () -> Unit,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val done by rememberUpdatedState(onDone)
    val remove by rememberUpdatedState(onRemove)
    // Not saved with the list: a task brought back by "Undo" must not come back swiped away.
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { it * 0.35f } }
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = state,
        // Once per swipe, when the finger is up. (confirmValueChange was asked again and again on the
        // way, so one swipe could remove several tasks.)
        onDismiss = { value ->
            if (value == SwipeToDismissBoxValue.StartToEnd) done?.invoke() else if (value == SwipeToDismissBoxValue.EndToStart) remove()
            scope.launch { state.reset() }
        },
        enableDismissFromStartToEnd = enabled && onDone != null,
        enableDismissFromEndToStart = enabled,
        backgroundContent = {
            val toDone = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val active = state.dismissDirection != SwipeToDismissBoxValue.Settled
            if (active) {
                Box(
                    Modifier.fillMaxSize().padding(vertical = 3.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (toDone) FrogGreen.copy(alpha = 0.22f) else Danger.copy(alpha = 0.20f)).padding(horizontal = 18.dp),
                    contentAlignment = if (toDone) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    // Only on the free side, so it never shows through the row's text.
                    val moved = runCatching { kotlin.math.abs(state.requireOffset()) }.getOrDefault(0f)
                    if (moved > 90f) {
                        Text(
                            stringResource(if (toDone) R.string.done else R.string.remove),
                            style = TextStyle(color = if (toDone) FrogGreen else Danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

internal val Danger = Color(0xFFFF8A80)

@Composable
private fun UndoBar(text: String, onUndo: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = true, elevation = 12.dp).padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.tasks_removed, text),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = TextStyle(color = Ink, fontSize = 15.sp),
        )
        Pill(stringResource(R.string.undo), selected = true, onClick = onUndo)
    }
}
