package dev.cascade.launcher.scene

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import dev.cascade.launcher.data.Scene
import kotlinx.coroutines.delay

/** A nice moment of each scene, used when animation is off and for thumbnails. */
const val STILL_TIME = 14.5f

/**
 * Draws [scene] behind the launcher. Only the draw phase reads the time and the parallax,
 * so animating never recomposes anything. Runs at about 30 fps and stops automatically while
 * the launcher is not visible (Compose pauses its frame clock).
 */
@Composable
fun SceneBackground(
    scene: Scene,
    animate: Boolean,
    parallax: () -> Float,
    modifier: Modifier = Modifier,
    /** Fixed moment instead of the clock (screenshots, preview frames). */
    fixedTime: Float? = null,
) {
    val renderer = remember(scene) { Scenes.create(scene) } ?: return
    var time by remember { mutableFloatStateOf(STILL_TIME) }
    if (animate && fixedTime == null) {
        LaunchedEffect(scene) {
            val start = withFrameNanos { it }
            val offset = time
            while (true) {
                withFrameNanos { time = offset + (it - start) / 1_000_000_000f }
                delay(16)
            }
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val t = fixedTime ?: time
        val p = parallax()
        drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), t, p) }
    }
}

/** Small still preview of a scene (settings). */
@Composable
fun SceneThumbnail(scene: Scene, modifier: Modifier = Modifier) {
    val renderer = remember(scene) { Scenes.create(scene) } ?: return
    Canvas(modifier) {
        drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), STILL_TIME, 0f) }
    }
}
