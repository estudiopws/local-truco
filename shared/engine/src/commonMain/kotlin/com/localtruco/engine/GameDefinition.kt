package com.localtruco.engine

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline

/** Stable per-install player identity. */
@Serializable
@JvmInline
value class PlayerId(val value: String) {
    override fun toString(): String = value
}

/**
 * A playable format of a game: how many players and how many teams.
 * Seats alternate between teams around the table: seat `i` belongs to team `i % teamCount`.
 */
@Serializable
data class GameFormat(
    val id: String,
    val displayName: String,
    val playerCount: Int,
    val teamCount: Int,
) {
    fun teamOfSeat(seat: Int): Int = seat % teamCount
}

/** Declarative description of one configurable option, so the lobby can render it generically. */
@Serializable
sealed interface OptionSpec {
    val key: String
    val displayName: String

    @Serializable
    data class Toggle(
        override val key: String,
        override val displayName: String,
        val default: Boolean,
    ) : OptionSpec

    @Serializable
    data class Choice(
        override val key: String,
        override val displayName: String,
        val values: List<Int>,
        val default: Int,
    ) : OptionSpec
}

/** Option values chosen by the host. Missing keys fall back to the spec default. */
@Serializable
data class GameOptions(val values: Map<String, String> = emptyMap()) {
    fun bool(spec: OptionSpec.Toggle): Boolean = values[spec.key]?.toBooleanStrictOrNull() ?: spec.default
    fun int(spec: OptionSpec.Choice): Int = values[spec.key]?.toIntOrNull() ?: spec.default
    fun with(key: String, value: String): GameOptions = copy(values = values + (key to value))
}

/** Everything a game needs to start. [players] is in seat order (index = seat). */
@Serializable
data class GameSetup(
    val players: List<PlayerId>,
    val format: GameFormat,
    val options: GameOptions,
)

/** Final outcome. */
@Serializable
data class GameResult(
    val winningTeam: Int,
    val teamScores: List<Int>,
)

/** Result of [GameDefinition.apply]. */
sealed interface ApplyResult<out S, out E> {
    data class Ok<S, E>(val state: S, val events: List<E>) : ApplyResult<S, E>
    data class Rejected(val reason: String) : ApplyResult<Nothing, Nothing>
}

/**
 * The plugin contract every game implements.
 *
 * A game is a pure, deterministic state machine: no I/O, no clocks, no platform APIs.
 * All randomness derives from the seed passed to [initialState] (use `kotlin.random.Random(seed)`,
 * which is deterministic across platforms). Same seed + same actions = same state.
 *
 * Type parameters: S = full authoritative state, A = player action (intent),
 * V = per-viewer projection, E = event emitted by [apply] (drives animations/sound).
 */
interface GameDefinition<S, A, V, E> {
    val id: String
    val displayName: String
    val formats: List<GameFormat>
    val optionSpecs: List<OptionSpec>

    fun initialState(setup: GameSetup, seed: Long): S

    /** Actions [player] may take right now (empty if none). */
    fun legalActions(state: S, player: PlayerId): List<A>

    /** The only way state changes. Must reject anything not in [legalActions]. */
    fun apply(state: S, actor: PlayerId, action: A): ApplyResult<S, E>

    /**
     * Players whose input the game needs to make progress. If several are listed, any one of them
     * can unblock the game (e.g. either opponent may answer "quiero"). The session layer pauses the
     * game only when every awaited player is disconnected.
     */
    fun awaitingPlayers(state: S): Set<PlayerId>

    /** What [player] may see: their own hand, public table, score. */
    fun viewFor(state: S, player: PlayerId): V

    /** Full view with every hand visible, for spectators. */
    fun spectatorView(state: S): V

    /** Non-null once the game is over. */
    fun result(state: S): GameResult?

    val stateSerializer: KSerializer<S>
    val actionSerializer: KSerializer<A>
    val viewSerializer: KSerializer<V>
    val eventSerializer: KSerializer<E>
}
