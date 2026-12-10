package dev.cascade.launcher.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.roundToInt

/** How many letters on each side of the finger take part in the wave. */
private const val WAVE_RADIUS = 3.5f

/**
 * Vertical A–Z strip. Touch or drag over it to jump through the list: the letters near the
 * finger swell and bend away from the edge in a smooth wave, a bubble with the current letter
 * glides along with spring physics, and every new letter gives a light haptic tick.
 *
 * @param onLeft rail on the left edge (wave bends to the right, bubble on the right side).
 */
@Composable
fun AlphabetRail(
    letters: List<String>,
    active: String?,
    onActiveChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    onLeft: Boolean = false,
    /** Called on every move with the letter and how far through it the finger is (0..1). */
    onScrub: ((String, Float) -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val currentLetters by rememberUpdatedState(letters)
    val currentActive by rememberUpdatedState(active)
    val currentOnActive by rememberUpdatedState(onActiveChange)
    val currentOnScrub by rememberUpdatedState(onScrub)

    // Finger position in "letter units" (0 = middle of the first letter).
    var target by remember { mutableFloatStateOf(letters.indexOf(active).toFloat().coerceAtLeast(0f)) }
    var touching by remember { mutableStateOf(active != null) }
    val focus = remember { Animatable(target) }
    // While the finger is down the wave and bubble sit exactly under it (no lag);
    // only the very first touch glides in, and the release settles softly.
    LaunchedEffect(Unit) {
        var glideIn = true
        snapshotFlow { target to touching }.collectLatest { (t, down) ->
            when {
                down && glideIn -> {
                    glideIn = false
                    focus.animateTo(t, spring(dampingRatio = 1f, stiffness = Spring.StiffnessHigh))
                }
                down -> focus.snapTo(t)
                else -> {
                    glideIn = true
                    focus.animateTo(t, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
                }
            }
        }
    }
    // The wave grows in when touched and settles back afterwards.
    val strength by animateFloatAsState(
        if (touching) 1f else 0f,
        spring(dampingRatio = if (touching) 0.65f else 0.9f, stiffness = Spring.StiffnessMediumLow),
        label = "wave",
    )
    val direction = if (onLeft) 1f else -1f
    val density = LocalDensity.current
    val bend = with(density) { 42.dp.toPx() }

    BoxWithConstraints(modifier.width(44.dp)) {
        val cellPx = with(density) { maxHeight.toPx() } / letters.size.coerceAtLeast(1)
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                // Keep Android's edge back-swipe from stealing the drag. Home apps are exempt
                // from the system's 200 dp limit, so the whole rail can be excluded.
                .systemGestureExclusion()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        fun pick(y: Float) {
                            val ls = currentLetters
                            if (ls.isEmpty() || size.height == 0) return
                            // Continuous position: the wave glides between letters with the finger.
                            val pos = y / size.height * ls.size - 0.5f
                            target = pos.coerceIn(0f, ls.lastIndex.toFloat())
                            val raw = (y / size.height * ls.size).coerceIn(0f, ls.size - 0.001f)
                            val i = raw.toInt()
                            if (ls[i] != currentActive) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnActive(ls[i])
                            }
                            currentOnScrub?.invoke(ls[i], raw - i)
                        }
                        val down = awaitFirstDown()
                        down.consume()
                        touching = true
                        pick(down.position.y)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            pick(change.position.y)
                            change.consume()
                        }
                        touching = false
                        currentOnActive(null)
                    }
                },
        ) {
            letters.forEachIndexed { i, letter ->
                val isActive = letter == active
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = letter,
                        modifier = Modifier.graphicsLayer {
                            // Smoothstep falloff: 1 at the finger, 0 at WAVE_RADIUS letters away.
                            val d = (abs(i - focus.value) / WAVE_RADIUS).coerceIn(0f, 1f)
                            val f = 1f - d
                            val k = f * f * (3f - 2f * f) * strength
                            translationX = direction * k * bend
                            scaleX = 1f + k * 0.9f
                            scaleY = 1f + k * 0.9f
                            alpha = 0.55f + 0.45f * maxOf(k, if (isActive) 1f else 0f)
                        },
                        style = TextStyle(
                            color = if (isActive) Accent else Ink,
                            fontSize = 11.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            shadow = LabelShadow,
                        ),
                    )
                }
            }
        }

        // Bubble beside the wave, following the finger.
        val bubble = 64.dp
        val bubblePx = with(density) { bubble.toPx() }
        // Clear of the wave: letters bend up to 42 dp out and grow a little.
        val gapRight = with(density) { 124.dp.toPx() }
        val gapLeft = with(density) { 108.dp.toPx() }
        AnimatedVisibility(
            visible = active != null,
            enter = scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), initialScale = 0.4f) + fadeIn(tween(120)),
            exit = scaleOut(tween(160), targetScale = 0.6f) + fadeOut(tween(160)),
            modifier = Modifier.offset {
                val y = (focus.value + 0.5f) * cellPx - bubblePx / 2
                IntOffset((if (onLeft) gapLeft else -gapRight).roundToInt(), y.roundToInt())
            },
        ) {
            Box(
                Modifier
                    .size(bubble)
                    .graphicsLayer { transformOrigin = TransformOrigin(if (onLeft) 0f else 1f, 0.5f) }
                    .shadow(12.dp, RoundedCornerShape(22.dp))
                    .background(Accent, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = active.orEmpty(),
                    transitionSpec = {
                        val down = (letters.indexOf(targetState)) > (letters.indexOf(initialState))
                        (slideInVertically(tween(140)) { if (down) it / 2 else -it / 2 } + fadeIn(tween(140))) togetherWith
                            (slideOutVertically(tween(110)) { if (down) -it / 2 else it / 2 } + fadeOut(tween(110)))
                    },
                    label = "letter",
                ) { letter ->
                    Text(letter, style = TextStyle(color = OnAccent, fontSize = 32.sp, fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}
