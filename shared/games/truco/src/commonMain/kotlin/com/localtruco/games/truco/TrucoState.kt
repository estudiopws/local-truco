package com.localtruco.games.truco

import com.localtruco.engine.PlayerId
import kotlinx.serialization.Serializable

/** One card played in a trick. */
@Serializable
data class Play(val seat: Int, val card: Card)

/** A trick of the current hand. The last trick of [HandState.tricks] is the one in progress. */
@Serializable
data class Trick(
    val leader: Int,
    val plays: List<Play> = emptyList(),
    val winnerSeat: Int? = null,
    val winnerTeam: Int? = null,
    val parda: Boolean = false,
    val complete: Boolean = false,
)

/** A call awaiting an answer, seats instead of player ids. */
@Serializable
data class PendingCall(
    val canto: Canto,
    val calledBy: Int,
    val callingTeam: Int,
    val respondingTeam: Int,
)

/** State of the hand (or pica-pica sub-hand) being played. Seat-indexed lists have one entry per seat. */
@Serializable
data class HandState(
    val mode: HandMode,
    val dealer: Int,
    val mano: Int,
    /** Seats taking part, in play order starting with the mano. */
    val participants: List<Int>,
    /** In pica-pica: index 0..2 of the 1v1 pair playing. */
    val picaPicaPair: Int? = null,
    /** Cards still in hand, per seat (empty for non-participants). */
    val cards: List<List<Card>>,
    /** Cards as dealt, per seat; used for envido and flor. */
    val dealt: List<List<Card>>,
    val tricks: List<Trick>,
    /** Seat whose turn it is to play (also while a call is pending: play resumes there). */
    val turn: Int,
    /** Accepted truco level: 0 none (1 point), 1 truco, 2 retruco, 3 vale cuatro. */
    val trucoLevel: Int = 0,
    /** Team allowed to raise the truco (the one that accepted last); null before any truco. */
    val trucoRaiseTeam: Int? = null,
    val pending: PendingCall? = null,
    /** A truco interrupted by envido/flor ("el envido está primero"); restored once that resolves. */
    val suspendedTruco: PendingCall? = null,
    /** Envido calls made so far in the current (unresolved) envido. */
    val envidoChain: List<Canto> = emptyList(),
    /** Flor calls made so far in the current (unresolved) flor duel. */
    val florChain: List<Canto> = emptyList(),
    /** True once envido or flor was resolved this hand. */
    val envidoDone: Boolean = false,
)

/** Full authoritative Truco state. Pure data; replicated to every peer. */
@Serializable
data class TrucoState(
    /** Players in seat order. Team of seat i is i % 2. */
    val players: List<PlayerId>,
    val florEnabled: Boolean,
    val target: Int,
    val seed: Long,
    val teamScores: List<Int>,
    /** 1-based; incremented on every deal (each pica-pica sub-hand counts as one deal). */
    val handNumber: Int,
    /** Dealer of the current round (a redonda hand or a whole pica-pica round). */
    val roundDealer: Int,
    val hand: HandState,
    /** Set once the game is over. */
    val winnerTeam: Int? = null,
) {
    val finished: Boolean get() = winnerTeam != null
    val playerCount: Int get() = players.size
}

internal fun teamOf(seat: Int): Int = seat % 2
internal fun otherTeam(team: Int): Int = 1 - team
