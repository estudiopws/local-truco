package com.localtruco.games.truco

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CardsTest {
    @Test
    fun deckHas40DistinctCards() {
        assertEquals(40, Cards.DECK.toSet().size)
        assertTrue(Cards.DECK.none { it.rank in 8..9 })
    }

    @Test
    fun trickRankingOrder() {
        val order = listOf(
            listOf("1e"), listOf("1b"), listOf("7e"), listOf("7o"),
            listOf("3e", "3b", "3o", "3c"), listOf("2e", "2b", "2o", "2c"), listOf("1o", "1c"),
            listOf("12e", "12b", "12o", "12c"), listOf("11e", "11b", "11o", "11c"), listOf("10e", "10b", "10o", "10c"),
            listOf("7c", "7b"), listOf("6e", "6b", "6o", "6c"), listOf("5e", "5b", "5o", "5c"), listOf("4e", "4b", "4o", "4c"),
        )
        assertEquals(40, order.flatten().size)
        order.forEachIndexed { i, row ->
            val ranks = row.map { Cards.trickRank(c(it)) }.toSet()
            assertEquals(1, ranks.size, "row $row ties")
            if (i > 0) assertTrue(Cards.trickRank(c(order[i - 1][0])) > ranks.single(), "${order[i - 1]} beats $row")
        }
    }

    @Test
    fun envidoValues() {
        assertEquals(33, Cards.envidoPoints(cards("7o 6o 1e")))
        assertEquals(20, Cards.envidoPoints(cards("10c 12c 7o")))
        assertEquals(27, Cards.envidoPoints(cards("7c 12c 5o")))
        assertEquals(7, Cards.envidoPoints(cards("7c 6o 5e")))
        assertEquals(0, Cards.envidoPoints(cards("10c 11o 12e")))
        assertEquals(4, Cards.envidoPoints(cards("10c 4o 12e")))
        // Three of a suit uses the best two for envido.
        assertEquals(33, Cards.envidoPoints(cards("7b 6b 5b")))
        assertEquals(25, Cards.envidoPoints(cards("12b 5b 11b")))
    }

    @Test
    fun florDetectionAndValue() {
        assertTrue(Cards.hasFlor(cards("7b 6b 5b")))
        assertFalse(Cards.hasFlor(cards("7b 6b 5o")))
        assertEquals(38, Cards.florPoints(cards("7b 6b 5b")))
        assertEquals(20, Cards.florPoints(cards("10b 11b 12b")))
    }
}
