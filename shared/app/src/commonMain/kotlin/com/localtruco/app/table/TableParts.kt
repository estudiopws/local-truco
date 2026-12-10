package com.localtruco.app.table

import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localtruco.app.i18n.S
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.Palette
import com.localtruco.games.truco.Canto
import com.localtruco.games.truco.HandMode
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

/** Places the element so its centre sits at [p] (px, relative to the parent's top-left). */
fun Modifier.centerAt(p: Offset): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(placeable.width, placeable.height) {
        placeable.place((p.x - placeable.width / 2f).roundToInt(), (p.y - placeable.height / 2f).roundToInt())
    }
}

/** Lit felt: radial light pool, vignette, and a wooden rail at the screen edge. */
@Composable
fun FeltBackground(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        drawRect(Palette.WoodDark)
        val rail = size.minDimension * 0.025f
        drawRect(
            Brush.verticalGradient(listOf(Palette.WoodLight, Palette.WoodDark, Palette.WoodLight)),
        )
        val feltTopLeft = Offset(rail, rail)
        val feltSize = Size(size.width - rail * 2, size.height - rail * 2)
        drawRoundRect(
            Brush.radialGradient(
                colors = listOf(Palette.FeltCenter, Palette.FeltMid, Palette.FeltEdge),
                center = Offset(size.width / 2, size.height * 0.45f),
                radius = max(size.width, size.height) * 0.75f,
            ),
            topLeft = feltTopLeft,
            size = feltSize,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(rail * 2),
        )
        // Subtle felt grain: faint diagonal hatching.
        val step = 6.dp.toPx()
        var x = -size.height
        val grain = Color.White.copy(alpha = 0.018f)
        while (x < size.width) {
            drawLine(grain, Offset(x, 0f), Offset(x + size.height, size.height), strokeWidth = 1f)
            x += step
        }
        // Vignette.
        drawRect(
            Brush.radialGradient(
                colors = listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                center = Offset(size.width / 2, size.height * 0.45f),
                radius = max(size.width, size.height) * 0.8f,
            ),
        )
        // Inner rail shadow.
        drawRoundRect(
            Color.Black.copy(alpha = 0.35f),
            topLeft = feltTopLeft,
            size = feltSize,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(rail * 2),
            style = Stroke(rail * 0.8f),
        )
    }
}

/** Team marker: team 0 = circle, team 1 = diamond, others = square. Shape + colour. */
@Composable
fun TeamMark(team: Int?, size: Dp = 10.dp, modifier: Modifier = Modifier) {
    val color = Palette.team(team)
    Canvas(modifier.size(size)) {
        when (team) {
            0 -> drawCircle(color)
            1 -> drawPath(Path().apply {
                moveTo(this@Canvas.size.width / 2, 0f)
                lineTo(this@Canvas.size.width, this@Canvas.size.height / 2)
                lineTo(this@Canvas.size.width / 2, this@Canvas.size.height)
                lineTo(0f, this@Canvas.size.height / 2)
                close()
            }, color)
            else -> drawRect(color)
        }
    }
}

@Composable
fun Avatar(name: String, team: Int?, size: Dp, glowing: Boolean, modifier: Modifier = Modifier) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val pulse = if (glowing && !reduced) {
        val t = rememberInfiniteTransition()
        t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse)).value
    } else if (glowing) 1f else 0f
    val color = Palette.team(team)
    Box(
        modifier
            .size(size)
            .drawBehind {
                if (pulse > 0f) {
                    drawCircle(Palette.Brass.copy(alpha = 0.45f * pulse), radius = this.size.minDimension * 0.75f)
                    drawCircle(Palette.Brass.copy(alpha = pulse), radius = this.size.minDimension * 0.56f, style = Stroke(3.dp.toPx()))
                }
            }
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.95f), color.copy(alpha = 0.55f))))
            .border(2.dp, Color.Black.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            color = Palette.Ink,
            fontWeight = FontWeight.Black,
            fontSize = (size.value * 0.45f).sp,
        )
    }
}

@Composable
fun MarkerChip(text: String, color: Color = Palette.Brass) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        color = Palette.Ink,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

/** An opponent/partner seat around the table. */
@Composable
fun SeatBadge(
    name: String,
    team: Int,
    cardsInHand: Int,
    visibleHand: List<com.localtruco.games.truco.Card>?,
    isMano: Boolean,
    isDealer: Boolean,
    awaited: Boolean,
    connected: Boolean,
    inHand: Boolean,
    compact: Boolean,
    handNumber: Int,
    modifier: Modifier = Modifier,
    /** Landscape: avatar on the left, name and cards on the right (short and wide). */
    row: Boolean = false,
    /** Pending call this player sang ("¡Truco!"): drawn as a speech bubble next to the avatar. */
    shout: String? = null,
    shoutSide: ShoutSide = ShoutSide.Above,
) {
    val avatar = if (compact) 36.dp else 44.dp
    if (row) {
        Row(
            modifier.width(140.dp).alpha(if (inHand) 1f else 0.4f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Avatar(name, team, 36.dp, glowing = awaited)
                if (shout != null) ShoutBubble(shout, shoutSide, Modifier.align(if (shoutSide == ShoutSide.Left) Alignment.CenterStart else Alignment.TopCenter))
                if (!connected) {
                    Box(
                        Modifier.align(Alignment.TopEnd).size(10.dp).clip(CircleShape).background(Palette.Danger)
                            .border(1.5.dp, Color.White, CircleShape),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    TeamMark(team, 8.dp)
                    Text(
                        name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isMano) MarkerChip(S.mano)
                    if (isDealer) MarkerChip(S.dealer, Palette.TeamNeutral)
                }
                MiniHand(cardsInHand, visibleHand, 18.dp, handNumber)
            }
        }
        return
    }
    Column(
        modifier.width(if (compact) 84.dp else 104.dp).alpha(if (inHand) 1f else 0.4f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Avatar(name, team, avatar, glowing = awaited)
            if (shout != null) ShoutBubble(shout, shoutSide, Modifier.align(if (shoutSide == ShoutSide.Left) Alignment.CenterStart else Alignment.TopCenter))
            if (!connected) {
                Box(
                    Modifier.align(Alignment.TopEnd).size(12.dp).clip(CircleShape).background(Palette.Danger)
                        .border(1.5.dp, Color.White, CircleShape),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            TeamMark(team, 8.dp)
            Text(
                name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (isMano || isDealer) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (isMano) MarkerChip(S.mano)
                if (isDealer) MarkerChip(S.dealer, Palette.TeamNeutral)
            }
        }
        Spacer(Modifier.height(2.dp))
        MiniHand(cardsInHand, visibleHand, if (compact) 20.dp else 24.dp, handNumber)
    }
}

/** Where a seat's speech bubble goes relative to its avatar, so it stays on screen and off the HUD. */
enum class ShoutSide { Above, AboveLeftward, AboveRightward, Left }

/**
 * Speech bubble with the call a player just sang. Pops in next to its anchor (the avatar) without taking
 * part in layout (zero size), so the seat badge never moves or grows, and it may be wider than the avatar.
 * Anchor it at the avatar's TopCenter for the Above* sides and CenterStart for [ShoutSide.Left].
 */
@Composable
fun ShoutBubble(text: String, side: ShoutSide, modifier: Modifier = Modifier) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val pop = remember(text) { Animatable(if (reduced) 1f else 0.4f) }
    LaunchedEffect(text) { if (!reduced) pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f)) }
    Text(
        text,
        color = Palette.Ink, fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 1,
        modifier = modifier
            .layout { measurable, _ ->
                val b = measurable.measure(Constraints())
                val gap = 4.dp.roundToPx()
                layout(0, 0) {
                    when (side) {
                        ShoutSide.Above -> b.place(-b.width / 2, -b.height - gap)
                        ShoutSide.AboveLeftward -> b.place(-b.width + 18.dp.roundToPx(), -b.height - gap)
                        ShoutSide.AboveRightward -> b.place(-18.dp.roundToPx(), -b.height - gap)
                        ShoutSide.Left -> b.place(-b.width - gap, -b.height / 2)
                    }
                }
            }
            .graphicsLayer {
                scaleX = pop.value; scaleY = pop.value
                transformOrigin = when (side) {
                    ShoutSide.Left -> TransformOrigin(1f, 0.5f)
                    else -> TransformOrigin(0.5f, 1f)
                }
            }
            .shadow(6.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(Palette.Brass)
            .border(1.5.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Small fan of card backs (or faces when visible). */
@Composable
fun MiniHand(count: Int, visible: List<com.localtruco.games.truco.Card>?, cardWidth: Dp, handNumber: Int) {
    val n = visible?.size ?: count
    if (n <= 0) {
        Spacer(Modifier.height(cardWidth / CARD_ASPECT))
        return
    }
    Box(Modifier.height(cardWidth / CARD_ASPECT + 4.dp).width(cardWidth + cardWidth * 0.55f * (n - 1)), contentAlignment = Alignment.TopStart) {
        for (i in 0 until n) {
            val rot = (i - (n - 1) / 2f) * 9f
            DealtIn(key = "$handNumber-$i", index = i) { m ->
                FlipCard(
                    card = visible?.getOrNull(i),
                    modifier = m
                        .width(cardWidth)
                        .offset(x = cardWidth * 0.55f * i)
                        .graphicsLayer { rotationZ = rot },
                )
            }
        }
    }
}

/** Score panel: one row per team with number and a fósforo tally (groups of five, split malas/buenas). */
@Composable
fun ScorePanel(view: TrucoView, perspectiveTeam: Int?, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Palette.Brass.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for (team in 0 until view.teamCount) {
            val score = view.teamScores.getOrElse(team) { 0 }
            val shown by animateIntAsState(score, tween(if (LocalVisualSettings.current.reducedMotion) 0 else 700))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TeamMark(team, 9.dp)
                Text(
                    teamName(team, perspectiveTeam, view.teamCount),
                    color = Palette.team(team), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(66.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "$shown", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.width(24.dp), textAlign = TextAlign.End,
                )
                Tally(shown, view.targetScore, Palette.team(team))
            }
        }
    }
}

/** Fósforos: groups of five drawn as a square with a diagonal; a gap separates malas from buenas. */
@Composable
fun Tally(score: Int, target: Int, color: Color) {
    val groups = (target + 4) / 5
    val split = if (target >= 30) groups / 2 else -1
    val g = 11.dp
    val gap = 4.dp
    Canvas(Modifier.height(g).width(g * groups + gap * (groups - 1) + if (split > 0) 6.dp else 0.dp)) {
        val gs = g.toPx()
        val gp = gap.toPx()
        val stroke = 1.6.dp.toPx()
        var x = 0f
        for (i in 0 until groups) {
            if (i == split) {
                drawLine(Palette.Brass.copy(alpha = 0.6f), Offset(x + 1.dp.toPx(), 0f), Offset(x + 1.dp.toPx(), gs), strokeWidth = 1.dp.toPx())
                x += 6.dp.toPx()
            }
            val inGroup = (score - i * 5).coerceIn(0, 5)
            val tl = Offset(x + stroke, stroke)
            val br = Offset(x + gs - stroke, gs - stroke)
            val faint = Color.White.copy(alpha = 0.12f)
            val sides = listOf(
                tl to Offset(br.x, tl.y),
                Offset(br.x, tl.y) to br,
                br to Offset(tl.x, br.y),
                Offset(tl.x, br.y) to tl,
                tl to br,
            )
            sides.forEachIndexed { k, (a, b) ->
                drawLine(if (k < inGroup) color else faint, a, b, strokeWidth = stroke, cap = StrokeCap.Round)
            }
            x += gs + gp
        }
    }
}

@Composable
fun teamName(team: Int, perspectiveTeam: Int?, teamCount: Int): String =
    if (perspectiveTeam != null && teamCount == 2) (if (team == perspectiveTeam) S.us else S.them) else S.team(team)

/**
 * Slim bar under the score: hand number and mode on the left, the three trick pips in the middle,
 * and what the hand is worth on the right.
 */
@Composable
fun HandInfoBar(view: TrucoView, spectator: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.28f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                S.handNumber(view.handNumber),
                color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
            Text(
                if (spectator) S.spectatorBadge else if (view.mode == HandMode.REDONDA) S.redonda else S.picaPica,
                color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp, maxLines = 1,
            )
        }
        TrickStrip(view)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            val level = view.trucoLevel
            if (level != null) {
                MarkerChip(S.canto(level).uppercase() + " · " + view.handValue, Palette.Brass)
            } else {
                Text(S.handValue(view.handValue), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** Three pips for the tricks of the hand: winner team shape/colour, "=" for parda, ring while in progress. */
@Composable
fun TrickStrip(view: TrucoView, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until 3) {
            val t = view.tricks.getOrNull(i)
            val done = t?.complete == true
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(
                        if (done && !t!!.parda && t.winnerTeam != null) Palette.team(t.winnerTeam).copy(alpha = 0.25f)
                        else Color.Black.copy(alpha = 0.3f),
                    )
                    .border(
                        1.5.dp,
                        when {
                            t == null -> Color.White.copy(alpha = 0.18f)
                            !t.complete -> Palette.Brass
                            else -> Color.White.copy(alpha = 0.4f)
                        },
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    done && t!!.parda -> Text("=", color = Color.White, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    done -> TeamMark(t!!.winnerTeam, 12.dp)
                    else -> Text(
                        S.trickLabel(i),
                        color = Color.White.copy(alpha = if (t == null) 0.45f else 0.9f),
                        fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun actionOrder(a: TrucoAction): Int = when (a) {
    TrucoAction.Quiero -> 0
    TrucoAction.NoQuiero -> 1
    TrucoAction.ConFlorMeAchico -> 2
    is TrucoAction.Cantar -> 10 + a.canto.ordinal
    TrucoAction.IrseAlMazo -> 100
    is TrucoAction.PlayCard -> 1000
}

@Composable
fun actionLabel(a: TrucoAction): String = when (a) {
    TrucoAction.Quiero -> S.quiero
    TrucoAction.NoQuiero -> S.noQuiero
    TrucoAction.ConFlorMeAchico -> S.conFlorMeAchico
    TrucoAction.IrseAlMazo -> S.irseAlMazo
    is TrucoAction.Cantar -> S.canto(a.canto)
    is TrucoAction.PlayCard -> a.card.toString()
}

private val envidoFamily = setOf(Canto.ENVIDO, Canto.REAL_ENVIDO, Canto.FALTA_ENVIDO)
private val florFamily = setOf(Canto.FLOR, Canto.CONTRAFLOR, Canto.CONTRAFLOR_AL_RESTO)

/** Buttons built ONLY from the legal actions (cards are played from the hand, not from here). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionBar(actions: List<TrucoAction>, enabled: Boolean, onAction: (TrucoAction) -> Unit, modifier: Modifier = Modifier) {
    val buttons = actions.filter { it !is TrucoAction.PlayCard }.distinct().sortedBy(::actionOrder)
    if (buttons.isEmpty()) return
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (a in buttons) {
            val label = actionLabel(a)
            val small = Modifier.height(38.dp)
            val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
            when {
                a == TrucoAction.Quiero -> Button(
                    { onAction(a) }, small, enabled = enabled, contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3FA66B), contentColor = Color.White),
                ) { Text(label, fontWeight = FontWeight.Bold) }
                a == TrucoAction.NoQuiero || a == TrucoAction.ConFlorMeAchico -> Button(
                    { onAction(a) }, small, enabled = enabled, contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB2463A), contentColor = Color.White),
                ) { Text(label, fontWeight = FontWeight.Bold) }
                a == TrucoAction.IrseAlMazo -> OutlinedButton({ onAction(a) }, small, enabled = enabled, contentPadding = pad) {
                    Text(label, color = Color.White.copy(alpha = 0.8f))
                }
                a is TrucoAction.Cantar && a.canto in envidoFamily -> Button(
                    { onAction(a) }, small, enabled = enabled, contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B7A8C), contentColor = Color.White),
                ) { Text(label, fontWeight = FontWeight.SemiBold) }
                a is TrucoAction.Cantar && a.canto in florFamily -> Button(
                    { onAction(a) }, small, enabled = enabled, contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8A4FB0), contentColor = Color.White),
                ) { Text(label, fontWeight = FontWeight.SemiBold) }
                else -> Button(
                    { onAction(a) }, small, enabled = enabled, contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Brass, contentColor = Palette.Ink),
                ) { Text(label, fontWeight = FontWeight.Black) }
            }
        }
    }
}

@Composable
fun BackChip(onClick: () -> Unit) {
    TextButton(onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
        Text("‹", color = Color.White.copy(alpha = 0.85f), fontSize = 26.sp)
    }
}

internal fun minDp(a: Dp, b: Dp): Dp = if (a < b) a else b
internal fun clampF(v: Float, lo: Float, hi: Float) = min(max(v, lo), hi)
