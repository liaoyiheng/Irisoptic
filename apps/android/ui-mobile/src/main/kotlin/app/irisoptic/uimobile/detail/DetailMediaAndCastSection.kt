package app.irisoptic.uimobile.detail

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.buildIrisImageRequest
import app.irisoptic.designsystem.liquid.components.feedback.LiquidSkeletonBox
import app.irisoptic.designsystem.liquid.components.feedback.ProvideLiquidSkeletonPhase
import app.irisoptic.designsystem.liquid.components.media.PosterArtFallback
import app.irisoptic.designsystem.liquid.components.nav.LocalSidebarContentInsetDp
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.irisSharedElement
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import coil.compose.AsyncImage

@Composable
internal fun PersonAvatarCircle(
    name: String,
    avatarUrl: String?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var loadFailed by remember(avatarUrl) { mutableStateOf(false) }
    val bgColor = remember(name) { avatarAccentColor(name) }
    val initial = remember(name) { name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?" }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .drawBehind {
                drawRect(Brush.linearGradient(
                    listOf(bgColor.copy(alpha = 0.42f), bgColor.copy(alpha = 0.12f)),
                    start = Offset(this.size.width * 0.15f, 0f), end = Offset(this.size.width * 0.85f, this.size.height),
                ))
            },
        contentAlignment = Alignment.Center,
    ) {
        if (avatarUrl.isNullOrBlank() || loadFailed) {
            Text(
                text = initial,
                color = bgColor,
                fontSize = (size.value * 0.4f).sp,
                fontWeight = FontWeight.Bold,
            )
        } else {
            val request = remember(context, avatarUrl) {
                buildIrisImageRequest(context = context, url = avatarUrl, usage = IrisImageUsage.Avatar)
            }
            AsyncImage(
                model = request,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun DetailCastSection(
    ui: DetailUiModel,
    onOpenPerson: (DetailPersonItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ui.people.isEmpty() && !ui.loadingCast) return
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    val heading = if (ui.isAnime) "角色与主创" else "演职人员"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = heading,
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )

        if (ui.people.isEmpty()) {
            ProvideLiquidSkeletonPhase { CastSkeletons() }
            return
        }

        LazyRow(
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(ui.people, key = { it.sharedKey }, contentType = { "cast" }) { person ->
                CastMember(person, onOpenPerson)
            }
        }
    }
}

@Composable
private fun CastSkeletons() {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    LazyRow(
        userScrollEnabled = false,
        contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(6, key = { "cast-skeleton-$it" }, contentType = { "cast-skeleton" }) {
            Column(
                modifier = Modifier.width(106.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LiquidSkeletonBox(Modifier.size(86.dp), CircleShape)
                LiquidSkeletonBox(Modifier.width(58.dp).height(12.dp), RoundedCornerShape(4.dp))
            }
        }
    }
}

@Composable
private fun CastMember(person: DetailPersonItem, onOpenPerson: (DetailPersonItem) -> Unit) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = Modifier
            .width(106.dp)
            .tactilePress(
                scale = TactilePressScale.Card,
                role = Role.Button,
                onClick = { onOpenPerson(person) },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        PersonAvatarCircle(
            name = person.name,
            avatarUrl = person.avatarUrl,
            size = 86.dp,
            modifier = Modifier.irisSharedElement(person.sharedKey),
        )
        Text(
            text = person.name,
            color = colors.fg,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (person.role.isNotBlank()) {
            Text(
                text = person.role,
                color = colors.muted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DetailGallerySection(
    ui: DetailUiModel,
    onOpenLightbox: (DetailStillItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ui.stills.isEmpty() && !ui.loadingGallery) return
    val (videos, photos) = remember(ui.stills) { ui.stills.mediaRails() }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy((IrisLiquidTheme.metrics.viewportWidthDp * .04f).coerceIn(25.dp, 42.dp))) {
        if (videos.isNotEmpty()) MediaRail("预告片与相关视频", videos, ui.title, onOpenLightbox)
        if (photos.isNotEmpty() || ui.stills.isEmpty()) MediaRail("精选剧照与海报", photos, ui.title, onOpenLightbox)
    }
}

@Composable
private fun MediaRail(label: String, entries: List<DetailStillItem>, title: String, open: (DetailStillItem) -> Unit) {
    val colors = IrisLiquidTheme.colors
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = label,
            color = colors.fg,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            modifier = Modifier.padding(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        )

        if (entries.isEmpty()) {
            ProvideLiquidSkeletonPhase { GallerySkeletons() }
            return
        }

        LazyRow(
            contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(entries, key = { _, item -> item.id }) { _, still ->
                MediaTile(still, title) { open(still) }
            }
        }
    }
}

@Composable
private fun GallerySkeletons() {
    val metrics = IrisLiquidTheme.metrics
    val sidebarInset = LocalSidebarContentInsetDp.current
    LazyRow(
        userScrollEnabled = false,
        contentPadding = PaddingValues(start = metrics.pageMargin + sidebarInset, end = metrics.pageMargin),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(2, key = { "gallery-skeleton-$it" }, contentType = { "gallery-skeleton" }) {
            LiquidSkeletonBox(
                modifier = Modifier.width((metrics.viewportWidthDp * .55f).coerceIn(178.dp, 305.dp)).aspectRatio(16f / 9f),
                shape = RoundedCornerShape(14.dp),
            )
        }
    }
}

@Composable
private fun MediaTile(still: DetailStillItem, title: String, onClick: () -> Unit) {
    val width = (IrisLiquidTheme.metrics.viewportWidthDp * 0.55f).coerceIn(178.dp, 305.dp)
    Column {
        GalleryStill(still, title, onClick)
        if (still.isTrailer) Text(still.caption, color = IrisLiquidTheme.colors.fg, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(width).padding(top = 8.dp))
    }
}

@Composable
private fun GalleryStill(still: DetailStillItem, title: String, onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val context = LocalContext.current
    var failed by remember(still.imageUrl) { mutableStateOf(false) }
    val viewport = IrisLiquidTheme.metrics.viewportWidthDp
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .width(if (still.isPoster) (viewport * 0.28f).coerceIn(96.dp, 166.dp)
                else (viewport * 0.55f).coerceIn(178.dp, 305.dp))
            .aspectRatio(still.mediaAspect())
            .clip(shape)
            .background(Color(0xFF101114))
            .border(0.75.dp, colors.hairline, shape)
            .tactilePress(
                scale = TactilePressScale.Card,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        if (failed || still.imageUrl.isBlank()) {
            PosterArtFallback(still.id, still.caption.ifBlank { title }, Modifier.fillMaxSize())
        } else {
            val request = remember(context, still.imageUrl) {
                buildIrisImageRequest(context = context, url = still.imageUrl, usage = IrisImageUsage.StillCard, targetWidthPx = 780)
            }
            AsyncImage(
                model = request,
                contentDescription = still.caption.ifBlank { title },
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (still.isTrailer) {
            Icon(
                LiquidIcons.Play, "播放${still.caption}", tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(41.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(10.dp),
            )
            Text(
                still.videoType, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(Color(0xB309090D), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}
