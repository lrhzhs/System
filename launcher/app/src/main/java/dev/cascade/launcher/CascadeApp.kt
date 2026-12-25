package dev.cascade.launcher

import android.app.Application
import dev.cascade.launcher.notifications.DigestScheduler
import dev.cascade.launcher.notifications.FocusScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CascadeApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        CrashLog(this).install(packageManager.getPackageInfo(packageName, 0).versionName.orEmpty())
        dev.cascade.launcher.perf.PerfMonitor.onAppCreate()
        DigestScheduler.createChannel(this)
        FocusScheduler.createChannel(this)
        // The launcher starts right after boot, so this also restores the alarm after a
        // reboot without needing a boot receiver.
        appScope.launch {
            DigestScheduler.reschedule(this@CascadeApp)
            FocusScheduler.reschedule(this@CascadeApp)
        }
    }
}
