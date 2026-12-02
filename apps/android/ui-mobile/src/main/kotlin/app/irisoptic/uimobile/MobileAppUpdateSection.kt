package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisFormatUtils
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiAppUpdateCheckResult
import uniffi.iris_ffi.FfiAppUpdateDownloadStatus

@Composable
fun MobileAppUpdateSection(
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
    val palette = IrisTheme.palette
    val checkResult = state.appUpdateCheckResult
    val downloadStatus = state.appUpdateDownloadStatus
    val hasUpdate = state.appUpdateHasAvailable || checkResult?.hasUpdate == true

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IrisHairlineSectionHeader(title = "应用在线更新")
        MobileGroupCard {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                UpdateHeaderRow(
                    currentVersion = state.appUpdateVersionName.ifBlank { state.coreVersion },
                    hasUpdate = hasUpdate,
                    isMandatory = checkResult?.mandatory == true,
                    checking = state.appUpdateChecking,
                    onCheckUpdate = onCheckUpdate,
                )
                if (checkResult != null && checkResult.hasUpdate) {
                    UpdateResultBlock(checkResult, downloadStatus?.state, onStartDownload, onIgnoreVersion)
                }
                if (downloadStatus != null && downloadStatus.state != "idle") {
                    UpdateDownloadProgressBlock(downloadStatus, onCancelDownload, onInstallApk, onResetDownload)
                }
                state.appUpdateMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(msg, fontSize = 12.sp, color = resolveUpdateMessageColor(msg))
                }
                HorizontalDivider(color = palette.line)
                UpdateSourceConfigPanel(state = state, onSaveConfig = onSaveConfig)
            }
        }
    }
}

@Composable
private fun UpdateHeaderRow(
    currentVersion: String,
    hasUpdate: Boolean,
    isMandatory: Boolean,
    checking: Boolean,
    onCheckUpdate: () -> Unit,
) {
    val palette = IrisTheme.palette
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(18.dp), tint = palette.accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("v$currentVersion", style = IrisTypography.label, color = palette.tx)
                if (hasUpdate) {
                    UpdateBadge(
                        text = if (isMandatory) "强制更新" else "有新版本",
                        color = if (isMandatory) palette.err else palette.accent,
                    )
                }
            }
            Text("检查并安装最新 Android 安装包", style = IrisTypography.micro, color = palette.tx3)
        }
        IrisCinemaButton(
            onClick = onCheckUpdate,
            enabled = !checking,
            variant = IrisCinemaButtonVariant.SurfaceGlass,
            tvFocusRing = false,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
            if (checking) CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp, color = palette.tx)
            Text(if (checking) "检查中" else "检查更新", style = IrisTypography.micro.copy(color = palette.tx))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateResultBlock(
    result: FfiAppUpdateCheckResult,
    downloadState: String?,
    onStartDownload: () -> Unit,
    onIgnoreVersion: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val pkgSize = result.`package`?.size?.takeIf { it > 0uL }?.let(IrisFormatUtils::formatBytes)
    val meta = listOfNotNull(result.publishedAt.takeIf { it.isNotBlank() }, pkgSize?.let { "大小 $it" }).joinToString(" · ")
    val canStart = result.`package` != null && downloadState !in setOf("downloading", "verifying", "ready")

    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), palette.bgSunk, border = BorderStroke(1.dp, palette.line)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("v${result.latestVersion}", style = IrisTypography.label, color = palette.tx)
                if (result.mandatory) UpdateBadge(text = "mandatory", color = palette.err)
            }
            if (meta.isNotBlank()) Text(meta, style = IrisTypography.micro, color = palette.tx3)
            if (result.releaseNotes.isNotBlank()) Text(result.releaseNotes, style = IrisTypography.caption, color = palette.tx2)
            if (canStart || !result.mandatory) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canStart) {
                        val label = if (downloadState == "failed" || downloadState == "cancelled") "重新下载" else "下载更新"
                        UpdatePrimaryActionButton(label = label, onClick = onStartDownload)
                    }
                    if (!result.mandatory) {
                        UpdateGlassButton(label = "忽略此版本", color = palette.tx2) { onIgnoreVersion(result.latestVersion) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateDownloadProgressBlock(
    status: FfiAppUpdateDownloadStatus,
    onCancelDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
    onResetDownload: (() -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    val progress = status.percent.toInt().coerceIn(0, 100) / 100f
    val totalText = if (status.totalBytes > 0uL) IrisFormatUtils.formatBytes(status.totalBytes) else "未知大小"
    val speedText = if (status.state == "downloading") IrisFormatUtils.formatSpeed(status.speedBytesPerSec).takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty() else ""

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = if (status.state == "failed") palette.err else palette.accent,
            trackColor = palette.bgSunk,
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("${IrisFormatUtils.formatBytes(status.downloadedBytes)} / $totalText$speedText", style = IrisTypography.micro, color = palette.tx2)
            Text("${status.percent}%", style = IrisTypography.micro, color = palette.tx)
        }
        status.error?.takeIf { it.isNotBlank() && status.state == "failed" }?.let { err ->
            Text(err, fontSize = 12.sp, color = palette.err)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.state == "downloading" || status.state == "verifying") {
                UpdateGlassButton(label = "取消", color = palette.tx, onClick = onCancelDownload)
            }
            status.localPath?.takeIf { status.state == "ready" && it.isNotBlank() }?.let { path ->
                UpdatePrimaryActionButton(label = "立即安装", onClick = { onInstallApk(path) })
            }
            if (onResetDownload != null && (status.state == "failed" || status.state == "cancelled")) {
                UpdateGlassButton(label = "清除状态", color = palette.tx2, onClick = onResetDownload)
            }
        }
    }
}

@Composable
private fun UpdateSourceConfigPanel(
    state: IrisUiState,
    onSaveConfig: (manifestUrl: String, mirrorUrls: List<String>) -> Unit,
) {
    val palette = IrisTheme.palette
    var expanded by rememberSaveable { mutableStateOf(false) }
    var edited by rememberSaveable { mutableStateOf(false) }
    var manifestUrl by rememberSaveable { mutableStateOf(state.appUpdateConfig?.manifestUrl.orEmpty()) }
    var mirrorsInput by rememberSaveable { mutableStateOf(state.appUpdateConfig?.mirrorUrls?.joinToString("\n").orEmpty()) }

    LaunchedEffect(state.appUpdateConfig?.manifestUrl, state.appUpdateConfig?.mirrorUrls) {
        val cfg = state.appUpdateConfig ?: return@LaunchedEffect
        if (!edited) {
            manifestUrl = cfg.manifestUrl
            mirrorsInput = cfg.mirrorUrls.joinToString("\n")
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { expanded = !expanded }.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("更新源与镜像设置", style = IrisTypography.label, color = palette.tx2)
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = palette.tx3)
    }

    AnimatedVisibility(visible = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = manifestUrl,
                onValueChange = { manifestUrl = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("主 update-manifest.json URL", fontSize = 12.sp) },
                placeholder = { Text("https://example.com/update-manifest.json", fontSize = 12.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                colors = irisOutlinedTextFieldColors(),
            )
            OutlinedTextField(
                value = mirrorsInput,
                onValueChange = { mirrorsInput = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("备用镜像 URL（换行或逗号分隔）", fontSize = 12.sp) },
                placeholder = { Text("https://mirror1.example.com/\nhttps://mirror2.example.com/", fontSize = 12.sp) },
                minLines = 2,
                maxLines = 4,
                colors = irisOutlinedTextFieldColors(),
            )
            UpdatePrimaryActionButton(label = "保存更新源") {
                val mirrors = mirrorsInput.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }
                edited = false
                onSaveConfig(manifestUrl.trim(), mirrors)
            }
        }
    }
}

@Composable
fun MobileMandatoryUpdateDialog(
    state: IrisUiState,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: (String) -> Unit,
) {
    val result = state.appUpdateCheckResult ?: return
    if (!result.hasUpdate || !result.mandatory) return

    val palette = IrisTheme.palette
    val downloadStatus = state.appUpdateDownloadStatus
    val sheetShape = RoundedCornerShape(24.dp)
    val pkgSize = result.`package`?.size?.takeIf { it > 0uL }?.let(IrisFormatUtils::formatBytes)
    val subtitle = listOfNotNull(result.publishedAt.takeIf { it.isNotBlank() }, pkgSize?.let { "包大小 $it" }).joinToString(" · ")
    val canStart = result.`package` != null && downloadStatus?.state !in setOf("downloading", "verifying", "ready")

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 400.dp).fillMaxWidth()
                .irisGlass(IrisGlassVariant.Sheet, sheetShape).border(1.dp, palette.sheetBorder, sheetShape)
                .clip(sheetShape).padding(20.dp),
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(34.dp).background(palette.accentSoft, CircleShape), Alignment.Center) {
                        Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(18.dp), tint = palette.accent)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("发现强制更新 v${result.latestVersion}", style = IrisTypography.sectionTitle, color = palette.tx)
                        if (subtitle.isNotBlank()) Text(subtitle, style = IrisTypography.micro, color = palette.tx3)
                    }
                }
                if (result.releaseNotes.isNotBlank()) {
                    Text(
                        result.releaseNotes,
                        style = IrisTypography.caption,
                        color = palette.tx2,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                    )
                }
                if (downloadStatus != null && downloadStatus.state != "idle") {
                    UpdateDownloadProgressBlock(downloadStatus, onCancelDownload, onInstallApk)
                }
                state.appUpdateMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(msg, fontSize = 12.sp, color = resolveUpdateMessageColor(msg))
                }
                if (canStart) {
                    val label = if (downloadStatus?.state == "failed" || downloadStatus?.state == "cancelled") "重试下载" else "立即下载更新"
                    UpdatePrimaryActionButton(label = label, modifier = Modifier.fillMaxWidth(), onClick = onStartDownload)
                }
            }
        }
    }
}

@Composable
private fun UpdatePrimaryActionButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    MobilePrimaryButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)) {
        Text(label, style = IrisTypography.micro.copy(fontWeight = FontWeight.SemiBold, color = LocalContentColor.current))
    }
}

@Composable
private fun UpdateGlassButton(label: String, color: Color, onClick: () -> Unit) {
    IrisCinemaButton(
        onClick = onClick,
        variant = IrisCinemaButtonVariant.SurfaceGlass,
        tvFocusRing = false,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, style = IrisTypography.micro, color = color)
    }
}

@Composable
private fun UpdateBadge(text: String, color: Color) {
    Surface(shape = CircleShape, color = color.copy(alpha = 0.14f), border = BorderStroke(1.dp, color.copy(alpha = 0.35f))) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun resolveUpdateMessageColor(message: String): Color {
    val palette = IrisTheme.palette
    return when {
        "失败" in message || "不存在" in message || "无效" in message -> palette.err
        "可立即安装" in message || "已保存" in message || "已拉起" in message || "最新" in message -> palette.ok
        else -> palette.tx2
    }
}
