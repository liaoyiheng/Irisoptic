package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState

@Composable
fun TvSourceDrawer(
    state: IrisUiState,
    lanPushUrl: String,
    onSwitchConfig: (String) -> Unit,
    onSelectSite: (String) -> Unit,
    onImportConfig: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var importText by remember { mutableStateOf("") }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgSunk.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(20.dp)
                .width(480.dp)
                .fillMaxHeight()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(20.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.line2),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "源管理与配置导入",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Medium,
                            color = palette.tx,
                        )
                        Text(
                            text = "导入远程配置 URL / JSON、切换配置与点播子站",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.tx2,
                        )
                    }
                    TvFocusButton(
                        text = "关闭",
                        icon = Icons.Rounded.Close,
                        onClick = onDismiss,
                    )
                }

                // Import Config URL / JSON
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.bgSunk,
                    border = BorderStroke(1.dp, palette.line),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "导入配置地址或 JSON",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.tx,
                        )
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("https://... 或粘贴 JSON") },
                            minLines = 1,
                            maxLines = 3,
                        )
                        state.configImportError?.let { err ->
                            Text(text = err, style = MaterialTheme.typography.bodySmall, color = palette.err)
                        }
                        TvFocusButton(
                            text = if (state.isImportingConfig) "导入中…" else "导入并启用",
                            primary = true,
                            enabled = !state.isImportingConfig && importText.isNotBlank(),
                            onClick = { onImportConfig(importText) },
                        )
                    }
                }

                // Config list
                Text(
                    text = "已导入配置 (${state.configs.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.tx3,
                )
                if (state.configs.isEmpty()) {
                    TvNoticeBox("暂无已导入配置，请在上方输入配置 URL 或通过局域网推送。")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.configs.forEach { cfg ->
                            TvFocusRow(
                                selected = cfg.active,
                                onClick = { if (!cfg.active) onSwitchConfig(cfg.id) },
                            ) { _ ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = cfg.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.tx,
                                        )
                                        Text(
                                            text = cfg.sourceUrl,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.tx2,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = if (cfg.active) "当前" else "切换",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (cfg.active) palette.accent else palette.tx3,
                                    )
                                }
                            }
                        }
                    }
                }

                // Sites list
                Text(
                    text = "当前配置站点 (${state.activeSites.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.tx3,
                )
                if (state.activeSites.isEmpty()) {
                    TvNoticeBox("当前配置下暂无点播站点。")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.activeSites.forEach { site ->
                            val selected = site.key == state.selectedSite?.key
                            TvFocusRow(
                                selected = selected,
                                onClick = {
                                    if (site.enabled) {
                                        onSelectSite(site.key)
                                        onDismiss()
                                    }
                                },
                            ) { _ ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(if (site.enabled) palette.ok else palette.tx3),
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = site.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Medium,
                                                color = if (site.enabled) palette.tx else palette.tx3,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${site.protocol.name} · 搜${if (site.searchable) "✓" else "—"} 筛${if (site.filterable) "✓" else "—"}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = palette.tx2,
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (selected) "当前" else if (site.enabled) "启用" else "禁用",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) palette.accent else palette.tx3,
                                    )
                                }
                            }
                        }
                    }
                }

                // LAN Push QR Hint
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.bgSunk,
                    border = BorderStroke(1.dp, palette.line),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("手机扫码推送配置", style = MaterialTheme.typography.labelLarge, color = palette.tx)
                            Text(lanPushUrl, style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                        }
                    }
                }
            }
        }
    }
}
