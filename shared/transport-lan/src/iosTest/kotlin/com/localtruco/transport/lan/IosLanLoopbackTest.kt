package com.localtruco.transport.lan

import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.TransportException
import com.localtruco.session.transport.TransportKind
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

/** Real Bonjour + TCP over Network.framework, inside the simulator test process. */
class IosLanLoopbackTest {
    private val advert = RoomAdvert(
        matchId = "ios-test-${Random.nextInt(0, Int.MAX_VALUE)}",
        roomName = "Mesa iOS",
        gameId = "truco",
        hostPlayerId = "host",
        hostName = "Ana",
        protocolVersion = 1,
        openSeats = 1,
        inProgress = false,
        spectatorsAllowed = true,
    )

    @Test
    fun bonjourHostDiscoverConnectExchangeAndClose() = runBlocking<Unit> {
        withTimeout(60_000) {
            val hostT = IosLanTransport()
            val clientT = IosLanTransport()
            val host = hostT.host(advert)
            try {
                val room = clientT.discover().first { rooms -> rooms.any { it.advert.matchId == advert.matchId } }
                    .first { it.advert.matchId == advert.matchId }
                assertEquals(advert, room.advert)
                assertTrue(room.address.contains("._localtruco._tcp."), room.address)

                val accepted = async { host.incoming.first() }
                val client = clientT.connect(room)
                val server = accepted.await()

                val toServer = async { server.incoming.take(101).toList() }
                repeat(100) { client.send("c$it".encodeToByteArray()) }
                val big = ByteArray(300_000) { (it % 253).toByte() }
                client.send(big)
                val got = toServer.await()
                assertEquals((0 until 100).map { "c$it" }, got.take(100).map { it.decodeToString() })
                assertContentEquals(big, got[100])

                val toClient = async { client.incoming.take(100).toList() }
                repeat(100) { server.send("s$it".encodeToByteArray()) }
                assertEquals((0 until 100).map { "s$it" }, toClient.await().map { it.decodeToString() })

                host.updateAdvert(advert.copy(openSeats = 0, inProgress = true))
                clientT.discover().first { rooms -> rooms.any { it.advert.matchId == advert.matchId && it.advert.inProgress } }

                val serverRest = async { server.incoming.toList() }
                client.close()
                assertFalse(client.isOpen.value)
                assertEquals(0, serverRest.await().size)
                server.isOpen.first { !it }
                assertFailsWith<TransportException> { server.send(byteArrayOf(1)) }
            } finally {
                host.close()
            }
        }
    }

    @Test
    fun hostCloseDisconnectsClient() = runBlocking<Unit> {
        withTimeout(60_000) {
            val hostT = IosLanTransport()
            val host = hostT.host(advert)
            val room = hostT.discover().first { rooms -> rooms.any { it.advert.matchId == advert.matchId } }
                .first { it.advert.matchId == advert.matchId }
            val accepted = async { host.incoming.first() }
            val client = IosLanTransport().connect(room)
            accepted.await().send("bye".encodeToByteArray())
            host.close()
            assertEquals(listOf("bye"), client.incoming.toList().map { it.decodeToString() })
            client.isOpen.first { !it }
        }
    }

    @Test
    fun connectToNothingFails() = runBlocking<Unit> {
        assertFailsWith<TransportException> {
            IosLanTransport().connect(DiscoveredRoom(advert, "127.0.0.1:1", TransportKind.LAN))
        }
    }
}
