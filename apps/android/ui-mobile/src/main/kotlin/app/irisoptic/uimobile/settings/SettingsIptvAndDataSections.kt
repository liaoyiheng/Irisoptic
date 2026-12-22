package app.irisoptic.uimobile.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.window.Dialog
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import app.irisoptic.featurestate.CatalogState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidConfirmDialog
import app.irisoptic.featurestate.IptvState
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.LibraryState
import app.irisoptic.featurestate.SettingsState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.serialization.json.JsonObject

@Composable
internal fun IptvSettingsSection(
    model: IrisAppViewModel,
    iptv: IptvState,
) {
    var adding by remember { mutableStateOf(false) }
    val activeSource = iptv.sourceId ?: iptv.sources.firstOrNull()?.let { it.text("sourceId", it.text("id")) }
    val refreshing = activeSource != null && activeSource in iptv.refreshing
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        IptvSourcesListCard(model = model, iptv = iptv)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsPillButton("添加电视订阅", { adding = true }, modifier = Modifier.weight(1f), primary = true)
            SettingsPillButton(
                label = if (refreshing) "刷新中…" else "立即刷新节目单",
                onClick = { if (activeSource != null) model.iptv.refreshSource(activeSource) },
                enabled = activeSource != null && !refreshing,
                modifier = Modifier.weight(1f),
            )
        }
        IptvGuideSettings(model = model, iptv = iptv)
    }
    if (adding) {
        Dialog(onDismissRequest = { adding = false }) {
            Column(Modifier.fillMaxWidth().background(IrisLiquidTheme.colors.grouped, RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState()).padding(12.dp)) {
                IptvAddSourceCard(model)
                SettingsPillButton("关闭", { adding = false }, Modifier.fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IptvSourcesListCard(model: IrisAppViewModel, iptv: IptvState) {
    SettingsGroupCard(title = "已有电视订阅源（${iptv.sources.size}）") {
        if (iptv.sources.isEmpty()) {
            SettingsNote(text = "暂无电视订阅源，可在下方添加 M3U 订阅地址。")
            return@SettingsGroupCard
        }
        iptv.sources.forEachIndexed { idx, entry ->
            val sourceId = entry.text("sourceId", entry.text("id"))
            val isSelected = iptv.sourceId == sourceId
            val refreshing = sourceId in iptv.refreshing
            if (idx > 0) SettingsDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsInfoRow(
                    title = settingsDisplayName(entry),
                    value = if (isSelected) "当前使用" else "",
                    subtitle = formatIptvSourceSummary(entry, iptv, sourceId),
                )
                iptv.refreshErrors[sourceId]?.let { err ->
                    SettingsStatusBanner(text = err.message, tone = SettingsWarningColor)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isSelected) {
                        SettingsPillButton(label = "设为当前", onClick = { model.iptv.showSource(sourceId) }, compact = true)
                    }
                    SettingsPillButton(
                        label = if (refreshing) "刷新中…" else "立即刷新",
                        onClick = { model.iptv.refreshSource(sourceId) },
                        enabled = !refreshing,
                        compact = true,
                    )
                    SettingsPillButton(
                        label = "删除",
                        onClick = { model.iptv.removeSource(sourceId) },
                        danger = true,
                        enabled = !refreshing,
                        compact = true,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IptvAddSourceCard(model: IrisAppViewModel) {
    var name by remember { mutableStateOf("") }
    var m3uUrl by remember { mutableStateOf("") }
    var epgUrl by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf("") }
    var submitError by remember { mutableStateOf("") }
    var localImportStatus by remember { mutableStateOf("") }
    var pendingAdd by remember { mutableStateOf(false) }
    var pendingLocalImport by remember { mutableStateOf(false) }
    var localRequest by remember { mutableStateOf<Pair<String, IptvState>?>(null) }
    var localFailure by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(localRequest) {
        val (submitted, before) = localRequest ?: return@LaunchedEffect
        val result = awaitLocalPlaylist(model, submitted, before)
        localFailure = result
        localImportStatus = if (result == null) "本地电视清单已导入。" else ""
        pendingLocalImport = false
        localRequest = null
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun submitSubscription() {
        val submittedName = name.trim()
        val submittedUrl = m3uUrl.trim()
        val before = model.iptv.state.value.sources
        pendingAdd = true
        scope.launch {
            model.iptv.addSource(submittedName, submittedUrl, epgUrl.trim()).join()
            val added = model.iptv.state.value.sources.any {
                it !in before && it.text("playlistUrl", it.text("url")) == submittedUrl
            }
            pendingAdd = false
            if (!added) submitError = "未确认订阅已添加，请检查订阅列表。"
            else if (name.trim() == submittedName && m3uUrl.trim() == submittedUrl) {
                name = ""; m3uUrl = ""; epgUrl = ""
                localImportStatus = "已添加电视订阅源。"
            }
        }
    }

    val localPlaylistPicker = rememberPlaylistPicker(
        onError = { formError = it; localImportStatus = "" },
    ) { fileName, content ->
        val sourceName = name.trim().ifBlank { fileName.substringBeforeLast('.').ifBlank { fileName } }
        localFailure = null
        formError = ""; submitError = ""; localImportStatus = "正在导入本地清单「$sourceName」…"
        localRequest = sourceName to model.iptv.state.value
        pendingLocalImport = true
        model.iptv.importLocalContent(name = sourceName, content = content, epgUrl = epgUrl.trim().ifBlank { null })
    }

    SettingsGroupCard(title = "添加电视订阅") {
        SettingsTextField(value = name, onValueChange = { name = it; formError = ""; submitError = "" }, label = "订阅名称 *", placeholder = "例如：我的电视直播源")
        SettingsTextField(value = m3uUrl, onValueChange = { m3uUrl = it; formError = ""; submitError = "" }, label = "M3U / M3U8 订阅地址 *", placeholder = "https://example.com/playlist.m3u")
        SettingsTextField(value = epgUrl, onValueChange = { epgUrl = it; submitError = "" }, label = "EPG 节目单地址（可选）", placeholder = "https://example.com/epg.xml")
        IptvAddSourceFeedback(formError, submitError, localFailure, localImportStatus, pendingLocalImport)
        PlaylistActions(pendingAdd, pendingLocalImport, {
            val error = subscriptionError(name.trim(), m3uUrl.trim())
            formError = error.orEmpty()
            if (error == null) {
                submitError = ""; localFailure = null; localImportStatus = ""
                submitSubscription()
            }
        }) { localPlaylistPicker.launch(arrayOf("*/*")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistActions(adding: Boolean, importing: Boolean, submit: () -> Unit, pick: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsPillButton(
            label = if (adding) "添加中…" else "添加订阅", onClick = submit,
            enabled = !adding && !importing, primary = true, compact = true,
        )
        SettingsPillButton(
            label = if (importing) "导入中…" else "导入本地清单 (.m3u/.m3u8/.txt)", onClick = pick,
            enabled = !adding && !importing, compact = true,
        )
    }
}

@Composable
private fun rememberPlaylistPicker(onError: (String) -> Unit, onPick: (String, String) -> Unit) =
    LocalContext.current.let { context ->
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val fileName = queryDocumentName(context, uri) ?: uri.lastPathSegment.orEmpty().ifBlank { "本地清单" }
            val content = readDocumentText(context, uri)
            if (content.isNullOrBlank()) onError("无法读取所选本地清单文件，请检查文件权限或内容。")
            else onPick(fileName, content)
        }
    }

private suspend fun awaitLocalPlaylist(model: IrisAppViewModel, name: String, before: IptvState): String? {
    val result = kotlinx.coroutines.withTimeoutOrNull(30_000) {
        model.iptv.state.first { state ->
            (state.importError != null && state.importError !== before.importError) ||
                state.sources.any { it.text("name") == name && it !in before.sources }
        }
    } ?: return "未确认导入结果，请核对订阅列表。"
    return result.importError?.message
}

@Composable
private fun IptvAddSourceFeedback(
    formError: String,
    submitError: String,
    importErrorMessage: String?,
    localImportStatus: String,
    pendingLocalImport: Boolean,
) {
    if (formError.isNotBlank()) SettingsStatusBanner(text = formError, tone = SettingsDangerColor)
    if (submitError.isNotBlank()) SettingsStatusBanner(text = submitError, tone = SettingsDangerColor)
    if (!importErrorMessage.isNullOrBlank()) {
        val bannerText = if (importErrorMessage.contains("HLS manifest requires direct playback", ignoreCase = true)) {
            "所选文件为单路 HLS 媒体流（非频道清单），无法作为 IPTV 清单导入，请使用本地或直接播放功能打开该流。"
        } else {
            "本地清单导入失败：$importErrorMessage"
        }
        SettingsStatusBanner(text = bannerText, tone = SettingsDangerColor)
    }
    if (localImportStatus.isNotBlank() && importErrorMessage.isNullOrBlank() && submitError.isBlank()) {
        SettingsStatusBanner(
            text = localImportStatus,
            tone = if (pendingLocalImport) SettingsWarningColor else SettingsSuccessColor,
        )
    }
}

@Composable
internal fun DataAndAboutSection(
    model: IrisAppViewModel,
    settings: SettingsState,
    library: LibraryState,
) {
    val catalog: CatalogState by model.catalog.state.collectAsStateWithLifecycle()
    var confirmClearSearch by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsGroupCard(title = "本机数据管理") {
            TorrentCacheRows(settings, model.settings)
            SettingsDivider()
            SettingsActionRow(
                title = "清理搜索记录",
                subtitle = "清除搜索页最近搜索词，保留观看历史与收藏。",
                value = "${catalog.searchHistory.size} 条",
                enabled = catalog.searchHistory.isNotEmpty(),
                onClick = { confirmClearSearch = true },
            )
            SettingsDivider()
            SettingsActionRow(
                title = "清空观看历史",
                subtitle = "清除本机观看进度，清空后将无法从旧位置续播。",
                value = "${library.history.size} 条",
                enabled = library.history.isNotEmpty(),
                onClick = { model.library.requestClearHistory() },
            )
            SettingsDivider()
            SettingsActionRow(
                title = "清空缓存",
                subtitle = "清理内存中的资料和片源详情，保留观看历史与收藏。",
                onClick = {
                    model.settings.clearAllCaches()
                    model.container.showToast("已清空资料和片源详情缓存", "success")
                },
            )
        }
        BackupRestoreCard(model = model)
        AboutIrisopticCard(preview = settings.preview)
    }

    if (confirmClearSearch) {
        ClearSearchHistoryConfirmDialog(
            onDismiss = { confirmClearSearch = false },
            onConfirm = {
                confirmClearSearch = false
                model.catalog.clearSearchHistory()
                model.library.clearSearchHistory()
                model.container.showToast("已清理搜索记录", "success")
            },
        )
    }
    if (library.confirmClearHistory) {
        ClearHistoryConfirmDialog(
            onDismiss = { model.library.cancelClearHistory() },
            onConfirm = { model.library.confirmClearHistory() },
        )
    }
}

@Composable
private fun BackupRestoreCard(model: IrisAppViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var restoreText by remember { mutableStateOf("") }
    var overwriteExisting by remember { mutableStateOf(false) }
    var backupNote by remember { mutableStateOf("") }

    val backupFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val loaded = readDocumentText(context, uri)
        if (!loaded.isNullOrBlank()) {
            restoreText = loaded
            backupNote = "已从文件读取备份内容（${loaded.length} 字符），点击「恢复配置」执行导入。"
        } else {
            backupNote = "无法读取所选备份文件，请检查文件权限后重试。"
        }
    }

    SettingsGroupCard(
        title = "本机配置备份与恢复",
        footer = "包含设置项、观看历史、作品收藏与片源收藏；不包含敏感加密凭据。",
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsPillButton(
                label = "导出并复制 JSON",
                onClick = {
                    model.settings.exportBackup { json ->
                        clipboard.setText(AnnotatedString(json))
                        backupNote = "已导出本机配置备份并复制到剪贴板（${json.length} 字符）。"
                        model.container.showToast("已导出配置并复制到剪贴板", "success")
                    }
                },
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SettingsPillButton(
                label = "从文件导入",
                onClick = { backupFilePicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SettingsTextField(
            value = restoreText,
            onValueChange = { restoreText = it },
            label = "粘贴备份 JSON 恢复",
            placeholder = "在此粘贴导出的 JSON 备份内容，或点击上方从文件导入",
            singleLine = false,
            maxLines = 4,
        )
        SettingsSwitchRow(
            title = "覆盖已有记录",
            subtitle = "开启后使用备份内容覆盖当前同键记录，关闭则仅合并新增项。",
            checked = overwriteExisting,
            onCheckedChange = { overwriteExisting = it },
        )
        SettingsPillButton(
            label = "恢复配置",
            onClick = {
                val payload = restoreText.trim()
                if (payload.isEmpty()) {
                    backupNote = "请先粘贴备份 JSON 或从文件导入。"
                } else {
                    model.settings.restoreBackup(payload, overwriteExisting) {
                        restoreText = ""
                        backupNote = "本机配置已恢复。"
                            reloadRestoredData(model)
                    }
                }
            },
            enabled = restoreText.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (backupNote.isNotBlank()) SettingsStatusBanner(text = backupNote)
    }
}

private fun reloadRestoredData(model: IrisAppViewModel) {
    // The restore hook also synchronizes library favorites and the active source pack.
    reloadTmdbShelves(model)
    model.catalog.loadAnime(forceRefresh = true)
    if (!model.iptv.state.value.loading) model.iptv.load(restore = false, forceRefresh = true)
    model.settings.refresh()
}

@Composable
private fun AboutIrisopticCard(preview: Boolean) {
    SettingsGroupCard(title = "关于 Irisoptic") {
        SettingsInfoRow(title = "应用版本", value = if (preview) "1.0 · 预览核心" else "1.0 · 原生核心")
        SettingsDivider()
        SettingsInfoRow(
            title = "资料来源",
            value = "",
            subtitle = "电影与剧集 · TMDB，动画 · Bangumi，观看服务 · JustWatch，直播 · Simple Live，频道 · iptv-org。",
        )
        SettingsNote(text = "This product uses the TMDB API but is not endorsed or certified by TMDB.")
        SettingsDivider()
        SettingsInfoRow(
            title = "开源许可",
            value = "",
            subtitle = "iptv-org/iptv 使用 Unlicense。各项目及第三方资料、图片遵循其来源标注的许可。",
        )
    }
}

@Composable
private fun ClearHistoryConfirmDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    LiquidConfirmDialog(
        visible = true,
        title = "清空观看历史？",
        message = "清空后将移除所有本机观看记录，无法从上次保存的位置续播。",
        confirmLabel = "确认清空",
        dismissLabel = "取消",
        isDestructive = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun ClearSearchHistoryConfirmDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    LiquidConfirmDialog(
        visible = true,
        title = "清理搜索记录？",
        message = "将清除搜索页最近搜索词与本机检索历史。",
        confirmLabel = "确认清理",
        dismissLabel = "取消",
        isDestructive = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

private fun formatIptvSourceSummary(entry: JsonObject, iptv: IptvState, sourceId: String): String {
    val rawUrl = entry.text("playlistUrl", entry.text("url")).trim()
    val typeLabel = resolveIptvSourceTypeLabel(rawUrl)
    val host = if (typeLabel == "远程订阅") {
        runCatching { Uri.parse(rawUrl).host.orEmpty() }.getOrDefault("")
    } else {
        ""
    }
    val sourceLabel = if (host.isNotBlank()) "$typeLabel · $host" else typeLabel
    val snapshotChannels = iptv.snapshots[sourceId]?.items("groups")?.sumOf { it.items("channels").size } ?: 0
    val reportedChannels = entry.number("channelCount", 0L).toInt()
    val channelCount = if (snapshotChannels > 0) snapshotChannels else reportedChannels
    val updatedRaw = iptv.lastRefreshedAt[sourceId]
        ?: entry.number("updatedAtMs", entry.number("updatedAt", entry.number("lastRefreshedAt", 0L)))
    val updatedLabel = formatIptvTimestamp(updatedRaw)
    return buildList {
        add(sourceLabel)
        if (channelCount > 0) add("$channelCount 个频道")
        if (updatedLabel.isNotBlank()) add("更新 $updatedLabel")
    }.joinToString(" · ")
}

private fun formatIptvTimestamp(raw: Long): String {
    if (raw <= 0L) return ""
    val millis = if (raw < 10_000_000_000L) raw * 1000L else raw
    return runCatching { SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(millis)) }.getOrDefault("")
}

private fun queryDocumentName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()

private fun readDocumentText(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
}.getOrNull()

private fun subscriptionError(name: String, url: String): String? = when {
    name.isBlank() -> "请输入订阅名称。"
    !url.startsWith("http://") && !url.startsWith("https://") -> "请输入完整的 HTTP 或 HTTPS M3U 订阅地址。"
    else -> null
}
