package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import kotlinx.serialization.json.JsonObject

internal fun mobileHeroHeight(width: Dp, tablet: Boolean): Dp =
    if (tablet) (width * 9f / 16f).coerceAtMost(340.dp) else (width * 5f / 4f).coerceAtMost(440.dp)

@Composable
internal fun MobileDramaHeroSkeleton() {
    val tablet = LocalMobileTablet.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        IrisSkeletonBox(Modifier.fillMaxWidth().height(mobileHeroHeight(maxWidth, tablet)), cornerRadius = 26.dp)
    }
}

internal fun LazyListScope.mobilePosterSkeletonRows(columns: Int, namespace: String) {
    repeat(2) { row ->
        item("skel-$namespace-$row", "skeleton") { IrisSkeletonPosterGridRow(columns) }
    }
}

internal fun LazyListScope.mobileLiveGridSkeletons(columns: Int, spotlight: Boolean) {
    if (spotlight) item("skel-live-spotlight", "skeleton") { MobileLiveSpotlightSkeleton() }
    repeat(if (spotlight) 2 else 1) { row ->
        item("skel-live-grid-$row", "skeleton") { IrisSkeletonWideGridRow(columns) }
    }
}

@Composable
internal fun MobileLiveSpotlightSkeleton() {
    if (LocalMobileTablet.current) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IrisSkeletonBox(Modifier.weight(1.38f).aspectRatio(16f / 9f), cornerRadius = 22.dp)
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { IrisSkeletonBox(Modifier.fillMaxWidth().weight(1f), cornerRadius = 14.dp) }
            }
        }
    } else IrisSkeletonBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), cornerRadius = 22.dp)
}

@Composable
internal fun MobileVodPickerSkeleton(seed: JsonObject?) {
    if (seed != null) {
        val poster = seed.poster()
        val title = seed.displayName()
        val site = seed.text("siteName").ifBlank { seed.child("mediaKey").text("siteKey") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (poster != null) {
                IrisMediaPoster(poster, title, Modifier.width(56.dp), aspectRatio = 2f / 3f, cornerRadius = 8.dp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (seed.hasMobileTitle()) Text(title, style = MaterialTheme.typography.titleMedium)
                if (site.isNotBlank()) Text(site, style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textMuted)
            }
        }
    }
    IrisSkeletonChipRow(4)
    repeat(2) { IrisSkeletonChipRow(5) }
}

internal fun JsonObject.hasMobileTitle() = listOf("title", "name", "label").any { text(it).isNotBlank() }

@Composable
internal fun MobileWorkHeaderSkeleton() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IrisSkeletonBox(Modifier.width(112.dp).aspectRatio(2f / 3f), cornerRadius = 16.dp)
        IrisSkeletonLines(3, Modifier.weight(1f).padding(top = 12.dp))
    }
}

@Composable
internal fun ProgressiveWorkKvCard(item: JsonObject, detail: JsonObject, result: JsonObject, isBgm: Boolean, loadingCore: Boolean) {
    val title = if (isBgm) "制作与放送信息" else "TMDB 演职与发行"
    if (loadingCore) {
        IrisInsetGroup(title = title) { IrisSkeletonLines(4, Modifier.padding(14.dp)) }
        return
    }
    val rows = if (isBgm) {
        val studio = detail.text("studio", item.text("studio")).ifBlank { "—" }
        val airDate = detail.text("airDate", item.text("airDate")).ifBlank { "—" }
        val rank = detail.number("rank", item.number("rank")).takeIf { it > 0 }?.let { "#$it" } ?: "—"
        val doing = detail.child("collection").number("doing").takeIf { it > 0 }?.let { "$it 人" }
            ?: result.items("episodes").size.takeIf { it > 0 }?.let { "$it 集" } ?: "—"
        listOf("制作公司" to studio, "放送时间" to airDate, "Bangumi 排名" to rank, "在看人数" to doing)
    } else {
        val directors = detail.stringArray("directors").ifEmpty {
            detail.items("credits").filter {
                val role = it.text("role")
                role.contains("Director", ignoreCase = true) || role.contains("导演")
            }.map { it.child("person").displayName() }.distinct()
        }.joinToString(" / ").ifBlank { "—" }
        val networks = detail.stringArray("networks").joinToString(" / ").ifBlank {
            detail.items("seasons").size.takeIf { it > 0 }?.let { "共 $it 季" } ?: "—"
        }
        val origin = detail.text("originLabel", detail.text("language", item.text("language"))).ifBlank { "—" }
        val release = detail.text("airDate", item.text("airDate")).ifBlank { detail.text("imdbId").ifBlank { "—" } }
        listOf("导演" to directors, "出品网络" to networks, "地区 / 语言" to origin, "开播 / IMDb" to release)
    }
    IrisInsetGroup(title = title) {
        rows.forEachIndexed { idx, (label, value) ->
            IrisInsetRow(label, showDivider = idx < rows.lastIndex, trailing = {
                Text(value, style = MaterialTheme.typography.bodyMedium, color = IrisTheme.tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            })
        }
    }
}

@Composable
internal fun ProgressiveBangumiRatings(ratings: JsonObject) {
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("评分分布", style = MaterialTheme.typography.titleSmall, color = IrisTheme.tokens.textPrimary)
            if (ratings.isEmpty()) IrisSkeletonLines(5) else BangumiFiveBandRatings(ratings)
        }
    }
}

@Composable
private fun BangumiFiveBandRatings(ratings: JsonObject) {
    val bands = listOf(
        "9–10" to (ratings.number("9") + ratings.number("10")),
        "7–8" to (ratings.number("7") + ratings.number("8")),
        "5–6" to (ratings.number("5") + ratings.number("6")),
        "3–4" to (ratings.number("3") + ratings.number("4")),
        "1–2" to (ratings.number("1") + ratings.number("2")),
    )
    val maxBand = bands.maxOf { it.second }.coerceAtLeast(1L)
    bands.forEach { (label, count) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.width(38.dp), fontSize = 11.sp, color = IrisTheme.tokens.textMuted)
            Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(IrisTheme.tokens.infoBg)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((count.toFloat() / maxBand).coerceIn(0f, 1f)).clip(CircleShape).background(IrisTheme.accent.solid))
            }
            Text("$count", Modifier.width(40.dp), fontSize = 11.sp, color = IrisTheme.tokens.textMuted, textAlign = TextAlign.End)
        }
    }
}
