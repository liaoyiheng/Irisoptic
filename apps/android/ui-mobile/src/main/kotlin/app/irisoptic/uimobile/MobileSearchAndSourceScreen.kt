package app.irisoptic.uimobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val quickSearchPills = listOf(
    "潮汐之镜" to "潮汐之镜",
    "星穹观测部" to "星穹观测部",
    "竖屏短剧" to "城南旧事",
    "冷门原名" to "Frieren",
)

@Composable
internal fun MobileSearchAndSourceScreen(
    model: IrisAppViewModel,
    mode: SearchMode,
    query: String,
    onMode: (SearchMode) -> Unit,
    onQuery: (String) -> Unit,
    openCatalog: (JsonObject) -> Unit,
    openVodPicker: (JsonObject) -> Unit,
) {
    val catalog by model.catalog.state.collectAsStateWithLifecycle()
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val preview by model.settings.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var tvSheet by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var siteKey by rememberSaveable(source.rawQuery) { mutableStateOf("") }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    val searchRows = remember(source.siteResults, source.searching, source.pack, sort) { sourceRows(source, sort) }

    fun submit(text: String = query) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        focus.clearFocus()
        editing = false
        onQuery(trimmed)
        if (mode != SearchMode.SOURCES) onMode(SearchMode.SOURCES)
        model.catalog.unifiedSearch(trimmed)
        model.sourceSearch.search(trimmed)
    }

    MobileList {
        item("search-bar", "controls") {
            SearchHeaderBar(
                query = query,
                onValueChange = { onQuery(it); editing = true; model.catalog.suggestTitles(SearchMode.SOURCES, it) },
                onSubmit = { submit(query) },
                onQuickSearch = { submit(it) },
                onOpenLanTv = { tvSheet = true },
            )
        }
        if (editing && query.isNotBlank() && catalog.suggestions.isNotEmpty()) {
            item("search-suggestions", "chips") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    catalog.suggestions.take(6).forEach { item ->
                        val title = item.displayName()
                        LiquidGlassButton(title, { submit(title) }, compact = true)
                    }
                }
            }
        }
        if (catalog.unifiedHits.isNotEmpty()) {
            val hits = catalog.unifiedHits.distinctBy { it.mobileKey() }
            val hitsByKey = hits.associateBy { it.child("key") }
            item("source-catalog-title", "heading") { IrisSectionHeader("资料库条目 (${hits.size})") }
            item("source-catalog", "rail") {
                CatalogDossierRail(hits) { key -> hitsByKey[key]?.takeIf { key.isNotEmpty() }?.let(openCatalog) }
            }
        } else if (catalog.searchingUnified) {
            item("source-catalog-title", "heading") { IrisSectionHeader("资料库条目") }
            item("skel-search-catalog", "skeleton") { IrisSkeletonPosterRow(count = 4, cardWidth = 104.dp) }
        }
        if (!source.pack.bool("installed") && !source.searching) {
            item("install-pack", "slab") { SourcePackGuide(model.sourceSearch, source.pendingQuery ?: query.takeIf(String::isNotBlank), preview.preview, source.installingPack) }
        }
        if (mode == SearchMode.SOURCES && source.searching && searchRows.isEmpty()) {
            item("skel-source-search", "skeleton") { IrisSkeletonCardRows(3, 82.dp) }
        } else {
            sourceSearchResults(model.sourceSearch, searchRows, siteKey, sort, source.searching, { siteKey = it }, { sort = it }, openVodPicker)
        }
        if (query.isBlank() && searchRows.isEmpty() && catalog.unifiedHits.isEmpty()) {
            item("search-hint", "hint") {
                Text(
                    "输入关键词即可同时检索 TMDB、Bangumi 与全部点播站点；点击上方「发词给 TV」可将任意文字推送到客厅电视。",
                    color = IrisTheme.tokens.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 20.dp, horizontal = 8.dp),
                )
            }
        }
    }
    if (tvSheet) SendToTvSheet(model.cast, query) { tvSheet = false }
}

@Composable
private fun SearchHeaderBar(
    query: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onQuickSearch: (String) -> Unit,
    onOpenLanTv: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IrisCapsuleInput(
                value = query,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = "搜电影、剧集、番剧或冷门片名…",
                leadingIcon = { Icon(IrisIcons.Search, null, Modifier.size(16.dp)) },
                trailingAction = if (query.isNotEmpty()) {
                    { Icon(IrisIcons.Close, "清空", Modifier.size(16.dp).clickable { onValueChange("") }) }
                } else null,
                onSubmit = onSubmit,
            )
            LiquidGlassButton("搜源", onSubmit, enabled = query.isNotBlank(), style = LiquidGlassButtonStyle.Accent)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiquidGlassButton("发词给 TV", onOpenLanTv, leadingIcon = { Icon(IrisIcons.Qr, null, Modifier.size(14.dp)) }, compact = true)
            quickSearchPills.forEach { (label, target) -> LiquidGlassButton(label, { onQuickSearch(target) }, compact = true) }
        }
    }
}

@Composable
internal fun MobileVodPickerSheet(
    model: IrisAppViewModel,
    scope: String,
    onDismiss: () -> Unit,
    onPlayStarted: () -> Unit,
) {
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val library by model.library.state.collectAsStateWithLifecycle()
    val detail = source.detail
    val seed = source.detailSeed
    val title = detail?.takeIf { it.hasMobileTitle() }?.displayName()
        ?: seed?.takeIf { it.hasMobileTitle() }?.displayName() ?: "选集与换线"
    MobilePanel(title, onDismiss) {
        if (detail == null) {
            val error = source.detailError
            if (!source.loadingDetail && error != null) {
                IrisErrorRetryCard(error.message, "重试读取", model.sourceSearch::retryDetail)
            } else if (source.loadingDetail) {
                MobileVodPickerSkeleton(seed)
            }
            return@MobilePanel
        }
        val mediaKey = detail.child("mediaKey")
        val favorite = library.sourceFavorites.any { it.child("mediaKey") == mediaKey }
        val lines = detail.items("lines")
        val totalEpisodes = lines.firstOrNull()?.items("episodes")?.size ?: 0
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${detail.text("siteName", mediaKey.text("siteKey"))} · 共 $totalEpisodes 集", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.bodySmall)
            LiquidGlassButton(if (favorite) "已藏" else "收藏", { model.library.setSourceFavorite(detail, !favorite) }, selected = favorite,
                leadingIcon = { Icon(if (favorite) IrisIcons.HeartFilled else IrisIcons.Heart, null, Modifier.size(14.dp)) }, compact = true)
        }
        MobileEpisodeChoices(lines) { line, episode ->
            model.sourceSearch.selectEpisode(line, episode, scope)
            onDismiss()
            onPlayStarted()
        }
    }
}

@Composable
internal fun MobileEpisodeChoices(
    lines: List<JsonObject>,
    active: String = "",
    switch: ((JsonObject) -> Unit)? = null,
    pick: (JsonObject, JsonObject) -> Unit,
) {
    if (lines.isEmpty()) { IrisEmptyState("暂无可用线路"); return }
    var lineIndex by rememberSaveable(active, lines.size) { mutableIntStateOf(lines.indexOfFirst { it.text("lineKey") == active }.coerceAtLeast(0)) }
    val line = lines[lineIndex.coerceIn(lines.indices)]
    val episodes = line.items("episodes")
    var page by rememberSaveable(line.text("lineKey")) { mutableIntStateOf(0) }
    var reverse by rememberSaveable { mutableStateOf(false) }
    val pages = remember(episodes, reverse) { episodePages(episodes, reverse) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEachIndexed { index, entry ->
            val panTag = entry.text("panId").takeIf(String::isNotBlank)?.let { " · 网盘" }.orEmpty()
            LiquidGlassButton("${entry.text("lineName", entry.displayName())}$panTag", { lineIndex = index }, selected = index == lineIndex,
                style = if (index == lineIndex) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary, compact = true)
        }
    }
    if (switch != null && line.text("lineKey") != active) LiquidGlassButton("保留进度并换线", { switch(line) }, compact = true)
    if (line.bool("wholeSeasonPlaceholder") || (line.bool("requiresAuth") && episodes.isEmpty())) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(IrisTheme.accent.tint).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("整季共享包 · 授权前仅显示占位", color = IrisTheme.accent.fg, style = MaterialTheme.typography.titleSmall)
            Text("完成网盘授权后，将在本面板原位展开真实选集。", color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
            LiquidGlassButton("授权网盘展开选集", { pick(line, episodes.firstOrNull() ?: obj("episodeKey" to "1", "episodeName" to "第1集")) },
                style = LiquidGlassButtonStyle.Accent, leadingIcon = { Icon(IrisIcons.Cloud, null, Modifier.size(15.dp)) })
        }
        return
    }
    if (pages.size > 1 || episodes.size > 4) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (pages.size > 1) pages.indices.forEach { index ->
                    val label = episodeRange(if (reverse) pages.lastIndex - index else index, episodes.size)
                    LiquidGlassButton(label, { page = index }, selected = index == page,
                        style = if (index == page) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary, compact = true)
                }
            }
            LiquidGlassButton(if (reverse) "倒序 ↓" else "正序 ↑", { reverse = !reverse; page = 0 }, selected = reverse, compact = true)
        }
    }
    val currentItems = pages.getOrNull(page.coerceIn(0, (pages.size - 1).coerceAtLeast(0))).orEmpty()
    if (currentItems.isEmpty()) { IrisEmptyState("该线路暂无可用剧集"); return }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        currentItems.chunked(4).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { episode ->
                    EpisodeGridButton(episode.text("episodeName", episode.displayName()), episode.bool("selected") || episode.bool("active"), Modifier.weight(1f)) {
                        pick(line, episode)
                    }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun EpisodeGridButton(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tokens = IrisTheme.tokens
    val shape = RoundedCornerShape(12.dp)
    val bg = if (active) IrisTheme.accent.solid else if (tokens.isDark) tokens.infoBg else Color.White.copy(alpha = 0.82f)
    val border = if (active) Color.Transparent else Color(0xFF80808C).copy(alpha = if (tokens.isDark) 0.14f else 0.10f)
    val ink = if (active) tokens.accentInverseInk else tokens.textPrimary
    Box(modifier.height(40.dp).clip(shape).background(bg, shape).border(1.dp, border, shape).clickable(onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MobileFileChoices(presenter: SourceSearchPresenter, files: List<JsonObject>, close: () -> Unit) {
    MobileLazyPanel("网盘文件", close) {
        items(files) { file -> MobileRow(file.text("name", file.text("fileName", file.text("fileId", file.text("id"))))) { presenter.chooseFile(file) } }
    }
}

private data class PanMethodOption(val id: String, val label: String, val description: String)

private fun defaultPanMethodLabel(id: String): String = when (id) {
    "provider_qr", "qr" -> "扫码登录"
    "manual" -> "手动填写 Cookie / 凭据"
    "browser_oauth", "browser" -> "浏览器授权"
    "device_code", "device" -> "设备码授权"
    else -> id
}

private fun panMethodOrder(id: String): Int = when (id) {
    "provider_qr", "qr" -> 0; "device_code", "device" -> 1; "browser_oauth", "browser" -> 2; "manual" -> 3; else -> 4
}

private fun parsePanAuthMethods(auth: JsonObject): List<PanMethodOption> {
    val raw = auth.field("methods") as? JsonArray
    val parsed = raw?.mapNotNull { el ->
        when (el) {
            is JsonObject -> {
                if (!el.bool("available", true)) null
                else {
                    val id = el.text("id", el.text("methodId", el.text("kind", el.text("type"))))
                    if (id.isBlank()) null
                    else PanMethodOption(id, el.text("label", el.text("name", defaultPanMethodLabel(id))), el.text("description"))
                }
            }
            is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf(String::isNotBlank)?.let {
                PanMethodOption(it, defaultPanMethodLabel(it), "")
            }
            else -> null
        }
    }.orEmpty().distinctBy { it.id }.sortedBy { panMethodOrder(it.id) }
    return parsed.ifEmpty { listOf(PanMethodOption("manual", "手动填写 Cookie / 凭据", auth.text("manualHint"))) }
}

private fun launchAuthUrl(context: Context, rawUrl: String): Boolean {
    val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull() ?: return false
    if (uri.scheme.isNullOrBlank()) return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}

@Composable
internal fun MobilePanAuthDialog(
    auth: JsonObject,
    start: (String) -> Unit,
    confirm: (JsonObject) -> Unit,
    cancel: () -> Unit,
    submitting: Boolean = false,
) {
    val challenge = auth.child("challenge")
    val methods = remember(auth) { parsePanAuthMethods(auth) }
    val preferredId = methods.firstOrNull()?.id.orEmpty()
    val currentMethodId = auth.text("methodId").ifBlank { preferredId }
    val type = challenge.text("type").ifBlank {
        when (currentMethodId) {
            "provider_qr", "qr" -> "qr"; "device_code", "device" -> "device"; "browser_oauth", "browser" -> "browser"; "manual" -> "manual"; else -> ""
        }
    }
    val fields = challenge.items("fields")
    val attempt = auth.text("authAttemptId")
    val state = auth.text("state")
    val expired = state == "expired" || challenge.bool("expired")
    val input = remember(attempt) { mutableStateMapOf<String, String>() }
    var callback by remember(attempt) { mutableStateOf("") }
    LaunchedEffect(auth.field("requestId"), attempt, preferredId) {
        if (attempt.isBlank() && preferredId.isNotBlank() && state != "cancelled") start(preferredId)
    }
    val titleName = auth.text("providerName").ifBlank { auth.text("panId") }
    MobilePanel("网盘授权 · $titleName", cancel) {
        if (methods.size > 1) PanAuthMethodTabs(methods, currentMethodId, start)
        if (attempt.isBlank()) {
            IrisSkeletonChipRow(3)
            return@MobilePanel
        }
        val desc = methods.firstOrNull { it.id == currentMethodId }?.description.orEmpty()
        PanAuthChallengeBody(auth, challenge, type, state, fields, expired, currentMethodId, desc, input, callback, { callback = it }, start)
        val ready = fields.none { it.bool("required") && input[it.text("key")].isNullOrBlank() } && (type != "browser" || callback.isNotBlank())
        val isQrFlow = type in setOf("qr", "device")
        LiquidGlassButton(
            when { submitting -> "验证授权中…"; isQrFlow -> "立即检查状态"; else -> "提交授权" },
            { confirm(panAuthPayload(type, auth, input, callback)) },
            enabled = ready && !submitting && (!isQrFlow || (!expired && state != "cancelled")),
            style = LiquidGlassButtonStyle.Primary,
        )
    }
}

@Composable
private fun PanAuthMethodTabs(methods: List<PanMethodOption>, currentMethodId: String, start: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        methods.forEach { method ->
            val active = method.id == currentMethodId
            LiquidGlassButton(
                method.label,
                { if (!active) start(method.id) },
                selected = active,
                style = if (active) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary,
                compact = true,
            )
        }
    }
}

@Composable
private fun PanAuthChallengeBody(
    auth: JsonObject, challenge: JsonObject, type: String, state: String, fields: List<JsonObject>,
    expired: Boolean, currentMethodId: String, methodDescription: String, input: MutableMap<String, String>,
    callback: String, onCallbackChange: (String) -> Unit, start: (String) -> Unit,
) {
    val context = LocalContext.current
    var launchNotice by remember(auth.text("authAttemptId"), currentMethodId) { mutableStateOf("") }
    val link = when (type) {
        "qr" -> challenge.text("scanUrl")
        "device" -> challenge.text("verificationUri")
        "browser" -> challenge.text("launchUrl")
        else -> ""
    }
    if (type in setOf("qr", "device")) {
        PanQrChallengeCard(link, state, expired, methodDescription, { start(currentMethodId.ifBlank { "provider_qr" }) }) {
            if (!launchAuthUrl(context, link)) launchNotice = "无法自动跳转网盘 App 或浏览器，请使用扫码或切换手动凭据。"
        }
    }
    if (type == "manual") {
        val hint = auth.text("manualHint").ifBlank { methodDescription }
            .ifBlank { "当前网盘通过本机手动凭据授权（Cookie / Refresh Token），仅加密保存在本机，不会上传第三方。" }
        val webUrl = auth.text("webLoginUrl")
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(IrisTheme.tokens.infoBg).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("手动凭据授权", color = IrisTheme.tokens.textPrimary, style = MaterialTheme.typography.labelLarge)
            Text(hint, color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
            if (webUrl.isNotBlank()) {
                LiquidGlassButton("打开官方网页登录", {
                    if (!launchAuthUrl(context, webUrl)) launchNotice = "无法打开系统浏览器，请手动访问官方网页获取凭据。"
                }, style = LiquidGlassButtonStyle.Accent, compact = true)
            }
        }
    }
    fields.forEach { field ->
        val key = field.text("key")
        val label = field.text("label", key)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (label.isNotBlank()) {
                Text(if (field.bool("required")) "$label *" else label, color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
            IrisCapsuleInput(input[key].orEmpty(), { input[key] = it }, placeholder = field.text("placeholder", label), isPassword = field.bool("secret"))
        }
    }
    if (type == "browser" && link.isNotBlank()) {
        LiquidGlassButton("打开授权页面", {
            if (!launchAuthUrl(context, link)) onCallbackChange(link)
        }, compact = true)
    }
    challenge.text("userCode").takeIf(String::isNotBlank)?.let { IrisStatusBanner("设备授权码：$it") }
    if (type == "browser") IrisCapsuleInput(callback, onCallbackChange, placeholder = "粘贴浏览器回调地址")
    if (launchNotice.isNotBlank()) IrisStatusBanner(launchNotice, tone = IrisStatusTone.Warning)
    auth.text("message").takeIf(String::isNotBlank)?.let { IrisStatusBanner(it) }
}

@Composable
private fun PanQrChallengeCard(
    link: String, state: String, expired: Boolean, description: String, onRefresh: () -> Unit, onLaunchApp: () -> Unit,
) {
    val statusText = when {
        expired -> "二维码已过期，请刷新"
        state == "cancelled" -> "已取消登录"
        state == "awaitingConfirmation" -> "已扫码 · 请在 App 内确认"
        state == "verifying" -> "已确认 · 正在完成授权…"
        state == "awaitingUser" -> "等待扫码 · 自动检测中"
        else -> description.ifBlank { "使用官方 App 扫一扫授权 · 凭据仅存本机" }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(IrisTheme.tokens.infoBg).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (link.isNotBlank()) {
            IrisQrCode(text = link, modifier = Modifier.size(184.dp), expired = expired, loading = false, onRefresh = onRefresh)
        }
        Text(statusText, color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
        MobileActions {
            if (link.isNotBlank()) {
                LiquidGlassButton("跳转 App / 浏览器登录", onLaunchApp, style = LiquidGlassButtonStyle.Accent, compact = true)
            }
            LiquidGlassButton("刷新二维码", onRefresh, compact = true)
        }
    }
}

private fun panAuthPayload(type: String, auth: JsonObject, input: Map<String, String>, callback: String): JsonObject = when (type) {
    "manual" -> obj("type" to "manual", "fields" to obj(*input.map { (k, v) -> k to v }.toTypedArray()))
    "browser" -> obj("type" to "browserCallback", "panId" to auth.field("panId"), "url" to callback)
    "qr", "device" -> obj("type" to "poll")
    else -> obj()
}
