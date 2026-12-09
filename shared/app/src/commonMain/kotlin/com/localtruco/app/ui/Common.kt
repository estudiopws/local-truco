package com.localtruco.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.localtruco.app.i18n.S
import com.localtruco.app.table.drawSuitGlyph
import com.localtruco.app.theme.Ink
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.Palette
import com.localtruco.app.theme.Space
import com.localtruco.app.theme.TypeScale
import com.localtruco.engine.GameFormat
import com.localtruco.engine.GameOptions
import com.localtruco.engine.OptionSpec
import com.localtruco.games.truco.Suit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val CardShape = RoundedCornerShape(20.dp)
private val ButtonShape = RoundedCornerShape(16.dp)

/** Felt backdrop: a soft spotlight from the top, fading to a dark vignette. */
fun Modifier.feltBackdrop(): Modifier = this
    .background(Color(0xFF07180F))
    .drawBehind {
        drawRect(
            Brush.radialGradient(
                listOf(Color(0xFF1E6044), Color(0xFF11382A), Color(0x0007180F)),
                center = Offset(size.width / 2, size.height * 0.18f),
                radius = size.maxDimension * 0.85f,
            ),
        )
    }

/** Menu text: line height proportional to size (Material's default 24sp is too loose for captions). */
@Composable
fun MenuText(content: @Composable () -> Unit) {
    ProvideTextStyle(LocalTextStyle.current.copy(lineHeight = 1.3.em), content)
}

/**
 * Standard menu screen: top bar, a scrollable centred column, and an optional [bottomBar] pinned to
 * the thumb zone for the screen's primary action.
 */
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)?,
    subtitle: String? = null,
    backLabel: String = S.back,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().feltBackdrop()) { MenuText { BoxWithConstraints(Modifier.fillMaxSize()) {
        // Short screens (landscape phones): the title moves into the top bar to leave room for content.
        val compact = maxHeight < 480.dp
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TopBar(onBack, backLabel, actions, title = if (compact) title else "")
            Column(
                Modifier
                    .weight(1f)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.l),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                if (compact) {
                    if (subtitle != null) Text(subtitle, color = Ink.secondary, fontSize = TypeScale.body)
                } else if (title.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Palette.Brass,
                            fontSize = TypeScale.display,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                        )
                        if (subtitle != null) Text(subtitle, color = Ink.secondary, fontSize = TypeScale.body)
                    }
                    Spacer(Modifier.height(Space.xxs))
                }
                content()
                Spacer(Modifier.height(Space.l))
            }
            if (bottomBar != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            // Fade the scrolled content out under the pinned action.
                            drawRect(
                                Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC07180F))),
                                topLeft = Offset(0f, -Space.l.toPx()),
                                size = Size(size.width, Space.l.toPx()),
                            )
                            drawRect(Color(0xCC07180F))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .padding(start = Space.l, end = Space.l, top = Space.s, bottom = Space.m),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        content = bottomBar,
                    )
                }
            }
        }
    } } }
}

@Composable
private fun TopBar(onBack: (() -> Unit)?, backLabel: String, actions: @Composable RowScope.() -> Unit, title: String = "") {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        if (onBack != null) TopBarButton("‹  $backLabel", onBack)
        if (title.isNotEmpty()) {
            Text(
                title, color = Palette.Brass, fontSize = TypeScale.title, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = Space.xs),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        actions()
    }
}

/** Quiet text button for the top bar, with a full-size touch target. */
@Composable
fun TopBarButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = Space.touch)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Ink.body, fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
    }
}

/** Scales the element down slightly while pressed: tactile feedback for every tappable surface. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalVisualSettings.current.reducedMotion
    val scale by animateFloatAsState(if (pressed && !reduced) 0.97f else 1f, tween(120))
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** The one brass call-to-action per screen. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    subtitle: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = Space.buttonHeight)
            .pressScale(interaction)
            .shadow(
                if (enabled) 16.dp else 0.dp, ButtonShape,
                ambientColor = Palette.Brass, spotColor = Color(0xFFB0741C),
            )
            .clip(ButtonShape)
            .background(
                if (enabled) Brush.verticalGradient(listOf(Color(0xFFF2C063), Palette.Brass, Color(0xFFCF9236)))
                else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.06f))),
            )
            // Thin light edge on top: reads as a lit, slightly raised surface.
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = if (enabled) 0.55f else 0.10f), Color.Transparent)),
                ButtonShape,
            )
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.l, vertical = Space.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text,
            color = if (enabled) Palette.Ink else Ink.faint,
            fontSize = TypeScale.title, fontWeight = FontWeight.Black,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                subtitle,
                color = if (enabled) Palette.Ink.copy(alpha = 0.7f) else Ink.faint,
                fontSize = TypeScale.caption, fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** Secondary action: brass-tinted outline, never competing with the primary button. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Color.White,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = Space.touch)
            .pressScale(interaction)
            .clip(ButtonShape)
            .background(Palette.Brass.copy(alpha = 0.06f))
            .border(1.dp, Palette.Brass.copy(alpha = if (enabled) 0.40f else 0.12f), ButtonShape)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.m),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) color else Ink.faint, fontSize = TypeScale.body, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Grouping surface with an optional small-caps label and hint. */
@Composable
fun SectionCard(
    title: String? = null,
    hint: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .border(1.dp, Palette.Brass.copy(alpha = 0.12f), CardShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        if (title != null || hint != null) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                if (title != null) SectionLabel(title)
                if (hint != null) Text(hint, color = Ink.secondary, fontSize = TypeScale.caption)
            }
        }
        content()
    }
}

@Composable
fun SectionLabel(text: String, color: Color = Palette.Brass) {
    Text(text.uppercase(), color = color, fontSize = TypeScale.caption, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, enabled: Boolean = true, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Space.touch)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = if (enabled) Ink.primary else Ink.body, fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
            if (hint != null) Text(hint, color = Ink.secondary, fontSize = TypeScale.caption)
        }
        Spacer(Modifier.size(Space.s))
        Switch(
            checked, onChange, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Palette.Brass,
                checkedThumbColor = Palette.Ink,
                uncheckedTrackColor = Color.Black.copy(alpha = 0.3f),
                disabledCheckedTrackColor = Palette.Brass.copy(alpha = 0.45f),
                disabledCheckedThumbColor = Palette.Ink.copy(alpha = 0.8f),
            ),
        )
    }
}

/** Segmented control: every option visible, one tap to choose. */
@Composable
fun <T> SegmentedPicker(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.32f))
            .padding(Space.xxs),
        horizontalArrangement = Arrangement.spacedBy(Space.xxs),
    ) {
        for (item in items) {
            val isSel = item == selected
            val bg by animateColorAsState(if (isSel) Palette.Brass else Color.Transparent, tween(180))
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSel && !enabled) Palette.Brass.copy(alpha = 0.5f) else bg)
                    .clickable(enabled = enabled && !isSel, role = Role.RadioButton) { onSelect(item) }
                    .padding(horizontal = Space.s),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(item),
                    color = if (isSel) Palette.Ink else if (enabled) Ink.body else Ink.faint,
                    fontSize = TypeScale.body, fontWeight = if (isSel) FontWeight.Black else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Format choice as cards: each shows the table with its seats (team shape + colour), so players can
 * see at a glance how many people a format needs and who partners with whom.
 */
@Composable
fun FormatPicker(formats: List<GameFormat>, selected: GameFormat, enabled: Boolean, onSelect: (GameFormat) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            for (f in formats) {
                val isSel = f.id == selected.id
                val shape = RoundedCornerShape(16.dp)
                val interaction = remember { MutableInteractionSource() }
                Column(
                    Modifier
                        .weight(1f)
                        .pressScale(interaction)
                        .clip(shape)
                        .background(if (isSel) Palette.Brass.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.03f))
                        .border(
                            if (isSel) 2.dp else 1.dp,
                            if (isSel) Palette.Brass else Color.White.copy(alpha = 0.10f),
                            shape,
                        )
                        .clickable(interaction, null, enabled = enabled, role = Role.RadioButton) { onSelect(f) }
                        .alpha(if (enabled || isSel) 1f else 0.55f)
                        .padding(vertical = Space.s, horizontal = Space.xxs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.xxs),
                ) {
                    SeatRing(f.playerCount, f.teamCount, Modifier.size(48.dp), dim = !isSel)
                    Text(
                        f.displayName,
                        color = if (isSel) Palette.Brass else Ink.primary,
                        fontSize = TypeScale.title, fontWeight = FontWeight.Black, maxLines = 1,
                    )
                    Text(S.playersCount(f.playerCount), color = Ink.secondary, fontSize = TypeScale.caption, maxLines = 1)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(Palette.Brass))
            Text(S.formatHint(selected.playerCount), color = Ink.body, fontSize = TypeScale.caption)
        }
    }
}

/** A tiny top-down table: seats around it, alternating teams, the local seat at the bottom. */
@Composable
fun SeatRing(players: Int, teams: Int, modifier: Modifier = Modifier, dim: Boolean = false) {
    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2
        drawCircle(Color(0xFF1F6B4A).copy(alpha = if (dim) 0.5f else 0.9f), radius = r * 0.56f, center = c)
        drawCircle(Color(0xFF6B4527).copy(alpha = if (dim) 0.5f else 0.9f), radius = r * 0.56f, center = c, style = Stroke(r * 0.08f))
        val mark = r * 0.36f
        for (i in 0 until players) {
            val a = PI / 2 + i * 2 * PI / players
            val p = Offset(c.x + cos(a).toFloat() * r * 0.80f, c.y + sin(a).toFloat() * r * 0.80f)
            drawTeamMark(i % teams, Rect(p - Offset(mark / 2, mark / 2), Size(mark, mark)), alpha = if (dim) 0.6f else 1f)
        }
    }
}

/** Same shapes as the table's TeamMark (circle / diamond / square), for use inside a Canvas. */
fun DrawScope.drawTeamMark(team: Int?, box: Rect, alpha: Float = 1f) {
    val color = Palette.team(team).copy(alpha = alpha)
    when (team) {
        0 -> drawCircle(color, radius = box.width / 2, center = box.center)
        1 -> drawPath(Path().apply {
            moveTo(box.center.x, box.top - box.height * 0.1f)
            lineTo(box.right + box.width * 0.1f, box.center.y)
            lineTo(box.center.x, box.bottom + box.height * 0.1f)
            lineTo(box.left - box.width * 0.1f, box.center.y)
            close()
        }, color)
        else -> drawRect(color, box.topLeft, box.size)
    }
}

/** Renders any game's options generically from its [OptionSpec]s. */
@Composable
fun OptionsEditor(specs: List<OptionSpec>, options: GameOptions, enabled: Boolean, onChange: (key: String, value: String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        for (spec in specs) {
            when (spec) {
                is OptionSpec.Toggle -> LabeledSwitch(
                    S.optionName(spec.key, spec.displayName), options.bool(spec), enabled,
                    hint = optionHint(spec.key, options.bool(spec).toString()),
                ) { onChange(spec.key, it.toString()) }
                is OptionSpec.Choice -> Row(
                    Modifier.fillMaxWidth().heightIn(min = Space.touch),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val current = options.int(spec)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(S.optionName(spec.key, spec.displayName), color = Ink.primary, fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
                        optionHint(spec.key, current.toString())?.let { Text(it, color = Ink.secondary, fontSize = TypeScale.caption) }
                    }
                    Spacer(Modifier.size(Space.s))
                    SegmentedPicker(
                        spec.values, current, { "$it" }, enabled,
                        Modifier.width(136.dp),
                    ) { onChange(spec.key, it.toString()) }
                }
            }
        }
    }
}

@Composable
private fun optionHint(key: String, value: String): String? = when (key) {
    "flor" -> S.florHint
    "target" -> value.toIntOrNull()?.let { S.targetHint(it) }
    else -> null
}

/** Short-lived notice pill. */
@Composable
fun NoticePill(text: String, color: Color = Color(0xE6101A15), modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier
            .shadow(12.dp, RoundedCornerShape(50), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(50))
            .background(color)
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
            .padding(horizontal = Space.m, vertical = Space.xs),
        color = Color.White,
        fontSize = TypeScale.caption,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}

/** Animated "looking around" rings with a coin at the centre. Static under reduced motion. */
@Composable
fun SearchingRadar(modifier: Modifier = Modifier, size: Dp = 144.dp) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val phase = if (reduced) 0.35f else {
        val t = rememberInfiniteTransition()
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart)).value
    }
    Canvas(modifier.size(size)) {
        val c = center
        val maxR = this.size.minDimension / 2
        for (i in 0 until 3) {
            val p = (phase + i / 3f) % 1f
            drawCircle(Palette.Brass.copy(alpha = (1f - p) * 0.45f), radius = maxR * (0.28f + 0.72f * p), center = c, style = Stroke(1.5.dp.toPx()))
        }
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = maxR * 0.30f, center = c)
        val g = maxR * 0.34f
        drawSuitGlyph(Suit.OROS, Rect(c - Offset(g / 2, g / 2), Size(g, g)))
    }
}

/** Dashed outline, for empty slots that invite a tap. */
fun Modifier.dashedOutline(color: Color, radius: Dp, width: Dp = 1.5.dp): Modifier = drawBehind {
    val stroke = width.toPx()
    drawRoundRect(
        color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
    )
}
