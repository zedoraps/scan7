package net.moesli.scan7.mptest

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.moesli.scan7.multiplayer.ClientTransport
import net.moesli.scan7.multiplayer.HostTransport
import net.moesli.scan7.multiplayer.PeerId
import net.moesli.scan7.multiplayer.nearby.ApiError
import net.moesli.scan7.multiplayer.nearby.Cancellable
import net.moesli.scan7.multiplayer.nearby.JoinAuth
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.LinkStats
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/*
 * DEBUG / TEST ONLY (src/mptest: play debug builds, never release or foss). The multiplayer test
 * radio: the same HostTransport / ClientTransport as Nearby, over plain TCP, so two emulators (or an
 * emulator and a phone, or JVM test phones) play a real shared game (docs/dev/MULTI_DEVICE.md §11).
 *
 * Wire (per connection):
 *   guest → host  "S7T1" + frame(JoinAuth request name)       the token proof, like Nearby's request name
 *   host → guest  1 byte: 1 = accepted, 0 = rejected (wrong proof: not retried, like Nearby);
 *                 closed without the byte = not reachable ([TcpFaults.refuse]): the guest tries again
 *   then both ways: frame = [int32 big-endian length][the protocol frame bytes, unchanged]
 * The guest reports onConnected only after the host's "accepted" byte (an adb forward accepts the
 * socket even when nothing listens on the phone behind it).
 *
 * Threads: one acceptor thread (host), one reader thread and one writer executor per connection;
 * every listener callback is posted to the session thread ([post]) in order, like SerialConnectionsApi.
 */

private val MAGIC = byteArrayOf('S'.code.toByte(), '7'.code.toByte(), 'T'.code.toByte(), '1'.code.toByte())

/** Frames above this are refused (the protocol's design limit is 32 KB; Nearby's ~1 MB). */
const val TCP_MAX_FRAME = 1 shl 20

/**
 * Fault injection for tests: shared by every transport of a process (the app has one,
 * [TcpFaults.app]; JVM tests make their own). Changes take effect at once.
 */
class TcpFaults {
    /** Latency per outgoing frame in ms (order kept, frames don't queue behind each other's delay). */
    @Volatile
    var delayMs: Long = 0

    /** Host: new connections are dropped unanswered (unreachable: guests keep trying). Guest: every try fails. */
    @Volatile
    var refuse: Boolean = false

    /** The next N incoming frames are dropped silently (a lost frame: the session then resyncs). */
    val loseIncoming = AtomicInteger(0)

    private val sockets = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())

    internal fun track(socket: Socket) = sockets.add(socket)

    internal fun untrack(socket: Socket) = sockets.remove(socket)

    /** The radio goes away: every open connection breaks at once (both sides see it like a drop). */
    fun dropAll(): Int {
        val all = synchronized(sockets) { sockets.toList() }
        all.forEach { runCatching { it.close() } }
        return all.size
    }

    val openSockets: Int get() = sockets.size

    fun reset() {
        delayMs = 0
        refuse = false
        loseIncoming.set(0)
    }

    companion object {
        /** The app process's faults (set by the debug control receiver). */
        val app = TcpFaults()
    }
}

/** One TCP connection: framed reads on a thread, framed writes on an executor (with [TcpFaults.delayMs]). */
private class TcpConn(val socket: Socket, private val faults: TcpFaults, name: String) {
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = DataOutputStream(socket.getOutputStream().buffered())
    private val writer: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "tcp-w-$name").apply { isDaemon = true } }

    @Volatile
    var open = true
        private set

    init {
        faults.track(socket)
    }

    /** Blocking: the next frame, or `null` at the end of the stream / on an error. */
    fun read(): ByteArray? = try {
        val n = input.readInt()
        if (n < 0 || n > TCP_MAX_FRAME) throw IOException("bad frame length $n")
        ByteArray(n).also(input::readFully)
    } catch (e: IOException) {
        null
    }

    fun write(frame: ByteArray, onFailure: () -> Unit = {}) {
        val due = System.currentTimeMillis() + faults.delayMs
        runCatching {
            writer.execute {
                if (!open) return@execute
                val wait = due - System.currentTimeMillis()
                if (wait > 0) Thread.sleep(wait)
                try {
                    output.writeInt(frame.size)
                    output.write(frame)
                    output.flush()
                } catch (e: IOException) {
                    close()
                    onFailure()
                }
            }
        }
    }

    /** Graceful: frames written before go out first. */
    fun closeAfterWrites() {
        runCatching { writer.execute { close() } }.onFailure { close() }
    }

    fun close() {
        if (!open) return
        open = false
        runCatching { output.flush() }
        runCatching { socket.shutdownOutput() }
        runCatching { socket.close() }
        faults.untrack(socket)
        writer.shutdown()
    }
}

private fun DataOutputStream.writeFrame(bytes: ByteArray) {
    writeInt(bytes.size)
    write(bytes)
    flush()
}

private fun DataInputStream.readFrame(max: Int): ByteArray {
    val n = readInt()
    if (n < 0 || n > max) throw IOException("bad frame length $n")
    return ByteArray(n).also(::readFully)
}

/**
 * Host side: listens on [bindAddress]:[port] and accepts phones that prove [token] ([JoinAuth]),
 * like [net.moesli.scan7.multiplayer.nearby.NearbyHostTransport]. A bind failure (port still taken
 * after a restart) is retried every second.
 */
class TcpHostTransport(
    private val port: Int,
    private val sessionId: String,
    private val token: String,
    private val scheduler: Scheduler,
    private val bindAddress: String = "0.0.0.0",
    private val faults: TcpFaults = TcpFaults.app,
    private val log: (String) -> Unit = {},
) : HostTransport {
    private val _status = MutableStateFlow<TransportStatus>(TransportStatus.Idle)
    val status: StateFlow<TransportStatus> = _status.asStateFlow()
    private val _stats = MutableStateFlow(LinkStats())
    val stats: StateFlow<LinkStats> = _stats.asStateFlow()

    private var listener: HostTransport.Listener? = null

    /** Session thread only. */
    private val connections = mutableMapOf<PeerId, TcpConn>()

    @Volatile
    private var stopped = false

    @Volatile
    private var server: ServerSocket? = null
    private var retry: Cancellable? = null
    private val nextPeer = AtomicInteger(1)

    /** The port actually bound (tests pass port 0 for a free one); -1 before. */
    @Volatile
    var boundPort: Int = -1
        private set

    /** Phones turned away (wrong proof or refused), for tests. */
    val rejected = AtomicInteger(0)

    private fun post(block: () -> Unit) {
        scheduler.schedule(0, block)
    }

    override fun start(listener: HostTransport.Listener) {
        this.listener = listener
        listen()
    }

    private fun listen() {
        if (stopped) return
        _stats.update { it.copy(starts = it.starts + 1) }
        val socket = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddress, port))
            }
        } catch (e: IOException) {
            log("tcp host: bind $bindAddress:$port failed: ${e.message}")
            _stats.update { it.copy(failuresInARow = it.failuresInARow + 1, lastCall = "bind") }
            _status.value = TransportStatus.Reconnecting(BIND_RETRY_MS)
            retry = scheduler.schedule(BIND_RETRY_MS) { listen() }
            return
        }
        server = socket
        boundPort = socket.localPort
        log("tcp host: listening on $bindAddress:$port (session $sessionId)")
        _stats.update { it.copy(failuresInARow = 0) }
        _status.value = TransportStatus.Advertising
        Thread({ acceptLoop(socket) }, "tcp-accept").apply { isDaemon = true }.start()
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!stopped && !socket.isClosed) {
            val s = try {
                socket.accept()
            } catch (e: IOException) {
                break
            }
            Thread({ handshake(s) }, "tcp-hs").apply { isDaemon = true }.start()
        }
    }

    private fun handshake(s: Socket) {
        try {
            s.tcpNoDelay = true
            s.soTimeout = HANDSHAKE_TIMEOUT_MS
            val input = DataInputStream(s.getInputStream())
            val output = DataOutputStream(s.getOutputStream())
            val magic = ByteArray(4).also(input::readFully)
            val request = input.readFrame(512).decodeToString()
            if (faults.refuse || stopped) {
                // Not reachable (fault): closed without an answer, the guest keeps trying.
                log("tcp host: dropped a connection attempt (refuse fault)")
                s.close()
                return
            }
            val ok = magic.contentEquals(MAGIC) && JoinAuth.verify(request, sessionId, token)
            output.writeByte(if (ok) 1 else 0)
            output.flush()
            if (!ok) {
                rejected.incrementAndGet()
                log("tcp host: rejected ${s.remoteSocketAddress} (no valid proof)")
                s.close()
                return
            }
            s.soTimeout = 0
        } catch (e: IOException) {
            runCatching { s.close() }
            return
        }
        val peer = PeerId("tcp-${nextPeer.getAndIncrement()}")
        val conn = TcpConn(s, faults, peer.value)
        post {
            if (stopped) {
                conn.close()
                return@post
            }
            connections[peer] = conn
            log("tcp host: linked ${peer.value} (${s.remoteSocketAddress})")
            listener?.onPeerConnected(peer)
        }
        Thread({ readLoop(peer, conn) }, "tcp-r-${peer.value}").apply { isDaemon = true }.start()
    }

    private fun readLoop(peer: PeerId, conn: TcpConn) {
        while (true) {
            val frame = conn.read() ?: break
            if (faults.loseIncoming.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
                log("tcp host: lost a frame from ${peer.value} (fault)")
                continue
            }
            post { if (connections[peer] === conn) listener?.onFrame(peer, frame) }
        }
        conn.close()
        post { lost(peer, conn) }
    }

    private fun lost(peer: PeerId, conn: TcpConn) {
        if (connections[peer] !== conn) return
        connections.remove(peer)
        log("tcp host: ${peer.value} disconnected")
        listener?.onPeerDisconnected(peer)
    }

    override fun send(peer: PeerId, frame: ByteArray) {
        val conn = connections[peer] ?: return
        conn.write(frame)
    }

    /** Graceful: frames sent before (a rejection) arrive first; [HostTransport.Listener.onPeerDisconnected] follows. */
    override fun disconnect(peer: PeerId) {
        val conn = connections[peer] ?: return
        conn.closeAfterWrites()
    }

    override fun stop() {
        stopped = true
        retry?.cancel()
        runCatching { server?.close() }
        connections.toMap().forEach { (peer, conn) ->
            conn.close()
            lost(peer, conn)
        }
        _status.value = TransportStatus.Stopped
        log("tcp host: stopped")
    }

    /** Peers linked now (session thread). */
    val peers: Set<PeerId> get() = connections.keys.toSet()

    companion object {
        const val BIND_RETRY_MS = 1_000L
        const val HANDSHAKE_TIMEOUT_MS = 10_000
    }
}

/**
 * Guest side: connects to [host]:[port] with the token proof of [link] and keeps the link like
 * [net.moesli.scan7.multiplayer.nearby.NearbyClientTransport]: after a drop it reports
 * `onDisconnected`, tries again with [backoffMs] and reports `onConnected` again. A refusal by the
 * host (wrong proof) stops it at [TransportStatus.Failed] (`REJECTED`), like Nearby. While the host
 * can't be reached it keeps trying (Nearby keeps discovering) and says [TransportStatus.NotFound]
 * after [notFoundMs]. [disconnect] ends it for good.
 */
class TcpClientTransport(
    private val host: String,
    private val port: Int,
    private val link: JoinLink,
    private val scheduler: Scheduler,
    private val faults: TcpFaults = TcpFaults.app,
    private val backoffMs: List<Long> = DEFAULT_BACKOFF_MS,
    private val notFoundMs: Long = NOT_FOUND_MS,
    private val log: (String) -> Unit = {},
) : ClientTransport {
    private val _status = MutableStateFlow<TransportStatus>(TransportStatus.Idle)
    val status: StateFlow<TransportStatus> = _status.asStateFlow()
    private val _stats = MutableStateFlow(LinkStats())
    val stats: StateFlow<LinkStats> = _stats.asStateFlow()

    private var listener: ClientTransport.Listener? = null

    // Session thread only.
    private var closed = false
    private var current: Attempt? = null
    private var linked: TcpConn? = null
    private var attempts = 0
    private var failures = 0
    private var retry: Cancellable? = null
    private var searchingSince: Long? = null

    private fun post(block: () -> Unit) {
        scheduler.schedule(0, block)
    }

    override fun start(listener: ClientTransport.Listener) {
        this.listener = listener
        connect()
    }

    private inner class Attempt(val number: Int)

    private fun connect() {
        if (closed || current != null) return
        val a = Attempt(++attempts)
        current = a
        if (searchingSince == null) searchingSince = System.currentTimeMillis()
        _stats.update { it.copy(starts = it.starts + 1, requests = it.requests + 1) }
        if (_status.value !is TransportStatus.NotFound) _status.value = TransportStatus.Connecting("$host:$port")
        Thread({ open(a) }, "tcp-connect-${a.number}").apply { isDaemon = true }.start()
    }

    /** Worker thread: socket + handshake; the outcome is posted to the session thread. */
    private fun open(a: Attempt) {
        val s = Socket()
        val outcome: Int = try {
            if (faults.refuse) throw IOException("refuse fault")
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            s.soTimeout = TcpHostTransport.HANDSHAKE_TIMEOUT_MS
            val output = DataOutputStream(s.getOutputStream())
            output.write(MAGIC)
            output.writeFrame(JoinAuth.requestName(link).encodeToByteArray())
            val answer = s.getInputStream().read()
            s.soTimeout = 0
            answer // 1 ok, 0 refused, -1 closed (nothing behind an adb forward)
        } catch (e: SocketTimeoutException) {
            -1
        } catch (e: IOException) {
            -1
        }
        if (outcome != 1) runCatching { s.close() }
        post {
            if (current !== a || closed) {
                runCatching { s.close() }
                return@post
            }
            when (outcome) {
                1 -> linkedTo(a, TcpConn(s, faults, "c${a.number}"))
                0 -> {
                    current = null
                    log("tcp guest: the host refused the link (attempt ${a.number})")
                    _status.value = TransportStatus.Failed(ApiError.REJECTED, "refused by the host")
                }
                else -> {
                    current = null
                    failures++
                    _stats.update { it.copy(failuresInARow = failures, lastCall = "connect") }
                    scheduleRetry()
                }
            }
        }
    }

    private fun linkedTo(a: Attempt, conn: TcpConn) {
        linked = conn
        failures = 0
        searchingSince = null
        _stats.update { it.copy(failuresInARow = 0) }
        log("tcp guest: linked to $host:$port (attempt ${a.number})")
        _status.value = TransportStatus.Connected("$host:$port")
        listener?.onConnected()
        Thread({
            while (true) {
                val frame = conn.read() ?: break
                if (faults.loseIncoming.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) {
                    log("tcp guest: lost a frame (fault)")
                    continue
                }
                post { if (current === a && linked === conn) listener?.onFrame(frame) }
            }
            conn.close()
            post { dropped(a, conn) }
        }, "tcp-r-c${a.number}").apply { isDaemon = true }.start()
    }

    private fun dropped(a: Attempt, conn: TcpConn) {
        if (current !== a || linked !== conn) return
        current = null
        linked = null
        log("tcp guest: link lost (attempt ${a.number})")
        listener?.onDisconnected()
        scheduleRetry()
    }

    private fun scheduleRetry() {
        if (closed) return
        val delay = backoffMs[minOf(failures, backoffMs.lastIndex)]
        val since = searchingSince
        _status.value = if (since != null && System.currentTimeMillis() - since >= notFoundMs) TransportStatus.NotFound else TransportStatus.Reconnecting(delay)
        retry?.cancel()
        retry = scheduler.schedule(delay) { connect() }
    }

    override fun send(frame: ByteArray) {
        val conn = linked ?: return
        conn.write(frame) { runCatching { conn.socket.close() } }
    }

    /** Leave: frames sent before (a `leave`) go out first, then the link closes; no more tries. */
    override fun disconnect() {
        if (closed) return
        closed = true
        retry?.cancel()
        linked?.closeAfterWrites()
        linked = null
        current = null
        _status.value = TransportStatus.Stopped
        log("tcp guest: disconnected")
    }

    companion object {
        /** Shorter than Nearby's 1…30 s: the test radio reconnects quickly (tests wait for it). */
        val DEFAULT_BACKOFF_MS = listOf(500L, 1_000L, 2_000L, 4_000L)
        const val NOT_FOUND_MS = 20_000L
        const val CONNECT_TIMEOUT_MS = 5_000
    }
}
