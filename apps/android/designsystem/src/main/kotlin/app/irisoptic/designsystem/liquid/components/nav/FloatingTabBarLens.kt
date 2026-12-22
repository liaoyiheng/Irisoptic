package app.irisoptic.designsystem.liquid.components.nav

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val GroupLongPressMs: Long = 380L

@Stable
internal class DropletLensController {
    var dropletCenterX by mutableFloatStateOf(0f)
    var jellyStretch by mutableFloatStateOf(0f)
    var trackWidthPx by mutableFloatStateOf(0f)
    var isPressing by mutableStateOf(false)
    var isDragging by mutableStateOf(false)
    var hoveredIndex by mutableIntStateOf(0)
    var touchOffset by mutableStateOf<Offset?>(null)
    private var centerAnimJob: Job? = null
    private var stretchAnimJob: Job? = null

    val bounds = androidx.compose.runtime.mutableStateMapOf<Int, Pair<Float, Float>>()

    fun slotAt(x: Float, inset: Float, width: Float, count: Int): Int {
        if (bounds.isEmpty()) return slotIndexForX(x, inset, width, count)
        return bounds.entries.firstOrNull { (_, b) -> x >= b.first && x < b.first + b.second }?.key
            ?: bounds.minByOrNull { (_, b) -> abs(x - b.first - b.second / 2) }?.key ?: 0
    }

    fun center(index: Int, inset: Float, width: Float): Float {
        val b = bounds[index] ?: return tabSlotCenterPx(index, inset, width)
        return b.first + b.second / 2
    }

    fun restCenter(scope: CoroutineScope, targetX: Float?, reducedMotion: Boolean) {
        if (targetX == null) return
        if (dropletCenterX == 0f || reducedMotion) {
            centerAnimJob?.cancel()
            dropletCenterX = targetX
        } else {
            animateCenterTo(scope, targetX, LiquidMotionTokens.LensRest)
        }
    }

    fun animateCenterTo(
        scope: CoroutineScope,
        targetX: Float,
        animationSpec: AnimationSpec<Float>,
    ) {
        centerAnimJob?.cancel()
        centerAnimJob = scope.launch {
            Animatable(dropletCenterX).animateTo(targetX, animationSpec) { dropletCenterX = value }
        }
    }

    fun restStretch(scope: CoroutineScope) {
        stretchAnimJob?.cancel()
        if (jellyStretch == 0f) return
        stretchAnimJob = scope.launch {
            Animatable(jellyStretch).animateTo(0f, LiquidMotionTokens.LensJelly) { jellyStretch = value }
        }
    }

    fun cancelActiveAnimations() {
        centerAnimJob?.cancel()
        centerAnimJob = null
        stretchAnimJob?.cancel()
        stretchAnimJob = null
    }
}

internal fun Modifier.tabTrackTouchGlow(controller: DropletLensController): Modifier = drawWithCache {
    val brush = Brush.radialGradient(
        colors = listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0f)),
        center = Offset.Zero,
        radius = 160f,
    )
    onDrawBehind {
        val touch = controller.touchOffset ?: return@onDrawBehind
        translate(left = touch.x, top = touch.y) {
            drawRect(brush = brush, topLeft = -touch, size = size)
        }
    }
}

@Composable
internal fun rememberTabTrackGesture(
    controller: DropletLensController,
    slots: List<CompactTabSlot>,
    insetPx: Float,
    dragSlopPx: Float,
    reducedMotion: Boolean,
    onSelectTab: (LiquidRootTab) -> Unit,
    onToggleGroup: (CompactTabSlot.Group) -> Unit,
    onRelease: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val currentSlots by rememberUpdatedState(slots)
    val currentOnSelect by rememberUpdatedState(onSelectTab)
    val currentOnToggleGroup by rememberUpdatedState(onToggleGroup)
    val currentOnRelease by rememberUpdatedState(onRelease)
    val slotCount = slots.size.coerceAtLeast(1)
    return Modifier.pointerInput(slotCount, insetPx, dragSlopPx, reducedMotion, view) {
        awaitEachGesture {
            handleTabTrackGesture(
                controller = controller,
                insetPx = insetPx,
                dragSlopPx = dragSlopPx,
                slotCount = slotCount,
                reducedMotion = reducedMotion,
                scope = scope,
                onSlotCrossed = { performSegmentTickHaptic(view) },
                onLongPressSlot = { index ->
                    val slot = currentSlots.getOrNull(index) as? CompactTabSlot.Group ?: return@handleTabTrackGesture false
                    performConfirmHaptic(view)
                    currentOnToggleGroup(slot)
                    true
                },
                onCommitSlot = { index ->
                    performConfirmHaptic(view)
                    when (val chosen = currentSlots.getOrNull(index)) {
                        is CompactTabSlot.Single -> currentOnSelect(chosen.tab)
                        is CompactTabSlot.Group -> currentOnToggleGroup(chosen)
                        null -> Unit
                    }
                },
                onRelease = { currentOnRelease() },
            )
        }
    }
}

private suspend fun AwaitPointerEventScope.handleTabTrackGesture(
    controller: DropletLensController,
    insetPx: Float,
    dragSlopPx: Float,
    slotCount: Int,
    reducedMotion: Boolean,
    scope: CoroutineScope,
    onSlotCrossed: () -> Unit,
    onLongPressSlot: (Int) -> Boolean,
    onCommitSlot: (Int) -> Unit,
    onRelease: () -> Unit,
) {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (controller.trackWidthPx <= 0f) return
    val slotWidthPx = ((controller.trackWidthPx - insetPx * 2f) / slotCount).coerceAtLeast(1f)
    val startSlot = controller.slotAt(down.position.x, insetPx, slotWidthPx, slotCount)
    var longPressTriggered = false

    controller.isPressing = true
    controller.hoveredIndex = startSlot
    controller.touchOffset = down.position
    val center = controller.center(startSlot, insetPx, slotWidthPx)
    if (reducedMotion) controller.restCenter(scope, center, true)
    else controller.animateCenterTo(scope, center, LiquidMotionTokens.LensLift)
    val longPressJob: Job = scope.launch {
        delay(GroupLongPressMs)
        if (!controller.isDragging) {
            longPressTriggered = onLongPressSlot(startSlot)
        }
    }

    val outcome = try {
        trackPointerDragLoop(
            pointerId = down.id,
            startX = down.position.x,
            startTime = down.uptimeMillis,
            initialSlot = startSlot,
            controller = controller,
            insetPx = insetPx,
            slotWidthPx = slotWidthPx,
            slotCount = slotCount,
            dragSlopPx = dragSlopPx,
            reducedMotion = reducedMotion,
            longPressJob = longPressJob,
            onSlotCrossed = onSlotCrossed,
        )
    } finally {
        longPressJob.cancel()
        controller.isPressing = false
        controller.isDragging = false
        controller.touchOffset = null
        controller.restStretch(scope)
        onRelease()
    }

    if (outcome.releasedNormally && !longPressTriggered) {
        onCommitSlot(outcome.finalSlot)
    }
}

private data class DragOutcome(val releasedNormally: Boolean, val finalSlot: Int)

private suspend fun AwaitPointerEventScope.trackPointerDragLoop(
    pointerId: PointerId,
    startX: Float,
    startTime: Long,
    initialSlot: Int,
    controller: DropletLensController,
    insetPx: Float,
    slotWidthPx: Float,
    slotCount: Int,
    dragSlopPx: Float,
    reducedMotion: Boolean,
    longPressJob: Job,
    onSlotCrossed: () -> Unit,
): DragOutcome {
    var currentSlot = initialSlot
    var lastX = startX
    var lastTime = startTime
    val widthPx = controller.trackWidthPx

    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == pointerId } ?: break
        if (!change.pressed) {
            return DragOutcome(
                releasedNormally = !change.isConsumed || controller.isDragging,
                finalSlot = currentSlot,
            )
        }
        controller.touchOffset = change.position
        if (!controller.isDragging && abs(change.position.x - startX) > dragSlopPx) {
            controller.isDragging = true
            longPressJob.cancel()
            controller.cancelActiveAnimations()
        }
        if (!controller.isDragging) continue

        change.consume()
        controller.dropletCenterX = if (controller.bounds.isEmpty()) {
            tabDragCenterPx(change.position.x, widthPx, insetPx, slotWidthPx)
        } else change.position.x.coerceIn(0f, widthPx)
        controller.jellyStretch = tabDragStretch(change.position.x - lastX, change.uptimeMillis - lastTime, reducedMotion)
        lastX = change.position.x
        lastTime = change.uptimeMillis

        val nextSlot = controller.slotAt(change.position.x, insetPx, slotWidthPx, slotCount)
        if (nextSlot != currentSlot) {
            currentSlot = nextSlot
            controller.hoveredIndex = nextSlot
            onSlotCrossed()
        }
    }
    return DragOutcome(releasedNormally = false, finalSlot = currentSlot)
}

internal fun tabSlotCenterPx(index: Int, insetPx: Float, slotWidthPx: Float): Float =
    insetPx + slotWidthPx * (index + 0.5f)

internal fun tabDragCenterPx(x: Float, widthPx: Float, insetPx: Float, slotWidthPx: Float): Float {
    val minX = tabSlotCenterPx(0, insetPx, slotWidthPx)
    val maxX = (widthPx - minX).coerceAtLeast(minX)
    return x.coerceIn(minX, maxX)
}

internal fun tabDragStretch(deltaX: Float, elapsedMs: Long, reducedMotion: Boolean): Float {
    if (reducedMotion) return 0f
    val velocity = abs(deltaX) / elapsedMs.coerceAtLeast(1L)
    return (velocity * 0.14f).coerceIn(0f, LiquidMotionTokens.JellyStretch)
}

internal fun slotIndexForX(
    x: Float,
    insetPx: Float,
    slotWidthPx: Float,
    slotCount: Int,
): Int {
    val relative = ((x - insetPx) / slotWidthPx).toInt()
    return relative.coerceIn(0, (slotCount - 1).coerceAtLeast(0))
}
