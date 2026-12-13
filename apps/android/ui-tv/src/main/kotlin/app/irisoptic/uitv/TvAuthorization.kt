package app.irisoptic.uitv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.LivePresenter
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private data class PanAuthMethod(
    val id: String,
    val label: String,
    val description: String,
    val kind: String,
)

private fun parsePanAuthMethods(auth: JsonObject): List<PanAuthMethod> {
    val raw = auth.field("methods") as? JsonArray ?: return emptyList()
    return raw.mapNotNull { element ->
        when (element) {
            is JsonObject -> {
                if (!element.bool("available", true)) return@mapNotNull null
                val id = element.text("id").ifBlank { element.text("methodId") }.ifBlank { element.text("kind") }
                if (id.isBlank()) return@mapNotNull null
                val name = element.text("name")
                val label = element.text("label").ifBlank { name }.ifBlank { defaultPanMethodLabel(id) }
                val kind = element.text("kind").ifBlank { element.text("type") }.ifBlank { id }
                PanAuthMethod(id = id, label = label, description = element.text("description"), kind = kind)
            }
            is JsonPrimitive -> {
                val id = element.contentOrNull?.trim().orEmpty()
                if (id.isBlank()) null else PanAuthMethod(id = id, label = defaultPanMethodLabel(id), description = "", kind = id)
            }
            else -> null
        }
    }.sortedBy { method ->
        when {
            method.id == "provider_qr" || method.kind == "provider_qr" -> 0
            method.kind in setOf("qr", "device", "device_code") || method.id in setOf("qr", "device", "device_code") -> 1
            method.kind == "manual" || method.id == "manual" -> 2
            else -> 3
        }
    }
}

private fun defaultPanMethodLabel(id: String): String = when (id) {
    "provider_qr", "qr" -> "扫码登录"
    "manual" -> "手动凭据"
    "browser_oauth", "browser" -> "浏览器授权"
    "device_code", "device" -> "设备码授权"
    else -> id
}

private fun panDisplayName(panId: String): String = when (panId) {
    "quark" -> "夸克网盘"
    "uc" -> "UC 网盘"
    "aliyun" -> "阿里云盘"
    "baidu" -> "百度网盘"
    "p115", "115" -> "115 网盘"
    "p189", "189" -> "天翼云盘"
    "p123", "123" -> "123 云盘"
    "p139", "139" -> "中国移动云盘"
    "xunlei" -> "迅雷云盘"
    "guangya" -> "光鸭网盘"
    else -> panId
}

@Composable
internal fun TvPanAuthDialog(auth: JsonObject, start: (String) -> Unit, confirm: (JsonObject) -> Unit, cancel: () -> Unit) {
    val challenge = auth.child("challenge")
    val attempt = auth.text("authAttemptId")
    val type = challenge.text("type")
    val state = auth.text("state")
    val methods = remember(auth) { parsePanAuthMethods(auth) }
    val preferredMethodId = methods.firstOrNull()?.id.orEmpty()
    val currentMethodId = auth.text("methodId").ifBlank { preferredMethodId }
    val selectedMethod = methods.firstOrNull { it.id == currentMethodId } ?: methods.firstOrNull()

    LaunchedEffect(auth.field("requestId"), attempt, preferredMethodId, state) {
        if (attempt.isBlank() && preferredMethodId.isNotBlank() && state !in setOf("expired", "cancelled")) {
            start(preferredMethodId)
        }
    }

    val input = remember(attempt) { mutableStateMapOf<String, String>() }
    var callback by remember(attempt) { mutableStateOf("") }
    val isExpired = state == "expired" || challenge.bool("expired")
    val fields = challenge.items("fields")
    val link = when (type) {
        "qr" -> challenge.text("scanUrl")
        "device" -> challenge.text("verificationUri")
        "browser" -> challenge.text("launchUrl")
        else -> ""
    }
    val providerTitle = auth.text("providerName").ifBlank { panDisplayName(auth.text("panId")) }
    val manualHint = auth.text("manualHint").ifBlank { selectedMethod?.description.orEmpty() }
    val initialFocus: Any = when {
        isExpired || (state == "cancelled" && currentMethodId.isNotBlank()) -> "refresh"
        type == "manual" && fields.isNotEmpty() -> TvFieldFocus(fields.first().let { it.text("label").ifBlank { it.text("key") } })
        attempt.isNotBlank() && state != "cancelled" -> "confirm"
        else -> "cancel"
    }

    TvDialog("网盘授权 · $providerTitle", cancel, initial = initialFocus, showCloseButton = false) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Top) {
            TvPanAuthSidePane(type, currentMethodId, link, isExpired, attempt.isBlank() && state != "cancelled", manualHint, fields)
            TvPanAuthBody(
                auth, challenge, attempt, type, state, isExpired, methods, currentMethodId,
                selectedMethod, manualHint, fields, input, callback, { callback = it }, start, confirm, cancel,
            )
        }
    }
}

@Composable
private fun TvPanAuthSidePane(
    type: String,
    currentMethodId: String,
    link: String,
    isExpired: Boolean,
    loading: Boolean,
    manualHint: String,
    fields: List<JsonObject>,
) {
    val isQrFlow = type in setOf("qr", "device", "browser") ||
        (type.isBlank() && currentMethodId in setOf("provider_qr", "qr", "device", "device_code", "browser_oauth"))
    when {
        type == "manual" || (type.isBlank() && currentMethodId == "manual") -> TvPanManualAuthCard(manualHint, fields)
        isQrFlow -> TvAuthQrPane(link = link, expired = isExpired, loading = loading)
        else -> TvPanAuthStatusCard(loading = loading)
    }
}

@Composable
private fun TvPanManualAuthCard(manualHint: String, fields: List<JsonObject>) {
    val tokens = IrisTheme.tokens
    val fieldNames = fields.mapNotNull { it.text("label").ifBlank { it.text("key") }.takeIf(String::isNotBlank) }
    LiquidGlassSurface(Modifier.width(204.dp), RoundedCornerShape(16.dp), LiquidGlassTier.GLASS, accentTint = IrisTheme.accent.tint) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(IrisIcons.Shield, contentDescription = null, modifier = Modifier.size(18.dp), tint = IrisTheme.accent.fg)
                Text("本机凭据说明", color = tokens.textPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(
                manualHint.ifBlank { "支持填写 Cookie / Token / 账号密码或 TV Session，凭据仅加密保存于本机，不上传第三方。" },
                color = tokens.textSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            if (fieldNames.isNotEmpty()) {
                Text(
                    "可填字段：${fieldNames.joinToString(" / ")}",
                    color = tokens.textMuted,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text("所有凭据仅加密存于本机安全仓。", color = tokens.textMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun TvPanAuthStatusCard(loading: Boolean) {
    val tokens = IrisTheme.tokens
    LiquidGlassSurface(Modifier.size(196.dp), RoundedCornerShape(16.dp), LiquidGlassTier.GLASS) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text(
                if (loading) "正在准备授权…" else "请选择授权方式",
                color = tokens.textSecondary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun panAuthStatusText(type: String, currentMethodId: String, attempt: String, state: String, isExpired: Boolean): String = when {
    state == "cancelled" -> "已取消登录"
    isExpired -> "二维码已过期 · 按确认键刷新"
    state == "awaitingConfirmation" -> "已扫码 · 请在手机上确认登录"
    state == "verifying" -> "正在验证授权状态，请稍候…"
    type == "qr" || (type.isBlank() && currentMethodId == "provider_qr") ->
        if (attempt.isBlank()) "正在生成网盘登录二维码…" else "请使用手机对应网盘 App 扫码（自动检测中）"
    type == "device" -> "请扫码或前往授权页输入下方设备码（自动检测中）"
    type == "browser" -> "请在浏览器完成授权并粘贴回调地址"
    type == "manual" || (type.isBlank() && currentMethodId == "manual") ->
        if (attempt.isBlank()) "正在准备手动凭据表单…" else "请按提示填写下方网盘凭据后确认授权"
    attempt.isBlank() -> "正在准备授权方式…"
    else -> "请使用手机对应网盘 App 扫码（自动检测中）"
}

@Composable
private fun RowScope.TvPanAuthBody(
    auth: JsonObject,
    challenge: JsonObject,
    attempt: String,
    type: String,
    state: String,
    isExpired: Boolean,
    methods: List<PanAuthMethod>,
    currentMethodId: String,
    selectedMethod: PanAuthMethod?,
    manualHint: String,
    fields: List<JsonObject>,
    input: MutableMap<String, String>,
    callback: String,
    onCallbackChange: (String) -> Unit,
    start: (String) -> Unit,
    confirm: (JsonObject) -> Unit,
    cancel: () -> Unit,
) {
    val tokens = IrisTheme.tokens
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val statusHint = panAuthStatusText(type, currentMethodId, attempt, state, isExpired)
        val statusColor = when {
            isExpired || state == "cancelled" -> tokens.warning
            state == "awaitingConfirmation" -> IrisTheme.accent.fg
            else -> tokens.textSecondary
        }
        Text(statusHint, color = statusColor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        val guide = if (type == "manual") manualHint else selectedMethod?.description.orEmpty()
        if (guide.isNotBlank() && guide != statusHint) {
            Text(guide, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
        }
        challenge.text("userCode").takeIf(String::isNotBlank)?.let { code ->
            Text("设备码 · $code", color = IrisTheme.accent.fg, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (methods.size > 1) {
            TvActions {
                methods.forEach { method ->
                    TvAction(method.label, id = "method" to method.id, selected = method.id == currentMethodId) {
                        if (method.id != currentMethodId || attempt.isBlank()) start(method.id)
                    }
                }
            }
        }
        fields.forEach { field ->
            val key = field.text("key")
            val label = field.text("label").ifBlank { key }
            val requiredMark = if (field.bool("required")) "$label *" else label
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(requiredMark, color = tokens.textSecondary, style = MaterialTheme.typography.labelSmall)
                TvField(label, input[key].orEmpty(), { input[key] = it }, secret = field.bool("secret"))
            }
        }
        if (type == "browser") TvField("粘贴浏览器回调地址", callback, onCallbackChange)
        auth.text("message").takeIf(String::isNotBlank)?.let { msg ->
            Text(msg, color = tokens.warning, style = MaterialTheme.typography.bodySmall)
        }
        TvPanAuthActions(auth, attempt, type, state, isExpired, currentMethodId, fields, input, callback, start, confirm, cancel)
    }
}

@Composable
private fun TvPanAuthActions(
    auth: JsonObject,
    attempt: String,
    type: String,
    state: String,
    isExpired: Boolean,
    currentMethodId: String,
    fields: List<JsonObject>,
    input: Map<String, String>,
    callback: String,
    start: (String) -> Unit,
    confirm: (JsonObject) -> Unit,
    cancel: () -> Unit,
) {
    val isQrOrDevice = type in setOf("qr", "device") || (type.isBlank() && currentMethodId in setOf("provider_qr", "qr", "device", "device_code"))
    TvActions {
        if (isQrOrDevice) {
            if (isExpired || state == "cancelled") {
                if (currentMethodId.isNotBlank()) TvAction("刷新二维码", id = "refresh", selected = true) { start(currentMethodId) }
            } else if (attempt.isNotBlank()) {
                TvAction("立即检查状态", id = "confirm", selected = true) { confirm(obj("type" to "poll")) }
                if (currentMethodId.isNotBlank()) TvAction("刷新二维码", id = "refresh") { start(currentMethodId) }
            }
        } else if (attempt.isNotBlank() && state != "cancelled") {
            val hasRequired = fields.any { it.bool("required") }
            val fieldsReady = if (hasRequired) {
                fields.none { it.bool("required") && input[it.text("key")].isNullOrBlank() }
            } else {
                fields.isEmpty() || fields.any { !input[it.text("key")].isNullOrBlank() }
            }
            val ready = fieldsReady && (type != "browser" || callback.isNotBlank())
            TvAction("确认授权", id = "confirm", selected = true, enabled = ready) {
                val action = when (type) {
                    "manual" -> obj("type" to "manual", "fields" to obj(*input.filterValues { it.isNotBlank() }.toList().toTypedArray()))
                    "browser" -> obj("type" to "browserCallback", "panId" to auth.field("panId"), "url" to callback)
                    else -> obj()
                }
                confirm(action)
            }
        }
        TvAction("取消（保留原选集与焦点）", id = "cancel", onClick = cancel)
    }
}

@Composable
internal fun TvLiveLogin(qr: JsonObject, presenter: LivePresenter) {
    val tokens = IrisTheme.tokens
    val link = qr.text("qrUrl").ifBlank { qr.text("url") }
    val preview = link.startsWith("https://preview.invalid/")
    val rawState = qr.text("state").ifBlank { "waitingScan" }
    val isExpired = !preview && rawState == "expired"
    val isFailed = !preview && rawState in setOf("failed", "error")
    val isConfirmed = rawState in setOf("confirmed", "authorized", "success", "succeeded", "authenticated")
    val stopPolling = preview || isExpired || isFailed || isConfirmed
    LaunchedEffect(qr.field("sessionId"), stopPolling) {
        if (!stopPolling) while (true) { delay(2000); presenter.pollQrLogin() }
    }
    val statusText = if (preview) "等待确认" else liveQrStateLabel(rawState)
    val statusColor = when {
        isFailed -> tokens.error
        isExpired -> tokens.warning
        else -> IrisTheme.accent.fg
    }
    val needsRefresh = isExpired || isFailed
    TvDialog("哔哩哔哩扫码登录", presenter::cancelQrLogin, initial = if (needsRefresh) "refresh" else "check", showCloseButton = false) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            TvAuthQrPane(
                link = if (preview) "" else link,
                expired = isExpired,
                loading = !preview && link.isBlank(),
                previewLabel = if (preview) "示范码" else null,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (preview) "示范模式扫码授权，确认后将绑定示范账号。" else "请使用哔哩哔哩手机客户端扫描左侧二维码完成登录。",
                    color = tokens.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("当前状态 · $statusText", color = statusColor, style = MaterialTheme.typography.titleMedium)
                TvActions {
                    if (needsRefresh) {
                        TvAction("刷新二维码", id = "refresh", selected = true, onClick = presenter::startQrLogin)
                    } else {
                        TvAction(if (preview) "确认示范登录" else "检查登录状态", id = "check", selected = true, onClick = presenter::pollQrLogin)
                        TvAction("刷新二维码", id = "refresh", onClick = presenter::startQrLogin)
                    }
                    TvAction("取消登录", id = "cancel", onClick = presenter::cancelQrLogin)
                }
            }
        }
    }
}

private fun liveQrStateLabel(state: String): String = when (state) {
    "waitingScan", "" -> "请使用哔哩哔哩 App 扫码"
    "pendingConfirm" -> "已扫码，请在手机确认"
    "confirmed", "authorized", "success", "succeeded", "authenticated" -> "登录成功"
    "expired" -> "二维码已过期，请刷新"
    "failed", "error" -> "登录失败，请刷新重试"
    else -> state
}

@Composable
private fun TvAuthQrPane(
    link: String,
    expired: Boolean,
    loading: Boolean,
    previewLabel: String? = null,
) {
    IrisQrCode(
        text = link,
        modifier = Modifier.size(196.dp),
        expired = expired,
        loading = loading,
        previewLabel = previewLabel,
        onRefresh = null,
    )
}
