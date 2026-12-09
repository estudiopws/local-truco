package com.localtruco.transport.lan

// Shared by jvmMain and androidMain (added to both as a source dir in build.gradle.kts).

import com.localtruco.session.transport.Connection
import com.localtruco.session.transport.TransportException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** [ByteStream] over a blocking java.net [Socket]. */
internal class SocketByteStream(private val socket: Socket) : ByteStream {
    private val input: InputStream = socket.getInputStream()
    private val output: OutputStream = socket.getOutputStream()
    private val buffer = ByteArray(16 * 1024)

    override suspend fun read(): ByteArray? = withContext(Dispatchers.IO) {
        val n = input.read(buffer)
        if (n < 0) null else buffer.copyOf(n)
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        output.write(bytes)
        output.flush()
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}

internal fun Socket.configureForGame(): Socket = apply {
    tcpNoDelay = true
    keepAlive = true
}

internal fun socketConnection(socket: Socket, onClosed: (FramedConnection) -> Unit = {}): FramedConnection =
    FramedConnection(nextConnectionId("lan"), SocketByteStream(socket.configureForGame()), onClosed = onClosed)

/** Parses "host:port" or "[v6]:port". */
internal fun parseHostPort(address: String): Pair<String, Int> {
    val idx = address.lastIndexOf(':')
    if (idx <= 0) throw TransportException("Bad LAN address '$address'")
    val host = address.substring(0, idx).removePrefix("[").removeSuffix("]")
    val port = address.substring(idx + 1).toIntOrNull()
        ?: throw TransportException("Bad LAN address '$address'")
    return host to port
}

internal fun formatHostPort(host: String, port: Int): String =
    if (host.contains(':')) "[$host]:$port" else "$host:$port"

internal suspend fun connectTcp(address: String): Connection {
    val (host, port) = parseHostPort(address)
    val socket = Socket()
    return try {
        runInterruptible(Dispatchers.IO) {
            socket.connect(InetSocketAddress(host, port), LanConstants.CONNECT_TIMEOUT_MILLIS.toInt())
        }
        socketConnection(socket)
    } catch (e: IOException) {
        try { socket.close() } catch (_: IOException) {}
        throw TransportException("Could not connect to $address: ${e.message}", e)
    }
}

/**
 * TCP server: accepts connections on an ephemeral port and exposes them as framed [Connection]s.
 * Closing it stops accepting and closes every connection it accepted.
 */
internal class TcpServer {
    private val serverSocket = ServerSocket(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accepted = Channel<Connection>(Channel.UNLIMITED)
    private val live = ConcurrentHashMap.newKeySet<FramedConnection>()

    val port: Int get() = serverSocket.localPort
    val incoming: Flow<Connection> = accepted.receiveAsFlow()

    init {
        scope.launch {
            while (isActive) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: SocketException) {
                    break // Server socket closed.
                } catch (_: IOException) {
                    continue
                }
                val conn = socketConnection(socket) { live.remove(it) }
                live.add(conn)
                if (accepted.trySend(conn).isFailure) conn.close()
            }
        }
    }

    suspend fun close() {
        try {
            serverSocket.close()
        } catch (_: IOException) {
        }
        accepted.close()
        scope.cancel()
        live.toList().forEach { it.close() }
    }
}
