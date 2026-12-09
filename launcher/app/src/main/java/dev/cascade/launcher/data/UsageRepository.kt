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

    /** Foreground time and opens per package since local midnight. */
    fun today(now: Long = System.currentTimeMillis()): UsageStats = day(LocalDate.now(), now)

    /** Total foreground ms per package for each of the last [days] days, oldest first (today last). */
    fun history(days: Int = 7, now: Long = System.currentTimeMillis()): List<Map<String, Long>> {
        val today = LocalDate.now()
        return (days - 1 downTo 0).map { back -> day(today.minusDays(back.toLong()), now).time }
    }

    private fun day(date: LocalDate, now: Long): UsageStats {
        if (usm == null || !hasAccess()) return UsageStats()
        val zone = ZoneId.systemDefault()
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(now, date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        if (end <= start) return UsageStats()
        val events = runCatching { usm.queryEvents(start, end) }.getOrNull() ?: return UsageStats()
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
        return foregroundStats(list, start, end)
    }
}

/** [time]: foreground ms per package; [opens]: how often each package was opened. */
data class UsageStats(val time: Map<String, Long> = emptyMap(), val opens: Map<String, Int> = emptyMap())

data class UsageEvent(val packageName: String, val type: Type, val time: Long) {
    enum class Type { START, STOP }
}

/**
 * Adds up foreground time per package from start/stop events (sorted by time).
 * An app already open at [start] (first event is a stop) counts from [start];
 * an app still open at [end] counts until [end]. Overlapping activities of one app
 * (one resumes before the other pauses) are counted once.
 */
fun foregroundTime(events: List<UsageEvent>, start: Long, end: Long): Map<String, Long> =
    foregroundStats(events, start, end).time

/** Like [foregroundTime], and also counts opens (a start while the app wasn't open). */
fun foregroundStats(events: List<UsageEvent>, start: Long, end: Long): UsageStats {
    val total = HashMap<String, Long>()
    val opens = HashMap<String, Int>()
    val openSince = HashMap<String, Long>()
    val depth = HashMap<String, Int>()
    val seen = HashSet<String>()
    val lastStop = HashMap<String, Long>()
    for (ev in events) {
        val pkg = ev.packageName
        val t = ev.time.coerceIn(start, end)
        when (ev.type) {
            UsageEvent.Type.START -> {
                if ((depth[pkg] ?: 0) == 0) {
                    openSince[pkg] = t
                    // Moving between screens of one app pauses one right before the next
                    // resumes: that's still the same visit, not a new open.
                    val previous = lastStop[pkg]
                    if (previous == null || t - previous > SAME_VISIT_MS) opens[pkg] = (opens[pkg] ?: 0) + 1
                }
                depth[pkg] = (depth[pkg] ?: 0) + 1
            }
            UsageEvent.Type.STOP -> {
                lastStop[pkg] = t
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
    return UsageStats(total.filterValues { it > 0 }, opens)
}

private const val SAME_VISIT_MS = 2_000L
