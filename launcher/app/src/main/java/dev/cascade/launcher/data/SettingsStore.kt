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
) {
    fun modeFor(packageName: String) = notificationModes[packageName] ?: NotificationMode.ALLOW
}

private fun encode(s: LauncherSettings): JSONObject = JSONObject()
    .put("v", 2)
    .put("favorites", JSONArray(s.favorites))
    .put("hidden", JSONArray(s.hidden.toList()))
    .put("widgets", JSONArray(s.widgets))
    .put("widgetHeights", JSONObject().apply { s.widgetHeights.forEach { (id, h) -> put(id.toString(), h) } })
    .put("quickWidget", s.quickWidget)
    .put("notificationModes", JSONObject().apply { s.notificationModes.forEach { (p, m) -> put(p, m.name) } })
    .put("digestTimes", JSONArray(s.digestTimes))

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
