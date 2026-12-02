package app.irisoptic.uitv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisAppleSwitch
import app.irisoptic.designsystem.IrisAppleSwitchSize
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.pressScale
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisMountEntry
import app.irisoptic.featurestate.IrisPlaybackPrefs
import app.irisoptic.featurestate.IrisUiState

private val recommendModes = listOf(
    IrisUiState.HOME_MODE_TMDB to "TMDB 放映室",
    IrisUiState.HOME_MODE_OFF to "关闭",
)

private val engineOptions = listOf(
    IrisPlaybackPrefs.ENGINE_EXO to "ExoPlayer + FFmpeg",
    IrisPlaybackPrefs.ENGINE_MPV to "libmpv",
)

private enum class SettingsGroup(val label: String) {
    Sources("多仓与站源"),
    Playback("播放与解码"),
    Danmaku("弹幕与隐私"),
    Backup("本地备份与恢复"),
    Connection("推送与同步"),
    Accounts("挂载与凭据"),
    Diagnostics("核心状态"),
}

@Composable
internal fun TvSettingsScreen(
    state: IrisUiState,
    onSetHomeRecommendMode: (String) -> Unit,
    onSaveTmdbConfig: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit,
    onTestTmdbConnection: (apiKey: String, region: String, apiBaseUrl: String, imageBaseUrl: String) -> Unit,
    onUpdatePlaybackPrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: (json: String, overwrite: Boolean) -> Unit,
    onAddMount: (IrisMountEntry) -> Unit,
    onRemoveMount: (String) -> Unit,
    onRefreshLanAddress: () -> Unit,
    onRefreshCore: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
    onInstallSourcePack: (String) -> Unit = {},
    onCheckSourcePackUpdate: () -> Unit = {},
    onUninstallSourcePack: () -> Unit = {},
    onRefreshPanAccounts: () -> Unit = {},
    onSavePanCreds: (String, Map<String, String>) -> Unit = { _, _ -> },
    onDeletePanCreds: (String) -> Unit = {},
    onVerifyPanCreds: (String) -> Unit = {},
    onCleanupPanTemp: (String) -> Unit = {},
    onStartPanQrLogin: (String) -> Unit = {},
    onDismissPanQrDialog: () -> Unit = {},
    onCheckAppUpdate: () -> Unit = {},
    onStartAppUpdateDownload: () -> Unit = {},
    onCancelAppUpdateDownload: () -> Unit = {},
    onResetAppUpdateDownload: () -> Unit = {},
    onInstallAppUpdateApk: (String) -> Unit = {},
    onIgnoreAppUpdateVersion: (String) -> Unit = {},
    onSaveAppUpdateConfig: (String, List<String>) -> Unit = { _, _ -> },
    jumpToAccountsTick: Int = 0,
    jumpToSourcesTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var group by rememberSaveable { mutableStateOf(SettingsGroup.Sources) }
    var activePanQrId by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(jumpToAccountsTick) {
        if (jumpToAccountsTick > 0) group = SettingsGroup.Accounts
    }
    LaunchedEffect(jumpToSourcesTick) {
        if (jumpToSourcesTick > 0) group = SettingsGroup.Sources
    }
    val groupState = rememberSaveableStateHolder()
    TvPageEntrance(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "偏好设置",
                    Modifier.padding(start = 6.dp, bottom = 4.dp),
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = IrisTracking.title,
                    color = palette.tx,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(18.dp))
                        .padding(8.dp)
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SettingsGroup.entries.forEachIndexed { idx, item ->
                        val active = group == item
                        TvSettingAction(onClick = { group = item }, selected = active) { focused ->
                            Text(
                                text = "%02d".format(idx + 1),
                                style = IrisTypography.caption.copy(fontSize = 12.5.sp).tabularNums(),
                                color = if (active) palette.accent else palette.tx3,
                            )
                            Text(
                                item.label,
                                Modifier.weight(1f),
                                fontSize = 16.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) palette.accent else if (focused) palette.tx else palette.tx2,
                            )
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                null,
                                Modifier.size(16.dp),
                                tint = if (active || focused) palette.accent else palette.tx3,
                            )
                        }
                    }
                }
                TvSettingAction(onClick = onOpenSourceDrawer) { _ ->
                    Icon(Icons.Rounded.Dns, null, Modifier.size(16.dp), tint = palette.accent)
                    Text("打开多仓与站源调度", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = palette.accent)
                }
            }
            Column(
                Modifier.weight(2f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                groupState.SaveableStateProvider(group.name) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        when (group) {
                            SettingsGroup.Sources -> {
                                TvSourcePreferences(state, onSetHomeRecommendMode, onOpenSourceDrawer)
                                TvTmdbConfigSection(state, onSaveTmdbConfig, onTestTmdbConnection)
                            }
                            SettingsGroup.Playback -> TvPlaybackPreferences(state.playbackPrefs, onUpdatePlaybackPrefs)
                            SettingsGroup.Danmaku -> TvDanmakuPrivacyPreferences(state.playbackPrefs, onUpdatePlaybackPrefs)
                            SettingsGroup.Backup -> TvLocalBackupSection(state, onExportBackup, onRestoreBackup)
                            SettingsGroup.Connection -> TvLanSettings(state.localLanAddress, onRefreshLanAddress)
                            SettingsGroup.Accounts -> {
                                TvSourcePackPanSection(
                                    state = state,
                                    onInstallSourcePack = onInstallSourcePack,
                                    onCheckSourcePackUpdate = onCheckSourcePackUpdate,
                                    onUninstallSourcePack = onUninstallSourcePack,
                                    onRefreshPanAccounts = onRefreshPanAccounts,
                                    onSavePanCreds = onSavePanCreds,
                                    onDeletePanCreds = onDeletePanCreds,
                                    onVerifyPanCreds = onVerifyPanCreds,
                                    onCleanupPanTemp = onCleanupPanTemp,
                                    onStartPanQrLogin = { panId ->
                                        activePanQrId = panId
                                        onStartPanQrLogin(panId)
                                    },
                                )
                                TvAccountSettingsSection(state.userMounts, onAddMount, onRemoveMount)
                            }
                            SettingsGroup.Diagnostics -> {
                                TvAppUpdateSection(
                                    state = state,
                                    onCheckUpdate = onCheckAppUpdate,
                                    onStartDownload = onStartAppUpdateDownload,
                                    onCancelDownload = onCancelAppUpdateDownload,
                                    onResetDownload = onResetAppUpdateDownload,
                                    onInstallApk = onInstallAppUpdateApk,
                                    onIgnoreVersion = onIgnoreAppUpdateVersion,
                                    onSaveConfig = onSaveAppUpdateConfig,
                                )
                                TvDiagnosticSettings(state, onRefreshCore)
                            }
                        }
                    }
                }
            }
        }
        TvPanQrDialog(
            state = state,
            fallbackPanId = activePanQrId,
            onRefresh = { panId ->
                activePanQrId = panId
                onStartPanQrLogin(panId)
            },
            onDismiss = onDismissPanQrDialog,
        )
    }
}

@Composable
internal fun TvPageEntrance(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val reduced = rememberReducedMotion()
    val visible = remember { MutableTransitionState(reduced).apply { targetState = true } }
    val lift = with(LocalDensity.current) { 6.dp.roundToPx() }
    AnimatedVisibility(
        visibleState = visible,
        modifier = modifier,
        enter = fadeIn(IrisMotion.fast(reduced)) + slideInVertically(IrisMotion.fast(reduced)) { lift },
    ) {
        Box(Modifier.fillMaxSize(), content = content)
    }
}

@Composable
private fun TvSourcePreferences(
    state: IrisUiState,
    onSetHomeRecommendMode: (String) -> Unit,
    onOpenSourceDrawer: () -> Unit,
) {
    val palette = IrisTheme.palette
    TvSettingsGroupCard("多仓与站源") {
        state.activeConfig?.let { TvStatusHairlineRow(label = "当前点播配置", value = it.name) }
        val enabledSiteCount = state.activeSites.count { it.enabled }
        TvStatusHairlineRow(label = "已启用播放站源", value = "$enabledSiteCount / ${state.activeSites.size}")
        Text(
            "首页推荐来源",
            Modifier.padding(top = 12.dp, bottom = 8.dp),
            style = IrisTypography.label.copy(fontSize = 17.sp),
            color = palette.tx,
        )
        TvSlidingSegments(
            items = recommendModes,
            selected = recommendModes.indexOfFirst { (mode, _) -> mode == state.homeRecommendMode }.coerceAtLeast(0),
            onSelect = { onSetHomeRecommendMode(recommendModes[it].first) },
            modifier = Modifier.padding(bottom = 12.dp),
        ) { (_, label) -> label }
        TvSettingAction(onClick = onOpenSourceDrawer) { focused ->
            Text(
                text = "管理多仓与站源测速",
                modifier = Modifier.weight(1f),
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (focused) palette.accent else palette.tx,
            )
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = palette.accent)
        }
    }
}

@Composable
private fun TvPlaybackPreferences(
    prefs: IrisPlaybackPrefs,
    onUpdatePrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit,
) {
    val palette = IrisTheme.palette
    TvSettingsGroupCard("播放与解码") {
        Text(
            "默认播放内核",
            Modifier.padding(top = 10.dp, bottom = 8.dp),
            style = IrisTypography.label.copy(fontSize = 17.sp),
            color = palette.tx,
        )
        TvSlidingSegments(
            items = engineOptions,
            selected = engineOptions.indexOfFirst { it.first == prefs.engineName }.coerceAtLeast(0),
            onSelect = { idx ->
                val engine = engineOptions[idx].first
                onUpdatePrefs { it.copy(engineName = engine) }
            },
            modifier = Modifier.padding(bottom = 12.dp),
        ) { (_, label) -> label }
        HorizontalDivider(color = palette.line)
        TvPreferenceToggle("软件解码优先（遇硬解花屏时开启）", prefs.softDecodePreferred) { checked ->
            onUpdatePrefs { it.copy(softDecodePreferred = checked) }
        }
        TvPreferenceToggle("自动跳过片头片尾", prefs.skipIntroOutro) { checked ->
            onUpdatePrefs { it.copy(skipIntroOutro = checked) }
        }
        TvPreferenceToggle("自动故障换线", prefs.autoFallbackLine) { checked ->
            onUpdatePrefs { it.copy(autoFallbackLine = checked) }
        }
        TvPreferenceToggle("后台自动画中画", prefs.autoEnterPip, showDivider = false) { checked ->
            onUpdatePrefs { it.copy(autoEnterPip = checked) }
        }
    }
}

@Composable
private fun TvDanmakuPrivacyPreferences(
    prefs: IrisPlaybackPrefs,
    onUpdatePrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit,
) {
    TvSettingsGroupCard("弹幕与隐私") {
        TvPreferenceToggle("默认开启弹幕（AkDanmaku）", prefs.danmakuEnabled) { checked ->
            onUpdatePrefs { it.copy(danmakuEnabled = checked) }
        }
        TvPreferenceToggle("无痕播放（不写入观看记录）", prefs.incognitoMode, showDivider = false) { checked ->
            onUpdatePrefs { it.copy(incognitoMode = checked) }
        }
    }
}

@Composable
private fun TvLocalBackupSection(
    state: IrisUiState,
    onExportBackup: () -> Unit,
    onRestoreBackup: (json: String, overwrite: Boolean) -> Unit,
) {
    val palette = IrisTheme.palette
    val clipboard = LocalClipboardManager.current
    var showRestore by rememberSaveable { mutableStateOf(false) }
    var restoreJson by remember { mutableStateOf("") }
    var overwrite by rememberSaveable { mutableStateOf(true) }
    var localHint by remember { mutableStateOf<String?>(null) }

    TvSettingsGroupCard("本地备份与恢复") {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("导出或恢复收藏片单、观看历史、搜索记录与播放偏好快照。", style = IrisTypography.body, color = palette.tx2)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvSettingsButton("导出本地备份", onExportBackup, icon = Icons.Rounded.Backup, primary = true)
                if (!state.lastExportedBackupJson.isNullOrBlank()) {
                    TvSettingsButton("复制备份 JSON", icon = Icons.Rounded.ContentCopy, onClick = {
                        clipboard.setText(AnnotatedString(state.lastExportedBackupJson.orEmpty()))
                        localHint = "已复制备份 JSON 到剪贴板"
                    })
                }
                TvSettingsButton(if (showRestore) "收起恢复" else "从 JSON 恢复", { showRestore = !showRestore })
            }
            (localHint ?: state.backupStatusMessage)?.let { msg ->
                Text(
                    text = msg,
                    style = IrisTypography.caption,
                    color = if ("失败" in msg || "不能" in msg || "为空" in msg) palette.err else palette.ok,
                )
            }
            if (showRestore) {
                OutlinedTextField(
                    value = restoreJson,
                    onValueChange = { restoreJson = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("粘贴此前导出的 Irisoptic 备份 JSON") },
                    singleLine = true,
                    colors = tvOutlinedTextFieldColors(),
                )
                TvPreferenceToggle("恢复时覆盖现有记录", overwrite, showDivider = false) { overwrite = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvSettingsButton("粘贴剪贴板", icon = Icons.Rounded.ContentPaste, onClick = {
                        val pasted = clipboard.getText()?.text.orEmpty()
                        if (pasted.isNotBlank()) {
                            restoreJson = pasted
                            localHint = null
                        } else {
                            localHint = "剪贴板为空"
                        }
                    })
                    TvSettingsButton("执行恢复", { onRestoreBackup(restoreJson, overwrite) }, primary = true, enabled = restoreJson.isNotBlank())
                }
            }
        }
    }
}

@Composable
private fun TvLanSettings(localLanAddress: String, onRefreshLanAddress: () -> Unit) {
    val palette = IrisTheme.palette
    val cleanLan = localLanAddress.trim()
    val lanUrl = if (cleanLan.isNotEmpty()) "http://$cleanLan:9978" else "未连接局域网"
    TvSettingsGroupCard("推送与同步") {
        Row(
            Modifier.padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvQrVisualBox(payload = if (cleanLan.isNotEmpty()) lanUrl else "", size = 96.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("局域网遥控与配置推送地址", style = IrisTypography.label, color = palette.tx2)
                Text(
                    lanUrl,
                    style = IrisTypography.sectionTitle.tabularNums(),
                    color = if (cleanLan.isNotEmpty()) palette.accent else palette.tx2,
                )
                Text("在同一 Wi-Fi 下，用手机或电脑浏览器访问此地址。", style = IrisTypography.caption, color = palette.tx3)
            }
            TvSettingsButton("刷新地址", onRefreshLanAddress, icon = Icons.Rounded.Refresh)
        }
    }
}

@Composable
private fun TvDiagnosticSettings(state: IrisUiState, onRefreshCore: () -> Unit) {
    val palette = IrisTheme.palette
    TvSettingsGroupCard("Rust 核心状态") {
        TvStatusHairlineRow(label = "连接状态", value = if (state.coreReady) "已连接" else "未就绪")
        TvStatusHairlineRow(label = "Rust 核心版本", value = state.coreVersion)
        TvStatusHairlineRow(label = "Ping 响应", value = state.pingStatus)
        TvStatusHairlineRow(
            label = "本机局域网 IP",
            value = state.localLanAddress.trim().ifEmpty { "未连接局域网" },
            showDivider = false,
        )
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvSettingsButton("刷新核心状态", onRefreshCore, icon = Icons.Rounded.Refresh)
        }
    }
    state.lastError?.let { error ->
        TvSettingsGroupCard("核心调用异常") {
            Text(error, Modifier.padding(vertical = 10.dp), style = IrisTypography.caption, color = palette.err)
        }
    }
}

@Composable
private fun TvSettingsButton(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    TvWorkspacePillButton(
        text = text,
        onClick = onClick,
        icon = icon,
        primary = primary,
        enabled = enabled,
        fontSize = 14.5.sp,
        contentPadding = PaddingValues(horizontal = if (primary) 20.dp else 18.dp, vertical = 10.dp),
    )
}

@Composable
internal fun TvStatusHairlineRow(label: String, value: String, showDivider: Boolean = true) {
    val palette = IrisTheme.palette
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.tx,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = IrisTypography.label.copy(fontSize = 15.sp).tabularNums(),
                color = palette.tx2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showDivider) HorizontalDivider(thickness = Dp.Hairline, color = palette.line)
    }
}

@Composable
internal fun TvSettingsGroupCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .irisGlass(IrisGlassVariant.Surface, RoundedCornerShape(20.dp))
            .padding(24.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(bottom = 12.dp),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = IrisTracking.heading,
            color = IrisTheme.palette.tx,
        )
        Column(content = content)
    }
}

@Composable
internal fun TvSettingAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    checked: Boolean? = null,
    content: @Composable RowScope.(Boolean) -> Unit,
) {
    val palette = IrisTheme.palette
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val background by animateColorAsState(
        when {
            selected == true -> palette.accentSoft
            focused -> palette.fill2
            else -> Color.Transparent
        },
        IrisMotion.fast(rememberReducedMotion()),
        label = "TV settings row fill",
    )
    val action = when {
        selected != null -> Modifier.selectable(selected, interactions, null, role = Role.Tab, onClick = onClick)
        checked != null -> Modifier.toggleable(checked, interactions, null, role = Role.Switch, onValueChange = { onClick() })
        else -> Modifier.clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
    }
    Row(
        modifier
            .fillMaxWidth()
            .pressScale(interactions, hoverScale = 1.02f, focusScale = 1.02f)
            .irisPrismFocusRing(focused = focused, shape = shape)
            .clip(shape)
            .background(background, shape)
            .then(if (selected == true && !focused) Modifier.border(1.dp, palette.accentLine, shape) else Modifier)
            .then(action)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content(focused) }
}

@Composable
private fun TvPreferenceToggle(
    title: String,
    checked: Boolean,
    showDivider: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = IrisTheme.palette
    Column(Modifier.fillMaxWidth()) {
        TvSettingAction(
            onClick = { onCheckedChange(!checked) },
            checked = checked,
        ) { focused ->
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (focused) palette.accent else palette.tx,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IrisAppleSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.focusProperties { canFocus = false },
                size = IrisAppleSwitchSize.Tv,
                tvFocusRing = false,
                contentDescription = title,
            )
        }
        if (showDivider) HorizontalDivider(thickness = Dp.Hairline, color = palette.line)
    }
}
