package dev.cascade.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlyphExtractorTest {
    private val n = 48
    private val white = 0xFFFFFFFF.toInt()
    private val green = 0xFF25D366.toInt()

    private fun image(pixel: (Int, Int) -> Int) = IntArray(n * n) { pixel(it % n, it / n) }
    private fun square(x: Int, y: Int) = x in 16..31 && y in 12..35

    @Test
    fun findsTheSymbolOnAPlainBackground() {
        val g = GlyphExtractor.extract(image { x, y -> if (square(x, y)) white else green }, null, n)!!
        assertEquals(listOf(16, 12, 32, 36), listOf(g.left, g.top, g.right, g.bottom))
        assertEquals(255, g.alpha[20 * n + 20])
        assertEquals(0, g.alpha[2 * n + 2])
    }

    @Test
    fun theBackgroundLayerHelpsWithGradients() {
        fun gradient(x: Int, y: Int) = (255 shl 24) or (x * 5 shl 16) or (y * 5 shl 8) or 120
        val bg = image(::gradient)
        val g = GlyphExtractor.extract(image { x, y -> if (square(x, y)) white else gradient(x, y) }, bg, n)
        assertNotNull(g)
        assertEquals(16, g!!.left)
        assertEquals(36, g.bottom)
    }

    @Test
    fun aWhiteSymbolOnAGradientHasNoSmear() {
        val g = GlyphExtractor.extract(image { x, y -> if (square(x, y)) white else (255 shl 24) or (250 shl 16) or (x * 4 shl 8) or (y * 3) }, null, n)!!
        assertEquals(listOf(16, 12, 32, 36), listOf(g.left, g.top, g.right, g.bottom))
        assertTrue(g.alpha.withIndex().none { (i, a) -> a > 0 && !square(i % n, i / n) })
    }

    @Test
    fun noSymbolInPlainColourOrPicture() {
        assertNull(GlyphExtractor.extract(image { _, _ -> green }, null, n))
        val r = java.util.Random(1)
        assertNull(GlyphExtractor.extract(image { _, _ -> (255 shl 24) or r.nextInt(0xFFFFFF) }, null, n))
        assertNull(GlyphExtractor.extract(IntArray(n * n), null, n))
    }

    @Test
    fun aFreeStandingLogoKeepsItsOutline() {
        val g = GlyphExtractor.extract(image { x, y -> if (square(x, y)) green else 0 }, null, n)!!
        assertEquals(16, g.left)
        assertTrue(g.alpha[20 * n + 20] > 200)
    }

    @Test
    fun brandColourIgnoresWhiteAndGrey() {
        val c = GlyphExtractor.brandColor(image { x, y -> if (square(x, y)) green else white })!!
        assertTrue((c shr 8 and 255) > (c shr 16 and 255))
        assertNull(GlyphExtractor.brandColor(image { x, _ -> if (x > 20) white else 0xFF888888.toInt() }))
    }
}
