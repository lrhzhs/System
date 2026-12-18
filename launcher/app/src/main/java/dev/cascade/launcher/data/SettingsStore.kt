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

enum class IconStyle { MONOCHROME, COLOR, NONE }

enum class TextSize(val scale: Float) { SMALL(0.9f), NORMAL(1f), LARGE(1.15f) }

/** Animated background scenes (in the launcher and as live wallpaper); see scene/. */
enum class Scene { NONE, FOREST, NIGHT, OCEAN, AURORA, SNOW, SAKURA, DESERT, CITY, NEBULA, AUTUMN, LAVENDER, UNDERWATER }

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
) {
    fun extraFor(today: String, pkg: String): Int = if (extraDate == today) extraMinutes[pkg] ?: 0 else 0

    fun goalsFor(today: String): List<Goal> = if (goalsDate == today) goals else emptyList()

    fun resistedFor(today: String): Int = if (resistedDate == today) resistedCount else 0

    fun modeFor(packageName: String) = notificationModes[packageName] ?: NotificationMode.ALLOW

    fun focusActive(now: Long = System.currentTimeMillis()) = focusUntil > now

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

private fun encode(s: LauncherSettings): JSONObject = JSONObject()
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
    .put("sceneAccent", s.sceneAccent)
    .put("todayWidget", s.todayWidget)
    .put("goals", JSONArray(s.goals.map { JSONObject().put("t", it.text).put("d", it.done).put("f", it.frog) }))
    .put("goalsDate", s.goalsDate)
    .put("resistedCount", s.resistedCount)
    .put("resistedDate", s.resistedDate)
    .put("usageLimits", JSONObject().apply { s.usageLimits.forEach { (p, m) -> put(p, m) } })
    .put("extraMinutes", JSONObject().apply { s.extraMinutes.forEach { (p, m) -> put(p, m) } })
    .put("extraDate", s.extraDate)

private fun decode(o: JSONObject): LauncherSettings {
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
    )
}

private val Context.encryptedSettings by dataStore(
    fileName = "settings.enc",
    serializer = EncryptedJsonSerializer(LauncherSettings(), ::encode, ::decode),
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

private fun JSONObject?.intMap(): Map<String, Int> =
    this?.keys()?.asSequence()?.associateWith { optInt(it) }?.filterValues { it > 0 }.orEmpty()
