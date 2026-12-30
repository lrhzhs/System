package dev.cascade.launcher.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

/** What happens to an app's notifications. */
enum class NotificationMode {
    /** Shown normally. */
    ALLOW,

    /** Removed right away and collected into the summary shown at the summary times. */
    SUMMARY,

    /** Removed right away and discarded. */
    BLOCK,
}

/** Color themes; see ui/Theme.kt for the palettes. */
enum class AppTheme { AMOLED, GRAPHITE, MIDNIGHT, FOREST, SAND, WALLPAPER }

enum class IconStyle {
    /** Only the symbol, in the text colour. */
    MONOCHROME,
    /** The apps' own icons, all in the same outline. */
    COLOR,
    NONE,
    /** Tile in the accent colour with a dark symbol. */
    THEMED,
    /** Dark tile, symbol in the accent colour. */
    DARK,
    /** See-through tile, light symbol. */
    GLASS,
    /** Soft tile in each app's own colour. */
    PASTEL,
}

enum class TextSize(val scale: Float) { SMALL(0.9f), NORMAL(1f), LARGE(1.15f) }

/** Animated background scenes (in the launcher and as live wallpaper); see scene/. */
enum class Scene { NONE, LAKE, VILLAGE, MAGIC, FOREST, NIGHT, OCEAN, AURORA, SNOW, SAKURA, DESERT, CITY, NEBULA, AUTUMN, LAVENDER, UNDERWATER, CABIN, CAMPFIRE, WINDOW, LANTERNS }

/**
 * One of today's tasks: one "frog" (the hardest, most important task, done first; from
 * "Eat That Frog") and up to two other important tasks.
 */
data class Goal(val text: String, val done: Boolean = false, val frog: Boolean = false)

/** A box on the home screen holding several apps; it opens as a small window. */
data class Folder(val id: String, val name: String, val apps: List<String>)

/** Favorites entries starting with this are folders ("folder:<id>"), not apps. */
const val FOLDER_PREFIX = "folder:"

/** Where a newly added widget goes. */
enum class WidgetSlot { PAGE, QUICK, TODAY }

/** Default summary times: 12:00 and 18:00. */
val DEFAULT_DIGEST_TIMES = listOf(12 * 60, 18 * 60)

data class LauncherSettings(
    /** Ordered list of app keys pinned to the home page. */
    /** Home screen order: app keys and "folder:<id>" entries. */
    val favorites: List<String> = emptyList(),
    val folders: List<Folder> = emptyList(),
    /** App keys only visible after biometric / screen-lock confirmation. */
    val hidden: Set<String> = emptySet(),
    /** App widget ids on the widgets page, top to bottom. */
    val widgets: List<Int> = emptyList(),
    /** Height chosen by the user per widget id, in dp. */
    val widgetHeights: Map<Int, Int> = emptyMap(),
    /** Widget behind the round button on the home page; 0 = none. */
    val quickWidget: Int = 0,
    /** Per package; packages not listed are [NotificationMode.ALLOW]. */
    val notificationModes: Map<String, NotificationMode> = emptyMap(),
    /** Minutes after midnight at which the summary is delivered. */
    val digestTimes: List<Int> = DEFAULT_DIGEST_TIMES,
    val theme: AppTheme = AppTheme.AMOLED,
    val iconStyle: IconStyle = IconStyle.MONOCHROME,
    val textSize: TextSize = TextSize.NORMAL,
    /** Focus mode is on until this time (epoch millis); 0 = off. */
    val focusUntil: Long = 0,
    val scene: Scene = Scene.NONE,
    val animateScene: Boolean = true,
    /** Packages that get a breathing pause before they open. */
    val mindfulApps: Set<String> = emptySet(),
    val showGoals: Boolean = true,
    /** A–Z rail on the left edge instead of the right. */
    val railLeft: Boolean = false,
    /** The A–Z rail is on the home page too, not only beside the app list. */
    val railOnHome: Boolean = true,
    /** With a scene: accent colour picked to match the background. */
    val sceneAccent: Boolean = true,
    /** Widget shown as the home "Today" card instead of own tasks (e.g. ForestTask); 0 = own tasks. */
    val todayWidget: Int = 0,
    /** Today's goals; only valid on [goalsDate] (ISO date), so they reset each day. */
    val goals: List<Goal> = emptyList(),
    val goalsDate: String = "",
    /** How often the user chose "Not now" in the pause, on [resistedDate]. */
    val resistedCount: Int = 0,
    val resistedDate: String = "",
    /** Daily limit in minutes per package. */
    val usageLimits: Map<String, Int> = emptyMap(),
    /** "5 more minutes" granted today, per package; only valid on [extraDate]. */
    val extraMinutes: Map<String, Int> = emptyMap(),
    val extraDate: String = "",
    // ---- 3.0 productivity ----
    /** Running focus session (Pomodoro); null = none. */
    val focusSession: FocusSession? = null,
    /** Lengths used when a session starts. */
    val focusPreset: FocusPreset = FocusPreset.SHORT,
    val focusRounds: Int = DEFAULT_FOCUS_ROUNDS,
    /** Focus minutes and finished rounds per day (ISO date), last 14 days. */
    val focusLog: Map<String, Int> = emptyMap(),
    val focusRoundsLog: Map<String, Int> = emptyMap(),
    /** Days (ISO) on which the frog was done; for the streak. */
    val frogDays: Set<String> = emptySet(),
    /** Daily screen-time goal in minutes; 0 = none. */
    val screenGoal: Int = 0,
    /** Tasks planned for [planDate] (tomorrow, when planned in the evening review). */
    val plan: List<Goal> = emptyList(),
    val planDate: String = "",
    /** "Später": captured ideas that are not for today. */
    val inbox: List<String> = emptyList(),
    /** Wind-down ("Schlafenszeit") from / to, minutes of the day; start -1 = off. */
    val windDownStart: Int = -1,
    val windDownEnd: Int = 6 * 60,
    /** Evening card (from 19:00) that opens the day's review. */
    val eveningReview: Boolean = true,
    // ---- 4.0 tasks and comfort ----
    /** Daily routines, shown under the tasks. */
    val habits: List<Habit> = emptyList(),
    /** Finished tasks per day (ISO date), last 14 days. */
    val taskLog: Map<String, Int> = emptyMap(),
    /** The scene's light follows the time of day (warm mornings, darker nights). */
    val sceneDaylight: Boolean = true,
    /** 3D scenes move when the phone is tilted. */
    val tiltScene: Boolean = true,
    /** Small dot on apps with a new notification (needs notification access). */
    val notificationDots: Boolean = true,
    // ---- 5.0 the whole phone as one theme ----
    val iconShape: IconShape = IconShape.SQUIRCLE,
    val font: FontStyle = FontStyle.SYSTEM,
    val clockStyle: ClockStyle = ClockStyle.CLASSIC,
    val homeLayout: HomeLayout = HomeLayout.LIST,
    /** Looks the user saved. */
    val ownLooks: List<Look> = emptyList(),
    /** Change between [dayLook] and [nightLook] by the clock. */
    val autoLooks: Boolean = false,
    val dayLook: String = DEFAULT_DAY_LOOK,
    val nightLook: String = DEFAULT_NIGHT_LOOK,
    /** Minutes of the day. */
    val nightLookFrom: Int = 19 * 60,
    /** "day" / "night": which of the two was applied last. */
    val autoPhase: String = "",
    /** Own names and icons per app key; see [ICON_ORIGINAL]. */
    val appNames: Map<String, String> = emptyMap(),
    val appIcons: Map<String, String> = emptyMap(),
    val swipeDown: HomeGesture = HomeGesture.NOTIFICATIONS,
    val doubleTap: HomeGesture = HomeGesture.NONE,
    /** The user closed the "finish setting up" card. */
    val setupHidden: Boolean = false,
    // ---- 5.5 summary ----
    /** The delivered summary as a card on the home page; off = only a small button with the number. */
    val digestCard: Boolean = true,
    /** The user has answered (or closed) the suggestions for the summary. */
    val summarySetupDone: Boolean = false,
) {
    /** Today's goals; on a new day, the plan made for it the evening before. */
    fun planFor(date: String): List<Goal> = if (planDate == date) plan else emptyList()

    fun windDownAt(minuteOfDay: Int): Boolean = inWindDown(windDownStart, windDownEnd, minuteOfDay)

    fun extraFor(today: String, pkg: String): Int = if (extraDate == today) extraMinutes[pkg] ?: 0 else 0

    fun goalsFor(today: String): List<Goal> = when {
        goalsDate == today -> goals
        else -> planFor(today)
    }

    fun resistedFor(today: String): Int = if (resistedDate == today) resistedCount else 0

    fun modeFor(packageName: String) = notificationModes[packageName] ?: NotificationMode.ALLOW

    /** Notifications are held back: timed focus, or the focus phase of a running session. */
    fun focusActive(now: Long = System.currentTimeMillis()) =
        focusUntil > now || focusSession?.let { !it.paused && it.phaseAt(now).kind == FocusPhase.Kind.FOCUS } == true

    fun isFavoritePackage(packageName: String) =
        favorites.any { it.startsWith("$packageName/") } ||
            folders.any { f -> f.apps.any { it.startsWith("$packageName/") } }

    fun folder(id: String): Folder? = folders.firstOrNull { it.id == id }

    /**
     * The mode actually applied: during focus, apps on Allow go to the summary too —
     * except favorites, which stay reachable.
     */
    fun effectiveMode(packageName: String, now: Long = System.currentTimeMillis()): NotificationMode {
        val mode = modeFor(packageName)
        return if (mode == NotificationMode.ALLOW && focusActive(now) && !isFavoritePackage(packageName)) {
            NotificationMode.SUMMARY
        } else {
            mode
        }
    }
}

private inline fun <reified E : Enum<E>> JSONObject.enumOr(name: String, default: E): E =
    runCatching { enumValueOf<E>(getString(name)) }.getOrDefault(default)

internal fun encodeSettings(s: LauncherSettings): JSONObject = JSONObject()
    .put("v", 2)
    .put("favorites", JSONArray(s.favorites))
    .put("folders", JSONArray(s.folders.map { JSONObject().put("id", it.id).put("name", it.name).put("apps", JSONArray(it.apps)) }))
    .put("hidden", JSONArray(s.hidden.toList()))
    .put("widgets", JSONArray(s.widgets))
    .put("widgetHeights", JSONObject().apply { s.widgetHeights.forEach { (id, h) -> put(id.toString(), h) } })
    .put("quickWidget", s.quickWidget)
    .put("notificationModes", JSONObject().apply { s.notificationModes.forEach { (p, m) -> put(p, m.name) } })
    .put("digestTimes", JSONArray(s.digestTimes))
    .put("theme", s.theme.name)
    .put("iconStyle", s.iconStyle.name)
    .put("textSize", s.textSize.name)
    .put("focusUntil", s.focusUntil)
    .put("scene", s.scene.name)
    .put("animateScene", s.animateScene)
    .put("mindfulApps", JSONArray(s.mindfulApps.toList()))
    .put("showGoals", s.showGoals)
    .put("railLeft", s.railLeft)
    .put("railOnHome", s.railOnHome)
    .put("sceneAccent", s.sceneAccent)
    .put("todayWidget", s.todayWidget)
    .put("goals", JSONArray(s.goals.map { JSONObject().put("t", it.text).put("d", it.done).put("f", it.frog) }))
    .put("goalsDate", s.goalsDate)
    .put("resistedCount", s.resistedCount)
    .put("resistedDate", s.resistedDate)
    .put("usageLimits", JSONObject().apply { s.usageLimits.forEach { (p, m) -> put(p, m) } })
    .put("extraMinutes", JSONObject().apply { s.extraMinutes.forEach { (p, m) -> put(p, m) } })
    .put("extraDate", s.extraDate)
    .put("focusSession", s.focusSession?.let {
        JSONObject().put("start", it.startedAt).put("f", it.focusMin).put("b", it.breakMin).put("r", it.rounds)
            .put("task", it.task).put("pausedAt", it.pausedAt).put("pausedMs", it.pausedMs)
    })
    .put("focusPreset", s.focusPreset.name)
    .put("focusRounds", s.focusRounds)
    .put("focusLog", JSONObject().apply { s.focusLog.forEach { (d, m) -> put(d, m) } })
    .put("focusRoundsLog", JSONObject().apply { s.focusRoundsLog.forEach { (d, m) -> put(d, m) } })
    .put("frogDays", JSONArray(s.frogDays.toList()))
    .put("screenGoal", s.screenGoal)
    .put("plan", JSONArray(s.plan.map { JSONObject().put("t", it.text).put("d", it.done).put("f", it.frog) }))
    .put("planDate", s.planDate)
    .put("inbox", JSONArray(s.inbox))
    .put("windDownStart", s.windDownStart)
    .put("windDownEnd", s.windDownEnd)
    .put("eveningReview", s.eveningReview)
    .put("habits", JSONArray(s.habits.map { JSONObject().put("id", it.id).put("n", it.name).put("d", JSONArray(it.days.toList())) }))
    .put("taskLog", JSONObject().apply { s.taskLog.forEach { (d, n) -> put(d, n) } })
    .put("sceneDaylight", s.sceneDaylight)
    .put("tiltScene", s.tiltScene)
    .put("notificationDots", s.notificationDots)
    .put("digestCard", s.digestCard)
    .put("summarySetupDone", s.summarySetupDone)
    .put("iconShape", s.iconShape.name)
    .put("font", s.font.name)
    .put("clockStyle", s.clockStyle.name)
    .put("homeLayout", s.homeLayout.name)
    .put("ownLooks", JSONArray(s.ownLooks.map(::encodeLook)))
    .put("autoLooks", s.autoLooks)
    .put("dayLook", s.dayLook)
    .put("nightLook", s.nightLook)
    .put("nightLookFrom", s.nightLookFrom)
    .put("autoPhase", s.autoPhase)
    .put("appNames", JSONObject().apply { s.appNames.forEach { (k, n) -> put(k, n) } })
    .put("appIcons", JSONObject().apply { s.appIcons.forEach { (k, i) -> put(k, i) } })
    .put("swipeDown", s.swipeDown.name)
    .put("doubleTap", s.doubleTap.name)
    .put("setupHidden", s.setupHidden)

private fun encodeLook(l: Look): JSONObject = JSONObject()
    .put("id", l.id).put("name", l.name).put("scene", l.scene.name).put("theme", l.theme.name)
    .put("icons", l.icons.name).put("shape", l.shape.name).put("font", l.font.name)
    .put("clock", l.clock.name).put("layout", l.layout.name)

private fun decodeLook(o: JSONObject) = Look(
    id = o.optString("id"),
    name = o.optString("name"),
    scene = o.enumOr("scene", Scene.NONE),
    theme = o.enumOr("theme", AppTheme.AMOLED),
    icons = o.enumOr("icons", IconStyle.MONOCHROME),
    shape = o.enumOr("shape", IconShape.SQUIRCLE),
    font = o.enumOr("font", FontStyle.SYSTEM),
    clock = o.enumOr("clock", ClockStyle.CLASSIC),
    layout = o.enumOr("layout", HomeLayout.LIST),
)

internal fun decodeSettings(o: JSONObject): LauncherSettings {
    val heights = o.optJSONObject("widgetHeights")
    val modes = o.optJSONObject("notificationModes")
    return LauncherSettings(
        favorites = o.optJSONArray("favorites").strings().distinct(),
        folders = o.optJSONArray("folders")?.let { a ->
            List(a.length()) { i ->
                a.getJSONObject(i).let { Folder(it.optString("id"), it.optString("name"), it.optJSONArray("apps").strings().distinct()) }
            }
        }.orEmpty(),
        hidden = o.optJSONArray("hidden").strings().toSet(),
        widgets = o.optJSONArray("widgets").ints().distinct(),
        widgetHeights = heights?.keys()?.asSequence()
            ?.mapNotNull { k -> k.toIntOrNull()?.let { it to heights.getInt(k) } }
            ?.toMap().orEmpty(),
        quickWidget = o.optInt("quickWidget", 0),
        notificationModes = modes?.keys()?.asSequence()
            ?.mapNotNull { p -> runCatching { p to NotificationMode.valueOf(modes.getString(p)) }.getOrNull() }
            ?.toMap().orEmpty(),
        digestTimes = if (o.has("digestTimes")) o.optJSONArray("digestTimes").ints().distinct().sorted()
        else DEFAULT_DIGEST_TIMES,
        theme = o.enumOr("theme", AppTheme.AMOLED),
        iconStyle = o.enumOr("iconStyle", IconStyle.MONOCHROME),
        textSize = o.enumOr("textSize", TextSize.NORMAL),
        focusUntil = o.optLong("focusUntil", 0),
        scene = o.enumOr("scene", Scene.NONE),
        animateScene = o.optBoolean("animateScene", true),
        mindfulApps = o.optJSONArray("mindfulApps").strings().toSet(),
        showGoals = o.optBoolean("showGoals", true),
        railLeft = o.optBoolean("railLeft", false),
        railOnHome = o.optBoolean("railOnHome", true),
        sceneAccent = o.optBoolean("sceneAccent", true),
        todayWidget = o.optInt("todayWidget", 0),
        goals = o.optJSONArray("goals")?.let { a ->
            List(a.length()) { i -> a.getJSONObject(i).let { Goal(it.optString("t"), it.optBoolean("d"), it.optBoolean("f")) } }
        }.orEmpty(),
        goalsDate = o.optString("goalsDate"),
        resistedCount = o.optInt("resistedCount"),
        resistedDate = o.optString("resistedDate"),
        usageLimits = o.optJSONObject("usageLimits").intMap(),
        extraMinutes = o.optJSONObject("extraMinutes").intMap(),
        extraDate = o.optString("extraDate"),
        focusSession = o.optJSONObject("focusSession")?.let {
            FocusSession(
                startedAt = it.optLong("start"),
                focusMin = it.optInt("f", 25).coerceIn(1, 180),
                breakMin = it.optInt("b", 5).coerceIn(0, 60),
                rounds = it.optInt("r", DEFAULT_FOCUS_ROUNDS).coerceIn(1, 12),
                task = it.optString("task"),
                pausedAt = it.optLong("pausedAt"),
                pausedMs = it.optLong("pausedMs"),
            )
        },
        focusPreset = o.enumOr("focusPreset", FocusPreset.SHORT),
        focusRounds = o.optInt("focusRounds", DEFAULT_FOCUS_ROUNDS).coerceIn(1, 12),
        focusLog = o.optJSONObject("focusLog").intMap(),
        focusRoundsLog = o.optJSONObject("focusRoundsLog").intMap(),
        frogDays = o.optJSONArray("frogDays").strings().toSet(),
        screenGoal = o.optInt("screenGoal", 0).coerceAtLeast(0),
        plan = o.optJSONArray("plan")?.let { a ->
            List(a.length()) { i -> a.getJSONObject(i).let { Goal(it.optString("t"), it.optBoolean("d"), it.optBoolean("f")) } }
        }.orEmpty(),
        planDate = o.optString("planDate"),
        inbox = o.optJSONArray("inbox").strings(),
        windDownStart = o.optInt("windDownStart", -1),
        windDownEnd = o.optInt("windDownEnd", 6 * 60),
        eveningReview = o.optBoolean("eveningReview", true),
        habits = o.optJSONArray("habits")?.let { a ->
            List(a.length()) { i -> a.getJSONObject(i).let { Habit(it.optString("id"), it.optString("n"), it.optJSONArray("d").strings().toSet()) } }
        }.orEmpty(),
        taskLog = o.optJSONObject("taskLog").intMap(),
        sceneDaylight = o.optBoolean("sceneDaylight", true),
        tiltScene = o.optBoolean("tiltScene", true),
        notificationDots = o.optBoolean("notificationDots", true),
        digestCard = o.optBoolean("digestCard", true),
        summarySetupDone = o.optBoolean("summarySetupDone"),
        iconShape = o.enumOr("iconShape", IconShape.SQUIRCLE),
        font = o.enumOr("font", FontStyle.SYSTEM),
        clockStyle = o.enumOr("clockStyle", ClockStyle.CLASSIC),
        homeLayout = o.enumOr("homeLayout", HomeLayout.LIST),
        ownLooks = o.optJSONArray("ownLooks")?.let { a -> List(a.length()) { decodeLook(a.getJSONObject(it)) } }.orEmpty(),
        autoLooks = o.optBoolean("autoLooks", false),
        dayLook = o.optString("dayLook", DEFAULT_DAY_LOOK),
        nightLook = o.optString("nightLook", DEFAULT_NIGHT_LOOK),
        nightLookFrom = o.optInt("nightLookFrom", 19 * 60).coerceIn(DAY_LOOK_FROM + 60, 24 * 60),
        autoPhase = o.optString("autoPhase"),
        appNames = o.optJSONObject("appNames").stringMap(),
        appIcons = o.optJSONObject("appIcons").stringMap(),
        swipeDown = o.enumOr("swipeDown", HomeGesture.NOTIFICATIONS),
        doubleTap = o.enumOr("doubleTap", HomeGesture.NONE),
        setupHidden = o.optBoolean("setupHidden", false),
    )
}

private val Context.encryptedSettings by dataStore(
    fileName = "settings.enc",
    serializer = EncryptedJsonSerializer(LauncherSettings(), ::encodeSettings, ::decodeSettings),
    // If the keystore key is gone (e.g. data restored onto another device), start fresh
    // instead of crashing.
    corruptionHandler = ReplaceFileCorruptionHandler { LauncherSettings() },
)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.encryptedSettings

    val data: Flow<LauncherSettings> = store.data

    suspend fun update(transform: (LauncherSettings) -> LauncherSettings) {
        store.updateData(transform)
    }
}

private fun JSONObject?.stringMap(): Map<String, String> =
    this?.keys()?.asSequence()?.associateWith { optString(it) }?.filterValues { it.isNotEmpty() }.orEmpty()

private fun JSONObject?.intMap(): Map<String, Int> =
    this?.keys()?.asSequence()?.associateWith { optInt(it) }?.filterValues { it > 0 }.orEmpty()
