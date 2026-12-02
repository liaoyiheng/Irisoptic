package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import uniffi.iris_ffi.FfiMediaCard

@Composable
internal fun TmdbCollectionSection(
    currentItemId: String,
    collection: TmdbCollectionDetailState?,
    onOpenCard: (FfiMediaCard) -> Unit,
) {
    if (collection == null || collection.parts.isEmpty()) return
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisHairlineSectionHeader(
            title = collection.name.ifBlank { "同系列合集" },
            showDivider = false,
            trailing = {
                Text("${collection.parts.size} 部", style = IrisTypography.caption.merge(TabularNums), color = palette.tx3)
            },
        )
        if (collection.overview.isNotBlank()) {
            Text(collection.overview, fontSize = 12.5.sp, lineHeight = 19.sp, color = palette.tx2)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(collection.parts, key = { idx, card -> "coll_${card.mediaKey.itemId}_$idx" }) { _, part ->
                val isCurrent = part.mediaKey.itemId == currentItemId
                MobilePosterGridItem(
                    card = part,
                    subtitleHint = if (isCurrent) "当前作品" else null,
                    onClick = { if (!isCurrent) onOpenCard(part) },
                    modifier = Modifier.width(110.dp),
                )
            }
        }
    }
}

@Composable
internal fun TmdbBackdropGallerySection(backdrops: List<TmdbImageAssetUi>) {
    if (backdrops.isEmpty()) return
    val palette = IrisTheme.palette
    var previewUrl by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisHairlineSectionHeader(
            title = "剧照画廊",
            showDivider = false,
            trailing = {
                Text("${backdrops.size} 张", style = IrisTypography.caption.merge(TabularNums), color = palette.tx3)
            },
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(backdrops, key = { idx, asset -> "bd_${asset.thumbUrl}_$idx" }) { _, asset ->
                val shape = RoundedCornerShape(12.dp)
                val interactions = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .width(220.dp)
                        .aspectRatio(16f / 9f)
                        .pressScale(interactions, pressedScale = 0.97f)
                        .clip(shape)
                        .background(palette.surfaceWell)
                        .border(1.dp, palette.line, shape)
                        .clickable(interactions, null, role = Role.Image) {
                            previewUrl = asset.fullUrl.ifBlank { asset.thumbUrl }
                        },
                ) {
                    IrisPosterImage(
                        url = asset.thumbUrl.ifBlank { asset.fullUrl },
                        contentDescription = "剧照",
                        fallbackTone = palette.surfaceWell,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    previewUrl?.let { fullUrl ->
        Dialog(
            onDismissRequest = { previewUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .clickable { previewUrl = null },
                contentAlignment = Alignment.Center,
            ) {
                IrisPosterImage(
                    url = fullUrl,
                    contentDescription = "剧照大图",
                    fallbackTone = Color.Transparent,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(16.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable { previewUrl = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "关闭预览", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
internal fun TmdbArchiveGridSection(detail: TmdbDetailState) {
    val palette = IrisTheme.palette
    val items = remember(detail) { buildArchiveFacts(detail) }
    if (items.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisHairlineSectionHeader(title = "影片档案", showDivider = false)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { (label, value) ->
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.bgElev,
                            border = BorderStroke(1.dp, palette.line),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(label, fontSize = 11.sp, color = palette.tx3)
                                Text(
                                    text = value,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.tx,
                                    style = LocalTextStyle.current.merge(TabularNums),
                                )
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun TmdbRecommendationsSection(
    recommendations: List<FfiMediaCard>,
    onOpenCard: (FfiMediaCard) -> Unit,
) {
    if (recommendations.isEmpty()) return
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisHairlineSectionHeader(
            title = "相似推荐",
            showDivider = false,
            trailing = {
                Text("${recommendations.size} 部", style = IrisTypography.caption.merge(TabularNums), color = palette.tx3)
            },
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(recommendations, key = { idx, card -> "rec_${card.mediaKey.itemId}_$idx" }) { _, card ->
                MobilePosterGridItem(
                    card = card,
                    subtitleHint = null,
                    onClick = { onOpenCard(card) },
                    modifier = Modifier.width(114.dp),
                )
            }
        }
    }
}

internal fun formatTmdbRating(voteAverage: Double): String =
    String.format(Locale.US, "%.1f", voteAverage)

internal fun formatTmdbVoteCount(count: Long): String = when {
    count >= 10_000L -> String.format(Locale.US, "%.1f万人评分", count / 10_000.0)
    count > 0L -> "${count}人评分"
    else -> "暂无评分"
}

private fun buildArchiveFacts(detail: TmdbDetailState): List<Pair<String, String>> = buildList {
    detail.originalTitle.trim().takeIf { it.isNotEmpty() }?.let { add("原名" to it) }
    val langs = detail.spokenLanguages.filter { it.isNotBlank() }.joinToString(" / ")
        .ifBlank { detail.originalLanguage.trim().uppercase() }
    if (langs.isNotBlank()) add("语言" to langs)

    val countries = detail.productionCountries.ifEmpty { detail.originCountries }
        .filter { it.isNotBlank() }
        .joinToString(" / ")
    if (countries.isNotBlank()) add("国家 / 地区" to countries)

    val studios = detail.productionCompanies.map { it.name.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
    if (studios.isNotBlank()) add("制片商" to studios)

    if (detail.budget > 0L || detail.revenue > 0L) {
        val parts = listOfNotNull(
            detail.budget.takeIf { it > 0L }?.let { "预算 ${formatUsd(it)}" },
            detail.revenue.takeIf { it > 0L }?.let { "票房 ${formatUsd(it)}" },
        )
        add("预算 / 票房" to parts.joinToString(" · "))
    }

    formatNextEpisodeCountdown(detail.nextEpisodeAirDate, detail.nextEpisodeLabel)?.let {
        add("下集播出" to it)
    }

    detail.imdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("IMDb ID" to it) }
}

private fun formatUsd(amount: Long): String = when {
    amount >= 1_000_000_000L -> String.format(Locale.US, "$%.2fB", amount / 1_000_000_000.0)
    amount >= 1_000_000L -> String.format(Locale.US, "$%.1fM", amount / 1_000_000.0)
    else -> "$${NumberFormat.getNumberInstance(Locale.US).format(amount)}"
}

private fun formatNextEpisodeCountdown(airDate: String?, label: String?): String? {
    val cleanDate = airDate?.trim()?.takeIf { it.isNotEmpty() } ?: return label?.trim()?.takeIf { it.isNotEmpty() }
    val prefix = label?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it · " }.orEmpty()
    val countdown = runCatching {
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        val target = parser.parse(cleanDate) ?: return@runCatching null
        val todayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffDays = TimeUnit.MILLISECONDS.toDays(target.time - todayCal.timeInMillis)
        when {
            diffDays > 0L -> "还有 ${diffDays} 天 ($cleanDate)"
            diffDays == 0L -> "今日播出 ($cleanDate)"
            else -> cleanDate
        }
    }.getOrNull() ?: cleanDate
    return "$prefix$countdown"
}
