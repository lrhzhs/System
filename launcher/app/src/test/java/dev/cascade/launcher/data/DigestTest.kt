package dev.cascade.launcher.data

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.os.Process
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DigestTest {
    private var id = 0L
    private fun msg(chat: String, who: String, text: String, time: Long, key: String = chat) = DigestItem(id++, "chat", "Chat", who, text, time, key, chat)
    private fun note(title: String, text: String, time: Long, key: String = "k", pkg: String = "app") = DigestItem(id++, pkg, "App", title, text, time, key)
    private fun DigestData.texts() = pending.map { it.text }

    @Test fun aChatSentAgainWithAllUnreadMessagesGivesNoDuplicates() {
        val first = msg("Anna", "Anna", "Hi", 1)
        val d = DigestData().collect(listOf(first)).collect(listOf(first.copy(id = 9), msg("Anna", "Anna", "Tonight?", 2)))
        assertEquals(listOf("Hi", "Tonight?"), d.texts())
    }
    @Test fun clearedMessagesDoNotComeBack() {
        val hi = msg("Anna", "Anna", "Hi", 1)
        val cleared = DigestData().collect(listOf(hi)).release(5).copy(delivered = emptyList())
        assertTrue(cleared.collect(listOf(hi.copy(id = 9))).pending.isEmpty())
    }
    @Test fun theSameWordsTwiceAreTwoMessages() {
        assertEquals(2, DigestData().collect(listOf(msg("Anna", "Anna", "Ok", 1), msg("Anna", "Anna", "Ok", 2))).pending.size)
    }
    @Test fun aLateMessageWithAnOlderTimeIsKept() {
        assertEquals(2, DigestData().collect(listOf(msg("A", "A", "b", 9))).collect(listOf(msg("A", "A", "a", 3))).pending.size)
    }
    @Test fun aCounterReplacesItsOlderNumber() {
        val d = DigestData().collect(listOf(note("Likes", "3 new likes", 1))).collect(listOf(note("Likes", "4 new likes", 2)))
        assertEquals(listOf("4 new likes"), d.texts())
        // also when the older one was already delivered
        val later = d.release(5).collect(listOf(note("Likes", "6 new likes", 7))).release(8)
        assertEquals(listOf("6 new likes"), later.delivered.map { it.text })
    }
    @Test fun differentWordsUnderTheSameKeyAreBothKept() {
        assertEquals(2, DigestData().collect(listOf(note("Anna", "Hi", 1), note("Anna", "Are you there?", 2))).pending.size)
        assertEquals(2, DigestData().collect(listOf(note("Bank", "50 €", 1, "a"), note("Bank", "60 €", 2, "b"))).pending.size)
    }
    @Test fun groupsByAppAndChatWithTheNewestFirst() {
        val apps = listOf(
            msg("Anna", "Anna", "1", 1), msg("Family", "Mum", "2", 2), msg("Anna", "Anna", "3", 3), note("News", "4", 9),
        ).byApp()
        assertEquals(listOf("app", "chat"), apps.map { it.packageName })
        assertEquals(listOf("Anna", "Family"), apps[1].threads.map { it.title })
        assertEquals(listOf("1", "3"), apps[1].threads[0].items.map { it.text })
        assertEquals(3, apps[1].count)
    }
    @Test fun survivesSavingAndLoadingAndOpensOldSummaries() {
        val d = DigestData().collect(listOf(msg("Anna", "Anna", "Hi", 1))).release(4).collect(listOf(note("a", "b", 2)))
        assertEquals(d, decodeDigest(org.json.JSONObject(encodeDigest(d).toString())))
        val old = decodeDigest(org.json.JSONObject("""{"v":1,"pending":[],"delivered":[{"id":1,"p":"x","a":"X","t":"T","x":"Y","w":3}],"deliveredAt":4}"""))
        assertEquals("T", old.delivered.byApp().single().threads.single().title)
    }
    @Test fun rememberedMessagesStayLimited() {
        val d = (1L..1200).chunked(100).fold(DigestData()) { a, l -> a.collect(l.map { msg("A", "A", "$it", it) }) }
        assertEquals(MAX_SEEN, d.seen.size); assertEquals(MAX_ITEMS, d.pending.size)
    }

    @Test fun suggestsFeedsGamesAndNewsButNeverPeople() {
        fun app(pkg: String, label: String) = AppEntry("$pkg/.a@0", label, ComponentName(pkg, ".a"), Process.myUserHandle(), false)
        val social = ApplicationInfo.CATEGORY_SOCIAL
        val apps = listOf(
            app("com.instagram.android", "Instagram"), app("a.game", "Puzzle"), app("a.news", "News"), app("a.feed", "Feed"),
            app("com.whatsapp", "WhatsApp"), app("org.thoughtcrime.securesms", "Signal"), app("a.x", "SuperChat"),
            app("a.bank", "Sparkasse"), app("a.tool", "Tool"), app("a.game2", "Chess"),
        )
        val categories = mapOf(
            "a.game" to ApplicationInfo.CATEGORY_GAME, "a.game2" to ApplicationInfo.CATEGORY_GAME, "a.news" to ApplicationInfo.CATEGORY_NEWS,
            "a.feed" to social, "com.whatsapp" to social, "org.thoughtcrime.securesms" to social, "a.x" to social, "a.bank" to social, "a.tool" to -1,
        )
        assertEquals(
            listOf("Instagram", "Puzzle", "News", "Feed"),
            summarySuggestions(apps, categories, mapOf("a.game2" to NotificationMode.BLOCK)).map { it.label },
        )
    }
}
