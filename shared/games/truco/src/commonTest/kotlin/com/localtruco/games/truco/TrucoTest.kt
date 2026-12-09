package com.localtruco.games.truco

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrucoTest {
    private fun base() = newGame(flor = false).rig("1e 4o 5c", "7o 6c 6b")

    @Test
    fun trucoQuieroRaisesHandValue() {
        val s = base().cantar(0, Canto.TRUCO).act(1, Q)
        assertEquals(1, s.hand.trucoLevel)
        assertEquals(1, s.hand.trucoRaiseTeam)
        assertEquals(2, TrucoGame.viewFor(s, pid(0)).handValue)
        assertEquals(Canto.TRUCO, TrucoGame.viewFor(s, pid(0)).trucoLevel)
        // Caller's team cannot raise; it can still play.
        assertFalse(s.legal(0).contains(cantar(Canto.RETRUCO)))
        assertFalse(s.legal(0).contains(cantar(Canto.TRUCO)))
        s.assertRejected(0, cantar(Canto.RETRUCO))
    }

    @Test
    fun acceptingTeamRaisesLaterOnItsTurn() {
        var s = base().cantar(0, Canto.TRUCO).act(1, Q).play(0, "4o")
        assertTrue(s.legal(1).contains(cantar(Canto.RETRUCO)))
        s = s.cantar(1, Canto.RETRUCO)
        assertEquals(setOf(Q, NQ, cantar(Canto.VALE_CUATRO)), s.legal(0).toSet())
        s = s.act(0, Q)
        assertEquals(2, s.hand.trucoLevel)
        assertEquals(0, s.hand.trucoRaiseTeam)
        assertFalse(s.legal(1).contains(cantar(Canto.VALE_CUATRO)))
    }

    @Test
    fun quieroRetrucoImmediately() {
        val st = base().cantar(0, Canto.TRUCO).step(1, cantar(Canto.RETRUCO))
        assertTrue(st.events.contains(TrucoEvent.CantoAnswered(pid(1), Canto.TRUCO, true)))
        assertTrue(st.events.contains(TrucoEvent.CantoCalled(pid(1), Canto.RETRUCO)))
        val s = st.state
        assertEquals(1, s.hand.trucoLevel)
        assertEquals(Canto.RETRUCO, s.hand.pending!!.canto)
        val s2 = s.cantar(0, Canto.VALE_CUATRO)
        assertEquals(setOf(Q, NQ), s2.legal(1).toSet())
        val s3 = s2.act(1, Q)
        assertEquals(3, s3.hand.trucoLevel)
        assertEquals(4, TrucoGame.viewFor(s3, pid(0)).handValue)
        assertNull(Truco.callableOnTurn(s3.hand, 0))
    }

    @Test
    fun noQuieroValues() {
        val t = base().cantar(0, Canto.TRUCO).step(1, NQ)
        assertTrue(t.events.contains(TrucoEvent.HandWon(0, 1, "noQuiero")))
        val r = base().cantar(0, Canto.TRUCO).cantar(1, Canto.RETRUCO).step(0, NQ)
        assertTrue(r.events.contains(TrucoEvent.HandWon(1, 2, "noQuiero")))
        val v = base().cantar(0, Canto.TRUCO).cantar(1, Canto.RETRUCO).cantar(0, Canto.VALE_CUATRO).step(1, NQ)
        assertTrue(v.events.contains(TrucoEvent.HandWon(0, 3, "noQuiero")))
        assertEquals(listOf(3, 0), v.state.teamScores)
        assertTrue(v.events.last() is TrucoEvent.HandDealt)
    }

    @Test
    fun acceptedTrucoWonByTricks() {
        val st = base().cantar(0, Canto.TRUCO).act(1, Q).play(0, "1e").play(1, "6b").play(0, "4o")
            .step(1, TrucoAction.PlayCard(c("7o")))
        // 1-1 so far: hand continues
        assertTrue(st.events.none { it is TrucoEvent.HandWon })
        val end = st.state.play(1, "6c").step(0, TrucoAction.PlayCard(c("5c")))
        assertTrue(end.events.contains(TrucoEvent.HandWon(1, 2, "tricks")))
    }

    @Test
    fun onlyTurnPlayerCalls() {
        val s = base()
        assertTrue(s.legal(1).isEmpty())
        s.assertRejected(1, cantar(Canto.TRUCO))
    }

    @Test
    fun eitherOpponentAnswersTrucoIn2v2() {
        val s = newGame(4, flor = false).rig("4o 5o 6o", "4b 5b 6b", "4c 5c 6c", "7o 7c 10e").cantar(0, Canto.TRUCO)
        assertEquals(setOf(pid(1), pid(3)), TrucoGame.awaitingPlayers(s))
        val s2 = s.act(3, Q)
        assertEquals(0, s2.hand.turn)
        assertTrue(s2.legal(1).isEmpty()) // not seat 1's turn
        val s3 = s2.play(0, "4o")
        assertTrue(s3.legal(1).contains(cantar(Canto.RETRUCO)))
    }

    @Test
    fun irseAlMazoConcedesHandValue() {
        val st = base().step(0, MAZO)
        assertTrue(st.events.contains(TrucoEvent.WentToMazo(pid(0))))
        assertTrue(st.events.contains(TrucoEvent.HandWon(1, 1, "mazo")))
        assertEquals(listOf(0, 1), st.state.teamScores) // no extra envido point (pagat rule)
        val st2 = base().cantar(0, Canto.TRUCO).cantar(1, Canto.RETRUCO).act(0, Q).step(0, MAZO)
        assertTrue(st2.events.contains(TrucoEvent.HandWon(1, 3, "mazo")))
    }

    @Test
    fun mazoNotAllowedWhileCantoPending() {
        val s = base().cantar(0, Canto.TRUCO)
        s.assertRejected(1, MAZO)
        s.assertRejected(0, MAZO)
    }

    @Test
    fun handEndEventOrder() {
        val st = base().step(0, MAZO)
        val kinds = st.events.map { it::class }
        assertEquals(
            listOf(TrucoEvent.WentToMazo::class, TrucoEvent.HandWon::class, TrucoEvent.ScoreChanged::class, TrucoEvent.HandDealt::class),
            kinds,
        )
    }

    @Test
    fun trucoEndsGame() {
        val st = base().withScores(0, 29).cantar(0, Canto.TRUCO).step(1, NQ)
        assertEquals(listOf(1, 29), st.state.teamScores)
        assertNull(st.state.winnerTeam)
        val st2 = base().withScores(28, 0).cantar(0, Canto.TRUCO).step(1, NQ)
        assertNull(st2.state.winnerTeam)
        val st3 = base().withScores(29, 0).cantar(0, Canto.TRUCO).step(1, NQ)
        assertEquals(0, st3.state.winnerTeam)
        assertTrue(st3.events.last() is TrucoEvent.GameWon)
    }
}
