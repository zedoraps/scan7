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
    /** When this saved session continued by itself because its game was opened (the round screen says so); `null` = the user shared it. */
    val continuedAt: Long? = null,
    /** The foreground service and its notification run ([SharePolicy]; `false` e.g. while the radio can't work). */
    val service: Boolean = true,
    /** It advertises, tries to, or a phone is connected; `false` = the radio stopped until the user acts. */
    val working: Boolean = true,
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
    /** Not searching any more ([SharePolicy]): the session and its outbox wait until its game is opened. */
    val paused: Boolean = false,
    /** The foreground service and its notification run. */
    val service: Boolean = true,
    /** Protocol of a host that refused the join ([ShareText.joinRejection]). */
    val hostProtocol: Int? = null,
) {
    /** Refused, removed, left, or the host stopped sharing: nothing to continue. */
    val over: Boolean get() = status.isOver
}

private val ClientStatus.isOver: Boolean
    get() = this == ClientStatus.REJECTED || this == ClientStatus.LEFT || this == ClientStatus.ENDED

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
    /** Test seam: the wall clock ([SharePolicy]'s times). */
    private val now: () -> Long = System::currentTimeMillis,
    /** When radio and notification run; the test radio's harness shortens its limits. */
    @Volatile internal var policy: SharePolicy = SharePolicy(),
    /** The app is on screen right now; [setForeground] keeps it current. */
    foreground: Boolean = true,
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

    private inner class Hosting(
        val gameId: Long,
        val link: JoinLink,
        val mode: LinkMode,
        val session: HostSession,
        /** When a phone was last connected, or the user last shared: `share_sessions.updatedAt` ([SharePolicy.continues]). */
        var usedAt: Long,
        /** It continued by itself when its game was opened (then [usedAt] stays until a phone comes back). */
        var continuedAt: Long? = null,
    ) {
        /** When a phone was last connected; the start of sharing before that. */
        var lastConnectedAt = now()
        private var hadPhones = false

        val connected: Int get() = session.roster.count { it.connected && it.deviceId != HOST_DEVICE }

        val working: Boolean get() = connected > 0 || transportStatus.isWorking

        fun noteConnections() {
            val any = connected > 0
            if (any || hadPhones) {
                lastConnectedAt = now()
                usedAt = lastConnectedAt
            }
            hadPhones = any
        }
        var transportStatus: TransportStatus? = null
        var radioStats: LinkStats? = null
        var added: PlayerAdded? = null
        var profileId: String? = null
        /** Stopping for good: its session row is gone and must not be written back. */
        var stopping = false
        val jobs = mutableListOf<Job>()
    }

    private inner class Joined(
        val link: JoinLink,
        val mode: LinkMode,
        val deviceId: String,
        val session: ClientSession,
        /** When the host was last connected, or the user last joined: `share_sessions.updatedAt` ([SharePolicy.continues]). */
        var usedAt: Long,
    ) {
        /** Not searching ([SharePolicy]); actions still go to the outbox. */
        var paused = false

        /** When the host was last connected; the start of the search before that. */
        var lastConnectedAt = now()
        private var wasJoined = false

        val status: ClientStatus get() = session.view.value.status

        /**
         * Going on with another session keeps this one's saved rejoin (claims, outbox): it is paused, or
         * the host's other protocol refused it, until both phones are updated.
         */
        val keepsSession: Boolean get() = paused || (status == ClientStatus.REJECTED && session.view.value.joinRejection == JoinRejection.VERSION_MISMATCH)

        fun noteConnection() {
            val linked = status == ClientStatus.JOINED
            if (linked || wasJoined) {
                lastConnectedAt = now()
                usedAt = lastConnectedAt
            }
            wasJoined = linked
        }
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

    /** Share this game (the user's tap): starts its session, or continues a saved one (same QR) however old it is. */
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
    private suspend fun hostNow(gameId: Long, mode: LinkMode, continued: Boolean = false) {
        if (hosting?.gameId == gameId && hosting?.mode == mode) return
        if (starting == gameId to mode) return
        starting = gameId to mode
        try {
            startHosting(gameId, mode, continued)
        } finally {
            if (starting == gameId to mode) starting = null
        }
    }

    private suspend fun startHosting(gameId: Long, mode: LinkMode, continued: Boolean) {
        stopHostingNow()
        val generation = hostGeneration
        // Over the radio a phone is host or guest, not both (Nearby refuses the second role with
        // STATUS_OUT_OF_ORDER_API_CALL): sharing leaves a joined game. The debug demo does both in-process.
        if (mode == LinkMode.RADIO) {
            joinGeneration++ // a join still starting is overtaken
            joined?.takeIf { it.mode == LinkMode.RADIO }?.let { if (it.keepsSession) setAside(it) else leaveNow() }
        }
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
        h = Hosting(
            gameId, link, mode, session,
            usedAt = if (continued && saved != null) saved.updatedAt else now(),
            continuedAt = if (continued) now() else null,
        )
        h.profileId = profile?.id
        hosting = h
        session.onChange = { hostChanged(h) }
        session.onPlayerAdded = { p -> playerAdded(p) }
        profile?.let { repository.setHostProfile(gameId, it.id) }
        repository.route(gameId) { build -> withContext(dispatcher) { session.perform(build(session.state)) } }
        // Players edited on this phone while sharing (name, avatar) reach the guests too.
        h.jobs += scope.launch { repository.players.collect(session::updatePlayers) }
        radioLink?.let { r ->
            // The session may have moved on to the next game ([hostMovedTo]).
            fun current() = hosting?.takeIf { it.session === session } ?: h
            h.jobs += scope.launch { r.status.collect { current().transportStatus = it; publish() } }
            h.jobs += scope.launch { r.stats.collect { current().radioStats = it; publish() } }
        }
        session.start()
        if (restored == null) claimOwnProfile(session)
        saveHost(h)
        updateHostFilter(h)
        publish()
    }

    /**
     * The user is back in game [gameId] (its round, round menu, camera, scoreboard or Game over is on
     * top): its saved session continues by itself (U12), the host's with the same code, the guest's
     * rejoins, if it was really in use recently ([SharePolicy.continues]). Never on app start or on a
     * screen outside the game. Nothing while this phone hosts, starts or joins another game (a paused
     * joined one is set aside, its outbox kept); a stopped share has no row ([stopHostingNow] deletes it
     * before anything else), so it never continues by itself. Nothing is ever deleted here.
     */
    fun continueSaved(gameId: Long) = scope.launch {
        val j = joined
        if (j != null && j.localGameId == gameId) {
            if (j.paused && continues(gameId, j.usedAt, guest = true)) relink(j)
            return@launch
        }
        val row = savedToContinue(gameId) ?: return@launch
        RadioLog.app.add("app", "continue the saved session (${row.role})")
        when (row.role) {
            ROLE_HOST -> hostNow(gameId, LinkMode.RADIO, continued = true)
            ROLE_GUEST -> joinNow(JoinLink(row.sessionId, row.token), LinkMode.RADIO, continued = true)
        }
    }

    /** Whether [continueSaved] would do something (the round screen asks for permissions only then). */
    suspend fun canContinue(gameId: Long): Boolean = withContext(dispatcher) {
        val j = joined
        if (j != null && j.localGameId == gameId) j.paused && continues(gameId, j.usedAt, guest = true) else savedToContinue(gameId) != null
    }

    private suspend fun savedToContinue(gameId: Long): ShareSessionEntity? {
        if (!isFree()) return null
        val row = repository.shareSession(gameId) ?: return null
        // A game abandoned while nothing was shared keeps its row: opening it in the history never shares it.
        if (row.role == ROLE_HOST && repository.loadGame(gameId)?.abandoned != false) return null
        return row.takeIf { continues(gameId, it.updatedAt, guest = it.role == ROLE_GUEST) }
    }

    /** Nothing is shared, joined or about to be (a paused or ended joined game doesn't count). */
    private fun isFree(): Boolean =
        radio.available && hosting == null && starting == null && joining == null && joined.let { it == null || it.paused || it.status.isOver }

    private suspend fun continues(gameId: Long, usedAt: Long, guest: Boolean): Boolean {
        val game = repository.loadGame(gameId) ?: return false
        return policy.continues(game.finishedAt, usedAt, now(), guest)
    }

    /** Game over: this finished game's share is paused or saved, and Play again / New game continue it ([hostMovedTo]). */
    suspend fun canShareOn(gameId: Long): Boolean = withContext(dispatcher) { savedToShareOn(gameId) }

    private suspend fun savedToShareOn(gameId: Long): Boolean {
        if (!isFree()) return false
        val row = repository.shareSession(gameId)?.takeIf { it.role == ROLE_HOST } ?: return false
        val game = repository.loadGame(gameId) ?: return false
        return policy.sharesOn(game.finishedAt, row.updatedAt, now())
    }

    /** Game over → Stop sharing while the share is only saved: its code is forgotten. */
    fun forgetSaved(gameId: Long) = scope.launch {
        if (hosting?.gameId == gameId) return@launch
        if (repository.shareSession(gameId)?.role == ROLE_HOST) repository.deleteShareSession(gameId)
    }

    /**
     * The host opened a running game whose share is too long ago to continue by itself: `true` once per
     * share, so the round screen offers "Share again" instead of leaving the phones out silently.
     */
    suspend fun takeSharedBefore(gameId: Long): Boolean = withContext(dispatcher) {
        if (!isFree()) return@withContext false
        val row = repository.shareSession(gameId)?.takeIf { it.role == ROLE_HOST } ?: return@withContext false
        val game = repository.loadGame(gameId) ?: return@withContext false
        if (game.finishedAt != null || policy.continues(null, row.updatedAt, now())) return@withContext false
        val told = "$gameId:${row.sessionId}:${row.updatedAt}"
        if (repository.setting(KEY_SHARED_BEFORE).first() == told) return@withContext false
        repository.putSetting(KEY_SHARED_BEFORE, told)
        true
    }

    /** A game was started without taking the phones along (Solo challenge): sharing the game it abandoned ends. */
    fun stopIfAbandoned() = scope.launch {
        val h = hosting ?: return@launch
        if (repository.loadGame(h.gameId)?.abandoned != false) stopHostingNow()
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

    /**
     * "Same players, new game" while sharing: the guests move along to [gameId]. [from] = the finished
     * game whose Game over it was started on: its paused or saved share continues first (same code, the
     * tap counts as sharing), so the phones come back without a new QR scan, also after a long break.
     */
    fun hostMovedTo(gameId: Long, from: Long? = null) {
        scope.launch {
            while (starting != null) delay(20) // Game over's own continue may be under way
            if (hosting == null && from != null && savedToShareOn(from)) hostNow(from, LinkMode.RADIO)
            val h = hosting ?: return@launch
            if (h.gameId == gameId) return@launch
            val game = repository.loadGame(gameId) ?: return@launch
            val players = repository.observeGame(gameId).first()?.everyone.orEmpty()
            repository.route(h.gameId, null)
            repository.setScanFilter(h.gameId, null)
            repository.deleteShareSession(h.gameId)
            // Play again / New game while sharing = the user shares (rule 1).
            val moved = Hosting(gameId, h.link, h.mode, h.session, usedAt = now()).also {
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
     * so opening the game again ([continueSaved]) or Share this game shares it with the same QR code.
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
        } else {
            // The last word on when it was in use (SharePolicy.continues).
            h.noteConnections()
            saveHost(h)
        }
        hosting = null
        // From here on this phone's taps go straight to the database: through the route they reached the
        // session during the flush below, whose store then wrote to the first game it had shared.
        repository.route(h.gameId, null)
        if (!keepSession) {
            // For good: the guests are told (their Game over offers to go on without this phone);
            // over the radio the frame needs a moment before the links close.
            val linked = h.session.connectedDevices.isNotEmpty()
            h.session.end()
            if (h.mode == LinkMode.RADIO && linked) delay(END_FLUSH_MS)
        }
        h.session.stop()
        h.jobs.forEach { it.cancel() }
        repository.setScanFilter(h.gameId, null) // last: end() still set it (hostChanged)
        if (h.mode == LinkMode.IN_PROCESS && joined == null) inProcess = null
        publish()
    }

    /**
     * After every game / roster change. Saving here (not only after applied actions) keeps joins,
     * claims and removals across a host restart: a guest's "I am Anna" before the first score was lost.
     */
    private fun hostChanged(h: Hosting) {
        h.noteConnections()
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
                    ShareSessionEntity(h.gameId, ROLE_HOST, h.link.sessionId, h.link.token, h.session.exportState().toJson(), h.usedAt),
                )
            }
        }.onFailure { Log.w(TAG, "saving the host session failed", it) }
    }

    // ---- Guest -----------------------------------------------------------------------------

    /** Join the game of [link] (a scanned QR / deep link, or the debug demo's host). */
    fun join(link: JoinLink, mode: LinkMode) {
        scope.launch { joinNow(link, mode, continued = false) }
    }

    /** The join in flight: a second one for the same session meanwhile is dropped (single flight). */
    private var joining: Pair<JoinLink, LinkMode>? = null

    /** Bumped by every join, leave and share: a join that was overtaken while it read the database gives up. */
    private var joinGeneration = 0

    private suspend fun joinNow(link: JoinLink, mode: LinkMode, continued: Boolean) {
        if (joining?.let { it.first.sameSession(link) && it.second == mode } == true) return
        val generation = ++joinGeneration
        val mine = link to mode
        joining = mine
        try {
            startJoin(link, mode, continued) { generation == joinGeneration }
        } finally {
            if (joining === mine) joining = null
        }
    }

    private suspend fun startJoin(link: JoinLink, mode: LinkMode, continued: Boolean, wanted: () -> Boolean) {
        val current = joined
        if (current != null && current.link.sameSession(link) && current.mode == mode) {
            when (current.status) {
                ClientStatus.JOINED -> return
                // "Join again" (same code) while not connected: a fresh radio link for the same
                // session; outbox, claims and copy stay (leaving would release the claims).
                ClientStatus.CONNECTING, ClientStatus.DISCONNECTED -> {
                    if (!continued) current.usedAt = now()
                    relink(current)
                    return
                }
                // Refused (e.g. this phone was removed): scanning the code again joins afresh; after an
                // update it continues the session another protocol refused (setAside, below).
                // Left, or the host stopped sharing: the code may work again (shared anew).
                ClientStatus.REJECTED, ClientStatus.LEFT, ClientStatus.ENDED -> Unit
            }
        }
        if (current?.keepsSession == true) setAside(current) else leaveNow()
        // Joining over the radio pauses this phone's own sharing (field test: the 8 Pro still hosted
        // its game and every connection request failed with 8009). The game and its code stay:
        // opening it again shares it with the same QR code.
        if (mode == LinkMode.RADIO && hosting?.mode == LinkMode.RADIO) stopHostingNow(keepSession = true)
        val deviceId = repository.deviceId().let { if (mode == LinkMode.IN_PROCESS) "demo-$it" else it }
        val saved = repository.shareSessions().firstOrNull { it.role == ROLE_GUEST && it.sessionId == link.sessionId }
        val savedState = saved?.let { runCatching { json.decodeFromString(GuestSaved.serializer(), it.stateJson) }.getOrNull() }
        val profile = repository.myProfile()
        if (!wanted()) return
        val session = ClientSession(link.sessionId, link.token, deviceId, restored = savedState?.client, profile = profile)
        val j = Joined(link, mode, deviceId, session, usedAt = if (continued && saved != null) saved.updatedAt else now())
        saved?.let {
            // Also when its state can't be read: it starts over in the same copy. Without the copy's id its
            // screens took this phone for free after a refusal and joined again and again.
            j.localGameId = saved.gameId
            j.hostToLocal = savedState?.hostToLocal.orEmpty()
            j.uid = savedState?.uid
            // Rejoin (app restart): the copy's actions must go to the host again. mirror() only
            // routes when the local id changes, so without this every Bust / scan on the restored
            // copy hit the read-only database and was lost.
            repository.route(saved.gameId, guestRouter(j))
        }
        joined = j
        val transport = transportFor(j) ?: return
        j.jobs += scope.launch {
            session.view.collect { v ->
                j.noteConnection()
                // Removed by the host: forget its saved rejoin so the phone stops knocking (also
                // after a restart); the copy stays read-only, the round screen says "removed",
                // and scanning the code again joins afresh. (Calling leaveNow() here cancelled
                // this very collector before the saved session was deleted.)
                // The host stopped sharing: the same, its code is dead. The copy keeps the last state, so
                // it is written first: the last event and the end may come as one update (the view conflates).
                mirror(j)
                if ((v.status == ClientStatus.REJECTED && v.joinRejection == JoinRejection.REMOVED) || v.status == ClientStatus.ENDED) {
                    forgetSavedRejoin(j)
                }
                publish()
            }
        }
        session.attach(transport)
    }

    /** A fresh radio link for the joined session (Join again, Try again, back in its game after a pause). */
    private fun relink(j: Joined) {
        val transport = transportFor(j) ?: return // no radio: it stays as it is
        j.paused = false
        j.lastConnectedAt = now()
        j.session.attach(transport)
        publish()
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
        if (j.status == ClientStatus.JOINED) return@launch
        RadioLog.app.add("app", "guest: try again")
        relink(j)
    }

    /** Phone switches the radio depends on, for the join / share screens (`null` without a radio). */
    fun radioSettings(): RadioSettings? = radio.settings(context)

    fun playServices(): PlayServicesInfo? = radio.playServices(context)

    fun fixPlayServices(activity: android.app.Activity) = radio.fixPlayServices(activity)

    /** Leave game: the claims are released; the joined copy stays in the history. */
    fun leave() = scope.launch {
        joinGeneration++
        leaveNow()
    }

    /**
     * Back out of the Join screen for [link]: a join that never connected (no joined copy yet) is
     * cancelled (discovery and the foreground service stop), so no ghost session keeps searching.
     * A joined game (or one joined before, now reconnecting) stays: the round screen has Leave.
     */
    fun cancelJoin(link: JoinLink) = scope.launch {
        if (joining?.first?.sameSession(link) == true) { // it was still starting
            joinGeneration++
            joining = null
        }
        val j = joined?.takeIf { it.link.sameSession(link) } ?: return@launch
        if (j.localGameId != null || j.session.view.value.status == ClientStatus.JOINED) return@launch
        RadioLog.app.add("app", "guest: join cancelled")
        leaveNow()
    }

    /**
     * This phone goes on with another session while [j] is paused or refused for its protocol
     * ([Joined.keepsSession]): like process death, its saved rejoin (claims, outbox) stays for when its
     * game is opened or its code scanned again.
     */
    private fun setAside(j: Joined) {
        joined = null
        j.jobs.forEach { it.cancel() }
        j.statusJob?.cancel()
        j.localGameId?.let {
            repository.route(it, null)
            repository.setScanFilter(it, null)
        }
        publish()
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
            ShareSessionEntity(id, ROLE_GUEST, j.link.sessionId, j.link.token, json.encodeToString(GuestSaved.serializer(), saved), j.usedAt),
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
        val h = hosting?.takeIf { it.mode == LinkMode.RADIO }
        val j = joined?.takeIf { it.mode == LinkMode.RADIO && !it.paused }
        h?.noteConnections()
        val phone = SharePolicy.Phone(foreground, backgroundSince, serviceRefused)
        val decision = when {
            h != null -> policy.host(
                phone,
                SharePolicy.Host(h.connected, h.lastConnectedAt, h.transportStatus.isWorking),
                now(),
            )
            j != null -> policy.guest(phone, SharePolicy.Guest(j.status == ClientStatus.JOINED, j.status.isOver, j.lastConnectedAt, j.transportStatus.isWorking), now())
            else -> RunDecision(service = false)
        }
        // Until a pause is carried out, the service stays as it is.
        val service = if (decision.pause) serviceOn else decision.service && !serviceRefused
        _state.value = ShareState(
            host = hosting?.let { hostInfo(it).copy(service = service) },
            guest = joined?.let { guestInfo(it).copy(service = service && !it.paused) },
        )
        idle.set(decision.checkAt?.let { it - now() })
        if (decision.pause) {
            // Not from inside a session or transport callback. The radio stops first, then the service.
            scope.launch {
                if (h != null && hosting === h && !h.stopping) pauseHosting() else if (j != null && joined === j) pauseGuest(j)
            }
        } else {
            setService(service)
        }
    }

    // ---- Radio and service: when they run (SharePolicy) --------------------------------------

    private var foreground = foreground
    private var backgroundSince = now()

    /** The foreground service was started and not stopped again. */
    private var serviceOn = false

    /** Android refused the service: nothing runs in the background, tried again when the app is back on screen. */
    private var serviceRefused = false

    private val idle = IdleTimer(scope, wakeAt = { radio.wakeAt(this.context, it) }) { publish() }

    /** The app came on screen or left it (process lifecycle, AppGraph). */
    fun setForeground(on: Boolean) = scope.launch {
        if (foreground == on) return@launch
        foreground = on
        if (on) serviceRefused = false else backgroundSince = now()
        publish()
    }

    /** [RadioSupport]'s service couldn't go to the foreground after all. */
    fun serviceFailed() = scope.launch {
        serviceOn = false
        serviceRefused = true
        publish()
    }

    /** Asks the policy again ([RadioSupport.wakeAt]'s alarm; tests move the clock). */
    internal fun checkIdle() = scope.launch { publish() }

    private fun setService(on: Boolean) {
        if (on == serviceOn) return
        if (on) {
            serviceOn = radio.sessionActive(context, true)
            if (!serviceOn) {
                serviceRefused = true
                publish()
            }
        } else {
            serviceOn = false
            radio.sessionActive(context, false)
        }
    }

    /** Idle in the background: the radio and the service stop, the saved session (code, claims) stays; no `ended` for the guests. */
    private suspend fun pauseHosting() {
        RadioLog.app.add("app", "host: paused (idle)")
        stopHostingNow(keepSession = true)
    }

    /** Idle in the background: no more searching; the session, its router and its outbox stay. */
    private fun pauseGuest(j: Joined) {
        RadioLog.app.add("app", "guest: paused (idle)")
        if (j.paused) return
        j.paused = true
        j.session.detach()
        j.statusJob?.cancel()
        j.transportStatus = null
        publish()
    }

    /** `false`: the radio stopped for good or until the user acts, so nothing advertises or searches. */
    private val TransportStatus?.isWorking: Boolean
        get() = when (this) {
            is TransportStatus.MissingPermissions, is TransportStatus.NeedsSetting, is TransportStatus.NearbyRefused,
            is TransportStatus.Failed, TransportStatus.Stopped -> false
            else -> true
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
            continuedAt = h.continuedAt,
            working = h.working,
        )
    }

    /** The host's [HostDirectory] on this phone's database (runs on the session thread, like the store). */
    private fun repositoryDirectory() = object : HostDirectory {
        override fun aliases(profileId: String): Set<Long> = runBlocking { repository.aliases(profileId) }

        override fun addAlias(profileId: String, playerId: Long) = runBlocking { repository.addAlias(profileId, playerId) }

        override fun removeAlias(profileId: String, playerId: Long) = runBlocking { repository.removeAlias(profileId, playerId) }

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
            hostProtocol = v.hostProtocol,
            transport = j.transportStatus,
            labels = labels,
            radioStats = j.radioStats,
            profile = j.session.profile,
            formerMe = v.formerMe,
            paused = j.paused,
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

        /** Settings key: the share "This game was shared" was last said for. */
        const val KEY_SHARED_BEFORE = "shared_before_told"

        /** Stop sharing over the radio: time for the "ended" frame and the graceful disconnects (300 ms) to get out. */
        const val END_FLUSH_MS = 500L
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Id of a shared game across phones (`sessionId:hostGameId`): a rejoin updates the same joined copy. */
internal fun sharedGameUid(sessionId: String, hostGameId: Long) = "$sessionId:$hostGameId"
