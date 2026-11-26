package dev.cascade.launcher.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Vertical A–Z strip on the right edge. Touch or drag over it to jump through the list;
 * every new letter gives a light haptic tick.
 */
@Composable
fun AlphabetRail(
    letters: List<String>,
    active: String?,
    onActiveChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val currentLetters by rememberUpdatedState(letters)
    val currentActive by rememberUpdatedState(active)
    val currentOnActive by rememberUpdatedState(onActiveChange)

    Column(
        modifier = modifier
            .width(36.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun pick(y: Float) {
                        val ls = currentLetters
                        if (ls.isEmpty() || size.height == 0) return
                        val i = (y / size.height * ls.size).toInt().coerceIn(0, ls.lastIndex)
                        if (ls[i] != currentActive) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnActive(ls[i])
                        }
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        pick(change.position.y)
                        change.consume()
                    }
                    currentOnActive(null)
                }
            },
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        letters.forEach { letter ->
            val isActive = letter == active
            Text(
                text = letter,
                style = TextStyle(
                    color = if (isActive) Color.White else Color.White.copy(alpha = 0.55f),
                    fontSize = if (isActive) 14.sp else 11.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    shadow = LabelShadow,
                ),
            )
        }
    }
}
