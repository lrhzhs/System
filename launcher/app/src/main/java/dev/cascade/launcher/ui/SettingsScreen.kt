package dev.cascade.launcher.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.NotificationMode
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.TextSize
import dev.cascade.launcher.data.currentLook
import dev.cascade.launcher.perf.PerfMonitor
import dev.cascade.launcher.scene.SceneThumbnail

@Composable
internal fun SettingsScreen(
    state: UiState,
    actions: LauncherActions,
    edits: LauncherEdits,
    widgets: WidgetController,
    onChangeQuick: () -> Unit,
    onPickTodayWidget: () -> Unit,
    onOpenUsage: () -> Unit,
    onClose: () -> Unit,
    initialPage: SettingsPage? = null,
    onOpenReview: () -> Unit = {},
    onOpenSetup: () -> Unit = {},
) {
    // One row per app package in the personal profile (hidden apps only while unlocked).
    val apps = remember(state.apps, state.hiddenApps) {
        (state.apps + state.hiddenApps)
            .filter { !it.isWorkProfile }
            .distinctBy { it.component.packageName }
            .sortedBy { it.searchKey }
    }
    var page by remember { mutableStateOf(initialPage) }
    FullScreenOverlay(
        title = stringResource(page?.titleRes ?: R.string.settings),
        onClose = onClose,
        onBack = if (page != null) ({ page = null }) else null,
    ) {
        if (page != null) OptionalBackHandler { page = null }
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState != null
                (slideInHorizontally(tween(260)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(200)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(150)))
            },
            label = "settingsPage",
        ) { p ->
            when (p) {
                null -> SettingsHome(state, widgets, onOpenSetup) { page = it }
                else -> LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
                    when (p) {
                        SettingsPage.LOOKS -> looksItems(state, actions, edits)
                        SettingsPage.APPEARANCE -> appearanceItems(state, edits)
                        SettingsPage.BACKGROUND -> backgroundItems(state, actions, edits)
                        SettingsPage.PRODUCTIVITY -> productivityItems(state, actions, edits, widgets, onPickTodayWidget, onOpenUsage, onOpenReview)
                        SettingsPage.NOTIFICATIONS -> notificationItems(state, apps, actions, edits)
                        SettingsPage.WIDGETS -> widgetItems(state, widgets, onChangeQuick)
                        SettingsPage.ABOUT -> aboutItems(state, actions)
                    }
                }
            }
        }
    }
}

/** The pages of the settings; the start page shows one card per page. */
enum class SettingsPage(val titleRes: Int, val icon: ImageVector, val tone: Color) {
    LOOKS(R.string.settings_looks, Icons.Default.Star, Color(0xFFD9708A)),
    APPEARANCE(R.string.settings_appearance, Icons.Default.Create, Color(0xFF8E7BE0)),
    BACKGROUND(R.string.settings_background, Icons.Default.Home, Color(0xFF3E9C8F)),
    PRODUCTIVITY(R.string.settings_productivity, Icons.Default.CheckCircle, Color(0xFF55A868)),
    NOTIFICATIONS(R.string.settings_notifications, Icons.Default.Notifications, Color(0xFFD98A4B)),
    WIDGETS(R.string.settings_widgets, Icons.Default.List, Color(0xFF4F86D9)),
    ABOUT(R.string.about, Icons.Default.Info, Color(0xFF7C8794)),
}

/** BackHandler that is skipped where there is no back dispatcher (screenshot tests). */
@Composable
private fun OptionalBackHandler(onBack: () -> Unit) {
    if (androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) {
        androidx.activity.compose.BackHandler(onBack = onBack)
    }
}

@Composable
private fun SettingsHome(state: UiState, widgets: WidgetController, onOpenSetup: () -> Unit, onOpen: (SettingsPage) -> Unit) {
    val s = state.settings
    val summary: @Composable (SettingsPage) -> String = { page ->
        when (page) {
            SettingsPage.LOOKS -> s.currentLook?.let { lookName(it) } ?: stringResource(R.string.look_mixed)
            SettingsPage.APPEARANCE -> listOf(
                stringResource(s.iconStyle.labelRes()),
                stringResource(s.font.labelRes()),
                stringResource(s.textSize.labelRes()),
            ).joinToString(" · ")
            SettingsPage.BACKGROUND -> stringResource(s.scene.labelRes())
            SettingsPage.PRODUCTIVITY -> stringResource(R.string.settings_productivity_summary, s.usageLimits.size, s.mindfulApps.size)
            SettingsPage.NOTIFICATIONS ->
                (if (state.notificationAccess) stringResource(R.string.filter_on) else stringResource(R.string.filter_off)) +
                    " · " + s.digestTimes.joinToString(", ") { formatMinuteOfDay(it) }
            SettingsPage.WIDGETS -> s.quickWidget.takeIf { it != 0 }?.let(widgets::label) ?: stringResource(R.string.none)
            SettingsPage.ABOUT -> stringResource(R.string.about_summary)
        }
    }
    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
        item {
            // Always there, so a skipped step can be made up for later.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp).glass(RoundedCornerShape(28.dp)).clickable(onClick = onOpenSetup).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.setup_title), style = TextStyle(color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Medium))
                    val open = listOf(state.isDefaultHome, state.wallpaperActive, state.notificationAccess || !state.hasNotificationFilter, state.usageAccess).count { !it }
                    Text(
                        if (open == 0) stringResource(R.string.setup_complete) else stringResource(R.string.setup_open_steps, open),
                        style = TextStyle(color = Dim, fontSize = 13.sp),
                    )
                }
                Text("›", style = TextStyle(color = Dim, fontSize = 24.sp))
            }
        }
        SETTINGS_GROUPS.forEach { group ->
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp).glass(RoundedCornerShape(28.dp)).padding(vertical = 6.dp),
                ) {
                    group.filter { it != SettingsPage.NOTIFICATIONS || state.hasNotificationFilter }.forEachIndexed { i, page ->
                        if (i > 0) GroupDivider(inset = 76.dp)
                        SettingsHomeRow(page, summary(page)) { onOpen(page) }
                    }
                }
            }
        }
    }
}

private val SETTINGS_GROUPS = listOf(
    listOf(SettingsPage.LOOKS, SettingsPage.BACKGROUND, SettingsPage.APPEARANCE),
    listOf(SettingsPage.PRODUCTIVITY, SettingsPage.NOTIFICATIONS, SettingsPage.WIDGETS),
    listOf(SettingsPage.ABOUT),
)

@Composable
private fun SettingsHomeRow(page: SettingsPage, summary: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(15.dp)).background(
                Brush.linearGradient(listOf(page.tone.copy(alpha = 0.95f), page.tone.copy(alpha = 0.55f))),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(page.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(page.titleRes), style = TextStyle(color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Medium))
            Text(summary, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Dim, fontSize = 13.sp))
        }
        Text("›", style = TextStyle(color = Dim, fontSize = 24.sp))
    }
}

private fun LazyListScope.backgroundItems(state: UiState, actions: LauncherActions, edits: LauncherEdits) {
    item { ScenePicker(state.settings.scene, edits::setScene) }
    item {
        val hasScene = state.settings.scene != Scene.NONE
        SheetGroup(modifier = Modifier.padding(top = 20.dp)) {
            SwitchRow(stringResource(R.string.scene_animate), state.settings.animateScene, edits::setAnimateScene, hasScene, stringResource(R.string.scene_help))
            if (hasScene) {
                GroupDivider()
                SwitchRow(stringResource(R.string.scene_tilt), state.settings.tiltScene, { on -> edits.change { it.copy(tiltScene = on) } }, state.settings.animateScene, stringResource(R.string.scene_tilt_help))
            }
            GroupDivider()
            SwitchRow(stringResource(R.string.scene_daylight), state.settings.sceneDaylight, edits::setSceneDaylight, hasScene, stringResource(R.string.scene_daylight_help))
            GroupDivider()
            SwitchRow(stringResource(R.string.scene_accent), state.settings.sceneAccent, edits::setSceneAccent, hasScene, stringResource(R.string.scene_accent_help))
        }
    }
    item {
        Pill(stringResource(R.string.set_live_wallpaper), selected = true, modifier = Modifier.padding(start = 24.dp), onClick = actions::setLiveWallpaper)
    }
}

private fun LazyListScope.productivityItems(
    state: UiState,
    actions: LauncherActions,
    edits: LauncherEdits,
    widgets: WidgetController,
    onPickTodayWidget: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenReview: () -> Unit,
) {
    item {
        SheetGroup(stringResource(R.string.today_title)) {
            SwitchRow(stringResource(R.string.show_goals), state.settings.showGoals, edits::setShowGoals)
            GroupDivider()
            OptionRow(stringResource(R.string.today_source)) {
                val todayWidget = state.settings.todayWidget
                Pill(stringResource(R.string.today_source_own), selected = todayWidget == 0) {
                    if (todayWidget != 0) widgets.remove(todayWidget)
                }
                Pill(
                    todayWidget.takeIf { it != 0 }?.let(widgets::label) ?: stringResource(R.string.today_source_widget),
                    selected = todayWidget != 0,
                    onClick = onPickTodayWidget,
                )
            }
            BodyText(stringResource(R.string.today_source_help))
        }
    }
    item {
        SheetGroup(stringResource(R.string.usage_title)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.usageAccess) stringResource(R.string.usage_limits_count, state.settings.usageLimits.size)
                    else stringResource(R.string.usage_access_off),
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = Ink, fontSize = 16.sp),
                )
                Pill(stringResource(R.string.open), selected = !state.usageAccess, onClick = onOpenUsage)
            }
            GroupDivider()
            ScreenGoalOptions(state, edits)
        }
    }
    item { FocusSettings(state, edits) }
    // Otherwise asked for on the notifications page, which this build doesn't have.
    if (!state.hasNotificationFilter && !state.canPostNotifications) item {
        SheetGroup {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BodyText(stringResource(R.string.post_permission_focus_hint), Modifier.weight(1f))
                Pill(stringResource(R.string.allow), selected = true, onClick = actions::requestPostNotifications)
            }
        }
    }
    item { ReviewSettings(state, edits, onOpenReview) }
    item { WindDownSettings(state, edits) }
    item {
        SheetGroup(stringResource(R.string.mindful_title)) {
            Text(stringResource(R.string.mindful_apps, state.settings.mindfulApps.size), style = TextStyle(color = Ink, fontSize = 16.sp))
            BodyText(stringResource(R.string.mindful_help))
        }
    }
}

private fun LazyListScope.notificationItems(
    state: UiState,
    apps: List<AppEntry>,
    actions: LauncherActions,
    edits: LauncherEdits,
) {
    item {
        SheetGroup {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (state.notificationAccess) R.string.filter_on else R.string.filter_off),
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = Ink, fontSize = 16.sp),
                )
                Pill(
                    stringResource(if (state.notificationAccess) R.string.filter_manage else R.string.filter_turn_on),
                    selected = !state.notificationAccess,
                    onClick = actions::openNotificationAccess,
                )
            }
            if (!state.notificationAccess) BodyText(stringResource(R.string.filter_restricted_hint))
            if (!state.canPostNotifications) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BodyText(stringResource(R.string.post_permission_hint), Modifier.weight(1f))
                    Pill(stringResource(R.string.allow), selected = true, onClick = actions::requestPostNotifications)
                }
            }
            GroupDivider()
            SwitchRow(
                stringResource(R.string.dots), state.settings.notificationDots, edits::setNotificationDots,
                enabled = state.notificationAccess, help = stringResource(R.string.dots_help),
            )
            GroupDivider()
            SwitchRow(
                stringResource(R.string.digest_card), state.settings.digestCard, { on -> edits.change { it.copy(digestCard = on) } },
                enabled = state.notificationAccess, help = stringResource(R.string.digest_card_help),
            )
        }
    }
    if (state.summarySuggestions.isNotEmpty()) {
        item(key = "suggestions") { SummarySetup(state.summarySuggestions, edits) }
    }
    item {
        SheetGroup(stringResource(R.string.summary_times)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.settings.digestTimes.forEach { minute ->
                    Pill(formatMinuteOfDay(minute) + "  ✕") { edits.removeDigestTime(minute) }
                }
                Pill("+  " + stringResource(R.string.add_time), onClick = actions::pickDigestTime)
            }
            BodyText(stringResource(R.string.modes_help))
        }
    }
    item { SectionHeader(stringResource(R.string.settings_apps), Modifier.padding(top = 0.dp)) }
    items(apps, key = { it.component.packageName }) { app ->
        val pkg = app.component.packageName
        NotificationModeRow(
            label = app.label,
            mode = state.settings.modeFor(pkg),
            onMode = { edits.setNotificationMode(pkg, it) },
            onSystemSettings = { actions.openAppNotificationSettings(pkg) },
        )
    }
}

private fun LazyListScope.widgetItems(state: UiState, widgets: WidgetController, onChangeQuick: () -> Unit) {
    item {
        SheetGroup {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.quick_widget_title), style = TextStyle(color = Ink, fontSize = 16.sp))
                    BodyText(state.settings.quickWidget.takeIf { it != 0 }?.let(widgets::label) ?: stringResource(R.string.none))
                }
                Pill(stringResource(R.string.change), onClick = onChangeQuick)
            }
            GroupDivider()
            BodyText(stringResource(R.string.widgets_help))
        }
    }
}

/** Social feeds, games and news in one go: tap an app to leave it out. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SummarySetup(suggested: List<AppEntry>, edits: LauncherEdits) {
    var skipped by remember { mutableStateOf(emptySet<String>()) }
    val chosen = suggested.map { it.component.packageName } - skipped
    SheetGroup(stringResource(R.string.summary_setup)) {
        BodyText(stringResource(R.string.summary_setup_help))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            suggested.forEach { app ->
                val pkg = app.component.packageName
                Pill((if (pkg in skipped) "" else "✓  ") + app.label, selected = pkg !in skipped) {
                    skipped = if (pkg in skipped) skipped - pkg else skipped + pkg
                }
            }
        }
        GroupDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.summary_setup_apply), selected = true, enabled = chosen.isNotEmpty()) {
                edits.change { s ->
                    s.copy(notificationModes = s.notificationModes + chosen.associateWith { NotificationMode.SUMMARY }, summarySetupDone = true)
                }
            }
            Pill(stringResource(R.string.summary_setup_skip)) { edits.change { it.copy(summarySetupDone = true) } }
        }
    }
}

/** A setting with a switch; the whole row can be tapped. [help] explains it in small print. */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, help: String? = null) {
    Row(
        Modifier.fillMaxWidth().clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled,
        ) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(label, style = TextStyle(color = if (enabled) Ink else Dim, fontSize = 16.sp))
            if (help != null) Text(help, Modifier.padding(top = 2.dp), style = TextStyle(color = Dim, fontSize = 13.sp, lineHeight = 18.sp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccent, checkedTrackColor = Accent,
                uncheckedThumbColor = Ink.copy(alpha = 0.7f), uncheckedTrackColor = Ink.copy(alpha = 0.10f),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

private fun AppTheme.labelRes() = when (this) {
    AppTheme.AMOLED -> R.string.theme_amoled
    AppTheme.GRAPHITE -> R.string.theme_graphite
    AppTheme.MIDNIGHT -> R.string.theme_midnight
    AppTheme.FOREST -> R.string.theme_forest
    AppTheme.SAND -> R.string.theme_sand
    AppTheme.WALLPAPER -> R.string.theme_wallpaper
}

internal fun TextSize.labelRes() = when (this) {
    TextSize.SMALL -> R.string.size_small
    TextSize.NORMAL -> R.string.size_normal
    TextSize.LARGE -> R.string.size_large
}

/** Row of round swatches, one per theme, each drawn in its own colors. */
@Composable
internal fun ThemePicker(current: AppTheme, onPick: (AppTheme) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppTheme.entries.forEach { theme ->
            val p = paletteFor(theme)
            val selected = theme == current
            Column(
                Modifier.clickable { onPick(theme) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .border(if (selected) 3.dp else 1.dp, if (selected) Accent else Ink.copy(alpha = 0.25f), CircleShape)
                        .background(
                            if (p.showWallpaper) {
                                Brush.linearGradient(listOf(Color(0xFF2B4C6F), Color(0xFF7A3E5C), Color(0xFFC0705A)))
                            } else {
                                SolidColor(p.overlay)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    // Small dot in the theme's accent color.
                    Box(Modifier.size(14.dp).clip(CircleShape).background(p.accent))
                }
                Text(
                    stringResource(theme.labelRes()),
                    modifier = Modifier.padding(top = 6.dp),
                    style = TextStyle(color = if (selected) Ink else Dim, fontSize = 12.sp),
                )
            }
        }
    }
}

/** The cosy ones first. */
private val SCENE_ORDER: List<Scene> =
    (listOf(Scene.NONE, Scene.LAKE, Scene.VILLAGE, Scene.MAGIC, Scene.CABIN, Scene.CAMPFIRE, Scene.WINDOW, Scene.LANTERNS) + Scene.entries).distinct()

/** Every scene as a small still picture. */
@Composable
private fun ScenePicker(current: Scene, onPick: (Scene) -> Unit) {
    // Grid, three per row: every scene visible at once.
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      SCENE_ORDER.chunked(3).forEach { row ->
       Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        row.forEach { scene ->
            val selected = scene == current
            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier.weight(1f).clip(shape).clickable { onPick(scene) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.72f)
                        .clip(shape)
                        .background(Ink.copy(alpha = 0.08f))
                        .border(if (selected) 3.dp else 1.dp, if (selected) Accent else Ink.copy(alpha = 0.2f), shape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (scene == Scene.NONE) {
                        Text("—", style = TextStyle(color = Dim, fontSize = 20.sp))
                    } else {
                        SceneThumbnail(scene, Modifier.matchParentSize())
                    }
                }
                Text(
                    stringResource(scene.labelRes()),
                    modifier = Modifier.padding(top = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = if (selected) Ink else Dim, fontSize = 12.sp),
                )
            }
        }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
       }
      }
    }
}

private fun Scene.labelRes(): Int = when (this) {
    Scene.NONE -> R.string.scene_none
    Scene.LAKE -> R.string.scene_lake
    Scene.VILLAGE -> R.string.scene_village
    Scene.MAGIC -> R.string.scene_magic
    Scene.FOREST -> R.string.scene_forest
    Scene.NIGHT -> R.string.scene_night
    Scene.OCEAN -> R.string.scene_ocean
    Scene.AURORA -> R.string.scene_aurora
    Scene.SNOW -> R.string.scene_snow
    Scene.SAKURA -> R.string.scene_sakura
    Scene.DESERT -> R.string.scene_desert
    Scene.CITY -> R.string.scene_city
    Scene.NEBULA -> R.string.scene_nebula
    Scene.AUTUMN -> R.string.scene_autumn
    Scene.LAVENDER -> R.string.scene_lavender
    Scene.UNDERWATER -> R.string.scene_underwater
    Scene.CABIN -> R.string.scene_cabin
    Scene.CAMPFIRE -> R.string.scene_campfire
    Scene.WINDOW -> R.string.scene_window
    Scene.LANTERNS -> R.string.scene_lanterns
}

@Composable
internal fun OptionRow(label: String, options: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = TextStyle(color = Ink, fontSize = 16.sp))
        Row(
            Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { options() }
    }
}

@Composable
private fun NotificationModeRow(
    label: String,
    mode: NotificationMode,
    onMode: (NotificationMode) -> Unit,
    onSystemSettings: () -> Unit,
) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().glass(RoundedCornerShape(22.dp))
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Ink, fontSize = 17.sp),
            )
            IconButton(onClick = onSystemSettings) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = stringResource(R.string.app_notification_settings),
                    tint = Dim,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.mode_allow), selected = mode == NotificationMode.ALLOW) { onMode(NotificationMode.ALLOW) }
            Pill(stringResource(R.string.mode_summary), selected = mode == NotificationMode.SUMMARY) { onMode(NotificationMode.SUMMARY) }
            Pill(stringResource(R.string.mode_block), selected = mode == NotificationMode.BLOCK) { onMode(NotificationMode.BLOCK) }
        }
    }
}

/** Version and privacy text, plus the on-device speed measurement (for tuning the launcher). */
private fun LazyListScope.aboutItems(state: UiState, actions: LauncherActions) {
    item { SheetGroup { BodyText(stringResource(R.string.about_text)) } }
    backupItems(actions)
    crashItems()
    item {
        val context = androidx.compose.ui.platform.LocalContext.current
        val startup = PerfMonitor.startup
        SheetGroup(stringResource(R.string.perf_title)) {
            SwitchRow(stringResource(R.string.perf_overlay), PerfMonitor.enabled, PerfMonitor::measure, help = stringResource(R.string.perf_help))
            GroupDivider()
            BodyText(stringResource(R.string.perf_startup, startup.appCreatedMs, startup.firstFrameMs, startup.appsLoadedMs))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.perf_reset), enabled = PerfMonitor.enabled) { PerfMonitor.reset() }
                Pill(stringResource(R.string.perf_share)) {
                    val version = runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    }.getOrNull().orEmpty()
                    val extra = "Szene: ${state.settings.scene.name} · Animation: ${if (state.settings.animateScene) "an" else "aus"} · Theme: ${state.settings.theme.name}"
                    shareText(context, PerfMonitor.report(version, extra))
                }
            }
        }
    }
}
