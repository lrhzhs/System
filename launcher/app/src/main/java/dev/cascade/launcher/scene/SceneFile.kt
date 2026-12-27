package dev.cascade.launcher.scene

import android.graphics.Color
import android.graphics.RectF
import dev.cascade.launcher.data.Scene
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/** Folder in assets/scenes of the scenes made with Blender; null for scenes drawn by the app. */
val Scene.folder: String?
    get() = when (this) {
        Scene.LAKE -> "lake"
        Scene.VILLAGE -> "village"
        Scene.MAGIC -> "magic"
        else -> null
    }

/** How a layer moves by itself. */
enum class LayerMove { STILL, WATER, SWAY }

/**
 * One depth layer. Positions are in picture units (see [SceneFile.width]).
 * [depthTop] and [depthBottom]: how far it shifts with the camera, as a share of the width;
 * they differ only for water, which comes closer towards the bottom.
 */
class SceneLayer(
    val name: String,
    val box: RectF,
    val lightBox: RectF?,
    val depthTop: Float,
    val depthBottom: Float,
    val move: LayerMove,
)

/** A place in the picture that belongs to a layer; [size] is larger the closer it is. */
class ScenePoint(val x: Float, val y: Float, val layer: Int, val size: Float, val color: Int)

/** Drifting mist, drawn in front of layer [after]. */
class MistBand(val after: Int, val y: Float, val height: Float, val speed: Float, val alpha: Float)

/** assets/scenes/<name>/scene.json, written by launcher/art/render.py. */
class SceneFile(
    val width: Float,
    val height: Float,
    val skyStops: FloatArray,
    val skyColors: IntArray,
    val moonX: Float?,
    val moonY: Float,
    val stars: Float,
    val mistColor: Int,
    val mist: List<MistBand>,
    val snow: Float,
    val fireflies: Float,
    val layers: List<SceneLayer>,
    val smoke: List<ScenePoint>,
    val halos: List<ScenePoint>,
    val glows: List<ScenePoint>,
) {
    /** The picture always covers the screen; what doesn't fit is cut off evenly. */
    fun coverScale(w: Float, h: Float): Float = max(w / width, h / height)

    companion object {
        /** The camera moves this much less up and down than sideways. */
        const val VERTICAL = 0.3f

        fun parse(text: String): SceneFile {
            val o = JSONObject(text)
            val frame = o.getJSONArray("frame")
            val sky = o.getJSONArray("sky")
            val moon = o.optJSONArray("moon")
            val fx = o.getJSONObject("fx")
            val points = o.getJSONObject("points")
            return SceneFile(
                width = frame.float(0),
                height = frame.float(1),
                skyStops = FloatArray(sky.length()) { sky.getJSONArray(it).float(0) },
                skyColors = IntArray(sky.length()) { Color.parseColor(sky.getJSONArray(it).getString(1)) },
                moonX = moon?.float(0),
                moonY = moon?.float(1) ?: 0f,
                stars = o.getDouble("stars").toFloat(),
                mistColor = Color.parseColor(o.getString("mist")),
                mist = o.getJSONArray("mists").map { b ->
                    MistBand(b.getInt(0), b.float(1), b.float(2), b.float(3), b.float(4))
                },
                snow = fx.optDouble("snow", 0.0).toFloat(),
                fireflies = fx.optDouble("fireflies", 0.0).toFloat(),
                layers = o.getJSONArray("layers").let { a -> List(a.length()) { layer(a.getJSONObject(it)) } },
                smoke = points.getJSONArray("smoke").map(::point),
                halos = points.getJSONArray("halo").map(::point),
                glows = points.getJSONArray("glow").map(::point),
            )
        }

        private fun layer(o: JSONObject): SceneLayer {
            val depth = o.getJSONArray("depth")
            return SceneLayer(
                name = o.getString("name"),
                box = rect(o.getJSONArray("box")),
                lightBox = o.optJSONArray("light")?.let(::rect),
                depthTop = depth.float(0),
                depthBottom = depth.float(1),
                move = when (o.optString("move")) {
                    "water" -> LayerMove.WATER
                    "sway" -> LayerMove.SWAY
                    else -> LayerMove.STILL
                },
            )
        }

        private fun point(a: JSONArray) = ScenePoint(
            a.float(0), a.float(1), a.getInt(2), a.float(3),
            if (a.length() > 4) Color.parseColor(a.getString(4)) else Color.WHITE,
        )

        private fun rect(a: JSONArray) = RectF(a.float(0), a.float(1), a.float(2), a.float(3))
        private fun JSONArray.float(i: Int) = getDouble(i).toFloat()
        private fun <T> JSONArray.map(f: (JSONArray) -> T): List<T> = List(length()) { f(getJSONArray(it)) }
    }
}
