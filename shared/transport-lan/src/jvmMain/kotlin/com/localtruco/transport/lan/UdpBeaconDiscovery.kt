package com.localtruco.transport.lan

import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.TransportKind
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Lightweight JVM-to-JVM discovery: the host multicasts a small beacon (the advert encoded as TXT
 * RDATA plus the TCP port) every [intervalMillis] on every multicast-capable interface, including
 * loopback, so it works between processes on one machine and across a LAN. A room disappears when
 * its "bye" packet arrives or after [expiryMillis] without beacons.
 *
 * Not visible to phones; [JmdnsDiscovery] covers that.
 */
class UdpBeaconDiscovery(
    private val group: String = DEFAULT_GROUP,
    private val port: Int = DEFAULT_PORT,
    private val intervalMillis: Long = 1_000,
    private val expiryMillis: Long = 3_500,
) : JvmLanDiscovery {

    companion object {
        const val DEFAULT_GROUP = "239.255.76.84"
        const val DEFAULT_PORT = 47_584
        private val MAGIC = byteArrayOf('L'.code.toByte(), 'T'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
        private const val TYPE_ANNOUNCE: Byte = 1
        private const val TYPE_BYE: Byte = 2
        private const val HEADER = 4 + 1 + 2

        internal fun encodePacket(type: Byte, tcpPort: Int, advert: RoomAdvert): ByteArray {
            val txt = TxtRecord.toBytes(AdvertTxt.encode(advert))
            val out = ByteArray(HEADER + txt.size)
            MAGIC.copyInto(out)
            out[4] = type
            out[5] = (tcpPort ushr 8).toByte()
            out[6] = tcpPort.toByte()
            txt.copyInto(out, HEADER)
            return out
        }
    }

    private class Beacon(val type: Byte, val tcpPort: Int, val advert: RoomAdvert)

    private fun decodePacket(data: ByteArray, length: Int): Beacon? {
        if (length < HEADER) return null
        for (i in MAGIC.indices) if (data[i] != MAGIC[i]) return null
        val tcpPort = ((data[5].toInt() and 0xFF) shl 8) or (data[6].toInt() and 0xFF)
        val advert = AdvertTxt.decode(TxtRecord.parse(data, HEADER, length - HEADER)) ?: return null
        return Beacon(data[4], tcpPort, advert)
    }

    private fun multicastInterfaces(): List<NetworkInterface> =
        NetworkInterface.networkInterfaces().toList().filter {
            runCatching { it.isUp && (it.supportsMulticast() || it.isLoopback) }.getOrDefault(false) &&
                it.inetAddresses().toList().any { a -> a is java.net.Inet4Address }
        }

    override suspend fun advertise(advert: RoomAdvert, port: Int): JvmLanDiscovery.Advertisement {
        val socket = withContext(Dispatchers.IO) { MulticastSocket().apply { timeToLive = 1 } }
        val groupAddress = InetSocketAddress(InetAddress.getByName(group), this.port)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val lock = Mutex()
        var current = advert

        suspend fun send(type: Byte) = lock.withLock {
            val bytes = encodePacket(type, port, current)
            val packet = DatagramPacket(bytes, bytes.size, groupAddress)
            withContext(Dispatchers.IO) {
                for (ni in multicastInterfaces()) {
                    try {
                        socket.networkInterface = ni
                        socket.send(packet)
                    } catch (_: IOException) {
                        // Interface without a route; try the others.
                    }
                }
            }
        }

        scope.launch {
            while (isActive) {
                send(TYPE_ANNOUNCE)
                delay(intervalMillis)
            }
        }

        return object : JvmLanDiscovery.Advertisement {
            override suspend fun update(advert: RoomAdvert) {
                lock.withLock { current = advert }
                send(TYPE_ANNOUNCE)
            }

            override suspend fun stop() {
                scope.cancel()
                runCatching { send(TYPE_BYE) }
                withContext(Dispatchers.IO) { socket.close() }
            }
        }
    }

    override fun discover(): Flow<List<DiscoveredRoom>> = callbackFlow {
        val socket = MulticastSocket(port).apply {
            reuseAddress = true
            soTimeout = 250
        }
        val groupAddress = InetSocketAddress(InetAddress.getByName(group), 0)
        for (ni in multicastInterfaces()) {
            runCatching { socket.joinGroup(groupAddress, ni) }
        }

        class Seen(val room: DiscoveredRoom, val lastSeen: Long)

        val rooms = LinkedHashMap<String, Seen>()
        var lastEmitted: List<DiscoveredRoom>? = null
        val buf = ByteArray(2048)

        val job = launch(Dispatchers.IO) {
            while (isActive) {
                val packet = DatagramPacket(buf, buf.size)
                val beacon = try {
                    socket.receive(packet)
                    decodePacket(packet.data, packet.length)
                } catch (_: SocketTimeoutException) {
                    null
                } catch (_: IOException) {
                    if (socket.isClosed) break else null
                }
                val now = System.currentTimeMillis()
                if (beacon != null) {
                    val key = beacon.advert.matchId + "@" + beacon.advert.hostPlayerId
                    if (beacon.type == TYPE_BYE) {
                        rooms.remove(key)
                    } else {
                        val address = formatHostPort(packet.address.hostAddress, beacon.tcpPort)
                        val previous = rooms[key]
                        // Keep the first address while it stays fresh, so the address does not
                        // flap between interfaces (loopback vs Wi-Fi) for the same host.
                        val keepAddress = previous != null &&
                            previous.room.address.endsWith(":${beacon.tcpPort}")
                        val room = DiscoveredRoom(
                            advert = beacon.advert,
                            address = if (keepAddress) previous.room.address else address,
                            transport = TransportKind.LAN,
                        )
                        rooms[key] = Seen(room, now)
                    }
                }
                rooms.entries.removeAll { now - it.value.lastSeen > expiryMillis }
                val list = rooms.values.map { it.room }
                if (list != lastEmitted) {
                    lastEmitted = list
                    send(list)
                }
            }
        }

        awaitClose {
            job.cancel()
            socket.close()
        }
    }.flowOn(Dispatchers.IO)
}
