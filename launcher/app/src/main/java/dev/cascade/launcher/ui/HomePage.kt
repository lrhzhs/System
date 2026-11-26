package dev.cascade.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry

/** Home page: clock, date, battery, the summary (if any) and favorites only. */
@Composable
internal fun HomePage(
    state: UiState,
    battery: BatteryInfo?,
    loadIcon: suspend (AppEntry, Int) -> ImageBitmap?,
    actions: LauncherActions,
    menuFor: (AppEntry, Int) -> AppMenu,
    onOpenSettings: () -> Unit,
    onOpenQuick: () -> Unit,
    onChangeQuick: () -> Unit,
    onOpenDigest: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 112.dp)) {
            item(key = "clock") {
                ClockHeader(battery = battery, onClick = actions::openClock, onLongClick = onOpenSettings)
            }
            if (state.digest.delivered.isNotEmpty()) {
                item(key = "digest") { DigestChip(state.digest.delivered.size, onOpenDigest) }
            }
            if (state.loaded && state.favorites.isEmpty()) {
                item(key = "empty") {
                    BodyText(stringResource(R.string.favorites_empty), Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                }
            }
            itemsIndexed(state.favorites, key = { _, app -> app.key }) { index, app ->
                AppRow(
                    app = app,
                    large = true,
                    loadIcon = loadIcon,
                    onClick = { actions.launch(app) },
                    menu = menuFor(app, index),
                )
            }
        }

        QuickButton(
            onClick = onOpenQuick,
            onLongClick = onChangeQuick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun DigestChip(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(start = 24.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Notifications, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.digest_chip, count), style = TextStyle(color = Color.White, fontSize = 15.sp))
    }
}

/** Round button bottom-right: tap opens the quick widget (e.g. a calendar), long-press changes it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickButton(onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(60.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Default.DateRange,
            contentDescription = stringResource(R.string.quick_widget_title),
            tint = Color.White,
            modifier = Modifier.size(26.dp),
        )
    }
}
