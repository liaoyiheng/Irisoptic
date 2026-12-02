package app.irisoptic.uitv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiMediaCard

private val CinemaCanvasBg = Color(0xFF07080DL)

@Composable
internal fun TvTmdbDetailScreen(
    state: IrisUiState,
    onSelectSeason: (Int) -> Unit,
    onOpenCard: (FfiMediaCard) -> Unit,
    onSearchQuery: (String) -> Unit,
    onOpenTmdbSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val detail = state.tmdbDetail
    val backdropSrc = detail?.backdropUrl?.takeIf(String::isNotBlank)
        ?: detail?.posterUrl?.takeIf(String::isNotBlank)
        ?: detail?.backdrops?.firstOrNull()?.fullUrl
    val primaryActionFocus = remember { FocusRequester() }
    val errorBackFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(detail?.itemId) {
        if (detail != null) {
            listState.scrollToItem(0)
            withFrameNanos { }
            runCatching { primaryActionFocus.requestFocus() }
        }
    }

    LaunchedEffect(state.tmdbDetailError) {
        if (state.tmdbDetailError != null && detail == null) {
            withFrameNanos { }
            runCatching { errorBackFocus.requestFocus() }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(CinemaCanvasBg)) {
        if (backdropSrc != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .align(Alignment.TopCenter),
            ) {
                IrisPosterImage(
                    url = backdropSrc,
                    contentDescription = null,
                    fallbackTone = CinemaCanvasBg,
                    fallbackTitle = "",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    CinemaCanvasBg.copy(alpha = 0.72f),
                                    CinemaCanvasBg,
                                ),
                            ),
                        ),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    CinemaCanvasBg.copy(alpha = 0.88f),
                                    CinemaCanvasBg.copy(alpha = 0.35f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
        }

        when {
            state.tmdbDetailLoading && detail == null -> TvTmdbDetailLoadingView(
                hasHistory = state.tmdbDetailHistory.isNotEmpty(),
                onBack = onBack,
            )
            state.tmdbDetailError != null && detail == null -> TvTmdbDetailErrorView(
                error = state.tmdbDetailError.orEmpty(),
                missingKey = state.tmdbMissingKey,
                backFocus = errorBackFocus,
                onOpenTmdbSettings = onOpenTmdbSettings,
                onBack = onBack,
            )
            detail != null -> {
                val episodes = state.tmdbSeasonDetail?.episodes.orEmpty()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 52.dp, end = 52.dp, top = 28.dp, bottom = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(26.dp),
                ) {
                    item(key = "tmdb-hero-${detail.itemId}", contentType = "tmdb_detail_hero") {
                        TvTmdbDetailHeroBlock(
                            detail = detail,
                            hasHistory = state.tmdbDetailHistory.isNotEmpty(),
                            primaryFocus = primaryActionFocus,
                            onSearchQuery = onSearchQuery,
                            onBack = onBack,
                        )
                    }

                    item(key = "tmdb-overview-${detail.itemId}", contentType = "tmdb_detail_overview") {
                        TvTmdbOverviewAndPlatforms(detail)
                    }

                    if (detail.mediaType == "tv" && detail.seasons.isNotEmpty()) {
                        item(key = "tmdb-seasons-${detail.itemId}", contentType = "tmdb_detail_seasons") {
                            TvTmdbSeasonsHeader(
                                detail = detail,
                                selectedSeasonNumber = state.selectedTmdbSeasonNumber,
                                seasonDetail = state.tmdbSeasonDetail,
                                seasonLoading = state.tmdbSeasonLoading,
                                onSelectSeason = onSelectSeason,
                                onSearchSeason = onSearchQuery,
                            )
                        }
                        if (!state.tmdbSeasonLoading && episodes.isNotEmpty()) {
                            items(
                                items = episodes,
                                key = { ep -> "ep:${detail.tmdbId}:${ep.seasonNumber}:${ep.episodeNumber}" },
                                contentType = { "tmdb_detail_episode" },
                            ) { ep ->
                                val epSearchQuery = if (ep.seasonNumber > 1) {
                                    "${detail.title} 第${ep.seasonNumber}季"
                                } else {
                                    detail.title
                                }
                                TvTmdbEpisodeCardRow(
                                    episode = ep,
                                    onSearchEpisode = { onSearchQuery(epSearchQuery) },
                                )
                            }
                        }
                    }

                    if (detail.cast.isNotEmpty() || detail.crew.isNotEmpty()) {
                        item(key = "tmdb-cast-${detail.itemId}", contentType = "tmdb_detail_cast") {
                            TvTmdbCastRow(cast = detail.cast, crew = detail.crew)
                        }
                    }

                    state.tmdbCollectionDetail?.takeIf { it.parts.isNotEmpty() }?.let { collection ->
                        item(key = "tmdb-collection-${collection.id}", contentType = "tmdb_detail_collection") {
                            TvTmdbCollectionSection(
                                collection = collection,
                                currentItemId = detail.itemId,
                                onOpenCard = onOpenCard,
                            )
                        }
                    }

                    item(key = "tmdb-archive-${detail.itemId}", contentType = "tmdb_detail_archive") {
                        TvTmdbArchiveSummaryCard(detail)
                    }

                    if (detail.recommendations.isNotEmpty()) {
                        item(key = "tmdb-recs-${detail.itemId}", contentType = "tmdb_detail_recs") {
                            TvTmdbRecommendationsSection(
                                recommendations = detail.recommendations,
                                onOpenCard = onOpenCard,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvTmdbDetailLoadingView(
    hasHistory: Boolean,
    onBack: () -> Unit,
) {
    val palette = IrisTheme.palette
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 3.dp, color = palette.cinemaAccent)
            Text("正在加载 TMDB 作品档案…", style = IrisTypography.sectionTitle, color = Color.White)
            IrisCinemaButton(
                onClick = onBack,
                variant = IrisCinemaButtonVariant.CinemaGlass,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, modifier = Modifier.size(18.dp))
                Text(if (hasHistory) "返回上一部" else "取消返回")
            }
        }
    }
}

@Composable
private fun TvTmdbDetailErrorView(
    error: String,
    missingKey: Boolean,
    backFocus: FocusRequester,
    onOpenTmdbSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(22.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("TMDB 作品详情加载失败", style = IrisTypography.sectionTitle.copy(fontSize = 24.sp), color = Color.White)
            Text(error, style = IrisTypography.body, color = Color.White.copy(alpha = 0.80f))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IrisCinemaButton(
                    onClick = onBack,
                    variant = IrisCinemaButtonVariant.PrimaryWhite,
                    modifier = Modifier.focusRequester(backFocus),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, modifier = Modifier.size(18.dp))
                    Text("返回", fontWeight = FontWeight.Bold)
                }
                if (missingKey) {
                    IrisCinemaButton(
                        onClick = onOpenTmdbSettings,
                        variant = IrisCinemaButtonVariant.CinemaGlass,
                    ) {
                        Icon(Icons.Rounded.Settings, null, modifier = Modifier.size(18.dp))
                        Text("前往配置 TMDB")
                    }
                }
            }
        }
    }
}
