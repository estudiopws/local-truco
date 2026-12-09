package com.localtruco.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localtruco.app.AppServices
import com.localtruco.app.AppState
import com.localtruco.app.Screen
import com.localtruco.app.TrucoMatchHandle
import com.localtruco.app.i18n.S
import com.localtruco.app.table.Avatar
import com.localtruco.app.table.TableCallbacks
import com.localtruco.app.table.TableInput
import com.localtruco.app.table.TablePlayer
import com.localtruco.app.table.TeamMark
import com.localtruco.app.table.TrucoTableRenderer
import com.localtruco.app.theme.Palette
import com.localtruco.engine.OptionSpec
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.games.truco.TrucoGame
import com.localtruco.games.truco.TrucoView
import com.localtruco.session.MatchPhase
import com.localtruco.session.Role
import com.localtruco.session.SessionEvent
import com.localtruco.session.SessionState
import com.localtruco.session.transport.DiscoveredRoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

// ---------------------------------------------------------------- Join

@Composable
fun JoinScreen(app: AppState) {
    val transport = remember { AppServices.createTransport() }
    val sessions = AppServices.sessions
    val s = S
    ScreenScaffold(S.joinMatch, onBack = { app.navigate(Screen.Home) }) {
        if (transport == null || sessions == null) {
            Text(S.networkUnavailable, color = Color.White.copy(alpha = 0.7f))
            return@ScreenScaffold
        }
        val rooms by remember(transport) { transport.discover() }.collectAsState(emptyList())
        val visible = rooms.filter { it.advert.gameId == TrucoGame.id }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(S.searchingRooms, color = Color.White.copy(alpha = 0.75f))
        }
        if (visible.isEmpty()) Text(S.noRoomsYet, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
        for (room in visible) {
            RoomCard(room) { asSpectator ->
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                val handle = sessions.join(TrucoGame, transport, room, app.me(s.defaultPlayerName), asSpectator, scope)
                app.navigate(Screen.Match(handle, scope))
            }
        }
    }
}

@Composable
private fun RoomCard(room: DiscoveredRoom, onJoin: (asSpectator: Boolean) -> Unit) {
    val a = room.advert
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(a.hostName, null, 40.dp, glowing = false)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(a.roomName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(S.hostedBy(a.hostName), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                Text(
                    if (a.inProgress) S.inProgress else S.openSeats(a.openSeats),
                    color = if (a.inProgress) Palette.Brass else Color(0xFF8FD9B0), fontSize = 12.sp,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ onJoin(false) }, enabled = a.openSeats > 0 && !a.inProgress, modifier = Modifier.weight(1f)) { Text(S.join) }
            if (a.spectatorsAllowed) {
                OutlinedButton({ onJoin(true) }, modifier = Modifier.weight(1f)) { Text(S.watch) }
            }
        }
    }
}

// ---------------------------------------------------------------- Match (lobby + table)

@OptIn(ExperimentalTime::class)
@Composable
fun MatchScreen(app: AppState, handle: TrucoMatchHandle) {
    val state by handle.state.collectAsState()
    val scope = rememberCoroutineScope()
    val leave: () -> Unit = {
        scope.launch {
            runCatching { handle.leave() }
            app.navigate(Screen.Home)
        }
    }

    // Transient notices from session events.
    val notices = remember { mutableStateListOf<Pair<Long, String>>() }
    val s = S
    LaunchedEffect(handle) {
        var id = 0L
        handle.events.collect { e ->
            val text = when (e) {
                is SessionEvent.PlayerDisconnected -> s.disconnected(e.player.name)
                is SessionEvent.PlayerRejoined -> s.rejoined(e.player.name)
                is SessionEvent.HostChanged -> s.hostChanged(e.newHost.name)
                is SessionEvent.ActionRejected -> s.actionRejected
                is SessionEvent.MatchAbandoned -> s.matchAbandoned
                is SessionEvent.Game -> null
            }
            if (text != null) {
                val entry = (id++) to text
                notices += entry
                launch { delay(3500); notices.remove(entry) }
            }
        }
    }
    val gameEvents = remember(handle) {
        handle.events.filterIsInstance<SessionEvent.Game<TrucoEvent>>().map { it.event }
    }

    Box(Modifier.fillMaxSize()) {
        when (state.phase) {
            MatchPhase.CONNECTING -> CenteredMessage(S.connecting, spinner = true, onLeave = leave)
            MatchPhase.LOBBY -> LobbyScreen(state, handle, TrucoGame.optionSpecs, onLeave = leave)
            MatchPhase.ABANDONED -> CenteredMessage(S.matchAbandoned, spinner = false, onLeave = leave)
            MatchPhase.CLOSED -> CenteredMessage(S.matchClosed, spinner = false, onLeave = leave)
            MatchPhase.PLAYING, MatchPhase.PAUSED, MatchPhase.MIGRATING_HOST, MatchPhase.FINISHED -> {
                val view = state.view
                if (view == null) {
                    CenteredMessage(S.connecting, spinner = true, onLeave = leave)
                } else {
                    TrucoTableRenderer.Table(
                        input = TableInput(
                            view = view,
                            perspective = if (state.role == Role.SPECTATOR) null else state.me.id,
                            legalActions = state.legalActions,
                            players = state.seats.mapNotNull { seat ->
                                seat.player?.let { it.id to TablePlayer(it.id, it.name, seat.connected) }
                            }.toMap(),
                            interactive = state.phase == MatchPhase.PLAYING && state.role != Role.SPECTATOR,
                        ),
                        events = gameEvents,
                        callbacks = TableCallbacks(
                            onAction = { a -> scope.launch { handle.sendAction(a) } },
                            onPlayAgain = null, // TODO(integration): rematch needs a session-level API.
                            onExit = leave,
                        ),
                        modifier = Modifier.fillMaxSize(),
                    )
                    SessionBanners(state, onExtend = { p -> scope.launch { handle.extendRejoinWindow(p) } })
                }
            }
        }
        Column(
            Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 90.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((_, text) in notices) NoticePill(text)
        }
    }
}

@OptIn(ExperimentalTime::class)
@Composable
private fun SessionBanners(state: SessionState<TrucoView, TrucoAction>, onExtend: (com.localtruco.engine.PlayerId) -> Unit) {
    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Clock.System.now().toEpochMilliseconds()
            delay(1000)
        }
    }
    val show = state.phase == MatchPhase.PAUSED || state.phase == MatchPhase.MIGRATING_HOST || state.disconnected.isNotEmpty()
    if (!show) return
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .padding(24.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xEE14201A))
                .border(1.5.dp, Palette.Danger.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                state.phase == MatchPhase.MIGRATING_HOST -> {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(S.migratingHost, color = Color.White, fontWeight = FontWeight.Bold)
                }
                state.phase == MatchPhase.PAUSED ->
                    Text(S.pausedWaiting(state.waitingFor.joinToString(", ") { it.name }), color = Color.White, fontWeight = FontWeight.Bold)
            }
            for (d in state.disconnected) {
                val left = ((d.rejoinDeadlineMs - now) / 1000).coerceAtLeast(0)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(S.disconnected(d.player.name), color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    Text(S.secondsLeft(left), color = Palette.Brass, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                if (state.role == Role.HOST) {
                    TextButton({ onExtend(d.player.id) }) { Text(S.extendWindow(d.player.name)) }
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(text: String, spinner: Boolean, onLeave: () -> Unit) {
    ScreenScaffold("", onBack = null) {
        Spacer(Modifier.height(120.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (spinner) CircularProgressIndicator()
            Text(text, color = Color.White, fontSize = 18.sp)
            OutlinedButton(onLeave) { Text(S.backToMenu) }
        }
    }
}

// ---------------------------------------------------------------- Lobby (game-agnostic)

/**
 * Generic lobby: works from [SessionState] only, plus the game's [optionSpecs] for rendering options.
 */
@Composable
fun <V, A, E> LobbyScreen(
    state: SessionState<V, A>,
    handle: com.localtruco.session.MatchHandle<A, V, E>,
    optionSpecs: List<OptionSpec>,
    onLeave: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val isHost = state.role == Role.HOST
    val mySeat = state.seats.firstOrNull { it.player?.id == state.me.id }
    ScreenScaffold(
        state.roomName,
        onBack = onLeave,
    ) {
        Text(
            if (isHost) S.host else S.lobby,
            color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp,
        )
        // Seats, grouped by team.
        val teams = state.seats.groupBy { it.team }.entries.sortedBy { it.key }.map { it.key to it.value }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((team, slots) in teams) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TeamMark(team, 11.dp)
                        Text(S.team(team), color = Palette.team(team), fontWeight = FontWeight.Bold)
                    }
                    for (slot in slots) {
                        val p = slot.player
                        val mine = p?.id == state.me.id
                        val free = p == null
                        val canTake = free && state.role != Role.SPECTATOR
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (mine) Palette.team(team).copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.3f))
                                .border(1.dp, Palette.team(team).copy(alpha = if (free) 0.3f else 0.8f), RoundedCornerShape(12.dp))
                                .clickable(enabled = canTake || mine) {
                                    scope.launch { if (mine) handle.leaveSeat() else handle.takeSeat(slot.seat) }
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (p != null) {
                                Avatar(p.name, team, 30.dp, glowing = false)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        p.name + if (mine) " (${S.you})" else "",
                                        color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    val tags = listOfNotNull(
                                        if (p.id == state.hostId) S.host else null,
                                        if (mine) S.leaveSeat else null,
                                    )
                                    if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
                                }
                                if (!slot.connected) Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(Palette.Danger))
                            } else {
                                Column {
                                    Text("${slot.seat + 1}. ${S.freeSeat}", color = Color.White.copy(alpha = 0.6f))
                                    if (canTake) Text(S.tapToSit, color = Palette.Brass, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (mySeat == null && state.role != Role.SPECTATOR) {
            Text(S.tapToSit, color = Palette.Brass, fontSize = 13.sp)
        }

        SectionCard(S.format) {
            FormatPicker(state.formats, state.format, enabled = isHost) { f -> scope.launch { handle.setFormat(f.id) } }
        }
        SectionCard(S.options) {
            OptionsEditor(optionSpecs, state.options, enabled = isHost) { k, v -> scope.launch { handle.setOption(k, v) } }
            LabeledSwitch(S.shareMatch, state.sharingEnabled, enabled = isHost, hint = S.shareMatchHint) {
                scope.launch { handle.setSharing(it) }
            }
        }
        SectionCard(S.spectators) {
            if (state.spectators.isEmpty()) {
                Text(S.noSpectators, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            } else {
                for (sp in state.spectators) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(sp.name, null, 24.dp, glowing = false)
                        Spacer(Modifier.width(8.dp))
                        Text(sp.name, color = Color.White)
                    }
                }
            }
        }
        if (isHost) {
            Button(
                { scope.launch { handle.startMatch() } },
                enabled = state.canStart,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) { Text(S.start, fontSize = 18.sp, fontWeight = FontWeight.Black) }
            if (!state.canStart) Text(S.waitingForSeats, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
        } else {
            Text(S.waitingForHost, color = Color.White.copy(alpha = 0.7f))
        }
        OutlinedButton(onLeave, Modifier.fillMaxWidth()) { Text(S.leave) }
    }
}
