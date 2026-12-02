package app.irisoptic.uimobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.featurestate.IrisMountEntry
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface MountProbeState {
    data object Checking : MountProbeState
    data class Reachable(val statusCode: Int, val latencyMs: Long) : MountProbeState
    data class Unreachable(val reason: String) : MountProbeState
}

@Composable
fun AccountSettingsSection(
    mounts: List<IrisMountEntry>,
    onAddMount: (IrisMountEntry) -> Unit,
    onRemoveMount: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val scope = rememberCoroutineScope()
    val probeStates = remember { mutableStateMapOf<String, MountProbeState>() }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileGroupCaption(
                text = "安全凭据与 AList / WebDAV 账号",
                trailing = "${mounts.size} 个",
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp), tint = palette.accent)
                Text("添加", fontSize = 12.sp, color = palette.accent)
            }
        }
        MobileGroupCard {
            if (mounts.isEmpty()) {
                MobileGroupRow(
                    title = "尚未配置 AList / WebDAV 账号",
                    subtitle = "凭据仅存于本地安全配置，不在界面明文展示密码或 Token。",
                    showDivider = false,
                    onClick = { showAddDialog = true },
                    valueText = "添加 ›",
                    leading = { Icon(Icons.Rounded.Security, null, Modifier.size(18.dp), tint = palette.tx3) },
                )
            } else {
                mounts.forEachIndexed { index, entry ->
                    MountCredentialRow(
                        entry = entry,
                        probeState = probeStates[entry.id],
                        showDivider = index < mounts.lastIndex,
                        onCheckConnectivity = {
                            if (probeStates[entry.id] is MountProbeState.Checking) return@MountCredentialRow
                            probeStates[entry.id] = MountProbeState.Checking
                            scope.launch {
                                probeStates[entry.id] = probeMountConnectivity(entry.url)
                            }
                        },
                        onRemove = {
                            probeStates.remove(entry.id)
                            onRemoveMount(entry.id)
                        },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddMountDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { entry ->
                onAddMount(entry)
                showAddDialog = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MountCredentialRow(
    entry: IrisMountEntry,
    probeState: MountProbeState?,
    showDivider: Boolean,
    onCheckConnectivity: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = IrisTheme.palette
    var expanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    val protocolLabel = entry.protocol.uppercase()
    val authSummary = buildList {
        add(protocolLabel)
        if (entry.username.isNotBlank()) add(entry.username)
        add(if (entry.password.isNotBlank()) "密钥已保护" else "匿名访问")
    }.joinToString(" · ")

    val (statusLabel, statusColor) = when (probeState) {
        is MountProbeState.Checking -> "检测中…" to palette.info
        is MountProbeState.Reachable -> "连通 ${probeState.latencyMs}ms" to palette.ok
        is MountProbeState.Unreachable -> "不可达" to palette.err
        null -> (if (entry.enabled) "已配置" else "已停用") to if (entry.enabled) palette.ok else palette.tx3
    }

    MobileGroupRow(
        title = entry.name.ifBlank { entry.url },
        subtitle = authSummary,
        onClick = { expanded = !expanded },
        showDivider = false,
        leading = { Icon(Icons.Rounded.Dns, null, Modifier.size(18.dp), tint = palette.accent) },
        trailing = {
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = statusColor,
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = palette.tx3,
                modifier = Modifier.size(18.dp),
            )
        },
    )
    if (expanded) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "服务地址：${entry.url}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.tx2,
            )
            if (probeState is MountProbeState.Reachable) {
                Text(
                    text = "最近检测：HTTP ${probeState.statusCode} · ${probeState.latencyMs} ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.ok,
                )
            } else if (probeState is MountProbeState.Unreachable) {
                Text(
                    text = "连通性异常：${probeState.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.err,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IrisCinemaButton(
                    onClick = onCheckConnectivity,
                    enabled = probeState !is MountProbeState.Checking,
                    variant = IrisCinemaButtonVariant.SurfaceGlass,
                    tvFocusRing = false,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(if (probeState is MountProbeState.Checking) "检测中…" else "检测连通性", style = IrisTypography.caption)
                }
                TextButton(onClick = onRemove) {
                    Text("移除账号", color = palette.err, fontSize = 13.sp)
                }
            }
        }
    }
    if (showDivider) HorizontalDivider(color = palette.line)
}

@Composable
internal fun AddMountDialog(
    onDismiss: () -> Unit,
    onConfirm: (IrisMountEntry) -> Unit,
) {
    val palette = IrisTheme.palette
    val fieldColors = irisOutlinedTextFieldColors()
    val protocols = listOf("alist" to "AList", "webdav" to "WebDAV")
    var protocolIdx by rememberSaveable { mutableStateOf(0) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.sheetBg,
        titleContentColor = palette.tx,
        textContentColor = palette.tx2,
        title = { Text("添加 AList / WebDAV 挂载", style = IrisTypography.sectionTitle, color = palette.tx) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MobileSegmentedControl(
                    options = protocols.map { it.second },
                    selectedIndex = protocolIdx,
                    onSelect = { protocolIdx = it },
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    placeholder = { Text("例如：家庭 NAS 影音库") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://nas.local:5244") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("用户名（可选）") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码 / Token（可选）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            MobilePrimaryButton(
                onClick = {
                    val cleanUrl = url.trim()
                    onConfirm(
                        IrisMountEntry(
                            id = "",
                            name = name.trim().ifEmpty { cleanUrl },
                            protocol = protocols[protocolIdx].first,
                            url = cleanUrl,
                            username = username.trim(),
                            password = password,
                            enabled = true,
                        ),
                    )
                },
                enabled = url.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text("保存", style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold, color = palette.priTx))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = palette.tx2) }
        },
    )
}

private suspend fun probeMountConnectivity(rawUrl: String): MountProbeState = withContext(Dispatchers.IO) {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
        return@withContext MountProbeState.Unreachable("仅支持 HTTP/HTTPS 地址检测")
    }
    val startedNs = System.nanoTime()
    var connection: HttpURLConnection? = null
    try {
        connection = (URL(trimmed).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 4_000
            instanceFollowRedirects = true
            requestMethod = "HEAD"
            setRequestProperty("User-Agent", "Irisoptic/1.0")
        }
        val code = connection.responseCode
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        if (code in 100..499) {
            MountProbeState.Reachable(statusCode = code, latencyMs = elapsedMs)
        } else {
            MountProbeState.Unreachable("HTTP $code")
        }
    } catch (e: Exception) {
        MountProbeState.Unreachable(e.message?.take(60) ?: e.javaClass.simpleName)
    } finally {
        connection?.disconnect()
    }
}
