package net.moesli.scan7.multiplayer.nearby

import net.moesli.scan7.Brand
import net.moesli.scan7.multiplayer.PROTOCOL_VERSION
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * What the host's QR code carries (docs/dev/MULTI_DEVICE.md §6.2):
 * `scan7://join?v=1&a=<applicationId>&s=<sessionId>&t=<token>`. The token never goes over the air
 * in clear: the joiner proves it with [JoinAuth] in its connection request, and again in the
 * protocol's `hello` (inside the encrypted Nearby link).
 *
 * [version] (protocol) and [appId] (the sharing app's id incl. build suffix, e.g.
 * `net.moesli.scan7.dev`) let the joiner say at once that the phones can't play together
 * ([JoinCompat]): Nearby only finds a host of the same app id (`<appId>.mp`), so they would search
 * forever. `null` = not in the code (older codes): unknown, the join is tried. [scheme] is the app
 * family the code came from (`scan7` / `scanjo`): both are read, so a Scanjo code in Scan7 says so.
 * A session is identified by [sessionId] + [token] only ([sameSession]).
 */
data class JoinLink(
    val sessionId: String,
    val token: String,
    val version: Int? = PROTOCOL_VERSION,
    val appId: String? = null,
    val scheme: String = SCHEME,
) {
    fun toUri(): String = buildString {
        append("$scheme://join?")
        version?.let { append("v=$it&") }
        appId?.let { append("a=${enc(it)}&") }
        append("s=${enc(sessionId)}&t=${enc(token)}")
    }

    /** The same shared game (a saved rejoin vs. the scanned code: the metadata may differ). */
    fun sameSession(other: JoinLink?): Boolean = other != null && other.sessionId == sessionId && other.token == token

    companion object {
        /** `scan7` / `scanjo` ([Brand]): the scheme this app writes (and its manifest opens). */
        const val SCHEME = Brand.JOIN_SCHEME

        /** Every app family's scheme: codes of the other one are read too, to explain the mismatch. */
        val SCHEMES = listOf("scan7", "scanjo")

        /** A new session: 10-char id + 128-bit token; [appId] = this app's id (`context.packageName`). */
        fun create(appId: String? = null, random: SecureRandom = SecureRandom()): JoinLink {
            val id = (1..10).map { ID_CHARS[random.nextInt(ID_CHARS.length)] }.joinToString("")
            val token = ByteArray(16).also(random::nextBytes)
            return JoinLink(id, Base64.getUrlEncoder().withoutPadding().encodeToString(token), appId = appId)
        }

        /** Parses a scanned QR / deep link; `null` if it isn't a join link of any app family. */
        fun parse(text: String): JoinLink? {
            val scheme = SCHEMES.firstOrNull { text.startsWith("$it://join?") } ?: return null
            val params = text.removePrefix("$scheme://join?").split('&').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null else part.substring(0, eq) to runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrNull()
            }.filter { it.second != null }.associate { it.first to it.second!! }
            val s = params["s"]?.takeIf { it.isNotBlank() && it.length <= 32 } ?: return null
            val t = params["t"]?.takeIf { it.isNotBlank() && it.length <= 64 } ?: return null
            val v = params["v"]?.toIntOrNull()
            val a = params["a"]?.takeIf { it.isNotBlank() && it.length <= 128 }
            return JoinLink(s, t, v, a, scheme)
        }

        // No look-alikes (0/O, 1/l/I) for the short code fallback.
        private const val ID_CHARS = "23456789abcdefghjkmnpqrstuvwxyz"

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }
}

/**
 * Can this phone join the game of a scanned [JoinLink]? Checked before any radio is touched
 * (field test 2026-10-25: Scan7 dev and the Play build never find each other, and the guest only
 * said "host not found"). Unknown fields (older codes) never block: the join is tried.
 */
object JoinCompat {
    sealed interface Mismatch {
        /** Shared from the other app family (Scan7 vs. Scanjo): [hostApp] / [ownApp] are their names. */
        data class OtherApp(val hostApp: AppFamily, val ownApp: AppFamily) : Mismatch

        /**
         * Same app family, another build of it ([hostAppId] vs. [ownAppId], e.g. the Play build and a
         * test version `….dev`): they use separate Nearby service ids. [hostIsTest]: the host's build
         * has a suffix (debug / test install).
         */
        data class OtherBuild(val hostAppId: String, val ownAppId: String, val hostIsTest: Boolean, val ownIsTest: Boolean, val app: AppFamily) : Mismatch

        /** Another protocol version: [hostNewer] = update this phone, else the host's. */
        data class OtherProtocol(val hostVersion: Int, val ownVersion: Int, val app: AppFamily) : Mismatch {
            val hostNewer: Boolean get() = hostVersion > ownVersion
        }
    }

    enum class AppFamily(val scheme: String, val baseId: String, val displayName: String) {
        SCAN7("scan7", "net.moesli.scan7", "Scan7"),
        SCANJO("scanjo", "net.moesli.scanjo", "Scanjo"),
        ;

        companion object {
            fun ofScheme(scheme: String): AppFamily? = entries.firstOrNull { it.scheme == scheme }

            /** The family of an application id (`net.moesli.scan7.dev` → SCAN7); `null` = unknown. */
            fun ofAppId(appId: String): AppFamily? =
                entries.filter { appId == it.baseId || appId.startsWith(it.baseId + ".") }.maxByOrNull { it.baseId.length }
        }
    }

    /** Whether [appId] is a build with a suffix (debug / side-by-side test install), not the store's. */
    fun isTestBuild(appId: String): Boolean = AppFamily.ofAppId(appId)?.let { appId != it.baseId } ?: false

    fun check(link: JoinLink, ownAppId: String, ownProtocol: Int = PROTOCOL_VERSION): Mismatch? {
        val own = AppFamily.ofAppId(ownAppId) ?: AppFamily.ofScheme(JoinLink.SCHEME) ?: AppFamily.SCAN7
        val host = link.appId?.let(AppFamily::ofAppId) ?: AppFamily.ofScheme(link.scheme)
        if (host != null && own != host) return Mismatch.OtherApp(host, own)
        val hostId = link.appId
        if (hostId != null && hostId != ownAppId) return Mismatch.OtherBuild(hostId, ownAppId, isTestBuild(hostId), isTestBuild(ownAppId), own)
        val v = link.version
        if (v != null && v != ownProtocol) return Mismatch.OtherProtocol(v, ownProtocol, own)
        return null
    }
}

/**
 * Names on the Nearby layer. The host advertises `s7|<sessionId>` (short: it goes into BLE
 * advertisements); a joiner requests the connection as `j1|<nonce>|<tag>` with
 * tag = HMAC-SHA256(token, "scan7-join|sessionId|nonce"), so the host rejects phones without the
 * QR before any game data flows.
 */
object JoinAuth {
    fun advertisedName(sessionId: String) = "s7|$sessionId"

    fun matches(advertisedName: String, sessionId: String) = advertisedName == advertisedName(sessionId)

    fun requestName(link: JoinLink, random: SecureRandom = SecureRandom()): String {
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(9).also(random::nextBytes))
        return "j1|$nonce|${tag(link.token, link.sessionId, nonce)}"
    }

    /** Whether a connection request named [remoteName] knows [token]. */
    fun verify(remoteName: String, sessionId: String, token: String): Boolean {
        val parts = remoteName.split('|')
        if (parts.size != 3 || parts[0] != "j1" || parts[1].isEmpty()) return false
        val expected = tag(token, sessionId, parts[1])
        return MessageDigest.isEqual(expected.encodeToByteArray(), parts[2].encodeToByteArray())
    }

    private fun tag(token: String, sessionId: String, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(token.encodeToByteArray(), "HmacSHA256"))
        val digest = mac.doFinal("scan7-join|$sessionId|$nonce".encodeToByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.copyOf(16))
    }
}
