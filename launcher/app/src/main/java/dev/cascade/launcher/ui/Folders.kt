package dev.cascade.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.Folder
import dev.cascade.launcher.data.IconStyle

/** An app icon in the current icon style; with "no icons" a soft circle with the first letter. */
@Composable
internal fun AppIcon(app: AppEntry, size: Dp, loadIcon: IconLoader, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val style = LocalIconStyle.current
    val tint = Ink.toArgb()
    if (style == IconStyle.NONE) {
        Box(
            modifier.size(size).clip(CircleShape).background(Ink.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(app.letter, style = TextStyle(color = Ink, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Medium))
        }
        return
    }
    val peek = LocalIconPeek.current
    val icon by produceState(remember(app.key, px, style, tint) { peek(app, px, style, tint) }, app.key, px, style, tint) {
        value = loadIcon(app, px, style, tint)
    }
    val bmp = icon
    if (bmp != null) Image(bitmap = bmp, contentDescription = null, modifier = modifier.size(size)) else Spacer(modifier.size(size))
}

/** Folder on the home screen: a soft square with up to four mini icons, then the name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderRow(
    folder: Folder,
    apps: List<AppEntry>,
    loadIcon: IconLoader,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onDissolve: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "press")
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0.1f, 0.5f) }
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onOpen,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    },
                )
                .padding(start = 24.dp, end = 48.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FolderTile(apps, loadIcon, 44.dp)
            Spacer(Modifier.width(16.dp))
            Text(
                folder.name.ifBlank { stringResource(R.string.folder_default_name) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Ink, fontSize = 26.sp, shadow = LabelShadow),
            )
            Spacer(Modifier.width(10.dp))
            Text("${apps.size}", style = TextStyle(color = Dim, fontSize = 14.sp, shadow = LabelShadow))
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.folder_edit)) }, onClick = { menuOpen = false; onEdit() })
            onMoveUp?.let { DropdownMenuItem(text = { Text(stringResource(R.string.menu_move_up)) }, onClick = { menuOpen = false; it() }) }
            onMoveDown?.let { DropdownMenuItem(text = { Text(stringResource(R.string.menu_move_down)) }, onClick = { menuOpen = false; it() }) }
            DropdownMenuItem(text = { Text(stringResource(R.string.folder_dissolve)) }, onClick = { menuOpen = false; onDissolve() })
        }
    }
}

/** 2×2 preview of a folder's first apps on a rounded tile. */
@Composable
internal fun FolderTile(apps: List<AppEntry>, loadIcon: IconLoader, size: Dp) {
    val cell = size * 0.36f
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(Ink.copy(alpha = if (LocalPalette.current.shadowed) 0.18f else 0.10f))
            .border(1.dp, Ink.copy(alpha = 0.12f), RoundedCornerShape(size * 0.3f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(size * 0.06f)) {
            apps.take(4).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(size * 0.06f)) {
                    pair.forEach { AppIcon(it, cell, loadIcon) }
                    if (pair.size == 1) Spacer(Modifier.size(cell))
                }
            }
        }
    }
}

/**
 * The opened folder: a card that grows out of the middle of the screen with the apps in a
 * grid. Tap outside or Back to close.
 */
@Composable
internal fun FolderPopup(
    folder: Folder,
    apps: List<AppEntry>,
    loadIcon: IconLoader,
    onLaunch: (AppEntry) -> Unit,
    onEdit: () -> Unit,
    onClose: () -> Unit,
) {
    // Screenshots/previews show the finished state.
    val still = androidx.compose.ui.platform.LocalInspectionMode.current
    val grow = remember { Animatable(if (still) 1f else 0.85f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .systemBarsPadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = grow.value; scaleY = grow.value }
                .clip(RoundedCornerShape(32.dp))
                .background(CardColor)
                .border(1.dp, Ink.copy(alpha = 0.08f), RoundedCornerShape(32.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    folder.name.ifBlank { stringResource(R.string.folder_default_name) },
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Medium),
                )
                Pill(stringResource(R.string.folder_edit), onClick = onEdit)
            }
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                apps.chunked(GRID_COLUMNS).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { app ->
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onLaunch(app) }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AppIcon(app, 52.dp, loadIcon)
                                Text(
                                    app.label,
                                    modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    style = TextStyle(color = Ink, fontSize = 12.sp),
                                )
                            }
                        }
                        repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (apps.isEmpty()) BodyText(stringResource(R.string.folder_empty))
            }
        }
    }
}

private const val GRID_COLUMNS = 4

/**
 * Create or edit a folder: a name and the apps in it (ticked ones first). Saving with no
 * app removes the folder.
 */
@Composable
internal fun FolderEditScreen(
    folder: Folder?,
    initialApp: String?,
    allApps: List<AppEntry>,
    loadIcon: IconLoader,
    onSave: (name: String, apps: List<String>) -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    var name by remember { mutableStateOf(folder?.name.orEmpty()) }
    var selected by remember { mutableStateOf(folder?.apps ?: listOfNotNull(initialApp)) }
    // Order fixed when the screen opens, so rows don't jump while ticking.
    val ordered = remember { allApps.sortedBy { if (it.key in selected) 0 else 1 } }
    FullScreenOverlay(
        title = stringResource(if (folder == null) R.string.folder_new else R.string.folder_edit),
        onClose = onClose,
    ) {
        Box(
            Modifier
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Ink.copy(alpha = 0.08f))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (name.isEmpty()) Text(stringResource(R.string.folder_name_hint), style = TextStyle(color = Dim, fontSize = 18.sp))
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                singleLine = true,
                textStyle = TextStyle(color = Ink, fontSize = 18.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            stringResource(R.string.folder_selected, selected.size),
            modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp),
            style = TextStyle(color = Dim, fontSize = 13.sp),
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(ordered, key = { it.key }) { app ->
                val checked = app.key in selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { selected = if (checked) selected - app.key else selected + app.key }
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(app, 32.dp, loadIcon)
                    Spacer(Modifier.width(14.dp))
                    Text(app.label, modifier = Modifier.weight(1f), maxLines = 1, style = TextStyle(color = Ink, fontSize = 17.sp))
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(if (checked) Accent else Color.Transparent)
                            .border(1.5.dp, if (checked) Accent else Ink.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (checked) Text("✓", style = TextStyle(color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            onDelete?.let { Pill(stringResource(R.string.folder_dissolve), onClick = it) }
            Pill(
                stringResource(R.string.save),
                selected = true,
                enabled = selected.isNotEmpty(),
                onClick = { onSave(name, selected) },
            )
        }
    }
}
