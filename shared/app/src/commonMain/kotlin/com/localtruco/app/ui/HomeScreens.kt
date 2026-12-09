package com.localtruco.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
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
import com.localtruco.app.table.Avatar
import com.localtruco.app.table.FlipCard
import com.localtruco.app.table.drawSuitGlyph
import com.localtruco.app.theme.Ink
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.Palette
import com.localtruco.app.theme.Space
import com.localtruco.app.theme.TypeScale
import com.localtruco.engine.GameOptions
import com.localtruco.games.truco.Card
import com.localtruco.games.truco.Suit
import com.localtruco.games.truco.TrucoGame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun HomeScreen(app: AppState) {
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) { if (notice != null) { delay(3500); notice = null } }
    val s = S
    val onHost: () -> Unit = {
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
    val onJoin: () -> Unit = {
        if (!AppServices.networkAvailable) notice = s.networkUnavailable else app.navigate(Screen.Join)
    }
    Box(Modifier.fillMaxSize().feltBackdrop()) { MenuText {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (maxWidth > maxHeight) {
                // Landscape: hero on the left, actions on the right (still within thumb reach).
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Hero(app, showFan = maxHeight > 300.dp)
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .widthIn(max = 480.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = Space.l, vertical = Space.xs),
                        verticalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterVertically),
                    ) {
                        Row(Modifier.fillMaxWidth()) {
                            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                            TopBarButton(S.settings) { app.navigate(Screen.Settings) }
                        }
                        HomeActions(app, notice, onHost, onJoin, compact = true)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        TopBarButton(S.settings) { app.navigate(Screen.Settings) }
                    }
                    // Hero: takes whatever height is left; the card fan is dropped on short screens.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Hero(app, showFan = maxHeight > 280.dp)
                    }
                    // Thumb zone: identity + actions.
                    Column(
                        Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = Space.l).padding(bottom = Space.m),
                        verticalArrangement = Arrangement.spacedBy(Space.s),
                    ) {
                        HomeActions(app, notice, onHost, onJoin)
                    }
                }
            }
        }
    } }
}

@Composable
private fun Hero(app: AppState, showFan: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (showFan) {
            HeroFan()
            androidx.compose.foundation.layout.Spacer(Modifier.height(Space.l))
        }
        Logo()
        Text(
            if (app.playerName.isBlank()) "Argentino" else S.greeting(app.playerName.trim()),
            color = Ink.body, fontSize = TypeScale.body, fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.HomeActions(
    app: AppState, notice: String?, onHost: () -> Unit, onJoin: () -> Unit, compact: Boolean = false,
) {
    NameField(app)
    PrimaryButton(S.practiceTable, { app.navigate(Screen.PracticeSetup) }, subtitle = S.practiceTableHint)
    if (compact) {
        // Short screens: full-width rows, so titles never wrap into a third line.
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            MenuTile(S.hostMatch, S.hostMatchHint, Suit.ESPADAS, Modifier.fillMaxWidth(), true, onHost)
            MenuTile(S.joinMatch, S.joinMatchHint, Suit.OROS, Modifier.fillMaxWidth(), true, onJoin)
        }
    } else {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            MenuTile(S.hostMatch, S.hostMatchHint, Suit.ESPADAS, Modifier.weight(1f), false, onHost)
            MenuTile(S.joinMatch, S.joinMatchHint, Suit.OROS, Modifier.weight(1f), false, onJoin)
        }
    }
    if (compact && notice != null) NoticePill(notice, modifier = Modifier.align(Alignment.CenterHorizontally))
    if (!compact) Box(Modifier.fillMaxWidth().heightIn(min = 32.dp), contentAlignment = Alignment.Center) {
        if (notice != null) {
            NoticePill(notice)
        } else {
            // Development aid: kept quiet so it never competes with the real actions.
            Text(
                S.layoutPreview,
                color = Ink.faint, fontSize = TypeScale.caption,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { app.navigate(Screen.PreviewTable(4)) }
                    .padding(horizontal = Space.xs, vertical = Space.xxs),
            )
        }
    }
}

@Composable
private fun HeroFan() {
    val reduced = LocalVisualSettings.current.reducedMotion
    val t = if (reduced) 0f else {
        val tr = rememberInfiniteTransition()
        tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart)).value
    }
    Box(Modifier.fillMaxWidth().height(156.dp), contentAlignment = Alignment.Center) {
        // Warm pool of light under the cards.
        Canvas(Modifier.size(260.dp, 156.dp)) {
            drawOval(
                Brush.radialGradient(listOf(Palette.Brass.copy(alpha = 0.22f), Color.Transparent), center = center, radius = size.width / 2),
                topLeft = Offset.Zero, size = size,
            )
        }
        val cards = listOf(Card(1, Suit.ESPADAS), Card(1, Suit.BASTOS), Card(7, Suit.ESPADAS))
        cards.forEachIndexed { i, c ->
            FlipCard(
                c,
                Modifier.width(76.dp).graphicsLayer {
                    rotationZ = (i - 1) * 14f + sin(t + i * 2.1f) * 1.2f
                    translationX = (i - 1) * 48f * density
                    translationY = ((if (i == 1) -8f else 6f) + sin(t + i * 2.1f) * 3f) * density
                },
            )
        }
    }
}

@Composable
private fun Logo() {
    Text(
        "TRUCO",
        style = TextStyle(
            brush = Brush.verticalGradient(listOf(Color(0xFFFFF1C1), Palette.Brass, Color(0xFFB4741C))),
            fontSize = 56.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
            shadow = Shadow(Color(0xFF2A1A06), offset = Offset(0f, 6f), blurRadius = 18f),
            letterSpacing = 2.sp,
        ),
    )
}

/** Big secondary entry point: suit icon, title, hint. [compact] lays it out as one row (short screens). */
@Composable
private fun MenuTile(title: String, hint: String, suit: Suit, modifier: Modifier = Modifier, compact: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    val surface = modifier
        .then(if (compact) Modifier else Modifier.fillMaxHeight())
        .pressScale(interaction)
        .clip(shape)
        .background(Color.Black.copy(alpha = 0.30f))
        .border(1.dp, Palette.Brass.copy(alpha = 0.28f), shape)
        .clickable(interaction, null, role = Role.Button, onClick = onClick)
    val icon: @Composable () -> Unit = {
        Box(
            Modifier.size(if (compact) 32.dp else 40.dp).clip(CircleShape).background(Palette.Brass.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(if (compact) 18.dp else 22.dp)) { drawSuitGlyph(suit, Rect(Offset.Zero, Size(size.width, size.height))) }
        }
    }
    if (compact) {
        Row(
            surface.padding(horizontal = Space.m, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            icon()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Ink.primary, fontSize = TypeScale.body, fontWeight = FontWeight.Black, maxLines = 1)
                Text(hint, color = Ink.secondary, fontSize = TypeScale.caption, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    } else {
        Column(surface.padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            icon()
            Text(title, color = Ink.primary, fontSize = TypeScale.body, fontWeight = FontWeight.Black)
            Text(hint, color = Ink.secondary, fontSize = TypeScale.caption, maxLines = 2)
        }
    }
}

/** Name entry with a live avatar preview: the player sees how they'll appear at the table. */
@Composable
fun NameField(app: AppState, modifier: Modifier = Modifier, showHint: Boolean = false) {
    OutlinedTextField(
        value = app.playerName,
        onValueChange = { app.playerName = it.take(20) },
        label = { Text(S.yourName) },
        placeholder = { Text(S.askName, color = Ink.faint) },
        leadingIcon = { Avatar(app.playerName.ifBlank { "?" }, 0, 32.dp, glowing = false) },
        supportingText = if (showHint) ({ Text(S.nameHint, color = Ink.secondary) }) else null,
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Brass,
            unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
            focusedLabelColor = Palette.Brass,
            unfocusedLabelColor = Ink.secondary,
            focusedContainerColor = Color.Black.copy(alpha = 0.25f),
            unfocusedContainerColor = Color.Black.copy(alpha = 0.20f),
            cursorColor = Palette.Brass,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun SettingsScreen(app: AppState) {
    ScreenScaffold(S.settings, onBack = { app.navigate(Screen.Home) }) {
        SectionCard {
            NameField(app, showHint = true)
        }
        SectionCard(S.language) {
            SegmentedPicker(
                listOf(Lang.ES_AR, Lang.EN), app.lang,
                { if (it == Lang.ES_AR) "Español (AR)" else "English" },
                enabled = true, modifier = Modifier.fillMaxWidth(),
            ) { app.lang = it }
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
    ScreenScaffold(
        S.practiceSetupTitle,
        onBack = { app.navigate(Screen.Home) },
        subtitle = S.practiceTableHint,
        bottomBar = {
            error?.let { Text(it, color = Palette.Danger, fontSize = TypeScale.caption) }
            PrimaryButton(
                S.startFormat(format.displayName),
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
            )
        },
    ) {
        SectionCard(S.format) {
            FormatPicker(TrucoGame.formats, format, enabled = true) { format = it }
        }
        SectionCard(S.options) {
            OptionsEditor(TrucoGame.optionSpecs, options, enabled = true) { k, v -> options = options.with(k, v) }
        }
    }
}
