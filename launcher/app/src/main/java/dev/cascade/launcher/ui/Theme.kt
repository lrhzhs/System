package dev.cascade.launcher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.IconStyle
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.TextSize

/** All colors a screen needs; one per [AppTheme]. */
data class Palette(
    /** Behind the pages (translucent for the wallpaper theme). */
    val background: Color,
    /** Solid background for full-screen layers (settings, summary, ...). */
    val overlay: Color,
    /** Popups and cards. */
    val card: Color,
    /** Main text and monochrome icons. */
    val text: Color,
    /** Selected pills, highlights. */
    val accent: Color,
    val onAccent: Color,
    val isLight: Boolean = false,
    val showWallpaper: Boolean = false,
    /** Labels sit on a picture (wallpaper or animated scene) and need a shadow. */
    val shadowed: Boolean = showWallpaper,
) {
    val dim: Color get() = text.copy(alpha = 0.6f)

    /** Soft shadow so labels stay readable on top of a wallpaper. */
    val shadow: Shadow? get() = if (shadowed) Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1.5f), 8f) else null
}

/**
 * With an animated [scene] the pages are transparent and the scene shows through. Scenes are
 * dark, so light themes (Sand, Wallpaper) use Graphite's colors on top of them.
 */
fun paletteFor(theme: AppTheme, scene: Scene): Palette {
    if (scene == Scene.NONE) return paletteFor(theme)
    val base = paletteFor(if (theme == AppTheme.SAND || theme == AppTheme.WALLPAPER) AppTheme.GRAPHITE else theme)
    return base.copy(
        background = Color.Transparent,
        overlay = base.overlay,
        text = Color.White,
        shadowed = true,
    )
}

fun paletteFor(theme: AppTheme): Palette = when (theme) {
    AppTheme.AMOLED -> Palette(
        background = Color.Black, overlay = Color.Black, card = Color(0xFF121416),
        text = Color.White, accent = Color.White, onAccent = Color.Black,
    )
    AppTheme.GRAPHITE -> Palette(
        background = Color(0xFF1B1D20), overlay = Color(0xFF1B1D20), card = Color(0xFF26292D),
        text = Color(0xFFECEDEF), accent = Color(0xFFA8C7FA), onAccent = Color(0xFF0B1D36),
    )
    AppTheme.MIDNIGHT -> Palette(
        background = Color(0xFF0A1022), overlay = Color(0xFF0A1022), card = Color(0xFF141C33),
        text = Color(0xFFE6EBF5), accent = Color(0xFF8AB4F8), onAccent = Color(0xFF08142E),
    )
    AppTheme.FOREST -> Palette(
        background = Color(0xFF0C1712), overlay = Color(0xFF0C1712), card = Color(0xFF15241C),
        text = Color(0xFFE3EEE6), accent = Color(0xFF8FD5A6), onAccent = Color(0xFF06210F),
    )
    AppTheme.SAND -> Palette(
        background = Color(0xFFF3EEE4), overlay = Color(0xFFF3EEE4), card = Color(0xFFFFFFFF),
        text = Color(0xFF1E1B16), accent = Color(0xFF6B4F2A), onAccent = Color.White, isLight = true,
    )
    AppTheme.WALLPAPER -> Palette(
        background = Color.Black.copy(alpha = 0.40f), overlay = Color(0xF20F1113), card = Color(0xF21C1F22),
        text = Color.White, accent = Color.White, onAccent = Color.Black, showWallpaper = true,
    )
}

val LocalPalette = staticCompositionLocalOf { paletteFor(AppTheme.AMOLED) }
val LocalIconStyle = staticCompositionLocalOf { IconStyle.MONOCHROME }

val Ink: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text
val Dim: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.dim
val Paper: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.background
val OverlayColor: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.overlay
val CardColor: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.card
val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onAccent
val LabelShadow: Shadow? @Composable @ReadOnlyComposable get() = LocalPalette.current.shadow

@Composable
fun CascadeTheme(
    theme: AppTheme = AppTheme.AMOLED,
    scene: Scene = Scene.NONE,
    iconStyle: IconStyle = IconStyle.MONOCHROME,
    textSize: TextSize = TextSize.NORMAL,
    content: @Composable () -> Unit,
) {
    val p = paletteFor(theme, scene)
    val scheme = if (p.isLight) {
        lightColorScheme(primary = p.accent, onPrimary = p.onAccent, surface = p.card, surfaceContainer = p.card, onSurface = p.text)
    } else {
        darkColorScheme(primary = p.accent, onPrimary = p.onAccent, surface = p.card, surfaceContainer = p.card, onSurface = p.text)
    }
    val density = LocalDensity.current
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalIconStyle provides iconStyle,
            LocalDensity provides Density(density.density, density.fontScale * textSize.scale),
            content = content,
        )
    }
}
