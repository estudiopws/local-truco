package com.localtruco.app.table

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localtruco.app.i18n.S
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.Palette
import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.Canto
import kotlin.math.sin

private val trucoFamily = setOf(Canto.TRUCO, Canto.RETRUCO, Canto.VALE_CUATRO)

/** Big dramatic call: "¡TRUCO!" slammed across the table with the caller's avatar. */
@Composable
fun CallBanner(momentId: Long, callerName: String, callerTeam: Int?, canto: Canto, modifier: Modifier = Modifier) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val appear = remember(momentId) { Animatable(0f) }
    val shake = remember(momentId) { Animatable(0f) }
    LaunchedEffect(momentId) {
        if (reduced) {
            appear.animateTo(1f, tween(150))
        } else {
            appear.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    LaunchedEffect(momentId) {
        if (!reduced && canto in trucoFamily) {
            shake.animateTo(1f, tween(450))
        }
    }
    val big = canto in trucoFamily || canto == Canto.FALTA_ENVIDO || canto == Canto.CONTRAFLOR_AL_RESTO
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // Dark band.
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (big) 150.dp else 120.dp)
                .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f); scaleY = appear.value.coerceIn(0f, 1.2f) }
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.78f), Color.Transparent),
                    ),
                ),
        )
        Row(
            Modifier.graphicsLayer {
                val v = appear.value
                alpha = v.coerceIn(0f, 1f)
                if (!reduced) {
                    val s = 2.2f - 1.2f * v
                    scaleX = s
                    scaleY = s
                    rotationZ = -4f * v
                    translationX = sin(shake.value * 6 * kotlin.math.PI).toFloat() * 10.dp.toPx() * (1f - shake.value)
                }
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(callerName, callerTeam, 52.dp, glowing = false)
                Text(callerName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                S.cantoShout(canto).uppercase(),
                style = TextStyle(
                    brush = Brush.verticalGradient(listOf(Color(0xFFFFF1C1), Palette.Brass, Color(0xFFB4741C))),
                    fontSize = if (big) 44.sp else 34.sp,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    shadow = Shadow(Color.Black, blurRadius = 12f),
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 260.dp),
            )
        }
    }
}

/** "¡Quiero!" / "No quiero" / "Me voy al mazo" pill. */
@Composable
fun AnswerBanner(momentId: Long, name: String, text: String, positive: Boolean?, modifier: Modifier = Modifier) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val appear = remember(momentId) { Animatable(0f) }
    LaunchedEffect(momentId) {
        appear.animateTo(1f, if (reduced) tween(120) else spring(dampingRatio = 0.5f))
    }
    val bg = when (positive) {
        true -> Color(0xFF2F8A57)
        false -> Color(0xFFA23A30)
        null -> Color(0xFF4A4A4A)
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            "$name: $text",
            modifier = Modifier
                .graphicsLayer {
                    alpha = appear.value.coerceIn(0f, 1f)
                    val s = if (reduced) 1f else 0.6f + 0.4f * appear.value
                    scaleX = s; scaleY = s
                }
                .clip(RoundedCornerShape(50))
                .background(bg)
                .border(2.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 22.dp, vertical = 10.dp),
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

/** Envido / flor showdown: every declaration, the winner highlighted, and the points. */
@Composable
fun ShowdownPanel(
    moment: TableMoment.Showdown,
    nameOf: (PlayerId) -> String,
    teamOf: (PlayerId) -> Int?,
    teamLabel: @Composable (Int) -> String,
    modifier: Modifier = Modifier,
) {
    val best = moment.declarations.filter { teamOf(it.player) == moment.winnerTeam }.maxOfOrNull { it.points }
    Column(
        modifier
            .widthIn(min = 220.dp, max = 300.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEE10231B))
            .border(2.dp, Palette.Brass, RoundedCornerShape(16.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            if (moment.flor) S.florShowdown else S.envidoShowdown,
            color = Palette.Brass, fontSize = 24.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
        )
        if (!moment.accepted) {
            Text(S.noQuieroLabel, color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
        }
        for (d in moment.declarations) {
            val team = teamOf(d.player)
            val winner = team == moment.winnerTeam && d.points == best
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (winner) Palette.Brass.copy(alpha = 0.22f) else Color.Transparent)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TeamMark(team, 9.dp)
                Spacer(Modifier.width(6.dp))
                Text(nameOf(d.player), color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(
                    "${d.points}", color = if (winner) Palette.Brass else Color.White,
                    fontSize = 20.sp, fontWeight = FontWeight.Black,
                )
            }
        }
        Text(
            "${teamLabel(moment.winnerTeam)} +${moment.points}",
            color = Palette.team(moment.winnerTeam), fontSize = 18.sp, fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun HandEndToast(text: String, team: Int, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xE6000000))
            .border(1.5.dp, Palette.team(team), RoundedCornerShape(14.dp))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamMark(team, 12.dp)
            Spacer(Modifier.width(8.dp))
            Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Text(S.tapToSkip, color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
    }
}

@Composable
fun GameOverOverlay(
    won: Boolean?,
    winnerLabel: String,
    scores: List<Pair<String, Int>>,
    onPlayAgain: (() -> Unit)?,
    onExit: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1C4434), Color(0xFF0E2219))))
                .border(2.dp, Palette.Brass, RoundedCornerShape(20.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                S.gameOverTitle(won),
                style = TextStyle(
                    brush = Brush.verticalGradient(listOf(Color(0xFFFFF1C1), Palette.Brass)),
                    fontSize = 36.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
                ),
            )
            Text(winnerLabel, color = Color.White, fontSize = 16.sp)
            for ((label, score) in scores) {
                Text("$label  $score", color = Color.White.copy(alpha = 0.85f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            if (onPlayAgain != null) {
                Button(onPlayAgain, Modifier.fillMaxWidth()) { Text(S.playAgain, fontWeight = FontWeight.Bold) }
            }
            OutlinedButton(onExit, Modifier.fillMaxWidth()) { Text(S.backToMenu) }
        }
    }
}
