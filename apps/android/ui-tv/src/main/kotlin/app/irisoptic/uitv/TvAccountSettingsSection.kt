package app.irisoptic.uitv

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTracking
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.overlayFade
import app.irisoptic.designsystem.rememberReducedMotion
import app.irisoptic.designsystem.sheetEnter
import app.irisoptic.designsystem.sheetExit
import app.irisoptic.featurestate.IrisMountEntry

@Composable
internal fun TvAccountSettingsSection(
    mounts: List<IrisMountEntry>,
    onAddMount: (IrisMountEntry) -> Unit,
    onRemoveMount: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var showAddDialog by remember { mutableStateOf(false) }
    var validationMap by remember { mutableStateOf<Map<String, Pair<Boolean, String>>>(emptyMap()) }

    TvSettingsGroupCard(title = "挂载与服务凭据", modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("已配置 ${mounts.size} 个 AList / WebDAV 服务", style = MaterialTheme.typography.bodyMedium, color = palette.tx)
                Text("凭据仅保存在本地核心配置中，支持启停、地址校验与移除。", style = MaterialTheme.typography.bodySmall, color = palette.tx3)
            }
            TvFocusButton("添加挂载", { showAddDialog = true }, icon = Icons.Rounded.Add, primary = true)
        }

        if (mounts.isEmpty()) {
            TvNoticeBox("暂无已配置的 AList 或 WebDAV 挂载，点击「添加挂载」绑定个人网盘或 NAS。")
        } else {
            mounts.forEach { mount ->
                HorizontalDivider(color = palette.line)
                TvMountCredentialRow(
                    mount = mount,
                    validation = validationMap[mount.id],
                    onToggleEnabled = { onAddMount(mount.copy(enabled = !mount.enabled)) },
                    onValidate = {
                        validationMap = validationMap + (mount.id to validateMountEntry(mount))
                    },
                    onRemove = { onRemoveMount(mount.id) },
                )
            }
        }
    }

    if (showAddDialog) {
        TvAddMountModal(
            onDismiss = { showAddDialog = false },
            onConfirm = { entry ->
                onAddMount(entry)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun TvMountCredentialRow(
    mount: IrisMountEntry,
    validation: Pair<Boolean, String>?,
    onToggleEnabled: () -> Unit,
    onValidate: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = IrisTheme.palette
    val statusColor = when {
        validation != null && !validation.first -> palette.err
        !mount.enabled -> palette.tx3
        else -> palette.ok
    }
    val statusLabel = when {
        validation != null && !validation.first -> "配置异常"
        !mount.enabled -> "已停用"
        else -> "已启用"
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "${mount.name.ifBlank { mount.url }} · ${mount.protocol.uppercase()}",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.tx,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val authInfo = if (mount.username.isNotBlank()) "账号：${mount.username}" else "匿名 / 令牌访问"
                Text(
                    text = "${mount.url} · $authInfo",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.tx3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = CircleShape,
                color = statusColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.32f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).background(statusColor, CircleShape))
                    Text(statusLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = statusColor)
                }
            }
        }

        validation?.let { (valid, message) ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (valid) palette.ok else palette.err,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvFocusButton(if (mount.enabled) "停用" else "启用", onToggleEnabled)
            TvFocusButton("校验配置", onValidate)
            TvFocusButton("移除", onRemove, icon = Icons.Rounded.DeleteOutline)
        }
    }
}

private fun validateMountEntry(mount: IrisMountEntry): Pair<Boolean, String> {
    val uri = runCatching { Uri.parse(mount.url.trim()) }.getOrNull()
    val scheme = uri?.scheme?.lowercase().orEmpty()
    val host = uri?.host.orEmpty()
    val validScheme = scheme in setOf("http", "https", "webdav", "dav", "smb")
    return if (validScheme && host.isNotBlank()) {
        true to "地址格式有效（$scheme://$host）"
    } else {
        false to "地址无效，请确认包含 http://、https:// 或 webdav:// 及主机名"
    }
}

@Composable
internal fun TvAddMountModal(
    onDismiss: () -> Unit,
    onConfirm: (IrisMountEntry) -> Unit,
) {
    val palette = IrisTheme.palette
    var name by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf("webdav") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    TvAnimatedModal(sheetEnter(), sheetExit(), onClosed = onDismiss) { close ->
        val cancelFocus = remember { FocusRequester() }
        Column(
            Modifier.fillMaxWidth(.52f).irisGlass(IrisGlassVariant.Sheet, RoundedCornerShape(28.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "添加 NAS / 网盘挂载",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = IrisTracking.heading,
                color = palette.tx,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusChip("WebDAV", protocol == "webdav", onClick = { protocol = "webdav" })
                TvFocusChip("AList", protocol == "alist", onClick = { protocol = "alist" })
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称") },
                placeholder = { Text("例如：客厅 NAS") },
                singleLine = true,
                colors = tvOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("服务器地址") },
                placeholder = { Text("https://nas.local:5244/dav") },
                singleLine = true,
                colors = tvOutlinedTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("用户名（可选）") },
                    singleLine = true,
                    colors = tvOutlinedTextFieldColors(),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码或令牌（可选）") },
                    singleLine = true,
                    colors = tvOutlinedTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TvFocusButton("取消", close, Modifier.focusRequester(cancelFocus))
                Spacer(Modifier.size(12.dp))
                TvFocusButton(
                    text = "保存挂载",
                    primary = true,
                    enabled = url.isNotBlank(),
                    onClick = {
                        onConfirm(
                            IrisMountEntry(
                                id = "",
                                name = name.trim().ifEmpty { url.trim() },
                                protocol = protocol,
                                url = url.trim(),
                                username = username.trim(),
                                password = password,
                                enabled = true,
                            ),
                        )
                    },
                )
            }
        }
        LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun TvAnimatedModal(
    enter: EnterTransition,
    exit: ExitTransition,
    onClosed: () -> Unit,
    alignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.(close: () -> Unit) -> Unit,
) {
    val reduced = rememberReducedMotion()
    val visibility = remember { MutableTransitionState(reduced).apply { targetState = true } }
    val close: () -> Unit = { visibility.targetState = false }
    val (fadeIn, fadeOut) = overlayFade()
    LaunchedEffect(visibility.isIdle, visibility.targetState) {
        if (visibility.isIdle && !visibility.targetState) onClosed()
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        AnimatedVisibility(visibility, enter = EnterTransition.None, exit = ExitTransition.None) {
            Box(Modifier.fillMaxSize()) {
                val scrimInteractions = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .fillMaxSize()
                        .animateEnterExit(fadeIn, fadeOut)
                        .background(Color.Black.copy(alpha = .45f))
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = scrimInteractions, indication = null, onClick = close),
                )
                // Consume taps on blank panel space so they do not dismiss the overlay.
                val panelInteractions = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .align(alignment)
                        .animateEnterExit(enter, exit)
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = panelInteractions, indication = null, onClick = {})
                        .focusGroup(),
                ) { content(close) }
            }
        }
    }
}
