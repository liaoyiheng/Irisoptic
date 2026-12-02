package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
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
import app.irisoptic.designsystem.cardLift
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.TmdbBrandBadgeUi
import app.irisoptic.featurestate.TmdbCollectionDetailState
import app.irisoptic.featurestate.TmdbDetailState
import app.irisoptic.featurestate.TmdbPersonCreditUi
import app.irisoptic.featurestate.TmdbWatchProviderUi
import java.util.Locale
import uniffi.iris_ffi.FfiMediaCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvTmdbDetailHeroBlock(
    detail: TmdbDetailState,
    hasHistory: Boolean,
    primaryFocus: FocusRequester,
    onSearchQuery: (String) -> Unit,
    onBack: () -> Unit,
) {
    val palette = IrisTheme.palette
    var logoReady by remember(detail.itemId, detail.logoUrl) { mutableStateOf(false) }
    val showOriginalSearch = detail.originalTitle.isNotBlank() &&
        !detail.originalTitle.equals(detail.title, ignoreCase = true)

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Surface(
            modifier = Modifier.width(204.dp).aspectRatio(2f / 3f),
            shape = RoundedCornerShape(16.dp),
            color = tvArchivalToneColor(detail.title.hashCode()),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
            shadowElevation = 18.dp,
        ) {
            IrisPosterImage(
                url = detail.posterUrl,
                contentDescription = detail.title,
                fallbackTone = tvArchivalToneColor(detail.title.hashCode()),
                fallbackTitle = detail.title,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (!logoReady || detail.logoUrl.isNullOrBlank()) {
                    Text(
                        text = detail.title,
                        style = IrisTypography.tvHero.copy(
                            fontSize = 44.sp,
                            lineHeight = 48.sp,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.55f),
                                offset = Offset(0f, 4f),
                                blurRadius = 20f,
                            ),
                        ),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!detail.logoUrl.isNullOrBlank()) {
                    IrisPosterImage(
                        url = detail.logoUrl,
                        contentDescription = detail.title,
                        fallbackTone = Color.Transparent,
                        fallbackTitle = "",
                        contentScale = ContentScale.Fit,
                        onImageReady = { logoReady = true },
                        modifier = Modifier
                            .widthIn(max = 440.dp)
                            .heightIn(max = 92.dp)
                            .alpha(if (logoReady) 1f else 0f),
                    )
                }
            }

            detail.tagline?.takeIf(String::isNotBlank)?.let { tagline ->
                Text(
                    text = "“$tagline”",
                    style = IrisTypography.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    color = palette.cinemaAccent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            TvTmdbMetaStrip(detail)

            if (detail.genres.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    detail.genres.forEach { genre ->
                        TvTmdbBadgeChip(text = genre, highlight = false)
                    }
                }
            }

            Row(
                modifier = Modifier.padding(top = 6.dp).focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IrisCinemaButton(
                    onClick = { onSearchQuery(detail.title) },
                    variant = IrisCinemaButtonVariant.PrimaryWhite,
                    modifier = Modifier.focusRequester(primaryFocus).height(50.dp),
                    contentPadding = PaddingValues(horizontal = 28.dp),
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("全站搜索片源", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                if (showOriginalSearch) {
                    IrisCinemaButton(
                        onClick = { onSearchQuery(detail.originalTitle) },
                        variant = IrisCinemaButtonVariant.CinemaGlass,
                        modifier = Modifier.height(50.dp).widthIn(max = 280.dp),
                        contentPadding = PaddingValues(horizontal = 22.dp),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.cinemaAccent, modifier = Modifier.size(18.dp))
                        Text(
                            text = "搜原名 · ${detail.originalTitle}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IrisCinemaButton(
                    onClick = onBack,
                    variant = IrisCinemaButtonVariant.CinemaGlass,
                    modifier = Modifier.height(50.dp),
                    contentPadding = PaddingValues(horizontal = 22.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(if (hasHistory) "返回上一部" else "返回", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvTmdbMetaStrip(detail: TmdbDetailState) {
    val palette = IrisTheme.palette
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (detail.voteAverage > 0.0) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .background(palette.cinemaAccent.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                    .border(1.dp, palette.cinemaAccent.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Star, contentDescription = null, tint = palette.cinemaAccent, modifier = Modifier.size(15.dp))
                val score = String.format(Locale.US, "%.1f", detail.voteAverage)
                val votes = formatVoteCount(detail.voteCount)
                Text(
                    text = if (votes.isNotEmpty()) "$score · $votes" else score,
                    style = IrisTypography.label.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold).tabularNums(),
                    color = Color.White,
                )
            }
        }
        detail.certification?.takeIf(String::isNotBlank)?.let { cert ->
            TvTmdbBadgeChip(text = cert, highlight = true, modifier = Modifier.align(Alignment.CenterVertically))
        }
        val facts = buildList {
            detail.year?.takeIf(String::isNotBlank)?.let(::add)
            detail.runtimeMinutes?.takeIf { it > 0 }?.let { add(formatRuntimeMinutes(it)) }
            if (detail.mediaType == "tv" && (detail.numberOfSeasons > 0 || detail.numberOfEpisodes > 0)) {
                add("${detail.numberOfSeasons} 季 · ${detail.numberOfEpisodes} 集")
            }
            translateTmdbStatus(detail.status).takeIf(String::isNotBlank)?.let(::add)
        }
        if (facts.isNotEmpty()) {
            Text(
                text = facts.joinToString(" · "),
                modifier = Modifier.align(Alignment.CenterVertically),
                style = IrisTypography.label.copy(fontSize = 15.sp).tabularNums(),
                color = Color.White.copy(alpha = 0.86f),
            )
        }
    }
}

@Composable
private fun TvTmdbBadgeChip(
    text: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(
                color = if (highlight) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(8.dp),
            )
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = if (highlight) 0.34f else 0.16f),
                shape = RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = IrisTypography.caption.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
            color = Color.White.copy(alpha = 0.90f),
        )
    }
}

@Composable
internal fun TvTmdbOverviewAndPlatforms(detail: TmdbDetailState) {
    val palette = IrisTheme.palette
    val overviewText = detail.overview.trim().ifEmpty { "暂无中文剧情简介。" }
    val creators = buildList {
        if (detail.directors.isNotEmpty()) add("导演：${detail.directors.joinToString(" / ")}")
        if (detail.createdBy.isNotEmpty()) add("主创：${detail.createdBy.joinToString(" / ")}")
        if (detail.writers.isNotEmpty()) add("编剧：${detail.writers.take(4).joinToString(" / ")}")
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Cinema, RoundedCornerShape(20.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "剧情简介",
            style = IrisTypography.sectionTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
        )
        Text(
            text = overviewText,
            style = IrisTypography.body.copy(fontSize = 16.sp, lineHeight = 25.sp),
            color = Color.White.copy(alpha = 0.86f),
        )
        if (creators.isNotEmpty()) {
            Text(
                text = creators.joinToString("   |   "),
                style = IrisTypography.label.copy(fontSize = 14.5.sp),
                color = palette.cinemaAccent,
            )
        }
        if (detail.networks.isNotEmpty() || detail.watchProviders.isNotEmpty()) {
            TvTmdbPlatformBadges(detail.networks, detail.watchProviders)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvTmdbPlatformBadges(
    networks: List<TmdbBrandBadgeUi>,
    providers: List<TmdbWatchProviderUi>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (networks.isNotEmpty()) {
            Text("播出电视网 / 平台", style = IrisTypography.caption.copy(fontSize = 13.5.sp), color = Color.White.copy(alpha = 0.65f))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                networks.forEach { net -> TvTmdbBadgeChip(net.name, highlight = false) }
            }
        }
        if (providers.isNotEmpty()) {
            Text("流媒体与观看渠道", style = IrisTypography.caption.copy(fontSize = 13.5.sp), color = Color.White.copy(alpha = 0.65f))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                providers.take(10).forEach { p ->
                    val kindTag = translateProviderKind(p.kind)
                    val label = if (kindTag.isNotEmpty()) "${p.name} · $kindTag" else p.name
                    TvTmdbBadgeChip(label, highlight = false)
                }
            }
        }
    }
}

@Composable
internal fun TvTmdbCastRow(
    cast: List<TmdbPersonCreditUi>,
    crew: List<TmdbPersonCreditUi>,
) {
    val combined = remember(cast, crew) {
        val castIds = cast.mapTo(HashSet()) { it.id }
        val coreCrew = crew.filter { it.id !in castIds }.take(8)
        cast.take(20) + coreCrew
    }
    if (combined.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "演职员阵容",
            style = IrisTypography.sectionTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth().focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        ) {
            itemsIndexed(
                items = combined,
                key = { idx, p -> "person:${p.id}:${p.role}:$idx" },
                contentType = { _, _ -> "tv_tmdb_person" },
            ) { _, person ->
                TvTmdbPersonCard(person)
            }
        }
    }
}

@Composable
private fun TvTmdbPersonCard(person: TmdbPersonCreditUi) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    val subRole = listOfNotNull(
        person.role.takeIf(String::isNotBlank) ?: person.department.takeIf(String::isNotBlank),
        person.episodeCount?.takeIf { it > 0 }?.let { "${it}集" },
    ).joinToString(" · ")

    Column(
        modifier = Modifier
            .width(136.dp)
            .cardLift(interactions, shape, lift = 4.dp, liftedScale = 1.03f, tvFocusRing = false)
            .clickable(interactionSource = interactions, indication = null, onClick = {}),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .irisPrismFocusRing(focused = focused, shape = shape),
            shape = shape,
            color = tvArchivalToneColor(person.name.hashCode()),
            border = if (focused) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        ) {
            IrisPosterImage(
                url = person.profileUrl,
                contentDescription = person.name,
                fallbackTone = tvArchivalToneColor(person.name.hashCode()),
                fallbackTitle = person.name,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            text = person.name,
            style = IrisTypography.label.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
            color = if (focused) palette.cinemaAccent else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subRole.isNotEmpty()) {
            Text(
                text = subRole,
                style = IrisTypography.caption.copy(fontSize = 12.5.sp).tabularNums(),
                color = Color.White.copy(alpha = 0.66f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun TvTmdbCollectionSection(
    collection: TmdbCollectionDetailState,
    currentItemId: String,
    onOpenCard: (FfiMediaCard) -> Unit,
) {
    if (collection.parts.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "同系列合集 · ${collection.name}",
            style = IrisTypography.sectionTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
        )
        collection.overview.takeIf(String::isNotBlank)?.let { desc ->
            Text(
                text = desc,
                style = IrisTypography.body.copy(fontSize = 14.5.sp, lineHeight = 22.sp),
                color = Color.White.copy(alpha = 0.74f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        ) {
            itemsIndexed(
                items = collection.parts,
                key = { idx, card -> "col:${card.mediaKey.itemId}:$idx" },
                contentType = { _, _ -> "tv_tmdb_collection_part" },
            ) { _, card ->
                val isCurrent = card.mediaKey.itemId == currentItemId
                TvPosterCard(
                    title = card.title,
                    posterUrl = card.posterUrl,
                    badge = if (isCurrent) "当前作品" else tvCatalogCardBadge(card),
                    subtitle = tvCatalogCardMetadata(card),
                    cardWidth = 152.dp,
                    onClick = { if (!isCurrent) onOpenCard(card) },
                )
            }
        }
    }
}

private fun formatVoteCount(count: Long): String = when {
    count <= 0L -> ""
    count >= 10_000L -> String.format(Locale.US, "%.1f万人评分", count / 10_000.0)
    else -> "${count}人评分"
}

private fun formatRuntimeMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}小时${m}分钟"
        h > 0 -> "${h}小时"
        else -> "${minutes}分钟"
    }
}

private fun translateTmdbStatus(status: String): String = when (status.trim().lowercase(Locale.US)) {
    "released" -> "已上映"
    "returning series" -> "连载中"
    "ended" -> "已完结"
    "canceled" -> "已取消"
    "in production" -> "制作中"
    "post production" -> "后期制作"
    "planned" -> "筹备中"
    "pilot" -> "试播集"
    else -> status.trim()
}

private fun translateProviderKind(kind: String): String = when (kind.trim().lowercase(Locale.US)) {
    "flatrate", "stream" -> "订阅流媒体"
    "free" -> "免费"
    "ads" -> "含广告免费"
    "rent" -> "租借"
    "buy" -> "购买"
    else -> kind.trim()
}
