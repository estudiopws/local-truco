package com.localtruco.games.truco

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.PlayerId

/** Legal actions, awaited players and action dispatch. */
internal object Rules {
    /** Seats allowed to answer the pending call. Flor duels are answered only by flor holders. */
    fun responders(state: TrucoState): List<Int> {
        val p = state.hand.pending ?: return emptyList()
        return state.hand.participants.filter { seat ->
            teamOf(seat) == p.respondingTeam &&
                (p.canto !in Envido.FLOR_FAMILY || Cards.hasFlor(state.hand.dealt[seat]))
        }
    }

    fun awaiting(state: TrucoState): List<Int> = when {
        state.finished -> emptyList()
        state.hand.pending != null -> responders(state)
        else -> listOf(state.hand.turn)
    }

    fun legal(state: TrucoState, seat: Int): List<TrucoAction> {
        if (state.finished || seat !in state.hand.participants) return emptyList()
        val h = state.hand
        val p = h.pending
        val out = mutableListOf<TrucoAction>()
        if (p != null) {
            if (seat !in responders(state)) return emptyList()
            when (p.canto) {
                in Truco.FAMILY -> {
                    out += TrucoAction.Quiero
                    out += TrucoAction.NoQuiero
                    Truco.cantoOfLevel(Truco.levelOf(p.canto) + 1)?.let { out += TrucoAction.Cantar(it) }
                    // El envido está primero: answer a first truco with envido/flor during trick 1.
                    if (p.canto == Canto.TRUCO) {
                        if (Envido.canOpenEnvido(h, seat)) Envido.nextEnvidoCalls(emptyList()).forEach { out += TrucoAction.Cantar(it) }
                        if (Envido.canSingFlor(state, seat)) out += TrucoAction.Cantar(Canto.FLOR)
                    }
                }
                in Envido.ENVIDO_FAMILY -> {
                    out += TrucoAction.Quiero
                    out += TrucoAction.NoQuiero
                    Envido.nextEnvidoCalls(h.envidoChain).forEach { out += TrucoAction.Cantar(it) }
                    if (Envido.canSingFlor(state, seat)) out += TrucoAction.Cantar(Canto.FLOR)
                }
                else -> {
                    out += TrucoAction.Quiero
                    out += TrucoAction.ConFlorMeAchico
                    Envido.nextFlorCalls(h.florChain).forEach { out += TrucoAction.Cantar(it) }
                }
            }
            return out
        }
        if (h.turn != seat) return emptyList()
        h.cards[seat].forEach { out += TrucoAction.PlayCard(it) }
        Truco.callableOnTurn(h, seat)?.let { out += TrucoAction.Cantar(it) }
        if (Envido.canOpenEnvido(h, seat)) Envido.nextEnvidoCalls(emptyList()).forEach { out += TrucoAction.Cantar(it) }
        if (Envido.canSingFlor(state, seat)) out += TrucoAction.Cantar(Canto.FLOR)
        out += TrucoAction.IrseAlMazo
        return out
    }

    fun apply(state: TrucoState, actor: PlayerId, action: TrucoAction): ApplyResult<TrucoState, TrucoEvent> {
        if (state.finished) return ApplyResult.Rejected("game is over")
        val seat = state.players.indexOf(actor)
        if (seat < 0) return ApplyResult.Rejected("unknown player $actor")
        if (action !in legal(state, seat)) return ApplyResult.Rejected("illegal action $action for $actor")
        val tx = Tx(state)
        val pending = state.hand.pending
        when (action) {
            is TrucoAction.PlayCard -> HandFlow.playCard(tx, seat, action.card)
            is TrucoAction.IrseAlMazo -> {
                tx.events += TrucoEvent.WentToMazo(actor)
                HandFlow.endHand(tx, otherTeam(teamOf(seat)), HandFlow.handValue(state.hand), "mazo")
            }
            is TrucoAction.Cantar -> when (action.canto) {
                in Truco.FAMILY -> Truco.call(tx, seat, action.canto)
                in Envido.ENVIDO_FAMILY -> Envido.callEnvido(tx, seat, action.canto)
                Canto.FLOR -> Envido.singFlor(tx, seat)
                else -> Envido.raiseFlor(tx, seat, action.canto)
            }
            is TrucoAction.Quiero, is TrucoAction.NoQuiero -> {
                val quiero = action is TrucoAction.Quiero
                when (pending!!.canto) {
                    in Truco.FAMILY -> Truco.answer(tx, seat, quiero)
                    in Envido.ENVIDO_FAMILY -> Envido.answerEnvido(tx, seat, quiero)
                    else -> Envido.acceptFlor(tx, seat)
                }
            }
            is TrucoAction.ConFlorMeAchico -> Envido.achicarse(tx, seat)
        }
        return ApplyResult.Ok(tx.state, tx.events.toList())
    }
}
