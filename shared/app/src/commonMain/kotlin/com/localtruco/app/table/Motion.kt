package com.localtruco.app.table

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.games.truco.Card
import androidx.compose.runtime.withFrameMillis
import kotlin.math.PI
import kotlin.math.sin

/** Animates its content in (drop + scale + fade) the first time [key] is composed, staggered by [index]. */
@Composable
fun DealtIn(key: Any, index: Int, content: @Composable (Modifier) -> Unit) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val p = remember(key) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(key) {
        if (p.value < 1f) {
            frameDelay(index * 90L)
            p.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        }
    }
    content(
        Modifier.graphicsLayer {
            val v = p.value
            alpha = v
            scaleX = 0.6f + 0.4f * v
            scaleY = 0.6f + 0.4f * v
            translationY = (1f - v) * -40.dp.toPx()
        },
    )
}

/**
 * A card on the table. When [animateFrom] is non-null the card flies in from that offset (px,
 * relative to its resting place) along an arc, flipping face up on the way if [startFaceDown].
 * [collect] 0..1 sweeps the card off the table (end of hand).
 */
@Composable
fun TableCard(
    card: Card,
    key: Any,
    width: Dp,
    restingRotation: Float,
    animateFrom: Offset?,
    startFaceDown: Boolean,
    highlight: Color?,
    dim: Boolean,
    collect: Float,
    collectTo: Offset,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalVisualSettings.current.reducedMotion
    val t = remember(key) { Animatable(if (animateFrom == null || reduced) 1f else 0f) }
    LaunchedEffect(key) {
        if (t.value < 1f) t.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    val from = animateFrom ?: Offset.Zero
    Box(
        modifier
            .width(width)
            .graphicsLayer {
                val v = t.value
                val arc = -sin(PI * v).toFloat() * 70.dp.toPx()
                translationX = from.x * (1f - v) + collectTo.x * collect
                translationY = from.y * (1f - v) + arc * (if (from == Offset.Zero) 0f else 1f) + collectTo.y * collect
                rotationZ = restingRotation * v + (1f - v) * -20f
                val s = 1f + 0.25f * (1f - v) - 0.3f * collect
                scaleX = s
                scaleY = s
                alpha = 1f - collect
                shadowElevation = (1f - v) * 16.dp.toPx()
            },
    ) {
        FlipCard(
            card = card,
            rotationY = if (startFaceDown) 180f * (1f - t.value) else 0f,
            highlight = highlight,
            dim = dim,
        )
    }
}

/**
 * Like `delay`, but measured on the composition's frame clock, so UI timing follows the same clock
 * as animations (and virtual time in offscreen/test rendering).
 */
suspend fun frameDelay(ms: Long) {
    if (ms <= 0) return
    val start = withFrameMillis { it }
    while (withFrameMillis { it } - start < ms) {
        // wait for the next frame
    }
}
