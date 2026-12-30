package dev.cascade.launcher.data

import android.content.pm.ApplicationInfo

/** Rules of the notification summary: what counts as the same message, and how it is grouped. */

/** Everything from one chat, or several notifications of an app with the same title. Newest last. */
data class DigestThread(val title: String, val items: List<DigestItem>) {
    val latest get() = items.last()
    val ids: Set<Long> get() = items.mapTo(HashSet()) { it.id }
}

data class DigestApp(val packageName: String, val label: String, val threads: List<DigestThread>) {
    val count: Int get() = threads.sumOf { it.items.size }
    val latest: Long get() = threads.maxOf { it.latest.time }
}

/** Apps, and the chats inside them, with the newest first. */
fun List<DigestItem>.byApp(): List<DigestApp> = groupBy { it.packageName }
    .map { (pkg, items) ->
        val threads = items
            .groupBy { if (it.isMessage) "${it.key}|${it.chat}" else it.title }
            .map { (_, list) ->
                val sorted = list.sortedBy { it.time }
                val last = sorted.last()
                DigestThread(last.chat.ifBlank { last.title }.ifBlank { last.appLabel }, sorted)
            }
        DigestApp(pkg, items.last().appLabel, threads.sortedByDescending { it.latest.time })
    }
    .sortedByDescending { it.latest }

private val DIGITS = Regex("\\d+")

/** "3 new likes" → "4 new likes": the app updated its notification instead of sending another. */
private fun DigestItem.replaces(old: DigestItem) = !isMessage && !old.isMessage &&
    key.isNotBlank() && key == old.key && packageName == old.packageName && title == old.title &&
    text.replace(DIGITS, "#") == old.text.replace(DIGITS, "#")

internal fun List<DigestItem>.merged(item: DigestItem): List<DigestItem> = filterNot { item.replaces(it) } + item

/**
 * Chat apps send their notification again with every new message, with all unread ones inside.
 * This recognizes the ones we already had, also when the user has cleared them since.
 */
internal fun DigestItem.fingerprint(): Long {
    var h = -0x340d631b7bdddcdbL // FNV-1a, 64 bit
    for (c in "$packageName|$key|$time|$chat|$title|$text") h = (h xor c.code.toLong()) * 0x100000001b3L
    return h
}

internal const val MAX_ITEMS = 300
internal const val MAX_SEEN = 1000
private const val MAX_TITLE = 120
private const val MAX_TEXT = 300

/** Collects [items] for the next summary; what was already collected once is left out. */
internal fun DigestData.collect(items: List<DigestItem>): DigestData {
    var waiting = pending
    val known = LinkedHashSet(seen)
    for (raw in items) {
        val item = raw.copy(title = raw.title.take(MAX_TITLE), chat = raw.chat.take(MAX_TITLE), text = raw.text.take(MAX_TEXT))
        if (known.add(item.fingerprint())) waiting = waiting.merged(item)
    }
    if (known.size == seen.size) return this
    return copy(pending = waiting.takeLast(MAX_ITEMS), seen = known.toList().takeLast(MAX_SEEN))
}

internal fun DigestData.release(now: Long): DigestData =
    if (pending.isEmpty()) this
    else copy(
        pending = emptyList(),
        delivered = pending.fold(delivered) { list, item -> list.merged(item) }.takeLast(MAX_ITEMS),
        deliveredAt = now,
    )

// ---- quick set-up -------------------------------------------------------------------

/** Feeds that rarely say what kind of app they are. */
private val FEEDS = setOf(
    "com.instagram.android", "com.instagram.barcelona", "com.facebook.katana", "com.facebook.lite",
    "com.twitter.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.reddit.frontpage",
    "com.pinterest", "com.linkedin.android", "com.tumblr", "com.google.android.youtube", "tv.twitch.android.app",
    "com.bereal.ft", "xyz.blueskyweb.app", "org.joinmastodon.android",
)

/** Never suggested: a late message from a person is worse than one notification too many. */
private val MESSENGERS = setOf(
    "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.telegram.messenger.web", "org.thoughtcrime.securesms",
    "com.facebook.orca", "com.facebook.mlite", "ch.threema.app", "ch.threema.app.work", "com.viber.voip", "com.discord",
    "com.snapchat.android", "com.skype.raider", "com.wire", "im.vector.app", "jp.naver.line.android", "com.tencent.mm",
    "com.kakao.talk", "com.imo.android.imoim", "com.google.android.talk",
)
private val PERSONAL = listOf("messag", "messenger", "chat", "sms", "mail", "phone", "dialer", "call", "bank")

/** Apps whose notifications can usually wait: social feeds, games and news the user hasn't decided on yet. */
fun summarySuggestions(apps: List<AppEntry>, categories: Map<String, Int>, modes: Map<String, NotificationMode>): List<AppEntry> =
    apps.filter { !it.isWorkProfile }.distinctBy { it.component.packageName }.filter { app ->
        val pkg = app.component.packageName
        when {
            pkg in modes || pkg in MESSENGERS -> false
            pkg in FEEDS -> true
            PERSONAL.any { it in pkg.lowercase() || it in app.searchKey } -> false
            else -> when (categories[pkg]) {
                ApplicationInfo.CATEGORY_GAME, ApplicationInfo.CATEGORY_NEWS, ApplicationInfo.CATEGORY_SOCIAL -> true
                else -> false
            }
        }
    }
