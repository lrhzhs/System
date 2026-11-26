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

@Composable
internal fun SettingsScreen(
    state: UiState,
    actions: LauncherActions,
    edits: LauncherEdits,
    widgets: WidgetController,
    onChangeQuick: () -> Unit,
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
            item { SectionHeader(stringResource(R.string.settings_notifications)) }
            item {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(if (state.notificationAccess) R.string.filter_on else R.string.filter_off),
                            modifier = Modifier.weight(1f),
                            style = TextStyle(color = Color.White, fontSize = 17.sp),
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
                        Text(stringResource(R.string.quick_widget_title), style = TextStyle(color = Color.White, fontSize = 17.sp))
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
                style = TextStyle(color = Color.White, fontSize = 17.sp),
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
