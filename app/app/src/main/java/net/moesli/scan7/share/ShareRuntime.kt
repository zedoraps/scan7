package net.moesli.scan7.share

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.ShareSessionEntity
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.AvatarProblem
import net.moesli.scan7.multiplayer.ClaimRejected
import net.moesli.scan7.multiplayer.ClientSession
import net.moesli.scan7.multiplayer.ClientSessionState
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.ClientTransport
import net.moesli.scan7.multiplayer.DeviceInfo
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.FakeNetwork
import net.moesli.scan7.multiplayer.GameAction
import net.moesli.scan7.multiplayer.GuestRules
import net.moesli.scan7.multiplayer.HOST_DEVICE
import net.moesli.scan7.multiplayer.HostSession
import net.moesli.scan7.multiplayer.HostSessionState
import net.moesli.scan7.multiplayer.HostDirectory
import net.moesli.scan7.multiplayer.PlayerProfile
import net.moesli.scan7.multiplayer.HostTransport
import net.moesli.scan7.multiplayer.IntentRejected
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.PlayerAction
import net.moesli.scan7.multiplayer.ScanOrder
import net.moesli.scan7.multiplayer.mapPlayerIds
import net.moesli.scan7.multiplayer.nearby.Cancellable
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.LinkStats
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import kotlinx.coroutines.cancel
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** How the phones talk: the radio ([RadioSupport], `play` flavor) or the debug in-process network. */
enum class LinkMode { RADIO, IN_PROCESS }

/** What this phone hosts: the game, its QR link and who is connected. */
data class HostInfo(
    val gameId: Long,
    val link: JoinLink,
    val mode: LinkMode,
    /** Guests (not the host) with their claims, in join order. */
    val guests: List<DeviceInfo>,
    /** The host's own roster entry (its "me"). */
    val self: DeviceInfo,
    /** Host player id → who scans them (guests only), for the badges. */
    val scannedBy: Map<Long, DeviceInfo>,
    val transport: TransportStatus? = null,
    /** Radio counters for the technical details. */
    val radioStats: LinkStats? = null,
    /** The last player a guest's "Add me to the game" seated (the host's round screen says so once per [PlayerAdded.count]). */
    val added: PlayerAdded? = null,
)

/** "Anna joined the game" on the host: [count] goes up with every added player (one note each). */
data class PlayerAdded(val name: String, val count: Int)

/** What this phone joined. Player ids here are **local** (the joined copy in this phone's database). */
data class GuestInfo(
    val link: JoinLink,
    val mode: LinkMode,
    val deviceId: String,
    val status: ClientStatus,
    /** The joined copy (null until the first snapshot arrived). */
    val localGameId: Long?,
    /** Host's label, e.g. OfPlayer("Philip"). */
    val host: DeviceLabel,
    val me: DeviceInfo?,
    /** Local id of the player this phone is (`null` = not picked yet, or just helping). */
    val myPlayer: Long?,
    /** Local player id → the other phone that *is* that player (claim screen: "Anna is on another phone"). */
    val othersMe: Map<Long, DeviceInfo>,
    /** Local player ids this phone scans. */
    val myScans: Set<Long>,
    /** Local player id → the other phone that scans them (badges). */
    val scannedBy: Map<Long, DeviceInfo>,
    /** Local player ids whose current entry this phone made (Edit / Rescan / Reset allowed). */
    val myEntries: Set<Long>,
    /** Local id of every player of the host's game (claim screen). */
    val players: Map<Long, Player>,
    val pending: Int,
    /** The oldest refusal still to explain (local ids in [RefusalUi]). */
    val refusal: RefusalUi?,
    val claimRejection: ClaimRejected?,
    val joinRejection: JoinRejection?,
    val transport: TransportStatus? = null,
    /** Labels of every phone in the session by device id. */
    val labels: Map<String, DeviceLabel>,
    /** Radio counters for the technical details. */
    val radioStats: LinkStats? = null,
    /** Local player ids whose avatar this phone may change (its `me` and its scans, [GuestRules.mayChangeAvatar]). */
    val avatarPlayers: Set<Long> = emptySet(),
    /** The host refused the last "Change avatar" (until [ShareRuntime.clearAvatarRefusal]). */
    val avatarRefusal: AvatarProblem? = null,
    /** "My profile" this phone joined with (`null` = none): the claim screen offers "Add me to the game". */
    val profile: PlayerProfile? = null,
    /** The player this phone was before the host's game dropped them: the claim screen asks "Who are you now?". */
    val formerMe: String? = null,
)

/**
 * A refused guest action, ready for the dialog ("Already scored by Anna's phone"). [roundClosed]:
 * it was for a round the host has closed since ("The round was closed in the meantime").
 */
data class RefusalUi(val reject: IntentRejected, val by: DeviceLabel?, val roundClosed: Boolean = false)

data class ShareState(val host: HostInfo? = null, val guest: GuestInfo? = null)

/** What a guest keeps across an app restart (share_sessions.stateJson). */
@Serializable
private data class GuestSaved(val client: ClientSessionState, val hostToLocal: Map<Long, Long>, val uid: String? = null)

/**
 * The phone's multiplayer sessions (docs/dev/MULTI_DEVICE.md §4): at most one hosted game and one
 * joined game (the debug demo runs both at once over the in-process network). Everything session
 * related runs on one thread ([dispatcher]); the UI reads [state] and calls the methods from
 * anywhere.
 *
 * Host: the [HostSession] is backed by the database (store = [GameRepository.applyLocal]) and the
 * repository routes the game's UI actions through it, so the host's own taps and the guests'
 * intents take one path. Guest: the [ClientSession]'s mirror is written to the database as a
 * read-only joined copy (local hidden players, ids mapped), the repository routes that copy's UI
 * actions into intents, so the normal round / scan screens work unchanged.
 */
class ShareRuntime(
    context: Context,
    private val repository: GameRepository,
    private val radio: RadioSupport,
    /** Test seam: phones simulated in one JVM test share one session thread with their fake radio. */
    executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "scan7-share") },
    /** Test seam: the wall clock (resume on app start compares it with a finished game's end). */
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val context = context.applicationContext
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _state = MutableStateFlow(ShareState())
    val state: StateFlow<ShareState> = _state.asStateFlow()

    val radioAvailable: Boolean get() = radio.available

    private val scheduler = Scheduler { delayMs, block ->
        val job = scope.launch {
            delay(delayMs)
            block()
        }
        Cancellable { job.cancel() }
    }

    /** The in-process network of the debug demo (created on first use, lives on the session thread). */
    private var inProcess: FakeNetwork? = null

    private fun network(): FakeNetwork = inProcess ?: FakeNetwork(post = { block -> scope.launch { block() } }).also { inProcess = it }

    private inner class Hosting(val gameId: Long, val link: JoinLink, val mode: LinkMode, val session: HostSession) {
        var transportStatus: TransportStatus? = null
        var radioStats: LinkStats? = null
        var added: PlayerAdded? = null
        var profileId: String? = null
        /** Stopping for good: its session row is gone and must not be written back. */
        var stopping = false
        val jobs = mutableListOf<Job>()
    }

    private inner class Joined(val link: JoinLink, val mode: LinkMode, val deviceId: String, val session: ClientSession) {
        var hostToLocal: Map<Long, Long> = emptyMap()
        var localGameId: Long? = null
        var uid: String? = null
        var transportStatus: TransportStatus? = null
        var radioStats: LinkStats? = null
        var lastPlayers: Map<Long, Player> = emptyMap()
        val jobs = mutableListOf<Job>()

        /** The radio link's status collector (replaced with the link on "Join again"). */
        var statusJob: Job? = null
    }

    private var hosting: Hosting? = null
    private var joined: Joined? = null

    // ---- Host ------------------------------------------------------------------------------

    /** Share this game: starts (or resumes, same QR) its session. */
    fun host(gameId: Long, mode: LinkMode) {
        scope.launch { hostNow(gameId, mode) }
    }

    /** The start in flight (game, mode): a second start meanwhile is dropped (single flight). */
    private var starting: Pair<Long, LinkMode>? = null

    /** Bumped by every stop: a start that was overtaken by a stop (or a restart) gives up. */
    private var hostGeneration = 0

    /** The pending debounced [retryHosting]: a newer one replaces it. */
    private var retryJob: Job? = null

    /**
     * Single flight: hosting was null while a start (or a "try again" restart) waited for the
     * database, so the round screen's auto-resume started a second one at once (field log: two
     * startAdvertising 55 ms apart, the second failed with 8001 ALREADY_ADVERTISING).
     */
    private suspend fun hostNow(gameId: Long, mode: LinkMode) {
        if (hosting?.gameId == gameId && hosting?.mode == mode) return
        if (starting == gameId to mode) return
        starting = gameId to mode
        try {
            startHosting(gameId, mode)
        } finally {
            if (starting == gameId to mode) starting = null
        }
    }

    private suspend fun startHosting(gameId: Long, mode: LinkMode) {
        stopHostingNow()
        val generation = hostGeneration
        // Over the radio a phone is host or guest, not both (Nearby refuses the second role with
        // STATUS_OUT_OF_ORDER_API_CALL): sharing leaves a joined game. The debug demo does both in-process.
        if (mode == LinkMode.RADIO && joined?.mode == LinkMode.RADIO) leaveNow()
        val game = repository.loadGame(gameId) ?: return
        val players = repository.observeGame(gameId).first()?.everyone.orEmpty()
        val saved = repository.shareSession(gameId)?.takeIf { it.role == ROLE_HOST }
        // The code carries this app's id (incl. build suffix), so a joiner of another build says so at once.
        val link = saved?.let { JoinLink(it.sessionId, it.token, appId = context.packageName) } ?: JoinLink.create(appId = context.packageName)
        val profile = repository.myProfile()
        val restored = saved?.let { runCatching { HostSessionState.fromJson(it.stateJson) }.getOrNull() }
        // Stopped (or restarted) while this start read the database: don't share anyway.
        if (generation != hostGeneration) return
        val radioLink = if (mode == LinkMode.RADIO) radio.host(context, link, scheduler) ?: return else null
        val transport: HostTransport = radioLink?.transport ?: network().host
        lateinit var h: Hosting
        val session = HostSession(
            sessionId = link.sessionId,
            token = link.token,
            initial = game,
            players = players,
            transport = transport,
            clock = System::currentTimeMillis,
            restored = restored,
            onApplied = { _, _ -> hosting?.let(::saveHost) },
            // The hosted game id moves with "Same players, new game" (hostMovedTo).
            store = { _, action, now, _ -> runBlocking { repository.applyLocal(hosting?.gameId ?: gameId, { action }, now) } },
            // A guest's "Change avatar": the host's player keeps it (like an edit on this phone).
            playerStore = { p -> runBlocking { repository.updatePlayer(p.id, p.name, p.avatar) } },
            // Guests' profiles: aliases and "Add me to the game" use this phone's player list.
            directory = repositoryDirectory(),
            hostProfile = profile,
        )
        h = Hosting(gameId, link, mode, session)
        h.profileId = profile?.id
        hosting = h
        session.onChange = { hostChanged(h) }
        session.onPlayerAdded = { p -> playerAdded(p) }
        profile?.let { repository.setHostProfile(gameId, it.id) }
        repository.route(gameId) { build -> withContext(dispatcher) { session.perform(build(session.state)) } }
        // Players edited on this phone while sharing (name, avatar) reach the guests too.
        h.jobs += scope.launch { repository.players.collect(session::updatePlayers) }
        radioLink?.let { r ->
            h.jobs += scope.launch { r.status.collect { h.transportStatus = it; publish() } }
            h.jobs += scope.launch { r.stats.collect { h.radioStats = it; publish() } }
        }
        session.start()
        if (restored == null) claimOwnProfile(session)
        saveHost(h)
        if (mode == LinkMode.RADIO) radio.sessionActive(context, true)
        updateHostFilter(h)
        publish()
    }

    /**
     * App start / back in the app (U12): shares the newest saved host session again (same code), so
     * the guests come back without the host opening the game. Nothing while this phone already
     * hosts, starts or joins a game; a stopped share has no row ([stopHostingNow] deletes it before
     * anything else), so it never resumes by itself.
     */
    fun resumeSavedHost() = scope.launch {
        if (hosting != null || starting != null || joined != null) return@launch
        // The newest session only: a host session paused by joining another game (still saved)
        // stays paused while that joined game is the newer one (its round screen rejoins it).
        val row = repository.shareSessions().maxByOrNull { it.updatedAt }?.takeIf { it.role == ROLE_HOST } ?: return@launch
        val game = repository.loadGame(row.gameId) ?: return@launch
        // A finished game shares on only shortly after it ended (Play again / New game take the
        // phones along); an older one is forgotten instead of sharing on every app start (user,
        // 2026-10-26). A running game always resumes.
        val ended = game.finishedAt
        if (ended != null && now() - ended > FINISHED_RESUME_WINDOW_MS) {
            repository.deleteShareSession(row.gameId)
            return@launch
        }
        hostNow(row.gameId, LinkMode.RADIO)
    }

    /**
     * Q-4: the host is its "My profile" player when that player plays and no other phone is them
     * (guests then show "Philip" instead of "Host", their history names the host). Only while the
     * host is nobody yet; "You are" on the share sheet still changes it.
     */
    private suspend fun claimOwnProfile(session: HostSession) {
        val self = session.roster.firstOrNull { it.deviceId == HOST_DEVICE }
        if (self?.me != null) return
        val mine = repository.myPlayerId() ?: return
        if (mine !in session.state.playerIds || session.roster.any { it.deviceId != HOST_DEVICE && it.me == mine }) return
        session.claim(mine, (self?.scans.orEmpty() + mine).distinct())
    }

    /** "Same players, new game" while sharing: the guests move along to [gameId]. */
    fun hostMovedTo(gameId: Long) {
        scope.launch {
            val h = hosting ?: return@launch
            if (h.gameId == gameId) return@launch
            val game = repository.loadGame(gameId) ?: return@launch
            val players = repository.observeGame(gameId).first()?.everyone.orEmpty()
            repository.route(h.gameId, null)
            repository.setScanFilter(h.gameId, null)
            repository.deleteShareSession(h.gameId)
            val moved = Hosting(gameId, h.link, h.mode, h.session).also {
                it.transportStatus = h.transportStatus
                it.radioStats = h.radioStats
                it.profileId = h.profileId
                it.jobs += h.jobs
            }
            hosting = moved
            h.profileId?.let { repository.setHostProfile(gameId, it) }
            h.session.onPlayerAdded = { p -> playerAdded(p) }
            h.session.newGame(game, players)
            claimOwnProfile(h.session)
            repository.route(gameId) { build -> withContext(dispatcher) { h.session.perform(build(h.session.state)) } }
            h.session.onChange = { hostChanged(moved) }
            saveHost(moved)
            updateHostFilter(moved)
            publish()
        }
    }

    /**
     * The share sheet's Try again / back from the settings: a fresh radio for the same session and
     * QR code (paused, then shared again), so phones already connected find it again.
     */
    fun retryHosting(gameId: Long) = scope.launch {
        // Debounced: back from the settings and the checklist's "fixed" both ask for a try within
        // a few ms; the newer request replaces a pending one, so the radio restarts once.
        retryJob?.cancel()
        retryJob = coroutineContext[Job]
        delay(RETRY_DEBOUNCE_MS)
        withContext(NonCancellable) {
            val h = hosting?.takeIf { it.gameId == gameId && it.mode == LinkMode.RADIO } ?: return@withContext
            RadioLog.app.add("app", "host: try again")
            stopHostingNow(keepSession = true)
            hostNow(h.gameId, LinkMode.RADIO)
        }
    }

    /** Host: "who am I · who do I scan" (the host always wins). */
    fun hostClaim(me: Long?, scans: List<Long>) = scope.launch { hosting?.session?.claim(me, scans) }

    /** Share sheet → remove a phone. */
    fun removeGuest(deviceId: String) = scope.launch { hosting?.session?.remove(deviceId) }

    /** Stop sharing: every phone is disconnected, the game goes back to the plain local path. */
    fun stopHosting() = scope.launch { stopHostingNow() }

    /**
     * Ends sharing. [keepSession] pauses it instead: the saved session (code, guests, claims) stays,
     * so opening the game again shares it with the same QR code (RoundRoute's auto-resume).
     */
    private suspend fun stopHostingNow(keepSession: Boolean = false) {
        hostGeneration++
        val h = hosting ?: return
        if (!keepSession) {
            // Delete the saved session first, while this phone still shows as sharing: the round /
            // Game over screens resume a saved host session as soon as `host` turns null, and during
            // the flush below they found the row and shared the same code again (MP-5).
            h.stopping = true
            repository.deleteShareSession(h.gameId)
        }
        hosting = null
        if (!keepSession) {
            // For good: the guests are told (their Game over offers to go on without this phone);
            // over the radio the frame needs a moment before the links close.
            val linked = h.session.connectedDevices.isNotEmpty()
            h.session.end()
            if (h.mode == LinkMode.RADIO && linked) delay(END_FLUSH_MS)
        }
        h.session.stop()
        h.jobs.forEach { it.cancel() }
        repository.route(h.gameId, null)
        repository.setScanFilter(h.gameId, null)
        if (h.mode == LinkMode.RADIO && joined?.mode != LinkMode.RADIO) radio.sessionActive(context, false)
        if (h.mode == LinkMode.IN_PROCESS && joined == null) inProcess = null
        publish()
    }

    /**
     * After every game / roster change. Saving here (not only after applied actions) keeps joins,
     * claims and removals across a host restart: a guest's "I am Anna" before the first score was lost.
     */
    private fun hostChanged(h: Hosting) {
        saveHost(h)
        updateHostFilter(h)
        publish()
    }

    /** A guest's "Add me to the game" seated [p]: the host's round screen says so once. */
    private fun playerAdded(p: Player) {
        val h = hosting ?: return
        h.added = PlayerAdded(p.name, (h.added?.count ?: 0) + 1)
        publish()
    }

    private fun updateHostFilter(h: Hosting) {
        repository.setScanFilter(h.gameId, ScanOrder.playersOf(h.session.state, h.session.roster, HOST_DEVICE))
    }

    private fun saveHost(h: Hosting) {
        if (hosting !== h || h.stopping) return // stopped (or moved on): don't write its session back
        runCatching {
            runBlocking {
                repository.saveShareSession(
                    ShareSessionEntity(h.gameId, ROLE_HOST, h.link.sessionId, h.link.token, h.session.exportState().toJson(), System.currentTimeMillis()),
                )
            }
        }.onFailure { Log.w(TAG, "saving the host session failed", it) }
    }

    // ---- Guest -----------------------------------------------------------------------------

    /** Join the game of [link] (a scanned QR / deep link, or the debug demo's host). */
    fun join(link: JoinLink, mode: LinkMode) {
        scope.launch {
            val current = joined
            if (current != null && current.link.sameSession(link) && current.mode == mode) {
                when (current.session.view.value.status) {
                    ClientStatus.JOINED -> return@launch
                    // "Join again" (same code) while not connected: a fresh radio link for the same
                    // session; outbox, claims and copy stay (leaving would release the claims).
                    ClientStatus.CONNECTING, ClientStatus.DISCONNECTED -> {
                        transportFor(current)?.let(current.session::attach)
                        return@launch
                    }
                    // Refused (e.g. this phone was removed): scanning the code again joins afresh.
                    // Refused, left, or the host stopped sharing: the code may work again (shared anew).
                    ClientStatus.REJECTED, ClientStatus.LEFT, ClientStatus.ENDED -> Unit
                }
            }
            leaveNow()
            // Joining over the radio pauses this phone's own sharing (field test: the 8 Pro still hosted
            // its game and every connection request failed with 8009). The game and its code stay:
            // opening it again shares it with the same QR code.
            if (mode == LinkMode.RADIO && hosting?.mode == LinkMode.RADIO) stopHostingNow(keepSession = true)
            val deviceId = repository.deviceId().let { if (mode == LinkMode.IN_PROCESS) "demo-$it" else it }
            val saved = repository.shareSessions().firstOrNull { it.role == ROLE_GUEST && it.sessionId == link.sessionId }
            val savedState = saved?.let { runCatching { json.decodeFromString(GuestSaved.serializer(), it.stateJson) }.getOrNull() }
            val session = ClientSession(link.sessionId, link.token, deviceId, restored = savedState?.client, profile = repository.myProfile())
            val j = Joined(link, mode, deviceId, session)
            savedState?.let {
                j.hostToLocal = it.hostToLocal
                j.uid = it.uid
                j.localGameId = saved.gameId
                // Rejoin (app restart): the copy's actions must go to the host again. mirror() only
                // routes when the local id changes, so without this every Bust / scan on the restored
                // copy hit the read-only database and was lost.
                repository.route(saved.gameId, guestRouter(j))
            }
            joined = j
            val transport = transportFor(j) ?: return@launch
            if (mode == LinkMode.RADIO) radio.sessionActive(context, true)
            j.jobs += scope.launch {
                session.view.collect { v ->
                    // Removed by the host: forget its saved rejoin so the phone stops knocking (also
                    // after a restart); the copy stays read-only, the round screen says "removed",
                    // and scanning the code again joins afresh. (Calling leaveNow() here cancelled
                    // this very collector before the saved session was deleted.)
                    // The host stopped sharing: the same, its code is dead (the copy keeps the last state).
                    if ((v.status == ClientStatus.REJECTED && v.joinRejection == JoinRejection.REMOVED) || v.status == ClientStatus.ENDED) {
                        forgetSavedRejoin(j)
                    } else {
                        mirror(j)
                    }
                    publish()
                }
            }
            session.attach(transport)
        }
    }

    /** A new link to [j]'s host (first join or "Join again"); the radio's status follows it. */
    private fun transportFor(j: Joined): ClientTransport? {
        if (j.mode != LinkMode.RADIO) return network().connect()
        val r = radio.join(context, j.link, scheduler) ?: return null
        j.statusJob?.cancel()
        j.statusJob = scope.launch {
            launch { r.stats.collect { j.radioStats = it; publish() } }
            r.status.collect { j.transportStatus = it; publish() }
        }
        return r.transport
    }

    private suspend fun forgetSavedRejoin(j: Joined) {
        val id = j.localGameId ?: return
        repository.route(id, null)
        repository.setScanFilter(id, null)
        repository.deleteShareSession(id)
        if (j.mode == LinkMode.RADIO && hosting?.mode != LinkMode.RADIO) radio.sessionActive(context, false)
    }

    /**
     * Home → Delete game, before the game is deleted: a hosted game stops sharing and a joined copy
     * leaves its game (otherwise the live mirror wrote the deleted copy back as a new game).
     */
    suspend fun forgetGame(gameId: Long) = withContext(dispatcher) {
        if (hosting?.gameId == gameId) stopHostingNow()
        if (joined?.localGameId == gameId) leaveNow()
    }

    /** "Who are you · who do you scan?" ([me] / [scans] are local ids; `null` me = just helping). */
    fun claim(me: Long?, scans: List<Long>, helperName: String?, force: Boolean) = scope.launch {
        val j = joined ?: return@launch
        val localToHost = j.hostToLocal.entries.associate { (h, l) -> l to h }
        j.session.claim(me?.let(localToHost::get), scans.mapNotNull(localToHost::get), helperName, force)
    }

    /** "Add me to the game" (+ extra players to scan, local ids): the host seats this phone's profile. */
    fun addMe(scans: List<Long>) = scope.launch {
        val j = joined ?: return@launch
        val localToHost = j.hostToLocal.entries.associate { (h, l) -> l to h }
        j.session.addMe(scans.mapNotNull(localToHost::get))
    }

    fun clearRefusal() = scope.launch { joined?.session?.clearRejections() }

    /** Guest "Change avatar" for the local player [localId] (the joined copy updates with the host's snapshot). */
    fun setAvatar(localId: Long, avatar: Avatar) = scope.launch {
        val j = joined ?: return@launch
        val hostId = j.hostToLocal.entries.firstOrNull { it.value == localId }?.key ?: return@launch
        j.session.setAvatar(hostId, avatar)
        repository.updateSavedAvatar(localId, avatar)
    }

    fun clearAvatarRefusal() = scope.launch { joined?.session?.clearAvatarRejection() }

    fun clearClaimRejection() = scope.launch { joined?.session?.clearClaimRejection() }

    /**
     * The Join screen's Try again / back from the settings: a fresh radio link for the joined session
     * (outbox, claims and saved rejoin stay; a leave + join deleted the saved session every time).
     */
    fun retryJoin() = scope.launch {
        val j = joined?.takeIf { it.mode == LinkMode.RADIO } ?: return@launch
        if (j.session.view.value.status == ClientStatus.JOINED) return@launch
        RadioLog.app.add("app", "guest: try again")
        transportFor(j)?.let(j.session::attach)
    }

    /** Phone switches the radio depends on, for the join / share screens (`null` without a radio). */
    fun radioSettings(): RadioSettings? = radio.settings(context)

    fun playServices(): PlayServicesInfo? = radio.playServices(context)

    fun fixPlayServices(activity: android.app.Activity) = radio.fixPlayServices(activity)

    /** Leave game: the claims are released; the joined copy stays in the history. */
    fun leave() = scope.launch { leaveNow() }

    /**
     * Back out of the Join screen for [link]: a join that never connected (no joined copy yet) is
     * cancelled (discovery and the foreground service stop), so no ghost session keeps searching.
     * A joined game (or one joined before, now reconnecting) stays: the round screen has Leave.
     */
    fun cancelJoin(link: JoinLink) = scope.launch {
        val j = joined?.takeIf { it.link.sameSession(link) } ?: return@launch
        if (j.localGameId != null || j.session.view.value.status == ClientStatus.JOINED) return@launch
        RadioLog.app.add("app", "guest: join cancelled")
        leaveNow()
    }

    private suspend fun leaveNow() {
        val j = joined ?: return
        joined = null
        j.session.leave()
        j.jobs.forEach { it.cancel() }
        j.statusJob?.cancel()
        j.localGameId?.let {
            repository.route(it, null)
            repository.setScanFilter(it, null)
            repository.deleteShareSession(it)
        }
        if (j.mode == LinkMode.RADIO && hosting?.mode != LinkMode.RADIO) radio.sessionActive(context, false)
        publish()
    }

    /** Writes the guest's view of the host's game into its joined copy and keeps the routing current. */
    private suspend fun mirror(j: Joined) {
        val v = j.session.view.value
        val game = v.game ?: return saveGuest(j)
        if (v.players != j.lastPlayers) {
            j.hostToLocal = repository.joinedPlayers(v.players.values, j.hostToLocal)
            j.lastPlayers = v.players
        }
        val map = j.hostToLocal
        if (game.everyoneIds.any { it !in map }) return
        val uid = sharedGameUid(j.link.sessionId, game.id)
        val existing = if (j.uid == uid) j.localGameId else repository.joinedGameId(uid)
        val hostLabel = v.roster.firstOrNull { it.deviceId == HOST_DEVICE }?.label(v.players)
        val hostName = (hostLabel as? DeviceLabel.OfPlayer)?.name.orEmpty()
        val local = game.mapPlayerIds { map.getValue(it) }.copy(scanOnly = null)
        val id = runCatching { repository.saveJoinedGame(existing, uid, hostName, local, v.hostProfile?.id, j.session.profile?.id) }
            .onFailure { Log.w(TAG, "mirror failed", it) }
            .getOrNull() ?: return
        if (j.localGameId != id) {
            j.localGameId?.let {
                repository.route(it, null)
                repository.setScanFilter(it, null)
                // The previous copy ("Same players, new game") must not be rejoined with an old outbox.
                repository.deleteShareSession(it)
            }
            j.localGameId = id
            repository.route(id, guestRouter(j))
        }
        j.uid = uid
        repository.setScanFilter(id, j.session.myScans.mapNotNull(map::get).toSet())
        saveGuest(j)
    }

    private suspend fun saveGuest(j: Joined) {
        val id = j.localGameId ?: return
        val saved = GuestSaved(j.session.exportState(), j.hostToLocal, j.uid)
        repository.saveShareSession(
            ShareSessionEntity(id, ROLE_GUEST, j.link.sessionId, j.link.token, json.encodeToString(GuestSaved.serializer(), saved), System.currentTimeMillis()),
        )
    }

    /**
     * The joined copy's UI actions: mapped to host ids and sent as intents. The copy itself only
     * changes when the host's event arrives; the caller gets the copy with the action applied
     * optimistically (so "Scan next" moves on right away).
     */
    private fun guestRouter(j: Joined) = GameRepository.ActionRouter { build ->
        withContext(dispatcher) {
            val id = checkNotNull(j.localGameId)
            val local = checkNotNull(repository.loadGame(id))
            val action = build(local)
            val localToHost = j.hostToLocal.entries.associate { (h, l) -> l to h }
            val hostAction: GameAction = action.mapPlayerIds { localToHost[it] ?: error("Unknown player $it") }
            // Host-only actions are never offered on a guest. Anything else goes to the host even if
            // this copy says no (someone scored first, the round was closed, no snapshot yet after a
            // restart): the host decides and its refusal is explained. A local check here made
            // these actions fail silently, e.g. every scan after a restart while the host was away.
            check(!hostAction.hostOnly) { "Not allowed for a guest" }
            j.session.perform(hostAction)
            runCatching { action.apply(local, System.currentTimeMillis(), 0) }.getOrDefault(local)
        }
    }

    // ---- State -----------------------------------------------------------------------------

    private fun publish() {
        _state.value = ShareState(host = hosting?.let(::hostInfo), guest = joined?.let(::guestInfo))
    }

    private fun hostInfo(h: Hosting): HostInfo {
        val roster = h.session.roster
        val guests = roster.filter { it.deviceId != HOST_DEVICE }
        return HostInfo(
            gameId = h.gameId,
            link = h.link,
            mode = h.mode,
            guests = guests,
            self = roster.first { it.deviceId == HOST_DEVICE },
            scannedBy = guests.flatMap { d -> d.scans.map { it to d } }.toMap(),
            transport = h.transportStatus,
            radioStats = h.radioStats,
            added = h.added,
        )
    }

    /** The host's [HostDirectory] on this phone's database (runs on the session thread, like the store). */
    private fun repositoryDirectory() = object : HostDirectory {
        override fun aliases(profileId: String): Set<Long> = runBlocking { repository.aliases(profileId) }

        override fun addAlias(profileId: String, playerId: Long) = runBlocking { repository.addAlias(profileId, playerId) }

        override fun playerFor(profile: PlayerProfile, exclude: Set<Long>): Player = runBlocking { repository.playerForProfile(profile, exclude) }
    }

    private fun guestInfo(j: Joined): GuestInfo {
        val v = j.session.view.value
        val map = j.hostToLocal
        val local = { id: Long -> map[id] }
        val me = v.roster.firstOrNull { it.deviceId == j.deviceId }
        val labels = v.roster.associate { it.deviceId to it.label(v.players) }
        val game = v.game
        val refusal = v.rejections.firstOrNull()?.let { r ->
            val round = (v.rejectedActions[r.intentId] as? PlayerAction)?.round
            val closed = game != null && round != null && round in 1..game.rounds.size && game.round(round).isClosed
            RefusalUi(r, r.author?.let(labels::get), closed)
        }
        val myEntries = if (game == null) emptySet() else {
            v.authors.filter { (k, d) -> d == j.deviceId && k.round == game.currentRound.number }.keys.mapNotNull { local(it.playerId) }.toSet()
        }
        return GuestInfo(
            link = j.link,
            mode = j.mode,
            deviceId = j.deviceId,
            status = v.status,
            localGameId = j.localGameId,
            host = labels[HOST_DEVICE] ?: DeviceLabel.Host,
            me = me,
            myPlayer = me?.me?.let(local),
            othersMe = v.roster.filter { it.deviceId != j.deviceId && it.me != null }.mapNotNull { d -> local(d.me!!)?.let { it to d } }.toMap(),
            myScans = me?.scans.orEmpty().mapNotNull(local).toSet(),
            scannedBy = v.roster.filter { it.deviceId != j.deviceId }.flatMap { d -> d.scans.mapNotNull(local).map { it to d } }.toMap(),
            myEntries = myEntries,
            players = v.players.mapNotNull { (h, p) -> local(h)?.let { it to p.copy(id = it) } }.toMap(),
            pending = v.pending.size,
            refusal = refusal,
            claimRejection = v.claimRejection,
            avatarPlayers = v.players.keys.filter { GuestRules.mayChangeAvatar(me, it) }.mapNotNull(local).toSet(),
            avatarRefusal = v.avatarRejection?.problem,
            joinRejection = v.joinRejection,
            transport = j.transportStatus,
            labels = labels,
            radioStats = j.radioStats,
            profile = j.session.profile,
            formerMe = v.formerMe,
        )
    }

    /** Test seam: the process dies (nothing is cleaned up or sent; a new runtime on the same database restarts it). */
    internal fun killForTest() = scope.cancel()

    /** Local player id of the host's [hostPlayerId] on the joined copy (claim conflicts), if known. */
    fun localPlayerId(hostPlayerId: Long): Long? = joined?.hostToLocal?.get(hostPlayerId)

    private companion object {
        const val TAG = "ShareRuntime"
        const val ROLE_HOST = "HOST"
        const val ROLE_GUEST = "GUEST"
        const val RETRY_DEBOUNCE_MS = 300L

        /** Stop sharing over the radio: time for the "ended" frame and the graceful disconnects (300 ms) to get out. */
        const val END_FLUSH_MS = 500L
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Id of a shared game across phones (`sessionId:hostGameId`): a rejoin updates the same joined copy. */
internal fun sharedGameUid(sessionId: String, hostGameId: Long) = "$sessionId:$hostGameId"

/** How long after a game ended its share still resumes on app start (later: forgotten). */
const val FINISHED_RESUME_WINDOW_MS = 10 * 60 * 1000L
