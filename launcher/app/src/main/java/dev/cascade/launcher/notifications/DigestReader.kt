package dev.cascade.launcher.notifications

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.cascade.launcher.data.DigestItem
import kotlin.random.Random

private const val DAY = 24 * 60 * 60_000L

/** "Family (3 messages)" → "Family". */
private val COUNT_SUFFIX = Regex("\\s*\\(\\d+[^)]*\\)$")

/** What a notification says, as items for the summary: one per chat message, otherwise a single one. */
internal fun readNotification(
    n: Notification,
    packageName: String,
    appLabel: String,
    key: String,
    postTime: Long,
    /** Stands for a picture or file without words. */
    attachment: String,
): List<DigestItem> {
    fun item(chat: String, title: String, text: String, time: Long) =
        DigestItem(Random.nextLong(), packageName, appLabel, title, text, time, key, chat)

    val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
    val group = style?.conversationTitle?.toString()?.replace(COUNT_SUFFIX, "").orEmpty()
    val messages = style?.messages.orEmpty().mapNotNull { m ->
        // No sender: the user's own reply.
        val sender = m.person?.name?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val text = m.text?.toString().orEmpty().ifBlank { if (m.dataUri != null) attachment else return@mapNotNull null }
        item(group.ifBlank { sender }, sender, text, m.timestamp.takeIf { it > 0 } ?: postTime)
    }
    if (messages.isNotEmpty()) return messages

    val title = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    val text = (n.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras?.getCharSequence(Notification.EXTRA_TEXT))
        ?.toString().orEmpty()
    if (title.isBlank() && text.isBlank()) return emptyList()
    // The app's own time stays the same when it sends the notification again. Some use the field for something else.
    val time = n.`when`.takeIf { it in (postTime - DAY)..postTime } ?: postTime
    return listOf(item("", title, text, time))
}

/**
 * Where a held-back notification leads (the chat, the article). Android gives this only as a
 * token that lives in memory: after a restart of Cascade a tap opens the app itself.
 */
object DigestIntents {
    private const val MAX = 300
    private val intents = object : LinkedHashMap<String, PendingIntent>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PendingIntent>) = size > MAX
    }

    fun put(key: String, intent: PendingIntent?) {
        if (intent != null) synchronized(intents) { intents.remove(key); intents[key] = intent }
    }

    /** True if the exact place was opened. */
    fun open(key: String): Boolean {
        val intent = synchronized(intents) { intents[key] } ?: return false
        // A broadcast may not open a window on our behalf: then the app itself is the better answer.
        if (Build.VERSION.SDK_INT >= 31 && !intent.isActivity) return false
        val options = if (Build.VERSION.SDK_INT >= 34) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else {
            null
        }
        return try {
            intent.send(null, 0, null, null, null, null, options)
            true
        } catch (_: PendingIntent.CanceledException) {
            synchronized(intents) { intents.remove(key) }
            false
        }
    }
}
