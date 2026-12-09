package com.localtruco.games.truco

/** Truco / retruco / vale cuatro. */
internal object Truco {
    val FAMILY = setOf(Canto.TRUCO, Canto.RETRUCO, Canto.VALE_CUATRO)

    fun levelOf(canto: Canto): Int = when (canto) {
        Canto.TRUCO -> 1
        Canto.RETRUCO -> 2
        Canto.VALE_CUATRO -> 3
        else -> error("not a truco call: $canto")
    }

    fun cantoOfLevel(level: Int): Canto? = when (level) {
        1 -> Canto.TRUCO
        2 -> Canto.RETRUCO
        3 -> Canto.VALE_CUATRO
        else -> null
    }

    /** The truco call the turn player may make now, if any: anyone before the first truco; then only the team that accepted. */
    fun callableOnTurn(h: HandState, seat: Int): Canto? = when {
        h.trucoLevel == 0 -> Canto.TRUCO
        h.trucoRaiseTeam == teamOf(seat) -> cantoOfLevel(h.trucoLevel + 1)
        else -> null
    }

    /** Call (on turn) or raise as a response ("quiero retruco"), which first accepts the pending call. */
    fun call(tx: Tx, seat: Int, canto: Canto) {
        var h = tx.hand
        val team = teamOf(seat)
        val p = h.pending
        if (p != null) {
            tx.events += TrucoEvent.CantoAnswered(tx.player(seat), p.canto, true)
            h = h.copy(trucoLevel = levelOf(p.canto), trucoRaiseTeam = team)
        }
        tx.hand = h.copy(pending = PendingCall(canto, seat, team, otherTeam(team)))
        tx.events += TrucoEvent.CantoCalled(tx.player(seat), canto)
    }

    fun answer(tx: Tx, seat: Int, quiero: Boolean) {
        val h = tx.hand
        val p = h.pending!!
        tx.events += TrucoEvent.CantoAnswered(tx.player(seat), p.canto, quiero)
        val level = levelOf(p.canto)
        if (quiero) {
            tx.hand = h.copy(pending = null, trucoLevel = level, trucoRaiseTeam = teamOf(seat))
        } else {
            // No quiero: the caller scores the previous value (truco 1, retruco 2, vale cuatro 3).
            HandFlow.endHand(tx, p.callingTeam, level, "noQuiero")
        }
    }
}
