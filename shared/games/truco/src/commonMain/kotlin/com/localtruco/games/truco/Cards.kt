package com.localtruco.games.truco

/** Deck, trick ranking and envido/flor values. Pure functions. */
internal object Cards {
    val RANKS: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7, 10, 11, 12)

    /** The 40-card Spanish deck in a fixed canonical order. */
    val DECK: List<Card> = Suit.entries.flatMap { suit -> RANKS.map { Card(it, suit) } }

    /** Trick strength: higher beats lower, equal values tie (parda). 14 = 1 de espadas ... 1 = all 4s. */
    fun trickRank(card: Card): Int = when {
        card.rank == 1 && card.suit == Suit.ESPADAS -> 14
        card.rank == 1 && card.suit == Suit.BASTOS -> 13
        card.rank == 7 && card.suit == Suit.ESPADAS -> 12
        card.rank == 7 && card.suit == Suit.OROS -> 11
        card.rank == 3 -> 10
        card.rank == 2 -> 9
        card.rank == 1 -> 8 // 1 oros, 1 copas
        card.rank == 12 -> 7
        card.rank == 11 -> 6
        card.rank == 10 -> 5
        card.rank == 7 -> 4 // 7 copas, 7 bastos
        card.rank == 6 -> 3
        card.rank == 5 -> 2
        card.rank == 4 -> 1
        else -> error("invalid card $card")
    }

    /** Envido/flor value of one card: 1..7 face value, 10/11/12 count 0. */
    fun envidoCardValue(card: Card): Int = if (card.rank <= 7) card.rank else 0

    /**
     * Envido points of a hand (0..33): two cards of the same suit score 20 + both values (with three of a
     * suit, the best two are used); otherwise the highest single card value.
     */
    fun envidoPoints(cards: List<Card>): Int {
        var best = cards.maxOfOrNull { envidoCardValue(it) } ?: 0
        for ((_, group) in cards.groupBy { it.suit }) {
            if (group.size >= 2) {
                val top2 = group.map { envidoCardValue(it) }.sortedDescending().take(2).sum()
                best = maxOf(best, 20 + top2)
            }
        }
        return best
    }

    fun hasFlor(cards: List<Card>): Boolean = cards.size == 3 && cards.all { it.suit == cards[0].suit }

    /** Flor points: 20 + the three values (20..38). */
    fun florPoints(cards: List<Card>): Int = 20 + cards.sumOf { envidoCardValue(it) }
}
