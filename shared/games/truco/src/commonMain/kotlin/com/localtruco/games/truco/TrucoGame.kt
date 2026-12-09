package com.localtruco.games.truco

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.GameDefinition
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameResult
import com.localtruco.engine.GameSetup
import com.localtruco.engine.OptionSpec
import com.localtruco.engine.PlayerId
import kotlinx.serialization.KSerializer

/**
 * Truco Argentino plugin. See docs/games/truco.md for the rules and the decisions taken.
 *
 * Seats: team = seat % 2; play goes by increasing seat index. The first hand is dealt by the last seat, so
 * seat 0 is mano of hand 1; the deal then rotates by one seat per hand (a pica-pica round counts as one).
 */
object TrucoGame : GameDefinition<TrucoState, TrucoAction, TrucoView, TrucoEvent> {
    val FORMAT_1V1 = GameFormat("1v1", "1 vs 1", playerCount = 2, teamCount = 2)
    val FORMAT_2V2 = GameFormat("2v2", "2 vs 2", playerCount = 4, teamCount = 2)
    val FORMAT_3V3 = GameFormat("3v3", "3 vs 3", playerCount = 6, teamCount = 2)

    val OPTION_FLOR = OptionSpec.Toggle("flor", "Flor", default = true)
    val OPTION_TARGET = OptionSpec.Choice("target", "Puntos", values = listOf(15, 30), default = 30)

    override val id: String = "truco"
    override val displayName: String = "Truco Argentino"
    override val formats: List<GameFormat> = listOf(FORMAT_1V1, FORMAT_2V2, FORMAT_3V3)
    override val optionSpecs: List<OptionSpec> = listOf(OPTION_FLOR, OPTION_TARGET)

    override fun initialState(setup: GameSetup, seed: Long): TrucoState {
        val n = setup.players.size
        require(n == 2 || n == 4 || n == 6) { "Truco needs 2, 4 or 6 players, got $n" }
        require(setup.players.toSet().size == n) { "duplicate players" }
        val target = setup.options.int(OPTION_TARGET)
        require(target in OPTION_TARGET.values) { "invalid target $target" }
        val roundDealer = n - 1
        return TrucoState(
            players = setup.players,
            florEnabled = setup.options.bool(OPTION_FLOR),
            target = target,
            seed = seed,
            teamScores = listOf(0, 0),
            handNumber = 1,
            roundDealer = roundDealer,
            hand = HandFlow.deal(n, seed, 1, HandMode.REDONDA, roundDealer, null),
        )
    }

    /** Event announcing the first hand (initialState cannot emit events). */
    fun initialEvents(state: TrucoState): List<TrucoEvent> = listOf(HandFlow.handDealtEvent(state))

    override fun legalActions(state: TrucoState, player: PlayerId): List<TrucoAction> {
        val seat = state.players.indexOf(player)
        return if (seat < 0) emptyList() else Rules.legal(state, seat)
    }

    override fun apply(state: TrucoState, actor: PlayerId, action: TrucoAction): ApplyResult<TrucoState, TrucoEvent> =
        Rules.apply(state, actor, action)

    override fun awaitingPlayers(state: TrucoState): Set<PlayerId> =
        Rules.awaiting(state).map { state.players[it] }.toSet()

    override fun viewFor(state: TrucoState, player: PlayerId): TrucoView = Views.forPlayer(state, player)

    override fun spectatorView(state: TrucoState): TrucoView = Views.build(state, viewerSeat = null, spectator = true)

    override fun result(state: TrucoState): GameResult? =
        state.winnerTeam?.let { GameResult(it, state.teamScores) }

    override val stateSerializer: KSerializer<TrucoState> = TrucoState.serializer()
    override val actionSerializer: KSerializer<TrucoAction> = TrucoAction.serializer()
    override val viewSerializer: KSerializer<TrucoView> = TrucoView.serializer()
    override val eventSerializer: KSerializer<TrucoEvent> = TrucoEvent.serializer()
}
