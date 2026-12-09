package com.localtruco.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localtruco.app.AppState
import com.localtruco.app.Screen
import com.localtruco.app.i18n.S
import com.localtruco.app.practice.PracticeMatch
import com.localtruco.app.preview.PreviewData
import com.localtruco.app.table.TableCallbacks
import com.localtruco.app.table.TableInput
import com.localtruco.app.table.TablePlayer
import com.localtruco.app.table.TeamMark
import com.localtruco.app.table.TrucoTableRenderer
import com.localtruco.app.theme.Palette
import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.session.SessionEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Seat chips ("view as"), follow-the-action and see-all toggles. */
@Composable
fun SeatSwitcher(
    seats: List<Triple<Int, String, Int>>,
    viewingSeat: Int,
    awaitingSeats: Set<Int>,
    followAction: Boolean,
    showAll: Boolean,
    onSeat: (Int) -> Unit,
    onFollow: (Boolean) -> Unit,
    onShowAll: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Practice bots toggle; null hides it (preview screen). */
    bots: Boolean? = null,
    onBots: (Boolean) -> Unit = {},
    /** Landscape: chips and toggles share one scrollable row to save height. */
    singleRow: Boolean = false,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.55f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (singleRow) Toggles(bots, followAction, showAll, onBots, onFollow, onShowAll)
            Text(if (bots == true) S.playAs else S.viewAs, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            for ((seat, name, team) in seats) {
                val selected = seat == viewingSeat
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) Palette.team(team).copy(alpha = 0.9f) else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Palette.team(team).copy(alpha = 0.7f), RoundedCornerShape(50))
                        .clickable { onSeat(seat) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TeamMark(team, 8.dp)
                    Text(name, color = if (selected) Palette.Ink else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (seat in awaitingSeats) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (selected) Palette.Ink else Palette.Brass))
                    }
                }
            }
        }
        if (!singleRow) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Toggles(bots, followAction, showAll, onBots, onFollow, onShowAll)
            }
        }
    }
}

@Composable
private fun Toggles(
    bots: Boolean?,
    followAction: Boolean,
    showAll: Boolean,
    onBots: (Boolean) -> Unit,
    onFollow: (Boolean) -> Unit,
    onShowAll: (Boolean) -> Unit,
) {
    if (bots != null) MiniToggle(S.bots, bots, onBots)
    if (bots != true) MiniToggle(S.followAction, followAction, onFollow)
    MiniToggle(S.seeAllCards, showAll, onShowAll)
}

@Composable
private fun MiniToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(!checked) }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
        Switch(
            checked, onChange,
            Modifier.graphicsLayer { scaleX = 0.7f; scaleY = 0.7f },
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Brass),
        )
    }
}

@Composable
fun PracticeScreen(app: AppState, match: PracticeMatch) {
    val state by match.state.collectAsState()
    val viewing by match.viewing.collectAsState()
    val scope = rememberCoroutineScope()
    val events = remember(match) {
        match.events.filterIsInstance<SessionEvent.Game<TrucoEvent>>().map { it.event }
    }
    var notice by remember { mutableStateOf<String?>(null) }
    val s = S
    LaunchedEffect(match) {
        match.events.filterIsInstance<SessionEvent.ActionRejected>().collect {
            notice = s.actionRejected + ": " + it.reason
        }
    }
    LaunchedEffect(notice) { if (notice != null) { delay(2500); notice = null } }

    val players = match.playerInfos
    val view = state.view ?: return
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val landscape = maxWidth > maxHeight
        Column(Modifier.fillMaxSize()) {
            SeatSwitcher(
                singleRow = landscape,
                seats = state.seats.map { Triple(it.seat, it.player?.name ?: "?", it.team) },
                viewingSeat = viewing.seat,
                awaitingSeats = match.awaitingSeats,
                followAction = viewing.followAction,
                showAll = viewing.showAll,
                onSeat = match::setViewerSeat,
                onFollow = match::setFollowAction,
                bots = viewing.bots,
                onBots = match::setBots,
                onShowAll = match::setShowAll,
            )
            key(match.gameNumber) { TrucoTableRenderer.Table(
                input = TableInput(
                    view = view,
                    perspective = players[viewing.seat].id,
                    legalActions = state.legalActions,
                    players = players.associate { it.id to TablePlayer(it.id, it.name) },
                ),
                events = events,
                callbacks = TableCallbacks(
                    onAction = { a -> scope.launch { match.sendAction(a) } },
                    onPlayAgain = { match.restart() },
                    onExit = { app.navigate(Screen.Home) },
                ),
                modifier = Modifier.weight(1f).consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
            ) }
        }
        notice?.let { NoticePill(it, Palette.Danger, Modifier.align(Alignment.Center)) }
    }
}

/** Table with scripted fake data, for layout/animation checks while the engine is a stub. */
@Composable
fun PreviewTableScreen(app: AppState, playerCount: Int) {
    var full by remember(playerCount) { mutableStateOf(PreviewData.view(playerCount)) }
    var seat by remember { mutableIntStateOf(0) }
    var follow by remember { mutableStateOf(true) }
    var showAll by remember { mutableStateOf(false) }
    val events = remember { MutableSharedFlow<TrucoEvent>(extraBufferCapacity = 64) }
    val scope = rememberCoroutineScope()
    val n = full.seats.size
    val awaiting = full.pendingCanto?.let { p -> full.seats.filter { it.team == p.respondingTeam }.map { it.seat }.toSet() }
        ?: full.seats.filter { it.player == full.turn }.map { it.seat }.toSet()
    val view = PreviewData.project(full, if (showAll) null else seat)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val landscape = maxWidth > maxHeight
        Column(Modifier.fillMaxSize()) {
            SeatSwitcher(
                singleRow = landscape,
                seats = full.seats.map { Triple(it.seat, PreviewData.names[it.seat], it.team) },
                viewingSeat = seat,
                awaitingSeats = awaiting,
                followAction = follow,
                showAll = showAll,
                onSeat = { seat = it; follow = false },
                onFollow = { follow = it },
                onShowAll = { showAll = it },
            )
            TrucoTableRenderer.Table(
                input = TableInput(
                    view = view,
                    perspective = PreviewData.pid(seat),
                    legalActions = PreviewData.legalFor(full, seat),
                    players = (0 until n).associate { PreviewData.pid(it) to TablePlayer(PreviewData.pid(it), PreviewData.names[it]) },
                ),
                events = events,
                callbacks = TableCallbacks(
                    onAction = { a ->
                        val (next, evs) = PreviewData.react(full, seat, a)
                        evs.forEach { events.tryEmit(it) }
                        full = next
                        if (follow) scope.launch {
                            delay(900)
                            val aw = full.pendingCanto?.let { p -> full.seats.firstOrNull { it.team == p.respondingTeam }?.seat }
                                ?: full.seats.firstOrNull { it.player == full.turn }?.seat
                            if (aw != null) seat = aw
                        }
                    },
                    onPlayAgain = { full = PreviewData.view(playerCount) },
                    onExit = { app.navigate(Screen.Home) },
                ),
                modifier = Modifier.weight(1f).consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
            )
        }
    }
}

internal fun Map<PlayerId, TablePlayer>.nameOf(id: PlayerId) = this[id]?.name ?: id.value
