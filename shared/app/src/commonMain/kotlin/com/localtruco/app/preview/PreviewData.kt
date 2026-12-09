package com.localtruco.app.preview

import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.Canto
import com.localtruco.games.truco.Card
import com.localtruco.games.truco.EnvidoDeclaration
import com.localtruco.games.truco.HandMode
import com.localtruco.games.truco.PendingCanto
import com.localtruco.games.truco.PlayView
import com.localtruco.games.truco.SeatView
import com.localtruco.games.truco.Suit
import com.localtruco.games.truco.TrickView
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.games.truco.TrucoView

/**
 * Fake Truco data for checking the table layout while the engine is a stub, and a tiny scripted
 * "game" so the preview table reacts to taps (no real rules).
 */
object PreviewData {
    val names = listOf("Vos", "Ana", "Beto", "Caro", "Dani", "Eli")
    fun pid(seat: Int) = PlayerId("preview-$seat")

    fun view(playerCount: Int = 4, viewerSeat: Int = 0, showAll: Boolean = true): TrucoView {
        val hands = listOf(
            listOf(Card(1, Suit.ESPADAS), Card(7, Suit.OROS), Card(12, Suit.COPAS)),
            listOf(Card(3, Suit.BASTOS), Card(11, Suit.OROS)),
            listOf(Card(6, Suit.COPAS), Card(10, Suit.ESPADAS)),
            listOf(Card(2, Suit.OROS), Card(5, Suit.BASTOS)),
            listOf(Card(4, Suit.ESPADAS), Card(1, Suit.COPAS)),
            listOf(Card(7, Suit.BASTOS), Card(3, Suit.COPAS)),
        )
        val firstTrick = listOf(Card(4, Suit.OROS), Card(2, Suit.ESPADAS), Card(5, Suit.COPAS), Card(1, Suit.BASTOS), Card(6, Suit.OROS), Card(10, Suit.BASTOS))
        val seats = (0 until playerCount).map { s ->
            val hand = if (s == 0) hands[0] else hands[s].take(2)
            SeatView(
                seat = s,
                player = pid(s),
                team = s % 2,
                cardsInHand = hand.size,
                hand = if (showAll || s == viewerSeat) hand else null,
                inHand = true,
            )
        }
        // Trick 1 complete (won by seat 3 in 4p), everyone but seat 0 played it; seat 0 played earlier? keep simple:
        val trick1Plays = (1 until playerCount).map { PlayView(pid(it), firstTrick[it]) } + PlayView(pid(0), Card(4, Suit.COPAS))
        val winnerSeat = if (playerCount >= 4) 3 else 1
        return TrucoView(
            viewer = if (showAll) null else pid(viewerSeat),
            seats = seats,
            teamCount = 2,
            teamScores = listOf(17, 9),
            targetScore = 30,
            florEnabled = true,
            handNumber = 7,
            mode = HandMode.REDONDA,
            dealer = pid(playerCount - 1),
            mano = pid(1),
            turn = pid(0),
            tricks = listOf(
                TrickView(0, trick1Plays, winner = pid(winnerSeat), winnerTeam = winnerSeat % 2, complete = true),
                TrickView(1, listOf(PlayView(pid(winnerSeat), Card(12, Suit.ESPADAS)))),
            ),
            trucoLevel = Canto.TRUCO,
            handValue = 2,
            pendingCanto = null,
            envidoClosed = true,
            legalActions = emptyList(),
            finished = false,
            winnerTeam = null,
        )
    }

    fun legalFor(view: TrucoView, seat: Int): List<TrucoAction> {
        val me = view.seats.getOrNull(seat) ?: return emptyList()
        val pending = view.pendingCanto
        if (pending != null) {
            if (me.team != pending.respondingTeam) return emptyList()
            val raise = when (pending.canto) {
                Canto.TRUCO -> listOf(TrucoAction.Cantar(Canto.RETRUCO))
                Canto.RETRUCO -> listOf(TrucoAction.Cantar(Canto.VALE_CUATRO))
                Canto.ENVIDO -> listOf(TrucoAction.Cantar(Canto.ENVIDO), TrucoAction.Cantar(Canto.REAL_ENVIDO), TrucoAction.Cantar(Canto.FALTA_ENVIDO))
                else -> emptyList()
            }
            return listOf(TrucoAction.Quiero, TrucoAction.NoQuiero) + raise
        }
        if (view.turn != me.player) return emptyList()
        val next = when (view.trucoLevel) {
            null -> Canto.TRUCO
            Canto.TRUCO -> Canto.RETRUCO
            Canto.RETRUCO -> Canto.VALE_CUATRO
            else -> null
        }
        return me.hand.orEmpty().map { TrucoAction.PlayCard(it) } +
            listOfNotNull(next?.let { TrucoAction.Cantar(it) }) +
            (if (!view.envidoClosed) listOf(TrucoAction.Cantar(Canto.ENVIDO), TrucoAction.Cantar(Canto.FLOR)) else emptyList()) +
            TrucoAction.IrseAlMazo
    }

    /** What [seat] would see of a full (all hands visible) preview view. */
    fun project(full: TrucoView, seat: Int?): TrucoView =
        if (seat == null) full
        else full.copy(viewer = pid(seat), seats = full.seats.map { if (it.seat == seat) it else it.copy(hand = null) })

    /**
     * Scripted reaction to an action in the preview (NOT the rules): moves cards, rotates the turn,
     * fakes calls/answers, and ends the "hand" after trick 3 so hand-end moments can be checked.
     */
    fun react(view: TrucoView, seat: Int, action: TrucoAction): Pair<TrucoView, List<TrucoEvent>> {
        val actor = view.seats[seat].player
        val n = view.seats.size
        fun nextTurn() = view.seats[(seat + 1) % n].player
        return when (action) {
            is TrucoAction.PlayCard -> {
                val trickIdx = view.tricks.indexOfFirst { !it.complete }.takeIf { it >= 0 } ?: view.tricks.size
                val tricks = view.tricks.toMutableList()
                if (trickIdx >= tricks.size) tricks += TrickView(trickIdx, emptyList())
                var t = tricks[trickIdx].copy(plays = tricks[trickIdx].plays + PlayView(actor, action.card))
                val events = mutableListOf<TrucoEvent>(TrucoEvent.CardPlayed(actor, action.card, trickIdx))
                if (t.plays.size == n) {
                    val w = t.plays.last().player
                    val wt = view.seats.first { it.player == w }.team
                    t = t.copy(complete = true, winner = w, winnerTeam = wt)
                    events += TrucoEvent.TrickWon(trickIdx, w, wt, false)
                }
                tricks[trickIdx] = t
                val seats = view.seats.map {
                    if (it.player != actor) it else it.copy(cardsInHand = it.cardsInHand - 1, hand = it.hand?.minus(action.card))
                }
                var nv = view.copy(seats = seats, tricks = tricks, turn = nextTurn())
                if (trickIdx == 2 && t.complete) {
                    val wt = t.winnerTeam ?: 0
                    val scores = view.teamScores.toMutableList().also { it[wt] = it[wt] + view.handValue }
                    events += TrucoEvent.HandWon(wt, view.handValue, "tricks")
                    events += TrucoEvent.ScoreChanged(scores)
                    nv = freshHand(view, scores)
                    events += TrucoEvent.HandDealt(nv.handNumber, nv.mode, nv.dealer, nv.mano, nv.seats.map { it.player })
                }
                nv to events
            }
            is TrucoAction.Cantar -> {
                val myTeam = view.seats[seat].team
                view.copy(pendingCanto = PendingCanto(action.canto, actor, myTeam, 1 - myTeam), turn = null) to
                    listOf(TrucoEvent.CantoCalled(actor, action.canto))
            }
            TrucoAction.Quiero, TrucoAction.NoQuiero -> {
                val p = view.pendingCanto ?: return view to emptyList()
                val quiero = action == TrucoAction.Quiero
                val events = mutableListOf<TrucoEvent>(TrucoEvent.CantoAnswered(actor, p.canto, quiero))
                var nv = view.copy(pendingCanto = null, turn = p.calledBy)
                if (p.canto in setOf(Canto.TRUCO, Canto.RETRUCO, Canto.VALE_CUATRO) && quiero) {
                    nv = nv.copy(trucoLevel = p.canto, handValue = view.handValue + 1)
                }
                if (p.canto == Canto.ENVIDO || p.canto == Canto.FLOR) {
                    nv = nv.copy(envidoClosed = true)
                    events += TrucoEvent.EnvidoResolved(
                        view.seats.map { EnvidoDeclaration(it.player, 20 + it.seat * 2) }, winnerTeam = 1, points = if (quiero) 2 else 1, accepted = quiero,
                    )
                }
                nv to events
            }
            TrucoAction.IrseAlMazo, TrucoAction.ConFlorMeAchico -> {
                val other = 1 - view.seats[seat].team
                val scores = view.teamScores.toMutableList().also { it[other] = it[other] + 1 }
                val nv = freshHand(view, scores)
                nv to listOf(
                    TrucoEvent.WentToMazo(actor),
                    TrucoEvent.HandWon(other, 1, "mazo"),
                    TrucoEvent.ScoreChanged(scores),
                    TrucoEvent.HandDealt(nv.handNumber, nv.mode, nv.dealer, nv.mano, nv.seats.map { it.player }),
                )
            }
        }
    }

    private val deck = Suit.entries.flatMap { s -> listOf(1, 2, 3, 4, 5, 6, 7, 10, 11, 12).map { Card(it, s) } }

    private fun freshHand(view: TrucoView, scores: List<Int>): TrucoView {
        val n = view.seats.size
        val shuffled = deck.shuffled()
        val seats = view.seats.mapIndexed { i, s ->
            val hand = shuffled.subList(i * 3, i * 3 + 3)
            s.copy(cardsInHand = 3, hand = hand)
        }
        val finished = scores.any { it >= view.targetScore }
        return view.copy(
            seats = seats,
            teamScores = scores,
            handNumber = view.handNumber + 1,
            tricks = emptyList(),
            trucoLevel = null,
            handValue = 1,
            pendingCanto = null,
            envidoClosed = false,
            turn = if (finished) null else seats[(view.handNumber + 1) % n].player,
            mano = seats[(view.handNumber + 1) % n].player,
            dealer = seats[view.handNumber % n].player,
            finished = finished,
            winnerTeam = if (finished) scores.indexOf(scores.max()) else null,
        )
    }
}
