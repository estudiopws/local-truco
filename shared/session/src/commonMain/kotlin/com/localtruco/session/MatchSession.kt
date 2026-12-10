package com.localtruco.session

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.GameDefinition
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameOptions
import com.localtruco.engine.GameSetup
import com.localtruco.engine.OptionSpec
import com.localtruco.engine.PlayerId
import com.localtruco.session.protocol.ActionIntent
import com.localtruco.session.protocol.DisconnectedEntry
import com.localtruco.session.protocol.Envelope
import com.localtruco.session.protocol.Heartbeat
import com.localtruco.session.protocol.Hello
import com.localtruco.session.protocol.HostClaimOrder
import com.localtruco.session.protocol.Kicked
import com.localtruco.session.protocol.Leave
import com.localtruco.session.protocol.LeaveSeat
import com.localtruco.session.protocol.MatchMeta
import com.localtruco.session.protocol.Message
import com.localtruco.session.protocol.PROTOCOL_VERSION
import com.localtruco.session.protocol.ProtocolCodec
import com.localtruco.session.protocol.Refused
import com.localtruco.session.protocol.Rejected
import com.localtruco.session.protocol.Stage
import com.localtruco.session.protocol.StateUpdate
import com.localtruco.session.protocol.SyncSnapshot
import com.localtruco.session.protocol.TakeSeat
import com.localtruco.session.protocol.Welcome
import com.localtruco.session.transport.Connection
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.HostEndpoint
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** Default implementation of [MatchSessions]: host-authoritative star with host failover. */
object DefaultMatchSessions : MatchSessions {
    override fun <S, A, V, E> host(
        game: GameDefinition<S, A, V, E>,
        transport: Transport,
        me: PlayerInfo,
        roomName: String,
        scope: CoroutineScope,
        config: SessionConfig,
    ): MatchHandle<A, V, E> =
        MatchSession(game, transport, me, scope, config, randomId(), roomName, me.id, asSpectator = false)
            .also { it.startAsHost() }

    override fun <S, A, V, E> join(
        game: GameDefinition<S, A, V, E>,
        transport: Transport,
        room: DiscoveredRoom,
        me: PlayerInfo,
        asSpectator: Boolean,
        scope: CoroutineScope,
        config: SessionConfig,
    ): MatchHandle<A, V, E> =
        MatchSession(
            game, transport, me, scope, config, room.advert.matchId, room.advert.roomName,
            PlayerId(room.advert.hostPlayerId), asSpectator,
        ).also { it.startAsClient(room) }
}

internal fun randomId(bytes: Int = 8): String =
    Random.nextBytes(bytes).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

/**
 * One local participant of a match. The same object acts as host or as client and can switch
 * roles at runtime (promotion on host loss, demotion when a better host claim shows up).
 *
 * Concurrency: every piece of mutable state is guarded by [mutex]. Handlers never suspend while
 * holding it: outbound bytes go through a per-peer unbounded outbox drained by a writer coroutine.
 */
internal class MatchSession<S, A, V, E>(
    private val game: GameDefinition<S, A, V, E>,
    private val transport: Transport,
    private val me: PlayerInfo,
    parentScope: CoroutineScope,
    private val config: SessionConfig,
    private var matchId: String,
    private val initialRoomName: String,
    private val initialHostId: PlayerId,
    private var asSpectator: Boolean,
) : MatchHandle<A, V, E> {

    private enum class Handshake { OK, REFUSED, FAILED }

    private class Peer(val conn: Connection, var lastRecv: Long) {
        var playerId: PlayerId? = null
        var spectator = false
        var welcomed = false
        var retired = false
        val outbox = Channel<ByteArray>(Channel.UNLIMITED)
        var writer: Job? = null

        fun post(bytes: ByteArray) {
            if (!retired) outbox.trySend(bytes)
        }
    }

    private sealed interface Mode {
        data object Idle : Mode

        class Host(var endpoint: HostEndpoint?) : Mode {
            val peers = mutableListOf<Peer>()

            /** Players expected to reconnect after a migration: playerId -> grace start. */
            val grace = mutableMapOf<PlayerId, Long>()
            val advert = MutableStateFlow<RoomAdvert?>(null)
            val jobs = mutableListOf<Job>()
        }

        class Client(val peer: Peer, val handshake: CompletableDeferred<Handshake>) : Mode
    }

    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val cs = CoroutineScope(parentScope.coroutineContext + job)
    private val mutex = Mutex()
    private val json = ProtocolCodec.json

    // Replicated, authoritative data (latest seen).
    private var meta: MatchMeta? = null
    private var gameState: S? = null
    private var version = 0L

    private var myToken: String? = null
    private var seq = 0L
    private var closed = false
    private var migrating = false
    private var mode: Mode = Mode.Idle
    private var migrationJob: Job? = null
    private val backgroundJobs = mutableListOf<Job>()
    private var discoveryJob: Job? = null

    /** When the last heartbeat tick ran: a long gap means this app was suspended (e.g. phone locked). */
    private var lastTickAt = 0L

    /** After a suspension, do not promote before this time: first try to find the host we had. */
    private var promoteNotBefore = 0L
    private val rooms = MutableStateFlow<List<DiscoveredRoom>>(emptyList())

    private val _state = MutableStateFlow(buildState())
    override val state: StateFlow<SessionState<V, A>> = _state.asStateFlow()

    private val _events = MutableSharedFlow<SessionEvent<E>>(
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: SharedFlow<SessionEvent<E>> = _events.asSharedFlow()

    private fun now() = config.clock()

    // ------------------------------------------------------------------ startup

    fun startAsHost() {
        val format = game.formats.first()
        val token = randomId()
        myToken = token
        val host = Mode.Host(null)
        mode = host
        version = 1
        meta = MatchMeta(
            matchId = matchId,
            roomName = initialRoomName,
            gameId = game.id,
            hostId = me.id,
            formatId = format.id,
            members = listOf(me),
            seats = List(format.playerCount) { if (it == 0) me.id else null },
            tokens = mapOf(me.id.value to token),
        ).let { it.copy(successors = successorsOf(it)) }
        render()
        cs.launch {
            val advert = mutex.withLock { advertFor(meta!!, version) }
            val endpoint = try {
                transport.host(advert)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutex.withLock {
                    emit(SessionEvent.MatchAbandoned("Could not open the room: ${e.message}"))
                    shutdown()
                }
                return@launch
            }
            mutex.withLock {
                if (closed || mode !== host) {
                    cs.launch { endpoint.close() }
                } else {
                    host.endpoint = endpoint
                    startAccepting(host, endpoint)
                    host.advert.value = advertFor(meta!!, version)
                }
            }
        }
        startBackground()
    }

    fun startAsClient(room: DiscoveredRoom) {
        startBackground()
        cs.launch {
            if (room.advert.gameId != game.id) {
                mutex.withLock {
                    emit(SessionEvent.ActionRejected("This room plays a different game"))
                    shutdown()
                }
                return@launch
            }
            if (tryConnect(room) == Handshake.FAILED) {
                mutex.withLock {
                    if (!closed) {
                        emit(SessionEvent.ActionRejected("Could not connect to the room"))
                        shutdown()
                    }
                }
            }
        }
    }

    private fun startBackground() {
        lastTickAt = now()
        restartDiscovery()
        backgroundJobs += cs.launch {
            while (true) {
                delay(config.heartbeatIntervalMs)
                mutex.withLock { tick() }
            }
        }
    }

    /**
     * (Re)start browsing. Discovery is kept alive for the whole session: when the platform browser
     * fails or ends (iOS tears it down while the app is suspended) it is started again, otherwise a
     * player coming back from a locked phone could never find the match again.
     */
    private fun restartDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = cs.launch {
            while (true) {
                try {
                    transport.discover().collect { list ->
                        rooms.value = list
                        mutex.withLock { onRoomsChanged(list) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Discovery failed (e.g. permission denied, browser torn down): migration falls
                    // back to promotion meanwhile, and we try again below.
                }
                delay(config.heartbeatIntervalMs * 2)
            }
        }
    }

    // ------------------------------------------------------------------ peers & wire

    private fun encode(message: Message): ByteArray =
        ProtocolCodec.encode(ProtocolCodec.envelope(message, matchId, me.id.value, ++seq, version))

    private fun newPeer(conn: Connection): Peer {
        val peer = Peer(conn, now())
        peer.writer = cs.launch {
            try {
                for (bytes in peer.outbox) conn.send(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Send failed: the reader will notice the closed connection.
            }
            closeQuietly(conn)
        }
        cs.launch {
            try {
                conn.incoming.collect { bytes ->
                    val envelope = ProtocolCodec.decode(bytes) ?: return@collect
                    mutex.withLock { onEnvelope(peer, envelope) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Broken stream: treated as a closed connection.
            }
            mutex.withLock { onPeerClosed(peer) }
        }
        return peer
    }

    private suspend fun closeQuietly(conn: Connection) {
        try {
            conn.close()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** Flush what is queued, then close. */
    private fun closeGracefully(peer: Peer) {
        peer.retired = true
        peer.outbox.close()
    }

    private fun closeNow(peer: Peer) {
        peer.retired = true
        peer.writer?.cancel()
        peer.outbox.cancel()
        cs.launch { closeQuietly(peer.conn) }
    }

    private fun onEnvelope(peer: Peer, envelope: Envelope) {
        if (peer.retired || closed) return
        peer.lastRecv = now()
        val message = ProtocolCodec.message(envelope) ?: return
        when (val m = mode) {
            is Mode.Host -> if (peer in m.peers) {
                if (envelope.protocolVersion != PROTOCOL_VERSION) {
                    refuse(m, peer, "Incompatible app version")
                } else {
                    hostOnMessage(m, peer, envelope, message)
                }
            }
            is Mode.Client -> if (m.peer === peer && envelope.protocolVersion == PROTOCOL_VERSION) {
                clientOnMessage(m, envelope, message)
            }
            Mode.Idle -> Unit
        }
    }

    private fun onPeerClosed(peer: Peer) {
        if (peer.retired) return
        peer.retired = true
        when (val m = mode) {
            is Mode.Host -> if (m.peers.remove(peer)) hostOnPeerLost(peer)
            is Mode.Client -> if (m.peer === peer) clientOnHostLost(m)
            Mode.Idle -> Unit
        }
    }

    private fun tick() {
        if (closed) return
        val t = now()
        val frozenFor = t - lastTickAt
        lastTickAt = t
        if (frozenFor > config.heartbeatTimeoutMs) onResumedFromSuspension(t)
        when (val m = mode) {
            is Mode.Host -> hostTick(m, t)
            is Mode.Client -> {
                if (t - m.peer.lastRecv > config.heartbeatTimeoutMs) {
                    closeNow(m.peer)
                    clientOnHostLost(m)
                } else {
                    m.peer.post(encode(Heartbeat))
                }
            }
            Mode.Idle -> Unit
        }
    }

    /**
     * This app did not run for a while (phone locked, app in background). Our own silence is not the
     * peers' fault: give every connection a fresh heartbeat window instead of declaring them lost,
     * restart discovery (the platform browser usually died meanwhile) and, if we end up migrating,
     * look for the current host before promoting ourselves.
     */
    private fun onResumedFromSuspension(t: Long) {
        when (val m = mode) {
            is Mode.Host -> m.peers.forEach { it.lastRecv = t }
            is Mode.Client -> m.peer.lastRecv = t
            Mode.Idle -> Unit
        }
        promoteNotBefore = t + config.heartbeatTimeoutMs * 2
        restartDiscovery()
    }

    // ------------------------------------------------------------------ host side

    private val Mode.Host.livePeers get() = peers.filter { it.welcomed && !it.retired }

    private fun startAccepting(host: Mode.Host, endpoint: HostEndpoint) {
        host.jobs += cs.launch {
            try {
                endpoint.incoming.collect { conn ->
                    mutex.withLock {
                        if (!closed && mode === host && host.endpoint === endpoint) {
                            host.peers += newPeer(conn)
                        } else {
                            cs.launch { closeQuietly(conn) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            // The listener ended without us closing it (iOS kills it while the app is suspended):
            // open a new one, or nobody could reach or even see this match any more.
            mutex.withLock {
                if (!closed && mode === host && host.endpoint === endpoint) reopenListener(host, endpoint)
            }
        }
        host.jobs += cs.launch {
            host.advert.filterNotNull().collect { advert ->
                try {
                    endpoint.updateAdvert(advert)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun reopenListener(host: Mode.Host, dead: HostEndpoint) {
        host.endpoint = null
        host.jobs.forEach { it.cancel() }
        host.jobs.clear()
        cs.launch {
            try {
                dead.close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            while (true) {
                val advert = mutex.withLock {
                    val m = meta
                    if (closed || mode !== host || m == null) return@launch
                    advertFor(m, version)
                }
                val endpoint = try {
                    transport.host(advert)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (endpoint != null) {
                    mutex.withLock {
                        if (closed || mode !== host || host.endpoint != null) {
                            cs.launch { endpoint.close() }
                        } else {
                            host.endpoint = endpoint
                            startAccepting(host, endpoint)
                            host.advert.value = advertFor(meta!!, version)
                        }
                    }
                    return@launch
                }
                delay(config.heartbeatIntervalMs)
            }
        }
    }

    private fun advertFor(m: MatchMeta, v: Long) = RoomAdvert(
        matchId = m.matchId,
        roomName = m.roomName,
        gameId = m.gameId,
        hostPlayerId = m.hostId.value,
        hostName = m.members.find { it.id == m.hostId }?.name ?: me.name,
        protocolVersion = PROTOCOL_VERSION,
        openSeats = if (m.stage == Stage.LOBBY) m.seats.count { it == null } else 0,
        inProgress = m.stage != Stage.LOBBY,
        spectatorsAllowed = m.sharing,
        stateVersion = v,
        hostRank = m.hostRank,
    )

    /** Host only: commit a new authoritative meta/state, broadcast it, update self and advert. */
    private fun publish(newMeta: MatchMeta, newState: S?, newVersion: Long, events: List<E> = emptyList()) {
        val host = mode as? Mode.Host ?: return
        val m = newMeta.copy(successors = successorsOf(newMeta))
        val gameJson = newState?.let { json.encodeToJsonElement(game.stateSerializer, it) }
        val eventsJson = events.map { json.encodeToJsonElement(game.eventSerializer, it) }
        val previousVersion = version
        version = newVersion
        val bytes = encode(StateUpdate(m, gameJson, eventsJson))
        version = previousVersion
        host.livePeers.forEach { it.post(bytes) }
        applyUpdate(m, newState, newVersion, events)
        host.advert.value = advertFor(m, newVersion)
    }

    private fun bump() = version + 1

    private fun successorsOf(m: MatchMeta): List<PlayerId> {
        val disconnected = m.disconnected.map { it.playerId }.toSet()
        val seated = m.seats.filterNotNull()
        val hostSeat = m.seats.indexOf(m.hostId)
        val ordered = if (hostSeat >= 0) {
            (1..m.seats.size).mapNotNull { m.seats[(hostSeat + it) % m.seats.size] }
        } else {
            seated
        }
        val unseated = m.members.map { it.id }.filter { it !in seated }
        return (ordered + unseated).filter { it != m.hostId && it !in disconnected }.distinct()
    }

    private fun MatchMeta.withoutMember(id: PlayerId) = copy(
        members = members.filter { it.id != id },
        seats = seats.map { if (it == id) null else it },
        disconnected = disconnected.filter { it.playerId != id },
    )

    private fun refuse(host: Mode.Host, peer: Peer, reason: String) {
        peer.post(encode(Refused(reason)))
        closeGracefully(peer)
        host.peers.remove(peer)
    }

    private fun hostOnMessage(host: Mode.Host, peer: Peer, envelope: Envelope, message: Message) {
        val pid = peer.playerId
        if (!peer.welcomed || pid == null) {
            if (message is Hello) hostOnHello(host, peer, envelope, message)
            return
        }
        when (message) {
            is Heartbeat -> Unit
            is TakeSeat -> if (peer.spectator) {
                rejectTo(peer, "Spectators can't take a seat")
            } else {
                hostTakeSeat(pid, message.seat)?.let { rejectTo(peer, it) }
            }
            is LeaveSeat -> if (!peer.spectator) hostLeaveSeat(pid)?.let { rejectTo(peer, it) }
            is ActionIntent -> {
                if (peer.spectator) {
                    rejectTo(peer, "Spectators can't act")
                } else {
                    val action = try {
                        json.decodeFromJsonElement(game.actionSerializer, message.action)
                    } catch (_: Exception) {
                        rejectTo(peer, "Unknown action")
                        return
                    }
                    hostAction(pid, action)?.let { rejectTo(peer, it) }
                }
            }
            is Leave -> {
                host.peers.remove(peer)
                closeGracefully(peer)
                hostOnLeave(pid, peer.spectator)
            }
            is SyncSnapshot -> hostAdopt(host, envelope, message)
            else -> Unit
        }
    }

    private fun rejectTo(peer: Peer, reason: String) = peer.post(encode(Rejected(reason)))

    private fun hostOnHello(host: Mode.Host, peer: Peer, envelope: Envelope, hello: Hello) {
        val m = meta ?: return
        if (envelope.matchId != m.matchId) return refuse(host, peer, "Unknown match")
        if (hello.gameId != m.gameId) return refuse(host, peer, "This room plays a different game")
        if (hello.playerId == me.id) return refuse(host, peer, "Duplicate player id")
        if (m.stage == Stage.ABANDONED) return refuse(host, peer, "The match was abandoned")
        val id = hello.playerId

        fun replaceOldPeers() {
            host.peers.filter { it !== peer && it.playerId == id }.forEach {
                closeNow(it)
                host.peers.remove(it)
            }
        }

        fun welcome(token: String?, syncRequested: Boolean = false) {
            peer.playerId = id
            peer.welcomed = true
            peer.post(encode(Welcome(me.id, token, syncRequested)))
        }

        if (hello.asSpectator) {
            if (!m.sharing) return refuse(host, peer, "The host is not sharing this match")
            replaceOldPeers()
            peer.spectator = true
            welcome(null)
            val info = PlayerInfo(id, hello.name)
            publish(m.copy(spectators = m.spectators.filter { it.id != id } + info), gameState, version)
            return
        }

        val member = m.members.find { it.id == id }
        val knownToken = m.tokens[id.value]
        if (member != null) {
            if (knownToken != null && hello.rejoinToken != knownToken) {
                return refuse(host, peer, "Invalid rejoin token")
            }
            replaceOldPeers()
            host.grace.remove(id)
            welcome(knownToken, syncRequested = envelope.stateVersion > version)
            publish(m.copy(disconnected = m.disconnected.filter { it.playerId != id }), gameState, version)
            return
        }
        if (m.stage != Stage.LOBBY) return refuse(host, peer, "The match has already started")
        val token = if (knownToken != null && hello.rejoinToken == knownToken) knownToken else randomId()
        replaceOldPeers()
        welcome(token)
        publish(
            m.copy(
                members = m.members + PlayerInfo(id, hello.name),
                tokens = m.tokens + (id.value to token),
            ),
            null,
            bump(),
        )
    }

    private fun hostOnPeerLost(peer: Peer) {
        val host = mode as? Mode.Host ?: return
        val pid = peer.playerId ?: return
        if (!peer.welcomed) return
        if (host.peers.any { it.playerId == pid && it.welcomed && !it.retired }) return
        val m = meta ?: return
        if (peer.spectator) {
            publish(m.copy(spectators = m.spectators.filter { it.id != pid }), gameState, version)
            return
        }
        when (m.stage) {
            Stage.LOBBY -> publish(m.withoutMember(pid), null, bump())
            Stage.PLAYING -> markDisconnected(m, pid, now() + config.rejoinWindowMs)
            else -> Unit
        }
    }

    private fun markDisconnected(m: MatchMeta, pid: PlayerId, deadline: Long) {
        if (m.disconnected.any { it.playerId == pid }) return
        // Connection bookkeeping is not a state change: no version bump (keeps an isolated host
        // from out-voting the real one on reconnection).
        publish(m.copy(disconnected = m.disconnected + DisconnectedEntry(pid, deadline)), gameState, version)
    }

    private fun hostOnLeave(pid: PlayerId, spectator: Boolean) {
        val m = meta ?: return
        when {
            spectator -> publish(m.copy(spectators = m.spectators.filter { it.id != pid }), gameState, version)
            m.stage == Stage.LOBBY -> publish(m.withoutMember(pid), null, bump())
            m.stage == Stage.PLAYING -> {
                val name = m.members.find { it.id == pid }?.name ?: pid.value
                abandon("$name left the match")
            }
            else -> Unit
        }
    }

    private fun hostTick(host: Mode.Host, t: Long) {
        val heartbeat = encode(Heartbeat)
        for (peer in host.peers.toList()) {
            if (t - peer.lastRecv > config.heartbeatTimeoutMs) {
                closeNow(peer)
                host.peers.remove(peer)
                hostOnPeerLost(peer)
            } else {
                peer.post(heartbeat)
            }
        }
        for ((pid, start) in host.grace.toList()) {
            if (t - start < config.migrationGraceMs) continue
            host.grace.remove(pid)
            val m = meta ?: return
            when (m.stage) {
                Stage.LOBBY -> publish(m.withoutMember(pid), null, bump())
                Stage.PLAYING -> markDisconnected(m, pid, start + config.rejoinWindowMs)
                else -> Unit
            }
        }
        val m = meta ?: return
        if (m.stage == Stage.PLAYING) {
            val expired = m.disconnected.firstOrNull { t >= it.deadlineMs }
            if (expired != null) {
                val name = m.members.find { it.id == expired.playerId }?.name ?: expired.playerId.value
                abandon("$name did not come back in time")
            }
        }
    }

    private fun abandon(reason: String) {
        val host = mode as? Mode.Host ?: return
        val m = meta ?: return
        if (m.stage == Stage.FINISHED || m.stage == Stage.ABANDONED) return
        publish(m.copy(stage = Stage.ABANDONED, endReason = reason), gameState, bump())
        stopHosting(host)
    }

    /** Close the endpoint after every peer's outbox has been flushed. */
    private fun stopHosting(host: Mode.Host) {
        val writers = host.peers.mapNotNull { it.writer }
        host.peers.forEach { closeGracefully(it) }
        host.peers.clear()
        host.grace.clear()
        host.jobs.forEach { it.cancel() }
        host.jobs.clear()
        val endpoint = host.endpoint
        host.endpoint = null
        if (endpoint != null) {
            cs.launch {
                writers.joinAll()
                try {
                    endpoint.close()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun formatOf(m: MatchMeta): GameFormat = game.formats.find { it.id == m.formatId } ?: game.formats.first()

    private fun hostTakeSeat(pid: PlayerId, seat: Int): String? {
        val m = meta ?: return "No match"
        if (m.stage != Stage.LOBBY) return "Seats can only be changed in the lobby"
        if (seat !in m.seats.indices) return "No such seat"
        if (m.members.none { it.id == pid }) return "Not a player of this match"
        if (m.seats[seat] == pid) return null
        if (m.seats[seat] != null) return "That seat is taken"
        val seats = m.seats.map { if (it == pid) null else it }.toMutableList()
        seats[seat] = pid
        publish(m.copy(seats = seats), null, bump())
        return null
    }

    private fun hostLeaveSeat(pid: PlayerId): String? {
        val m = meta ?: return "No match"
        if (m.stage != Stage.LOBBY) return "Seats can only be changed in the lobby"
        if (pid !in m.seats) return null
        publish(m.copy(seats = m.seats.map { if (it == pid) null else it }), null, bump())
        return null
    }

    private fun hostSetFormat(formatId: String): String? {
        val m = meta ?: return "No match"
        if (m.stage != Stage.LOBBY) return "The format can only be changed in the lobby"
        val format = game.formats.find { it.id == formatId } ?: return "Unknown format"
        if (format.id == m.formatId) return null
        // Shrinking unseats whoever sat in the removed seats; they stay in the lobby.
        val seats = List(format.playerCount) { m.seats.getOrNull(it) }
        publish(m.copy(formatId = format.id, seats = seats), null, bump())
        return null
    }

    private fun hostSetOption(key: String, value: String): String? {
        val m = meta ?: return "No match"
        if (m.stage != Stage.LOBBY) return "Options can only be changed in the lobby"
        val valid = when (val spec = game.optionSpecs.find { it.key == key }) {
            null -> return "Unknown option"
            is OptionSpec.Toggle -> value.toBooleanStrictOrNull() != null
            is OptionSpec.Choice -> value.toIntOrNull()?.let { it in spec.values } == true
        }
        if (!valid) return "Invalid value for $key"
        publish(m.copy(options = m.options.with(key, value)), null, bump())
        return null
    }

    private fun hostSetSharing(host: Mode.Host, enabled: Boolean): String? {
        val m = meta ?: return "No match"
        if (m.sharing == enabled) return null
        if (!enabled) {
            host.peers.filter { it.spectator }.forEach {
                it.post(encode(Kicked("The host stopped sharing the match")))
                closeGracefully(it)
                host.peers.remove(it)
            }
        }
        val spectators = if (enabled) m.spectators else emptyList()
        publish(m.copy(sharing = enabled, spectators = spectators), gameState, bump())
        return null
    }

    private fun hostStart(host: Mode.Host): String? {
        val m = meta ?: return "No match"
        if (m.stage != Stage.LOBBY) return "The match has already started"
        if (m.seats.any { it == null }) return "Every seat must be filled"
        if (me.id !in m.seats) return "The host must take a seat"
        val players = m.seats.filterNotNull()
        val unseated = m.members.filter { it.id !in players }
        var spectators = m.spectators
        for (info in unseated) {
            val peers = host.peers.filter { it.playerId == info.id }
            if (m.sharing) {
                peers.forEach { it.spectator = true }
                spectators = spectators.filter { it.id != info.id } + info
            } else {
                peers.forEach {
                    it.post(encode(Kicked("The match started without you")))
                    closeGracefully(it)
                    host.peers.remove(it)
                }
            }
        }
        val setup = GameSetup(players, formatOf(m), m.options)
        val initial = game.initialState(setup, Random.nextLong())
        publish(
            m.copy(
                stage = Stage.PLAYING,
                members = m.members.filter { it.id in players },
                spectators = spectators,
            ),
            initial,
            bump(),
        )
        return null
    }

    private fun hostAction(actor: PlayerId, action: A): String? {
        val m = meta ?: return "No match"
        val current = gameState
        if (m.stage != Stage.PLAYING || current == null) return "The match is not in progress"
        if (actor !in m.seats) return "Not a player of this match"
        return when (val result = game.apply(current, actor, action)) {
            is ApplyResult.Rejected -> result.reason
            is ApplyResult.Ok -> {
                val finished = game.result(result.state) != null
                publish(
                    if (finished) m.copy(stage = Stage.FINISHED) else m,
                    result.state,
                    bump(),
                    result.events,
                )
                null
            }
        }
    }

    private fun hostExtend(pid: PlayerId): String? {
        val m = meta ?: return "No match"
        if (m.disconnected.none { it.playerId == pid }) return "That player is not disconnected"
        val disconnected = m.disconnected.map {
            if (it.playerId == pid) it.copy(deadlineMs = it.deadlineMs + config.rejoinExtensionMs) else it
        }
        publish(m.copy(disconnected = disconnected), gameState, bump())
        return null
    }

    /** A client reconnected after a migration holding a newer snapshot than ours: adopt it. */
    private fun hostAdopt(host: Mode.Host, envelope: Envelope, sync: SyncSnapshot) {
        if (envelope.stateVersion <= version) return
        val m = meta ?: return
        val theirs = sync.meta
        if (theirs.matchId != m.matchId) return
        val adopted = try {
            sync.game?.let { json.decodeFromJsonElement(game.stateSerializer, it) }
        } catch (_: Exception) {
            return
        }
        val connected = host.livePeers.mapNotNull { it.playerId }.toSet() + me.id
        val mine = m.disconnected.associateBy { it.playerId }
        val their = theirs.disconnected.associateBy { it.playerId }
        val disconnected = theirs.members.map { it.id }
            .filter { it !in connected }
            .mapNotNull { mine[it] ?: their[it] }
        val t = now()
        theirs.members.map { it.id }
            .filter { it !in connected && disconnected.none { d -> d.playerId == it } && it !in host.grace }
            .forEach { host.grace[it] = t }
        publish(
            theirs.copy(
                hostId = me.id,
                hostRank = m.hostRank,
                spectators = m.spectators,
                disconnected = disconnected,
                tokens = m.tokens + theirs.tokens,
            ),
            adopted,
            envelope.stateVersion + 1,
        )
    }

    /** Hosts watch for another host of the same match with a better claim, and yield to it. */
    private fun onRoomsChanged(list: List<DiscoveredRoom>) {
        val host = mode as? Mode.Host ?: return
        if (closed || host.endpoint == null) return
        val m = meta ?: return
        if (m.stage != Stage.LOBBY && m.stage != Stage.PLAYING) return
        val mine = advertFor(m, version)
        val best = list.map { it.advert }
            .filter { it.matchId == m.matchId && it.hostPlayerId != me.id.value }
            .minWithOrNull(HostClaimOrder) ?: return
        if (HostClaimOrder.compare(best, mine) < 0) {
            stopHosting(host)
            mode = Mode.Idle
            startMigration(oldHost = null)
        }
    }

    // ------------------------------------------------------------------ client side

    private suspend fun tryConnect(room: DiscoveredRoom): Handshake {
        val conn = try {
            transport.connect(room)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Handshake.FAILED
        }
        val handshake = CompletableDeferred<Handshake>()
        val client = mutex.withLock {
            if (closed) {
                cs.launch { closeQuietly(conn) }
                return Handshake.REFUSED
            }
            val c = Mode.Client(newPeer(conn), handshake)
            mode = c
            c.peer.post(encode(Hello(me.id, me.name, game.id, myToken, asSpectator)))
            c
        }
        val result = withTimeoutOrNull(config.heartbeatTimeoutMs) { handshake.await() } ?: Handshake.FAILED
        if (result == Handshake.FAILED) {
            mutex.withLock {
                if (mode === client) {
                    closeNow(client.peer)
                    mode = Mode.Idle
                }
            }
        }
        return result
    }

    private fun clientOnMessage(client: Mode.Client, envelope: Envelope, message: Message) {
        when (message) {
            is Welcome -> {
                client.peer.welcomed = true
                message.rejoinToken?.let { myToken = it }
                migrating = false
                if (message.syncRequested) {
                    val m = meta
                    if (m != null) {
                        val gameJson = gameState?.let { json.encodeToJsonElement(game.stateSerializer, it) }
                        client.peer.post(encode(SyncSnapshot(m, gameJson)))
                    }
                }
                client.handshake.complete(Handshake.OK)
                render()
            }
            is Refused -> {
                client.handshake.complete(Handshake.REFUSED)
                emit(SessionEvent.ActionRejected(message.reason))
                closeNow(client.peer)
                shutdown()
            }
            is StateUpdate -> {
                if (!client.peer.welcomed) return
                if (meta != null && envelope.stateVersion < version) return
                val newState = try {
                    message.game?.let { json.decodeFromJsonElement(game.stateSerializer, it) }
                } catch (_: Exception) {
                    return
                }
                val events = message.events.mapNotNull {
                    try {
                        json.decodeFromJsonElement(game.eventSerializer, it)
                    } catch (_: Exception) {
                        null
                    }
                }
                applyUpdate(message.meta, newState, envelope.stateVersion, events)
            }
            is Rejected -> emit(SessionEvent.ActionRejected(message.reason))
            is Kicked -> {
                closeNow(client.peer)
                shutdown()
            }
            else -> Unit
        }
    }

    private fun clientOnHostLost(client: Mode.Client) {
        mode = Mode.Idle
        if (!client.peer.welcomed) {
            client.handshake.complete(Handshake.FAILED)
            return
        }
        if (closed) return
        val m = meta ?: return shutdown()
        if (m.stage == Stage.FINISHED || m.stage == Stage.ABANDONED) {
            render()
            return
        }
        startMigration(oldHost = m.hostId)
    }

    private fun startMigration(oldHost: PlayerId?) {
        if (migrationJob?.isActive == true) return
        migrating = true
        render()
        migrationJob = cs.launch { migrate(oldHost) }
    }

    /**
     * Find the match again: reconnect to whoever hosts it now (best claim first), or, if I am the
     * n-th successor and nobody hosts it after n * promotionStaggerMs, promote myself.
     */
    private suspend fun migrate(oldHost: PlayerId?) {
        val start = now()
        val (myIndex, id) = mutex.withLock {
            val m = meta!!
            val index = if (asSpectator) -1 else m.successors.filter { it != oldHost }.indexOf(me.id)
            index to m.matchId
        }
        while (true) {
            val candidates = rooms.value
                .filter { it.advert.matchId == id && it.advert.hostPlayerId != me.id.value }
                .sortedWith { a, b -> HostClaimOrder.compare(a.advert, b.advert) }
            for (room in candidates) {
                if (tryConnect(room) != Handshake.FAILED) return
                if (mutex.withLock { closed }) return
            }
            if (myIndex >= 0 && now() - start >= myIndex * config.promotionStaggerMs && now() >= promoteNotBefore) {
                if (promote(oldHost, myIndex)) return
            }
            if (asSpectator && now() - start >= config.rejoinWindowMs) {
                mutex.withLock { shutdown() }
                return
            }
            val seen = rooms.value
            withTimeoutOrNull(config.heartbeatIntervalMs) { rooms.first { it != seen } }
        }
    }

    private suspend fun promote(oldHost: PlayerId?, myIndex: Int): Boolean {
        val (prepared, newVersion) = mutex.withLock {
            if (closed) return true
            val m = meta ?: return false
            var next = m.copy(hostId = me.id, hostRank = myIndex + 1, spectators = emptyList())
            if (oldHost != null && oldHost != me.id) {
                next = when (next.stage) {
                    Stage.LOBBY -> next.withoutMember(oldHost)
                    Stage.PLAYING -> if (next.disconnected.any { it.playerId == oldHost }) {
                        next
                    } else {
                        next.copy(disconnected = next.disconnected + DisconnectedEntry(oldHost, now() + config.rejoinWindowMs))
                    }
                    else -> next
                }
            }
            next to bump()
        }
        val endpoint = try {
            transport.host(advertFor(prepared, newVersion))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        mutex.withLock {
            if (closed || mode != Mode.Idle) {
                cs.launch { endpoint.close() }
                return true
            }
            val host = Mode.Host(endpoint)
            val t = now()
            val disconnected = prepared.disconnected.map { it.playerId }.toSet()
            prepared.members
                .filter { it.id != me.id && it.id !in disconnected }
                .forEach { host.grace[it.id] = t }
            mode = host
            migrating = false
            startAccepting(host, endpoint)
            publish(prepared, gameState, newVersion)
        }
        return true
    }

    // ------------------------------------------------------------------ shared

    private fun emit(event: SessionEvent<E>) {
        _events.tryEmit(event)
    }

    private fun infoOf(m: MatchMeta, id: PlayerId): PlayerInfo =
        m.members.find { it.id == id } ?: m.spectators.find { it.id == id } ?: PlayerInfo(id, id.value)

    /** Install a new authoritative snapshot and emit the notices it implies. */
    private fun applyUpdate(newMeta: MatchMeta, newState: S?, newVersion: Long, events: List<E>) {
        val previous = meta
        meta = newMeta
        gameState = newState
        version = newVersion
        matchId = newMeta.matchId
        if (newMeta.spectators.any { it.id == me.id }) asSpectator = true
        if (newMeta.members.any { it.id == me.id }) asSpectator = false
        if (previous != null) {
            val before = previous.disconnected.map { it.playerId }.toSet()
            val after = newMeta.disconnected.map { it.playerId }.toSet()
            (after - before).forEach { emit(SessionEvent.PlayerDisconnected(infoOf(newMeta, it))) }
            (before - after)
                .filter { id -> newMeta.members.any { it.id == id } }
                .forEach { emit(SessionEvent.PlayerRejoined(infoOf(newMeta, it))) }
            if (previous.hostId != newMeta.hostId) emit(SessionEvent.HostChanged(infoOf(newMeta, newMeta.hostId)))
            if (newMeta.stage == Stage.ABANDONED && previous.stage != Stage.ABANDONED) {
                emit(SessionEvent.MatchAbandoned(newMeta.endReason ?: "The match was abandoned"))
            }
        }
        events.forEach { emit(SessionEvent.Game(it, newVersion)) }
        render()
    }

    private fun shutdown() {
        if (closed) return
        closed = true
        migrating = false
        when (val m = mode) {
            is Mode.Host -> stopHosting(m)
            is Mode.Client -> closeGracefully(m.peer)
            Mode.Idle -> Unit
        }
        mode = Mode.Idle
        migrationJob?.cancel()
        backgroundJobs.forEach { it.cancel() }
        backgroundJobs.clear()
        render()
    }

    private fun render() {
        _state.value = buildState()
    }

    private fun buildState(): SessionState<V, A> {
        val m = meta
        val formats = game.formats
        val role = when {
            m != null && m.hostId == me.id && mode is Mode.Host -> Role.HOST
            asSpectator -> Role.SPECTATOR
            else -> Role.PLAYER
        }
        if (m == null) {
            return SessionState(
                matchId = matchId,
                roomName = initialRoomName,
                gameId = game.id,
                me = me,
                role = role,
                hostId = initialHostId,
                phase = if (closed) MatchPhase.CLOSED else MatchPhase.CONNECTING,
                formats = formats,
                format = formats.first(),
                options = GameOptions(),
                seats = emptyList(),
                spectators = emptyList(),
                sharingEnabled = false,
                canStart = false,
                view = null,
                legalActions = emptyList(),
                stateVersion = version,
                disconnected = emptyList(),
                waitingFor = emptyList(),
            )
        }
        val format = formatOf(m)
        val disconnectedIds = m.disconnected.map { it.playerId }.toSet()
        val current = gameState
        val awaiting = current?.let { game.awaitingPlayers(it) }.orEmpty()
        val paused = m.stage == Stage.PLAYING && awaiting.isNotEmpty() && awaiting.all { it in disconnectedIds }
        val phase = when {
            closed -> MatchPhase.CLOSED
            m.stage == Stage.ABANDONED -> MatchPhase.ABANDONED
            migrating -> MatchPhase.MIGRATING_HOST
            mode is Mode.Idle && m.stage != Stage.FINISHED -> MatchPhase.CONNECTING
            m.stage == Stage.LOBBY -> MatchPhase.LOBBY
            m.stage == Stage.FINISHED -> MatchPhase.FINISHED
            paused -> MatchPhase.PAUSED
            else -> MatchPhase.PLAYING
        }
        val seated = me.id in m.seats
        val view = current?.let {
            when {
                role == Role.SPECTATOR -> game.spectatorView(it)
                seated -> game.viewFor(it, me.id)
                else -> null
            }
        }
        val canAct = seated && role != Role.SPECTATOR &&
            (phase == MatchPhase.PLAYING || phase == MatchPhase.PAUSED)
        return SessionState(
            matchId = m.matchId,
            roomName = m.roomName,
            gameId = m.gameId,
            me = me,
            role = role,
            hostId = m.hostId,
            phase = phase,
            formats = formats,
            format = format,
            options = m.options,
            seats = m.seats.mapIndexed { i, id ->
                SeatSlot(i, format.teamOfSeat(i), id?.let { infoOf(m, it) }, connected = id !in disconnectedIds)
            },
            spectators = m.spectators,
            sharingEnabled = m.sharing,
            canStart = role == Role.HOST && m.stage == Stage.LOBBY && m.seats.none { it == null } && seated,
            view = view,
            legalActions = if (canAct && current != null) game.legalActions(current, me.id) else emptyList(),
            stateVersion = version,
            disconnected = m.disconnected.map { DisconnectedPlayer(infoOf(m, it.playerId), it.deadlineMs) },
            waitingFor = if (paused) awaiting.map { infoOf(m, it) } else emptyList(),
        )
    }

    // ------------------------------------------------------------------ MatchHandle

    /** Run [hostOp] locally when hosting, otherwise send [message] to the host. */
    private suspend fun command(message: Message?, hostOnlyReason: String?, hostOp: (Mode.Host) -> String?) {
        mutex.withLock {
            if (closed) return
            when (val m = mode) {
                is Mode.Host -> hostOp(m)?.let { emit(SessionEvent.ActionRejected(it)) }
                is Mode.Client -> when {
                    hostOnlyReason != null -> emit(SessionEvent.ActionRejected(hostOnlyReason))
                    message == null -> Unit
                    !m.peer.welcomed || migrating -> emit(SessionEvent.ActionRejected("Not connected to the host"))
                    else -> m.peer.post(encode(message))
                }
                Mode.Idle -> emit(SessionEvent.ActionRejected(hostOnlyReason ?: "Not connected to the host"))
            }
        }
    }

    override suspend fun takeSeat(seat: Int) = command(TakeSeat(seat), null) { hostTakeSeat(me.id, seat) }

    override suspend fun leaveSeat() = command(LeaveSeat, null) { hostLeaveSeat(me.id) }

    override suspend fun sendAction(action: A) {
        if (mutex.withLock { asSpectator }) {
            emit(SessionEvent.ActionRejected("Spectators can't act"))
            return
        }
        command(ActionIntent(json.encodeToJsonElement(game.actionSerializer, action)), null) {
            hostAction(me.id, action)
        }
    }

    override suspend fun setFormat(formatId: String) =
        command(null, "Only the host can change the format") { hostSetFormat(formatId) }

    override suspend fun setOption(key: String, value: String) =
        command(null, "Only the host can change options") { hostSetOption(key, value) }

    override suspend fun setSharing(enabled: Boolean) =
        command(null, "Only the host can change sharing") { hostSetSharing(it, enabled) }

    override suspend fun startMatch() =
        command(null, "Only the host can start the match") { hostStart(it) }

    override suspend fun extendRejoinWindow(player: PlayerId) =
        command(null, "Only the host can extend the rejoin window") { hostExtend(player) }

    override suspend fun leave() {
        mutex.withLock {
            if (closed) return
            when (val m = mode) {
                is Mode.Host -> {
                    val stage = meta?.stage
                    if (stage == Stage.LOBBY || stage == Stage.PLAYING) abandon("${me.name} closed the match")
                }
                is Mode.Client -> {
                    m.peer.post(encode(Leave))
                    closeGracefully(m.peer)
                }
                Mode.Idle -> Unit
            }
            shutdown()
        }
    }
}
