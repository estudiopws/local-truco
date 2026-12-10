package com.localtruco.session.transport

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * An in-process "radio" shared by several [InMemoryTransport]s, one per node (phone).
 *
 * Used for tests and for the on-device practice mode (one host plus several clients in one process).
 * All state lives in a single [MutableStateFlow] updated atomically, so it is safe to use from
 * several threads.
 *
 * Failure simulation:
 * - [kill]: the node drops off the network abruptly. All its connections close at once (in-flight
 *   messages are lost) and its rooms stop being visible. Its endpoints stay registered, so if the
 *   node is [restore]d its rooms reappear (like a phone whose Wi-Fi came back).
 * - [isolate]: the node goes out of range silently. Its connections stay "open" but every message to
 *   or from it is dropped, so peers only notice through heartbeats. Its rooms are hidden.
 * - [restore]: the node is reachable again.
 * An offline node cannot host, connect or discover.
 */
class InMemoryNetwork {
    private data class Room(
        val address: String,
        val nodeId: String,
        val advert: RoomAdvert,
        val endpoint: InMemoryHostEndpoint,
    )

    private data class NetState(
        val rooms: Map<String, Room> = emptyMap(),
        val offline: Set<String> = emptySet(),
        val links: Set<InMemoryLink> = emptySet(),
        val counter: Long = 0,
    )

    private val state = MutableStateFlow(NetState())

    /** A transport for the node [nodeId]. Several transports for the same node share its fate. */
    fun transport(nodeId: String): InMemoryTransport = InMemoryTransport(this, nodeId)

    /** Abruptly drop [nodeId]: close all its connections and hide its rooms until [restore]. */
    fun kill(nodeId: String) {
        val before = state.getAndUpdateCompat { it.copy(offline = it.offline + nodeId) }
        before.links.filter { it.involves(nodeId) }.forEach { it.close(abrupt = true) }
    }

    /** Silently black-hole [nodeId]: its connections stay open but carry nothing. */
    fun isolate(nodeId: String) {
        state.update { it.copy(offline = it.offline + nodeId) }
    }

    /**
     * The node's listeners die (what iOS does to a suspended app): its rooms vanish and their
     * endpoints stop accepting, while connections already open are left alone.
     */
    fun closeListeners(nodeId: String) {
        val before = state.getAndUpdateCompat { s -> s.copy(rooms = s.rooms.filterValues { it.nodeId != nodeId }) }
        before.rooms.values.filter { it.nodeId == nodeId }.forEach { it.endpoint.fail() }
    }

    /** Bring [nodeId] back online. */
    fun restore(nodeId: String) {
        state.update { it.copy(offline = it.offline - nodeId) }
    }

    fun isOnline(nodeId: String): Boolean = nodeId !in state.value.offline

    // ---- internals used by transports, endpoints and links ----

    internal fun nextId(): Long = state.updateAndGet { it.copy(counter = it.counter + 1) }.counter

    internal fun canDeliver(a: String, b: String): Boolean {
        val offline = state.value.offline
        return a !in offline && b !in offline
    }

    internal fun discover(nodeId: String): Flow<List<DiscoveredRoom>> = state
        .map { s ->
            if (nodeId in s.offline) {
                emptyList()
            } else {
                s.rooms.values
                    .filter { it.nodeId !in s.offline }
                    .sortedBy { it.address }
                    .map { DiscoveredRoom(it.advert, it.address, TransportKind.IN_MEMORY) }
            }
        }
        .distinctUntilChanged()

    internal fun openRoom(nodeId: String, advert: RoomAdvert): InMemoryHostEndpoint {
        if (!isOnline(nodeId)) throw TransportException("Node $nodeId is offline")
        val address = "mem://$nodeId/${nextId()}"
        val endpoint = InMemoryHostEndpoint(this, nodeId, address)
        state.update { it.copy(rooms = it.rooms + (address to Room(address, nodeId, advert, endpoint))) }
        return endpoint
    }

    internal fun updateAdvert(address: String, advert: RoomAdvert) {
        state.update { s ->
            val room = s.rooms[address] ?: return@update s
            s.copy(rooms = s.rooms + (address to room.copy(advert = advert)))
        }
    }

    internal fun closeRoom(address: String) {
        val before = state.getAndUpdateCompat { it.copy(rooms = it.rooms - address) }
        before.links.filter { it.endpointAddress == address }.forEach { it.close(abrupt = false) }
    }

    internal fun connect(nodeId: String, address: String): Connection {
        val s = state.value
        if (nodeId in s.offline) throw TransportException("Node $nodeId is offline")
        val room = s.rooms[address] ?: throw TransportException("Room $address not found")
        if (room.nodeId in s.offline) throw TransportException("Room $address is unreachable")
        val link = InMemoryLink(this, nodeId, room.nodeId, address, nextId())
        state.update { it.copy(links = it.links + link) }
        if (!room.endpoint.accept(link.hostSide)) {
            link.close(abrupt = true)
            throw TransportException("Room $address is closed")
        }
        return link.clientSide
    }

    internal fun unregister(link: InMemoryLink) {
        state.update { it.copy(links = it.links - link) }
    }

    private inline fun MutableStateFlow<NetState>.getAndUpdateCompat(f: (NetState) -> NetState): NetState {
        while (true) {
            val prev = value
            if (compareAndSet(prev, f(prev))) return prev
        }
    }
}

/** [Transport] over an [InMemoryNetwork]. */
class InMemoryTransport internal constructor(
    private val network: InMemoryNetwork,
    val nodeId: String,
) : Transport {
    override val kind: TransportKind = TransportKind.IN_MEMORY

    override suspend fun host(advert: RoomAdvert): HostEndpoint = network.openRoom(nodeId, advert)

    override fun discover(): Flow<List<DiscoveredRoom>> = network.discover(nodeId)

    override suspend fun connect(room: DiscoveredRoom): Connection {
        if (room.transport != TransportKind.IN_MEMORY) throw TransportException("Not an in-memory room")
        return network.connect(nodeId, room.address)
    }
}

internal class InMemoryHostEndpoint(
    private val network: InMemoryNetwork,
    val nodeId: String,
    val address: String,
) : HostEndpoint {
    private val accepted = Channel<Connection>(Channel.UNLIMITED)

    override val incoming: Flow<Connection> = accepted.receiveAsFlow()

    fun accept(connection: Connection): Boolean = accepted.trySend(connection).isSuccess

    /** Stop accepting without the owner asking (see [InMemoryNetwork.closeListeners]). */
    fun fail() {
        accepted.close()
    }

    override suspend fun updateAdvert(advert: RoomAdvert) = network.updateAdvert(address, advert)

    override suspend fun close() {
        accepted.close()
        network.closeRoom(address)
    }
}

/** One bidirectional link: two ordered, unbounded byte-message queues. */
internal class InMemoryLink(
    private val network: InMemoryNetwork,
    private val clientNode: String,
    private val hostNode: String,
    val endpointAddress: String,
    private val linkId: Long,
) {
    private val toHost = Channel<ByteArray>(Channel.UNLIMITED)
    private val toClient = Channel<ByteArray>(Channel.UNLIMITED)
    private val open = MutableStateFlow(true)
    private val killed = MutableStateFlow(false)

    val clientSide: Connection = End("mem-$linkId-c", outbox = toHost, inbox = toClient)
    val hostSide: Connection = End("mem-$linkId-h", outbox = toClient, inbox = toHost)

    fun involves(nodeId: String) = nodeId == clientNode || nodeId == hostNode

    /** Graceful close delivers what is already queued; an abrupt one drops it. */
    fun close(abrupt: Boolean) {
        if (abrupt) killed.value = true
        if (!open.compareAndSet(true, false)) return
        toHost.close()
        toClient.close()
        network.unregister(this)
    }

    private inner class End(
        override val id: String,
        private val outbox: Channel<ByteArray>,
        private val inbox: Channel<ByteArray>,
    ) : Connection {
        override val incoming: Flow<ByteArray> = flow {
            for (message in inbox) {
                if (killed.value) break
                emit(message)
            }
        }

        override val isOpen: StateFlow<Boolean> = open.asStateFlow()

        override suspend fun send(message: ByteArray) {
            if (!open.value) throw TransportException("Connection $id is closed")
            // Out of range: the bytes go nowhere, exactly like a radio link that silently died.
            if (!network.canDeliver(clientNode, hostNode)) return
            if (outbox.trySend(message.copyOf()).isFailure) throw TransportException("Connection $id is closed")
        }

        override suspend fun close() = this@InMemoryLink.close(abrupt = false)
    }
}
