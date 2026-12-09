package com.localtruco.games.truco

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.GameOptions
import com.localtruco.engine.GameSetup
import com.localtruco.engine.PlayerId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

class TrucoBotTest {

    private fun playBotGame(playerCount: Int, seed: Long, flor: Boolean): TrucoState {
        val format = TrucoGame.formats.first { it.playerCount == playerCount }
        val players = (0 until playerCount).map { PlayerId("p$it") }
        val options = GameOptions().with("flor", flor.toString()).with("target", "30")
        var state = TrucoGame.initialState(GameSetup(players, format, options), seed)
        val random = Random(seed)
        var steps = 0
        while (TrucoGame.result(state) == null) {
            val actor = TrucoGame.awaitingPlayers(state).minByOrNull { it.value }
                ?: fail("nobody to act but game not finished")
            val action = assertNotNull(TrucoBot.choose(TrucoGame.viewFor(state, actor), random), "bot passed")
            state = when (val r = TrucoGame.apply(state, actor, action)) {
                is ApplyResult.Ok -> r.state
                is ApplyResult.Rejected -> fail("bot chose illegal $action: ${r.reason}")
            }
            if (++steps > 5_000) fail("game did not finish")
        }
        return state
    }

    @Test
    fun botsFinishGamesWithOnlyLegalActions() {
        for (n in listOf(2, 4, 6)) for (seed in 1L..150L) {
            val end = playBotGame(n, seed * 31 + n, flor = seed % 3 != 0L)
            assertTrue(end.teamScores.max() >= 30)
        }
    }

    @Test
    fun botIsDeterministicForSameViewAndSeed() {
        val a = playBotGame(4, 42, flor = true)
        val b = playBotGame(4, 42, flor = true)
        assertTrue(a == b)
    }

    @Test
    fun botChoosesALegalOpeningAction() {
        val format = TrucoGame.FORMAT_2V2
        val players = (0 until 4).map { PlayerId("p$it") }
        val state = TrucoGame.initialState(GameSetup(players, format, GameOptions().with("flor", "false")), 7)
        val actor = TrucoGame.awaitingPlayers(state).first()
        val action = TrucoBot.choose(TrucoGame.viewFor(state, actor), Random(1))
        assertTrue(action in TrucoGame.legalActions(state, actor))
    }
}
