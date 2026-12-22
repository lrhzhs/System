package dev.cascade.launcher.scene

import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.SettingsStore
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
        private var shown = Scene.FOREST
        private var visible = false

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)
            loop.renderer = Scenes.create(Scene.FOREST)
            scope.launch {
                SettingsStore(applicationContext).data
                    .map { Triple(if (it.scene == Scene.NONE) Scene.FOREST else it.scene, it.animateScene, it.sceneDaylight) }
                    .distinctUntilChanged()
                    .collect { (scene, anim, daylight) ->
                        if (scene != shown) loop.renderer = Scenes.create(scene) ?: loop.renderer
                        shown = scene
                        loop.daylight = daylight
                        animate = anim
                        updateRunning()
                    }
            }
        }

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

        private fun updateRunning() = loop.setRunning(visible && animate)
    }

    private companion object {
        /** About 30 fps: smooth enough for slow scenery, easy on the battery. */
        const val FRAME_NANOS = 32_000_000L
    }
}
