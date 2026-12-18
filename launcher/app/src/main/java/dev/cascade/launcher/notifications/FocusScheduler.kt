package dev.cascade.launcher.notifications

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.cascade.launcher.MainActivity
import dev.cascade.launcher.R
import dev.cascade.launcher.data.DigestStore
import dev.cascade.launcher.data.FocusPhase
import dev.cascade.launcher.data.SettingsStore
import dev.cascade.launcher.data.endFocusSession
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * Focus sessions (Pomodoro): one alarm at the end of each focus or break phase. It vibrates
 * with a local notification ("Pause", "Weiter", "Geschafft"), releases the summary when a break
 * starts and books the focus time when the session is over. Uses the same non-exported
 * receiver as the summary.
 */
object FocusScheduler {
    const val CHANNEL_ID = "focus"
    const val ACTION_PHASE = "dev.cascade.launcher.action.FOCUS_PHASE"
    private const val NOTIFICATION_ID = 1002

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        1,
        Intent(context, DigestReceiver::class.java).setAction(ACTION_PHASE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Inexact but allowed while idle (no exact-alarm permission): in deep sleep Android may
     * deliver it a few minutes late. The ring on the home screen is always exact.
     */
    suspend fun reschedule(context: Context) {
        val session = SettingsStore(context).data.first().focusSession
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val next = session?.nextBoundary(System.currentTimeMillis())
        if (next == null) alarms.cancel(alarmIntent(context))
        // A moment after the boundary, so the new phase has begun.
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next + 1_000, alarmIntent(context))
    }

    /** Called by the receiver at a phase boundary. */
    suspend fun onPhaseAlarm(context: Context) {
        val store = SettingsStore(context)
        val now = System.currentTimeMillis()
        val session = store.data.first().focusSession ?: return
        val phase = session.phaseAt(now)
        when (phase.kind) {
            FocusPhase.Kind.DONE -> {
                store.update { it.endFocusSession(now, LocalDate.now().toString()) }
                DigestScheduler.post(context, DigestStore(context).deliver())
                post(context, context.getString(R.string.focus_done_title), context.getString(R.string.focus_done_text, session.rounds))
            }
            FocusPhase.Kind.BREAK -> {
                // What was held back during the focus phase can be read in the break.
                DigestScheduler.post(context, DigestStore(context).deliver())
                post(
                    context,
                    context.getString(R.string.focus_break_title, session.breakMin),
                    context.getString(R.string.focus_break_text, phase.completedRounds, session.rounds),
                )
            }
            FocusPhase.Kind.FOCUS -> post(
                context,
                context.getString(R.string.focus_resume_title),
                context.getString(R.string.focus_resume_text, phase.round, session.rounds),
            )
        }
        reschedule(context)
        DigestScheduler.reschedule(context)
    }

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.focus_channel),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300)
            setSound(null, null)
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // checked by canPost()
    private fun post(context: Context, title: String, text: String) {
        if (!DigestScheduler.canPost(context)) return
        val open = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_summary)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setTimeoutAfter(10 * 60_000L)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    fun cancelNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
