package com.localtruco.transport.lan

import com.localtruco.session.transport.RoomAdvert
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Real mDNS on the host network. Opt-in (set LAN_MDNS_TEST=1) because it depends on the machine's
 * network and is slow. On macOS it also proves interop with mDNSResponder: while it runs,
 * `dns-sd -B _localtruco._tcp` lists the room, just as an iOS Simulator would.
 */
class JmdnsInteropTest {
    @Test
    fun advertiseDiscoverConnectOverRealMdns() = runBlocking<Unit> {
        if (System.getenv("LAN_MDNS_TEST") == null) return@runBlocking
        withTimeout(60_000) {
            val advert = RoomAdvert(
                matchId = "mdns-${Random.nextInt(0, Int.MAX_VALUE)}",
                roomName = "Mesa mDNS",
                gameId = "truco",
                hostPlayerId = "host",
                hostName = "Ana",
                protocolVersion = 1,
                openSeats = 1,
                inProgress = false,
                spectatorsAllowed = false,
            )
            val t = JvmLanTransport(listOf(JmdnsDiscovery()))
            val host = t.host(advert)
            try {
                val room = t.discover().first { rooms -> rooms.any { it.advert.matchId == advert.matchId } }
                    .first { it.advert.matchId == advert.matchId }
                assertEquals(advert, room.advert)
                val accepted = async { host.incoming.first() }
                val client = t.connect(room)
                client.send("hola".encodeToByteArray())
                assertEquals("hola", accepted.await().incoming.first().decodeToString())
                client.close()

                // Optional: also expect a room registered by another mDNS stack, e.g.
                // `dns-sd -R x _localtruco._tcp local 1 v=1 m=ext-room g=truco h=x pv=1`.
                System.getenv("LAN_MDNS_EXPECT_MATCH")?.let { expected ->
                    t.discover().first { rooms -> rooms.any { it.advert.matchId == expected } }
                }
            } finally {
                host.close()
            }
        }
    }
}
