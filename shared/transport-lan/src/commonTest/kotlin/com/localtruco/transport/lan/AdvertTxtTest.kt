package com.localtruco.transport.lan

import com.localtruco.session.transport.RoomAdvert
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdvertTxtTest {
    private val advert = RoomAdvert(
        matchId = "8c1f3c2a-61c4-4b0e-9a55-0d2b4b8f1e77",
        roomName = "Mesa de Ana",
        gameId = "truco",
        hostPlayerId = "p-1234",
        hostName = "Ana",
        protocolVersion = 3,
        openSeats = 2,
        inProgress = false,
        spectatorsAllowed = true,
        stateVersion = 9_000_000_000L,
        hostRank = 2,
    )

    @Test
    fun roundTrip() {
        assertEquals(advert, AdvertTxt.decode(AdvertTxt.encode(advert)))
        val flipped = advert.copy(inProgress = true, spectatorsAllowed = false, openSeats = 0, stateVersion = 0, hostRank = 0)
        assertEquals(flipped, AdvertTxt.decode(AdvertTxt.encode(flipped)))
    }

    @Test
    fun roundTripThroughTxtWireFormat() {
        val bytes = TxtRecord.toBytes(AdvertTxt.encode(advert))
        assertEquals(advert, AdvertTxt.decode(TxtRecord.parse(bytes)))
    }

    @Test
    fun roundTripThroughByteAttributes() {
        val attrs = AdvertTxt.encode(advert).mapValues { it.value.encodeToByteArray() }
        assertEquals(advert, AdvertTxt.decodeBytes(attrs))
    }

    @Test
    fun usesShortKeysAndEveryEntryFits() {
        val long = advert.copy(roomName = "ñ".repeat(400), hostName = "🂡".repeat(200))
        val txt = AdvertTxt.encode(long)
        for ((k, v) in txt) {
            assertTrue(k.length <= 2, "key $k")
            assertTrue("$k=$v".encodeToByteArray().size < 255, "entry $k too long")
        }
        val decoded = AdvertTxt.decode(TxtRecord.parse(TxtRecord.toBytes(txt)))!!
        assertTrue(long.roomName.startsWith(decoded.roomName) && decoded.roomName.isNotEmpty())
        // Truncation must not split a surrogate pair.
        assertEquals(0, decoded.hostName.length % 2)
        assertTrue(long.hostName.startsWith(decoded.hostName))
    }

    @Test
    fun rejectsIdentifiersThatDoNotFit() {
        assertFailsWith<IllegalArgumentException> { AdvertTxt.encode(advert.copy(matchId = "x".repeat(300))) }
    }

    @Test
    fun decodeRejectsForeignRecords() {
        assertNull(AdvertTxt.decode(emptyMap()))
        assertNull(AdvertTxt.decode(mapOf("m" to "abc", "g" to "truco", "h" to "p")))
        assertNull(AdvertTxt.decode(mapOf("m" to "abc", "g" to "truco", "h" to "p", "pv" to "x")))
    }

    @Test
    fun decodeIsCaseInsensitiveOnKeys() {
        val upper = AdvertTxt.encode(advert).mapKeys { it.key.uppercase() }
        assertEquals(advert, AdvertTxt.decode(upper))
    }

    @Test
    fun txtParserToleratesGarbage() {
        assertEquals(emptyMap(), TxtRecord.parse(byteArrayOf(0)))
        assertEquals(mapOf("a" to "1"), TxtRecord.parse(byteArrayOf(3, 'a'.code.toByte(), '='.code.toByte(), '1'.code.toByte(), 9, 1)))
        assertEquals(mapOf("flag" to ""), TxtRecord.parse(byteArrayOf(4) + "flag".encodeToByteArray()))
    }

    @Test
    fun instanceNameFitsDnsLabel() {
        val name = AdvertTxt.instanceName(advert.copy(matchId = "é".repeat(100)))
        assertTrue(name.encodeToByteArray().size <= 63)
        assertEquals("${advert.matchId}@${advert.hostPlayerId}", AdvertTxt.instanceName(advert))
    }
}
