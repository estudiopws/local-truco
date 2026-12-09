package com.localtruco.app.table

import androidx.compose.runtime.mutableStateListOf
import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.Canto
import com.localtruco.games.truco.EnvidoDeclaration
import com.localtruco.games.truco.PlayView
import com.localtruco.games.truco.TrickView
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.games.truco.TrucoView

/** A transient presentation moment, shown one at a time, in order. Tap to skip. */
sealed interface TableMoment {
    val id: Long

    data class Call(override val id: Long, val player: PlayerId, val canto: Canto) : TableMoment
    data class Answer(override val id: Long, val player: PlayerId, val canto: Canto, val quiero: Boolean) : TableMoment
    data class Mazo(override val id: Long, val player: PlayerId) : TableMoment
    data class Showdown(
        override val id: Long,
        val flor: Boolean,
        val declarations: List<EnvidoDeclaration>,
        val winnerTeam: Int,
        val points: Int,
        val accepted: Boolean,
    ) : TableMoment

    /** End of a hand: the table stays frozen on the final tricks while this is queued. */
    data class HandEnd(
        override val id: Long,
        val handNumber: Int?,
        val winnerTeam: Int,
        val points: Int,
        val reason: String,
        val plays: List<TrucoEvent.CardPlayed>,
        val wins: List<TrucoEvent.TrickWon>,
    ) : TableMoment
}

fun TableMoment.durationMs(reducedMotion: Boolean): Long {
    val base = when (this) {
        is TableMoment.Call -> 1500L
        is TableMoment.Answer -> 1000L
        is TableMoment.Mazo -> 1200L
        is TableMoment.Showdown -> 2800L
        is TableMoment.HandEnd -> 2600L
    }
    return if (reducedMotion) base * 3 / 4 else base
}

/**
 * Turns the engine event stream into presentation moments, and keeps enough history to freeze the
 * table at the end of a hand (the authoritative view has usually moved on to the next deal by then).
 * Lives as long as the table composable.
 */
class TableDirector {
    val moments = mutableStateListOf<TableMoment>()
    private var nextId = 1L
    private var eventHand: Int? = null
    private val handPlays = mutableListOf<TrucoEvent.CardPlayed>()
    private val handWins = mutableListOf<TrucoEvent.TrickWon>()
    private val viewsByHand = LinkedHashMap<Int, TrucoView>()

    /** Called on every composed authoritative view. */
    fun onView(view: TrucoView) {
        viewsByHand[view.handNumber] = view
        while (viewsByHand.size > 3) viewsByHand.remove(viewsByHand.keys.first())
        if (eventHand == null) eventHand = view.handNumber
    }

    fun onEvent(e: TrucoEvent) {
        when (e) {
            is TrucoEvent.HandDealt -> {
                eventHand = e.handNumber
                handPlays.clear()
                handWins.clear()
            }
            is TrucoEvent.CardPlayed -> handPlays += e
            is TrucoEvent.TrickWon -> handWins += e
            is TrucoEvent.CantoCalled -> moments += TableMoment.Call(nextId++, e.player, e.canto)
            is TrucoEvent.CantoAnswered -> moments += TableMoment.Answer(nextId++, e.player, e.canto, e.quiero)
            is TrucoEvent.WentToMazo -> moments += TableMoment.Mazo(nextId++, e.player)
            is TrucoEvent.EnvidoResolved ->
                moments += TableMoment.Showdown(nextId++, false, e.declarations, e.winnerTeam, e.points, e.accepted)
            is TrucoEvent.FlorResolved ->
                moments += TableMoment.Showdown(nextId++, true, e.declarations, e.winnerTeam, e.points, true)
            is TrucoEvent.HandWon -> moments += TableMoment.HandEnd(
                nextId++, eventHand, e.winnerTeam, e.points, e.reason, handPlays.toList(), handWins.toList(),
            )
            is TrucoEvent.ScoreChanged, is TrucoEvent.GameWon -> Unit
        }
    }

    fun skip(moment: TableMoment) {
        moments.remove(moment)
    }

    /** The hand-end moment currently freezing the table, if any. */
    val hold: TableMoment.HandEnd?
        get() = moments.firstOrNull { it is TableMoment.HandEnd } as TableMoment.HandEnd?

    /** The view to draw: the latest one, or the frozen end of the previous hand. */
    fun displayedView(latest: TrucoView): TrucoView {
        val h = hold ?: return latest
        val base = h.handNumber?.let { viewsByHand[it] } ?: latest
        return freeze(base, latest, h)
    }

    private fun freeze(base: TrucoView, latest: TrucoView, h: TableMoment.HandEnd): TrucoView {
        val tricks = base.tricks.map { it }.toMutableList()
        val played = mutableListOf<TrucoEvent.CardPlayed>()
        for (p in h.plays) {
            while (tricks.size <= p.trickIndex) tricks += TrickView(index = tricks.size, plays = mutableListOf())
            val t = tricks[p.trickIndex]
            if (t.plays.none { it.player == p.player }) {
                tricks[p.trickIndex] = t.copy(plays = t.plays + PlayView(p.player, p.card))
                played += p
            }
        }
        for (w in h.wins) {
            if (w.trickIndex < tricks.size) {
                tricks[w.trickIndex] = tricks[w.trickIndex].copy(
                    winner = w.winner, winnerTeam = w.winnerTeam, parda = w.parda, complete = true,
                )
            }
        }
        val seats = base.seats.map { seat ->
            val mine = played.filter { it.player == seat.player }
            if (mine.isEmpty()) seat else seat.copy(
                cardsInHand = (seat.cardsInHand - mine.size).coerceAtLeast(0),
                hand = seat.hand?.filterNot { c -> mine.any { it.card == c } },
            )
        }
        return base.copy(
            seats = seats,
            tricks = tricks,
            turn = null,
            pendingCanto = null,
            legalActions = emptyList(),
            teamScores = latest.teamScores,
        )
    }
}
