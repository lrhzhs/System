package dev.cascade.launcher.scene

import android.app.WallpaperColors
import android.graphics.Color
import android.os.Build
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toArgb
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.SettingsStore
import dev.cascade.launcher.ui.paletteFor
import dev.cascade.launcher.ui.sceneAccent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Live wallpaper with the same scenes as the launcher background, so the lock screen and
 * other launchers can show them too. It only draws: no network, no data leaves the phone.
 * Drawing stops whenever the wallpaper is not visible.
 */
class SceneWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = SceneEngine()

    private inner class SceneEngine : Engine() {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        // Drawn on its own thread, so the wallpaper never holds up the main thread.
        private val loop = SceneLoop(minFrameNanos = FRAME_NANOS, name = "cascade-wallpaper")
        private var animate = true
        private var shown: Look? = null
        private var visible = false

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)
            scope.launch {
                SettingsStore(applicationContext).data
                    .map { Triple(Look(it.scene, it.theme), it.animateScene, it.sceneDaylight) to it.tiltScene }
                    .distinctUntilChanged()
                    .collect { (shownWith, tilt) ->
                        val (look, anim, daylight) = shownWith
                        if (look != shown) {
                            loop.renderer = Scenes.create(look.scene, assets) ?: PlainScene(look.plainColor)
                            shown = look
                            // Android 12+ recolours quick settings, keyboard, Google apps … to match.
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) notifyColorsChanged()
                        }
                        loop.daylight = daylight
                        val wantTilt = tilt && look.scene.folder != null
                        if (wantTilt != (loop.tilt != null)) loop.tilt = if (wantTilt) TiltSensor(applicationContext) else null
                        animate = anim
                        updateRunning()
                    }
            }
        }

        @RequiresApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors(): WallpaperColors? = shown?.colors()

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            updateRunning()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            loop.attach(
                lock = {
                    try {
                        holder.lockHardwareCanvas()
                    } catch (e: RuntimeException) {
                        holder.lockCanvas()
                    }
                },
                unlock = { holder.unlockCanvasAndPost(it) },
                width = width,
                height = height,
            )
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            updateRunning()
            loop.detach() // waits for a frame in progress before the surface goes away
            super.onSurfaceDestroyed(holder)
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            // Launchers report 0..1 across their pages; map to -1..1 around the middle.
            loop.parallax = (xOffset - 0.5f) * 2f
        }

        override fun onDestroy() {
            scope.cancel()
            loop.release()
            super.onDestroy()
        }

        /** A plain colour never changes: one frame is enough, which saves the battery. */
        private fun updateRunning() = loop.setRunning(visible && animate && shown?.scene != Scene.NONE)
    }

    /** What decides the picture: a scene, or without one the plain colour of the theme. */
    private data class Look(val scene: Scene, val theme: AppTheme) {
        private val palette get() = paletteFor(theme)
        val plainColor: Int get() = if (palette.showWallpaper) Color.BLACK else palette.background.toArgb()

        @RequiresApi(Build.VERSION_CODES.O_MR1)
        fun colors(): WallpaperColors {
            val accent = Color.valueOf((sceneAccent(scene) ?: palette.accent).toArgb())
            val ground = Color.valueOf(plainColor)
            // Bright background: ask the system for dark clock and icons on the lock screen.
            return if (scene == Scene.NONE && palette.isLight && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                WallpaperColors(accent, ground, null, WallpaperColors.HINT_SUPPORTS_DARK_TEXT)
            } else {
                WallpaperColors(accent, ground, null)
            }
        }
    }

    private companion object {
        /** About 30 fps: smooth enough for slow scenery, easy on the battery. */
        const val FRAME_NANOS = 32_000_000L
    }
}
