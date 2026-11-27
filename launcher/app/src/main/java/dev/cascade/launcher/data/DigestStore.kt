package dev.cascade.launcher.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

/** One notification that was held back for the summary. Text is truncated. */
data class DigestItem(
    val id: Long,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val time: Long,
)

data class DigestData(
    /** Collected since the last summary time; not shown anywhere yet. */
    val pending: List<DigestItem> = emptyList(),
    /** Released at a summary time, visible until the user clears them. */
    val delivered: List<DigestItem> = emptyList(),
    val deliveredAt: Long = 0,
)

private const val MAX_ITEMS = 300
private const val MAX_TITLE = 120
private const val MAX_TEXT = 300

private fun DigestItem.toJson() = JSONObject()
    .put("id", id)
    .put("p", packageName).put("a", appLabel).put("t", title).put("x", text).put("w", time)

private fun JSONObject.toItem() = DigestItem(
    id = optLong("id", (optString("p") + optLong("w") + optString("t")).hashCode().toLong()),
    packageName = getString("p"),
    appLabel = optString("a"),
    title = optString("t"),
    text = optString("x"),
    time = optLong("w"),
)

private fun JSONArray?.items(): List<DigestItem> =
    if (this == null) emptyList() else List(length()) { getJSONObject(it).toItem() }

private fun encode(d: DigestData): JSONObject = JSONObject()
    .put("v", 1)
    .put("pending", JSONArray(d.pending.map { it.toJson() }))
    .put("delivered", JSONArray(d.delivered.map { it.toJson() }))
    .put("deliveredAt", d.deliveredAt)

private fun decode(o: JSONObject) = DigestData(
    pending = o.optJSONArray("pending").items(),
    delivered = o.optJSONArray("delivered").items(),
    deliveredAt = o.optLong("deliveredAt"),
)

private val Context.encryptedDigest by dataStore(
    fileName = "digest.enc",
    serializer = EncryptedJsonSerializer(DigestData(), ::encode, ::decode),
    corruptionHandler = ReplaceFileCorruptionHandler { DigestData() },
)

/**
 * Notification texts held back for the summary. Encrypted like the settings, capped in size,
 * and deleted as soon as the user clears the summary.
 */
class DigestStore(context: Context) {
    private val store = context.applicationContext.encryptedDigest

    val data: Flow<DigestData> = store.data

    suspend fun add(item: DigestItem) {
        val clean = item.copy(title = item.title.take(MAX_TITLE), text = item.text.take(MAX_TEXT))
        store.updateData { d -> d.copy(pending = (d.pending + clean).takeLast(MAX_ITEMS)) }
    }

    /** Moves pending items into the visible summary; returns the newly released items. */
    suspend fun deliver(now: Long = System.currentTimeMillis()): List<DigestItem> {
        var released = emptyList<DigestItem>()
        store.updateData { d ->
            released = d.pending
            if (d.pending.isEmpty()) d
            else d.copy(pending = emptyList(), delivered = (d.delivered + d.pending).takeLast(MAX_ITEMS), deliveredAt = now)
        }
        return released
    }

    /** Removes single items from the visible summary; returns true if it is now empty. */
    suspend fun removeDelivered(ids: Set<Long>): Boolean {
        val d = store.updateData { d -> d.copy(delivered = d.delivered.filter { it.id !in ids }) }
        return d.delivered.isEmpty()
    }

    /** Removes everything from one app; returns true if the summary is now empty. */
    suspend fun removeDeliveredApp(packageName: String): Boolean {
        val d = store.updateData { d -> d.copy(delivered = d.delivered.filter { it.packageName != packageName }) }
        return d.delivered.isEmpty()
    }

    suspend fun clearDelivered() {
        store.updateData { d -> d.copy(delivered = emptyList(), deliveredAt = 0) }
    }
}
