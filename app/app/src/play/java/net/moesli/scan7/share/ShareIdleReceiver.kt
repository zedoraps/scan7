package net.moesli.scan7.share

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import net.moesli.scan7.data.AppGraph

/**
 * The idle alarm (docs/dev/MULTI_DEVICE.md §4.9): asks [SharePolicy] again while the phone sleeps. Not
 * exported. `setAndAllowWhileIdle` needs no permission and also fires in Doze, but not exactly. In a
 * process that died meanwhile there is no session, so nothing happens.
 */
class ShareIdleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync() // the phone stays awake until the radio has stopped
        val runtime = AppGraph.share(context)
        AppGraph.appScope.launch {
            try {
                runtime.checkIdle().join()
                runtime.checkIdle().join() // after the pause it launched
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private fun intent(context: Context) =
            PendingIntent.getBroadcast(context, 0, Intent(context, ShareIdleReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun schedule(context: Context, elapsedRealtime: Long?) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            if (elapsedRealtime == null) {
                alarms.cancel(intent(context))
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsedRealtime, intent(context))
            }
        }
    }
}
