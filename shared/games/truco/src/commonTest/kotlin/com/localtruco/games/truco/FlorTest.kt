package com.localtruco.games.truco

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlorTest {
    private val flor = cantar(Canto.FLOR)

    @Test
    fun unopposedFlorScoresThreeImmediately() {
        val s = newGame().rig("7b 6b 5b", "1e 4o 5c")
        assertTrue(s.legal(0).contains(flor))
        val st = s.step(0, flor)
        val r = st.events.filterIsInstance<TrucoEvent.FlorResolved>().single()
        assertEquals(0, r.winnerTeam)
        assertEquals(3, r.points)
        assertEquals(listOf(EnvidoDeclaration(pid(0), 38)), r.declarations)
        assertEquals(listOf(3, 0), st.state.teamScores)
        assertNull(st.state.hand.pending)
        assertEquals(0, st.state.hand.turn)
        // Envido and flor are closed for the hand.
        assertTrue(st.state.legal(0).none { it is TrucoAction.Cantar && (it.canto in Envido.ENVIDO_FAMILY || it.canto == Canto.FLOR) })
    }

    @Test
    fun onlyHoldersCanSingFlor() {
        val s = newGame().rig("7b 6b 5o", "1e 4o 5c")
        assertFalse(s.legal(0).contains(flor))
        s.assertRejected(0, flor)
    }

    @Test
    fun florNotAfterPlayingFirstCard() {
        val s = newGame().rig("7b 6b 5b", "1e 4o 5c").play(0, "5b")
        assertTrue(s.legal(0).isEmpty())
        val s2 = s.play(1, "1e") // seat 1 wins, seat 0 has played already
        assertFalse(s2.legal(0).contains(flor))
    }

    @Test
    fun florDisabledOption() {
        val s = newGame(flor = false).rig("7b 6b 5b", "1e 4o 5c")
        assertFalse(s.legal(0).contains(flor))
        assertFalse(TrucoGame.viewFor(s, pid(0)).florEnabled)
    }

    @Test
    fun florCancelsEnvido() {
        val s = newGame().rig("1e 4o 5c", "7b 6b 5b").cantar(0, Canto.ENVIDO)
        assertTrue(s.legal(1).contains(flor))
        val st = s.step(1, flor)
        assertTrue(st.events.none { it is TrucoEvent.EnvidoResolved })
        assertEquals(listOf(0, 3), st.state.teamScores)
        assertTrue(st.state.hand.envidoChain.isEmpty())
        assertNull(st.state.hand.pending)
        assertEquals(0, st.state.hand.turn)
    }

    @Test
    fun partnersFlorsCount() {
        val s = newGame(4).rig("7b 6b 5b", "1e 4o 5c", "1c 2c 3c", "4e 5e 6o")
        val st = s.step(0, flor)
        val r = st.events.filterIsInstance<TrucoEvent.FlorResolved>().single()
        assertEquals(6, r.points)
        assertEquals(listOf(6, 0), st.state.teamScores)
    }

    private fun duel() = newGame().rig("7b 6b 5b", "1c 2c 3c").cantar(0, Canto.FLOR)

    @Test
    fun florAgainstFlorWaitsForAnswer() {
        val s = duel()
        assertEquals(Canto.FLOR, s.hand.pending!!.canto)
        assertEquals(setOf(pid(1)), TrucoGame.awaitingPlayers(s))
        assertEquals(
            setOf(Q, TrucoAction.ConFlorMeAchico, cantar(Canto.CONTRAFLOR), cantar(Canto.CONTRAFLOR_AL_RESTO)),
            s.legal(1).toSet(),
        )
    }

    @Test
    fun florQuieroShowdownThreePerFlor() {
        val st = duel().step(1, Q)
        val r = st.events.filterIsInstance<TrucoEvent.FlorResolved>().single()
        assertEquals(0, r.winnerTeam) // 38 vs 26
        assertEquals(6, r.points)
        assertEquals(listOf(6, 0), st.state.teamScores)
    }

    @Test
    fun conFlorMeAchico() {
        val st = duel().step(1, TrucoAction.ConFlorMeAchico)
        assertEquals(listOf(4, 0), st.state.teamScores) // 3 per flor of the caller + 1
        assertNull(st.state.hand.pending)
    }

    @Test
    fun contraflorQuiero() {
        val s = duel().cantar(1, Canto.CONTRAFLOR)
        assertEquals(setOf(Q, TrucoAction.ConFlorMeAchico, cantar(Canto.CONTRAFLOR_AL_RESTO)), s.legal(0).toSet())
        assertEquals(listOf(12, 0), s.act(0, Q).teamScores)
    }

    @Test
    fun contraflorAchico() {
        assertEquals(listOf(0, 4), duel().cantar(1, Canto.CONTRAFLOR).act(0, TrucoAction.ConFlorMeAchico).teamScores)
    }

    @Test
    fun contraflorAlRestoQuieroCanEndGame() {
        val s = duel().copy(teamScores = listOf(10, 20)).cantar(1, Canto.CONTRAFLOR_AL_RESTO)
        assertEquals(setOf(Q, TrucoAction.ConFlorMeAchico), s.legal(0).toSet())
        val st = s.step(0, Q)
        assertEquals(listOf(26, 20), st.state.teamScores) // falta 10 + 6
        assertNull(st.state.winnerTeam)
        val st2 = duel().copy(teamScores = listOf(20, 10)).cantar(1, Canto.CONTRAFLOR_AL_RESTO).step(0, Q)
        assertEquals(0, st2.state.winnerTeam)
    }

    @Test
    fun florAnswersTrucoThenTrucoStillPending() {
        var s = newGame().rig("1e 4o 5c", "7b 6b 5b").cantar(0, Canto.TRUCO)
        assertTrue(s.legal(1).contains(flor))
        s = s.cantar(1, Canto.FLOR)
        assertEquals(listOf(0, 3), s.teamScores)
        assertEquals(Canto.TRUCO, s.hand.pending!!.canto)
        assertEquals(setOf(pid(1)), TrucoGame.awaitingPlayers(s))
    }

    @Test
    fun florDuelInterruptingTruco() {
        var s = newGame().rig("1c 2c 3c", "7b 6b 5b")
        s = s.cantar(0, Canto.TRUCO).cantar(1, Canto.FLOR)
        assertEquals(Canto.FLOR, s.hand.pending!!.canto)
        assertEquals(setOf(pid(0)), TrucoGame.awaitingPlayers(s))
        s = s.act(0, Q)
        assertEquals(listOf(0, 6), s.teamScores)
        assertEquals(Canto.TRUCO, s.hand.pending!!.canto)
    }

    @Test
    fun flor2v2OnlyHoldersAnswerDuel() {
        val s = newGame(4).rig("7b 6b 5b", "1c 2c 3c", "4e 5o 6o", "4b 5e 6c").cantar(0, Canto.FLOR)
        assertEquals(setOf(pid(1)), TrucoGame.awaitingPlayers(s))
        assertTrue(s.legal(3).isEmpty())
    }
}
