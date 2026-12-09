package com.localtruco.games.truco

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.GameOptions
import com.localtruco.engine.GameSetup
import com.localtruco.engine.PlayerId
import kotlin.test.assertTrue
import kotlin.test.fail

/** "1e" = 1 de espadas, "7o" oros, "3c" copas, "12b" bastos. */
fun c(s: String): Card {
    val suit = when (s.last()) {
        'o' -> Suit.OROS; 'c' -> Suit.COPAS; 'e' -> Suit.ESPADAS; 'b' -> Suit.BASTOS
        else -> error("bad suit in $s")
    }
    return Card(s.dropLast(1).toInt(), suit)
}

fun cards(s: String): List<Card> = s.trim().split(Regex("\\s+")).map(::c)

fun pid(seat: Int) = PlayerId("p$seat")

fun newGame(players: Int = 2, flor: Boolean = true, target: Int = 30, seed: Long = 42L): TrucoState {
    val format = when (players) { 2 -> TrucoGame.FORMAT_1V1; 4 -> TrucoGame.FORMAT_2V2; else -> TrucoGame.FORMAT_3V3 }
    val options = GameOptions().with("flor", flor.toString()).with("target", target.toString())
    return TrucoGame.initialState(GameSetup((0 until players).map(::pid), format, options), seed)
}

/** Replaces the participants' cards with fixed hands, given in seat order of the participants list sorted by seat. */
fun TrucoState.rig(vararg hands: String): TrucoState {
    val seats = hand.participants.sorted()
    require(seats.size == hands.size) { "need ${seats.size} hands" }
    val newCards = hand.cards.toMutableList()
    seats.forEachIndexed { i, seat -> newCards[seat] = cards(hands[i]) }
    return copy(hand = hand.copy(cards = newCards, dealt = newCards))
}

fun TrucoState.withScores(a: Int, b: Int) = copy(teamScores = listOf(a, b))

class Step(val state: TrucoState, val events: List<TrucoEvent>)

fun TrucoState.step(seat: Int, action: TrucoAction): Step =
    when (val r = TrucoGame.apply(this, pid(seat), action)) {
        is ApplyResult.Ok -> Step(r.state, r.events)
        is ApplyResult.Rejected -> fail("rejected: ${r.reason}; legal for $seat = ${TrucoGame.legalActions(this, pid(seat))}")
    }

fun TrucoState.act(seat: Int, action: TrucoAction): TrucoState = step(seat, action).state
fun TrucoState.play(seat: Int, card: String): TrucoState = act(seat, TrucoAction.PlayCard(c(card)))
fun TrucoState.cantar(seat: Int, canto: Canto): TrucoState = act(seat, TrucoAction.Cantar(canto))

fun TrucoState.assertRejected(seat: Int, action: TrucoAction) {
    assertTrue(TrucoGame.apply(this, pid(seat), action) is ApplyResult.Rejected, "expected $action by $seat to be rejected")
}

fun TrucoState.legal(seat: Int) = TrucoGame.legalActions(this, pid(seat))

val Q = TrucoAction.Quiero
val NQ = TrucoAction.NoQuiero
val MAZO = TrucoAction.IrseAlMazo
fun cantar(c: Canto) = TrucoAction.Cantar(c)
