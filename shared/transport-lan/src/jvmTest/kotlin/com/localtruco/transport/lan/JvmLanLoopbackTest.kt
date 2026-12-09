package com.localtruco.transport.lan

import com.localtruco.session.transport.Connection
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.TransportException
import com.localtruco.session.transport.TransportKind
import java.net.ServerSocket
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class JvmLanLoopbackTest {
    // Random group/port so concurrent test runs (or a running app) do not see each other.
    private val beaconPort = Random.nextInt(40_000, 50_000)
    private val beaconGroup = "239.255.${Random.nextInt(1, 254)}.${Random.nextInt(1, 254)}"
    private fun transport() = JvmLanTransport(
        listOf(UdpBeaconDiscovery(group = beaconGroup, port = beaconPort, intervalMillis = 200, expiryMillis = 1_500)),
    )

    private val advert = RoomAdvert(
        matchId = "match-${Random.nextInt()}",
        roomName = "Mesa de prueba",
        gameId = "truco",
        hostPlayerId = "host",
        hostName = "Ana",
        protocolVersion = 1,
        openSeats = 3,
        inProgress = false,
        spectatorsAllowed = false,
    )

    private suspend fun discoverRoom(t: JvmLanTransport, predicate: (DiscoveredRoom) -> Boolean): DiscoveredRoom =
        t.discover().first { rooms -> rooms.any(predicate) }.first(predicate)

    @Test
    fun hostDiscoverConnectExchangeAndDisconnect() = runBlocking<Unit> {
        withTimeout(30_000) {
            val hostT = transport()
            val clientT = transport()
            val host = hostT.host(advert)
            try {
                val room = discoverRoom(clientT) { it.advert.matchId == advert.matchId }
                assertEquals(advert, room.advert)
                assertEquals(TransportKind.LAN, room.transport)

                val accepted = async { host.incoming.first() }
                val client = clientT.connect(room)
                val server = accepted.await()
                assertTrue(client.isOpen.value && server.isOpen.value)
                assertTrue(client.id != server.id)

                // Ordered exchange in both directions, including empty and large messages.
                val count = 200
                val toServer = async { server.incoming.take(count + 2).toList() }
                repeat(count) { client.send("c$it".encodeToByteArray()) }
                client.send(ByteArray(0))
                val big = ByteArray(600_000) { (it % 251).toByte() }
                client.send(big)
                val got = toServer.await()
                assertEquals((0 until count).map { "c$it" }, got.take(count).map { it.decodeToString() })
                assertEquals(0, got[count].size)
                assertContentEquals(big, got[count + 1])

                val toClient = async { client.incoming.take(count).toList() }
                repeat(count) { server.send("s$it".encodeToByteArray()) }
                assertEquals((0 until count).map { "s$it" }, toClient.await().map { it.decodeToString() })

                // Advert updates propagate.
                host.updateAdvert(advert.copy(openSeats = 0, inProgress = true))
                val updated = discoverRoom(clientT) { it.advert.matchId == advert.matchId && it.advert.inProgress }
                assertEquals(0, updated.advert.openSeats)

                // Client closes: the server side's incoming completes and isOpen turns false.
                val serverRest = async { server.incoming.toList() }
                client.close()
                assertFalse(client.isOpen.value)
                assertEquals(emptyList(), serverRest.await().map { it.decodeToString() })
                server.isOpen.first { !it }
                assertFailsWith<TransportException> { client.send(byteArrayOf(1)) }
                assertFailsWith<TransportException> { server.send(byteArrayOf(1)) }
            } finally {
                host.close()
            }
            // After close, the room disappears from discovery (bye packet or expiry).
            clientT.discover().first { rooms -> rooms.none { it.advert.matchId == advert.matchId } }
        }
    }

    @Test
    fun closingHostDropsClientsAndClientSeesDisconnect() = runBlocking<Unit> {
        withTimeout(30_000) {
            val hostT = transport()
            val clientT = transport()
            val host = hostT.host(advert)
            val room = discoverRoom(clientT) { it.advert.matchId == advert.matchId }
            val accepted = async { host.incoming.take(2).toList() }
            val c1 = clientT.connect(room)
            val c2 = clientT.connect(room)
            val servers = accepted.await()
            assertEquals(2, servers.size)

            // Messages sent right before the close are still delivered, then incoming completes.
            servers.forEach { it.send("bye".encodeToByteArray()) }
            host.close()
            for (c in listOf(c1, c2)) {
                assertEquals(listOf("bye"), c.incoming.toList().map { it.decodeToString() })
                c.isOpen.first { !it }
            }
            servers.forEach { assertFalse(it.isOpen.value) }
        }
    }

    @Test
    fun abruptSocketDeathIsDetected() = runBlocking<Unit> {
        withTimeout(30_000) {
            // Raw server that accepts and then resets the connection.
            val raw = ServerSocket(0)
            val clientT = transport()
            val room = DiscoveredRoom(advert, "127.0.0.1:${raw.localPort}", TransportKind.LAN)
            val conn: Connection = clientT.connect(room)
            val s = raw.accept()
            s.setSoLinger(true, 0) // close() sends RST
            s.close()
            raw.close()
            assertEquals(emptyList(), conn.incoming.toList())
            assertFalse(conn.isOpen.value)
        }
    }

    @Test
    fun oversizedIncomingFrameClosesConnection() = runBlocking<Unit> {
        withTimeout(30_000) {
            val raw = ServerSocket(0)
            val conn = transport().connect(DiscoveredRoom(advert, "127.0.0.1:${raw.localPort}", TransportKind.LAN))
            val s = raw.accept()
            s.getOutputStream().write(byteArrayOf(0x7f, 0, 0, 0, 1, 2, 3))
            s.getOutputStream().flush()
            assertEquals(emptyList(), conn.incoming.toList())
            assertFalse(conn.isOpen.value)
            s.close()
            raw.close()
        }
    }

    @Test
    fun connectToClosedPortFails() = runBlocking<Unit> {
        val port = ServerSocket(0).use { it.localPort }
        assertFailsWith<TransportException> {
            transport().connect(DiscoveredRoom(advert, "127.0.0.1:$port", TransportKind.LAN))
        }
        assertFailsWith<TransportException> {
            transport().connect(DiscoveredRoom(advert, "not-an-address", TransportKind.LAN))
        }
    }
}
