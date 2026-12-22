package dev.cascade.launcher.ui

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** One place for the launcher's motion, so everything moves with the same feel. */
object Motion {
    /** Rows and tiles sinking in under the finger. */
    val press = spring<Float>(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)

    /** Things arriving (entrance stagger, popups): soft, barely any overshoot. */
    val arrive = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)

    /** Popups growing out of what you tapped: a touch of bounce. */
    val grow = spring<Float>(dampingRatio = 0.74f, stiffness = Spring.StiffnessMediumLow)

    /** Offsets (e.g. clock digits rolling) – same feel as [arrive]. */
    val arriveOffset = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1))

    /** Delay between neighbouring items of a staggered entrance. */
    const val STAGGER_MS = 38L

    /** Items further down than this all start together. */
    const val STAGGER_MAX = 9

    /** Full-screen layers (settings, screen time, …): fade in while growing from 94 %. */
    val overlayEnter: EnterTransition =
        fadeIn(tween(200)) + scaleIn(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.94f)
    val overlayExit: ExitTransition = fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.98f)

    /** For popups that animate themselves (folder window): only a quick fade from the host. */
    val plainEnter: EnterTransition = fadeIn(tween(120))
    val plainExit: ExitTransition = fadeOut(tween(140))

    /** Windows glide up from the bottom edge and back down. */
    private val sheetEnter: EnterTransition =
        slideInVertically(spring(dampingRatio = 0.9f, stiffness = 380f, visibilityThreshold = IntOffset(1, 1))) { it }
    private val sheetExit: ExitTransition = slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it }

    fun <S> AnimatedContentTransitionScope<S>.overlay(from: Overlay?, to: Overlay?): ContentTransform {
        // Popups that grow out of something on their own only fade in from here.
        val self = to is Overlay.Folder || from is Overlay.Folder && to == null || to == null && from is Overlay.QuickWidget
        return when {
            to.isSheet && from.isSheet -> sheetEnter togetherWith fadeOut(tween(220, delayMillis = 60)) using null
            to.isSheet -> sheetEnter togetherWith plainExit using null
            from.isSheet && to == null -> EnterTransition.None togetherWith sheetExit using null
            self -> plainEnter togetherWith plainExit using null
            else -> overlayEnter togetherWith overlayExit using null
        }
    }
}

/** True in screenshot tests: everything shows its final, settled state. */
val LocalStill = staticCompositionLocalOf { false }

/** False when the user switched animations off (developer options / accessibility) or in screenshots. */
@Composable
fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    if (LocalStill.current || LocalInspectionMode.current) return false
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }
}

/** "The home page just came into view" – set when you return home; items stagger in. */
class EntranceSignal(val at: Long) {
    /** Items composed shortly after the signal take part; later ones (scrolled into view) don't. */
    fun isFresh(): Boolean = at > 0 && SystemClock.uptimeMillis() - at < 450
}

/** Holds the latest signal; the holder never changes, so providing it doesn't recompose the screen. */
val LocalEntrance = staticCompositionLocalOf<androidx.compose.runtime.State<EntranceSignal>> {
    androidx.compose.runtime.mutableStateOf(EntranceSignal(0L))
}

/**
 * Staggered entrance: fades the item in while it slides up a little, [index] steps after the
 * first one. Does nothing in previews/screenshots or with animations switched off.
 */
fun Modifier.entrance(index: Int): Modifier = composed {
    val signal = LocalEntrance.current.value
    val enabled = rememberAnimationsEnabled()
    val progress = remember(signal) { Animatable(if (enabled && signal.isFresh()) 0f else 1f) }
    LaunchedEffect(signal) {
        if (progress.value < 1f) {
            delay(Motion.STAGGER_MS * index.coerceIn(0, Motion.STAGGER_MAX))
            progress.animateTo(1f, Motion.arrive)
        }
    }
    val lift = with(androidx.compose.ui.platform.LocalDensity.current) { 22.dp.toPx() }
    graphicsLayer {
        val v = progress.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * lift
    }
}

/** Where each folder tile sits on screen, so its window can grow out of it. */
class FolderOrigins {
    private val centers = HashMap<String, Offset>()
    operator fun get(id: String): Offset? = centers[id]
    operator fun set(id: String, center: Offset) { centers[id] = center }
}

val LocalFolderOrigins = staticCompositionLocalOf { FolderOrigins() }
