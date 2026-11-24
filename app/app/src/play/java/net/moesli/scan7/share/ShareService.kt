package net.moesli.scan7.share

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.ui.text.AppLocales

/**
 * Foreground service while this phone hosts or joins a game over the radio (docs/dev/MULTI_DEVICE.md
 * §4.9, §6.1): it only keeps the process (and so the [ShareRuntime] that owns session + transport on
 * its single thread) alive with the screen off or the camera open. [Radio.sessionActive] starts it;
 * it **stops itself** the moment there is nothing to show any more ([ShareText.notice] is `null`:
 * stopped, left, ended, paused, or the radio can't work), so the notification never outlives the
 * radio. Stopping it from outside before it was in the foreground would crash the app.
 * The notification ([ShareNotifications]) has a Stop sharing / Leave game button; the in-app
 * confirmations don't apply there (a notification action can't ask), and both are easy to undo
 * (share again / scan the code again).
 */
class ShareService : Service() {
    private val scope = MainScope()
    private var observing = false
    private var lastStart = 0

    /** Between startForeground and [finish]: only then is there a notification to update. */
    private var inForeground = false

    /** API 29–32: the app's own language (33+ applies it to the whole process). */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val runtime = AppGraph.share(this)
        when (intent?.action) {
            ACTION_STOP_SHARING -> runtime.stopHosting()
            ACTION_LEAVE -> runtime.leave()
        }
        val notice = ShareText.notice(runtime.state.value)
        // A button of a notification left over from a killed process: nothing to show, just go.
        if (intent?.action != null && notice == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        ShareNotifications.createChannel(this)
        // Every start must call startForeground, also for a session that is gone again by now.
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, ShareNotifications.ID, ShareNotifications.build(this, notice), type)
        } catch (e: RuntimeException) {
            // Started from the background (12+) or a permission of its type is missing (14+): no service, so
            // nothing may run in the background (SharePolicy).
            Log.w(TAG, "startForeground refused", e)
            runtime.serviceFailed()
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        inForeground = true
        if (notice == null) {
            finish()
            return START_NOT_STICKY
        }
        if (!observing) {
            observing = true
            scope.launch {
                runtime.state.map(ShareText::notice).distinctUntilChanged().collect { n -> if (n == null) finish() else post(n) }
            }
        }
        // Not sticky: after the system kills the process there is no session to keep alive; opening
        // the game continues it and starts the service again.
        return START_NOT_STICKY
    }

    private fun post(notice: ShareNotice) {
        // Posted by a service on its way out, it would be left over.
        if (inForeground) getSystemService(NotificationManager::class.java).notify(ShareNotifications.ID, ShareNotifications.build(this, notice))
    }

    /** Nothing is shared any more: the notification goes now. A start that came in meanwhile keeps the service (its id is newer). */
    private fun finish() {
        inForeground = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelfResult(lastStart)
    }

    /** The language changed: the category's name and the text follow. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ShareNotifications.createChannel(this)
        ShareText.notice(AppGraph.share(this).state.value)?.let(::post)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    internal companion object {
        private const val TAG = "ShareService"
        const val ACTION_STOP_SHARING = "net.moesli.scan7.share.STOP_SHARING"
        const val ACTION_LEAVE = "net.moesli.scan7.share.LEAVE"
    }
}
