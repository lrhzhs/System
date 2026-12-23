package dev.cascade.launcher.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.IconLook

/** Synchronous look-up of an already-decoded icon (no loading). */
typealias IconPeek = (AppEntry, Int, IconLook) -> ImageBitmap?

/**
 * Lets icons that scroll into view start with their cached bitmap on the very first frame,
 * instead of an empty frame while the loader runs. Defaults to "nothing cached" (previews).
 */
val LocalIconPeek = staticCompositionLocalOf<IconPeek> { { _, _, _ -> null } }

/** The icon loader for screens deep inside a window (previews of looks, app settings). */
val LocalIconLoader = staticCompositionLocalOf<IconLoader> { { _, _, _ -> null } }
