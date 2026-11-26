package dev.cascade.launcher

import android.app.Application
import dev.cascade.launcher.notifications.DigestScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CascadeApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        DigestScheduler.createChannel(this)
        // The launcher starts right after boot, so this also restores the alarm after a
        // reboot without needing a boot receiver.
        appScope.launch { DigestScheduler.reschedule(this@CascadeApp) }
    }
}
