package dev.cascade.launcher.ui

import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cascade.launcher.LauncherViewModel
import dev.cascade.launcher.R
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface LauncherActions {
    fun launch(app: AppEntry)
    fun openAppInfo(app: AppEntry)
    fun uninstall(app: AppEntry)
    fun webSearch(query: String)
    fun openClock()
    fun requestUnlockHidden()
}

/** Rows of the home list. */
private sealed interface Row {
    val key: String

    data object Clock : Row { override val key = "clock" }
    data class Header(val text: String) : Row { override val key = "header:$text" }
    data class App(
        val app: AppEntry,
        val section: String,
        val large: Boolean,
        val favoriteIndex: Int = -1,
    ) : Row { override val key = "$section:${app.key}" }
    data object HiddenToggle : Row { override val key = "hidden-toggle" }
}

private class HomeModel(val rows: List<Row>, val letterIndex: Map<String, Int>)

private fun buildHome(state: UiState, allAppsLabel: String, hiddenLabel: String): HomeModel {
    val rows = mutableListOf<Row>(Row.Clock)
    state.favorites.forEachIndexed { i, app ->
        rows += Row.App(app, "fav", large = true, favoriteIndex = i)
    }
    rows += Row.Header(allAppsLabel)
    val letterIndex = LinkedHashMap<String, Int>()
    state.apps.forEach { app ->
        if (app.letter !in letterIndex) letterIndex[app.letter] = rows.size
        rows += Row.App(app, "all", large = false)
    }
    rows += Row.HiddenToggle
    if (state.hiddenUnlocked && state.hiddenApps.isNotEmpty()) {
        rows += Row.Header(hiddenLabel)
        state.hiddenApps.forEach { rows += Row.App(it, "hidden", large = false) }
    }
    return HomeModel(rows, letterIndex)
}

/** Edits the user can make from the long-press menu / hidden section. */
interface LauncherEdits {
    fun toggleFavorite(app: AppEntry)
    fun moveFavorite(app: AppEntry, delta: Int)
    fun setHidden(app: AppEntry, hidden: Boolean)
    fun lockHidden()
}

@Composable
fun LauncherScreen(vm: LauncherViewModel, homeEvents: Flow<Unit>, actions: LauncherActions) {
    val state by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val edits = remember(vm) {
        object : LauncherEdits {
            override fun toggleFavorite(app: AppEntry) = vm.toggleFavorite(app)
            override fun moveFavorite(app: AppEntry, delta: Int) = vm.moveFavorite(app, delta)
            override fun setHidden(app: AppEntry, hidden: Boolean) = vm.setHidden(app, hidden)
            override fun lockHidden() = vm.lockHidden()
        }
    }

    LaunchedEffect(homeEvents) {
        homeEvents.collect {
            vm.setQuery("")
            vm.lockHidden()
            focusManager.clearFocus()
            listState.animateScrollToItem(0)
        }
    }

    LauncherContent(
        state = state,
        query = query,
        onQueryChange = vm::setQuery,
        loadIcon = vm::icon,
        actions = actions,
        edits = edits,
        listState = listState,
    )
}

/** Stateless UI: everything comes in as parameters (also used for screenshot tests). */
@Composable
fun LauncherContent(
    state: UiState,
    query: String,
    onQueryChange: (String) -> Unit,
    loadIcon: suspend (AppEntry, Int) -> ImageBitmap?,
    actions: LauncherActions,
    edits: LauncherEdits,
    listState: LazyListState = rememberLazyListState(),
    initialActiveLetter: String? = null,
) {
    val menuFor: (AppEntry, Int) -> AppMenu = { app, favIndex ->
        val isFav = app.key in state.favoriteKeys
        val isHidden = state.hiddenApps.any { it.key == app.key }
        AppMenu(
            isFavorite = isFav,
            isHidden = isHidden,
            onToggleFavorite = { edits.toggleFavorite(app) },
            onMoveUp = if (favIndex > 0) ({ edits.moveFavorite(app, -1) }) else null,
            onMoveDown = if (favIndex >= 0 && favIndex < state.favorites.lastIndex) ({ edits.moveFavorite(app, +1) }) else null,
            onToggleHidden = { edits.setHidden(app, !isHidden) },
            onAppInfo = { actions.openAppInfo(app) },
            // Uninstall via ACTION_DELETE only works for the current user's apps;
            // work-profile apps go through App info instead.
            onUninstall = if (!app.isWorkProfile) ({ actions.uninstall(app) }) else null,
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.15f),
                    1f to Color.Black.copy(alpha = 0.55f),
                ),
            ),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (query.isBlank()) {
                    HomeList(state, listState, loadIcon, actions, menuFor, edits::lockHidden, initialActiveLetter)
                } else {
                    SearchResults(state.results, query, loadIcon, actions, menuFor)
                }
            }
            SearchField(
                query = query,
                onQueryChange = onQueryChange,
                onGo = {
                    val first = state.results.firstOrNull()
                    if (first != null) actions.launch(first) else if (query.isNotBlank()) actions.webSearch(query)
                },
            )
        }
    }
}

@Composable
private fun HomeList(
    state: UiState,
    listState: LazyListState,
    loadIcon: suspend (AppEntry, Int) -> ImageBitmap?,
    actions: LauncherActions,
    menuFor: (AppEntry, Int) -> AppMenu,
    onLockHidden: () -> Unit,
    initialActiveLetter: String? = null,
) {
    val allApps = stringResource(R.string.all_apps)
    val hidden = stringResource(R.string.hidden_apps)
    val model = remember(state, allApps, hidden) { buildHome(state, allApps, hidden) }
    val scope = rememberCoroutineScope()
    var activeLetter by remember { mutableStateOf(initialActiveLetter) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(model.rows, key = { it.key }, contentType = { it::class }) { row ->
                when (row) {
                    Row.Clock -> ClockHeader(onClick = actions::openClock)
                    is Row.Header -> SectionHeader(row.text)
                    is Row.App -> AppRow(
                        app = row.app,
                        large = row.large,
                        loadIcon = loadIcon,
                        onClick = { actions.launch(row.app) },
                        menu = menuFor(row.app, row.favoriteIndex),
                    )
                    Row.HiddenToggle -> HiddenToggle(
                        unlocked = state.hiddenUnlocked,
                        onClick = {
                            if (state.hiddenUnlocked) onLockHidden() else actions.requestUnlockHidden()
                        },
                    )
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
                    val index = letter?.let { model.letterIndex[it] } ?: return@AlphabetRail
                    scope.launch { listState.scrollToItem(index) }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight(0.8f),
            )
        }

        activeLetter?.let { letter ->
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 64.dp)
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(letter, style = TextStyle(color = Color.Black, fontSize = 34.sp, fontWeight = FontWeight.Medium))
            }
        }
    }
}

@Composable
private fun SearchResults(
    results: List<AppEntry>,
    query: String,
    loadIcon: suspend (AppEntry, Int) -> ImageBitmap?,
    actions: LauncherActions,
    menuFor: (AppEntry, Int) -> AppMenu,
) {
    // Reverse layout: the best match sits right above the search field / keyboard.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        reverseLayout = true,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(results, key = { it.key }) { app ->
            AppRow(
                app = app,
                large = false,
                loadIcon = loadIcon,
                onClick = { actions.launch(app) },
                menu = menuFor(app, -1),
            )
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
                style = TextStyle(color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp, shadow = LabelShadow),
            )
        }
    }
}

@Composable
private fun ClockHeader(onClick: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000)
        }
    }
    val time = remember(now) { DateFormat.getTimeFormat(context).format(Date(now)) }
    val date = remember(now) {
        val locale = Locale.getDefault()
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date(now))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 32.dp),
    ) {
        Text(time, style = TextStyle(color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Light, shadow = LabelShadow))
        Text(date, style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 18.sp, shadow = LabelShadow))
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text.uppercase(),
        modifier = Modifier.padding(start = 24.dp, top = 28.dp, bottom = 8.dp),
        style = TextStyle(
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.5.sp,
            shadow = LabelShadow,
        ),
    )
}

@Composable
private fun HiddenToggle(unlocked: Boolean, onClick: () -> Unit) {
    Text(
        text = stringResource(if (unlocked) R.string.lock_hidden_apps else R.string.hidden_apps),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        style = TextStyle(color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp, shadow = LabelShadow),
    )
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onGo: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        if (query.isEmpty()) {
            Text(
                stringResource(R.string.search_hint),
                style = TextStyle(color = Color.White.copy(alpha = 0.6f), fontSize = 18.sp),
            )
        }
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { onGo() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
