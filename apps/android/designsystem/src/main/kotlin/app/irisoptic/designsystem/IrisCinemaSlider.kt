package app.irisoptic.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Seek or adjust a continuous [value] in [valueRange] using touch or TV direction keys.
 * [timeLabel] optionally formats the active value for a non-interactive bubble above the thumb.
 * Set [drawTrack] to false when the caller draws its own custom progress/buffer track behind the slider.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IrisCinemaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
    timeLabel: ((Float) -> String)? = null,
    enabled: Boolean = true,
    drawTrack: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val dragged by interactions.collectIsDraggedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val active = enabled && (hovered || focused || dragged || pressed)
    val reduced = rememberReducedMotion()
    val trackHeight by animateDpAsState(
        targetValue = if (active) 5.dp else 3.dp,
        animationSpec = IrisMotion.press(reduced),
        label = "Iris slider track height",
    )
    var trackWidthPx by remember { mutableIntStateOf(0) }
    var bubbleWidthPx by remember { mutableIntStateOf(0) }
    val currentLabel = timeLabel?.invoke(value)
    var lastLabel by remember { mutableStateOf("") }
    if (!currentLabel.isNullOrEmpty()) {
        lastLabel = currentLabel
    }

    val density = LocalDensity.current
    val thumbInsetPx = with(density) { 6.5.dp.toPx() }
    val bubbleOffsetYPx = with(density) { (-28).dp.roundToPx() }
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
    val usableWidth = (trackWidthPx - thumbInsetPx * 2f).coerceAtLeast(0f)
    val thumbCenterX = thumbInsetPx + usableWidth * fraction
    val maxBubbleX = (trackWidthPx - bubbleWidthPx).coerceAtLeast(0)
    val bubbleX = (thumbCenterX - bubbleWidthPx / 2f).roundToInt().coerceIn(0, maxBubbleX)

    Box(modifier = modifier.onSizeChanged { trackWidthPx = it.width }) {
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().hoverable(interactions, enabled),
            enabled = enabled,
            valueRange = valueRange,
            onValueChangeFinished = onValueChangeFinished,
            interactionSource = interactions,
            thumb = { CinemaThumb(active) },
            track = {
                if (drawTrack) {
                    IrisPrismProgressBar(
                        progress = fraction,
                        modifier = Modifier.fillMaxWidth(),
                        height = trackHeight,
                        trackColor = Color.White.copy(alpha = 0.24f),
                    )
                } else {
                    Spacer(Modifier.fillMaxWidth().height(trackHeight))
                }
            },
        )
        if (timeLabel != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .wrapContentSize(Alignment.CenterStart, unbounded = true)
                    .offset { IntOffset(bubbleX, bubbleOffsetYPx) },
            ) {
                AnimatedVisibility(
                    visible = active && !currentLabel.isNullOrEmpty(),
                    enter = popoverEnter(),
                    exit = popoverExit(),
                ) {
                    Text(
                        text = currentLabel ?: lastLabel,
                        modifier = Modifier
                            .onSizeChanged { bubbleWidthPx = it.width }
                            .background(Color(0xEB14161E), CircleShape)
                            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = LocalTextStyle.current.merge(TabularNums),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CinemaThumb(active: Boolean) {
    val scale by animateFloatAsState(
        if (active) 1.25f else 1f,
        IrisMotion.tween(160, rememberReducedMotion()),
        label = "Iris cinema thumb",
    )
    val glow = if (active) Color.White.copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.50f)
    Box(Modifier.size(13.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(
                    elevation = if (active) 8.dp else 4.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = glow,
                    spotColor = glow,
                )
                .background(Color.White, CircleShape)
                .then(
                    if (active) {
                        Modifier.border(1.5.dp, Color.White.copy(alpha = 0.60f), CircleShape)
                    } else {
                        Modifier
                    },
                ),
        )
    }
}
