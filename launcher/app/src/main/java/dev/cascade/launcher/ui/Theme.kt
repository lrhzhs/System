package dev.cascade.launcher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow

private val Scheme = darkColorScheme(
    primary = Color(0xFF9CCBE8),
    surface = Color(0xFF15191C),
    surfaceContainer = Color(0xFF1C2226),
    onSurface = Color(0xFFE8ECEF),
)

/** Soft shadow so white labels stay readable on bright wallpapers. */
val LabelShadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1.5f), 8f)

@Composable
fun CascadeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
