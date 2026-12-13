package app.irisoptic.uitv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.obj
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisAppViewModel
import kotlinx.serialization.json.JsonObject
import java.util.Calendar

@Composable
internal fun TvDiscoverScreen(model: IrisAppViewModel, preset: String, open: (JsonObject) -> Unit) {
    val state by model.catalog.state.collectAsStateWithLifecycle()
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    var kind by rememberSaveable(preset) { mutableStateOf(if (preset == "movie") "movie" else "tv") }
    var genre by rememberSaveable(preset) { mutableStateOf(when (preset) { "doc", "documentary" -> "99"; "variety" -> "10764"; else -> "" }) }
    var region by rememberSaveable(preset) { mutableStateOf("") }
    var year by rememberSaveable(preset) { mutableStateOf("") }
    var sort by rememberSaveable(preset) { mutableStateOf("popularity.desc") }
    var initialized by rememberSaveable(preset) { mutableStateOf(false) }

    fun apply(k: String = kind, g: String = genre, r: String = region, y: String = year, s: String = sort, page: Int = 1) {
        val extra = if (r.isBlank()) obj() else obj("with_origin_country" to r)
        model.catalog.discover(k, obj("withGenres" to g.ifBlank { null }, "year" to y.toIntOrNull(), "sortBy" to s, "extra" to extra), page)
    }
    LaunchedEffect(preset) { if (!initialized) { initialized = true; apply() } }

    val filterKey = "$kind|$genre|$region|$year|$sort"
    var items by remember(filterKey) { mutableStateOf<List<JsonObject>>(emptyList()) }
    LaunchedEffect(filterKey, state.discover, state.discoverPage, state.discoverKind) {
        if (state.discoverKind == kind) {
            items = if (state.discoverPage <= 1) state.discover else (items + state.discover).distinctBy { it.catalogId() }
        }
    }
    val genres = remember(kind) {
        listOf("" to "全部", "16" to "动画", "35" to "喜剧", "18" to "剧情", "99" to "纪录片") +
            if (kind == "movie") listOf("28" to "动作", "878" to "科幻", "10749" to "爱情", "9648" to "悬疑")
            else listOf("10759" to "动作冒险", "10765" to "科幻奇幻", "10764" to "综艺", "9648" to "悬疑")
    }
    val regions = remember { listOf("" to "全部地区", "CN" to "中国大陆", "TW" to "中国台湾", "JP" to "日本", "KR" to "韩国", "US" to "美国", "GB" to "英国", "FR" to "法国") }
    val years = remember(currentYear) { listOf("" to "全部年份") + (currentYear downTo currentYear - 6).map { "$it" to "$it" } }
    val sorts = remember(kind) { listOf("popularity.desc" to "热门优先", "vote_average.desc" to "评分最高", (if (kind == "movie") "primary_release_date.desc" else "first_air_date.desc") to "最新") }

    fun reset() {
        genre = ""; region = ""; year = ""; sort = "popularity.desc"
        apply(g = "", r = "", y = "", s = "popularity.desc")
    }
    TvLazyColumn(Modifier.fillMaxSize().padding(top = 104.dp, start = 56.dp, end = 56.dp, bottom = 48.dp)) {
        item(key = "discover-header", contentType = "header") {
            TvDiscoverHeader(
                "TMDB ${if (kind == "movie") "MOVIE" else "TV"} DISCOVER · 独立分类索引",
                if (state.loadingDiscover) "正在筛选加载…" else "共 ${items.size} 部${if (kind == "movie") "电影" else "剧集 / 纪录 / 综艺"}",
                ::reset,
            )
        }
        item(key = "discover-filters", contentType = "filters") {
            LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(26.dp), LiquidGlassTier.SLAB) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvFilterRow("媒体", listOf("tv" to "剧集 / 纪录 / 综艺", "movie" to "电影"), kind, "disc-m") { kind = it; genre = ""; sort = "popularity.desc"; apply(k = it, g = "", s = "popularity.desc") }
                    TvFilterRow("类型", genres, genre, "disc-g") { genre = it; apply(g = it) }
                    TvFilterRow("地区", regions, region, "disc-r") { region = it; apply(r = it) }
                    TvFilterRow("年份", years, year, "disc-y") { year = it; apply(y = it) }
                    TvFilterRow("排序", sorts, sort, "disc-s") { sort = it; apply(s = it) }
                }
            }
        }
        if (state.loadingDiscover && items.isNotEmpty()) {
            item(key = "discover-updating", contentType = "status") { IrisStatusBanner("正在更新筛选结果…") }
        }
        if ((state.loadingDiscover || !initialized) && items.isEmpty()) {
            item(key = "discover-loading", contentType = "loading") {
                TvPosterGridSkeleton(TvDiscoverColumns)
            }
        } else {
            tvPosterGridItems(items, "discover", open, ::reset)
        }
        if (state.discoverPage < state.discoverTotalPages) {
            item(key = "discover-load-more", contentType = "action") {
                val moreHandle = rememberTvFocusHandle("discover-load-more")
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LiquidGlassButton(
                        if (state.loadingDiscover) "加载中…" else "加载更多（${state.discoverPage}/${state.discoverTotalPages}）",
                        { apply(page = state.discoverPage + 1) },
                        moreHandle.modifier,
                        enabled = !state.loadingDiscover,
                        compact = true,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TvAnimeDiscoverScreen(model: IrisAppViewModel, open: (JsonObject) -> Unit) {
    val state by model.catalog.state.collectAsStateWithLifecycle()
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    var season by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("") }
    fun apply(t: String = tag, y: String = year, s: String = season, o: String = sort) {
        model.catalog.browseAnime(t, y.toIntOrNull(), s, o)
    }
    val seasons = remember { listOf("" to "全年", "winter" to "冬季", "spring" to "春季", "summer" to "夏季", "autumn" to "秋季") }
    val years = remember(currentYear) { listOf("" to "全部年份") + (currentYear downTo currentYear - 3).map { "$it" to "$it" } }
    val tags = remember { listOf("" to "全部", "TV" to "TV", "剧场版" to "剧场版", "OVA" to "OVA", "原创" to "原创", "科幻" to "科幻", "奇幻" to "奇幻", "校园" to "校园") }
    val sorts = remember { listOf("" to "默认排序", "rank" to "评分排行", "date" to "放送日期") }

    fun reset() {
        season = ""; year = ""; tag = ""; sort = ""
        apply("", "", "", "")
    }
    TvLazyColumn(Modifier.fillMaxSize().padding(top = 104.dp, start = 56.dp, end = 56.dp, bottom = 48.dp)) {
        item(key = "anime-header", contentType = "header") {
            TvDiscoverHeader(
                "BANGUMI SUBJECT INDEX · 独立番剧筛选",
                if (state.loadingAnimeBrowse) "正在筛选加载…" else "共 ${state.anime.size} 部动画",
                ::reset,
            )
        }
        item(key = "anime-filters", contentType = "filters") {
            LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(26.dp), LiquidGlassTier.SLAB) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvFilterRow("季度与年份", seasons, season, "adisc-s", years, year, "adisc-y", onExtraSelect = { year = it; apply(y = it) }) { season = it; apply(s = it) }
                    TvFilterRow("题材标签", tags, tag, "adisc-t") { tag = it; apply(t = it) }
                    TvFilterRow("排序", sorts, sort, "adisc-o") { sort = it; apply(o = it) }
                }
            }
        }
        if (state.loadingAnimeBrowse && state.anime.isNotEmpty()) {
            item(key = "anime-updating", contentType = "status") { IrisStatusBanner("正在更新番剧筛选结果…") }
        }
        if (state.loadingAnimeBrowse && state.anime.isEmpty()) {
            item(key = "anime-loading", contentType = "loading") {
                TvPosterGridSkeleton(TvDiscoverColumns)
            }
        } else {
            tvPosterGridItems(state.anime, "anime-discover", open, ::reset)
        }
    }
}

@Composable
private fun TvDiscoverHeader(sub: String, title: String, onReset: () -> Unit) {
    val tokens = IrisTheme.tokens
    val resetHandle = rememberTvFocusHandle("disc-reset")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(sub, color = tokens.accentFor(IrisTheme.realm).fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
            Text(title, color = tokens.textPrimary, fontSize = 36.sp, fontWeight = FontWeight.Medium)
        }
        LiquidGlassButton("重置条件", onReset, resetHandle.modifier, compact = true)
    }
}

@Composable
private fun TvFilterRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    idPrefix: String,
    extraOptions: List<Pair<String, String>> = emptyList(),
    extraSelected: String = "",
    extraPrefix: String = "",
    onExtraSelect: (String) -> Unit = {},
    onSelect: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(84.dp), color = IrisTheme.tokens.textMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(options, key = { idx, opt -> "$idPrefix-$idx-${opt.first}" }) { idx, (value, text) ->
                val h = rememberTvFocusHandle("$idPrefix-$idx")
                LiquidGlassButton(text, { onSelect(value) }, h.modifier, selected = selected == value, compact = true)
            }
            itemsIndexed(extraOptions, key = { idx, opt -> "$extraPrefix-$idx-${opt.first}" }) { idx, (value, text) ->
                val h = rememberTvFocusHandle("$extraPrefix-$idx")
                LiquidGlassButton(text, { onExtraSelect(value) }, h.modifier, selected = extraSelected == value, compact = true)
            }
        }
    }
}

@Composable
internal fun TvLazyColumn(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reportScroll: Boolean = true,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(14.dp),
    content: LazyListScope.() -> Unit,
) {
    val scope = LocalTvFocus.current
    val engine = LocalTvFocusEngine.current
    val route = scope?.route
    val initialScroll = remember(route, engine, reportScroll) {
        if (reportScroll && route != null) engine?.scrollMemory?.get(route) ?: 0 else 0
    }
    val state = rememberLazyListState(initialScroll ushr 16, initialScroll and 0xFFFF)
    val reportDepth = LocalTvDeepScroll.current
    val deep by remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 120 }
    }
    if (reportScroll) LaunchedEffect(deep) { reportDepth(deep) }
    if (reportScroll && route != null && engine != null) {
        LaunchedEffect(state, route, engine) {
            snapshotFlow {
                val index = state.firstVisibleItemIndex.coerceAtMost(0x7FFF)
                val offset = state.firstVisibleItemScrollOffset.coerceIn(0, 0xFFFF)
                (index shl 16) or offset
            }.collect { engine.scrollMemory[route] = it }
        }
    }
    val reduced = IrisTheme.motion.reduced
    LaunchedEffect(scope?.scrollToTopRequest) {
        if ((scope?.scrollToTopRequest ?: 0) > 0) {
            if (reduced) state.scrollToItem(0) else state.animateScrollToItem(0)
        }
    }
    LazyColumn(modifier, state = state, contentPadding = contentPadding, verticalArrangement = verticalArrangement, content = content)
}

private const val TvDiscoverColumns = 5

private fun LazyListScope.tvPosterGridItems(
    items: List<JsonObject>, group: String, open: (JsonObject) -> Unit, onReset: () -> Unit,
) {
    val rows = items.distinctBy { it.catalogId() }.chunked(TvDiscoverColumns)
    if (rows.isEmpty()) {
        item(key = "$group-empty", contentType = "empty") { TvEmptyPosterGrid(group, onReset) }
        return
    }
    itemsIndexed(rows, key = { _, row -> "$group-row-${row.first().catalogId()}" }, contentType = { _, _ -> "poster-row" }) { index, row ->
        val spacing = if (index < rows.lastIndex) 10.dp else 0.dp
        TvPosterRow(row, group, open, Modifier.padding(bottom = spacing))
    }
}

@Composable
internal fun TvPosterGrid(items: List<JsonObject>, group: String, open: (JsonObject) -> Unit, onReset: () -> Unit) {
    val entries = remember(items) { items.distinctBy { it.catalogId() } }
    if (entries.isEmpty()) {
        TvEmptyPosterGrid(group, onReset)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        entries.chunked(TvDiscoverColumns).forEach { row -> TvPosterRow(row, group, open) }
    }
}

@Composable
private fun TvEmptyPosterGrid(group: String, onReset: () -> Unit) {
    val h = rememberTvFocusHandle("$group-empty-reset")
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("当前组合条件下暂无匹配作品", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("可尝试调整上方胶囊筛选或重置全部条件", color = IrisTheme.tokens.textMuted, fontSize = 14.sp)
            LiquidGlassButton("重置筛选条件", onReset, h.modifier, style = LiquidGlassButtonStyle.Primary, compact = true)
        }
    }
}

@Composable
private fun TvPosterRow(row: List<JsonObject>, group: String, open: (JsonObject) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        row.forEach { item -> Box(Modifier.weight(1f)) { TvCatalogAction(item, open, group) } }
        repeat(TvDiscoverColumns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}
