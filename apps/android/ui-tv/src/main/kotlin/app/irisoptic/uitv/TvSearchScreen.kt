package app.irisoptic.uitv

import android.view.KeyEvent as NativeKey
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicLong

private val tvRouteSequence = AtomicLong(System.currentTimeMillis())
internal fun nextTvRouteId() = tvRouteSequence.incrementAndGet().toString()

internal class TvSearchInputSession(private val cast: CastPresenter, private val scope: CoroutineScope) {
    private var active: String? = null
    private var command: Job? = null

    fun start(route: String, mode: SearchMode) {
        active = route
        val previous = command
        command = scope.launch { previous?.join(); if (active == route) cast.startSearchInput(route, mode.wireName).join() }
    }

    fun stop(route: String? = active) {
        if (route == null || active != route) return
        active = null
        val previous = command
        val stop = cast.stopSearchInput()
        command = scope.launch {
            stop.join(); previous?.join()
            if (cast.state.value.searchInputSession?.text("routeId") == route) cast.stopSearchInput().join()
        }
    }
}

internal val searchModeLabels = mapOf(SearchMode.SOURCES to "站源", SearchMode.TMDB to "TMDB", SearchMode.BANGUMI to "Bangumi")
private val keys36 = ('A'..'Z').toList() + ('0'..'9').toList()
private val t9Keys = listOf("ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", " ")
private val searchQuickPresets = listOf("潮汐之镜" to "cxzj", "城南旧事" to "cnjs", "Frieren" to "葬送的芙莉莲")

@Composable
internal fun TvSearchScreen(model: IrisAppViewModel, mode: SearchMode, query: String, onMode: (SearchMode) -> Unit,
                            onQuery: (String) -> Unit, openCatalog: (JsonObject) -> Unit, openVodPicker: (JsonObject) -> Unit) {
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val searchInput = remember(model.cast, scope) { TvSearchInputSession(model.cast, scope) }
    var submitted by rememberSaveable { mutableStateOf("") }
    var selectedSite by rememberSaveable { mutableStateOf<String?>(null) }
    var keyboardVisible by rememberSaveable { mutableStateOf(true) }
    var t9 by rememberSaveable { mutableStateOf(false) }
    var retryTmdb by rememberSaveable { mutableStateOf(false) }
    var qrRoute by remember { mutableStateOf<String?>(null) }

    fun stopQr() { val route = qrRoute ?: return; qrRoute = null; searchInput.stop(route) }
    fun submit(text: String, targetMode: SearchMode = mode) {
        onQuery(text); submitted = text; selectedSite = null
        if (text.isBlank()) { model.catalog.resetSearch(); model.sourceSearch.cancelSearch() }
        else if (targetMode == SearchMode.SOURCES) { model.sourceSearch.search(text); model.catalog.unifiedSearch(text) }
        else model.catalog.search(targetMode, text)
    }
    fun changeMode(next: SearchMode) {
        if (next == mode) return
        stopQr(); model.catalog.resetSearch(); model.sourceSearch.cancelSearch()
        submitted = ""; selectedSite = null; retryTmdb = false; onMode(next)
    }
    fun updateQuery(text: String) {
        if (text != query && source.pendingQuery != null) model.sourceSearch.cancelSearch()
        onQuery(text)
    }

    LaunchedEffect(Unit) { if (query.isNotBlank() && submitted.isBlank()) submit(query) }
    LaunchedEffect(catalog.tmdbKeyMissing, mode) {
        if (retryTmdb && mode == SearchMode.TMDB && !catalog.tmdbKeyMissing) { retryTmdb = false; submit(query) }
    }
    LaunchedEffect(query, mode) { model.catalog.suggestTitles(mode, query) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onStop by rememberUpdatedState(::stopQr)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) onStop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); onStop() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == NativeKey.ACTION_DOWN && native.keyCode == NativeKey.KEYCODE_DEL && query.isNotEmpty()) {
                    updateQuery(query.dropLast(1))
                    true
                } else false
            }
            .padding(top = 104.dp, start = 56.dp, end = 56.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        TvSearchTopBar(mode, query, keyboardVisible, ::changeMode, { keyboardVisible = !keyboardVisible },
            { val route = nextTvRouteId(); qrRoute = route; searchInput.start(route, mode) },
            { updateQuery("") }, { submit(query) })
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            if (keyboardVisible) TvSearchKeyboard(query, t9, { t9 = !t9 }, ::updateQuery) { submit(it) }
            TvSearchResults(model, mode, query, submitted, selectedSite, catalog, source, library,
                Modifier.weight(1f).fillMaxHeight(), { selectedSite = it }, openCatalog, openVodPicker, { submit(it) },
                { val q = query; changeMode(SearchMode.SOURCES); submit(q, SearchMode.SOURCES) }, { retryTmdb = query.isNotBlank() })
        }
    }
    qrRoute?.let { route ->
        TvSearchQrDialog(model.cast, route, mode, ::stopQr, { searchInput.stop(route) }) { text -> submit(text); stopQr() }
    }
}

@Composable
private fun TvSearchTopBar(mode: SearchMode, query: String, keyboardVisible: Boolean, onMode: (SearchMode) -> Unit,
                           onToggleKeyboard: () -> Unit, onOpenQr: () -> Unit, onClear: () -> Unit, onSearch: () -> Unit) {
    val tokens = IrisTheme.tokens
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), LiquidGlassTier.SLAB) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(IrisIcons.Search, null, Modifier.size(22.dp), tint = if (query.isBlank()) tokens.textMuted else tokens.textPrimary)
                Text(query.ifBlank { "输入片名首字母、或用手机扫码发送任意语言片名" },
                    color = if (query.isBlank()) tokens.textMuted else tokens.textPrimary,
                    fontSize = if (query.isBlank()) 17.sp else 22.sp,
                    fontWeight = if (query.isBlank()) FontWeight.Normal else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (query.isNotEmpty()) LiquidGlassSurface(shape = CircleShape, accentTint = tokens.infoBg) {
                    Text("${query.length} 字", Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        color = tokens.textSecondary, style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                searchModeLabels.forEach { (value, label) -> TvAction(label, id = "mode" to value, selected = mode == value) { onMode(value) } }
                TvAction(if (keyboardVisible) "收起键盘" else "展开键盘", id = "toggle-keyboard", selected = keyboardVisible, onClick = onToggleKeyboard)
                TvAction("手机扫码传词", id = "lan-qr", onClick = onOpenQr)
                if (query.isNotEmpty()) TvAction("清空", id = "clear", onClick = onClear)
                TvAction("立即搜索", id = "submit", enabled = query.isNotBlank(), selected = query.isNotBlank(), onClick = onSearch)
            }
        }
    }
}

@Composable
private fun TvSearchKeyboard(query: String, t9: Boolean, onToggleT9: () -> Unit, onQuery: (String) -> Unit, onSubmit: (String) -> Unit) {
    var previous by remember { mutableIntStateOf(-1) }
    var lastPress by remember { mutableLongStateOf(0L) }
    var cycle by remember { mutableIntStateOf(0) }
    LiquidGlassSurface(Modifier.width(360.dp).fillMaxHeight(), RoundedCornerShape(24.dp), LiquidGlassTier.SLAB) {
        TvColumn(Modifier.fillMaxSize().padding(14.dp), reportScroll = false) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvAction("26键+数字", Modifier.weight(1f), id = "kb-36", selected = !t9) { if (t9) onToggleT9() }
                TvAction("T9 九宫格", Modifier.weight(1f), id = "kb-t9", selected = t9) { if (!t9) onToggleT9() }
            }
            if (t9) {
                t9Keys.chunked(3).forEachIndexed { row, buttons ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        buttons.forEachIndexed { col, group ->
                            val index = row * 3 + col
                            TvAction("${if (index == 8) 0 else index + 2} ${if (index == 8) "空格" else group}",
                                Modifier.weight(1f), id = "t9" to index) {
                                val now = android.os.SystemClock.elapsedRealtime()
                                val replace = index == previous && now - lastPress < 700 && query.isNotEmpty() && index != 8
                                cycle = if (replace) (cycle + 1) % group.length else 0
                                onQuery((if (replace) query.dropLast(1) else query) + group[cycle].lowercaseChar())
                                previous = index; lastPress = now
                            }
                        }
                    }
                }
            } else keys36.chunked(6).forEach { rowKeys ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowKeys.forEach { ch -> TvAction(ch.toString(), Modifier.weight(1f), id = "key-$ch") { onQuery(query + ch.lowercaseChar()) } }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvAction("退格", Modifier.weight(1f), id = "kb-back") { onQuery(query.dropLast(1)) }
                TvAction("空格", Modifier.weight(1f), id = "kb-space") { onQuery("$query ") }
                TvAction("搜索", Modifier.weight(1f), id = "kb-search", enabled = query.isNotBlank(), selected = query.isNotBlank()) { onSubmit(query) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(searchQuickPresets, key = { it.first }) { (title, hint) ->
                    TvAction(hint, id = "preset-$hint") { onSubmit(title) }
                }
            }
        }
    }
}

@Composable
private fun TvSearchResults(model: IrisAppViewModel, mode: SearchMode, query: String, submitted: String, selectedSite: String?,
                            catalog: CatalogState, source: SourceSearchState, library: LibraryState, modifier: Modifier,
                            onSelectSite: (String?) -> Unit, openCatalog: (JsonObject) -> Unit, openVodPicker: (JsonObject) -> Unit,
                            submit: (String) -> Unit, fallbackToSources: () -> Unit, markRetryTmdb: () -> Unit) {
    val listState = rememberLazyListState()
    val focusScope = LocalTvFocus.current
    val reduced = IrisTheme.motion.reduced
    LaunchedEffect(focusScope?.scrollToTopRequest) {
        if ((focusScope?.scrollToTopRequest ?: 0) > 0) {
            if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
        }
    }
    LazyColumn(modifier, state = listState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (catalog.suggestions.isNotEmpty()) item(key = "suggestions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IrisSectionHeader("联想候选")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(catalog.suggestions.distinctBy { it.catalogId() }, key = { it.catalogId().joinToString("/") }) { item ->
                        TvAction(item.tvName(), id = "suggestion" to item.catalogId()) {
                            if (mode == SearchMode.SOURCES) submit(item.tvName()) else openCatalog(item)
                        }
                    }
                }
            }
        }
        val hits = if (mode == SearchMode.SOURCES) catalog.unifiedHits else catalog.results
        val metadataLoading = if (mode == SearchMode.SOURCES) catalog.searchingUnified else catalog.searching
        if (hits.isNotEmpty() || metadataLoading) item(key = "metadata-header") {
            IrisSectionHeader("资料库条目", subtitle = "点击进入完整档案、演职员与评分")
        }
        if (hits.isNotEmpty()) {
            items(hits.distinctBy { it.catalogId() }, key = { "meta:${it.catalogId().joinToString("/")}" }) { item ->
                TvSearchDossierCard(item) { openCatalog(item) }
            }
        } else if (metadataLoading) {
            item(key = "metadata-loading") { IrisSkeletonCardRows(2, 92.dp) }
        }
        if (mode == SearchMode.SOURCES) tvSourceResults(model, submitted, selectedSite, source, library, onSelectSite, openVodPicker)
        else {
            if (!metadataLoading && catalog.emptyResult) item(key = "fallback") { TvAction("用「$query」全站找片源", id = "fallback", onClick = fallbackToSources) }
            if (mode == SearchMode.TMDB && catalog.tmdbKeyMissing) item(key = "configure-tmdb") {
                LaunchedEffect(Unit) { markRetryTmdb() }
                IrisStatusBanner("TMDB API Key 未配置，请前往设置页填写后继续检索", tone = IrisStatusTone.Warning)
            }
        }
        if (query.isBlank() && submitted.isBlank()) item(key = "search-welcome") {
            LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), LiquidGlassTier.SLAB) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("支持拼音首字母、手机扫码传词与多站并发直搜", style = MaterialTheme.typography.titleMedium)
                    Text("异步回包采用焦点锚定保护，不会在浏览途中抢占当前焦点。", color = IrisTheme.tokens.textSecondary)
                    TvActions { searchQuickPresets.forEach { (title, _) -> TvAction(title, id = "welcome-$title") { submit(title) } } }
                }
            }
        }
    }
}

@Composable
private fun TvSearchDossierCard(item: JsonObject, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle("dossier" to item.catalogId(), ambient = item.tvBackdrop())
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val scale by animateFloatAsState(if (focused && !IrisTheme.motion.reduced) 1.015f else 1f, IrisTheme.motion.springOrFast(), label = "dossier")
    val tag = if (item.catalogKey().text("provider") == "bangumi") "Bangumi" else "TMDB"
    val meta = listOfNotNull(tag, item.text("year").takeIf(String::isNotBlank),
        item.text("category", item.text("kindLabel")).takeIf(String::isNotBlank),
        item.text("rating").takeIf(String::isNotBlank)?.let { "★ $it" }).joinToString(" · ")
    val overview = item.text("overview", item.text("description")).ifBlank { "点击进入档案查看演职员、评分与全站片源入口。" }
    LiquidGlassSurface(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }.then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
        RoundedCornerShape(20.dp), LiquidGlassTier.SLAB, focused = focused,
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IrisMediaPoster(item.text("posterUrl", item.text("imageUrl")).ifBlank { null }, item.tvName(),
                Modifier.width(56.dp).height(80.dp), aspectRatio = 56f / 80f, cornerRadius = 10.dp, fallbackTitle = item.tvName())
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.tvName(), color = if (focused) tokens.focusInk else tokens.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, color = if (focused) tokens.focusInk.copy(0.8f) else IrisTheme.accent.fg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(overview, color = if (focused) tokens.focusInk.copy(0.72f) else tokens.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            LiquidGlassSurface(shape = CircleShape, accentTint = if (focused) Color.Black.copy(0.14f) else tokens.infoBg) {
                Text("查看档案 ›", Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    color = if (focused) tokens.focusInk else tokens.textPrimary, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private data class TvSiteResultSummary(
    val siteKey: String, val siteName: String, val status: String, val errorMessage: String, val hits: List<JsonObject>,
) {
    val hasError: Boolean get() = status == "failed" || status == "timedOut" || errorMessage.isNotBlank()
}

private fun JsonObject.toTvSiteSummary(): TvSiteResultSummary {
    val siteKey = text("siteKey")
    val statusObj = child("status")
    val errorObj = statusObj.child("error").takeIf(JsonObject::isNotEmpty) ?: child("error")
    val hits = items("hits").ifEmpty { items("items") }.map { it.child("item").takeIf(JsonObject::isNotEmpty) ?: it }
    val status = statusObj.text("status", text("status")).ifBlank {
        when {
            errorObj.isNotEmpty() -> "failed"
            hits.isEmpty() -> "empty"
            else -> "ready"
        }
    }
    return TvSiteResultSummary(siteKey, text("siteName", siteKey), status, errorObj.text("message"), hits)
}

private fun LazyListScope.tvSourceResults(model: IrisAppViewModel, submitted: String, selectedSite: String?, source: SourceSearchState,
                                         library: LibraryState, onSelectSite: (String?) -> Unit, openVodPicker: (JsonObject) -> Unit) {
    if (source.pendingQuery == submitted && source.pendingQuery != null) {
        item(key = "source-pack-missing") { IrisStatusBanner("当前未激活点播源包，请前往设置安装源包后继续检索「${source.pendingQuery}」", tone = IrisStatusTone.Warning) }
        return
    }
    if (submitted.isBlank() || source.rawQuery != submitted) return
    val sites = source.siteResults.distinctBy { it.text("siteKey") }.map(JsonObject::toTvSiteSummary)
    val visibleSites = if (selectedSite == null) sites else sites.filter { it.siteKey == selectedSite }
    val totalHitCount = sites.sumOf { it.hits.size }
    val hits = visibleSites.flatMap { it.hits }.distinctBy { it.mediaKey() }

    item(key = "sites-header") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            IrisSectionHeader("通用片源并发检索", subtitle = if (source.searching) "各站并发返回中（保持当前焦点不抢焦）" else "共命中 $totalHitCount 条片源（点击右侧选集）")
            if (sites.any { site -> site.hits.any { hit -> hit.tvName().equals(submitted.trim(), true) } }) {
                IrisStatusBanner("已有站点返回精准匹配结果并自动置顶，当前焦点未被抢占", tone = IrisStatusTone.Success)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "site-all") { TvAction("全部站点 ($totalHitCount)", id = "site-all", selected = selectedSite == null) { onSelectSite(null) } }
                items(sites, key = { "site-${it.siteKey}" }) { site ->
                    val badge = when {
                        site.status == "timedOut" -> "超时"
                        site.hasError -> "失败"
                        else -> site.hits.size.toString()
                    }
                    TvAction("${site.siteName} · $badge", id = "site" to site.siteKey, selected = site.siteKey == selectedSite) {
                        onSelectSite(site.siteKey)
                    }
                }
            }
        }
    }
    if (source.searching && sites.isEmpty()) item(key = "source-searching") { IrisSkeletonCardRows(2, 92.dp) }
    val rows = hits.groupBy { it.mediaKey().siteKey }.values.flatMap { it.chunked(2) }
    items(rows, key = { row -> "hit-row:${row.first().mediaKey()}" }) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            row.forEach { hit ->
                TvSourceResultCard(hit, hit.tvName().equals(submitted.trim(), true),
                    library.sourceFavorites.any { it.mediaKey() == hit.mediaKey() }, Modifier.weight(1f)) { openVodPicker(hit) }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    visibleSites.filter { it.hasError || (selectedSite != null && !source.searching && hits.isEmpty()) }.forEach { site ->
        val detailMessage = site.errorMessage.ifBlank {
            when (site.status) {
                "timedOut" -> "${site.siteName} 请求超时，请稍后重试"
                "failed" -> "${site.siteName} 检索失败，请稍后重试"
                else -> "${site.siteName} 暂无可用片源"
            }
        }
        item(key = "retry:${site.siteKey}") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (site.hasError) {
                    IrisStatusBanner(detailMessage, tone = if (site.status == "timedOut") IrisStatusTone.Warning else IrisStatusTone.Error)
                }
                TvAction("重试 ${site.siteName}", id = "retry" to site.siteKey,
                    description = if (site.hasError) "点击重新检索该站点" else detailMessage) { model.sourceSearch.retrySite(site.siteKey) }
            }
        }
    }
}

@Composable
private fun TvSourceResultCard(hit: JsonObject, exactMatch: Boolean, favorite: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle("source-hit" to hit.mediaKey())
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val scale by animateFloatAsState(if (focused && !IrisTheme.motion.reduced) 1.03f else 1f, IrisTheme.motion.springOrFast(), label = "source card")
    val thumb = hit.text("backdropUrl", hit.text("coverUrl", hit.text("posterUrl"))).ifBlank { null }
    val siteName = hit.text("siteName", hit.mediaKey().siteKey)
    val lines = hit.items("lines")
    LiquidGlassSurface(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }.then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
        RoundedCornerShape(20.dp), LiquidGlassTier.SLAB, focused = focused,
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IrisMediaPoster(thumb, hit.tvName(), Modifier.width(120.dp), aspectRatio = 16f / 9f, cornerRadius = 12.dp, fallbackTitle = "$siteName\n${hit.tvName().take(6)}")
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(siteName, color = if (focused) tokens.focusInk else IrisTheme.accent.fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    if (exactMatch) Text("精准匹配", color = if (focused) tokens.focusInk else tokens.success, style = MaterialTheme.typography.labelSmall)
                    if (favorite) Text("已收藏", color = if (focused) tokens.focusInk else IrisTheme.accent.fg, style = MaterialTheme.typography.labelSmall)
                }
                Text(hit.tvName(), color = if (focused) tokens.focusInk else tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(hit.text("remarks").takeIf(String::isNotBlank), lines.size.takeIf { it > 0 }?.let { "共 $it 条线路" }).joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, color = if (focused) tokens.focusInk.copy(0.75f) else tokens.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (lines.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    lines.take(3).forEach { line ->
                        Box(Modifier.clip(CircleShape).background(if (focused) Color.Black.copy(0.14f) else tokens.infoBg).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(line.text("lineName", line.tvName()), color = if (focused) tokens.focusInk else tokens.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSearchQrDialog(cast: CastPresenter, route: String, mode: SearchMode, onDismiss: () -> Unit, onExpire: () -> Unit, onAccept: (String) -> Unit) {
    val state by cast.state.collectAsStateWithLifecycle()
    val gate = remember(route, mode) { TvSearchInputGate() }
    val session = state.searchInputSession?.takeIf { it.text("routeId") == route && it.text("mode") == mode.wireName }
    val currentAccept by rememberUpdatedState(onAccept)
    LaunchedEffect(state.lastAcceptedSearchInput, session) {
        val event = state.lastAcceptedSearchInput ?: return@LaunchedEffect
        if (session == null) return@LaunchedEffect
        val id = event.text("submissionId")
        gate.accept(route, mode, event.text("routeId"), event.text("mode"), id, event.text("text"))?.let { text ->
            cast.consumeSearchInputAccepted(id); currentAccept(text)
        }
    }
    var expired by remember(route) { mutableStateOf(false) }
    LaunchedEffect(session) {
        val expiry = session?.number("expiresAtMs") ?: return@LaunchedEffect
        delay((expiry - System.currentTimeMillis()).coerceAtLeast(0))
        expired = true; onExpire()
    }
    TvDialog("局域网手机扫码传词", onDismiss, initial = "close") {
        val url = session?.text("url").orEmpty()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                expired -> Text("二维码已过期，请关闭后重新打开。", color = IrisTheme.tokens.warning)
                session == null -> Text(state.error?.message ?: "正在打开局域网输入…", color = IrisTheme.tokens.textSecondary)
                else -> {
                    TvQr(url, Modifier.size(172.dp).clip(RoundedCornerShape(12.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("同一局域网下用手机扫码访问：", style = MaterialTheme.typography.labelLarge)
                        Text(url, color = IrisTheme.accent.fg, style = MaterialTheme.typography.bodySmall)
                        Text("可输入或粘贴任意语言完整片名直接发送到电视搜索框。", color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvQr(url: String, modifier: Modifier = Modifier.size(240.dp)) {
    val matrix = remember(url) { TvQrEncoder.encode(url) }
    if (matrix == null) { Text("二维码生成失败，请重新获取授权地址。"); return }
    Canvas(modifier.background(Color.White).semantics { contentDescription = "手机扫码二维码" }) {
        val unit = kotlin.math.floor(size.minDimension / (matrix.size + 8))
        val origin = (size.minDimension - unit * matrix.size) / 2
        matrix.forEachIndexed { y, row ->
            row.forEachIndexed { x, dark -> if (dark) drawRect(Color.Black, Offset(origin + x * unit, origin + y * unit), Size(unit, unit)) }
        }
    }
}
