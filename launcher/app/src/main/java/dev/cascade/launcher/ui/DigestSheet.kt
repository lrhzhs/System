package dev.cascade.launcher.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import dev.cascade.launcher.data.DigestData
import java.text.DateFormat
import java.util.Date

/** The notification summary, grouped by app. Tap an app to open it. */
@Composable
internal fun DigestSheet(digest: DigestData, actions: LauncherActions, onClear: () -> Unit, onClose: () -> Unit) {
    val groups = remember(digest.delivered) {
        digest.delivered.groupBy { it.packageName }.entries.sortedByDescending { e -> e.value.maxOf { it.time } }
    }
    FullScreenOverlay(title = stringResource(R.string.digest_title), onClose = onClose) {
        if (groups.isEmpty()) {
            BodyText(stringResource(R.string.digest_empty), Modifier.padding(24.dp))
            return@FullScreenOverlay
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BodyText(
                stringResource(
                    R.string.digest_delivered_at,
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(digest.deliveredAt)),
                ),
                Modifier.weight(1f),
            )
            Pill(stringResource(R.string.clear), selected = true, onClick = onClear)
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            items(groups, key = { it.key }) { (pkg, items) ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { actions.launchPackage(pkg) }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                ) {
                    Text(
                        "${items.first().appLabel}  ·  ${items.size}",
                        style = TextStyle(color = Color.White, fontSize = 19.sp),
                    )
                    items.sortedByDescending { it.time }.take(3).forEach { item ->
                        Text(
                            listOf(item.title, item.text).filter { it.isNotBlank() }.joinToString(": "),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                            style = TextStyle(color = Dim, fontSize = 14.sp),
                        )
                    }
                    if (items.size > 3) {
                        Text(
                            stringResource(R.string.digest_more, items.size - 3),
                            modifier = Modifier.padding(top = 4.dp),
                            style = TextStyle(color = Dim, fontSize = 13.sp),
                        )
                    }
                }
            }
        }
    }
}
