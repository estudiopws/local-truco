package com.localtruco.session.transport

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/**
 * Transport abstraction. The session layer only ever talks to this interface, so it is
 * testable with [InMemoryTransport] and works over Wi-Fi LAN (mDNS + TCP) or BLE.
 *
 * Messages are opaque byte arrays (the session layer encodes its envelopes). Implementations
 * must preserve message boundaries and per-connection ordering.
 */
interface Transport {
    val kind: TransportKind

    /**
     * Host side: start listening and advertise [advert]. Incoming peers arrive on
     * [HostEndpoint.incoming]. Call [HostEndpoint.close] to stop advertising and drop everyone.
     */
    suspend fun host(advert: RoomAdvert): HostEndpoint

    /** Client side: rooms currently visible nearby. Emits the full current list on every change. */
    fun discover(): Flow<List<DiscoveredRoom>>

    /** Client side: open a connection to a discovered room. Throws [TransportException] on failure. */
    suspend fun connect(room: DiscoveredRoom): Connection
}

enum class TransportKind { IN_MEMORY, LAN, BLE }

/** Small (fits a TXT record / BLE advert) description of a room. */
@Serializable
data class RoomAdvert(
    val matchId: String,
    val roomName: String,
    val gameId: String,
    val hostPlayerId: String,
    val hostName: String,
    val protocolVersion: Int,
    val openSeats: Int,
    val inProgress: Boolean,
    val spectatorsAllowed: Boolean,
    /**
     * Host claim, used to resolve two hosts advertising the same [matchId] (split brain): the higher
     * [stateVersion] wins, then the lower [hostRank] (0 = original host, n = n-th successor).
     */
    val stateVersion: Long = 0,
    val hostRank: Int = 0,
)

/** A room seen during discovery. [address] is transport-specific (host:port, peripheral id, ...). */
data class DiscoveredRoom(
    val advert: RoomAdvert,
    val address: String,
    val transport: TransportKind,
)

interface HostEndpoint {
    /** New inbound connections. */
    val incoming: Flow<Connection>

    /** Update the advertised data (open seats, in progress, sharing...). */
    suspend fun updateAdvert(advert: RoomAdvert)

    suspend fun close()
}

/** A bidirectional, ordered, message-framed link to one peer. */
interface Connection {
    /** Opaque id, unique within the local process. Not an identity: use playerId from the protocol. */
    val id: String

    /** Inbound messages. Completes when the connection closes. */
    val incoming: Flow<ByteArray>

    val isOpen: StateFlow<Boolean>

    /** Throws [TransportException] if the connection is closed. */
    suspend fun send(message: ByteArray)

    suspend fun close()
}

class TransportException(message: String, cause: Throwable? = null) : Exception(message, cause)
