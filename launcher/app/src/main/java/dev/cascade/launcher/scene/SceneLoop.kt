package dev.cascade.launcher.scene

import android.graphics.Canvas
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer

/**
 * Draws a [SceneRenderer] on its own thread, in step with the display (Choreographer), so the
 * landscape never competes with scrolling or touch handling on the main thread.
 *
 * The surface is plugged in with [attach] / [detach]; [detach] blocks until a frame in progress
 * has finished, so the caller can safely release the surface right after it returns.
 * Time only advances while [setRunning] is true; when stopped, the scene freezes on the current
 * moment (no jump when it starts again).
 *
 * @param minFrameNanos lower bound between frames: ~60 fps for the launcher, less for the wallpaper.
 */
internal class SceneLoop(
    private val minFrameNanos: Long = 15_000_000L,
    name: String = "cascade-scene",
) {
    /** Locks a canvas on the current surface; null if it isn't ready. */
    fun interface Lock { fun lock(): Canvas? }

    /** Posts the frame drawn on a canvas from [Lock]. */
    fun interface Unlock { fun unlock(canvas: Canvas) }

    /** Setting another scene blends over to it instead of cutting. */
    @Volatile var renderer: SceneRenderer? = null
        set(value) {
            if (field === value) return
            previous = field
            previous?.onChange = null
            value?.onChange = ::requestDraw
            fadeFrom = System.nanoTime()
            field = value
            requestDraw()
        }

    @Volatile private var previous: SceneRenderer? = null
    @Volatile private var fadeFrom = 0L

    /** Light follows the time of day, see [Daylight]. */
    @Volatile var daylight: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            tintUntil = 0L
            requestDraw()
        }
    private var tint = 0
    private var tintUntil = 0L

    @Volatile var parallax: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            if (!running) requestDraw()
        }

    /** Listened to only while frames are being drawn. */
    var tilt: TiltSensor? = null
        set(value) {
            if (field === value) return
            val old = field
            field = value
            handler.post {
                old?.stop()
                tiltX = 0f
                tiltY = 0f
                if (running && !released) value?.start(handler, ::onTilt)
            }
        }
    private var tiltX = 0f
    private var tiltY = 0f

    private fun onTilt(x: Float, y: Float) {
        tiltX = x
        tiltY = y
    }

    private val thread = HandlerThread(name, Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val surfaceLock = Any()

    // Guarded by surfaceLock.
    private var lock: Lock? = null
    private var unlock: Unlock? = null
    private var width = 0
    private var height = 0

    // Confined to the loop thread.
    private var choreographer: Choreographer? = null
    @Volatile private var running = false
    private var offset = STILL_TIME
    private var since = 0L
    private var lastFrame = 0L
    private var drawPending = false
    private var released = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running || released) return
            choreographer?.postFrameCallback(this)
            // On 90/120 Hz screens, skip frames to stay near 60 fps (slow scenery needs no more).
            if (frameTimeNanos - lastFrame < minFrameNanos) return
            lastFrame = frameTimeNanos
            draw(timeAt(frameTimeNanos))
        }
    }

    init {
        handler.post { choreographer = Choreographer.getInstance() }
    }

    fun attach(lock: Lock, unlock: Unlock, width: Int, height: Int) {
        synchronized(surfaceLock) {
            this.lock = lock
            this.unlock = unlock
            this.width = width
            this.height = height
        }
        requestDraw()
    }

    fun resize(width: Int, height: Int) {
        synchronized(surfaceLock) {
            this.width = width
            this.height = height
        }
        requestDraw()
    }

    /** Stops drawing to the surface; returns once no frame is being drawn any more. */
    fun detach() {
        synchronized(surfaceLock) {
            lock = null
            unlock = null
        }
    }

    fun setRunning(run: Boolean) {
        handler.post {
            if (released || run == running) return@post
            val now = System.nanoTime()
            if (run) {
                since = now
                lastFrame = 0L
                running = true
                choreographer?.postFrameCallback(frameCallback)
                tilt?.start(handler, ::onTilt)
            } else {
                offset = timeAt(now)
                running = false
                tilt?.stop()
                choreographer?.removeFrameCallback(frameCallback)
                draw(offset)
            }
        }
    }

    /** Draws one frame soon (still pictures, parallax while paused, new size or scene). */
    fun requestDraw() {
        handler.post {
            if (released || running || drawPending) return@post
            drawPending = true
            handler.post {
                drawPending = false
                if (!running) draw(offset)
            }
        }
    }

    fun release() {
        detach()
        handler.post {
            released = true
            running = false
            tilt?.stop()
            choreographer?.removeFrameCallback(frameCallback)
        }
        thread.quitSafely()
    }

    private fun timeAt(nanos: Long): Float =
        if (running) offset + (nanos - since).coerceAtLeast(0L) / 1_000_000_000f else offset

    private fun draw(t: Float) {
        val r = renderer ?: return
        synchronized(surfaceLock) {
            val l = lock ?: return
            val u = unlock ?: return
            if (width <= 0 || height <= 0) return
            val canvas = try {
                l.lock()
            } catch (e: RuntimeException) {
                null
            } ?: return
            try {
                r.tilt(tiltX, tiltY)
                val old = previous
                val fade = (System.nanoTime() - fadeFrom) / FADE_NANOS.toFloat()
                if (old != null && fade < 1f) {
                    old.draw(canvas, width, height, t, parallax)
                    val eased = fade * fade * (3f - 2f * fade)
                    val layer = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * eased).toInt())
                    r.draw(canvas, width, height, t, parallax)
                    canvas.restoreToCount(layer)
                    // A still picture has no frame clock, so it asks for the next step itself.
                    if (!running) handler.postDelayed({ if (!released && !running) draw(offset) }, 16)
                } else {
                    previous = null
                    r.draw(canvas, width, height, t, parallax)
                }
                if (daylight) {
                    val now = System.currentTimeMillis()
                    if (now >= tintUntil) {
                        tint = Daylight.tintAt(now)
                        tintUntil = now + 60_000L
                    }
                    if (tint ushr 24 != 0) canvas.drawColor(tint)
                }
            } finally {
                try {
                    u.unlock(canvas)
                } catch (_: RuntimeException) {
                    // Surface went away mid-frame; the next attach starts fresh.
                }
            }
        }
    }

    private companion object {
        const val FADE_NANOS = 900_000_000L
    }
}
