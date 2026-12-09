package com.localtruco.transport.lan

/** Thrown when a peer sends a frame that violates the framing rules (e.g. too large). */
class FramingException(message: String) : Exception(message)

/**
 * Length-prefixed framing: every message is a 4-byte big-endian unsigned length followed by
 * that many payload bytes. TCP is a byte stream, so this restores message boundaries.
 */
object Framing {
    const val HEADER_SIZE = 4

    fun encode(message: ByteArray, maxMessageSize: Int = LanConstants.MAX_MESSAGE_SIZE): ByteArray {
        if (message.size > maxMessageSize) {
            throw FramingException("Message of ${message.size} bytes exceeds the limit of $maxMessageSize")
        }
        val out = ByteArray(HEADER_SIZE + message.size)
        writeLength(out, message.size)
        message.copyInto(out, HEADER_SIZE)
        return out
    }

    internal fun writeLength(dst: ByteArray, length: Int) {
        dst[0] = (length ushr 24).toByte()
        dst[1] = (length ushr 16).toByte()
        dst[2] = (length ushr 8).toByte()
        dst[3] = length.toByte()
    }

    /** Reads the header as an unsigned 32-bit value (returned as Long so huge values are not negative). */
    internal fun readLength(src: ByteArray, offset: Int): Long =
        ((src[offset].toLong() and 0xFF) shl 24) or
            ((src[offset + 1].toLong() and 0xFF) shl 16) or
            ((src[offset + 2].toLong() and 0xFF) shl 8) or
            (src[offset + 3].toLong() and 0xFF)
}

/**
 * Incremental decoder: feed it arbitrary chunks of the byte stream, get back complete messages.
 * Not thread-safe; use one per connection from a single reader.
 */
class FrameDecoder(private val maxMessageSize: Int = LanConstants.MAX_MESSAGE_SIZE) {
    private var buffer = ByteArray(1024)
    private var length = 0

    /** Bytes received but not yet part of a complete message. */
    val bufferedBytes: Int get() = length

    /** @throws FramingException if a header announces a message larger than the limit. */
    fun feed(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size - offset): List<ByteArray> {
        require(offset >= 0 && count >= 0 && offset + count <= bytes.size) { "Bad range" }
        ensureCapacity(length + count)
        bytes.copyInto(buffer, length, offset, offset + count)
        length += count

        var out: MutableList<ByteArray>? = null
        var pos = 0
        while (length - pos >= Framing.HEADER_SIZE) {
            val size = Framing.readLength(buffer, pos)
            if (size > maxMessageSize) {
                throw FramingException("Incoming message of $size bytes exceeds the limit of $maxMessageSize")
            }
            val total = Framing.HEADER_SIZE + size.toInt()
            if (length - pos < total) break
            val message = buffer.copyOfRange(pos + Framing.HEADER_SIZE, pos + total)
            (out ?: mutableListOf<ByteArray>().also { out = it }).add(message)
            pos += total
        }
        if (pos > 0) {
            buffer.copyInto(buffer, 0, pos, length)
            length -= pos
        }
        return out ?: emptyList()
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= buffer.size) return
        var newSize = buffer.size
        while (newSize < needed) newSize *= 2
        buffer = buffer.copyOf(newSize)
    }
}
