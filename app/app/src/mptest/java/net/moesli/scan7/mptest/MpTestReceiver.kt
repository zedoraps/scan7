package net.moesli.scan7.mptest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.multiplayer.DeviceInfo
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.share.LinkMode
import net.moesli.scan7.share.SharePolicy
import net.moesli.scan7.share.ShareRuntime

/**
 * DEBUG ONLY (src/mptest). The multiplayer test harness's remote control (docs/dev/MULTI_DEVICE.md
 * §11): the same repository and share-runtime calls the screens make, plus a JSON dump of what this
 * phone sees. Protected by `android.permission.DUMP` (only the shell / adb holds it).
 *
 * `adb shell am broadcast -f 0x20 -n <pkg>/net.moesli.scan7.mptest.MpTestReceiver --es op <op> [--es k v …]`
 * prints `data="<json>"`. Player arguments are names (as in the game); a list is comma separated.
 * Game ops act on the joined copy when this phone has joined a game, else on the hosted / active game
 * (`--es on host|guest` to say which).
 */
class MpTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        val extras = intent.extras ?: Bundle()
        scope.launch {
            val result = try {
                withTimeout(OP_TIMEOUT_MS) { MpTestOps(app).run(extras.getString("op").orEmpty(), Args(extras)) }
            } catch (e: Throwable) {
                buildJsonObject {
                    put("ok", false)
                    put("error", "${e::class.simpleName}: ${e.message}")
                }
            }
            pending.resultCode = if (result["ok"] == JsonPrimitive(false)) 1 else 0
            pending.resultData = result.toString()
            pending.finish()
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        const val OP_TIMEOUT_MS = 8_000L
    }
}

/** Typed access to the broadcast's extras (strings from `--es`, or typed `--ei` / `--ez` / `--el`). */
class Args(private val b: Bundle) {
    @Suppress("DEPRECATION")
    private fun raw(key: String): Any? = b.get(key)

    fun str(key: String): String? = raw(key)?.toString()

    fun need(key: String): String = str(key) ?: error("missing --es $key")

    fun int(key: String): Int? = str(key)?.toInt()

    fun long(key: String): Long? = str(key)?.toLong()

    fun bool(key: String): Boolean? = str(key)?.toBooleanStrict()

    fun list(key: String): List<String> = str(key)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
}

private class MpTestOps(private val context: Context) {
    private val repo: GameRepository = AppGraph.repository(context)
    private val share: ShareRuntime = AppGraph.share(context)

    private inline fun ok(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
        put("ok", true)
        block()
    }

    suspend fun run(op: String, a: Args): JsonObject = when (op) {
        "ping" -> ok { put("pid", android.os.Process.myPid()) }
        "state" -> state()
        "tcp" -> {
            val old = MpTestConfig.read(context)
            val c = MpTestConfig(
                tcp = a.bool("on") ?: true,
                host = a.str("host") ?: old.host,
                port = a.int("port") ?: old.port,
                bind = a.str("bind") ?: old.bind,
            )
            MpTestConfig.write(context, c)
            ok { put("config", c.toString()) }
        }
        "fault" -> {
            val f = TcpFaults.app
            if (a.bool("reset") == true) f.reset()
            a.long("delay")?.let { f.delayMs = it }
            a.bool("refuse")?.let { f.refuse = it }
            a.int("lose")?.let { f.loseIncoming.set(it) }
            val dropped = if (a.bool("drop") == true) f.dropAll() else 0
            ok {
                put("dropped", dropped)
                put("delay", f.delayMs)
                put("refuse", f.refuse)
                put("open", f.openSockets)
            }
        }
        // Shorter SharePolicy limits (ms), so idle pauses can be tested; gone with the process.
        "limits" -> {
            val l = share.policy.limits
            share.policy = SharePolicy(
                l.copy(
                    continueMs = a.long("continue") ?: l.continueMs,
                    finishedContinueMs = a.long("finishedContinue") ?: l.finishedContinueMs,
                    hostIdleMs = a.long("hostIdle") ?: l.hostIdleMs,
                    guestLostMs = a.long("guestLost") ?: l.guestLostMs,
                ),
            )
            share.checkIdle().join()
            ok { put("limits", share.policy.limits.toString()) }
        }
        "profile" -> {
            val p = repo.saveMyProfile(a.need("name"), avatar(a) ?: Avatar.DEFAULT)
            ok { put("profileId", p.id) }
        }
        "newgame" -> {
            val names = a.list("players")
            val existing = repo.players.first().associateBy { it.name }
            val ids = names.map { n -> existing[n]?.id ?: repo.addPlayer(n) }
            val kind = a.str("kind")?.let(GameKind::valueOf) ?: GameKind.FLIP7
            val id = repo.startGame(ids, target = a.int("target") ?: 200, kind = kind)
            ok { put("gameId", id) }
        }
        "host" -> {
            val id = a.long("game") ?: hostGameId() ?: error("no game to share")
            share.host(id, LinkMode.RADIO)
            val h = waitFor { share.state.value.host?.takeIf { it.gameId == id } }
            ok { put("link", h.link.toUri()) }
        }
        "retryhost" -> {
            share.retryHosting(hostGameId() ?: error("not hosting"))
            ok()
        }
        "stophost" -> {
            share.stopHosting().join()
            ok()
        }
        "join" -> {
            val link = JoinLink.parse(a.need("link")) ?: error("not a join link")
            share.join(link, LinkMode.RADIO)
            ok()
        }
        "retryjoin" -> {
            share.retryJoin().join()
            ok()
        }
        "claim" -> {
            val g = guestGame()
            val me = a.str("me")?.takeIf { it.isNotEmpty() }?.let { g.id(it) }
            share.claim(me, a.list("scans").map(g::id), a.str("helper"), a.bool("force") ?: false).join()
            ok()
        }
        "addme" -> {
            val g = guestGame()
            share.addMe(a.list("scans").map(g::id)).join()
            ok()
        }
        "hostclaim" -> {
            val g = game(Side.HOST)
            share.hostClaim(a.str("me")?.takeIf { it.isNotEmpty() }?.let { g.id(it) }, a.list("scans").map(g::id)).join()
            ok()
        }
        "leave" -> {
            share.leave().join()
            ok()
        }
        "removeguest" -> {
            val h = share.state.value.host ?: error("not hosting")
            val players = repo.observeGame(h.gameId).first()?.players.orEmpty()
            val who = a.need("device")
            val d = h.guests.firstOrNull { it.deviceId == who || labelText(it.label(players)) == who } ?: error("no phone $who")
            share.removeGuest(d.deviceId).join()
            ok { put("deviceId", d.deviceId) }
        }
        "clearrefusal" -> {
            share.clearRefusal().join()
            ok()
        }
        "clearclaim" -> {
            share.clearClaimRejection().join()
            ok()
        }
        "score" -> act(a) { g -> repo.scorePoints(g.gameId, g.id(a.need("player")), a.int("points") ?: error("missing points"), a.int("round")) }
        "bust" -> act(a) { g -> repo.bust(g.gameId, g.id(a.need("player")), a.int("round")) }
        "undobust" -> act(a) { g -> repo.undoBust(g.gameId, g.id(a.need("player"))) }
        "reset" -> act(a) { g -> repo.resetToOpen(g.gameId, g.id(a.need("player"))) }
        "close" -> act(a) { g -> repo.closeRound(g.gameId) }
        "next" -> act(a) { g -> repo.nextRound(g.gameId) }
        "closenext" -> act(a) { g -> repo.closeRoundAndStartNext(g.gameId) }
        "reopen" -> act(a) { g -> repo.reopenRound(g.gameId) }
        "endgame" -> act(a) { g -> repo.endGame(g.gameId) }
        "adjust" -> act(a) { g -> repo.adjustTotal(g.gameId, g.id(a.need("player")), a.int("delta") ?: error("missing delta")) }
        "swap" -> act(a) { g -> repo.swapSeats(g.gameId, a.int("a") ?: 0, a.int("b") ?: 1) }
        "addplayer" -> act(a) { g ->
            val name = a.need("name")
            val pid = repo.players.first().firstOrNull { it.name == name }?.id ?: repo.addPlayer(name)
            // The Players screen's path (changePlayers); addPlayerToGame deadlocks while sharing (TEST_FINDINGS MP-6).
            if (a.bool("direct") == true) repo.addPlayerToGame(g.gameId, pid) else repo.changePlayers(g.gameId, g.snap.state.addPlayer(pid, System.currentTimeMillis()).seats)
        }
        "removeplayer" -> act(a) { g -> repo.removePlayerFromGame(g.gameId, g.id(a.need("player"))) }
        "playagain" -> {
            val old = hostGameId() ?: error("no game")
            val id = repo.playAgain(old)
            share.hostMovedTo(id)
            waitFor { share.state.value.host?.takeIf { it.gameId == id } }
            ok { put("gameId", id) }
        }
        // Game over → New game with these [players] while sharing (the New game screen's start + hostMovedTo).
        "movenew" -> {
            val existing = repo.players.first().associateBy { it.name }
            val ids = a.list("players").map { n -> existing[n]?.id ?: repo.addPlayer(n) }
            val id = repo.startGame(ids)
            share.hostMovedTo(id)
            waitFor { share.state.value.host?.takeIf { it.gameId == id } }
            ok { put("gameId", id) }
        }
        "avatar" -> {
            val av = avatar(a) ?: error("missing --es color")
            val side = side(a)
            val g = game(side)
            val pid = g.id(a.need("player"))
            if (side == Side.GUEST) share.setAvatar(pid, av).join() else repo.updatePlayer(pid, g.snap.player(pid).name, av)
            ok()
        }
        "savedplayers" -> ok { put("players", buildJsonArray { repo.players.first().forEach { add(JsonPrimitive(it.name)) } }) }
        else -> error("unknown op '$op'")
    }

    private fun avatar(a: Args): Avatar? {
        val color = a.str("color") ?: return null
        val c = AvatarCatalog.colors.firstOrNull { it.id == color || it.name.equals(color, ignoreCase = true) } ?: error("no color $color")
        return Avatar(a.str("face") ?: Avatar.DEFAULT.face, a.str("pattern") ?: Avatar.DEFAULT.pattern, c.id)
    }

    private enum class Side { HOST, GUEST }

    private fun side(a: Args): Side = when (a.str("on")) {
        "host" -> Side.HOST
        "guest" -> Side.GUEST
        else -> if (share.state.value.guest?.localGameId != null) Side.GUEST else Side.HOST
    }

    private suspend fun hostGameId(): Long? = share.state.value.host?.gameId ?: repo.activeGame.first()?.state?.id

    /** A game with player lookup by name. */
    private class Game(val gameId: Long, val snap: GameSnapshot) {
        fun id(name: String): Long = snap.everyone.firstOrNull { it.name == name }?.id
            ?: name.toLongOrNull()
            ?: error("no player '$name' in game $gameId (${snap.everyone.joinToString { it.name }})")
    }

    private suspend fun game(side: Side): Game {
        val id = when (side) {
            Side.HOST -> hostGameId()
            Side.GUEST -> share.state.value.guest?.localGameId
        } ?: error("no ${side.name.lowercase()} game")
        return Game(id, repo.observeGame(id).first() ?: error("game $id is gone"))
    }

    private suspend fun guestGame(): Game = waitFor { share.state.value.guest?.localGameId }.let { game(Side.GUEST) }

    private suspend fun act(a: Args, block: suspend (Game) -> GameState): JsonObject {
        val g = game(side(a))
        val s = block(g)
        return ok { put("round", s.currentRound.number) }
    }

    private suspend fun <T : Any> waitFor(timeoutMs: Long = 6_000, value: () -> T?): T {
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            value()?.let { return it }
            check(System.currentTimeMillis() < until) { "timed out" }
            delay(50)
        }
    }

    // ---- State ------------------------------------------------------------------------------

    private fun labelText(l: DeviceLabel?): String = when (l) {
        is DeviceLabel.OfPlayer -> l.name
        is DeviceLabel.Helper -> "helper:${l.name}"
        DeviceLabel.Host -> "Host"
        DeviceLabel.Joining -> "Joining"
        null -> "?"
    }

    private suspend fun state(): JsonObject {
        val s = share.state.value
        val h = s.host
        val g = s.guest
        return ok {
            put("pid", android.os.Process.myPid())
            put("tcp", MpTestConfig.read(context).tcp)
            if (h != null) {
                val snap = repo.observeGame(h.gameId).first()
                val names = snap?.players.orEmpty()
                put(
                    "host",
                    buildJsonObject {
                        put("gameId", h.gameId)
                        put("link", h.link.toUri())
                        put("transport", h.transport?.toString())
                        put("self", device(h.self, names))
                        put("guests", JsonArray(h.guests.map { device(it, names) }))
                        put("added", h.added?.name)
                        put("service", h.service)
                        put("continued", h.continuedAt != null)
                    },
                )
            }
            if (g != null) {
                val players = g.players
                fun name(id: Long?) = id?.let { players[it]?.name }
                put(
                    "guest",
                    buildJsonObject {
                        put("status", g.status.name)
                        put("deviceId", g.deviceId)
                        put("paused", g.paused)
                        put("service", g.service)
                        put("localGameId", g.localGameId)
                        put("host", labelText(g.host))
                        put("me", name(g.myPlayer))
                        put("helper", g.me?.helperName)
                        put("scans", JsonArray(g.myScans.mapNotNull(::name).sorted().map(::JsonPrimitive)))
                        put("myEntries", JsonArray(g.myEntries.mapNotNull(::name).sorted().map(::JsonPrimitive)))
                        put("scannedBy", buildJsonObject { g.scannedBy.forEach { (p, d) -> put(name(p) ?: "$p", labelText(g.labels[d.deviceId])) } })
                        put("othersMe", buildJsonObject { g.othersMe.forEach { (p, d) -> put(name(p) ?: "$p", d.deviceId) } })
                        put("pending", g.pending)
                        put("refusal", g.refusal?.let { r ->
                            buildJsonObject {
                                put("reason", r.reject.reason.name)
                                put("detail", r.reject.detail)
                                put("by", r.by?.let(::labelText))
                                put("roundClosed", r.roundClosed)
                            }
                        } ?: JsonNull)
                        put("claimRejection", g.claimRejection?.let { c ->
                            buildJsonObject {
                                put("problem", c.problem?.name)
                                put("conflicts", JsonArray(c.conflicts.map { JsonPrimitive("${it.playerId}:${it.deviceId}:${it.isMe}") }))
                            }
                        } ?: JsonNull)
                        put("joinRejection", g.joinRejection?.name)
                        put("formerMe", g.formerMe)
                        put("transport", g.transport?.toString())
                        put("avatarRefusal", g.avatarRefusal?.name)
                        put("avatarPlayers", JsonArray(g.avatarPlayers.mapNotNull(::name).sorted().map(::JsonPrimitive)))
                        put("phones", JsonArray(g.labels.values.map { JsonPrimitive(labelText(it)) }))
                    },
                )
            }
            hostGameIdOrNull(h?.gameId)?.let { put("hostGame", gameJson(it)) }
            g?.localGameId?.let { put("guestGame", gameJson(it)) }
            put("games", repo.pastGames.first().size)
        }
    }


    private suspend fun hostGameIdOrNull(hosting: Long?): Long? = hosting ?: repo.activeGame.first()?.state?.id

    private fun device(d: DeviceInfo, players: Map<Long, net.moesli.scan7.game.Player>): JsonObject = buildJsonObject {
        put("deviceId", d.deviceId)
        put("label", labelText(d.label(players)))
        put("me", d.me?.let { players[it]?.name })
        put("helper", d.helperName)
        put("scans", JsonArray(d.scans.mapNotNull { players[it]?.name }.sorted().map(::JsonPrimitive)))
        put("connected", d.connected)
    }

    private suspend fun gameJson(id: Long): JsonElement {
        val snap = repo.observeGame(id).first() ?: return JsonNull
        val st = snap.state
        return buildJsonObject {
            put("id", id)
            put("joinedFrom", snap.joinedFrom)
            put("round", st.currentRound.number)
            put("closed", st.currentRound.isClosed)
            put("over", st.isOver)
            put("finished", st.finishedAt != null)
            put("players", JsonArray(st.playerIds.map { JsonPrimitive(snap.player(it).name) }))
            put(
                "results",
                buildJsonObject {
                    st.playerIds.forEach { pid ->
                        val r = st.result(pid)
                        put(snap.player(pid).name, if (r.isOpen) "open" else if (r.status.name == "BUST") "bust" else "${r.points}")
                    }
                },
            )
            put("totals", buildJsonObject { st.totals.forEach { (pid, t) -> put(snap.players[pid]?.name ?: "$pid", t) } })
            put("rounds", JsonArray(st.rounds.map { r -> buildJsonObject { r.results.forEach { (pid, res) -> put(snap.players[pid]?.name ?: "$pid", if (res.isOpen) "open" else if (res.status.name == "BUST") "bust" else "${res.points}") } } }))
            put("avatars", buildJsonObject { st.playerIds.forEach { put(snap.player(it).name, snap.player(it).avatar.color) } })
        }
    }
}
