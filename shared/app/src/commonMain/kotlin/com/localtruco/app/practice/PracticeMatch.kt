package com.localtruco.app.practice

import com.localtruco.engine.ApplyResult
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameOptions
import com.localtruco.engine.GameSetup
import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoBot
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.games.truco.TrucoGame
import com.localtruco.games.truco.TrucoState
import com.localtruco.games.truco.TrucoView
import com.localtruco.session.MatchHandle
import com.localtruco.session.MatchPhase
import com.localtruco.session.PlayerInfo
import com.localtruco.session.Role
import com.localtruco.session.SeatSlot
import com.localtruco.session.SessionEvent
import com.localtruco.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Thrown by [PracticeMatch.create] while the Truco engine is still a stub. */
class EngineNotReadyException(cause: Throwable) : Exception("Truco engine not implemented yet", cause)

/**
 * Practice table on one device. By default you sit at one seat and every other seat is a
 * [TrucoBot]; with bots off it becomes pass-and-play (one device controls every seat). Drives [TrucoGame] directly in-process and exposes
 * the same [MatchHandle] surface the networked session uses, so the table screen is shared.
 *
 * [sendAction] acts as the seat currently being viewed ([viewerSeat]).
 */
class PracticeMatch private constructor(
    private val format: GameFormat,
    private val options: GameOptions,
    private val players: List<PlayerInfo>,
    private val scope: CoroutineScope,
    private var gameState: TrucoState,
) : MatchHandle<TrucoAction, TrucoView, TrucoEvent> {

    data class Viewing(
        val seat: Int,
        /** Automatically switch to the player the game is waiting for. */
        val followAction: Boolean,
        /** Render the spectator view (every hand face up) while still acting as [seat]. */
        val showAll: Boolean,
        /** Every seat except [seat] is played by [TrucoBot]. */
        val bots: Boolean = true,
    )

    private val _viewing = MutableStateFlow(Viewing(seat = 0, followAction = false, showAll = false, bots = true))
    val viewing: StateFlow<Viewing> = _viewing.asStateFlow()

    private var stateVersion = 0L
    private val _events = MutableSharedFlow<SessionEvent<TrucoEvent>>(extraBufferCapacity = 64)
    override val events: SharedFlow<SessionEvent<TrucoEvent>> = _events

    private val _state = MutableStateFlow(buildState())
    override val state: StateFlow<SessionState<TrucoView, TrucoAction>> = _state.asStateFlow()

    /** Seat indexes the game is waiting on right now. */
    val awaitingSeats: Set<Int>
        get() {
            val awaiting = TrucoGame.awaitingPlayers(gameState)
            return players.indices.filter { players[it].id in awaiting }.toSet()
        }

    val playerInfos: List<PlayerInfo> get() = players

    private var followJob: Job? = null
    private var botJob: Job? = null
    private val botRandom = Random(Random.nextLong())
    /** The last applied action ended a hand: give the hand-end summary time before bots move on. */
    private var handJustEnded = false

    init {
        followNow()
        publish()
        scheduleBot()
    }

    /** Bots on: you stay at your seat and the others play by themselves. Off: pass-and-play. */
    fun setBots(enabled: Boolean) {
        _viewing.value = _viewing.value.copy(bots = enabled, followAction = !enabled)
        if (enabled) scheduleBot() else { botJob?.cancel(); followNow() }
        publish()
    }

    /** With bots on this is also the seat you play; the bots take over the one you leave. */
    fun setViewerSeat(seat: Int) {
        _viewing.value = _viewing.value.copy(seat = seat, followAction = false)
        publish()
        scheduleBot()
    }

    fun setFollowAction(enabled: Boolean) {
        _viewing.value = _viewing.value.copy(followAction = enabled)
        if (enabled) followNow()
        publish()
    }

    fun setShowAll(enabled: Boolean) {
        _viewing.value = _viewing.value.copy(showAll = enabled)
        publish()
    }

    /** Increments on every [restart]; the screen keys the table on it so it starts fresh. */
    var gameNumber: Int = 1
        private set

    /** Start a new game with the same players and options. */
    fun restart() {
        gameState = TrucoGame.initialState(GameSetup(players.map { it.id }, format, options), Random.nextLong())
        gameNumber++
        stateVersion++
        TrucoGame.initialEvents(gameState).forEach { _events.tryEmit(SessionEvent.Game(it, stateVersion)) }
        handJustEnded = false
        followNow()
        publish()
        scheduleBot()
    }

    override suspend fun sendAction(action: TrucoAction) {
        actAs(players[_viewing.value.seat].id, action)
    }

    fun actAs(player: PlayerId, action: TrucoAction) {
        when (val result = TrucoGame.apply(gameState, player, action)) {
            is ApplyResult.Rejected -> _events.tryEmit(SessionEvent.ActionRejected(result.reason))
            is ApplyResult.Ok -> {
                gameState = result.state
                stateVersion++
                // Events first so the renderer can freeze the end of a hand before the new deal shows.
                result.events.forEach { _events.tryEmit(SessionEvent.Game(it, stateVersion)) }
                handJustEnded = result.events.any { it is TrucoEvent.HandWon }
                publish()
                scheduleFollow()
                scheduleBot()
            }
        }
    }

    /** Switch after a short beat, so the actor sees their own card land before the view moves. */
    private fun scheduleFollow() {
        if (!_viewing.value.followAction) return
        followJob?.cancel()
        followJob = scope.launch {
            delay(FOLLOW_DELAY_MS)
            followNow()
            publish()
        }
    }

    /**
     * If the game is waiting only on bot seats, let one of them act after a short pause.
     * A bot never answers a call that you (the human seat) could answer.
     */
    private fun scheduleBot() {
        val v = _viewing.value
        botJob?.cancel()
        if (!v.bots || TrucoGame.result(gameState) != null) return
        val awaiting = awaitingSeats
        if (awaiting.isEmpty() || v.seat in awaiting) return
        val pause = if (handJustEnded) BOT_HAND_END_DELAY_MS else BOT_DELAY_MS
        botJob = scope.launch {
            delay(pause)
            val seat = (1..players.size).map { (v.seat + it) % players.size }.first { it in awaitingSeats }
            val bot = players[seat].id
            val action = TrucoBot.choose(TrucoGame.viewFor(gameState, bot), botRandom) ?: return@launch
            actAs(bot, action)
        }
    }

    private fun followNow() {
        val v = _viewing.value
        if (!v.followAction) return
        val awaiting = awaitingSeats
        if (awaiting.isEmpty() || v.seat in awaiting) return
        // Nearest awaited seat going round the table from the current one.
        val next = (1..players.size).map { (v.seat + it) % players.size }.first { it in awaiting }
        _viewing.value = v.copy(seat = next)
    }

    private fun publish() {
        _state.value = buildState()
    }

    private fun buildState(): SessionState<TrucoView, TrucoAction> {
        val v = _viewing.value
        val me = players[v.seat]
        val view = if (v.showAll) TrucoGame.spectatorView(gameState) else TrucoGame.viewFor(gameState, me.id)
        val finished = TrucoGame.result(gameState) != null
        return SessionState(
            matchId = "practice",
            roomName = "practice",
            gameId = TrucoGame.id,
            me = me,
            role = Role.HOST,
            hostId = me.id,
            phase = if (finished) MatchPhase.FINISHED else MatchPhase.PLAYING,
            formats = TrucoGame.formats,
            format = format,
            options = options,
            seats = players.mapIndexed { i, p -> SeatSlot(seat = i, team = format.teamOfSeat(i), player = p) },
            spectators = emptyList(),
            sharingEnabled = false,
            canStart = false,
            view = view,
            legalActions = TrucoGame.legalActions(gameState, me.id),
            stateVersion = stateVersion,
            disconnected = emptyList(),
            waitingFor = emptyList(),
        )
    }

    // Lobby / host-only operations are meaningless in practice mode.
    override suspend fun takeSeat(seat: Int) = setViewerSeat(seat)
    override suspend fun leaveSeat() {}
    override suspend fun leave() { followJob?.cancel(); botJob?.cancel() }
    override suspend fun setFormat(formatId: String) {}
    override suspend fun setOption(key: String, value: String) {}
    override suspend fun setSharing(enabled: Boolean) {}
    override suspend fun startMatch() {}
    override suspend fun extendRejoinWindow(player: PlayerId) {}

    companion object {
        const val FOLLOW_DELAY_MS = 900L
        const val BOT_DELAY_MS = 1_100L
        const val BOT_HAND_END_DELAY_MS = 2_800L

        /** @throws EngineNotReadyException while TrucoGame is still a stub. */
        fun create(
            format: GameFormat,
            options: GameOptions,
            playerNames: List<String>,
            scope: CoroutineScope,
            seed: Long = Random.nextLong(),
        ): PracticeMatch {
            val players = (0 until format.playerCount).map { seat ->
                PlayerInfo(PlayerId("practice-$seat"), playerNames.getOrElse(seat) { "P${seat + 1}" })
            }
            return try {
                val initial = TrucoGame.initialState(GameSetup(players.map { it.id }, format, options), seed)
                PracticeMatch(format, options, players, scope, initial)
            } catch (e: NotImplementedError) {
                throw EngineNotReadyException(e)
            }
        }
    }
}
