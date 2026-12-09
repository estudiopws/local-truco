package com.localtruco.transport.lan

import com.localtruco.session.transport.Connection
import com.localtruco.session.transport.TransportException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.incrementAndFetch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A raw, ordered, bidirectional byte stream (a TCP socket). Platform-specific.
 */
internal interface ByteStream {
    /** Suspends until some bytes arrive. Returns null at end of stream. Throws on I/O error. */
    suspend fun read(): ByteArray?

    /** Writes all of [bytes] (atomically with respect to other writes). Throws on I/O error. */
    suspend fun write(bytes: ByteArray)

    /** Idempotent, non-blocking, callable from any thread. Unblocks a pending [read]. */
    fun close()
}

private val connectionCounter = AtomicInt(0)

internal fun nextConnectionId(prefix: String): String = "$prefix-${connectionCounter.incrementAndFetch()}"

/**
 * [Connection] over a [ByteStream] using [Framing]. A reader coroutine starts immediately and
 * buffers inbound messages, so nothing is lost before [incoming] is collected.
 *
 * [incoming] is a single-consumer flow: collect it from one place only.
 */
internal class FramedConnection(
    override val id: String,
    private val stream: ByteStream,
    private val maxMessageSize: Int = LanConstants.MAX_MESSAGE_SIZE,
    /** Called once after the connection has closed (for either reason). */
    private val onClosed: (FramedConnection) -> Unit = {},
) : Connection {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val inbox = Channel<ByteArray>(Channel.UNLIMITED)
    private val writeLock = Mutex()
    private val open = MutableStateFlow(true)
    private val closed = AtomicBoolean(false)

    override val incoming: Flow<ByteArray> = inbox.receiveAsFlow()
    override val isOpen: StateFlow<Boolean> = open.asStateFlow()

    init {
        scope.launch { readLoop() }
    }

    private suspend fun readLoop() {
        val decoder = FrameDecoder(maxMessageSize)
        try {
            while (true) {
                val chunk = stream.read() ?: break
                for (message in decoder.feed(chunk)) inbox.trySend(message)
            }
        } catch (e: CancellationException) {
            // Closed locally.
        } catch (e: Throwable) {
            // I/O error or framing violation: the connection is unusable.
        } finally {
            shutdown()
        }
    }

    override suspend fun send(message: ByteArray) {
        if (!open.value) throw TransportException("Connection $id is closed")
        val frame = try {
            Framing.encode(message, maxMessageSize)
        } catch (e: FramingException) {
            throw TransportException(e.message ?: "Message too large", e)
        }
        writeLock.withLock {
            if (!open.value) throw TransportException("Connection $id is closed")
            try {
                stream.write(frame)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                shutdown()
                throw TransportException("Send failed on connection $id: ${e.message}", e)
            }
        }
    }

    override suspend fun close() = shutdown()

    private fun shutdown() {
        if (!closed.compareAndSet(false, true)) return
        open.value = false
        stream.close()
        inbox.close()
        scope.cancel()
        onClosed(this)
    }

    override fun toString(): String = "FramedConnection($id, open=${open.value})"
}
