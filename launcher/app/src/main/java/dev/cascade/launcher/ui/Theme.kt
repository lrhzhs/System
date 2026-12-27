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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.FontStyle
import dev.cascade.launcher.data.IconLook
import dev.cascade.launcher.data.IconShape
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

    /**
     * Translucent "glass" surface for chips, cards and the Today card: lets the scene or
     * wallpaper glow through; on solid themes it is a soft lift from the background.
     */
    val glass: Color get() = when {
        shadowed -> lerp(Color(0xFF0B0E12), accent, 0.10f).copy(alpha = 0.44f)
        isLight -> Color.White.copy(alpha = 0.72f)
        else -> lerp(background, text, 0.075f)
    }

    /** Nearly opaque glass for popups that float above everything (menus, folder window). */
    val glassStrong: Color get() = when {
        shadowed -> lerp(Color(0xFF15181D), accent, 0.08f).copy(alpha = 0.94f)
        isLight -> Color.White
        else -> lerp(card, text, 0.04f)
    }

    /** Hairline edge around glass surfaces. */
    val hairline: Color get() = text.copy(alpha = if (shadowed) 0.16f else if (isLight) 0.10f else 0.09f)

    /** Soft shadow so labels stay readable on top of a wallpaper. */
    val shadow: Shadow? get() = if (shadowed) Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1.5f), 8f) else null
}

/**
 * With an animated [scene] the pages are transparent and the scene shows through. Scenes are
 * dark, so light themes (Sand, Wallpaper) use Graphite's colors on top of them.
 */
fun paletteFor(theme: AppTheme, scene: Scene, matchAccent: Boolean = false): Palette {
    if (scene == Scene.NONE) return paletteFor(theme)
    val base = paletteFor(if (theme == AppTheme.SAND || theme == AppTheme.WALLPAPER) AppTheme.GRAPHITE else theme)
    val accent = if (matchAccent) sceneAccent(scene) else null
    return base.copy(
        background = Color.Transparent,
        overlay = base.overlay,
        text = Color.White,
        shadowed = true,
        accent = accent ?: base.accent,
        onAccent = if (accent != null) Color(0xFF111318) else base.onAccent,
    )
}

/** A light accent taken from each landscape's own colours (all are dark scenes). */
fun sceneAccent(scene: Scene): Color? = when (scene) {
    Scene.NONE -> null
    Scene.LAKE -> Color(0xFFFFC79A)
    Scene.VILLAGE -> Color(0xFFFFD69B)
    Scene.MAGIC -> Color(0xFF8FE9DA)
    Scene.FOREST -> Color(0xFF9FDDB8)
    Scene.NIGHT -> Color(0xFFB8C6FF)
    Scene.OCEAN -> Color(0xFFFFB48C)
    Scene.AURORA -> Color(0xFF86F2C6)
    Scene.SNOW -> Color(0xFFC2DBFF)
    Scene.SAKURA -> Color(0xFFFFB5D0)
    Scene.DESERT -> Color(0xFFF6C47E)
    Scene.CITY -> Color(0xFFFFCF84)
    Scene.NEBULA -> Color(0xFFD3AEFF)
    Scene.AUTUMN -> Color(0xFFFFB06A)
    Scene.LAVENDER -> Color(0xFFCDB5FF)
    Scene.UNDERWATER -> Color(0xFF7EE6E2)
    Scene.CABIN -> Color(0xFFFFD08A)
    Scene.CAMPFIRE -> Color(0xFFFFB673)
    Scene.WINDOW -> Color(0xFFFFCB8E)
    Scene.LANTERNS -> Color(0xFFFFBE7A)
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
val LocalIconLook = staticCompositionLocalOf { IconLook(IconStyle.MONOCHROME) }

/** The icon colours that go with a palette. */
internal fun Palette.iconLook(style: IconStyle, shape: IconShape) = IconLook(style, shape, text.toArgb(), accent.toArgb())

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
    iconShape: IconShape = IconShape.SQUIRCLE,
    font: FontStyle = FontStyle.SYSTEM,
    textSize: TextSize = TextSize.NORMAL,
    sceneAccent: Boolean = true,
    content: @Composable () -> Unit,
) {
    val p = paletteFor(theme, scene, sceneAccent)
    val scheme = if (p.isLight) {
        lightColorScheme(primary = p.accent, onPrimary = p.onAccent, surface = p.card, surfaceContainer = p.card, onSurface = p.text)
    } else {
        darkColorScheme(primary = p.accent, onPrimary = p.onAccent, surface = p.card, surfaceContainer = p.card, onSurface = p.text)
    }
    val density = LocalDensity.current
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalIconLook provides p.iconLook(iconStyle, iconShape),
            LocalFont provides font.family,
            LocalDensity provides Density(density.density, density.fontScale * textSize.scale * font.scale),
            content = content,
        )
    }
}
