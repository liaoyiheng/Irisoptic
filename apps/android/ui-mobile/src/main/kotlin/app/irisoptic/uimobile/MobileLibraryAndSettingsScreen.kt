package app.irisoptic.uimobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.PlayerEngineKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

@Composable
internal fun MobileLibraryScreen(
    model: IrisAppViewModel,
    initialTab: Int,
    openCatalog: (JsonObject) -> Unit,
    openVodPicker: (JsonObject) -> Unit,
    resume: (JsonObject) -> Unit,
    reSearch: (String) -> Unit = {},
) {
    val state by model.library.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    val removal = LocalMobileHistoryRemoval.current
    val historyItems = remember(state.history, removal.pending) {
        state.history.filterNot { it.mobileKey() in removal.pending }.distinctBy { it.mobileKey() }
    }
    val favorites = remember(state.catalogFavorites) { state.catalogFavorites.distinctBy { it.mobileKey() } }
    val sources = remember(state.sourceFavorites) { state.sourceFavorites.distinctBy { it.mobileKey() } }
    val columns = mobileGridColumns(LocalMobileTablet.current, LocalConfiguration.current.screenWidthDp.toFloat())
    val tabLabels = remember(favorites.size, sources.size, historyItems.size) {
        listOf("作品收藏 (${favorites.size})", "片源收藏 (${sources.size})", "全部历史 (${historyItems.size})")
    }
    MobileList(refreshing = state.refreshing, onRefresh = { model.library.refreshFavorites(); model.library.refreshHistory() }) {
        item("library-tabs", "tabs") { IrisSegmentedPills(listOf(0, 1, 2), tab, { tab = it }, { tabLabels[it] }) }
        when (tab) {
            0 -> if (favorites.isEmpty()) item("work-fav-empty", "status") { IrisEmptyState("暂无作品收藏") }
            else favorites.chunked(columns).forEach { row ->
                item("work-row-${row.first().mobileKey()}", "poster-row") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { item -> MobilePosterCard(item, Modifier.weight(1f)) { openCatalog(item) } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            1 -> if (sources.isEmpty()) item("src-fav-empty", "status") { IrisEmptyState("暂无片源收藏") }
            else items(sources.size, key = { sources[it].mobileKey() }, contentType = { "source-fav" }) { index ->
                SourceFavoriteRow(sources[index], openVodPicker, reSearch) { model.library.setSourceFavorite(sources[index], false) }
            }
            else -> {
                if (historyItems.isNotEmpty()) item("history-clear", "action") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        LiquidGlassButton("清空全部历史（保留收藏）", model.library::requestClearHistory,
                            leadingIcon = { Icon(IrisIcons.Trash, null, Modifier.size(14.dp)) }, compact = true)
                    }
                }
                if (historyItems.isEmpty()) item("history-empty", "status") { IrisEmptyState("暂无播放历史") }
                else items(historyItems.size, key = { historyItems[it].mobileKey() }, contentType = { "history" }) { index ->
                    val item = historyItems[index]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { MobileHistoryRow(item) { resume(item) } }
                        MobileOrb(IrisIcons.Trash, "删除此条", { removal.remove(item) }, size = 34.dp)
                    }
                }
                if (state.hasMoreHistory) item("history-more", "action") {
                    LiquidGlassButton("加载更多", model.library::loadMoreHistory, compact = true)
                }
            }
        }
    }
    if (state.confirmClearHistory) MobilePanel("确认清空全部播放历史？", model.library::cancelClearHistory) {
        Text("仅清空各站点的观看进度记录，您的「作品收藏」与「片源收藏」将完全保留。", color = IrisTheme.tokens.textSecondary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidGlassButton("取消", model.library::cancelClearHistory, Modifier.weight(1f))
            LiquidGlassButton("确认清空历史", model.library::confirmClearHistory, Modifier.weight(1f), style = LiquidGlassButtonStyle.Danger)
        }
    }
}

@Composable
private fun SourceFavoriteRow(
    item: JsonObject,
    openVodPicker: (JsonObject) -> Unit,
    reSearch: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val broken = item.bool("broken")
    val action: () -> Unit = { if (broken) reSearch(item.displayName()) else openVodPicker(item) }
    val subtitle = listOf(item.text("siteName"), if (broken) "原站条目已失效，点击重新全站搜源" else item.text("remarks", "独立站点片源"))
        .filter(String::isNotBlank).joinToString(" · ")
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = action)
            .padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.displayName(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            LiquidGlassButton(if (broken) "重搜" else "选集", action,
                style = if (broken) LiquidGlassButtonStyle.Secondary else LiquidGlassButtonStyle.Accent, compact = true)
            MobileOrb(IrisIcons.Trash, "取消收藏", onRemove, size = 34.dp)
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0xFF80808C).copy(alpha = 0.16f)))
    }
}

@Composable
internal fun MobileSettingsScreen(model: IrisAppViewModel, openFile: () -> Unit, openPanManager: () -> Unit) {
    val state by model.settings.state.collectAsStateWithLifecycle()
    val playerPrefs by remember(model.playback) {
        model.playback.state.map { it.autoNext to it.danmaku }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.playback.state.value.let { it.autoNext to it.danmaku })
    val sources by model.sourceSearch.state.collectAsStateWithLifecycle()
    val iptv by model.iptv.state.collectAsStateWithLifecycle()
    val live by model.live.state.collectAsStateWithLifecycle()
    var activeSheet by rememberSaveable { mutableStateOf<SettingsSheet?>(null) }
    var addIptv by remember { mutableStateOf(false) }
    var removeIptv by remember { mutableStateOf<String?>(null) }
    var packUrl by rememberSaveable { mutableStateOf("") }
    var exportJson by remember { mutableStateOf<String?>(null) }
    var restoreJson by remember { mutableStateOf<String?>(null) }
    val tablet = LocalMobileTablet.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val data = exportJson; exportJson = null
        if (uri != null && data != null) scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray(Charsets.UTF_8)); true } ?: false }.getOrDefault(false) }
            model.container.showToast(if (saved) "备份已导出" else "无法写入备份文件", if (saved) "success" else "error")
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull() }
            if (text == null) model.container.showToast("无法读取备份文件", "error") else restoreJson = text
        }
    }
    MobileList {
        settingsBrandAndTheme(state, tablet, iptv.sources.size, model.settings)
        settingsGroups(model, state, playerPrefs, sources, iptv, live, openFile, openPanManager) { activeSheet = it }
    }
    SettingsSheetHost(activeSheet, model, state, sources, iptv, packUrl, { packUrl = it }, { activeSheet = null },
        { addIptv = true }, { removeIptv = it },
        onExport = { model.settings.exportBackup { exportJson = it; export.launch("irisoptic-backup.json") } },
        onRestore = { restore.launch(arrayOf("application/json", "text/plain")) })
    if (addIptv) MobileAddIptvSourceDialog(model.iptv) { addIptv = false }
    removeIptv?.let { id -> MobileRemoveIptvSourceDialog(model.iptv, id) { removeIptv = null } }
    state.panAuth?.let {
        MobilePanAuthDialog(it, model.settings::startPanAuth, model.settings::advancePanAuth, model.settings::cancelPanAuth, state.submittingPanAuth)
    }
    SettingsToastEffect(state.message, model)
    restoreJson?.let { text -> MobileRestoreBackup(text, model) { restoreJson = null } }
}

private fun LazyListScope.settingsBrandAndTheme(
    state: SettingsState,
    tablet: Boolean,
    iptvCount: Int,
    settings: SettingsPresenter,
) {
    item("brand", "brand") {
        LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp), LiquidGlassTier.SLAB) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                MobileBrandMark(38.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Irisoptic", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    val mode = if (tablet) "平板分栏模式" else "触控液态玻璃"
                    val preview = if (state.preview) "离线预览模式" else "本机核心"
                    Text("$mode · $preview · $iptvCount 个电视源", style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textSecondary)
                }
            }
        }
    }
    item("themes", "themes") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemePreviewCard(true, state.darkTheme, "影院深色", { settings.setDarkTheme(true) }, Modifier.weight(1f))
            ThemePreviewCard(false, !state.darkTheme, "暖瓷浅色", { settings.setDarkTheme(false) }, Modifier.weight(1f))
        }
    }
}

private fun LazyListScope.settingsGroups(
    model: IrisAppViewModel,
    state: SettingsState,
    playerPrefs: Pair<Boolean, Boolean>,
    sources: SourceSearchState,
    iptv: IptvState,
    live: LiveState,
    openFile: () -> Unit,
    openPanManager: () -> Unit,
    openSheet: (SettingsSheet) -> Unit,
) {
    item("group-playback", "group") {
        val isExo = state.defaultEngine == PlayerEngineKind.EXO
        IrisInsetGroup(title = "播放与动效") {
            IrisInsetRow("默认播放内核", subtitle = if (isExo) "ExoPlayer · 低功耗硬件解码" else "libmpv · 强兼容字幕与滤镜",
                icon = IrisIcons.Layers, iconBg = Color(0xFF0EA5E9),
                trailing = { SettingsTag(if (isExo) "ExoPlayer" else "mpv", ok = true) },
                onClick = { model.settings.setDefaultEngine(if (isExo) PlayerEngineKind.MPV else PlayerEngineKind.EXO) })
            IrisInsetRow("点播自动连播下一集", subtitle = "下集起播后自动刷新历史进度", icon = IrisIcons.Next, iconBg = Color(0xFFE5A93C),
                trailing = { LiquidGlassPillSwitch(playerPrefs.first, model.playback::setAutoNext) })
            IrisInsetRow("减少动态效果", subtitle = "减弱页面弹性与缩放过渡", icon = IrisIcons.Sun, iconBg = Color(0xFF6366F1),
                trailing = { LiquidGlassPillSwitch(state.reducedMotion, model.settings::setReducedMotion) })
            IrisInsetRow("弹幕默认开启", subtitle = "点播与直播默认渲染弹幕叠加层", icon = IrisIcons.Danmaku, iconBg = Color(0xFF1DB99C),
                trailing = { LiquidGlassPillSwitch(playerPrefs.second, model.playback::setDanmaku) })
            IrisInsetRow("打开本地视频", subtitle = "播放设备本地 MKV / MP4 / 音频文件", icon = IrisIcons.Folder, iconBg = Color(0xFF64748B),
                trailing = { Icon(IrisIcons.ChevronRight, null, Modifier.size(16.dp)) }, onClick = openFile, showDivider = false)
        }
    }
    item("group-sources", "group") {
        val tmdbOk = state.tmdb.bool("configured")
        val packInstalled = sources.pack.bool("installed")
        IrisInsetGroup(title = "资料源、源包与电视订阅") {
            IrisInsetRow("TMDB API 与图片地址", subtitle = if (tmdbOk) "已配置 Key · 点击修改或测试" else "尚未配置 Key",
                icon = IrisIcons.Drama, iconBg = Color(0xFF0EA5E9),
                trailing = { SettingsTag(if (tmdbOk) "已就绪" else "待配置", ok = tmdbOk) }, onClick = { openSheet(SettingsSheet.TMDB) })
            IrisInsetRow("Bangumi 番剧资料加速", subtitle = state.bangumi.text("apiBase").ifBlank { "https://api.bgm.tv" },
                icon = IrisIcons.Anime, iconBg = Color(0xFFF25590),
                trailing = { Icon(IrisIcons.ChevronRight, null, Modifier.size(16.dp)) }, onClick = { openSheet(SettingsSheet.BANGUMI) })
            IrisInsetRow("点播源包管理", subtitle = sources.pack.takeIf { packInstalled }?.displayName() ?: "未安装点播源包",
                icon = IrisIcons.Layers, iconBg = Color(0xFF8B5CF6),
                trailing = { SettingsTag(if (packInstalled) "已激活" else "未安装", ok = packInstalled) }, onClick = { openSheet(SettingsSheet.PACK) })
            IrisInsetRow("电视订阅源（${iptv.sources.size} 个）", subtitle = "手动刷新与坏源快照保护", icon = IrisIcons.Tv, iconBg = Color(0xFF10B981),
                trailing = { Icon(IrisIcons.ChevronRight, null, Modifier.size(16.dp)) }, onClick = { openSheet(SettingsSheet.IPTV) }, showDivider = false)
        }
    }
    item("group-pan-lan", "group") {
        val validPans = state.panAccounts.count { it.text("state") != "missing" }
        val totalPans = state.panCapabilities.size.coerceAtLeast(9)
        val bili = live.accounts.firstOrNull { it.text("platform") == "bilibili" }
        val biliName = bili?.let { it.text("displayName").ifBlank { it.text("nickname") }.ifBlank { "已登录" } }
        val biliSubtitle = when {
            biliName != null -> "$biliName · 斗鱼 / 虎牙可直接播放"
            live.startingQr -> "正在获取登录二维码…"
            else -> "未登录 · 点击扫码登录（斗鱼 / 虎牙免登可播）"
        }
        IrisInsetGroup(title = "网盘与局域网协同") {
            IrisInsetRow("网盘账号管理", subtitle = "已授权 $validPans / $totalPans 家 · 凭据与临时转存清理",
                icon = IrisIcons.Cloud, iconBg = Color(0xFFD97706),
                trailing = { Icon(IrisIcons.ChevronRight, null, Modifier.size(16.dp)) }, onClick = openPanManager)
            IrisInsetRow("哔哩哔哩直播账号", subtitle = biliSubtitle,
                icon = IrisIcons.Live, iconBg = Color(0xFFFB7299),
                trailing = {
                    if (bili != null) LiquidGlassButton("退出", { model.live.clearAccount("bilibili") }, compact = true)
                    else SettingsTag(if (live.startingQr) "获取中…" else "未登录", ok = false)
                },
                onClick = { if (bili == null && !live.startingQr) model.live.startQrLogin() },
                enabled = bili != null || !live.startingQr)
            IrisInsetRow("配置与片库备份", subtitle = "导出 JSON 备份或从本地文件恢复", icon = IrisIcons.Send, iconBg = Color(0xFFF04A36),
                trailing = { Icon(IrisIcons.ChevronRight, null, Modifier.size(16.dp)) }, onClick = { openSheet(SettingsSheet.BACKUP) }, showDivider = false)
        }
    }
    item("group-app", "group") {
        IrisInsetGroup(title = "应用与状态") {
            IrisInsetRow(if (state.coreReady == true) "核心引擎已就绪" else "核心引擎启动中",
                subtitle = if (state.preview) "当前为离线预览模式 · 内置样本数据" else "Rust 共享核心实时驱动",
                icon = IrisIcons.Info, iconBg = Color(0xFF64748B),
                trailing = { SettingsTag(if (state.preview) "离线预览" else "正式核心", ok = state.coreReady == true) }, showDivider = false)
        }
    }
}

@Composable
internal fun MobilePanManagerScreen(model: IrisAppViewModel) {
    val state by model.settings.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (state.panCapabilities.isEmpty()) model.settings.refresh() }
    val providers = state.panCapabilities
    val palette = listOf(Color(0xFF0EA5E9), Color(0xFF8B5CF6), Color(0xFFF59E0B), Color(0xFF2563EB),
        Color(0xFF10B981), Color(0xFF6366F1), Color(0xFFEC4899), Color(0xFF14B8A6), Color(0xFFF97316))
    MobileList(refreshing = state.busyPanId == "refresh" && providers.isNotEmpty(), onRefresh = { model.settings.refresh() }) {
        item("pan-note", "note") {
            Text("凭据仅保存在本机。「清凭据」不会触碰网盘文件，「清副本」仅定向清理 IrisopticTemp 下的已用完播放副本。",
                style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textSecondary)
        }
        if (providers.isEmpty()) item("pan-empty", "status") { IrisLoadingState(label = "正在读取网盘驱动能力") }
        else item("pan-group", "group") {
            IrisInsetGroup(title = "网盘驱动（${providers.size}）") {
                providers.forEachIndexed { index, pan ->
                    val id = pan.text("panId", pan.text("id"))
                    val account = state.panAccounts.firstOrNull { it.text("panId", it.text("pan")) == id }
                    PanProviderRow(pan, account, state.busyPanId == id, state.preview, palette[index % palette.size], index < providers.lastIndex, model.settings)
                }
            }
        }
        item("pan-cleanup-all", "action") {
            val cleaningAll = state.busyPanId == "all"
            LiquidGlassButton(if (cleaningAll) "处理中…" else "清理全部临时转存副本", { model.settings.cleanupPan(null) }, Modifier.fillMaxWidth(), enabled = !cleaningAll)
        }
    }
    state.panAuth?.let {
        MobilePanAuthDialog(it, model.settings::startPanAuth, model.settings::advancePanAuth, model.settings::cancelPanAuth, state.submittingPanAuth)
    }
    SettingsToastEffect(state.message, model)
}

@Composable
private fun PanProviderRow(
    pan: JsonObject,
    account: JsonObject?,
    busy: Boolean,
    preview: Boolean,
    iconBg: Color,
    showDivider: Boolean,
    settings: SettingsPresenter,
) {
    val id = pan.text("panId", pan.text("id"))
    val authed = account != null && account.text("state") != "missing"
    val ref = account?.text("accountRef", account.text("accountLabel")).orEmpty()
    val label = account?.text("label").orEmpty()
    val supportsQr = account?.bool("supportsQr") == true || pan.bool("supportsQr")
    val manualHint = account?.text("manualHint").orEmpty().ifBlank { pan.text("manualHint") }
    val hint = if (authed) {
        ref.ifBlank { label }.ifBlank { "已就绪" }
    } else {
        when {
            supportsQr -> "支持扫码 / 浏览器跳转 / 手动凭据"
            manualHint.isNotBlank() -> manualHint
            else -> "点击授权登录"
        }
    }
    Column(Modifier.fillMaxWidth()) {
        IrisInsetRow(pan.displayName(), subtitle = hint, icon = IrisIcons.Cloud, iconBg = iconBg,
            trailing = { SettingsTag(if (busy) "处理中…" else if (authed) "已授权" else "未登录", ok = authed && !busy) }, showDivider = false)
        Row(Modifier.fillMaxWidth().padding(start = 55.dp, end = 15.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LiquidGlassButton(if (busy) "处理中…" else if (authed) "重登" else "授权", { settings.openPanAuth(id) },
                enabled = !busy, style = LiquidGlassButtonStyle.Accent, compact = true)
            LiquidGlassButton("验证", { settings.verifyPan(id) }, enabled = !busy, compact = true)
            if (authed) LiquidGlassButton("清凭据", { settings.clearPan(id) }, enabled = !busy, compact = true)
            if (pan.bool("supportsCleanup", preview)) LiquidGlassButton("清副本", { settings.cleanupPan(id) }, enabled = !busy, compact = true)
        }
        if (showDivider) Box(Modifier.fillMaxWidth().padding(start = 55.dp, end = 15.dp).height(0.5.dp).background(Color(0xFF80808C).copy(alpha = 0.20f)))
    }
}

@Composable
private fun ThemePreviewCard(dark: Boolean, selected: Boolean, title: String, onClick: () -> Unit, modifier: Modifier) {
    val tokens = IrisTheme.tokens
    val accent = IrisTheme.accent
    val shape = RoundedCornerShape(20.dp)
    val border = if (selected) accent.solid else tokens.borderSubtle
    val bg = if (selected) accent.tint else tokens.cardBg
    Column(modifier.clip(shape).background(bg, shape).border(if (selected) 1.5.dp else 1.dp, border, shape)
        .clickable(onClick = onClick).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val miniBrush = Brush.linearGradient(if (dark) listOf(Color(0xFF161822), Color(0xFF09090C)) else listOf(Color.White, Color(0xFFECEBE6)))
        val miniStroke = if (dark) Color.White.copy(alpha = 0.12f) else Color(0xFF0F1014).copy(alpha = 0.08f)
        Column(Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(13.dp)).background(miniBrush)
            .border(1.dp, miniStroke, RoundedCornerShape(13.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.fillMaxWidth(0.46f).height(6.dp).background((if (dark) Color.White else Color(0xFF16161A)).copy(alpha = 0.55f), CircleShape))
            Box(Modifier.fillMaxWidth(0.64f).height(10.dp).align(Alignment.CenterHorizontally).background(Color(0xFFE5A93C).copy(alpha = 0.55f), CircleShape))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            SettingsTag(if (selected) "使用中" else "切换", ok = selected)
        }
    }
}

@Composable
private fun SettingsTag(label: String, ok: Boolean) {
    val tokens = IrisTheme.tokens
    val bg = if (ok) tokens.successBg else tokens.infoBg
    val fg = if (ok) tokens.success else tokens.textSecondary
    Box(Modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(label, color = fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun ToggleSetting(label: String, checked: Boolean, update: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        LiquidGlassPillSwitch(checked, update)
    }
}

@Composable
private fun SettingsToastEffect(message: String?, model: IrisAppViewModel) {
    message?.let { text ->
        LaunchedEffect(text) {
            if (model.container.toast.value?.message != text) {
                model.container.showToast(text)
            }
            model.settings.clearMessage()
        }
    }
}
