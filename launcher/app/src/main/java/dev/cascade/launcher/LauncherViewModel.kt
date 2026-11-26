package dev.cascade.launcher

import android.app.Application
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.AppRepository
import dev.cascade.launcher.data.SettingsStore
import dev.cascade.launcher.data.normalize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class UiState(
    val loaded: Boolean = false,
    val favorites: List<AppEntry> = emptyList(),
    /** Every visible (non-hidden) app, alphabetical. */
    val apps: List<AppEntry> = emptyList(),
    /** Hidden apps; empty unless unlocked. */
    val hiddenApps: List<AppEntry> = emptyList(),
    val hiddenUnlocked: Boolean = false,
    val favoriteKeys: Set<String> = emptySet(),
    val results: List<AppEntry> = emptyList(),
)

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository(app)
    private val settings = SettingsStore(app)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _hiddenUnlocked = MutableStateFlow(false)
    val hiddenUnlocked: StateFlow<Boolean> = _hiddenUnlocked.asStateFlow()

    val state: StateFlow<UiState> = combine(
        repo.apps(), settings.data, _query, _hiddenUnlocked,
    ) { apps, s, q, unlocked ->
        val byKey = apps.associateBy { it.key }
        val visible = apps.filter { it.key !in s.hidden }
        val hidden = if (unlocked) apps.filter { it.key in s.hidden } else emptyList()
        UiState(
            loaded = true,
            favorites = s.favorites.mapNotNull { byKey[it] }.filter { it.key !in s.hidden },
            apps = visible,
            hiddenApps = hidden,
            hiddenUnlocked = unlocked,
            favoriteKeys = s.favorites.toSet(),
            // Hidden apps are only searchable while unlocked.
            results = search(visible + hidden, q),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun setQuery(q: String) {
        _query.value = q
    }

    fun unlockHidden() {
        _hiddenUnlocked.value = true
    }

    fun lockHidden() {
        _hiddenUnlocked.value = false
    }

    fun toggleFavorite(app: AppEntry) = edit { s ->
        if (app.key in s.favorites) s.copy(favorites = s.favorites - app.key)
        else s.copy(favorites = s.favorites + app.key)
    }

    fun moveFavorite(app: AppEntry, delta: Int) = edit { s ->
        // Move relative to the favorites the user can actually see.
        val visible = state.value.favorites.map { it.key }
        val from = visible.indexOf(app.key)
        val to = from + delta
        if (from < 0 || to !in visible.indices) return@edit s
        val reordered = visible.toMutableList().apply { add(to, removeAt(from)) }
        s.copy(favorites = reordered + s.favorites.filter { it !in visible })
    }

    fun setHidden(app: AppEntry, hidden: Boolean) = edit { s ->
        s.copy(hidden = if (hidden) s.hidden + app.key else s.hidden - app.key)
    }

    suspend fun icon(app: AppEntry, sizePx: Int): ImageBitmap? = repo.icon(app, sizePx)

    fun launch(app: AppEntry) = repo.launch(app)

    fun openAppInfo(app: AppEntry) = repo.openAppInfo(app)

    private fun edit(transform: (dev.cascade.launcher.data.LauncherSettings) -> dev.cascade.launcher.data.LauncherSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    private fun search(candidates: List<AppEntry>, query: String): List<AppEntry> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        return candidates
            .mapNotNull { app -> score(app.searchKey, q)?.let { app to it } }
            .sortedBy { it.second } // stable: keeps alphabetical order within a rank
            .map { it.first }
    }

    private fun score(label: String, q: String): Int? {
        if (label.startsWith(q)) return 0
        val words = label.split(' ', '-', '.', '_').filter { it.isNotEmpty() }
        if (words.any { it.startsWith(q) }) return 1
        if (words.joinToString("") { it.take(1) }.startsWith(q)) return 2
        if (label.contains(q)) return 3
        return null
    }
}
