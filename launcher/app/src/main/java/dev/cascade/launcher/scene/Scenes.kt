package dev.cascade.launcher.scene

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import dev.cascade.launcher.data.Scene
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Draws one animated landscape. Used both behind the launcher (Compose canvas) and by the
 * live wallpaper service (SurfaceHolder canvas), so it only uses plain android.graphics calls
 * that work on hardware canvases (no MaskFilter).
 */
interface SceneRenderer {
    /**
     * @param t seconds since start; the scene is a pure function of time.
     * @param parallax -1..1 (current page offset); near layers move more than far ones.
     */
    fun draw(canvas: Canvas, width: Int, height: Int, t: Float, parallax: Float)

    /** How the phone is tilted, -1..1; only the 3D scenes use it. */
    fun tilt(x: Float, y: Float) = Unit

    /** Called, on any thread, when the picture got better by itself and should be drawn again. */
    var onChange: (() -> Unit)?
        get() = null
        set(_) = Unit
}

object Scenes {
    /** Null for a plain background. */
    fun create(scene: Scene, assets: AssetManager): SceneRenderer? = scene.folder?.let { LayeredScene(assets, it) }
}

/** Themes without a landscape: their colour, a touch lighter at the top. */
internal class PlainScene(private val color: Int) : SceneRenderer {
    private val paint = Paint()
    private var height = 0
    override fun draw(canvas: Canvas, width: Int, height: Int, t: Float, parallax: Float) {
        if (height != this.height) {
            this.height = height
            fun up(shift: Int) = (color shr shift and 255).let { it + (255 - it) / 14 }
            // Pure black stays pure black: those pixels are switched off on OLED screens.
            val top = if (color and 0xFFFFFF == 0) color else (255 shl 24) or (up(16) shl 16) or (up(8) shl 8) or up(0)
            paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), top, color, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}

// ---- shared building blocks ------------------------------------------------------------

internal fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

internal const val TAU = (2 * PI).toFloat()

internal fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

/** Twinkling stars in the region [0, w] x [0, maxY]. */
internal class Stars(count: Int, seed: Int) {
    private val rnd = Random(seed)
    private val xs = FloatArray(count) { rnd.nextFloat() }
    private val ys = FloatArray(count) { rnd.nextFloat().let { it * it } } // denser near the top
    private val rs = FloatArray(count) { 0.6f + rnd.nextFloat() * rnd.nextFloat() * 1.8f }
    private val phase = FloatArray(count) { rnd.nextFloat() * TAU }
    private val speed = FloatArray(count) { 0.6f + rnd.nextFloat() * 1.8f }
    private val paint = fill(0xFFFFFFFF.toInt())

    fun draw(canvas: Canvas, w: Float, maxY: Float, t: Float, density: Float, brightness: Float = 1f) {
        for (i in xs.indices) {
            val tw = 0.55f + 0.45f * sin(t * speed[i] + phase[i])
            paint.alpha = (255 * tw * brightness).toInt().coerceIn(0, 255)
            canvas.drawCircle(xs[i] * w, ys[i] * maxY, rs[i] * density, paint)
        }
    }
}
