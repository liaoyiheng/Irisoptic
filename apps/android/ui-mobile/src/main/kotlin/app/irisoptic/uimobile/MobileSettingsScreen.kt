package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisPlaceholderCard
import app.irisoptic.designsystem.IrisStatusCard
import app.irisoptic.designsystem.IrisStatusRow
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState

@Composable
fun MobileSettingsScreen(
    state: IrisUiState,
    prefs: MobilePlaybackPrefs,
    onUpdatePrefs: (MobilePlaybackPrefs) -> Unit,
    onSetHomeRecommendMode: (String) -> Unit,
    onOpenSourceSheet: () -> Unit,
    onRefreshCore: () -> Unit,
    onRunDemoResolve: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    val recommendModes = listOf(
        IrisUiState.HOME_MODE_DOUBAN to "豆瓣默认",
        IrisUiState.HOME_MODE_SITE to "当前站点",
        IrisUiState.HOME_MODE_OFF to "关闭",
    )
    val selectedModeIdx = recommendModes.indexOfFirst { it.first == state.homeRecommendMode }
        .coerceAtLeast(0)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Home recommendation source setting (Rust SQLite backed)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MobileGroupCaption(text = "首页推荐来源")
            MobileGroupCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "选择首页默认展示的推荐流来源（持久化至 Rust 核心设置）",
                        fontSize = 12.sp,
                        color = palette.tx2,
                    )
                    MobileSegmentedControl(
                        options = recommendModes.map { it.second },
                        selectedIndex = selectedModeIdx,
                        onSelect = { idx -> onSetHomeRecommendMode(recommendModes[idx].first) },
                    )
                }
            }
        }

        // Source & Config management
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MobileGroupCaption(text = "来源与多仓管理")
            MobileGroupCard {
                MobileGroupRow(
                    title = "管理多仓配置与点播站点",
                    subtitle = state.activeConfig?.let { "当前配置：${it.name} · ${state.activeSites.size} 个站点" }
                        ?: "尚未导入点播配置，点击导入远程 URL 或 JSON",
                    valueText = "管理 ›",
                    showDivider = false,
                    onClick = onOpenSourceSheet,
                )
            }
        }

        // Account & Auth section
        AccountSettingsSection()

        // Playback preferences
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MobileGroupCaption(text = "播放偏好")
            MobileGroupCard {
                MobileGroupRow(
                    title = "默认播放内核",
                    subtitle = "点击切换 ExoPlayer + FFmpeg 与 libmpv",
                    valueText = prefs.engineName,
                    onClick = {
                        val next = if (prefs.engineName == "ExoPlayer + FFmpeg") "libmpv" else "ExoPlayer + FFmpeg"
                        onUpdatePrefs(prefs.copy(engineName = next))
                        onShowMessage("默认内核已切换为：$next")
                    },
                )
                MobileGroupRow(
                    title = "软件解码优先",
                    subtitle = "应对 10bit HEVC / 特殊封装时自动启用 FFmpeg 软解",
                    trailing = {
                        Switch(
                            checked = prefs.softDecodePreferred,
                            onCheckedChange = { onUpdatePrefs(prefs.copy(softDecodePreferred = it)) },
                        )
                    },
                )
                MobileGroupRow(
                    title = "默认开启弹幕叠加",
                    subtitle = "AkDanmaku 弹幕层默认处于开启状态",
                    trailing = {
                        Switch(
                            checked = prefs.danmakuEnabled,
                            onCheckedChange = { onUpdatePrefs(prefs.copy(danmakuEnabled = it)) },
                        )
                    },
                )
                MobileGroupRow(
                    title = "自动跳过片头片尾",
                    subtitle = "记住同剧集片头/片尾标记并自动跳转",
                    trailing = {
                        Switch(
                            checked = prefs.skipIntroOutro,
                            onCheckedChange = { onUpdatePrefs(prefs.copy(skipIntroOutro = it)) },
                        )
                    },
                )
                MobileGroupRow(
                    title = "返回桌面自动画中画 (PiP)",
                    subtitle = "播放中切后台自动进入悬浮小窗",
                    showDivider = false,
                    trailing = {
                        Switch(
                            checked = prefs.autoEnterPip,
                            onCheckedChange = { onUpdatePrefs(prefs.copy(autoEnterPip = it)) },
                        )
                    },
                )
            }
        }

        // Rust Core status & FFI verification
        IrisStatusCard(title = "Rust 核心与连接状态") {
            IrisStatusRow(
                label = "连接状态",
                value = if (state.coreReady) "已连接" else "未就绪",
            )
            IrisStatusRow(label = "核心版本", value = state.coreVersion)
            IrisStatusRow(label = "Ping 响应", value = state.pingStatus)
            IrisStatusRow(label = "首页推荐模式", value = state.homeRecommendMode)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onRefreshCore,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, palette.line2),
                ) {
                    Text("刷新状态", fontSize = 13.sp, color = palette.tx)
                }
                Button(
                    onClick = onRunDemoResolve,
                    enabled = !state.isResolvingDemo,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.priBg,
                        contentColor = palette.priTx,
                    ),
                ) {
                    if (state.isResolvingDemo) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.priTx,
                        )
                    } else {
                        Text("验证 demoResolvePlay", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        state.demoPlayResult?.let { result ->
            IrisStatusCard(title = "demoResolvePlay 结果") {
                IrisStatusRow(label = "地址", value = result.url)
                IrisStatusRow(label = "分集 / 线路", value = "${result.episodeKey} / ${result.lineKey}")
                IrisStatusRow(label = "格式提示", value = result.formatHint ?: "自动")
                IrisStatusRow(label = "请求代数", value = result.requestGeneration.toString())
            }
        }

        state.lastError?.let { error ->
            IrisPlaceholderCard(
                badge = "ERROR",
                title = "核心调用异常",
                description = error,
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = palette.bgSunk,
            border = BorderStroke(1.dp, palette.line),
        ) {
            Text(
                text = "Irisoptic Android · Cinema Atelier Matte · Rust Core + Media3 ExoPlayer / libmpv",
                fontSize = 11.sp,
                color = palette.tx3,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}
