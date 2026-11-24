package net.moesli.scan7.share

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import net.moesli.scan7.MainActivity
import net.moesli.scan7.R
import net.moesli.scan7.ui.text.AppLocales
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.WindowTheme

/**
 * The notification of [ShareService] and its one category in Android's settings ([CHANNEL], "Shared
 * games"). Nothing depends on it being shown: the service runs and sharing can be stopped in the app
 * with the category turned off.
 */
object ShareNotifications {
    /** Kept for good: what the user sets in Android's settings belongs to this id. */
    const val CHANNEL = "shared_games"

    /** Until 2026-11 ("Multiplayer", without a description): its on / off choice is carried over, then it is deleted. */
    internal const val OLD = "multiplayer"

    const val ID = 7

    /** On every app start, also after a language change (the names follow the app's language). Keeps what the user set. */
    fun createChannel(base: Context) {
        val context = AppLocales.wrap(base)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val old = manager.getNotificationChannel(OLD)
        // Turned off or made quieter before: the new one starts the same.
        val importance = minOf(NotificationManager.IMPORTANCE_LOW, old?.importance ?: NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.share_channel), importance).apply {
                description = context.getString(R.string.share_channel_text)
                setShowBadge(false)
            },
        )
        if (old != null) manager.deleteNotificationChannel(OLD)
    }

    /** [notice] `null`: the service started for a session that is gone again (shown for no time at all). */
    fun build(context: Context, notice: ShareNotice?): Notification {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val title = notice?.title?.resolve(context.resources) ?: context.getString(R.string.share_notification_title)
        fun builder() = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            // Icon / action tint from the player's theme palette (the system keeps it readable on the shade).
            .setColor(WindowTheme.accentArgb(context))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        val builder = builder()
            .setContentTitle(title)
            .setContentText(notice?.text?.resolve(context.resources) ?: context.getString(R.string.share_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // A short share (shown, scanned, done) doesn't flash a notification: Android waits ~10 s.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
        if (notice?.action == ShareNotice.Action.LEAVE) {
            // Names a person ("Joined the game on Philip's phone"): a locked screen that hides sensitive content shows no name.
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().setContentTitle(context.getString(R.string.share_channel)).build())
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
        notice?.let { n ->
            val (action, label) = when (n.action) {
                ShareNotice.Action.STOP_SHARING -> ShareService.ACTION_STOP_SHARING to R.string.share_stop
                ShareNotice.Action.LEAVE -> ShareService.ACTION_LEAVE to R.string.menu_leave
            }
            val pending = PendingIntent.getService(
                context, n.action.ordinal + 1, Intent(context, ShareService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, context.getString(label), pending)
        }
        return builder.build()
    }
}
