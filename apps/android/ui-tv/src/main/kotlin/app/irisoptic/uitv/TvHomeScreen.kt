package app.irisoptic.uitv

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisHistoryThumbStore
import app.irisoptic.designsystem.IrisMotionTokens
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiMediaCard
import uniffi.iris_ffi.FfiWatchHistoryRecord

private data class TmdbShelfSpec(
    val key: String,
    val title: String,
    val subtitle: String,
    val items: List<FfiMediaCard>,
)

@Composable
internal fun TvHomeScreen(
    state: IrisUiState,
    onRefreshTmdbHome: () -> Unit,
    onOpenTmdbDetail: (FfiMediaCard) -> Unit,
    onSearchFromTmdb: (String) -> Unit,
    onOpenTmdbSettings: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
    onOpenCatalog: () -> Unit,
    showSourceDrawer: Boolean,
    onArtworkChange: (Pair<String?, String>?) -> Unit,
    onResumeHistory: (FfiWatchHistoryRecord) -> Unit,
) {
    val feed = state.tmdbHomeFeed
    val heroCandidates = remember(feed) {
        when {
            feed.hero.isNotEmpty() -> feed.hero
            feed.trending.isNotEmpty() -> feed.trending.take(5)
            feed.nowPlaying.isNotEmpty() -> feed.nowPlaying.take(5)
            else -> emptyList()
        }
    }
    var selectedHeroIndex by rememberSaveable { mutableIntStateOf(0) }
    val heroCard = heroCandidates.getOrNull(selectedHeroIndex.coerceIn(0, (heroCandidates.size - 1).coerceAtLeast(0)))
        ?: heroCandidates.firstOrNull()

    var focusedArtwork by remember { mutableStateOf<Pair<String?, String>?>(null) }
    val defaultHeroArtwork = heroCard?.let {
        (it.backdropUrl?.takeIf(String::isNotBlank) ?: it.posterUrl) to it.title
    }
    LaunchedEffect(focusedArtwork, defaultHeroArtwork) {
        onArtworkChange(focusedArtwork ?: defaultHeroArtwork)
    }

    val shelves = remember(feed) {
        listOf(
            TmdbShelfSpec("trending", "本周热门趋势", "TMDB 全球本周热度榜单", feed.trending),
            TmdbShelfSpec("now_playing", "院线热映", "当前院线正在热映电影", feed.nowPlaying),
            TmdbShelfSpec("on_the_air", "热播剧集", "近期热播与更新中剧集", feed.onTheAir),
            TmdbShelfSpec("top_rated", "口碑高分", "影迷高分经典佳作", feed.topRated),
            TmdbShelfSpec("upcoming", "即将上映", "近期即将登陆院线新片", feed.upcoming),
        ).filter { it.items.isNotEmpty() }
    }

    val primaryHeroFocus = remember { FocusRequester() }
    LaunchedEffect(showSourceDrawer) {
        if (!showSourceDrawer && focusedArtwork == null) {
            runCatching { primaryHeroFocus.requestFocus() }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .tvStageReveal("home", 6.dp),
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 44.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        item(key = "home-hero", contentType = "tv_home_hero") {
            when {
                state.tmdbMissingKey -> TvHomeMissingKeyCard(
                    primaryFocus = primaryHeroFocus,
                    onOpenSettings = onOpenTmdbSettings,
                    onOpenSourceDrawer = onOpenSourceDrawer,
                )
                state.homeRecommendMode == IrisUiState.HOME_MODE_OFF -> TvHomeRecommendOffCard(
                    primaryFocus = primaryHeroFocus,
                    onOpenCatalog = onOpenCatalog,
                    onOpenSettings = onOpenTmdbSettings,
                )
                heroCard != null -> TvTmdbHeroSection(
                    heroCard = heroCard,
                    heroCandidates = heroCandidates,
                    selectedHeroIndex = selectedHeroIndex,
                    primaryFocus = primaryHeroFocus,
                    onSelectHeroIndex = { idx ->
                        selectedHeroIndex = idx
                        val chosen = heroCandidates.getOrNull(idx)
                        focusedArtwork = chosen?.let {
                            (it.backdropUrl?.takeIf(String::isNotBlank) ?: it.posterUrl) to it.title
                        }
                    },
                    onOpenDetail = { onOpenTmdbDetail(heroCard) },
                    onSearchTitle = { onSearchFromTmdb(heroCard.title) },
                    onRefresh = onRefreshTmdbHome,
                    refreshing = state.tmdbHomeLoading,
                )
                state.tmdbHomeLoading -> TvTmdbHomeLoadingHero()
                state.tmdbHomeError != null -> TvTmdbHomeErrorCard(
                    error = state.tmdbHomeError.orEmpty(),
                    primaryFocus = primaryHeroFocus,
                    onRetry = onRefreshTmdbHome,
                    onOpenSettings = onOpenTmdbSettings,
                )
                else -> TvTmdbHomeEmptyCard(
                    primaryFocus = primaryHeroFocus,
                    onRefresh = onRefreshTmdbHome,
                    onOpenCatalog = onOpenCatalog,
                )
            }
        }

        if (state.watchHistory.isNotEmpty()) {
            item(key = "home-continue", contentType = "tv_home_continue") {
                val context = LocalContext.current
                TvHomeContinueRow(
                    state = state,
                    onResumeHistory = onResumeHistory,
                    onFocusRecord = { record ->
                        val preferred = IrisHistoryThumbStore.resolvePreferredArtworkUrl(
                            context = context,
                            siteKey = record.mediaKey.siteKey,
                            itemId = record.mediaKey.itemId,
                            fallbackPosterUrl = record.posterUrl,
                        )
                        focusedArtwork = preferred to record.title
                    },
                )
            }
        }

        if (!state.tmdbMissingKey && state.homeRecommendMode == IrisUiState.HOME_MODE_TMDB) {
            items(
                items = shelves,
                key = { it.key },
                contentType = { "tv_tmdb_shelf" },
            ) { shelf ->
                TvTmdbShelfRow(
                    shelf = shelf,
                    onOpenDetail = onOpenTmdbDetail,
                    onFocusCard = { card ->
                        val art = card.backdropUrl?.takeIf(String::isNotBlank) ?: card.posterUrl
                        focusedArtwork = art to card.title
                    },
                )
            }
        }
    }
}

@Composable
private fun TvHomeMissingKeyCard(
    primaryFocus: FocusRequester,
    onOpenSettings: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
) {
    val palette = IrisTheme.palette
    Column(
        modifier = Modifier
            .widthIn(max = 780.dp)
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(22.dp))
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "配置 TMDB 影库以开启放映室",
            style = IrisTypography.tvHero.copy(fontSize = 34.sp, lineHeight = 40.sp),
            color = Color.White,
        )
        Text(
            text = "请先在「偏好设置 -> TMDB 影库配置」填写 TMDB API Key（v3 Key 或 v4 Read Access Token）。配置完成后即可浏览本周趋势、院线热映、演职员表与分季分集详情。",
            style = IrisTypography.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
            color = Color.White.copy(alpha = 0.80f),
        )
        Row(
            modifier = Modifier.padding(top = 4.dp).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IrisCinemaButton(
                onClick = onOpenSettings,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                modifier = Modifier.focusRequester(primaryFocus).height(48.dp),
                contentPadding = PaddingValues(horizontal = 26.dp),
            ) {
                Icon(Icons.Rounded.Settings, null, modifier = Modifier.size(19.dp))
                Text("前往设置配置 TMDB", fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
            }
            IrisCinemaButton(
                onClick = onOpenSourceDrawer,
                variant = IrisCinemaButtonVariant.CinemaGlass,
                modifier = Modifier.height(48.dp),
                contentPadding = PaddingValues(horizontal = 22.dp),
            ) {
                Icon(Icons.Rounded.Tune, null, tint = palette.cinemaAccent, modifier = Modifier.size(18.dp))
                Text("多仓与站源管理", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TvHomeRecommendOffCard(
    primaryFocus: FocusRequester,
    onOpenCatalog: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(22.dp))
            .padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "首页 TMDB 放映室已关闭",
            style = IrisTypography.tvHero.copy(fontSize = 32.sp, lineHeight = 38.sp),
            color = Color.White,
        )
        Text(
            text = "您可在设置中重新开启 TMDB 放映室，或直接前往 TMDB 影库按类型/地区/年代筛选发现作品。",
            style = IrisTypography.body.copy(fontSize = 15.5.sp),
            color = Color.White.copy(alpha = 0.78f),
        )
        Row(
            modifier = Modifier.padding(top = 4.dp).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IrisCinemaButton(
                onClick = onOpenCatalog,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                modifier = Modifier.focusRequester(primaryFocus).height(48.dp),
            ) {
                Text("浏览 TMDB 影库", fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
            }
            IrisCinemaButton(
                onClick = onOpenSettings,
                variant = IrisCinemaButtonVariant.CinemaGlass,
                modifier = Modifier.height(48.dp),
            ) {
                Text("打开设置", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TvTmdbHeroSection(
    heroCard: FfiMediaCard,
    heroCandidates: List<FfiMediaCard>,
    selectedHeroIndex: Int,
    primaryFocus: FocusRequester,
    onSelectHeroIndex: (Int) -> Unit,
    onOpenDetail: () -> Unit,
    onSearchTitle: () -> Unit,
    onRefresh: () -> Unit,
    refreshing: Boolean,
) {
    val palette = IrisTheme.palette
    val metadata = remember(heroCard) {
        listOfNotNull(
            heroCard.year?.takeIf(String::isNotBlank),
            heroCard.remarks?.takeIf(String::isNotBlank),
            "TMDB 精选推荐",
        ).distinct().joinToString(" · ")
    }
    Column(
        modifier = Modifier
            .widthIn(max = 820.dp)
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier.tvStageReveal(
                identity = heroCard.mediaKey.itemId,
                distance = 10.dp,
                initialAlpha = 0.35f,
                duration = IrisMotionTokens.durMediumMs,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = heroCard.title,
                color = Color.White,
                style = IrisTypography.tvHero.copy(
                    fontSize = 54.sp,
                    lineHeight = 58.sp,
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.55f),
                        offset = Offset(0f, 6f),
                        blurRadius = 24f,
                    ),
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (metadata.isNotBlank()) {
                Text(
                    text = metadata,
                    style = IrisTypography.label.copy(fontSize = 16.sp).tabularNums(),
                    color = palette.cinemaAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            heroCard.synopsis?.takeIf(String::isNotBlank)?.let { synopsis ->
                Text(
                    text = synopsis,
                    modifier = Modifier.widthIn(max = 660.dp),
                    color = Color.White.copy(alpha = 0.80f),
                    style = IrisTypography.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier.padding(top = 6.dp).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IrisCinemaButton(
                onClick = onOpenDetail,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                modifier = Modifier.focusRequester(primaryFocus).height(50.dp),
                contentPadding = PaddingValues(horizontal = 28.dp),
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(20.dp))
                Text("查看作品详情", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            IrisCinemaButton(
                onClick = onSearchTitle,
                variant = IrisCinemaButtonVariant.CinemaGlass,
                modifier = Modifier.height(50.dp),
                contentPadding = PaddingValues(horizontal = 24.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.cinemaAccent, modifier = Modifier.size(19.dp))
                Text("全站检索", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
            }
            IrisCinemaButton(
                onClick = onRefresh,
                variant = IrisCinemaButtonVariant.CircleGlass,
                enabled = !refreshing,
                modifier = Modifier.size(50.dp),
            ) {
                if (refreshing) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新 TMDB 榜单", modifier = Modifier.size(20.dp))
                }
            }
        }

        if (heroCandidates.size > 1) {
            Row(
                modifier = Modifier.padding(top = 4.dp).focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                heroCandidates.take(5).forEachIndexed { idx, candidate ->
                    TvFocusChip(
                        text = candidate.title,
                        selected = idx == selectedHeroIndex,
                        onClick = { onSelectHeroIndex(idx) },
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TvTmdbHomeLoadingHero() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(20.dp))
            .padding(28.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp, color = IrisTheme.palette.cinemaAccent)
        Text("正在从 TMDB 加载本周热榜与院线大片…", style = IrisTypography.body.copy(fontSize = 16.sp), color = Color.White)
    }
}

@Composable
private fun TvTmdbHomeErrorCard(
    error: String,
    primaryFocus: FocusRequester,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(20.dp))
            .padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("TMDB 首页榜单加载失败", style = IrisTypography.sectionTitle.copy(fontSize = 22.sp), color = Color.White)
        Text(error, style = IrisTypography.body, color = Color.White.copy(alpha = 0.78f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IrisCinemaButton(
                onClick = onRetry,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                modifier = Modifier.focusRequester(primaryFocus),
            ) {
                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                Text("重新加载", fontWeight = FontWeight.Bold)
            }
            IrisCinemaButton(
                onClick = onOpenSettings,
                variant = IrisCinemaButtonVariant.CinemaGlass,
            ) {
                Icon(Icons.Rounded.Settings, null, modifier = Modifier.size(18.dp))
                Text("检查 TMDB 配置")
            }
        }
    }
}

@Composable
private fun TvTmdbHomeEmptyCard(
    primaryFocus: FocusRequester,
    onRefresh: () -> Unit,
    onOpenCatalog: () -> Unit,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(20.dp))
            .padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("暂无 TMDB 推荐数据", style = IrisTypography.sectionTitle.copy(fontSize = 22.sp), color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IrisCinemaButton(
                onClick = onRefresh,
                variant = IrisCinemaButtonVariant.PrimaryWhite,
                modifier = Modifier.focusRequester(primaryFocus),
            ) {
                Text("刷新榜单", fontWeight = FontWeight.Bold)
            }
            IrisCinemaButton(
                onClick = onOpenCatalog,
                variant = IrisCinemaButtonVariant.CinemaGlass,
            ) {
                Text("前往 TMDB 影库")
            }
        }
    }
}

@Composable
private fun TvHomeContinueRow(
    state: IrisUiState,
    onResumeHistory: (FfiWatchHistoryRecord) -> Unit,
    onFocusRecord: (FfiWatchHistoryRecord) -> Unit,
) {
    val context = LocalContext.current
    val thumbRevision = IrisHistoryThumbStore.thumbRevision
    val siteNames = remember(state.activeSites) {
        state.activeSites.associate { it.key to it.name.ifBlank { it.key } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "继续观看",
                style = IrisTypography.sectionTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                color = Color.White,
            )
            Text(
                text = "方向键预览 · 确认键直接续播",
                style = IrisTypography.caption.copy(fontSize = 13.5.sp),
                color = Color.White.copy(alpha = 0.65f),
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = if (maxWidth >= 1200.dp) 340.dp else 280.dp
            LazyRow(
                modifier = Modifier.fillMaxWidth().focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
            ) {
                items(
                    items = state.watchHistory,
                    key = { "continue:${it.mediaKey.siteKey}:${it.mediaKey.itemId}" },
                    contentType = { "tv_continue_thumb" },
                ) { record ->
                    val remaining = tvRemainingDurationLabel(record)
                    val siteLabel = siteNames[record.mediaKey.siteKey]
                    val badge = record.episodeName.takeIf(String::isNotBlank) ?: siteLabel
                    val artworkUrl = remember(
                        context,
                        record.mediaKey.siteKey,
                        record.mediaKey.itemId,
                        record.posterUrl,
                        thumbRevision,
                    ) {
                        IrisHistoryThumbStore.resolvePreferredArtworkUrl(
                            context = context,
                            siteKey = record.mediaKey.siteKey,
                            itemId = record.mediaKey.itemId,
                            fallbackPosterUrl = record.posterUrl,
                        )
                    }
                    TvCinemaThumbnail(
                        title = record.title,
                        posterUrl = artworkUrl,
                        badge = badge,
                        subtitle = remaining,
                        progress = tvWatchProgress(record),
                        selected = false,
                        cardWidth = cardWidth,
                        onFocused = { onFocusRecord(record) },
                        onClick = { onResumeHistory(record) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvTmdbShelfRow(
    shelf: TmdbShelfSpec,
    onOpenDetail: (FfiMediaCard) -> Unit,
    onFocusCard: (FfiMediaCard) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = shelf.title,
                    style = IrisTypography.sectionTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    text = shelf.subtitle,
                    style = IrisTypography.caption.copy(fontSize = 13.5.sp),
                    color = Color.White.copy(alpha = 0.62f),
                )
            }
            Text(
                text = "${shelf.items.size} 部",
                style = IrisTypography.caption.copy(fontSize = 13.5.sp).tabularNums(),
                color = Color.White.copy(alpha = 0.58f),
            )
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { idx, card -> "${shelf.key}:${card.mediaKey.itemId}:$idx" },
                contentType = { _, _ -> "tv_tmdb_poster" },
            ) { _, card ->
                TvPosterCard(
                    title = card.title,
                    posterUrl = card.posterUrl,
                    badge = tvCatalogCardBadge(card),
                    subtitle = tvCatalogCardMetadata(card),
                    cardWidth = 156.dp,
                    onFocused = { onFocusCard(card) },
                    onClick = { onOpenDetail(card) },
                )
            }
        }
    }
}
