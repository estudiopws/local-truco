package com.localtruco.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role as A11yRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.localtruco.app.theme.Ink
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.Palette
import com.localtruco.app.theme.Space
import com.localtruco.app.theme.TypeScale
import com.localtruco.engine.OptionSpec
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.games.truco.TrucoGame
import com.localtruco.games.truco.TrucoView
import com.localtruco.session.MatchPhase
import com.localtruco.session.Role
import com.localtruco.session.SeatSlot
import com.localtruco.session.SessionEvent
import com.localtruco.session.SessionState
import com.localtruco.session.transport.DiscoveredRoom
import com.localtruco.session.transport.Transport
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

/** [transport] is injectable so screenshot tests can use the in-memory network. */
@Composable
fun JoinScreen(app: AppState, transport: Transport? = remember { AppServices.createTransport() }) {
    val sessions = AppServices.sessions
    val s = S
    ScreenScaffold(S.joinMatch, onBack = { app.navigate(Screen.Home) }) {
        if (transport == null || sessions == null) {
            EmptyState(S.networkUnavailable, null, emptyList())
            return@ScreenScaffold
        }
        val rooms by remember(transport) { transport.discover() }.collectAsState(emptyList())
        // Only rooms this player can act on: not their own (e.g. one they just left), and either
        // joinable now or open to spectators. Started/full rooms without sharing are dead ends.
        val visible = rooms.filter {
            val a = it.advert
            a.gameId == TrucoGame.id &&
                a.hostPlayerId != app.playerId.value &&
                ((a.openSeats > 0 && !a.inProgress) || a.spectatorsAllowed)
        }
        if (visible.isEmpty()) {
            EmptyState(S.noRoomsYet, S.searchingRooms, listOf(S.tipSameWifi, S.tipHostFirst))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Palette.Brass, strokeWidth = 2.dp)
                Text(S.searchingRooms, color = Ink.secondary, fontSize = TypeScale.caption)
            }
            for (room in visible) {
                RoomCard(room) { asSpectator ->
                    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                    val handle = sessions.join(TrucoGame, transport, room, app.me(s.defaultPlayerName), asSpectator, scope)
                    app.navigate(Screen.Match(handle, scope))
                }
            }
        }
    }
}

/** Empty state: animated search, a clear headline and numbered next steps (never a blank screen). */
@Composable
private fun EmptyState(title: String, body: String?, tips: List<String>) {
    Column(
        Modifier.fillMaxWidth().padding(top = Space.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        SearchingRadar()
        Spacer(Modifier.height(Space.xs))
        Text(title, color = Ink.primary, fontSize = TypeScale.title, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
        if (body != null) Text(body, color = Ink.secondary, fontSize = TypeScale.body, textAlign = TextAlign.Center)
    }
    if (tips.isNotEmpty()) {
        Spacer(Modifier.height(Space.xs))
        SectionCard {
            tips.forEachIndexed { i, tip ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(Palette.Brass.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { Text("${i + 1}", color = Palette.Brass, fontSize = TypeScale.caption, fontWeight = FontWeight.Black) }
                    Text(tip, color = Ink.body, fontSize = TypeScale.body, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RoomCard(room: DiscoveredRoom, onJoin: (asSpectator: Boolean) -> Unit) {
    val a = room.advert
    val canPlay = a.openSeats > 0 && !a.inProgress
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(a.hostName, null, 48.dp, glowing = false)
            Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(a.roomName, color = Ink.primary, fontWeight = FontWeight.Black, fontSize = TypeScale.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(S.hostedBy(a.hostName), color = Ink.secondary, fontSize = TypeScale.caption, maxLines = 1)
            }
            Spacer(Modifier.width(Space.xs))
            when {
                a.inProgress -> StatusPill(S.inProgress, Palette.Brass)
                a.openSeats > 0 -> StatusPill(S.openSeats(a.openSeats), Color(0xFF8FD9B0))
                else -> StatusPill(S.tableFull, Ink.secondary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            if (canPlay) PrimaryButton(S.join, { onJoin(false) }, Modifier.weight(1f))
            if (a.spectatorsAllowed) SecondaryButton(S.watch, { onJoin(true) }, Modifier.weight(1f).heightIn(min = Space.buttonHeight))
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Text(
        text,
        color = color, fontSize = TypeScale.caption, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = Space.s, vertical = Space.xxs),
    )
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
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .padding(Space.l)
                .widthIn(max = 400.dp)
                .shadow(24.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape)
                .background(Color(0xF2101C16))
                .border(1.dp, Palette.Danger.copy(alpha = 0.6f), shape)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            when {
                state.phase == MatchPhase.MIGRATING_HOST -> {
                    CircularProgressIndicator(Modifier.size(24.dp), color = Palette.Brass, strokeWidth = 2.dp)
                    Text(S.migratingHost, color = Ink.primary, fontSize = TypeScale.body, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
                state.phase == MatchPhase.PAUSED ->
                    Text(
                        S.pausedWaiting(state.waitingFor.joinToString(", ") { it.name }),
                        color = Ink.primary, fontSize = TypeScale.body, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
            }
            for (d in state.disconnected) {
                val left = ((d.rejoinDeadlineMs - now) / 1000).coerceAtLeast(0)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Avatar(d.player.name, null, 32.dp, glowing = false, modifier = Modifier.alpha(0.6f))
                    Text(S.disconnected(d.player.name), color = Ink.body, fontSize = TypeScale.caption, modifier = Modifier.weight(1f))
                    Text(S.secondsLeft(left), color = if (left < 30) Palette.Danger else Palette.Brass, fontWeight = FontWeight.Black, fontSize = TypeScale.body)
                }
                if (state.role == Role.HOST) {
                    SecondaryButton(S.extendWindow(d.player.name), { onExtend(d.player.id) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(text: String, spinner: Boolean, onLeave: () -> Unit) {
    ScreenScaffold(
        "", onBack = null,
        bottomBar = { SecondaryButton(S.backToMenu, onLeave, Modifier.fillMaxWidth()) },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (spinner) SearchingRadar(size = 112.dp)
            Text(text, color = Ink.primary, fontSize = TypeScale.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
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
    val isSpectator = state.role == Role.SPECTATOR
    val mySeat = state.seats.firstOrNull { it.player?.id == state.me.id }
    val seated = state.seats.count { it.player != null }
    val total = state.seats.size
    ScreenScaffold(
        state.roomName,
        onBack = onLeave,
        backLabel = S.leave,
        subtitle = S.seatedProgress(seated, total),
        actions = {
            RoleBadge(
                when {
                    isHost -> S.host
                    isSpectator -> S.spectatorBadge
                    else -> S.lobby
                },
            )
        },
        bottomBar = {
            when {
                isHost -> PrimaryButton(
                    S.startFormat(state.format.displayName),
                    { scope.launch { handle.startMatch() } },
                    enabled = state.canStart,
                    subtitle = if (state.canStart) null
                    else if (seated < total) S.missingPlayers(total - seated) else S.waitingForSeats,
                )
                else -> WaitingPill(if (isSpectator) S.youAreWatching + " · " + S.waitingForHost else S.waitingForHost)
            }
        },
    ) {
        SeatMeter(state.seats)
        if (mySeat == null && !isSpectator) {
            Text(S.pickSeat, color = Palette.Brass, fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
        }

        // Seats, grouped by team.
        val teams = state.seats.groupBy { it.team }.entries.sortedBy { it.key }.map { it.key to it.value }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            for ((team, slots) in teams) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        TeamMark(team, 12.dp)
                        Text(S.team(team), color = Palette.team(team), fontSize = TypeScale.body, fontWeight = FontWeight.Black)
                    }
                    for (slot in slots) {
                        SeatCard(
                            slot,
                            isMine = slot.player?.id == state.me.id,
                            isHostSeat = slot.player != null && slot.player?.id == state.hostId,
                            canTake = slot.player == null && !isSpectator,
                        ) { mine -> scope.launch { if (mine) handle.leaveSeat() else handle.takeSeat(slot.seat) } }
                    }
                }
            }
        }

        SectionCard(S.format, hint = if (isHost) null else S.hostOnly) {
            FormatPicker(state.formats, state.format, enabled = isHost) { f -> scope.launch { handle.setFormat(f.id) } }
        }
        SectionCard(S.options) {
            OptionsEditor(optionSpecs, state.options, enabled = isHost) { k, v -> scope.launch { handle.setOption(k, v) } }
            LabeledSwitch(S.shareMatch, state.sharingEnabled, enabled = isHost, hint = S.shareMatchHint) {
                scope.launch { handle.setSharing(it) }
            }
        }
        if (state.sharingEnabled || state.spectators.isNotEmpty()) {
            SectionCard(S.spectators) {
                if (state.spectators.isEmpty()) {
                    Text(S.noSpectators, color = Ink.secondary, fontSize = TypeScale.caption)
                } else {
                    for (sp in state.spectators) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            Avatar(sp.name, null, 28.dp, glowing = false)
                            Text(sp.name, color = Ink.body, fontSize = TypeScale.body)
                        }
                    }
                }
            }
        }
    }
}

/** One segment per seat, in table order, filled with the team colour once someone sits. */
@Composable
private fun SeatMeter(seats: List<SeatSlot>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xxs)) {
        for (slot in seats) {
            Box(
                Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (slot.player != null) Palette.team(slot.team) else Color.White.copy(alpha = 0.10f)),
            )
        }
    }
}

@Composable
private fun SeatCard(slot: SeatSlot, isMine: Boolean, isHostSeat: Boolean, canTake: Boolean, onTap: (mine: Boolean) -> Unit) {
    val p = slot.player
    val teamColor = Palette.team(slot.team)
    val shape = RoundedCornerShape(16.dp)
    val interaction = remember { MutableInteractionSource() }
    val base = Modifier
        .fillMaxWidth()
        .heightIn(min = 64.dp)
        .pressScale(interaction)
    val styled = if (p == null) {
        base.clip(shape)
            .background(teamColor.copy(alpha = 0.04f))
            .dashedOutline(teamColor.copy(alpha = if (canTake) 0.55f else 0.25f), 16.dp)
    } else {
        base.clip(shape)
            .background(if (isMine) teamColor.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.28f))
            .border(if (isMine) 2.dp else 1.dp, teamColor.copy(alpha = if (isMine) 1f else 0.5f), shape)
    }
    Row(
        styled
            .clickable(interaction, null, enabled = canTake || isMine, role = A11yRole.Button) { onTap(isMine) }
            .padding(horizontal = Space.s, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        if (p != null) {
            Box {
                Avatar(p.name, slot.team, 36.dp, glowing = false, modifier = Modifier.alpha(if (slot.connected) 1f else 0.5f))
                if (!slot.connected) {
                    Box(Modifier.align(Alignment.BottomEnd).size(12.dp).clip(CircleShape).background(Palette.Danger).border(2.dp, Color(0xFF07180F), CircleShape))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (isMine) "${p.name} (${S.you})" else p.name,
                    color = Ink.primary, fontSize = TypeScale.body, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val tag = when {
                    isMine -> S.leaveSeat
                    isHostSeat -> S.host
                    else -> S.seatNumber(slot.seat)
                }
                Text(tag, color = if (isMine) teamColor else Ink.secondary, fontSize = TypeScale.caption, maxLines = 1)
            }
        } else {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(teamColor.copy(alpha = if (canTake) 0.16f else 0.06f)),
                contentAlignment = Alignment.Center,
            ) { Text("+", color = teamColor.copy(alpha = if (canTake) 1f else 0.4f), fontSize = TypeScale.title, fontWeight = FontWeight.Black) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(S.seatNumber(slot.seat), color = Ink.body, fontSize = TypeScale.body, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(
                    if (canTake) S.tapToSit else S.freeSeat,
                    color = if (canTake) Palette.Brass else Ink.faint, fontSize = TypeScale.caption, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RoleBadge(text: String) {
    Text(
        text.uppercase(),
        color = Palette.Brass, fontSize = TypeScale.caption, fontWeight = FontWeight.Black,
        modifier = Modifier
            .padding(end = Space.xs)
            .clip(RoundedCornerShape(50))
            .border(1.dp, Palette.Brass.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = Space.s, vertical = Space.xxs),
    )
}

/** Calm "we're waiting" bar for guests, in place of a start button they can't use. */
@Composable
private fun WaitingPill(text: String) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val pulse = if (reduced) 1f else {
        val t = rememberInfiniteTransition()
        t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse)).value
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.buttonHeight)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = Space.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterHorizontally),
    ) {
        Box(Modifier.size(10.dp).alpha(pulse).clip(CircleShape).background(Palette.Brass))
        Text(text, color = Ink.body, fontSize = TypeScale.body, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
