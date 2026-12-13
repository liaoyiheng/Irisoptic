package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

@Composable
internal fun MobileHero(
    items: List<JsonObject>,
    continueHistory: List<JsonObject>,
    open: (JsonObject) -> Unit,
    resume: (JsonObject) -> Unit,
    find: (String) -> Unit,
    openFilter: () -> Unit,
) {
    if (items.isEmpty()) return
    val pool = remember(items) { items.distinctBy { it.mobileKey() }.take(4) }
    val pagerState = rememberPagerState(pageCount = { pool.size })
    val coroutineScope = rememberCoroutineScope()
    val ambient = LocalMobileAmbient.current
    val tablet = LocalMobileTablet.current
    LaunchedEffect(pool, pagerState, ambient) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                ambient?.image = pool.getOrNull(page)?.backdrop()
            }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val heroHeight = mobileHeroHeight(maxWidth, tablet)
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().height(heroHeight),
                flingBehavior = PagerDefaults.flingBehavior(state = pagerState, pagerSnapDistance = PagerSnapDistance.atMost(1)),
            ) { page ->
                val item = pool[page]
                val latestRec = remember(item, continueHistory) { findHeroContinueRecord(item, continueHistory) }
                Box(
                    Modifier.fillMaxWidth().height(heroHeight)
                        .clip(RoundedCornerShape(26.dp))
                        .background(IrisTheme.tokens.canvas),
                ) {
                    val heroImage = irisUpgradeTmdbImageUrl(if (tablet) item.backdrop() else item.poster() ?: item.backdrop())
                    MobileArtwork(heroImage, null, Modifier.matchParentSize(), highRes = true)
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.verticalGradient(
                                0f to Color(0x1408080C),
                                0.45f to Color(0x4008080C),
                                1f to Color(0xE608080C),
                            ),
                        ),
                    )
                    MobileHeroBody(
                        item = item,
                        latestRec = latestRec,
                        open = { open(item) },
                        resume = resume,
                        find = { find(item.displayName()) },
                        openFilter = openFilter,
                        modifier = Modifier.align(Alignment.BottomStart).padding(18.dp),
                    )
                }
            }
        }
        if (pool.size > 1) {
            MobileHeroDots(pagerState, pool.size) { page ->
                coroutineScope.launch { pagerState.animateScrollToPage(page) }
            }
        }
    }
}

@Composable
private fun MobileHeroDots(pagerState: PagerState, pageCount: Int, selectPage: (Int) -> Unit) {
    val currentPage = pagerState.currentPage
    Row(
        Modifier.padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(pageCount) { page ->
            val active = currentPage == page
            val dotWidth = if (active) 22.dp else 7.dp
            val dotColor = if (active) IrisTheme.accent.solid else Color(0xFF80808C).copy(alpha = 0.34f)
            Box(
                Modifier.height(22.dp).semantics { contentDescription = "第 ${page + 1} 张推荐" }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { selectPage(page) },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(dotWidth, 7.dp).background(dotColor, CircleShape))
            }
        }
    }
}

@Composable
private fun MobileHeroBody(
    item: JsonObject,
    latestRec: JsonObject?,
    open: () -> Unit,
    resume: (JsonObject) -> Unit,
    find: () -> Unit,
    openFilter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val genres = (item.stringArray("genreLabels").ifEmpty { item.stringArray("genres") }.ifEmpty { item.stringArray("tags") })
        .take(3).joinToString(" / ")
    val meta = listOfNotNull(
        item.formattedRating()?.let { "★ $it" },
        item.yearLabel().ifBlank { null },
        genres.ifBlank { null },
        item.text("statusLabel").ifBlank { null },
    ).joinToString(" · ")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item.text("originalTitle").takeIf(String::isNotBlank)?.let {
            Text(
                it.uppercase(Locale.ROOT),
                color = IrisTheme.accent.fg,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            item.displayName(),
            color = Color.White,
            fontSize = 25.sp,
            lineHeight = 29.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (meta.isNotBlank()) {
            Text(meta, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MobileActions {
            if (latestRec != null) {
                val ep = latestRec.text("episodeName").ifBlank { "正片" }
                LiquidGlassButton(
                    "继续观看 · $ep",
                    { resume(latestRec) },
                    style = LiquidGlassButtonStyle.Primary,
                    leadingIcon = { Icon(IrisIcons.Play, null, Modifier.size(14.dp)) },
                    forceDark = true,
                    compact = true,
                )
            } else {
                LiquidGlassButton(
                    "全站搜片源",
                    find,
                    style = LiquidGlassButtonStyle.Primary,
                    leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(14.dp)) },
                    forceDark = true,
                    compact = true,
                )
            }
            LiquidGlassButton("影片档案", open, forceDark = true, compact = true)
            LiquidGlassButton(
                "筛选",
                openFilter,
                leadingIcon = { Icon(IrisIcons.Filter, null, Modifier.size(13.dp)) },
                forceDark = true,
                compact = true,
            )
        }
    }
}

@Composable
internal fun MobileCatalogRail(
    items: List<JsonObject>,
    ranked: Boolean = false,
    showRating: Boolean = true,
    open: (JsonObject) -> Unit,
) {
    val cardWidth = if (LocalMobileTablet.current) 148.dp else 116.dp
    val entries = remember(items) { items.distinctBy { it.mobileKey() } }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(entries, key = { _, item -> item.mobileKey() }, contentType = { _, _ -> "poster" }) { index, item ->
            MobilePosterCard(item, Modifier.width(cardWidth), if (ranked) index + 1 else null, showRating) {
                open(item)
            }
        }
    }
}

@Composable
internal fun MobilePosterCard(
    item: JsonObject,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    showRating: Boolean = true,
    open: () -> Unit,
) {
    val (title, poster, subtitle, ratingText) = remember(item, showRating) {
        val genres = (item.stringArray("genreLabels").ifEmpty { item.stringArray("genres") }.ifEmpty { item.stringArray("tags") })
            .take(2).joinToString("/")
        val subtitle = listOfNotNull(item.yearLabel().ifBlank { null }, genres.ifBlank { null }).joinToString(" · ")
        PosterCardContent(item.displayName(), item.poster(), subtitle, if (showRating) item.formattedRating() else null)
    }
    Column(
        modifier.clickable(onClick = open),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            IrisMediaPoster(
                model = poster,
                contentDescription = title,
                modifier = Modifier.fillMaxWidth(),
                aspectRatio = 2f / 3f,
                cornerRadius = 14.dp,
                fallbackTitle = title,
            )
            if (rank != null) IrisRankBadge(rank, Modifier.align(Alignment.TopStart).padding(6.dp))
            if (ratingText != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .clip(CircleShape)
                        .background(Color(0xB809090C))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        "★ $ratingText",
                        color = Color(0xFFF5C469),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
            color = IrisTheme.tokens.textPrimary,
        )
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = IrisTheme.tokens.textSecondary,
            )
        }
    }
}

private data class PosterCardContent(val title: String, val poster: String?, val subtitle: String, val ratingText: String?)

private fun findHeroContinueRecord(item: JsonObject, history: List<JsonObject>): JsonObject? {
    val itemKey = item.child("key")
    val itemId = itemKey.text("id")
    val title = item.displayName()
    return history.firstOrNull { rec ->
        (rec.child("catalogKey").isNotEmpty() && rec.child("catalogKey") == itemKey) ||
            (itemId.isNotBlank() && rec.text("workId") == itemId) ||
            rec.displayName().equals(title, ignoreCase = true)
    }
}

internal fun JsonObject.ratingDouble(): Double = text("rating", text("score")).toDoubleOrNull() ?: 0.0
internal fun JsonObject.formattedRating(): String? = ratingDouble().takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }
internal fun JsonObject.yearLabel(): String = text("year").ifBlank { text("airDate", text("releaseDate")).take(4) }
internal fun JsonObject.stringArray(key: String): List<String> =
    (field(key) as? JsonArray).orEmpty().mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.contentOrNull?.takeIf(String::isNotBlank)
            is JsonObject -> el.text("name", el.text("label")).takeIf(String::isNotBlank)
            else -> null
        }
    }

internal fun mobileGridColumns(tablet: Boolean, width: Float) = if (!tablet) 3 else (width / 154).toInt().coerceIn(3, 5)
