package dev.cascade.launcher.scene

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
        private val handler = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var renderer: SceneRenderer = Scenes.create(Scene.FOREST)!!
        private var animate = true
        private var visible = false
        private var width = 0
        private var height = 0
        private var parallax = 0f
        private val start = SystemClock.elapsedRealtime()
        private var frozenTime = STILL_TIME

        private val frame = object : Runnable {
            override fun run() {
                drawFrame()
                handler.removeCallbacks(this)
                if (visible && animate) handler.postDelayed(this, FRAME_MS)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)
            scope.launch {
                SettingsStore(applicationContext).data
                    .map { (if (it.scene == Scene.NONE) Scene.FOREST else it.scene) to it.animateScene }
                    .distinctUntilChanged()
                    .collect { (scene, anim) ->
                        renderer = Scenes.create(scene) ?: renderer
                        animate = anim
                        frame.run()
                    }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) frame.run() else handler.removeCallbacks(frame)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            this.width = width
            this.height = height
            frame.run()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(frame)
            super.onSurfaceDestroyed(holder)
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            // Launchers report 0..1 across their pages; map to -1..1 around the middle.
            parallax = (xOffset - 0.5f) * 2f
            if (!animate) frame.run()
        }

        override fun onDestroy() {
            handler.removeCallbacks(frame)
            scope.cancel()
            super.onDestroy()
        }

        private fun drawFrame() {
            if (width == 0 || height == 0) return
            val holder = surfaceHolder
            val canvas = try {
                holder.lockHardwareCanvas()
            } catch (e: Exception) {
                null
            } ?: return
            try {
                val t = if (animate) frozenTime + (SystemClock.elapsedRealtime() - start) / 1000f else frozenTime
                renderer.draw(canvas, width, height, t, parallax)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }

    private companion object {
        /** About 30 fps: smooth enough for slow scenery, easy on the battery. */
        const val FRAME_MS = 33L
    }
}
