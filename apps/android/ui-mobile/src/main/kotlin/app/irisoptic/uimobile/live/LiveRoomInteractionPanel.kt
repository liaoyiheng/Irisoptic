package app.irisoptic.uimobile.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.controls.LiquidSegmentedControl
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.uimobile.player.CinemaDarkTheme
import app.irisoptic.uimobile.player.theaterPanelWidth

private enum class LiveInteractionTab(val label: String) {
    Danmaku("互动弹幕"), SuperChat("SC"), Anchor("主播"), SwitchRoom("换房")
}

private val BiliRoomInteractionTabs = listOf(
    LiveInteractionTab.Danmaku, LiveInteractionTab.SuperChat, LiveInteractionTab.Anchor, LiveInteractionTab.SwitchRoom,
)
private val StandardRoomInteractionTabs = listOf(
    LiveInteractionTab.Danmaku, LiveInteractionTab.Anchor, LiveInteractionTab.SwitchRoom,
)
private val TheaterPanelBg = Color(0xFF0D0D10)
private val TheaterPanelHairline = Color.White.copy(alpha = 0.08f)

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LiveInteractionPanel(
    room: LiveRoomUi,
    danmaku: List<LiveDanmakuUi>,
    superChats: List<LiveSuperChatUi>,
    supportsSuperChat: Boolean,
    switchCandidates: List<LiveRoomUi>,
    danmakuEnabled: Boolean,
    danmakuStyle: DanmakuStyleConfig,
    blocklist: List<String>,
    isFollowed: Boolean,
    needsBiliLogin: Boolean,
    startingQr: Boolean,
    onToggleFollow: () -> Unit,
    onToggleDanmaku: (Boolean) -> Unit,
    onUpdateDanmakuStyle: (DanmakuStyleConfig) -> Unit,
    onUpdateBlocklist: (List<String>) -> Unit,
    onStartBiliLogin: () -> Unit,
    onSwitchRoom: (LiveRoomUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = if (supportsSuperChat) BiliRoomInteractionTabs else StandardRoomInteractionTabs
    val tabLabels = remember(supportsSuperChat) { tabs.map { it.label } }
    var activeTab by rememberSaveable(room.key, supportsSuperChat) { mutableIntStateOf(0) }
    val safeTabIndex = activeTab.coerceIn(0, tabs.lastIndex)
    var showStyleControls by rememberSaveable { mutableStateOf(false) }
    var showBlocklistControls by rememberSaveable { mutableStateOf(false) }
    val metrics = IrisLiquidTheme.metrics
    val isSidePanel = theaterPanelWidth(metrics.viewportWidthDp, metrics.viewportHeightDp) != null

    CinemaDarkTheme {
        Column(
            modifier = modifier
                .background(TheaterPanelBg)
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    if (isSidePanel) {
                        drawLine(TheaterPanelHairline, Offset(0f, 0f), Offset(0f, size.height), stroke)
                    } else {
                        drawLine(TheaterPanelHairline, Offset(0f, 0f), Offset(size.width, 0f), stroke)
                    }
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LiveInteractionHeader(
                showDanmakuTools = tabs[safeTabIndex] == LiveInteractionTab.Danmaku,
                showStyleControls = showStyleControls,
                showBlocklistControls = showBlocklistControls,
                blocklistCount = blocklist.size,
                onToggleStyle = { showBlocklistControls = false; showStyleControls = !showStyleControls },
                onToggleBlocklist = { showStyleControls = false; showBlocklistControls = !showBlocklistControls },
            )
            LiquidSegmentedControl(
                items = tabLabels,
                selectedIndex = safeTabIndex,
                onSelect = { activeTab = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (tabs[safeTabIndex]) {
                    LiveInteractionTab.Danmaku -> DanmakuChatTab(
                        danmaku = danmaku,
                        danmakuEnabled = danmakuEnabled,
                        showStyleControls = showStyleControls,
                        showBlocklistControls = showBlocklistControls,
                        styleConfig = danmakuStyle,
                        blocklist = blocklist,
                        onUpdateStyle = onUpdateDanmakuStyle,
                        onUpdateBlocklist = onUpdateBlocklist,
                    )
                    LiveInteractionTab.SuperChat -> SuperChatTab(superChats)
                    LiveInteractionTab.Anchor -> AnchorProfileTab(room, isFollowed, needsBiliLogin, startingQr, onToggleFollow, onStartBiliLogin)
                    LiveInteractionTab.SwitchRoom -> SwitchRoomTab(switchCandidates, onSwitchRoom)
                }
            }
        }
    }
}

@Composable
private fun LiveInteractionHeader(
    showDanmakuTools: Boolean,
    showStyleControls: Boolean,
    showBlocklistControls: Boolean,
    blocklistCount: Int,
    onToggleStyle: () -> Unit,
    onToggleBlocklist: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "直播互动",
            color = Color(0xFFF5F5F7),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        if (showDanmakuTools) {
            DanmakuOptions(
                showStyleControls = showStyleControls,
                showBlocklistControls = showBlocklistControls,
                blocklistCount = blocklistCount,
                onStyle = onToggleStyle,
                onBlocklist = onToggleBlocklist,
            )
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun DanmakuChatTab(
    danmaku: List<LiveDanmakuUi>,
    danmakuEnabled: Boolean,
    showStyleControls: Boolean,
    showBlocklistControls: Boolean,
    styleConfig: DanmakuStyleConfig,
    blocklist: List<String>,
    onUpdateStyle: (DanmakuStyleConfig) -> Unit,
    onUpdateBlocklist: (List<String>) -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    val listState = rememberLazyListState()

    LaunchedEffect(danmaku.lastOrNull()?.id) {
        if (danmaku.isNotEmpty()) listState.animateScrollToItem(danmaku.lastIndex)
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showStyleControls) {
            DanmakuStyleTuningCard(styleConfig = styleConfig, onUpdateStyle = onUpdateStyle)
        }
        if (showBlocklistControls) {
            DanmakuBlocklistCard(blocklist = blocklist, onUpdateBlocklist = onUpdateBlocklist)
        }
        if (danmaku.isEmpty()) {
            LiquidEmptyState(
                title = "等待弹幕流入",
                description = "连接弹幕服务器后，直播间实时消息将自动滚动展示。",
                icon = LiquidIcons.Live,
                useCardContainer = false,
                modifier = Modifier.weight(1f),
            )
        } else {
            DanmakuMessages(danmaku, listState, Modifier.weight(1f))
        }
        Text(
            text = if (danmakuEnabled) "实时弹幕 (${danmaku.size}) · 只读查看" else "画面弹幕已关闭 · 聊天只读",
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            color = colors.muted,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun DanmakuOptions(
    showStyleControls: Boolean,
    showBlocklistControls: Boolean,
    blocklistCount: Int,
    onStyle: () -> Unit,
    onBlocklist: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minHeight = 28.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onStyle),
        ) {
            Text(
                text = if (showStyleControls) "收起样式" else "样式",
                color = if (showStyleControls) colors.accent else colors.fg,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
        LiquidGlassPill(
            modifier = Modifier
                .defaultMinSize(minHeight = 28.dp)
                .tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onBlocklist),
        ) {
            Text(
                text = if (blocklistCount > 0) "屏蔽 ($blocklistCount)" else "屏蔽词",
                color = if (showBlocklistControls) colors.accent else colors.fg,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun DanmakuMessages(danmaku: List<LiveDanmakuUi>, listState: LazyListState, modifier: Modifier) {
    val colors = IrisLiquidTheme.colors
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(items = danmaku, key = { it.id }, contentType = { "live_danmaku" }) { msg ->
            val time = remember(msg.receivedAtMs) {
                if (msg.receivedAtMs > 0) java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(msg.receivedAtMs)) else ""
            }
            val hue = (msg.sender.hashCode() and 0xffff) % 360
            val nameColor = Color.hsl(hue.toFloat(), .64f, .7f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.SemiBold)) {
                        append(msg.sender + "  ")
                    }
                    append(msg.text)
                }, Modifier.weight(1f), color = colors.fg, fontSize = 13.sp, lineHeight = 18.sp)
                Text(time, color = colors.muted, fontSize = 10.sp)
            }
        }
    }
}
