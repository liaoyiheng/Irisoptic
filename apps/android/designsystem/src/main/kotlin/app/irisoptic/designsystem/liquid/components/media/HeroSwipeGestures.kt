package app.irisoptic.designsystem.liquid.components.media

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import app.irisoptic.designsystem.liquid.motion.LiquidMotionTokens
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun Modifier.heroHorizontalSwipe(
    slideCount: Int,
    currentIndex: Int,
    containerWidthPx: Float,
    touchSlopPx: Float,
    density: Float,
    reducedMotion: Boolean,
    dragOffset: Animatable<Float, *>,
    onInteractingChange: (Boolean) -> Unit,
    onIndexChange: (Int) -> Unit,
    onTap: () -> Unit,
    scope: CoroutineScope,
): Modifier {
    val latestIndex by rememberUpdatedState(currentIndex)
    val latestOnTap by rememberUpdatedState(onTap)
    val onDrag: (Float) -> Unit = { offset ->
        scope.launch { dragOffset.snapTo(offset.coerceIn(-containerWidthPx, containerWidthPx)) }
    }
    val onGestureEnd: () -> Unit = {
        scope.launch {
            dragOffset.animateTo(
                targetValue = 0f,
                animationSpec = if (reducedMotion) tween(0) else LiquidMotionTokens.lensRestSpring(),
            )
        }
        onInteractingChange(false)
    }
    return pointerInput(slideCount, containerWidthPx, touchSlopPx, density, reducedMotion) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            onInteractingChange(true)
            val drag = try {
                trackHeroDrag(down, touchSlopPx, slideCount > 1, onDrag)
            } finally {
                onGestureEnd()
            }
            if (drag.locked) {
                val target = resolveHeroSwipeTarget(
                    latestIndex, slideCount, drag.deltaX, drag.velocityX, containerWidthPx, density,
                )
                onIndexChange(target)
            } else if (drag.isTap) {
                latestOnTap()
            }
        }
    }
}

private data class HeroDrag(val deltaX: Float, val velocityX: Float, val locked: Boolean, val isTap: Boolean)

private suspend fun AwaitPointerEventScope.trackHeroDrag(
    down: PointerInputChange,
    touchSlopPx: Float,
    canSwipe: Boolean,
    onDrag: (Float) -> Unit,
): HeroDrag {
    val tracker = VelocityTracker()
    tracker.addPosition(down.uptimeMillis, down.position)
    var totalDx = 0f
    var totalDy = 0f
    var locked = false
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        val change = event.changes.firstOrNull { it.id == down.id } ?: return HeroDrag(0f, 0f, false, false)
        if (!change.pressed) break

        val delta = change.positionChange()
        totalDx += delta.x
        totalDy += delta.y
        tracker.addPosition(change.uptimeMillis, change.position)
        if (!locked && abs(totalDy) > touchSlopPx && abs(totalDy) >= abs(totalDx) / 1.3f) {
            return HeroDrag(totalDx, 0f, false, false)
        }
        locked = locked || (canSwipe && isHorizontalHeroDragIntent(totalDx, totalDy, touchSlopPx))
        if (locked) {
            change.consume()
            onDrag(totalDx)
        }
    }
    if (locked) return HeroDrag(totalDx, tracker.calculateVelocity().x, true, false)
    return HeroDrag(totalDx, 0f, false, abs(totalDx) < touchSlopPx && abs(totalDy) < touchSlopPx)
}
