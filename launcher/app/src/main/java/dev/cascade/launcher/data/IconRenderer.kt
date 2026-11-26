package dev.cascade.launcher.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build

/**
 * Draws app icons in a single color.
 *
 * - Android 13+ apps that ship a monochrome layer (the one used for "themed icons") get that
 *   glyph, tinted [color], on a transparent background.
 * - Everything else falls back to a desaturated (grey) version of the normal icon.
 */
internal object IconRenderer {

    fun monochrome(icon: Drawable, sizePx: Int, color: Int = Color.WHITE): Bitmap =
        render(monochromeLayer(icon), icon, sizePx, color)

    /** The app's themed-icon glyph, if it ships one (Android 13+). */
    private fun monochromeLayer(icon: Drawable): Drawable? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && icon is AdaptiveIconDrawable) {
            icon.monochrome
        } else {
            null
        }

    /** Draws [glyph] tinted [color] if present, else a grey version of [icon]. */
    fun render(glyph: Drawable?, icon: Drawable, sizePx: Int, color: Int = Color.WHITE): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (glyph != null) {
            val d = glyph.mutate()
            // Adaptive icon layers are 108dp, of which the middle 72dp is visible: they extend
            // 25% past the icon bounds on every side.
            val inset = sizePx / 4
            d.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
            d.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            d.draw(canvas)
        } else {
            val d = icon.mutate()
            d.setBounds(0, 0, sizePx, sizePx)
            d.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            d.alpha = 220
            d.draw(canvas)
        }
        return bitmap
    }
}
