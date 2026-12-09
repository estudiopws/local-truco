package com.localtruco.games.truco

import kotlin.random.Random

/**
 * A simple rule-based player for the practice table. It decides only from the player's own
 * [TrucoView] (never other hands) and only ever returns one of [TrucoView.legalActions].
 * Pure: the same view and the same [Random] give the same choice.
 */
object TrucoBot {

    fun choose(view: TrucoView, random: Random): TrucoAction? {
        val legal = view.legalActions
        if (legal.isEmpty()) return null
        val me = view.viewer ?: return null
        val mySeat = view.seats.first { it.player == me }
        val hand = mySeat.hand.orEmpty()
        val myTeam = mySeat.team

        fun has(a: TrucoAction) = a in legal
        fun cantar(c: Canto) = TrucoAction.Cantar(c).takeIf(::has)

        val envido = if (hand.isNotEmpty()) Cards.envidoPoints(hand) else 0
        val strength = handStrength(view, hand)

        // Answer a pending call.
        view.pendingCanto?.let { pending ->
            return when (pending.canto) {
                Canto.FLOR, Canto.CONTRAFLOR, Canto.CONTRAFLOR_AL_RESTO -> {
                    val flor = if (Cards.hasFlor(hand)) Cards.florPoints(hand) else 0
                    when {
                        flor >= 32 -> cantar(Canto.CONTRAFLOR_AL_RESTO) ?: cantar(Canto.CONTRAFLOR)
                        flor >= 28 -> cantar(Canto.CONTRAFLOR)
                        else -> null
                    } ?: when {
                        flor >= 25 && has(TrucoAction.Quiero) -> TrucoAction.Quiero
                        has(TrucoAction.ConFlorMeAchico) -> TrucoAction.ConFlorMeAchico
                        has(TrucoAction.Quiero) -> TrucoAction.Quiero
                        else -> legal.first()
                    }
                }

                Canto.ENVIDO, Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO -> {
                    // A flor always beats an envido.
                    cantar(Canto.FLOR) ?: when {
                        envido >= 32 && pending.canto != Canto.FALTA_ENVIDO ->
                            cantar(Canto.FALTA_ENVIDO) ?: cantar(Canto.REAL_ENVIDO) ?: quiero(legal)
                        envido >= 30 && pending.canto == Canto.ENVIDO ->
                            cantar(Canto.REAL_ENVIDO) ?: quiero(legal)
                        envido >= 27 -> quiero(legal)
                        envido >= 25 && pending.canto == Canto.ENVIDO && random.nextInt(2) == 0 -> quiero(legal)
                        else -> noQuiero(legal)
                    }
                }

                Canto.TRUCO, Canto.RETRUCO, Canto.VALE_CUATRO -> {
                    // "El envido está primero": answer a truco with envido when worth it.
                    val envidoFirst = when {
                        Cards.hasFlor(hand) -> cantar(Canto.FLOR)
                        envido >= 29 -> cantar(Canto.ENVIDO)
                        else -> null
                    }
                    envidoFirst ?: when {
                        strength >= 0.80 -> raise(pending.canto, ::cantar) ?: quiero(legal)
                        strength >= 0.50 -> quiero(legal)
                        strength >= 0.40 && random.nextInt(3) == 0 -> quiero(legal)
                        else -> noQuiero(legal)
                    }
                }
            }
        }

        // My turn: sing flor first, maybe envido, maybe truco, then play a card.
        cantar(Canto.FLOR)?.let { return it }
        if (envido >= 31) cantar(Canto.REAL_ENVIDO)?.let { return it }
        if (envido >= 27 || (envido >= 24 && random.nextInt(4) == 0)) cantar(Canto.ENVIDO)?.let { return it }

        val trucoCall = cantar(Canto.TRUCO) ?: cantar(Canto.RETRUCO) ?: cantar(Canto.VALE_CUATRO)
        if (trucoCall != null) {
            val bluff = random.nextInt(12) == 0
            if (strength >= 0.75 || bluff) return trucoCall
        }

        return playCard(view, hand, myTeam, legal) ?: legal.first { it !is TrucoAction.IrseAlMazo }
    }

    private fun quiero(legal: List<TrucoAction>) = TrucoAction.Quiero.takeIf { it in legal } ?: legal.first()
    private fun noQuiero(legal: List<TrucoAction>) = TrucoAction.NoQuiero.takeIf { it in legal } ?: quiero(legal)

    private fun raise(current: Canto, cantar: (Canto) -> TrucoAction?): TrucoAction? = when (current) {
        Canto.TRUCO -> cantar(Canto.RETRUCO)
        Canto.RETRUCO -> cantar(Canto.VALE_CUATRO)
        else -> null
    }

    /**
     * 0..1 estimate of how good the remaining cards are for the truco, counting tricks already won.
     */
    private fun handStrength(view: TrucoView, hand: List<Card>): Double {
        val myTeam = view.seats.firstOrNull { it.player == view.viewer }?.team ?: return 0.0
        val wonTricks = view.tricks.count { it.complete && it.winnerTeam == myTeam }
        val lostTricks = view.tricks.count { it.complete && !it.parda && it.winnerTeam != null && it.winnerTeam != myTeam }
        val cardScore = if (hand.isEmpty()) 0.0 else hand.map { Cards.trickRank(it) / 14.0 }.sorted().reversed()
            .let { ranks -> ranks[0] * 0.6 + ranks.drop(1).take(1).sumOf { it } * 0.4 }
        return (cardScore + wonTricks * 0.25 - lostTricks * 0.25).coerceIn(0.0, 1.0)
    }

    private fun playCard(view: TrucoView, hand: List<Card>, myTeam: Int, legal: List<TrucoAction>): TrucoAction? {
        val playable = legal.filterIsInstance<TrucoAction.PlayCard>().map { it.card }
        if (playable.isEmpty()) return null
        val byRank = playable.sortedBy { Cards.trickRank(it) }
        val current = view.tricks.lastOrNull()?.takeIf { !it.complete && it.plays.isNotEmpty() }

        val card = if (current == null) {
            // Leading: open with a middle card, keep the best one for later.
            if (byRank.size >= 3) byRank[1] else byRank.last()
        } else {
            val teamOf = view.seats.associate { it.player to it.team }
            val best = current.plays.maxOf { Cards.trickRank(it.card) }
            val partnerWinning = current.plays
                .filter { Cards.trickRank(it.card) == best }
                .all { teamOf[it.player] == myTeam }
            if (partnerWinning) {
                byRank.first()
            } else {
                byRank.firstOrNull { Cards.trickRank(it) > best } // cheapest card that wins
                    ?: byRank.firstOrNull { Cards.trickRank(it) == best } // at least make it parda
                    ?: byRank.first() // can't win: throw the lowest
            }
        }
        return TrucoAction.PlayCard(card)
    }
}
