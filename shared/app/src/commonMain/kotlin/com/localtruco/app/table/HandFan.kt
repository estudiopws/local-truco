package com.localtruco.app.table

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.Palette
import com.localtruco.games.truco.Card
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The local player's hand, fanned at the bottom. Tap a card to lift it, tap again (or drag it up)
 * to play. Only cards in [playable] can be played. Cards are dealt in with a flip when [handNumber]
 * changes.
 */
@Composable
fun HandFan(
    cards: List<Card>,
    playable: Set<Card>,
    interactive: Boolean,
    handNumber: Int,
    onPlay: (Card) -> Unit,
    /** Caps the card height (landscape: a share of the screen height). */
    maxCardHeight: Dp = 200.dp,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalVisualSettings.current.reducedMotion
    var selected by remember(handNumber) { mutableStateOf<Card?>(null) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cardW = minDp(minDp(maxWidth * 0.25f, 108.dp), maxCardHeight * CARD_ASPECT)
        val cardH = cardW / CARD_ASPECT
        val density = LocalDensity.current
        Box(Modifier.fillMaxWidth().height(cardH + 34.dp), contentAlignment = Alignment.BottomCenter) {
            val n = cards.size
            val mid = (n - 1) / 2f
            cards.forEachIndexed { i, card ->
                key(handNumber, card) {
                    val canPlay = interactive && card in playable
                    val isSelected = selected == card
                    val lift by animateFloatAsState(
                        if (isSelected) 1f else 0f,
                        if (reduced) tween(0) else spring(dampingRatio = 0.6f),
                    )
                    var dragY by remember { mutableFloatStateOf(0f) }
                    val scope = rememberCoroutineScope()
                    val deal = remember { Animatable(if (reduced) 1f else 0f) }
                    LaunchedEffect(Unit) {
                        if (deal.value < 1f) {
                            frameDelay(150L + i * 110L)
                            deal.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
                        }
                    }
                    val rel = i - mid
                    val restX = with(density) { (cardW * 0.8f * rel).toPx() }
                    val restY = with(density) { (abs(rel) * 10 - 18).dp.toPx() }
                    val liftPx = with(density) { 30.dp.toPx() }
                    val playThreshold = with(density) { 70.dp.toPx() }
                    Box(
                        Modifier
                            .width(cardW)
                            .zIndex(if (isSelected) 10f else i.toFloat())
                            .graphicsLayer {
                                val d = deal.value
                                translationX = restX * d
                                translationY = restY - lift * liftPx + dragY + (1f - d) * -size.height * 2.2f
                                rotationZ = rel * 7f * d
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                                val s = 1f + 0.06f * lift
                                scaleX = s
                                scaleY = s
                            }
                            .pointerInput(card, canPlay) {
                                detectTapGestures {
                                    if (!canPlay) {
                                        selected = if (selected == card) null else card
                                    } else if (selected == card) {
                                        selected = null
                                        onPlay(card)
                                    } else {
                                        selected = card
                                    }
                                }
                            }
                            .pointerInput(card, canPlay) {
                                detectDragGestures(
                                    onDragEnd = {
                                        if (canPlay && dragY < -playThreshold) {
                                            onPlay(card)
                                            dragY = 0f
                                        } else {
                                            scope.launch {
                                                Animatable(dragY).animateTo(0f, spring()) { dragY = value }
                                            }
                                        }
                                    },
                                    onDragCancel = { dragY = 0f },
                                ) { change, amount ->
                                    change.consume()
                                    dragY = (dragY + amount.y).coerceAtMost(0f)
                                }
                            },
                    ) {
                        FlipCard(
                            card = card,
                            rotationY = 180f * (1f - deal.value),
                            highlight = if (isSelected && canPlay) Palette.Brass else null,
                            dim = interactive && !canPlay && playable.isNotEmpty(),
                        )
                    }
                }
            }
        }
    }
}
