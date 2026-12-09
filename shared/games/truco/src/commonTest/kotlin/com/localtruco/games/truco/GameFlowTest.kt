package com.localtruco.games.truco

import com.localtruco.engine.ApplyResult
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class GameFlowTest {
    @Test
    fun initialStateBasics() {
        val s = newGame(4)
        assertEquals(1, s.handNumber)
        assertEquals(3, s.hand.dealer)
        assertEquals(0, s.hand.mano)
        assertEquals(listOf(0, 1, 2, 3), s.hand.participants)
        assertTrue(s.hand.cards.all { it.size == 3 })
        assertEquals(12, s.hand.cards.flatten().toSet().size)
        assertEquals(setOf(pid(0)), TrucoGame.awaitingPlayers(s))
        val ev = TrucoGame.initialEvents(s).single() as TrucoEvent.HandDealt
        assertEquals(pid(0), ev.mano)
        assertEquals(30, s.target)
        assertTrue(s.florEnabled)
    }

    @Test
    fun optionsApplied() {
        val s = newGame(2, flor = false, target = 15)
        assertEquals(15, s.target)
        assertEquals(false, s.florEnabled)
    }

    @Test
    fun picaPicaSequencing() {
        var s = newGame(6)
        assertEquals(HandMode.REDONDA, s.hand.mode)
        assertEquals((0..5).toList(), s.hand.participants)
        s = s.act(0, MAZO)
        // Round 2: dealer seat 0, pica-pica pairs (1,4), (2,5), (3,0).
        val expected = listOf(listOf(1, 4), listOf(2, 5), listOf(3, 0))
        for ((k, pair) in expected.withIndex()) {
            assertEquals(HandMode.PICA_PICA, s.hand.mode)
            assertEquals(k, s.hand.picaPicaPair)
            assertEquals(pair, s.hand.participants)
            assertEquals(pair[0], s.hand.mano)
            assertEquals(pair[1], s.hand.dealer)
            assertEquals(2 + k, s.handNumber)
            val idle = (0..5).filter { it !in pair }
            assertTrue(idle.all { s.hand.cards[it].isEmpty() && s.legal(it).isEmpty() })
            val view = TrucoGame.viewFor(s, pid(pair[0]))
            assertEquals(k, view.picaPicaPair)
            assertEquals(listOf(1 to 4, 2 to 5, 3 to 0), view.picaPicaPairs)
            assertEquals(pair.toSet(), view.seats.filter { it.inHand }.map { it.seat }.toSet())
            val st = s.step(pair[0], MAZO)
            // Points go to the team totals.
            assertEquals(teamOf(pair[1]), (st.events.first { it is TrucoEvent.HandWon } as TrucoEvent.HandWon).winnerTeam)
            s = st.state
        }
        assertEquals(HandMode.REDONDA, s.hand.mode)
        assertEquals(1, s.hand.dealer)
        assertEquals(2, s.hand.mano)
        assertNull(s.hand.picaPicaPair)
        s = s.act(2, MAZO)
        assertEquals(HandMode.PICA_PICA, s.hand.mode)
        assertEquals(listOf(3, 0), s.hand.participants)
    }

    @Test
    fun picaPicaEnvidoOnlyBetweenThePair() {
        var s = newGame(6, flor = false).act(0, MAZO) // pair (1,4)
        s = s.cantar(1, Canto.ENVIDO)
        assertEquals(setOf(pid(4)), TrucoGame.awaitingPlayers(s))
        val st = s.step(4, Q)
        assertEquals(listOf(pid(1), pid(4)), st.events.filterIsInstance<TrucoEvent.EnvidoResolved>().single().declarations.map { it.player })
    }

    @Test
    fun redondaOnlyNearTarget() {
        // Redonda at 25: next round stays redonda.
        var s = newGame(6).withScores(25, 0).act(0, MAZO)
        assertEquals(HandMode.REDONDA, s.hand.mode)
        // Pica-pica interrupted when a team reaches 25 mid-round.
        s = newGame(6).act(0, MAZO).withScores(24, 0) // pair 0 being played
        assertEquals(HandMode.PICA_PICA, s.hand.mode)
        s = s.act(1, MAZO) // seat 1 (team 1) folds: team 0 -> 25
        assertEquals(listOf(25, 0), s.teamScores)
        assertEquals(HandMode.REDONDA, s.hand.mode)
        // Target 15: threshold 10.
        val t = newGame(6, target = 15).withScores(0, 10).act(0, MAZO)
        assertEquals(HandMode.REDONDA, t.hand.mode)
        val u = newGame(6, target = 15).withScores(0, 8).act(0, MAZO)
        assertEquals(HandMode.PICA_PICA, u.hand.mode)
    }

    @Test
    fun twoAndFourPlayersNeverPicaPica() {
        var s = newGame(4)
        repeat(5) { s = s.act(s.hand.turn, MAZO); assertEquals(HandMode.REDONDA, s.hand.mode) }
        assertEquals((5 + 3) % 4, s.hand.dealer) // dealer rotated by one seat per hand
    }

    @Test
    fun viewsHideOtherHands() {
        val s = newGame(4)
        val v = TrucoGame.viewFor(s, pid(1))
        assertEquals(pid(1), v.viewer)
        v.seats.forEach { seat ->
            if (seat.seat == 1) assertEquals(s.hand.cards[1], seat.hand) else assertNull(seat.hand)
            assertEquals(3, seat.cardsInHand)
        }
        assertTrue(v.legalActions.isEmpty())
        assertEquals(pid(0), v.turn)
        assertEquals(TrucoGame.legalActions(s, pid(0)), TrucoGame.viewFor(s, pid(0)).legalActions)
        val spec = TrucoGame.spectatorView(s)
        assertNull(spec.viewer)
        assertTrue(spec.legalActions.isEmpty())
        spec.seats.forEach { assertEquals(s.hand.cards[it.seat], it.hand) }
        assertEquals(1, spec.handValue)
        assertNull(spec.pendingCanto)
    }

    @Test
    fun viewShowsPendingCantoAndNoTurn() {
        val s = newGame(flor = false).cantar(0, Canto.TRUCO)
        val v = TrucoGame.viewFor(s, pid(1))
        assertNull(v.turn)
        assertEquals(PendingCanto(Canto.TRUCO, pid(0), 0, 1), v.pendingCanto)
    }

    @Test
    fun unknownPlayerRejected() {
        val r = TrucoGame.apply(newGame(), com.localtruco.engine.PlayerId("x"), MAZO)
        assertTrue(r is ApplyResult.Rejected)
        assertTrue(TrucoGame.legalActions(newGame(), com.localtruco.engine.PlayerId("x")).isEmpty())
    }

    @Test
    fun determinism() {
        for (n in listOf(2, 4, 6)) {
            val a = randomGame(n, seed = 7L, policySeed = 99L)
            val b = randomGame(n, seed = 7L, policySeed = 99L)
            assertEquals(a, b)
            assertEquals(newGame(n, seed = 5L), newGame(n, seed = 5L))
        }
        assertTrue(newGame(4, seed = 1L).hand.cards != newGame(4, seed = 2L).hand.cards)
    }

    @Test
    fun differentHandsGetDifferentDeals() {
        val s = newGame(2)
        val next = s.act(0, MAZO)
        assertTrue(s.hand.cards != next.hand.cards)
    }

    @Test
    fun jsonRoundTrip() {
        val json = Json
        var s = newGame(6, flor = true).cantar(0, Canto.TRUCO)
        val encoded = json.encodeToString(TrucoGame.stateSerializer, s)
        assertEquals(s, json.decodeFromString(TrucoGame.stateSerializer, encoded))
        val view = TrucoGame.viewFor(s, pid(1))
        assertEquals(view, json.decodeFromString(TrucoGame.viewSerializer, json.encodeToString(TrucoGame.viewSerializer, view)))
        s = s.act(1, NQ)
        assertEquals(HandMode.PICA_PICA, s.hand.mode)
        val pica = TrucoGame.spectatorView(s)
        assertEquals(pica, json.decodeFromString(TrucoGame.viewSerializer, json.encodeToString(TrucoGame.viewSerializer, pica)))
        for (a in listOf(MAZO, Q, NQ, TrucoAction.ConFlorMeAchico, cantar(Canto.FLOR), TrucoAction.PlayCard(c("1e")))) {
            assertEquals(a, json.decodeFromString(TrucoGame.actionSerializer, json.encodeToString(TrucoGame.actionSerializer, a)))
        }
    }

    // ---- randomized smoke test ----

    private fun randomGame(n: Int, seed: Long, policySeed: Long, check: Boolean = false, seen: MutableSet<String>? = null): TrucoState {
        val rnd = Random(policySeed)
        var s = newGame(n, flor = rnd.nextBoolean(), target = if (rnd.nextBoolean()) 30 else 15, seed = seed)
        var steps = 0
        while (!s.finished) {
            if (++steps > 20_000) fail("game did not finish")
            val awaiting = TrucoGame.awaitingPlayers(s)
            if (check) checkInvariants(s, awaiting)
            val actor = awaiting.toList()[rnd.nextInt(awaiting.size)]
            val legal = TrucoGame.legalActions(s, actor)
            val action = legal[rnd.nextInt(legal.size)]
            when (val r = TrucoGame.apply(s, actor, action)) {
                is ApplyResult.Ok -> {
                    if (check) {
                        for (i in 0..1) assertTrue(r.state.teamScores[i] >= s.teamScores[i])
                        assertTrue(r.events.isNotEmpty())
                        if (r.state.handNumber != s.handNumber && !r.state.finished) {
                            assertTrue(r.events.last() is TrucoEvent.HandDealt)
                        }
                        if (rnd.nextInt(50) == 0) {
                            val enc = Json.encodeToString(TrucoGame.stateSerializer, r.state)
                            assertEquals(r.state, Json.decodeFromString(TrucoGame.stateSerializer, enc))
                        }
                    }
                    seen?.let { set ->
                        r.events.forEach { e ->
                            set += when (e) {
                                is TrucoEvent.CantoCalled -> "call:${e.canto}"
                                is TrucoEvent.CantoAnswered -> "answer:${e.canto}:${e.quiero}"
                                is TrucoEvent.TrickWon -> "trick:parda=${e.parda}"
                                is TrucoEvent.HandWon -> "hand:${e.reason}:${e.points}"
                                is TrucoEvent.HandDealt -> "dealt:${e.mode}"
                                else -> e::class.simpleName ?: ""
                            }
                        }
                        if (action is TrucoAction.ConFlorMeAchico) set += "achico"
                    }
                    s = r.state
                }
                is ApplyResult.Rejected -> fail("legal action rejected: ${r.reason}")
            }
        }
        if (check) {
            val res = assertNotNull(TrucoGame.result(s))
            assertTrue(res.teamScores[res.winningTeam] >= s.target)
            assertTrue(TrucoGame.awaitingPlayers(s).isEmpty())
            assertTrue(s.players.all { TrucoGame.legalActions(s, it).isEmpty() })
        }
        return s
    }

    private fun checkInvariants(s: TrucoState, awaiting: Set<com.localtruco.engine.PlayerId>) {
        assertTrue(awaiting.isNotEmpty())
        val h = s.hand
        for ((seat, p) in s.players.withIndex()) {
            val legal = TrucoGame.legalActions(s, p)
            assertEquals(p in awaiting, legal.isNotEmpty(), "legal/awaiting mismatch for $p")
            if (seat !in h.participants) assertTrue(h.cards[seat].isEmpty())
        }
        // Card conservation: hand cards + played cards = dealt cards, all distinct.
        val played = h.tricks.flatMap { t -> t.plays.map { it.card } }
        val all = h.cards.flatten() + played
        assertEquals(3 * h.participants.size, all.size)
        assertEquals(all.size, all.toSet().size)
        assertEquals(h.dealt.flatten().toSet(), all.toSet())
        assertTrue(h.tricks.size in 1..3)
        assertTrue(h.trucoLevel in 0..3)
        // A card not in the turn player's hand is always rejected.
        val actor = awaiting.first()
        val foreign = Cards.DECK.first { it !in h.cards[s.players.indexOf(actor)] }
        assertTrue(TrucoGame.apply(s, actor, TrucoAction.PlayCard(foreign)) is ApplyResult.Rejected)
        // Views: own hand only.
        val v = TrucoGame.viewFor(s, actor)
        v.seats.forEach { if (it.player != actor) assertNull(it.hand) }
        assertEquals(TrucoGame.legalActions(s, actor), v.legalActions)
    }

    private fun smoke(n: Int, salt: Long): Set<String> {
        val seen = mutableSetOf<String>()
        repeat(2000) { randomGame(n, seed = it.toLong(), policySeed = it * 31L + salt, check = true, seen = seen) }
        val required = listOf(
            "call:ENVIDO", "call:REAL_ENVIDO", "call:FALTA_ENVIDO", "call:FLOR",
            "call:TRUCO", "call:RETRUCO", "call:VALE_CUATRO", "answer:VALE_CUATRO:true", "answer:ENVIDO:false",
            "trick:parda=true", "hand:tricks:4", "hand:noQuiero:3", "hand:mazo:1", "EnvidoResolved", "FlorResolved", "GameWon",
        )
        // Flor duels are rare with two players; require them for 4 and 6.
        val duel = if (n > 2) listOf("call:CONTRAFLOR", "call:CONTRAFLOR_AL_RESTO", "achico") else emptyList()
        for (r in required + duel) assertTrue(r in seen, "smoke test never exercised $r")
        return seen
    }

    @Test
    fun randomSmoke2Players() { smoke(2, 1) }

    @Test
    fun randomSmoke4Players() { smoke(4, 2) }

    @Test
    fun randomSmoke6Players() { assertTrue("dealt:PICA_PICA" in smoke(6, 3)) }
}
