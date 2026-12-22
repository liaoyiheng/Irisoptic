package app.irisoptic.designsystem.liquid.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Responsive layout breakpoints matching the mobile/tablet prototype:
 * - [Compact]: `< 760.dp` (phone bottom navigation bar)
 * - [Medium]: `760.dp..959.dp` (floating top navigation bar, overlay sidebar)
 * - [Expanded]: `>= 960.dp` (expandable 264.dp left sidebar + top chrome)
 */
enum class LiquidWindowSizeClass {
    Compact,
    Medium,
    Expanded,
}

@Immutable
data class LiquidMetrics(
    val pageMargin: Dp,
    val cardGap: Dp,
    val rowGap: Dp,
    val cardCornerRadius: Dp,
    val primaryButtonHeight: Dp = 46.dp,
    val minTouchTarget: Dp = 44.dp,
    val sidebarWidth: Dp = 264.dp,
    val pageTitleSize: TextUnit,
    val sectionTitleSize: TextUnit,
    val bodySize: TextUnit,
    val captionSize: TextUnit,
    val viewportWidthDp: Dp = 0.dp,
    val viewportHeightDp: Dp = 0.dp,
) {
    val isLandscape: Boolean get() = viewportWidthDp > viewportHeightDp
    val isCompactHeightLandscape get() = isLandscape && viewportHeightDp <= 520.dp
    val isWideLayout get() = viewportWidthDp >= 760.dp
    val isSideBySideExpanded get() = viewportWidthDp >= 960.dp
}

typealias LiquidWindowMetrics = LiquidMetrics

fun shouldUseLandscapeBackdrop(widthDp: Dp, heightDp: Dp): Boolean =
    widthDp > heightDp && (widthDp >= 760.dp || heightDp <= 540.dp || widthDp >= heightDp * 1.15f)

fun liquidMetricsFor(widthDp: Dp, heightDp: Dp): LiquidWindowMetrics {
    val base = liquidMetricsFor(liquidWindowSizeClassForWidth(widthDp))
    val window = base.copy(viewportWidthDp = widthDp, viewportHeightDp = heightDp)
    return if (!window.isWideLayout && window.isCompactHeightLandscape) window.copy(pageMargin = 28.dp) else window
}

private val CompactMetrics = LiquidMetrics(
    pageMargin = 20.dp,
    cardGap = 12.dp,
    rowGap = 22.dp,
    cardCornerRadius = 13.dp,
    pageTitleSize = 30.sp,
    sectionTitleSize = 21.sp,
    bodySize = 16.sp,
    captionSize = 14.sp,
)

private val MediumMetrics = LiquidMetrics(
    pageMargin = 44.dp,
    cardGap = 15.dp,
    rowGap = 25.dp,
    cardCornerRadius = 15.dp,
    pageTitleSize = 34.sp,
    sectionTitleSize = 24.sp,
    bodySize = 17.sp,
    captionSize = 14.sp,
)

private val ExpandedMetrics = LiquidMetrics(
    pageMargin = 44.dp,
    cardGap = 15.dp,
    rowGap = 25.dp,
    cardCornerRadius = 15.dp,
    pageTitleSize = 36.sp,
    sectionTitleSize = 26.sp,
    bodySize = 17.sp,
    captionSize = 15.sp,
)

/**
 * Pure breakpoint resolver for unit tests and non-composable callers.
 */
fun liquidWindowSizeClassForWidth(widthDp: Dp): LiquidWindowSizeClass = when {
    widthDp < 760.dp -> LiquidWindowSizeClass.Compact
    widthDp < 960.dp -> LiquidWindowSizeClass.Medium
    else -> LiquidWindowSizeClass.Expanded
}

/**
 * Returns spacing, corner radius, touch target, and typography metrics for [sizeClass].
 */
fun liquidMetricsFor(sizeClass: LiquidWindowSizeClass): LiquidMetrics = when (sizeClass) {
    LiquidWindowSizeClass.Compact -> CompactMetrics
    LiquidWindowSizeClass.Medium -> MediumMetrics
    LiquidWindowSizeClass.Expanded -> ExpandedMetrics
}

/**
 * Remembers the [LiquidWindowSizeClass] for [widthDp] (or the current screen width if omitted).
 */
@Composable
fun rememberLiquidWindowSizeClass(widthDp: Dp? = null): LiquidWindowSizeClass {
    val resolvedWidth = widthDp ?: LocalConfiguration.current.screenWidthDp.dp
    return remember(resolvedWidth) {
        liquidWindowSizeClassForWidth(resolvedWidth)
    }
}

fun detailTitleSize(width: Dp) = if (width < 760.dp) {
    (width.value * .08f).coerceIn(32f, 56f).sp
} else {
    (width.value * .05f).coerceIn(38f, 68f).sp
}

fun discoverTitleSize(width: Dp) = (width.value * .072f).coerceIn(31f, 52f).sp
