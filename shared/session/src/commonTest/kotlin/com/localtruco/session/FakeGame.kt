package com.localtruco.session

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.GameDefinition
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameResult
import com.localtruco.engine.GameSetup
import com.localtruco.engine.OptionSpec
import com.localtruco.engine.PlayerId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

/**
 * Tiny test game. Players take turns adding 1..3 to their team's total. On their turn a player may
 * instead "call", after which any player of the other teams must respond (accept / decline) — this
 * mirrors Truco's "quiero / no quiero" where any opponent may answer. First team to reach the
 * target wins. Each player has a secret number (the "hand") visible only to them and spectators.
 */
@Serializable
data class FState(
    val players: List<PlayerId>,
    val teamCount: Int,
    val turn: Int = 0,
    val totals: List<Int>,
    val target: Int,
    val callBy: Int? = null,
    val secrets: List<Int>,
)

@Serializable
sealed interface FAction {
    @Serializable
    @SerialName("add")
    data class Add(val n: Int) : FAction

    @Serializable
    @SerialName("call")
    data object Call : FAction

    @Serializable
    @SerialName("respond")
    data class Respond(val accept: Boolean) : FAction
}

@Serializable
data class FView(val totals: List<Int>, val turn: Int, val callBy: Int?, val secrets: Map<String, Int>)

@Serializable
data class FEvent(val text: String)

object FakeGame : GameDefinition<FState, FAction, FView, FEvent> {
    val TARGET = OptionSpec.Choice("target", "Target", listOf(5, 10, 20), 10)
    val CALLS = OptionSpec.Toggle("calls", "Calls", true)

    override val id = "fake"
    override val displayName = "Fake"
    override val formats = listOf(
        GameFormat("1v1", "1 vs 1", 2, 2),
        GameFormat("2v2", "2 vs 2", 4, 2),
    )
    override val optionSpecs = listOf(TARGET, CALLS)

    override fun initialState(setup: GameSetup, seed: Long): FState {
        val rnd = Random(seed)
        return FState(
            players = setup.players,
            teamCount = setup.format.teamCount,
            totals = List(setup.format.teamCount) { 0 },
            target = setup.options.int(TARGET),
            secrets = setup.players.map { rnd.nextInt(100) },
        )
    }

    private fun team(state: FState, seat: Int) = seat % state.teamCount

    override fun legalActions(state: FState, player: PlayerId): List<FAction> {
        if (result(state) != null) return emptyList()
        val seat = state.players.indexOf(player)
        if (seat < 0) return emptyList()
        val caller = state.callBy
        if (caller != null) {
            return if (team(state, seat) != team(state, caller)) listOf(FAction.Respond(true), FAction.Respond(false)) else emptyList()
        }
        if (state.turn != seat) return emptyList()
        return listOf(FAction.Add(1), FAction.Add(2), FAction.Add(3), FAction.Call)
    }

    override fun apply(state: FState, actor: PlayerId, action: FAction): ApplyResult<FState, FEvent> {
        if (action !in legalActions(state, actor)) return ApplyResult.Rejected("Illegal action")
        val seat = state.players.indexOf(actor)
        val next = (state.turn + 1) % state.players.size
        return when (action) {
            is FAction.Add -> {
                val totals = state.totals.toMutableList().also { it[team(state, seat)] += action.n }
                ApplyResult.Ok(state.copy(totals = totals, turn = next), listOf(FEvent("$actor+${action.n}")))
            }
            FAction.Call -> ApplyResult.Ok(state.copy(callBy = seat), listOf(FEvent("$actor called")))
            is FAction.Respond -> {
                val callerTeam = team(state, state.callBy!!)
                val totals = state.totals.toMutableList().also { it[callerTeam] += if (action.accept) 1 else 2 }
                ApplyResult.Ok(state.copy(totals = totals, callBy = null, turn = next), listOf(FEvent("$actor responded")))
            }
        }
    }

    override fun awaitingPlayers(state: FState): Set<PlayerId> {
        if (result(state) != null) return emptySet()
        val caller = state.callBy
        if (caller != null) {
            return state.players.filterIndexed { i, _ -> team(state, i) != team(state, caller) }.toSet()
        }
        return setOf(state.players[state.turn])
    }

    override fun viewFor(state: FState, player: PlayerId): FView {
        val seat = state.players.indexOf(player)
        val secrets = if (seat >= 0) mapOf(player.value to state.secrets[seat]) else emptyMap()
        return FView(state.totals, state.turn, state.callBy, secrets)
    }

    override fun spectatorView(state: FState): FView =
        FView(state.totals, state.turn, state.callBy, state.players.mapIndexed { i, p -> p.value to state.secrets[i] }.toMap())

    override fun result(state: FState): GameResult? {
        val winner = state.totals.indexOfFirst { it >= state.target }
        return if (winner >= 0) GameResult(winner, state.totals) else null
    }

    override val stateSerializer: KSerializer<FState> = FState.serializer()
    override val actionSerializer: KSerializer<FAction> = FAction.serializer()
    override val viewSerializer: KSerializer<FView> = FView.serializer()
    override val eventSerializer: KSerializer<FEvent> = FEvent.serializer()
}
