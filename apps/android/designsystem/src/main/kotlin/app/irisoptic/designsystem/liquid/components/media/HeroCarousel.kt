package app.irisoptic.designsystem.liquid.components.media

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.HeroSlidePrefetchSpec
import app.irisoptic.designsystem.IrisImagePrefetcher
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.HeroFeatherMask
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import app.irisoptic.designsystem.liquid.theme.shouldUseLandscapeBackdrop
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.delay

@Immutable
data class HeroSlideModel(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val meta: String = "",
    val badge: String? = null,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val isFavorite: Boolean = false,
    val sharedKey: String = "hero-$id",
    val logoUrl: String? = null,
    val useAmbientContain: Boolean = false,
    val categoryBadge: String? = null,
)

internal const val HeroLogoWidthPx = 640
internal const val HeroSlideTransitionMs = 220

internal fun resolveHeroImageUsage(imageUsage: IrisImageUsage?, landscape: Boolean): IrisImageUsage =
    imageUsage ?: if (landscape) IrisImageUsage.HeroLandscape else IrisImageUsage.HeroPortrait

internal fun HeroSlideModel.toPrefetchSpec(preferBackdrop: Boolean): HeroSlidePrefetchSpec =
    if (preferBackdrop) HeroSlidePrefetchSpec(backdropUrl, posterUrl, logoUrl)
    else HeroSlidePrefetchSpec(posterUrl, backdropUrl, logoUrl)

@Suppress("UNUSED_PARAMETER")
internal fun shouldPreferHeroBackdrop(
    sizeClass: LiquidWindowSizeClass,
    maxWidth: Dp,
    maxHeight: Dp,
): Boolean = shouldUseLandscapeBackdrop(maxWidth, maxHeight)

internal fun resolveHeroOverlayBottomPadding(
    darkTheme: Boolean,
    hasMultipleSlides: Boolean,
    heroHeight: Dp,
): Dp = when {
    !darkTheme -> (heroHeight * .15f).coerceIn(72.dp, 90.dp)
    hasMultipleSlides -> 64.dp
    else -> 58.dp
}

/**
 * Pure responsive height formula matching `clamp(430dp, 74svh, 720dp)`.
 */
fun heroCarouselHeight(viewportHeightDp: Dp): Dp =
    (viewportHeightDp * 0.74f).coerceIn(430.dp, 720.dp)

fun heroCarouselHeight(viewportWidthDp: Dp, viewportHeightDp: Dp): Dp = when {
    viewportWidthDp > viewportHeightDp && viewportHeightDp <= 540.dp -> maxOf(345.dp, viewportHeightDp * 0.90f)
    viewportWidthDp >= 760.dp -> (viewportHeightDp * 0.71f).coerceIn(465.dp, 790.dp)
    else -> heroCarouselHeight(viewportHeightDp)
}

/**
 * Pure horizontal-lock intent check: locks horizontal drag only when
 * `|dx| >= touchSlopPx` and `|dx| >= |dy| * 1.3f`, letting vertical scrolls pass through.
 */
fun isHorizontalHeroDragIntent(
    dxPx: Float,
    dyPx: Float,
    touchSlopPx: Float,
): Boolean = abs(dxPx) >= touchSlopPx && abs(dxPx) >= abs(dyPx) * 1.3f

/**
 * Pure swipe target resolver matching `hero.mjs`:
 * - Distance threshold: `min(containerWidthPx * 0.20f, 110f * density)`
 * - Flick threshold: `|dragDeltaPx| > 22f * density && |velocityPxPerSec| > 320f * density` in same direction
 * - Wraps around cyclically across `[0, slideCount - 1]`.
 */
fun resolveHeroSwipeTarget(
    currentIndex: Int,
    slideCount: Int,
    dragDeltaPx: Float,
    velocityPxPerSec: Float,
    containerWidthPx: Float,
    density: Float = 1f,
): Int {
    if (slideCount <= 1) return 0
    val safeIndex = ((currentIndex % slideCount) + slideCount) % slideCount
    if (containerWidthPx <= 0f || dragDeltaPx == 0f) return safeIndex

    val safeDensity = density.coerceAtLeast(0.5f)
    val distanceThreshold = min(containerWidthPx * 0.20f, 110f * safeDensity)
    val velocityThreshold = 320f * safeDensity
    val minFlickDrag = 22f * safeDensity

    val byDistance = abs(dragDeltaPx) > distanceThreshold
    val sameDirection = (dragDeltaPx > 0f && velocityPxPerSec > 0f) ||
        (dragDeltaPx < 0f && velocityPxPerSec < 0f)
    val byVelocity = abs(dragDeltaPx) > minFlickDrag &&
        abs(velocityPxPerSec) > velocityThreshold &&
        sameDirection

    if (!byDistance && !byVelocity) return safeIndex
    val step = if (dragDeltaPx < 0f) 1 else -1
    return ((safeIndex + step) % slideCount + slideCount) % slideCount
}

/**
 * Full-bleed Hero showcase carousel with responsive height, auto-advance,
 * gesture-safe horizontal swiping, 9-stop optical bottom feathering, and steady-state action controls.
 */
// Keep trailing-lambda calls to onIndexChanged source-compatible.
@Composable
fun HeroCarousel(
    slides: List<HeroSlideModel>,
    onPrimaryAction: (HeroSlideModel) -> Unit,
    onToggleFavorite: (HeroSlideModel) -> Unit,
    onSlideClick: (HeroSlideModel) -> Unit,
    modifier: Modifier = Modifier,
    primaryActionLabel: String = "找片源",
    primaryActionIcon: ImageVector = LiquidIcons.Search,
    autoAdvanceMs: Long = 9000L,
    onHeightMeasured: ((Dp) -> Unit)? = null,
    initialIndex: Int = 0,
    onIndexChanged: ((Int) -> Unit)? = null,
) = HeroCarousel(
    slides, onPrimaryAction, onToggleFavorite, onSlideClick, modifier, primaryActionLabel,
    primaryActionIcon, autoAdvanceMs, onHeightMeasured, initialIndex, onIndexChanged, imageUsage = null,
)

@Composable
fun HeroCarousel(
    slides: List<HeroSlideModel>,
    onPrimaryAction: (HeroSlideModel) -> Unit,
    onToggleFavorite: (HeroSlideModel) -> Unit,
    onSlideClick: (HeroSlideModel) -> Unit,
    modifier: Modifier = Modifier,
    primaryActionLabel: String = "找片源",
    primaryActionIcon: ImageVector = LiquidIcons.Search,
    autoAdvanceMs: Long = 9000L,
    onHeightMeasured: ((Dp) -> Unit)? = null,
    initialIndex: Int = 0,
    onIndexChanged: ((Int) -> Unit)? = null,
    imageUsage: IrisImageUsage? = null,
) {
    if (slides.isEmpty()) return

    val colors = IrisLiquidTheme.colors
    val config = IrisLiquidTheme.config
    val density = LocalDensity.current
    val window = IrisLiquidTheme.metrics
    val targetHeight = heroCarouselHeight(window.viewportWidthDp, window.viewportHeightDp)
    val usage = resolveHeroImageUsage(imageUsage, window.isLandscape)
    val scope = rememberCoroutineScope()

    var currentIndex by remember(slides.size, initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, slides.lastIndex))
    }
    val safeIndex = currentIndex.coerceIn(0, slides.lastIndex)
    val activeSlide = slides[safeIndex]

    var isUserInteracting by remember { mutableStateOf(false) }
    val dragOffset = remember { Animatable(0f) }
    val latestOnIndexChanged by rememberUpdatedState(onIndexChanged)

    LaunchedEffect(safeIndex) {
        latestOnIndexChanged?.invoke(safeIndex)
    }

    LaunchedEffect(slides.size, safeIndex, isUserInteracting, config.reducedMotion, autoAdvanceMs) {
        if (slides.size <= 1 || autoAdvanceMs <= 0L || isUserInteracting || config.reducedMotion) {
            return@LaunchedEffect
        }
        delay(autoAdvanceMs)
        currentIndex = (safeIndex + 1) % slides.size
    }

    HeroCarouselLayout(
        slides, safeIndex, usage, { dragOffset.value }, { currentIndex = it },
        modifier.fillMaxWidth().height(targetHeight).background(colors.bg).clipToBounds().onSizeChanged { size ->
            onHeightMeasured?.invoke(with(density) { size.height.toDp() })
        },
        swipeModifier = { width ->
            Modifier.heroHorizontalSwipe(
                slideCount = slides.size, currentIndex = safeIndex, containerWidthPx = width.toFloat(),
                touchSlopPx = with(density) { 8.dp.toPx() }, density = density.density,
                reducedMotion = config.reducedMotion, dragOffset = dragOffset,
                onInteractingChange = { isUserInteracting = it },
                onIndexChange = { currentIndex = it }, onTap = { onSlideClick(activeSlide) }, scope = scope,
            )
        },
        overlay = { wideLayout, overlayModifier ->
            HeroForegroundOverlay(
                activeSlide, primaryActionLabel, primaryActionIcon, wideLayout, config.reducedMotion,
                { onPrimaryAction(activeSlide) }, { onToggleFavorite(activeSlide) }, overlayModifier,
            )
        },
    )
}

@Composable
private fun HeroCarouselLayout(
    slides: List<HeroSlideModel>,
    activeIndex: Int,
    imageUsage: IrisImageUsage,
    dragOffsetProvider: () -> Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
    swipeModifier: @Composable (Int) -> Modifier,
    overlay: @Composable (Boolean, Modifier) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val sizeClass = IrisLiquidTheme.windowSizeClass
    val window = IrisLiquidTheme.metrics
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val pageMargin = IrisLiquidTheme.metrics.pageMargin
    val sidebarInset = LocalSidebarContentInsetDp.current
    val sidebarOpen = sidebarInset > 0.dp
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    BoxWithConstraints(modifier) {
        val artworkSize = with(density) {
            IntSize(
                (if (maxWidth == Dp.Infinity) configuration.screenWidthDp.dp else maxWidth).roundToPx(),
                maxHeight.roundToPx(),
            )
        }
        val preferBackdrop = window.isLandscape && shouldPreferHeroBackdrop(sizeClass, maxWidth, maxHeight)
        val cover = slides[activeIndex].needsPosterCover(window.isLandscape)
        val wideLayout = window.isWideLayout || preferBackdrop || cover
        val specs = remember(slides, preferBackdrop) { slides.map { it.toPrefetchSpec(preferBackdrop) } }
        PrefetchHeroArtwork(specs, activeIndex, imageUsage, artworkSize)
        HeroArtworkStage(
            slides, specs, activeIndex, dragOffsetProvider, artworkSize, imageUsage, reducedMotion,
            Modifier.fillMaxSize().then(swipeModifier(artworkSize.width)),
        )
        HeroReadabilityScrims(colors.darkTheme, wideLayout, Modifier.fillMaxSize())
        HeroFeatherMask(bgColor = colors.bg, modifier = Modifier.fillMaxSize())
        val overlayEndPadding = if (cover) {
            resolveHeroCoverMaxWidth(maxWidth, sidebarOpen) + resolveHeroCoverEndPadding(maxWidth, sidebarOpen) + 16.dp
        } else {
            pageMargin
        }
        overlay(
            wideLayout,
            Modifier
                .align(if (wideLayout) Alignment.BottomStart else Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(
                    start = pageMargin + sidebarInset,
                    end = overlayEndPadding,
                    bottom = resolveHeroOverlayBottomPadding(colors.darkTheme, slides.size > 1, maxHeight),
                ),
        )
        if (slides.size > 1) {
            HeroPaginationDots(
                slides.size, activeIndex, colors.darkTheme, reducedMotion, onSelect,
                Modifier.align(Alignment.BottomCenter).padding(start = sidebarInset, bottom = 18.dp),
            )
        }
    }
}

@Composable
private fun PrefetchHeroArtwork(
    slides: List<HeroSlidePrefetchSpec>,
    activeIndex: Int,
    usage: IrisImageUsage,
    artworkSize: IntSize,
) {
    val context = LocalContext.current
    DisposableEffect(context, slides, activeIndex, usage, artworkSize) {
        val requests = IrisImagePrefetcher.prefetchHeroSlides(
            context, slides, activeIndex, usage, artworkSize.width, artworkSize.height, HeroLogoWidthPx,
        )
        onDispose { requests.forEach { it.dispose() } }
    }
}

@Composable
private fun HeroArtworkStage(
    slides: List<HeroSlideModel>,
    specs: List<HeroSlidePrefetchSpec>,
    activeIndex: Int,
    dragOffsetProvider: () -> Float,
    artworkSize: IntSize,
    usage: IrisImageUsage,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clipToBounds()) {
        Crossfade(
            targetState = activeIndex,
            animationSpec = tween(durationMillis = if (reducedMotion) 0 else HeroSlideTransitionMs),
            label = "heroSlideCrossfade",
        ) { idx ->
            val safeIndex = idx.coerceIn(0, slides.lastIndex)
            val slide = slides[safeIndex]
            HeroSlideImage(
                slide, specs[safeIndex], artworkSize, usage,
                Modifier.fillMaxSize()
                    .graphicsLayer { translationX = dragOffsetProvider() }
                    .irisSharedElement(slide.sharedKey),
            )
        }
        if (slides.size > 1 && artworkSize.width > 0) {
            val nextIndex = (activeIndex + 1) % slides.size
            val prevIndex = (activeIndex - 1).mod(slides.size)
            HeroDragNeighbor(
                slides[nextIndex], specs[nextIndex], artworkSize, usage, dragOffsetProvider,
                direction = if (nextIndex == prevIndex) 0 else 1,
            )
            if (prevIndex != nextIndex) {
                HeroDragNeighbor(slides[prevIndex], specs[prevIndex], artworkSize, usage, dragOffsetProvider, -1)
            }
        }
    }
}

@Composable
private fun HeroDragNeighbor(
    slide: HeroSlideModel,
    spec: HeroSlidePrefetchSpec,
    artworkSize: IntSize,
    usage: IrisImageUsage,
    dragOffsetProvider: () -> Float,
    direction: Int,
) {
    HeroSlideImage(
        slide, spec, artworkSize, usage,
        Modifier.fillMaxSize().clearAndSetSemantics {}.graphicsLayer {
            val offset = dragOffsetProvider()
            val step = if (offset < 0f) 1 else -1
            alpha = if (abs(offset) > 1f && (direction == 0 || direction == step)) 1f else 0f
            translationX = offset + artworkSize.width * step
        },
    )
}

@Composable
private fun HeroSlideImage(
    slide: HeroSlideModel,
    spec: HeroSlidePrefetchSpec,
    artworkSize: IntSize,
    usage: IrisImageUsage,
    modifier: Modifier,
) {
    HeroAmbientImage(
        imageUrl = spec.primaryUrl,
        fallbackUrl = spec.fallbackUrl,
        contentDescription = slide.title,
        modifier = modifier,
        forceAmbientContain = slide.useAmbientContain,
        posterCover = slide.needsPosterCover(IrisLiquidTheme.metrics.isLandscape),
        cropPortrait = !IrisLiquidTheme.metrics.isLandscape && !slide.posterUrl.isNullOrBlank(),
        fallbackSeed = "${slide.id}:${slide.title}",
        fallbackTitle = slide.title,
        imageUsage = usage,
        targetSize = artworkSize,
    )
}
