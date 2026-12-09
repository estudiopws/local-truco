package com.localtruco.transport.lan

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FramingTest {
    @Test
    fun headerIsBigEndianLength() {
        val frame = Framing.encode(ByteArray(0x010203) { 7 })
        assertEquals(listOf<Byte>(0, 1, 2, 3), frame.take(4))
        assertEquals(4 + 0x010203, frame.size)
    }

    @Test
    fun roundTripsSeveralMessagesInOneChunk() {
        val messages = listOf("hola".encodeToByteArray(), ByteArray(0), ByteArray(5000) { it.toByte() })
        val stream = messages.map { Framing.encode(it) }.reduce { a, b -> a + b }
        val decoded = FrameDecoder().feed(stream)
        assertEquals(messages.size, decoded.size)
        messages.zip(decoded).forEach { (a, b) -> assertContentEquals(a, b) }
    }

    @Test
    fun reassemblesMessagesSplitAcrossChunksByteByByte() {
        val messages = (1..20).map { n -> ByteArray(n * 37) { (it * n).toByte() } }
        val stream = messages.map { Framing.encode(it) }.reduce { a, b -> a + b }
        val decoder = FrameDecoder()
        val decoded = mutableListOf<ByteArray>()
        for (b in stream) decoded += decoder.feed(byteArrayOf(b))
        assertEquals(messages.size, decoded.size)
        messages.zip(decoded).forEach { (a, b) -> assertContentEquals(a, b) }
        assertEquals(0, decoder.bufferedBytes)
    }

    @Test
    fun reassemblesWithIrregularChunks() {
        val messages = (0 until 50).map { n -> "message number $n".repeat(n % 7 + 1).encodeToByteArray() }
        val stream = messages.map { Framing.encode(it) }.reduce { a, b -> a + b }
        val decoder = FrameDecoder()
        val decoded = mutableListOf<ByteArray>()
        var pos = 0
        var step = 1
        while (pos < stream.size) {
            val n = minOf(step, stream.size - pos)
            decoded += decoder.feed(stream, pos, n)
            pos += n
            step = step * 3 % 97 + 1
        }
        messages.zip(decoded).forEach { (a, b) -> assertContentEquals(a, b) }
        assertEquals(messages.size, decoded.size)
    }

    @Test
    fun partialFrameIsBuffered() {
        val frame = Framing.encode("abc".encodeToByteArray())
        val decoder = FrameDecoder()
        assertTrue(decoder.feed(frame, 0, 5).isEmpty())
        assertEquals(5, decoder.bufferedBytes)
        assertContentEquals("abc".encodeToByteArray(), decoder.feed(frame, 5, 2).single())
    }

    @Test
    fun rejectsOversizedOutgoingMessage() {
        assertFailsWith<FramingException> { Framing.encode(ByteArray(11), maxMessageSize = 10) }
    }

    @Test
    fun rejectsOversizedIncomingHeader() {
        val decoder = FrameDecoder(maxMessageSize = 1024)
        assertFailsWith<FramingException> { decoder.feed(byteArrayOf(0, 0, 4, 1)) }
        // A header with the top bit set must not be read as a negative (small) length.
        assertFailsWith<FramingException> { FrameDecoder().feed(byteArrayOf(-1, -1, -1, -1)) }
    }
}
