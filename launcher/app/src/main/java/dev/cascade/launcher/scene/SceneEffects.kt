package dev.cascade.launcher.scene

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.io.IOException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Everything in a 3D scene that flies, falls, swims, burns or shines. The pictures come from
 * Blender; these are drawn by the app on top, in picture units, as a pure function of time.
 */
internal class SceneEffects(private val file: SceneFile, private val assets: AssetManager) {
    private val w = file.width
    private val h = file.height
    private val fx = file.fx
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shine = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dst = RectF()
    private val matrix = Matrix()

    private fun shiftX(depth: Float, cx: Float) = -cx * depth * w
    private fun shiftY(depth: Float, cy: Float) = -cy * depth * w * SceneFile.VERTICAL
    private fun depth(layer: Int) = file.layers[layer].depthTop

    /** Between sky and first layer. */
    fun sky(canvas: Canvas, t: Float) {
        sun(canvas)
        if (fx.aurora > 0f) aurora(canvas, t)
    }

    /** In front of layer [i], behind the next one. */
    fun after(canvas: Canvas, i: Int, t: Float, cx: Float, cy: Float) {
        for (p in file.fires) if (p.layer == i) fire(canvas, p, t, cx, cy)
        for (p in file.beams) if (p.layer == i) beam(canvas, p, t, cx, cy)
        for (p in file.steam) if (p.layer == i) steam(canvas, p, t, cx, cy)
        if (i == 0) {
            if (fx.birds > 0) birds(canvas, t, cx, cy)
            if (fx.glass > 0f) glass(canvas, t, cx, cy)
            if (fx.fish > 0f) fish(canvas, t, cx, cy, far = true)
        }
        if (i == 1 && fx.lanterns > 0f) lanterns(canvas, t, cx, cy, far = true)
        if (i == file.layers.size - 2) {
            if (fx.rays > 0f) rays(canvas, t)
            if (fx.fish > 0f) fish(canvas, t, cx, cy, far = false)
            if (fx.bubbles > 0f) bubbles(canvas, t, cx, cy)
        }
    }

    /** In front of everything. */
    fun front(canvas: Canvas, t: Float, cx: Float, cy: Float) {
        if (fx.lanterns > 0f) lanterns(canvas, t, cx, cy, far = false)
        if (fx.petals > 0f) tumble(canvas, petals, t, cx, cy, 34f, fx.petals)
        if (fx.leaves > 0f) tumble(canvas, leaves, t, cx, cy, 24f, fx.leaves)
        if (fx.rain > 0f) rain(canvas, t, cx, cy)
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, rx: Float, ry: Float, paint: Paint) {
        dst.set(x - rx, y - ry, x + rx, y + ry)
        canvas.drawBitmap(softDot, null, dst, paint)
    }

    private fun tint(color: Int) = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)

    // ---- light ---------------------------------------------------------------------------------

    private val sunGlow by lazy {
        file.sun?.let { s ->
            Paint().apply {
                isDither = true
                xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
                val c = s.color
                shader = RadialGradient(
                    s.x * w, s.y * h, w * 0.62f,
                    intArrayOf(withAlpha(c, 150), withAlpha(c, 70), withAlpha(c, 24), withAlpha(c, 0)),
                    floatArrayOf(0f, 0.14f, 0.42f, 1f), Shader.TileMode.CLAMP,
                )
            }
        }
    }
    private val sunFace = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun sun(canvas: Canvas) {
        val s = file.sun ?: return
        sunFace.color = s.color
        canvas.drawCircle(s.x * w, s.y * h, w * s.size, sunFace)
        canvas.drawCircle(s.x * w, s.y * h, w * 0.62f, sunGlow ?: return)
    }

    /** Shafts of light, from the sun or, under water, from the surface. */
    private fun rays(canvas: Canvas, t: Float) {
        val sun = file.sun
        val x = (sun?.x ?: 0.38f) * w
        val y = (sun?.y ?: -0.06f) * h
        shine.colorFilter = if (sun == null) coolRay else warmRay
        for (i in 0 until 7) {
            val angle = (i - 3) * 13f + 5f * sin(t * 0.07f + i * 1.9f) + 8f
            val wide = w * (0.21f + 0.09f * sin(i * 2.7f))
            shine.alpha = (255 * fx.rays * 0.15f * (0.55f + 0.45f * sin(t * (0.23f + 0.05f * i) + i * 2.1f))).toInt().coerceIn(0, 255)
            matrix.setScale(wide * 2f / shaft.width, h * 1.0f / shaft.height)
            matrix.postTranslate(-wide, 0f)
            matrix.postRotate(-angle)
            matrix.postTranslate(x + (if (sun == null) (i - 3) * w * 0.16f else 0f), y)
            canvas.drawBitmap(softShaft, matrix, shine)
        }
        shine.colorFilter = null
    }

    private val warmRay = tint(0xFFFFE2A8.toInt())
    private val coolRay = tint(0xFFC4FFF4.toInt())

    /** The lighthouse turns; its beam is long when it points sideways and bright when it hits us. */
    private fun beam(canvas: Canvas, p: ScenePoint, t: Float, cx: Float, cy: Float) {
        val x = p.x * w + shiftX(depth(p.layer), cx)
        val y = p.y * h + shiftY(depth(p.layer), cy)
        val a = t * 0.42f
        shine.colorFilter = warmRay
        for (k in 0..1) {
            val side = cos(a + k * PI.toFloat())
            val towards = sin(a + k * PI.toFloat())
            val long = w * 1.25f * abs(side)
            if (long > 20f) {
                val wide = 60f + 90f * (0.5f + 0.5f * towards)
                shine.alpha = (105 * abs(side).pow(0.6f) * (0.75f + 0.25f * towards)).toInt()
                matrix.setScale(wide * 2f / shaft.width, long / shaft.height)
                matrix.postTranslate(-wide, 0f)
                matrix.postRotate(if (side > 0f) -90f - 3f else 90f + 3f)
                matrix.postTranslate(x, y)
                canvas.drawBitmap(shaft, matrix, shine)
            }
            if (towards > 0.6f) {
                val flash = (towards - 0.6f) / 0.4f
                shine.alpha = (200 * flash * flash).toInt()
                dot(canvas, x, y, 60f + 170f * flash, 60f + 170f * flash, shine)
            }
        }
        shine.colorFilter = null
    }

    private val curtain by lazy { curtainPicture() }
    private val curtainVerts = FloatArray((CURTAIN + 1) * 2 * 2)

    /** Three curtains of light: the folds wander along, the height breathes. */
    private fun aurora(canvas: Canvas, t: Float) {
        for (k in 0..2) {
            var n = 0
            for (row in 0..1) for (i in 0..CURTAIN) {
                val q = i / CURTAIN.toFloat()
                val fold = q * 5.2f + k * 2.1f
                val x = w * (-0.35f + 1.7f * q) + 70f * sin(fold * 1.7f - t * (0.10f + 0.03f * k))
                val foot = h * (0.30f + 0.045f * k) + 60f * sin(fold + t * 0.13f) + 34f * sin(fold * 2.3f - t * 0.19f + k)
                val high = h * (0.20f + 0.03f * k) * (0.8f + 0.2f * sin(fold * 1.3f + t * 0.17f))
                curtainVerts[n++] = x + (if (row == 0) 40f else 0f)
                curtainVerts[n++] = if (row == 0) foot - high else foot
            }
            shine.alpha = (255 * fx.aurora * (0.52f - 0.09f * k) * (0.78f + 0.22f * sin(t * 0.21f + k * 2f))).toInt().coerceIn(0, 255)
            canvas.drawBitmapMesh(curtain, CURTAIN, 1, curtainVerts, 0, null, 0, shine)
        }
    }

    // ---- fire and steam --------------------------------------------------------------------------

    private val flameTints = intArrayOf(0xFFFFE9A0.toInt(), 0xFFFFC050.toInt(), 0xFFFF8A2C.toInt(), 0xFFE8521C.toInt()).map(::tint)

    private fun fire(canvas: Canvas, p: ScenePoint, t: Float, cx: Float, cy: Float) {
        val m = METRE * p.size
        val x = p.x * w + shiftX(depth(p.layer), cx)
        val y = p.y * h + shiftY(depth(p.layer), cy)
        val flicker = 0.85f + 0.09f * sin(t * 7.3f) + 0.06f * sin(t * 12.1f + 1f)
        shine.colorFilter = flameTints[2]
        shine.alpha = (92 * flicker).toInt()
        dot(canvas, x, y - m * 0.4f, m * 4.2f, m * 3.2f, shine)
        for (i in 0 until FLAMES) {
            val raw = t * (0.95f + 0.1f * (i % 4)) + i * 0.618f
            val age = raw - floor(raw)
            val spread = (i % 5 - 2) * 0.17f * (1f - age)
            val sway = 0.10f * sin(t * 5.1f + i * 1.3f) * age
            shine.colorFilter = flameTints[(age * 4f).toInt().coerceAtMost(3)]
            shine.alpha = (210 * (age * 8f).coerceAtMost(1f) * (1f - age)).toInt()
            val r = m * (0.34f - 0.24f * age)
            dot(canvas, x + m * (spread + sway), y - m * (0.05f + 1.25f * age), r, r * 1.6f, shine)
        }
        shine.colorFilter = flameTints[1]
        for (i in 0 until 12) {
            val raw = t * (0.13f + 0.02f * (i % 5)) + i * 0.37f
            val age = raw - floor(raw)
            val twist = sin(raw * 9f + i * 2f)
            shine.alpha = (235 * (1f - age) * (0.7f + 0.3f * sin(t * 9f + i))).toInt().coerceIn(0, 255)
            val r = 3.2f + (i % 3)
            dot(canvas, x + m * (0.35f * twist * (0.3f + age) + 0.9f * age * age), y - m * (0.8f + 5.2f * age), r, r, shine)
        }
        shine.colorFilter = null
    }

    private val steamTint = tint(0xFFF0EAE4.toInt())

    private fun steam(canvas: Canvas, p: ScenePoint, t: Float, cx: Float, cy: Float) {
        val m = METRE * p.size
        val x = p.x * w + shiftX(depth(p.layer), cx)
        val y = p.y * h + shiftY(depth(p.layer), cy)
        plain.colorFilter = steamTint
        for (i in 0 until 12) {
            val raw = t * 0.16f + i / 12f
            val age = raw - floor(raw)
            plain.alpha = (74 * sin(age * PI.toFloat())).toInt()
            val r = m * (0.35f + 0.75f * age)
            dot(canvas, x + m * (0.75f * age * sin(raw * TAU * 1f + i * 0.4f) + 0.2f * (i % 2 * 2 - 1)), y - m * 3.4f * age, r * 0.8f, r * 1.3f, plain)
        }
        plain.colorFilter = null
    }

    // ---- things from Blender that move on their own -----------------------------------------------

    private fun sprites(vararg names: String): List<Bitmap> = names.mapNotNull { n ->
        try {
            assets.open("scenes/sprites/$n.webp").use { BitmapFactory.decodeStream(it) }
        } catch (e: IOException) {
            null
        }
    }

    private val petals by lazy { sprites("petal1", "petal2") }
    private val leaves by lazy { sprites("leaf1", "leaf2", "leaf3") }
    private val fishes by lazy { sprites("fish1", "fish2", "fish3") }
    private val lantern by lazy { sprites("lantern") }

    /** Decodes what the scene needs; called on the loading thread so that drawing never waits. */
    fun prepare() {
        if (fx.petals > 0f) petals
        if (fx.leaves > 0f) leaves
        if (fx.fish > 0f) { fishes; bubble }
        if (fx.lanterns > 0f) lantern
        if (fx.aurora > 0f) curtain
        if (fx.glass > 0f) bead
        softDot
        shaft
        softShaft
    }

    private val seeds = Random(12).let { r -> Array(40) { FloatArray(6) { r.nextFloat() } } }
    private fun wrap(v: Float, size: Float) = v - floor(v / size) * size

    /** Petals and leaves: sideways in the wind, turning around two axes. */
    private fun tumble(canvas: Canvas, pictures: List<Bitmap>, t: Float, cx: Float, cy: Float, count: Float, amount: Float) {
        if (pictures.isEmpty()) return
        for (i in 0 until (count * amount).toInt().coerceAtMost(seeds.size)) {
            val s = seeds[i]
            val near = s[2] * s[2]
            val depth = 0.05f + 0.12f * near
            val fall = 42f + 60f * near + 22f * s[3]
            val x = wrap(s[0] * (w + 200f) + t * (26f + 34f * near) + 46f * sin(t * (0.5f + 0.5f * s[3]) + s[4] * TAU) + shiftX(depth, cx), w + 200f) - 100f
            val y = wrap(s[1] * (h + 200f) + t * fall + 16f * sin(t * (1.0f + s[3]) + s[5] * TAU) + shiftY(depth, cy), h + 200f) - 100f
            val picture = pictures[i % pictures.size]
            val size = (15f + 40f * near + 10f * s[4]) / picture.height
            matrix.setTranslate(-picture.width / 2f, -picture.height / 2f)
            // Never quite edge-on, or it would blink.
            val turn = cos(t * (0.9f + 1.1f * s[5]) + s[0] * TAU)
            matrix.postScale(size * (if (turn < 0f) turn - 0.18f else turn + 0.18f) * 0.85f, size)
            matrix.postRotate(s[1] * 360f + 60f * sin(t * (0.6f + 0.5f * s[2]) + s[3] * TAU) + t * 14f * (s[4] - 0.5f))
            matrix.postTranslate(x, y)
            plain.alpha = (255 * (0.72f + 0.28f * s[3])).toInt()
            canvas.drawBitmap(picture, matrix, plain)
        }
        plain.alpha = 255
    }

    private fun lanterns(canvas: Canvas, t: Float, cx: Float, cy: Float, far: Boolean) {
        val picture = lantern.firstOrNull() ?: return
        for (i in 0 until (24 * fx.lanterns).toInt().coerceAtMost(seeds.size)) {
            if ((i % 4 != 0) != far) continue
            val s = seeds[i]
            val near = if (far) 0.10f + 0.30f * s[2] else 0.65f + 0.35f * s[2]
            val raw = s[1] + t * (0.006f + 0.010f * near)
            val age = raw - floor(raw)
            val d = 0.018f + 0.09f * near
            // A lantern comes back somewhere else.
            val column = seeds[(i + floor(raw).toInt() * 7).mod(seeds.size)][0]
            val x = w * (0.04f + 0.92f * column) + (18f + 40f * near) * sin(t * (0.10f + 0.07f * s[3]) + s[4] * TAU) + shiftX(d, cx)
            val y = h * (0.60f - 0.68f * age) + shiftY(d, cy)
            val hh = 14f + 88f * near
            val fade = (age * 7f).coerceAtMost(1f)
            shine.colorFilter = flameTints[2]
            shine.alpha = ((70 + 14 * sin(t * (2f + s[5]) + i)) * fade).toInt()
            dot(canvas, x, y, hh * 1.7f, hh * 1.7f, shine)
            shine.colorFilter = null
            plain.alpha = (255 * fade * (if (far) 0.86f else 1f)).toInt()
            canvas.save()
            canvas.rotate(5f * sin(t * (0.4f + 0.2f * s[3]) + s[5] * TAU), x, y)
            dst.set(x - hh * 0.375f, y - hh / 2f, x + hh * 0.375f, y + hh / 2f)
            canvas.drawBitmap(picture, null, dst, plain)
            canvas.restore()
        }
        plain.alpha = 255
    }

    private val body = FloatArray((FISH + 1) * 2 * 2)
    private val deep by lazy { PorterDuffColorFilter(withAlpha(file.mistColor, 120), PorterDuff.Mode.SRC_ATOP) }

    /** A school and a few loners; the body bends from head to tail. */
    private fun fish(canvas: Canvas, t: Float, cx: Float, cy: Float, far: Boolean) {
        if (fishes.isEmpty()) return
        val count = if (far) 12 else 8
        plain.colorFilter = if (far) deep else null
        for (i in 0 until count) {
            val s = seeds[i + (if (far) 0 else 14)]
            val school = far || i < 4
            val way = if (far || i % 2 == 0) 1f else -1f
            val long = if (far) 34f + 16f * s[2] else if (school) 66f + 18f * s[2] else 96f + 34f * s[2]
            val d = if (far) 0.03f else 0.075f
            val speed = if (school) (if (far) 21f else 30f) else 24f + 16f * s[3]
            val span = w + 500f
            val start = if (school) 260f * s[0] else span * s[0]
            val x = (wrap(start + t * speed + 26f * sin(t * 0.3f + s[4] * TAU), span) - 250f).let { if (way > 0f) it else w - it } + shiftX(d, cx)
            val lane = if (far) 0.36f + 0.09f * s[1] else if (school) 0.505f + 0.07f * s[1] else 0.27f + 0.30f * s[1]
            val y = h * lane + 26f * sin(t * (0.25f + 0.2f * s[5]) + s[3] * TAU) + shiftY(d, cy)
            val picture = fishes[if (far) 1 else if (school) 0 else i % fishes.size]
            val high = long * picture.height / picture.width
            var n = 0
            for (row in 0..1) for (c in 0..FISH) {
                val q = c / FISH.toFloat() // 0 = tail
                val bend = (1f - q) * (1f - q) * 0.13f * long * sin(t * (5f + 2f * s[5]) + q * 3f + s[4] * TAU)
                body[n++] = x + way * ((q - 0.5f) * long * (0.96f + 0.04f * sin(t * 5f + s[4] * TAU)))
                body[n++] = y + (row - 0.5f) * high + bend
            }
            canvas.drawBitmapMesh(picture, FISH, 1, body, 0, null, 0, plain)
        }
        plain.colorFilter = null
    }

    private fun bubbles(canvas: Canvas, t: Float, cx: Float, cy: Float) {
        for (i in 0 until 30) {
            val s = seeds[i]
            val raw = s[1] + t * (0.030f + 0.022f * s[2])
            val age = raw - floor(raw)
            val column = floatArrayOf(0.17f, 0.80f, 0.46f)[i % 3]
            val r = (4f + 11f * s[3]) * (0.7f + 0.5f * age)
            val x = w * (column + 0.05f * (s[0] - 0.5f)) + 14f * sin(t * (1.1f + s[4]) + s[5] * TAU) * (0.3f + age) + shiftX(0.07f, cx)
            val y = h * (0.80f - 0.86f * age) + shiftY(0.07f, cy)
            plain.alpha = (200 * (age * 10f).coerceAtMost(1f)).toInt()
            dst.set(x - r, y - r, x + r, y + r)
            canvas.drawBitmap(bubble, null, dst, plain)
        }
        plain.alpha = 255
    }

    // ---- birds, rain, wet glass ------------------------------------------------------------------

    private val wing = FloatArray(16)

    /** A small flock crosses now and then. */
    private fun birds(canvas: Canvas, t: Float, cx: Float, cy: Float) {
        val every = 62f
        val round = floor((t + 40f) / every)
        val q = ((t + 40f) - round * every) / 44f
        if (q > 1f) return
        val s = seeds[(round.toInt() * 3).mod(seeds.size)]
        val way = if (round.toInt() % 2 == 0) 1f else -1f
        line.color = 0xFF2A2A40.toInt()
        for (i in 0 until fx.birds) {
            val rank = (i + 1) / 2
            val side = if (i % 2 == 0) 1f else -1f
            val along = q * (w + 500f) - 250f - rank * 42f - 9f * seeds[i][2]
            val x = (if (way > 0f) along else w - along) + shiftX(0.015f, cx)
            val y = h * (0.24f + 0.10f * s[1]) - 70f * sin(q * 2.4f) + side * rank * 17f + 7f * sin(t * 0.8f + i) + shiftY(0.015f, cy)
            // Flaps for a while, then glides.
            val glide = (0.5f + 0.9f * sin(t * 0.5f + i * 0.7f)).coerceIn(0.15f, 1f)
            val up = sin(t * 7.5f + i * 1.9f) * glide
            val span = 13f + 4f * seeds[i][3]
            line.strokeWidth = 2.6f
            line.alpha = 175
            var n = 0
            for (d in intArrayOf(-1, 1)) {
                val mx = x + d * span * 0.55f
                val my = y - span * (0.28f + 0.30f * up)
                wing[n++] = x; wing[n++] = y; wing[n++] = mx; wing[n++] = my
                wing[n++] = mx; wing[n++] = my; wing[n++] = x + d * span; wing[n++] = y - span * (0.05f + 0.62f * up)
            }
            canvas.drawLines(wing, line)
        }
    }

    private val streaks = FloatArray(90 * 4)

    /** Three depths of rain, and rings where it hits the street. */
    private fun rain(canvas: Canvas, t: Float, cx: Float, cy: Float) {
        val rnd = Random(5)
        for (g in 0..2) {
            val count = intArrayOf(90, 54, 20)[g]
            val long = 34f + 44f * g
            val d = 0.03f + 0.05f * g
            var n = 0
            for (i in 0 until count) {
                val a = rnd.nextFloat()
                val b = rnd.nextFloat()
                val y = wrap(b * (h + 300f) + t * (980f + 480f * g) * (0.9f + 0.2f * a) + shiftY(d, cy), h + 300f) - 150f
                val x = wrap(a * (w + 300f) - y * 0.10f + shiftX(d, cx), w + 300f) - 150f
                streaks[n++] = x
                streaks[n++] = y
                streaks[n++] = x - long * 0.10f
                streaks[n++] = y + long
            }
            line.color = 0xFFC4D4FF.toInt()
            line.alpha = (fx.rain * intArrayOf(46, 64, 58)[g]).toInt()
            line.strokeWidth = 1.5f + 0.9f * g
            canvas.drawLines(streaks, 0, n, line)
        }
        for (i in 0 until 16) {
            val raw = t * 1.15f + i * 0.271f
            val age = raw - floor(raw)
            val s = seeds[(i * 5 + floor(raw).toInt() * 11).mod(seeds.size)]
            val down = 0.12f + 0.88f * s[1]
            val r = (5f + 20f * age) * (0.3f + down)
            line.alpha = (110 * (1f - age) * (1f - age)).toInt()
            line.strokeWidth = 1.6f
            val x = w * (0.5f + (s[0] - 0.5f) * (0.25f + 0.85f * down)) + shiftX(0.062f, cx)
            val y = h * (0.66f + 0.34f * down) + shiftY(0.062f, cy)
            dst.set(x - r, y - r * 0.32f, x + r, y + r * 0.32f)
            canvas.drawOval(dst, line)
        }
    }

    private val beads by lazy { Random(8).let { r -> Array(130) { floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat().pow(2.6f), r.nextFloat()) } } }

    /** Drops on the window: most stay, some get heavy, run down in fits and leave a trail. */
    private fun glass(canvas: Canvas, t: Float, cx: Float, cy: Float) {
        val dx = shiftX(depth(minOf(1, file.layers.lastIndex)), cx)
        val dy = shiftY(depth(minOf(1, file.layers.lastIndex)), cy)
        fun drop(x: Float, y: Float, r: Float, long: Float, alpha: Int) {
            plain.alpha = alpha
            dst.set(x - r + dx, y - r * long + dy, x + r + dx, y + r * long + dy)
            canvas.drawBitmap(bead, null, dst, plain)
        }
        for (b in beads) drop(b[0] * w, b[1] * h * 0.80f, 3.5f + 11f * b[2], 1.1f + 0.25f * b[3], 150 + (90 * b[3]).toInt())
        for (i in 0 until 9) {
            val s = seeds[i]
            val raw = s[1] + t * (0.022f + 0.022f * s[2])
            val lap = floor(raw)
            val age = raw - lap
            val seed = seeds[(i + lap.toInt() * 13).mod(seeds.size)]
            val x0 = w * (0.03f + 0.94f * seed[0])
            fun at(q: Float) = h * 0.84f * (q + 0.030f * sin(q * TAU * 4f + seed[3] * TAU)) - 30f
            fun side(y: Float) = 7f * sin(y * 0.021f + seed[4] * TAU) + 4f * sin(y * 0.05f)
            val y = at(age)
            val r = 9f + 6f * s[3]
            for (k in 1..16) {
                val ty = y - k * 25f - 9f * seeds[k][2]
                if (ty > -30f) drop(x0 + side(ty) + 2f * seeds[k][0], ty, r * (0.50f - 0.022f * k), 1.3f, (190 * (1f - k / 17f)).toInt())
            }
            drop(x0 + side(y), y, r, 1.45f, 240)
        }
        plain.alpha = 255
    }

    companion object {
        /** Picture units per metre for a point of size 1. */
        const val METRE = 119.6f
        private const val FLAMES = 26
        private const val CURTAIN = 28
        private const val FISH = 8

        /** White dot that fades out softly. */
        val softDot: Bitmap by lazy {
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = RadialGradient(32f, 32f, 32f, intArrayOf(-1, 0x8CFFFFFF.toInt(), 0x2EFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.3f, 0.65f, 1f), Shader.TileMode.CLAMP)
                Canvas(it).drawCircle(32f, 32f, 32f, p)
            }
        }

        private fun picture(w: Int, h: Int, argb: (x: Float, y: Float) -> Int): Bitmap =
            Bitmap.createBitmap(IntArray(w * h) { argb((it % w + 0.5f) / w, (it / w + 0.5f) / h) }, w, h, Bitmap.Config.ARGB_8888)

        private fun white(a: Float) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or 0xFFFFFF

        /** A shaft of light: narrow and bright at the top, wide and faint at the bottom. */
        private val shaft: Bitmap by lazy { shaftPicture(0.07f, 0.40f) }
        private val softShaft: Bitmap by lazy { shaftPicture(0.22f, 0.26f) }

        private fun shaftPicture(top: Float, more: Float): Bitmap =
            picture(64, 128) { x, y ->
                val half = top + more * y
                val side = (x - 0.5f) / half
                white(exp(-side * side * 3.2f) * (1f - y).pow(1.35f) * (0.35f + 0.65f * (y * 9f).coerceAtMost(1f)) * (1f - (abs(x - 0.5f) * 2f).pow(8)))
            }

        /** Green at the foot, violet at the top, with fine upright rays. */
        private fun curtainPicture(): Bitmap {
            val rnd = Random(4)
            val phase = FloatArray(6) { rnd.nextFloat() * TAU }
            return picture(256, 96) { x, y ->
                var v = 0f
                for (k in 0 until 6) v += sin(x * TAU * (3f + 5.3f * k) + phase[k]) / (1.6f + k * 0.7f)
                val ray = (0.62f + 0.24f * v).coerceIn(0.12f, 1f)
                val up = 1f - y
                val body = (up * 11f).coerceAtMost(1f) * exp(-up * (2.0f + 1.8f * (1f - ray)))
                val ends = (sin(x * PI.toFloat()) * 2.2f).coerceAtMost(1f)
                val violet = ((up - 0.25f) * 1.5f).coerceIn(0f, 1f)
                val r = (70 + 120 * violet).toInt()
                val g = (255 - 165 * violet).toInt()
                val b = (170 + 75 * violet).toInt()
                ((body * ray * ends * (1f - up.pow(6)) * 255).toInt().coerceIn(0, 255) shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        /** A drop of water on glass turns the view upside down: dark above, bright below. */
        private val bead: Bitmap by lazy {
            picture(48, 48) { x, y ->
                val dx = x * 2f - 1f
                val dy = y * 2f - 1f
                val d = dx * dx + dy * dy
                if (d >= 1f) return@picture 0
                val rim = d.pow(3)
                val spark = exp(-((dx + 0.34f).pow(2) + (dy + 0.42f).pow(2)) * 26f)
                val low = exp(-((dx * 0.8f).pow(2) + (dy - 0.55f).pow(2)) * 5f)
                val bright = (0.16f + 0.62f * low + spark - 0.10f * rim).coerceIn(0f, 1f)
                val a = (0.26f + 0.34f * rim + 0.34f * low + spark).coerceIn(0f, 1f) * ((1f - d) * 7f).coerceAtMost(1f)
                ((a * 255).toInt() shl 24) or ((bright * 255).toInt() shl 16) or ((bright * 246).toInt() shl 8) or (bright * 232).toInt()
            }
        }

        private val bubble: Bitmap by lazy {
            picture(48, 48) { x, y ->
                val dx = x * 2f - 1f
                val dy = y * 2f - 1f
                val d = dx * dx + dy * dy
                if (d >= 1f) return@picture 0
                val spark = exp(-((dx + 0.36f).pow(2) + (dy + 0.38f).pow(2)) * 30f)
                white((0.10f + 0.60f * d.pow(4) + spark) * ((1f - d) * 8f).coerceAtMost(1f))
            }
        }
    }
}
