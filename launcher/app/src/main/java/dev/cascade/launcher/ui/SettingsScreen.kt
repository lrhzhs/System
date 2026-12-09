package dev.cascade.launcher.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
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
) {
    // One row per app package in the personal profile (hidden apps only while unlocked).
    val apps = remember(state.apps, state.hiddenApps) {
        (state.apps + state.hiddenApps)
            .filter { !it.isWorkProfile }
            .distinctBy { it.component.packageName }
            .sortedBy { it.searchKey }
    }
    FullScreenOverlay(title = stringResource(R.string.settings), onClose = onClose) {
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            item { SectionHeader(stringResource(R.string.settings_appearance)) }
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

            item { SectionHeader(stringResource(R.string.settings_background)) }
            item { ScenePicker(state.settings.scene, edits::setScene) }
            item {
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.scene_animate), modifier = Modifier.weight(1f), style = TextStyle(color = Ink, fontSize = 17.sp))
                        Switch(
                            checked = state.settings.animateScene,
                            onCheckedChange = edits::setAnimateScene,
                            enabled = state.settings.scene != Scene.NONE,
                        )
                    }
                    BodyText(stringResource(R.string.scene_help), Modifier.padding(top = 4.dp))
                    Pill(
                        stringResource(R.string.set_live_wallpaper),
                        modifier = Modifier.padding(top = 12.dp),
                        onClick = actions::setLiveWallpaper,
                    )
                }
            }

            item { SectionHeader(stringResource(R.string.settings_productivity)) }
            item {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.show_goals), modifier = Modifier.weight(1f), style = TextStyle(color = Ink, fontSize = 17.sp))
                        Switch(checked = state.settings.showGoals, onCheckedChange = edits::setShowGoals)
                    }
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
            item {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    BodyText(stringResource(R.string.today_source_help), Modifier.padding(top = 6.dp))
                    Text(
                        stringResource(R.string.mindful_apps, state.settings.mindfulApps.size),
                        modifier = Modifier.padding(top = 14.dp),
                        style = TextStyle(color = Ink, fontSize = 17.sp),
                    )
                    BodyText(stringResource(R.string.mindful_help), Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.usage_title), style = TextStyle(color = Ink, fontSize = 17.sp))
                            BodyText(
                                if (state.usageAccess) stringResource(R.string.usage_limits_count, state.settings.usageLimits.size)
                                else stringResource(R.string.usage_access_off),
                            )
                        }
                        Pill(stringResource(R.string.open), selected = !state.usageAccess, onClick = onOpenUsage)
                    }
                }
            }

            item { SectionHeader(stringResource(R.string.settings_notifications)) }
            item {
                Column(Modifier.padding(horizontal = 24.dp)) {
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

            item { SectionHeader(stringResource(R.string.settings_widgets)) }
            item {
                Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.quick_widget_title), style = TextStyle(color = Ink, fontSize = 17.sp))
                        BodyText(
                            state.settings.quickWidget.takeIf { it != 0 }?.let(widgets::label)
                                ?: stringResource(R.string.none),
                        )
                    }
                    Pill(stringResource(R.string.change), onClick = onChangeQuick)
                }
            }

            item { SectionHeader(stringResource(R.string.about)) }
            item { BodyText(stringResource(R.string.about_text), Modifier.padding(horizontal = 24.dp)) }
        }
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
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Scene.entries.forEach { scene ->
            val selected = scene == current
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.clip(shape).clickable { onPick(scene) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(width = 72.dp, height = 120.dp)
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
                    style = TextStyle(color = if (selected) Ink else Dim, fontSize = 12.sp),
                )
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
}

@Composable
private fun OptionRow(label: String, options: @Composable () -> Unit) {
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
