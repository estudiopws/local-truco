package com.localtruco.games.truco

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TricksTest {
    private val m = 0 // mano's team in these unit tests

    @Test
    fun handWinnerNoPardas() {
        assertNull(HandFlow.handWinner(listOf(0), m))
        assertEquals(0, HandFlow.handWinner(listOf(0, 0), m))
        assertNull(HandFlow.handWinner(listOf(0, 1), m))
        assertEquals(1, HandFlow.handWinner(listOf(0, 1, 1), m))
        assertEquals(0, HandFlow.handWinner(listOf(1, 0, 0), m))
    }

    @Test
    fun handWinnerOneParda() {
        assertEquals(1, HandFlow.handWinner(listOf(null, 1), m)) // trick 1 parda: trick 2 decides
        assertEquals(1, HandFlow.handWinner(listOf(1, null), m)) // trick 2 parda: trick 1 winner
        assertEquals(0, HandFlow.handWinner(listOf(0, 1, null), m)) // trick 3 parda: trick 1 winner
        assertEquals(1, HandFlow.handWinner(listOf(1, 0, null), m))
    }

    @Test
    fun handWinnerTwoAndThreePardas() {
        assertNull(HandFlow.handWinner(listOf(null, null), m))
        assertEquals(1, HandFlow.handWinner(listOf(null, null, 1), m))
        assertEquals(0, HandFlow.handWinner(listOf(null, null, null), 0))
        assertEquals(1, HandFlow.handWinner(listOf(null, null, null), 1)) // mano's team wins
    }

    @Test
    fun simpleHandBestOfThree() {
        var s = newGame().rig("1e 4o 5o", "7o 6c 6b")
        assertEquals(0, s.hand.mano)
        s = s.play(0, "4o").play(1, "6c") // seat 1 wins trick 1 and leads
        assertEquals(1, s.hand.turn)
        s = s.play(1, "7o").play(0, "1e") // seat 0 wins trick 2
        assertEquals(0, s.hand.turn)
        val st = s.play(0, "5o").step(1, TrucoAction.PlayCard(c("6b")))
        assertTrue(st.events.contains(TrucoEvent.HandWon(1, 1, "tricks")))
        assertEquals(listOf(0, 1), st.state.teamScores)
        assertEquals(2, st.state.handNumber)
        assertTrue(st.events.last() is TrucoEvent.HandDealt)
        // Dealer rotates: hand 2 dealt by seat 0, seat 1 is mano.
        assertEquals(0, st.state.hand.dealer)
        assertEquals(1, st.state.hand.mano)
    }

    @Test
    fun pardaInTrickOneThenTrickTwoDecides() {
        var s = newGame().rig("3e 1e 4o", "3b 7o 4c")
        val st = s.play(0, "3e").step(1, TrucoAction.PlayCard(c("3b")))
        assertTrue(st.events.contains(TrucoEvent.TrickWon(0, null, null, true)))
        s = st.state
        assertEquals(0, s.hand.turn) // previous leader (mano) leads again
        val end = s.play(0, "1e").step(1, TrucoAction.PlayCard(c("7o")))
        assertTrue(end.events.contains(TrucoEvent.HandWon(0, 1, "tricks")))
    }

    @Test
    fun triplePardaGoesToMano() {
        val s = newGame().rig("3e 2e 4o", "3b 2b 4c")
            .play(0, "3e").play(1, "3b").play(0, "2e").play(1, "2b").play(0, "4o")
        val end = s.step(1, TrucoAction.PlayCard(c("4c")))
        assertTrue(end.events.contains(TrucoEvent.HandWon(0, 1, "tricks")))
    }

    @Test
    fun pardaInTrickTwoGivesTrickOneWinner() {
        val s = newGame().rig("1e 2e 4o", "3b 2b 4c").play(0, "1e").play(1, "3b").play(0, "2e")
        val end = s.step(1, TrucoAction.PlayCard(c("2b")))
        assertTrue(end.events.contains(TrucoEvent.HandWon(0, 1, "tricks")))
    }

    @Test
    fun pardaInTrickThreeGivesTrickOneWinner() {
        val s = newGame().rig("1e 4b 3o", "7o 1b 3c").play(0, "1e").play(1, "7o")
            .play(0, "4b").play(1, "1b").play(1, "3c")
        val end = s.step(0, TrucoAction.PlayCard(c("3o")))
        assertTrue(end.events.contains(TrucoEvent.HandWon(0, 1, "tricks")))
    }

    @Test
    fun teamTopCardsSameTeamFirstPlayerWins() {
        // 2v2: seats 0 and 2 are partners; both play a 3, opponents lower.
        val s = newGame(4).rig("3e 4o 4b", "5c 5o 5b", "3b 6o 6b", "6c 6e 7c")
            .play(0, "3e").play(1, "5c").play(2, "3b")
        val st = s.step(3, TrucoAction.PlayCard(c("6c")))
        assertTrue(st.events.contains(TrucoEvent.TrickWon(0, pid(0), 0, false)))
        assertEquals(0, st.state.hand.turn)
    }

    @Test
    fun pardaAcrossTeamsIn2v2() {
        val s = newGame(4).rig("3e 4o 4b", "3c 5o 5b", "4e 6o 6b", "6c 6e 7c")
            .play(0, "3e").play(1, "3c").play(2, "4e")
        val st = s.step(3, TrucoAction.PlayCard(c("6c")))
        assertTrue(st.events.contains(TrucoEvent.TrickWon(0, null, null, true)))
    }

    @Test
    fun playOutOfTurnRejected() {
        val s = newGame().rig("1e 4o 5o", "7o 6c 6b")
        s.assertRejected(1, TrucoAction.PlayCard(c("7o")))
        s.assertRejected(0, TrucoAction.PlayCard(c("7o"))) // not in hand
    }
}
