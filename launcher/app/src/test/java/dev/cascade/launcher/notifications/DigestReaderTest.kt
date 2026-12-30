package dev.cascade.launcher.notifications

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DigestReaderTest {
    private val app = RuntimeEnvironment.getApplication()
    private fun builder() = NotificationCompat.Builder(app, "c").setSmallIcon(android.R.drawable.ic_dialog_info)
    private fun read(n: android.app.Notification) = readNotification(n, "p", "P", "key", 1_000_000L, "Attachment")
    private val anna = Person.Builder().setName("Anna").build()
    private val me = Person.Builder().setName("Me").build()

    @Test fun everyMessageOfAGroupBecomesItsOwnItem() {
        val style = NotificationCompat.MessagingStyle(me).setGroupConversation(true).setConversationTitle("Family (2 messages)")
            .addMessage("Hi", 10, anna).addMessage("my reply", 20, null as Person?).addMessage("Come over", 30, anna)
        val items = read(builder().setStyle(style).build())
        assertEquals(listOf("Hi", "Come over"), items.map { it.text })
        assertEquals(setOf("Family"), items.map { it.chat }.toSet())
        assertEquals(listOf(10L, 30L), items.map { it.time })
        assertEquals("Anna", items[0].title)
    }
    @Test fun aSingleChatIsNamedAfterThePerson() {
        val items = read(builder().setStyle(NotificationCompat.MessagingStyle(me).addMessage("Hi", 10, anna)).build())
        assertEquals("Anna", items.single().chat)
    }
    @Test fun otherNotificationsStayOneItemWithTheirOwnTime() {
        val item = read(builder().setContentTitle("Title").setContentText("Text").setWhen(999_000L).build()).single()
        assertEquals("Title", item.title); assertEquals("Text", item.text); assertEquals("", item.chat); assertEquals(999_000L, item.time)
        assertEquals(1_000_000L, read(builder().setContentTitle("Event").setWhen(9_000_000L).build()).single().time)
    }
    @Test fun emptyNotificationsAreLeftOut() = assertTrue(read(builder().build()).isEmpty())

    @Test fun opensTheChatItself() {
        assertFalse(DigestIntents.open("unknown"))
        DigestIntents.put("k", PendingIntent.getActivity(app, 0, Intent("open.chat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
        assertTrue(DigestIntents.open("k"))
        assertEquals("open.chat", Shadows.shadowOf(app).nextStartedActivity.action)
    }
    @Test fun aCancelledTargetFallsBackToTheApp() {
        val gone = PendingIntent.getActivity(app, 1, Intent("gone"), PendingIntent.FLAG_IMMUTABLE)
        DigestIntents.put("g", gone); gone.cancel()
        assertFalse(DigestIntents.open("g"))
    }
}
