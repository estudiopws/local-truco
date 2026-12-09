package com.localtruco.session

import com.localtruco.session.protocol.Heartbeat
import com.localtruco.session.protocol.HostClaimOrder
import com.localtruco.session.protocol.ProtocolCodec
import com.localtruco.session.protocol.TakeSeat
import com.localtruco.session.transport.InMemoryNetwork
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.TransportException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InMemoryTransportTest {
    private fun advert(host: String, version: Long = 0, rank: Int = 0) =
        RoomAdvert("m1", "Room", "fake", host, host, 1, 1, false, false, version, rank)

    @Test
    fun discoveryConnectAndOrderedDelivery() = runTest {
        val net = InMemoryNetwork()
        val host = net.transport("H")
        val client = net.transport("C")
        val endpoint = host.host(advert("H"))
        val room = client.discover().first { it.isNotEmpty() }.single()
        assertEquals("H", room.advert.hostPlayerId)

        val conn = client.connect(room)
        val server = endpoint.incoming.first()
        repeat(5) { conn.send(byteArrayOf(it.toByte())) }
        assertEquals(listOf(0, 1, 2, 3, 4), server.incoming.take(5).toList().map { it[0].toInt() })

        endpoint.updateAdvert(advert("H", version = 7))
        assertEquals(7, client.discover().first().single().advert.stateVersion)

        server.close()
        assertFalse(conn.isOpen.value)
        assertFailsWith<TransportException> { conn.send(byteArrayOf(1)) }
    }

    @Test
    fun killDropsConnectionsAndHidesRoomsUntilRestored() = runTest {
        val net = InMemoryNetwork()
        val endpoint = net.transport("H").host(advert("H"))
        val client = net.transport("C")
        val conn = client.connect(client.discover().first().single())
        endpoint.incoming.first()
        net.kill("H")
        assertFalse(conn.isOpen.value)
        assertTrue(client.discover().first().isEmpty())
        assertFailsWith<TransportException> { net.transport("H").host(advert("H")) }
        net.restore("H")
        assertEquals(1, client.discover().first().size)
        endpoint.close()
        assertTrue(client.discover().first().isEmpty())
    }

    @Test
    fun isolatedLinksStayOpenButCarryNothing() = runTest {
        val net = InMemoryNetwork()
        val endpoint = net.transport("H").host(advert("H"))
        val client = net.transport("C")
        val conn = client.connect(client.discover().first().single())
        val server = endpoint.incoming.first()
        net.isolate("C")
        conn.send(byteArrayOf(1))
        assertTrue(conn.isOpen.value)
        net.restore("C")
        conn.send(byteArrayOf(2))
        assertEquals(2, server.incoming.first()[0].toInt())
    }

    @Test
    fun envelopeRoundTripAndClaimOrder() {
        val env = ProtocolCodec.envelope(TakeSeat(3), "m1", "p1", 5, 9)
        assertEquals("seat", env.type)
        val back = ProtocolCodec.decode(ProtocolCodec.encode(env))!!
        assertEquals(TakeSeat(3), ProtocolCodec.message(back))
        assertEquals(9, back.stateVersion)
        val hb = ProtocolCodec.encode(ProtocolCodec.envelope(Heartbeat, "m1", "p1", 6, 9))
        assertEquals(Heartbeat, ProtocolCodec.message(ProtocolCodec.decode(hb)!!))
        assertTrue(hb.size < 120, "heartbeat is small: ${hb.size}")

        val sorted = listOf(advert("B", 5, 1), advert("A", 4, 0), advert("C", 5, 2), advert("D", 5, 1))
            .sortedWith(HostClaimOrder).map { it.hostPlayerId }
        assertEquals(listOf("B", "D", "C", "A"), sorted)
    }
}
