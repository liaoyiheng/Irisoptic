package app.irisoptic.designsystem.liquid.components.media

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.designsystem.liquid.theme.LiquidWindowSizeClass
import coil.compose.AsyncImage
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import kotlin.math.roundToInt

/**
 * Aspect presets matching the mobile/tablet prototype (`discover.css`):
 * - [Portrait]: 2:3 vertical poster (`126.dp` compact / `164.dp` tablet)
 * - [LandscapeStill]: 16:9 widescreen still or collection card (`232.dp` compact / `288.dp` tablet)
 * - [LiveLandscape]: 16:9 live room card with live indicator & viewer badge (`232.dp` compact / `288.dp` tablet)
 */
enum class PosterAspect(val aspectRatio: Float) {
    Portrait(2f / 3f),
    LandscapeStill(16f / 9f),
    LiveLandscape(16f / 9f),
    ;

    fun defaultWidth(viewportWidthDp: Dp): Dp {
        val wide = viewportWidthDp >= 760.dp
        return when (this) {
            Portrait -> when {
                wide -> (viewportWidthDp * .15f).coerceIn(138.dp, 174.dp)
                viewportWidthDp >= 500.dp -> (viewportWidthDp * .24f).coerceIn(136.dp, 162.dp)
                else -> (viewportWidthDp * .32f).coerceIn(110.dp, 136.dp)
            }
            LandscapeStill -> if (wide) (viewportWidthDp * .26f).coerceIn(234.dp, 320.dp)
                else (viewportWidthDp * 0.63f).coerceIn(214.dp, 270.dp)
            LiveLandscape -> if (wide) (viewportWidthDp * .26f).coerceIn(234.dp, 320.dp) else 232.dp
        }
    }

    fun defaultWidth(sizeClass: LiquidWindowSizeClass): Dp = when (this) {
        Portrait -> when (sizeClass) {
            LiquidWindowSizeClass.Compact -> 126.dp
            LiquidWindowSizeClass.Medium,
            LiquidWindowSizeClass.Expanded,
            -> 164.dp
        }

        LandscapeStill,
        LiveLandscape,
        -> when (sizeClass) {
            LiquidWindowSizeClass.Compact -> 232.dp
            LiquidWindowSizeClass.Medium,
            LiquidWindowSizeClass.Expanded,
            -> 288.dp
        }
    }
}

@Immutable
data class PosterCardModel(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val aspect: PosterAspect = PosterAspect.Portrait,
    val rating: String? = null,
    val badge: String? = null,
    val rank: Int? = null,
    val progress: Float? = null,
    val viewerCount: String? = null,
    val isLive: Boolean = false,
    val sharedKey: String = "poster-$id",
    val logoUrl: String? = null,
)

private val LiveDotColor = Color(0xFFFF453A)
private val BadgeScrimColor = Color(0xAD101116)
private val BadgeBorderColor = Color(0x29FFFFFF)
private val PosterRatingSegmentRegex = Regex("""^[★⭐]\s*\d+(?:\.\d+)?$""")

internal fun deduplicatePosterSubtitle(
    rating: String?,
    subtitle: String?,
    stripRating: Boolean = false,
): String? {
    val score = rating?.trim()?.trimStart('★', '⭐')?.trim().orEmpty()
    if (stripRating) {
        val segments = subtitle.orEmpty().split('·', '•').map(String::trim)
            .filter { it.isNotBlank() && (score.isEmpty() || it != score) && !PosterRatingSegmentRegex.matches(it) }
        return segments.joinToString(" · ").ifBlank { null }
    }
    if (score.isEmpty()) return subtitle?.trim()?.ifBlank { null }
    val segments = subtitle.orEmpty().split('·', '•').map(String::trim)
        .filter { it.isNotBlank() && it != score && !PosterRatingSegmentRegex.matches(it) }
    return (segments + "★ $score").joinToString(" · ")
}

/**
 * Unified poster / widescreen still / live room card supporting shared-element flight,
 * tactile press scale, procedural art fallback, ranking, rating, live status, and progress bar.
 */
@Composable
fun PosterCard(
    item: PosterCardModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
) = PosterCard(item, onClick, modifier, width, imageUsage = null)

@Composable
fun PosterCard(
    item: PosterCardModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    imageUsage: IrisImageUsage? = null,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val defaultWidth = item.aspect.defaultWidth(metrics.viewportWidthDp)
    val resolvedWidth = width?.takeIf { it.value.isFinite() } ?: defaultWidth
    val usage = imageUsage ?: when (item.aspect) {
        PosterAspect.Portrait -> IrisImageUsage.PosterCard
        PosterAspect.LandscapeStill -> IrisImageUsage.LandscapeCard
        PosterAspect.LiveLandscape -> IrisImageUsage.LiveCover
    }
    val widthPx = with(LocalDensity.current) { resolvedWidth.roundToPx() }
    val artworkSize = IntSize(widthPx, (widthPx / item.aspect.aspectRatio).roundToInt())
    val cardShape = remember(metrics.cardCornerRadius) { RoundedCornerShape(metrics.cardCornerRadius) }

    Column(
        modifier = modifier
            .width(resolvedWidth)
            .tactilePress(scale = TactilePressScale.Card, onClick = onClick),
    ) {
        PosterArtworkFrame(
            item = item,
            cardShape = cardShape,
            imageUsage = usage,
            artworkSize = artworkSize,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(item.aspect.aspectRatio, matchHeightConstraintsFirst = false)
                .irisSharedElement(item.sharedKey),
        )
        if (item.aspect != PosterAspect.LandscapeStill) {
            Spacer(modifier = Modifier.height(7.dp))
            CardCaption(item, colors.fg, colors.muted)
        }
    }
}

@Composable
private fun PosterArtworkFrame(
    item: PosterCardModel,
    cardShape: RoundedCornerShape,
    imageUsage: IrisImageUsage,
    artworkSize: IntSize,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val resolvedUrl = item.imageUrl?.trim()?.takeIf { it.isNotEmpty() }
    var imageFailed by remember(resolvedUrl, imageUsage, artworkSize) { mutableStateOf(false) }
    val showFallbackTitle = resolvedUrl == null || imageFailed

    Box(
        modifier = modifier
            .clip(cardShape)
            .background(FallbackBaseColor)
            .border(width = 1.dp, color = colors.hairline, shape = cardShape),
    ) {
        PosterArtFallback(
            seed = "${item.id}:${item.title}",
            title = item.title,
            showTitle = showFallbackTitle && item.aspect != PosterAspect.LandscapeStill,
            modifier = Modifier.fillMaxSize(),
        )
        if (resolvedUrl != null && !imageFailed) {
            val request = remember(resolvedUrl, context, imageUsage, artworkSize) {
                buildIrisImageRequest(
                    context, resolvedUrl, imageUsage, artworkSize.width, targetHeightPx = artworkSize.height,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = { imageFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (item.aspect != PosterAspect.Portrait || item.progress != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(if (item.aspect == PosterAspect.LandscapeStill) 0.76f else 0.45f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xB8000000)),
                        ),
                    ),
            )
        }
        PosterCardOverlays(item = item)
    }
}

@Composable
private fun PosterCardOverlays(item: PosterCardModel) {
    val accent = IrisLiquidTheme.colors.accent
    Box(modifier = Modifier.fillMaxSize()) {
        if (item.isLive) {
            LiveStatusBadge(
                viewerCount = item.viewerCount,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            )
        } else if (!item.badge.isNullOrBlank()) {
            FrostedChipBadge(
                text = item.badge,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            )
        }

        if (item.aspect == PosterAspect.LandscapeStill) {
            LandscapeWordmark(
                item = item,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
            )
        }
        val progress = item.progress
        if (progress != null) {
            val clamped = progress.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.24f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .background(accent),
                )
            }
        }
    }
}

@Composable
private fun LiveStatusBadge(
    viewerCount: String?,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(percent = 50)
    Row(
        modifier = modifier
            .clip(pillShape)
            .background(BadgeScrimColor)
            .border(width = 0.75.dp, color = BadgeBorderColor, shape = pillShape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(LiveDotColor),
        )
        Text(
            text = if (viewerCount.isNullOrBlank()) "LIVE" else viewerCount,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun FrostedChipBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(percent = 50)
    Box(
        modifier = modifier
            .clip(pillShape)
            .background(BadgeScrimColor)
            .border(width = 0.75.dp, color = BadgeBorderColor, shape = pillShape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun LandscapeWordmark(item: PosterCardModel, modifier: Modifier = Modifier) {
    val cleanLogoUrl = item.logoUrl?.trim()?.takeIf { it.isNotEmpty() }
    var logoFailed by remember(cleanLogoUrl) { mutableStateOf(false) }
    val subtitle = remember(item.rating, item.subtitle) {
        deduplicatePosterSubtitle(item.rating, item.subtitle, stripRating = true)
    }
    val titleSize = (IrisLiquidTheme.metrics.viewportWidthDp.value * 0.0225f).coerceIn(15.2f, 19.2f).sp

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (cleanLogoUrl != null && !logoFailed) {
            val context = LocalContext.current
            val request = remember(cleanLogoUrl, context) {
                buildIrisImageRequest(context, cleanLogoUrl, IrisImageUsage.Logo, 420)
            }
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                onError = { logoFailed = true },
                modifier = Modifier
                    .fillMaxWidth(0.70f)
                    .heightIn(max = 42.dp),
            )
        } else {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = titleSize,
                fontWeight = FontWeight.SemiBold,
                lineHeight = titleSize * 1.18f,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.83f),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CardCaption(item: PosterCardModel, fg: Color, muted: Color, modifier: Modifier = Modifier) {
    val subtitle = remember(item.rating, item.subtitle, item.aspect) {
        deduplicatePosterSubtitle(
            rating = item.rating,
            subtitle = item.subtitle,
            stripRating = item.aspect == PosterAspect.LandscapeStill,
        )
    }
    Row(modifier, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        val rank = item.rank
        if (rank != null && rank in 1..10 && item.aspect == PosterAspect.Portrait) {
            Text(rank.toString(), color = fg, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        }
        PosterCaption(item.title, subtitle, fg, muted, item.aspect == PosterAspect.LandscapeStill)
    }
}

@Composable
private fun PosterCaption(
    title: String,
    subtitle: String?,
    titleColor: Color,
    subtitleColor: Color,
    landscape: Boolean,
) {
    val titleSize = if (landscape) {
        (IrisLiquidTheme.metrics.viewportWidthDp.value * 0.0225f).coerceIn(15.2f, 19.2f).sp
    } else 14.sp
    Column(
        modifier = Modifier.padding(horizontal = if (landscape) 0.dp else 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            color = titleColor,
            fontSize = titleSize,
            fontWeight = FontWeight.SemiBold,
            lineHeight = if (landscape) titleSize * 1.18f else 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = subtitleColor,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
