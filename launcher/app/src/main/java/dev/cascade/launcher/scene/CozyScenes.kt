package dev.cascade.launcher.scene

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * The cosy scenes: a small warm light in a big quiet dark. Same rules as in Scenes.kt: a pure
 * function of time, nothing allocated while drawing, no bitmaps, and a calm sky behind the clock.
 */

/** Soft light that can be drawn anywhere in any size without building a new gradient. */
internal class SoftLight(color: Int, middle: Float = 0.35f) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(withAlpha(color, 255), withAlpha(color, (255 * middle).toInt()), withAlpha(color, 0)),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
        )
    }

    fun draw(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, alpha: Int) {
        paint.alpha = alpha.coerceIn(0, 255)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(rx, ry)
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restore()
    }
}

/** Flicker like a flame: a few unrelated waves, 0..1 around 0.75. */
private fun flicker(t: Float, phase: Float = 0f): Float =
    0.76f + 0.12f * sin(t * 3.1f + phase) + 0.07f * sin(t * 7.3f + phase * 2f) + 0.05f * sin(t * 12.7f + phase * 3f)

private fun stroke(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

/** Pines with snow lying on their branches. */
private class SnowyPines(
    seed: Int,
    private val ridge: Ridge,
    private val xs: FloatArray,
    minH: Float,
    maxH: Float,
    needles: Int,
    snow: Int,
) {
    private val rnd = Random(seed)
    private val size = FloatArray(xs.size) { minH + rnd.nextFloat() * (maxH - minH) }
    private val phase = FloatArray(xs.size) { rnd.nextFloat() * TAU }
    private val needlePaint = fill(needles)
    private val snowPaint = fill(snow)
    private val dark = Path()
    private val light = Path()

    fun draw(canvas: Canvas, w: Float, h: Float, t: Float) {
        dark.rewind()
        light.rewind()
        for (i in xs.indices) {
            val x = xs[i] * w
            val base = ridge.y(x, w, h) + h * 0.012f
            val th = size[i] * h
            val tw = th * 0.5f
            val sway = th * 0.012f * sin(t * 0.7f + phase[i])
            dark.addRect(x - tw * 0.045f, base - th * 0.14f, x + tw * 0.045f, base, Path.Direction.CCW)
            for (k in 0 until 4) {
                val by = base - th * (0.09f + 0.205f * k)
                val ty = base - th * (0.44f + 0.187f * k)
                val half = tw / 2f * (1f - 0.21f * k)
                val sb = sway * (base - by) / th
                val st = sway * (base - ty) / th
                val sag = th * 0.035f
                dark.moveTo(x - half + sb, by)
                dark.quadTo(x + sb, by + sag, x + half + sb, by)
                dark.quadTo(x + half * 0.28f + st, (by + ty) / 2f, x + st, ty)
                dark.quadTo(x - half * 0.28f + st, (by + ty) / 2f, x - half + sb, by)
                dark.close()
                // Snow on the upper side of each branch, thicker on the left (the wind's side).
                val f = 0.62f
                val my = ty + (by - ty) * f
                light.moveTo(x + st, ty)
                light.quadTo(x - half * 0.24f + st, (my + ty) / 2f, x - half * 0.66f + sb, my + th * 0.02f)
                light.quadTo(x - half * 0.40f, my - th * 0.012f, x - half * 0.22f, my + th * 0.010f)
                light.quadTo(x, my - th * 0.022f, x + half * 0.12f, my - th * 0.02f)
                light.quadTo(x + half * 0.08f + st, (my + ty) / 2f, x + st, ty)
                light.close()
            }
        }
        canvas.drawPath(dark, needlePaint)
        canvas.drawPath(light, snowPaint)
    }
}

// ---- Schneehütte: a cabin with lit windows, smoke from the chimney, falling snow -------------

internal class CabinScene : BaseScene() {
    private val stars = Stars(90, 201)
    private val far = Ridge(202, base = 0.60f, amp = 0.12f, peaky = true)
    private val mid = Ridge(203, base = 0.68f, amp = 0.06f)
    private val ground = Ridge(204, base = 0.80f, amp = 0.035f, waves = 2)
    private val front = Ridge(205, base = 0.93f, amp = 0.05f, waves = 2)
    private val backTrees = PineRow(206, mid, 24, 0.05f, 0.10f, 0xFF2A3560.toInt())
    private val trees = SnowyPines(207, ground, floatArrayOf(-0.02f, 0.13f, 0.25f, 0.92f, 1.04f), 0.15f, 0.22f, 0xFF16203F.toInt(), 0xFF8FA5D6.toInt())
    private val nearTrees = SnowyPines(208, front, floatArrayOf(0.04f, 0.99f), 0.27f, 0.31f, 0xFF0B1228.toInt(), 0xFF7088BE.toInt())
    private val snowFar = Fall(90, 209, speed = 0.022f, drift = 0.018f, minR = 0.7f, maxR = 1.6f, color = 0xFFFFFFFF.toInt())
    private val snowNear = Fall(46, 210, speed = 0.045f, drift = 0.03f, minR = 1.6f, maxR = 3.6f, color = 0xFFFFFFFF.toInt())
    private val warm = SoftLight(0xFFFFB45E.toInt())
    private val mist = SoftLight(0xFFC9D2F2.toInt())
    private val dusk = SoftLight(0xFFE79AA8.toInt())

    private lateinit var sky: Paint
    private lateinit var groundPaint: Paint
    private lateinit var frontPaint: Paint
    private lateinit var glass: Paint
    private lateinit var farPath: Path
    private lateinit var midPath: Path
    private lateinit var groundPath: Path
    private lateinit var frontPath: Path
    private val farPaint = fill(0xFF4C5C93.toInt())
    private val midPaint = fill(0xFF34417A.toInt())
    private val wall = fill(0xFF3A2430.toInt())
    private val log = stroke(0xFF2A1924.toInt())
    private val roofSnow = stroke(0xFFC3D0F0.toInt())
    private val roofWood = stroke(0xFF24141F.toInt())
    private val door = fill(0xFF26151F.toInt())
    private val bar = stroke(0xFF3A2430.toInt())
    private val bulb = fill(0xFFFFFFFF.toInt())
    private val wire = stroke(0xFF1C1220.toInt())
    private val bulbs = intArrayOf(0xFFFFD27A.toInt(), 0xFFFF8E7A.toInt(), 0xFF9BE0B4.toInt(), 0xFFFFE9B8.toInt())
    private val house = Path()
    private var density = 1f
    private var cx = 0f
    private var floor = 0f
    private var bw = 0f
    private var bh = 0f
    private var apex = 0f

    override fun layout() {
        density = w / 400f
        sky = vertical(
            0f to 0xFF0B1130.toInt(), 0.28f to 0xFF1C2554.toInt(), 0.46f to 0xFF47447F.toInt(),
            0.58f to 0xFF9A6C97.toInt(), 0.66f to 0xFFD99A9E.toInt(), 1f to 0xFFD99A9E.toInt(),
        )
        groundPaint = vertical(0f to 0xFF7C90C4.toInt(), 1f to 0xFF4A5C95.toInt(), from = h * 0.76f, to = h * 0.95f)
        frontPaint = vertical(0f to 0xFF50639E.toInt(), 1f to 0xFF1D2750.toInt(), from = h * 0.87f, to = h)
        farPath = far.path(w, h)
        midPath = mid.path(w, h)
        groundPath = ground.path(w, h)
        frontPath = front.path(w, h)
        cx = w * 0.70f
        bw = w * 0.33f
        bh = w * 0.15f
        floor = ground.y(cx, w, h) + h * 0.012f
        apex = floor - bh - w * 0.15f
        glass = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, floor - bh * 0.85f, 0f, floor - bh * 0.2f, 0xFFFFE7AE.toInt(), 0xFFFF9F45.toInt(), Shader.TileMode.CLAMP)
        }
        house.rewind()
        house.moveTo(cx - bw / 2, floor)
        house.lineTo(cx - bw / 2, floor - bh)
        house.lineTo(cx, apex)
        house.lineTo(cx + bw / 2, floor - bh)
        house.lineTo(cx + bw / 2, floor)
        house.close()
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        stars.draw(canvas, w, h * 0.42f, t, density, brightness = 0.75f)
        dusk.draw(canvas, w * 0.6f, h * 0.62f, w * 0.9f, h * 0.16f, 110)
        canvas.restore()

        canvas.shift(p, 0.02f); canvas.drawPath(farPath, farPaint); canvas.restore()
        canvas.shift(p, 0.035f)
        canvas.drawPath(midPath, midPaint)
        backTrees.draw(canvas, w, h, t, wind = 0.3f)
        canvas.restore()
        mist.draw(canvas, w * (0.3f + 0.1f * sin(t * 0.05f)), h * 0.72f, w * 0.8f, h * 0.05f, 70)
        snowFar.drawDots(canvas, w, h, t, density, 130)

        canvas.shift(p, 0.055f)
        val glowing = flicker(t * 0.6f)
        // Warm halo behind the house first, so roof and trees stand against it.
        warm.draw(canvas, cx, floor - bh * 0.7f, w * 0.46f, w * 0.36f, (95 * glowing).toInt())
        smoke(canvas, t)
        trees.draw(canvas, w, h, t)
        canvas.drawPath(groundPath, groundPaint)
        cabin(canvas, t, glowing)
        canvas.restore()

        canvas.shift(p, 0.1f)
        canvas.drawPath(frontPath, frontPaint)
        nearTrees.draw(canvas, w, h, t)
        canvas.restore()
        snowNear.drawDots(canvas, w, h, t, density, 205)
        scrims(canvas, top = 0x38, bottom = 0x50)
    }

    private fun smoke(canvas: Canvas, t: Float) {
        val x0 = cx + bw * 0.26f
        val y0 = apex + bh * 0.02f
        for (i in 0 until 9) {
            val f = ((t * 0.055f + i / 9f) % 1f)
            val x = x0 + w * (0.10f * f * f + 0.018f * sin(t * 0.5f + i * 1.9f) * f)
            val y = y0 - h * 0.17f * f
            val r = w * (0.018f + 0.075f * f)
            val alpha = 120f * (1f - f) * (f * 6f).coerceAtMost(1f)
            mist.draw(canvas, x, y, r, r * 0.85f, alpha.toInt())
        }
    }

    private fun cabin(canvas: Canvas, t: Float, glowing: Float) {
        // Chimney.
        val chX = cx + bw * 0.26f
        canvas.drawRect(chX - bw * 0.045f, apex + bh * 0.06f, chX + bw * 0.045f, floor - bh * 0.9f, wall)
        roofSnow.strokeWidth = bw * 0.045f
        canvas.drawLine(chX - bw * 0.045f, apex + bh * 0.05f, chX + bw * 0.045f, apex + bh * 0.05f, roofSnow)

        canvas.drawPath(house, wall)
        log.strokeWidth = 1.3f * density
        for (i in 1..5) {
            val y = floor - bh * i / 5.6f
            canvas.drawLine(cx - bw / 2, y, cx + bw / 2, y, log)
        }

        window(canvas, cx - bw * 0.29f, floor - bh * 0.55f, bw * 0.105f, bh * 0.23f, glowing)
        window(canvas, cx + bw * 0.29f, floor - bh * 0.55f, bw * 0.105f, bh * 0.23f, flicker(t * 0.5f, 2f))
        // Round window under the roof.
        glass.alpha = (225 * glowing + 25).toInt().coerceAtMost(255)
        canvas.drawCircle(cx, floor - bh * 1.22f, bw * 0.055f, glass)
        bar.strokeWidth = 1.6f * density
        canvas.drawLine(cx - bw * 0.055f, floor - bh * 1.22f, cx + bw * 0.055f, floor - bh * 1.22f, bar)
        canvas.drawLine(cx, floor - bh * 1.22f - bw * 0.055f, cx, floor - bh * 1.22f + bw * 0.055f, bar)
        // Door with a lit pane.
        canvas.drawRoundRect(cx - bw * 0.085f, floor - bh * 0.72f, cx + bw * 0.085f, floor, bw * 0.02f, bw * 0.02f, door)
        canvas.drawRoundRect(cx - bw * 0.04f, floor - bh * 0.62f, cx + bw * 0.04f, floor - bh * 0.42f, bw * 0.01f, bw * 0.01f, glass)

        // Roof: dark wood with a thick, round layer of snow on it.
        val ex = bw * 0.62f
        val ey = floor - bh * 0.86f
        roofWood.strokeWidth = bw * 0.05f
        canvas.drawLine(cx, apex, cx - ex, ey, roofWood)
        canvas.drawLine(cx, apex, cx + ex, ey, roofWood)
        roofSnow.strokeWidth = bw * 0.085f
        val up = bw * 0.05f
        canvas.drawLine(cx, apex - up, cx - ex, ey - up, roofSnow)
        canvas.drawLine(cx, apex - up, cx + ex, ey - up, roofSnow)

        // Fairy lights under the roof edge.
        wire.strokeWidth = 1f * density
        for (side in -1..1 step 2) {
            for (i in 0 until 6) {
                val f = (i + 0.6f) / 6.2f
                val x = cx + side * ex * f
                val y = apex + (ey - apex) * f + bw * (0.055f + 0.012f * abs(sin(i * 2.4f)))
                val on = 0.55f + 0.45f * sin(t * 1.3f + i * 1.7f + side)
                val color = bulbs[(i + side + 1) % bulbs.size]
                warm.draw(canvas, x, y, bw * 0.05f, bw * 0.05f, (120 * on).toInt())
                bulb.color = color
                bulb.alpha = (150 + 105 * on).toInt()
                canvas.drawCircle(x, y, 1.7f * density, bulb)
            }
        }

        // Light falling out of the windows onto the snow.
        warm.draw(canvas, cx, floor + h * 0.018f, bw * 0.95f, h * 0.026f, (150 * glowing).toInt())
        roofSnow.strokeWidth = bw * 0.05f
        canvas.drawLine(cx - bw * 0.47f, floor + bw * 0.005f, cx - bw * 0.14f, floor + bw * 0.012f, roofSnow)
        canvas.drawLine(cx + bw * 0.14f, floor + bw * 0.012f, cx + bw * 0.47f, floor + bw * 0.005f, roofSnow)
    }

    private fun window(canvas: Canvas, x: Float, y: Float, hw: Float, hh: Float, light: Float) {
        warm.draw(canvas, x, y, hw * 3.2f, hh * 3.2f, (120 * light).toInt())
        glass.alpha = (225 * light + 25).toInt().coerceAtMost(255)
        canvas.drawRoundRect(x - hw, y - hh, x + hw, y + hh, hw * 0.12f, hw * 0.12f, glass)
        bar.strokeWidth = 1.8f * density
        canvas.drawLine(x, y - hh, x, y + hh, bar)
        canvas.drawLine(x - hw, y, x + hw, y, bar)
        roofSnow.strokeWidth = hh * 0.22f
        canvas.drawLine(x - hw * 1.05f, y + hh * 1.12f, x + hw * 1.05f, y + hh * 1.12f, roofSnow)
    }
}

// ---- Lagerfeuer: a campfire and a glowing tent between tall trees -----------------------------

internal class CampfireScene : BaseScene() {
    private val stars = Stars(170, 221)
    private val far = Ridge(222, base = 0.66f, amp = 0.10f, peaky = true)
    private val tree2 = Ridge(223, base = 0.735f, amp = 0.02f)
    private val tree1 = Ridge(224, base = 0.775f, amp = 0.02f)
    private val floorRidge = Ridge(225, base = 0.80f, amp = 0.018f, waves = 2)
    private val back2 = PineRow(226, tree2, 22, 0.09f, 0.15f, 0xFF14263A.toInt())
    private val back1 = PineRow(227, tree1, 13, 0.16f, 0.25f, 0xFF0C1826.toInt())
    private val warm = SoftLight(0xFFFF9A45.toInt())
    private val hot = SoftLight(0xFFFFD08A.toInt())
    private val haze = SoftLight(0xFF6F86C8.toInt())
    private val smoke = SoftLight(0xFFA9AEBE.toInt())
    private lateinit var sky: Paint
    private lateinit var ground: Paint
    private lateinit var tentLight: Paint
    private lateinit var farPath: Path
    private lateinit var floorPath: Path
    private lateinit var tree2Path: Path
    private lateinit var tree1Path: Path
    private val farPaint = fill(0xFF1B3049.toInt())
    private val tree2Paint = fill(0xFF14263A.toInt())
    private val tree1Paint = fill(0xFF0C1826.toInt())
    private val flamePaints = intArrayOf(0xE6E2492A.toInt(), 0xF2FF7F2E.toInt(), 0xFFFFB940.toInt(), 0xFFFFF2BE.toInt()).map { fill(it) }
    private val flame = Path()
    private val spark = fill(0xFFFFC36B.toInt())
    private val stone = fill(0xFF3B3540.toInt())
    private val stoneLit = fill(0xFF8A5B43.toInt())
    private val wood = stroke(0xFF4A2C20.toInt())
    private val woodLit = stroke(0xFFB56A3A.toInt())
    private val tentDark = fill(0xFF2B2230.toInt())
    private val tentPath = Path()
    private val tentSide = Path()
    private val tentDoor = Path()
    private val trunk = fill(0xFF070D15.toInt())
    private val trunks = Path()
    private val trunkRim = stroke(0xFFFF9A45.toInt())
    private val sparkSeed = FloatArray(26 * 3).also { a -> val r = Random(229); for (i in a.indices) a[i] = r.nextFloat() }
    private var density = 1f
    private var fx = 0f
    private var fy = 0f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF060B1C.toInt(), 0.4f to 0xFF12234A.toInt(), 0.62f to 0xFF2C4A70.toInt(), 0.74f to 0xFF47688A.toInt(), 1f to 0xFF47688A.toInt())
        ground = vertical(0f to 0xFF1A1C22.toInt(), 1f to 0xFF07090D.toInt(), from = h * 0.78f, to = h * 0.95f)
        farPath = far.path(w, h)
        floorPath = floorRidge.path(w, h)
        tree2Path = tree2.path(w, h)
        tree1Path = tree1.path(w, h)
        // A little higher than the trees stand, so no light shows between their trunks.
        tree2Path.offset(0f, -h * 0.014f)
        tree1Path.offset(0f, -h * 0.018f)
        fx = w * 0.44f
        fy = h * 0.862f
        val tx = w * 0.79f
        val ty = h * 0.838f
        val th = w * 0.21f
        tentPath.rewind()
        tentPath.moveTo(tx - th * 0.78f, ty)
        tentPath.quadTo(tx - th * 0.22f, ty - th * 0.45f, tx, ty - th)
        tentPath.quadTo(tx + th * 0.10f, ty - th * 0.4f, tx + th * 0.42f, ty)
        tentPath.close()
        tentSide.rewind()
        tentSide.moveTo(tx, ty - th)
        tentSide.lineTo(tx + th * 0.62f, ty - th * 0.78f)
        tentSide.quadTo(tx + th * 0.86f, ty - th * 0.3f, tx + th * 1.02f, ty - th * 0.06f)
        tentSide.lineTo(tx + th * 0.42f, ty)
        tentSide.quadTo(tx + th * 0.10f, ty - th * 0.4f, tx, ty - th)
        tentSide.close()
        tentDoor.rewind()
        tentDoor.moveTo(tx - th * 0.02f, ty - th * 0.93f)
        tentDoor.quadTo(tx - th * 0.20f, ty - th * 0.40f, tx - th * 0.34f, ty)
        tentDoor.lineTo(tx - th * 0.02f, ty)
        tentDoor.close()
        tentLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(tx - th * 0.1f, ty - th * 0.2f, th * 1.05f,
                intArrayOf(0xFFFFD48C.toInt(), 0xFFE58A4B.toInt(), 0xFF8A4048.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        // Tall trunks at both edges frame the clearing.
        trunks.rewind()
        trunk(-0.015f, 0.055f); trunk(0.135f, 0.026f); trunk(0.955f, 0.05f)
        resetScrims()
    }

    private fun trunk(nx: Float, nw: Float) {
        val x = nx * w
        val half = nw * w / 2
        trunks.moveTo(x - half * 0.6f, 0f)
        trunks.quadTo(x - half * 0.8f, h * 0.65f, x - half * 1.7f, h * 0.90f)
        trunks.lineTo(x + half * 1.8f, h * 0.90f)
        trunks.quadTo(x + half * 0.9f, h * 0.65f, x + half * 0.6f, 0f)
        trunks.close()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        val fire = flicker(t)
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        canvas.save()
        canvas.rotate(-24f, w * 0.5f, h * 0.3f)
        haze.draw(canvas, w * 0.5f, h * 0.3f, w * 0.95f, h * 0.10f, 70)
        canvas.restore()
        stars.draw(canvas, w, h * 0.7f, t, density)
        canvas.restore()

        canvas.shift(p, 0.02f); canvas.drawPath(farPath, farPaint); canvas.restore()
        canvas.shift(p, 0.035f); canvas.drawPath(tree2Path, tree2Paint); back2.draw(canvas, w, h, t, wind = 0.4f); canvas.restore()
        // Firelight catches the trees before the next row covers it.
        canvas.shift(p, 0.05f)
        warm.draw(canvas, fx, h * 0.77f, w * 0.75f, h * 0.15f, (75 * fire).toInt())
        canvas.drawPath(tree1Path, tree1Paint)
        back1.draw(canvas, w, h, t, wind = 0.5f)
        canvas.restore()

        canvas.shift(p, 0.07f)
        canvas.drawRect(-w * 0.2f, h * 0.81f, w * 1.2f, h, ground)
        canvas.drawPath(floorPath, ground)
        warm.draw(canvas, fx, fy + h * 0.004f, w * (0.60f + 0.03f * fire), h * 0.062f, (150 * fire).toInt())
        warm.draw(canvas, w * 0.76f, h * 0.835f, w * 0.34f, h * 0.05f, 80)
        canvas.drawPath(tentSide, tentDark)
        tentLight.alpha = (215 + 30 * sin(t * 0.9f)).toInt()
        canvas.drawPath(tentPath, tentLight)
        canvas.drawPath(tentDoor, tentDark)
        fireplace(canvas, t, fire)
        canvas.restore()

        canvas.shift(p, 0.12f)
        canvas.drawPath(trunks, trunk)
        trunkRim.strokeWidth = 2.2f * density
        trunkRim.alpha = (55 * fire).toInt()
        canvas.drawLine(w * 0.019f, h * 0.62f, w * 0.032f, h * 0.86f, trunkRim)
        canvas.drawLine(w * 0.148f, h * 0.66f, w * 0.156f, h * 0.86f, trunkRim)
        canvas.drawLine(w * 0.934f, h * 0.66f, w * 0.918f, h * 0.86f, trunkRim)
        canvas.restore()
        scrims(canvas, top = 0x28, bottom = 0x48)
    }

    private fun fireplace(canvas: Canvas, t: Float, fire: Float) {
        val s = w * 0.052f
        for (i in 0 until 6) {
            val f = ((t * 0.09f + i / 6f) % 1f)
            smoke.draw(canvas, fx + w * 0.05f * f * sin(t * 0.4f + i), fy - s * 2.6f - h * 0.20f * f, w * (0.03f + 0.07f * f), w * (0.03f + 0.06f * f), (46 * (1f - f) * (f * 5f).coerceAtMost(1f)).toInt())
        }
        hot.draw(canvas, fx, fy - s * 1.3f, s * 4.4f, s * 4.4f, (150 * fire).toInt())
        wood.strokeWidth = s * 0.42f
        woodLit.strokeWidth = s * 0.13f
        canvas.drawLine(fx - s * 1.5f, fy + s * 0.12f, fx + s * 1.0f, fy - s * 0.45f, wood)
        canvas.drawLine(fx + s * 1.5f, fy + s * 0.12f, fx - s * 1.0f, fy - s * 0.45f, wood)
        for (i in flamePaints.indices) {
            val k = 1f - 0.235f * i
            tongue(canvas, fx - s * 0.62f * k, fy, s * 0.62f * k, s * 1.9f * k, t * 1.13f + 1.7f, flamePaints[i])
            tongue(canvas, fx + s * 0.66f * k, fy, s * 0.58f * k, s * 1.6f * k, t * 1.21f + 4.1f, flamePaints[i])
            tongue(canvas, fx, fy + s * 0.05f, s * 0.95f * k, s * 3.1f * k, t, flamePaints[i])
        }
        canvas.drawLine(fx - s * 1.45f, fy + s * 0.22f, fx + s * 0.5f, fy + s * 0.12f, wood)
        woodLit.alpha = (190 * fire).toInt()
        canvas.drawLine(fx - s * 1.3f, fy + s * 0.12f, fx + s * 0.4f, fy + s * 0.04f, woodLit)
        for (i in 0 until 7) {
            val f = i / 6f
            val x = fx + (f - 0.5f) * s * 4.4f
            val y = fy + s * (0.42f + 0.28f * sin(f * 3.14159f))
            val r = s * (0.36f + 0.06f * sin(i * 2.3f))
            canvas.drawOval(x - r, y - r * 0.72f, x + r, y + r * 0.72f, stone)
            stoneLit.alpha = (150 * fire).toInt()
            canvas.drawOval(x - r * 0.7f, y - r * 0.66f, x + r * 0.7f, y - r * 0.12f, stoneLit)
        }
        // Sparks: each rises, wobbles and burns out, then starts again elsewhere.
        for (i in 0 until 26) {
            val life = 2.6f + sparkSeed[i * 3] * 2.8f
            val f = ((t / life + sparkSeed[i * 3 + 1]) % 1f)
            val x = fx + s * (sparkSeed[i * 3 + 2] - 0.5f) * 2f + sin(t * 1.4f + i * 2.1f) * w * 0.05f * f
            val y = fy - s * 1.8f - h * (0.13f + 0.15f * sparkSeed[i * 3]) * f
            spark.alpha = (235 * (1f - f) * (0.65f + 0.35f * sin(t * 9f + i))).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, y, (1.8f - 1.0f * f) * density, spark)
        }
    }

    private fun tongue(canvas: Canvas, x: Float, y: Float, b: Float, height: Float, t: Float, paint: Paint) {
        val hh = height * (0.86f + 0.10f * sin(t * 5.3f) + 0.06f * sin(t * 8.9f))
        val tip = x + b * (0.38f * sin(t * 3.7f) + 0.2f * sin(t * 6.1f))
        val belly = b * 0.12f * sin(t * 4.4f)
        flame.rewind()
        flame.moveTo(x - b, y)
        flame.cubicTo(x - b * 1.25f, y - hh * 0.42f, tip - b * 0.25f + belly, y - hh * 0.52f, tip, y - hh)
        flame.cubicTo(tip + b * 0.18f + belly, y - hh * 0.58f, x + b * 1.3f, y - hh * 0.42f, x + b, y)
        flame.quadTo(x, y + b * 0.42f, x - b, y)
        flame.close()
        canvas.drawPath(flame, paint)
    }
}

// ---- Regenfenster: a warm window sill with a sleeping cat, rain outside --------------------------

internal class WindowScene : BaseScene() {
    private class Light(val x: Float, val y: Float, val r: Float, val color: Int, val phase: Float)

    private val rnd = Random(241)
    private val colors = intArrayOf(0xFFFFC46B.toInt(), 0xFFFF9A62.toInt(), 0xFFFFE0A8.toInt(), 0xFF7FB6FF.toInt(), 0xFFFF7F8E.toInt(), 0xFF8FE0D0.toInt())
    // Out-of-focus lights of the town, brighter further down.
    private val lights = List(34) {
        Light(rnd.nextFloat() * 1.1f - 0.05f, 0.40f + 0.41f * (1f - rnd.nextFloat() * rnd.nextFloat()), 0.022f + rnd.nextFloat() * 0.045f,
            colors[(rnd.nextFloat() * rnd.nextFloat() * colors.size).toInt()], rnd.nextFloat() * TAU)
    }
    private val bokeh = lights.map { l ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // Flat disc with a slightly brighter rim, the way a lens draws it.
            shader = RadialGradient(0f, 0f, 1f, intArrayOf(withAlpha(l.color, 120), withAlpha(l.color, 135), withAlpha(l.color, 205), withAlpha(l.color, 0)),
                floatArrayOf(0f, 0.72f, 0.92f, 1f), Shader.TileMode.CLAMP)
        }
    }
    private val drops = FloatArray(110 * 3).also { a -> for (i in a.indices) a[i] = rnd.nextFloat() }
    private val runs = FloatArray(13 * 3).also { a -> for (i in a.indices) a[i] = rnd.nextFloat() }
    private val dropPaint = fill(0xFFDCE8FF.toInt())
    private val dropShade = fill(0xFF0E1730.toInt())
    private val streak = stroke(0xFFC9D8F5.toInt())
    private val warm = SoftLight(0xFFFFB765.toInt())
    private val steam = SoftLight(0xFFF2E7DA.toInt())
    private lateinit var outside: Paint
    private lateinit var roofs: Paint
    private lateinit var sillTop: Paint
    private lateinit var sillFront: Paint
    private val skyline = Path()
    private val frame = fill(0xFF2A1A17.toInt())
    private val frameLit = fill(0xFF6B4230.toInt())
    private val candle = fill(0xFFF3E3C8.toInt())
    private val candleShade = fill(0xFFD9B98F.toInt())
    private val flameOuter = fill(0xFFFFA03C.toInt())
    private val flameInner = fill(0xFFFFF1C0.toInt())
    private val flame = Path()
    private val mug = fill(0xFFB5523F.toInt())
    private val mugShade = fill(0xFF8A3A30.toInt())
    private val mugLine = stroke(0xFFB5523F.toInt())
    private val cream = fill(0xFFF0DCC2.toInt())
    private val cat = fill(0xFF2B2126.toInt())
    private val catTail = stroke(0xFF2B2126.toInt())
    private val catRim = stroke(0xFFFFB765.toInt())
    private val catFace = stroke(0xFF9A7B70.toInt())
    private val inner = fill(0xFF6E4A4A.toInt())
    private val book = fill(0xFF44617A.toInt())
    private val book2 = fill(0xFF8B6A3E.toInt())
    private val pages = fill(0xFFE9DCC4.toInt())
    private val catBody = Path()
    private val tail = Path()
    private var density = 1f
    private val sill get() = h * 0.835f

    override fun layout() {
        density = w / 400f
        outside = vertical(0f to 0xFF0D1428.toInt(), 0.35f to 0xFF1B2748.toInt(), 0.65f to 0xFF364067.toInt(), 0.84f to 0xFF5B4C6C.toInt(), 1f to 0xFF5B4C6C.toInt())
        roofs = vertical(0f to 0xFF1C2544.toInt(), 1f to 0xFF141A33.toInt(), from = h * 0.6f, to = sill)
        sillTop = vertical(0f to 0xFF8A5638.toInt(), 1f to 0xFF6A3F2B.toInt(), from = sill, to = sill + h * 0.032f)
        sillFront = vertical(0f to 0xFF3E251D.toInt(), 1f to 0xFF150C0B.toInt(), from = sill + h * 0.032f, to = h)
        val r = Random(243)
        skyline.rewind()
        var x = -0.1f * w
        skyline.moveTo(x, h)
        while (x < w * 1.15f) {
            val bw = w * (0.09f + 0.10f * r.nextFloat())
            val top = h * (0.62f + 0.10f * r.nextFloat())
            skyline.lineTo(x, top)
            if (r.nextFloat() < 0.5f) skyline.lineTo(x + bw / 2, top - w * 0.045f)
            skyline.lineTo(x + bw, top)
            x += bw
        }
        skyline.lineTo(x, h)
        skyline.close()
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, outside)
        canvas.shift(p, 0.02f); canvas.drawPath(skyline, roofs); canvas.restore()
        canvas.shift(p, 0.03f)
        for (i in lights.indices) {
            val l = lights[i]
            bokeh[i].alpha = (150 + 45 * sin(t * 0.6f + l.phase)).toInt()
            canvas.save()
            canvas.translate(l.x * w, l.y * h)
            canvas.scale(l.r * w, l.r * w)
            canvas.drawCircle(0f, 0f, 1f, bokeh[i])
            canvas.restore()
        }
        canvas.restore()

        rain(canvas, t)
        val glow = flicker(t * 0.8f)
        // Candle light mirrored in the glass.
        warm.draw(canvas, w * 0.3f, sill - h * 0.05f, w * 0.7f, h * 0.17f, (80 * glow).toInt())
        room(canvas, t, p, glow)
        scrims(canvas, top = 0x40, bottom = 0x30)
    }

    /** Beads that sit on the glass, and drops that run down leaving a trail. */
    private fun rain(canvas: Canvas, t: Float) {
        for (i in 0 until 110) {
            val x = drops[i * 3] * w
            val y = drops[i * 3 + 1] * sill
            val r = (0.7f + 2.2f * drops[i * 3 + 2] * drops[i * 3 + 2]) * density
            // Beads grow slowly, then are washed away and start again.
            val f = ((t * 0.035f + drops[i * 3 + 2] * 7f + i * 0.13f) % 1f)
            val s = r * (0.35f + 0.65f * (f * 2f).coerceAtMost(1f))
            val a = if (f > 0.9f) (1f - f) * 10f else 1f
            dropShade.alpha = (80 * a).toInt()
            canvas.drawCircle(x, y + s * 0.25f, s, dropShade)
            dropPaint.alpha = (120 * a).toInt()
            canvas.drawCircle(x, y, s * 0.82f, dropPaint)
        }
        for (i in 0 until 13) {
            val life = 5f + runs[i * 3] * 7f
            val phase = t / life + runs[i * 3 + 1] * 3f
            val f = phase % 1f
            // A different column each time round.
            val x0 = ((runs[i * 3 + 2] + phase.toInt() * 0.37f) % 1f) * w
            // Stops and goes, like real drops.
            val fall = f + 0.055f * sin(f * 25f)
            val y = sill * (1.15f * fall - 0.1f)
            val x = x0 + sin(y / h * 34f + i) * w * 0.006f
            streak.strokeWidth = 1.5f * density
            for (k in 1..7) {
                streak.alpha = (84 * (1f - k / 8f)).toInt()
                val y1 = y - h * 0.017f * (k - 1)
                val y2 = y - h * 0.017f * k
                if (y1 > sill) continue
                canvas.drawLine(x0 + sin(y1 / h * 34f + i) * w * 0.006f, y1, x0 + sin(y2 / h * 34f + i) * w * 0.006f, y2, streak)
            }
            if (y < sill) {
                dropPaint.alpha = 215
                canvas.drawOval(x - 1.9f * density, y - 2.2f * density, x + 1.9f * density, y + 3f * density, dropPaint)
            }
        }
    }

    private fun room(canvas: Canvas, t: Float, p: Float, glow: Float) {
        canvas.shift(p, 0.06f)
        // Slim window frame at the sides; the middle stays free for the apps.
        for (side in 0..1) {
            val x = if (side == 0) -w * 0.10f else w * 0.965f
            canvas.drawRect(x, 0f, x + w * 0.135f, sill, frame)
            val edge = if (side == 0) x + w * 0.135f else x
            frameLit.alpha = (70 + 60 * glow).toInt()
            canvas.drawRect(edge - 1.2f * density, h * 0.45f, edge + 1.2f * density, sill, frameLit)
        }
        canvas.drawRect(-w * 0.2f, sill, w * 1.2f, sill + h * 0.032f, sillTop)
        canvas.drawRect(-w * 0.2f, sill + h * 0.032f, w * 1.2f, h, sillFront)
        val s = w * 0.05f
        val base = sill + h * 0.018f
        warm.draw(canvas, w * 0.24f, base, w * 0.42f, h * 0.026f, (170 * glow).toInt())

        // Two books, the candle on top.
        val bx = w * 0.24f
        canvas.drawRoundRect(bx - s * 1.75f, base - s * 0.5f, bx + s * 1.55f, base, s * 0.08f, s * 0.08f, book)
        canvas.drawRect(bx + s * 1.3f, base - s * 0.42f, bx + s * 1.56f, base - s * 0.08f, pages)
        canvas.drawRoundRect(bx - s * 1.45f, base - s * 0.95f, bx + s * 1.35f, base - s * 0.5f, s * 0.08f, s * 0.08f, book2)
        canvas.drawRect(bx - s * 1.46f, base - s * 0.87f, bx - s * 1.22f, base - s * 0.58f, pages)
        val top = base - s * 0.95f
        canvas.drawRoundRect(bx - s * 0.42f, top - s * 1.25f, bx + s * 0.42f, top, s * 0.1f, s * 0.1f, candleShade)
        canvas.drawRoundRect(bx - s * 0.42f, top - s * 1.25f, bx + s * 0.12f, top, s * 0.1f, s * 0.1f, candle)
        canvas.drawOval(bx - s * 0.42f, top - s * 1.36f, bx + s * 0.42f, top - s * 1.12f, candle)
        val fy = top - s * 1.36f
        warm.draw(canvas, bx, fy - s * 0.4f, s * 5f, s * 5f, (165 * glow).toInt())
        flameShape(bx, fy, s * 0.24f, s * (0.92f + 0.10f * sin(t * 4.1f)), s * 0.09f * sin(t * 2.7f))
        canvas.drawPath(flame, flameOuter)
        flameShape(bx, fy - s * 0.04f, s * 0.12f, s * 0.5f, s * 0.05f * sin(t * 2.7f))
        canvas.drawPath(flame, flameInner)

        // Mug with steam.
        val mx = w * 0.45f
        for (i in 0 until 6) {
            val f = ((t * 0.11f + i / 6f) % 1f)
            steam.draw(canvas, mx + s * 0.4f * sin(t * 0.8f + i * 1.4f + f * 3f), base - s * 1.4f - s * 2.9f * f, s * (0.35f + 0.55f * f), s * (0.5f + 0.4f * f), (80 * (1f - f) * (f * 5f).coerceAtMost(1f)).toInt())
        }
        mugLine.strokeWidth = s * 0.2f
        canvas.drawOval(mx + s * 0.35f, base - s * 0.98f, mx + s * 1.05f, base - s * 0.32f, mugLine)
        canvas.drawRoundRect(mx - s * 0.62f, base - s * 1.25f, mx + s * 0.62f, base, s * 0.24f, s * 0.24f, mugShade)
        canvas.drawRoundRect(mx - s * 0.62f, base - s * 1.25f, mx + s * 0.28f, base, s * 0.24f, s * 0.24f, mug)
        canvas.drawOval(mx - s * 0.62f, base - s * 1.4f, mx + s * 0.62f, base - s * 1.1f, cream)

        cat(canvas, t, w * 0.73f, base + s * 0.05f, s * 1.32f, glow)
        canvas.restore()
    }

    private fun flameShape(x: Float, y: Float, b: Float, hh: Float, lean: Float) {
        flame.rewind()
        flame.moveTo(x, y)
        flame.cubicTo(x - b * 1.7f, y - hh * 0.22f, x - b * 0.7f + lean, y - hh * 0.62f, x + lean, y - hh)
        flame.cubicTo(x + b * 0.7f + lean, y - hh * 0.62f, x + b * 1.7f, y - hh * 0.22f, x, y)
        flame.close()
    }

    /** Asleep: the back rises and falls slowly, the tip of the tail twitches, an ear now and then. */
    private fun cat(canvas: Canvas, t: Float, x: Float, y: Float, s: Float, glow: Float) {
        val breath = 0.05f * sin(t * 1.25f)
        val back = y - s * (1.32f + breath)
        catBody.rewind()
        catBody.moveTo(x - s * 1.55f, y)
        catBody.cubicTo(x - s * 1.6f, y - s * 0.7f, x - s * 0.9f, back - s * 0.02f, x + s * 0.15f, back)
        catBody.cubicTo(x + s * 1.35f, back + s * 0.04f, x + s * 1.95f, y - s * 0.72f, x + s * 1.75f, y)
        catBody.close()
        canvas.drawPath(catBody, cat)
        // Light of the candle along the back.
        catRim.strokeWidth = s * 0.055f
        catRim.alpha = (120 * glow).toInt()
        tail.rewind()
        tail.moveTo(x - s * 1.0f, y - s * 0.98f - s * breath * 0.7f)
        tail.cubicTo(x - s * 0.7f, back + s * 0.10f, x - s * 0.3f, back + s * 0.02f, x + s * 0.2f, back + s * 0.03f)
        canvas.drawPath(tail, catRim)

        // Head resting on the paws, facing the candle.
        val hx = x - s * 1.22f
        val hy = y - s * 0.50f - s * breath * 0.3f
        val ear = if ((t % 9f) < 0.35f) s * 0.08f * sin((t % 9f) * 27f) else 0f
        flame.rewind()
        flame.moveTo(hx - s * 0.52f, hy - s * 0.12f); flame.lineTo(hx - s * 0.47f + ear, hy - s * 0.80f); flame.lineTo(hx - s * 0.08f, hy - s * 0.42f); flame.close()
        flame.moveTo(hx + s * 0.08f, hy - s * 0.44f); flame.lineTo(hx + s * 0.46f, hy - s * 0.78f); flame.lineTo(hx + s * 0.52f, hy - s * 0.12f); flame.close()
        canvas.drawPath(flame, cat)
        flame.rewind()
        flame.moveTo(hx - s * 0.42f, hy - s * 0.32f); flame.lineTo(hx - s * 0.41f + ear, hy - s * 0.62f); flame.lineTo(hx - s * 0.20f, hy - s * 0.42f); flame.close()
        canvas.drawPath(flame, inner)
        canvas.drawOval(hx - s * 0.60f, hy - s * 0.48f, hx + s * 0.60f, hy + s * 0.50f, cat)
        canvas.drawArc(hx - s * 0.58f, hy - s * 0.46f, hx + s * 0.58f, hy + s * 0.46f, 165f, 70f, false, catRim)
        catFace.strokeWidth = s * 0.05f
        canvas.drawArc(hx - s * 0.36f, hy - s * 0.10f, hx - s * 0.10f, hy + s * 0.08f, 20f, 140f, false, catFace)
        canvas.drawArc(hx + s * 0.10f, hy - s * 0.10f, hx + s * 0.36f, hy + s * 0.08f, 20f, 140f, false, catFace)
        canvas.drawArc(hx - s * 0.10f, hy + s * 0.12f, hx, hy + s * 0.24f, 10f, 150f, false, catFace)
        canvas.drawArc(hx, hy + s * 0.12f, hx + s * 0.10f, hy + s * 0.24f, 20f, 150f, false, catFace)

        // Tail hanging over the edge of the sill.
        catTail.strokeWidth = s * 0.27f
        val swing = s * 0.16f * sin(t * 0.9f) + s * 0.05f * sin(t * 2.3f)
        tail.rewind()
        tail.moveTo(x + s * 1.55f, y - s * 0.18f)
        tail.cubicTo(x + s * 2.15f, y + s * 0.05f, x + s * 1.75f + swing * 0.5f, y + s * 0.75f, x + s * 1.95f + swing, y + s * 1.25f)
        canvas.drawPath(tail, catTail)
    }
}

// ---- Laternen: paper lanterns rising over a still lake --------------------------------------------

internal class LanternScene : BaseScene() {
    private val stars = Stars(120, 261)
    private val far = Ridge(262, base = 0.665f, amp = 0.13f, peaky = true)
    private val near = Ridge(263, base = 0.705f, amp = 0.055f)
    private val shoreTrees = PineRow(264, Ridge(265, base = 0.715f, amp = 0.012f), 20, 0.03f, 0.06f, 0xFF161A3A.toInt())
    private val count = 17
    private val seed = FloatArray(count * 4).also { a -> val r = Random(268); for (i in a.indices) a[i] = r.nextFloat() }
    // Far (small) ones first, so near ones pass in front.
    private val depth = FloatArray(count) { i -> (i / (count - 1f)).let { it * it } }
    private val warm = SoftLight(0xFFFF9E4A.toInt())
    private val haze = SoftLight(0xFFB48AD0.toInt())
    private val body = Path()
    private lateinit var paper: Paint
    private lateinit var sky: Paint
    private lateinit var lake: Paint
    private lateinit var farPath: Path
    private lateinit var nearPath: Path
    private val farPaint = fill(0xFF343569.toInt())
    private val nearPaint = fill(0xFF1D2049.toInt())
    private val rim = fill(0xFF8A3F22.toInt())
    private val ripple = stroke(0xFFFFC890.toInt())
    private val boat = fill(0xFF0C0D22.toInt())
    private val boatPath = Path()
    private val water get() = h * 0.72f
    private var density = 1f

    override fun layout() {
        density = w / 400f
        sky = vertical(0f to 0xFF0A0D2A.toInt(), 0.34f to 0xFF20205A.toInt(), 0.55f to 0xFF543B7C.toInt(), 0.70f to 0xFFA8628A.toInt(), 1f to 0xFFA8628A.toInt())
        lake = vertical(0f to 0xFF6B4679.toInt(), 0.25f to 0xFF332F66.toInt(), 1f to 0xFF0A0C26.toInt(), from = water, to = h)
        farPath = far.path(w, h, water)
        nearPath = near.path(w, h, water)
        // The lantern is drawn 1 unit wide around its middle.
        body.rewind()
        body.moveTo(-0.40f, -0.56f)
        body.cubicTo(-0.30f, -0.70f, 0.30f, -0.70f, 0.40f, -0.56f)
        body.cubicTo(0.56f, -0.15f, 0.46f, 0.30f, 0.32f, 0.60f)
        body.lineTo(-0.32f, 0.60f)
        body.cubicTo(-0.46f, 0.30f, -0.56f, -0.15f, -0.40f, -0.56f)
        body.close()
        paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0.42f, 1.15f, intArrayOf(0xFFFFF3C4.toInt(), 0xFFFFB851.toInt(), 0xFFE26A35.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        val bx = w * 0.70f
        val by = h * 0.80f
        val b = w * 0.12f
        boatPath.rewind()
        boatPath.moveTo(bx - b, by - b * 0.20f)
        boatPath.quadTo(bx - b * 0.62f, by + b * 0.22f, bx, by + b * 0.22f)
        boatPath.quadTo(bx + b * 0.62f, by + b * 0.22f, bx + b, by - b * 0.20f)
        boatPath.quadTo(bx, by + b * 0.06f, bx - b, by - b * 0.20f)
        boatPath.close()
        resetScrims()
    }

    override fun render(canvas: Canvas, t: Float, p: Float) {
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.shift(p, 0.01f)
        stars.draw(canvas, w, h * 0.5f, t, density, brightness = 0.8f)
        haze.draw(canvas, w * 0.45f, h * 0.66f, w * 0.95f, h * 0.12f, 90)
        canvas.restore()
        canvas.shift(p, 0.02f); canvas.drawPath(farPath, farPaint); canvas.restore()
        canvas.shift(p, 0.035f)
        canvas.drawPath(nearPath, nearPaint)
        shoreTrees.draw(canvas, w, h, t, wind = 0.3f)
        canvas.restore()

        canvas.drawRect(0f, water, w, h, lake)
        for (i in 0 until count) lantern(canvas, i, t, p, reflection = true)
        ripples(canvas, t)
        canvas.shift(p, 0.05f)
        canvas.save()
        canvas.translate(0f, h * 0.0016f * sin(t * 0.9f))
        canvas.rotate(1.1f * sin(t * 0.7f), w * 0.70f, h * 0.80f)
        warm.draw(canvas, w * 0.70f, h * 0.787f, w * 0.13f, w * 0.10f, (170 * flicker(t)).toInt())
        canvas.drawPath(boatPath, boat)
        lamp(canvas, w * 0.70f, h * 0.793f, w * 0.026f, 0f)
        canvas.restore()
        canvas.restore()

        for (i in 0 until count) lantern(canvas, i, t, p, reflection = false)
        scrims(canvas, top = 0x38, bottom = 0x50)
    }

    private fun lantern(canvas: Canvas, i: Int, t: Float, p: Float, reflection: Boolean) {
        val d = depth[i]
        val size = w * (0.017f + 0.062f * d)
        // Rises from the water to above the screen, then starts again; near ones a bit faster.
        val period = 62f - 20f * d
        val f = ((t / period + seed[i * 4]) % 1f)
        val x = w * (0.06f + 0.90f * (0.35f + 0.65f * seed[i * 4 + 1]) * (if (i % 4 == 0) 0.45f else 1f)) + sin(t * 0.23f + seed[i * 4 + 2] * TAU) * w * 0.035f - p * w * (0.02f + 0.08f * d)
        val y = water - h * 0.01f - (water + size * 3f) * f
        val fade = (f * 12f).coerceAtMost(1f)
        val light = flicker(t * 0.7f, seed[i * 4 + 3] * 9f)
        if (reflection) {
            // Long soft streak in the water, fainter the higher the lantern is.
            val ry = water + (water - y) * 0.42f + size
            val a = 120f * fade * light * (1f - f) * (0.45f + 0.55f * d)
            if (a > 2f && ry < h * 1.1f) warm.draw(canvas, x + sin(t * 1.1f + i) * size * 0.2f, ry, size * 0.75f, size * 2.6f, a.toInt())
            return
        }
        // Behind the clock and the apps they glow a little less, so text stays readable.
        val calm = if (y < h * 0.24f) 0.55f else 0.85f
        warm.draw(canvas, x, y, size * 2.5f, size * 2.5f, (120 * light * fade * calm).toInt())
        paper.alpha = (255 * fade * calm).toInt()
        rim.alpha = paper.alpha
        lamp(canvas, x, y, size, 5f * sin(t * 0.5f + i * 1.3f))
        paper.alpha = 255
        rim.alpha = 255
    }

    private fun lamp(canvas: Canvas, x: Float, y: Float, size: Float, angle: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        canvas.scale(size, size)
        canvas.drawPath(body, paper)
        canvas.drawRect(-0.33f, 0.56f, 0.33f, 0.64f, rim)
        canvas.restore()
    }

    private fun ripples(canvas: Canvas, t: Float) {
        ripple.strokeWidth = 1.1f * density
        for (i in 0 until 26) {
            val f = i / 25f
            val y = water + (h - water) * f * f * 0.95f + h * 0.004f
            val x = w * (((i * 0.383f) % 1f) + 0.03f * cos(t * 0.35f + i))
            val len = w * (0.03f + 0.10f * f) * (0.7f + 0.3f * sin(t * 0.9f + i * 1.7f))
            ripple.alpha = ((60 - 34 * f) * (0.6f + 0.4f * sin(t * 1.1f + i * 2.2f))).toInt().coerceAtLeast(0)
            canvas.drawLine(x - len, y, x + len, y, ripple)
        }
    }
}
