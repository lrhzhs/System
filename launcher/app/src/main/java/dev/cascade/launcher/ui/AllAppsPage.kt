package dev.cascade.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Rows of the all-apps list. */
private sealed interface Row {
    val key: String

    data class Header(val text: String) : Row { override val key = "header:$text" }
    data class App(val app: AppEntry, val section: String) : Row { override val key = "$section:${app.key}" }
    data object HiddenToggle : Row { override val key = "hidden-toggle" }
    data object SettingsLink : Row { override val key = "settings" }
}

private class ListModel(val rows: List<Row>, val letterIndex: Map<String, Int>)

private fun buildList(state: UiState, allAppsLabel: String, hiddenLabel: String): ListModel {
    val rows = mutableListOf<Row>(Row.Header(allAppsLabel))
    val letterIndex = LinkedHashMap<String, Int>()
    state.apps.forEach { app ->
        if (app.letter !in letterIndex) letterIndex[app.letter] = rows.size
        rows += Row.App(app, "all")
    }
    rows += Row.HiddenToggle
    if (state.hiddenUnlocked && state.hiddenApps.isNotEmpty()) {
        rows += Row.Header(hiddenLabel)
        state.hiddenApps.forEach { rows += Row.App(it, "hidden") }
    }
    rows += Row.SettingsLink
    return ListModel(rows, letterIndex)
}

/** Every app, A–Z rail on the right, search at the bottom. */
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
    initialActiveLetter: String? = null,
    /** Quick capture: search text as a task / as a focus session. */
    onCaptureTask: (String) -> Unit = {},
    onFocusOn: (String) -> Unit = {},
    searchRequests: Int = 0,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (query.isBlank()) {
                AppList(state, listState, loadIcon, actions, menuFor, onLockHidden, onOpenSettings, initialActiveLetter)
            } else {
                SearchResults(state.results, query, loadIcon, actions, menuFor, onCaptureTask, onFocusOn, state.settings.focusPreset.focusMin)
            }
        }
        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            onGo = {
                val first = state.results.firstOrNull()
                if (first != null) actions.launch(first) else if (query.isNotBlank()) actions.webSearch(query)
            },
            focusRequests = searchRequests,
        )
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
    initialActiveLetter: String?,
) {
    val allApps = stringResource(R.string.all_apps)
    val hidden = stringResource(R.string.hidden_apps)
    val model = remember(state.apps, state.hiddenApps, state.hiddenUnlocked, allApps, hidden) {
        buildList(state, allApps, hidden)
    }
    val scope = rememberCoroutineScope()
    var activeLetter by remember { mutableStateOf(initialActiveLetter) }

    Box(Modifier.fillMaxSize()) {
        val railLeft = state.settings.railLeft
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp, start = if (railLeft) 36.dp else 0.dp),
        ) {
            items(model.rows, key = { it.key }, contentType = { it::class }) { row ->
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

        val letters = model.letterIndex.keys.toList()
        if (letters.size > 1) {
            AlphabetRail(
                letters = letters,
                active = activeLetter,
                onActiveChange = { letter ->
                    activeLetter = letter
                },
                // Glide through the apps of a letter as the finger moves, instead of jumping per letter.
                onScrub = { letter, fraction ->
                    val start = model.letterIndex[letter] ?: return@AlphabetRail
                    val end = model.letterIndex.values.filter { it > start }.minOrNull() ?: (model.rows.indexOf(Row.HiddenToggle))
                    val target = start + ((end - start - 1).coerceAtLeast(0) * fraction).roundToInt()
                    if (target != listState.firstVisibleItemIndex) scope.launch { listState.scrollToItem(target) }
                },
                modifier = Modifier.align(if (railLeft) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight(0.8f),
                onLeft = railLeft,
            )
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
