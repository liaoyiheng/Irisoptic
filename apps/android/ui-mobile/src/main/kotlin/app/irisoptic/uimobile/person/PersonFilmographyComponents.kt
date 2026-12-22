package app.irisoptic.uimobile.person

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.uimobile.detail.LightboxPrefetchEffect
import app.irisoptic.uimobile.detail.rememberLightboxRequest
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
internal fun PersonPhotosRail(
    photos: List<String>,
    onOpenPhoto: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (photos.size < 2) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val listState = rememberLazyListState()
    LazyListPrefetchAheadEffect(
        listState, photos.size, prefetchCount = 3, resolveUrl = { photos.getOrNull(it) },
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "人物写真",
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(items = photos, key = { _, url -> url }, contentType = { _, _ -> "photo" }) { index, url ->
                PhotoThumbnail(url, index, onOpenPhoto)
            }
        }
    }
}

@Composable
internal fun PersonPhotoLightbox(
    photos: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit,
) {
    if (photos.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, photos.lastIndex)) { photos.size }
    val scope = rememberCoroutineScope()
    val metrics = IrisLiquidTheme.metrics
    val dialogWidth = (metrics.viewportWidthDp * 0.90f).coerceIn(300.dp, 720.dp)
    LightboxPrefetchEffect(photos, pagerState.currentPage, radius = 1)
    fun moveTo(page: Int) {
        scope.launch { pagerState.animateScrollToPage(page) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LiquidGlassSurface(
            adaptiveDarkOnLight = true,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .width(dialogWidth)
                .heightIn(min = 380.dp)
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xEB0B0C10)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PersonLightboxHeader(pagerState.currentPage + 1, photos.size, onDismiss)
                PersonLightboxStage(
                    photos = photos,
                    pagerState = pagerState,
                    onMove = ::moveTo,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PersonLightboxHeader(currentPage: Int, count: Int, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$currentPage / $count",
            color = Color.White.copy(alpha = 0.84f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        DarkFrostedHudSurface(
            shape = CircleShape,
            modifier = Modifier
                .size(38.dp)
                .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onDismiss)
                .semantics { contentDescription = "关闭写真预览" },
        ) {
            Icon(LiquidIcons.Close, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(18.dp))
        }
    }
}

@Composable
private fun PersonLightboxStage(
    photos: List<String>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    onMove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(Color.White.copy(alpha = 0.05f)),
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            key = { photos[it] },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val request = rememberLightboxRequest(photos[page], IrisImageUsage.PosterCard, 500)
            AsyncImage(
                model = request,
                contentDescription = "写真预览 ${page + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            )
        }
        if (photos.size > 1) {
            LightboxNavButton(
                icon = LiquidIcons.Back,
                label = "上一张",
                enabled = pagerState.currentPage > 0,
                onClick = { onMove(pagerState.currentPage - 1) },
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp),
            )
            LightboxNavButton(
                icon = LiquidIcons.ChevronRight,
                label = "下一张",
                enabled = pagerState.currentPage < photos.lastIndex,
                onClick = { onMove(pagerState.currentPage + 1) },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp),
            )
        }
    }
}

@Composable
private fun LightboxNavButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DarkFrostedHudSurface(
        shape = CircleShape,
        modifier = modifier
            .size(42.dp)
            .alpha(if (enabled) 1f else 0.34f)
            .tactilePress(enabled = enabled, scale = TactilePressScale.Icon, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.align(Alignment.Center).size(18.dp),
        )
    }
}

@Composable
internal fun PersonFilmographyControls(
    totalFiltered: Int,
    mediaFilter: PersonMediaFilter,
    onMediaFilterChange: (PersonMediaFilter) -> Unit,
    roleFilter: PersonRoleFilter,
    onRoleFilterChange: (PersonRoleFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val mediaItems = PersonMediaFilter.entries
    val roleItems = PersonRoleFilter.entries

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "完整履历",
                color = colors.fg,
                fontSize = metrics.sectionTitleSize,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "共 $totalFiltered 部作品",
                color = colors.muted,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.grouped, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }

        LiquidSegmentedControl(
            items = mediaItems.map { it.label },
            selectedIndex = mediaItems.indexOf(mediaFilter),
            onSelect = { index -> onMediaFilterChange(mediaItems[index]) },
            compactLabels = true,
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )

        FilterChipBar(
            items = roleItems.map { role ->
                FilterChipItem(id = role.id, label = role.label, selected = role == roleFilter)
            },
            onSelect = { chip ->
                roleItems.firstOrNull { it.id == chip.id }?.let(onRoleFilterChange)
            },
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin, top = 4.dp, bottom = 4.dp),
        )
    }
}

@Composable
internal fun PersonCreditRowCard(
    credit: PersonCreditUi,
    onOpenDetail: () -> Unit,
    onOpenSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.ctrlBg, shape)
            .border(1.dp, colors.hairline, shape)
            .tactilePress(
                scale = TactilePressScale.Card,
                role = Role.Button,
                onClick = if (credit.isInCatalog) onOpenDetail else onOpenSources,
            )
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CreditArtwork(credit)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = credit.title,
                color = colors.fg,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                credit.roleLabel,
                credit.ratingText?.let { "★ $it" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = colors.muted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        CreditAction(credit.isInCatalog, onOpenSources)
    }
}

@Composable
private fun CreditAction(inCatalog: Boolean, onOpenSources: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    if (!inCatalog) {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minHeight = 32.dp)
                .tactilePress(role = Role.Button, onClick = onOpenSources),
        ) {
            Text(
                text = "找片源",
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    } else {
        Icon(
            imageVector = LiquidIcons.ChevronRight,
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun CreditArtwork(credit: PersonCreditUi) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .width(48.dp)
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.grouped),
    ) {
        PosterArtFallback(
            seed = "credit:${credit.id}:${credit.title}",
            title = credit.title,
            showTitle = credit.posterUrl.isNullOrBlank(),
            modifier = Modifier.fillMaxSize(),
        )
        if (!credit.posterUrl.isNullOrBlank()) {
            val request = remember(credit.posterUrl, context) {
                buildIrisImageRequest(context = context, url = credit.posterUrl, usage = IrisImageUsage.PosterCard)
            }
            AsyncImage(
                model = request,
                contentDescription = credit.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun PhotoThumbnail(url: String, index: Int, onOpenPhoto: (Int) -> Unit) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    val shape = RoundedCornerShape(14.dp)
    val request = remember(url, context) {
        buildIrisImageRequest(context = context, url = url, usage = IrisImageUsage.PosterCard, targetWidthPx = 500)
    }
    AsyncImage(
        model = request,
        contentDescription = "写真 ${index + 1}",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .width(108.dp)
            .aspectRatio(2f / 3f)
            .clip(shape)
            .background(colors.grouped)
            .border(1.dp, colors.hairline, shape)
            .tactilePress(scale = TactilePressScale.Card, role = Role.Button) {
                onOpenPhoto(index)
            },
    )
}
