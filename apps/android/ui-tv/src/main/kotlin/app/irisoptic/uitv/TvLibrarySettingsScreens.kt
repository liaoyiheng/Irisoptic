package app.irisoptic.uitv

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.PlayerEngineKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.net.Inet4Address
import java.net.NetworkInterface

private enum class SettingTab(val label: String, val sub: String, val icon: ImageVector, val color: Color) {
    GENERAL("外观与播放", "主题 · 动效 · 连播 · 内核", IrisIcons.Sun, Color(0xFFE5A93C)),
    TMDB("TMDB 资料库", "API · 图片加速 · Key", IrisIcons.Drama, Color(0xFFF25590)),
    BANGUMI("Bangumi 追番", "API · 图片加速地址", IrisIcons.Anime, Color(0xFFEC4899)),
    PACK("点播源包", "订阅 · 回滚 · 站点开关", IrisIcons.Layers, Color(0xFF8B5CF6)),
    PAN("网盘账号", "网盘本机授权与清理", IrisIcons.Cloud, Color(0xFFD97706)),
    LIVE("直播账号", "哔哩哔哩扫码登录 · 斗鱼、虎牙均已支持直播播放", IrisIcons.Live, Color(0xFFFB7299)),
    IPTV("电视订阅源", "M3U / TVBox 多源管理", IrisIcons.Tv, Color(0xFF1DB99C)),
    RECEIVER("投屏接收", "仅接收局域网投屏", IrisIcons.Cast, Color(0xFFF04A36)),
    BACKUP("备份恢复", "JSON 配置导出与恢复", IrisIcons.Refresh, Color(0xFF64748B)),
}

@Composable
internal fun TvSettingsScreen(model: IrisAppViewModel) {
    val settings by model.settings.state.collectAsStateWithLifecycle()
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val live by model.live.state.collectAsStateWithLifecycle()
    val cast by model.cast.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(SettingTab.GENERAL) }
    val receiver = tvReceiverAvailable(cast.canSend, cast.canReceive)
    LaunchedEffect(Unit) { model.settings.refresh(); model.live.loadAccounts(); model.iptv.load(restore = false) }

    Row(Modifier.fillMaxSize().padding(top = 104.dp, start = 56.dp, end = 56.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(Modifier.width(316.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TvSettingsBrandCard(settings.darkTheme, source.pack)
            LiquidGlassSurface(Modifier.fillMaxWidth().weight(1f), RoundedCornerShape(24.dp), LiquidGlassTier.SLAB) {
                TvColumn(Modifier.fillMaxSize().padding(10.dp), reportScroll = false) {
                    SettingTab.entries.filter { it != SettingTab.RECEIVER || receiver }.forEach { entry ->
                        TvRowCard(entry.label, entry.sub, "set-nav-$entry", selected = tab == entry, leading = { focused ->
                            val bg = if (focused) Color.Black.copy(alpha = 0.16f) else entry.color
                            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(bg), contentAlignment = Alignment.Center) {
                                Icon(entry.icon, null, Modifier.size(18.dp), tint = if (focused) IrisTheme.tokens.focusInk else Color.White)
                            }
                        }) { tab = entry }
                    }
                }
            }
        }
        LiquidGlassSurface(Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(26.dp), LiquidGlassTier.SLAB) {
            key(tab) {
                TvColumn(Modifier.fillMaxSize().padding(24.dp), reportScroll = false) {
                    IrisSectionHeader(tab.label, subtitle = tab.sub)
                    settings.message?.let { IrisStatusBanner(it) }
                    when (tab) {
                        SettingTab.GENERAL -> TvGeneralSettings(model, settings)
                        SettingTab.TMDB -> TvTmdbSettings(model, settings)
                        SettingTab.BANGUMI -> TvBangumiSettings(model, settings)
                        SettingTab.PACK -> TvPackSettings(model.sourceSearch, settings.preview) { msg, tone -> model.container.showToast(msg, tone) }
                        SettingTab.PAN -> TvPanSettings(model.settings, settings)
                        SettingTab.LIVE -> TvLiveSettings(model.live, live)
                        SettingTab.IPTV -> TvIptvSettings(model.iptv)
                        SettingTab.RECEIVER -> if (receiver) TvReceiverSettings(model.cast, cast)
                        SettingTab.BACKUP -> TvBackupSettings(model)
                    }
                }
            }
        }
    }
    settings.panAuth?.let { TvPanAuthDialog(it, model.settings::startPanAuth, model.settings::advancePanAuth, model.settings::cancelPanAuth) }
}

@Composable
private fun TvSettingsBrandCard(darkTheme: Boolean, pack: JsonObject) {
    val mark = if (darkTheme) app.irisoptic.designsystem.R.drawable.iris_brand_icon_dark else app.irisoptic.designsystem.R.drawable.iris_brand_icon_light
    val siteCount = pack.items("sites").size
    val summary = "${if (darkTheme) "影院深色" else "暖瓷浅色"} · ${if (pack.bool("installed")) "$siteCount 站源包" else "未配源包"}"
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(26.dp), LiquidGlassTier.SLAB) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(painterResource(mark), null, Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Irisoptic TV", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = IrisTheme.tokens.textPrimary)
                Text(summary, fontSize = 12.sp, color = IrisTheme.tokens.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TvGeneralSettings(model: IrisAppViewModel, settings: SettingsState) {
    val player by model.playback.state.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TvThemePreviewCard(true, settings.darkTheme, Modifier.weight(1f)) { model.settings.setDarkTheme(true) }
        TvThemePreviewCard(false, !settings.darkTheme, Modifier.weight(1f)) { model.settings.setDarkTheme(false) }
    }
    TvSettingSwitch("减弱动态", "关闭缩放与弹性滑移，切为瞬时响应", settings.reducedMotion, model.settings::setReducedMotion)
    TvSettingSwitch("遥控音效", "方向键移动、确认与返回时的微声反馈", settings.soundFxEnabled, model.settings::setSoundFxEnabled)
    TvSettingSwitch("点播自动连播", "播放结束自动衔接下一集，本机持久记忆", player.autoNext) { model.playback.setAutoNext(!player.autoNext) }
    TvSettingSwitch("播放信息常显", "正常播放时左上角常显分辨率、线路与实时网速", player.showInformation) { model.playback.setInformation(!player.showInformation) }
    Text("默认播放内核", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelMedium)
    TvActions { PlayerEngineKind.entries.forEach { engine -> TvAction(engine.tvLabel(), id = engine, selected = settings.defaultEngine == engine) { model.settings.setDefaultEngine(engine) } } }
}

@Composable
private fun TvThemePreviewCard(dark: Boolean, selected: Boolean, modifier: Modifier, choose: () -> Unit) {
    val handle = rememberTvFocusHandle("theme" to dark)
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val scale by animateFloatAsState(if (focused && !IrisTheme.motion.reduced) 1.03f else 1f, IrisTheme.motion.springOrFast(), label = "theme card")
    val shape = RoundedCornerShape(22.dp)
    val border = when {
        focused -> Modifier.border(2.5.dp, tokens.focusBg, shape)
        selected -> Modifier.border(2.dp, IrisTheme.accent.solid, shape)
        else -> Modifier.border(1.dp, tokens.borderSubtle, shape)
    }
    Column(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape).background(tokens.infoBg, shape).then(border)
            .then(handle.modifier).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = choose).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val screenBg = if (dark) Color(0xFF0D0E12) else Color(0xFFF2F1EE)
        val screenFg = if (dark) Color.White else Color(0xFF141416)
        val pillBg = if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.85f)
        Column(Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(14.dp)).background(screenBg).padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.width(96.dp).height(16.dp).align(Alignment.CenterHorizontally).clip(CircleShape).background(pillBg))
            Text(if (dark) "影院深色 Obsidian" else "暖瓷浅色 Porcelain", color = screenFg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (dark) "影院深色玻璃" else "暖瓷日间晶雾", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            Box(Modifier.clip(CircleShape).background(if (selected) tokens.successBg else tokens.infoBg).padding(horizontal = 10.dp, vertical = 3.dp)) {
                Text(if (selected) "使用中" else "切换", color = if (selected) tokens.success else tokens.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TvSettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    TvRowCard(title, subtitle, "switch-$title", trailing = { LiquidGlassPillSwitch(checked, onChange, Modifier.focusProperties { canFocus = false }) }) {
        onChange(!checked)
    }
}

@Composable
internal fun TvRowCard(title: String, subtitle: String = "", id: Any, modifier: Modifier = Modifier, selected: Boolean = false,
                      badge: String? = null, badgeTone: Color = IrisTheme.accent.fg,
                      leading: (@Composable (Boolean) -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle(id)
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val scale by animateFloatAsState(if (focused && !IrisTheme.motion.reduced) 1.015f else 1f, IrisTheme.motion.springOrFast(), label = "row")
    LiquidGlassSurface(
        modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }.then(handle.modifier)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
        RoundedCornerShape(18.dp), LiquidGlassTier.GLASS, accentTint = if (!focused && selected) IrisTheme.accent.tint else null, focused = focused,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            leading?.invoke(focused)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = if (focused) tokens.focusInk else tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, color = if (focused) tokens.focusInk.copy(0.75f) else tokens.textMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!badge.isNullOrBlank()) Box(Modifier.clip(CircleShape).background(if (focused) Color.Black.copy(0.14f) else badgeTone.copy(0.16f)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                Text(badge, color = if (focused) tokens.focusInk else badgeTone, style = MaterialTheme.typography.labelSmall)
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun TvTmdbSettings(model: IrisAppViewModel, settings: SettingsState) {
    val config = settings.tmdb
    var api by remember(config.field("apiBase")) { mutableStateOf(config.text("apiBase")) }
    var image by remember(config.field("imageBase")) { mutableStateOf(config.text("imageBase")) }
    var secret by remember { mutableStateOf("") }
    TvField("TMDB API 地址", api, { api = it }); TvField("TMDB 图片地址", image, { image = it }); TvField("TMDB API Key", secret, { secret = it }, secret = true)
    if (config.bool("configured")) IrisStatusBanner("已配置 TMDB Key", tone = IrisStatusTone.Success)
    TvActions {
        TvAction(if (settings.savingTmdb) "保存中…" else "保存", id = "save", enabled = !settings.savingTmdb) {
            model.settings.setTmdb(api, image, secret) { secret = ""; model.catalog.loadDrama() }
        }
        TvAction(if (settings.testingTmdb) "测试中…" else "测试连接", id = "test", enabled = !settings.testingTmdb) {
            model.settings.testTmdb()
        }
        TvAction("清除 Key", id = "clear", enabled = config.bool("configured") && !settings.savingTmdb) {
            model.settings.clearTmdb { model.catalog.loadDrama() }
        }
    }
}

@Composable
private fun TvBangumiSettings(model: IrisAppViewModel, settings: SettingsState) {
    val config = settings.bangumi
    var api by remember(config.field("apiBase")) { mutableStateOf(config.text("apiBase")) }
    var image by remember(config.field("imageBase")) { mutableStateOf(config.text("imageBase")) }
    var accessToken by remember { mutableStateOf("") }
    TvField("Bangumi API 地址", api, { api = it })
    TvField("Bangumi 图片地址", image, { image = it })
    TvField("访问令牌（可选，留空保持不变）", accessToken, { accessToken = it }, secret = true)
    TvAction(
        if (settings.savingBangumi) "保存中…" else "保存 Bangumi 配置",
        id = "save",
        enabled = !settings.savingBangumi,
    ) {
        model.settings.setBangumi(api, image, accessToken) {
            accessToken = ""
            model.catalog.loadAnime()
        }
    }
}

@Composable
private fun TvPackSettings(presenter: SourceSearchPresenter, preview: Boolean, toast: (String, String) -> Unit) {
    val state by presenter.state.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf("") }
    var uninstall by remember { mutableStateOf(false) }
    val savedUrl = state.pack.text("subscriptionUrl")
    LaunchedEffect(savedUrl) { if (url.isBlank() && savedUrl.isNotBlank()) url = savedUrl }
    state.pendingQuery?.let { IrisStatusBanner("安装成功后将继续搜索「$it」") }
    TvField("源包订阅地址", url, { url = it })
    TvActions {
        TvAction("安装或更新", id = "install", enabled = url.isNotBlank() && !state.installingPack) { presenter.installPack(url) }
        if (preview) TvAction("安装示范源包", id = "preview-pack") { presenter.installPack("", fixture = true) }
        if (state.pack.bool("installed")) {
            if (state.pack.bool("canCheckUpdate")) {
                TvAction(if (state.installingPack) "检查中…" else "检查更新", id = "check-update", enabled = !state.installingPack) {
                    presenter.checkPackUpdate(silent = false)
                }
            }
            TvAction("回滚上一版本", id = "rollback") { presenter.rollbackPack({ toast(it.message, "error") }) { toast("已回滚源包", "success") } }
            TvAction("移除源包", id = "remove") { uninstall = true }
        }
    }
    if (state.pack.bool("installed") && !state.pack.bool("canCheckUpdate")) {
        Text("当前缓存未记录订阅地址，重新输入地址更新一次后即可自动记住并支持一键检查更新", style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textMuted)
    }
    state.pack.items("sites").forEach { site ->
        val id = site.text("siteKey", site.text("key"))
        val enabled = site.bool("enabled", site.child("irisMeta").bool("enabled", true))
        TvSettingSwitch(site.tvName(), if (enabled) "已启用跨站并发检索" else "已停用", enabled) { presenter.setSiteEnabled(id, it) }
    }
    if (uninstall) TvDialog("移除源包？", { uninstall = false }, initial = "confirm-remove-pack") { TvAction("确认移除", id = "confirm-remove-pack") { presenter.uninstallPack(); uninstall = false } }
}

@Composable
private fun TvPanSettings(presenter: SettingsPresenter, settings: SettingsState) {
    val pans = settings.panCapabilities.distinctBy { it.text("panId", it.text("id")) }
    if (pans.isEmpty()) { IrisEmptyState("暂无网盘凭据项"); return }
    Text("「清除本机凭据」与「清理临时副本」严格分离，绝不误删自有文件。", color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
    pans.chunked(3).forEach { rowPans ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            rowPans.forEach { pan -> TvPanCard(presenter, settings, pan, Modifier.weight(1f)) }
            repeat(3 - rowPans.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun TvPanCard(presenter: SettingsPresenter, settings: SettingsState, pan: JsonObject, modifier: Modifier) {
    val id = pan.text("panId", pan.text("id"))
    val account = settings.panAccounts.firstOrNull { it.text("panId", it.text("pan")) == id }
    val accountState = account?.text("state").orEmpty()
    val connected = account != null && accountState != "missing"
    val busy = settings.busyPanId == id || settings.busyPanId == "all"
    val supportsQr = account?.bool("supportsQr", pan.bool("supportsQr")) ?: pan.bool("supportsQr")
    val manualHint = account?.text("manualHint").orEmpty().ifBlank { pan.text("manualHint") }
    val subtitle = if (connected) {
        account?.text("accountRef").orEmpty().ifBlank { account?.text("label").orEmpty() }.ifBlank { "已授权" }
    } else {
        if (supportsQr) "支持扫码登录 / 手动凭据" else manualHint.ifBlank { "未授权 · 点击登录" }
    }
    val statusBadge = when {
        busy -> "处理中…"
        connected -> when (accountState) {
            "ready", "authorized", "" -> "已授权"
            "expired" -> "已过期"
            else -> accountState
        }
        else -> "未授权"
    }
    val tokens = IrisTheme.tokens
    LiquidGlassSurface(modifier, RoundedCornerShape(18.dp), LiquidGlassTier.GLASS) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(pan.tvName(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box(Modifier.clip(CircleShape).background(if (connected) tokens.successBg else tokens.infoBg).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(
                        statusBadge,
                        color = if (busy) tokens.warning else if (connected) tokens.success else tokens.textMuted,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Text(subtitle, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            TvActions {
                TvAction(if (busy) "处理中…" else if (connected) "重登" else "授权", id = "auth" to id, enabled = !busy) { presenter.openPanAuth(id) }
                if (connected) {
                    TvAction("验证", id = "verify" to id, enabled = !busy) { presenter.verifyPan(id) }
                    TvAction("清除", id = "clear" to id, enabled = !busy) { presenter.clearPan(id) }
                    if (pan.bool("supportsCleanup")) TvAction("清理副本", id = "cleanup" to id, enabled = !busy) { presenter.cleanupPan(id) }
                }
            }
        }
    }
}

@Composable
private fun TvLiveSettings(presenter: LivePresenter, state: LiveState) {
    val account = state.accounts.firstOrNull { it.text("platform") == "bilibili" }
    val accountName = account?.let {
        it.text("displayName").ifBlank { it.text("nickname") }.ifBlank { "已登录" }
    } ?: "未登录"
    IrisStatusBanner("哔哩哔哩 · $accountName（斗鱼、虎牙均已支持直播播放，支持访客观看）")
    TvActions {
        TvAction(
            if (state.startingQr) "获取二维码中…" else "扫码登录哔哩哔哩",
            id = "bilibili-login",
            enabled = !state.startingQr,
            onClick = presenter::startQrLogin,
        )
        TvAction("清除登录", id = "clear-bilibili", enabled = account != null) { presenter.clearAccount("bilibili") }
    }
}

@Composable
private fun TvIptvSettings(presenter: IptvPresenter) {
    val iptv by presenter.state.collectAsStateWithLifecycle()
    var add by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<JsonObject?>(null) }
    TvAction("添加电视源", id = "add") { add = true }
    iptv.sources.forEach { source ->
        val id = source.sourceId()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TvRowCard(source.tvName(), source.text("url"), "iptv-src" to id, Modifier.weight(1f)) { if (id !in iptv.refreshing) presenter.refreshSource(id) }
            TvAction("刷新", id = "refresh" to id, enabled = id !in iptv.refreshing) { presenter.refreshSource(id) }
            TvAction("移除", id = "remove" to id) { remove = source }
        }
    }
    iptv.refreshError?.let { IrisStatusBanner(it.message, tone = IrisStatusTone.Error) }
    if (add) TvAddIptvSource(presenter) { add = false }
    remove?.let { src -> TvDialog("移除 ${src.tvName()}？", { remove = null }, initial = "confirm-remove-iptv") { TvAction("确认移除", id = "confirm-remove-iptv") { presenter.removeSource(src.sourceId()); remove = null } } }
}

@Composable
private fun TvReceiverSettings(presenter: CastPresenter, state: CastState) {
    val running = state.receiver?.bool("running") == true
    var changing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(state.receiver?.text("deviceName", "Irisoptic TV") ?: "Irisoptic TV") }
    var lanIp by remember { mutableStateOf("") }
    LaunchedEffect(state.receiver) {
        val reported = state.receiver?.text("host", state.receiver?.text("ip", "").orEmpty()).orEmpty()
        lanIp = reported.ifBlank {
            withContext(Dispatchers.IO) {
                runCatching {
                    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }
                        .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }?.hostAddress.orEmpty()
                }.getOrDefault("")
            }
        }
    }
    IrisStatusBanner("Android TV 仅接收局域网投屏（不提供投屏发起入口）")
    val endpoint = listOfNotNull(name.takeIf(String::isNotBlank), lanIp.ifBlank { "本机局域网 IP" }).joinToString(" · ")
    if (!running) TvField("设备名称", name, { name = it })
    TvSettingSwitch("开启局域网投屏接收", if (running) "等待接收投屏 · $endpoint" else "已关闭 · $endpoint", running) { desired ->
        if (!changing && name.isNotBlank()) {
            changing = true
            val job = if (desired) presenter.startReceiver(name.trim()) else presenter.stopReceiver()
            scope.launch { job.join(); changing = false }
        }
    }
    state.error?.let { IrisStatusBanner(it.message, tone = IrisStatusTone.Error) }
}

@Composable
private fun TvBackupSettings(model: IrisAppViewModel) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val backup = pendingExport; pendingExport = null
        if (uri != null && backup != null) scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { resolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(backup) } != null }.getOrDefault(false) }
            model.container.showToast(if (saved) "已导出备份" else "无法写入备份文件", if (saved) "success" else "error")
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val backup = withContext(Dispatchers.IO) {
                runCatching {
                    resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        val contents = java.io.CharArrayWriter(); val buffer = CharArray(8192); var read = reader.read(buffer)
                        while (read > 0 && contents.size() + read <= 8_000_000) { contents.write(buffer, 0, read); read = reader.read(buffer) }
                        contents.toString().takeIf { read == -1 }
                    }
                }.getOrNull()
            }
            if (backup == null) model.container.showToast("无法读取备份文件", "error")
            else model.settings.restoreBackup(backup) { model.library.refreshFavorites(); model.library.refreshHistory(); model.container.showToast("已恢复备份", "success") }
        }
    }
    TvActions {
        TvAction("导出备份", id = "export-backup") { model.settings.exportBackup { pendingExport = it; export.launch("irisoptic-backup.json") } }
        TvAction("从文件恢复", id = "restore-backup") { restore.launch(arrayOf("application/json", "text/plain")) }
    }
}
