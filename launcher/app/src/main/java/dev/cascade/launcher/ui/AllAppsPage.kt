package dev.cascade.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.searchApps
import kotlinx.coroutines.delay

/** Rows of the all-apps list. */
private sealed interface Row {
    val key: String

    data class Header(val text: String) : Row { override val key = "header:$text" }
    data class App(val app: AppEntry, val section: String) : Row { override val key = "$section:${app.key}" }
    data object HiddenToggle : Row { override val key = "hidden-toggle" }
    data object SettingsLink : Row { override val key = "settings" }
}

/** Heading first, then one row per app: [LetterIndex] relies on it. */
private fun buildList(state: UiState, allAppsLabel: String, hiddenLabel: String): List<Row> {
    val rows = mutableListOf<Row>(Row.Header(allAppsLabel))
    state.apps.forEach { rows += Row.App(it, "all") }
    rows += Row.HiddenToggle
    if (state.hiddenUnlocked && state.hiddenApps.isNotEmpty()) {
        rows += Row.Header(hiddenLabel)
        state.hiddenApps.forEach { rows += Row.App(it, "hidden") }
    }
    rows += Row.SettingsLink
    return rows
}

/** Every app, search at the bottom; the A–Z rail beside it is drawn by [LauncherScreen]. */
@Composable
internal fun AllAppsPage(
    state: UiState,
    query: String,
    onQueryChange: (String) -> Unit,
    listState: LazyListState,
    loadIcon: IconLoader,
    actions: LauncherActions,
    menuFor: (AppEntry, Int) -> AppMenu,
    onLockHidden: () -> Unit,
    onOpenSettings: () -> Unit,
    /** Quick capture: search text as a task / as a focus session. */
    onCaptureTask: (String) -> Unit = {},
    onFocusOn: (String) -> Unit = {},
    searchRequests: Int = 0,
) {
    // Worked out right here, so the first hit always belongs to what is in the field.
    // Hidden apps are only searchable while unlocked.
    val results = remember(query, state.apps, state.hiddenApps, state.usageOpens) {
        if (query.isBlank()) emptyList() else searchApps(state.apps + state.hiddenApps, query, state.usageOpens)
    }
    WarmIcons(state.apps, loadIcon)
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (query.isBlank()) {
                AppList(state, listState, loadIcon, actions, menuFor, onLockHidden, onOpenSettings)
            } else {
                SearchResults(results, query, loadIcon, actions, menuFor, onCaptureTask, onFocusOn, state.settings.focusPreset.focusMin)
            }
        }
        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            onGo = {
                val first = results.firstOrNull()
                if (first != null) actions.launch(first) else if (query.isNotBlank()) actions.webSearch(query)
            },
            focusRequests = searchRequests,
        )
    }
}

/** Prepares the icons further down the list while nothing else is going on, one by one. */
@Composable
private fun WarmIcons(apps: List<AppEntry>, loadIcon: IconLoader) {
    val look = LocalIconLook.current
    val px = with(LocalDensity.current) { ROW_ICON.roundToPx() }
    LaunchedEffect(apps, look, px) {
        delay(1_200) // the visible ones first
        apps.forEach { loadIcon(it, px, look) }
    }
}

@Composable
private fun AppList(
    state: UiState,
    listState: LazyListState,
    loadIcon: IconLoader,
    actions: LauncherActions,
    menuFor: (AppEntry, Int) -> AppMenu,
    onLockHidden: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val allApps = stringResource(R.string.all_apps)
    val hidden = stringResource(R.string.hidden_apps)
    val rows = remember(state.apps, state.hiddenApps, state.hiddenUnlocked, allApps, hidden) {
        buildList(state, allApps, hidden)
    }
    val railLeft = state.settings.railLeft
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp, start = if (railLeft) 36.dp else 0.dp),
    ) {
        items(rows, key = { it.key }, contentType = { it::class }) { row ->
            when (row) {
                is Row.Header -> SectionHeader(row.text)
                is Row.App -> AppRow(
                    app = row.app,
                    large = false,
                    loadIcon = loadIcon,
                    onClick = { actions.launch(row.app) },
                    menu = menuFor(row.app, -1),
                )
                Row.HiddenToggle -> LinkRow(
                    stringResource(if (state.hiddenUnlocked) R.string.lock_hidden_apps else R.string.hidden_apps),
                ) { if (state.hiddenUnlocked) onLockHidden() else actions.requestUnlockHidden() }
                Row.SettingsLink -> LinkRow(stringResource(R.string.settings), onOpenSettings)
            }
        }
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 18.dp),
        style = TextStyle(color = Ink.copy(alpha = 0.5f), fontSize = 14.sp),
    )
}

@Composable
private fun SearchResults(
    results: List<AppEntry>,
    query: String,
    loadIcon: IconLoader,
    actions: LauncherActions,
    menuFor: (AppEntry, Int) -> AppMenu,
    onCaptureTask: (String) -> Unit,
    onFocusOn: (String) -> Unit,
    focusMinutes: Int,
) {
    // Text that doesn't really match an app is probably a thought to keep: offer to make it a
    // task (or a focus session) right above the keyboard.
    val capture = query.trim().length >= 2 && isWeakMatch(results, query)
    // Reverse layout: the best match sits right above the search field / keyboard.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        reverseLayout = true,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (capture) {
            item(key = "capture") {
                QuickCaptureRows(query.trim(), focusMinutes, onCaptureTask, onFocusOn)
            }
        }
        items(results, key = { it.key }) { app ->
            AppRow(app = app, large = false, loadIcon = loadIcon, onClick = { actions.launch(app) }, menu = menuFor(app, -1))
        }
        item(key = "web") {
            Text(
                text = stringResource(R.string.web_search, query),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { actions.webSearch(query) }
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                style = TextStyle(color = Ink.copy(alpha = 0.75f), fontSize = 16.sp),
            )
        }
    }
}
