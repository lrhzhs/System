package dev.cascade.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The app list of the last start, so home is there at once while Android is still asked for the
 * current one. Encrypted like the settings: which apps someone has is private.
 */
internal class AppListCache(
    private val file: File,
    private val encrypt: (ByteArray) -> ByteArray = Crypto::encrypt,
    private val decrypt: (ByteArray) -> ByteArray = Crypto::decrypt,
) {
    /** [profile]: Android's lasting number of the (work) profile; [revision]: see [AppEntry]. */
    data class Saved(val component: String, val label: String, val profile: Long, val revision: String = "")

    /** Null if there is none or it can't be read; then the fresh list simply comes first. */
    fun read(): List<Saved>? = runCatching {
        if (!file.exists()) return null
        val a = JSONArray(String(decrypt(file.readBytes())))
        List(a.length()) { i -> a.getJSONObject(i).run { Saved(getString("c"), getString("l"), getLong("p"), optString("r")) } }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun write(apps: List<Saved>) {
        runCatching {
            val a = JSONArray(apps.map { JSONObject().put("c", it.component).put("l", it.label).put("p", it.profile).put("r", it.revision) })
            // Never leave half a file behind.
            val part = File(file.path + ".part")
            part.writeBytes(encrypt(a.toString().toByteArray()))
            part.renameTo(file)
        }
    }
}
