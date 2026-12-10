package com.localtruco.session

import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.TransportException
import com.localtruco.session.transport.Transport
import com.localtruco.engine.PlayerId
import com.localtruco.session.transport.InMemoryNetwork
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.assertEquals

typealias Handle = MatchHandle<FAction, FView, FEvent>

class Node(val name: String, val handle: Handle, val events: MutableList<SessionEvent<FEvent>>) {
    val id = PlayerId(name)
    val info = PlayerInfo(id, name)
    val s: SessionState<FView, FAction> get() = handle.state.value
    inline fun <reified T : SessionEvent<FEvent>> eventsOf(): List<T> = events.filterIsInstance<T>()
}

@OptIn(ExperimentalCoroutinesApi::class)
class Harness(val test: TestScope) {
    val net = InMemoryNetwork()
    val config = SessionConfig(
        heartbeatIntervalMs = 1_000,
        heartbeatTimeoutMs = 4_000,
        rejoinWindowMs = 60_000,
        rejoinExtensionMs = 60_000,
        clock = { test.testScheduler.currentTime },
    )
    val now get() = test.testScheduler.currentTime

    private fun collect(handle: Handle): MutableList<SessionEvent<FEvent>> {
        val list = mutableListOf<SessionEvent<FEvent>>()
        test.backgroundScope.launch(UnconfinedTestDispatcher(test.testScheduler)) {
            handle.events.collect { list += it }
        }
        return list
    }

    private val transports = mutableMapOf<String, BreakableTransport>()
    private fun transport(name: String) = transports.getOrPut(name) { BreakableTransport(net.transport(name)) }

    /**
     * What iOS does to an app whose phone gets locked: its connections drop, its listeners and its
     * Bonjour browser die, and it is unreachable until [unlock].
     */
    fun lock(name: String) {
        transport(name).breakDiscovery()
        net.closeListeners(name)
        net.kill(name)
    }

    fun unlock(name: String) = net.restore(name)

    fun host(name: String): Node {
        val me = PlayerInfo(PlayerId(name), name)
        val handle = DefaultMatchSessions.host(FakeGame, transport(name), me, "$name's room", test.backgroundScope, config)
        val node = Node(name, handle, collect(handle))
        settle()
        return node
    }

    suspend fun join(name: String, spectator: Boolean = false): Node {
        val transport = transport(name)
        val room = transport.discover().first { it.isNotEmpty() }.first()
        val me = PlayerInfo(PlayerId(name), name)
        val handle = DefaultMatchSessions.join(FakeGame, transport, room, me, spectator, test.backgroundScope, config)
        val node = Node(name, handle, collect(handle))
        settle()
        return node
    }

    fun settle(ms: Long = 10) = pass(ms)

    fun pass(ms: Long) {
        test.advanceTimeBy(ms)
        test.runCurrent()
    }

    /** Host [names[0]] plus joined players seated in order, match started. */
    suspend fun started(vararg names: String, sharing: Boolean = false): List<Node> {
        val host = host(names[0])
        if (names.size == 4) host.handle.setFormat("2v2")
        if (sharing) host.handle.setSharing(true)
        settle()
        val nodes = listOf(host) + names.drop(1).mapIndexed { i, n ->
            join(n).also {
                it.handle.takeSeat(i + 1)
                settle()
            }
        }
        host.handle.startMatch()
        settle()
        nodes.forEach { assertEquals(MatchPhase.PLAYING, it.s.phase, "${it.name} should be playing") }
        return nodes
    }

    suspend fun act(node: Node, action: FAction) {
        node.handle.sendAction(action)
        settle()
    }
}

/** Delegates to [inner]; [breakDiscovery] makes every discovery flow running now fail, like a torn-down browser. */
class BreakableTransport(private val inner: Transport) : Transport by inner {
    private val generation = MutableStateFlow(0)

    fun breakDiscovery() {
        generation.value++
    }

    override fun discover(): Flow<List<DiscoveredRoom>> = channelFlow {
        val gen = generation.value
        launch {
            generation.first { it != gen }
            close(TransportException("Bonjour browser failed"))
        }
        inner.discover().collect { send(it) }
    }
}
