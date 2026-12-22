@file:OptIn(ExperimentalSharedTransitionApi::class)

package app.irisoptic.designsystem.liquid.motion

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme

val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

private val IrisFlightBoundsTransform = BoundsTransform { _, _ ->
    tween(
        durationMillis = LiquidMotionTokens.SharedFlightEnterMs,
        easing = LiquidMotionTokens.StandardEasing,
    )
}

/**
 * Root host providing [LocalSharedTransitionScope] for poster, avatar, and live-cover flights.
 */
@Composable
fun LiquidSharedFlightHost(
    modifier: Modifier = Modifier,
    content: @Composable SharedTransitionScope.() -> Unit,
) {
    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            content()
        }
    }
}

/**
 * Provides the active [AnimatedVisibilityScope] (e.g., from NavHost or AnimatedContent)
 * so descendant cards and hero views can participate in shared-element flights.
 */
@Composable
fun ProvideLiquidAnimatedVisibilityScope(
    scope: AnimatedVisibilityScope,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAnimatedVisibilityScope provides scope) {
        content()
    }
}

/**
 * Applies `Modifier.sharedElement` when both transition scopes exist and `reducedMotion` is off.
 * Safely passes through unchanged in previews, standalone tests, or reduced-motion mode.
 */
fun Modifier.irisSharedElement(key: String): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val visibilityScope = LocalAnimatedVisibilityScope.current
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    if (sharedScope == null || visibilityScope == null || reducedMotion) {
        return@composed this
    }
    with(sharedScope) {
        this@composed.sharedElement(
            state = rememberSharedContentState(key = key),
            animatedVisibilityScope = visibilityScope,
            boundsTransform = IrisFlightBoundsTransform,
        )
    }
}

/**
 * Applies `Modifier.sharedBounds` with `ScaleToBounds` when both transition scopes exist
 * and `reducedMotion` is off.
 */
fun Modifier.irisSharedBounds(key: String): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val visibilityScope = LocalAnimatedVisibilityScope.current
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    if (sharedScope == null || visibilityScope == null || reducedMotion) {
        return@composed this
    }
    with(sharedScope) {
        this@composed.sharedBounds(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = visibilityScope,
            boundsTransform = IrisFlightBoundsTransform,
            resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(),
        )
    }
}
