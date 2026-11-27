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

/** Default summary times: 12:00 and 18:00. */
val DEFAULT_DIGEST_TIMES = listOf(12 * 60, 18 * 60)

data class LauncherSettings(
    /** Ordered list of app keys pinned to the home page. */
    val favorites: List<String> = emptyList(),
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
) {
    fun modeFor(packageName: String) = notificationModes[packageName] ?: NotificationMode.ALLOW

    fun focusActive(now: Long = System.currentTimeMillis()) = focusUntil > now

    fun isFavoritePackage(packageName: String) = favorites.any { it.startsWith("$packageName/") }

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

private fun decode(o: JSONObject): LauncherSettings {
    val heights = o.optJSONObject("widgetHeights")
    val modes = o.optJSONObject("notificationModes")
    return LauncherSettings(
        favorites = o.optJSONArray("favorites").strings().distinct(),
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
