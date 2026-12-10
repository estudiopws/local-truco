package com.localtruco.session

import com.localtruco.session.SessionEvent.ActionRejected
import com.localtruco.session.SessionEvent.HostChanged
import com.localtruco.session.SessionEvent.MatchAbandoned
import com.localtruco.session.SessionEvent.PlayerDisconnected
import com.localtruco.session.SessionEvent.PlayerRejoined
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionTest {

    private fun assertConverged(nodes: List<Node>) {
        val version = nodes.first().s.stateVersion
        val totals = nodes.first().s.view?.totals
        nodes.forEach {
            assertEquals(version, it.s.stateVersion, "${it.name} stateVersion")
            assertEquals(totals, it.s.view?.totals, "${it.name} totals")
            assertEquals(nodes.first().s.hostId, it.s.hostId, "${it.name} hostId")
        }
    }

    // ------------------------------------------------------------------ lobby

    @Test
    fun lobbySeatPickingFormatChangeAndStartRules() = runTest {
        val h = Harness(this)
        val a = h.host("A")
        assertEquals(MatchPhase.LOBBY, a.s.phase)
        assertEquals(Role.HOST, a.s.role)
        assertEquals(a.info, a.s.seats[0].player)
        assertFalse(a.s.canStart)

        val b = h.join("B")
        assertEquals(MatchPhase.LOBBY, b.s.phase)
        assertEquals(Role.PLAYER, b.s.role)
        assertTrue(b.s.seats.none { it.player == b.info })

        b.handle.takeSeat(0)
        h.settle()
        assertTrue(b.eventsOf<ActionRejected>().isNotEmpty())
        b.handle.takeSeat(1)
        h.settle()
        assertEquals(b.info, a.s.seats[1].player)
        assertEquals(1, b.s.seats[1].team)
        assertTrue(a.s.canStart)
        assertFalse(b.s.canStart)

        b.handle.startMatch()
        h.settle()
        assertEquals(MatchPhase.LOBBY, a.s.phase)
        assertTrue(b.eventsOf<ActionRejected>().size >= 2)

        a.handle.setFormat("2v2")
        h.settle()
        assertEquals(4, b.s.seats.size)
        assertEquals("2v2", b.s.format.id)
        assertFalse(a.s.canStart)
        b.handle.takeSeat(3)
        h.settle()
        assertEquals(b.info, a.s.seats[3].player)
        assertNull(a.s.seats[1].player)

        // Shrinking unseats overflow players, who stay in the lobby.
        a.handle.setFormat("1v1")
        h.settle()
        assertEquals(2, b.s.seats.size)
        assertTrue(b.s.seats.none { it.player == b.info })
        assertEquals(MatchPhase.LOBBY, b.s.phase)

        a.handle.setOption("target", "7")
        h.settle()
        assertTrue(a.eventsOf<ActionRejected>().isNotEmpty())
        a.handle.setOption("target", "5")
        h.settle()
        assertEquals("5", b.s.options.values["target"])

        a.handle.startMatch()
        h.settle()
        assertEquals(MatchPhase.LOBBY, a.s.phase)

        // A third player waits unseated; with sharing off they are dropped at start.
        val c = h.join("C")
        b.handle.takeSeat(1)
        h.settle()
        a.handle.startMatch()
        h.settle()
        assertEquals(MatchPhase.PLAYING, a.s.phase)
        assertEquals(MatchPhase.PLAYING, b.s.phase)
        assertEquals(MatchPhase.CLOSED, c.s.phase)
        assertTrue(a.s.legalActions.isNotEmpty())
        assertTrue(b.s.legalActions.isEmpty())
        assertEquals(1, b.s.view!!.secrets.size, "own secret only")
    }

    // ------------------------------------------------------------------ actions

    @Test
    fun actionValidationRejectionAndConvergence() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")

        h.act(b, FAction.Add(1))
        assertEquals(1, b.eventsOf<ActionRejected>().size, "out of turn")
        val v0 = a.s.stateVersion

        h.act(a, FAction.Add(2))
        assertConverged(listOf(a, b, c, d))
        assertEquals(v0 + 1, d.s.stateVersion)
        assertEquals(listOf(2, 0), d.s.view!!.totals)
        assertTrue(d.events.any { it is SessionEvent.Game && it.event.text == "A+2" })

        h.act(b, FAction.Call)
        assertEquals(setOf(FAction.Respond(true), FAction.Respond(false)), a.s.legalActions.toSet())
        assertTrue(d.s.legalActions.isEmpty(), "partner of the caller can't answer")
        h.act(d, FAction.Respond(true))
        assertEquals(1, d.eventsOf<ActionRejected>().size)
        h.act(c, FAction.Respond(false))
        assertConverged(listOf(a, b, c, d))
        assertEquals(listOf(2, 2), a.s.view!!.totals)
    }

    @Test
    fun matchFinishes() = runTest {
        val h = Harness(this)
        val (a, b) = h.started("A", "B")
        repeat(3) {
            h.act(a, FAction.Add(3))
            h.act(b, FAction.Add(1))
        }
        h.act(a, FAction.Add(3))
        assertEquals(MatchPhase.FINISHED, a.s.phase)
        assertEquals(MatchPhase.FINISHED, b.s.phase)
        assertTrue(b.s.legalActions.isEmpty())
    }

    // ------------------------------------------------------------------ heartbeats & pause

    @Test
    fun heartbeatDetectsSilentDrop() = runTest {
        val h = Harness(this)
        val (a, b) = h.started("A", "B")
        h.net.isolate("B")
        h.pass(2_000)
        assertTrue(a.s.disconnected.isEmpty(), "not yet")
        h.pass(3_100)
        assertEquals(listOf(b.info), a.s.disconnected.map { it.player })
        assertEquals(listOf(b.info), a.eventsOf<PlayerDisconnected>().map { it.player })
        assertFalse(a.s.seats[1].connected)
        assertEquals(MatchPhase.MIGRATING_HOST, b.s.phase)
    }

    @Test
    fun pausesOnlyWhenTheAwaitedPlayerIsGone() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        h.net.kill("D")
        h.settle()
        assertEquals(listOf(d.info), a.s.disconnected.map { it.player })
        assertEquals(MatchPhase.PLAYING, a.s.phase)
        h.act(a, FAction.Add(1))
        h.act(b, FAction.Add(1))
        assertEquals(MatchPhase.PLAYING, c.s.phase)
        h.act(c, FAction.Add(1))
        // D's turn now.
        assertEquals(MatchPhase.PAUSED, a.s.phase)
        assertEquals(MatchPhase.PAUSED, b.s.phase)
        assertEquals(listOf(d.info), b.s.waitingFor)
    }

    @Test
    fun pausesOnCallOnlyWhenEveryPossibleResponderIsGone() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        h.net.kill("B")
        h.settle()
        h.act(a, FAction.Call)
        assertEquals(MatchPhase.PLAYING, a.s.phase, "D can still answer")
        h.net.kill("D")
        h.settle()
        assertEquals(MatchPhase.PAUSED, a.s.phase)
        assertEquals(setOf(b.info, d.info), c.s.waitingFor.toSet())
    }

    // ------------------------------------------------------------------ rejoin window

    @Test
    fun rejoinWithinWindow() = runTest {
        val h = Harness(this)
        val (a, b) = h.started("A", "B")
        h.act(a, FAction.Add(2))
        val t0 = h.now
        h.net.kill("B")
        h.settle()
        assertEquals(MatchPhase.PAUSED, a.s.phase)
        assertEquals(t0 + h.config.rejoinWindowMs, a.s.disconnected.single().rejoinDeadlineMs, 10)
        h.pass(20_000)
        h.net.restore("B")
        h.pass(2_000)
        assertEquals(MatchPhase.PLAYING, b.s.phase)
        assertEquals(MatchPhase.PLAYING, a.s.phase)
        assertTrue(a.s.disconnected.isEmpty())
        assertEquals(listOf(b.info), a.eventsOf<PlayerRejoined>().map { it.player })
        assertEquals(Role.HOST, a.s.role)
        assertEquals(a.id, b.s.hostId)
        h.act(b, FAction.Add(1))
        assertConverged(listOf(a, b))
        assertEquals(listOf(2, 1), a.s.view!!.totals)
    }

    @Test
    fun hostCanExtendTheRejoinWindow() = runTest {
        val h = Harness(this)
        val (a, b, c, _) = h.started("A", "B", "C", "D")
        val t0 = h.now
        h.net.kill("B")
        h.pass(30_000)
        c.handle.extendRejoinWindow(b.id)
        h.settle()
        assertTrue(c.eventsOf<ActionRejected>().isNotEmpty(), "only the host can extend")
        a.handle.extendRejoinWindow(b.id)
        h.settle()
        a.handle.extendRejoinWindow(b.id)
        h.settle()
        assertEquals(t0 + 60_000L * 3, c.s.disconnected.single().rejoinDeadlineMs, 10)
        h.pass(100_000)
        assertEquals(MatchPhase.PLAYING, a.s.phase)
        h.pass(80_000)
        assertEquals(MatchPhase.ABANDONED, a.s.phase)
        assertEquals(MatchPhase.ABANDONED, c.s.phase)
        assertEquals(1, c.eventsOf<MatchAbandoned>().size)
    }

    private fun assertEquals(expected: Long, actual: Long, tolerance: Long) =
        assertTrue(kotlin.math.abs(expected - actual) <= tolerance, "expected $expected ± $tolerance but was $actual")

    @Test
    fun matchIsAbandonedWhenTheWindowExpires() = runTest {
        val h = Harness(this)
        val (a, _, c, _) = h.started("A", "B", "C", "D")
        h.net.kill("B")
        h.pass(59_000)
        assertEquals(MatchPhase.PLAYING, a.s.phase)
        h.pass(2_000)
        assertEquals(MatchPhase.ABANDONED, a.s.phase)
        assertEquals(MatchPhase.ABANDONED, c.s.phase)
        assertEquals(1, a.eventsOf<MatchAbandoned>().size)
        assertEquals(1, c.eventsOf<MatchAbandoned>().size)
        h.net.restore("B")
        h.pass(5_000)
        assertEquals(MatchPhase.ABANDONED, c.s.phase, "no host migration after abandonment")
    }

    @Test
    fun hostPhoneLockedThenUnlockedFindsTheMatchAgain() = runTest {
        val h = Harness(this)
        val (a, b) = h.started("A", "B")
        h.act(a, FAction.Add(2))
        h.lock("A") // A's app is suspended: sockets, listener and browser are gone.
        h.pass(30_000)
        assertEquals(Role.HOST, b.s.role, "B took over")
        assertEquals(listOf(a.info), b.s.disconnected.map { it.player })
        h.unlock("A")
        h.pass(15_000)
        assertTrue(b.s.disconnected.isEmpty(), "B sees A back")
        assertTrue(a.s.disconnected.isEmpty(), "A sees B back")
        assertEquals(listOf(a.info), b.eventsOf<PlayerRejoined>().map { it.player })
        assertEquals(MatchPhase.PLAYING, a.s.phase)
        h.act(a, FAction.Add(1))
        assertConverged(listOf(a, b))
    }

    @Test
    fun guestPhoneLockedThenUnlockedRejoinsTheSameHost() = runTest {
        val h = Harness(this)
        val (a, b) = h.started("A", "B")
        h.lock("B")
        h.pass(30_000)
        assertEquals(listOf(b.info), a.s.disconnected.map { it.player })
        h.unlock("B")
        h.pass(15_000)
        assertTrue(a.s.disconnected.isEmpty())
        assertEquals(listOf(b.info), a.eventsOf<PlayerRejoined>().map { it.player })
        assertEquals(a.id, b.s.hostId)
        assertConverged(listOf(a, b))
    }

    // ------------------------------------------------------------------ host migration

    @Test
    fun hostFailoverToFirstSuccessorPreservesState() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        h.act(a, FAction.Add(3))
        h.act(b, FAction.Add(2))
        val version = c.s.stateVersion
        h.net.kill("A")
        h.settle()
        assertEquals(Role.HOST, b.s.role)
        h.pass(3_000)
        for (n in listOf(b, c, d)) {
            assertEquals(b.id, n.s.hostId, n.name)
            assertEquals(MatchPhase.PLAYING, n.s.phase, n.name)
            assertEquals(listOf(3, 2), n.s.view!!.totals, n.name)
            assertEquals(version + 1, n.s.stateVersion, n.name)
            assertEquals(listOf(a.info), n.s.disconnected.map { it.player }, n.name)
        }
        assertEquals(listOf(b.info), c.eventsOf<HostChanged>().map { it.newHost })
        assertEquals(listOf(b.info), d.eventsOf<HostChanged>().map { it.newHost })
        assertEquals(listOf(a.info), c.eventsOf<PlayerDisconnected>().map { it.player })
        assertTrue(c.s.seats[0].connected.not())
        h.act(c, FAction.Add(1))
        assertConverged(listOf(b, c, d))
        assertEquals(listOf(4, 2), d.s.view!!.totals)
        // A's turn next: paused while the old host is away.
        h.act(d, FAction.Add(1))
        assertEquals(MatchPhase.PAUSED, b.s.phase)
    }

    @Test
    fun cascadingFailoverWhenTheSuccessorIsAlsoGone() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        h.act(a, FAction.Add(1))
        h.act(b, FAction.Add(1))
        h.net.kill("A")
        h.net.kill("B")
        h.settle()
        assertEquals(MatchPhase.MIGRATING_HOST, c.s.phase)
        h.pass(6_000)
        assertEquals(Role.HOST, c.s.role)
        assertEquals(c.id, d.s.hostId)
        assertEquals(MatchPhase.PLAYING, d.s.phase)
        assertTrue(a.info in c.s.disconnected.map { it.player })
        h.pass(h.config.migrationGraceMs + 1_000)
        assertEquals(setOf(a.info, b.info), d.s.disconnected.map { it.player }.toSet())
        h.act(c, FAction.Add(1))
        assertConverged(listOf(c, d))
        assertEquals(listOf(2, 1), d.s.view!!.totals)
    }

    @Test
    fun oldHostRejoinsAsPlayer() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        h.act(a, FAction.Add(1))
        h.act(b, FAction.Add(1))
        h.net.kill("A")
        h.pass(3_000)
        h.act(c, FAction.Add(1))
        h.net.restore("A")
        h.pass(3_000)
        assertEquals(Role.PLAYER, a.s.role)
        assertEquals(b.id, a.s.hostId)
        assertEquals(MatchPhase.PLAYING, a.s.phase)
        assertTrue(b.s.disconnected.isEmpty())
        assertEquals(listOf(a.info), d.eventsOf<PlayerRejoined>().map { it.player })
        assertEquals(listOf(b.info), a.eventsOf<HostChanged>().map { it.newHost })
        assertConverged(listOf(a, b, c, d))
        h.act(d, FAction.Add(1))
        h.act(a, FAction.Add(2))
        assertConverged(listOf(a, b, c, d))
        assertEquals(listOf(4, 2), b.s.view!!.totals)
    }

    @Test
    fun higherStateVersionWinsAfterSplitBrain() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        h.act(a, FAction.Add(1))
        h.act(b, FAction.Add(1))
        // A silently goes out of range; it keeps believing it is the host.
        h.net.isolate("A")
        h.pass(6_000)
        assertEquals(Role.HOST, a.s.role)
        assertEquals(Role.HOST, b.s.role)
        h.act(c, FAction.Add(3))
        h.net.restore("A")
        h.pass(3_000)
        assertEquals(Role.PLAYER, a.s.role)
        assertEquals(Role.HOST, b.s.role)
        assertConverged(listOf(a, b, c, d))
        assertEquals(listOf(4, 1), a.s.view!!.totals)
    }

    @Test
    fun equalStateVersionTieBrokenBySuccessorRank() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        val v = a.s.stateVersion
        h.net.isolate("A")
        h.act(a, FAction.Add(3)) // only A sees this: v + 1
        h.pass(6_000)
        assertEquals(Role.HOST, b.s.role) // B promoted: also v + 1
        assertEquals(v + 1, a.s.stateVersion)
        assertEquals(v + 1, b.s.stateVersion)
        h.net.restore("A")
        h.pass(4_000)
        // Same version: rank 0 (original host) beats rank 1 (first successor).
        assertEquals(Role.HOST, a.s.role)
        assertEquals(Role.PLAYER, b.s.role)
        assertConverged(listOf(a, b, c, d))
        assertEquals(listOf(3, 0), c.s.view!!.totals)
        assertTrue(a.s.disconnected.isEmpty())
        h.act(b, FAction.Add(1))
        assertConverged(listOf(a, b, c, d))
    }

    @Test
    fun newHostAdoptsNewerSnapshotFromAClient() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D")
        val v = a.s.stateVersion
        h.net.isolate("B") // B misses the next two updates
        h.act(a, FAction.Call)
        h.act(d, FAction.Respond(true))
        assertEquals(v + 2, c.s.stateVersion)
        assertEquals(v, b.s.stateVersion)
        h.net.kill("A")
        h.net.restore("B")
        h.pass(8_000)
        assertEquals(Role.HOST, b.s.role)
        assertConverged(listOf(b, c, d))
        assertEquals(v + 3, b.s.stateVersion)
        assertEquals(listOf(1, 0), b.s.view!!.totals)
        assertEquals(1, b.s.view!!.turn)
        assertTrue(b.s.legalActions.isNotEmpty())
    }

    // ------------------------------------------------------------------ spectators

    @Test
    fun spectatorsJoinMidMatchSeeEverythingAndCannotAct() = runTest {
        val h = Harness(this)
        val (a, b) = h.started("A", "B")
        h.act(a, FAction.Add(1))

        val refused = h.join("S0", spectator = true)
        assertEquals(MatchPhase.CLOSED, refused.s.phase, "sharing is off")

        a.handle.setSharing(true)
        h.settle()
        val s = h.join("S", spectator = true)
        assertEquals(Role.SPECTATOR, s.s.role)
        assertEquals(MatchPhase.PLAYING, s.s.phase)
        assertEquals(2, s.s.view!!.secrets.size, "spectators see every hand")
        assertEquals(listOf(1, 0), s.s.view!!.totals)
        assertEquals(listOf(s.info), b.s.spectators)
        assertTrue(s.s.legalActions.isEmpty())
        assertTrue(s.s.seats.none { it.player == s.info })

        h.act(s, FAction.Add(1))
        assertTrue(s.eventsOf<ActionRejected>().isNotEmpty())
        s.handle.takeSeat(0)
        h.settle()
        assertEquals(listOf(1, 0), a.s.view!!.totals)

        // Spectator dropping never pauses the game nor counts as a player drop.
        h.net.kill("S")
        h.settle()
        assertTrue(a.s.spectators.isEmpty())
        assertTrue(a.s.disconnected.isEmpty())
        assertTrue(a.eventsOf<PlayerDisconnected>().isEmpty())
        h.act(b, FAction.Add(2))
        assertEquals(MatchPhase.PLAYING, a.s.phase)

        val s2 = h.join("S2", spectator = true)
        assertEquals(MatchPhase.PLAYING, s2.s.phase)
        a.handle.setSharing(false)
        h.settle()
        assertEquals(MatchPhase.CLOSED, s2.s.phase)
        assertTrue(a.s.spectators.isEmpty())
        assertFalse(b.s.sharingEnabled)
    }

    @Test
    fun sharingSurvivesHostMigrationAndSpectatorsFollow() = runTest {
        val h = Harness(this)
        val (a, b, c, d) = h.started("A", "B", "C", "D", sharing = true)
        val s = h.join("S", spectator = true)
        h.act(a, FAction.Add(1))
        h.act(b, FAction.Add(1))
        h.net.kill("A")
        h.pass(6_000)
        assertEquals(Role.HOST, b.s.role)
        assertTrue(b.s.sharingEnabled)
        assertEquals(b.id, s.s.hostId)
        assertEquals(Role.SPECTATOR, s.s.role)
        assertEquals(MatchPhase.PLAYING, s.s.phase)
        assertEquals(listOf(s.info), d.s.spectators)
        h.act(c, FAction.Add(2))
        assertEquals(listOf(3, 1), s.s.view!!.totals)
        assertEquals(4, s.s.view!!.secrets.size)
    }

    @Test
    fun spectatorsAreNeverPromoted() = runTest {
        val h = Harness(this)
        val (a, b) = h.started("A", "B", sharing = true)
        val s = h.join("S", spectator = true)
        h.net.kill("A")
        h.pass(1_000)
        assertEquals(Role.HOST, b.s.role)
        assertEquals(Role.SPECTATOR, s.s.role)
        assertEquals(b.id, s.s.hostId)
        h.net.kill("B")
        h.pass(20_000)
        assertEquals(Role.SPECTATOR, s.s.role)
        assertEquals(MatchPhase.MIGRATING_HOST, s.s.phase)
        h.pass(h.config.rejoinWindowMs)
        assertEquals(MatchPhase.CLOSED, s.s.phase)
    }

    // ------------------------------------------------------------------ leaving

    @Test
    fun leavingInLobbyFreesTheSeatAndMidMatchAbandons() = runTest {
        val h = Harness(this)
        val a = h.host("A")
        val b = h.join("B")
        b.handle.takeSeat(1)
        h.settle()
        b.handle.leave()
        h.settle()
        assertEquals(MatchPhase.CLOSED, b.s.phase)
        assertNull(a.s.seats[1].player)
        val c = h.join("C")
        c.handle.takeSeat(1)
        h.settle()
        a.handle.startMatch()
        h.settle()
        c.handle.leave()
        h.settle()
        assertEquals(MatchPhase.ABANDONED, a.s.phase)
        assertEquals(MatchPhase.CLOSED, c.s.phase)
    }
}
