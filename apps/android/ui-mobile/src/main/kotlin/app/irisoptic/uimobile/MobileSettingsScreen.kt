package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisAppleSwitch
import app.irisoptic.designsystem.IrisAppleSwitchSize
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisHairlineSectionHeader
import app.irisoptic.designsystem.IrisPlaceholderCard
import app.irisoptic.designsystem.IrisStatusCard
import app.irisoptic.designsystem.IrisStatusRow
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.featurestate.IrisMountEntry
import app.irisoptic.featurestate.IrisPlaybackPrefs
import app.irisoptic.featurestate.IrisUiState

@Composable
fun MobileSettingsScreen(
    state: IrisUiState,
    prefs: IrisPlaybackPrefs,
    onUpdatePrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit,
    onSetHomeRecommendMode: (String) -> Unit,
    onSaveTmdbConfig: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit = { _, _, _, _ -> },
    onTestTmdbConnection: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit = { _, _, _, _ -> },
    onOpenSourceSheet: () -> Unit,
    onRefreshCore: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: (json: String, overwrite: Boolean) -> Unit,
    onAddMount: (IrisMountEntry) -> Unit,
    onRemoveMount: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    standalone: Boolean = true,
    onSetDarkTheme: (Boolean) -> Unit = {},
    onInstallOrUpdateSourcePack: (String) -> Unit = {},
    onCheckSourcePackUpdate: () -> Unit = {},
    onUninstallSourcePack: () -> Unit = {},
    onRefreshPanState: () -> Unit = {},
    onSavePanCreds: (String, Map<String, String>) -> Unit = { _, _ -> },
    onVerifyPanCreds: (String) -> Unit = {},
    onCleanupPanTemp: (String) -> Unit = {},
    onDeletePanCreds: (String) -> Unit = {},
    onStartPanQrLogin: (String) -> Unit = {},
    onCheckAppUpdate: () -> Unit = {},
    onStartAppUpdateDownload: () -> Unit = {},
    onCancelAppUpdateDownload: () -> Unit = {},
    onResetAppUpdateDownload: () -> Unit = {},
    onInstallAppUpdateApk: (String) -> Unit = {},
    onIgnoreAppUpdateVersion: (String) -> Unit = {},
    onSaveAppUpdateConfig: (String, List<String>) -> Unit = { _, _ -> },
) {
    val palette = IrisTheme.palette
    val recommendModes = listOf(
        IrisUiState.HOME_MODE_TMDB to "TMDB 放映室",
        IrisUiState.HOME_MODE_OFF to "关闭",
    )
    val selectedModeIdx = recommendModes.indexOfFirst { it.first == state.homeRecommendMode }
        .coerceAtLeast(0)

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val layout = if (standalone) {
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = navBottom + 104.dp)
    } else Modifier.fillMaxWidth()

    Column(modifier.then(layout), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (standalone) {
            Text("设置", style = IrisTypography.pageTitle, color = palette.tx)
        }
        MobileAppearanceThemeCard(darkTheme = state.darkTheme, onSetDarkTheme = onSetDarkTheme)
        val rowPad = PaddingValues(horizontal = 16.dp, vertical = 13.dp)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IrisHairlineSectionHeader(title = "多仓与站源")
            MobileGroupCard {
                IrisHairlineRow(
                    title = "管理点播配置",
                    subtitle = state.activeConfig?.let { "${it.name} · ${state.activeSites.size} 个站点" }
                        ?: "尚未导入点播配置",
                    leading = { Icon(Icons.Rounded.Router, null, Modifier.size(18.dp), tint = palette.accent) },
                    trailing = {
                        Text("管理", style = IrisTypography.caption, color = palette.tx2)
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = palette.tx3)
                    },
                    onClick = onOpenSourceSheet,
                    showDivider = true,
                    contentPadding = rowPad,
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("首页推荐来源", style = IrisTypography.label, color = palette.tx)
                    MobileSegmentedControl(
                        options = recommendModes.map { it.second },
                        selectedIndex = selectedModeIdx,
                        onSelect = { index -> onSetHomeRecommendMode(recommendModes[index].first) },
                    )
                }
            }
        }

        MobileTmdbSettingsSection(
            state = state,
            onSaveTmdbConfig = onSaveTmdbConfig,
            onTestTmdbConnection = onTestTmdbConnection,
        )

        MobileSourcePackPanSection(
            state = state,
            onInstallOrUpdate = onInstallOrUpdateSourcePack,
            onCheckUpdate = onCheckSourcePackUpdate,
            onUninstall = onUninstallSourcePack,
            onRefreshPan = onRefreshPanState,
            onSavePanCreds = onSavePanCreds,
            onVerifyPanCreds = onVerifyPanCreds,
            onCleanupPanTemp = onCleanupPanTemp,
            onDeletePanCreds = onDeletePanCreds,
            onStartPanQrLogin = onStartPanQrLogin,
        )
        PlaybackSettingsGroup(prefs, onUpdatePrefs, onShowMessage)
        LocalBackupSection(state, onExportBackup, onRestoreBackup, onShowMessage)
        AccountSettingsSection(
            mounts = state.userMounts,
            onAddMount = onAddMount,
            onRemoveMount = onRemoveMount,
        )
        CoreInfoGroup(state, onRefreshCore)
        MobileAppUpdateSection(
            state = state,
            onCheckUpdate = onCheckAppUpdate,
            onStartDownload = onStartAppUpdateDownload,
            onCancelDownload = onCancelAppUpdateDownload,
            onResetDownload = onResetAppUpdateDownload,
            onInstallApk = onInstallAppUpdateApk,
            onIgnoreVersion = onIgnoreAppUpdateVersion,
            onSaveConfig = onSaveAppUpdateConfig,
        )
    }
}

@Composable
private fun PlaybackSettingsGroup(
    prefs: IrisPlaybackPrefs,
    onUpdatePrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val rowPad = PaddingValues(horizontal = 16.dp, vertical = 13.dp)
    val engineLabel = if (prefs.engineName == IrisPlaybackPrefs.ENGINE_MPV) "libmpv" else "ExoPlayer + FFmpeg"
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IrisHairlineSectionHeader(title = "播放与解码")
            MobileGroupCard {
                IrisHairlineRow(
                    title = "默认播放内核",
                    leading = {
                        Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp), tint = palette.accent)
                    },
                    trailing = {
                        Text(engineLabel, style = IrisTypography.caption, color = palette.tx2)
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = palette.tx3)
                    },
                    onClick = {
                        val nextEngine = if (prefs.engineName == IrisPlaybackPrefs.ENGINE_MPV) {
                            IrisPlaybackPrefs.ENGINE_EXO
                        } else {
                            IrisPlaybackPrefs.ENGINE_MPV
                        }
                        val nextLabel = if (nextEngine == IrisPlaybackPrefs.ENGINE_MPV) "libmpv" else "ExoPlayer + FFmpeg"
                        onUpdatePrefs { it.copy(engineName = nextEngine) }
                        onShowMessage("默认播放内核已切换为：$nextLabel")
                    },
                    showDivider = true,
                    contentPadding = rowPad,
                )
                PreferenceSwitchRow(
                    title = "软件解码优先",
                    subtitle = "遇到硬解绿屏或花屏时启用",
                    checked = prefs.softDecodePreferred,
                    onCheckedChange = { checked -> onUpdatePrefs { it.copy(softDecodePreferred = checked) } },
                )
                PreferenceSwitchRow(
                    title = "自动跳过片头片尾",
                    checked = prefs.skipIntroOutro,
                    onCheckedChange = { checked -> onUpdatePrefs { it.copy(skipIntroOutro = checked) } },
                )
                PreferenceSwitchRow(
                    title = "后台自动画中画",
                    subtitle = "播放中切到后台时自动缩小为悬浮窗",
                    checked = prefs.autoEnterPip,
                    onCheckedChange = { checked -> onUpdatePrefs { it.copy(autoEnterPip = checked) } },
                )
                PreferenceSwitchRow(
                    title = "自动故障换线",
                    subtitle = "播放流失败时自动切换可用线路并保留进度",
                    checked = prefs.autoFallbackLine,
                    onCheckedChange = { checked -> onUpdatePrefs { it.copy(autoFallbackLine = checked) } },
                    showDivider = false,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IrisHairlineSectionHeader(title = "弹幕与隐私")
            MobileGroupCard {
                PreferenceSwitchRow(
                    title = "默认开启弹幕",
                    checked = prefs.danmakuEnabled,
                    onCheckedChange = { checked -> onUpdatePrefs { it.copy(danmakuEnabled = checked) } },
                )
                PreferenceSwitchRow(
                    title = "无痕播放",
                    subtitle = "播放期间不写入本地观看历史",
                    checked = prefs.incognitoMode,
                    onCheckedChange = { checked -> onUpdatePrefs { it.copy(incognitoMode = checked) } },
                    showDivider = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalBackupSection(
    state: IrisUiState,
    onExportBackup: () -> Unit,
    onRestoreBackup: (String, Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val clipboard = LocalClipboardManager.current
    var showRestoreBox by rememberSaveable { mutableStateOf(false) }
    var restoreJson by remember { mutableStateOf("") }
    var overwrite by rememberSaveable { mutableStateOf(true) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IrisHairlineSectionHeader(title = "本地备份与恢复")
        MobileGroupCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Backup, null, Modifier.size(18.dp), tint = palette.accent)
                    Column(Modifier.weight(1f)) {
                        Text("收藏、历史与偏好快照", style = IrisTypography.label, color = palette.tx)
                        Text("支持离线 JSON 导出、剪贴板转移与一键恢复", style = IrisTypography.micro, color = palette.tx3)
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MobilePrimaryButton(
                        onClick = onExportBackup,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        Text("导出本地备份", style = IrisTypography.caption.copy(fontWeight = FontWeight.Medium, color = LocalContentColor.current))
                    }
                    if (!state.lastExportedBackupJson.isNullOrBlank()) {
                        IrisCinemaButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.lastExportedBackupJson.orEmpty()))
                                onShowMessage("已复制备份 JSON 到剪贴板")
                            },
                            variant = IrisCinemaButtonVariant.SurfaceGlass,
                            tvFocusRing = false,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(14.dp), tint = palette.tx)
                            Text("复制备份", style = IrisTypography.caption, color = palette.tx)
                        }
                    }
                    IrisCinemaButton(
                        onClick = { showRestoreBox = !showRestoreBox },
                        variant = IrisCinemaButtonVariant.SurfaceGlass,
                        tvFocusRing = false,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text(if (showRestoreBox) "收起恢复" else "从 JSON 恢复", style = IrisTypography.caption, color = palette.tx)
                    }
                }

                state.backupStatusMessage?.let { msg ->
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        color = if ("失败" in msg || "不能" in msg) palette.err else palette.ok,
                    )
                }

                if (showRestoreBox) {
                    OutlinedTextField(
                        value = restoreJson,
                        onValueChange = { restoreJson = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("粘贴此前导出的 Irisoptic 备份 JSON", fontSize = 12.sp) },
                        maxLines = 4,
                        colors = irisOutlinedTextFieldColors(),
                    )
                    IrisHairlineRow(
                        title = "覆盖现有记录",
                        trailing = {
                            IrisAppleSwitch(
                                checked = overwrite,
                                onCheckedChange = { overwrite = it },
                                size = IrisAppleSwitchSize.Compact,
                                tvFocusRing = false,
                                contentDescription = "覆盖现有记录",
                            )
                        },
                        onClick = { overwrite = !overwrite },
                        showDivider = false,
                        contentPadding = PaddingValues(vertical = 8.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IrisCinemaButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) {
                                    restoreJson = pasted
                                } else {
                                    onShowMessage("剪贴板为空")
                                }
                            },
                            variant = IrisCinemaButtonVariant.SurfaceGlass,
                            tvFocusRing = false,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, Modifier.size(14.dp), tint = palette.tx)
                            Text("粘贴剪贴板", style = IrisTypography.micro, color = palette.tx)
                        }
                        MobilePrimaryButton(
                            onClick = { onRestoreBackup(restoreJson, overwrite) },
                            enabled = restoreJson.isNotBlank(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text("执行恢复", style = IrisTypography.micro.copy(fontWeight = FontWeight.SemiBold, color = LocalContentColor.current))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    showDivider: Boolean = true,
) {
    IrisHairlineRow(
        title = title,
        subtitle = subtitle,
        trailing = {
            IrisAppleSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                size = IrisAppleSwitchSize.Compact,
                tvFocusRing = false,
                contentDescription = title,
            )
        },
        onClick = { onCheckedChange(!checked) },
        showDivider = showDivider,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
internal fun irisOutlinedTextFieldColors(): TextFieldColors {
    val palette = IrisTheme.palette
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.tx,
        unfocusedTextColor = palette.tx,
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.line2,
        focusedLabelColor = palette.accent,
        unfocusedLabelColor = palette.tx3,
        focusedPlaceholderColor = palette.tx3,
        unfocusedPlaceholderColor = palette.tx3,
        cursorColor = palette.accent,
    )
}

@Composable
private fun CoreInfoGroup(
    state: IrisUiState,
    onRefreshCore: () -> Unit,
) {
    val palette = IrisTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IrisHairlineSectionHeader(title = "关于与运行环境")
        IrisStatusCard(title = "Irisoptic 核心") {
            IrisStatusRow(
                label = "核心状态",
                value = if (state.coreReady) "运行正常" else "未就绪",
            )
            IrisStatusRow(label = "内核版本", value = state.coreVersion)
            if (state.localLanAddress.isNotBlank()) {
                IrisStatusRow(label = "局域网地址", value = state.localLanAddress)
            }
            Spacer(modifier = Modifier.height(6.dp))
            IrisCinemaButton(
                onClick = onRefreshCore,
                variant = IrisCinemaButtonVariant.SurfaceGlass,
                tvFocusRing = false,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text("重新连接核心", style = IrisTypography.caption, color = palette.tx)
            }
        }

        state.lastError?.let { error ->
            IrisPlaceholderCard(
                badge = "ERROR",
                title = "运行异常",
                description = error,
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = palette.bgSunk,
            border = BorderStroke(1.dp, palette.line),
        ) {
            Text(
                text = "Irisoptic Android · Rust Core · Media3 / libmpv",
                fontSize = 11.sp,
                color = palette.tx3,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}
