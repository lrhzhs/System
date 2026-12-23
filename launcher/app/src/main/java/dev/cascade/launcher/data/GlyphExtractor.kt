package dev.cascade.launcher.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the symbol inside an app icon, so that apps without a themed icon of their own can be
 * drawn in the same style as all the others. Works on plain ARGB pixels (no Android classes),
 * which keeps it testable.
 */
internal object GlyphExtractor {

    /** A symbol as opacity per pixel (0..255) with the box it fills. */
    class Glyph(val alpha: IntArray, val size: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

    /**
     * @param icon the finished icon, [size] x [size].
     * @param background only its background layer (adaptive icons), or null.
     * @return null if no clear symbol can be told apart (a photo, a plain colour).
     */
    fun extract(icon: IntArray, background: IntArray?, size: Int): Glyph? {
        if (background != null) {
            glyph(size, icon) { i -> distance(icon[i], background[i]) }?.let { return it }
        }
        val opaque = icon.count { it ushr 24 > 200 } / icon.size.toFloat()
        // A free-standing logo on nothing: its outline is the symbol.
        if (background == null && opaque < 0.62f) return outline(icon, size)
        val ring = edgeRing(icon, size)
        // A white symbol on a colour gradient: white is easier to recognise than "not the background".
        if (isGradient(ring)) whiteSymbol(icon, size)?.let { return it }
        val edge = edgeColor(ring) ?: return null
        return glyph(size, icon) { i -> distance(icon[i], edge) }
    }

    /** From an image where only opacity matters (Android 13+ monochrome layer). */
    fun fromAlpha(pixels: IntArray, size: Int): Glyph? = boxed(IntArray(pixels.size) { pixels[it] ushr 24 }, size)

    private inline fun glyph(size: Int, icon: IntArray, difference: (Int) -> Float): Glyph? {
        val d = FloatArray(icon.size) { if (icon[it] ushr 24 < 128) 0f else difference(it) }
        // "Clearly different" is relative to the strongest contrast in this icon.
        val sorted = d.copyOf().apply { sort() }
        val peak = sorted[(sorted.size * 0.985f).toInt()]
        if (peak < 0.10f) return null
        val alpha = IntArray(d.size) { (smooth(peak * 0.22f, peak * 0.60f, d[it]) * 255).toInt() }
        val covered = alpha.count { it > 127 } / alpha.size.toFloat()
        if (covered < 0.02f || covered > 0.62f) return null
        return boxed(alpha, size)
    }

    /** Silhouette; parts in a clearly different colour become see-through, so faces etc. remain. */
    private fun outline(icon: IntArray, size: Int): Glyph? {
        val main = mostCommon(icon) ?: return null
        return boxed(
            IntArray(icon.size) { i ->
                val a = icon[i] ushr 24
                (a * (1f - 0.62f * smooth(0.25f, 0.5f, distance(icon[i], main)))).toInt()
            },
            size,
        )
    }

    private fun boxed(alpha: IntArray, size: Int): Glyph? {
        var l = size; var t = size; var r = -1; var b = -1
        for (y in 0 until size) for (x in 0 until size) if (alpha[y * size + x] > 60) {
            l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
        }
        if (r - l < size / 12 && b - t < size / 12) return null
        return Glyph(alpha, size, l, t, r + 1, b + 1)
    }

    private fun whiteSymbol(icon: IntArray, size: Int): Glyph? {
        val alpha = IntArray(icon.size) { i ->
            val p = icon[i]
            val lowest = min(p shr 16 and 255, min(p shr 8 and 255, p and 255)) / 255f
            ((p ushr 24) * smooth(0.60f, 0.92f, lowest)).toInt()
        }
        val covered = alpha.count { it > 127 } / alpha.size.toFloat()
        // Many half-white pixels mean a photo or a pale gradient, not a symbol.
        val between = alpha.count { it in 40..200 } / alpha.size.toFloat()
        return if (covered in 0.04f..0.5f && between < covered * 0.6f) boxed(alpha, size) else null
    }

    private fun isGradient(ring: List<Int>): Boolean {
        val c = median(ring) ?: return false
        return ring.count { distance(it, c) > 0.10f } > ring.size * 0.3f
    }

    /** The colours along the edge of the opaque area. */
    private fun edgeRing(icon: IntArray, size: Int): List<Int> {
        val ring = ArrayList<Int>()
        fun add(x: Int, y: Int, dx: Int, dy: Int) {
            // From outside inwards to the first solid pixel, then a little further in.
            var cx = x; var cy = y
            while (cx in 0 until size && cy in 0 until size && icon[cy * size + cx] ushr 24 < 250) { cx += dx; cy += dy }
            cx += dx * (size / 24); cy += dy * (size / 24)
            if (cx in 0 until size && cy in 0 until size) ring += icon[cy * size + cx]
        }
        for (i in size / 4 until size * 3 / 4 step max(1, size / 32)) {
            add(i, 0, 0, 1); add(i, size - 1, 0, -1); add(0, i, 1, 0); add(size - 1, i, -1, 0)
        }
        return ring
    }

    private fun median(ring: List<Int>): Int? {
        if (ring.isEmpty()) return null
        fun of(shift: Int) = ring.map { it shr shift and 255 }.sorted()[ring.size / 2]
        return (255 shl 24) or (of(16) shl 16) or (of(8) shl 8) or of(0)
    }

    /** The one colour of the edge, or null if it has none. */
    private fun edgeColor(ring: List<Int>): Int? {
        val c = median(ring) ?: return null
        return c.takeIf { ring.count { p -> distance(p, c) < 0.22f } > ring.size * 0.55f }
    }

    /**
     * The colour people remember an app by: the most common one, preferring saturated colours
     * over white, black and grey. Null for a colourless icon.
     */
    fun brandColor(icon: IntArray): Int? {
        val weight = HashMap<Int, Float>()
        val sum = HashMap<Int, FloatArray>()
        for (p in icon) {
            if (p ushr 24 < 200) continue
            val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            val hi = max(r, max(g, b)); val lo = min(r, min(g, b))
            if (hi < 40) continue
            val saturation = (hi - lo) / hi.toFloat()
            if (saturation < 0.18f) continue
            val bin = (r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)
            weight[bin] = (weight[bin] ?: 0f) + saturation
            val s = sum.getOrPut(bin) { FloatArray(4) }
            s[0] += r.toFloat(); s[1] += g.toFloat(); s[2] += b.toFloat(); s[3] += 1f
        }
        val best = weight.maxByOrNull { it.value } ?: return null
        val s = sum.getValue(best.key)
        if (weight.values.sum() < icon.size * 0.015f) return null
        return (255 shl 24) or ((s[0] / s[3]).toInt() shl 16) or ((s[1] / s[3]).toInt() shl 8) or (s[2] / s[3]).toInt()
    }

    private fun mostCommon(icon: IntArray): Int? {
        val count = HashMap<Int, Int>()
        for (p in icon) if (p ushr 24 > 200) {
            val key = (p shr 20 and 15 shl 8) or (p shr 12 and 15 shl 4) or (p shr 4 and 15)
            count[key] = (count[key] ?: 0) + 1
        }
        val k = count.maxByOrNull { it.value }?.key ?: return null
        fun c(v: Int) = (v and 15) * 17
        return (255 shl 24) or (c(k shr 8) shl 16) or (c(k shr 4) shl 8) or c(k)
    }

    /** 0 (same) .. 1 (black/white), weighted the way eyes see it. */
    private fun distance(a: Int, b: Int): Float =
        0.35f * abs((a shr 16 and 255) - (b shr 16 and 255)) / 255f +
            0.45f * abs((a shr 8 and 255) - (b shr 8 and 255)) / 255f +
            0.20f * abs((a and 255) - (b and 255)) / 255f

    private fun smooth(from: Float, to: Float, x: Float): Float {
        val f = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return f * f * (3f - 2f * f)
    }
}
