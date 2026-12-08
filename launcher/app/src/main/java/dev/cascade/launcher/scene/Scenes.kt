package dev.cascade.launcher.scene

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.cascade.launcher.data.Scene
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Draws one animated landscape. Used both behind the launcher (Compose canvas) and by the
 * live wallpaper service (SurfaceHolder canvas), so it only uses plain android.graphics calls
 * that work on hardware canvases (no MaskFilter, no bitmaps).
 */
interface SceneRenderer {
    /**
     * @param t seconds since start; the scene is a pure function of time.
     * @param parallax -1..1 (current page offset); near layers move more than far ones.
     */
    fun draw(canvas: Canvas, width: Int, height: Int, t: Float, parallax: Float)
}

object Scenes {
    fun create(scene: Scene): SceneRenderer? = when (scene) {
        Scene.NONE -> null
        Scene.FOREST -> ForestScene()
        Scene.NIGHT -> NightScene()
        Scene.OCEAN -> OceanScene()
        Scene.AURORA -> AuroraScene()
    }
}

// ---- shared building blocks ------------------------------------------------------------

internal fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

private const val TAU = (2 * PI).toFloat()

internal abstract class BaseScene : SceneRenderer {
    protected var w = 0f
    protected var h = 0f

    final override fun draw(canvas: Canvas, width: Int, height: Int, t: Float, parallax: Float) {
        if (width <= 0 || height <= 0) return
        if (width.toFloat() != w || height.toFloat() != h) {
            w = width.toFloat()
            h = height.toFloat()
            layout()
        }
        render(canvas, t, parallax.coerceIn(-1f, 1f))
    }

    /** Rebuild everything that depends on the size. */
    protected abstract fun layout()

    protected abstract fun render(canvas: Canvas, t: Float, p: Float)

    /** save() + shift sideways by depth; the caller restores. */
    protected fun Canvas.shift(p: Float, depth: Float) {
        save()
        translate(-p * w * depth, 0f)
    }

    protected fun vertical(vararg stops: Pair<Float, Int>, from: Float = 0f, to: Float = h): Paint =
        Paint().apply {
            shader = LinearGradient(
                0f, from, 0f, to,
                stops.map { it.second }.toIntArray(),
                stops.map { it.first }.toFloatArray(),
                Shader.TileMode.CLAMP,
            )
        }

    /** Soft round light: a radial gradient from [color] to transparent. */
    protected fun glow(cx: Float, cy: Float, r: Float, color: Int, alpha: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(cx, cy, r, intArrayOf(withAlpha(color, alpha), withAlpha(color, alpha / 3), withAlpha(color, 0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    /** Darkens top and bottom a little so white labels stay readable. */
    protected fun scrims(canvas: Canvas, top: Int = 0x55, bottom: Int = 0x88) {
        val t = topScrim ?: vertical(0f to withAlpha(0, top), 1f to 0, from = 0f, to = h * 0.3f).also { topScrim = it }
        val b = bottomScrim ?: vertical(0f to 0, 1f to withAlpha(0, bottom), from = h * 0.55f, to = h).also { bottomScrim = it }
        canvas.drawRect(0f, 0f, w, h * 0.3f, t)
        canvas.drawRect(0f, h * 0.55f, w, h, b)
    }

    private var topScrim: Paint? = null
    private var bottomScrim: Paint? = null

    protected fun resetScrims() {
        topScrim = null
        bottomScrim = null
    }
}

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

/** A hill or mountain silhouette: y(x) from summed sines, filled down to [bottom]. */
internal class Ridge(
    seed: Int,
    private val base: Float,
    private val amp: Float,
    private val peaky: Boolean = false,
    private val waves: Int = 3,
) {
    private val rnd = Random(seed)
    private val freq = FloatArray(waves) { i -> (1.5f + rnd.nextFloat() * 2.5f) * (i + 1) }
    private val ph = FloatArray(waves) { rnd.nextFloat() * TAU }
    private val weight = FloatArray(waves) { i -> 1f / (i + 1.3f) }
    private val norm = weight.sum()

    /** 0..1 height at normalized x. */
    fun level(nx: Float): Float {
        var s = 0f
        for (i in 0 until waves) {
            val v = sin(nx * freq[i] + ph[i])
            s += weight[i] * (if (peaky) 1f - abs(v) else (v + 1f) / 2f)
        }
        return s / norm
    }

    fun y(x: Float, w: Float, h: Float): Float = h * (base - amp * level(x / w))

    fun path(w: Float, h: Float, bottom: Float = h): Path = Path().apply {
        val step = w / 64f
        var x = -0.2f * w
        moveTo(x, bottom)
        while (x <= 1.2f * w) {
            lineTo(x, y(x, w, h))
            x += step
        }
        lineTo(1.2f * w, bottom)
        close()
    }
}

/** Pine trees standing on a ridge; they sway a little in the wind. */
internal class PineRow(
    seed: Int,
    private val ridge: Ridge,
    private val count: Int,
    private val minH: Float,
    private val maxH: Float,
    color: Int,
) {
    private val rnd = Random(seed)
    private val nx = FloatArray(count) { i -> -0.15f + (i + rnd.nextFloat() * 0.8f) * 1.3f / count }
    private val size = FloatArray(count) { minH + rnd.nextFloat() * (maxH - minH) }
    private val phase = FloatArray(count) { rnd.nextFloat() * TAU }
    private val paint = fill(color)
    private val path = Path()

    fun draw(canvas: Canvas, w: Float, h: Float, t: Float, wind: Float) {
        path.rewind()
        for (i in 0 until count) {
            val x = nx[i] * w
            val base = ridge.y(x, w, h) + h * 0.01f
            val th = size[i] * h
            val sway = wind * th * 0.035f * sin(t * 0.9f + phase[i])
            pine(path, x, base, th, th * 0.42f, sway)
        }
        canvas.drawPath(path, paint)
    }

    private fun pine(p: Path, x: Float, base: Float, th: Float, tw: Float, sway: Float) {
        p.addRect(x - tw * 0.05f, base - th * 0.14f, x + tw * 0.05f, base, Path.Direction.CW)
        for (i in 0 until 3) {
            val bottomY = base - th * (0.1f + 0.28f * i)
            val topY = base - th * (0.5f + 0.25f * i)
            val half = tw / 2f * (1f - 0.24f * i)
            val sb = sway * (base - bottomY) / th
            val st = sway * (base - topY) / th
            p.moveTo(x - half + sb, bottomY)
            p.lineTo(x + half + sb, bottomY)
            p.lineTo(x + st, topY)
            p.close()
        }
    }
}

/** Little lights drifting around (fireflies, plankton, snow sparkle ...). */
internal class Drifters(count: Int, seed: Int, private val top: Float, private val bottom: Float, color: Int) {
    private val rnd = Random(seed)
    private val bx = FloatArray(count) { rnd.nextFloat() }
    private val by = FloatArray(count) { rnd.nextFloat() }
    private val ph = FloatArray(count) { rnd.nextFloat() * TAU }
    private val sp = FloatArray(count) { 0.5f + rnd.nextFloat() }
    private val core = fill(color)
    private val halo = fill(color)

    fun draw(canvas: Canvas, w: Float, h: Float, t: Float, density: Float) {
        for (i in bx.indices) {
            val x = bx[i] * w + sin(t * 0.31f * sp[i] + ph[i]) * w * 0.06f
            val y = (top + by[i] * (bottom - top)) * h + sin(t * 0.23f * sp[i] + ph[i] * 1.7f) * h * 0.03f
            val blink = (sin(t * 1.4f * sp[i] + ph[i]) * 0.9f + 0.35f).coerceIn(0f, 1f)
            if (blink <= 0.01f) continue
            halo.alpha = (60 * blink).toInt()
            core.alpha = (230 * blink).toInt()
            canvas.drawCircle(x, y, 7f * density, halo)
            canvas.drawCircle(x, y, 1.8f * density, core)
        }
    }
}

/** Soft fog banks that slowly cross the screen. */
internal class Fog(count: Int, seed: Int, private val top: Float, private val bottom: Float, color: Int, alpha: Int) {
    private val rnd = Random(seed)
    private val ox = FloatArray(count) { rnd.nextFloat() }
    private val oy = FloatArray(count) { rnd.nextFloat() }
    private val sx = FloatArray(count) { 0.35f + rnd.nextFloat() * 0.35f }
    private val speed = FloatArray(count) { 0.006f + rnd.nextFloat() * 0.01f }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(withAlpha(color, alpha), withAlpha(color, 0)), null, Shader.TileMode.CLAMP)
    }

    fun draw(canvas: Canvas, w: Float, h: Float, t: Float) {
        for (i in ox.indices) {
            val span = 1.8f
            val nx = ((ox[i] + t * speed[i]) % span) - 0.4f
            canvas.save()
            canvas.translate(nx * w, (top + oy[i] * (bottom - top)) * h)
            canvas.scale(sx[i] * w, h * 0.05f)
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
        }
    }
}

// ---- Wald: forest at dusk ----------------------------------------------------------------

internal class ForestScene : BaseScene() {
    private val stars = Stars(70, 11)
    private val farMountain = Ridge(1, base = 0.60f, amp = 0.16f, peaky = true)
    private val nearMountain = Ridge(2, base = 0.66f, amp = 0.11f, peaky = true)
    private val hill3 = Ridge(3, base = 0.74f, amp = 0.05f)
    private val hill2 = Ridge(4, base = 0.82f, amp = 0.05f)
    private val hill1 = Ridge(5, base = 0.92f, amp = 0.05f)
    private val trees3 = PineRow(13, hill3, 26, 0.06f, 0.10f, 0xFF24484B.toInt())
    private val trees2 = PineRow(14, hill2, 16, 0.10f, 0.16f, 0xFF15302F.toInt())
    private val trees1 = PineRow(15, hill1, 9, 0.18f, 0.28f, 0xFF081615.toInt())
    private val fog = Fog(6, 21, 0.66f, 0.84f, 0xFFD6E9E0.toInt(), 0x30)
    private val fireflies = Drifters(22, 31, 0.70f, 0.97f, 0xFFF7F0A2.toInt())

    private lateinit var sky: Paint
    private lateinit var sunGlow: Paint
    private val sunPaint = fill(0xFFFFE3B3.toInt())
    private lateinit var farPath: Path
    private lateinit var nearPath: Path
    private lateinit var hill3Path: Path
    private lateinit var hill2Path: Path
    private lateinit var hill1Path: Path
    private val farPaint = fill(0xFF41767A.toInt())
    private val nearPaint = fill(0xFF2D5A5C.toInt())
    private val hill3Paint = fill(0xFF24484B.toInt())
    private val hill2Paint = fill(0xFF15302F.toInt())
    private val hill1Paint = fill(0xFF081615.toInt())
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(
            0f to 0xFF081620.toInt(), 0.35f to 0xFF123440.toInt(), 0.55f to 0xFF2F605C.toInt(),
            0.66f to 0xFFE2A66B.toInt(), 1f to 0xFFE2A66B.toInt(),
        )
        sunGlow = glow(w * 0.68f, h * 0.57f, w * 0.55f, 0xFFFFD9A0.toInt(), 0x90)
        farPath = farMountain.path(w, h)
        nearPath = nearMountain.path(w, h)
        hill3Path = hill3.path(w, h)
        hill2Path = hill2.path(w, h)
        hill1Path = hill1.path(w, h)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        stars.draw(canvas, w, h * 0.4f, t, density, brightness = 0.8f)
        canvas.drawCircle(w * 0.68f, h * 0.57f, w * 0.55f, sunGlow)
        canvas.drawCircle(w * 0.68f, h * 0.57f, w * 0.065f, sunPaint)
        canvas.restore()

        canvas.shift(p, 0.02f); canvas.drawPath(farPath, farPaint); canvas.restore()
        canvas.shift(p, 0.035f); canvas.drawPath(nearPath, nearPaint); canvas.restore()
        fog.draw(canvas, w, h, t)

        canvas.shift(p, 0.05f)
        canvas.drawPath(hill3Path, hill3Paint)
        trees3.draw(canvas, w, h, t, wind = 0.6f)
        canvas.restore()

        canvas.shift(p, 0.07f)
        canvas.drawPath(hill2Path, hill2Paint)
        trees2.draw(canvas, w, h, t, wind = 0.8f)
        canvas.restore()

        canvas.shift(p, 0.1f)
        canvas.drawPath(hill1Path, hill1Paint)
        trees1.draw(canvas, w, h, t, wind = 1f)
        fireflies.draw(canvas, w, h, t, density)
        canvas.restore()

        scrims(canvas)
    }
}

// ---- Sternennacht: starry night with moon and shooting stars ----------------------------

internal class NightScene : BaseScene() {
    private val stars = Stars(180, 41)
    private val hill2 = Ridge(42, base = 0.80f, amp = 0.08f)
    private val hill1 = Ridge(43, base = 0.90f, amp = 0.06f)
    private val trees = PineRow(44, hill1, 11, 0.12f, 0.22f, 0xFF03060F.toInt())
    private val treesBack = PineRow(45, hill2, 18, 0.05f, 0.09f, 0xFF0A1430.toInt())
    private lateinit var sky: Paint
    private lateinit var milky: Paint
    private lateinit var moonGlow: Paint
    private lateinit var moon: Path
    private val moonPaint = fill(0xFFF4EFD8.toInt())
    private lateinit var hill2Path: Path
    private lateinit var hill1Path: Path
    private val hill2Paint = fill(0xFF0A1430.toInt())
    private val hill1Paint = fill(0xFF03060F.toInt())
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val windowLight = fill(0xFFFFC46B.toInt())
    private lateinit var windowGlow: Paint
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF040817.toInt(), 0.45f to 0xFF0B1838.toInt(), 0.8f to 0xFF27386A.toInt(), 1f to 0xFF27386A.toInt())
        milky = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, h * 0.05f, w, h * 0.45f,
                intArrayOf(0, 0x22B9C8FF, 0x33DCD4FF, 0x22B9C8FF, 0), floatArrayOf(0f, 0.3f, 0.5f, 0.7f, 1f), Shader.TileMode.CLAMP)
        }
        val mx = w * 0.74f; val my = h * 0.2f; val r = w * 0.075f
        moonGlow = glow(mx, my, r * 5f, 0xFFE8EEFF.toInt(), 0x50)
        moon = Path().apply {
            addCircle(mx, my, r, Path.Direction.CW)
            op(Path().apply { addCircle(mx + r * 0.45f, my - r * 0.2f, r * 0.85f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
        }
        hill2Path = hill2.path(w, h)
        hill1Path = hill1.path(w, h)
        windowGlow = glow(w * 0.3f, hill2.y(w * 0.3f, w, h) - h * 0.012f, w * 0.06f, 0xFFFFC46B.toInt(), 0x70)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        canvas.drawRect(-w * 0.1f, 0f, w * 1.1f, h * 0.6f, milky)
        stars.draw(canvas, w, h * 0.75f, t, density)
        shootingStar(canvas, t)
        canvas.restore()

        canvas.shift(p, 0.02f)
        canvas.drawCircle(w * 0.74f, h * 0.2f, w * 0.075f * 5f, moonGlow)
        canvas.drawPath(moon, moonPaint)
        canvas.restore()

        canvas.shift(p, 0.05f)
        canvas.drawPath(hill2Path, hill2Paint)
        treesBack.draw(canvas, w, h, t, wind = 0.4f)
        // A tiny cabin with a warm window.
        val cx = w * 0.3f
        val cy = hill2.y(cx, w, h)
        canvas.drawCircle(cx, cy - h * 0.012f, w * 0.06f, windowGlow)
        canvas.drawRect(cx - w * 0.03f, cy - h * 0.024f, cx + w * 0.03f, cy + h * 0.004f, hill1Paint)
        cabinRoof.rewind()
        cabinRoof.moveTo(cx - w * 0.04f, cy - h * 0.022f)
        cabinRoof.lineTo(cx + w * 0.04f, cy - h * 0.022f)
        cabinRoof.lineTo(cx, cy - h * 0.042f)
        cabinRoof.close()
        canvas.drawPath(cabinRoof, hill1Paint)
        windowLight.alpha = (200 + 55 * sin(t * 2.3f)).toInt()
        canvas.drawRect(cx - w * 0.012f, cy - h * 0.016f, cx + w * 0.004f, cy - h * 0.006f, windowLight)
        canvas.restore()

        canvas.shift(p, 0.09f)
        canvas.drawPath(hill1Path, hill1Paint)
        trees.draw(canvas, w, h, t, wind = 0.6f)
        canvas.restore()
        scrims(canvas, top = 0x30, bottom = 0x70)
    }

    private val cabinRoof = Path()

    /** One shooting star every 8 s, somewhere new each time. */
    private fun shootingStar(canvas: Canvas, t: Float) {
        val period = 8f
        val k = (t / period).toInt()
        val local = t - k * period
        val dur = 1.1f
        if (local > dur) return
        val rnd = Random(k * 7919 + 3)
        val sx = w * (0.15f + rnd.nextFloat() * 0.6f)
        val sy = h * (0.05f + rnd.nextFloat() * 0.2f)
        val f = local / dur
        val len = w * 0.35f
        val hx = sx + len * f
        val hy = sy + len * 0.45f * f
        val fade = sin(f * PI.toFloat())
        trail.strokeWidth = 2.2f * density
        trail.shader = LinearGradient(hx, hy, hx - w * 0.16f, hy - w * 0.072f,
            withAlpha(0xFFFFFFFF.toInt(), (255 * fade).toInt()), 0, Shader.TileMode.CLAMP)
        canvas.drawLine(hx, hy, hx - w * 0.16f, hy - w * 0.072f, trail)
    }
}

// ---- Meer: sunset at sea --------------------------------------------------------------

internal class OceanScene : BaseScene() {
    private lateinit var sky: Paint
    private lateinit var sea: Paint
    private lateinit var sunGlow: Paint
    private val sun = fill(0xFFFFD49A.toInt())
    private val shimmer = fill(0xFFFFE0B0.toInt())
    private val waveColors = intArrayOf(0xCC3A4F80.toInt(), 0xDD27386A.toInt(), 0xEE18264E.toInt(), 0xFF0C1634.toInt())
    private val wavePaints = waveColors.map { fill(it) }
    private val wavePath = Path()
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(0x66FFB8A8, 0x00FFB8A8), null, Shader.TileMode.CLAMP)
    }
    private val bird = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xCC1B1530.toInt(); strokeCap = Paint.Cap.ROUND }
    private val birdPath = Path()
    private val sparkle = Drifters(14, 61, 0.62f, 0.95f, 0xFFFFF1D0.toInt())
    private val horizon get() = h * 0.58f
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF1A2348.toInt(), 0.3f to 0xFF4B3F74.toInt(), 0.47f to 0xFFD9787A.toInt(), 0.58f to 0xFFFFC08A.toInt(), 1f to 0xFFFFC08A.toInt())
        sea = vertical(0f to 0xFF4C5A8A.toInt(), 1f to 0xFF0A1230.toInt(), from = horizon, to = h)
        sunGlow = glow(w * 0.5f, horizon, w * 0.7f, 0xFFFFC890.toInt(), 0xA0)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, horizon, sky)
        canvas.shift(p, 0.015f)
        for (i in 0 until 4) {
            val cx = ((i * 0.37f + t * 0.004f * (1 + i % 2)) % 1.6f - 0.3f) * w
            canvas.save()
            canvas.translate(cx, h * (0.12f + 0.08f * i))
            canvas.scale(w * (0.3f + 0.05f * i), h * 0.025f)
            canvas.drawCircle(0f, 0f, 1f, cloudPaint)
            canvas.restore()
        }
        canvas.drawCircle(w * 0.5f, horizon, w * 0.7f, sunGlow)
        canvas.save()
        canvas.clipRect(0f, 0f, w * 2f, horizon)
        canvas.drawCircle(w * 0.5f, horizon + w * 0.02f, w * 0.1f, sun)
        canvas.restore()
        birds(canvas, t)
        canvas.restore()

        canvas.drawRect(0f, horizon, w, h, sea)
        // Sun path on the water.
        for (i in 0 until 14) {
            val y = horizon + h * 0.008f + i * h * 0.014f
            val width = w * (0.12f - i * 0.004f) * (0.7f + 0.3f * sin(t * 1.7f + i * 1.3f))
            shimmer.alpha = (150 - i * 9).coerceAtLeast(25)
            val x = w * 0.5f + sin(t * 0.8f + i) * w * 0.012f
            canvas.drawRect(x - width / 2, y, x + width / 2, y + h * 0.004f, shimmer)
        }
        for (i in wavePaints.indices) {
            canvas.shift(p, 0.03f + 0.025f * i)
            wave(canvas, h * (0.66f + 0.085f * i), h * (0.006f + 0.004f * i), t * (0.35f + 0.15f * i), 3f + i)
            canvas.drawPath(wavePath, wavePaints[i])
            canvas.restore()
        }
        sparkle.draw(canvas, w, h, t, density * 0.7f)
        scrims(canvas, top = 0x40, bottom = 0x60)
    }

    private fun wave(canvas: Canvas, baseY: Float, amp: Float, phase: Float, freq: Float) {
        wavePath.rewind()
        val step = w / 48f
        var x = -0.2f * w
        wavePath.moveTo(x, h)
        while (x <= 1.2f * w) {
            val nx = x / w
            wavePath.lineTo(x, baseY + amp * (sin(nx * freq * TAU / 2 + phase) + 0.5f * sin(nx * freq * TAU + phase * 1.6f)))
            x += step
        }
        wavePath.lineTo(1.2f * w, h)
        wavePath.close()
    }

    private fun birds(canvas: Canvas, t: Float) {
        bird.strokeWidth = 1.6f * density
        for (i in 0 until 3) {
            val x = ((0.1f + i * 0.13f + t * 0.012f) % 1.4f - 0.2f) * w
            val y = h * (0.26f + 0.03f * i) + sin(t * 0.5f + i) * h * 0.01f
            val s = w * 0.018f
            val flap = sin(t * 5f + i * 2f) * s * 0.5f
            birdPath.rewind()
            birdPath.moveTo(x - s, y - flap)
            birdPath.quadTo(x - s * 0.4f, y - s * 0.4f, x, y)
            birdPath.quadTo(x + s * 0.4f, y - s * 0.4f, x + s, y - flap)
            canvas.drawPath(birdPath, bird)
        }
    }
}

// ---- Polarlicht: northern lights over a lake ----------------------------------------------

internal class AuroraScene : BaseScene() {
    private val stars = Stars(130, 71)
    private val mountains = Ridge(72, base = 0.70f, amp = 0.14f, peaky = true)
    private val shore = Ridge(73, base = 0.9f, amp = 0.04f)
    private val trees = PineRow(74, shore, 12, 0.10f, 0.2f, 0xFF020509.toInt())
    private lateinit var sky: Paint
    private lateinit var lake: Paint
    private lateinit var mountainPath: Path
    private lateinit var shorePath: Path
    private val mountainPaint = fill(0xFF08131D.toInt())
    private val shorePaint = fill(0xFF020509.toInt())
    private val ribbonPath = Path()
    private val ribbons = listOf(
        Ribbon(0.30f, 0xFF5CFFB0.toInt(), 0.9f, 0f),
        Ribbon(0.22f, 0xFF4AD8FF.toInt(), 0.7f, 2.1f),
        Ribbon(0.38f, 0xFFB98CFF.toInt(), 0.55f, 4.2f),
    )
    private val lakeTop get() = h * 0.72f
    private val lakeBottom get() = h * 0.88f
    private var density = 1f

    private class Ribbon(val y: Float, val color: Int, val strength: Float, val phase: Float) {
        lateinit var paint: Paint
    }

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF01040C.toInt(), 0.5f to 0xFF061827.toInt(), 0.72f to 0xFF0D2B38.toInt(), 1f to 0xFF0D2B38.toInt())
        lake = vertical(0f to 0xFF0B2430.toInt(), 1f to 0xFF030B12.toInt(), from = lakeTop, to = lakeBottom)
        mountainPath = mountains.path(w, h)
        shorePath = shore.path(w, h)
        for (r in ribbons) {
            r.paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)
                shader = LinearGradient(0f, h * (r.y - 0.2f), 0f, h * (r.y + 0.12f),
                    intArrayOf(0, withAlpha(r.color, (70 * r.strength).toInt()), withAlpha(r.color, (200 * r.strength).toInt()), 0),
                    floatArrayOf(0f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP)
            }
        }
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        stars.draw(canvas, w, h * 0.7f, t, density, brightness = 0.85f)
        canvas.restore()

        canvas.shift(p, 0.02f)
        drawRibbons(canvas, t, 1f)
        canvas.restore()

        // Reflection in the lake: the sky mirrored, darker.
        canvas.drawRect(0f, lakeTop, w, lakeBottom, lake)
        canvas.save()
        canvas.clipRect(0f, lakeTop, w, lakeBottom)
        canvas.scale(1f, -1f, 0f, lakeTop)
        canvas.translate(-p * w * 0.02f, 0f)
        drawRibbons(canvas, t, 0.4f)
        canvas.restore()

        canvas.shift(p, 0.04f); canvas.drawPath(mountainPath, mountainPaint); canvas.restore()
        canvas.shift(p, 0.09f)
        canvas.drawPath(shorePath, shorePaint)
        trees.draw(canvas, w, h, t, wind = 0.5f)
        canvas.restore()
        scrims(canvas, top = 0x20, bottom = 0x60)
    }

    private fun drawRibbons(canvas: Canvas, t: Float, alpha: Float) {
        for (r in ribbons) {
            ribbonPath.rewind()
            val step = w / 40f
            val n = 49
            val top = FloatArray(n)
            val bottom = FloatArray(n)
            for (i in 0 until n) {
                val nx = -0.2f + i * 1.4f / (n - 1)
                val wave = sin(nx * 5f + t * 0.25f + r.phase) * 0.05f + sin(nx * 11f - t * 0.4f + r.phase) * 0.02f
                val thick = 0.14f + 0.08f * sin(nx * 3f + t * 0.3f + r.phase * 2)
                bottom[i] = h * (r.y + wave)
                top[i] = bottom[i] - h * thick
            }
            for (i in 0 until n) {
                val x = -0.2f * w + i * step * 1.4f * 40f / (n - 1)
                if (i == 0) ribbonPath.moveTo(x, top[i]) else ribbonPath.lineTo(x, top[i])
            }
            for (i in n - 1 downTo 0) {
                val x = -0.2f * w + i * step * 1.4f * 40f / (n - 1)
                ribbonPath.lineTo(x, bottom[i])
            }
            ribbonPath.close()
            r.paint.alpha = (255 * alpha * (0.75f + 0.25f * sin(t * 0.7f + r.phase))).toInt()
            canvas.drawPath(ribbonPath, r.paint)
        }
    }
}
