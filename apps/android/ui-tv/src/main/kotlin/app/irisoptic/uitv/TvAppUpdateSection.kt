package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisFormatUtils
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiAppUpdateCheckResult
import uniffi.iris_ffi.FfiAppUpdateDownloadStatus

@Composable
internal fun TvAppUpdateSection(
    state: IrisUiState,
    onCheckUpdate: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onResetDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
    onIgnoreVersion: (String) -> Unit,
    onSaveConfig: (manifestUrl: String, mirrorUrls: List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showConfigModal by rememberSaveable { mutableStateOf(false) }
    val checkResult = state.appUpdateCheckResult
    val download = state.appUpdateDownloadStatus

    TvSettingsGroupCard(title = "应用在线更新", modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TvUpdateVersionHeader(state = state, checkResult = checkResult)
            if (checkResult != null && checkResult.hasUpdate) TvUpdateReleaseInfo(checkResult)
            if (download != null && download.state != "idle") TvUpdateDownloadProgress(download)
            state.appUpdateMessage?.takeIf { it.isNotBlank() }?.let { TvUpdateStatusMessage(it) }
            TvUpdateActionRow(
                state = state,
                onCheckUpdate = onCheckUpdate,
                onStartDownload = onStartDownload,
                onCancelDownload = onCancelDownload,
                onResetDownload = onResetDownload,
                onInstallApk = onInstallApk,
                onIgnoreVersion = onIgnoreVersion,
                onOpenConfig = { showConfigModal = true },
            )
        }
    }

    if (showConfigModal) {
        TvAppUpdateConfigModal(
            initialManifestUrl = state.appUpdateConfig?.manifestUrl.orEmpty(),
            initialMirrors = state.appUpdateConfig?.mirrorUrls.orEmpty(),
            onDismiss = { showConfigModal = false },
            onConfirm = { manifestUrl, mirrors -> showConfigModal = false; onSaveConfig(manifestUrl, mirrors) },
        )
    }
}

@Composable
internal fun TvMandatoryUpdateModal(
    state: IrisUiState,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
) {
    val result = state.appUpdateCheckResult
    if (result == null || !result.hasUpdate || !result.mandatory) return

    val download = state.appUpdateDownloadStatus
    val isDownloading = download?.state == "downloading"
    val readyApkPath = download?.localPath?.takeIf { download.state == "completed" && it.isNotBlank() }
    val primaryFocus = remember { FocusRequester() }

    LaunchedEffect(result.latestVersion, isDownloading, readyApkPath != null) {
        runCatching { primaryFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).focusProperties { canFocus = false })
            TvMandatoryUpdateCard(
                state = state,
                result = result,
                isDownloading = isDownloading,
                readyApkPath = readyApkPath,
                primaryFocus = primaryFocus,
                onStartDownload = onStartDownload,
                onCancelDownload = onCancelDownload,
                onInstallApk = onInstallApk,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun TvMandatoryUpdateCard(
    state: IrisUiState,
    result: FfiAppUpdateCheckResult,
    isDownloading: Boolean,
    readyApkPath: String?,
    primaryFocus: FocusRequester,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val download = state.appUpdateDownloadStatus
    val currentVersion = "v${state.appUpdateVersionName.ifBlank { state.coreVersion }}"
    Column(
        modifier = modifier.fillMaxWidth(0.56f).irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp)).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "需要升级到 v${result.latestVersion}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = IrisTracking.heading,
                color = palette.tx,
            )
            TvUpdateTag(label = "强制更新", color = palette.err)
        }
        val pkgSize = result.`package`?.size?.takeIf { it > 0UL }?.let(IrisFormatUtils::formatBytes)
        val summary = listOfNotNull("当前版本 $currentVersion", pkgSize?.let { "安装包大小 $it" }).joinToString(" · ")
        Text(summary, style = IrisTypography.caption.tabularNums(), color = palette.tx2)
        if (result.releaseNotes.isNotBlank()) {
            Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
                Text(result.releaseNotes, style = IrisTypography.body, color = palette.tx2)
            }
        }
        if (download != null && download.state != "idle") TvUpdateDownloadProgress(download)
        state.appUpdateMessage?.takeIf { it.isNotBlank() }?.let { TvUpdateStatusMessage(it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            when {
                isDownloading -> TvFocusButton("取消下载", onCancelDownload, Modifier.focusRequester(primaryFocus), Icons.Rounded.Close)
                readyApkPath != null -> TvFocusButton("立即安装", { onInstallApk(readyApkPath) }, Modifier.focusRequester(primaryFocus), Icons.Rounded.SystemUpdateAlt, primary = true)
                else -> TvFocusButton("立即下载更新", onStartDownload, Modifier.focusRequester(primaryFocus), Icons.Rounded.SystemUpdateAlt, primary = true)
            }
        }
    }
}

@Composable
private fun TvUpdateVersionHeader(state: IrisUiState, checkResult: FfiAppUpdateCheckResult?) {
    val palette = IrisTheme.palette
    val versionText = "v${state.appUpdateVersionName.ifBlank { state.coreVersion }}"
    val (statusLabel, statusColor) = when {
        state.appUpdateChecking -> "正在检查…" to palette.accent
        checkResult == null -> "未检查" to palette.tx3
        !checkResult.hasUpdate -> "已是最新" to palette.ok
        checkResult.mandatory -> "发现强制更新 v${checkResult.latestVersion}" to palette.err
        checkResult.isIgnored -> "已忽略 v${checkResult.latestVersion}" to palette.tx3
        else -> "发现新版本 v${checkResult.latestVersion}" to palette.accent
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "当前版本 $versionText",
            modifier = Modifier.weight(1f),
            style = IrisTypography.sectionTitle.tabularNums(),
            color = palette.tx,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TvUpdateTag(label = statusLabel, color = statusColor)
        if (checkResult != null && checkResult.hasUpdate && checkResult.mandatory) {
            TvUpdateTag(label = "强更", color = palette.err)
        }
    }
}

@Composable
private fun TvUpdateReleaseInfo(checkResult: FfiAppUpdateCheckResult) {
    val palette = IrisTheme.palette
    val sizeText = checkResult.`package`?.size?.takeIf { it > 0UL }?.let(IrisFormatUtils::formatBytes)
    val metaParts = listOfNotNull(
        checkResult.channel.takeIf { it.isNotBlank() },
        sizeText?.let { "安装包 $it" },
        checkResult.publishedAt.takeIf { it.isNotBlank() },
    )
    if (metaParts.isNotEmpty()) {
        Text(metaParts.joinToString(" · "), style = IrisTypography.caption.tabularNums(), color = palette.tx3)
    }
    if (checkResult.releaseNotes.isNotBlank()) {
        Text(checkResult.releaseNotes, style = IrisTypography.body, color = palette.tx2, maxLines = 5, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TvUpdateDownloadProgress(download: FfiAppUpdateDownloadStatus) {
    val palette = IrisTheme.palette
    val fraction = (download.percent.toFloat() / 100f).coerceIn(0f, 1f)
    val totalLabel = if (download.totalBytes > 0UL) IrisFormatUtils.formatBytes(download.totalBytes) else "未知大小"
    val speedLabel = if (download.state == "downloading") IrisFormatUtils.formatSpeed(download.speedBytesPerSec).takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty() else ""
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = if (download.state == "failed") palette.err else palette.accent,
            trackColor = palette.fill,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${IrisFormatUtils.formatBytes(download.downloadedBytes)} / $totalLabel$speedLabel", style = IrisTypography.caption.tabularNums(), color = palette.tx2)
            Text("${download.percent}%", style = IrisTypography.label.tabularNums(), color = palette.tx)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvUpdateActionRow(
    state: IrisUiState,
    onCheckUpdate: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onResetDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
    onIgnoreVersion: (String) -> Unit,
    onOpenConfig: () -> Unit,
) {
    val checking = state.appUpdateChecking
    val checkResult = state.appUpdateCheckResult
    val download = state.appUpdateDownloadStatus
    val isDownloading = download?.state == "downloading"
    val readyApkPath = download?.localPath?.takeIf { download.state == "completed" && it.isNotBlank() }
    val hasUpdate = checkResult?.hasUpdate == true
    val ignorableVersion = checkResult?.takeIf { it.hasUpdate && !it.mandatory && !it.isIgnored && !isDownloading }?.latestVersion
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TvFocusButton(
            text = if (checking) "检查中…" else "检查更新",
            onClick = onCheckUpdate,
            icon = Icons.Rounded.Refresh,
            primary = !hasUpdate && readyApkPath == null,
            enabled = !checking && !isDownloading,
        )
        when {
            isDownloading -> TvFocusButton("取消下载", onCancelDownload, icon = Icons.Rounded.Close)
            readyApkPath != null -> TvFocusButton("立即安装", { onInstallApk(readyApkPath) }, icon = Icons.Rounded.SystemUpdateAlt, primary = true)
            hasUpdate -> TvFocusButton("下载更新", onStartDownload, icon = Icons.Rounded.SystemUpdateAlt, primary = true)
        }
        if (download != null && download.state != "idle" && !isDownloading) TvFocusButton("清除缓存", onResetDownload, icon = Icons.Rounded.Close)
        if (ignorableVersion != null) TvFocusButton("忽略此版本", { onIgnoreVersion(ignorableVersion) })
        TvFocusButton("配置更新源", onOpenConfig, icon = Icons.Rounded.Settings)
    }
}

@Composable
private fun TvAppUpdateConfigModal(
    initialManifestUrl: String,
    initialMirrors: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (manifestUrl: String, mirrorUrls: List<String>) -> Unit,
) {
    val palette = IrisTheme.palette
    var manifestUrl by remember { mutableStateOf(initialManifestUrl) }
    var mirrorsText by remember { mutableStateOf(initialMirrors.joinToString("\n")) }
    TvAnimatedModal(sheetEnter(), sheetExit(), onClosed = onDismiss) { close ->
        val cancelFocus = remember { FocusRequester() }
        Column(
            modifier = Modifier.fillMaxWidth(0.56f).irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("配置应用更新源", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, letterSpacing = IrisTracking.heading, color = palette.tx)
            OutlinedTextField(
                value = manifestUrl, onValueChange = { manifestUrl = it }, singleLine = true,
                label = { Text("主清单 URL (manifest.json)") },
                placeholder = { Text("https://example.com/irisoptic/manifest.json") },
                colors = tvOutlinedTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = mirrorsText, onValueChange = { mirrorsText = it }, minLines = 2, maxLines = 4,
                label = { Text("备用镜像 URL（每行或逗号分隔，可选）") },
                placeholder = { Text("https://mirror.example.com/irisoptic/manifest.json") },
                colors = tvOutlinedTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TvFocusButton("取消", close, Modifier.focusRequester(cancelFocus))
                Spacer(Modifier.size(12.dp))
                TvFocusButton("保存配置", primary = true, onClick = {
                    val mirrors = mirrorsText.lines().flatMap { it.split(',') }.map(String::trim).filter(String::isNotBlank)
                    onConfirm(manifestUrl.trim(), mirrors)
                })
            }
        }
        LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    }
}

@Composable
private fun TvUpdateStatusMessage(message: String) {
    val palette = IrisTheme.palette
    val isErr = message.contains("失败") || message.contains("异常") || message.contains("不存在") || message.contains("无效")
    Text(message, style = IrisTypography.caption, color = if (isErr) palette.err else palette.tx2)
}

@Composable
private fun TvUpdateTag(label: String, color: Color) {
    Surface(color = color.copy(alpha = 0.16f), shape = CircleShape) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = IrisTypography.label, color = color, maxLines = 1)
    }
}
