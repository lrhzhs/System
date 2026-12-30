package dev.cascade.launcher

import android.app.Application
import android.content.ComponentName
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.AppRepository
import dev.cascade.launcher.data.AppShortcut
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.Backup
import dev.cascade.launcher.data.DigestData
import dev.cascade.launcher.data.DigestStore
import dev.cascade.launcher.data.summarySuggestions
import dev.cascade.launcher.data.FOLDER_PREFIX
import dev.cascade.launcher.data.FocusPhase
import dev.cascade.launcher.data.FocusPreset
import dev.cascade.launcher.data.FocusSession
import dev.cascade.launcher.data.Folder
import dev.cascade.launcher.data.Goal
import dev.cascade.launcher.data.Habit
import dev.cascade.launcher.data.IconLook
import dev.cascade.launcher.data.IconStyle
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.data.NotificationMode
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.SettingsStore
import dev.cascade.launcher.data.TextSize
import dev.cascade.launcher.data.UsageRepository
import dev.cascade.launcher.data.UsageStats
import dev.cascade.launcher.data.WidgetSlot
import dev.cascade.launcher.data.addHabit
import dev.cascade.launcher.data.addToInbox
import dev.cascade.launcher.data.addToPlan
import dev.cascade.launcher.data.autoLook
import dev.cascade.launcher.data.captureTask
import dev.cascade.launcher.data.carryOverUndone
import dev.cascade.launcher.data.editInbox
import dev.cascade.launcher.data.editTask
import dev.cascade.launcher.data.endFocusSession
import dev.cascade.launcher.data.makeFrog
import dev.cascade.launcher.data.postponeTask
import dev.cascade.launcher.data.removeHabit
import dev.cascade.launcher.data.restoreHabit
import dev.cascade.launcher.data.restoreInbox
import dev.cascade.launcher.data.restoreTask
import dev.cascade.launcher.data.restoredFrom
import dev.cascade.launcher.data.rollOver
import dev.cascade.launcher.data.toggleHabit
import dev.cascade.launcher.data.toggleTask
import dev.cascade.launcher.notifications.DigestScheduler
import dev.cascade.launcher.notifications.FocusScheduler
import dev.cascade.launcher.notifications.NotificationDots
import dev.cascade.launcher.notifications.NotificationFilterService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One entry on the home screen: an app or a folder ("box") of apps. */
sealed interface HomeItem {
    val key: String

    data class App(val app: AppEntry) : HomeItem {
        override val key: String get() = app.key
    }

    data class FolderItem(val folder: Folder, val apps: List<AppEntry>) : HomeItem {
        override val key: String get() = FOLDER_PREFIX + folder.id
    }
}

data class UiState(
    val loaded: Boolean = false,
    val favorites: List<AppEntry> = emptyList(),
    /** Home screen in order: favorite apps and folders. */
    val homeItems: List<HomeItem> = emptyList(),
    /** Every visible (non-hidden) app, alphabetical. */
    val apps: List<AppEntry> = emptyList(),
    /** Hidden apps; empty unless unlocked. */
    val hiddenApps: List<AppEntry> = emptyList(),
    val hiddenUnlocked: Boolean = false,
    val favoriteKeys: Set<String> = emptySet(),
    val settings: LauncherSettings = LauncherSettings(),
    val digest: DigestData = DigestData(),
    /** This build has the notification filter at all; see app/build.gradle.kts. */
    val hasNotificationFilter: Boolean = true,
    /** The user granted notification access to the filter. */
    val notificationAccess: Boolean = false,
    /** Android 13+: we may post the summary notification. */
    val canPostNotifications: Boolean = true,
    /** The user granted usage access (screen time). */
    val usageAccess: Boolean = false,
    /** Foreground time today per package, in ms (only launchable apps, not Cascade). */
    val usage: Map<String, Long> = emptyMap(),
    /** How often each app was opened today. */
    val usageOpens: Map<String, Int> = emptyMap(),
    /** Total screen time per day for the last 7 days, oldest first; empty until loaded. */
    val usageWeek: List<Long> = emptyList(),
    /** Cascade is the phone's home app / its live wallpaper is active (for the set-up steps). */
    val isDefaultHome: Boolean = true,
    val wallpaperActive: Boolean = true,
    /** Packages with a notification waiting (for the dots); empty when dots are off. */
    val dots: Set<String> = emptySet(),
    /** Social feeds, games and news the user could move to the summary; empty once answered. */
    val summarySuggestions: List<AppEntry> = emptyList(),
) {
    fun usedMinutes(pkg: String): Int = ((usage[pkg] ?: 0L) / 60_000L).toInt()

    /** Minutes left today for an app with a limit, or null without a limit. */
    fun minutesLeft(pkg: String, today: String): Int? {
        val limit = settings.usageLimits[pkg] ?: return null
        return (limit + settings.extraFor(today, pkg) - usedMinutes(pkg)).coerceAtLeast(0)
    }
}

/** Besides the one frog. */
const val MAX_IMPORTANT = 2

private data class Access(
    val listener: Boolean = false,
    val post: Boolean = true,
    val defaultHome: Boolean = true,
    val wallpaper: Boolean = true,
    val usage: Boolean = false,
    val usageToday: UsageStats = UsageStats(),
    val usageHistory: List<Map<String, Long>> = emptyList(),
    /** Day the history was read; it is re-read once a day for the streaks. */
    val historyDate: String = "",
)

class LauncherViewModel(private val app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository(app)
    private val settings = SettingsStore(app)
    private val digestStore = DigestStore(app)
    private val usageRepo = UsageRepository(app)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _hiddenUnlocked = MutableStateFlow(false)
    val hiddenUnlocked: StateFlow<Boolean> = _hiddenUnlocked.asStateFlow()

    private val access = MutableStateFlow(Access())

    private val hasFilter = runCatching {
        app.packageManager.getServiceInfo(ComponentName(app, NotificationFilterService::class.java), 0)
    }.isSuccess

    /**
     * Stays subscribed as long as the launcher lives. Before, it was dropped after 5 s in another
     * app: every way home read all apps again, and an app updated meanwhile kept its old icon.
     */
    private val installed = repo.apps().shareIn(viewModelScope, SharingStarted.Lazily, replay = 1)

    private val _digestRequested = MutableStateFlow(false)
    val digestRequested: StateFlow<Boolean> = _digestRequested.asStateFlow()

    val state: StateFlow<UiState> = combine(
        combine(installed, settings.data, digestStore.data, _hiddenUnlocked) { installed, s, digest, unlocked ->
            val apps = customized(installed, s)
            val byKey = apps.associateBy { it.key }
            val visible = apps.filter { it.key !in s.hidden }
            val hidden = if (unlocked) apps.filter { it.key in s.hidden } else emptyList()
            UiState(
                loaded = true,
                favorites = s.favorites.mapNotNull { byKey[it] }.filter { it.key !in s.hidden },
                homeItems = s.favorites.mapNotNull { key ->
                    if (key.startsWith(FOLDER_PREFIX)) {
                        s.folder(key.removePrefix(FOLDER_PREFIX))?.let { f ->
                            HomeItem.FolderItem(f, f.apps.mapNotNull { byKey[it] }.filter { it.key !in s.hidden })
                        }
                    } else {
                        byKey[key]?.takeIf { it.key !in s.hidden }?.let { HomeItem.App(it) }
                    }
                },
                apps = visible,
                hiddenApps = hidden,
                hiddenUnlocked = unlocked,
                favoriteKeys = s.favorites.toSet(),
                settings = s,
                digest = digest,
            )
        },
        access,
        NotificationDots.packages,
    ) { ui, a, waiting ->
        val launchable = (ui.apps + ui.hiddenApps).mapTo(HashSet()) { it.component.packageName } - app.packageName
        ui.copy(
            hasNotificationFilter = hasFilter,
            notificationAccess = a.listener,
            canPostNotifications = a.post,
            usageAccess = a.usage,
            isDefaultHome = a.defaultHome,
            wallpaperActive = a.wallpaper,
            usage = a.usageToday.time.filterKeys { it in launchable },
            usageOpens = a.usageToday.opens.filterKeys { it in launchable },
            dots = if (a.listener && ui.settings.notificationDots) waiting else emptySet(),
            summarySuggestions = if (a.listener && !ui.settings.summarySetupDone) suggestions(ui) else emptyList(),
            usageWeek = a.usageHistory.map { day -> day.filterKeys { it in launchable }.values.sum() },
        )
    }
        // Sorting and matching up a few hundred apps is not for the thread that draws.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private val categories = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun suggestions(ui: UiState): List<AppEntry> {
        ui.apps.forEach { a ->
            categories.getOrPut(a.component.packageName) {
                runCatching { app.packageManager.getApplicationInfo(a.component.packageName, 0).category }.getOrDefault(-1)
            }
        }
        return summarySuggestions(ui.apps, categories, ui.settings.notificationModes)
    }

    init {
        viewModelScope.launch {
            delay(20_000) // long after the start
            repo.tidyIcons()
        }
    }

    // ---- search / hidden ------------------------------------------------------------

    fun setQuery(q: String) {
        _query.value = q
    }

    fun unlockHidden() {
        _hiddenUnlocked.value = true
    }

    fun lockHidden() {
        _hiddenUnlocked.value = false
    }

    // ---- favorites / hidden apps ----------------------------------------------------

    fun toggleFavorite(app: AppEntry) = edit { s ->
        if (app.key in s.favorites) s.copy(favorites = s.favorites - app.key)
        else s.copy(favorites = s.favorites + app.key)
    }

    /** Moves an app or folder on the home screen ([key] = app key or "folder:<id>"). */
    fun moveHomeItem(key: String, delta: Int) = edit { s ->
        // Move relative to the entries the user can actually see.
        val visible = state.value.homeItems.map { it.key }
        val from = visible.indexOf(key)
        val to = from + delta
        if (from < 0 || to !in visible.indices) return@edit s
        val reordered = visible.toMutableList().apply { add(to, removeAt(from)) }
        s.copy(favorites = reordered + s.favorites.filter { it !in visible })
    }

    fun setHidden(app: AppEntry, hidden: Boolean) = edit { s ->
        s.copy(hidden = if (hidden) s.hidden + app.key else s.hidden - app.key)
    }

    // ---- folders ("boxes" of apps on the home screen) -----------------------------------

    /**
     * Creates ([id] null) or updates a folder. Apps put into a folder leave the top level of
     * the home screen; a new folder takes the place of the first of its apps that was a
     * favorite. An empty folder is removed.
     */
    fun saveFolder(id: String?, name: String, apps: List<String>) = edit { s ->
        val cleanName = name.trim().take(40)
        if (apps.isEmpty()) return@edit if (id != null) removeFolder(s, id, restoreApps = false) else s
        val folderId = id ?: java.util.UUID.randomUUID().toString().take(8)
        val entry = FOLDER_PREFIX + folderId
        var favorites = s.favorites
        if (entry !in favorites) {
            val at = favorites.indexOfFirst { it in apps }.takeIf { it >= 0 } ?: favorites.size
            favorites = favorites.toMutableList().apply { add(at, entry) }
        }
        favorites = favorites.filter { it !in apps }
        val folder = Folder(folderId, cleanName, apps.distinct())
        val folders = if (s.folders.any { it.id == folderId }) s.folders.map { if (it.id == folderId) folder else it } else s.folders + folder
        s.copy(favorites = favorites, folders = folders)
    }

    fun addToFolder(id: String, appKey: String) = edit { s ->
        if (s.folder(id) == null) return@edit s
        s.copy(
            folders = s.folders.map { if (it.id == id) it.copy(apps = (it.apps + appKey).distinct()) else it },
            favorites = s.favorites - appKey,
        )
    }

    /** Dissolves a folder; its apps go back onto the home screen where the folder was. */
    fun deleteFolder(id: String) = edit { s -> removeFolder(s, id, restoreApps = true) }

    private fun removeFolder(s: LauncherSettings, id: String, restoreApps: Boolean): LauncherSettings {
        val f = s.folder(id) ?: return s
        val entry = FOLDER_PREFIX + id
        val back = if (restoreApps) f.apps.filter { it !in s.favorites } else emptyList()
        val favorites = s.favorites.flatMap { if (it == entry) back else listOf(it) }
        return s.copy(favorites = favorites, folders = s.folders.filter { it.id != id })
    }

    // ---- widgets --------------------------------------------------------------------

    suspend fun currentSettings(): LauncherSettings = settings.data.first()

    /** Chosen before Android's file window opens; used and forgotten when it comes back. */
    var backupPassword: CharArray? = null

    suspend fun lockedBackup(password: CharArray): ByteArray {
        val now = currentSettings()
        return withContext(Dispatchers.Default) { Backup.lock(now, password) }
    }

    /** @throws Backup.WrongPassword, @throws Backup.NotABackup; then nothing has changed. */
    suspend fun restoreBackup(file: ByteArray, password: CharArray) {
        val backup = withContext(Dispatchers.Default) { Backup.unlock(file, password) }
        settings.update { it.restoredFrom(backup) }
        FocusScheduler.reschedule(app)
        DigestScheduler.reschedule(app)
    }

    /** Adds a bound widget; for the quick slot, [onReplaced] receives the old id to delete. */
    fun addWidget(id: Int, slot: WidgetSlot, onReplaced: (Int) -> Unit) {
        viewModelScope.launch {
            var old = 0
            settings.update { s ->
                when (slot) {
                    WidgetSlot.QUICK -> {
                        old = s.quickWidget
                        s.copy(quickWidget = id)
                    }
                    WidgetSlot.TODAY -> {
                        old = s.todayWidget
                        s.copy(todayWidget = id)
                    }
                    WidgetSlot.PAGE -> s.copy(widgets = s.widgets + id)
                }
            }
            if (old != 0 && old != id) onReplaced(old)
        }
    }

    fun removeWidget(id: Int) = edit { s ->
        s.copy(
            widgets = s.widgets - id,
            widgetHeights = s.widgetHeights - id,
            quickWidget = if (s.quickWidget == id) 0 else s.quickWidget,
            todayWidget = if (s.todayWidget == id) 0 else s.todayWidget,
        )
    }

    fun moveWidget(id: Int, delta: Int) = edit { s ->
        val from = s.widgets.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in s.widgets.indices) return@edit s
        s.copy(widgets = s.widgets.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun setWidgetHeight(id: Int, heightDp: Int) = edit { s ->
        s.copy(widgetHeights = s.widgetHeights + (id to heightDp.coerceIn(80, 640)))
    }

    // ---- notifications --------------------------------------------------------------

    fun setNotificationMode(packageName: String, mode: NotificationMode) = edit { s ->
        s.copy(
            notificationModes = if (mode == NotificationMode.ALLOW) s.notificationModes - packageName
            else s.notificationModes + (packageName to mode),
        )
    }

    fun addDigestTime(minuteOfDay: Int) = editAndReschedule { s ->
        s.copy(digestTimes = (s.digestTimes + minuteOfDay).distinct().sorted())
    }

    fun removeDigestTime(minuteOfDay: Int) = editAndReschedule { s ->
        s.copy(digestTimes = s.digestTimes - minuteOfDay)
    }

    fun clearDigest() {
        viewModelScope.launch {
            digestStore.clearDelivered()
            DigestScheduler.cancelNotification(app)
        }
    }

    /** Removes a chat or notification from the summary (swiped away, or opened). */
    fun dismissDigestItems(ids: Set<Long>) {
        viewModelScope.launch { if (digestStore.removeDelivered(ids)) DigestScheduler.cancelNotification(app) }
    }

    /** Removes all of one app's notifications from the summary (swipe on the app). */
    fun dismissDigestApp(packageName: String) {
        viewModelScope.launch { if (digestStore.removeDeliveredApp(packageName)) DigestScheduler.cancelNotification(app) }
    }

    /** Releases what is waiting for the next summary time right now. */
    fun deliverDigestNow() {
        viewModelScope.launch { digestStore.deliver() }
    }

    // ---- focus mode -----------------------------------------------------------------

    fun startFocus(minutes: Int) = editAndReschedule { s ->
        s.copy(focusUntil = System.currentTimeMillis() + minutes * 60_000L)
    }

    /** Ends focus early and shows what was held back during it. */
    fun stopFocus() {
        viewModelScope.launch {
            settings.update { it.copy(focusUntil = 0) }
            digestStore.deliver()
            DigestScheduler.reschedule(app)
        }
    }

    // ---- today's goals / mindful pause ----------------------------------------------

    private fun today() = java.time.LocalDate.now().toString()

    /** Adds the frog (only one) or an important task (at most [MAX_IMPORTANT]). */
    fun addGoal(text: String, frog: Boolean) = edit { old ->
        val s = old.rollOver(today())
        val full = if (frog) s.goals.any { it.frog } else s.goals.count { !it.frog } >= MAX_IMPORTANT
        if (text.isBlank() || full) s else s.copy(goals = s.goals + Goal(text.trim().take(80), frog = frog))
    }

    fun toggleGoal(index: Int) = edit { it.toggleTask(index, today()) }

    fun removeGoal(index: Int) = edit { old ->
        val s = old.rollOver(today())
        s.copy(goals = s.goals.filterIndexed { i, _ -> i != index })
    }

    fun editGoal(index: Int, text: String) = edit { it.editTask(index, text, today()) }

    fun makeFrog(index: Int) = edit { it.makeFrog(index, today()) }

    fun postponeGoal(index: Int) = edit { it.postponeTask(index, today()) }

    fun restoreGoal(index: Int, goal: Goal) = edit { it.restoreTask(index, goal, today(), MAX_IMPORTANT) }

    fun editInbox(index: Int, text: String) = edit { it.editInbox(index, text) }

    fun restoreInbox(index: Int, text: String) = edit { it.restoreInbox(index, text) }

    // ---- routines -------------------------------------------------------------------

    fun addHabit(name: String) = edit { it.addHabit(java.util.UUID.randomUUID().toString().take(8), name) }

    fun toggleHabit(id: String) = edit { it.toggleHabit(id, today()) }

    fun removeHabit(id: String) = edit { it.removeHabit(id) }

    fun restoreHabit(index: Int, habit: Habit) = edit { it.restoreHabit(index, habit) }

    fun setSceneDaylight(on: Boolean) = edit { it.copy(sceneDaylight = on) }

    fun setNotificationDots(on: Boolean) = edit { it.copy(notificationDots = on) }

    fun setShowGoals(show: Boolean) = edit { it.copy(showGoals = show) }

    fun setRailLeft(left: Boolean) = edit { it.copy(railLeft = left) }
    fun setSceneAccent(on: Boolean) = edit { it.copy(sceneAccent = on) }

    fun toggleMindful(packageName: String) = edit { s ->
        s.copy(mindfulApps = if (packageName in s.mindfulApps) s.mindfulApps - packageName else s.mindfulApps + packageName)
    }

    fun recordResisted() = edit { s ->
        val t = today()
        s.copy(resistedCount = s.resistedFor(t) + 1, resistedDate = t)
    }

    // ---- appearance -----------------------------------------------------------------

    /** Theme + scene: decides system bar colors and whether the wallpaper shows. */
    val windowStyle: Flow<Pair<AppTheme, Scene>> =
        settings.data.map { it.theme to it.scene }.distinctUntilChanged()

    fun setScene(scene: Scene) = edit { it.copy(scene = scene) }

    fun setAnimateScene(animate: Boolean) = edit { it.copy(animateScene = animate) }

    /** Changes to the look (theme, icons, fonts, gestures, …): see data/Looks.kt. */
    fun change(transform: (LauncherSettings) -> LauncherSettings) = edit(transform)

    /** Switches between the day and the evening look when it is time. */
    fun checkAutoLook() = edit { it.autoLook(java.time.LocalTime.now().run { hour * 60 + minute }) }

    suspend fun shortcuts(app: AppEntry): List<AppShortcut> = repo.shortcuts(app)

    fun launchShortcut(app: AppEntry, shortcut: AppShortcut) = repo.launchShortcut(app, shortcut)

    /** The user's own names and icons; renamed apps move to their new place in the alphabet. */
    private fun customized(apps: List<AppEntry>, s: LauncherSettings): List<AppEntry> {
        if (s.appNames.isEmpty() && s.appIcons.isEmpty()) return apps
        val own = apps.map { it.customized(s.appNames[it.key], s.appIcons[it.key]) }
        if (s.appNames.isEmpty()) return own
        val collator = java.text.Collator.getInstance().apply { strength = java.text.Collator.PRIMARY }
        return own.sortedWith(compareBy(collator) { it.label })
    }

    fun setAccess(listener: Boolean, post: Boolean, defaultHome: Boolean, wallpaper: Boolean) {
        checkAutoLook()
        access.update { it.copy(listener = listener, post = post, defaultHome = defaultHome, wallpaper = wallpaper) }
        refreshUsage()
        settleFocus()
        // First look at the phone on a new day: unfinished tasks move to "Später".
        edit { it.rollOver(today()) }
    }

    // ---- screen time / limits --------------------------------------------------------

    /**
     * Re-reads today's screen time (on every return to the home screen). With [withHistory]
     * (the screen-time page) also the last 7 days, for the week chart.
     */
    fun refreshUsage(withHistory: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val granted = usageRepo.hasAccess()
            val today = if (granted) usageRepo.today() else UsageStats()
            val day = today()
            // The week is needed for the streaks on home too: read it at least once a day.
            val history = if (granted && (withHistory || access.value.historyDate != day)) usageRepo.history() else null
            access.update {
                it.copy(
                    usage = granted,
                    usageToday = today,
                    usageHistory = history ?: it.usageHistory.takeIf { granted }.orEmpty(),
                    historyDate = if (history != null) day else it.historyDate,
                )
            }
        }
    }

    /** Daily limit in minutes; 0 removes it. */
    fun setUsageLimit(packageName: String, minutes: Int) = edit { s ->
        s.copy(usageLimits = if (minutes <= 0) s.usageLimits - packageName else s.usageLimits + (packageName to minutes))
    }

    fun addExtraMinutes(packageName: String, minutes: Int) = edit { s ->
        val t = today()
        val current = if (s.extraDate == t) s.extraMinutes else emptyMap()
        s.copy(extraMinutes = current + (packageName to (current[packageName] ?: 0) + minutes), extraDate = t)
    }

    // ---- 3.0 productivity: focus sessions, plan, inbox, goals ---------------------------

    /** Starts a focus session (Pomodoro) for [task]; [preset] null = the one from settings. */
    fun startFocusSession(task: String, preset: FocusPreset?) = editFocus { s ->
        val now = System.currentTimeMillis()
        val p = preset ?: s.focusPreset
        val ended = s.endFocusSession(now, today())
        ended.copy(
            focusSession = FocusSession(now, p.focusMin, p.breakMin, s.focusRounds, task.trim().take(80)),
            focusUntil = 0,
            focusPreset = p,
        )
    }

    fun pauseFocusSession() = editFocus { s -> s.copy(focusSession = s.focusSession?.pause(System.currentTimeMillis())) }

    fun resumeFocusSession() = editFocus { s -> s.copy(focusSession = s.focusSession?.resume(System.currentTimeMillis())) }

    /** Stops the session, books the focus time and shows what was held back. */
    fun stopFocusSession() {
        viewModelScope.launch {
            settings.update { it.endFocusSession(System.currentTimeMillis(), today()).copy(focusUntil = 0) }
            digestStore.deliver()
            FocusScheduler.cancelNotification(app)
            FocusScheduler.reschedule(app)
            DigestScheduler.reschedule(app)
        }
    }

    /** A session whose last phase ended while the launcher was away is booked on return. */
    private fun settleFocus() {
        viewModelScope.launch {
            val s = settings.data.first()
            val now = System.currentTimeMillis()
            if (s.focusSession?.phaseAt(now)?.kind == FocusPhase.Kind.DONE) {
                settings.update { it.endFocusSession(now, today()) }
                digestStore.deliver()
                FocusScheduler.reschedule(app)
            }
        }
    }

    fun setFocusPreset(preset: FocusPreset) = edit { it.copy(focusPreset = preset) }

    fun setFocusRounds(rounds: Int) = edit { it.copy(focusRounds = rounds.coerceIn(1, 12)) }

    fun setScreenGoal(minutes: Int) = edit { it.copy(screenGoal = minutes.coerceAtLeast(0)) }

    /** Wind-down from [start] to [end] (minutes of the day); start -1 = off. */
    fun setWindDown(start: Int, end: Int) = edit { it.copy(windDownStart = start, windDownEnd = end) }

    fun setEveningReview(on: Boolean) = edit { it.copy(eveningReview = on) }

    /** From search: next free Today slot, else the "Später" inbox. */
    fun captureTask(text: String) = edit { s -> s.captureTask(text, today(), MAX_IMPORTANT).first }

    fun addToInbox(text: String) = edit { it.addToInbox(text) }

    fun removeInbox(index: Int) = edit { s -> s.copy(inbox = s.inbox.filterIndexed { i, _ -> i != index }) }

    /** Moves an inbox item into today (frog or important) if there is room. */
    fun promoteInbox(index: Int, frog: Boolean) = edit { old ->
        val text = old.inbox.getOrNull(index) ?: return@edit old
        val s = old.rollOver(today())
        val full = if (frog) s.goals.any { it.frog } else s.goals.count { !it.frog } >= MAX_IMPORTANT
        if (full) s else s.copy(goals = s.goals + Goal(text, frog = frog), inbox = s.inbox - text)
    }

    private fun tomorrow() = java.time.LocalDate.now().plusDays(1).toString()

    fun addPlan(text: String, frog: Boolean) = edit { it.addToPlan(text, frog, tomorrow(), MAX_IMPORTANT) }

    fun removePlan(index: Int) = edit { s ->
        val plan = s.planFor(tomorrow())
        if (index !in plan.indices) s else s.copy(plan = plan.filterIndexed { i, _ -> i != index }, planDate = tomorrow())
    }

    fun carryOverUndone() = edit { it.carryOverUndone(today(), tomorrow(), MAX_IMPORTANT) }

    fun requestDigest() {
        _digestRequested.value = true
    }

    fun consumeDigestRequest() {
        _digestRequested.value = false
    }

    // ---- launching ------------------------------------------------------------------

    suspend fun icon(app: AppEntry, sizePx: Int, look: IconLook): ImageBitmap? =
        repo.icon(app, sizePx, look)

    fun cachedIcon(app: AppEntry, sizePx: Int, look: IconLook): ImageBitmap? =
        repo.cachedIcon(app, sizePx, look)

    fun launch(app: AppEntry) = repo.launch(app)

    fun launchPackage(packageName: String): Boolean = repo.launchPackage(packageName)

    fun openAppInfo(app: AppEntry) = repo.openAppInfo(app)

    private fun edit(transform: (LauncherSettings) -> LauncherSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    private fun editFocus(transform: (LauncherSettings) -> LauncherSettings) {
        viewModelScope.launch {
            settings.update(transform)
            FocusScheduler.reschedule(app)
            DigestScheduler.reschedule(app)
        }
    }

    private fun editAndReschedule(transform: (LauncherSettings) -> LauncherSettings) {
        viewModelScope.launch {
            settings.update(transform)
            DigestScheduler.reschedule(app)
        }
    }
}
