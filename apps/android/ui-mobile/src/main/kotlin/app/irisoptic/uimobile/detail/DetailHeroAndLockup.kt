package app.irisoptic.uimobile.detail

import app.irisoptic.designsystem.liquid.motion.heroReadabilityBrush
import app.irisoptic.designsystem.liquid.theme.detailTitleSize
import androidx.compose.ui.unit.em
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.irisoptic.designsystem.liquid.components.media.heroCarouselHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.media.HeroAmbientImage
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.media.PosterAspect
import app.irisoptic.designsystem.liquid.components.media.shouldUseAmbientFrame
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.motion.HeroFeatherMask
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.shouldUseLandscapeBackdrop
import app.irisoptic.designsystem.sizeTmdbUrl
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import kotlin.math.roundToInt

internal val DetailHeroTextShadow = Shadow(
    color = Color(0xCC000000),
    blurRadius = 12f,
)


internal fun shouldShowDetailQuickCast(
    sidePosterActive: Boolean,
    viewportWidthDp: Float,
    isCompactHeightLandscape: Boolean,
    hasPeople: Boolean,
): Boolean {
    if (!hasPeople || isCompactHeightLandscape) return false
    return if (sidePosterActive) viewportWidthDp >= 1100f else viewportWidthDp >= 760f
}

@Composable
internal fun DetailHeroSection(
    ui: DetailUiModel,
    sharedKey: String,
    heroHeight: Dp,
    onOpenVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onResumePlay: (DetailContinueRecord) -> Unit,
    onOpenPerson: (DetailPersonItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val isWide = metrics.isWideLayout || metrics.isCompactHeightLandscape
    val landscapeArt = shouldUseLandscapeBackdrop(metrics.viewportWidthDp, metrics.viewportHeightDp)
    val sidePoster = ui.posterUrl?.takeIf { metrics.isWideLayout &&
        (ui.backdropUrl == null || ui.backdropUrl.substringAfterLast('/') == it.substringAfterLast('/')) }

    val heroUsage = if (landscapeArt) IrisImageUsage.HeroLandscape else IrisImageUsage.HeroPortrait
    val heroImageUrl = if (landscapeArt) ui.backdropUrl ?: ui.posterUrl else ui.posterUrl ?: ui.backdropUrl
    val heroFallbackUrl = if (landscapeArt) ui.posterUrl else ui.backdropUrl
    val placeholderKey = rememberHeroPlaceholder(ui.seedPosterUrl, ui.seedBackdropUrl)
    val wideLight = isWide && !colors.darkTheme
    val bottomPad = detailHeroBottomPad(heroHeight, colors.darkTheme, isWide)
    val hasQuickCast = shouldShowDetailQuickCast(
        sidePosterActive = sidePoster != null,
        viewportWidthDp = metrics.viewportWidthDp.value,
        isCompactHeightLandscape = metrics.isCompactHeightLandscape,
        hasPeople = ui.people.isNotEmpty(),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heroHeight)
            .background(colors.bg).clipToBounds(),
    ) {
        if (sidePoster != null) DetailPosterAtmosphere(sidePoster)
        else DetailHeroBackdrop(
            imageUrl = heroImageUrl,
            fallbackUrl = heroFallbackUrl,
            placeholderKey = placeholderKey,
            usage = heroUsage,
            title = ui.title,
            sharedKey = sharedKey,
            modifier = Modifier.fillMaxSize(),
        )

        DetailHeroReadabilityScrim(
            darkTheme = colors.darkTheme,
            isWide = isWide,
            modifier = Modifier.fillMaxSize(),
        )

        if (wideLight) WideDetailDissolve(bottomPad, colors.bg)
        else HeroFeatherMask(bgColor = colors.bg, modifier = Modifier.fillMaxSize())

        DetailHeroForeground(
            ui = ui,
            heroHeight = heroHeight,
            sidePoster = sidePoster,
            bottomPad = bottomPad,
            hasQuickCast = hasQuickCast,
            onOpenVersion = onOpenVersion,
            onToggleFavorite = onToggleFavorite,
            onResumePlay = onResumePlay,
            onOpenPerson = onOpenPerson,
        )
    }
}

@Composable
private fun BoxScope.DetailHeroForeground(
    ui: DetailUiModel,
    heroHeight: Dp,
    sidePoster: String?,
    bottomPad: Dp,
    hasQuickCast: Boolean,
    onOpenVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onResumePlay: (DetailContinueRecord) -> Unit,
    onOpenPerson: (DetailPersonItem) -> Unit,
) {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val rightClearance = if (sidePoster != null) {
        metrics.pageMargin + (metrics.viewportWidthDp * 0.28f).coerceAtMost(310.dp)
    } else {
        metrics.pageMargin
    }
    if (sidePoster != null) {
        DetailFloatingPoster(
            url = sidePoster,
            heroHeight = heroHeight,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 65.dp, end = metrics.pageMargin),
        )
    }
    Row(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = metrics.pageMargin + sidebarInset, end = rightClearance, top = 64.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        DetailLockupColumn(
            ui = ui,
            onOpenVersion = onOpenVersion,
            onToggleFavorite = onToggleFavorite,
            onResumePlay = onResumePlay,
            modifier = Modifier.weight(1f),
        )
        if (hasQuickCast && sidePoster == null) {
            DetailQuickCastColumn(
                people = remember(ui.people) { ui.people.take(3) },
                onOpenPerson = onOpenPerson,
            )
        }
    }
    if (hasQuickCast && sidePoster != null) {
        DetailQuickCastColumn(
            people = remember(ui.people) { ui.people.take(3) },
            onOpenPerson = onOpenPerson,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = metrics.pageMargin, bottom = bottomPad),
        )
    }
}

@Composable
private fun DetailHeroReadabilityScrim(
    darkTheme: Boolean,
    isWide: Boolean,
    modifier: Modifier = Modifier,
) {
    val bg = IrisLiquidTheme.colors.bg
    val scrim = remember(darkTheme, bg, isWide) {
        if (isWide && !darkTheme) wideDetailScrim() else heroReadabilityBrush(darkTheme, bg)
    }
    Box(modifier = modifier.background(scrim)) {
        if (isWide) {
            val sideBrush = remember {
                Brush.horizontalGradient(
                    0.0f to Color(0x8A000000),
                    0.46f to Color(0x2E000000),
                    0.76f to Color.Transparent,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(sideBrush),
            )
        }
    }
}

@Composable
private fun rememberHeroPlaceholder(poster: String?, backdrop: String?): MemoryCache.Key? {
    val context = LocalContext.current
    val density = LocalDensity.current
    val viewportWidth = IrisLiquidTheme.metrics.viewportWidthDp
    return remember(context, poster, backdrop, density, viewportWidth) {
        fun cardKey(url: String?, aspect: PosterAspect, usage: IrisImageUsage): MemoryCache.Key? {
            val width = with(density) { aspect.defaultWidth(viewportWidth).roundToPx() }
            return detailPlaceholderKey(url, usage, width, (width / aspect.aspectRatio).roundToInt())
                ?.let { MemoryCache.Key(it) }
        }

        val portrait = cardKey(poster ?: backdrop, PosterAspect.Portrait, IrisImageUsage.PosterCard)
        val landscape = cardKey(backdrop, PosterAspect.LandscapeStill, IrisImageUsage.LandscapeCard)
        // Landscape shelves pass the same source URL in both route fields.
        val candidates = if (poster == backdrop) listOfNotNull(landscape, portrait) else listOfNotNull(portrait, landscape)
        if (candidates.isEmpty()) return@remember null
        val cache = context.imageLoader.memoryCache
        val row = detailPlaceholderKey(poster, IrisImageUsage.PosterCard, 500)?.let { MemoryCache.Key(it) }
        candidates.firstOrNull { cache?.get(it) != null }
            ?: row?.takeIf { cache?.get(it) != null }
            ?: candidates.first()
    }
}

@Composable
private fun DetailHeroBackdrop(
    imageUrl: String?,
    fallbackUrl: String?,
    placeholderKey: MemoryCache.Key?,
    usage: IrisImageUsage,
    title: String,
    sharedKey: String,
    modifier: Modifier = Modifier,
) {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier) {
        // Constraints are available on the first composition, even in a split pane.
        val targetWidthPx = detailHeroTargetWidth(
            if (constraints.hasBoundedWidth) constraints.maxWidth else 0, config.screenWidthDp, density.density,
        )
        val targetHeightPx = constraints.maxHeight.takeIf { constraints.hasBoundedHeight && it > 0 }
            ?: with(density) { heroCarouselHeight(config.screenWidthDp.dp, config.screenHeightDp.dp).roundToPx() }
        DetailHeroArtwork(imageUrl, fallbackUrl, placeholderKey, usage, title, sharedKey, IntSize(targetWidthPx, targetHeightPx))
    }
}

@Composable
private fun DetailHeroArtwork(
    imageUrl: String?,
    fallbackUrl: String?,
    placeholderKey: MemoryCache.Key?,
    usage: IrisImageUsage,
    title: String,
    sharedKey: String,
    size: IntSize,
) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().irisSharedElement(sharedKey)) {
        val resolvedUrl = remember(imageUrl, usage, size) { sizeTmdbUrl(imageUrl, usage, size.width) }
        var loadFailed by remember(resolvedUrl, size) { mutableStateOf(false) }
        var useAmbient by remember(resolvedUrl, size) { mutableStateOf(false) }
        if (resolvedUrl.isNullOrBlank() || loadFailed) {
            PosterArtFallback(seed = sharedKey, title = title, showTitle = false, modifier = Modifier.fillMaxSize())
        } else if (useAmbient) {
            HeroAmbientImage(
                imageUrl = resolvedUrl,
                fallbackUrl = fallbackUrl,
                contentDescription = title,
                forceAmbientContain = true,
                fallbackSeed = sharedKey,
                fallbackTitle = title,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val request = remember(context, resolvedUrl, usage, size, placeholderKey) {
                buildIrisImageRequest(
                    context = context,
                    url = resolvedUrl,
                    usage = usage,
                    targetWidthPx = size.width,
                    targetHeightPx = size.height,
                    placeholderMemoryCacheKey = placeholderKey,
                    crossfade = placeholderKey == null,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onSuccess = { success ->
                    val w = success.result.drawable.intrinsicWidth
                    val h = success.result.drawable.intrinsicHeight
                    useAmbient = shouldUseAmbientFrame(w.toFloat() / h, size.width.toFloat() / size.height)
                },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun DetailLockupColumn(
    ui: DetailUiModel,
    onOpenVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onResumePlay: (DetailContinueRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = IrisLiquidTheme.metrics
    val wideLight = !IrisLiquidTheme.colors.darkTheme && (metrics.isWideLayout || metrics.isCompactHeightLandscape)
    Column(
        modifier = modifier.verticalScroll(rememberScrollState(), reverseScrolling = true)
            .padding(bottom = if (wideLight) 10.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (ui.badges.isNotEmpty()) {
            DetailBadges(ui.badges)
        }

        DetailTitleOrLogo(ui)

        if (!ui.originalTitle.isNullOrBlank()) {
            Text(
                text = ui.originalTitle,
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 13.5.sp,
                    shadow = DetailHeroTextShadow,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        DetailLockupMeta(ui)
        DetailLead(ui)
        DetailLockupActions(ui, onOpenVersion, onToggleFavorite, onResumePlay)
    }
}

@Composable
private fun DetailTitleOrLogo(ui: DetailUiModel) {
    var logoLoaded by remember(ui.logoUrl) { mutableStateOf(false) }
    Box(contentAlignment = Alignment.CenterStart) {
        if (!ui.logoUrl.isNullOrBlank()) {
            val context = LocalContext.current
            val logoRequest = remember(context, ui.logoUrl) {
                buildIrisImageRequest(context = context, url = ui.logoUrl, usage = IrisImageUsage.Logo)
            }
            AsyncImage(
                model = logoRequest,
                contentDescription = ui.title.takeIf { logoLoaded },
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                onLoading = { logoLoaded = false },
                onSuccess = { logoLoaded = true },
                onError = { logoLoaded = false },
                modifier = Modifier
                    .widthIn(max = 340.dp)
                    .heightIn(max = 120.dp),
            )
        }
        if (!logoLoaded) {
            Text(
                text = ui.title,
                style = TextStyle(
                    color = Color.White,
            fontSize = detailTitleSize(IrisLiquidTheme.metrics.viewportWidthDp),
                    fontWeight = FontWeight.Bold,
            lineHeight = 1.04.em,
            letterSpacing = (-0.04).em,
                    shadow = DetailHeroTextShadow,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DetailLockupMeta(ui: DetailUiModel) {
    val hasMeta = ui.certification != null || ui.metaItems.isNotEmpty() || ui.ratingText != null || ui.rank != null
    if (hasMeta) {
        DetailMetaRow(ui = ui)
    } else if (ui.loadingCore) {
        ProvideLiquidSkeletonPhase {
            LiquidSkeletonBox(
                modifier = Modifier.width(164.dp).height(16.dp),
                shape = RoundedCornerShape(8.dp),
            )
        }
    }
}

@Composable
private fun DetailLockupActions(
    ui: DetailUiModel,
    onOpenVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onResumePlay: (DetailContinueRecord) -> Unit,
) {
    if (ui.loadingCore && ui.title == "作品详情" && ui.continueRecord == null) {
        ProvideLiquidSkeletonPhase {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidSkeletonBox(
                    modifier = Modifier.width(120.dp).height(50.dp),
                    shape = RoundedCornerShape(percent = 50),
                )
                LiquidSkeletonBox(
                    modifier = Modifier.width(96.dp).height(50.dp),
                    shape = RoundedCornerShape(percent = 50),
                )
            }
        }
    } else {
        DetailActionBar(
            ui = ui,
            onOpenVersion = onOpenVersion,
            onToggleFavorite = onToggleFavorite,
            onResumePlay = onResumePlay,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailBadges(badges: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        badges.forEach { badge ->
            Text(
                text = badge,
                color = Color.White.copy(alpha = 0.96f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color.Black.copy(alpha = 0.44f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(percent = 50))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
