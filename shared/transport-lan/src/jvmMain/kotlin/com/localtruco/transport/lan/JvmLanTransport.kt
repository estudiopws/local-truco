package com.localtruco.transport.lan

import com.localtruco.session.transport.Connection
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.HostEndpoint
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.Transport
import com.localtruco.session.transport.TransportKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart

/** A way to advertise and discover rooms on the JVM (UDP beacons, mDNS, ...). */
interface JvmLanDiscovery {
    /** Starts advertising [advert] for a TCP server listening on [port]. */
    suspend fun advertise(advert: RoomAdvert, port: Int): Advertisement

    /** Rooms currently visible. Emits the full list on every change. */
    fun discover(): Flow<List<DiscoveredRoom>>

    interface Advertisement {
        suspend fun update(advert: RoomAdvert)
        suspend fun stop()
    }
}

/**
 * JVM (desktop/dev) LAN transport: TCP with [Framing], plus one or more discovery mechanisms.
 * Rooms seen by several mechanisms are merged by (`matchId`, `hostPlayerId`); the first mechanism wins.
 */
class JvmLanTransport(private val discoveries: List<JvmLanDiscovery>) : Transport {
    override val kind: TransportKind = TransportKind.LAN

    override suspend fun host(advert: RoomAdvert): HostEndpoint {
        val server = TcpServer()
        val ads = mutableListOf<JvmLanDiscovery.Advertisement>()
        try {
            for (d in discoveries) ads += d.advertise(advert, server.port)
        } catch (e: Throwable) {
            ads.forEach { runCatching { it.stop() } }
            server.close()
            throw e
        }
        return object : HostEndpoint {
            override val incoming: Flow<Connection> = server.incoming
            override suspend fun updateAdvert(advert: RoomAdvert) = ads.forEach { it.update(advert) }
            override suspend fun close() {
                ads.forEach { runCatching { it.stop() } }
                server.close()
            }
        }
    }

    override fun discover(): Flow<List<DiscoveredRoom>> {
        if (discoveries.isEmpty()) return flowOf(emptyList())
        val flows = discoveries.map { it.discover().onStart { emit(emptyList()) } }
        return combine(flows) { lists ->
            val merged = LinkedHashMap<String, DiscoveredRoom>()
            for (list in lists) for (room in list) merged.getOrPut(room.advert.matchId + "@" + room.advert.hostPlayerId) { room }
            merged.values.toList()
        }.distinctUntilChanged()
    }

    override suspend fun connect(room: DiscoveredRoom): Connection = connectTcp(room.address)
}

actual fun createLanTransport(): Transport =
    JvmLanTransport(listOf(UdpBeaconDiscovery(), JmdnsDiscovery()))
