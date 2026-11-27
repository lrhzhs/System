package dev.cascade.launcher.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.cascade.launcher.MainActivity
import dev.cascade.launcher.R
import dev.cascade.launcher.data.DigestItem
import dev.cascade.launcher.data.SettingsStore
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId

object DigestScheduler {
    const val CHANNEL_ID = "summary"
    const val ACTION_SHOW_DIGEST = "dev.cascade.launcher.action.SHOW_SUMMARY"
    private const val ACTION_DELIVER = "dev.cascade.launcher.action.DELIVER_SUMMARY"
    private const val NOTIFICATION_ID = 1001

    /** Next moment (epoch millis) strictly after [now] that matches one of [times]. */
    fun nextTrigger(times: List<Int>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (times.isEmpty()) return null
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return times
            .flatMap { m -> (0L..1L).map { d -> today.plusDays(d).atTime(m / 60, m % 60).atZone(zone) } }
            .map { it.toInstant().toEpochMilli() }
            .filter { it > now + 1_000 }
            .minOrNull()
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, DigestReceiver::class.java).setAction(ACTION_DELIVER),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Inexact alarm (no exact-alarm permission needed); Android may deliver it a few minutes
     * late, which is fine for a summary.
     */
    suspend fun reschedule(context: Context) {
        val settings = SettingsStore(context).data.first()
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        // The end of focus mode also releases the summary.
        val focusEnd = settings.focusUntil.takeIf { it > now + 1_000 }
        val next = listOfNotNull(nextTrigger(settings.digestTimes, now), focusEnd).minOrNull()
        if (next == null) {
            alarms.cancel(alarmIntent(context))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarmIntent(context))
        }
    }

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.digest_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked by canPost()
    fun post(context: Context, items: List<DigestItem>) {
        if (items.isEmpty() || !canPost(context)) return
        val byApp = items.groupBy { it.appLabel }.entries.sortedByDescending { it.value.size }

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_SHOW_DIGEST)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = NotificationCompat.InboxStyle()
        byApp.take(6).forEach { (app, list) ->
            style.addLine("$app (${list.size}): ${list.last().title.ifBlank { list.last().text }}")
        }
        // On the lock screen only this content-free version is shown.
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_summary)
            .setContentTitle(context.getString(R.string.digest_ready))
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_summary)
            .setContentTitle(context.getString(R.string.digest_notification_title, items.size))
            .setContentText(byApp.joinToString(", ") { it.key })
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    fun cancelNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
