package dev.cascade.launcher.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

/**
 * Screen time per app for today, from Android's usage statistics. Needs the special
 * "usage access" the user grants in system settings. Results stay in memory only; Cascade
 * never stores or sends usage history.
 */
class UsageRepository(context: Context) {
    private val appContext = context.applicationContext
    private val usm = appContext.getSystemService(UsageStatsManager::class.java)

    fun hasAccess(): Boolean {
        val ops = appContext.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), appContext.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), appContext.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Milliseconds each package was in the foreground since local midnight. */
    fun today(now: Long = System.currentTimeMillis()): Map<String, Long> {
        if (usm == null || !hasAccess()) return emptyMap()
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val events = runCatching { usm.queryEvents(start, now) }.getOrNull() ?: return emptyMap()
        val list = ArrayList<UsageEvent>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val type = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UsageEvent.Type.START
                UsageEvents.Event.ACTIVITY_PAUSED -> UsageEvent.Type.STOP
                else -> continue
            }
            list += UsageEvent(e.packageName, type, e.timeStamp)
        }
        return foregroundTime(list, start, now)
    }
}

data class UsageEvent(val packageName: String, val type: Type, val time: Long) {
    enum class Type { START, STOP }
}

/**
 * Adds up foreground time per package from start/stop events (sorted by time).
 * An app already open at [start] (first event is a stop) counts from [start];
 * an app still open at [end] counts until [end]. Overlapping activities of one app
 * (one resumes before the other pauses) are counted once.
 */
fun foregroundTime(events: List<UsageEvent>, start: Long, end: Long): Map<String, Long> {
    val total = HashMap<String, Long>()
    val openSince = HashMap<String, Long>()
    val depth = HashMap<String, Int>()
    val seen = HashSet<String>()
    for (ev in events) {
        val pkg = ev.packageName
        val t = ev.time.coerceIn(start, end)
        when (ev.type) {
            UsageEvent.Type.START -> {
                if ((depth[pkg] ?: 0) == 0) openSince[pkg] = t
                depth[pkg] = (depth[pkg] ?: 0) + 1
            }
            UsageEvent.Type.STOP -> {
                val d = depth[pkg] ?: 0
                when {
                    d > 1 -> depth[pkg] = d - 1
                    d == 1 -> {
                        depth[pkg] = 0
                        total[pkg] = (total[pkg] ?: 0) + (t - (openSince.remove(pkg) ?: t))
                    }
                    // Stop without start: it was open when the day began.
                    pkg !in seen -> total[pkg] = (total[pkg] ?: 0) + (t - start)
                }
            }
        }
        seen += pkg
    }
    for ((pkg, since) in openSince) {
        if ((depth[pkg] ?: 0) > 0) total[pkg] = (total[pkg] ?: 0) + (end - since)
    }
    return total.filterValues { it > 0 }
}
