package dev.cascade.launcher.scene

import android.content.res.AssetManager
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

    /** How the phone is tilted, -1..1; only the 3D scenes use it. */
    fun tilt(x: Float, y: Float) = Unit

    /** Called, on any thread, when the picture got better by itself and should be drawn again. */
    var onChange: (() -> Unit)?
        get() = null
        set(_) = Unit
}

object Scenes {
    fun create(scene: Scene, assets: AssetManager): SceneRenderer? =
        scene.folder?.let { LayeredScene(assets, it) } ?: drawn(scene)

    private fun drawn(scene: Scene): SceneRenderer? = when (scene) {
        Scene.NONE, Scene.LAKE, Scene.VILLAGE, Scene.MAGIC -> null
        Scene.FOREST -> ForestScene()
        Scene.NIGHT -> NightScene()
        Scene.OCEAN -> OceanScene()
        Scene.AURORA -> AuroraScene()
        Scene.SNOW -> SnowScene()
        Scene.SAKURA -> SakuraScene()
        Scene.DESERT -> DesertScene()
        Scene.CITY -> CityScene()
        Scene.NEBULA -> NebulaScene()
        Scene.AUTUMN -> AutumnScene()
        Scene.LAVENDER -> LavenderScene()
        Scene.UNDERWATER -> UnderwaterScene()
        Scene.CABIN -> CabinScene()
        Scene.CAMPFIRE -> CampfireScene()
        Scene.WINDOW -> WindowScene()
        Scene.LANTERNS -> LanternScene()
    }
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

/** The moon stands beside the clock, not behind it. */
private const val MOON_X = 0.86f
private const val MOON_Y = 0.105f

internal const val TAU = (2 * PI).toFloat()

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
        // Same winding as the branches below, or the overlap would be punched out.
        p.addRect(x - tw * 0.05f, base - th * 0.14f, x + tw * 0.05f, base, Path.Direction.CCW)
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
    private val milky = SoftLight(0xFFC3CCFF.toInt())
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
        val mx = w * MOON_X; val my = h * MOON_Y; val r = w * 0.062f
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
        canvas.save()
        canvas.rotate(-32f, w * 0.5f, h * 0.36f)
        milky.draw(canvas, w * 0.5f, h * 0.36f, w * 1.0f, h * 0.085f, 58)
        milky.draw(canvas, w * 0.62f, h * 0.36f, w * 0.45f, h * 0.035f, 50)
        canvas.restore()
        stars.draw(canvas, w, h * 0.75f, t, density)
        shootingStar(canvas, t)
        canvas.restore()

        canvas.shift(p, 0.02f)
        canvas.drawCircle(w * MOON_X, h * MOON_Y, w * 0.062f * 5f, moonGlow)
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

// ---- Winterwald: snowy forest at night, snow falling ----------------------------------------

/** Falling particles (snow, petals, rain) that wrap around the screen. */
internal class Fall(
    count: Int,
    seed: Int,
    private val speed: Float,
    private val drift: Float,
    private val minR: Float,
    private val maxR: Float,
    color: Int,
) {
    private val rnd = Random(seed)
    private val x0 = FloatArray(count) { rnd.nextFloat() }
    private val y0 = FloatArray(count) { rnd.nextFloat() }
    private val r = FloatArray(count) { minR + rnd.nextFloat() * (maxR - minR) }
    private val ph = FloatArray(count) { rnd.nextFloat() * TAU }
    private val paint = fill(color)

    /** Positions are in 0..1 of the screen; nearer (bigger) particles fall faster. */
    fun forEach(w: Float, h: Float, t: Float, block: (x: Float, y: Float, r: Float, phase: Float) -> Unit) {
        for (i in x0.indices) {
            val depth = (r[i] - minR) / (maxR - minR + 0.001f)
            val y = ((y0[i] + t * speed * (0.6f + depth)) % 1.1f) - 0.05f
            val x = (x0[i] + sin(t * 0.6f + ph[i]) * drift + t * drift * 0.2f) % 1f
            block(x * w, y * h, r[i], ph[i])
        }
    }

    fun drawDots(canvas: Canvas, w: Float, h: Float, t: Float, density: Float, alpha: Int) {
        paint.alpha = alpha
        forEach(w, h, t) { x, y, r, _ -> canvas.drawCircle(x, y, r * density, paint) }
    }
}

internal class SnowScene : BaseScene() {
    private val stars = Stars(80, 81)
    private val far = Ridge(82, base = 0.66f, amp = 0.12f, peaky = true)
    private val hill2 = Ridge(83, base = 0.80f, amp = 0.05f)
    private val hill1 = Ridge(84, base = 0.91f, amp = 0.04f)
    private val trees2 = PineRow(85, hill2, 16, 0.08f, 0.13f, 0xFF1E3550.toInt())
    private val trees1 = PineRow(86, hill1, 9, 0.16f, 0.26f, 0xFF0E1B2C.toInt())
    private val snow = Fall(140, 87, speed = 0.035f, drift = 0.02f, minR = 1f, maxR = 3.2f, color = 0xFFFFFFFF.toInt())
    private lateinit var sky: Paint
    private lateinit var moonGlow: Paint
    private val moon = fill(0xFFF2F6FF.toInt())
    private lateinit var farPath: Path
    private lateinit var hill2Path: Path
    private lateinit var hill1Path: Path
    private val farPaint = fill(0xFF5F7E9E.toInt())
    private lateinit var hill2Paint: Paint
    private lateinit var hill1Paint: Paint
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF0B1630.toInt(), 0.5f to 0xFF1F3A63.toInt(), 0.75f to 0xFF557AA6.toInt(), 1f to 0xFF557AA6.toInt())
        moonGlow = glow(w * MOON_X, h * MOON_Y, w * 0.4f, 0xFFDDE8FF.toInt(), 0x60)
        // Moonlit snow is blue, not white; darker towards the edge so labels stay readable.
        hill2Paint = vertical(0f to 0xFF9DB6D8.toInt(), 1f to 0xFF6D8BB8.toInt(), from = h * 0.74f, to = h * 0.9f)
        hill1Paint = vertical(0f to 0xFF86A2CB.toInt(), 1f to 0xFF2F4872.toInt(), from = h * 0.86f, to = h)
        farPath = far.path(w, h)
        hill2Path = hill2.path(w, h)
        hill1Path = hill1.path(w, h)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        stars.draw(canvas, w, h * 0.5f, t, density, brightness = 0.7f)
        canvas.drawCircle(w * MOON_X, h * MOON_Y, w * 0.4f, moonGlow)
        canvas.drawCircle(w * MOON_X, h * MOON_Y, w * 0.05f, moon)
        canvas.restore()
        canvas.shift(p, 0.025f); canvas.drawPath(farPath, farPaint); canvas.restore()
        snow.drawDots(canvas, w, h * 0.8f, t * 0.6f, density * 0.6f, 120)
        canvas.shift(p, 0.05f)
        canvas.drawPath(hill2Path, hill2Paint)
        trees2.draw(canvas, w, h, t, wind = 0.3f)
        canvas.restore()
        canvas.shift(p, 0.09f)
        canvas.drawPath(hill1Path, hill1Paint)
        trees1.draw(canvas, w, h, t, wind = 0.4f)
        canvas.restore()
        snow.drawDots(canvas, w, h, t, density, 230)
        scrims(canvas, top = 0x30, bottom = 0x48)
    }
}

// ---- Kirschblüte: cherry blossoms, a mountain and drifting petals -------------------------

internal class SakuraScene : BaseScene() {

    private val hill = Ridge(92, base = 0.86f, amp = 0.05f)
    private val petals = Fall(60, 93, speed = 0.03f, drift = 0.08f, minR = 2.5f, maxR = 5.5f, color = 0xFFFFB7CE.toInt())
    private lateinit var sky: Paint
    private lateinit var sunGlow: Paint
    // A red evening sun and lilac snow: app names in white stay readable in front of them.
    private val sun = fill(0xFFEE7C78.toInt())
    private lateinit var mountainPath: Path
    private lateinit var hillPath: Path
    private lateinit var snowLine: Path
    private val mountainPaint = fill(0xFF8C6E9E.toInt())
    private val snowCap = fill(0xFFC6B0D8.toInt())
    private val hillPaint = fill(0xFF3A2440.toInt())
    private val branch = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF2A1A2E.toInt(); strokeCap = Paint.Cap.ROUND }
    private val blossom = fill(0xFFFF9EC0.toInt())
    private val blossomLight = fill(0xFFFFD0E0.toInt())
    private val petalPath = Path()
    private val branchPath = Path()
    private val rnd = Random(94)
    private val clusters = List(46) { Triple(rnd.nextFloat(), rnd.nextFloat(), 0.6f + rnd.nextFloat()) }
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF2B2350.toInt(), 0.4f to 0xFF8D5C8E.toInt(), 0.62f to 0xFFF2A7A0.toInt(), 1f to 0xFFF2A7A0.toInt())
        sunGlow = glow(w * 0.62f, h * 0.5f, w * 0.5f, 0xFFFFC0AC.toInt(), 0x78)
        // One calm volcano-shaped mountain with gently curved flanks.
        mountainPath = Path().apply {
            moveTo(-0.2f * w, 0.70f * h)
            quadTo(0.2f * w, 0.66f * h, 0.40f * w, 0.44f * h)
            lineTo(0.50f * w, 0.43f * h)
            quadTo(0.72f * w, 0.66f * h, 1.2f * w, 0.70f * h)
            lineTo(1.2f * w, h)
            lineTo(-0.2f * w, h)
            close()
        }
        hillPath = hill.path(w, h)
        // Everything above this jagged line is snow.
        snowLine = Path().apply {
            moveTo(0f, 0f)
            lineTo(0f, 0.50f * h)
            val teeth = floatArrayOf(0.30f, 0.505f, 0.355f, 0.482f, 0.395f, 0.512f, 0.435f, 0.480f, 0.475f, 0.518f, 0.515f, 0.484f, 0.555f, 0.508f, 0.60f, 0.488f)
            for (k in teeth.indices step 2) lineTo(teeth[k] * w, teeth[k + 1] * h)
            lineTo(w, 0.50f * h)
            lineTo(w, 0f)
            close()
        }
        branchPath.rewind()
        // A branch reaching in from the top right, clear of the clock.
        branchPath.moveTo(1.08f * w, 0.02f * h)
        branchPath.cubicTo(0.93f * w, 0.05f * h, 0.84f * w, 0.03f * h, 0.72f * w, 0.08f * h)
        branchPath.moveTo(0.86f * w, 0.045f * h)
        branchPath.quadTo(0.86f * w, 0.1f * h, 0.8f * w, 0.12f * h)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.015f)
        canvas.drawCircle(w * 0.62f, h * 0.5f, w * 0.5f, sunGlow)
        canvas.drawCircle(w * 0.62f, h * 0.5f, w * 0.07f, sun)
        canvas.restore()
        canvas.shift(p, 0.03f)
        canvas.drawPath(mountainPath, mountainPaint)
        canvas.save()
        canvas.clipPath(snowLine)
        canvas.drawPath(mountainPath, snowCap)
        canvas.restore()
        canvas.restore()
        canvas.shift(p, 0.08f); canvas.drawPath(hillPath, hillPaint); canvas.restore()

        // Branch with blossoms, swaying gently.
        canvas.shift(p, 0.12f)
        canvas.save()
        canvas.rotate(sin(t * 0.5f) * 1.2f, w, 0f)
        branch.strokeWidth = 7f * density
        canvas.drawPath(branchPath, branch)
        for ((i, c) in clusters.withIndex()) {
            val (a, b, s) = c
            val x = (0.72f + a * 0.36f) * w
            val y = (0.015f + 0.06f * (1f - a) * b + 0.04f * b + if (a in 0.25f..0.45f) b * 0.06f else 0f) * h
            val r = (7f + 7f * s) * density * (0.92f + 0.08f * sin(t * 1.3f + i))
            canvas.drawCircle(x, y, r, if (i % 3 == 0) blossomLight else blossom)
        }
        canvas.restore()
        canvas.restore()

        petals.forEach(w, h, t) { x, y, r, phase ->
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate((t * 60f + phase * 57f) % 360f)
            petalPath.rewind()
            val s = r * density
            petalPath.addOval(-s * 1.4f, -s * 0.7f, s * 1.4f, s * 0.7f, Path.Direction.CW)
            blossomLight.alpha = 220
            canvas.drawPath(petalPath, blossomLight)
            blossomLight.alpha = 255
            canvas.restore()
        }
        scrims(canvas, top = 0x50, bottom = 0x80)
    }
}

// ---- Wüste: dunes at dusk, a big moon, drifting sand -------------------------------------

internal class DesertScene : BaseScene() {
    private val stars = Stars(90, 101)
    private val dune3 = Ridge(102, base = 0.70f, amp = 0.07f, waves = 2)
    private val dune2 = Ridge(103, base = 0.80f, amp = 0.08f, waves = 2)
    private val dune1 = Ridge(104, base = 0.92f, amp = 0.06f, waves = 2)
    private val sand = Drifters(26, 105, 0.72f, 0.98f, 0xFFFFE2B8.toInt())
    private lateinit var sky: Paint
    private lateinit var moonGlow: Paint
    private val moon = fill(0xFFFFF2DA.toInt())
    private lateinit var d3: Path
    private lateinit var d2: Path
    private lateinit var d1: Path
    private lateinit var p3: Paint
    private lateinit var p2: Paint
    private lateinit var p1: Paint
    private val cactus = fill(0xFF1D0F14.toInt())
    private val cactusPath = Path()
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF140F2E.toInt(), 0.45f to 0xFF4A2A5C.toInt(), 0.66f to 0xFFE0866A.toInt(), 1f to 0xFFE0866A.toInt())
        moonGlow = glow(w * 0.7f, h * 0.3f, w * 0.45f, 0xFFFFE6C4.toInt(), 0x70)
        d3 = dune3.path(w, h); d2 = dune2.path(w, h); d1 = dune1.path(w, h)
        p3 = vertical(0f to 0xFFB4614E.toInt(), 1f to 0xFF6B3242.toInt(), from = h * 0.6f, to = h)
        p2 = vertical(0f to 0xFF8A4048.toInt(), 1f to 0xFF3F1C30.toInt(), from = h * 0.7f, to = h)
        p1 = vertical(0f to 0xFF4A1F2E.toInt(), 1f to 0xFF1D0F14.toInt(), from = h * 0.84f, to = h)
        cactusPath.rewind()
        val cx = w * 0.78f
        val base = dune1.y(cx, w, h) + h * 0.005f
        val ch = h * 0.11f
        val cw = w * 0.035f
        cactusPath.addRoundRect(cx - cw / 2, base - ch, cx + cw / 2, base, cw / 2, cw / 2, Path.Direction.CW)
        cactusPath.addRoundRect(cx - cw * 2.1f, base - ch * 0.7f, cx - cw * 1.3f, base - ch * 0.35f, cw / 2, cw / 2, Path.Direction.CW)
        cactusPath.addRect(cx - cw * 2.1f, base - ch * 0.4f, cx, base - ch * 0.33f, Path.Direction.CW)
        cactusPath.addRoundRect(cx + cw * 1.3f, base - ch * 0.85f, cx + cw * 2.1f, base - ch * 0.5f, cw / 2, cw / 2, Path.Direction.CW)
        cactusPath.addRect(cx, base - ch * 0.56f, cx + cw * 2.1f, base - ch * 0.49f, Path.Direction.CW)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        stars.draw(canvas, w, h * 0.45f, t, density, brightness = 0.75f)
        canvas.drawCircle(w * 0.7f, h * 0.3f, w * 0.45f, moonGlow)
        canvas.drawCircle(w * 0.7f, h * 0.3f, w * 0.11f, moon)
        canvas.restore()
        canvas.shift(p, 0.03f); canvas.drawPath(d3, p3); canvas.restore()
        canvas.shift(p, 0.06f); canvas.drawPath(d2, p2); canvas.restore()
        canvas.shift(p, 0.1f)
        canvas.drawPath(d1, p1)
        canvas.drawPath(cactusPath, cactus)
        canvas.restore()
        sand.draw(canvas, w, h, t * 1.6f, density * 0.6f)
        scrims(canvas, top = 0x40, bottom = 0x70)
    }
}

// ---- Regenstadt: city skyline at night in the rain ---------------------------------------

internal class CityScene : BaseScene() {
    private val rnd = Random(111)
    private class Building(val x: Float, val w: Float, val h: Float, val layer: Int, val seed: Int)
    private val buildings = buildList {
        for (layer in 0..1) {
            var x = -0.1f
            while (x < 1.15f) {
                val bw = 0.06f + rnd.nextFloat() * 0.09f
                val bh = if (layer == 0) 0.18f + rnd.nextFloat() * 0.25f else 0.12f + rnd.nextFloat() * 0.2f
                add(Building(x, bw, bh, layer, rnd.nextInt()))
                x += bw + rnd.nextFloat() * 0.015f
            }
        }
    }
    private val rain = Fall(150, 112, speed = 0.9f, drift = 0f, minR = 0.6f, maxR = 1.4f, color = 0xFFB8C8E8.toInt())
    private lateinit var sky: Paint
    private lateinit var street: Paint
    private val farPaint = fill(0xFF1A2140.toInt())
    private val nearPaint = fill(0xFF0B0F22.toInt())
    private val window = fill(0xFFFFD27A.toInt())
    private val drop = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88B8C8E8.toInt(); strokeCap = Paint.Cap.ROUND }
    private lateinit var glowPaint: Paint
    private var density = 1f
    private val groundY get() = h * 0.82f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF0A0D20.toInt(), 0.6f to 0xFF2A2350.toInt(), 0.82f to 0xFF5A3A6E.toInt(), 1f to 0xFF5A3A6E.toInt())
        street = vertical(0f to 0xFF2A1E40.toInt(), 1f to 0xFF07080F.toInt(), from = groundY, to = h)
        glowPaint = glow(w * 0.5f, groundY, w * 0.8f, 0xFFFF9AD0.toInt(), 0x40)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.drawCircle(w * 0.5f, groundY, w * 0.8f, glowPaint)
        for (layer in 0..1) {
            canvas.shift(p, if (layer == 0) 0.03f else 0.07f)
            for (b in buildings) {
                if (b.layer != layer) continue
                val left = b.x * w
                val right = (b.x + b.w) * w
                val top = groundY - b.h * h - if (layer == 0) h * 0.04f else 0f
                canvas.drawRect(left, top, right, groundY, if (layer == 0) farPaint else nearPaint)
                // Windows: a grid, some lit; a few switch on/off slowly.
                val wr = Random(b.seed)
                val cols = (b.w * w / (9f * density)).toInt().coerceAtLeast(1)
                val rows = (b.h * h / (12f * density)).toInt()
                val cw = (right - left) / cols
                for (r in 1 until rows) for (c in 0 until cols) {
                    val lit = wr.nextFloat()
                    val blink = ((t / 7f + wr.nextFloat() * 10f).toInt() % 5 == 0)
                    if (lit < 0.28f != blink && lit < 0.4f) {
                        window.alpha = if (layer == 0) 110 else 210
                        val wx = left + c * cw + cw * 0.3f
                        val wy = top + r * 12f * density
                        canvas.drawRect(wx, wy, wx + cw * 0.4f, wy + 5f * density, window)
                    }
                }
            }
            canvas.restore()
        }
        canvas.drawRect(0f, groundY, w, h, street)
        // Reflections of the lights on the wet street.
        for (i in 0 until 9) {
            val x = w * (0.08f + i * 0.11f)
            window.alpha = (60 + 40 * sin(t * 2f + i)).toInt()
            canvas.drawRect(x, groundY + h * 0.01f, x + w * 0.012f, groundY + h * (0.06f + 0.02f * (i % 3)), window)
        }
        drop.strokeWidth = 1.3f * density
        rain.forEach(w, h, t) { x, y, r, _ ->
            canvas.drawLine(x, y, x - 2f * density, y + 16f * density * r, drop)
        }
        scrims(canvas, top = 0x30, bottom = 0x60)
    }
}

// ---- Nebel im All: a nebula, a ringed planet, drifting stars -----------------------------

internal class NebulaScene : BaseScene() {
    private val stars = Stars(200, 121)
    private val near = Stars(40, 122)
    private lateinit var sky: Paint
    private val clouds = listOf(
        Triple(0.25f, 0.3f, 0xFF7A3CFF.toInt()),
        Triple(0.7f, 0.45f, 0xFFFF4FA3.toInt()),
        Triple(0.45f, 0.65f, 0xFF2EC4FF.toInt()),
    )
    private lateinit var cloudPaints: List<Paint>
    private lateinit var planet: Paint
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xAAE8D8FF.toInt() }
    private val shade = fill(0x99000000.toInt())
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF04030C.toInt(), 1f to 0xFF0B0820.toInt())
        cloudPaints = clouds.map { (_, _, c) ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(0f, 0f, 1f, intArrayOf(withAlpha(c, 0x70), withAlpha(c, 0x20), withAlpha(c, 0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)
            }
        }
        planet = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(w * 0.62f, h * 0.7f, w * 0.88f, h * 0.84f, 0xFFF0A8C8.toInt(), 0xFF5B3A8C.toInt(), Shader.TileMode.CLAMP)
        }
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        for ((i, c) in clouds.withIndex()) {
            val (cx, cy, _) = c
            canvas.save()
            canvas.translate(cx * w + sin(t * 0.05f + i) * w * 0.04f, cy * h + sin(t * 0.04f + i * 2) * h * 0.02f)
            canvas.rotate(t * 1.5f * (if (i % 2 == 0) 1 else -1) + i * 40f)
            canvas.scale(w * (0.55f + 0.05f * sin(t * 0.2f + i)), h * 0.16f)
            canvas.drawCircle(0f, 0f, 1f, cloudPaints[i])
            canvas.restore()
        }
        stars.draw(canvas, w, h, t, density, brightness = 0.9f)
        canvas.restore()

        canvas.shift(p, 0.05f)
        // Ringed planet, slowly turning ring.
        val px = w * 0.75f
        val py = h * 0.77f
        val pr = w * 0.13f
        ring.strokeWidth = 3f * density
        canvas.save()
        canvas.rotate(-18f + sin(t * 0.1f) * 2f, px, py)
        canvas.drawOval(px - pr * 2f, py - pr * 0.42f, px + pr * 2f, py + pr * 0.42f, ring)
        canvas.restore()
        canvas.drawCircle(px, py, pr, planet)
        canvas.drawCircle(px + pr * 0.35f, py + pr * 0.25f, pr * 0.95f, shade)
        canvas.save()
        canvas.clipRect(0f, 0f, w * 2f, py)
        canvas.rotate(-18f + sin(t * 0.1f) * 2f, px, py)
        canvas.drawOval(px - pr * 2f, py - pr * 0.42f, px + pr * 2f, py + pr * 0.42f, ring)
        canvas.restore()
        canvas.restore()

        // Close stars drift slowly downward, like travelling through space.
        canvas.save()
        canvas.translate(-p * w * 0.08f, (t * 6f * density) % (h * 0.5f) - h * 0.25f)
        near.draw(canvas, w, h * 1.5f, t, density * 1.4f, brightness = 0.6f)
        canvas.restore()
        scrims(canvas, top = 0x20, bottom = 0x50)
    }
}

// ---- Herbst: autumn forest at golden hour, leaves tumbling down -------------------------

/** Round-crowned broadleaf trees on a ridge, each in one of a few autumn colours. */
internal class LeafTreeRow(
    seed: Int,
    private val ridge: Ridge,
    private val count: Int,
    private val minH: Float,
    private val maxH: Float,
    trunk: Int,
    colors: IntArray,
) {
    private val rnd = Random(seed)
    private val nx = FloatArray(count) { i -> -0.1f + (i + rnd.nextFloat() * 0.7f) * 1.2f / count }
    private val size = FloatArray(count) { minH + rnd.nextFloat() * (maxH - minH) }
    private val phase = FloatArray(count) { rnd.nextFloat() * TAU }
    private val tint = IntArray(count) { rnd.nextInt(colors.size) }
    private val paints = colors.map { fill(it) }
    private val trunkPaint = fill(trunk)

    fun draw(canvas: Canvas, w: Float, h: Float, t: Float, wind: Float) {
        for (i in 0 until count) {
            val x = nx[i] * w
            val base = ridge.y(x, w, h) + h * 0.01f
            val th = size[i] * h
            val sway = wind * th * 0.03f * sin(t * 0.8f + phase[i])
            canvas.drawRect(x - th * 0.025f, base - th * 0.55f, x + th * 0.025f, base, trunkPaint)
            val p = paints[tint[i]]
            val cx = x + sway
            val cy = base - th * 0.66f
            val r = th * 0.24f
            canvas.drawCircle(cx - r * 0.7f, cy + r * 0.35f, r * 0.78f, p)
            canvas.drawCircle(cx + r * 0.72f, cy + r * 0.3f, r * 0.8f, p)
            canvas.drawCircle(cx, cy, r, p)
            canvas.drawCircle(cx + sway * 0.3f, cy - r * 0.62f, r * 0.7f, p)
        }
    }
}

internal class AutumnScene : BaseScene() {
    private val far = Ridge(111, base = 0.60f, amp = 0.10f, waves = 2)
    private val hill3 = Ridge(112, base = 0.70f, amp = 0.05f)
    private val hill2 = Ridge(113, base = 0.80f, amp = 0.05f)
    private val hill1 = Ridge(114, base = 0.93f, amp = 0.04f)
    private val trees3 = LeafTreeRow(115, hill3, 18, 0.07f, 0.10f, 0xFF5A3426.toInt(),
        intArrayOf(0xFFB8643E.toInt(), 0xFFC98446.toInt(), 0xFFA04C34.toInt()))
    private val trees2 = LeafTreeRow(116, hill2, 11, 0.11f, 0.16f, 0xFF3C1F18.toInt(),
        intArrayOf(0xFFDB8530.toInt(), 0xFFB9462C.toInt(), 0xFFE3AA38.toInt()))
    private val trees1 = LeafTreeRow(117, hill1, 6, 0.20f, 0.27f, 0xFF1E0E0A.toInt(),
        intArrayOf(0xFF5E2416.toInt(), 0xFF6E3214.toInt(), 0xFF4E1C12.toInt()))
    private val fog = Fog(5, 118, 0.62f, 0.80f, 0xFFFFD9B0.toInt(), 0x28)
    private val leaves = Fall(46, 119, speed = 0.032f, drift = 0.09f, minR = 2.6f, maxR = 5.2f, color = 0xFFE08A3A.toInt())
    private val leafPaints = listOf(0xFFE8933A, 0xFFC4482C, 0xFFF0B640, 0xFF9E3B22).map { fill(it.toInt()) }
    private val leafPath = Path()
    private lateinit var sky: Paint
    private lateinit var sunGlow: Paint
    private val sun = fill(0xFFFFE6B8.toInt())
    private lateinit var farPath: Path
    private lateinit var hill3Path: Path
    private lateinit var hill2Path: Path
    private lateinit var hill1Path: Path
    private val farPaint = fill(0xFF9A5C50.toInt())
    private val hill3Paint = fill(0xFF6E3C30.toInt())
    private val hill2Paint = fill(0xFF4A2418.toInt())
    private val hill1Paint = fill(0xFF24120C.toInt())
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(
            0f to 0xFF2A1F3D.toInt(), 0.32f to 0xFF7B3F4C.toInt(), 0.55f to 0xFFE08A50.toInt(),
            0.66f to 0xFFF6BC6E.toInt(), 1f to 0xFFF6BC6E.toInt(),
        )
        sunGlow = glow(w * 0.3f, h * 0.56f, w * 0.6f, 0xFFFFD8A0.toInt(), 0x9A)
        farPath = far.path(w, h)
        hill3Path = hill3.path(w, h)
        hill2Path = hill2.path(w, h)
        hill1Path = hill1.path(w, h)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        canvas.drawCircle(w * 0.3f, h * 0.56f, w * 0.6f, sunGlow)
        canvas.drawCircle(w * 0.3f, h * 0.56f, w * 0.07f, sun)
        canvas.restore()
        canvas.shift(p, 0.025f); canvas.drawPath(farPath, farPaint); canvas.restore()
        fog.draw(canvas, w, h, t)
        canvas.shift(p, 0.045f)
        canvas.drawPath(hill3Path, hill3Paint)
        trees3.draw(canvas, w, h, t, wind = 0.5f)
        canvas.restore()
        canvas.shift(p, 0.07f)
        canvas.drawPath(hill2Path, hill2Paint)
        trees2.draw(canvas, w, h, t, wind = 0.7f)
        canvas.restore()
        canvas.shift(p, 0.1f)
        canvas.drawPath(hill1Path, hill1Paint)
        trees1.draw(canvas, w, h, t, wind = 0.9f)
        canvas.restore()

        // Leaves tumble: they spin and flip (the y-scale) as they fall.
        leaves.forEach(w, h, t) { x, y, r, phase ->
            val s = r * density
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate((t * 50f + phase * 57f) % 360f)
            canvas.scale(1f, 0.35f + 0.65f * abs(sin(t * 1.7f + phase)))
            leafPath.rewind()
            leafPath.moveTo(-s * 1.5f, 0f)
            leafPath.quadTo(0f, -s * 1.1f, s * 1.5f, 0f)
            leafPath.quadTo(0f, s * 1.1f, -s * 1.5f, 0f)
            canvas.drawPath(leafPath, leafPaints[((phase * 10).toInt() and 0x7FFFFFFF) % leafPaints.size])
            canvas.restore()
        }
        scrims(canvas, top = 0x58, bottom = 0x88)
    }
}

// ---- Lavendel: lavender field at sunset, butterflies ---------------------------------------

internal class LavenderScene : BaseScene() {
    private val far = Ridge(121, base = 0.60f, amp = 0.045f, waves = 2)
    private val near = Ridge(122, base = 0.635f, amp = 0.025f, waves = 2)
    private val rnd = Random(123)
    private val stalks = 46
    private val stalkX = FloatArray(stalks) { rnd.nextFloat() * 1.1f - 0.05f }
    private val stalkH = FloatArray(stalks) { 0.12f + rnd.nextFloat() * 0.12f }
    private val stalkPh = FloatArray(stalks) { rnd.nextFloat() * TAU }
    private val butterflies = 5
    private val bx = FloatArray(butterflies) { rnd.nextFloat() }
    private val by = FloatArray(butterflies) { 0.68f + rnd.nextFloat() * 0.18f }
    private val bph = FloatArray(butterflies) { rnd.nextFloat() * TAU }
    private lateinit var sky: Paint
    private lateinit var sunGlow: Paint
    private lateinit var field: Paint
    private val sun = fill(0xFFFFE3B0.toInt())
    private lateinit var farPath: Path
    private lateinit var nearPath: Path
    private val farPaint = fill(0xFF6E4D8E.toInt())
    private val nearPaint = fill(0xFF4C3270.toInt())
    private val rowPaints = arrayOf(fill(0xFF9B6CD6.toInt()), fill(0xFF7C4EB8.toInt()))
    private val bloomPaint = fill(0xFFB993F0.toInt())
    private val stem = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF2F4A2C.toInt(); strokeCap = Paint.Cap.ROUND }
    private val stalkBloom = arrayOf(fill(0xFFB48AEB.toInt()), fill(0xFF8F5DCC.toInt()))
    private val wing = fill(0xFFFFEDB8.toInt())
    private val rowPath = Path()
    private var horizon = 0f
    private var density = 1f

    override fun layout() {
        density = w / 400f
        horizon = h * 0.64f
        sky = vertical(
            0f to 0xFF1D1A48.toInt(), 0.3f to 0xFF5A3C88.toInt(), 0.5f to 0xFFE3828C.toInt(),
            0.62f to 0xFFFAC68C.toInt(), 1f to 0xFFFAC68C.toInt(),
        )
        sunGlow = glow(w * 0.5f, h * 0.55f, w * 0.6f, 0xFFFFD6A8.toInt(), 0xA0)
        field = vertical(0f to 0xFF4A3070.toInt(), 1f to 0xFF1C1030.toInt(), from = horizon, to = h)
        farPath = far.path(w, h)
        nearPath = near.path(w, h)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        canvas.drawCircle(w * 0.5f, h * 0.55f, w * 0.6f, sunGlow)
        canvas.drawCircle(w * 0.5f, h * 0.555f, w * 0.085f, sun)
        canvas.restore()
        canvas.shift(p, 0.02f); canvas.drawPath(farPath, farPaint); canvas.restore()
        canvas.shift(p, 0.03f); canvas.drawPath(nearPath, nearPaint); canvas.restore()

        // Field: rows of lavender running to a vanishing point on the horizon.
        canvas.drawRect(-w, horizon, 2 * w, h, field)
        canvas.shift(p, 0.06f)
        val vx = w * 0.5f
        val rows = 13
        for (i in 0 until rows) {
            val bx = (-1.6f + i * 4.2f / (rows - 1)) * w
            val half = w * 0.07f
            rowPath.rewind()
            rowPath.moveTo(vx - w * 0.004f + (bx - vx) * 0.02f, horizon)
            rowPath.lineTo(vx + w * 0.004f + (bx - vx) * 0.02f, horizon)
            rowPath.lineTo(bx + half, h)
            rowPath.lineTo(bx - half, h)
            rowPath.close()
            canvas.drawPath(rowPath, rowPaints[i % 2])
            // Bloom texture, denser and bigger towards the front.
            for (k in 1..9) {
                val f = (k / 9f).let { it * it }
                val y = horizon + (h - horizon) * f
                val x = vx + (bx - vx) * (0.02f + 0.98f * f) + sin(t * 1.2f + i + k) * 1.5f * density * f
                canvas.drawCircle(x, y, (1f + 5f * f) * density, bloomPaint)
            }
        }
        canvas.restore()

        // Foreground stalks swaying in the evening breeze.
        canvas.shift(p, 0.12f)
        for (i in 0 until stalks) {
            val x = stalkX[i] * w
            val top = h * (1f - stalkH[i])
            val sway = sin(t * 1.1f + stalkPh[i]) * w * 0.012f
            stem.strokeWidth = 2f * density
            canvas.drawLine(x, h, x + sway, top, stem)
            val bloom = stalkBloom[i % 2]
            for (k in 0 until 5) {
                val f = k / 5f
                canvas.drawCircle(x + sway * (1f - f * 0.1f), top + f * h * 0.035f, (3.2f - k * 0.25f) * density, bloom)
            }
        }
        canvas.restore()

        // Butterflies on lazy figure-eights; wings flap by squashing their width.
        canvas.shift(p, 0.09f)
        for (i in 0 until butterflies) {
            val a = t * 0.18f + bph[i]
            val x = (bx[i] + 0.18f * sin(a) + 0.02f * t) % 1.1f * w
            val y = h * by[i] + h * 0.03f * sin(a * 2f)
            val flap = 0.25f + 0.75f * abs(sin(t * 9f + bph[i] * 3f))
            val s = 5f * density
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(flap, 1f)
            canvas.drawOval(-s * 1.6f, -s, 0f, s * 0.3f, wing)
            canvas.drawOval(0f, -s, s * 1.6f, s * 0.3f, wing)
            canvas.restore()
        }
        canvas.restore()
        scrims(canvas, top = 0x58, bottom = 0x80)
    }
}

// ---- Unterwasser: light rays, kelp, fish and rising bubbles ---------------------------------

internal class UnderwaterScene : BaseScene() {
    private val rnd = Random(131)
    private val rays = 7
    private val rayX = FloatArray(rays) { 0.05f + it * 0.15f + rnd.nextFloat() * 0.06f }
    private val rayW = FloatArray(rays) { 0.04f + rnd.nextFloat() * 0.05f }
    private val rayPh = FloatArray(rays) { rnd.nextFloat() * TAU }
    private val kelp = 11
    private val kelpX = FloatArray(kelp) { rnd.nextFloat() * 1.1f - 0.05f }
    private val kelpH = FloatArray(kelp) { 0.22f + rnd.nextFloat() * 0.25f }
    private val kelpPh = FloatArray(kelp) { rnd.nextFloat() * TAU }
    private val fish = 16
    private val fishX = FloatArray(fish) { rnd.nextFloat() }
    private val fishY = FloatArray(fish) { 0.42f + rnd.nextFloat() * 0.38f }
    private val fishS = FloatArray(fish) { 0.5f + rnd.nextFloat() * 0.8f }
    private val fishV = FloatArray(fish) { (0.012f + rnd.nextFloat() * 0.02f) * if (it % 3 == 0) -1f else 1f }
    private val bubbles = 34
    private val bubX = FloatArray(bubbles) { rnd.nextFloat() }
    private val bubY = FloatArray(bubbles) { rnd.nextFloat() }
    private val bubR = FloatArray(bubbles) { 1.2f + rnd.nextFloat() * rnd.nextFloat() * 4f }
    private lateinit var water: Paint
    private lateinit var ray: Paint
    private lateinit var floorPath: Path
    private lateinit var rockPath: Path
    private val floorPaint = fill(0xFF2F4650.toInt())
    private val rockPaint = fill(0xFF123447.toInt())
    private val far = Ridge(132, base = 0.86f, amp = 0.08f, peaky = true)
    private val floor = Ridge(133, base = 0.95f, amp = 0.03f)
    private val kelpPaints = arrayOf(
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF1F6A48.toInt(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND },
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF2E8A55.toInt(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND },
    )
    private val fishFar = fill(0xFF0D3550.toInt())
    private val fishGold = fill(0xFFFFA45C.toInt())
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xB0D8F6FF.toInt() }
    private lateinit var surfaceGlow: Paint
    private val path = Path()
    private var density = 1f

    override fun layout() {
        density = w / 400f
        water = vertical(
            0f to 0xFF35B3C4.toInt(), 0.22f to 0xFF15758F.toInt(), 0.6f to 0xFF0A3E5E.toInt(), 1f to 0xFF051A2C.toInt(),
        )
        ray = vertical(0f to 0x55E8FFFF, 1f to 0x00E8FFFF, from = 0f, to = h * 0.8f)
        surfaceGlow = glow(w * 0.55f, -h * 0.08f, w * 0.9f, 0xFFDFFFFF.toInt(), 0x70)
        rockPath = far.path(w, h)
        floorPath = floor.path(w, h)
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, water)

        // Bright water surface far above, breathing slowly.
        canvas.shift(p, 0.01f)
        surfaceGlow.alpha = (200 + 55 * sin(t * 0.4f)).toInt()
        canvas.drawCircle(w * 0.55f, -h * 0.08f, w * 0.9f, surfaceGlow)
        // Light rays fanning down and swaying slowly.
        for (i in 0 until rays) {
            val top = rayX[i] * w
            val sway = sin(t * 0.25f + rayPh[i]) * w * 0.06f
            val half = rayW[i] * w
            ray.alpha = (150 + 105 * sin(t * 0.5f + rayPh[i])).toInt().coerceIn(40, 255)
            path.rewind()
            path.moveTo(top - half * 0.4f, 0f)
            path.lineTo(top + half * 0.4f, 0f)
            path.lineTo(top + sway + half * 2.2f, h * 0.8f)
            path.lineTo(top + sway - half * 2.2f, h * 0.8f)
            path.close()
            canvas.drawPath(path, ray)
        }
        canvas.restore()

        canvas.shift(p, 0.03f); canvas.drawPath(rockPath, rockPaint); canvas.restore()

        // Fish: far ones are dark silhouettes, a few golden ones nearer.
        canvas.shift(p, 0.05f)
        for (i in 0 until fish) {
            val dir = if (fishV[i] < 0) -1f else 1f
            val nx = ((fishX[i] + t * fishV[i]) % 1.3f + 1.3f) % 1.3f - 0.15f
            val x = nx * w
            val y = fishY[i] * h + sin(t * 0.9f + i) * h * 0.008f
            val s = fishS[i] * 7f * density
            val paint = if (i % 5 == 0) fishGold else fishFar
            val wag = sin(t * 6f + i) * s * 0.25f
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(dir, 1f)
            canvas.drawOval(-s * 1.4f, -s * 0.55f, s * 1.4f, s * 0.55f, paint)
            path.rewind()
            path.moveTo(-s * 1.2f, 0f)
            path.lineTo(-s * 2.2f, -s * 0.7f + wag)
            path.lineTo(-s * 2.2f, s * 0.7f + wag)
            path.close()
            canvas.drawPath(path, paint)
            canvas.restore()
        }
        canvas.restore()

        // Kelp: tall wavy stalks rooted in the sand.
        canvas.shift(p, 0.08f)
        canvas.drawPath(floorPath, floorPaint)
        for (i in 0 until kelp) {
            val x0 = kelpX[i] * w
            val height = kelpH[i] * h
            val paint = kelpPaints[i % 2]
            paint.strokeWidth = (5f + (i % 3) * 1.5f) * density
            path.rewind()
            path.moveTo(x0, h)
            val steps = 12
            for (k in 1..steps) {
                val f = k / steps.toFloat()
                val x = x0 + sin(f * 4f + t * 1.1f + kelpPh[i]) * w * 0.025f * f
                path.lineTo(x, h - height * f)
            }
            canvas.drawPath(path, paint)
        }
        canvas.restore()

        // Bubbles rising and wobbling.
        canvas.shift(p, 0.11f)
        bubble.strokeWidth = 1.2f * density
        for (i in 0 until bubbles) {
            val y = (1.05f - ((bubY[i] + t * (0.03f + bubR[i] * 0.006f)) % 1.1f)) * h
            val x = bubX[i] * w + sin(t * 2f + i) * 4f * density
            canvas.drawCircle(x, y, bubR[i] * density, bubble)
        }
        canvas.restore()
        scrims(canvas, top = 0x48, bottom = 0x70)
    }
}
