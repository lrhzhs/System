package dev.cascade.launcher.scene

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.ui.LocalClock
import dev.cascade.launcher.ui.LocalStill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** A nice moment of each scene, used when animation is off. */
const val STILL_TIME = 14.5f

/**
 * Draws [scene] behind the launcher.
 *
 * On a device the landscape is drawn on its own render thread into a [TextureView]
 * ([SceneLoop]), in step with the display, so scrolling and touches on the main thread never
 * wait for it. It pauses whenever the launcher isn't resumed or [animate] is off (the picture
 * then freezes on the current moment).
 *
 * Previews and screenshots ([fixedTime] or inspection mode) use a plain Compose canvas.
 */
@Composable
fun SceneBackground(
    scene: Scene,
    animate: Boolean,
    parallax: () -> Float,
    modifier: Modifier = Modifier,
    /** Fixed moment instead of the clock (screenshots, preview frames). */
    fixedTime: Float? = null,
    /** Light follows the time of day, see [Daylight]. */
    daylight: Boolean = false,
    /** 3D scenes answer to tilting the phone. */
    tilt: Boolean = false,
) {
    if (fixedTime != null || LocalInspectionMode.current) {
        CanvasScene(scene, animate, parallax, modifier, fixedTime, daylight)
    } else {
        ThreadedScene(scene, animate, parallax, modifier, daylight, tilt)
    }
}

@Composable
private fun ThreadedScene(scene: Scene, animate: Boolean, parallax: () -> Float, modifier: Modifier, daylight: Boolean, tilt: Boolean) {
    val context = LocalContext.current
    val loop = remember { SceneLoop() }
    DisposableEffect(loop) { onDispose { loop.release() } }

    LaunchedEffect(scene) { loop.renderer = Scenes.create(scene, context.assets) }
    LaunchedEffect(scene, tilt) { loop.tilt = if (tilt && scene.folder != null) TiltSensor(context) else null }
    LaunchedEffect(daylight) { loop.daylight = daylight }

    // Feed the page offset to the render thread; reading it here never recomposes anything.
    val currentParallax by rememberUpdatedState(parallax)
    LaunchedEffect(loop) {
        snapshotFlow { currentParallax() }.collect { loop.parallax = it }
    }

    // Run only while the launcher is in front and animation is wanted.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wantAnimation by rememberUpdatedState(animate)
    DisposableEffect(lifecycle, animate) {
        fun update() = loop.setRunning(wantAnimation && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycle.addObserver(observer)
        update()
        onDispose { lifecycle.removeObserver(observer) }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            TextureView(context).apply {
                isOpaque = true
                surfaceTextureListener = SceneSurfaceListener(loop)
            }
        },
    )
}

/** Hands the TextureView's surface to the render thread, using a GPU canvas where possible. */
private class SceneSurfaceListener(private val loop: SceneLoop) : TextureView.SurfaceTextureListener {
    private var surface: Surface? = null

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val s = Surface(texture).also { surface = it }
        loop.attach(
            lock = {
                try {
                    s.lockHardwareCanvas()
                } catch (e: RuntimeException) {
                    s.lockCanvas(null)
                }
            },
            unlock = { s.unlockCanvasAndPost(it) },
            width = width,
            height = height,
        )
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = loop.resize(width, height)

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        loop.detach() // waits for a frame in progress
        surface?.release()
        surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}

/** Main-thread canvas version: previews, screenshot tests and preview frames. */
@Composable
private fun CanvasScene(scene: Scene, animate: Boolean, parallax: () -> Float, modifier: Modifier, fixedTime: Float?, daylight: Boolean) {
    val tint = if (daylight) Daylight.tintAt(LocalClock.current()) else 0
    val assets = LocalContext.current.assets
    val renderer = remember(scene) { Scenes.create(scene, assets) } ?: return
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
        if (tint ushr 24 != 0) drawRect(androidx.compose.ui.graphics.Color(tint))
    }
}

/** Small still preview of a scene (settings). */
@Composable
fun SceneThumbnail(scene: Scene, modifier: Modifier = Modifier) {
    val folder = scene.folder ?: return
    val assets = LocalContext.current.assets
    // 19 of them open at once in the settings: read elsewhere, so that the window opens without a hitch.
    val picture = if (LocalInspectionMode.current || LocalStill.current) {
        remember(folder) { LayeredScene.thumbnail(assets, folder)?.asImageBitmap() }
    } else {
        produceState<ImageBitmap?>(null, folder) {
            value = withContext(Dispatchers.IO) { LayeredScene.thumbnail(assets, folder)?.asImageBitmap() }
        }.value
    }
    picture?.let { Image(it, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop) } ?: Box(modifier)
}
