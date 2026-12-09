package com.localtruco.app.table

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.localtruco.app.theme.Palette
import com.localtruco.games.truco.Card
import com.localtruco.games.truco.Suit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Placeholder, original, procedurally drawn Spanish-suited cards. No commercial deck art.
// Every suit has a distinct SHAPE (coin, cup, sword, club) so colour is never the only cue.

const val CARD_ASPECT = 0.66f

fun suitColor(suit: Suit): Color = when (suit) {
    Suit.OROS -> Palette.Oros
    Suit.COPAS -> Palette.Copas
    Suit.ESPADAS -> Palette.Espadas
    Suit.BASTOS -> Palette.Bastos
}

/**
 * A card that can be flipped. [rotationY] in degrees: 0 = face up, 180 = face down.
 * [card] null always shows the back.
 */
@Composable
fun FlipCard(
    card: Card?,
    modifier: Modifier = Modifier,
    rotationY: Float = 0f,
    highlight: Color? = null,
    dim: Boolean = false,
) {
    val normalized = ((rotationY % 360f) + 360f) % 360f
    val showBack = card == null || normalized in 90f..270f
    val measurer = rememberTextMeasurer()
    Box(
        modifier
            .aspectRatio(CARD_ASPECT)
            .graphicsLayer {
                this.rotationY = if (showBack && card != null) normalized - 180f else normalized
                cameraDistance = 14f * density
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCardShadow()
            if (showBack) drawCardBack() else drawCardFace(card, measurer)
            if (highlight != null) {
                val r = size.width * 0.09f
                drawRoundRect(highlight, cornerRadius = CornerRadius(r), style = Stroke(width = size.width * 0.05f))
            }
            if (dim) drawRoundRect(Color.Black.copy(alpha = 0.2f), cornerRadius = CornerRadius(size.width * 0.09f))
        }
    }
}

private fun DrawScope.drawCardShadow() {
    val r = size.width * 0.09f
    for (i in 1..4) {
        drawRoundRect(
            Color.Black.copy(alpha = 0.07f),
            topLeft = Offset(size.width * 0.015f * i, size.width * 0.025f * i),
            size = size,
            cornerRadius = CornerRadius(r),
        )
    }
}

private fun DrawScope.drawCardFace(card: Card, measurer: TextMeasurer) {
    val w = size.width
    val r = w * 0.09f
    val color = suitColor(card.suit)
    // Paper with a soft vertical sheen.
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFFFFFCF3), Palette.Cream, Color(0xFFF1E7CF))),
        cornerRadius = CornerRadius(r),
    )
    // Thickness edge.
    drawRoundRect(Palette.CardEdge, cornerRadius = CornerRadius(r), style = Stroke(width = w * 0.02f))
    // Spanish-deck style frame line, broken by the suit colour.
    val inset = w * 0.07f
    drawRoundRect(
        color.copy(alpha = 0.55f),
        topLeft = Offset(inset, inset),
        size = Size(w - inset * 2, size.height - inset * 2),
        cornerRadius = CornerRadius(r * 0.6f),
        style = Stroke(width = w * 0.012f),
    )

    // Corner indices.
    val fontSize = (w * 0.24f).coerceAtLeast(6f)
    val style = TextStyle(color = color, fontSize = (fontSize / density).sp, fontWeight = FontWeight.Black)
    val label = card.rank.toString()
    val layout = measurer.measure(label, style)
    val tx = w * 0.11f
    val ty = w * 0.07f
    drawText(layout, topLeft = Offset(tx, ty))
    drawSuitGlyph(card.suit, Rect(Offset(tx, ty + layout.size.height * 0.92f), Size(w * 0.17f, w * 0.17f)))
    rotate(180f) {
        drawText(layout, topLeft = Offset(tx, ty))
        drawSuitGlyph(card.suit, Rect(Offset(tx, ty + layout.size.height * 0.92f), Size(w * 0.17f, w * 0.17f)))
    }

    // Center art.
    val cx = w / 2
    val cy = size.height / 2
    if (card.rank >= 10) {
        // Figures: framed panel in the suit colour with the glyph and a rank mark.
        val pw = w * 0.52f
        val ph = size.height * 0.56f
        val panel = Rect(Offset(cx - pw / 2, cy - ph / 2), Size(pw, ph))
        drawRoundRect(color.copy(alpha = 0.12f), panel.topLeft, panel.size, CornerRadius(w * 0.05f))
        drawRoundRect(color, panel.topLeft, panel.size, CornerRadius(w * 0.05f), style = Stroke(w * 0.018f))
        val g = pw * 0.7f
        drawSuitGlyph(card.suit, Rect(Offset(cx - g / 2, cy - g / 2 + ph * 0.08f), Size(g, g)))
        drawFigureMark(card.rank, color, Offset(cx, panel.top + ph * 0.14f), pw * 0.36f)
    } else {
        val g = w * if (card.rank == 1) 0.6f else 0.46f
        drawSuitGlyph(card.suit, Rect(Offset(cx - g / 2, cy - g / 2), Size(g, g)))
        // Small pips around the centre glyph hint at the count.
        val pips = card.rank - 1
        if (pips > 0) {
            val pr = w * 0.27f
            val ps = w * 0.1f
            for (i in 0 until pips) {
                val a = -PI / 2 + 2 * PI * i / pips
                val px = cx + (pr * cos(a)).toFloat()
                val py = cy + (pr * 1.35f * sin(a)).toFloat()
                drawCircle(color.copy(alpha = 0.8f), radius = ps / 2.6f, center = Offset(px, py))
            }
        }
    }
}

/** 10 = sota (one bar), 11 = caballo (two bars), 12 = rey (crown). */
private fun DrawScope.drawFigureMark(rank: Int, color: Color, top: Offset, width: Float) {
    when (rank) {
        12 -> {
            val p = Path().apply {
                moveTo(top.x - width / 2, top.y + width * 0.45f)
                lineTo(top.x - width / 2, top.y)
                lineTo(top.x - width / 4, top.y + width * 0.22f)
                lineTo(top.x, top.y - width * 0.08f)
                lineTo(top.x + width / 4, top.y + width * 0.22f)
                lineTo(top.x + width / 2, top.y)
                lineTo(top.x + width / 2, top.y + width * 0.45f)
                close()
            }
            drawPath(p, color)
        }
        else -> {
            val bars = if (rank == 11) 2 else 1
            for (i in 0 until bars) {
                val y = top.y + i * width * 0.22f
                drawLine(color, Offset(top.x - width / 2, y), Offset(top.x + width / 2, y), strokeWidth = width * 0.12f, cap = StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.drawCardBack() {
    val w = size.width
    val h = size.height
    val r = w * 0.09f
    drawRoundRect(
        Brush.linearGradient(listOf(Palette.CardBack, Palette.CardBackDark), Offset.Zero, Offset(w, h)),
        cornerRadius = CornerRadius(r),
    )
    val inset = w * 0.08f
    val inner = Rect(Offset(inset, inset), Size(w - inset * 2, h - inset * 2))
    val clip = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(inner, CornerRadius(r * 0.5f)))
    }
    clipPath(clip) {
        // Diamond lattice.
        val step = w * 0.14f
        val lattice = Palette.Brass.copy(alpha = 0.28f)
        var x = -h
        while (x < w + h) {
            drawLine(lattice, Offset(x, 0f), Offset(x + h, h), strokeWidth = w * 0.012f)
            drawLine(lattice, Offset(x + h, 0f), Offset(x, h), strokeWidth = w * 0.012f)
            x += step
        }
    }
    drawRoundRect(Palette.Brass.copy(alpha = 0.8f), inner.topLeft, inner.size, CornerRadius(r * 0.5f), style = Stroke(w * 0.018f))
    // Central medallion: a four-pointed star inside a ring.
    val c = Offset(w / 2, h / 2)
    drawCircle(Palette.CardBackDark, radius = w * 0.2f, center = c)
    drawCircle(Palette.Brass, radius = w * 0.2f, center = c, style = Stroke(w * 0.02f))
    val star = Path().apply {
        val R = w * 0.15f
        val rr = w * 0.045f
        for (i in 0 until 8) {
            val a = -PI / 2 + PI * i / 4
            val rad = if (i % 2 == 0) R else rr
            val px = c.x + (rad * cos(a)).toFloat()
            val py = c.y + (rad * sin(a)).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    drawPath(star, Palette.Brass)
    drawRoundRect(Color.Black.copy(alpha = 0.4f), cornerRadius = CornerRadius(r), style = Stroke(w * 0.015f))
}

/** Draws the suit glyph fitted into [box]. */
fun DrawScope.drawSuitGlyph(suit: Suit, box: Rect) {
    val color = suitColor(suit)
    val s = minOf(box.width, box.height)
    val c = box.center
    when (suit) {
        Suit.OROS -> {
            // Coin: disc, inner ring, eight-ray sun.
            drawCircle(color, radius = s * 0.46f, center = c)
            drawCircle(Color(0xFFF7D774), radius = s * 0.36f, center = c)
            drawCircle(color, radius = s * 0.36f, center = c, style = Stroke(s * 0.05f))
            for (i in 0 until 8) {
                val a = PI * i / 4
                val a1 = Offset(c.x + (s * 0.1f * cos(a)).toFloat(), c.y + (s * 0.1f * sin(a)).toFloat())
                val a2 = Offset(c.x + (s * 0.26f * cos(a)).toFloat(), c.y + (s * 0.26f * sin(a)).toFloat())
                drawLine(color, a1, a2, strokeWidth = s * 0.05f, cap = StrokeCap.Round)
            }
            drawCircle(color, radius = s * 0.08f, center = c)
        }
        Suit.COPAS -> {
            // Chalice: bowl, stem, foot.
            val bowl = Path().apply {
                moveTo(c.x - s * 0.36f, c.y - s * 0.38f)
                lineTo(c.x + s * 0.36f, c.y - s * 0.38f)
                cubicTo(c.x + s * 0.36f, c.y + s * 0.02f, c.x + s * 0.16f, c.y + s * 0.1f, c.x, c.y + s * 0.1f)
                cubicTo(c.x - s * 0.16f, c.y + s * 0.1f, c.x - s * 0.36f, c.y + s * 0.02f, c.x - s * 0.36f, c.y - s * 0.38f)
                close()
            }
            drawPath(bowl, color)
            drawRect(color, Offset(c.x - s * 0.05f, c.y + s * 0.08f), Size(s * 0.1f, s * 0.24f))
            drawOval(color, Offset(c.x - s * 0.24f, c.y + s * 0.3f), Size(s * 0.48f, s * 0.14f))
            drawLine(Color.White.copy(alpha = 0.5f), Offset(c.x - s * 0.26f, c.y - s * 0.3f), Offset(c.x + s * 0.26f, c.y - s * 0.3f), strokeWidth = s * 0.03f)
        }
        Suit.ESPADAS -> {
            // Straight sword, point up: blade, crossguard, grip, pommel.
            val blade = Path().apply {
                moveTo(c.x, c.y - s * 0.48f)
                lineTo(c.x + s * 0.07f, c.y - s * 0.36f)
                lineTo(c.x + s * 0.07f, c.y + s * 0.14f)
                lineTo(c.x - s * 0.07f, c.y + s * 0.14f)
                lineTo(c.x - s * 0.07f, c.y - s * 0.36f)
                close()
            }
            drawPath(blade, color)
            drawLine(Color.White.copy(alpha = 0.55f), Offset(c.x, c.y - s * 0.38f), Offset(c.x, c.y + s * 0.1f), strokeWidth = s * 0.025f)
            drawLine(color, Offset(c.x - s * 0.26f, c.y + s * 0.16f), Offset(c.x + s * 0.26f, c.y + s * 0.16f), strokeWidth = s * 0.08f, cap = StrokeCap.Round)
            drawLine(color, Offset(c.x, c.y + s * 0.18f), Offset(c.x, c.y + s * 0.38f), strokeWidth = s * 0.08f)
            drawCircle(color, radius = s * 0.07f, center = Offset(c.x, c.y + s * 0.42f))
        }
        Suit.BASTOS -> {
            // Knotted club, diagonal: tapered staff with knots.
            translate(c.x, c.y) {
                rotate(-30f, pivot = Offset.Zero) {
                    val staff = Path().apply {
                        moveTo(-s * 0.06f, s * 0.46f)
                        lineTo(s * 0.06f, s * 0.46f)
                        lineTo(s * 0.13f, -s * 0.4f)
                        quadraticTo(0f, -s * 0.52f, -s * 0.13f, -s * 0.4f)
                        close()
                    }
                    drawPath(staff, color)
                    for (k in listOf(-0.25f, -0.02f, 0.2f)) {
                        drawOval(color, Offset(-s * 0.16f, s * k - s * 0.04f), Size(s * 0.1f, s * 0.08f))
                        drawOval(color, Offset(s * 0.07f, s * k + s * 0.04f), Size(s * 0.1f, s * 0.08f))
                    }
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(-s * 0.02f, s * 0.4f), Offset(s * 0.03f, -s * 0.36f), strokeWidth = s * 0.025f)
                }
            }
        }
    }
}
