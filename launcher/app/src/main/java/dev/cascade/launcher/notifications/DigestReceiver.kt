package dev.cascade.launcher.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.cascade.launcher.data.DigestStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Fired by our own alarm (not exported): releases the summary and schedules the next one. */
class DigestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            try {
                DigestScheduler.post(app, DigestStore(app).deliver())
                DigestScheduler.reschedule(app)
            } finally {
                result.finish()
            }
        }
    }
}
