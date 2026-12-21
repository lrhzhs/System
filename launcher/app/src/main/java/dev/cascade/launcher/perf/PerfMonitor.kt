package dev.cascade.launcher.perf

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference

/** Start-up milestones of the current process, in ms since the process was created (0 = not reached). */
data class Startup(val appCreatedMs: Long = 0, val firstFrameMs: Long = 0, val appsLoadedMs: Long = 0)

/**
 * Measures how smooth the launcher is, on the phone itself (no PC needed):
 *
 * - **Startup**: process start → Application.onCreate → first frame → app list shown.
 * - **Frames**: for every frame the window draws, the system reports its duration
 *   ([FrameMetrics], the data JankStats is built on). A frame is "slow" when it missed its
 *   deadline and "bad" when it took twice as long as allowed.
 *
 * Frame measuring is off by default and costs nothing then; switch it on in Settings → About.
 * All numbers stay on the device unless you share the report yourself.
 */
object PerfMonitor {
    var startup by mutableStateOf(Startup())
        private set

    /** Latest numbers, refreshed about twice a second while [enabled]. */
    var snapshot by mutableStateOf<FrameSnapshot?>(null)
        private set

    var enabled by mutableStateOf(false)
        private set

    /** Refresh rate the budget was derived from (Hz), for the report. */
    var refreshRate by mutableStateOf(0f)
        private set

    private val stats = FrameStats()
    private var window: Window? = null
    private var activity: WeakReference<Activity>? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var fallbackBudgetNanos = 16_666_667L

    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        // The very first frame includes inflating everything; it is a start-up number, not jank.
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
        val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val budget = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            metrics.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0 } ?: fallbackBudgetNanos
        } else {
            fallbackBudgetNanos
        }
        stats.add(total, budget)
    }

    private val publish = object : Runnable {
        override fun run() {
            if (!enabled) return
            snapshot = stats.snapshot()
            handler?.postDelayed(this, 500)
        }
    }

    /** Call first thing in Application.onCreate. */
    fun onAppCreate() {
        val ms = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        startup = startup.copy(appCreatedMs = ms)
    }

    /** Remember the activity window (needed to switch the measuring on). */
    fun attach(activity: Activity) {
        this.activity = WeakReference(activity)
        window = activity.window
        // Called once the first frame is about to be drawn.
        val decor = activity.window.decorView
        decor.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                if (startup.firstFrameMs == 0L) {
                    startup = startup.copy(firstFrameMs = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
                }
                return true
            }
        })
    }

    /** The app list is on screen: the launcher is usable. Also tells the system ("fully drawn"). */
    fun onAppsLoaded() {
        if (startup.appsLoadedMs != 0L) return
        startup = startup.copy(appsLoadedMs = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
        activity?.get()?.reportFullyDrawn()
    }

    fun measure(on: Boolean) {
        val w = window ?: return
        if (on == enabled) return
        if (on) {
            val t = thread ?: HandlerThread("cascade-perf").also { it.start(); thread = it }
            val h = handler ?: Handler(t.looper).also { handler = it }
            @Suppress("DEPRECATION")
            val hz = activity?.get()?.windowManager?.defaultDisplay?.refreshRate ?: 60f
            refreshRate = hz
            fallbackBudgetNanos = (1_000_000_000L / hz.coerceAtLeast(30f)).toLong()
            h.post { stats.reset() }
            enabled = true
            w.addOnFrameMetricsAvailableListener(listener, h)
            h.postDelayed(publish, 500)
        } else {
            enabled = false
            w.removeOnFrameMetricsAvailableListener(listener)
            handler?.removeCallbacks(publish)
        }
    }

    fun reset() {
        handler?.post {
            stats.reset()
            snapshot = stats.snapshot()
        }
    }

    /** A short text for sharing or copying; [extra] adds the launcher's own settings. */
    fun report(version: String, extra: String): String {
        val s = snapshot
        val st = startup
        return buildString {
            appendLine("Cascade $version · Messbericht")
            appendLine("Gerät: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${"%.0f".format(refreshRate)} Hz")
            appendLine(extra)
            appendLine("Start (seit Prozessstart): Application ${st.appCreatedMs} ms · erstes Bild ${st.firstFrameMs} ms · Apps geladen ${st.appsLoadedMs} ms")
            if (s == null || s.frames == 0) {
                appendLine("Bilder: noch keine Messung")
            } else {
                appendLine("Bilder: ${s.frames} · Ruckler ${s.slow} (${"%.1f".format(s.slowPercent)} %) · grobe Ruckler ${s.bad} (${"%.1f".format(s.badPercent)} %)")
                appendLine("Bildzeit: Median ${s.p50} ms · 90 % ${s.p90} ms · 99 % ${s.p99} ms · schlimmster ${s.worst} ms")
            }
        }.trim()
    }
}
