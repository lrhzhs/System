package dev.cascade.launcher.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import dev.cascade.launcher.data.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneFileTest {
    private val scenes = Scene.entries.mapNotNull { it.folder }
    private fun dir(name: String) = File("src/main/assets/scenes/$name")
    private fun load(name: String) = SceneFile.parse(File(dir(name), "scene.json").readText())
    private val assets get() = RuntimeEnvironment.getApplication().assets

    @Test
    fun `every picture named in the file exists, and nothing else is packed`() {
        assertEquals(19, scenes.size)
        for (name in scenes) {
            val f = load(name)
            val wanted = f.layers.map { "${it.name}.webp" } + f.layers.filter { it.lightBox != null }.map { "${it.name}_light.webp" } + "scene.json" + "thumb.webp" +
                (if (f.skyLight) listOf("sky_light.webp") else emptyList())
            assertEquals(name, wanted.toSortedSet(), dir(name).list()!!.toSortedSet())
            for (p in f.smoke + f.halos + f.glows + f.fires + f.beams + f.steam) assertTrue(p.layer in f.layers.indices)
        }
    }

    @Test
    fun `a layer that reaches the edge still covers it when the camera is all the way over`() {
        for (name in scenes) {
            val f = load(name)
            // The street lamp in the city simply ends there, with the street behind it: no gap.
            for (l in f.layers.filterNot { name == "city" && it.name == "near" }) for (depth in listOf(l.depthTop, l.depthBottom)) {
                val side = depth * f.width + 7f // plus the movement of the water
                val up = depth * f.width * SceneFile.VERTICAL
                if (l.box.left < 0f) assertTrue("$name ${l.name} left", l.box.left <= -side)
                if (l.box.right > f.width) assertTrue("$name ${l.name} right", l.box.right >= f.width + side)
                if (l.box.bottom > f.height) assertTrue("$name ${l.name} bottom", l.box.bottom >= f.height + up)
            }
        }
    }

    @Test
    fun `covers every screen shape`() {
        for (name in scenes) for ((w, h) in listOf(108 to 240, 108 to 192, 108 to 264, 200 to 200, 240 to 108)) {
            for (p in listOf(-1f, 0f, 1f)) {
                val scene = LayeredScene(assets, name)
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                b.eraseColor(0xFFFF00FF.toInt())
                scene.tilt(p, p)
                scene.draw(Canvas(b), w, h, 3f, p)
                for (x in listOf(0, 1, w / 2, w - 2, w - 1)) for (y in listOf(0, h / 2, h - 2, h - 1)) {
                    val c = b.getPixel(x, y)
                    val magenta = (c shr 16 and 255) > 200 && (c shr 8 and 255) < 40 && (c and 255) > 200
                    assertTrue("$name ${w}x$h at $x,$y", !magenta)
                }
            }
        }
    }

    @Test
    fun `moves with time, page and tilt`() {
        for (name in scenes) {
            val scene = LayeredScene(assets, name)
            fun shot(t: Float, p: Float, tilt: Float): Bitmap {
                val b = Bitmap.createBitmap(108, 234, Bitmap.Config.ARGB_8888)
                scene.tilt(tilt, 0f)
                scene.draw(Canvas(b), 108, 234, t, p)
                return b
            }
            val still = shot(5f, 0f, 0f)
            assertTrue(name, still.sameAs(shot(5f, 0f, 0f)))
            assertTrue(name, !still.sameAs(shot(6f, 0f, 0f)))
            assertTrue(name, !still.sameAs(shot(5f, 1f, 0f)))
            assertTrue(name, !still.sameAs(shot(5f, 0f, 1f)))
        }
    }

    /** The way it goes on a phone: preview first, pictures decoded elsewhere, then drawn by the GPU. */
    @Test
    fun `on a hardware canvas it shows the preview, loads, and asks to be drawn again`() {
        for (name in scenes) {
            val scene = LayeredScene(assets, name)
            val ready = java.util.concurrent.CountDownLatch(1)
            scene.onChange = { ready.countDown() }
            val node = android.graphics.RenderNode("test").apply { setPosition(0, 0, 1080, 2340) }
            fun draw(t: Float) {
                val canvas = node.beginRecording()
                assertTrue(canvas.isHardwareAccelerated)
                scene.draw(canvas, 1080, 2340, t, 0f)
                node.endRecording()
            }
            draw(0f)
            assertTrue(name, ready.await(20, java.util.concurrent.TimeUnit.SECONDS))
            for (i in 0..5) draw(i * 4.7f)
            assertTrue(node.hasDisplayList())
        }
    }

    @Test
    fun `preview pictures can be read`() {
        for (name in scenes) assertNotNull(LayeredScene.thumbnail(assets, name))
    }

    /** Not a check: writes a clip's frames to look at (CASCADE_CLIP=folder, CASCADE_SCENES=a,b). */
    @Test
    fun clip() {
        val out = System.getenv("CASCADE_CLIP")
        org.junit.Assume.assumeTrue(out != null)
        for (name in System.getenv("CASCADE_SCENES")?.split(",") ?: scenes) {
            val scene = LayeredScene(assets, name)
            val b = Bitmap.createBitmap(540, 1170, Bitmap.Config.ARGB_8888)
            for (i in 0 until 240) {
                val t = i / 20f
                // Two swings of the phone, then a swipe to the next page and back.
                val tilt = if (t < 6f) kotlin.math.sin(t / 6f * TAU) else 0f
                val page = if (t > 7f) (1f - kotlin.math.cos((t - 7f) / 5f * TAU)) / 2f else 0f
                scene.tilt(tilt, tilt * 0.3f)
                scene.draw(Canvas(b), 540, 1170, t + 23.2f, page)
                File(out, "${name}_${i.toString().padStart(3, '0')}.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            }
        }
    }
}
