package com.localtruco.games.truco

import kotlin.random.Random

/** Mutable wrapper used while applying one action: accumulates the new state and emitted events. */
internal class Tx(var state: TrucoState) {
    val events = mutableListOf<TrucoEvent>()
    var hand: HandState
        get() = state.hand
        set(value) { state = state.copy(hand = value) }

    fun player(seat: Int) = state.players[seat]
}

/** Dealing, trick resolution, hand end and scoring. */
internal object HandFlow {
    /** Score from which only redonda is played in 6-player games (within 5 of the target). */
    fun redondaOnly(state: TrucoState): Boolean = state.teamScores.any { it >= state.target - 5 }

    fun shuffledDeck(seed: Long, handNumber: Int): List<Card> {
        val mixed = seed xor (handNumber.toLong() * -7046029254386353131L)
        return Cards.DECK.shuffled(Random(mixed))
    }

    /** Builds a freshly dealt hand. */
    fun deal(playerCount: Int, seed: Long, handNumber: Int, mode: HandMode, roundDealer: Int, pair: Int?): HandState {
        val n = playerCount
        val dealer: Int
        val mano: Int
        val participants: List<Int>
        if (mode == HandMode.PICA_PICA) {
            val first = (roundDealer + 1) % n
            val a = (first + pair!!) % n
            val b = (a + 3) % n
            mano = a; dealer = b; participants = listOf(a, b)
        } else {
            dealer = roundDealer
            mano = (dealer + 1) % n
            participants = (0 until n).map { (mano + it) % n }
        }
        val deck = shuffledDeck(seed, handNumber)
        val cards = MutableList(n) { mutableListOf<Card>() }
        var i = 0
        repeat(3) { for (seat in participants) cards[seat].add(deck[i++]) }
        val frozen = cards.map { it.toList() }
        return HandState(
            mode = mode,
            dealer = dealer,
            mano = mano,
            participants = participants,
            picaPicaPair = if (mode == HandMode.PICA_PICA) pair else null,
            cards = frozen,
            dealt = frozen,
            tricks = listOf(Trick(leader = mano)),
            turn = mano,
        )
    }

    /** Pairs (mano seat, other seat) of the pica-pica round dealt by [roundDealer]. */
    fun picaPicaPairs(playerCount: Int, roundDealer: Int): List<Pair<Int, Int>> {
        val first = (roundDealer + 1) % playerCount
        return (0 until 3).map { k -> ((first + k) % playerCount) to ((first + k + 3) % playerCount) }
    }

    fun handDealtEvent(state: TrucoState): TrucoEvent.HandDealt {
        val h = state.hand
        return TrucoEvent.HandDealt(
            handNumber = state.handNumber,
            mode = h.mode,
            dealer = state.players[h.dealer],
            mano = state.players[h.mano],
            participants = h.participants.map { state.players[it] },
        )
    }

    /** Moves to the next deal: next pica-pica pair, or a new round with the next dealer. */
    fun dealNext(tx: Tx) {
        val s = tx.state
        val h = s.hand
        val n = s.playerCount
        val nextNumber = s.handNumber + 1
        val newHand: HandState
        var roundDealer = s.roundDealer
        if (n == 6 && h.mode == HandMode.PICA_PICA && h.picaPicaPair!! < 2 && !redondaOnly(s)) {
            newHand = deal(n, s.seed, nextNumber, HandMode.PICA_PICA, roundDealer, h.picaPicaPair + 1)
        } else {
            roundDealer = (roundDealer + 1) % n
            val mode = if (n == 6 && h.mode == HandMode.REDONDA && !redondaOnly(s)) HandMode.PICA_PICA else HandMode.REDONDA
            newHand = deal(n, s.seed, nextNumber, mode, roundDealer, if (mode == HandMode.PICA_PICA) 0 else null)
        }
        tx.state = s.copy(handNumber = nextNumber, roundDealer = roundDealer, hand = newHand)
        tx.events += handDealtEvent(tx.state)
    }

    /** Adds points; ends the game when a team reaches the target. Returns true if the game is over. */
    fun award(tx: Tx, team: Int, points: Int): Boolean {
        val scores = tx.state.teamScores.toMutableList()
        scores[team] += points
        tx.state = tx.state.copy(teamScores = scores)
        tx.events += TrucoEvent.ScoreChanged(scores.toList())
        if (scores[team] >= tx.state.target) {
            tx.state = tx.state.copy(winnerTeam = team)
            tx.events += TrucoEvent.GameWon(team, scores.toList())
            return true
        }
        return false
    }

    /** Ends the current hand: score it, then deal the next one unless the game ended. */
    fun endHand(tx: Tx, winnerTeam: Int, points: Int, reason: String) {
        tx.events += TrucoEvent.HandWon(winnerTeam, points, reason)
        if (!award(tx, winnerTeam, points)) dealNext(tx)
    }

    fun handValue(h: HandState): Int = h.trucoLevel + 1

    fun hasPlayedFirstCard(h: HandState, seat: Int): Boolean = h.tricks[0].plays.any { it.seat == seat }

    /** Plays [card] from the turn player's hand and resolves the trick / hand when complete. */
    fun playCard(tx: Tx, seat: Int, card: Card) {
        var h = tx.hand
        val trickIndex = h.tricks.size - 1
        val trick = h.tricks[trickIndex]
        val newCards = h.cards.toMutableList().also { it[seat] = it[seat] - card }
        val played = trick.copy(plays = trick.plays + Play(seat, card))
        tx.events += TrucoEvent.CardPlayed(tx.player(seat), card, trickIndex)
        val size = h.participants.size
        if (played.plays.size < size) {
            val leaderIdx = h.participants.indexOf(played.leader)
            val next = h.participants[(leaderIdx + played.plays.size) % size]
            tx.hand = h.copy(cards = newCards, tricks = h.tricks.dropLast(1) + played, turn = next)
            return
        }
        val resolved = resolveTrick(played)
        tx.events += TrucoEvent.TrickWon(
            trickIndex = trickIndex,
            winner = resolved.winnerSeat?.let { tx.player(it) },
            winnerTeam = resolved.winnerTeam,
            parda = resolved.parda,
        )
        val tricks = h.tricks.dropLast(1) + resolved
        h = h.copy(cards = newCards, tricks = tricks)
        tx.hand = h
        val winner = handWinner(tricks.map { if (it.parda) null else it.winnerTeam }, teamOf(h.mano))
        if (winner != null) {
            endHand(tx, winner, handValue(h), "tricks")
        } else {
            val leader = resolved.winnerSeat ?: resolved.leader
            tx.hand = h.copy(tricks = tricks + Trick(leader = leader), turn = leader)
        }
    }

    /**
     * Highest card wins. If all top cards belong to one team, the first player of that team who played a top
     * card wins the trick. Top cards from both teams make a parda.
     */
    fun resolveTrick(trick: Trick): Trick {
        val best = trick.plays.maxOf { Cards.trickRank(it.card) }
        val top = trick.plays.filter { Cards.trickRank(it.card) == best }
        val teams = top.map { teamOf(it.seat) }.toSet()
        return if (teams.size == 1) {
            trick.copy(winnerSeat = top.first().seat, winnerTeam = teams.single(), parda = false, complete = true)
        } else {
            trick.copy(winnerSeat = null, winnerTeam = null, parda = true, complete = true)
        }
    }

    /**
     * Winner of the hand given the completed tricks' results (team, or null for parda), or null if the hand
     * continues.
     */
    fun handWinner(results: List<Int?>, manoTeam: Int): Int? {
        for (team in 0..1) if (results.count { it == team } >= 2) return team
        return when (results.size) {
            1 -> null
            2 -> {
                val (r1, r2) = results
                when {
                    r1 == null && r2 != null -> r2 // trick 1 parda: trick 2 decides
                    r1 != null && r2 == null -> r1 // trick 2 parda: trick 1 winner
                    else -> null // split 1-1 or two pardas: play trick 3
                }
            }
            3 -> {
                val (r1, r2, r3) = results
                when {
                    r3 != null -> r3 // 1-1 then trick 3 decides; or P,P,X
                    r1 != null -> r1 // X,Y,P: winner of trick 1
                    else -> r2 ?: manoTeam // P,X,P cannot reach here (decided earlier); P,P,P: mano's team
                }
            }
            else -> error("too many tricks")
        }
    }
}
