package app.irisoptic.uimobile

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

internal enum class SettingsSheet { TMDB, BANGUMI, PACK, IPTV, BACKUP }

@Composable
internal fun SettingsSheetHost(
    sheet: SettingsSheet?,
    model: IrisAppViewModel,
    state: SettingsState,
    sources: SourceSearchState,
    iptv: IptvState,
    packUrl: String,
    onPackUrl: (String) -> Unit,
    close: () -> Unit,
    addIptv: () -> Unit,
    removeIptv: (String) -> Unit,
    onExport: () -> Unit,
    onRestore: () -> Unit,
) {
    when (sheet) {
        SettingsSheet.TMDB -> MobilePanel("TMDB 资料源配置", close) { TmdbSettings(state, model, close) }
        SettingsSheet.BANGUMI -> MobilePanel("Bangumi 番剧资料配置", close) { BangumiSettings(state, model, close) }
        SettingsSheet.PACK -> MobilePanel("点播源包管理", close) { MobilePackSettings(model, sources, state.preview, packUrl, onPackUrl) }
        SettingsSheet.IPTV -> MobilePanel("电视订阅源管理", close) { IptvSettingsSheet(model, iptv, addIptv, removeIptv) }
        SettingsSheet.BACKUP -> MobilePanel("本地备份导入与导出", close) {
            Text("导出或恢复设置项、观看历史、作品收藏与片源收藏。", color = IrisTheme.tokens.textSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidGlassButton("导出 JSON", { onExport(); close() }, Modifier.weight(1f), style = LiquidGlassButtonStyle.Primary)
                LiquidGlassButton("恢复 JSON", { onRestore(); close() }, Modifier.weight(1f))
            }
        }
        null -> Unit
    }
}

@Composable
private fun IptvSettingsSheet(
    model: IrisAppViewModel,
    iptv: IptvState,
    addIptv: () -> Unit,
    removeIptv: (String) -> Unit,
) {
    if (iptv.sources.isEmpty()) IrisEmptyState("暂无电视订阅源")
    iptv.sources.forEach { entry ->
        val id = entry.text("sourceId", entry.text("id"))
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.displayName(), style = MaterialTheme.typography.titleSmall)
            iptv.refreshErrors[id]?.let { IrisStatusBanner(it.message, tone = IrisStatusTone.Warning) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidGlassButton("手动刷新", { model.iptv.refreshSource(id) }, enabled = id !in iptv.refreshing, style = LiquidGlassButtonStyle.Accent, compact = true)
                LiquidGlassButton("移除", { removeIptv(id) }, style = LiquidGlassButtonStyle.Danger, compact = true)
            }
        }
    }
    LiquidGlassButton("添加电视订阅源", addIptv, style = LiquidGlassButtonStyle.Primary)
}

@Composable
private fun MobilePackSettings(
    model: IrisAppViewModel,
    sources: SourceSearchState,
    preview: Boolean,
    url: String,
    changeUrl: (String) -> Unit,
) {
    val presenter = model.sourceSearch
    val pack = sources.pack
    val savedUrl = pack.text("subscriptionUrl")
    val installing = sources.installingPack
    LaunchedEffect(savedUrl) { if (url.isBlank() && savedUrl.isNotBlank()) changeUrl(savedUrl) }
    IrisCapsuleInput(url, changeUrl, placeholder = "源包订阅地址 (JSON)", onSubmit = { if (url.isNotBlank() && !installing) presenter.installPack(url) })
    MobileActions {
        LiquidGlassButton(
            if (installing) "处理中…" else "安装或更新",
            { presenter.installPack(url) },
            enabled = url.isNotBlank() && !installing,
            style = LiquidGlassButtonStyle.Primary,
            compact = true,
        )
        if (preview) {
            LiquidGlassButton(
                if (installing) "处理中…" else "安装示范源包",
                { presenter.installPack("", fixture = true) },
                enabled = !installing,
                compact = true,
            )
        }
        if (pack.bool("installed")) {
            if (pack.bool("canCheckUpdate")) {
                LiquidGlassButton(
                    if (installing) "检查中…" else "检查更新",
                    { presenter.checkPackUpdate(silent = false) },
                    enabled = !installing,
                    style = LiquidGlassButtonStyle.Accent,
                    compact = true,
                )
            }
            LiquidGlassButton(
                if (installing) "处理中…" else "回滚上一版本",
                { presenter.rollbackPack({ model.container.showToast(it.message, "error") }) { model.container.showToast("已回滚源包", "success") } },
                enabled = !installing,
                compact = true,
            )
            LiquidGlassButton("卸载源包", { presenter.uninstallPack() }, enabled = !installing, style = LiquidGlassButtonStyle.Danger, compact = true)
        }
    }
    if (pack.bool("installed") && !pack.bool("canCheckUpdate")) {
        Text("当前缓存未记录订阅地址，重新输入地址更新一次后即可自动记住并支持一键检查更新", style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textMuted)
    }
    pack.text("revision", pack.text("version")).takeIf(String::isNotBlank)?.let {
        Text("当前版本 $it", style = MaterialTheme.typography.bodySmall, color = IrisTheme.tokens.textSecondary)
    }
    val sites = pack.items("sites")
    if (sites.isNotEmpty()) {
        Text("站点开关（${sites.size}）", style = MaterialTheme.typography.labelMedium, color = IrisTheme.tokens.textMuted)
        sites.forEach { site ->
            ToggleSetting(site.displayName(), site.bool("enabled", site.child("irisMeta").bool("enabled", true))) {
                presenter.setSiteEnabled(site.text("siteKey", site.text("key")), it)
            }
        }
    }
}

@Composable
internal fun MobileRestoreBackup(text: String, model: IrisAppViewModel, close: () -> Unit) {
    var overwrite by remember { mutableStateOf(false) }
    MobilePanel("恢复本地备份？", close) {
        ToggleSetting("覆盖已有记录", overwrite) { overwrite = it }
        LiquidGlassButton("恢复", {
            close()
            model.settings.restoreBackup(text, overwrite) {
                model.library.refreshFavorites(); model.library.refreshHistory()
                model.catalog.loadDrama(); model.sourceSearch.loadPack()
            }
        }, style = LiquidGlassButtonStyle.Primary)
    }
}

@Composable
private fun TmdbSettings(state: SettingsState, model: IrisAppViewModel, close: () -> Unit) {
    val config = state.tmdb
    var api by remember(config["apiBase"]) { mutableStateOf(config.text("apiBase")) }
    var image by remember(config["imageBase"]) { mutableStateOf(config.text("imageBase")) }
    var key by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IrisCapsuleInput(api, { api = it }, placeholder = "TMDB API 地址")
        IrisCapsuleInput(image, { image = it }, placeholder = "TMDB 图片地址")
        IrisCapsuleInput(key, { key = it }, placeholder = if (config.bool("configured")) "已配置 Key（留空保持不变）" else "TMDB API Key", isPassword = true)
        MobileActions {
            LiquidGlassButton(
                if (state.savingTmdb) "保存中…" else "保存配置",
                { model.settings.setTmdb(api, image, key) { key = ""; model.catalog.loadDrama(); close() } },
                enabled = !state.savingTmdb,
                style = LiquidGlassButtonStyle.Primary,
                compact = true,
            )
            LiquidGlassButton(
                if (state.testingTmdb) "测试中…" else "测试连接",
                { model.settings.testTmdb() },
                enabled = !state.testingTmdb,
                compact = true,
            )
            LiquidGlassButton(
                "清除 Key",
                { model.settings.clearTmdb { model.catalog.loadDrama() } },
                enabled = config.bool("configured") && !state.savingTmdb,
                compact = true,
            )
        }
    }
}

@Composable
private fun BangumiSettings(state: SettingsState, model: IrisAppViewModel, close: () -> Unit) {
    val config = state.bangumi
    var api by remember(config["apiBase"]) { mutableStateOf(config.text("apiBase")) }
    var image by remember(config["imageBase"]) { mutableStateOf(config.text("imageBase")) }
    var token by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IrisCapsuleInput(api, { api = it }, placeholder = "Bangumi API 加速地址")
        IrisCapsuleInput(image, { image = it }, placeholder = "Bangumi 图片地址")
        IrisCapsuleInput(token, { token = it }, placeholder = "访问令牌（可选，留空保持不变）", isPassword = true)
        LiquidGlassButton(
            if (state.savingBangumi) "保存中…" else "保存配置",
            { model.settings.setBangumi(api, image, token) { token = ""; model.catalog.loadAnime(); close() } },
            enabled = !state.savingBangumi,
            style = LiquidGlassButtonStyle.Primary,
        )
    }
}

@Composable
internal fun MobileLiveQrDialog(qr: JsonObject, presenter: LivePresenter) {
    val context = LocalContext.current
    val link = qr.text("url", qr.text("qrUrl"))
    val preview = link.startsWith("https://preview.invalid/")
    val status = qr.text("state", "waitingScan")
    val isExpired = status == "expired"
    val isFailed = status in setOf("failed", "error")
    LaunchedEffect(qr["sessionId"], isExpired, isFailed) {
        if (!preview && !isExpired && !isFailed) {
            while (true) {
                delay(2000)
                presenter.pollQrLogin()
            }
        }
    }
    var launchError by remember(link) { mutableStateOf(false) }
    val statusText = when {
        preview -> "示范扫码授权"
        status == "waitingScan" -> "请使用哔哩哔哩 App 扫描上方二维码"
        status == "pendingConfirm" -> "已扫码，请在手机端确认登录"
        status in setOf("confirmed", "authorized", "success", "succeeded", "authenticated") -> "登录成功"
        isExpired -> "二维码已过期，请点击刷新"
        isFailed -> "登录失败，请刷新重试"
        else -> status
    }
    MobilePanel("哔哩哔哩扫码登录", presenter::cancelQrLogin) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            IrisQrCode(
                text = if (preview) "" else link,
                modifier = Modifier.size(196.dp),
                expired = isExpired,
                loading = !preview && link.isBlank(),
                previewLabel = if (preview) "示范扫码" else null,
                onRefresh = presenter::startQrLogin,
            )
        }
        Text(statusText, color = IrisTheme.tokens.textSecondary)
        if (launchError) IrisStatusBanner("无法打开登录地址。", tone = IrisStatusTone.Warning)
        MobileActions {
            LiquidGlassButton("刷新二维码", presenter::startQrLogin, compact = true)
            if (link.isNotBlank() && !preview) {
                LiquidGlassButton("打开登录地址", {
                    val uri = Uri.parse(link)
                    if (uri.scheme in setOf("https", "http")) {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                        catch (_: ActivityNotFoundException) { launchError = true }
                    }
                }, compact = true)
            }
            LiquidGlassButton(if (preview) "确认示范登录" else "检查登录状态", presenter::pollQrLogin, style = LiquidGlassButtonStyle.Primary, compact = true)
        }
    }
}
