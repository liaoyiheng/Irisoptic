package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileSourceSheet(
    state: IrisUiState,
    onSelectSite: (String) -> Unit,
    onToggleSiteEnabled: (String, Boolean) -> Unit,
    onSwitchConfig: (String) -> Unit,
    onPreviewConfig: (String) -> Unit,
    onImportConfig: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = IrisTheme.palette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) } // 0=切站点, 1=配置列表
    var showImportBox by remember { mutableStateOf(state.configs.isEmpty()) }
    var importText by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.bgElev,
        contentColor = palette.tx,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.fill3),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "来源与多仓",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                MobileChipButton(
                    label = if (showImportBox) "收起导入" else "+ 导入配置",
                    selected = showImportBox,
                    onClick = { showImportBox = !showImportBox },
                )
            }

            if (showImportBox) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.bgSunk,
                    border = BorderStroke(1.dp, palette.line2),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "导入远程配置 URL 或粘贴 JSON 配置文本",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.tx,
                        )
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("输入 https://... 或粘贴配置 JSON", fontSize = 12.sp) },
                            minLines = 1,
                            maxLines = 4,
                        )
                        state.configCandidatePreview?.let { candidate ->
                            Text(
                                text = "预览成功：${candidate.sites.size} 个站点 · ${candidate.parses.size} 个解析器 · ${candidate.lives.size} 个直播源",
                                fontSize = 12.sp,
                                color = palette.ok,
                            )
                        }
                        state.configImportError?.let { err ->
                            Text(
                                text = err,
                                fontSize = 12.sp,
                                color = palette.err,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MobileChipButton(
                                label = "解析预览",
                                selected = false,
                                onClick = { onPreviewConfig(importText) },
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Button(
                                onClick = { onImportConfig(importText) },
                                enabled = !state.isImportingConfig && importText.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.priBg,
                                    contentColor = palette.priTx,
                                ),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                if (state.isImportingConfig) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = palette.priTx,
                                    )
                                } else {
                                    Text("导入并启用", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }

            MobileSegmentedControl(
                options = listOf("站点 (${state.activeSites.size})", "配置 (${state.configs.size})"),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
            )

            when (selectedTab) {
                0 -> {
                    if (state.activeSites.isEmpty()) {
                        EmptyStateCard(
                            title = "暂无点播站点",
                            subtitle = "请先在上方导入远程配置 URL 或粘贴本地 JSON 配置。",
                        )
                    } else {
                        MobileGroupCard {
                            state.activeSites.forEachIndexed { idx, site ->
                                val isCurrent = site.key == state.selectedSite?.key
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = site.enabled) {
                                                onSelectSite(site.key)
                                                onDismiss()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = site.name,
                                                    fontSize = 14.sp,
                                                    fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                                                    color = if (site.enabled) palette.tx else palette.tx3,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (isCurrent) {
                                                    Text(
                                                        text = "· 当前",
                                                        fontSize = 12.sp,
                                                        color = palette.ok,
                                                        fontWeight = FontWeight.Medium,
                                                    )
                                                }
                                            }
                                            val caps = buildString {
                                                append(site.protocol.name)
                                                append(" · 搜").append(if (site.searchable) "✓" else "—")
                                                append(" 筛").append(if (site.filterable) "✓" else "—")
                                                append(" 换").append(if (site.changeable) "✓" else "—")
                                            }
                                            Text(
                                                text = caps,
                                                fontSize = 11.sp,
                                                color = palette.tx2,
                                            )
                                        }
                                        Switch(
                                            checked = site.enabled,
                                            onCheckedChange = { onToggleSiteEnabled(site.key, it) },
                                        )
                                    }
                                    if (idx < state.activeSites.lastIndex) {
                                        HorizontalDivider(thickness = 1.dp, color = palette.line)
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    if (state.configs.isEmpty()) {
                        EmptyStateCard(
                            title = "尚未导入配置",
                            subtitle = "点击上方「+ 导入配置」添加多仓或单仓配置。",
                        )
                    } else {
                        MobileGroupCard {
                            state.configs.forEachIndexed { idx, cfg ->
                                MobileGroupRow(
                                    title = cfg.name,
                                    subtitle = cfg.sourceUrl,
                                    valueText = if (cfg.active) "当前" else "切换",
                                    showDivider = idx < state.configs.lastIndex,
                                    onClick = {
                                        if (!cfg.active) {
                                            onSwitchConfig(cfg.id)
                                        }
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
