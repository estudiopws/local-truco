package com.localtruco.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localtruco.app.AppServices
import com.localtruco.app.AppState
import com.localtruco.app.Screen
import com.localtruco.app.i18n.Lang
import com.localtruco.app.i18n.S
import com.localtruco.app.practice.EngineNotReadyException
import com.localtruco.app.practice.PracticeMatch
import com.localtruco.app.table.FlipCard
import com.localtruco.app.theme.Palette
import com.localtruco.engine.GameOptions
import com.localtruco.games.truco.Card
import com.localtruco.games.truco.Suit
import com.localtruco.games.truco.TrucoGame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Composable
fun HomeScreen(app: AppState) {
    var notice by remember { mutableStateOf<String?>(null) }
    val s = S
    ScreenScaffold(
        title = "",
        onBack = null,
        actions = { TextButton({ app.navigate(Screen.Settings) }) { Text(S.settings, color = Color.White.copy(alpha = 0.8f)) } },
    ) {
        // Title with a little fan of cards.
        Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
            val cards = listOf(Card(1, Suit.ESPADAS), Card(1, Suit.BASTOS), Card(7, Suit.ESPADAS))
            cards.forEachIndexed { i, c ->
                FlipCard(
                    c,
                    Modifier.width(74.dp).graphicsLayer {
                        rotationZ = (i - 1) * 14f
                        translationX = (i - 1) * 46f * density
                        translationY = (if (i == 1) -8f else 6f) * density
                    },
                )
            }
        }
        Text(
            "TRUCO",
            style = TextStyle(
                brush = Brush.verticalGradient(listOf(Color(0xFFFFF1C1), Palette.Brass, Color(0xFFB4741C))),
                fontSize = 54.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
                shadow = Shadow(Color.Black, blurRadius = 14f),
            ),
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text("Argentino", color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp, modifier = Modifier.align(Alignment.CenterHorizontally))

        OutlinedTextField(
            value = app.playerName,
            onValueChange = { app.playerName = it.take(20) },
            label = { Text(S.yourName) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        MenuButton(S.practiceTable, S.practiceTableHint, primary = true) { app.navigate(Screen.PracticeSetup) }
        MenuButton(S.hostMatch, S.hostMatchHint, primary = false) {
            val sessions = AppServices.sessions
            val transport = AppServices.createTransport()
            if (sessions == null || transport == null) {
                notice = s.networkUnavailable
            } else {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                val me = app.me(s.defaultPlayerName)
                val handle = sessions.host(TrucoGame, transport, me, s.roomNameFor(me.name), scope)
                app.navigate(Screen.Match(handle, scope))
            }
        }
        MenuButton(S.joinMatch, S.joinMatchHint, primary = false) {
            if (!AppServices.networkAvailable) notice = s.networkUnavailable else app.navigate(Screen.Join)
        }
        notice?.let { NoticePill(it, modifier = Modifier.align(Alignment.CenterHorizontally)) }
        TextButton({ app.navigate(Screen.PreviewTable(4)) }, Modifier.align(Alignment.CenterHorizontally)) {
            Text(S.layoutPreview, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun MenuButton(title: String, hint: String, primary: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (primary) Brush.horizontalGradient(listOf(Color(0xFFE8B04B), Color(0xFFC98A2E)))
                else Brush.horizontalGradient(listOf(Color(0x66000000), Color(0x44000000))),
            )
            .border(1.dp, Palette.Brass.copy(alpha = if (primary) 0f else 0.35f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = if (primary) 18.dp else 14.dp),
    ) {
        Text(
            title, color = if (primary) Palette.Ink else Color.White,
            fontSize = if (primary) 21.sp else 18.sp, fontWeight = FontWeight.Black,
        )
        Text(hint, color = if (primary) Palette.Ink.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
    }
}

@Composable
fun SettingsScreen(app: AppState) {
    ScreenScaffold(S.settings, onBack = { app.navigate(Screen.Home) }) {
        SectionCard {
            OutlinedTextField(
                value = app.playerName,
                onValueChange = { app.playerName = it.take(20) },
                label = { Text(S.yourName) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SectionCard(S.language) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(app.lang == Lang.ES_AR, { app.lang = Lang.ES_AR }, label = { Text("Español (AR)") })
                FilterChip(app.lang == Lang.EN, { app.lang = Lang.EN }, label = { Text("English") })
            }
        }
        SectionCard {
            LabeledSwitch(S.reducedMotion, app.reducedMotion, hint = S.reducedMotionHint) { app.reducedMotion = it }
        }
    }
}

@Composable
fun PracticeSetupScreen(app: AppState) {
    var format by remember { mutableStateOf(TrucoGame.FORMAT_2V2) }
    var options by remember { mutableStateOf(GameOptions()) }
    var error by remember { mutableStateOf<String?>(null) }
    val s = S
    ScreenScaffold(S.practiceSetupTitle, onBack = { app.navigate(Screen.Home) }) {
        Text(S.practiceTableHint, color = Color.White.copy(alpha = 0.7f))
        SectionCard(S.format) {
            FormatPicker(TrucoGame.formats, format, enabled = true) { format = it }
        }
        SectionCard(S.options) {
            OptionsEditor(TrucoGame.optionSpecs, options, enabled = true) { k, v -> options = options.with(k, v) }
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
                val names = (0 until format.playerCount).map { seat ->
                    if (seat == 0 && app.playerName.isNotBlank()) app.playerName.trim() else s.seatName(seat)
                }
                try {
                    val match = PracticeMatch.create(format, options, names, scope)
                    app.navigate(Screen.Practice(match, scope))
                } catch (e: EngineNotReadyException) {
                    error = s.engineNotReady
                    app.navigate(Screen.PreviewTable(format.playerCount))
                }
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) { Text(S.start, fontSize = 18.sp, fontWeight = FontWeight.Black) }
        error?.let { Text(it, color = Palette.Danger) }
    }
}
