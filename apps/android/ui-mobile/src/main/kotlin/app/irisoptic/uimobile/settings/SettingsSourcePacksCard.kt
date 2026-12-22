package app.irisoptic.uimobile.settings

import kotlinx.coroutines.flow.first
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SettingsState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.serialization.json.JsonObject

internal val SiteTierLabels = listOf("全部", "4K 网盘", "在线站", "CMS 采集", "磁力")

internal fun siteTier(site: JsonObject): Int? =
    site.text("tier", site.child("irisMeta").text("tier")).toIntOrNull()?.takeIf { it in 1..4 }

internal fun filterSites(sites: List<JsonObject>, tier: Int, query: String): List<JsonObject> {
    val needle = query.trim()
    return sites.filter { site ->
        (tier == 0 || siteTier(site) == tier) &&
            (settingsDisplayName(site).contains(needle, ignoreCase = true) ||
                site.text("siteKey", site.text("key")).contains(needle, ignoreCase = true))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SiteTierSelector(selected: Int, select: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SiteTierLabels.forEachIndexed { index, label ->
            SettingsPillButton(label = label, onClick = { select(index) }, primary = selected == index, compact = true)
        }
    }
}

private data class PackUpdateBadge(
    val label: String,
    val tone: Color,
    val updateAvailable: Boolean = false,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourcePacksRegistryCard(
    model: IrisAppViewModel,
    settings: SettingsState,
) {
    val packs = settings.sourcePacks
    val resultsByPack = remember(settings.packUpdateResults) {
        settings.packUpdateResults.associateBy { it.text("packId") }
    }

    SettingsGroupCard(
        title = "已安装源包列表（${packs.size}）",
        footer = "切换活动源包或自动更新时，若试启校验失败，核心会自动回滚至上一个已验证的活动源包。",
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsPillButton(
                label = "检查全部更新",
                onClick = { model.settings.checkSourcePackUpdates(packId = null, autoApply = false) },
                primary = true,
                enabled = packs.isNotEmpty(),
                compact = true,
            )
            SettingsPillButton(
                label = "检查并自动更新",
                onClick = { model.settings.checkSourcePackUpdates(packId = null, autoApply = true) },
                enabled = packs.isNotEmpty(),
                compact = true,
            )
            SettingsPillButton(
                label = "刷新列表",
                onClick = { model.settings.refreshSourcePacks() },
                compact = true,
            )
        }
        if (packs.isEmpty()) {
            SettingsNote(text = "暂无已登记的多源包记录，可通过上方 URL 订阅或下方本地导入添加。")
            return@SettingsGroupCard
        }
        packs.forEachIndexed { idx, pack ->
            if (idx > 0) SettingsDivider()
            val packId = pack.text("packId")
            SourcePackEntryRow(
                pack = pack,
                updateResult = resultsByPack[packId],
                onSwitch = { model.settings.switchSourcePack(packId) },
                onCheckUpdate = { autoApply -> model.settings.checkSourcePackUpdates(packId = packId, autoApply = autoApply) },
                onRemove = { model.settings.removeSourcePack(packId) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourcePackEntryRow(
    pack: JsonObject,
    updateResult: JsonObject?,
    onSwitch: () -> Unit,
    onCheckUpdate: (autoApply: Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val packId = pack.text("packId")
    val name = pack.text("name").ifBlank { packId.ifBlank { "未命名源包" } }
    val version = pack.text("version").ifBlank { "未知版本" }
    val isActive = pack.bool("isActive")
    val source = pack.child("source")
    val isSubscription = source.text("type").equals("subscription", ignoreCase = true)
    val sourceLabel = formatPackSourceLabel(source, isSubscription)
    val checkedLabel = formatCheckedTimestamp(pack.number("lastCheckedAt", 0L))
    val subtitle = buildString {
        append("$packId · $sourceLabel")
        if (checkedLabel.isNotBlank()) append(" · 上次检查 $checkedLabel")
    }
    val updateBadge = updateResult?.let { resolveUpdateBadge(it.child("status")) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsInfoRow(
            title = name,
            value = if (isActive) "当前活动 · v$version" else "v$version",
            subtitle = subtitle,
        )
        updateBadge?.let { badge ->
            SettingsStatusBanner(text = badge.label, tone = badge.tone)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isActive && packId.isNotBlank()) {
                SettingsPillButton(label = "设为活动", onClick = onSwitch, primary = true, compact = true)
            }
            if (isSubscription && packId.isNotBlank()) {
                SettingsPillButton(label = "检查更新", onClick = { onCheckUpdate(false) }, compact = true)
                if (updateBadge?.updateAvailable == true) {
                    SettingsPillButton(label = "应用更新", onClick = { onCheckUpdate(true) }, primary = true, compact = true)
                }
            }
            if (packId.isNotBlank()) {
                SettingsPillButton(label = "移除", onClick = onRemove, danger = true, compact = true)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourcePackLocalImportCard(
    model: IrisAppViewModel,
    settings: SettingsState,
) {
    val context = LocalContext.current
    var localPath by remember { mutableStateOf("") }
    var importNote by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf("") }
    var pendingPath by remember { mutableStateOf<String?>(null) }
    val pendingImport = pendingPath != null
    var before by remember { mutableStateOf(settings.sourcePacks) }
    LaunchedEffect(pendingPath) {
        val path = pendingPath ?: return@LaunchedEffect
        val matched = kotlinx.coroutines.withTimeoutOrNull(10_000) {
            model.settings.state.first { state -> importedPackActive(path, before, state.sourcePacks) }
        }
        importNote = if (matched != null) "本地源包已启用。" else ""
        if (matched == null) importError = "未确认此源包已启用，请核对活动源包。"
        pendingPath = null
    }
    fun submitLocalImport(path: String) {
        importError = ""
        importNote = "正在导入本地源包…"
        before = model.settings.state.value.sourcePacks
        pendingPath = path
        model.settings.importLocalSourcePack(path = path, activate = true)
    }
    val localPackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val stagedPath = stagePickedPackFile(context, uri)
        if (stagedPath == null) {
            importError = "无法读取所选本地源包文件，请检查文件权限后重试。"
            importNote = ""
            return@rememberLauncherForActivityResult
        }
        localPath = stagedPath
        submitLocalImport(stagedPath)
    }

    SettingsGroupCard(
        title = "本地源包导入",
        footer = "支持导入本地清单或源包目录路径；导入后自动启用，校验失败时保持原活动源包不受影响。",
    ) {
        SettingsTextField(
            value = localPath,
            onValueChange = { localPath = it; importError = ""; importNote = "" },
            label = "本地源包路径",
            placeholder = "/storage/emulated/0/.../manifest.json 或选择文件",
        )
        if (importError.isNotBlank()) SettingsStatusBanner(text = importError, tone = SettingsDangerColor)
        if (importNote.isNotBlank() && importError.isBlank()) {
            SettingsStatusBanner(
                text = importNote,
                tone = if (pendingImport) SettingsWarningColor else SettingsSuccessColor,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsPillButton(
                label = "选择本地文件导入",
                onClick = { localPackPicker.launch(arrayOf("*/*")) },
                primary = true,
                enabled = !pendingImport,
                compact = true,
            )
            SettingsPillButton(
                label = if (pendingImport) "导入中…" else "按路径导入并启用",
                onClick = { submitLocalImport(localPath.trim()) },
                enabled = localPath.isNotBlank() && !pendingImport,
                compact = true,
            )
        }
    }
}

internal fun importedPackActive(path: String, before: List<JsonObject>, after: List<JsonObject>): Boolean =
    after.any { pack ->
        val source = pack.child("source")
        pack.bool("isActive") && pack !in before && source.text("origin_path", source.text("originPath")) == path
    }

private fun formatPackSourceLabel(source: JsonObject, isSubscription: Boolean): String =
    if (isSubscription) {
        val url = source.text("url")
        if (url.isNotBlank()) "订阅 ($url)" else "远端订阅"
    } else {
        val origin = source.text("origin_path", source.text("originPath"))
        if (origin.isNotBlank()) "本地导入 ($origin)" else "本地导入"
    }

private fun formatCheckedTimestamp(raw: Long): String {
    if (raw <= 0L) return ""
    val millis = if (raw < 10_000_000_000L) raw * 1000L else raw
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(millis))
    }.getOrDefault("")
}

private fun resolveUpdateBadge(status: JsonObject): PackUpdateBadge? = when (status.text("state")) {
    "upToDate" -> PackUpdateBadge(label = "状态：已是最新版本 (ETag 校验一致)", tone = SettingsSuccessColor)
    "updateAvailable" -> {
        val ver = status.text("version").ifBlank { "新版本" }
        PackUpdateBadge(label = "状态：发现新版本 $ver", tone = SettingsWarningColor, updateAvailable = true)
    }
    "updated" -> {
        val nextVer = status.text("newVersion").ifBlank { "最新版" }
        PackUpdateBadge(label = "状态：已自动更新至 $nextVer", tone = SettingsSuccessColor)
    }
    "skippedLocal" -> PackUpdateBadge(label = "状态：本地导入源包已跳过远端更新检查", tone = Color(0xFF8E8E93))
    "failed" -> {
        val detail = status.text("message").ifBlank { "更新检查或试启失败，已保留原活动源包" }
        PackUpdateBadge(label = "状态：失败（$detail）", tone = SettingsDangerColor)
    }
    else -> null
}

private fun stagePickedPackFile(context: Context, uri: Uri): String? = runCatching {
    val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }.orEmpty().ifBlank { "source-pack-${System.currentTimeMillis()}.json" }
    val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val dir = File(context.cacheDir, "source-packs").apply { mkdirs() }
    val outFile = File(dir, safeName)
    context.contentResolver.openInputStream(uri)?.use { input ->
        outFile.outputStream().use { output -> input.copyTo(output) }
    } ?: return null
    outFile.absolutePath
}.getOrNull()
