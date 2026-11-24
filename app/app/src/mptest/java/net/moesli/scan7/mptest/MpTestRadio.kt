package net.moesli.scan7.mptest

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.multiplayer.ClientTransport
import net.moesli.scan7.multiplayer.HostTransport
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.share.ConnectionLog
import net.moesli.scan7.share.LoggingClientTransport
import net.moesli.scan7.share.LoggingHostTransport
import net.moesli.scan7.share.PlayServicesInfo
import net.moesli.scan7.share.Radio
import net.moesli.scan7.share.RadioLink
import net.moesli.scan7.share.RadioLog
import net.moesli.scan7.share.RadioSettings
import net.moesli.scan7.share.RadioSupport

/**
 * DEBUG ONLY (src/mptest). The test radio's switch, kept in its own SharedPreferences ("mptest"):
 * on = every Share / Join of this phone runs over TCP ([TcpHostTransport] listens on [port], the
 * guest connects to [host]:[port]); off = Nearby as usual. Set by the control receiver
 * (`adb shell am broadcast … --es op tcp --ez on true --ei port 47070`, scripts/mp-tests.sh).
 */
data class MpTestConfig(val tcp: Boolean = false, val host: String = "127.0.0.1", val port: Int = DEFAULT_PORT, val bind: String = "0.0.0.0") {
    companion object {
        const val DEFAULT_PORT = 47070
        private const val PREFS = "mptest"

        fun read(context: Context): MpTestConfig {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return MpTestConfig(
                tcp = p.getBoolean("tcp", false),
                host = p.getString("host", null) ?: "127.0.0.1",
                port = p.getInt("port", DEFAULT_PORT),
                bind = p.getString("bind", null) ?: "0.0.0.0",
            )
        }

        fun write(context: Context, config: MpTestConfig) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("tcp", config.tcp).putString("host", config.host).putInt("port", config.port).putString("bind", config.bind)
                .commit()
        }
    }
}

/**
 * DEBUG ONLY. The play build's [Radio] with the TCP test radio in front: while [MpTestConfig.tcp]
 * is on, Share / Join use [TcpHostTransport] / [TcpClientTransport] (no permissions, no settings
 * needed; the frames are logged like Nearby's: `Scan7Frames`, files/logs/nearby_log.txt). Everything
 * above the transport (ShareRuntime, sessions, the UI) is unchanged.
 */
object MpTestRadio : RadioSupport {
    override val available: Boolean get() = Radio.available

    private fun log(message: String) {
        ConnectionLog.i("Scan7Nearby", message)
        RadioLog.app.add("link", message)
    }

    private fun tcp(context: Context): MpTestConfig? = MpTestConfig.read(context).takeIf { it.tcp }

    override fun missingPermissions(context: Context): List<String> = if (tcp(context) != null) emptyList() else Radio.missingPermissions(context)

    override fun host(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<HostTransport>? {
        val c = tcp(context) ?: return Radio.host(context, link, scheduler)
        ConnectionLog.install(context)
        log("tcp test radio: host session ${link.sessionId} on ${c.bind}:${c.port}")
        val t = TcpHostTransport(c.port, link.sessionId, link.token, scheduler, bindAddress = c.bind, log = ::log)
        return RadioLink(LoggingHostTransport(t), t.status, t.stats)
    }

    override fun join(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<ClientTransport>? {
        val c = tcp(context) ?: return Radio.join(context, link, scheduler)
        ConnectionLog.install(context)
        log("tcp test radio: join session ${link.sessionId} at ${c.host}:${c.port}")
        val t = TcpClientTransport(c.host, c.port, link, scheduler, log = ::log)
        return RadioLink(LoggingClientTransport(t), t.status, t.stats)
    }

    override fun sessionActive(context: Context, active: Boolean) = Radio.sessionActive(context, active)

    override fun wakeAt(context: Context, elapsedRealtime: Long?) = Radio.wakeAt(context, elapsedRealtime)

    override fun onAppStart(context: Context) = Radio.onAppStart(context)

    override fun settings(context: Context): RadioSettings = if (tcp(context) != null) RadioSettings(true, true, true) else Radio.settings(context)

    override fun playServices(context: Context): PlayServicesInfo? = Radio.playServices(context)

    override fun fixPlayServices(activity: Activity) = Radio.fixPlayServices(activity)
}

/**
 * DEBUG ONLY. Puts [MpTestRadio] in front of the radio before anything uses it: a content provider
 * runs before Application.onCreate and before any activity, and needs no call from main code.
 */
class MpTestInit : ContentProvider() {
    override fun onCreate(): Boolean {
        AppGraph.radioOverride = MpTestRadio
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
