package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TmdbDetailOverviewSection(detail: TmdbDetailState) {
    val palette = IrisTheme.palette
    val hasCredits = detail.directors.isNotEmpty() || detail.createdBy.isNotEmpty() || detail.writers.isNotEmpty()
    val hasBrands = detail.networks.isNotEmpty() || detail.watchProviders.isNotEmpty()
    if (detail.overview.isBlank() && !hasCredits && !hasBrands) return

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (detail.overview.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IrisHairlineSectionHeader(title = "剧情简介", showDivider = false)
                Text(
                    text = detail.overview,
                    color = palette.tx2,
                    fontSize = 13.5.sp,
                    lineHeight = 22.sp,
                )
            }
        }
        if (hasCredits) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (detail.directors.isNotEmpty()) {
                    Text("导演：${detail.directors.joinToString(" / ")}", fontSize = 12.sp, color = palette.tx3)
                }
                if (detail.createdBy.isNotEmpty()) {
                    Text("主创：${detail.createdBy.joinToString(" / ")}", fontSize = 12.sp, color = palette.tx3)
                }
                if (detail.writers.isNotEmpty()) {
                    Text("编剧：${detail.writers.joinToString(" / ")}", fontSize = 12.sp, color = palette.tx3)
                }
            }
        }
        if (detail.networks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("播出平台", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.tx3)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    detail.networks.forEach { net ->
                        TmdbBrandChip(name = net.name, logoUrl = net.logoUrl)
                    }
                }
            }
        }
        if (detail.watchProviders.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("观看渠道", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.tx3)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    detail.watchProviders.forEach { wp ->
                        val label = if (wp.kind.isNotBlank()) "${wp.name} · ${wp.kind}" else wp.name
                        TmdbBrandChip(name = label, logoUrl = wp.logoUrl)
                    }
                }
            }
        }
    }
}

@Composable
private fun TmdbBrandChip(name: String, logoUrl: String?) {
    val palette = IrisTheme.palette
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = palette.bgElev,
        border = BorderStroke(1.dp, palette.line),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!logoUrl.isNullOrBlank()) {
                IrisPosterImage(
                    url = logoUrl,
                    contentDescription = name,
                    fallbackTone = Color.Transparent,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)),
                )
            }
            Text(name, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = palette.tx2)
        }
    }
}

@Composable
internal fun TmdbSeasonsEpisodesSection(
    detail: TmdbDetailState,
    selectedSeasonNumber: Int?,
    seasonDetail: TmdbSeasonDetailState?,
    seasonLoading: Boolean,
    onSelectSeason: (Int) -> Unit,
    onSearchSeason: (String) -> Unit,
) {
    if (detail.mediaType != "tv" || detail.seasons.isEmpty()) return
    val palette = IrisTheme.palette
    val activeSeasonNum = selectedSeasonNumber ?: detail.seasons.first().seasonNumber
    val activeSummary = detail.seasons.firstOrNull { it.seasonNumber == activeSeasonNum }
    val seasonOverview = seasonDetail?.overview?.trim()?.takeIf { it.isNotEmpty() }
        ?: activeSummary?.overview?.trim()?.takeIf { it.isNotEmpty() }
    val seasonAirDate = seasonDetail?.airDate?.takeIf { it.isNotBlank() } ?: activeSummary?.airDate
    val seasonVote = seasonDetail?.voteAverage?.takeIf { it > 0.0 } ?: activeSummary?.voteAverage ?: 0.0
    val seasonLabel = activeSummary?.name?.takeIf { it.isNotBlank() } ?: "第 $activeSeasonNum 季"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IrisHairlineSectionHeader(
            title = "分季与剧集",
            showDivider = false,
            trailing = {
                Text("${detail.seasons.size} 季", style = IrisTypography.caption.merge(TabularNums), color = palette.tx3)
            },
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(detail.seasons, key = { _, s -> "season_${s.seasonNumber}" }) { _, season ->
                val label = season.name.ifBlank { "第 ${season.seasonNumber} 季" }
                val countSuffix = if (season.episodeCount > 0) " (${season.episodeCount})" else ""
                MobileChipButton(
                    label = "$label$countSuffix",
                    selected = season.seasonNumber == activeSeasonNum,
                    onClick = { onSelectSeason(season.seasonNumber) },
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.line),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(seasonLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.tx)
                        val meta = listOfNotNull(
                            seasonAirDate?.let { "首播 $it" },
                            activeSummary?.episodeCount?.takeIf { it > 0 }?.let { "共 $it 集" },
                            seasonVote.takeIf { it > 0.0 }?.let { "★ ${formatTmdbRating(it)}" },
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(meta, fontSize = 11.5.sp, color = palette.tx3, style = LocalTextStyle.current.merge(TabularNums))
                        }
                    }
                    IrisCinemaButton(
                        onClick = {
                            val searchHint = if (activeSeasonNum > 0) "${detail.title} 第${activeSeasonNum}季" else "${detail.title} $seasonLabel"
                            onSearchSeason(searchHint)
                        },
                        variant = IrisCinemaButtonVariant.SurfaceGlass,
                        tvFocusRing = false,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(Icons.Rounded.Search, null, Modifier.size(13.dp), tint = palette.accent)
                        Text("搜本季片源", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    }
                }
                if (!seasonOverview.isNullOrBlank()) {
                    Text(seasonOverview, fontSize = 12.5.sp, lineHeight = 19.sp, color = palette.tx2)
                }
            }
        }

        when {
            seasonLoading -> LoadingBlock("正在加载第 $activeSeasonNum 季剧集…")
            seasonDetail == null || seasonDetail.episodes.isEmpty() ->
                Text("暂无该季分集详情", fontSize = 12.5.sp, color = palette.tx3)
            else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                seasonDetail.episodes.forEach { ep ->
                    TmdbEpisodeCard(
                        episode = ep,
                        fallbackBackdrop = detail.backdropUrl ?: detail.posterUrl,
                    )
                }
            }
        }
    }
}

@Composable
private fun TmdbEpisodeCard(
    episode: TmdbEpisodeUi,
    fallbackBackdrop: String?,
) {
    val palette = IrisTheme.palette
    val epCode = "E${episode.episodeNumber.toString().padStart(2, '0')}"
    val title = episode.name.ifBlank { "第 ${episode.episodeNumber} 集" }
    val meta = listOfNotNull(
        episode.runtimeMinutes?.takeIf { it > 0 }?.let { "${it}分钟" },
        episode.airDate?.takeIf { it.isNotBlank() },
        episode.voteAverage.takeIf { it > 0.0 }?.let { "★ ${formatTmdbRating(it)}" },
    ).joinToString(" · ")

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.bgElev,
        border = BorderStroke(1.dp, palette.line),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(palette.surfaceWell),
            ) {
                IrisPosterImage(
                    url = episode.stillUrl?.takeIf { it.isNotBlank() } ?: fallbackBackdrop,
                    contentDescription = title,
                    fallbackTone = archivalToneColor(title.hashCode()),
                    fallbackTitle = "$epCode · $title",
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = epCode,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        style = LocalTextStyle.current.merge(TabularNums),
                    )
                }
            }
            Column(
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("$epCode · $title", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.tx)
                if (meta.isNotEmpty()) {
                    Text(meta, fontSize = 11.5.sp, color = palette.tx3, style = LocalTextStyle.current.merge(TabularNums))
                }
                if (episode.overview.isNotBlank()) {
                    Text(episode.overview, fontSize = 12.5.sp, lineHeight = 19.sp, color = palette.tx2)
                }
                if (episode.directors.isNotEmpty()) {
                    Text("导演：${episode.directors.joinToString("、")}", fontSize = 11.5.sp, color = palette.tx3)
                }
                if (episode.guestStars.isNotEmpty()) {
                    Text("客串：${episode.guestStars.joinToString("、")}", fontSize = 11.5.sp, color = palette.tx3)
                }
            }
        }
    }
}

@Composable
internal fun TmdbCastCrewSection(detail: TmdbDetailState) {
    if (detail.cast.isEmpty() && detail.crew.isEmpty()) return
    val palette = IrisTheme.palette
    var tabIndex by rememberSaveable(detail.itemId) {
        mutableStateOf(if (detail.cast.isNotEmpty()) 0 else 1)
    }
    val hasCast = detail.cast.isNotEmpty()
    val hasCrew = detail.crew.isNotEmpty()
    val people = if (tabIndex == 0 && hasCast) detail.cast else detail.crew

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "演职员阵容",
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = IrisTracking.heading,
                color = palette.tx,
            )
            if (hasCast && hasCrew) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MobileChipButton("主演 (${detail.cast.size})", selected = tabIndex == 0, onClick = { tabIndex = 0 })
                    MobileChipButton("主创 (${detail.crew.size})", selected = tabIndex == 1, onClick = { tabIndex = 1 })
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(people, key = { idx, p -> "person_${tabIndex}_${p.id}_${p.role}_$idx" }) { _, person ->
                TmdbPersonCard(person = person)
            }
        }
    }
}

@Composable
private fun TmdbPersonCard(person: TmdbPersonCreditUi) {
    val palette = IrisTheme.palette
    val shape = RoundedCornerShape(12.dp)
    val subRole = person.role.ifBlank { person.department }
    val epText = person.episodeCount?.takeIf { it > 0 }?.let { "${it}集" }
    Column(
        modifier = Modifier.width(96.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(palette.surfaceWell)
                .border(1.dp, palette.line, shape),
        ) {
            IrisPosterImage(
                url = person.profileUrl,
                contentDescription = person.name,
                fallbackTone = archivalToneColor(person.name.hashCode()),
                fallbackTitle = person.name,
                modifier = Modifier.fillMaxSize(),
            )
            if (epText != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(epText, fontSize = 9.5.sp, color = Color.White, style = LocalTextStyle.current.merge(TabularNums))
                }
            }
        }
        Text(person.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subRole.isNotBlank()) {
            Text(subRole, fontSize = 10.5.sp, color = palette.tx3, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
