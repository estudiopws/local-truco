package com.localtruco.games.truco

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnvidoTest {
    // Seat 0 (mano): envido 33. Seat 1: envido 27.
    private fun base(target: Int = 30) = newGame(flor = false, target = target).rig("7o 6o 4e", "7c 12c 5b")

    @Test
    fun ladderValues() {
        val f = 9
        assertEquals(2, Envido.acceptedValue(listOf(Canto.ENVIDO), f))
        assertEquals(4, Envido.acceptedValue(listOf(Canto.ENVIDO, Canto.ENVIDO), f))
        assertEquals(5, Envido.acceptedValue(listOf(Canto.ENVIDO, Canto.REAL_ENVIDO), f))
        assertEquals(3, Envido.acceptedValue(listOf(Canto.REAL_ENVIDO), f))
        assertEquals(9, Envido.acceptedValue(listOf(Canto.ENVIDO, Canto.FALTA_ENVIDO), f))
        assertEquals(1, Envido.refusedValue(listOf(Canto.ENVIDO), f))
        assertEquals(1, Envido.refusedValue(listOf(Canto.FALTA_ENVIDO), f))
        assertEquals(2, Envido.refusedValue(listOf(Canto.ENVIDO, Canto.ENVIDO), f))
        assertEquals(5, Envido.refusedValue(listOf(Canto.ENVIDO, Canto.REAL_ENVIDO, Canto.REAL_ENVIDO), f))
        assertEquals(7, Envido.refusedValue(listOf(Canto.ENVIDO, Canto.ENVIDO, Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO), f))
    }

    @Test
    fun raiseLadder() {
        assertEquals(listOf(Canto.ENVIDO, Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO), Envido.nextEnvidoCalls(listOf(Canto.ENVIDO)))
        assertEquals(listOf(Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO), Envido.nextEnvidoCalls(listOf(Canto.ENVIDO, Canto.ENVIDO)))
        assertEquals(listOf(Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO), Envido.nextEnvidoCalls(listOf(Canto.REAL_ENVIDO)))
        assertEquals(listOf(Canto.FALTA_ENVIDO), Envido.nextEnvidoCalls(listOf(Canto.REAL_ENVIDO, Canto.REAL_ENVIDO)))
        assertEquals(emptyList(), Envido.nextEnvidoCalls(listOf(Canto.FALTA_ENVIDO)))
    }

    @Test
    fun envidoQuieroShowdown() {
        val st = base().cantar(0, Canto.ENVIDO).step(1, Q)
        val resolved = st.events.filterIsInstance<TrucoEvent.EnvidoResolved>().single()
        assertEquals(listOf(EnvidoDeclaration(pid(0), 33), EnvidoDeclaration(pid(1), 27)), resolved.declarations)
        assertEquals(0, resolved.winnerTeam)
        assertEquals(2, resolved.points)
        assertEquals(listOf(2, 0), st.state.teamScores)
        assertNull(st.state.hand.pending)
        assertEquals(0, st.state.hand.turn) // play resumes with the turn player
        assertTrue(TrucoGame.viewFor(st.state, pid(0)).envidoClosed)
        assertTrue(st.state.legal(0).none { it is TrucoAction.Cantar && it.canto in Envido.ENVIDO_FAMILY })
    }

    @Test
    fun envidoNoQuieroScoresOne() {
        val st = base().cantar(0, Canto.ENVIDO).step(1, NQ)
        assertEquals(listOf(1, 0), st.state.teamScores)
        assertEquals(false, st.events.filterIsInstance<TrucoEvent.EnvidoResolved>().single().accepted)
    }

    @Test
    fun envidoRealRealNoQuieroIsFive() {
        val s = base().cantar(0, Canto.ENVIDO).cantar(1, Canto.REAL_ENVIDO).cantar(0, Canto.REAL_ENVIDO)
        assertEquals(listOf(5, 0), s.act(1, NQ).teamScores)
    }

    @Test
    fun envidoEnvidoQuieroIsFour() {
        val s = base().cantar(0, Canto.ENVIDO).cantar(1, Canto.ENVIDO).act(0, Q)
        assertEquals(listOf(4, 0), s.teamScores) // seat 0 has the better envido
    }

    @Test
    fun envidoRealQuieroIsFiveTiesGoToMano() {
        // Equal envido: 27 each; seat 0 is mano and wins the tie.
        val s = newGame(flor = false).rig("7o 12o 4e", "7c 12c 5b").cantar(0, Canto.ENVIDO).cantar(1, Canto.REAL_ENVIDO).act(0, Q)
        assertEquals(listOf(5, 0), s.teamScores)
    }

    @Test
    fun faltaEnvidoIsPointsLeaderNeeds() {
        val s = base().withScores(10, 22).cantar(0, Canto.FALTA_ENVIDO)
        val st = s.step(1, Q)
        assertEquals(8, st.events.filterIsInstance<TrucoEvent.EnvidoResolved>().single().points)
        assertEquals(listOf(18, 22), st.state.teamScores)
        assertNull(st.state.winnerTeam)
    }

    @Test
    fun faltaEnvidoRefusedAfterEnvidoGivesTwo() {
        val s = base().withScores(3, 3).cantar(0, Canto.ENVIDO).cantar(1, Canto.FALTA_ENVIDO).act(0, NQ)
        assertEquals(listOf(3, 5), s.teamScores)
        assertTrue(s.legal(1).isEmpty())
    }

    @Test
    fun faltaHasNoRaises() {
        val s = base().cantar(0, Canto.FALTA_ENVIDO)
        assertEquals(setOf(Q, NQ), s.legal(1).toSet())
    }

    @Test
    fun envidoOnlyBeforeOwnFirstCardInTrickOne() {
        val s = base().play(0, "4e")
        assertTrue(s.legal(1).contains(cantar(Canto.ENVIDO))) // pie has not played yet
        val s2 = s.play(1, "5b") // trick 1 over
        assertTrue(s2.legal(1).none { it is TrucoAction.Cantar && it.canto in Envido.ENVIDO_FAMILY })
        assertEquals(1, s2.hand.turn)
    }

    @Test
    fun manoCannotOpenEnvidoAfterPlaying2v2() {
        // 2v2: seat 0 played; on seat 0's partner turn etc. Seat 0 can never call again in trick 1 (not their turn),
        // but responders who already played cannot open envido in response to truco either.
        var s = newGame(4, flor = false).rig("4o 5o 6o", "4b 5b 6b", "4c 5c 6c", "7o 7c 10e")
        s = s.play(0, "4o").play(1, "4b").play(2, "4c").cantar(3, Canto.TRUCO)
        // Seat 0 and 2 (team 0) respond. Both already played: no envido allowed.
        assertTrue(s.legal(0).none { it is TrucoAction.Cantar && it.canto in Envido.ENVIDO_FAMILY })
        assertTrue(s.legal(2).none { it is TrucoAction.Cantar && it.canto in Envido.ENVIDO_FAMILY })
    }

    @Test
    fun envidoClosedAfterTrucoAccepted() {
        val s = base().cantar(0, Canto.TRUCO).act(1, Q)
        assertTrue(s.legal(0).none { it is TrucoAction.Cantar && it.canto in Envido.ENVIDO_FAMILY })
    }

    @Test
    fun envidoEstaPrimero() {
        var s = base().cantar(0, Canto.TRUCO)
        assertTrue(s.legal(1).contains(cantar(Canto.ENVIDO)))
        s = s.cantar(1, Canto.ENVIDO)
        assertEquals(Canto.ENVIDO, s.hand.pending?.canto)
        assertEquals(0, s.hand.pending!!.respondingTeam)
        assertEquals(Canto.TRUCO, s.hand.suspendedTruco!!.canto)
        s = s.act(0, Q)
        assertEquals(listOf(2, 0), s.teamScores)
        // The truco is pending again and must be answered by seat 1.
        assertEquals(Canto.TRUCO, s.hand.pending!!.canto)
        assertEquals(setOf(pid(1)), TrucoGame.awaitingPlayers(s))
        assertEquals(setOf(Q, NQ, cantar(Canto.RETRUCO)), s.legal(1).toSet())
        assertTrue(s.legal(0).isEmpty())
        val st = s.step(1, NQ)
        assertTrue(st.events.contains(TrucoEvent.HandWon(0, 1, "noQuiero")))
        assertEquals(listOf(3, 0), st.state.teamScores)
    }

    @Test
    fun envidoCannotAnswerRetruco() {
        val s = base().cantar(0, Canto.TRUCO).cantar(1, Canto.RETRUCO)
        assertTrue(s.legal(0).none { it is TrucoAction.Cantar && it.canto in Envido.ENVIDO_FAMILY })
    }

    @Test
    fun gameEndsMidHandOnEnvido() {
        val st = base().withScores(28, 0).cantar(0, Canto.ENVIDO).step(1, Q)
        assertEquals(listOf(30, 0), st.state.teamScores)
        assertEquals(0, st.state.winnerTeam)
        assertTrue(st.events.last() is TrucoEvent.GameWon)
        assertTrue(st.events.none { it is TrucoEvent.HandDealt })
        assertTrue(TrucoGame.awaitingPlayers(st.state).isEmpty())
        assertTrue(st.state.legal(0).isEmpty())
        assertEquals(0, TrucoGame.result(st.state)!!.winningTeam)
        st.state.assertRejected(0, TrucoAction.PlayCard(c("7o")))
    }

    @Test
    fun envidoAnsweredByEitherOpponentIn2v2() {
        val s = newGame(4, flor = false).rig("4o 5o 6o", "4b 5b 6b", "4c 5c 6c", "7o 7c 10e").cantar(0, Canto.ENVIDO)
        assertEquals(setOf(pid(1), pid(3)), TrucoGame.awaitingPlayers(s))
        assertTrue(s.legal(2).isEmpty())
        val st = s.step(3, Q)
        val decls = st.events.filterIsInstance<TrucoEvent.EnvidoResolved>().single()
        assertEquals(listOf(0, 1, 2, 3).map(::pid), decls.declarations.map { it.player })
        assertEquals(0, decls.winnerTeam) // 31 (seat 0), 31 (seat 1) tie -> nearest mano (seat 0)
        assertFalse(st.state.finished)
    }
}
