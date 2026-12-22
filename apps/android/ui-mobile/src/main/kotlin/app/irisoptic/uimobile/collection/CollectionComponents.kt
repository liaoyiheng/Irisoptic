package app.irisoptic.uimobile.collection

import androidx.compose.ui.draw.clipToBounds
import app.irisoptic.designsystem.liquid.motion.heroReadabilityBrush
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.media.HeroAmbientImage
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.HeroFeatherMask
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

internal fun resolveCollectionIndexTileHeight(
    viewportWidthDp: Dp,
    isWideLayout: Boolean,
    isHeroTile: Boolean,
): Dp = when {
    isWideLayout && isHeroTile -> (viewportWidthDp * 0.36f).coerceIn(224.dp, 410.dp)
    isWideLayout -> (viewportWidthDp * 0.20f).coerceIn(148.dp, 254.dp)
    isHeroTile -> (viewportWidthDp * 0.48f).coerceIn(180.dp, 380.dp)
    else -> (viewportWidthDp * 0.27f).coerceIn(126.dp, 220.dp)
}

internal fun resolveCollectionHeroHeight(viewportHeightDp: Dp): Dp =
    (viewportHeightDp * 0.46f).coerceIn(220.dp, 480.dp)

internal fun resolveCollectionRailCardWidth(viewportWidthDp: Dp, isWideLayout: Boolean): Dp =
    if (isWideLayout) (viewportWidthDp * 0.17f).coerceIn(142.dp, 183.dp)
    else (viewportWidthDp * 0.31f).coerceIn(110.dp, 146.dp)

@Composable
internal fun CollectionIndexCard(
    summary: CollectionSummaryUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val shape = RoundedCornerShape(if (IrisLiquidTheme.metrics.isWideLayout) 20.dp else 18.dp)
    val imageUrl = summary.backdropUrl ?: summary.posterUrl
    val hasImage = !imageUrl.isNullOrBlank()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .irisSharedElement(summary.sharedKey)
            .clip(shape)
            .background(if (hasImage) Color(0xFF15151B) else colors.grouped)
            .border(1.dp, if (hasImage) Color.White.copy(alpha = 0.15f) else colors.hairline, shape)
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick),
    ) {
        PosterArtFallback(
            seed = "collection-idx:${summary.id}:${summary.title}",
            title = summary.title,
            showTitle = false,
            modifier = Modifier.fillMaxSize(),
        )
        if (hasImage) {
            val usage = if (!summary.backdropUrl.isNullOrBlank()) {
                IrisImageUsage.LandscapeCard
            } else {
                IrisImageUsage.PosterCard
            }
            val request = remember(imageUrl, usage, context) {
                buildIrisImageRequest(context = context, url = imageUrl!!, usage = usage)
            }
            AsyncImage(
                model = request,
                contentDescription = summary.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.48f to Color(0x52000000),
                            1f to Color(0xDB090A0E),
                        ),
                    ),
            )
        }

        CollectionIndexCaption(summary = summary, hasImage = hasImage)
    }
}

@Composable
private fun BoxScope.CollectionIndexCaption(summary: CollectionSummaryUi, hasImage: Boolean) {
    val contentColor = if (hasImage) Color.White else IrisLiquidTheme.colors.fg
    Row(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .padding(horizontal = if (IrisLiquidTheme.metrics.isWideLayout) 16.dp else 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val countLabel = if (summary.itemCount > 0) "${summary.itemCount} 部电影" else "电影系列"
            Text(
                text = countLabel,
                color = contentColor.copy(alpha = 0.80f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = summary.title,
                color = contentColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(27.dp)
                .clip(CircleShape)
                .background(contentColor.copy(alpha = 0.17f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = LiquidIcons.ChevronRight,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
internal fun CollectionHeroHeader(
    detail: CollectionDetailUi,
    sharedKey: String,
    heroHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val primaryHeroUrl = detail.heroBackdropUrl ?: detail.heroImageUrl
    val fallbackHeroUrl = detail.heroPosterUrl ?: detail.posterUrl

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heroHeight).background(colors.bg).clipToBounds(),
    ) {
        HeroAmbientImage(
            imageUrl = primaryHeroUrl,
            fallbackUrl = fallbackHeroUrl,
            contentDescription = detail.title,
            fallbackSeed = "collection-hero:${detail.id}:${detail.title}",
            fallbackTitle = detail.title,
            modifier = Modifier
                .fillMaxSize()
                .irisSharedElement(sharedKey),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(heroReadabilityBrush(colors.darkTheme, colors.bg)),
        )

        HeroFeatherMask(
            bgColor = colors.bg,
            modifier = Modifier.fillMaxSize(),
        )

    }
}

@Composable
internal fun CollectionTitle(detail: CollectionDetailUi) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val badgeText = if (detail.members.isNotEmpty()) {
            "电影系列 · ${detail.members.size} 部"
        } else {
            "电影系列"
        }
        Text(
            text = badgeText,
            color = colors.fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = detail.title,
            color = colors.fg,
            fontSize = (metrics.viewportWidthDp.value * 0.08f).coerceIn(32f, 56f).sp,
            fontWeight = FontWeight.Bold,
            lineHeight = (metrics.viewportWidthDp.value * 0.09f).coerceIn(36f, 63f).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.originalTitle.isNullOrBlank()) {
            Text(
                text = detail.originalTitle,
                color = colors.muted,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun CollectionChronologyRail(
    members: List<CollectionMemberUi>,
    onOpenMember: (CollectionMemberUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    if (members.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "发行顺序",
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )
        LazyRow(
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(metrics.cardGap),
        ) {
            items(items = members, key = { "rail-${it.kind}-${it.id}-${it.title}" }, contentType = { "rail" }) { member ->
                CollectionRailCard(
                    member = member,
                    onClick = { if (member.isNavigable) onOpenMember(member) },
                )
            }
        }
    }
}

@Composable
private fun CollectionRailCard(
    member: CollectionMemberUi,
    onClick: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val width = resolveCollectionRailCardWidth(metrics.viewportWidthDp, metrics.isWideLayout)
    val press = if (!member.isNavigable) Modifier else
        Modifier.tactilePress(scale = TactilePressScale.Card, role = Role.Button, onClick = onClick)
    Column(Modifier.width(width).then(press), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        CollectionRailArtwork(member)
        Text(member.title, color = colors.fg, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val meta = listOfNotNull(member.year?.toString(), member.ratingText?.let { "★ $it" }).joinToString(" · ")
        if (meta.isNotEmpty()) Text(meta, color = colors.muted, fontSize = 12.sp)
        if (!member.isNavigable) Text("仅列入合集", color = colors.muted, fontSize = 12.sp)
        member.overview?.let {
            Text(it, color = colors.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun CollectionAboutSection(
    overview: String?,
    modifier: Modifier = Modifier,
) {
    if (overview.isNullOrBlank()) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "合集简介",
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
        )
        Text(overview, color = colors.muted, fontSize = 14.5.sp, lineHeight = 22.sp)
    }
}

@Composable
private fun CollectionRailArtwork(member: CollectionMemberUi) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .irisSharedElement(member.sharedKey)
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.grouped)
            .border(1.dp, colors.hairline, RoundedCornerShape(10.dp)),
    ) {
        PosterArtFallback(
            seed = "col-rail:${member.id}:${member.title}",
            title = member.title,
            showTitle = member.posterUrl.isNullOrBlank(),
            modifier = Modifier.fillMaxSize(),
        )
        if (!member.posterUrl.isNullOrBlank()) {
            val request = remember(member.posterUrl, context) {
                buildIrisImageRequest(
                    context = context,
                    url = member.posterUrl,
                    usage = IrisImageUsage.PosterCard,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = member.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
