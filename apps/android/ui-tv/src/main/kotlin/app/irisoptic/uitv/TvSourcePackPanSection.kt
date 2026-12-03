package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisHairlineRow
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.sheetEnter
import app.irisoptic.designsystem.sheetExit
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisFormatUtils
import app.irisoptic.featurestate.IrisUiState
import java.util.Locale
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanFieldSchema
import uniffi.iris_ffi.FfiPanVerifyResult

private val defaultTvPanCapabilities = listOf(
    FfiPanCapability("quark", "夸克网盘", listOf(FfiPanFieldSchema("cookie", "Cookie", "password", true, "粘贴夸克网盘 Cookie", "用于解析与转存夸克分享链接")), false),
    FfiPanCapability("uc", "UC 网盘", listOf(FfiPanFieldSchema("cookie", "Cookie", "password", true, "粘贴 UC 网盘 Cookie", "用于解析与转存 UC 分享链接")), false),
    FfiPanCapability("aliyun", "阿里云盘", listOf(FfiPanFieldSchema("refresh_token", "Refresh Token", "password", true, "粘贴阿里云盘 Refresh Token", "支持扫码自动获取，或粘贴阿里云盘 Web refresh_token")), false),
    FfiPanCapability("baidu", "百度网盘", listOf(FfiPanFieldSchema("cookie", "Cookie", "password", true, "粘贴包含 BDUSS 与 STOKEN 的百度网盘 Cookie", "支持扫码自动获取，或粘贴包含 BDUSS 与 STOKEN 的百度网盘 Cookie")), false),
    FfiPanCapability("p115", "115 网盘", listOf(FfiPanFieldSchema("cookie", "Cookie", "password", true, "粘贴包含 UID/CID/SEID 的 115 Cookie", "支持扫码自动获取，或粘贴包含 UID/CID/SEID 的 115 Cookie")), false),
    FfiPanCapability("p189", "天翼云盘", listOf(FfiPanFieldSchema("cookie", "Cookie", "password", false, "粘贴 cloud.189.cn Cookie", "支持扫码登录（推荐）；公开分享免登直链，也可手动粘贴 cloud.189.cn Cookie")), false),
    FfiPanCapability(
        "p123",
        "123 云盘",
        listOf(
            FfiPanFieldSchema("passport", "手机号 / 邮箱", "text", false, "输入 123 云盘手机号或邮箱", "公开分享免登直链；填写手机号或邮箱与密码可自动登录换取令牌"),
            FfiPanFieldSchema("password", "密码", "password", false, "输入 123 云盘密码", ""),
            FfiPanFieldSchema("token", "Access Token", "password", false, "可选：手动粘贴 Bearer Token", "可选备用：直接粘贴网页端 Authorization Bearer Token"),
        ),
        false,
    ),
    FfiPanCapability(
        "p139",
        "移动云盘",
        listOf(
            FfiPanFieldSchema("authorization", "Authorization", "password", false, "粘贴 yun.139.com Authorization", "公开外链免登直取；私密分享粘贴 yun.139.com 请求头 Authorization（可省略 Basic 前缀）"),
            FfiPanFieldSchema("cookie", "Cookie", "password", false, "可选备用凭证", "可选备用凭证"),
        ),
        false,
    ),
    FfiPanCapability(
        "xunlei",
        "迅雷云盘",
        listOf(
            FfiPanFieldSchema("username", "账号 / 手机号", "text", false, "输入迅雷账号或手机号", "推荐填写迅雷账号或手机号与密码自动登录"),
            FfiPanFieldSchema("password", "密码", "password", false, "输入迅雷登录密码", ""),
            FfiPanFieldSchema("refresh_token", "Refresh Token", "password", false, "可选：触发风控验证时改用 refresh_token", "可选，触发风控验证时改用 refresh_token"),
            FfiPanFieldSchema("cookie", "Cookie", "password", false, "可选备用凭证", "可选备用凭证"),
        ),
        false,
    ),
)

@Composable
internal fun TvSourcePackPanSection(
    state: IrisUiState,
    onInstallSourcePack: (String) -> Unit,
    onCheckSourcePackUpdate: () -> Unit,
    onUninstallSourcePack: () -> Unit,
    onRefreshPanAccounts: () -> Unit,
    onSavePanCreds: (String, Map<String, String>) -> Unit,
    onDeletePanCreds: (String) -> Unit,
    onVerifyPanCreds: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onCleanupPanTemp: (String) -> Unit,
    onStartPanQrLogin: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onRefreshPanAccounts() }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        TvSourcePackHotUpdateCard(state, onInstallSourcePack, onCheckSourcePackUpdate, onUninstallSourcePack)
        TvPanCredentialsCard(state, onSavePanCreds, onDeletePanCreds, onVerifyPanCreds, onStartPanQrLogin)
    }
}

@Composable
private fun TvSourcePackHotUpdateCard(
    state: IrisUiState,
    onInstallSourcePack: (String) -> Unit,
    onCheckSourcePackUpdate: () -> Unit,
    onUninstallSourcePack: () -> Unit,
) {
    val palette = IrisTheme.palette
    val status = state.sourcePackStatus
    val installed = status?.installed == true
    var showManifestModal by remember { mutableStateOf(false) }

    TvSettingsGroupCard(title = "纯 JS 源包热更新") {
        TvPackRow("安装状态", if (installed) status?.name?.ifBlank { status.packId.ifBlank { "已安装源包" } }.orEmpty() else "未安装")
        TvPackRow("源包版本", status?.version?.ifBlank { "—" } ?: "—")
        TvPackRow("站源版本", status?.sitesVersion?.ifBlank { "—" } ?: "—")
        val hasManifest = !status?.manifestUrl.isNullOrBlank()
        TvPackRow("已启用站点数", "${status?.enabledSiteCount ?: 0u} 个", showDivider = hasManifest)
        if (hasManifest) TvPackRow("Manifest 地址", status?.manifestUrl.orEmpty(), showDivider = false)
        status?.hostVersionWarning?.takeIf { it.isNotBlank() }?.let {
            Text("宿主版本提示：$it", Modifier.padding(top = 6.dp), style = IrisTypography.caption, color = palette.warn)
        }
        status?.lastError?.takeIf { it.isNotBlank() }?.let {
            Text("源包异常：$it", Modifier.padding(top = 6.dp), style = IrisTypography.caption, color = palette.err)
        }
        state.sourcePackMessage?.takeIf { it.isNotBlank() }?.let { msg ->
            val isErr = "失败" in msg || "异常" in msg || "无效" in msg || "请输入" in msg
            Text(msg, Modifier.padding(top = 6.dp), style = IrisTypography.caption, color = if (isErr) palette.err else palette.ok)
        }
        Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvFocusButton(
                text = if (state.sourcePackBusy) "处理中…" else if (installed) "更新源包" else "安装源包",
                onClick = { showManifestModal = true },
                icon = Icons.Rounded.SystemUpdateAlt,
                primary = true,
                enabled = !state.sourcePackBusy,
            )
            TvFocusButton("检查更新", onCheckSourcePackUpdate, icon = Icons.Rounded.Refresh, enabled = !state.sourcePackBusy && installed)
            TvFocusButton("卸载", onUninstallSourcePack, icon = Icons.Rounded.DeleteOutline, enabled = !state.sourcePackBusy && installed)
        }
    }
    if (showManifestModal) {
        TvSourcePackManifestModal(
            initialUrl = status?.manifestUrl.orEmpty(),
            onDismiss = { showManifestModal = false },
            onConfirm = { url -> showManifestModal = false; onInstallSourcePack(url) },
        )
    }
}

@Composable
private fun TvPanCredentialsCard(
    state: IrisUiState,
    onSavePanCreds: (String, Map<String, String>) -> Unit,
    onDeletePanCreds: (String) -> Unit,
    onVerifyPanCreds: (String) -> Unit,
    onStartPanQrLogin: (String) -> Unit,
) {
    val palette = IrisTheme.palette
    val capabilities = state.panCapabilities.ifEmpty { defaultTvPanCapabilities }
    var editingCapability by remember { mutableStateOf<FfiPanCapability?>(null) }
    var expandedPanId by remember { mutableStateOf<String?>(null) }

    TvSettingsGroupCard(title = "网盘账号凭证") {
        Text("客户端原生管理 9 大网盘凭证与播放转存临时空间，源包不接触任何账号凭证；默认折叠展示，优先使用扫码登录。", style = MaterialTheme.typography.bodyMedium, color = palette.tx3, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
        state.panMessage?.takeIf { it.isNotBlank() }?.let { msg ->
            val isErr = "失败" in msg || "异常" in msg || "请填写" in msg || "INVALID" in msg
            Text(msg, style = IrisTypography.caption, color = if (isErr) palette.err else palette.ok, modifier = Modifier.padding(bottom = 8.dp))
        }
        capabilities.forEachIndexed { index, cap ->
            if (index > 0) HorizontalDivider(color = palette.line)
            val isExpanded = expandedPanId == cap.id
            TvPanAccountRow(
                capability = cap,
                account = state.panAccounts.firstOrNull { it.panId == cap.id },
                verify = state.panVerifyResults[cap.id],
                busy = cap.id in state.panBusyIds,
                supportsQr = cap.id in state.supportedPanQrIds,
                expanded = isExpanded,
                onToggleExpand = { expandedPanId = if (isExpanded) null else cap.id },
                onQrLogin = { onStartPanQrLogin(cap.id) },
                onEdit = { editingCapability = cap },
                onVerify = { onVerifyPanCreds(cap.id) },
                onDelete = { onDeletePanCreds(cap.id) },
            )
        }
    }
    editingCapability?.let { cap ->
        TvEditPanCredsModal(
            capability = cap,
            onDismiss = { editingCapability = null },
            onConfirm = { creds -> editingCapability = null; onSavePanCreds(cap.id, creds) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvPanAccountRow(
    capability: FfiPanCapability,
    account: FfiPanAccountSummary?,
    verify: FfiPanVerifyResult?,
    busy: Boolean,
    supportsQr: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onQrLogin: () -> Unit,
    onEdit: () -> Unit,
    onVerify: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = IrisTheme.palette
    val configured = account?.configured == true
    val statusColor = when {
        verify != null && !verify.valid -> palette.err
        configured -> palette.ok
        else -> palette.tx3
    }
    val statusLabel = when {
        verify != null && !verify.valid -> "校验失效"
        configured -> "已配置"
        else -> "未配置"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(capability.name.ifBlank { IrisFormatUtils.panDisplayName(capability.id) }, style = MaterialTheme.typography.titleMedium, color = palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Surface(shape = CircleShape, color = statusColor.copy(alpha = 0.12f), border = BorderStroke(1.dp, statusColor.copy(alpha = 0.32f))) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).background(statusColor, CircleShape))
                            Text(statusLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = statusColor)
                        }
                    }
                }
                val hintText = if (configured && !account?.maskedHint.isNullOrBlank()) "凭证摘要：${account?.maskedHint}" else if (supportsQr) "推荐使用电视扫码登录" else "点击展开填写或管理凭证"
                Text(hintText, style = MaterialTheme.typography.bodySmall, color = palette.tx3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (supportsQr) {
                TvFocusButton("扫码登录", onQrLogin, icon = Icons.Rounded.QrCode2, primary = !configured, enabled = !busy)
            }
            TvFocusButton(
                text = if (expanded) "收起" else "展开",
                onClick = onToggleExpand,
                icon = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                primary = !supportsQr && !configured,
                enabled = !busy,
            )
        }
        verify?.let { res ->
            val summary = IrisFormatUtils.formatPanVerifySummary(res)
            if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = if (res.valid) palette.ok else palette.err)
        }
        if (expanded) {
            FlowRow(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TvFocusButton(if (supportsQr) "手动输入" else "编辑凭证", onEdit, icon = Icons.Rounded.Edit, primary = !configured, enabled = !busy)
                TvFocusButton(if (busy) "处理中…" else "验证状态", onVerify, icon = Icons.Rounded.VerifiedUser, enabled = !busy && configured)
                TvFocusButton("删除凭证", onDelete, icon = Icons.Rounded.DeleteOutline, enabled = !busy && configured)
            }
        }
    }
}

@Composable
private fun TvSourcePackManifestModal(initialUrl: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val palette = IrisTheme.palette
    var url by remember { mutableStateOf(initialUrl) }
    TvAnimatedModal(sheetEnter(), sheetExit(), onClosed = onDismiss) { close ->
        val cancelFocus = remember { FocusRequester() }
        Column(Modifier.fillMaxWidth(.54f).irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("安装 / 更新纯 JS 源包", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, letterSpacing = IrisTracking.heading, color = palette.tx)
            Text("输入源包 manifest.json 的 HTTPS / HTTP 地址，核心将下载并校验后热更新站源。", style = MaterialTheme.typography.bodySmall, color = palette.tx3)
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("manifest.json URL") },
                placeholder = { Text("https://example.com/iris-sources/manifest.json") },
                singleLine = true,
                colors = tvOutlinedTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TvFocusButton("取消", close, Modifier.focusRequester(cancelFocus))
                Spacer(Modifier.size(12.dp))
                TvFocusButton("安装 / 更新", { onConfirm(url.trim()) }, primary = true, enabled = url.isNotBlank())
            }
        }
        LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    }
}

@Composable
private fun TvEditPanCredsModal(capability: FfiPanCapability, onDismiss: () -> Unit, onConfirm: (Map<String, String>) -> Unit) {
    val palette = IrisTheme.palette
    val fields = remember(capability.id) { capability.fields.ifEmpty { listOf(FfiPanFieldSchema("cookie", "Cookie", "password", true, "输入凭证", "")) } }
    val values = remember(capability.id) { mutableStateMapOf<String, String>() }
    val canSave = fields.none { it.required && values[it.key].isNullOrBlank() } && fields.any { !values[it.key].isNullOrBlank() }

    TvAnimatedModal(sheetEnter(), sheetExit(), onClosed = onDismiss) { close ->
        val cancelFocus = remember { FocusRequester() }
        Column(Modifier.fillMaxWidth(.54f).irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("配置 ${capability.name.ifBlank { IrisFormatUtils.panDisplayName(capability.id) }} 凭证", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, letterSpacing = IrisTracking.heading, color = palette.tx)
            if (fields.size > 1) {
                Text(
                    "以下方式二选一填写即可，无需全填（优先账号密码，风控再改填 Token/Cookie）",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.info,
                )
            }
            fields.forEach { field ->
                val labelText = field.label.ifBlank { field.key } + if (field.required) " *" else ""
                val isSecret = isSecretField(field)
                OutlinedTextField(
                    value = values[field.key].orEmpty(),
                    onValueChange = { values[field.key] = it },
                    label = { Text(labelText) },
                    placeholder = field.placeholder.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                    supportingText = field.helpText.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                    singleLine = true,
                    colors = tvOutlinedTextFieldColors(),
                    visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TvFocusButton("取消", close, Modifier.focusRequester(cancelFocus))
                Spacer(Modifier.size(12.dp))
                TvFocusButton(
                    text = "保存并验证",
                    primary = true,
                    enabled = canSave,
                    onClick = { onConfirm(fields.mapNotNull { f -> values[f.key]?.trim()?.takeIf { it.isNotEmpty() }?.let { f.key to it } }.toMap()) },
                )
            }
        }
        LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    }
}

private fun isSecretField(field: FfiPanFieldSchema): Boolean {
    val type = field.fieldType.lowercase(Locale.ROOT)
    val key = field.key.lowercase(Locale.ROOT)
    return type in setOf("password", "secret", "cookie", "token") ||
        "cookie" in key || "token" in key || "secret" in key || "password" in key
}

@Composable
private fun TvPackRow(label: String, value: String, showDivider: Boolean = true) {
    val palette = IrisTheme.palette
    IrisHairlineRow(
        title = label,
        showDivider = showDivider,
        contentPadding = PaddingValues(vertical = 10.dp),
        trailing = { Text(value, style = IrisTypography.label.tabularNums(), color = palette.tx2, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}
