package app.irisoptic.uimobile.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.featurestate.SourceSearchState
import kotlinx.serialization.json.JsonObject

private const val DefaultTmdbApiBase = "https://api.themoviedb.org"
private const val DefaultTmdbImageBase = "https://image.tmdb.org/t/p/"
private const val DefaultBangumiApiBase = "https://api.bgm.tv"

internal fun reloadTmdbShelves(model: IrisAppViewModel) {
    model.catalog.loadMovieShelves()
    model.catalog.loadTvShelves()
}

@Composable
internal fun MetadataSettingsSection(
    model: IrisAppViewModel,
    settings: SettingsState,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TmdbConfigCard(model = model, settings = settings)
        BangumiConfigCard(model = model, settings = settings)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TmdbConfigCard(model: IrisAppViewModel, settings: SettingsState) {
    val tmdb = settings.tmdb
    val configured = tmdb.bool("configured")
    val maskedToken = resolveMaskedToken(tmdb, configured)
    var api by remember(tmdb["apiBase"]) { mutableStateOf(tmdb.text("apiBase").ifBlank { DefaultTmdbApiBase }) }
    var image by remember(tmdb["imageBase"]) { mutableStateOf(tmdb.text("imageBase").ifBlank { DefaultTmdbImageBase }) }
    var key by remember { mutableStateOf("") }

    SettingsGroupCard(
        title = "TMDB 资料服务",
        footer = "TMDB API 令牌仅保存在本机安全存储中；留空令牌字段保存时保持原有凭据不变。",
    ) {
        SettingsInfoRow(title = "API 令牌状态", value = maskedToken)
        SettingsTextField(
            value = key,
            onValueChange = { key = it },
            label = "TMDB API 令牌",
            placeholder = if (configured) "已保存 $maskedToken（留空保持不变）" else "输入 TMDB API Key 或 Read Access Token",
            isPassword = true,
        )
        SettingsTextField(value = api, onValueChange = { api = it }, label = "TMDB API 加速地址", placeholder = DefaultTmdbApiBase)
        SettingsTextField(value = image, onValueChange = { image = it }, label = "TMDB 图片加速地址", placeholder = DefaultTmdbImageBase)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsPillButton(
                label = if (settings.savingTmdb) "保存中…" else "保存 TMDB 配置",
                onClick = {
                    model.settings.setTmdb(api, image, key) {
                        key = ""
                        reloadTmdbShelves(model)
                    }
                },
                primary = true,
                enabled = !settings.savingTmdb,
                compact = true,
            )
            SettingsPillButton(
                label = if (settings.testingTmdb) "测试中…" else "测试连接",
                onClick = { model.settings.testTmdb() },
                enabled = !settings.testingTmdb,
                compact = true,
            )
            SettingsPillButton(
                label = "清除密钥",
                onClick = { model.settings.clearTmdb { reloadTmdbShelves(model) } },
                danger = true,
                enabled = configured && !settings.savingTmdb,
                compact = true,
            )
            SettingsPillButton(
                label = "恢复默认地址",
                onClick = { api = DefaultTmdbApiBase; image = DefaultTmdbImageBase },
                compact = true,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BangumiConfigCard(model: IrisAppViewModel, settings: SettingsState) {
    val bangumi = settings.bangumi
    var api by remember(bangumi["apiBase"]) { mutableStateOf(bangumi.text("apiBase").ifBlank { DefaultBangumiApiBase }) }
    var image by remember(bangumi["imageBase"]) { mutableStateOf(bangumi.text("imageBase")) }
    var token by remember { mutableStateOf("") }

    SettingsGroupCard(
        title = "Bangumi 番剧资料服务",
        footer = "支持独立配置 Bangumi API 与图片加速基地址，图片地址留空时使用官方源。",
    ) {
        SettingsTextField(value = api, onValueChange = { api = it }, label = "Bangumi API 加速地址", placeholder = DefaultBangumiApiBase)
        SettingsTextField(
            value = image,
            onValueChange = { image = it },
            label = "Bangumi 图片加速地址",
            placeholder = "可选，例如 https://lain.bgm.tv 镜像前缀",
        )
        SettingsTextField(
            value = token,
            onValueChange = { token = it },
            label = "Bangumi Access Token（可选）",
            placeholder = if (bangumi.bool("hasToken", bangumi.bool("configured"))) "已配置令牌（留空保持不变）" else "可选，留空按匿名访问",
            isPassword = true,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsPillButton(
                label = if (settings.savingBangumi) "保存中…" else "保存 Bangumi 配置",
                onClick = {
                    model.settings.setBangumi(api, image, token) {
                        token = ""
                        model.catalog.loadAnime(silent = false, forceRefresh = true)
                    }
                },
                primary = true,
                enabled = !settings.savingBangumi,
                compact = true,
            )
            SettingsPillButton(
                label = "恢复默认",
                onClick = { api = DefaultBangumiApiBase; image = "" },
                compact = true,
            )
        }
    }
}

@Composable
internal fun PackSettingsSection(
    model: IrisAppViewModel,
    settings: SettingsState,
    sources: SourceSearchState,
) {
    val sites = remember(sources.pack) { sources.pack.items("sites") }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CurrentPackCard(model = model, settings = settings, sources = sources)
        SourcePacksRegistryCard(model = model, settings = settings)
        SourcePackLocalImportCard(model = model, settings = settings)
        if (sites.isNotEmpty()) {
            PackSitesCard(sites = sites, onToggleSite = model.sourceSearch::setSiteEnabled)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CurrentPackCard(
    model: IrisAppViewModel,
    settings: SettingsState,
    sources: SourceSearchState,
) {
    val pack = sources.pack
    val installed = pack.bool("installed")
    val savedUrl = pack.text("subscriptionUrl")
    val revision = pack.text("revision", pack.text("version"))
    val packName = pack.text("name", pack.text("title")).ifBlank { if (installed) "已安装源包" else "未安装" }

    var url by remember { mutableStateOf(savedUrl) }
    var inlineError by remember { mutableStateOf("") }

    LaunchedEffect(savedUrl) { if (url.isBlank() && savedUrl.isNotBlank()) url = savedUrl }

    fun submitInstallUrl() {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            inlineError = "请输入完整的 HTTP 或 HTTPS 源包订阅地址。"
            return
        }
        inlineError = ""
        model.sourceSearch.installPack(trimmed)
    }

    SettingsGroupCard(title = "当前点播源包") {
        SettingsInfoRow(
            title = packName,
            value = if (installed) revision.ifBlank { "已启用" } else "未安装",
            subtitle = savedUrl.ifBlank { if (installed) "当前缓存未记录订阅地址" else "输入源包 JSON 订阅地址后安装" },
        )
        SettingsTextField(
            value = url,
            onValueChange = { url = it; inlineError = "" },
            label = "源包订阅地址 (URL)",
            placeholder = "https://example.com/source-pack.json",
            onSubmit = { if (!sources.installingPack) submitInstallUrl() },
        )
        if (inlineError.isNotBlank()) SettingsStatusBanner(text = inlineError, tone = SettingsDangerColor)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsPillButton(
                label = if (sources.installingPack) "处理中…" else "安装或更新",
                onClick = ::submitInstallUrl,
                primary = true,
                enabled = url.isNotBlank() && !sources.installingPack,
                compact = true,
            )
            if (settings.preview) {
                SettingsPillButton(
                    label = "安装示范源包",
                    onClick = {
                        inlineError = ""
                        model.sourceSearch.installPack("", fixture = true)
                    },
                    enabled = !sources.installingPack,
                    compact = true,
                )
            }
            if (installed) {
                PackInstalledActions(model = model, canCheckUpdate = pack.bool("canCheckUpdate"), busy = sources.installingPack)
            }
        }
    }
}

@Composable
private fun PackInstalledActions(model: IrisAppViewModel, canCheckUpdate: Boolean, busy: Boolean) {
    if (canCheckUpdate) {
        SettingsPillButton(
            label = "检查更新",
            onClick = { model.sourceSearch.checkPackUpdate(silent = false) },
            enabled = !busy,
            compact = true,
        )
    }
    SettingsPillButton(
        label = "回滚版本",
        onClick = {
            model.sourceSearch.rollbackPack(
                onFailure = { model.container.showToast(it.message, "error") },
                onSuccess = { model.container.showToast("已回滚到上一版本源包", "success") },
            )
        },
        enabled = !busy,
        compact = true,
    )
    SettingsPillButton(
        label = "卸载源包",
        onClick = { model.sourceSearch.uninstallPack() },
        danger = true,
        enabled = !busy,
        compact = true,
    )
}

@Composable
private fun PackSitesCard(
    sites: List<JsonObject>,
    onToggleSite: (String, Boolean) -> Unit,
) {
    var siteQuery by remember { mutableStateOf("") }
    val enabledCount = remember(sites) {
        sites.count { it.bool("enabled", it.child("irisMeta").bool("enabled", true)) }
    }
    val bulkTarget = resolveBulkSiteToggleTarget(enabledCount, sites.size)
    var tier by remember { mutableStateOf(0) }
    val filtered = remember(sites, tier, siteQuery) { filterSites(sites, tier, siteQuery) }
    val maxListHeight = (IrisLiquidTheme.metrics.viewportHeightDp * 0.56f).coerceAtMost(520.dp)
    SettingsGroupCard(title = "站点管理（${sites.size} 个站点）") {
        if (sites.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SettingsNote(text = formatEnabledSitesSummary(enabledCount, sites.size))
                SettingsPillButton(
                    label = if (bulkTarget) "全部启用" else "全部停用",
                    onClick = { toggleAllSites(sites, bulkTarget, onToggleSite) },
                    compact = true,
                )
            }
        }
        SiteTierSelector(tier) { tier = it }
        SettingsTextField(value = siteQuery, onValueChange = { siteQuery = it }, label = "", placeholder = "搜索站点名称或标识…")
        if (filtered.isEmpty()) {
            SettingsNote(text = "没有匹配的站点。")
        } else {
            val scrollModifier = if (sites.size > 12) {
                Modifier.fillMaxWidth().heightIn(max = maxListHeight).verticalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxWidth()
            }
            Column(modifier = scrollModifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                filtered.forEachIndexed { idx, site ->
                    val siteKey = site.text("siteKey", site.text("key"))
                    val enabled = site.bool("enabled", site.child("irisMeta").bool("enabled", true))
                    if (idx > 0) SettingsDivider()
                    SettingsSwitchRow(
                        title = settingsDisplayName(site),
                        subtitle = "${siteTier(site)?.let { SiteTierLabels[it] } ?: "未分级"} · $siteKey",
                        checked = enabled,
                        onCheckedChange = { onToggleSite(siteKey, it) },
                    )
                }
            }
        }
    }
}

private fun toggleAllSites(
    sites: List<JsonObject>,
    targetEnabled: Boolean,
    onToggleSite: (String, Boolean) -> Unit,
) {
    sites.forEach { site ->
        val siteKey = site.text("siteKey", site.text("key"))
        val enabled = site.bool("enabled", site.child("irisMeta").bool("enabled", true))
        if (siteKey.isNotBlank() && enabled != targetEnabled) {
            onToggleSite(siteKey, targetEnabled)
        }
    }
}

private fun resolveMaskedToken(tmdb: JsonObject, configured: Boolean): String {
    if (!configured) return "未配置"
    val suffix = tmdb.text("maskedKey", tmdb.text("tokenTail", tmdb.text("keySuffix")))
    return when {
        suffix.startsWith("••••") -> suffix
        suffix.isNotBlank() -> "••••${suffix.takeLast(4)}"
        else -> "••••已配置"
    }
}

internal fun settingsDisplayName(item: JsonObject): String =
    item.text("title", item.text("name", item.text("label", "未命名")))
