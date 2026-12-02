package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisPosterImage
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.TmdbDetailState
import app.irisoptic.featurestate.TmdbEpisodeUi
import app.irisoptic.featurestate.TmdbSeasonDetailState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import uniffi.iris_ffi.FfiMediaCard

@Composable
internal fun TvTmdbSeasonsHeader(
    detail: TmdbDetailState,
    selectedSeasonNumber: Int?,
    seasonDetail: TmdbSeasonDetailState?,
    seasonLoading: Boolean,
    onSelectSeason: (Int) -> Unit,
    onSearchSeason: (String) -> Unit,
) {
    val selectedSummary = detail.seasons.firstOrNull { it.seasonNumber == selectedSeasonNumber }
        ?: detail.seasons.firstOrNull()
    val seasonNum = selectedSummary?.seasonNumber ?: 1
    val seasonSearchQuery = if (seasonNum > 0) "${detail.title} 第${seasonNum}季" else detail.title

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "分季与分集",
                    style = IrisTypography.sectionTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                val seasonMeta = listOfNotNull(
                    selectedSummary?.name?.takeIf(String::isNotBlank),
                    selectedSummary?.airDate?.takeIf(String::isNotBlank)?.let { "首播 $it" },
                    selectedSummary?.episodeCount?.takeIf { it > 0 }?.let { "共 $it 集" },
                ).joinToString(" · ")
                if (seasonMeta.isNotEmpty()) {
                    Text(
                        text = seasonMeta,
                        style = IrisTypography.caption.copy(fontSize = 13.5.sp).tabularNums(),
                        color = Color.White.copy(alpha = 0.68f),
                    )
                }
            }
            IrisCinemaButton(
                onClick = { onSearchSeason(seasonSearchQuery) },
                variant = IrisCinemaButtonVariant.CinemaGlass,
                modifier = Modifier.height(42.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("搜本季片源", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth().focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
        ) {
            items(detail.seasons, key = { "season:${it.seasonNumber}" }) { season ->
                val label = season.name.ifBlank {
                    if (season.seasonNumber == 0) "特别篇" else "第 ${season.seasonNumber} 季"
                }
                TvFocusChip(
                    text = label,
                    selected = season.seasonNumber == selectedSummary?.seasonNumber,
                    trailingText = if (season.episodeCount > 0) "${season.episodeCount}集" else null,
                    onClick = { onSelectSeason(season.seasonNumber) },
                )
            }
        }

        val seasonOverview = seasonDetail?.overview?.takeIf(String::isNotBlank)
            ?: selectedSummary?.overview?.takeIf(String::isNotBlank)
        if (!seasonOverview.isNullOrBlank()) {
            Text(
                text = seasonOverview,
                style = IrisTypography.body.copy(fontSize = 14.5.sp, lineHeight = 22.sp),
                color = Color.White.copy(alpha = 0.78f),
            )
        }

        if (seasonLoading) {
            Row(
                modifier = Modifier.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = IrisTheme.palette.cinemaAccent)
                Text("正在加载本季分集详情…", style = IrisTypography.body, color = Color.White.copy(alpha = 0.75f))
            }
        }
    }
}

@Composable
internal fun TvTmdbEpisodeCardRow(
    episode: TmdbEpisodeUi,
    onSearchEpisode: () -> Unit,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(16.dp)
    val epLabel = "E${episode.episodeNumber.toString().padStart(2, '0')}"
    val epTitle = if (episode.name.isNotBlank()) "$epLabel · ${episode.name}" else "第 ${episode.episodeNumber} 集"
    val meta = buildList {
        episode.runtimeMinutes?.takeIf { it > 0 }?.let { add("${it}分钟") }
        episode.airDate?.takeIf(String::isNotBlank)?.let(::add)
        if (episode.voteAverage > 0.0) add("★ ${String.format(Locale.US, "%.1f", episode.voteAverage)}")
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactions, hoverScale = 1.015f, focusScale = 1.015f, pressedScale = 0.99f)
            .irisPrismFocusRing(focused = focused, shape = shape)
            .irisGlass(IrisGlassVariant.Cinema, shape)
            .clip(shape)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onSearchEpisode)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .width(220.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(tvArchivalToneColor(epTitle.hashCode())),
        ) {
            IrisPosterImage(
                url = episode.stillUrl,
                contentDescription = epTitle,
                fallbackTone = tvArchivalToneColor(epTitle.hashCode()),
                fallbackTitle = epLabel,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = epTitle,
                    modifier = Modifier.weight(1f),
                    style = IrisTypography.label.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = if (focused) palette.cinemaAccent else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = IrisTypography.caption.copy(fontSize = 13.5.sp).tabularNums(),
                        color = palette.cinemaAccent,
                    )
                }
            }
            Text(
                text = episode.overview.trim().ifEmpty { "暂无本集剧情简介。" },
                style = IrisTypography.body.copy(fontSize = 14.5.sp, lineHeight = 22.sp),
                color = Color.White.copy(alpha = 0.82f),
            )
            if (episode.directors.isNotEmpty() || episode.guestStars.isNotEmpty()) {
                val extra = listOfNotNull(
                    episode.directors.takeIf { it.isNotEmpty() }?.let { "导演：${it.joinToString(" / ")}" },
                    episode.guestStars.takeIf { it.isNotEmpty() }?.let { "客串：${it.take(4).joinToString(" / ")}" },
                ).joinToString(" · ")
                Text(
                    text = extra,
                    style = IrisTypography.caption.copy(fontSize = 12.5.sp),
                    color = Color.White.copy(alpha = 0.58f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun TvTmdbArchiveSummaryCard(detail: TmdbDetailState) {
    val rows = remember(detail) {
        buildList<Pair<String, String>> {
            detail.originalTitle.takeIf(String::isNotBlank)?.let { add("原名" to it) }
            val langs = buildList {
                detail.originalLanguage.takeIf(String::isNotBlank)?.let { add(it.uppercase(Locale.US)) }
                detail.spokenLanguages.takeIf { it.isNotEmpty() }?.let { add(it.joinToString(" / ")) }
            }.distinct().joinToString(" · ")
            if (langs.isNotEmpty()) add("语言" to langs)
            val countries = detail.productionCountries.ifEmpty { detail.originCountries }
            if (countries.isNotEmpty()) add("国家/地区" to countries.joinToString(" · "))
            if (detail.productionCompanies.isNotEmpty()) {
                add("制片商" to detail.productionCompanies.take(4).joinToString(" · ") { it.name })
            }
            if (detail.budget > 0L) add("制作预算" to formatUsdAmount(detail.budget))
            if (detail.revenue > 0L) add("全球票房" to formatUsdAmount(detail.revenue))
            formatNextEpisodeCountdown(detail.nextEpisodeAirDate, detail.nextEpisodeLabel)?.let {
                add("下集播出倒计时" to it)
            }
            detail.imdbId?.takeIf(String::isNotBlank)?.let { add("IMDb ID" to it) }
            detail.releaseDate?.takeIf(String::isNotBlank)?.let {
                add((if (detail.mediaType == "tv") "首播日期" else "上映日期") to it)
            }
            detail.lastAirDate?.takeIf(String::isNotBlank)?.let { add("最近更新" to it) }
            add("TMDB ID" to "${detail.mediaType}:${detail.tmdbId}")
        }
    }
    if (rows.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(20.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "影片档案摘要",
            style = IrisTypography.sectionTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
        )
        rows.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                pair.forEach { (label, value) ->
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(label, style = IrisTypography.caption.copy(fontSize = 12.5.sp), color = Color.White.copy(alpha = 0.56f))
                        Text(
                            text = value,
                            style = IrisTypography.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium).tabularNums(),
                            color = Color.White.copy(alpha = 0.90f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun TvTmdbRecommendationsSection(
    recommendations: List<FfiMediaCard>,
    onOpenCard: (FfiMediaCard) -> Unit,
) {
    if (recommendations.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "相似推荐",
            style = IrisTypography.sectionTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth().focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        ) {
            itemsIndexed(
                items = recommendations,
                key = { idx, card -> "rec:${card.mediaKey.itemId}:$idx" },
                contentType = { _, _ -> "tv_tmdb_rec" },
            ) { _, card ->
                TvPosterCard(
                    title = card.title,
                    posterUrl = card.posterUrl,
                    badge = tvCatalogCardBadge(card),
                    subtitle = tvCatalogCardMetadata(card),
                    cardWidth = 152.dp,
                    onClick = { onOpenCard(card) },
                )
            }
        }
    }
}

private fun formatUsdAmount(amount: Long): String = when {
    amount >= 100_000_000L -> String.format(Locale.US, "$%.2f 亿", amount / 100_000_000.0)
    amount >= 1_000_000L -> String.format(Locale.US, "$%.1fM", amount / 1_000_000.0)
    else -> "$${amount}"
}

private fun formatNextEpisodeCountdown(airDate: String?, label: String?): String? {
    val cleanDate = airDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val parsedMillis = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(cleanDate)?.time
    }.getOrNull()
    val countdown = if (parsedMillis != null) {
        val todayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffDays = TimeUnit.MILLISECONDS.toDays(parsedMillis - todayCal.timeInMillis)
        when {
            diffDays > 0L -> "还有 $diffDays 天（$cleanDate）"
            diffDays == 0L -> "今日播出（$cleanDate）"
            else -> cleanDate
        }
    } else {
        cleanDate
    }
    return if (!label.isNullOrBlank()) "$label · $countdown" else countdown
}
