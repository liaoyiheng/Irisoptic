package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisStatusCard
import app.irisoptic.designsystem.IrisStatusRow
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.featurestate.IrisUiState

private val ENGINE_OPTIONS = listOf("ExoPlayer (默认)", "libmpv (高兼容)")
private val DECODE_OPTIONS = listOf("硬件解码优先", "强制软解 (FFmpeg)")

@Composable
fun TvSettingsScreen(
    state: IrisUiState,
    lanRemoteUrl: String,
    onSetHomeRecommendMode: (String) -> Unit,
    onRefreshCore: () -> Unit,
    onRunDemoResolve: () -> Unit,
    onOpenTestPlayer: () -> Unit,
    onOpenSourceDrawer: () -> Unit,
    modifier: Modifier = Modifier,
    onSetDanmakuEnabled: (Boolean) -> Unit = {},
) {
    val palette = IrisTheme.palette
    var engineIdx by rememberSaveable { mutableIntStateOf(0) }
    var decodeIdx by rememberSaveable { mutableIntStateOf(0) }
    var skipIntroOutro by rememberSaveable { mutableStateOf(true) }
    val recommendModes = listOf(
        IrisUiState.HOME_MODE_DOUBAN to "豆瓣默认",
        IrisUiState.HOME_MODE_SITE to "当前站点推荐",
        IrisUiState.HOME_MODE_OFF to "关闭",
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "系统设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                    color = palette.tx,
                )
                Text(
                    text = "首页推荐来源、账号授权、播放内核偏好与 Rust 核心状态",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.tx2,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusButton(
                    text = "源管理抽屉",
                    icon = Icons.Rounded.Tune,
                    onClick = onOpenSourceDrawer,
                )
                TvFocusButton(
                    text = "播放器调试",
                    icon = Icons.Rounded.PlayCircleOutline,
                    onClick = onOpenTestPlayer,
                )
            }
        }

        // 0. Home Recommendation Source (Rust SQLite persisted)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TvSectionTitleRow(
                title = "首页推荐来源",
                trailingHint = "方向键选择 · 立即生效并持久保存",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                recommendModes.forEach { (modeKey, label) ->
                    TvFocusChip(
                        text = label,
                        selected = state.homeRecommendMode == modeKey,
                        onClick = { onSetHomeRecommendMode(modeKey) },
                    )
                }
            }
        }

        // 1. Playback engine & decode preferences
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TvSectionTitleRow(
                title = "播放内核与解码偏好",
                trailingHint = "遥控器确认键循环切换",
            )
            TvFocusRow(
                selected = false,
                onClick = { engineIdx = (engineIdx + 1) % ENGINE_OPTIONS.size },
            ) { focused ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("默认播放内核", style = MaterialTheme.typography.titleSmall, color = palette.tx)
                        Text("ExoPlayer 适配 HLS/DASH，libmpv 适配 ASS 字幕与特殊封装", style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                    }
                    Text(
                        text = ENGINE_OPTIONS[engineIdx],
                        style = MaterialTheme.typography.labelLarge,
                        color = if (focused) palette.accent else palette.tx,
                    )
                }
            }

            TvFocusRow(
                selected = false,
                onClick = { decodeIdx = (decodeIdx + 1) % DECODE_OPTIONS.size },
            ) { focused ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("视频解码方式", style = MaterialTheme.typography.titleSmall, color = palette.tx)
                        Text("硬解失败时自动回退至 FFmpeg 软解", style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                    }
                    Text(
                        text = DECODE_OPTIONS[decodeIdx],
                        style = MaterialTheme.typography.labelLarge,
                        color = if (focused) palette.accent else palette.tx,
                    )
                }
            }

            TvFocusRow(
                selected = state.danmakuEnabled,
                onClick = { onSetDanmakuEnabled(!state.danmakuEnabled) },
            ) { focused ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("弹幕叠加（AkDanmaku）", style = MaterialTheme.typography.titleSmall, color = palette.tx)
                        Text("进入剧集播放时默认拉取直连弹幕并开启大屏轨道", style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                    }
                    Text(
                        text = if (state.danmakuEnabled) "已开启" else "已关闭",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (focused || state.danmakuEnabled) palette.accent else palette.tx3,
                    )
                }
            }

            TvFocusRow(
                selected = skipIntroOutro,
                onClick = { skipIntroOutro = !skipIntroOutro },
            ) { focused ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("自动跳过片头片尾", style = MaterialTheme.typography.titleSmall, color = palette.tx)
                        Text("按剧集标记自动衔接正片，无痕模式下不记录偏置", style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                    }
                    Text(
                        text = if (skipIntroOutro) "已开启" else "已关闭",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (focused || skipIntroOutro) palette.accent else palette.tx3,
                    )
                }
            }
        }

        // 2. LAN Remote Control Address
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.bgElev,
            border = BorderStroke(1.dp, palette.accentLine),
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvQrVisualBox(seed = 88, size = 96.dp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Router,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "局域网遥控与配置推送地址",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = palette.tx,
                        )
                    }
                    Text(
                        text = lanRemoteUrl,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.accent,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "同一 Wi-Fi 下通过手机浏览器或 Irisoptic 手机端访问，支持推送多仓源、搜索片名与遥控选集。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.tx2,
                    )
                }
            }
        }

        // 3. Reused TvAccountSettingsSection
        TvAccountSettingsSection()

        // 4. Rust Core Version & Diagnostics
        IrisStatusCard(title = "Rust 核心状态") {
            IrisStatusRow(label = "连接状态", value = if (state.coreReady) "已连接" else "未就绪")
            IrisStatusRow(label = "Rust 核心版本", value = state.coreVersion)
            IrisStatusRow(label = "Ping 响应", value = state.pingStatus)
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvFocusButton(
                    text = "刷新状态",
                    icon = Icons.Rounded.Refresh,
                    onClick = onRefreshCore,
                )
                TvFocusButton(
                    text = if (state.isResolvingDemo) "解析中..." else "验证 demoResolvePlay",
                    primary = true,
                    enabled = !state.isResolvingDemo,
                    onClick = onRunDemoResolve,
                )
            }
        }

        state.demoPlayResult?.let { result ->
            IrisStatusCard(title = "demoResolvePlay 解析结果") {
                IrisStatusRow(label = "地址", value = result.url)
                IrisStatusRow(label = "分集 / 线路", value = "${result.episodeKey} / ${result.lineKey}")
                IrisStatusRow(label = "格式提示", value = result.formatHint ?: "自动")
                IrisStatusRow(label = "请求代数", value = result.requestGeneration.toString())
            }
        }

        state.lastError?.let { error ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.bgElev,
                border = BorderStroke(1.dp, palette.err),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "核心调用异常",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.err,
                    )
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.tx2,
                    )
                }
            }
        }
    }
}
