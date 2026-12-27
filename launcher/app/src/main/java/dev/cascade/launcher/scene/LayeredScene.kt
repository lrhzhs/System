package dev.cascade.launcher.scene

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.io.IOException
import java.lang.ref.WeakReference
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * A scene rendered in Blender, taken apart into depth layers. The app moves the layers against
 * each other (that is what makes it look deep), adds the lamp light on top with a changing
 * strength, bends the water and the trees, and draws smoke, mist, snow and fireflies itself; what
 * flies, falls, burns or swims is in [SceneEffects].
 *
 * On a phone the pictures are decoded on a thread of their own; until they are there, the small
 * preview is shown. Everything else happens on the thread that calls [draw].
 */
internal class LayeredScene(private val assets: AssetManager, private val folder: String) : SceneRenderer {

    private val file by lazy { load(folder, assets) }
    private val effects by lazy { SceneEffects(file, assets) }
    private val thumb by lazy { thumbnail(assets, folder) }

    @Volatile private var pictures: Pictures? = null
    @Volatile private var loading = false
    @Volatile override var onChange: (() -> Unit)? = null

    private var tiltX = 0f
    private var tiltY = 0f

    override fun tilt(x: Float, y: Float) {
        tiltX = x
        tiltY = y
    }

    override fun draw(canvas: Canvas, width: Int, height: Int, t: Float, parallax: Float) {
        if (width <= 0 || height <= 0) return
        val pics = pictures(canvas.isHardwareAccelerated)
        val s = file.coverScale(width.toFloat(), height.toFloat())
        val left = (width - file.width * s) / 2f
        val top = (height - file.height * s) / 2f
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(s, s)
        if (pics == null) {
            thumb?.let { canvas.drawBitmap(it, null, RectF(0f, 0f, file.width, file.height), smooth) }
        } else {
            // A slow drift of its own keeps the depth visible while the phone lies still.
            val cx = (parallax * 0.55f + tiltX * 0.6f + 0.13f * sin(t * 0.13f)).coerceIn(-1f, 1f)
            val cy = (tiltY * 0.8f + 0.15f * sin(t * 0.17f + 1f)).coerceIn(-1f, 1f)
            render(canvas, pics, t, cx, cy)
        }
        canvas.restore()
        scrims(canvas, width.toFloat(), height.toFloat())
    }

    /** Hardware bitmaps live in graphics memory only, but a software canvas can't draw them. */
    private fun pictures(hardware: Boolean): Pictures? {
        pictures?.let { if (it.hardware == hardware) return it }
        if (!hardware) return Pictures.get(assets, folder, file, false).also { pictures = it }
        if (!loading) {
            loading = true
            thread(name = "cascade-scene") {
                effects.prepare()
                pictures = Pictures.get(assets, folder, file, true)
                // Not enough memory: the preview stays, and it isn't tried again and again.
                if (pictures != null) loading = false
                onChange?.invoke()
            }
        }
        return null
    }

    // ---- the picture -------------------------------------------------------------------------

    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val skyLight = Paint(light)
    private val sprite = Paint(Paint.FILTER_BITMAP_FLAG)
    private val spriteLight = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val dst = RectF()
    private val sky by lazy {
        Paint().apply {
            isDither = true
            shader = LinearGradient(0f, 0f, 0f, file.height, file.skyColors, file.skyStops, Shader.TileMode.CLAMP)
        }
    }
    private val stars by lazy { Stars((90 * file.stars).toInt(), 17) }
    private val streak = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }

    private fun render(canvas: Canvas, pics: Pictures, t: Float, cx: Float, cy: Float) {
        val w = file.width
        canvas.drawRect(-w, -w, 2 * w, file.height + w, sky)
        if (file.stars > 0f) {
            stars.draw(canvas, w, file.height * 0.42f, t, 1.7f, 0.85f)
            shootingStar(canvas, t)
        }
        moon(canvas)
        pics.sky?.let {
            dst.set(0f, 0f, w, file.height)
            skyLight.alpha = (255 * (0.90f + 0.10f * sin(t * 0.23f))).toInt()
            canvas.drawBitmap(it, null, dst, skyLight)
        }
        effects.sky(canvas, t)

        // Never quite steady, like flames and old bulbs.
        val flicker = 0.90f + 0.05f * sin(t * 2.1f) + 0.03f * sin(t * 5.3f + 1f) + 0.02f * sin(t * 11.7f + 2f)
        val breath = if (file.glows.isEmpty()) 1f else 0.90f + 0.10f * sin(t * 0.6f)
        light.alpha = (255 * flicker * breath).toInt().coerceIn(0, 255)

        file.layers.forEachIndexed { i, layer ->
            val bitmap = pics.base[i]
            draw(canvas, bitmap, layer.box, layer, cx, cy, t, smooth)
            val lit = pics.light[i]
            val litBox = layer.lightBox
            if (lit != null && litBox != null) draw(canvas, lit, litBox, layer, cx, cy, t, light)
            file.smoke.forEachIndexed { k, p -> if (p.layer == i) smoke(canvas, p, k, t, cx, cy) }
            file.glows.forEachIndexed { k, p -> if (p.layer == i) glow(canvas, p, k, t, cx, cy) }
            for (p in file.halos) if (p.layer == i) halo(canvas, p, flicker, cx, cy)
            effects.after(canvas, i, t, cx, cy)
            for (b in file.mist) if (b.after == i) mist(canvas, b, t, cx, cy, layer.depthTop)
        }
        effects.front(canvas, t, cx, cy)
        if (file.fx.fireflies > 0f) fireflies(canvas, t, cx, cy)
        if (file.fx.snow > 0f) snow(canvas, t, cx, cy)
    }

    private fun shiftX(depth: Float, cx: Float) = -cx * depth * file.width
    private fun shiftY(depth: Float, cy: Float) = -cy * depth * file.width * SceneFile.VERTICAL

    private fun draw(canvas: Canvas, bitmap: Bitmap, box: RectF, layer: SceneLayer, cx: Float, cy: Float, t: Float, paint: Paint) {
        if (layer.move == LayerMove.STILL) {
            dst.set(box)
            dst.offset(shiftX(layer.depthTop, cx), shiftY(layer.depthTop, cy))
            canvas.drawBitmap(bitmap, null, dst, paint)
            return
        }
        if (layer.move == LayerMove.BOB) {
            dst.set(box)
            dst.offset(shiftX(layer.depthTop, cx) + 9f * sin(t * 0.11f), shiftY(layer.depthTop, cy) + 14f * sin(t * 0.19f))
            canvas.drawBitmap(bitmap, null, dst, paint)
            return
        }
        // What floats is measured on the water, so that it never slides across it.
        val ruler = if (layer.move == LayerMove.FLOAT) water ?: layer else layer
        var n = 0
        for (row in 0..ROWS) {
            val y = box.top + box.height() * row / ROWS
            // Measured on the layer, not on the box: base and light picture must move alike.
            val down = ((y - ruler.box.top) / ruler.box.height()).coerceIn(0f, 1f)
            val depth = ruler.depthTop + (ruler.depthBottom - ruler.depthTop) * down
            for (col in 0..COLS) {
                val x = box.left + box.width() * col / COLS
                val move = when (layer.move) {
                    // Small far away, larger close by; two waves so it never repeats visibly.
                    LayerMove.WATER -> (0.6f + 5.4f * down) * (sin(y * 0.045f - t * 1.25f + x * 0.004f) * 0.65f + sin(y * 0.083f + t * 0.9f - x * 0.006f) * 0.35f)
                    LayerMove.SWAY -> 9f * (1f - down).pow(1.5f) * (sin(t * 0.75f + x * 0.004f) + 0.35f * sin(t * 1.7f + x * 0.01f))
                    else -> 0f
                }
                val lift = if (layer.move == LayerMove.FLOAT) (1f + 5f * down) * sin(t * 0.8f + x * 0.009f + y * 0.012f) else 0f
                verts[n++] = x + move + shiftX(depth, cx)
                verts[n++] = y + lift + shiftY(depth, cy)
            }
        }
        canvas.drawBitmapMesh(bitmap, COLS, ROWS, verts, 0, null, 0, paint)
    }

    private val water by lazy { file.layers.firstOrNull { it.move == LayerMove.WATER } }
    private val verts = FloatArray((COLS + 1) * (ROWS + 1) * 2)

    // ---- sky ---------------------------------------------------------------------------------

    private var moonPaint: Paint? = null
    private var moonGlow: Paint? = null

    private fun moon(canvas: Canvas) {
        val x = (file.moonX ?: return) * file.width
        val y = file.moonY * file.height
        val r = file.width * 0.036f
        val face = moonPaint ?: Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x - r * 0.35f, y - r * 0.35f, r * 1.9f, 0xFFFFFBF0.toInt(), 0xFFC9CDE6.toInt(), Shader.TileMode.CLAMP)
        }.also { moonPaint = it }
        val glow = moonGlow ?: Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, y, r * 6f, intArrayOf(0x66E8ECFF, 0x22DDE4FF, 0x00DDE4FF), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        }.also { moonGlow = it }
        canvas.drawCircle(x, y, r * 6f, glow)
        canvas.drawCircle(x, y, r, face)
    }

    private fun shootingStar(canvas: Canvas, t: Float) {
        val round = floor(t / STAR_EVERY)
        val q = (t - round * STAR_EVERY) / 0.8f
        if (q > 1f) return
        val rnd = Random(round.toInt())
        val x = file.width * (0.15f + 0.6f * rnd.nextFloat()) + 260f * q
        val y = file.height * (0.03f + 0.13f * rnd.nextFloat()) + 95f * q
        for (i in 0 until 6) {
            streak.alpha = (190 * sin(q * PI.toFloat()) * (1f - i / 6f)).toInt()
            streak.strokeWidth = 3.4f - i * 0.45f
            canvas.drawLine(x - i * 17f, y - i * 6.2f, x - (i + 1) * 17f, y - (i + 1) * 6.2f, streak)
        }
    }

    // ---- air ---------------------------------------------------------------------------------

    private fun puff(canvas: Canvas, x: Float, y: Float, r: Float, paint: Paint) {
        dst.set(x - r, y - r, x + r, y + r)
        canvas.drawBitmap(SceneEffects.softDot, null, dst, paint)
    }

    private val smokeTint = PorterDuffColorFilter(0xFFD6D2E6.toInt(), PorterDuff.Mode.SRC_IN)

    private fun smoke(canvas: Canvas, p: ScenePoint, index: Int, t: Float, cx: Float, cy: Float) {
        val m = METRE * p.size
        val depth = file.layers[p.layer].depthTop
        val x0 = p.x * file.width + shiftX(depth, cx)
        val y0 = p.y * file.height + shiftY(depth, cy)
        sprite.colorFilter = smokeTint
        for (i in 0 until PUFFS) {
            val raw = t * 0.075f + i / PUFFS.toFloat() + index * 0.37f
            val age = raw - floor(raw)
            val curl = sin(raw * 7f + index * 2f) * 0.5f * age
            sprite.alpha = (150 * (age * 9f).coerceAtMost(1f) * (1f - age).pow(1.4f)).toInt()
            puff(canvas, x0 + m * (curl + 2.2f * age * age), y0 - m * (0.2f + 7f * age), m * (0.45f + 1.7f * age), sprite)
        }
        sprite.colorFilter = null
    }

    private fun halo(canvas: Canvas, p: ScenePoint, flicker: Float, cx: Float, cy: Float) {
        val depth = file.layers[p.layer].depthTop
        spriteLight.colorFilter = warm
        spriteLight.alpha = (120 * flicker).toInt().coerceIn(0, 255)
        puff(canvas, p.x * file.width + shiftX(depth, cx), p.y * file.height + shiftY(depth, cy), METRE * p.size * 2.6f, spriteLight)
        spriteLight.colorFilter = null
    }

    private val warm = PorterDuffColorFilter(0xFFFF9C40.toInt(), PorterDuff.Mode.SRC_IN)
    private val glowTints by lazy { file.glows.map { PorterDuffColorFilter(it.color, PorterDuff.Mode.SRC_IN) } }

    /** Mushrooms: each breathes at its own pace, and spores rise from it. */
    private fun glow(canvas: Canvas, p: ScenePoint, index: Int, t: Float, cx: Float, cy: Float) {
        val depth = file.layers[p.layer].depthTop
        val m = METRE * p.size // already includes the size of the mushroom
        val x = p.x * file.width + shiftX(depth, cx)
        val y = p.y * file.height + shiftY(depth, cy)
        spriteLight.colorFilter = glowTints[index]
        spriteLight.alpha = (30 + 22 * sin(t * (0.7f + index % 4 * 0.13f) + index * 1.7f)).toInt()
        puff(canvas, x, y, m * 2.1f, spriteLight)
        for (i in 0 until 3) {
            val raw = t * (0.05f + 0.012f * i) + index * 0.29f + i * 0.33f
            val age = raw - floor(raw)
            spriteLight.alpha = (190 * sin(age * PI.toFloat())).toInt()
            puff(canvas, x + m * (0.9f * sin(raw * 5f + i * 2f) + (i - 1) * 0.5f), y - m * (0.3f + 3.2f * age), 5.5f, spriteLight)
        }
        spriteLight.colorFilter = null
    }

    private val mistPaint by lazy {
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(mistTile, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
            colorFilter = PorterDuffColorFilter(file.mistColor, PorterDuff.Mode.SRC_IN)
        }
    }
    private val mistMatrix = Matrix()

    private fun mist(canvas: Canvas, b: MistBand, t: Float, cx: Float, cy: Float, depth: Float) {
        val h = b.height * file.height
        val top = b.y * file.height - h / 2f + shiftY(depth, cy)
        val scale = h / mistTile.height
        for (k in 0..1) {
            // Two banks at different speeds: the mist changes shape instead of just sliding by.
            val tile = mistTile.width * scale * 2.4f
            val x = (t * b.speed * (if (k == 0) 1f else -0.6f) + k * 311f) % tile
            mistMatrix.setScale(scale * 2.4f, scale)
            mistMatrix.postTranslate(x + shiftX(depth, cx), top)
            mistPaint.shader.setLocalMatrix(mistMatrix)
            mistPaint.alpha = (255 * b.alpha * (0.8f + 0.2f * sin(t * 0.11f + k * 2f))).toInt().coerceIn(0, 255)
            canvas.drawRect(-MARGIN, top, file.width + MARGIN, top + h, mistPaint)
        }
    }

    private val flies by lazy {
        val rnd = Random(9)
        List((26 * file.fx.fireflies).toInt()) { FloatArray(6) { rnd.nextFloat() } }
    }
    private val flyTint = PorterDuffColorFilter(0xFFFFE08A.toInt(), PorterDuff.Mode.SRC_IN)

    private fun fireflies(canvas: Canvas, t: Float, cx: Float, cy: Float) {
        spriteLight.colorFilter = flyTint
        for (f in flies) {
            val near = f[2]
            val depth = 0.05f + 0.08f * near
            val x = file.width * (f[0] + 0.07f * sin(t * (0.21f + 0.2f * f[3]) + f[4] * TAU) + 0.03f * sin(t * 0.6f + f[5] * TAU))
            val y = file.height * (0.56f + 0.36f * f[1] + 0.022f * sin(t * (0.33f + 0.2f * f[4]) + f[3] * TAU))
            val blink = sin(t * (0.8f + 0.7f * f[5]) + f[3] * TAU).coerceAtLeast(0f)
            val px = x + shiftX(depth, cx)
            val py = y + shiftY(depth, cy)
            val r = 5f + 6f * near
            spriteLight.alpha = (90 * blink).toInt()
            puff(canvas, px, py, r * 4f, spriteLight)
            spriteLight.alpha = (255 * blink).toInt()
            puff(canvas, px, py, r, spriteLight)
        }
        spriteLight.colorFilter = null
    }

    private val flakes by lazy {
        val rnd = Random(3)
        List(FLAKES.size) { g -> FloatArray((FLAKES[g] * file.fx.snow).toInt() * 3) { rnd.nextFloat() } }
    }
    private val dots = FloatArray(FLAKES.max() * 2)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }

    /** Three depths: fine snow far away, flakes, and a few large soft ones right in front. */
    private fun snow(canvas: Canvas, t: Float, cx: Float, cy: Float) {
        val w = file.width + 2 * MARGIN
        val h = file.height + 2 * MARGIN
        flakes.forEachIndexed { g, f ->
            val speed = 46f + 62f * g
            val dx = shiftX(0.03f + 0.055f * g, cx)
            val dy = shiftY(0.03f + 0.055f * g, cy)
            var n = 0
            for (i in f.indices step 3) {
                val wave = f[i + 2] * TAU
                val x = f[i] * w + t * 9f * (g + 1) + (8f + 9f * g) * sin(t * (0.5f + 0.4f * f[i + 2]) + wave) + dx
                val y = f[i + 1] * h + t * speed * (0.8f + 0.4f * f[i + 2]) + dy
                val px = wrap(x, w) - MARGIN
                val py = wrap(y, h) - MARGIN
                if (g == 2) {
                    sprite.alpha = 120
                    puff(canvas, px, py, 11f + 13f * f[i + 2], sprite)
                } else {
                    dots[n++] = px
                    dots[n++] = py
                }
            }
            if (n > 0) {
                dotPaint.alpha = if (g == 0) 120 else 205
                dotPaint.strokeWidth = if (g == 0) 3.2f else 6.4f
                canvas.drawPoints(dots, 0, n, dotPaint)
            }
        }
    }

    private fun wrap(v: Float, size: Float) = v - floor(v / size) * size

    // ---- readable text -----------------------------------------------------------------------

    private var scrimSize = 0f
    private val scrim = Paint()

    private fun scrims(canvas: Canvas, w: Float, h: Float) {
        if (scrimSize != h) {
            scrimSize = h
            scrim.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(0x4A000000, 0x1C000000, 0x26000000, 0x70000000),
                floatArrayOf(0f, 0.3f, 0.6f, 1f), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, scrim)
    }

    /** All pictures of a scene; shared, because launcher and live wallpaper show the same one. */
    private class Pictures(val hardware: Boolean, val base: List<Bitmap>, val light: List<Bitmap?>, val sky: Bitmap?) {
        companion object {
            private val cache = HashMap<String, WeakReference<Pictures>>()

            /** Null when there isn't enough memory. */
            @Synchronized
            fun get(assets: AssetManager, folder: String, file: SceneFile, hardware: Boolean): Pictures? {
                val key = "$folder/$hardware"
                cache[key]?.get()?.let { return it }
                val options = BitmapFactory.Options().apply {
                    inPreferredConfig = if (hardware) Bitmap.Config.HARDWARE else Bitmap.Config.ARGB_8888
                    inScaled = false
                }
                fun read(name: String): Bitmap = assets.open("scenes/$folder/$name.webp").use {
                    BitmapFactory.decodeStream(it, null, options) ?: throw IOException("$folder/$name")
                }
                return try {
                    Pictures(
                        hardware,
                        file.layers.map { read(it.name) },
                        file.layers.map { if (it.lightBox == null) null else read("${it.name}_light") },
                        if (file.skyLight) read("sky_light") else null,
                    ).also { cache[key] = WeakReference(it) }
                } catch (e: OutOfMemoryError) {
                    null
                } catch (e: IOException) {
                    null
                }
            }
        }
    }

    companion object {
        private const val COLS = 8
        private const val ROWS = 40
        private const val PUFFS = 11
        private const val STAR_EVERY = 23f
        private const val MARGIN = 60f

        private const val METRE = SceneEffects.METRE
        private val FLAKES = intArrayOf(110, 70, 16)

        fun load(folder: String, assets: AssetManager): SceneFile =
            SceneFile.parse(assets.open("scenes/$folder/scene.json").bufferedReader().use { it.readText() })

        /** Small still picture, for settings and until the layers are decoded. */
        fun thumbnail(assets: AssetManager, folder: String): Bitmap? = try {
            assets.open("scenes/$folder/thumb.webp").use { BitmapFactory.decodeStream(it) }
        } catch (e: IOException) {
            null
        }

        /** A bank of mist that joins up left and right. */
        private val mistTile: Bitmap by lazy {
            val w = 256
            val h = 64
            val rnd = Random(21)
            val phase = Array(5) { FloatArray(3) { rnd.nextFloat() * TAU } }
            val pixels = IntArray(w * h) { i ->
                val x = (i % w) / w.toFloat() * TAU
                val y = (i / w) / (h - 1f)
                var v = 0f
                for (k in 0 until 5) v += sin(x * (k + 1) + phase[k][0] + 1.6f * sin(x * (k % 2 + 1) + y * (2f + k) + phase[k][1])) / (k + 1.4f)
                val body = (0.5f + 0.32f * v).coerceIn(0f, 1f)
                val edge = (1f - abs(y * 2f - 1f)).coerceIn(0f, 1f)
                val a = body * edge * edge * (3f - 2f * edge)
                ((a * 255).toInt() shl 24) or 0xFFFFFF
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
    }
}
