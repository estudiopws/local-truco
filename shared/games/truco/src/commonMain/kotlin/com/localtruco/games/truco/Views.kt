package com.localtruco.games.truco

import com.localtruco.engine.PlayerId

/** Projections of [TrucoState] for players and spectators. */
internal object Views {
    fun build(state: TrucoState, viewerSeat: Int?, spectator: Boolean): TrucoView {
        val h = state.hand
        val players = state.players
        val seats = players.mapIndexed { seat, id ->
            SeatView(
                seat = seat,
                player = id,
                team = teamOf(seat),
                cardsInHand = h.cards[seat].size,
                hand = if (spectator || seat == viewerSeat) h.cards[seat] else null,
                inHand = seat in h.participants,
            )
        }
        val tricks = h.tricks.mapIndexed { i, t ->
            TrickView(
                index = i,
                plays = t.plays.map { PlayView(players[it.seat], it.card) },
                winner = t.winnerSeat?.let { players[it] },
                winnerTeam = t.winnerTeam,
                parda = t.parda,
                complete = t.complete,
            )
        }
        return TrucoView(
            viewer = viewerSeat?.let { players[it] },
            seats = seats,
            teamCount = 2,
            teamScores = state.teamScores,
            targetScore = state.target,
            florEnabled = state.florEnabled,
            handNumber = state.handNumber,
            mode = h.mode,
            picaPicaPair = h.picaPicaPair,
            picaPicaPairs = if (h.mode == HandMode.PICA_PICA) HandFlow.picaPicaPairs(players.size, state.roundDealer) else emptyList(),
            dealer = players[h.dealer],
            mano = players[h.mano],
            turn = if (state.finished || h.pending != null) null else players[h.turn],
            tricks = tricks,
            trucoLevel = Truco.cantoOfLevel(h.trucoLevel),
            handValue = HandFlow.handValue(h),
            pendingCanto = h.pending?.let { PendingCanto(it.canto, players[it.calledBy], it.callingTeam, it.respondingTeam) },
            envidoClosed = h.envidoDone || h.tricks.size > 1 || h.trucoLevel > 0,
            legalActions = if (viewerSeat == null) emptyList() else Rules.legal(state, viewerSeat),
            finished = state.finished,
            winnerTeam = state.winnerTeam,
        )
    }

    fun forPlayer(state: TrucoState, player: PlayerId): TrucoView {
        val seat = state.players.indexOf(player)
        return build(state, if (seat >= 0) seat else null, spectator = false)
    }
}
