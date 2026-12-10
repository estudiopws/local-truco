package com.localtruco.app.table

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.localtruco.app.i18n.S
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.Palette
import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.games.truco.TrucoView
import kotlinx.coroutines.flow.Flow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The polished-2.5D Compose renderer for Truco. */
object TrucoTableRenderer : TableRenderer<TrucoAction, TrucoView, TrucoEvent> {
    @Composable
    override fun Table(
        input: TableInput<TrucoAction, TrucoView>,
        events: Flow<TrucoEvent>,
        callbacks: TableCallbacks<TrucoAction>,
        modifier: Modifier,
    ) = TrucoTable(input, events, callbacks, modifier)
}

@Composable
fun TrucoTable(
    input: TableInput<TrucoAction, TrucoView>,
    events: Flow<TrucoEvent>,
    callbacks: TableCallbacks<TrucoAction>,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val director = remember { TableDirector() }
    director.onView(input.view)
    LaunchedEffect(events) { events.collect { director.onEvent(it) } }

    val current = director.moments.firstOrNull()
    LaunchedEffect(current?.id) {
        if (current != null) {
            // Speed through a backlog so the table never lags far behind the game.
            frameDelay(current.durationMs(reduced) / (if (director.moments.size > 2) 3 else 1))
            director.skip(current)
        }
    }

    val hold = director.hold
    val view = director.displayedView(input.view)
    val perspective: PlayerId? = (if (hold != null) view.viewer else null) ?: input.perspective ?: view.viewer
    val seats = view.seats
    val mySeatIdx = seats.indexOfFirst { it.player == perspective }.takeIf { it >= 0 } ?: 0
    val me = seats.getOrNull(mySeatIdx)
    val perspectiveTeam = if (perspective != null) me?.team else null
    val nameOf: (PlayerId) -> String = { id -> input.players[id]?.name ?: id.value }
    val teamOf: (PlayerId) -> Int? = { id -> seats.firstOrNull { it.player == id }?.team }
    val pending = view.pendingCanto
    val awaited: Set<PlayerId> = if (pending != null) {
        seats.filter { it.team == pending.respondingTeam && it.inHand }.map { it.player }.toSet()
    } else {
        setOfNotNull(view.turn)
    }
    val interactive = input.interactive && hold == null && !view.finished
    val legal = if (interactive) input.legalActions else emptyList()
    val playable = legal.filterIsInstance<TrucoAction.PlayCard>().map { it.card }.toSet()

    // Collect sweep at the end of a hand, once its moment is on screen.
    val currentHandEnd = current as? TableMoment.HandEnd
    val collect = remember(currentHandEnd?.id) { Animatable(0f) }
    LaunchedEffect(currentHandEnd?.id) {
        if (currentHandEnd != null && !reduced) {
            frameDelay((currentHandEnd.durationMs(reduced) - 650).coerceAtLeast(0))
            collect.animateTo(1f, tween(500))
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // Landscape phones: HUD, my strip and calls move to a side panel so the table and hand keep the height.
        val landscape = maxWidth > maxHeight
        val screenH = maxHeight
        FeltBackground()
        val tableArea: @Composable (Modifier, Dp) -> Unit = { m, bottomReserve ->
            TableArea(
                view = view,
                input = input,
                mySeatIdx = mySeatIdx,
                awaited = awaited,
                nameOf = nameOf,
                teamOf = teamOf,
                perspectiveTeam = perspectiveTeam,
                collect = collect.value,
                landscape = landscape,
                bottomReserve = bottomReserve,
                modifier = m,
            )
        }
        val myHand: @Composable (Modifier) -> Unit = { m ->
            val hand = me?.hand
            if (hand != null) {
                HandFan(
                    cards = hand,
                    playable = playable,
                    interactive = interactive,
                    handNumber = view.handNumber,
                    onPlay = { callbacks.onAction(TrucoAction.PlayCard(it)) },
                    maxCardHeight = if (landscape) screenH * 0.28f else 200.dp,
                    modifier = m,
                )
            } else if (me != null) {
                Box(m.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    MiniHand(me.cardsInHand, null, 48.dp, view.handNumber)
                }
            }
        }
        val myStrip: @Composable (Boolean) -> Unit = { stacked ->
            if (me != null) {
                val pending = view.pendingCanto
                if (pending != null) {
                    PendingCallStrip(
                        callerName = nameOf(pending.calledBy),
                        callerTeam = teamOf(pending.calledBy),
                        canto = S.canto(pending.canto),
                        answering = teamName(pending.respondingTeam, perspectiveTeam, view.teamCount),
                        respondingIsMine = perspectiveTeam == pending.respondingTeam && input.perspective != null,
                        stacked = stacked,
                    )
                } else {
                    MyStrip(view, input, me.player, me.team, awaited, nameOf, stacked)
                }
            }
        }

        if (!landscape) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // Top HUD: back + score, then a slim bar with hand info, trick pips and the hand's value.
                Row(
                    Modifier.fillMaxWidth().padding(start = 2.dp, end = 10.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackChip(callbacks.onExit)
                    ScorePanel(view, perspectiveTeam, Modifier.weight(1f))
                }
                HandInfoBar(
                    view,
                    spectator = input.perspective == null,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
                tableArea(Modifier.weight(1f).fillMaxWidth(), 0.dp)
                myStrip(false)
                ActionBar(legal, enabled = interactive, onAction = callbacks.onAction, modifier = Modifier.padding(vertical = 4.dp))
                myHand(Modifier.padding(bottom = if (me?.hand != null) 8.dp else 12.dp))
            }
        } else {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Column(
                    Modifier.width(300.dp).fillMaxHeight().padding(start = 2.dp, top = 6.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BackChip(callbacks.onExit)
                        ScorePanel(view, perspectiveTeam, Modifier.weight(1f))
                    }
                    HandInfoBar(view, spectator = input.perspective == null, modifier = Modifier.padding(start = 6.dp))
                    Spacer(Modifier.weight(1f))
                    myStrip(true)
                    ActionBar(legal, enabled = interactive, onAction = callbacks.onAction)
                }
                // The table takes the full height; my hand overlaps its bottom edge, where only my own seat is.
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val handH = screenH * 0.28f + 34.dp
                    tableArea(Modifier.fillMaxSize(), handH * 0.55f)
                    myHand(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
                }
            }
        }

        // Moments.
        val teamLabel: @Composable (Int) -> String = { teamName(it, perspectiveTeam, view.teamCount) }
        when (current) {
            is TableMoment.Call -> CallBanner(
                current.id, nameOf(current.player), teamOf(current.player), current.canto,
                Modifier.align(Alignment.Center).noRippleClick { director.skip(current) },
            )
            is TableMoment.Answer -> AnswerBanner(
                current.id, nameOf(current.player), if (current.quiero) "¡${S.quiero}!" else S.noQuiero, current.quiero,
                Modifier.align(Alignment.Center).noRippleClick { director.skip(current) },
            )
            is TableMoment.Mazo -> AnswerBanner(
                current.id, nameOf(current.player), S.irseAlMazo, null,
                Modifier.align(Alignment.Center).noRippleClick { director.skip(current) },
            )
            is TableMoment.Showdown -> ShowdownPanel(
                current, nameOf, teamOf, teamLabel,
                Modifier.align(Alignment.Center).noRippleClick { director.skip(current) },
            )
            is TableMoment.HandEnd -> Box(
                Modifier.fillMaxSize().noRippleClick { director.skip(current) }.padding(bottom = if (landscape) 150.dp else 250.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                HandEndToast(
                    S.handWonSummary(teamLabel(current.winnerTeam), current.points, S.reasonLabel(current.reason)),
                    current.winnerTeam,
                )
            }
            null -> Unit
        }

        if (view.finished && director.moments.none { it is TableMoment.HandEnd || it is TableMoment.Showdown }) {
            val w = view.winnerTeam
            val won = if (perspectiveTeam != null && w != null && input.perspective != null) w == perspectiveTeam else null
            GameOverOverlay(
                won = won,
                winnerLabel = if (w != null && won == null) S.teamWins(teamLabel(w)) else "",
                scores = (0 until view.teamCount).map { teamLabel(it) to view.teamScores.getOrElse(it) { 0 } },
                onPlayAgain = callbacks.onPlayAgain,
                onExit = callbacks.onExit,
            )
        }
    }
}

/** The local player's identity and status. [stacked] puts the status on its own line (narrow side panel). */
@Composable
private fun MyStrip(
    view: TrucoView,
    input: TableInput<TrucoAction, TrucoView>,
    player: PlayerId,
    team: Int,
    awaited: Set<PlayerId>,
    nameOf: (PlayerId) -> String,
    stacked: Boolean,
) {
    val status = when {
        view.finished -> ""
        player in awaited && input.perspective != null -> S.yourTurn
        awaited.isNotEmpty() -> S.waitingFor(awaited.joinToString(", ") { nameOf(it) })
        else -> ""
    }
    val statusText: @Composable () -> Unit = {
        Text(
            status,
            color = if (player in awaited) Palette.Brass else Color.White.copy(alpha = 0.7f),
            fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Avatar(nameOf(player), team, 28.dp, glowing = player in awaited)
            TeamMark(team, 9.dp)
            Text(
                nameOf(player), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (view.mano == player) MarkerChip(S.mano)
            if (view.dealer == player) MarkerChip(S.dealer, Palette.TeamNeutral)
            if (!stacked) {
                Spacer(Modifier.weight(1f))
                statusText()
            }
        }
        if (stacked && status.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            statusText()
        }
    }
}

/**
 * Replaces [MyStrip] while a call (truco, envido, flor...) waits for an answer: who sang it and who must
 * answer, right above the answer buttons. Same footprint as [MyStrip], so the table never shifts.
 */
@Composable
private fun PendingCallStrip(
    callerName: String,
    callerTeam: Int?,
    canto: String,
    answering: String,
    respondingIsMine: Boolean,
    stacked: Boolean,
) {
    val who: @Composable () -> Unit = {
        Text(
            S.calledBy(callerName, canto),
            color = Palette.Brass, fontWeight = FontWeight.Black, fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    val answer: @Composable () -> Unit = {
        Text(
            S.answerPending(answering),
            color = if (respondingIsMine) Color.White else Color.White.copy(alpha = 0.7f),
            fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Palette.Brass.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Avatar(callerName, callerTeam, 28.dp, glowing = false)
            if (stacked) {
                who()
            } else {
                Box(Modifier.weight(1f)) { who() }
                answer()
            }
        }
        if (stacked) {
            Spacer(Modifier.height(4.dp))
            answer()
        }
    }
}

@Composable
private fun Modifier.noRippleClick(onClick: () -> Unit): Modifier =
    clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)

@Composable
private fun TableArea(
    view: TrucoView,
    input: TableInput<TrucoAction, TrucoView>,
    mySeatIdx: Int,
    awaited: Set<PlayerId>,
    nameOf: (PlayerId) -> String,
    teamOf: (PlayerId) -> Int?,
    perspectiveTeam: Int?,
    collect: Float,
    landscape: Boolean,
    /** Height at the bottom covered by my hand (landscape overlay); the seat layout stays above it. */
    bottomReserve: Dp,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    // Plays already on the table when the screen first appeared must not fly in.
    val known = remember { mutableSetOf<String>() }
    val initialized = remember { booleanArrayOf(false) }
    SideEffect { initialized[0] = true }

    BoxWithConstraints(modifier) {
        val n = view.seats.size.coerceAtLeast(1)
        val compact = n >= 6 || landscape
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat() - with(density) { bottomReserve.toPx() }
        // Landscape uses row-shaped badges (avatar beside name and cards): half the height.
        val badgeW = with(density) { (if (landscape) 140.dp else if (compact) 84.dp else 104.dp).toPx() }
        val badgeH = with(density) { (if (landscape) 60.dp else if (compact) 104.dp else 120.dp).toPx() }
        val c = Offset(w / 2, h / 2)
        val rx = w / 2 - badgeW / 2 - with(density) { 2.dp.toPx() }
        val ry = h / 2 - badgeH / 2
        // Width-driven in portrait; on short tables the height caps it so opposite tricks don't collide.
        val cardW = minDp(
            minDp(maxWidth * (if (n >= 6) 0.115f else 0.15f), 72.dp),
            (maxHeight - bottomReserve) * (if (landscape) 0.17f else 0.22f),
        )
        val cardWpx = with(density) { cardW.toPx() }
        val cardHpx = cardWpx / CARD_ASPECT
        fun rel(seat: Int) = ((seat - mySeatIdx) % n + n) % n
        fun angle(r: Int): Double = when {
            !landscape -> PI / 2 - r * 2 * PI / n
            r == 0 -> PI / 2
            n == 2 -> -PI / 2
            // Landscape: opponents on an arc from right (slightly below centre) over the top to the left.
            else -> {
                val start = 0.35
                val end = -PI - 0.35
                start + (r - 1) * (end - start) / (n - 2)
            }
        }
        fun seatPoint(r: Int): Offset {
            if (r == 0) return Offset(c.x, h + with(density) { 40.dp.toPx() })
            val a = angle(r)
            return Offset(c.x + (rx * cos(a)).toFloat(), c.y + (ry * sin(a)).toFloat())
        }
        fun slotPoint(r: Int): Offset {
            val a = angle(r)
            if (landscape) {
                // Just inside each seat: clear of its (wide, short) badge by half a card.
                val sx = (rx - badgeW / 2 - cardWpx * 0.6f).coerceAtLeast(rx * 0.3f)
                val sy = (ry - badgeH / 2 - cardHpx * 0.6f).coerceAtLeast(ry * 0.3f)
                return Offset(c.x + (sx * cos(a)).toFloat(), c.y + (sy * sin(a)).toFloat())
            }
            val f = if (compact) 0.56f else 0.5f
            return Offset(c.x + (rx * f * cos(a)).toFloat(), c.y + (ry * f * sin(a)).toFloat())
        }
        /** Direction along which a player's three trick cards are laid out (unit vector). */
        fun tangent(r: Int): Offset {
            val a = angle(r)
            var tx = (-rx * sin(a)).toFloat()
            var ty = (ry * cos(a)).toFloat()
            val len = sqrt(tx * tx + ty * ty).coerceAtLeast(1e-3f)
            tx /= len; ty /= len
            if (tx < -1e-3f || (abs(tx) <= 1e-3f && ty < 0)) { tx = -tx; ty = -ty }
            return Offset(tx, ty)
        }


        // Seats (everyone but me). The player who sang the pending call wears a speech bubble, above the cards.
        val pending = view.pendingCanto
        view.seats.forEachIndexed { idx, seat ->
            val r = rel(idx)
            if (r == 0) return@forEachIndexed
            val p = seatPoint(r)
            val shout = if (pending != null && pending.calledBy == seat.player) S.cantoShout(pending.canto) else null
            SeatBadge(
                name = nameOf(seat.player),
                team = seat.team,
                cardsInHand = seat.cardsInHand,
                visibleHand = seat.hand,
                isMano = view.mano == seat.player,
                isDealer = view.dealer == seat.player,
                awaited = seat.player in awaited,
                connected = input.players[seat.player]?.connected ?: true,
                inHand = seat.inHand,
                compact = compact,
                row = landscape,
                handNumber = view.handNumber,
                shout = shout,
                shoutSide = when {
                    p.y < c.y - ry * 0.7f -> ShoutSide.Left
                    p.x > c.x + rx * 0.3f -> ShoutSide.AboveLeftward
                    p.x < c.x - rx * 0.3f -> ShoutSide.AboveRightward
                    else -> ShoutSide.Above
                },
                modifier = Modifier.centerAt(p).zIndex(if (shout != null) 20f else 0f),
            )
        }

        // Played cards, in front of each player, one per trick.
        val spacing = if (compact) 0.5f else 0.62f
        for (trick in view.tricks) {
            for (play in trick.plays) {
                val seatIdx = view.seats.indexOfFirst { it.player == play.player }
                if (seatIdx < 0) continue
                val r = rel(seatIdx)
                val t = tangent(r)
                val along = (trick.index - 1) * spacing * (if (abs(t.y) > 0.7f) cardHpx * 0.55f else cardWpx)
                val slot = slotPoint(r) + t * along
                val k = "${view.handNumber}-${trick.index}-${play.player.value}"
                val isNew = remember(k) { (initialized[0] && k !in known).also { known += k } }
                val origin = seatPoint(r)
                val team = teamOf(play.player)
                val won = trick.complete && !trick.parda && trick.winner == play.player
                val lost = trick.complete && !trick.parda && trick.winnerTeam != team
                key(k) {
                    TableCard(
                        card = play.card,
                        key = k,
                        width = cardW,
                        restingRotation = ((k.hashCode() % 9) - 4).toFloat(),
                        animateFrom = if (isNew) origin - slot else null,
                        startFaceDown = r != 0,
                        highlight = when {
                            won -> Palette.Brass
                            trick.complete && trick.parda -> Color.White.copy(alpha = 0.7f)
                            else -> null
                        },
                        dim = lost,
                        collect = collect,
                        collectTo = c - slot,
                        modifier = Modifier.centerAt(slot).zIndex(1f + trick.index),
                    )
                }
            }
        }
    }
}
