package dev.cascade.launcher.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * How far the open window has been pulled down (0 = open, 1 = gone). The home screen behind
 * reads it while drawing, so it comes forward again as the window moves away.
 */
internal val LocalSheetDrag = staticCompositionLocalOf<MutableFloatState> { mutableFloatStateOf(0f) }

private val SheetCorner = 34.dp

/** Colors inside a window: opaque, softly tinted by the accent, a step lighter than the page. */
internal fun Palette.forSheet(): Palette {
    val tone = when {
        // A dark shade of the scene's own colour: warm by the fire, green in the forest.
        shadowed -> Color(0.024f + accent.red * 0.092f, 0.028f + accent.green * 0.092f, 0.034f + accent.blue * 0.092f)
        isLight -> lerp(overlay, Color.White, 0.35f)
        else -> lerp(overlay.copy(alpha = 1f), text, 0.075f)
    }
    return copy(background = tone, overlay = tone, card = lerp(tone, text, 0.06f), shadowed = false, showWallpaper = false)
}

/**
 * The launcher's window: a rounded sheet over the home screen with a title and a round close
 * button. It closes by pulling it down (from the header, or from the list once that is at the
 * top), by tapping above it, with ✕, or with Back; on Android 14+ it follows the back gesture.
 */
@Composable
fun FullScreenOverlay(
    title: String,
    onClose: () -> Unit,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetPalette = LocalPalette.current.forSheet()
    val drag = LocalSheetDrag.current
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onClose)
    var height by remember { mutableIntStateOf(1) }
    var offset by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableJob() }
    val flingToClose = with(LocalDensity.current) { 900.dp.toPx() }

    fun moveTo(y: Float) {
        offset = y.coerceAtLeast(0f)
        drag.floatValue = (offset / height).coerceIn(0f, 1f)
    }

    /** Finger up: far or fast enough closes, otherwise it springs back. */
    fun release(velocity: Float) {
        if (offset <= 0f) return
        settling?.cancel()
        if (offset > height * 0.22f || velocity > flingToClose) {
            close()
        } else {
            settling = scope.launch {
                animate(offset, 0f, velocity, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { v, _ -> moveTo(v) }
            }
        }
    }
    DisposableEffect(Unit) {
        drag.floatValue = 0f
        onDispose { drag.floatValue = 0f }
    }

    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Pushing a half-pulled window back up comes before scrolling its list.
                if (offset <= 0f || available.y >= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val used = available.y.coerceAtLeast(-offset)
                moveTo(offset + used)
                return Offset(0f, used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                settling?.cancel()
                moveTo(offset + available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset <= 0f) return Velocity.Zero
                release(available.y)
                return available
            }
        }
    }

    if (LocalOnBackPressedDispatcherOwner.current != null) {
        PredictiveBackHandler { progress ->
            try {
                progress.collect { moveTo(it.progress * height * 0.12f) }
                close()
            } catch (e: CancellationException) {
                release(0f)
                throw e
            }
        }
    }

    CompositionLocalProvider(LocalPalette provides sheetPalette) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)
                .statusBarsPadding()
                .padding(top = 22.dp),
        ) {
            val shape = RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner)
            Column(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { height = it.height.coerceAtLeast(1) }
                    .graphicsLayer { translationY = offset }
                    .clip(shape)
                    .sheetSurface()
                    // Swallow touches so the page underneath doesn't react.
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .nestedScroll(nested)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = rememberDraggableState { settling?.cancel(); moveTo(offset + it) },
                            orientation = Orientation.Vertical,
                            onDragStopped = { release(it) },
                        ),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 10.dp)
                            .size(width = 38.dp, height = 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Ink.copy(alpha = 0.22f)),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(start = if (onBack != null) 16.dp else 24.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onBack != null) {
                            RoundIconButton("‹", stringResource(R.string.back), onBack)
                            Spacer(Modifier.width(14.dp))
                        }
                        Text(
                            title,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.7).sp),
                        )
                        RoundIconButton("✕", stringResource(R.string.close), onClose)
                    }
                }
                content()
            }
        }
    }
}

private fun mutableJob() = androidx.compose.runtime.mutableStateOf<Job?>(null)

/** Window background: the tone, a soft light in the accent color at the top and a fine rim. */
@Composable
private fun Modifier.sheetSurface(): Modifier {
    val p = LocalPalette.current
    val light = p.accent.copy(alpha = if (p.isLight) 0.10f else 0.13f)
    val rim = p.text.copy(alpha = 0.16f)
    return this
        .background(p.background)
        .drawBehind {
            drawCircle(
                Brush.radialGradient(
                    listOf(light, Color.Transparent),
                    center = Offset(size.width * 0.82f, -size.width * 0.12f),
                    radius = size.width * 0.95f,
                ),
                radius = size.width * 0.95f,
                center = Offset(size.width * 0.82f, -size.width * 0.12f),
            )
        }
        .drawWithContent {
            drawContent()
            val stroke = 1.dp.toPx()
            val r = SheetCorner.toPx()
            // Only the top edge catches light.
            drawRoundRect(
                Brush.verticalGradient(listOf(rim, Color.Transparent), endY = r * 1.4f),
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, r * 3f),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(stroke),
            )
        }
}

/** A titled group inside a window: small heading, then a rounded card. */
@Composable
internal fun SheetGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp)) {
        if (title != null) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = Ink.copy(alpha = 0.75f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                )
                trailing?.invoke()
            }
        }
        Column(
            Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/** Fine line between two rows of a [SheetGroup]. */
@Composable
internal fun GroupDivider(inset: Dp = 0.dp) {
    Box(Modifier.fillMaxWidth().padding(start = inset).height(1.dp).background(Ink.copy(alpha = 0.07f)))
}
