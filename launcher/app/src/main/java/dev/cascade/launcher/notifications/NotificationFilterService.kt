package dev.cascade.launcher.notifications

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.cascade.launcher.data.DigestItem
import dev.cascade.launcher.data.DigestStore
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.data.NotificationMode
import dev.cascade.launcher.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Packages with a waiting notification. In memory only, never stored. */
object NotificationDots {
    val packages = MutableStateFlow<Set<String>>(emptySet())
}

/**
 * Removes notifications from apps set to SUMMARY or BLOCK. SUMMARY ones are stored (encrypted,
 * on-device only) and released at the summary times by [DigestReceiver].
 *
 * Never touched: our own notifications, ongoing / foreground-service notifications, calls,
 * alarms, navigation, media and system notifications.
 */
class NotificationFilterService : NotificationListenerService() {

    private var scope: CoroutineScope? = null

    /** Null until settings are loaded: until then everything is allowed (nothing is lost). */
    @Volatile
    private var settings: LauncherSettings? = null

    override fun onListenerConnected() {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope?.cancel()
        scope = s
        s.launch {
            SettingsStore(this@NotificationFilterService).data.collect {
                settings = it
                // Apply the (possibly changed) rules to what is already in the shade.
                runCatching { activeNotifications }.getOrNull()?.forEach(::handle)
                updateDots()
            }
        }
        s.launch(Dispatchers.Default) { DigestScheduler.reschedule(this@NotificationFilterService) }
    }

    override fun onListenerDisconnected() {
        scope?.cancel()
        scope = null
        settings = null
        NotificationDots.packages.value = emptySet()
    }

    override fun onDestroy() {
        scope?.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handle(sbn)
        updateDots()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = updateDots()

    /** Which apps have something new; ongoing ones (music, navigation) don't count. */
    private fun updateDots() {
        val s = settings
        NotificationDots.packages.value = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.isClearable && !it.isOngoing && it.packageName != packageName }
            // Held-back apps are being cleared right now; they show up in the summary instead.
            .filter { s == null || s.effectiveMode(it.packageName) == NotificationMode.ALLOW }
            .mapTo(HashSet()) { it.packageName }
    }

    private fun handle(sbn: StatusBarNotification) {
        val s = settings ?: return
        if (sbn.packageName == packageName) return
        val mode = s.effectiveMode(sbn.packageName)
        if (mode == NotificationMode.ALLOW) return

        val n = sbn.notification ?: return
        if (sbn.isOngoing || !sbn.isClearable) return
        if (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return
        if (n.category in EXEMPT_CATEGORIES) return

        runCatching { cancelNotification(sbn.key) }

        val isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (mode == NotificationMode.SUMMARY && !isGroupSummary) {
            val extras = n.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if (title.isBlank() && text.isBlank()) return
            val item = DigestItem(
                id = kotlin.random.Random.nextLong(),
                packageName = sbn.packageName,
                appLabel = appLabel(sbn.packageName),
                title = title,
                text = text,
                time = sbn.postTime,
            )
            scope?.launch(Dispatchers.Default) { DigestStore(this@NotificationFilterService).add(item) }
        }
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    private companion object {
        val EXEMPT_CATEGORIES = setOf(
            Notification.CATEGORY_CALL,
            Notification.CATEGORY_ALARM,
            Notification.CATEGORY_NAVIGATION,
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_SERVICE,
            "missed_call",
            "stopwatch",
        )
    }
}
