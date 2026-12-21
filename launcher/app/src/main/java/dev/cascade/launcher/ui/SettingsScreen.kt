package dev.cascade.launcher.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import dev.cascade.launcher.data.AppEntry
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.perf.PerfMonitor
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.NotificationMode
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.Scene
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.cascade.launcher.scene.SceneThumbnail
import androidx.compose.material3.Switch
import dev.cascade.launcher.data.IconStyle
import dev.cascade.launcher.data.TextSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor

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
                null -> SettingsHome(state, widgets) { page = it }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
                    when (p) {
                        SettingsPage.APPEARANCE -> appearanceItems(state, edits)
                        SettingsPage.BACKGROUND -> backgroundItems(state, actions, edits)
                        SettingsPage.PRODUCTIVITY -> productivityItems(state, edits, widgets, onPickTodayWidget, onOpenUsage, onOpenReview)
                        SettingsPage.NOTIFICATIONS -> notificationItems(state, apps, actions, edits)
                        SettingsPage.WIDGETS -> widgetItems(state, widgets, onChangeQuick)
                        SettingsPage.ABOUT -> aboutItems(state)
                    }
                }
            }
        }
    }
}

/** The pages of the settings; the start page shows one card per page. */
enum class SettingsPage(val titleRes: Int, val icon: ImageVector) {
    APPEARANCE(R.string.settings_appearance, Icons.Default.Create),
    BACKGROUND(R.string.settings_background, Icons.Default.Home),
    PRODUCTIVITY(R.string.settings_productivity, Icons.Default.CheckCircle),
    NOTIFICATIONS(R.string.settings_notifications, Icons.Default.Notifications),
    WIDGETS(R.string.settings_widgets, Icons.Default.List),
    ABOUT(R.string.about, Icons.Default.Info),
}

/** BackHandler that is skipped where there is no back dispatcher (screenshot tests). */
@Composable
private fun OptionalBackHandler(onBack: () -> Unit) {
    if (androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) {
        androidx.activity.compose.BackHandler(onBack = onBack)
    }
}

@Composable
private fun SettingsHome(state: UiState, widgets: WidgetController, onOpen: (SettingsPage) -> Unit) {
    val s = state.settings
    val summary: @Composable (SettingsPage) -> String = { page ->
        when (page) {
            SettingsPage.APPEARANCE -> listOf(
                stringResource(s.theme.labelRes()),
                stringResource(s.iconStyle.labelRes()),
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
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(SettingsPage.entries) { page ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .glass(RoundedCornerShape(22.dp))
                    .clickable { onOpen(page) }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(Accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(page.icon, contentDescription = null, tint = Accent, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(page.titleRes), style = TextStyle(color = Ink, fontSize = 18.sp))
                    Text(
                        summary(page),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Dim, fontSize = 13.sp),
                    )
                }
                Text("›", style = TextStyle(color = Dim, fontSize = 26.sp))
            }
        }
    }
}

private fun LazyListScope.appearanceItems(state: UiState, edits: LauncherEdits) {
    item { SectionHeader(stringResource(R.string.theme)) }
    item { ThemePicker(state.settings.theme, edits::setTheme) }
    item {
        OptionRow(stringResource(R.string.icons)) {
            IconStyle.entries.forEach { style ->
                Pill(stringResource(style.labelRes()), selected = state.settings.iconStyle == style) { edits.setIconStyle(style) }
            }
        }
    }
    item {
        OptionRow(stringResource(R.string.text_size)) {
            TextSize.entries.forEach { size ->
                Pill(stringResource(size.labelRes()), selected = state.settings.textSize == size) { edits.setTextSize(size) }
            }
        }
    }
    item {
        OptionRow(stringResource(R.string.rail_side)) {
            Pill(stringResource(R.string.rail_right), selected = !state.settings.railLeft) { edits.setRailLeft(false) }
            Pill(stringResource(R.string.rail_left), selected = state.settings.railLeft) { edits.setRailLeft(true) }
        }
    }
}

private fun LazyListScope.backgroundItems(state: UiState, actions: LauncherActions, edits: LauncherEdits) {
    item { ScenePicker(state.settings.scene, edits::setScene) }
    item {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp)) {
            SwitchRow(stringResource(R.string.scene_animate), state.settings.animateScene, edits::setAnimateScene, enabled = state.settings.scene != Scene.NONE)
            BodyText(stringResource(R.string.scene_help), Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(10.dp))
            SwitchRow(stringResource(R.string.scene_accent), state.settings.sceneAccent, edits::setSceneAccent, enabled = state.settings.scene != Scene.NONE)
            BodyText(stringResource(R.string.scene_accent_help), Modifier.padding(top = 4.dp))
            Pill(
                stringResource(R.string.set_live_wallpaper),
                modifier = Modifier.padding(top = 12.dp),
                onClick = actions::setLiveWallpaper,
            )
        }
    }
}

private fun LazyListScope.productivityItems(
    state: UiState,
    edits: LauncherEdits,
    widgets: WidgetController,
    onPickTodayWidget: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenReview: () -> Unit,
) {
    item { SectionHeader(stringResource(R.string.today_title)) }
    item {
        Column(Modifier.padding(horizontal = 24.dp)) {
            SwitchRow(stringResource(R.string.show_goals), state.settings.showGoals, edits::setShowGoals)
        }
    }
    item {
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
    }
    item { BodyText(stringResource(R.string.today_source_help), Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)) }
    item { SectionHeader(stringResource(R.string.usage_title)) }
    item {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (state.usageAccess) stringResource(R.string.usage_limits_count, state.settings.usageLimits.size)
                    else stringResource(R.string.usage_access_off),
                    style = TextStyle(color = Ink, fontSize = 17.sp),
                )
            }
            Pill(stringResource(R.string.open), selected = !state.usageAccess, onClick = onOpenUsage)
        }
    }
    screenGoalItems(state, edits)
    focusSettingsItems(state, edits)
    reviewSettingsItems(state, edits, onOpenReview)
    windDownItems(state, edits)
    item { SectionHeader(stringResource(R.string.mindful_title)) }
    item {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(stringResource(R.string.mindful_apps, state.settings.mindfulApps.size), style = TextStyle(color = Ink, fontSize = 17.sp))
            BodyText(stringResource(R.string.mindful_help), Modifier.padding(top = 4.dp))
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
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (state.notificationAccess) R.string.filter_on else R.string.filter_off),
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = Ink, fontSize = 17.sp),
                )
                Pill(
                    stringResource(if (state.notificationAccess) R.string.filter_manage else R.string.filter_turn_on),
                    selected = !state.notificationAccess,
                    onClick = actions::openNotificationAccess,
                )
            }
            if (!state.notificationAccess) {
                BodyText(stringResource(R.string.filter_restricted_hint), Modifier.padding(top = 8.dp))
            }
            if (!state.canPostNotifications) {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BodyText(stringResource(R.string.post_permission_hint), Modifier.weight(1f))
                    Pill(stringResource(R.string.allow), selected = true, onClick = actions::requestPostNotifications)
                }
            }
        }
    }
    item { SectionHeader(stringResource(R.string.summary_times)) }
    item {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.settings.digestTimes.forEach { minute ->
                Pill(formatMinuteOfDay(minute) + "  ✕") { edits.removeDigestTime(minute) }
            }
            Pill("+  " + stringResource(R.string.add_time), onClick = actions::pickDigestTime)
        }
    }
    item {
        BodyText(stringResource(R.string.modes_help), Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp))
    }
    item { SectionHeader(stringResource(R.string.settings_apps)) }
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
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.quick_widget_title), style = TextStyle(color = Ink, fontSize = 17.sp))
                BodyText(state.settings.quickWidget.takeIf { it != 0 }?.let(widgets::label) ?: stringResource(R.string.none))
            }
            Pill(stringResource(R.string.change), onClick = onChangeQuick)
        }
    }
    item { BodyText(stringResource(R.string.widgets_help), Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = TextStyle(color = Ink, fontSize = 17.sp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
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

private fun IconStyle.labelRes() = when (this) {
    IconStyle.MONOCHROME -> R.string.icons_mono
    IconStyle.COLOR -> R.string.icons_color
    IconStyle.NONE -> R.string.icons_none
}

private fun TextSize.labelRes() = when (this) {
    TextSize.SMALL -> R.string.size_small
    TextSize.NORMAL -> R.string.size_normal
    TextSize.LARGE -> R.string.size_large
}

/** Row of round swatches, one per theme, each drawn in its own colors. */
@Composable
private fun ThemePicker(current: AppTheme, onPick: (AppTheme) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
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

/** Each scene drawn small by its own renderer, so the preview is exactly what you get. */
@Composable
private fun ScenePicker(current: Scene, onPick: (Scene) -> Unit) {
    // Grid, four per row: every scene visible at once.
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Scene.entries.chunked(4).forEach { row ->
       Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        row.forEach { scene ->
            val selected = scene == current
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.weight(1f).clip(shape).clickable { onPick(scene) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.62f)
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
        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
       }
      }
    }
}

private fun Scene.labelRes(): Int = when (this) {
    Scene.NONE -> R.string.scene_none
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
}

@Composable
internal fun OptionRow(label: String, options: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 14.dp)) {
        Text(label, style = TextStyle(color = Ink, fontSize = 17.sp))
        Row(
            Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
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
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp, bottom = 10.dp)) {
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
private fun LazyListScope.aboutItems(state: UiState) {
    item { BodyText(stringResource(R.string.about_text), Modifier.padding(24.dp)) }
    item { SectionHeader(stringResource(R.string.perf_title)) }
    item {
        Column(Modifier.padding(horizontal = 24.dp)) {
            SwitchRow(stringResource(R.string.perf_overlay), PerfMonitor.enabled, PerfMonitor::measure)
        }
    }
    item { BodyText(stringResource(R.string.perf_help), Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp)) }
    item {
        val context = androidx.compose.ui.platform.LocalContext.current
        val startup = PerfMonitor.startup
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BodyText(stringResource(R.string.perf_startup, startup.appCreatedMs, startup.firstFrameMs, startup.appsLoadedMs))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.perf_reset), enabled = PerfMonitor.enabled) { PerfMonitor.reset() }
                Pill(stringResource(R.string.perf_share)) {
                    val version = runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    }.getOrNull().orEmpty()
                    val extra = "Szene: ${state.settings.scene.name} · Animation: ${if (state.settings.animateScene) "an" else "aus"} · Theme: ${state.settings.theme.name}"
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_TEXT, PerfMonitor.report(version, extra))
                    context.startActivity(android.content.Intent.createChooser(send, null))
                }
            }
        }
    }
}
