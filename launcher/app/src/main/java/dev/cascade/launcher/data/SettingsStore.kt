package dev.cascade.launcher.data

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException

data class LauncherSettings(
    /** Ordered list of app keys pinned to the top. */
    val favorites: List<String> = emptyList(),
    /** App keys only visible after biometric / screen-lock confirmation. */
    val hidden: Set<String> = emptySet(),
)

private object EncryptedSettingsSerializer : Serializer<LauncherSettings> {
    override val defaultValue = LauncherSettings()

    override suspend fun readFrom(input: InputStream): LauncherSettings {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return defaultValue
        return try {
            decode(String(Crypto.decrypt(bytes), Charsets.UTF_8))
        } catch (e: GeneralSecurityException) {
            throw CorruptionException("Settings could not be decrypted", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Settings have an unknown format", e)
        } catch (e: JSONException) {
            throw CorruptionException("Settings are malformed", e)
        }
    }

    override suspend fun writeTo(t: LauncherSettings, output: OutputStream) {
        output.write(Crypto.encrypt(encode(t).toByteArray(Charsets.UTF_8)))
    }

    private fun encode(s: LauncherSettings): String = JSONObject()
        .put("v", 1)
        .put("favorites", JSONArray(s.favorites))
        .put("hidden", JSONArray(s.hidden.toList()))
        .toString()

    private fun decode(json: String): LauncherSettings {
        val o = JSONObject(json)
        fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else List(length()) { getString(it) }
        return LauncherSettings(
            favorites = o.optJSONArray("favorites").strings().distinct(),
            hidden = o.optJSONArray("hidden").strings().toSet(),
        )
    }
}

private val Context.encryptedSettings by dataStore(
    fileName = "settings.enc",
    serializer = EncryptedSettingsSerializer,
    // If the keystore key is gone (e.g. data restored onto another device), start fresh
    // instead of crashing. Only favorites/hidden lists are lost.
    corruptionHandler = ReplaceFileCorruptionHandler { LauncherSettings() },
)

class SettingsStore(context: Context) {
    private val store = context.applicationContext.encryptedSettings

    val data: Flow<LauncherSettings> = store.data

    suspend fun update(transform: (LauncherSettings) -> LauncherSettings) {
        store.updateData(transform)
    }
}
