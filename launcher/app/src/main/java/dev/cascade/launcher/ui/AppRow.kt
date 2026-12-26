package dev.cascade.launcher.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.AppShortcut
import dev.cascade.launcher.data.IconLook
import dev.cascade.launcher.data.IconStyle

/** Icon size in the app list. */
internal val ROW_ICON = 36.dp

/** Loads an app icon: (app, size in px, how to draw it). */
typealias IconLoader = suspend (AppEntry, Int, IconLook) -> ImageBitmap?

/** Everything the long-press menu can do. Null entries are not shown. */
class AppMenu(
    val isFavorite: Boolean,
    val isHidden: Boolean,
    val onToggleFavorite: () -> Unit,
    val onMoveUp: (() -> Unit)?,
    val onMoveDown: (() -> Unit)?,
    val onToggleHidden: () -> Unit,
    val onAppInfo: () -> Unit,
    val onUninstall: (() -> Unit)?,
    val isMindful: Boolean = false,
    val onToggleMindful: (() -> Unit)? = null,
    /** Existing folders this app can go into: (id, name). */
    val folders: List<Pair<String, String>> = emptyList(),
    /** Put the app into a folder; null = a new folder. */
    val onAddToFolder: ((String?) -> Unit)? = null,
    /** Opens screen time for this app to set a daily limit. */
    val onSetLimit: (() -> Unit)? = null,
    /** Small text next to the name, e.g. "12 min left". */
    val note: String? = null,
    val noteWarning: Boolean = false,
    /** A notification is waiting. */
    val dot: Boolean = false,
    /** Own name and icon. */
    val onCustomize: (() -> Unit)? = null,
    val shortcuts: suspend () -> List<AppShortcut> = { emptyList() },
    val onShortcut: (AppShortcut) -> Unit = {},
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppRow(
    app: AppEntry,
    large: Boolean,
    loadIcon: IconLoader,
    onClick: () -> Unit,
    menu: AppMenu,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var menuOpen by rememberMenuOpen()
    val iconSize = if (large) 44.dp else ROW_ICON
    val iconPx = with(LocalDensity.current) { iconSize.roundToPx() }
    val look = LocalIconLook.current
    val peek = LocalIconPeek.current
    val icon by produceState(remember(app, iconPx, look) { peek(app, iconPx, look) }, app, iconPx, look) {
        value = loadIcon(app, iconPx, look)
    }

    // Rows sink in a little under the finger; feels more alive than a flat ripple.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, Motion.press, label = "press")

    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.1f, 0.5f)
                }
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    },
                )
                .padding(start = 24.dp, end = 48.dp, top = if (large) 10.dp else 8.dp, bottom = if (large) 10.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (look.style != IconStyle.NONE) {
                val bmp = icon
                if (bmp != null) {
                    Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(iconSize))
                } else {
                    Spacer(Modifier.size(iconSize))
                }
                Spacer(Modifier.width(16.dp))
            }
            Text(
                text = app.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Ink,
                    fontSize = if (large) 26.sp else 20.sp,
                    fontWeight = if (large) FontWeight.Normal else FontWeight.Light,
                    shadow = LabelShadow,
                ),
            )
            NotificationDot(menu.dot)
            menu.note?.let { note ->
                Spacer(Modifier.width(10.dp))
                Text(
                    text = note,
                    maxLines = 1,
                    style = TextStyle(
                        color = if (menu.noteWarning) Color(0xFFFF8A80) else Ink.copy(alpha = 0.55f),
                        fontSize = 12.sp,
                        shadow = LabelShadow,
                    ),
                )
            }
            if (app.isWorkProfile) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.work_badge),
                    style = TextStyle(color = Ink.copy(alpha = 0.6f), fontSize = 12.sp, shadow = LabelShadow),
                )
            }
        }

        AppMenuPopup(app, menu, menuOpen) { menuOpen = false }
    }
}

/** The long-press menu of an app: its own shortcuts first, then what Cascade can do with it. */
@Composable
internal fun AppMenuPopup(app: AppEntry, menu: AppMenu, open: Boolean, onDismiss: () -> Unit) {
    // Asked for only when the menu opens; most apps answer within a frame or two.
    val shortcuts by produceState(emptyList<AppShortcut>(), app, open) { if (open) value = menu.shortcuts() }
    GlassMenu(expanded = open, onDismiss = onDismiss) {
        shortcuts.forEach { s ->
            GlassMenuItem(s.label, Icons.Default.PlayArrow) { onDismiss(); menu.onShortcut(s) }
        }
        MenuItem(
            if (menu.isFavorite) R.string.menu_remove_favorite else R.string.menu_add_favorite,
            if (menu.isFavorite) Icons.Default.FavoriteBorder else Icons.Default.Favorite,
        ) { onDismiss(); menu.onToggleFavorite() }
        menu.onCustomize?.let { MenuItem(R.string.menu_customize, Icons.Default.Edit) { onDismiss(); it() } }
        menu.onMoveUp?.let { MenuItem(R.string.menu_move_up, Icons.Default.KeyboardArrowUp) { onDismiss(); it() } }
        menu.onMoveDown?.let { MenuItem(R.string.menu_move_down, Icons.Default.KeyboardArrowDown) { onDismiss(); it() } }
        menu.onAddToFolder?.let { add ->
            menu.folders.take(4).forEach { (id, name) ->
                GlassMenuItem(
                    stringResource(R.string.menu_add_to_folder, name.ifBlank { stringResource(R.string.folder_default_name) }),
                    Icons.AutoMirrored.Filled.List,
                ) { onDismiss(); add(id) }
            }
            MenuItem(R.string.menu_new_folder, Icons.Default.Add) { onDismiss(); add(null) }
        }
        menu.onToggleMindful?.let {
            MenuItem(if (menu.isMindful) R.string.menu_mindful_off else R.string.menu_mindful_on, Icons.Default.Face) { onDismiss(); it() }
        }
        menu.onSetLimit?.let { MenuItem(R.string.menu_set_limit, Icons.Default.DateRange) { onDismiss(); it() } }
        MenuItem(if (menu.isHidden) R.string.menu_unhide else R.string.menu_hide, Icons.Default.Lock) { onDismiss(); menu.onToggleHidden() }
        MenuItem(R.string.menu_app_info, Icons.Default.Info) { onDismiss(); menu.onAppInfo() }
        menu.onUninstall?.let { MenuItem(R.string.menu_uninstall, Icons.Default.Delete, danger = true) { onDismiss(); it() } }
    }
}

@Composable
private fun MenuItem(label: Int, icon: ImageVector, danger: Boolean = false, onClick: () -> Unit) {
    GlassMenuItem(stringResource(label), icon, danger, onClick)
}

/** Small dot in the accent color behind an app's name: something new is waiting. */
@Composable
internal fun NotificationDot(visible: Boolean) {
    androidx.compose.animation.AnimatedVisibility(
        visible,
        enter = androidx.compose.animation.scaleIn(Motion.grow) + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut(),
    ) {
        val accent = Accent
        val description = stringResource(R.string.dots_new)
        Spacer(
            Modifier
                .padding(start = 10.dp)
                .size(9.dp)
                .drawBehind {
                    drawCircle(accent.copy(alpha = 0.28f), size.minDimension * 0.95f)
                    drawCircle(accent)
                }
                .semantics { contentDescription = description },
        )
    }
}
