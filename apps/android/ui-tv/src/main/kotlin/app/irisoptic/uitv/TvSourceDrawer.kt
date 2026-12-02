package app.irisoptic.uitv

import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisAppleSwitch
import app.irisoptic.designsystem.IrisAppleSwitchSize
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisHairlineSectionHeader
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.irisPrismFocusRing
import app.irisoptic.designsystem.overlayFade
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiConfigRecord
import uniffi.iris_ffi.FfiSiteDescriptor

@Composable
fun TvSourceDrawer(
    state: IrisUiState,
    onSwitchConfig: (String) -> Unit,
    onToggleSiteEnabled: (siteKey: String, enabled: Boolean) -> Unit,
    onBenchmarkSites: () -> Unit,
    onImportConfig: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (fadeIn, fadeOut) = overlayFade()
    val reduced = rememberReducedMotion()
    val offset = with(LocalDensity.current) { 20.dp.roundToPx() }
    TvAnimatedModal(
        enter = fadeIn + slideInHorizontally(IrisMotion.springPanel(reduced)) { offset },
        exit = fadeOut + slideOutHorizontally(IrisMotion.springPanel(reduced)) { offset },
        onClosed = onDismiss,
        alignment = Alignment.CenterEnd,
    ) { close ->
        val closeFocus = remember { FocusRequester() }
        val firstSiteFocus = remember { FocusRequester() }
        Column(
            modifier
                .width(560.dp)
                .fillMaxHeight()
                .padding(16.dp)
                .irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TvSourceDrawerHeading(
                benchmarking = state.siteBenchmarking,
                onBenchmark = onBenchmarkSites,
                onClose = close,
                closeFocus = closeFocus,
            )
            HorizontalDivider(color = IrisTheme.palette.line)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TvSourceConfigList(state, onSwitchConfig)
                TvSourceSiteList(
                    state = state,
                    firstSiteFocus = firstSiteFocus,
                    onToggleEnabled = onToggleSiteEnabled,
                )
                TvSourceImport(state, onImportConfig)
                TvLanPushAddress(state.localLanAddress)
            }
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            val focused = if (state.activeSites.isNotEmpty()) {
                runCatching { firstSiteFocus.requestFocus() }.isSuccess
            } else {
                false
            }
            if (!focused) runCatching { closeFocus.requestFocus() }
        }
    }
}

@Composable
private fun TvSourceDrawerHeading(
    benchmarking: Boolean,
    onBenchmark: () -> Unit,
    onClose: () -> Unit,
    closeFocus: FocusRequester,
) {
    val palette = IrisTheme.palette
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "多仓与站源调度",
                style = IrisTypography.modalTitle.copy(fontSize = 20.sp),
                color = palette.tx,
            )
            Text("TVBox 多仓订阅 · 测速与站源启停", style = IrisTypography.caption, color = palette.tx3)
        }
        IrisCinemaButton(
            onClick = onBenchmark,
            variant = IrisCinemaButtonVariant.SurfaceGlass,
            enabled = !benchmarking,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
        ) {
            Icon(Icons.Rounded.Speed, null, Modifier.size(17.dp))
            Text(if (benchmarking) "测速中…" else "全站测速", style = IrisTypography.label)
        }
        IrisCinemaButton(
            onClick = onClose,
            variant = IrisCinemaButtonVariant.SurfaceGlass,
            modifier = Modifier.focusRequester(closeFocus),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
        ) {
            Icon(Icons.Rounded.Close, null, Modifier.size(17.dp))
            Text("关闭", style = IrisTypography.label)
        }
    }
}

@Composable
private fun TvSourceConfigList(state: IrisUiState, onSwitchConfig: (String) -> Unit) {
    Column {
        IrisHairlineSectionHeader(
            title = "多仓配置源 · ${state.configs.size}",
            showDivider = true,
            titleStyle = IrisTypography.sectionTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
        )
        if (state.configs.isEmpty()) {
            TvNoticeBox("暂无已导入配置，请输入配置地址或通过局域网推送。")
        }
        state.configs.forEach { config ->
            TvSourceConfigRow(config, state.activeSites.size) {
                if (!config.active) onSwitchConfig(config.id)
            }
        }
    }
}

@Composable
private fun TvSourceConfigRow(config: FfiConfigRecord, activeSiteCount: Int, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    val subtitle = listOfNotNull(
        if (config.active) "$activeSiteCount 个点播站" else null,
        config.sourceUrl,
        config.lastError,
    ).joinToString(" · ")
    IrisHairlineRow(
        title = config.name,
        subtitle = subtitle,
        tvFocusRing = true,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 12.dp),
        onClick = onClick,
        trailing = {
            TvSourceSelection(config.active, "切换")
        },
        titleStyle = IrisTypography.label.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        subtitleStyle = IrisTypography.caption.copy(fontSize = 13.sp),
    )
}

@Composable
private fun TvSourceSiteList(
    state: IrisUiState,
    firstSiteFocus: FocusRequester,
    onToggleEnabled: (siteKey: String, enabled: Boolean) -> Unit,
) {
    Column {
        IrisHairlineSectionHeader(
            title = "当前配置站点 · ${state.activeSites.size}",
            showDivider = true,
            titleStyle = IrisTypography.sectionTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
        )
        if (state.activeSites.isEmpty()) {
            TvNoticeBox("当前配置下暂无点播站点。")
        }
        state.activeSites.forEachIndexed { index, site ->
            val rowFocus = if (index == 0) Modifier.focusRequester(firstSiteFocus) else Modifier
            TvSourceSiteRow(
                site = site,
                latencyMs = state.siteLatenciesMs[site.key],
                rowModifier = rowFocus,
                onToggleEnabled = { onToggleEnabled(site.key, !site.enabled) },
            )
        }
    }
}

@Composable
private fun TvSourceSiteRow(
    site: FfiSiteDescriptor,
    latencyMs: Long?,
    rowModifier: Modifier = Modifier,
    onToggleEnabled: () -> Unit,
) {
    val palette = IrisTheme.palette
    val statusColor = when {
        !site.enabled || (latencyMs != null && latencyMs < 0L) -> palette.warn
        latencyMs != null && latencyMs >= 0L -> palette.ok
        else -> palette.tx3
    }
    val latencyLabel = latencyMs?.let { if (it >= 0L) " · ${it} ms" else " · 超时" }.orEmpty()
    val statusMsg = if (site.enabled) null else (site.supportReason?.takeIf { it.isNotBlank() } ?: "已停用")
    val subtitle = buildString {
        append("${site.protocol.name} · 搜${if (site.searchable) "✓" else "—"} 筛${if (site.filterable) "✓" else "—"}$latencyLabel")
        if (!statusMsg.isNullOrBlank()) append(" · $statusMsg")
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IrisHairlineRow(
            title = site.name,
            subtitle = subtitle,
            modifier = rowModifier.weight(1f),
            enabled = true,
            tvFocusRing = true,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            onClick = onToggleEnabled,
            leading = {
                Box(Modifier.size(8.dp).background(statusColor, CircleShape))
            },
            trailing = {
                if (!site.enabled) {
                    Text("已停用", style = IrisTypography.caption.copy(fontSize = 14.sp), color = palette.tx3)
                }
            },
            titleStyle = IrisTypography.label.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            subtitleStyle = IrisTypography.caption.copy(fontSize = 14.sp),
        )
        var switchFocused by remember { mutableStateOf(false) }
        IrisAppleSwitch(
            checked = site.enabled,
            onCheckedChange = { onToggleEnabled() },
            modifier = Modifier
                .padding(end = 2.dp)
                .onFocusChanged { switchFocused = it.hasFocus }
                .irisPrismFocusRing(focused = switchFocused, shape = CircleShape),
            size = IrisAppleSwitchSize.Tv,
            tvFocusRing = false,
            contentDescription = "${site.name} 开关",
        )
    }
}

@Composable
private fun TvSourceSelection(selected: Boolean, label: String) {
    val palette = IrisTheme.palette
    if (selected) {
        Icon(Icons.Rounded.Check, contentDescription = "当前选中", Modifier.size(18.dp), tint = palette.accent)
    } else {
        Text(label, style = IrisTypography.caption, color = palette.tx3)
    }
}

@Composable
private fun TvSourceImport(state: IrisUiState, onImportConfig: (String) -> Unit) {
    val palette = IrisTheme.palette
    var importText by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IrisHairlineSectionHeader(
            title = "导入配置地址或 JSON",
            titleStyle = IrisTypography.sectionTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
        )
        OutlinedTextField(
            value = importText,
            onValueChange = { importText = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://… 或粘贴 JSON") },
            singleLine = true,
            colors = tvOutlinedTextFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (!state.isImportingConfig && importText.isNotBlank()) {
                        onImportConfig(importText)
                    }
                },
            ),
        )
        state.configImportError?.let { Text(it, style = IrisTypography.caption, color = palette.err) }
        IrisCinemaButton(
            onClick = { onImportConfig(importText) },
            variant = IrisCinemaButtonVariant.PrimaryWhite,
            enabled = !state.isImportingConfig && importText.isNotBlank(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Text(
                text = if (state.isImportingConfig) "导入中…" else "导入并启用",
                style = IrisTypography.label.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun TvLanPushAddress(localLanAddress: String) {
    val palette = IrisTheme.palette
    val cleanLan = localLanAddress.trim()
    val pushUrl = if (cleanLan.isNotEmpty()) "http://$cleanLan:9978/push" else "未连接局域网"
    Row(
        Modifier.fillMaxWidth().background(palette.fill, RoundedCornerShape(14.dp)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvQrVisualBox(payload = if (cleanLan.isNotEmpty()) pushUrl else "", size = 76.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("手机局域网推送配置", style = IrisTypography.label, color = palette.tx)
            Text(pushUrl, style = IrisTypography.body.tabularNums(), color = palette.accent)
            Text(
                if (cleanLan.isNotEmpty()) "同一 Wi-Fi 下浏览器或扫码打开推送地址" else "请将电视连接至局域网后刷新",
                style = IrisTypography.caption,
                color = palette.tx3,
            )
        }
    }
}
