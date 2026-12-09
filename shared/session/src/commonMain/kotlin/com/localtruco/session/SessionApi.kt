package com.localtruco.session

import com.localtruco.engine.GameDefinition
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameOptions
import com.localtruco.engine.PlayerId
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

// Public surface of the session layer, used by the UI. The session layer is game-agnostic:
// it never imports game-specific code; it works through GameDefinition<S, A, V, E>.

@Serializable
data class PlayerInfo(val id: PlayerId, val name: String)

enum class Role { HOST, PLAYER, SPECTATOR }

enum class MatchPhase {
    /** Client is connecting / reconnecting to the host. */
    CONNECTING,
    LOBBY,
    PLAYING,
    /** Playing, but blocked on a disconnected player the game needs. */
    PAUSED,
    /** Host lost; electing / connecting to the successor. */
    MIGRATING_HOST,
    FINISHED,
    ABANDONED,
    /** We left, were kicked, or (spectator) sharing was turned off. */
    CLOSED,
}

@Serializable
data class SeatSlot(
    val seat: Int,
    val team: Int,
    val player: PlayerInfo? = null,
    val connected: Boolean = true,
)

data class DisconnectedPlayer(
    val player: PlayerInfo,
    /** Wall-clock ms when the rejoin window expires (session layer may use an injected clock). */
    val rejoinDeadlineMs: Long,
)

/** Everything the UI needs to render the lobby or the table for one local participant. */
data class SessionState<V, A>(
    val matchId: String,
    val roomName: String,
    val gameId: String,
    val me: PlayerInfo,
    val role: Role,
    val hostId: PlayerId?,
    val phase: MatchPhase,
    val formats: List<GameFormat>,
    val format: GameFormat,
    val options: GameOptions,
    val seats: List<SeatSlot>,
    val spectators: List<PlayerInfo>,
    val sharingEnabled: Boolean,
    /** Host only: every seat is filled and the match can start. */
    val canStart: Boolean,
    /** Game view for me (viewFor, or spectatorView for spectators). null in the lobby. */
    val view: V?,
    /** Legal actions for me right now. */
    val legalActions: List<A>,
    val stateVersion: Long,
    val disconnected: List<DisconnectedPlayer>,
    /** Players the game is waiting on while PAUSED. */
    val waitingFor: List<PlayerInfo>,
)

/** One-shot things for the UI: game events for animation, and in-game notices. */
sealed interface SessionEvent<out E> {
    data class Game<E>(val event: E, val stateVersion: Long) : SessionEvent<E>
    data class PlayerDisconnected(val player: PlayerInfo) : SessionEvent<Nothing>
    data class PlayerRejoined(val player: PlayerInfo) : SessionEvent<Nothing>
    data class HostChanged(val newHost: PlayerInfo) : SessionEvent<Nothing>
    data class ActionRejected(val reason: String) : SessionEvent<Nothing>
    data class MatchAbandoned(val reason: String) : SessionEvent<Nothing>
}

/** A live handle on one match, from the perspective of one local participant. */
interface MatchHandle<A, V, E> {
    val state: StateFlow<SessionState<V, A>>
    val events: SharedFlow<SessionEvent<E>>

    // Any player
    suspend fun takeSeat(seat: Int)
    suspend fun leaveSeat()
    suspend fun sendAction(action: A)
    suspend fun leave()

    // Host only (no-ops / rejected otherwise)
    suspend fun setFormat(formatId: String)
    suspend fun setOption(key: String, value: String)
    suspend fun setSharing(enabled: Boolean)
    suspend fun startMatch()
    suspend fun extendRejoinWindow(player: PlayerId)
}

/** Timing knobs; tests shrink them. */
data class SessionConfig(
    val heartbeatIntervalMs: Long = 1_000,
    val heartbeatTimeoutMs: Long = 4_000,
    val rejoinWindowMs: Long = 3 * 60_000,
    val rejoinExtensionMs: Long = 3 * 60_000,
    /** Milliseconds clock used for heartbeats and rejoin deadlines. Tests inject virtual time. */
    val clock: () -> Long = SystemClock,
    /** Successor n (0-based) waits n * this before promoting itself, giving earlier successors priority. */
    val promotionStaggerMs: Long = heartbeatTimeoutMs,
    /** After a host migration, how long the new host waits for each player to reconnect. */
    val migrationGraceMs: Long = heartbeatTimeoutMs * 3,
)

@OptIn(kotlin.time.ExperimentalTime::class)
private val SystemClock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() }

/** Entry points. Implemented by the session layer. */
interface MatchSessions {
    fun <S, A, V, E> host(
        game: GameDefinition<S, A, V, E>,
        transport: Transport,
        me: PlayerInfo,
        roomName: String,
        scope: CoroutineScope,
        config: SessionConfig = SessionConfig(),
    ): MatchHandle<A, V, E>

    fun <S, A, V, E> join(
        game: GameDefinition<S, A, V, E>,
        transport: Transport,
        room: DiscoveredRoom,
        me: PlayerInfo,
        asSpectator: Boolean,
        scope: CoroutineScope,
        config: SessionConfig = SessionConfig(),
    ): MatchHandle<A, V, E>
}
