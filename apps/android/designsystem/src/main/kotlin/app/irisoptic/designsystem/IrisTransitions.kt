package app.irisoptic.designsystem

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Enters a sheet with a 12dp rise, a 97% scale, and a fade. */
@Composable
fun sheetEnter(): EnterTransition {
    val y = with(LocalDensity.current) { 12.dp.roundToPx() }
    val reduced = rememberReducedMotion()
    if (reduced) return EnterTransition.None
    return fadeIn(IrisMotion.sheet()) + scaleIn(IrisMotion.sheet(), initialScale = .97f) +
        slideInVertically(IrisMotion.sheet()) { y }
}

/** Reverses the sheet entrance. */
@Composable
fun sheetExit(): ExitTransition {
    val y = with(LocalDensity.current) { 12.dp.roundToPx() }
    val reduced = rememberReducedMotion()
    if (reduced) return ExitTransition.None
    return fadeOut(IrisMotion.sheet()) + scaleOut(IrisMotion.sheet(), targetScale = .97f) +
        slideOutVertically(IrisMotion.sheet()) { y }
}

/** Enters a compact menu or time bubble with a 6dp rise and scale-in. */
@Composable
fun popoverEnter(initialScale: Float = .94f): EnterTransition {
    val y = with(LocalDensity.current) { 6.dp.roundToPx() }
    if (rememberReducedMotion()) return EnterTransition.None
    return fadeIn(IrisMotion.popover()) + scaleIn(IrisMotion.popover(), initialScale = initialScale) +
        slideInVertically(IrisMotion.popover()) { y }
}

/** Closes a compact menu with a short fade, scale-down, and 4dp drop. */
@Composable
fun popoverExit(targetScale: Float = .96f): ExitTransition {
    val y = with(LocalDensity.current) { 4.dp.roundToPx() }
    if (rememberReducedMotion()) return ExitTransition.None
    return fadeOut(IrisMotion.popover()) + scaleOut(IrisMotion.popover(), targetScale = targetScale) +
        slideOutVertically(IrisMotion.popover()) { y }
}

/** Pairs the overlay enter and exit fades for use with AnimatedVisibility. */
@Composable
fun overlayFade(): Pair<EnterTransition, ExitTransition> {
    if (rememberReducedMotion()) return EnterTransition.None to ExitTransition.None
    return fadeIn(IrisMotion.overlay()) to fadeOut(IrisMotion.overlay())
}

/** Fades and raises a newly inserted list item by 8dp. */
@Composable
fun listItemEnter(): EnterTransition {
    val y = with(LocalDensity.current) { 8.dp.roundToPx() }
    if (rememberReducedMotion()) return EnterTransition.None
    return fadeIn(IrisMotion.fast()) + slideInVertically(IrisMotion.fast()) { y }
}
