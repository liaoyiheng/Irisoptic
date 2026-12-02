package app.irisoptic.uimobile

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.irisoptic.designsystem.IrisAppleSwitch
import app.irisoptic.designsystem.IrisAppleSwitchSize
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisHairlineSectionHeader
import app.irisoptic.designsystem.IrisMotion
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.TabularNums
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.overlayFade
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.sheetEnter
import app.irisoptic.designsystem.sheetExit
import app.irisoptic.featurestate.IrisUiState

@Composable
fun MobileSourceSheet(
    state: IrisUiState,
    onToggleSiteEnabled: (String, Boolean) -> Unit,
    onSwitchConfig: (String) -> Unit,
    onPreviewConfig: (String) -> Unit,
    onImportConfig: (String) -> Unit,
    onDismiss: () -> Unit,
    onBenchmarkSites: () -> Unit = {},
) {
    var showImportBox by remember { mutableStateOf(state.configs.isEmpty()) }
    var importText by remember { mutableStateOf("") }

    SourceSheetDialog(onDismiss) { close ->
        SourceSheetHeader(
            benchmarking = state.siteBenchmarking,
            canBenchmark = state.activeSites.any { it.enabled },
            onBenchmark = onBenchmarkSites,
            close = close,
        )
        SourceDivider()
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().sourceScrollbar(scroll, IrisTheme.palette.fill3)
                .verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MobileChipButton(
                label = if (showImportBox) "收起导入" else "+ 导入配置",
                selected = showImportBox,
                onClick = { showImportBox = !showImportBox },
            )
            if (showImportBox) {
                SourceConfigImport(state, importText, { importText = it }, onPreviewConfig, onImportConfig)
            }
            SourceConfigList(state, onSwitchConfig, close)
            SourceSiteList(state, onToggleSiteEnabled)
        }
    }
}

@Composable
private fun SourceSheetDialog(onDismiss: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
    val transition = rememberTransition(visibility, label = "Source sheet visibility")
    val close: () -> Unit = { visibility.targetState = false }
    LaunchedEffect(visibility.isIdle, visibility.currentState, visibility.targetState) {
        if (visibility.isIdle && !visibility.currentState && !visibility.targetState) onDismiss()
    }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        SourceWindowBlur()
        val (scrimEnter, scrimExit) = overlayFade()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sheetMaxHeight = maxHeight * .82f
            transition.AnimatedVisibility({ it }, Modifier.fillMaxSize(), enter = scrimEnter, exit = scrimExit) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f))
                    .clickable(interactionSource = null, indication = null, role = Role.Button,
                        onClickLabel = "关闭多仓面板", onClick = close))
            }
            Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
                transition.AnimatedVisibility({ it }, enter = sheetEnter(), exit = sheetExit()) {
                    SourceSheetPanel(sheetMaxHeight, close, content)
                }
            }
        }
    }
}

@Composable
private fun SourceWindowBlur() {
    val window = (LocalView.current.parent as DialogWindowProvider).window
    val radius = with(LocalDensity.current) { 12.dp.roundToPx() }
    DisposableEffect(window, radius) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        val attrs = window.attributes
        attrs.windowAnimations = 0
        if (Build.VERSION.SDK_INT >= 31) {
            attrs.flags = attrs.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            attrs.setBlurBehindRadius(radius)
        }
        window.attributes = attrs
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND) }
    }
}

@Composable
private fun SourceSheetPanel(
    maxHeight: Dp,
    close: () -> Unit,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    val reduced = rememberReducedMotion()
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val resetOffset by animateFloatAsState(drag, IrisMotion.sheet(reduced), label = "Source sheet offset")
    val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    val palette = IrisTheme.palette
    Column(
        Modifier.fillMaxWidth().heightIn(max = maxHeight)
            .graphicsLayer { translationY = if (dragging) drag else resetOffset }
            .irisGlass(IrisGlassVariant.Sheet, shape)
            .border(1.dp, palette.sheetBorder, shape)
            .navigationBarsPadding(),
    ) {
        Box(
            Modifier.fillMaxWidth().height(24.dp).draggable(
                state = rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) },
                orientation = Orientation.Vertical,
                onDragStarted = { dragging = true },
                onDragStopped = {
                    if (drag >= threshold) close() else {
                        dragging = false
                        drag = 0f
                    }
                },
            ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Spacer(Modifier.width(40.dp).height(4.dp).background(palette.line2, CircleShape))
        }
        content(close)
    }
}

@Composable
private fun SourceSheetHeader(
    benchmarking: Boolean,
    canBenchmark: Boolean,
    onBenchmark: () -> Unit,
    close: () -> Unit,
) {
    val palette = IrisTheme.palette
    val reduced = rememberReducedMotion()
    val spinAngle = if (benchmarking && !reduced) {
        val transition = rememberInfiniteTransition(label = "BenchmarkSpin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 850, easing = LinearEasing)),
            label = "BenchmarkSpinAngle",
        )
        angle
    } else {
        0f
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "多仓与站源调度",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = IrisTracking.heading,
                color = palette.tx,
            )
            Text("TVBoxOSC 多仓订阅 · 实时站源测速与智能切换", fontSize = 12.sp, color = palette.tx3)
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.fill2)
                .clickable(enabled = canBenchmark && !benchmarking, role = Role.Button, onClick = onBenchmark)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                tint = if (canBenchmark) palette.tx else palette.tx3,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = spinAngle },
            )
            Text(
                text = if (benchmarking) "测速中…" else "全站测速",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (canBenchmark) palette.tx else palette.tx3,
            )
        }
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(palette.fill2)
                .clickable(role = Role.Button, onClick = close),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, "关闭多仓面板", Modifier.size(16.dp), tint = palette.tx2)
        }
    }
}

@Composable
private fun SourceConfigImport(
    state: IrisUiState,
    importText: String,
    onTextChange: (String) -> Unit,
    onPreviewConfig: (String) -> Unit,
    onImportConfig: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val reducedMotion = rememberReducedMotion()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.bgSunk,
        border = BorderStroke(1.dp, palette.line2),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("导入远程配置 URL 或粘贴 JSON 配置文本", fontSize = 13.sp, color = palette.tx)
            OutlinedTextField(
                value = importText,
                onValueChange = onTextChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("输入 https://... 或粘贴配置 JSON", fontSize = 12.sp) },
                maxLines = 4,
                colors = irisOutlinedTextFieldColors(),
            )
            state.configCandidatePreview?.let { candidate ->
                Text(
                    "预览成功：${candidate.sites.size} 个站点 · ${candidate.parses.size} 个解析器 · ${candidate.lives.size} 个直播源",
                    fontSize = 12.sp,
                    color = palette.ok,
                )
            }
            state.configImportError?.let { Text(it, fontSize = 12.sp, color = palette.err) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MobileChipButton("解析预览", selected = false, onClick = { onPreviewConfig(importText) })
                Spacer(Modifier.weight(1f))
                MobilePrimaryButton(
                    onClick = { onImportConfig(importText) },
                    enabled = !state.isImportingConfig && importText.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    val fg = LocalContentColor.current
                    if (state.isImportingConfig && !reducedMotion) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = fg)
                    } else {
                        Text(
                            text = if (state.isImportingConfig) "导入中…" else "导入并启用",
                            style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold, color = fg),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceConfigList(state: IrisUiState, select: (String) -> Unit, close: () -> Unit) {
    val palette = IrisTheme.palette
    Column {
        IrisHairlineSectionHeader(title = "多仓配置源", showDivider = state.configs.isNotEmpty())
        if (state.configs.isEmpty()) Text("尚未导入配置", style = IrisTypography.caption, color = palette.tx3)
        state.configs.forEachIndexed { index, config ->
            val subtitle = buildString {
                append(config.sourceUrl)
                if (config.active) {
                    append(" · ${state.activeSites.size} 个点播站 · ${state.liveSources.size} 个直播源")
                }
            }
            IrisHairlineRow(
                title = config.name,
                subtitle = subtitle,
                trailing = { SourceSelectionMark(config.active) },
                onClick = {
                    if (!config.active) select(config.id)
                    close()
                },
                showDivider = index < state.configs.lastIndex,
            )
        }
    }
}

@Composable
private fun SourceSiteList(state: IrisUiState, toggle: (String, Boolean) -> Unit) {
    val palette = IrisTheme.palette
    Column {
        IrisHairlineSectionHeader(title = "活跃点播站源", showDivider = state.activeSites.isNotEmpty())
        if (state.activeSites.isEmpty()) Text("暂无点播站点", style = IrisTypography.caption, color = palette.tx3)
        state.activeSites.forEachIndexed { index, site ->
            val latencyMs = state.siteLatenciesMs[site.key]
            val dotColor = when {
                !site.enabled -> palette.fill3
                latencyMs == null -> palette.tx3
                latencyMs in 0L..999L -> palette.ok
                else -> palette.warn
            }
            val latencyLabel = when {
                latencyMs == null -> null
                latencyMs < 0L -> "超时"
                else -> "$latencyMs ms"
            }
            val latencyColor = when {
                latencyMs == null -> palette.tx3
                latencyMs in 0L..999L -> palette.ok
                else -> palette.warn
            }
            val siteCaps = "${site.protocol.name} · 搜${if (site.searchable) "✓" else "—"} 筛${if (site.filterable) "✓" else "—"} 换${if (site.changeable) "✓" else "—"}"
            IrisHairlineRow(
                title = site.name,
                subtitle = siteCaps,
                leading = { Box(Modifier.size(8.dp).background(dotColor, CircleShape)) },
                trailing = {
                    if (latencyLabel != null) {
                        Text(
                            text = latencyLabel,
                            style = IrisTypography.micro.merge(TabularNums).copy(fontWeight = FontWeight.Medium),
                            color = latencyColor,
                        )
                    }
                    Text(
                        text = if (site.enabled) "已启用" else "已停用",
                        fontSize = 12.sp,
                        color = if (site.enabled) palette.tx2 else palette.tx3,
                    )
                    IrisAppleSwitch(
                        checked = site.enabled,
                        onCheckedChange = { toggle(site.key, it) },
                        size = IrisAppleSwitchSize.Compact,
                        tvFocusRing = false,
                        contentDescription = "启用站点 ${site.name}",
                    )
                },
                onClick = { toggle(site.key, !site.enabled) },
                showDivider = index < state.activeSites.lastIndex,
            )
        }
    }
}

@Composable
private fun SourceDivider() {
    HorizontalDivider(thickness = Dp.Hairline, color = IrisTheme.palette.line)
}

@Composable
private fun SourceSelectionMark(selected: Boolean, label: String = "切换") {
    if (selected) {
        Icon(Icons.Rounded.Check, "当前", Modifier.size(16.dp), tint = IrisTheme.palette.accent)
    } else {
        Text(label, fontSize = 12.sp, color = IrisTheme.palette.tx3)
    }
}

private fun Modifier.sourceScrollbar(scroll: ScrollState, color: Color): Modifier = drawWithContent {
    drawContent()
    if (scroll.maxValue <= 0 || scroll.maxValue == Int.MAX_VALUE) return@drawWithContent
    val thumbWidth = 6.dp.toPx()
    val thumbHeight = size.height * size.height / (size.height + scroll.maxValue)
    val top = (size.height - thumbHeight) * scroll.value / scroll.maxValue
    drawRoundRect(color, Offset(size.width - thumbWidth, top), Size(thumbWidth, thumbHeight), CornerRadius(thumbWidth / 2f))
}
