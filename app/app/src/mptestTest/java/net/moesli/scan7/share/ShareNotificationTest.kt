package net.moesli.scan7.share

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.multiplayer.ClientTransport
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.HostTransport
import net.moesli.scan7.multiplayer.PeerId
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import net.moesli.scan7.ui.text.uiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The notification's category, what it says, and that the service lives exactly as long as it (play builds). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShareNotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private var db: Scan7Database? = null

    @After
    fun close() {
        AppGraph.radioOverride = null
        AppGraph.overrideForTests(null, null)
        db?.close()
    }

    private fun channel(id: String) = manager.getNotificationChannel(id)

    // ---- The category ----------------------------------------------------------------------------

    @Test
    fun category_isThereFromTheStart_namedAndDescribed_quietAndWithoutABadge() {
        ShareNotifications.createChannel(context)
        val c = manager.notificationChannels.single()
        assertEquals("shared_games", c.id) // kept for good
        assertEquals("Shared games", c.name.toString())
        assertEquals("Shown while this phone shares a game or is connected to one", c.description)
        assertEquals(NotificationManager.IMPORTANCE_LOW, c.importance)
        assertFalse(c.canShowBadge())
    }

    @Test
    fun category_followsTheLanguage() {
        ShareNotifications.createChannel(context)
        RuntimeEnvironment.setQualifiers("de")
        ShareNotifications.createChannel(context)
        assertEquals("Geteilte Spiele", manager.notificationChannels.single().name.toString())
    }

    @Test
    fun theOldCategory_turnedOff_staysOff_andIsGone() {
        manager.createNotificationChannel(NotificationChannel(ShareNotifications.OLD, "Multiplayer", NotificationManager.IMPORTANCE_NONE))
        ShareNotifications.createChannel(context)
        assertNull(channel(ShareNotifications.OLD))
        assertEquals(NotificationManager.IMPORTANCE_NONE, channel(ShareNotifications.CHANNEL).importance)
    }

    @Test
    fun theOldCategory_on_isReplaced() {
        manager.createNotificationChannel(NotificationChannel(ShareNotifications.OLD, "Multiplayer", NotificationManager.IMPORTANCE_LOW))
        ShareNotifications.createChannel(context)
        assertNull(channel(ShareNotifications.OLD))
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel(ShareNotifications.CHANNEL).importance)
    }

    // ---- What it says ----------------------------------------------------------------------------

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun hosting_isPublic_withStopSharing() {
        val n = ShareNotifications.build(context, ShareNotice(uiText(net.moesli.scan7.R.string.share_notification_hosting), uiText(net.moesli.scan7.R.string.share_no_phones), ShareNotice.Action.STOP_SHARING))
        assertEquals(ShareNotifications.CHANNEL, n.channelId)
        assertEquals("Sharing your game", n.title())
        assertEquals(Notification.CATEGORY_SERVICE, n.category)
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertEquals(listOf("Stop sharing"), n.actions.map { it.title.toString() })
    }

    @Test
    fun joined_namesNobodyOnALockedScreen_withLeaveGame() {
        val title = uiText(net.moesli.scan7.R.string.share_notification_joined, ShareText.phone(DeviceLabel.OfPlayer("Philip")))
        val n = ShareNotifications.build(context, ShareNotice(title, uiText(net.moesli.scan7.R.string.share_notification_text), ShareNotice.Action.LEAVE))
        assertEquals(ShareNotifications.CHANNEL, n.channelId)
        assertEquals("Joined the game on Philip's phone", n.title())
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("Shared games", n.publicVersion.title())
        assertEquals(listOf("Leave game"), n.actions.map { it.title.toString() })
    }

    // ---- The service -----------------------------------------------------------------------------

    private object QuietRadio : RadioSupport {
        override val available = true
        override fun missingPermissions(context: Context) = emptyList<String>()
        override fun host(context: Context, link: JoinLink, scheduler: Scheduler) = RadioLink<HostTransport>(
            object : HostTransport {
                override fun start(listener: HostTransport.Listener) = Unit
                override fun send(peer: PeerId, frame: ByteArray) = Unit
                override fun disconnect(peer: PeerId) = Unit
            },
            MutableStateFlow(TransportStatus.Advertising),
        )

        override fun join(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<ClientTransport>? = null
        override fun sessionActive(context: Context, active: Boolean) = Radio.sessionActive(context, active)
        override fun wakeAt(context: Context, elapsedRealtime: Long?) = Radio.wakeAt(context, elapsedRealtime)
    }

    private fun runtime(): Pair<ShareRuntime, Long> {
        val d = Room.inMemoryDatabaseBuilder(context, Scan7Database::class.java).allowMainThreadQueries().build()
        db = d
        val repo = GameRepository(d)
        AppGraph.overrideForTests(d, repo)
        AppGraph.radioOverride = QuietRadio
        val game = runBlocking { repo.startGame(listOf(repo.addPlayer("Anna"), repo.addPlayer("Ben"))) }
        return AppGraph.share(context) to game
    }

    private fun await(what: String, condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(25)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    private fun startedService(): Intent? = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedService

    @Test
    fun service_livesAsLongAsSharing_withTheCategoryOffAndNoNotificationPermission() {
        // Turned off in Android's settings; POST_NOTIFICATIONS isn't granted here either.
        manager.createNotificationChannel(NotificationChannel(ShareNotifications.CHANNEL, "x", NotificationManager.IMPORTANCE_NONE))
        val (runtime, game) = runtime()
        runtime.host(game, LinkMode.RADIO)
        await("sharing") { runtime.state.value.host != null }
        var start: Intent? = null
        await("service start") { startedService()?.also { start = it } != null }
        val controller = Robolectric.buildService(ShareService::class.java, start).create().startCommand(0, 1)
        val service = shadowOf(controller.get())
        assertEquals(ShareNotifications.CHANNEL, service.lastForegroundNotification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_NONE, channel(ShareNotifications.CHANNEL).importance) // not turned on again
        await("running") { !service.isForegroundStopped && !service.isStoppedBySelf }
        // Stop sharing in the app works without any notification; the service ends itself at once.
        runtime.stopHosting()
        await("service gone") { service.isForegroundStopped && service.isStoppedBySelf && service.notificationShouldRemoved }
        assertNull(runtime.state.value.host)
    }

    @Test
    fun idleAlarm_wakesASleepingPhone_alsoInDoze_withoutAPermission_andIsCancelledWithTheShare() {
        val alarms = shadowOf(context.getSystemService(android.app.AlarmManager::class.java))
        val (runtime, game) = runtime() // the app isn't on screen here: background
        runtime.host(game, LinkMode.RADIO)
        await("alarm") { alarms.scheduledAlarms.size == 1 }
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type)
        assertTrue(alarm.isAllowWhileIdle)
        assertNull(alarm.alarmClockInfo)
        val inMinutes = (alarm.triggerAtMs - android.os.SystemClock.elapsedRealtime()) / 60_000.0
        assertEquals(30.0, inMinutes, 1.0)
        // The receiver asks the policy (shortened limit): paused, and no alarm is left.
        runtime.policy = SharePolicy(SharePolicy.Limits(hostIdleMs = 0))
        ApplicationProvider.getApplicationContext<Application>().sendBroadcast(Intent(context, ShareIdleReceiver::class.java))
        await("paused") { runtime.state.value.host == null }
        await("no alarm left") { alarms.scheduledAlarms.isEmpty() }
        assertNotNull(runBlocking { AppGraph.repository(context).shareSession(game) })
    }

    @Test
    fun aSessionGoneBeforeTheServiceStarted_goesToTheForegroundAndEndsAtOnce() {
        // Stopped before Android created the service: not starting in the foreground would crash the app.
        runtime()
        val service = shadowOf(Robolectric.buildService(ShareService::class.java, Intent()).create().startCommand(0, 1).get())
        assertEquals(ShareNotifications.ID, service.lastForegroundNotificationId) // it was in the foreground …
        assertTrue(service.isForegroundStopped && service.isStoppedBySelf)
    }

    @Test
    fun aButtonOfALeftOverNotification_justEnds() {
        runtime()
        val intent = Intent().setAction(ShareService.ACTION_STOP_SHARING)
        val service = shadowOf(Robolectric.buildService(ShareService::class.java, intent).create().startCommand(0, 1).get())
        assertTrue(service.isStoppedBySelf)
        assertNull(service.lastForegroundNotification)
    }
}
