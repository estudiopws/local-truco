package com.localtruco.games.truco

/** Envido and flor: legality helpers, values and resolution. */
internal object Envido {
    val ENVIDO_FAMILY = setOf(Canto.ENVIDO, Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO)
    val FLOR_FAMILY = setOf(Canto.FLOR, Canto.CONTRAFLOR, Canto.CONTRAFLOR_AL_RESTO)

    /** Max times ENVIDO and REAL_ENVIDO may each appear in one envido chain. */
    const val MAX_REPEAT = 2

    /** Falta envido (and contraflor al resto base): points the leading team needs to reach the target. */
    fun faltaValue(state: TrucoState): Int = state.target - state.teamScores.max()

    /** Calls that may follow [chain] (the first bet when empty). */
    fun nextEnvidoCalls(chain: List<Canto>): List<Canto> {
        if (chain.isEmpty()) return listOf(Canto.ENVIDO, Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO)
        val envidos = chain.count { it == Canto.ENVIDO }
        val reales = chain.count { it == Canto.REAL_ENVIDO }
        return when (chain.last()) {
            Canto.ENVIDO -> buildList {
                if (envidos < MAX_REPEAT) add(Canto.ENVIDO)
                if (reales < MAX_REPEAT) add(Canto.REAL_ENVIDO)
                add(Canto.FALTA_ENVIDO)
            }
            Canto.REAL_ENVIDO -> buildList {
                if (reales < MAX_REPEAT) add(Canto.REAL_ENVIDO)
                add(Canto.FALTA_ENVIDO)
            }
            else -> emptyList()
        }
    }

    /** Value of an accepted envido chain. */
    fun acceptedValue(chain: List<Canto>, falta: Int): Int =
        if (Canto.FALTA_ENVIDO in chain) falta
        else chain.sumOf { if (it == Canto.ENVIDO) 2 else 3 }

    /** Value the caller scores when the last call of [chain] is refused: previous accepted total, or 1. */
    fun refusedValue(chain: List<Canto>, falta: Int): Int {
        val previous = chain.dropLast(1)
        return if (previous.isEmpty()) 1 else acceptedValue(previous, falta)
    }

    /** True if [seat] may make the first envido bet now (trick 1, before playing, no truco accepted yet). */
    fun canOpenEnvido(h: HandState, seat: Int): Boolean =
        h.tricks.size == 1 && !HandFlow.hasPlayedFirstCard(h, seat) && !h.envidoDone &&
            h.envidoChain.isEmpty() && h.florChain.isEmpty() && h.trucoLevel == 0

    /** True if [seat] may sing flor now. */
    fun canSingFlor(state: TrucoState, seat: Int): Boolean {
        val h = state.hand
        return state.florEnabled && Cards.hasFlor(h.dealt[seat]) && h.tricks.size == 1 &&
            !HandFlow.hasPlayedFirstCard(h, seat) && !h.envidoDone && h.florChain.isEmpty()
    }

    fun florHolders(state: TrucoState, team: Int? = null): List<Int> =
        state.hand.participants.filter { Cards.hasFlor(state.hand.dealt[it]) && (team == null || teamOf(it) == team) }

    /** Automatic envido showdown in order from the mano; ties go to the player nearest the mano. */
    fun envidoShowdown(tx: Tx): Pair<List<EnvidoDeclaration>, Int> {
        val h = tx.hand
        val decls = h.participants.map { EnvidoDeclaration(tx.player(it), Cards.envidoPoints(h.dealt[it])) }
        var bestIdx = 0
        decls.forEachIndexed { i, d -> if (d.points > decls[bestIdx].points) bestIdx = i }
        return decls to teamOf(h.participants[bestIdx])
    }

    fun florShowdown(tx: Tx): Pair<List<EnvidoDeclaration>, Int> {
        val holders = florHolders(tx.state)
        val decls = holders.map { EnvidoDeclaration(tx.player(it), Cards.florPoints(tx.hand.dealt[it])) }
        var bestIdx = 0
        decls.forEachIndexed { i, d -> if (d.points > decls[bestIdx].points) bestIdx = i }
        return decls to teamOf(holders[bestIdx])
    }

    /** Closes envido/flor for the hand and restores a truco interrupted by it. */
    private fun closePhase(tx: Tx) {
        val h = tx.hand
        tx.hand = h.copy(
            envidoDone = true,
            envidoChain = emptyList(),
            florChain = emptyList(),
            pending = h.suspendedTruco,
            suspendedTruco = null,
        )
    }

    // ---- envido ----

    fun callEnvido(tx: Tx, seat: Int, canto: Canto) {
        val h = tx.hand
        val team = teamOf(seat)
        val call = PendingCall(canto, seat, team, otherTeam(team))
        val p = h.pending
        tx.hand = when {
            p != null && p.canto in Truco.FAMILY -> h.copy(suspendedTruco = p, pending = call, envidoChain = listOf(canto))
            p != null -> h.copy(pending = call, envidoChain = h.envidoChain + canto)
            else -> h.copy(pending = call, envidoChain = listOf(canto))
        }
        tx.events += TrucoEvent.CantoCalled(tx.player(seat), canto)
    }

    fun answerEnvido(tx: Tx, seat: Int, quiero: Boolean) {
        val h = tx.hand
        val p = h.pending!!
        val falta = faltaValue(tx.state)
        tx.events += TrucoEvent.CantoAnswered(tx.player(seat), p.canto, quiero)
        val chain = h.envidoChain
        closePhase(tx)
        if (quiero) {
            val (decls, winner) = envidoShowdown(tx)
            val points = acceptedValue(chain, falta)
            tx.events += TrucoEvent.EnvidoResolved(decls, winner, points, accepted = true)
            HandFlow.award(tx, winner, points)
        } else {
            val points = refusedValue(chain, falta)
            tx.events += TrucoEvent.EnvidoResolved(emptyList(), p.callingTeam, points, accepted = false)
            HandFlow.award(tx, p.callingTeam, points)
        }
    }

    // ---- flor ----

    /** Sing flor. Cancels a pending envido. Scores at once if the other team holds no flor. */
    fun singFlor(tx: Tx, seat: Int) {
        var h = tx.hand
        val team = teamOf(seat)
        val p = h.pending
        if (p != null && p.canto in Truco.FAMILY) h = h.copy(suspendedTruco = p, pending = null)
        if (p != null && p.canto in ENVIDO_FAMILY) h = h.copy(pending = null, envidoChain = emptyList())
        tx.hand = h
        tx.events += TrucoEvent.CantoCalled(tx.player(seat), Canto.FLOR)
        val ownFlors = florHolders(tx.state, team)
        if (florHolders(tx.state, otherTeam(team)).isEmpty()) {
            val decls = ownFlors.map { EnvidoDeclaration(tx.player(it), Cards.florPoints(h.dealt[it])) }
            val points = 3 * ownFlors.size
            closePhase(tx)
            tx.events += TrucoEvent.FlorResolved(decls, team, points)
            HandFlow.award(tx, team, points)
        } else {
            tx.hand = h.copy(pending = PendingCall(Canto.FLOR, seat, team, otherTeam(team)), florChain = listOf(Canto.FLOR))
        }
    }

    fun nextFlorCalls(chain: List<Canto>): List<Canto> = when (chain.lastOrNull()) {
        Canto.FLOR -> listOf(Canto.CONTRAFLOR, Canto.CONTRAFLOR_AL_RESTO)
        Canto.CONTRAFLOR -> listOf(Canto.CONTRAFLOR_AL_RESTO)
        else -> emptyList()
    }

    fun raiseFlor(tx: Tx, seat: Int, canto: Canto) {
        val h = tx.hand
        val team = teamOf(seat)
        tx.hand = h.copy(pending = PendingCall(canto, seat, team, otherTeam(team)), florChain = h.florChain + canto)
        tx.events += TrucoEvent.CantoCalled(tx.player(seat), canto)
    }

    /** Quiero: flor showdown. FLOR = 3 per flor; CONTRAFLOR = 6 per flor; AL_RESTO = falta + 3 per flor. */
    fun acceptFlor(tx: Tx, seat: Int) {
        val p = tx.hand.pending!!
        val falta = faltaValue(tx.state)
        val base = 3 * florHolders(tx.state).size
        val points = when (p.canto) {
            Canto.FLOR -> base
            Canto.CONTRAFLOR -> 2 * base
            else -> falta + base
        }
        tx.events += TrucoEvent.CantoAnswered(tx.player(seat), p.canto, true)
        val (decls, winner) = florShowdown(tx)
        closePhase(tx)
        tx.events += TrucoEvent.FlorResolved(decls, winner, points)
        HandFlow.award(tx, winner, points)
    }

    /** Con flor me achico: the calling team scores 3 per flor it holds, plus 1. */
    fun achicarse(tx: Tx, seat: Int) {
        val p = tx.hand.pending!!
        val points = 3 * florHolders(tx.state, p.callingTeam).size + 1
        tx.events += TrucoEvent.CantoAnswered(tx.player(seat), p.canto, false)
        closePhase(tx)
        tx.events += TrucoEvent.FlorResolved(emptyList(), p.callingTeam, points)
        HandFlow.award(tx, p.callingTeam, points)
    }
}
