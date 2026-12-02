package app.irisoptic.designsystem

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Scales an interactive control around its center. Place this before the clickable/selectable
 * modifier and pass the same [interactionSource] to both. That control owns clicks and focus.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    hoverScale: Float = 1.02f,
    focusScale: Float = hoverScale,
    pressedScale: Float = .96f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> pressedScale
            focused -> focusScale
            hovered -> hoverScale
            else -> 1f
        },
        animationSpec = IrisMotion.press(rememberReducedMotion()),
        label = "Iris press scale",
    )
    return hoverable(interactionSource).graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Adds a two-dp white TV focus ring with an elevated shadow without changing layout. */
@Composable
fun Modifier.irisTvFocusRing(interactionSource: InteractionSource, shape: Shape): Modifier {
    val focused by interactionSource.collectIsFocusedAsState()
    return if (focused) shadow(24.dp, shape, clip = false, spotColor = Color.Black.copy(alpha = .85f))
        .border(2.dp, Color.White, shape) else this
}

/** Lifts, scales, and deepens the shadow of a card on hover or focus. Pair with [cardImageZoom]. */
@Composable
fun Modifier.cardLift(
    interactionSource: MutableInteractionSource,
    shape: Shape = RoundedCornerShape(IrisRadiusTokens.lg.dp),
    lift: Dp = 5.dp,
    liftedScale: Float = 1.025f,
    tvFocusRing: Boolean = false,
): Modifier {
    val hovered by interactionSource.collectIsHoveredAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val active = hovered || focused
    val reduced = rememberReducedMotion()
    val y by animateDpAsState(if (active) -lift else 0.dp, IrisMotion.press(reduced), label = "Iris card lift")
    val scale by animateFloatAsState(
        if (pressed) .97f else if (active) liftedScale else 1f,
        IrisMotion.press(reduced), label = "Iris card scale",
    )
    val shadow by animateDpAsState(
        if (active) 16.dp else 4.dp, IrisMotion.press(reduced), label = "Iris card shadow",
    )
    val card = hoverable(interactionSource).graphicsLayer {
        translationY = y.toPx()
        scaleX = scale
        scaleY = scale
    }
    return if (tvFocusRing && focused) card.irisTvFocusRing(interactionSource, shape)
    else card.shadow(shadow, shape, clip = false)
}

/** Zooms the card image to 105% over 500 ms. Apply the card's shape clip to its parent. */
@Composable
fun Modifier.cardImageZoom(interactionSource: InteractionSource): Modifier {
    val hovered by interactionSource.collectIsHoveredAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        if (hovered || focused) 1.05f else 1f,
        IrisMotion.tween(IrisMotionTokens.durImageZoomMs, rememberReducedMotion()),
        label = "Iris card image zoom",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
