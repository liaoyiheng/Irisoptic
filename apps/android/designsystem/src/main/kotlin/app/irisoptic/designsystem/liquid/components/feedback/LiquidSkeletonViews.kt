package app.irisoptic.designsystem.liquid.components.feedback

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.heroCarouselHeight
import app.irisoptic.designsystem.liquid.components.media.resolveHeroOverlayBottomPadding
import app.irisoptic.designsystem.liquid.motion.HeroFeatherMask
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass

val LocalLiquidSkeletonPhase = compositionLocalOf<State<Float>?> { null }

/** Shares one shimmer clock across all skeleton blocks in [content]. */
@Composable
fun ProvideLiquidSkeletonPhase(content: @Composable () -> Unit) {
    if (IrisLiquidTheme.config.reducedMotion || LocalLiquidSkeletonPhase.current != null) {
        content()
        return
    }
    CompositionLocalProvider(LocalLiquidSkeletonPhase provides rememberLiquidSkeletonPhase(), content = content)
}

@Composable
private fun rememberLiquidSkeletonPhase(): State<Float> =
    rememberInfiniteTransition(label = "liquidSkeletonShimmer").animateFloat(
        initialValue = -0.8f,
        targetValue = 1.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1280, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerProgress",
    )

/**
 * Shimmer skeleton placeholder box that degrades cleanly to a static tonal fill
 * when `IrisLiquidTheme.config.reducedMotion` is enabled.
 */
@Composable
fun LiquidSkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    val colors = IrisLiquidTheme.colors
    val reducedMotion = IrisLiquidTheme.config.reducedMotion

    if (reducedMotion) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(colors.grouped),
        )
        return
    }

    val phase = LocalLiquidSkeletonPhase.current ?: rememberLiquidSkeletonPhase()
    val baseColor = colors.grouped
    val highlightColor = if (colors.darkTheme) {
        Color.White.copy(alpha = 0.09f)
    } else {
        Color.White.copy(alpha = 0.68f)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .drawWithCache {
                val widthPx = size.width.coerceAtLeast(1f)
                val heightPx = size.height.coerceAtLeast(1f)
                val bandWidth = (widthPx * 0.65f).coerceAtLeast(120f)
                val shimmer = Brush.linearGradient(
                    colors = listOf(baseColor, highlightColor, baseColor),
                    start = Offset(-bandWidth, 0f),
                    end = Offset(bandWidth, heightPx * 0.35f),
                )
                onDrawBehind {
                    drawRect(color = baseColor)
                    val startX = widthPx * phase.value
                    translate(left = startX) {
                        drawRect(brush = shimmer, topLeft = Offset(-startX, 0f), size = size)
                    }
                }
            },
    )
}

/**
 * Full-bleed Hero skeleton matching [heroCarouselHeight] and the Hero action bar silhouette.
 */
@Composable
fun LiquidHeroSkeleton(
    modifier: Modifier = Modifier,
) = ProvideLiquidSkeletonPhase {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sizeClass = IrisLiquidTheme.windowSizeClass
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
    val targetHeight = heroCarouselHeight(IrisLiquidTheme.metrics.viewportWidthDp, screenHeightDp)
    val wideLayout = sizeClass != LiquidWindowSizeClass.Compact
    val horizontalAlignment = if (wideLayout) Alignment.Start else Alignment.CenterHorizontally

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(targetHeight)
            .clipToBounds()
            .background(colors.bg),
    ) {
        LiquidSkeletonBox(
            shape = RoundedCornerShape(0.dp),
            modifier = Modifier.fillMaxSize(),
        )
        HeroFeatherMask(
            bgColor = colors.bg,
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            modifier = Modifier
                .align(if (wideLayout) Alignment.BottomStart else Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = metrics.pageMargin)
                .padding(bottom = resolveHeroOverlayBottomPadding(colors.darkTheme, true, targetHeight)),
            horizontalAlignment = horizontalAlignment,
        ) {
            LiquidSkeletonBox(
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .width(if (wideLayout) 280.dp else 210.dp)
                    .height(30.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))
            LiquidSkeletonBox(
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .width(if (wideLayout) 200.dp else 160.dp)
                    .height(15.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            LiquidHeroSkeletonActions()
        }
    }
}

@Composable
private fun LiquidHeroSkeletonActions() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LiquidSkeletonBox(
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier.width(140.dp).height(44.dp),
        )
        LiquidSkeletonBox(shape = CircleShape, modifier = Modifier.size(44.dp))
    }
}

/**
 * Horizontal shelf skeleton matching [PosterAspect] proportions and responsive shelf spacing.
 */
@Composable
fun LiquidShelfSkeleton(
    aspect: PosterAspect,
    modifier: Modifier = Modifier,
    itemCount: Int = 5,
) = ProvideLiquidSkeletonPhase {
    val metrics = IrisLiquidTheme.metrics
    val cardWidth = aspect.defaultWidth(IrisLiquidTheme.metrics.viewportWidthDp)
    val cardHeight = cardWidth / aspect.aspectRatio
    val cardShape = remember(metrics.cardCornerRadius) { RoundedCornerShape(metrics.cardCornerRadius) }
    val count = itemCount.coerceAtLeast(1)

    Column(modifier = modifier.fillMaxWidth()) {
        LiquidSkeletonBox(
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .padding(horizontal = metrics.pageMargin)
                .width(124.dp)
                .height(22.dp),
        )
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            userScrollEnabled = false,
            contentPadding = PaddingValues(horizontal = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds(),
        ) {
            items(count) { LiquidShelfSkeletonItem(cardWidth, cardHeight, cardShape) }
        }
    }
}

@Composable
private fun LiquidShelfSkeletonItem(cardWidth: Dp, cardHeight: Dp, cardShape: Shape) {
    Column(modifier = Modifier.width(cardWidth)) {
        LiquidSkeletonBox(shape = cardShape, modifier = Modifier.fillMaxWidth().height(cardHeight))
        Spacer(modifier = Modifier.height(7.dp))
        LiquidSkeletonBox(
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier.width(cardWidth * 0.82f).height(14.dp),
        )
        Spacer(modifier = Modifier.height(5.dp))
        LiquidSkeletonBox(
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier.width(cardWidth * 0.54f).height(11.dp),
        )
    }
}
