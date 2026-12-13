package app.irisoptic.uimobile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisAppViewModel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Calendar

private data class StillEntry(val imageUrl: String, val caption: String, val isTrailer: Boolean)

@Composable
internal fun MobileDiscoverScreen(model: IrisAppViewModel, preset: String, open: (JsonObject) -> Unit) {
    val state by model.catalog.state.collectAsStateWithLifecycle()
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    var kind by rememberSaveable(preset) { mutableStateOf(if (preset == "movie") "movie" else "tv") }
    var genre by rememberSaveable(preset) { mutableStateOf(when (preset) { "doc" -> "99"; "variety" -> "10764"; else -> "" }) }
    var region by rememberSaveable(preset) { mutableStateOf("") }
    var year by rememberSaveable(preset) { mutableStateOf("") }
    var sort by rememberSaveable(preset) { mutableStateOf("popularity.desc") }
    var initialized by rememberSaveable(preset) { mutableStateOf(false) }

    fun applyDiscover(k: String = kind, g: String = genre, r: String = region, y: String = year, s: String = sort, page: Int = 1) {
        model.catalog.discover(k, discoverFilter(g, r, y, s), page)
    }

    val filter = remember(genre, region, year, sort) { discoverFilter(genre, region, year, sort) }
    val filterKey = "$kind|$filter"
    var items by remember(filterKey) { mutableStateOf<List<JsonObject>>(emptyList()) }
    val loading = !initialized || state.loadingDiscover
    LaunchedEffect(preset) {
        if (!initialized || state.discoverPage > 1 || state.discoverFilters[kind] != filter) {
            initialized = true
            applyDiscover()
        }
    }
    LaunchedEffect(filterKey, state.discover, state.discoverPage, state.discoverKind, state.discoverFilters) {
        if (state.discoverKind == kind && state.discoverFilters[kind] == filter) {
            if (state.discoverPage <= 1) items = state.discover.distinctBy { it.mobileKey() }
            else if (items.isNotEmpty()) items = (items + state.discover).distinctBy { it.mobileKey() }
        }
    }

    val years = remember(currentYear) { listOf("" to "全部年份") + (currentYear downTo currentYear - 7).map { "$it" to "$it" } }
    val regions = remember { listOf("" to "全部地区", "CN" to "中国大陆", "TW" to "中国台湾", "JP" to "日本", "KR" to "韩国", "US" to "美国", "GB" to "英国", "FR" to "法国") }
    val sorts = remember(kind) {
        listOf("popularity.desc" to "综合热度", "vote_average.desc" to "评分最高", (if (kind == "movie") "primary_release_date.desc" else "first_air_date.desc") to "最新")
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = mobileGridColumns(LocalMobileTablet.current, maxWidth.value)
        MobileList(refreshing = state.loadingDiscover && state.discoverPage <= 1 && items.isNotEmpty(), onRefresh = { applyDiscover(page = 1) }) {
            item("discover-filters", "slab") {
                DiscoverFilterCard(
                    kind, genre, region, year, sort, regions, years, sorts,
                    onKind = { k -> kind = k; genre = ""; sort = "popularity.desc"; applyDiscover(k = k, g = "", s = "popularity.desc") },
                    onReset = { genre = ""; region = ""; year = ""; sort = "popularity.desc"; applyDiscover(g = "", r = "", y = "", s = "popularity.desc") },
                    onGenre = { genre = it; applyDiscover(g = it) }, onRegion = { region = it; applyDiscover(r = it) },
                    onYear = { year = it; applyDiscover(y = it) }, onSort = { sort = it; applyDiscover(s = it) },
                )
            }
            item("discover-head", "heading") { IrisSectionHeader("筛选结果（${items.size}）", subtitle = if (state.loadingDiscover) "正在筛选加载…" else null) }
            if (state.loadingDiscover && items.isNotEmpty()) item("discover-loading-banner", "status") { IrisStatusBanner("正在更新筛选结果…") }
            when {
                items.isNotEmpty() -> mobilePosterRows(items, columns, "discover-result", open)
                loading -> mobilePosterSkeletonRows(columns, "discover-result")
                else -> item("discover-empty", "status") { IrisEmptyState("当前组合暂无匹配作品", description = "可尝试调整筛选或点击上方「重置」。") }
            }
            if (state.discoverPage < state.discoverTotalPages) {
                item("discover-more", "actions") {
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                        LiquidGlassButton(
                            if (state.loadingDiscover) "加载中…" else "加载更多（${state.discoverPage}/${state.discoverTotalPages}）",
                            { applyDiscover(page = state.discoverPage + 1) }, compact = true, enabled = !state.loadingDiscover,
                        )
                    }
                }
            }
        }
    }
}

private fun discoverFilter(genre: String, region: String, year: String, sort: String): JsonObject =
    obj("withGenres" to genre.ifBlank { null }, "year" to year.toIntOrNull(), "sortBy" to sort,
        "extra" to if (region.isBlank()) obj() else obj("with_origin_country" to region))

@Composable
private fun DiscoverFilterCard(
    kind: String, genre: String, region: String, year: String, sort: String,
    regions: List<Pair<String, String>>, years: List<Pair<String, String>>, sorts: List<Pair<String, String>>,
    onKind: (String) -> Unit, onReset: () -> Unit, onGenre: (String) -> Unit, onRegion: (String) -> Unit, onYear: (String) -> Unit, onSort: (String) -> Unit,
) {
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item("m-tv") { LiquidGlassButton("剧集 / 纪录 / 综艺", { onKind("tv") }, selected = kind == "tv", compact = true) }
                item("m-mv") { LiquidGlassButton("电影", { onKind("movie") }, selected = kind == "movie", compact = true) }
                item("m-reset") { LiquidGlassButton("重置", onReset, compact = true) }
            }
            MobileFilterPillRow(genreChoices(kind), genre, onGenre)
            MobileFilterPillRow(regions, region, onRegion)
            MobileFilterPillRow(years, year, onYear)
            MobileFilterPillRow(sorts, sort, onSort)
        }
    }
}

@Composable
internal fun MobileFilterPillRow(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options, key = { it.first }) { (value, label) ->
            LiquidGlassButton(label, { onSelect(value) }, selected = value == selected, compact = true)
        }
    }
}

private fun genreChoices(kind: String) = listOf("" to "全部类型", "16" to "动画", "35" to "喜剧", "18" to "剧情", "99" to "纪录片") +
    if (kind == "movie") listOf("28" to "动作", "878" to "科幻", "10749" to "爱情", "9648" to "悬疑")
    else listOf("10759" to "动作冒险", "10765" to "科幻奇幻", "10764" to "综艺与真人秀", "9648" to "悬疑")

@Composable
internal fun MobileFilterChoices(label: String, values: List<Pair<String, String>>, selected: String, select: (String) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    MobileActions { values.forEach { (value, text) -> MobileChip(text, value == selected) { select(value) } } }
}

@Composable
internal fun MobileCatalogDetail(
    model: IrisAppViewModel, routeKey: JsonObject, routeSeed: JsonObject?, openDetail: (JsonObject) -> Unit, findSource: (String) -> Unit,
) {
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val matchesRoute = catalog.detailKey == routeKey
    val result = catalog.detail?.takeIf { matchesRoute } ?: obj()
    val detailError = catalog.detailError.takeIf { matchesRoute }
    val loadingCore = !matchesRoute || catalog.loadingDetail
    val sections = if (matchesRoute) catalog.loadingDetailSections else emptySet()
    val seed = routeSeed ?: catalog.detailSeed.takeIf { matchesRoute }
    if (result.isEmpty() && seed == null && detailError != null && !loadingCore && sections.isEmpty()) {
        MobileList {
            item("detail-error", "status") { IrisErrorRetryCard(detailError.message, "重试读取", model.catalog::retryDetail) }
        }
        return
    }
    val detail = result.child("detail").takeIf { it.isNotEmpty() } ?: result
    val personDetail = detail.child("person").takeIf(JsonObject::isNotEmpty) ?: result.child("person")
    val loadedItem = detail.child("item").takeIf(JsonObject::isNotEmpty) ?: personDetail.takeIf(JsonObject::isNotEmpty) ?: detail
    val key = loadedItem.child("key").takeIf(JsonObject::isNotEmpty) ?: seed?.child("key")?.takeIf(JsonObject::isNotEmpty) ?: routeKey
    val item = JsonObject(seed.orEmpty() + loadedItem.filterValues { it != JsonNull && it != JsonPrimitive("") } + ("key" to key))
    val isPerson = key.text("kind") in setOf("person", "character")
    val isBgm = key.text("provider") == "bangumi"
    val favorite = library.catalogFavorites.any { it.child("key") == key }
    val ambient = LocalMobileAmbient.current
    val artwork = detail.text("backdropUrl").ifBlank { item.backdrop().orEmpty() }.ifBlank { null }
    val stillEntries = remember(detail, artwork) { buildStillEntries(detail, artwork) }
    var activeStillIndex by remember(key) { mutableStateOf<Int?>(null) }
    var selectedEpisodeType by rememberSaveable(key.toString()) { mutableStateOf<Int?>(null) }
    val episodes = (result.items("episodes") + detail.items("episodes")).distinctBy(::episodeKey)
    val episodeType = selectedEpisodeType ?: if (episodes.any { it.number("epType") == 0L }) 0 else 1
    LaunchedEffect(ambient, artwork, isPerson) { ambient?.image = if (isPerson) null else artwork }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tablet = LocalMobileTablet.current
        val columns = mobileGridColumns(tablet, maxWidth.value)
        MobileList {
            val errors = (detail.items("partialErrors") + result.items("partialErrors")).distinct()
            if (detailError != null || errors.isNotEmpty()) item("detail-warning", "status") {
                IrisStatusBanner(detailError?.message ?: "部分资料读取失败", tone = IrisStatusTone.Warning)
            }
            if (isPerson) {
                item("person-card", "person") { PersonHeaderCard(item, personDetail, detail, loadingCore) }
                val works = (detail.items("appearances") + detail.items("subjects") + detail.items("related") + result.items("subjects"))
                    .map { it.child("item").takeIf(JsonObject::isNotEmpty) ?: it }.distinctBy { it.mobileKey() }
                when {
                    works.isNotEmpty() -> {
                        item("person-works-head", "heading") { IrisSectionHeader("关联作品（${works.size}）") }
                        mobilePosterRows(works, columns, "person-works", openDetail)
                    }
                    loadingCore || "subjects" in sections -> {
                        item("person-works-head", "heading") { IrisSectionHeader("关联作品") }
                        mobilePosterSkeletonRows(columns, "person-works")
                    }
                }
            } else {
                val toggleFav = { model.library.setCatalogFavorite(item.with("title" to item.displayName(), "posterUrl" to item.poster()), !favorite); Unit }
                val ratings = detail.child("ratingCounts")
                val showRatings = ratings.isNotEmpty() || (isBgm && loadingCore)
                val openPoster = { if (stillEntries.isNotEmpty()) activeStillIndex = 0 }
                if (tablet) {
                    item("detail-top", "grid") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                WorkHeaderRow(item, detail, isBgm, loadingCore, openPoster)
                                if (item.hasMobileTitle()) WorkActionRow(item, favorite, findSource, toggleFav)
                                WorkSynopsisCard(item, detail, loadingCore)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                ProgressiveWorkKvCard(item, detail, result, isBgm, loadingCore)
                                if (showRatings) ProgressiveBangumiRatings(ratings)
                            }
                        }
                    }
                } else {
                    val headerKey = if (loadingCore && !item.hasMobileTitle() && item.poster() == null) "skel-detail-header" else "detail-header"
                    item(headerKey, "header") { WorkHeaderRow(item, detail, isBgm, loadingCore, openPoster) }
                    if (item.hasMobileTitle()) item("detail-actions", "actions") { WorkActionRow(item, favorite, findSource, toggleFav) }
                    item("detail-synopsis", "synopsis") { WorkSynopsisCard(item, detail, loadingCore) }
                    item(if (loadingCore) "skel-detail-kv" else "detail-kv", "kv") { ProgressiveWorkKvCard(item, detail, result, isBgm, loadingCore) }
                    if (showRatings) item(if (ratings.isEmpty()) "skel-detail-ratings" else "detail-ratings", "ratings") { ProgressiveBangumiRatings(ratings) }
                }
                if (stillEntries.isNotEmpty()) {
                    item("stills-head", "heading") { IrisSectionHeader("剧照与预告片（点击放大）") }
                    item("stills-rail", "rail") { StillsRail(stillEntries, item.displayName()) { activeStillIndex = it } }
                }
                catalogPeopleRail(detail, result, isBgm, loadingCore || "characters" in sections || "persons" in sections, openDetail)
                catalogChaptersRail(episodes, item.displayName(), episodeType, { selectedEpisodeType = it }, findSource, isBgm && (loadingCore || "episodes" in sections))
                catalogRelatedRail(detail, result, loadingCore || "related" in sections, openDetail)
            }
        }
    }

    val stillIdx = activeStillIndex
    if (stillIdx != null && stillEntries.isNotEmpty()) StillPreviewPanel(stillEntries, stillIdx, item.displayName(), { activeStillIndex = it }, findSource)
}

@Composable
private fun StillPreviewPanel(
    entries: List<StillEntry>, stillIdx: Int, workTitle: String, onIndexChange: (Int?) -> Unit, findSource: (String) -> Unit,
) {
    val safeIdx = stillIdx.coerceIn(0, entries.lastIndex)
    val entry = entries[safeIdx]
    MobilePanel(entry.caption.ifBlank { workTitle }, { onIndexChange(null) }) {
        Text(
            "${if (entry.isTrailer) "▶ 先导预告片帧" else "官方高清剧照"} · ${safeIdx + 1} / ${entries.size}",
            color = IrisTheme.accent.fg, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        )
        IrisMediaPoster(irisUpgradeTmdbImageUrl(entry.imageUrl), entry.caption, Modifier.fillMaxWidth(), aspectRatio = 16f / 9f, cornerRadius = 16.dp, fallbackTitle = workTitle, highRes = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidGlassButton("上一张", { onIndexChange((safeIdx - 1 + entries.size) % entries.size) }, compact = true, enabled = entries.size > 1)
                LiquidGlassButton("下一张", { onIndexChange((safeIdx + 1) % entries.size) }, compact = true, enabled = entries.size > 1)
            }
            LiquidGlassButton("搜正片", { onIndexChange(null); findSource(workTitle) },
                style = LiquidGlassButtonStyle.Accent, leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(13.dp)) }, compact = true)
        }
    }
}

@Composable
private fun WorkHeaderRow(item: JsonObject, detail: JsonObject, isBgm: Boolean, loading: Boolean, onPosterClick: () -> Unit) {
    if (loading && !item.hasMobileTitle() && item.poster() == null) {
        MobileWorkHeaderSkeleton()
        return
    }
    val genres = detail.stringArray("genres").ifEmpty { item.stringArray("genreLabels") }.ifEmpty { item.stringArray("tags") }
    val year = detail.text("airDate", item.text("airDate")).take(4).ifBlank { item.yearLabel() }
    val rank = detail.number("rank", item.number("rank")).takeIf { it > 0 }?.let { "Rank #$it" }
    val cert = detail.text("certification", item.text("certification")).ifBlank { null }
    val metaTop = listOfNotNull(item.formattedRating()?.let { "★ $it" }, rank ?: cert, year.ifBlank { null }).joinToString(" · ")
    val metaSub = listOfNotNull(genres.joinToString(" / ").ifBlank { null }, item.text("statusLabel").ifBlank { null }).joinToString(" · ")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        IrisMediaPoster(item.poster(), item.displayName(), Modifier.width(112.dp).clickable(onClick = onPosterClick),
            aspectRatio = 2f / 3f, cornerRadius = 16.dp, fallbackTitle = item.displayName())
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (isBgm) "BANGUMI 番剧档案 · 不含片源" else "TMDB 影视档案 · 不含片源",
                color = IrisTheme.accent.fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            if (loading && !item.hasMobileTitle()) IrisSkeletonLines(2)
            else Text(item.displayName(), style = MaterialTheme.typography.titleLarge, color = IrisTheme.tokens.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.text("originalTitle").takeIf(String::isNotBlank)?.let {
                Text(it, fontSize = 12.sp, color = IrisTheme.tokens.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (metaTop.isNotBlank()) Text(metaTop, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = IrisTheme.accent.fg)
            if (metaSub.isNotBlank()) Text(metaSub, fontSize = 12.sp, color = IrisTheme.tokens.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WorkActionRow(item: JsonObject, favorite: Boolean, findSource: (String) -> Unit, toggleFavorite: () -> Unit) {
    val reducedMotion = IrisTheme.reducedMotion
    val heartScale = remember(item.mobileKey()) { Animatable(1f) }
    var previousFavorite by remember(item.mobileKey()) { mutableStateOf(favorite) }
    LaunchedEffect(favorite) {
        if (favorite && !previousFavorite && !reducedMotion) {
            heartScale.animateTo(1.26f, tween(130))
            heartScale.animateTo(0.92f, tween(100))
            heartScale.animateTo(1f, tween(110))
        } else if (!favorite) heartScale.snapTo(1f)
        previousFavorite = favorite
    }
    val original = item.text("originalTitle").takeIf { it.isNotBlank() && it != item.displayName() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        LiquidGlassButton("全站搜索片源", { findSource(item.displayName()) }, Modifier.weight(1f),
            style = LiquidGlassButtonStyle.Accent, leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(15.dp)) })
        if (original != null) LiquidGlassButton("原名搜源", { findSource(original) })
        LiquidGlassButton(if (favorite) "已收藏" else "收藏", toggleFavorite, selected = favorite, leadingIcon = {
            Icon(if (favorite) IrisIcons.HeartFilled else IrisIcons.Heart, null,
                Modifier.size(16.dp).graphicsLayer { scaleX = heartScale.value; scaleY = heartScale.value })
        })
    }
}

@Composable
private fun WorkSynopsisCard(item: JsonObject, detail: JsonObject, loading: Boolean) {
    val tagline = detail.text("tagline", item.text("tagline"))
    val overview = detail.text("overview").ifBlank { item.text("overview").ifBlank { item.text("synopsis").ifBlank { item.text("description") } } }
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (tagline.isNotBlank()) Text("「$tagline」", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = IrisTheme.accent.fg)
            if (overview.isBlank() && loading) IrisSkeletonLines(3)
            else Text(overview.ifBlank { "该条资料暂无中文简介，仍可点击上方全站搜片源观看。" },
                fontSize = 13.sp, lineHeight = 20.sp, color = IrisTheme.tokens.textSecondary)
        }
    }
}

@Composable
private fun StillsRail(entries: List<StillEntry>, fallbackTitle: String, onOpen: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(entries, key = { idx, st -> "$idx-${st.imageUrl}-${st.isTrailer}" }) { idx, st ->
            Box(Modifier.width(212.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).clickable { onOpen(idx) }) {
                IrisMediaPoster(st.imageUrl, st.caption, Modifier.matchParentSize(), aspectRatio = 16f / 9f, cornerRadius = 14.dp, fallbackTitle = fallbackTitle)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xBD08080C))))
                Box(
                    Modifier.align(Alignment.TopStart).padding(7.dp).clip(CircleShape)
                        .background(if (st.isTrailer) IrisTheme.accent.solid else Color(0xB809090C))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(if (st.isTrailer) "▶ 预告" else "剧照",
                        color = if (st.isTrailer) IrisTheme.tokens.accentInverseInk else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                if (st.caption.isNotBlank()) {
                    Text(st.caption, Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 6.dp),
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PersonHeaderCard(item: JsonObject, personDetail: JsonObject, detail: JsonObject, loading: Boolean) {
    val avatar = personDetail.text("imageUrl").ifBlank { item.poster().orEmpty() }.ifBlank { null }
    val role = detail.text("role", item.text("role"))
    val sub = listOf(item.text("originalName", item.text("originalTitle")), detail.text("birthPlace", item.text("birthPlace")))
        .filter(String::isNotBlank).joinToString(" · ")
    val bio = personDetail.text("biography").ifBlank { detail.text("overview").ifBlank { item.text("biography", item.text("description")) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), LiquidGlassTier.SLAB) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (avatar == null && loading) IrisSkeletonBox(Modifier.size(76.dp), cornerRadius = 38.dp)
                else IrisMediaPoster(avatar, item.displayName(), Modifier.size(76.dp), aspectRatio = 1f, cornerRadius = 38.dp, fallbackTitle = item.displayName())
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (role.isNotBlank()) Text(role, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = IrisTheme.accent.fg)
                    if (loading && !item.hasMobileTitle()) IrisSkeletonLines(2)
                    else Text(item.displayName(), style = MaterialTheme.typography.titleLarge, color = IrisTheme.tokens.textPrimary)
                    if (sub.isNotBlank()) Text(sub, fontSize = 12.sp, color = IrisTheme.tokens.textMuted)
                }
            }
        }
        if (bio.isNotBlank()) Text(bio, fontSize = 13.sp, lineHeight = 20.sp, color = IrisTheme.tokens.textSecondary)
        else if (loading) IrisSkeletonLines(3)
    }
}

private fun LazyListScope.catalogPeopleRail(detail: JsonObject, result: JsonObject, isBgm: Boolean, loading: Boolean, open: (JsonObject) -> Unit) {
    val raw = (detail.items("credits") + result.items("characters") + result.items("persons") + result.items("counterparts"))
        .mapNotNull { entry ->
            val person = entry.child("person").takeIf { it.child("key").isNotEmpty() }
                ?: entry.child("character").takeIf { it.child("key").isNotEmpty() } ?: return@mapNotNull null
            entry to person
        }.distinctBy { it.second.mobileKey() }
    if (raw.isEmpty() && !loading) return
    item("people-head", "heading") { IrisSectionHeader(if (isBgm) "角色与声优" else "主要演职人员") }
    if (raw.isEmpty()) {
        item("skel-detail-people", "skeleton") { IrisSkeletonAvatarRow() }
        return
    }
    item("people-rail", "cast-rail") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(raw, key = { it.second.mobileKey() }) { (entry, person) ->
                val role = entry.text("character", entry.text("role", entry.text("relation")))
                val seed = if (role.isBlank()) person else person.with("role" to role)
                Column(Modifier.width(86.dp).clickable { open(seed) }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    IrisMediaPoster(person.text("imageUrl").ifBlank { person.poster() }, person.displayName(), Modifier.size(62.dp),
                        aspectRatio = 1f, cornerRadius = 31.dp, fallbackTitle = person.displayName())
                    Text(person.displayName(), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (role.isNotBlank()) Text(role, color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun LazyListScope.catalogChaptersRail(entries: List<JsonObject>, workTitle: String, epType: Int, selectType: (Int) -> Unit, findSource: (String) -> Unit, loading: Boolean) {
    val episodes = entries.filter { it.number("epType", -1) in 0L..1L }
    if (episodes.isEmpty()) {
        if (loading) {
            item("chapters-head", "heading") { IrisSectionHeader("章节目录") }
            item("skel-detail-chapters", "skeleton") { IrisSkeletonChipRow(6) }
        }
        return
    }
    item("chapters-head", "heading") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IrisSectionHeader("章节目录（点击携名搜源）")
            IrisSegmentedPills(listOf(0, 1), epType, selectType, { if (it == 0) "正片 EP" else "特别篇 SP" }, Modifier.width(210.dp))
        }
    }
    val visible = episodes.filter { it.number("epType") == epType.toLong() }
    item("chapters-rail", "rail") {
        if (visible.isEmpty()) {
            if (loading) IrisSkeletonChipRow(6) else IrisEmptyState("暂无章节")
        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visible, key = ::episodeKey) { ep ->
                val num = ep.text("ep", ep.text("sort"))
                val name = ep.text("nameCn").ifBlank { ep.text("name") }
                val label = listOf(if (epType == 1) "SP$num" else "EP $num", name).filter(String::isNotBlank).joinToString(" · ")
                LiquidGlassButton(label, { findSource(workTitle) }, compact = true)
            }
        }
    }
}

private fun episodeKey(episode: JsonObject) = "ep-${episode.text("epType")}-${episode.text("id")}-${episode.text("sort")}"

private fun LazyListScope.catalogRelatedRail(detail: JsonObject, result: JsonObject, loading: Boolean, open: (JsonObject) -> Unit) {
    val works = (detail.items("related") + result.items("recommendations") + result.items("similar") +
        result.items("relatedSubjects") + result.items("collections"))
        .map { it.child("item").takeIf(JsonObject::isNotEmpty) ?: it }.distinctBy { it.mobileKey() }
    if (works.isEmpty() && !loading) return
    item("related-head", "heading") { IrisSectionHeader("关联推荐") }
    if (works.isNotEmpty()) {
        item("related-rail", "rail") { MobileCatalogRail(works, ranked = false, showRating = true, open = open) }
    } else item("skel-detail-related", "skeleton") { IrisSkeletonPosterRow() }
}

private fun buildStillEntries(detail: JsonObject, artwork: String?): List<StillEntry> {
    val stills = (detail.field("stills") as? JsonArray).orEmpty().mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.contentOrNull?.takeIf(String::isNotBlank)?.let { StillEntry(it, "", false) }
            is JsonObject -> el.text("img", el.text("url")).takeIf(String::isNotBlank)?.let { StillEntry(it, el.text("caption"), el.bool("isTrailer")) }
            else -> null
        }
    }
    val trailers = if (!artwork.isNullOrBlank()) {
        detail.items("trailers").map { StillEntry(artwork, it.text("name").ifBlank { "先导预告" }, true) }
    } else emptyList()
    return (trailers + stills).distinctBy { it.imageUrl to it.isTrailer }
}

internal fun LazyListScope.mobilePosterRows(works: List<JsonObject>, columns: Int, namespace: String, open: (JsonObject) -> Unit) {
    works.distinctBy { it.mobileKey() }.chunked(columns).forEach { row ->
        item("$namespace-${row.first().mobileKey()}", "poster-row") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { item -> MobilePosterCard(item, Modifier.weight(1f)) { open(item) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
