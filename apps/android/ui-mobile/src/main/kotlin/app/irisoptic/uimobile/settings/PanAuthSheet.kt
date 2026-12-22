package app.irisoptic.uimobile.settings

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.items
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.SettingsState
import app.irisoptic.featurestate.normalizePanId
import kotlinx.serialization.json.JsonObject

@Composable
internal fun PansSettingsSection(
    model: IrisAppViewModel,
    settings: SettingsState,
) {
    val boundCount = remember(settings.panAccounts) { countBoundPans(settings.panAccounts) }
    val actions = rememberPanActions(model)
    val cleaningAll = settings.cleaningPanId == "all"

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsNote("网盘登录凭据 · 已登录 $boundCount / ${PanProviders.size}")
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 520.dp) 2 else 1
            val rows = remember(columns) { PanProviders.chunked(columns) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { rowItems ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { provider ->
                            val summary = resolvePanAccountSummary(
                                panId = provider.id,
                                accounts = settings.panAccounts,
                                capabilities = settings.panCapabilities,
                            )
                            PanProviderCard(
                                spec = provider,
                                summary = summary,
                                busy = settings.busyPanId?.let(::normalizePanId) == normalizePanId(provider.id),
                                onClick = { model.settings.openPanAuth(normalizePanId(provider.id)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowItems.size < columns) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        SettingsNote("点击网盘选择登录方式。应用凭据保存在本机安全存储中。")
        if (settings.panCapabilities.none { it.bool("supportsCleanup") }) return@Column
        SettingsGroupCard(
            title = "临时转存副本",
            footer = "仅定向清理 IrisopticTemp 目录中已播放完毕的临时转存副本，不会触碰网盘原有文件。",
        ) {
            SettingsPillButton(
                label = if (cleaningAll) "正在清理…" else "清理全部临时转存副本",
                onClick = { actions.cleanup(null) },
                enabled = !settings.panActionBusy(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanProviderCard(
    spec: PanProviderSpec,
    summary: PanAccountSummary,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(20.dp)
    val green = Color(0xFF30D158)
    val borderColor = if (summary.bound) lerp(colors.ctrlBorder, green, 0.52f) else colors.ctrlBorder
    val glow = if (summary.bound) green.copy(alpha = 0.16f) else Color.Transparent
    val subtitle = when {
        busy -> "正在打开授权…"
        summary.bound -> summary.accountLabel.ifBlank { "已保存本机凭据" }
        else -> "支持 ${spec.tags.joinToString(" / ")}"
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.grouped, shape)
            .background(Brush.verticalGradient(listOf(glow, Color.Transparent)), shape)
            .border(1.dp, borderColor, shape)
            .tactilePress(scale = TactilePressScale.Card, enabled = !busy, role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PanBrandBadge(spec = spec, size = 40.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = spec.name,
                    color = colors.fg,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = colors.muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PanStatusChip(bound = summary.bound, busy = busy)
        }
        val chipBg = lerp(colors.ctrlBg, colors.accent, 0.09f)
        val chipBorder = lerp(colors.hairline, colors.accent, 0.22f)
        val chipFg = lerp(colors.fg, colors.accent, 0.16f)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            spec.tags.forEach { tag ->
                Text(
                    text = tag,
                    color = chipFg,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(chipBg, CircleShape)
                        .border(1.dp, chipBorder, CircleShape)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
internal fun PanBrandBadge(spec: PanProviderSpec, size: Dp) {
    PanBrandIcon(panId = spec.id, size = size)
}

@Composable
private fun PanStatusChip(bound: Boolean, busy: Boolean) {
    val colors = IrisLiquidTheme.colors
    val tone = when {
        busy -> if (colors.darkTheme) SettingsWarningColor else Color(0xFFB86B00)
        bound -> if (colors.darkTheme) SettingsSuccessColor else Color(0xFF1F8A3D)
        else -> colors.muted
    }
    val text = when {
        busy -> "处理中"
        bound -> "已登录"
        else -> "未登录"
    }
    Text(
        text = text,
        color = tone,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(tone.copy(alpha = if (colors.darkTheme) 0.16f else 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
internal fun PanAuthDialog(
    auth: JsonObject,
    settings: SettingsState? = null,
    actions: PanSettingsActions? = null,
    onStartMethod: (String) -> Unit,
    onAdvance: (JsonObject) -> Unit,
    onClear: (suspend (String) -> Boolean)? = null,
    onCancel: () -> Unit,
) {
    val panId = auth.normalizedPanId()
    if (panId == "direct") return
    val spec = remember(panId) { findPanProvider(panId) }
    val capabilities = settings?.panCapabilities ?: auth.items("capabilities")
    val summary = resolvePanAccountSummary(panId, settings?.panAccounts.orEmpty(), capabilities)
    val submitting = settings?.submittingPanAuth == true || settings?.panActionBusy() == true
    var clearing by remember(panId) { mutableStateOf(false) }
    LaunchedEffect(panId, clearing) {
        if (!clearing) return@LaunchedEffect
        val clearAction = onClear
        if (clearAction != null && clearAction(panId)) onCancel()
        clearing = false
    }
    val methods = remember(auth, spec) { parsePanAuthMethods(auth, spec) }
    val preferredId = methods.firstOrNull()?.id.orEmpty()
    val currentMethodId = auth.text("methodId").ifBlank { preferredId }

    val attempt = auth.text("authAttemptId")
    val stateText = auth.text("state")
    LaunchedEffect(auth.field("requestId"), attempt, preferredId) {
        if (attempt.isBlank() && preferredId.isNotBlank() && stateText != "cancelled") {
            onStartMethod(preferredId)
        }
    }

    PanDialogFrame(onCancel) {
        PanDialogHeader(panId = panId, spec = spec, fallbackTitle = auth.text("providerName", panId), onClose = onCancel)
        if (summary.bound && actions != null && settings != null && onClear != null && panId.isNotEmpty()) {
            PanBoundBanner(summary, settings, actions, clearing, onClear = { clearing = true })
        }
        val guide = if (actions == null && panId in setOf("123", "xunlei")) {
            "请手动填写凭据。如需账号密码登录，请前往设置中的网盘管理。"
        } else spec?.guide.orEmpty().ifBlank { auth.text("manualHint") }
        if (guide.isNotBlank()) SettingsNote(guide)
        if (methods.size > 1) {
            val selectedIdx = methods.indexOfFirst { it.id == currentMethodId }.coerceAtLeast(0)
            LiquidSegmentedControl(
                items = methods.map { it.label },
                selectedIndex = selectedIdx,
                onSelect = { idx -> methods[idx].id.takeIf { !submitting && it != currentMethodId }?.let(onStartMethod) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        PanAttempt(
            auth, spec, currentMethodId, submitting, onStartMethod, onAdvance, onCancel,
            capabilities.forPan(panId)?.items("fields") ?: auth.items("fields"), actions, settings?.loggingInPanPassword == true,
        )
    }
}

@Composable
private fun PanDialogFrame(onCancel: () -> Unit, content: @Composable () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val dialogShape = RoundedCornerShape(26.dp)
    val sheetBackdrop = if (colors.darkTheme) {
        colors.elevated.copy(alpha = 0.88f)
    } else {
        colors.elevated.copy(alpha = 0.97f)
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        LiquidGlassSurface(
            isSheet = true,
            shape = dialogShape,
            modifier = Modifier
                .padding(horizontal = 18.dp, vertical = 24.dp)
                .widthIn(max = 464.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(sheetBackdrop, dialogShape)
                    .border(1.dp, colors.ctrlBorder, dialogShape)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun PanAttempt(
    auth: JsonObject, spec: PanProviderSpec?, currentMethodId: String, submitting: Boolean,
    onStartMethod: (String) -> Unit, onAdvance: (JsonObject) -> Unit, onCancel: () -> Unit,
    declared: List<JsonObject>, actions: PanSettingsActions?, loggingIn: Boolean,
) {
    val challenge = auth.child("challenge")
    val panId = auth.normalizedPanId()
    val type = resolveChallengeType(challenge.text("type"), currentMethodId)
    val attempt = auth.text("authAttemptId")
    val stateText = auth.text("state")
    val expired = stateText == "expired" || challenge.bool("expired")
    val fields = remember(challenge, spec, declared) {
        resolveChallengeFields(declared.ifEmpty { challenge.items("fields") }, spec)
    }

    val input = remember(panId, attempt, currentMethodId, fields) { mutableStateMapOf<String, String>() }
    var callbackUrl by remember(attempt, currentMethodId) { mutableStateOf("") }
    var validationError by remember(attempt, currentMethodId) { mutableStateOf("") }
    if (attempt.isBlank()) {
        PanLoadingStage()
    } else {
        if (type == "manual") {
            key(panId, attempt) {
                PanLoginOptions(spec, fields, input, actions, submitting, loggingIn, onAdvance) { validationError = it }
            }
        }
        PanChallengeStage(
            auth = auth,
            spec = spec,
            challenge = challenge,
            type = type,
            stateText = stateText,
            expired = expired,
            fields = fields,
            input = input,
            callbackUrl = callbackUrl,
            onCallbackChange = { callbackUrl = it },
            onRefresh = { onStartMethod(currentMethodId) },
        )
    }
    if (validationError.isNotBlank()) SettingsStatusBanner(text = validationError, tone = SettingsDangerColor)
    if (stateText == "failed") SettingsStatusBanner("授权失败，请重试。", tone = SettingsDangerColor)

    PanDialogActions(
        type = type,
        attemptReady = attempt.isNotBlank(),
        expired = expired,
        cancelled = stateText == "cancelled",
        submitting = submitting,
        onCancel = onCancel,
        onSubmit = {
            val err = validatePanSubmit(type, fields, input, callbackUrl, spec)
            if (err != null) validationError = err
            else {
                validationError = ""
                onAdvance(buildPanAuthPayload(type, auth, input, callbackUrl))
            }
        },
    )
}

@Composable
private fun PanDialogHeader(panId: String, spec: PanProviderSpec?, fallbackTitle: String, onClose: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PanBrandIcon(panId = spec?.id ?: panId, size = 38.dp)
        Text(
            text = spec?.name ?: fallbackTitle,
            color = colors.fg,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        LiquidGlassCircle(
            modifier = Modifier
                .size(38.dp)
                .tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onClose)
                .semantics { contentDescription = "关闭" },
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(38.dp)) {
                Icon(imageVector = LiquidIcons.Close, contentDescription = null, tint = colors.fg, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun PanBoundBanner(
    summary: PanAccountSummary,
    settings: SettingsState,
    actions: PanSettingsActions,
    clearing: Boolean,
    onClear: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val busy = clearing || settings.panActionBusy() || settings.busyPanId != null || settings.submittingPanAuth
    val verifying = settings.verifyingPanId?.let(::normalizePanId) == summary.panId
    val cleaning = settings.cleaningPanId?.let(::normalizePanId) == summary.panId
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SettingsSuccessColor.copy(alpha = 0.12f), shape)
            .border(1.dp, SettingsSuccessColor.copy(alpha = 0.32f), shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "已登录 · ${summary.accountLabel.ifBlank { "已保存本机凭据" }}",
            color = IrisLiquidTheme.colors.fg,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsPillButton(label = if (verifying) "验活中…" else "验活", onClick = { actions.verify(summary.panId) }, enabled = !busy, compact = true)
            SettingsPillButton("解绑并清除", onClick = onClear, danger = true, enabled = !busy, compact = true)
        }
        if (summary.supportsCleanup) {
            SettingsPillButton(
                label = if (cleaning) "清理中…" else "清理临时副本",
                onClick = { actions.cleanup(summary.panId) }, enabled = !busy, compact = true,
            )
        }
    }
}

@Composable
private fun PanDialogActions(
    type: String,
    attemptReady: Boolean,
    expired: Boolean,
    cancelled: Boolean,
    submitting: Boolean,
    onCancel: () -> Unit,
    onSubmit: () -> Unit,
) {
    val isPollFlow = type == "qr" || type == "device"
    val primaryLabel = when {
        submitting -> "验证授权中…"
        isPollFlow -> "检查授权状态"
        else -> "保存并验证"
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsPillButton(label = "取消", onClick = onCancel, modifier = Modifier.weight(1f))
        SettingsPillButton(
            label = primaryLabel,
            onClick = onSubmit,
            primary = true,
            enabled = attemptReady && !submitting && (!isPollFlow || (!expired && !cancelled)),
            modifier = Modifier.weight(1f),
        )
    }
}
