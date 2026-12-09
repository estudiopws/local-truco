@file:OptIn(ExperimentalForeignApi::class)

package com.localtruco.transport.lan

import com.localtruco.session.transport.Connection
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.HostEndpoint
import com.localtruco.session.transport.RoomAdvert
import com.localtruco.session.transport.Transport
import com.localtruco.session.transport.TransportException
import com.localtruco.session.transport.TransportKind
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import com.localtruco.transport.lan.nwshim.lt_nw_browser_set_state_handler
import com.localtruco.transport.lan.nwshim.lt_nw_connection_set_state_handler
import com.localtruco.transport.lan.nwshim.lt_nw_listener_set_state_handler
import com.localtruco.transport.lan.nwshim.lt_nw_receive
import com.localtruco.transport.lan.nwshim.lt_nw_send
import platform.Foundation.NSData
import platform.Foundation.NSLock
import platform.Network.nw_advertise_descriptor_create_bonjour_service
import platform.Network.nw_advertise_descriptor_set_txt_record
import platform.Network.nw_advertise_descriptor_t
import platform.Network.nw_browse_descriptor_create_bonjour_service
import platform.Network.nw_browse_descriptor_set_include_txt_record
import platform.Network.nw_browse_result_change_result_added
import platform.Network.nw_browse_result_change_result_removed
import platform.Network.nw_browse_result_change_txt_record_changed
import platform.Network.nw_browse_result_copy_endpoint
import platform.Network.nw_browse_result_copy_txt_record_object
import platform.Network.nw_browse_result_get_changes
import platform.Network.nw_browse_result_t
import platform.Network.nw_browser_cancel
import platform.Network.nw_browser_create
import platform.Network.nw_browser_set_browse_results_changed_handler
import platform.Network.nw_browser_set_queue
import platform.Network.nw_browser_start
import platform.Network.nw_browser_state_failed
import platform.Network.nw_browser_state_ready
import platform.Network.nw_connection_cancel
import platform.Network.nw_connection_create
import platform.Network.nw_connection_set_queue
import platform.Network.nw_connection_start
import platform.Network.nw_connection_state_cancelled
import platform.Network.nw_connection_state_failed
import platform.Network.nw_connection_state_ready
import platform.Network.nw_connection_state_waiting
import platform.Network.nw_connection_t
import platform.Network.nw_endpoint_create_bonjour_service
import platform.Network.nw_endpoint_create_host
import platform.Network.nw_endpoint_get_bonjour_service_domain
import platform.Network.nw_endpoint_get_bonjour_service_name
import platform.Network.nw_endpoint_get_bonjour_service_type
import platform.Network.nw_endpoint_t
import platform.Network.nw_listener_cancel
import platform.Network.nw_listener_create
import platform.Network.nw_listener_get_port
import platform.Network.nw_listener_set_advertise_descriptor
import platform.Network.nw_listener_set_new_connection_handler
import platform.Network.nw_listener_set_queue
import platform.Network.nw_listener_start
import platform.Network.nw_listener_state_cancelled
import platform.Network.nw_listener_state_failed
import platform.Network.nw_listener_state_ready
import platform.Network.nw_parameters_create
import platform.Network.nw_parameters_copy_default_protocol_stack
import platform.Network.nw_protocol_stack_set_transport_protocol
import platform.Network.nw_tcp_create_options
import platform.Network.nw_parameters_set_include_peer_to_peer
import platform.Network.nw_parameters_t
import platform.Network.nw_tcp_options_set_enable_keepalive
import platform.Network.nw_tcp_options_set_keepalive_count
import platform.Network.nw_tcp_options_set_keepalive_idle_time
import platform.Network.nw_tcp_options_set_keepalive_interval
import platform.Network.nw_tcp_options_set_no_delay
import platform.Network.nw_txt_record_access_bytes
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_queue_t
import platform.posix.memcpy

actual fun createLanTransport(): Transport = IosLanTransport()

/**
 * iOS LAN transport on Apple's Network.framework:
 * - host: `nw_listener` on an ephemeral TCP port, advertised as a Bonjour `_localtruco._tcp`
 *   service whose TXT record carries the [RoomAdvert] ([AdvertTxt]).
 * - discover: `nw_browser` with TXT records.
 * - connections: `nw_connection` (TCP, no-delay, keepalive) with [Framing].
 *
 * Every Network.framework object runs its callbacks on one private serial dispatch queue; the
 * callbacks only touch thread-safe primitives (channels, deferreds) or queue-confined state.
 * Peer-to-peer (AWDL) is enabled, so two Apple devices can also find each other without sharing a
 * Wi-Fi network.
 *
 * Requires `NSLocalNetworkUsageDescription` and `NSBonjourServices` (`_localtruco._tcp`) in
 * Info.plist.
 */
class IosLanTransport : Transport {
    override val kind: TransportKind = TransportKind.LAN

    private val queue: dispatch_queue_t = dispatch_queue_create("com.localtruco.transport.lan", null)

    override suspend fun host(advert: RoomAdvert): HostEndpoint {
        val listener = nw_listener_create(tcpParameters())
            ?: throw TransportException("Could not create a TCP listener")
        val ready = CompletableDeferred<Unit>()
        val accepted = Channel<Connection>(Channel.UNLIMITED)
        val live = LiveConnections()

        nw_listener_set_queue(listener, queue)
        nw_listener_set_advertise_descriptor(listener, advertiseDescriptor(advert))
        lt_nw_listener_set_state_handler(listener) { state, hasError, domain, code ->
            val error = NwError.of(hasError, domain, code)
            when (state.toUInt()) {
                nw_listener_state_ready -> ready.complete(Unit)
                nw_listener_state_failed -> {
                    ready.completeExceptionally(TransportException("Listener failed: ${describe(error)}"))
                    nw_listener_cancel(listener)
                }
                nw_listener_state_cancelled -> {
                    ready.completeExceptionally(TransportException("Listener cancelled"))
                    accepted.close()
                }
                else -> Unit // waiting: e.g. no network yet; the timeout below decides.
            }
        }
        nw_listener_set_new_connection_handler(listener) { nwConn ->
            if (nwConn == null) return@nw_listener_set_new_connection_handler
            val conn = wrap(nwConn) { live.remove(it) }
            live.add(conn)
            if (accepted.trySend(conn).isFailure) nw_connection_cancel(nwConn)
        }
        nw_listener_start(listener)

        try {
            withTimeout(LanConstants.CONNECT_TIMEOUT_MILLIS) { ready.await() }
        } catch (e: TimeoutCancellationException) {
            nw_listener_cancel(listener)
            throw TransportException("Listener did not become ready (local network unavailable?)", e)
        } catch (e: TransportException) {
            nw_listener_cancel(listener)
            throw e
        }

        return object : HostEndpoint {
            override val incoming: Flow<Connection> = accepted.receiveAsFlow()

            /** Network.framework allows replacing the advertise descriptor while running. */
            override suspend fun updateAdvert(advert: RoomAdvert) =
                nw_listener_set_advertise_descriptor(listener, advertiseDescriptor(advert))

            override suspend fun close() {
                nw_listener_set_advertise_descriptor(listener, null)
                nw_listener_cancel(listener)
                accepted.close()
                live.closeAll()
            }

            override fun toString() = "IosLanHost(port=${nw_listener_get_port(listener)})"
        }
    }

    override fun discover(): Flow<List<DiscoveredRoom>> = callbackFlow {
        val descriptor = nw_browse_descriptor_create_bonjour_service(LanConstants.SERVICE_TYPE, null)
        nw_browse_descriptor_set_include_txt_record(descriptor, true)
        val params = nw_parameters_create()
        nw_parameters_set_include_peer_to_peer(params, true)
        val browser = nw_browser_create(descriptor, params)
            ?: throw TransportException("Could not create a Bonjour browser")

        // Confined to `queue` (only touched from browser callbacks).
        val rooms = LinkedHashMap<String, DiscoveredRoom>()

        nw_browser_set_queue(browser, queue)
        nw_browser_set_browse_results_changed_handler(browser) { old, new, batchComplete ->
            val changes = nw_browse_result_get_changes(old, new)
            if (old != null && changes has nw_browse_result_change_result_removed) {
                serviceKey(old)?.let { rooms.remove(it) }
            }
            if (new != null &&
                (changes has nw_browse_result_change_result_added || changes has nw_browse_result_change_txt_record_changed)
            ) {
                val key = serviceKey(new)
                if (key != null) {
                    val room = roomFrom(new, key)
                    if (room != null) rooms[key] = room else rooms.remove(key)
                }
            }
            if (batchComplete) trySend(rooms.values.toList())
        }
        lt_nw_browser_set_state_handler(browser) { state, hasError, domain, code ->
            val error = NwError.of(hasError, domain, code)
            when (state.toUInt()) {
                nw_browser_state_ready -> trySend(rooms.values.toList())
                nw_browser_state_failed -> close(TransportException("Bonjour browser failed: ${describe(error)}"))
                else -> Unit // waiting (e.g. local network permission pending/denied): keep going.
            }
        }
        trySend(emptyList())
        nw_browser_start(browser)
        awaitClose { nw_browser_cancel(browser) }
    }.distinctUntilChanged()

    override suspend fun connect(room: DiscoveredRoom): Connection {
        val endpoint = endpointFor(room.address)
        val nwConn = nw_connection_create(endpoint, tcpParameters())
            ?: throw TransportException("Could not create a connection to ${room.address}")
        val ready = CompletableDeferred<Unit>()
        val conn = wrap(nwConn, onReady = ready) {}
        try {
            withTimeout(LanConstants.CONNECT_TIMEOUT_MILLIS) { ready.await() }
        } catch (e: TimeoutCancellationException) {
            conn.close()
            throw TransportException("Timed out connecting to ${room.address}", e)
        } catch (e: CancellationException) {
            conn.close()
            throw e
        } catch (e: Throwable) {
            conn.close()
            throw e as? TransportException ?: TransportException("Could not connect to ${room.address}", e)
        }
        return conn
    }

    /** Sets queue and state handler on [nwConn], starts it and wraps it as a framed connection. */
    private fun wrap(
        nwConn: nw_connection_t,
        onReady: CompletableDeferred<Unit>? = null,
        onClosed: (FramedConnection) -> Unit,
    ): FramedConnection {
        nw_connection_set_queue(nwConn, queue)
        lt_nw_connection_set_state_handler(nwConn) { state, hasError, domain, code ->
            val error = NwError.of(hasError, domain, code)
            when (state.toUInt()) {
                nw_connection_state_ready -> onReady?.complete(Unit)
                nw_connection_state_waiting -> {
                    // Before `ready` this means the peer is unreachable/refused; fail fast.
                    if (onReady != null && !onReady.isCompleted) {
                        onReady.completeExceptionally(TransportException("Connection waiting: ${describe(error)}"))
                        nw_connection_cancel(nwConn)
                    }
                }
                nw_connection_state_failed -> {
                    onReady?.completeExceptionally(TransportException("Connection failed: ${describe(error)}"))
                    nw_connection_cancel(nwConn)
                }
                nw_connection_state_cancelled ->
                    onReady?.completeExceptionally(TransportException("Connection cancelled"))
                else -> Unit
            }
        }
        nw_connection_start(nwConn)
        return FramedConnection(nextConnectionId("lan"), NwByteStream(nwConn), onClosed = onClosed)
    }

    /**
     * Plain TCP parameters. Built from a bare `nw_parameters_create()` plus a TCP transport in the
     * protocol stack rather than `nw_parameters_create_secure_tcp(NW_PARAMETERS_DISABLE_PROTOCOL, ...)`:
     * Kotlin/Native cannot convert those void-returning ObjC block constants (it aborts at runtime).
     */
    private fun tcpParameters(): nw_parameters_t {
        val params = nw_parameters_create() ?: throw TransportException("Could not create TCP parameters")
        val tcp = nw_tcp_create_options()
        nw_tcp_options_set_no_delay(tcp, true)
        nw_tcp_options_set_enable_keepalive(tcp, true)
        nw_tcp_options_set_keepalive_idle_time(tcp, 10u)
        nw_tcp_options_set_keepalive_interval(tcp, 2u)
        nw_tcp_options_set_keepalive_count(tcp, 3u)
        nw_protocol_stack_set_transport_protocol(nw_parameters_copy_default_protocol_stack(params), tcp)
        nw_parameters_set_include_peer_to_peer(params, true)
        return params
    }

    private fun advertiseDescriptor(advert: RoomAdvert): nw_advertise_descriptor_t {
        val descriptor = nw_advertise_descriptor_create_bonjour_service(
            AdvertTxt.instanceName(advert),
            LanConstants.SERVICE_TYPE,
            null,
        ) ?: throw TransportException("Could not create a Bonjour advertisement")
        val txt = TxtRecord.toBytes(AdvertTxt.encode(advert))
        txt.usePinned { nw_advertise_descriptor_set_txt_record(descriptor, it.addressOf(0), txt.size.toULong()) }
        return descriptor
    }
}

private infix fun ULong.has(flag: UInt): Boolean = (this and flag.toULong()) != 0uL

/** "name._localtruco._tcp.local." — the address format used for Bonjour rooms. */
private fun serviceKey(result: nw_browse_result_t): String? {
    val endpoint = nw_browse_result_copy_endpoint(result) ?: return null
    val name = nw_endpoint_get_bonjour_service_name(endpoint)?.toKString() ?: return null
    val type = nw_endpoint_get_bonjour_service_type(endpoint)?.toKString() ?: LanConstants.SERVICE_TYPE
    val domain = nw_endpoint_get_bonjour_service_domain(endpoint)?.toKString() ?: LanConstants.SERVICE_DOMAIN
    return "$name.${type.trimEnd('.')}.$domain"
}

private fun roomFrom(result: nw_browse_result_t, address: String): DiscoveredRoom? {
    val txtObject = nw_browse_result_copy_txt_record_object(result) ?: return null
    var bytes: ByteArray? = null
    nw_txt_record_access_bytes(txtObject) { ptr, len ->
        bytes = if (ptr == null || len == 0uL) ByteArray(0) else ptr.reinterpret<ByteVar>().readBytesCopy(len.toInt())
        true
    }
    val advert = AdvertTxt.decode(TxtRecord.parse(bytes ?: return null)) ?: return null
    return DiscoveredRoom(advert, address, TransportKind.LAN)
}

private fun endpointFor(address: String): nw_endpoint_t {
    val marker = ".${LanConstants.SERVICE_TYPE}."
    val idx = address.lastIndexOf(marker)
    val endpoint = if (idx > 0) {
        nw_endpoint_create_bonjour_service(
            address.substring(0, idx),
            LanConstants.SERVICE_TYPE,
            address.substring(idx + marker.length).ifEmpty { LanConstants.SERVICE_DOMAIN },
        )
    } else {
        // Plain "host:port" / "[v6]:port" (e.g. a JVM desktop host).
        val colon = address.lastIndexOf(':')
        if (colon <= 0) throw TransportException("Bad LAN address '$address'")
        val host = address.substring(0, colon).removePrefix("[").removeSuffix("]")
        val port = address.substring(colon + 1)
        if (port.toIntOrNull() == null) throw TransportException("Bad LAN address '$address'")
        nw_endpoint_create_host(host, port)
    }
    return endpoint ?: throw TransportException("Bad LAN address '$address'")
}

private class NwError(val domain: Int, val code: Int) {
    override fun toString() = "nw_error(domain=$domain, code=$code)"

    companion object {
        fun of(hasError: Boolean, domain: Int, code: Int): NwError? = if (hasError) NwError(domain, code) else null
    }
}

private fun describe(error: NwError?): String = error?.toString() ?: "unknown error"

private fun kotlinx.cinterop.CPointer<ByteVar>.readBytesCopy(count: Int): ByteArray {
    val out = ByteArray(count)
    if (count > 0) out.usePinned { memcpy(it.addressOf(0), this, count.toULong()) }
    return out
}

private class NwException(message: String) : Exception(message)

/** [ByteStream] over an `nw_connection_t` (TCP). */
private class NwByteStream(private val conn: nw_connection_t) : ByteStream {
    // Written in the receive completion before resuming, read by the single reader afterwards.
    private var eof = false
    private var pendingError: Throwable? = null

    override suspend fun read(): ByteArray? {
        pendingError?.let { throw it }
        if (eof) return null
        return suspendCancellableCoroutine { cont ->
            lt_nw_receive(conn, 64u * 1024u) { data, isComplete, hasError, domain, code ->
                val bytes = data?.toByteArray()?.takeIf { it.isNotEmpty() }
                if (hasError) pendingError = NwException("Receive failed: ${NwError(domain, code)}")
                if (isComplete) eof = true // TCP: the peer closed its side.
                when {
                    bytes != null -> cont.resume(bytes)
                    hasError -> cont.resumeWithException(pendingError!!)
                    isComplete -> cont.resume(null)
                    else -> cont.resume(ByteArray(0))
                }
            }
        }
    }

    override suspend fun write(bytes: ByteArray) {
        suspendCancellableCoroutine { cont ->
            val completion = { hasError: Boolean, domain: Int, code: Int ->
                if (!hasError) cont.resume(Unit)
                else cont.resumeWithException(NwException("Send failed: ${NwError(domain, code)}"))
            }
            // lt_nw_send copies the bytes before returning, so pinning only for the call is enough.
            if (bytes.isEmpty()) lt_nw_send(conn, null, 0u, completion)
            else bytes.usePinned { lt_nw_send(conn, it.addressOf(0), bytes.size.toULong(), completion) }
        }
    }

    override fun close() = nw_connection_cancel(conn)
}

private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

/** Thread-safe set of connections accepted by a host, so closing the host drops them all. */
private class LiveConnections {
    private val lock = NSLock()
    private val set = mutableSetOf<FramedConnection>()

    fun add(c: FramedConnection) = locked { set.add(c) }
    fun remove(c: FramedConnection) = locked { set.remove(c) }
    suspend fun closeAll() {
        val all = locked { set.toList().also { set.clear() } }
        all.forEach { it.close() }
    }

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}
