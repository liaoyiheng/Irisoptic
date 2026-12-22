package app.irisoptic.designsystem.liquid.components.controls

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.nav.dropletMaterial
import app.irisoptic.designsystem.liquid.components.nav.performConfirmHaptic
import app.irisoptic.designsystem.liquid.components.nav.performSegmentTickHaptic
import app.irisoptic.designsystem.liquid.components.nav.tabDragStretch
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val SegmentTrackHeight: Dp = 42.dp
private val SegmentInset: Dp = 3.dp

/**
 * Capsule segmented control with spring-driven sliding liquid lens thumb, lift + jelly stretch,
 * tap + drag switching, and tactile haptics aligned with `public/mobile/components.css` + `lens.mjs`.
 */
@Composable
fun LiquidSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compactLabels: Boolean = false,
) {
    if (items.isEmpty()) return
    val safeSelected = selectedIndex.coerceIn(0, items.lastIndex)
    val colors = IrisLiquidTheme.colors
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var isPressing by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragPreviewIndex by remember { mutableIntStateOf(safeSelected) }
    var jellyStretch by remember { mutableFloatStateOf(0f) }
    val thumbLeftPx = remember { Animatable(0f) }

    val insetPx = with(density) { SegmentInset.toPx() }
    val dragSlopPx = with(density) { 6.dp.toPx() }
    val slotWidthPx = ((trackWidthPx - insetPx * 2f) / items.size).coerceAtLeast(1f)
    val currentOnSelect by rememberUpdatedState(onSelect)

    AnimateSegmentThumb(thumbLeftPx, safeSelected * slotWidthPx, reducedMotion, trackWidthPx > 0f && !isDragging)
    val trackScale by animateFloatAsState(
        targetValue = if (isPressing && !reducedMotion) 1f + LiquidMotionTokens.BarGrowScale else 1f,
        animationSpec = if (isPressing) tween(LiquidMotionTokens.LensLiftDurationMs) else LiquidMotionTokens.LensDrop,
        label = "segmentTrackScale",
    )
    val thumbLiftScale by animateFloatAsState(
        targetValue = if (isPressing && !reducedMotion) 1.07f else 1f,
        animationSpec = if (isPressing) LiquidMotionTokens.LensLift else LiquidMotionTokens.LensDrop,
        label = "segmentThumbLift",
    )

    val shape = RoundedCornerShape(percent = 50)
    val subtleTrackBorder = colors.ctrlBorder.copy(alpha = colors.ctrlBorder.alpha * 0.65f)
    val minTrackWidth = (items.size * if (compactLabels) 56 else 72).dp
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = minTrackWidth)
            .height(SegmentTrackHeight)
            .graphicsLayer { scaleX = trackScale; scaleY = trackScale }
            .clip(shape)
            .background(colors.ctrlBg, shape)
            .border(0.5.dp, subtleTrackBorder, shape)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .segmentTrackGesture(
                itemCount = items.size, trackWidthPx = trackWidthPx, insetPx = insetPx, dragSlopPx = dragSlopPx,
                reducedMotion = reducedMotion, thumbLeftPx = thumbLeftPx, scope = scope,
                onPressChange = { pressing ->
                    isPressing = pressing
                    if (!pressing && jellyStretch != 0f) {
                        scope.launch { Animatable(jellyStretch).animateTo(0f, LiquidMotionTokens.LensJelly) { jellyStretch = value } }
                    }
                },
                onDragStateChange = { dragging, idx -> isDragging = dragging; dragPreviewIndex = idx },
                onStretchChange = { jellyStretch = it },
                onSegmentCrossed = { performSegmentTickHaptic(view) },
                onCommit = { idx -> performConfirmHaptic(view); currentOnSelect(idx) },
            )
            .padding(SegmentInset),
    ) {
        if (trackWidthPx > 0f) {
            SegmentThumb(
                leftPx = thumbLeftPx.value, widthDp = with(density) { slotWidthPx.toDp() },
                darkTheme = colors.darkTheme, pressing = isPressing, liftScale = thumbLiftScale,
                stretch = if (reducedMotion) 0f else jellyStretch,
            )
        }
        SegmentLabels(items, safeSelected, if (isDragging) dragPreviewIndex else safeSelected, compactLabels)
    }
}

private fun Modifier.segmentTrackGesture(
    itemCount: Int,
    trackWidthPx: Float,
    insetPx: Float,
    dragSlopPx: Float,
    reducedMotion: Boolean,
    thumbLeftPx: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    onPressChange: (Boolean) -> Unit,
    onDragStateChange: (Boolean, Int) -> Unit,
    onStretchChange: (Float) -> Unit,
    onSegmentCrossed: () -> Unit,
    onCommit: (Int) -> Unit,
): Modifier = pointerInput(itemCount, trackWidthPx, reducedMotion) {
    awaitEachGesture {
        handleSegmentGesture(
            itemCount, trackWidthPx, insetPx, dragSlopPx, reducedMotion, thumbLeftPx, scope,
            onPressChange, onDragStateChange, onStretchChange, onSegmentCrossed, onCommit,
        )
    }
}

@Composable
private fun AnimateSegmentThumb(
    thumbLeftPx: Animatable<Float, AnimationVector1D>,
    target: Float,
    reducedMotion: Boolean,
    ready: Boolean,
) {
    LaunchedEffect(target, ready, reducedMotion) {
        if (!ready) return@LaunchedEffect
        if (reducedMotion || target == 0f && thumbLeftPx.value == 0f) {
            thumbLeftPx.snapTo(target)
        } else {
            thumbLeftPx.animateTo(target, LiquidMotionTokens.LensRest)
        }
    }
}

@Composable
private fun SegmentLabels(items: List<String>, selectedIndex: Int, activeIndex: Int, compactLabels: Boolean) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, label ->
            val isSelected = index == activeIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics {
                        contentDescription = label
                        role = Role.Tab
                        selected = index == selectedIndex
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (isSelected) colors.fg else colors.muted,
                    fontSize = if (compactLabels) 12.sp else 13.5.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = if (compactLabels) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = if (compactLabels) 4.dp else 10.dp),
                )
            }
        }
    }
}

@Composable
private fun SegmentThumb(
    leftPx: Float,
    widthDp: Dp,
    darkTheme: Boolean,
    pressing: Boolean,
    liftScale: Float,
    stretch: Float,
) {
    val material = dropletMaterial(darkTheme, pressing)
    Box(
        modifier = Modifier
            .offset { IntOffset(leftPx.roundToInt(), 0) }
            .width(widthDp)
            .fillMaxHeight()
            .graphicsLayer {
                translationY = -1.5.dp.toPx() * ((liftScale - 1f) / 0.07f)
                scaleX = liftScale * (1f + stretch)
                scaleY = liftScale * (1f - stretch * LiquidMotionTokens.JellyThin)
            }
            .then(material),
    )
}

private suspend fun AwaitPointerEventScope.handleSegmentGesture(
    itemCount: Int,
    trackWidthPx: Float,
    insetPx: Float,
    dragSlopPx: Float,
    reducedMotion: Boolean,
    thumbLeftPx: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    onPressChange: (Boolean) -> Unit,
    onDragStateChange: (Boolean, Int) -> Unit,
    onStretchChange: (Float) -> Unit,
    onSegmentCrossed: () -> Unit,
    onCommit: (Int) -> Unit,
) {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (trackWidthPx <= 0f || itemCount <= 0) return

    val slotWidthPx = ((trackWidthPx - insetPx * 2f) / itemCount).coerceAtLeast(1f)
    val maxLeftPx = (trackWidthPx - insetPx * 2f - slotWidthPx).coerceAtLeast(0f)
    var currentIndex = segmentIndexForX(down.position.x, insetPx, slotWidthPx, itemCount)
    var dragging = false
    var releasedNormally = false
    var lastX = down.position.x
    var lastTime = down.uptimeMillis
    onPressChange(true)

    try {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                releasedNormally = !change.isConsumed || dragging
                break
            }
            if (!dragging && abs(change.position.x - down.position.x) > dragSlopPx) {
                dragging = true
                onDragStateChange(true, currentIndex)
            }
            if (!dragging) continue

            change.consume()
            val desiredLeft = (change.position.x - insetPx - slotWidthPx * 0.5f).coerceIn(0f, maxLeftPx)
            scope.launch { thumbLeftPx.animateTo(desiredLeft, LiquidMotionTokens.LensDrag) }
            onStretchChange(tabDragStretch(change.position.x - lastX, change.uptimeMillis - lastTime, reducedMotion))
            lastX = change.position.x
            lastTime = change.uptimeMillis

            val nextIndex = segmentIndexForX(change.position.x, insetPx, slotWidthPx, itemCount)
            if (nextIndex != currentIndex) {
                currentIndex = nextIndex
                onDragStateChange(true, nextIndex)
                onSegmentCrossed()
            }
        }
    } finally {
        onPressChange(false)
        onDragStateChange(false, currentIndex)
    }

    if (releasedNormally) {
        onCommit(currentIndex)
    }
}

private fun segmentIndexForX(
    x: Float,
    insetPx: Float,
    slotWidthPx: Float,
    itemCount: Int,
): Int {
    val raw = ((x - insetPx) / slotWidthPx).toInt()
    return raw.coerceIn(0, (itemCount - 1).coerceAtLeast(0))
}

