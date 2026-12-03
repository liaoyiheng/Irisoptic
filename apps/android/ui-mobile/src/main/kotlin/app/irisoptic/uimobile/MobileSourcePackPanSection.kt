package app.irisoptic.uimobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisHairlineSectionHeader
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.featurestate.IrisFormatUtils
import app.irisoptic.featurestate.IrisUiState
import java.util.Locale
import uniffi.iris_ffi.FfiPanAccountSummary
import uniffi.iris_ffi.FfiPanCapability
import uniffi.iris_ffi.FfiPanFieldSchema
import uniffi.iris_ffi.FfiPanVerifyResult

@Composable
fun MobileSourcePackPanSection(
    state: IrisUiState,
    onInstallOrUpdate: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onUninstall: () -> Unit,
    onRefreshPan: () -> Unit,
    onSavePanCreds: (panId: String, creds: Map<String, String>) -> Unit,
    onVerifyPanCreds: (panId: String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onCleanupPanTemp: (panId: String) -> Unit,
    onDeletePanCreds: (panId: String) -> Unit,
    modifier: Modifier = Modifier,
    onStartPanQrLogin: (panId: String) -> Unit = {},
) {
    val palette = IrisTheme.palette
    val capabilities = remember(state.panCapabilities) {
        state.panCapabilities.ifEmpty { defaultPanCapabilities() }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SourcePackManagerGroup(state, onInstallOrUpdate, onCheckUpdate, onUninstall)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IrisHairlineSectionHeader(title = "网盘账号凭证", modifier = Modifier.weight(1f))
                TextButton(onClick = onRefreshPan) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(14.dp), tint = palette.accent)
                    Text("刷新", fontSize = 12.sp, color = palette.accent)
                }
            }

            Text(
                text = "客户端原生管理 9 大网盘凭证与转存临时空间，源包不接触任何账号凭证。",
                style = IrisTypography.micro,
                color = palette.tx3,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            state.panMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                val isErr = "失败" in msg || "失效" in msg || "请填写" in msg
                Text(
                    text = msg,
                    fontSize = 12.sp,
                    color = if (isErr) palette.err else palette.info,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            MobileGroupCard {
                capabilities.forEachIndexed { index, cap ->
                    PanAccountAccordionRow(
                        capability = cap,
                        account = state.panAccounts.firstOrNull { it.panId == cap.id },
                        verifyResult = state.panVerifyResults[cap.id],
                        isBusy = cap.id in state.panBusyIds,
                        supportsQr = cap.id in state.supportedPanQrIds,
                        showDivider = index < capabilities.lastIndex,
                        onStartQrLogin = { onStartPanQrLogin(cap.id) },
                        onSave = { creds -> onSavePanCreds(cap.id, creds) },
                        onVerify = { onVerifyPanCreds(cap.id) },
                        onDelete = { onDeletePanCreds(cap.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourcePackManagerGroup(
    state: IrisUiState,
    onInstallOrUpdate: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onUninstall: () -> Unit,
) {
    val palette = IrisTheme.palette
    val status = state.sourcePackStatus
    var manifestUrl by rememberSaveable { mutableStateOf(status?.manifestUrl.orEmpty()) }
    LaunchedEffect(status?.manifestUrl) {
        val remote = status?.manifestUrl.orEmpty()
        if (manifestUrl.isBlank() && remote.isNotBlank()) manifestUrl = remote
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IrisHairlineSectionHeader(title = "纯 JS 源包（v2）")
        MobileGroupCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Extension, null, Modifier.size(18.dp), tint = palette.accent)
                    Column(Modifier.weight(1f)) {
                        val title = if (status?.installed == true) {
                            status.name.ifBlank { status.packId.ifBlank { "已安装源包" } }
                        } else "尚未安装 JS 源包"
                        val summary = if (status?.installed == true) {
                            buildString {
                                append("版本 ${status.version.ifBlank { "-" }}")
                                if (status.sitesVersion.isNotBlank()) append(" · sites ${status.sitesVersion}")
                                append(" · 启用 ${status.enabledSiteCount} 站")
                            }
                        } else "输入 Irisoptic-Sources manifest.json 地址即可热更新"
                        Text(title, style = IrisTypography.label, color = palette.tx)
                        Text(summary, style = IrisTypography.micro, color = palette.tx3)
                    }
                }

                OutlinedTextField(
                    value = manifestUrl,
                    onValueChange = { manifestUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Manifest URL", fontSize = 12.sp) },
                    placeholder = { Text("https://example.com/manifest.json", fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    colors = irisOutlinedTextFieldColors(),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CompactActionBtn("安装/更新", enabled = !state.sourcePackBusy && manifestUrl.isNotBlank(), primary = true, busy = state.sourcePackBusy) {
                        onInstallOrUpdate(manifestUrl.trim())
                    }
                    CompactActionBtn("检查更新", enabled = !state.sourcePackBusy && status?.installed == true, onClick = onCheckUpdate)
                    CompactActionBtn("卸载", enabled = !state.sourcePackBusy && status?.installed == true, tintColor = palette.err, onClick = onUninstall)
                }

                status?.hostVersionWarning?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.sp, color = palette.warn) }
                state.sourcePackMessage?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.sp, color = palette.tx2) }
                status?.lastError?.takeIf { it.isNotBlank() }?.let { Text("最近错误：$it", fontSize = 12.sp, color = palette.err) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanAccountAccordionRow(
    capability: FfiPanCapability,
    account: FfiPanAccountSummary?,
    verifyResult: FfiPanVerifyResult?,
    isBusy: Boolean,
    supportsQr: Boolean,
    showDivider: Boolean,
    onStartQrLogin: () -> Unit,
    onSave: (Map<String, String>) -> Unit,
    onVerify: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = IrisTheme.palette
    val fields = remember(capability.id, capability.fields) {
        capability.fields.ifEmpty { listOf(FfiPanFieldSchema("cookie", "Cookie", "password", true, "粘贴凭证", "")) }
    }
    val inputs = remember(capability.id) { mutableStateMapOf<String, String>() }
    val revealed = remember(capability.id) { mutableStateMapOf<String, Boolean>() }
    var expanded by rememberSaveable(capability.id) { mutableStateOf(false) }
    var manualExpanded by rememberSaveable(capability.id) { mutableStateOf(false) }
    val configured = account?.configured == true
    val hasInput = fields.any { !inputs[it.key].isNullOrBlank() }
    val showManualFields = !supportsQr || manualExpanded

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.CloudDone, null, Modifier.size(18.dp), tint = if (configured) palette.ok else palette.tx3)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(capability.name, style = IrisTypography.label, color = palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val hintText = when {
                    configured && !account?.maskedHint.isNullOrBlank() -> "已配置 · ${account?.maskedHint}"
                    configured -> "已配置本地凭证"
                    else -> "未配置"
                }
                Text(hintText, style = IrisTypography.micro, color = if (configured) palette.ok else palette.tx3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (isBusy) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent)
            } else {
                Text(
                    text = if (expanded) "收起" else if (configured) "管理" else "配置",
                    fontSize = 12.sp,
                    color = if (expanded) palette.tx3 else palette.accent,
                    fontWeight = FontWeight.Medium,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起 ${capability.name}" else "展开 ${capability.name}",
                tint = palette.tx3,
                modifier = Modifier.size(18.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (supportsQr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onStartQrLogin,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentTx),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("扫码登录", style = IrisTypography.micro.copy(fontWeight = FontWeight.SemiBold, color = palette.accentTx))
                        }
                        TextButton(onClick = { manualExpanded = !manualExpanded }) {
                            Text(if (manualExpanded) "收起手动输入" else "手动输入", fontSize = 12.sp, color = palette.tx2)
                        }
                    }
                }

                if (showManualFields) {
                    if (fields.size > 1) {
                        Text(
                            "以下方式二选一填写即可，无需全填（优先账号密码，风控再改填 Token/Cookie）",
                            fontSize = 11.sp,
                            color = palette.info,
                        )
                    }
                    fields.forEach { field ->
                        val isSecret = isSecretField(field)
                        val showPlain = revealed[field.key] == true
                        OutlinedTextField(
                            value = inputs[field.key].orEmpty(),
                            onValueChange = { inputs[field.key] = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (field.required) "${field.label} *" else field.label, fontSize = 12.sp) },
                            placeholder = field.placeholder.takeIf { it.isNotBlank() }?.let { { Text(it, fontSize = 12.sp) } },
                            supportingText = field.helpText.takeIf { it.isNotBlank() }?.let { { Text(it, fontSize = 11.sp, color = palette.tx3) } },
                            singleLine = true,
                            colors = irisOutlinedTextFieldColors(),
                            visualTransformation = if (isSecret && !showPlain) PasswordVisualTransformation() else VisualTransformation.None,
                            trailingIcon = if (isSecret) {
                                {
                                    IconButton(onClick = { revealed[field.key] = !showPlain }) {
                                        Icon(
                                            imageVector = if (showPlain) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            contentDescription = if (showPlain) "隐藏明文" else "显示明文",
                                            tint = palette.tx3,
                                        )
                                    }
                                }
                            } else null,
                        )
                    }
                }

                verifyResult?.let { VerifyResultRow(it) }

                if (showManualFields || configured) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showManualFields) {
                            CompactActionBtn("保存凭证", Icons.Rounded.Save, enabled = !isBusy && hasInput, primary = true) {
                                val payload = fields.associate { it.key to inputs[it.key].orEmpty().trim() }.filterValues { it.isNotEmpty() }
                                if (payload.isNotEmpty()) onSave(payload)
                            }
                        }
                        CompactActionBtn("验证状态", Icons.Rounded.VerifiedUser, enabled = !isBusy && configured, onClick = onVerify)
                        CompactActionBtn("删除凭证", Icons.Rounded.DeleteOutline, enabled = !isBusy && configured, tintColor = palette.err) {
                            inputs.clear()
                            onDelete()
                        }
                    }
                }
            }
        }
        if (showDivider) HorizontalDivider(color = palette.line)
    }
}

@Composable
private fun CompactActionBtn(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    primary: Boolean = false,
    busy: Boolean = false,
    tintColor: Color? = null,
    onClick: () -> Unit,
) {
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        val fg = tintColor ?: LocalContentColor.current
        if (busy) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = fg)
        } else if (icon != null) {
            Icon(icon, null, Modifier.size(14.dp), tint = fg)
        }
        Text(label, style = IrisTypography.micro.copy(fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal, color = fg))
    }
    if (primary) {
        MobilePrimaryButton(
            onClick = onClick,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            content = content,
        )
    } else {
        IrisCinemaButton(
            onClick = onClick,
            enabled = enabled,
            variant = IrisCinemaButtonVariant.SurfaceGlass,
            tvFocusRing = false,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            content = content,
        )
    }
}

@Composable
private fun VerifyResultRow(result: FfiPanVerifyResult) {
    val palette = IrisTheme.palette
    val summary = IrisFormatUtils.formatPanVerifySummary(result)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = palette.bgSunk,
        border = BorderStroke(1.dp, (if (result.valid) palette.ok else palette.err).copy(alpha = 0.4f)),
    ) {
        Text(summary, fontSize = 12.sp, color = if (result.valid) palette.ok else palette.err, modifier = Modifier.padding(10.dp, 8.dp))
    }
}

private fun isSecretField(field: FfiPanFieldSchema): Boolean {
    val type = field.fieldType.lowercase(Locale.ROOT)
    val key = field.key.lowercase(Locale.ROOT)
    return type in setOf("password", "secret", "cookie", "token") ||
        "cookie" in key || "token" in key || "secret" in key || "password" in key
}

private fun defaultPanField(
    key: String,
    label: String,
    placeholder: String,
    required: Boolean = true,
    fieldType: String = "password",
    helpText: String = "仅加密保存于本地安全配置，不在日志或界面明文外泄",
) = FfiPanFieldSchema(
    key = key,
    label = label,
    fieldType = fieldType,
    required = required,
    placeholder = placeholder,
    helpText = helpText,
)

private fun defaultPanCap(
    id: String,
    name: String,
    fields: List<FfiPanFieldSchema>,
) = FfiPanCapability(
    id = id,
    name = name,
    fields = fields,
    supportsCleanup = false,
)

private fun defaultPanCapabilities(): List<FfiPanCapability> = listOf(
    defaultPanCap("quark", "夸克网盘", listOf(defaultPanField("cookie", "Cookie", "粘贴夸克网盘 Cookie"))),
    defaultPanCap("uc", "UC 网盘", listOf(defaultPanField("cookie", "Cookie", "粘贴 UC 网盘 Cookie"))),
    defaultPanCap("aliyun", "阿里云盘", listOf(defaultPanField("refresh_token", "Refresh Token", "粘贴阿里云盘 refresh_token", helpText = "支持扫码自动获取，或粘贴阿里云盘 Web refresh_token"))),
    defaultPanCap("baidu", "百度网盘", listOf(defaultPanField("cookie", "Cookie", "粘贴包含 BDUSS 与 STOKEN 的百度网盘 Cookie", helpText = "支持扫码自动获取，或粘贴包含 BDUSS 与 STOKEN 的百度网盘 Cookie"))),
    defaultPanCap("p115", "115 网盘", listOf(defaultPanField("cookie", "Cookie", "粘贴包含 UID/CID/SEID 的 115 Cookie", helpText = "支持扫码自动获取，或粘贴包含 UID/CID/SEID 的 115 Cookie"))),
    defaultPanCap("p189", "天翼云盘", listOf(defaultPanField("cookie", "Cookie", "粘贴 cloud.189.cn Cookie", required = false, helpText = "支持扫码登录（推荐）；公开分享免登直链，也可手动粘贴 cloud.189.cn Cookie"))),
    defaultPanCap(
        "p123",
        "123 云盘",
        listOf(
            defaultPanField("passport", "手机号 / 邮箱", "输入 123 云盘手机号或邮箱", required = false, fieldType = "text", helpText = "公开分享免登直链；填写手机号或邮箱与密码可自动登录换取令牌"),
            defaultPanField("password", "密码", "输入 123 云盘密码", required = false, helpText = ""),
            defaultPanField("token", "Access Token", "可选：手动粘贴 Bearer Token", required = false, helpText = "可选备用：直接粘贴网页端 Authorization Bearer Token"),
        ),
    ),
    defaultPanCap(
        "p139",
        "移动云盘",
        listOf(
            defaultPanField("authorization", "Authorization", "粘贴 yun.139.com Authorization", required = false, helpText = "公开外链免登直取；私密分享粘贴 yun.139.com 请求头 Authorization（可省略 Basic 前缀）"),
            defaultPanField("cookie", "Cookie", "可选备用凭证", required = false, helpText = "可选备用凭证"),
        ),
    ),
    defaultPanCap(
        "xunlei",
        "迅雷云盘",
        listOf(
            defaultPanField("username", "账号 / 手机号", "输入迅雷账号或手机号", required = false, fieldType = "text", helpText = "推荐填写迅雷账号或手机号与密码自动登录"),
            defaultPanField("password", "密码", "输入迅雷登录密码", required = false, helpText = ""),
            defaultPanField("refresh_token", "Refresh Token", "可选：触发风控验证时改用 refresh_token", required = false, helpText = "可选，触发风控验证时改用 refresh_token"),
            defaultPanField("cookie", "Cookie", "可选备用凭证", required = false, helpText = "可选备用凭证"),
        ),
    ),
)
