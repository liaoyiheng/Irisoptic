package app.irisoptic.uimobile

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import uniffi.iris_ffi.FfiMediaCard

private val TmdbDetailAccent = Color(0xFF7AE2EC)

@Composable
fun MobileTmdbDetailScreen(
    state: IrisUiState,
    onBack: () -> Unit,
    onCloseAll: () -> Unit,
    onOpenSettings: () -> Unit,
    onSearchTitle: (String) -> Unit,
    onSelectSeason: (Int) -> Unit,
    onOpenTmdbCard: (FfiMediaCard) -> Unit,
    onToggleFavorite: (TmdbDetailState) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val palette = IrisTheme.palette
    val dark = palette == IrisDarkPalette
    val detail = state.tmdbDetail
    val tone = detail?.let { archivalToneColor(it.title.hashCode()) } ?: palette.accent
    val isFavorite = remember(detail?.itemId, state.favorites) {
        detail != null && state.favorites.any {
            it.mediaKey.siteKey == TMDB_SITE_KEY && it.mediaKey.itemId == detail.itemId
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
            .clickable(remember { MutableInteractionSource() }, null, onClick = {}),
    ) {
        IrisOpticBackdrop(darkMode = dark, accentTint = tone, modifier = Modifier.fillMaxSize())

        when {
            state.tmdbDetailLoading && detail == null -> TmdbDetailStatusScaffold(
                hasHistory = state.tmdbDetailHistory.isNotEmpty(),
                onBack = onBack,
                onCloseAll = onCloseAll,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingBlock("正在加载 TMDB 影片详情…")
                }
            }

            state.tmdbMissingKey && detail == null -> TmdbDetailStatusScaffold(
                hasHistory = state.tmdbDetailHistory.isNotEmpty(),
                onBack = onBack,
                onCloseAll = onCloseAll,
            ) {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    TmdbSetupGuideCard(onOpenSettings = onOpenSettings)
                }
            }

            state.tmdbDetailError != null && detail == null -> TmdbDetailStatusScaffold(
                hasHistory = state.tmdbDetailHistory.isNotEmpty(),
                onBack = onBack,
                onCloseAll = onCloseAll,
            ) {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    EmptyStateCard(
                        title = "TMDB 详情加载失败",
                        subtitle = state.tmdbDetailError.orEmpty(),
                        actionLabel = "返回",
                        onAction = onBack,
                    )
                }
            }

            detail != null -> {
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .navigationBarsPadding()
                        .padding(bottom = 36.dp),
                ) {
                    TmdbDetailHero(detail = detail, tone = tone)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        TmdbDetailPrimaryActions(
                            detail = detail,
                            isFavorite = isFavorite,
                            onSearchTitle = onSearchTitle,
                            onToggleFavorite = { onToggleFavorite(detail) },
                            onShowMessage = onShowMessage,
                        )
                        TmdbDetailOverviewSection(detail = detail)
                        TmdbSeasonsEpisodesSection(
                            detail = detail,
                            selectedSeasonNumber = state.selectedTmdbSeasonNumber,
                            seasonDetail = state.tmdbSeasonDetail,
                            seasonLoading = state.tmdbSeasonLoading,
                            onSelectSeason = onSelectSeason,
                            onSearchSeason = onSearchTitle,
                        )
                        TmdbCastCrewSection(detail = detail)
                        TmdbCollectionSection(
                            currentItemId = detail.itemId,
                            collection = state.tmdbCollectionDetail,
                            onOpenCard = onOpenTmdbCard,
                        )
                        TmdbBackdropGallerySection(backdrops = detail.backdrops)
                        TmdbArchiveGridSection(detail = detail)
                        TmdbRecommendationsSection(
                            recommendations = detail.recommendations,
                            onOpenCard = onOpenTmdbCard,
                        )
                    }
                }
                TmdbDetailTopBar(
                    hasHistory = state.tmdbDetailHistory.isNotEmpty(),
                    isFavorite = isFavorite,
                    showFavorite = true,
                    onBack = onBack,
                    onCloseAll = onCloseAll,
                    onToggleFavorite = { onToggleFavorite(detail) },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
private fun TmdbDetailStatusScaffold(
    hasHistory: Boolean,
    onBack: () -> Unit,
    onCloseAll: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TmdbDetailTopBar(
            hasHistory = hasHistory,
            isFavorite = false,
            showFavorite = false,
            onBack = onBack,
            onCloseAll = onCloseAll,
            onToggleFavorite = {},
        )
        content()
    }
}

@Composable
private fun TmdbDetailTopBar(
    hasHistory: Boolean,
    isFavorite: Boolean,
    showFavorite: Boolean,
    onBack: () -> Unit,
    onCloseAll: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val backInteractions = remember { MutableInteractionSource() }
    val closeInteractions = remember { MutableInteractionSource() }
    val favInteractions = remember { MutableInteractionSource() }
    Row(
        modifier = modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .height(40.dp)
                .defaultMinSize(minWidth = 40.dp)
                .pressScale(backInteractions, pressedScale = 0.95f)
                .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                .clickable(backInteractions, null, role = Role.Button, onClick = onBack)
                .padding(horizontal = if (hasHistory) 12.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White, modifier = Modifier.size(18.dp))
            if (hasHistory) {
                Text("上一部", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hasHistory) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .pressScale(closeInteractions, pressedScale = 0.95f)
                        .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        .clickable(closeInteractions, null, role = Role.Button, onClick = onCloseAll),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "关闭详情", tint = Color.White, modifier = Modifier.size(17.dp))
                }
            }
            if (showFavorite) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .pressScale(favInteractions, pressedScale = 0.95f)
                        .irisGlass(IrisGlassVariant.Cinema, CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        .clickable(favInteractions, null, role = Role.Button, onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isFavorite) "移出片单" else "加入片单",
                        tint = if (isFavorite) TmdbDetailAccent else Color.White,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TmdbDetailHero(detail: TmdbDetailState, tone: Color) {
    val palette = IrisTheme.palette
    val dark = palette == IrisDarkPalette
    val backdropSrc = detail.backdropUrl?.takeIf { it.isNotBlank() } ?: detail.posterUrl
    val posterShape = RoundedCornerShape(12.dp)

    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clipToBounds()
                .background(palette.bg),
        ) {
            IrisPosterImage(
                url = backdropSrc,
                contentDescription = detail.title,
                fallbackTone = tone,
                fallbackTitle = detail.title,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to Color(0x88080A10),
                        0.35f to Color(0x18080A10),
                        0.72f to Color(0xA6080A10),
                        1f to palette.bg,
                    ),
                ),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-24).dp)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IrisPosterImage(
                url = detail.posterUrl,
                contentDescription = detail.title,
                fallbackTone = tone,
                fallbackTitle = detail.title,
                modifier = Modifier
                    .size(width = 96.dp, height = 144.dp)
                    .shadow(16.dp, posterShape)
                    .clip(posterShape)
                    .border(1.dp, Color.White.copy(alpha = 0.24f), posterShape),
            )
            Column(
                modifier = Modifier.weight(1f).padding(bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val logoUrl = detail.logoUrl?.trim()?.takeIf { it.isNotEmpty() }
                if (logoUrl != null) {
                    IrisPosterImage(
                        url = logoUrl,
                        contentDescription = detail.title,
                        fallbackTone = Color.Transparent,
                        fallbackTitle = detail.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(0.85f).height(52.dp),
                    )
                    Text(
                        text = detail.title,
                        color = palette.tx2,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        text = detail.title,
                        color = palette.tx,
                        fontSize = 22.sp,
                        lineHeight = 27.sp,
                        letterSpacing = (-0.025).em,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = if (dark) LocalTextStyle.current.copy(
                            shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 6f),
                        ) else LocalTextStyle.current,
                    )
                }

                detail.tagline?.trim()?.takeIf { it.isNotEmpty() }?.let { tagline ->
                    Text(
                        text = tagline,
                        color = palette.tx2,
                        fontSize = 12.sp,
                        fontStyle = FontStyle.Italic,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (detail.voteAverage > 0.0) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Star, null, tint = TmdbDetailAccent, modifier = Modifier.size(14.dp))
                            Text(
                                text = formatTmdbRating(detail.voteAverage),
                                color = TmdbDetailAccent,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                style = LocalTextStyle.current.merge(TabularNums),
                            )
                        }
                        Text(
                            text = formatTmdbVoteCount(detail.voteCount),
                            color = palette.tx3,
                            fontSize = 11.5.sp,
                            style = LocalTextStyle.current.merge(TabularNums),
                        )
                    }
                    detail.certification?.trim()?.takeIf { it.isNotEmpty() }?.let { cert ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = palette.fill,
                            border = BorderStroke(1.dp, palette.line2),
                        ) {
                            Text(
                                text = cert,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.tx2,
                            )
                        }
                    }
                }

                val meta = listOfNotNull(
                    detail.year?.trim()?.takeIf { it.isNotEmpty() },
                    detail.runtimeMinutes?.takeIf { it > 0 }?.let { "${it}分钟" },
                    if (detail.mediaType == "tv" && (detail.numberOfSeasons > 0 || detail.numberOfEpisodes > 0)) {
                        listOfNotNull(
                            detail.numberOfSeasons.takeIf { it > 0 }?.let { "${it}季" },
                            detail.numberOfEpisodes.takeIf { it > 0 }?.let { "${it}集" },
                        ).joinToString(" · ")
                    } else null,
                    detail.status.trim().takeIf { it.isNotEmpty() },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        color = palette.tx2,
                        fontSize = 11.5.sp,
                        style = LocalTextStyle.current.merge(TabularNums),
                    )
                }
            }
        }

        if (detail.genres.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).offset(y = (-12).dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                detail.genres.forEach { genre ->
                    Surface(
                        shape = CircleShape,
                        color = palette.bgElev,
                        border = BorderStroke(1.dp, palette.line),
                    ) {
                        Text(
                            text = genre,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            color = palette.tx2,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TmdbDetailPrimaryActions(
    detail: TmdbDetailState,
    isFavorite: Boolean,
    onSearchTitle: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val context = LocalContext.current
    val trailerUrl = detail.videos.firstOrNull { it.url.isNotBlank() }?.url
    val hasDifferentOriginalTitle = detail.originalTitle.isNotBlank() &&
        !detail.originalTitle.trim().equals(detail.title.trim(), ignoreCase = true)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MobilePrimaryButton(
            onClick = { onSearchTitle(detail.title) },
            modifier = Modifier.fillMaxWidth().height(46.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp), tint = LocalContentColor.current)
            Spacer(Modifier.width(8.dp))
            Text("全站搜索片源", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LocalContentColor.current)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasDifferentOriginalTitle) {
                IrisCinemaButton(
                    onClick = { onSearchTitle(detail.originalTitle) },
                    variant = IrisCinemaButtonVariant.SurfaceGlass,
                    tvFocusRing = false,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(14.dp), tint = palette.tx)
                    Text("搜原名", style = IrisTypography.caption, color = palette.tx)
                }
            }
            IrisCinemaButton(
                onClick = onToggleFavorite,
                variant = IrisCinemaButtonVariant.SurfaceGlass,
                tvFocusRing = false,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (isFavorite) palette.accent else palette.tx,
                )
                Text(
                    text = if (isFavorite) "已收藏" else "收藏",
                    style = IrisTypography.caption,
                    color = if (isFavorite) palette.accent else palette.tx,
                )
            }
            if (!trailerUrl.isNullOrBlank()) {
                IrisCinemaButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trailerUrl)))
                        }.onFailure {
                            onShowMessage("无法打开预告片链接")
                        }
                    },
                    variant = IrisCinemaButtonVariant.SurfaceGlass,
                    tvFocusRing = false,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp), tint = palette.tx)
                    Text("预告片", style = IrisTypography.caption, color = palette.tx)
                }
            }
        }
    }
}
