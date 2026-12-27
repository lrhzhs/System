package dev.cascade.launcher.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.ClockStyle
import dev.cascade.launcher.data.FontStyle
import dev.cascade.launcher.data.HomeGesture
import dev.cascade.launcher.data.HomeLayout
import dev.cascade.launcher.data.ICON_ORIGINAL
import dev.cascade.launcher.data.IconRenderer
import dev.cascade.launcher.data.IconShape
import dev.cascade.launcher.data.IconStyle
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.data.Look
import dev.cascade.launcher.data.MAX_OWN_LOOKS
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.TextSize
import dev.cascade.launcher.data.currentLook
import dev.cascade.launcher.data.deleteLook
import dev.cascade.launcher.data.isOwn
import dev.cascade.launcher.data.looks
import dev.cascade.launcher.data.renameApp
import dev.cascade.launcher.data.saveLook
import dev.cascade.launcher.data.setAppIcon
import dev.cascade.launcher.data.timeInWords
import dev.cascade.launcher.data.withLook
import dev.cascade.launcher.scene.SceneThumbnail
import java.time.Instant
import java.time.ZoneId
import java.util.Date

// ---- Looks: the whole phone with one tap -------------------------------------------------

@Composable
internal fun lookName(look: Look): String = when (look.id) {
    "cabin" -> stringResource(R.string.look_cabin)
    "campfire" -> stringResource(R.string.look_campfire)
    "rain" -> stringResource(R.string.look_rain)
    "lake" -> stringResource(R.string.scene_lake)
    "village" -> stringResource(R.string.scene_village)
    "magic" -> stringResource(R.string.scene_magic)
    "lanterns" -> stringResource(R.string.look_lanterns)
    "forest" -> stringResource(R.string.look_forest)
    "blossom" -> stringResource(R.string.look_blossom)
    "aurora" -> stringResource(R.string.look_aurora)
    "space" -> stringResource(R.string.look_space)
    "pure" -> stringResource(R.string.look_pure)
    "paper" -> stringResource(R.string.look_paper)
    else -> look.name
}

internal fun LazyListScope.looksItems(state: UiState, actions: LauncherActions, edits: LauncherEdits) {
    val s = state.settings
    val current = s.currentLook
    val samples = (state.favorites + state.apps).distinctBy { it.key }.take(4)
    // The user's own looks first.
    val rows = (s.ownLooks + s.looks.filterNot { it.isOwn }).chunked(2)
    if (current == null && s.ownLooks.size < MAX_OWN_LOOKS) {
        item(key = "save") {
            SheetGroup(stringResource(R.string.look_save_title)) {
                BodyText(stringResource(R.string.look_save_help))
                AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.look_save_hint)) { name ->
                    edits.change { it.saveLook(java.util.UUID.randomUUID().toString().take(8), name) }
                }
            }
        }
    }
    items(rows.size, key = { "looks$it" }) { r ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            rows[r].forEach { look ->
                LookCard(
                    look, samples, selected = look == current,
                    onDelete = if (look.isOwn) ({ edits.change { it.deleteLook(look.id) } }) else null,
                    modifier = Modifier.weight(1f),
                ) { edits.change { it.withLook(look) } }
            }
            if (rows[r].size == 1) Spacer(Modifier.weight(1f))
        }
    }
    item(key = "auto") {
        SheetGroup(stringResource(R.string.look_auto_title)) {
            SwitchRow(
                stringResource(R.string.look_auto), s.autoLooks, { on -> edits.change { it.copy(autoLooks = on, autoPhase = "") } },
                help = stringResource(R.string.look_auto_help),
            )
            if (s.autoLooks) {
                GroupDivider()
                OptionRow(stringResource(R.string.look_day)) {
                    s.looks.forEach { l -> Pill(lookName(l), selected = l.id == s.dayLook) { edits.change { it.copy(dayLook = l.id, autoPhase = "") } } }
                }
                GroupDivider()
                OptionRow(stringResource(R.string.look_evening)) {
                    s.looks.forEach { l -> Pill(lookName(l), selected = l.id == s.nightLook) { edits.change { it.copy(nightLook = l.id, autoPhase = "") } } }
                }
                GroupDivider()
                OptionRow(stringResource(R.string.look_evening_from)) {
                    (17..22).forEach { h -> Pill(formatMinuteOfDay(h * 60), selected = s.nightLookFrom == h * 60) { edits.change { it.copy(nightLookFrom = h * 60, autoPhase = "") } } }
                }
            }
        }
    }
    item(key = "phone") {
        SheetGroup(stringResource(R.string.whole_phone)) {
            BodyText(stringResource(R.string.whole_phone_help))
            Pill(stringResource(if (state.wallpaperActive) R.string.wallpaper_active else R.string.set_live_wallpaper), selected = !state.wallpaperActive, onClick = actions::setLiveWallpaper)
        }
    }
}

/** A small phone showing the look: background, clock, typeface and the user's own apps. */
@Composable
private fun LookCard(
    look: Look,
    apps: List<AppEntry>,
    selected: Boolean,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val name = lookName(look)
    val accent = Accent
    Column(modifier.semantics { contentDescription = name }, horizontalAlignment = Alignment.CenterHorizontally) {
        val shape = RoundedCornerShape(26.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.74f)
                .clip(shape)
                .clickable(onClick = onClick)
                .border(if (selected) 3.dp else 1.dp, if (selected) accent else Ink.copy(alpha = 0.16f), shape),
        ) {
            // Only what the preview needs from the look; sizes stay those of this page.
            val p = remember(look) { paletteFor(look.theme, look.scene, matchAccent = true) }
            CompositionLocalProvider(LocalPalette provides p, LocalFont provides look.font.family, LocalIconLook provides p.iconLook(look.icons, look.shape)) {
                if (look.scene != Scene.NONE) SceneThumbnail(look.scene, Modifier.fillMaxSize())
                else Box(Modifier.fillMaxSize().background(p.background))
                Column(Modifier.fillMaxSize().padding(start = 15.dp, end = 12.dp, top = 18.dp, bottom = 14.dp)) {
                    MiniClock(look.clock)
                    Spacer(Modifier.weight(1f))
                    val loader = LocalIconLoader.current
                    if (look.layout == HomeLayout.GRID) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            apps.forEach { AppIcon(it, 28.dp, loader) }
                        }
                    } else {
                        apps.take(3).forEach { app ->
                            Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(app, 23.dp, loader)
                                Spacer(Modifier.width(9.dp))
                                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Ink, fontSize = 13.sp, shadow = LabelShadow))
                            }
                        }
                    }
                }
            }
            if (selected) {
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(24.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = OnAccent, modifier = Modifier.size(16.dp))
                }
            } else if (onDelete != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(36.dp).clip(CircleShape).clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.remove), tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                }
            }
        }
        Text(
            name, Modifier.padding(top = 7.dp), maxLines = 1,
            style = TextStyle(color = if (selected) Ink else Dim, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
        )
    }
}

@Composable
private fun MiniClock(style: ClockStyle) {
    val now = LocalClock.current()
    val context = LocalContext.current
    val local = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
    val time = DateFormat.getTimeFormat(context).format(Date(now)).filter { it.isDigit() || it == ':' }
    when (style) {
        ClockStyle.ANALOG -> AnalogClock(local.hour, local.minute, 46.dp)
        ClockStyle.STACKED -> {
            val big = TextStyle(fontSize = 34.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, shadow = LabelShadow)
            Column {
                Text("%02d".format(shownHour(DateFormat.is24HourFormat(context), local.hour)), style = big.copy(color = Ink))
                Text("%02d".format(local.minute), Modifier.offset(y = (-7).dp), style = big.copy(color = Accent))
            }
        }
        ClockStyle.WORDS -> Text(
            timeInWords(local.hour, local.minute, stringResource(R.string.clock_words_language) == "de"),
            style = TextStyle(color = Ink, fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, shadow = LabelShadow),
        )
        ClockStyle.COMPACT -> Text(time, style = TextStyle(color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium, shadow = LabelShadow))
        ClockStyle.CLASSIC -> Text(time, style = TextStyle(color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp, shadow = LabelShadow))
    }
}

// ---- Appearance: the single parts ----------------------------------------------------------

internal fun LazyListScope.appearanceItems(state: UiState, edits: LauncherEdits) {
    val s = state.settings
    item {
        SheetGroup(stringResource(R.string.icons)) {
            val sample = (state.favorites + state.apps).firstOrNull()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ICON_STYLE_ORDER.forEach { style ->
                    Choice(stringResource(style.labelRes()), s.iconStyle == style, { edits.change { it.copy(iconStyle = style) } }) {
                        CompositionLocalProvider(LocalIconLook provides LocalPalette.current.iconLook(style, s.iconShape)) {
                            if (sample != null) AppIcon(sample, 46.dp, LocalIconLoader.current) else Spacer(Modifier.size(46.dp))
                        }
                    }
                }
            }
            GroupDivider()
            Text(stringResource(R.string.icon_shape), style = TextStyle(color = Ink, fontSize = 16.sp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconShape.entries.forEach { shape ->
                    Choice(null, s.iconShape == shape, { edits.change { it.copy(iconShape = shape) } }, stringResource(shape.labelRes())) {
                        val color = if (s.iconShape == shape) Accent else Ink.copy(alpha = 0.35f)
                        Canvas(Modifier.size(38.dp)) { drawPath(IconRenderer.shapePath(shape, size.width).asComposePath(), color) }
                    }
                }
            }
            BodyText(stringResource(R.string.icon_help))
        }
    }
    item {
        SheetGroup(stringResource(R.string.font)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FontStyle.entries.forEach { f ->
                    Choice(stringResource(f.labelRes()), s.font == f, { edits.change { it.copy(font = f) } }) {
                        Box(Modifier.size(width = 62.dp, height = 46.dp), contentAlignment = Alignment.Center) {
                            Text("Aa", style = TextStyle(color = Ink, fontSize = 28.sp, fontFamily = f.family))
                        }
                    }
                }
            }
            GroupDivider()
            OptionRow(stringResource(R.string.text_size)) {
                TextSize.entries.forEach { size -> Pill(stringResource(size.labelRes()), selected = s.textSize == size) { edits.change { it.copy(textSize = size) } } }
            }
        }
    }
    item {
        SheetGroup(stringResource(R.string.home_page)) {
            OptionRow(stringResource(R.string.clock)) {
                ClockStyle.entries.forEach { c -> Pill(stringResource(c.labelRes()), selected = s.clockStyle == c) { edits.change { it.copy(clockStyle = c) } } }
            }
            GroupDivider()
            OptionRow(stringResource(R.string.layout_favorites)) {
                HomeLayout.entries.forEach { l -> Pill(stringResource(l.labelRes()), selected = s.homeLayout == l) { edits.change { it.copy(homeLayout = l) } } }
            }
            GroupDivider()
            OptionRow(stringResource(R.string.gesture_down)) { GesturePills(s.swipeDown) { g -> edits.change { it.copy(swipeDown = g) } } }
            GroupDivider()
            OptionRow(stringResource(R.string.gesture_double)) { GesturePills(s.doubleTap) { g -> edits.change { it.copy(doubleTap = g) } } }
            GroupDivider()
            OptionRow(stringResource(R.string.rail_side)) {
                Pill(stringResource(R.string.rail_right), selected = !s.railLeft) { edits.setRailLeft(false) }
                Pill(stringResource(R.string.rail_left), selected = s.railLeft) { edits.setRailLeft(true) }
            }
            GroupDivider()
            OptionRow(stringResource(R.string.rail_where)) {
                Pill(stringResource(R.string.rail_on_home), selected = s.railOnHome) { edits.change { it.copy(railOnHome = true) } }
                Pill(stringResource(R.string.rail_only_list), selected = !s.railOnHome) { edits.change { it.copy(railOnHome = false) } }
            }
        }
    }
    item { SheetGroup(stringResource(R.string.theme)) { ThemePicker(s.theme) { t -> edits.change { it.copy(theme = t) } } } }
}

@Composable
private fun GesturePills(current: HomeGesture, onPick: (HomeGesture) -> Unit) {
    HomeGesture.entries.forEach { g -> Pill(stringResource(g.labelRes()), selected = current == g) { onPick(g) } }
}

/** A picture to tap, with a frame when chosen. */
@Composable
private fun Choice(label: String?, selected: Boolean, onClick: () -> Unit, description: String? = label, picture: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .clip(shape)
            .background(if (selected) Ink.copy(alpha = 0.09f) else Color.Transparent)
            .border(1.5.dp, if (selected) Accent.copy(alpha = 0.8f) else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .semantics { if (description != null) contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        picture()
        if (label != null) Text(label, Modifier.padding(top = 7.dp), maxLines = 1, style = TextStyle(color = if (selected) Ink else Dim, fontSize = 12.sp))
    }
}

private val ICON_STYLE_ORDER = listOf(
    IconStyle.THEMED, IconStyle.DARK, IconStyle.GLASS, IconStyle.PASTEL, IconStyle.MONOCHROME, IconStyle.COLOR, IconStyle.NONE,
)

// ---- one app: own name and icon --------------------------------------------------------------

private val EMOJI = listOf("💬", "📞", "📷", "🎵", "🗺️", "📚", "🌿", "🏡", "☕", "🐸", "🎮", "🛒", "💪", "💶", "✈️", "⭐")

@Composable
internal fun AppEditScreen(app: AppEntry, settings: LauncherSettings, edits: LauncherEdits, onClose: () -> Unit) {
    FullScreenOverlay(title = stringResource(R.string.customize_title), onClose = onClose) {
        LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AppIcon(app, 92.dp, LocalIconLoader.current)
                    Text(app.label, Modifier.padding(top = 12.dp), style = TextStyle(color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Medium))
                }
            }
            item {
                SheetGroup(stringResource(R.string.customize_name)) {
                    AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.customize_name_hint)) { name -> edits.change { it.renameApp(app.key, name) } }
                    if (app.key in settings.appNames) Pill(stringResource(R.string.customize_name_reset)) { edits.change { it.renameApp(app.key, "") } }
                }
            }
            item {
                SheetGroup(stringResource(R.string.customize_icon)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(stringResource(R.string.icon_from_look), selected = app.customIcon == null) { edits.change { it.setAppIcon(app.key, null) } }
                        Pill(stringResource(R.string.icon_original), selected = app.customIcon == ICON_ORIGINAL) { edits.change { it.setAppIcon(app.key, ICON_ORIGINAL) } }
                    }
                    GroupDivider()
                    Text("Emoji", style = TextStyle(color = Ink, fontSize = 16.sp))
                    EMOJI.chunked(8).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { e ->
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape)
                                        .background(if (app.customIcon == e) Accent.copy(alpha = 0.35f) else Color.Transparent)
                                        .clickable { edits.change { it.setAppIcon(app.key, e) } },
                                    contentAlignment = Alignment.Center,
                                ) { Text(e, style = TextStyle(fontSize = 22.sp)) }
                            }
                        }
                    }
                    AddGoalField(GoalMarker.IMPORTANT, stringResource(R.string.customize_emoji_hint)) { text ->
                        // Up to two symbols; an emoji can be made of several characters.
                        firstSymbols(text, 2)?.let { e -> edits.change { it.setAppIcon(app.key, e) } }
                    }
                }
            }
        }
    }
}

/** The first [count] visible characters, never cutting an emoji in half. */
internal fun firstSymbols(text: String, count: Int): String? {
    val it = java.text.BreakIterator.getCharacterInstance().apply { setText(text.trim()) }
    var end = 0
    repeat(count) { _ -> it.next().takeIf { n -> n != java.text.BreakIterator.DONE }?.let { n -> end = n } }
    return text.trim().take(end).ifBlank { null }
}

// ---- set-up: from an app to the theme of the phone ---------------------------------------------

private class SetupStep(val title: Int, val help: Int, val action: Int, val done: Boolean, val optional: Boolean, val onClick: () -> Unit)

@Composable
internal fun SetupScreen(state: UiState, actions: LauncherActions, edits: LauncherEdits, onLooks: () -> Unit, onClose: () -> Unit) {
    val steps = listOfNotNull(
        SetupStep(R.string.setup_home, R.string.setup_home_help, R.string.setup_home_action, state.isDefaultHome, false, actions::requestDefaultHome),
        SetupStep(R.string.setup_look, R.string.setup_look_help, R.string.setup_look_action, state.settings.currentLook != null, false, onLooks),
        SetupStep(R.string.setup_wallpaper, R.string.setup_wallpaper_help, R.string.setup_wallpaper_action, state.wallpaperActive, false, actions::setLiveWallpaper),
        SetupStep(R.string.setup_dots, R.string.setup_dots_help, R.string.allow, state.notificationAccess, true, actions::openNotificationAccess)
            .takeIf { state.hasNotificationFilter },
        SetupStep(R.string.setup_usage, R.string.setup_usage_help, R.string.allow, state.usageAccess, true, actions::openUsageAccess),
    )
    FullScreenOverlay(title = stringResource(R.string.setup_title), onClose = onClose) {
        LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
            item { BodyText(stringResource(R.string.setup_intro), Modifier.padding(start = 24.dp, end = 24.dp, bottom = 18.dp)) }
            items(steps.size) { i ->
                val step = steps[i]
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp).glass(RoundedCornerShape(24.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(if (step.done) Accent else Ink.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (step.done) Icon(Icons.Default.Check, contentDescription = null, tint = OnAccent, modifier = Modifier.size(20.dp))
                        else Text("${i + 1}", style = TextStyle(color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(
                            stringResource(step.title) + if (step.optional) "  ·  " + stringResource(R.string.setup_optional) else "",
                            style = TextStyle(color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                        )
                        Text(stringResource(step.help), Modifier.padding(top = 2.dp), style = TextStyle(color = Dim, fontSize = 13.sp, lineHeight = 18.sp))
                    }
                    if (!step.done) Pill(stringResource(step.action), selected = !step.optional, onClick = step.onClick)
                }
            }
            item { BodyText(stringResource(R.string.setup_limits), Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) }
        }
    }
}

/** On home until Cascade is home app and wallpaper, or until it is closed. */
@Composable
internal fun SetupCard(state: UiState, onOpen: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().glass(RoundedCornerShape(28.dp)).clickable(onClick = onOpen).padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.setup_card), style = TextStyle(color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
            Text(
                stringResource(if (!state.isDefaultHome) R.string.setup_card_home else R.string.setup_card_wallpaper),
                Modifier.padding(top = 2.dp), style = TextStyle(color = Dim, fontSize = 13.sp, lineHeight = 18.sp),
            )
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onHide), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close), tint = Dim, modifier = Modifier.size(18.dp))
        }
    }
}

// ---- names ---------------------------------------------------------------------------------------

internal fun IconStyle.labelRes() = when (this) {
    IconStyle.MONOCHROME -> R.string.icons_mono
    IconStyle.COLOR -> R.string.icons_color
    IconStyle.NONE -> R.string.icons_none
    IconStyle.THEMED -> R.string.icons_themed
    IconStyle.DARK -> R.string.icons_dark
    IconStyle.GLASS -> R.string.icons_glass
    IconStyle.PASTEL -> R.string.icons_pastel
}

private fun IconShape.labelRes() = when (this) {
    IconShape.SQUIRCLE -> R.string.shape_squircle
    IconShape.CIRCLE -> R.string.shape_circle
    IconShape.ROUNDED -> R.string.shape_rounded
    IconShape.LEAF -> R.string.shape_leaf
    IconShape.HEXAGON -> R.string.shape_hexagon
}

internal fun FontStyle.labelRes() = when (this) {
    FontStyle.SYSTEM -> R.string.font_system
    FontStyle.ROUNDED -> R.string.font_rounded
    FontStyle.SERIF -> R.string.font_serif
    FontStyle.MODERN -> R.string.font_modern
    FontStyle.HAND -> R.string.font_hand
}

private fun ClockStyle.labelRes() = when (this) {
    ClockStyle.CLASSIC -> R.string.clock_classic
    ClockStyle.STACKED -> R.string.clock_stacked
    ClockStyle.ANALOG -> R.string.clock_analog
    ClockStyle.WORDS -> R.string.clock_words
    ClockStyle.COMPACT -> R.string.clock_compact
}

private fun HomeLayout.labelRes() = when (this) {
    HomeLayout.LIST -> R.string.layout_list
    HomeLayout.GRID -> R.string.layout_grid
}

private fun HomeGesture.labelRes() = when (this) {
    HomeGesture.NONE -> R.string.gesture_none
    HomeGesture.NOTIFICATIONS -> R.string.gesture_notifications
    HomeGesture.SEARCH -> R.string.gesture_search
    HomeGesture.TASKS -> R.string.gesture_tasks
    HomeGesture.NEXT_LOOK -> R.string.gesture_look
}
