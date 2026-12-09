package com.localtruco.games.truco

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.GameDefinition
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameResult
import com.localtruco.engine.GameSetup
import com.localtruco.engine.OptionSpec
import com.localtruco.engine.PlayerId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** Full authoritative Truco state. STUB: the engine implementation replaces this. */
@Serializable
data class TrucoState(val placeholder: Int = 0)

/** Truco Argentino plugin. STUB: the engine implementation replaces the bodies. */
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

    override fun initialState(setup: GameSetup, seed: Long): TrucoState = TODO()
    override fun legalActions(state: TrucoState, player: PlayerId): List<TrucoAction> = TODO()
    override fun apply(state: TrucoState, actor: PlayerId, action: TrucoAction): ApplyResult<TrucoState, TrucoEvent> = TODO()
    override fun awaitingPlayers(state: TrucoState): Set<PlayerId> = TODO()
    override fun viewFor(state: TrucoState, player: PlayerId): TrucoView = TODO()
    override fun spectatorView(state: TrucoState): TrucoView = TODO()
    override fun result(state: TrucoState): GameResult? = TODO()

    override val stateSerializer: KSerializer<TrucoState> = TrucoState.serializer()
    override val actionSerializer: KSerializer<TrucoAction> = TrucoAction.serializer()
    override val viewSerializer: KSerializer<TrucoView> = TrucoView.serializer()
    override val eventSerializer: KSerializer<TrucoEvent> = TrucoEvent.serializer()
}
