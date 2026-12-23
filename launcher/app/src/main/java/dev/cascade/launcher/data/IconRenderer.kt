package dev.cascade.launcher.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** How icons are drawn: style and outline, with the colours of the current theme (ARGB). */
data class IconLook(
    val style: IconStyle,
    val shape: IconShape = IconShape.SQUIRCLE,
    /** Text colour: symbols without a tile. */
    val ink: Int = Color.WHITE,
    val accent: Int = Color.WHITE,
)

/**
 * Cascade's own icon theme. Every app gets the same treatment: apps with a themed-icon layer
 * (Android 13+) use that; for all others the symbol is taken out of the normal icon
 * ([GlyphExtractor]). If there is no clear symbol, the normal icon is shown inside the tile.
 */
internal object IconRenderer {

    fun render(icon: Drawable, look: IconLook, size: Int, custom: String? = null): Bitmap {
        val adaptive = icon as? AdaptiveIconDrawable
        val glyph = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) adaptive?.monochrome else null
        return render(icon, glyph, adaptive?.background, adaptive?.foreground, look, size, custom)
    }

    /**
     * @param glyph the monochrome layer, if the app has one. [glyph], [background] and
     * [foreground] are adaptive-icon layers, which reach 25 % past the visible area.
     * @param custom an emoji chosen by the user, or [ICON_ORIGINAL].
     */
    fun render(icon: Drawable, glyph: Drawable?, background: Drawable?, foreground: Drawable?, look: IconLook, size: Int, custom: String?): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val shape = shapePath(look.shape, size.toFloat())
        val style = if (custom == ICON_ORIGINAL) IconStyle.COLOR else look.style
        val emoji = custom?.takeIf { it != ICON_ORIGINAL }

        if (style == IconStyle.COLOR && emoji == null) {
            drawOriginal(canvas, icon, background, foreground, shape, size)
            return out
        }
        // Symbols are worked out at one fixed size: same result everywhere, and fast.
        val pixels = if (emoji == null) flat(icon, background, foreground) else null
        val brand = pixels?.let { GlyphExtractor.brandColor(it) }
        val symbol = when {
            emoji != null -> null
            glyph != null -> GlyphExtractor.fromAlpha(layerPixels(glyph), WORK)
            else -> GlyphExtractor.extract(pixels!!, background?.let { layerPixels(it) }, WORK)
        }
        val tile = tileColors(style, look, brand)
        if (tile != null) drawTile(canvas, shape, tile, size)

        when {
            emoji != null -> drawEmoji(canvas, emoji, size, if (tile != null) 0.56f else 0.82f)
            symbol != null -> drawSymbol(canvas, symbol, tile?.ink ?: look.ink, size, if (tile != null) 0.52f else 0.80f)
            else -> {
                // No clear symbol: the icon itself, small in the tile, or in grey without one.
                val inset = if (tile != null) size * 0.17f else size * 0.04f
                canvas.save()
                canvas.clipPath(shapePath(look.shape, size - 2 * inset).apply { offset(inset, inset) })
                val bitmap = Bitmap.createBitmap(pixels!!, WORK, WORK, Bitmap.Config.ARGB_8888)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                if (style != IconStyle.PASTEL) {
                    paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                    paint.alpha = 225
                }
                canvas.drawBitmap(bitmap, null, RectF(inset, inset, size - inset, size - inset), paint)
                canvas.restore()
            }
        }
        return out
    }

    // ---- the pieces ------------------------------------------------------------------

    private class Tile(val top: Int, val bottom: Int, val edge: Int, val ink: Int)

    private fun tileColors(style: IconStyle, look: IconLook, brand: Int?): Tile? = when (style) {
        IconStyle.THEMED -> {
            val light = luminance(look.accent) > 0.4f
            Tile(
                mix(look.accent, Color.WHITE, 0.16f), mix(look.accent, Color.BLACK, 0.10f), alpha(Color.WHITE, 70),
                if (light) mix(look.accent, Color.BLACK, 0.80f) else Color.WHITE,
            )
        }
        IconStyle.DARK -> Tile(
            mix(0xFF1B2027.toInt(), look.accent, 0.20f), mix(0xFF0C0F13.toInt(), look.accent, 0.10f), alpha(look.accent, 60),
            if (luminance(look.accent) > 0.4f) look.accent else mix(look.accent, Color.WHITE, 0.6f),
        )
        IconStyle.GLASS -> {
            val onDark = luminance(look.ink) > 0.5f
            val base = if (onDark) Color.WHITE else Color.BLACK
            Tile(alpha(base, if (onDark) 74 else 26), alpha(base, if (onDark) 28 else 12), alpha(base, if (onDark) 110 else 40), look.ink)
        }
        IconStyle.PASTEL -> {
            val c = brand ?: 0xFF9AA3AE.toInt()
            // Same lightness for every app, only the hue is its own: calm, yet recognisable.
            val hsv = FloatArray(3).also { Color.colorToHSV(c, it) }
            val sat = if (brand == null) 0.06f else 0.34f
            Tile(
                Color.HSVToColor(floatArrayOf(hsv[0], sat * 0.75f, 0.99f)), Color.HSVToColor(floatArrayOf(hsv[0], sat, 0.90f)), alpha(Color.WHITE, 90),
                Color.HSVToColor(floatArrayOf(hsv[0], if (brand == null) 0.2f else 0.72f, 0.34f)),
            )
        }
        IconStyle.MONOCHROME, IconStyle.COLOR, IconStyle.NONE -> null
    }

    private fun drawTile(canvas: Canvas, shape: Path, tile: Tile, size: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, size.toFloat(), tile.top, tile.bottom, Shader.TileMode.CLAMP)
        canvas.drawPath(shape, paint)
        // A hairline that catches the light at the top.
        paint.shader = LinearGradient(0f, 0f, 0f, size.toFloat(), tile.edge, alpha(tile.edge, Color.alpha(tile.edge) / 5), Shader.TileMode.CLAMP)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.022f
        canvas.save()
        canvas.clipPath(shape)
        canvas.drawPath(shape, paint)
        canvas.restore()
    }

    /** Every symbol fills the same share of the tile, however large the app drew it. */
    private fun drawSymbol(canvas: Canvas, g: GlyphExtractor.Glyph, color: Int, size: Int, share: Float) {
        val w = g.right - g.left
        val h = g.bottom - g.top
        // Long, thin logos may be a little wider; round and square ones look bigger already.
        val ratio = max(w, h) / kotlin.math.min(w, h).coerceAtLeast(1).toFloat()
        val scale = size * (share * (1f + 0.12f * (ratio - 1f).coerceIn(0f, 1f))) / max(w, h)
        val tinted = IntArray(g.alpha.size) { (g.alpha[it] shl 24) or (color and 0xFFFFFF) }
        val bitmap = Bitmap.createBitmap(tinted, g.size, g.size, Bitmap.Config.ARGB_8888)
        val dw = w * scale / 2
        val dh = h * scale / 2
        val c = size / 2f
        canvas.drawBitmap(
            bitmap, Rect(g.left, g.top, g.right, g.bottom), RectF(c - dw, c - dh, c + dw, c + dh),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
    }

    private fun drawEmoji(canvas: Canvas, emoji: String, size: Int, share: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * share; textAlign = Paint.Align.CENTER; color = Color.WHITE }
        val width = paint.measureText(emoji)
        if (width > size * 0.8f) paint.textSize *= size * 0.8f / width
        val m = paint.fontMetrics
        canvas.drawText(emoji, size / 2f, size / 2f - (m.ascent + m.descent) / 2f, paint)
    }

    private fun drawOriginal(canvas: Canvas, icon: Drawable, background: Drawable?, foreground: Drawable?, shape: Path, size: Int) {
        if (background != null || foreground != null) {
            canvas.save()
            canvas.clipPath(shape)
            listOfNotNull(background, foreground).forEach { drawLayer(canvas, it, size) }
            canvas.restore()
        } else {
            icon.setBounds(0, 0, size, size)
            icon.draw(canvas)
        }
    }

    /** Adaptive layers are 108 units, of which the middle 72 are visible. */
    private fun drawLayer(canvas: Canvas, layer: Drawable, size: Int) {
        val inset = size / 4
        layer.setBounds(-inset, -inset, size + inset, size + inset)
        layer.draw(canvas)
    }

    private fun layerPixels(layer: Drawable): IntArray = pixels { drawLayer(it, layer, WORK) }

    private fun flat(icon: Drawable, background: Drawable?, foreground: Drawable?): IntArray = pixels { canvas ->
        if (background != null || foreground != null) {
            listOfNotNull(background, foreground).forEach { drawLayer(canvas, it, WORK) }
        } else {
            icon.setBounds(0, 0, WORK, WORK)
            icon.draw(canvas)
        }
    }

    private inline fun pixels(draw: (Canvas) -> Unit): IntArray {
        val b = Bitmap.createBitmap(WORK, WORK, Bitmap.Config.ARGB_8888)
        draw(Canvas(b))
        return IntArray(WORK * WORK).also { b.getPixels(it, 0, WORK, 0, 0, WORK, WORK); b.recycle() }
    }

    fun shapePath(shape: IconShape, size: Float): Path = Path().apply {
        val c = size / 2f
        when (shape) {
            IconShape.CIRCLE -> addCircle(c, c, c, Path.Direction.CW)
            IconShape.ROUNDED -> addRoundRect(RectF(0f, 0f, size, size), size * 0.24f, size * 0.24f, Path.Direction.CW)
            IconShape.LEAF -> {
                val big = size * 0.46f
                val small = size * 0.14f
                addRoundRect(RectF(0f, 0f, size, size), floatArrayOf(big, big, small, small, big, big, small, small), Path.Direction.CW)
            }
            IconShape.SQUIRCLE -> {
                // Superellipse: no visible join between side and corner.
                for (i in 0..96) {
                    val a = i / 96f * 2f * PI.toFloat()
                    val x = c + c * sign(cos(a)) * abs(cos(a)).pow(2f / 4.6f)
                    val y = c + c * sign(sin(a)) * abs(sin(a)).pow(2f / 4.6f)
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            IconShape.HEXAGON -> {
                // Pointy at the top, with rounded corners.
                val px = FloatArray(6) { c + c * 1.02f * sin(it * PI.toFloat() / 3f) }
                val py = FloatArray(6) { c - c * 1.02f * cos(it * PI.toFloat() / 3f) }
                val r = 0.20f
                for (i in 0 until 6) {
                    val p = (i + 5) % 6
                    val n = (i + 1) % 6
                    val x1 = px[i] + (px[p] - px[i]) * r; val y1 = py[i] + (py[p] - py[i]) * r
                    val x2 = px[i] + (px[n] - px[i]) * r; val y2 = py[i] + (py[n] - py[i]) * r
                    if (i == 0) moveTo(x1, y1) else lineTo(x1, y1)
                    quadTo(px[i], py[i], x2, y2)
                }
                close()
            }
        }
    }

    private const val WORK = 144

    private fun alpha(color: Int, a: Int) = (a.coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)

    private fun mix(a: Int, b: Int, f: Float): Int {
        fun m(shift: Int) = ((a shr shift and 255) * (1 - f) + (b shr shift and 255) * f).toInt().coerceIn(0, 255)
        return (255 shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }

    private fun luminance(c: Int) = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
}
