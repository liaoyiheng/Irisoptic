package app.irisoptic.uimobile.settings

import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import app.irisoptic.featurestate.toSourcePanId
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.IrisQrCode
import app.irisoptic.designsystem.liquid.components.controls.LiquidProgressBar
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Composable
internal fun PanLoadingStage() {
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    val progress = if (reducedMotion) {
        0.6f
    } else {
        val transition = rememberInfiniteTransition(label = "panAuthLoading")
        val value by transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.88f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "panAuthLoadingProgress",
        )
        value
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LiquidProgressBar(
            progress = progress,
            bufferedProgress = 1f,
            height = 5.dp,
            modifier = Modifier.width(152.dp),
        )
        Text(text = "正在初始化授权会话…", color = IrisLiquidTheme.colors.muted, fontSize = 13.5.sp)
    }
}

@Composable
internal fun PanChallengeStage(
    auth: JsonObject,
    spec: PanProviderSpec?,
    challenge: JsonObject,
    type: String,
    stateText: String,
    expired: Boolean,
    fields: List<PanFieldSpec>,
    input: MutableMap<String, String>,
    callbackUrl: String,
    onCallbackChange: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var notice by remember(auth.text("authAttemptId"), type) { mutableStateOf("") }
    when (type) {
        "qr" -> {
            PanQrStage(
                scanUrl = challenge.text("scanUrl"),
                stateText = stateText,
                expired = expired,
                onRefresh = onRefresh,
                onOpenExternal = {
                    val target = challenge.text("scanUrl").ifBlank { spec?.webUrl.orEmpty() }
                    if (!openExternalUrl(context, target)) notice = "无法打开网盘 App 或浏览器，请直接扫码或切换手动凭据。"
                },
            )
        }
        "device" -> {
            val deviceCode = challenge.text("userCode")
            val verifyUrl = challenge.text("verificationUri").ifBlank { spec?.webUrl.orEmpty() }
            PanDeviceStage(
                userCode = deviceCode,
                verifyUrl = verifyUrl,
                expired = expired,
                onCopyCode = {
                    clipboard.setText(AnnotatedString(deviceCode))
                    notice = "已复制设备码"
                },
                onOpenExternal = {
                    if (!openExternalUrl(context, verifyUrl)) notice = "无法打开浏览器，请稍后重试。"
                },
                onRefresh = onRefresh,
            )
        }
        "browser" -> {
            val launchUrl = challenge.text("launchUrl").ifBlank { spec?.webUrl.orEmpty() }
            if (launchUrl.isNotBlank()) {
                SettingsPillButton(
                    label = "打开浏览器授权页",
                    onClick = {
                        if (!openExternalUrl(context, launchUrl)) notice = "无法打开浏览器，请手动访问授权地址。"
                    },
                    compact = true,
                )
            }
            SettingsTextField(
                value = callbackUrl,
                onValueChange = onCallbackChange,
                label = "回调地址 *",
                placeholder = "粘贴浏览器授权后的完整回调 URL",
            )
        }
        else -> {
            PanManualStage(
                fields = fields,
                input = input,
                webUrl = spec?.takeUnless { it.supportsWebLogin() }?.webUrl.orEmpty(),
                onOpenWeb = { url ->
                    if (!openExternalUrl(context, url)) notice = "无法打开浏览器，请稍后重试。"
                },
            )
        }
    }
    if (notice.isNotBlank()) SettingsStatusBanner(text = notice, tone = SettingsWarningColor)
}

@Composable
private fun PanQrStage(
    scanUrl: String,
    stateText: String,
    expired: Boolean,
    onRefresh: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val status = when {
        expired -> "二维码已过期，请点击刷新"
        stateText == "awaitingConfirmation" -> "已扫码 · 请在 App 内确认登录"
        stateText == "verifying" -> "已确认 · 正在完成授权…"
        stateText == "awaitingUser" -> "等待扫码 · 自动检测中"
        else -> "使用官方 App 扫一扫授权 · 凭据仅存本机"
    }
    val qrCardShape = RoundedCornerShape(20.dp)
    val pillBg = if (colors.darkTheme) Color(0xFF0A2444) else Color(0x170064CC)
    val pillFg = if (colors.darkTheme) Color(0xFF66B2FF) else Color(0xFF0064CC)
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(qrCardShape)
                .background(Color.White, qrCardShape)
                .border(1.dp, colors.hairline, qrCardShape)
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IrisQrCode(
                text = scanUrl,
                modifier = Modifier.size(196.dp),
                expired = expired,
                loading = scanUrl.isBlank() && !expired,
                onRefresh = onRefresh,
            )
            Text(
                text = status,
                color = pillFg,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(pillBg, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (scanUrl.isNotBlank()) {
                SettingsPillButton(label = "跳转 App / 浏览器", onClick = onOpenExternal, compact = true)
            }
            SettingsPillButton(label = "刷新二维码", onClick = onRefresh, compact = true)
        }
    }
}

@Composable
private fun PanDeviceStage(
    userCode: String,
    verifyUrl: String,
    expired: Boolean,
    onCopyCode: () -> Unit,
    onOpenExternal: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.ctrlBg).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text = "设备授权码", color = colors.muted, fontSize = 12.5.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = userCode.ifBlank { "等待生成…" },
                color = colors.fg,
                fontSize = 22.sp, modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 2.sp,
            )
            if (userCode.isNotBlank()) SettingsPillButton("复制设备码", onCopyCode, compact = true)
        }
        if (verifyUrl.isNotBlank()) {
            IrisQrCode(
                text = verifyUrl,
                modifier = Modifier.size(180.dp),
                expired = expired,
                loading = false,
                onRefresh = onRefresh,
            )
            Text(text = "请扫码授权，或打开授权页输入设备码。", color = colors.muted, fontSize = 12.5.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {

            if (verifyUrl.isNotBlank()) SettingsPillButton(label = "打开设备授权页", onClick = onOpenExternal, compact = true)
            if (expired) SettingsPillButton(label = "重新获取", onClick = onRefresh, compact = true)
        }
    }
}

@Composable
private fun PanManualStage(
    fields: List<PanFieldSpec>,
    input: MutableMap<String, String>,
    webUrl: String,
    onOpenWeb: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fields.forEach { field ->
            SettingsTextField(
                value = input[field.key].orEmpty(),
                onValueChange = { input[field.key] = it },
                label = if (field.required) "${field.label} *" else field.label,
                placeholder = field.placeholder,
                isPassword = field.secret,
                singleLine = !field.json,
                maxLines = if (field.json) 6 else 1,
                imeAction = if (field.json) ImeAction.Default else ImeAction.Done,
            )
            if (field.helpText.isNotBlank()) SettingsNote(field.helpText)
        }
        if (webUrl.isNotBlank()) {
            SettingsPillButton(label = "打开官方网页登录", onClick = { onOpenWeb(webUrl) }, compact = true)
        }
    }
}

internal fun resolveChallengeType(challengeType: String, methodId: String): String {
    if (challengeType.isNotBlank()) return challengeType
    return when (methodId) {
        "provider_qr", "qr" -> "qr"
        "device_code", "device" -> "device"
        "browser_oauth", "browser" -> "browser"
        else -> "manual"
    }
}

internal fun validatePanSubmit(
    type: String,
    fields: List<PanFieldSpec>,
    input: Map<String, String>,
    callbackUrl: String,
    spec: PanProviderSpec?,
): String? {
    if (type == "browser" && callbackUrl.isBlank()) return "请先粘贴浏览器回调地址。"
    if (type != "manual") return null
    val missing = fields.firstOrNull { it.required && input[it.key].isNullOrBlank() }
    if (missing != null) return "请填写 ${missing.label}。"
    val id = spec?.id?.let(::toSourcePanId)
    for (field in fields) {
        val raw = input[field.key]?.takeIf { it.isNotBlank() } ?: continue
        val loginJson = id == "p123" && field.key == "cookie" && raw.trimStart().startsWith('{')
        if (!field.json && !loginJson) continue
        val parsed = try {
            Json.parseToJsonElement(raw)
        } catch (_: IllegalArgumentException) {
            return "${field.label} 的 JSON 格式无效，请检查括号和引号。"
        }
        val nativeObject = (id == "p139" && field.key in setOf("session", "device")) ||
            (id == "thunder" && field.key == "thunderCfg")
        if ((loginJson || nativeObject) && parsed !is JsonObject) {
            return "${field.label} 需要完整的 JSON 对象。"
        }
    }
    if (input.values.none { it.isNotBlank() }) return "请填写网盘凭据。"
    return spec?.validateManual?.invoke(input)
}

private fun openExternalUrl(context: Context, rawUrl: String): Boolean {
    val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull() ?: return false
    if (uri.scheme !in setOf("https", "http")) return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
