package app.irisoptic.uitv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisSectionHeader
import app.irisoptic.designsystem.IrisTheme

private enum class TvLiveMode(val label: String) { Iptv("IPTV 直播"), Platform("平台直播") }
private enum class TvRoomStatus(val label: String) { Live("在线"), Upcoming("预告"), Offline("离线") }

private data class TvIptvRoute(val label: String, val protocol: String)
private data class TvIptvChannel(
    val number: String, val name: String, val logoText: String, val group: String,
    val epgNow: String, val epgNext: String, val catchupSupported: Boolean,
    val catchupSummary: String, val routes: List<TvIptvRoute>,
)
private data class TvPlatformRoom(
    val id: String, val platform: String, val title: String, val host: String,
    val category: String, val status: TvRoomStatus, val viewers: String,
    val authRequiredForMax: Boolean, val authHint: String,
)

private val tvIptvGroups = listOf("全部", "央视", "卫视", "影视体育", "地方台")
private val tvPlatformCategories = listOf("全部", "哔哩哔哩", "斗鱼", "虎牙", "抖音")
private val tvQualityOptions = listOf("原画", "蓝光", "高清", "标清")
private val tvPlatformLines = listOf("主线 CDN", "同档备线 A", "同档备线 B")

private val tvIptvChannels = listOf(
    TvIptvChannel("001", "CCTV-1 综合", "C1", "央视", "19:00-19:30 新闻联播", "19:30-19:35 天气预报",
        true, "支持 7 天时移回看（源已提供回看模板）",
        listOf(TvIptvRoute("线路 1 · 电信 IPv6", "HLS 1080P"), TvIptvRoute("线路 2 · 联通备线", "HLS 1080P"), TvIptvRoute("线路 3 · 移动 CDN", "FLV 720P"))),
    TvIptvChannel("005", "CCTV-5 体育", "C5", "影视体育", "19:30-21:30 国际足球赛事集锦", "21:30-22:15 体育世界",
        true, "支持 3 天回看窗口（源已提供回看模板）",
        listOf(TvIptvRoute("线路 1 · 高帧率主线", "HLS 50fps"), TvIptvRoute("线路 2 · 常规备线", "HLS 1080P"))),
    TvIptvChannel("006", "CCTV-6 电影", "C6", "影视体育", "19:15-21:10 佳片有约：经典展映", "21:10-21:35 中国电影报道",
        false, "当前源未提供回看模板，仅支持实时播放",
        listOf(TvIptvRoute("线路 1 · 影视频道主线", "HLS 1080P"), TvIptvRoute("线路 2 · 备用线路", "HLS 720P"))),
    TvIptvChannel("011", "湖南卫视", "HN", "卫视", "19:30-21:00 黄金剧场", "21:00-22:30 综艺晚间档",
        true, "支持 48 小时回看（源已提供回看模板）",
        listOf(TvIptvRoute("线路 1 · 卫视高清", "HLS 1080P"), TvIptvRoute("线路 2 · 备用源", "HLS 720P"))),
    TvIptvChannel("028", "东方都市频道", "DF", "地方台", "19:00-20:00 城市新闻眼", "20:00-20:45 民生直通车",
        false, "当前源未声明回看窗口，仅支持实时直播",
        listOf(TvIptvRoute("线路 1 · 地方主线", "HLS 720P"))),
)

private val tvPlatformRooms = listOf(
    TvPlatformRoom("bili-1024", "哔哩哔哩", "4K HDR 影视修复与调色现场", "胶片放映室", "影音技术",
        TvRoomStatus.Live, "1.8 万", true, "标清/高清可匿名观看；切换「原画」需在设置-账号与授权按需扫码授权。"),
    TvPlatformRoom("douyu-8848", "斗鱼", "主机大作高帧率实机演示", "帧率研究所", "主机游戏",
        TvRoomStatus.Live, "3.2 万", false, "当前房间支持匿名拉取高清与蓝光档位，无需额外授权。"),
    TvPlatformRoom("huya-6601", "虎牙", "周末电子竞技总决赛预热场", "赛事解说台", "电竞赛事",
        TvRoomStatus.Upcoming, "预约 9.4 千", true, "预计 20:00 开播；开播后高码率档位可能需按需授权。"),
    TvPlatformRoom("douyin-3009", "抖音", "独立音乐人夜间不插电专场", "声场实验室", "音乐现场",
        TvRoomStatus.Offline, "上次开播 2 小时前", false, "主播当前未开播，可稍后刷新或切换其他在线房间。"),
)

@Composable
private fun TvRoomStatus.badgeColor(): Color = when (this) {
    TvRoomStatus.Live -> IrisTheme.palette.ok
    TvRoomStatus.Upcoming -> IrisTheme.palette.warn
    TvRoomStatus.Offline -> IrisTheme.palette.tx3
}

@Composable
fun TvLiveTabScreen(onOpenTestPlayer: () -> Unit, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    var mode by rememberSaveable { mutableStateOf(TvLiveMode.Iptv) }
    var selectedGroup by rememberSaveable { mutableStateOf("全部") }
    var selectedChannelNum by rememberSaveable { mutableStateOf(tvIptvChannels.first().number) }
    var selectedRouteIdx by rememberSaveable { mutableIntStateOf(0) }
    var selectedPlatform by rememberSaveable { mutableStateOf("全部") }
    var selectedRoomId by rememberSaveable { mutableStateOf(tvPlatformRooms.first().id) }
    var selectedQualityIdx by rememberSaveable { mutableIntStateOf(0) }
    var selectedLineIdx by rememberSaveable { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IrisSectionHeader(
                title = "直播",
                subtitle = if (mode == TvLiveMode.Iptv) "遥控器方向键：分组列 → 频道列 → 线路/EPG 详情（支持数字键直达频道号）" else "平台直播房间、清晰度与同档备线切换",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvLiveMode.entries.forEach { entry -> TvFocusChip(entry.label, mode == entry) { mode = entry } }
            }
        }

        if (mode == TvLiveMode.Iptv) {
            val filtered = remember(selectedGroup) { if (selectedGroup == "全部") tvIptvChannels else tvIptvChannels.filter { it.group == selectedGroup } }
            val current = filtered.find { it.number == selectedChannelNum } ?: filtered.firstOrNull() ?: tvIptvChannels.first()
            val safeRouteIdx = selectedRouteIdx.coerceIn(0, (current.routes.size - 1).coerceAtLeast(0))

            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = palette.bgElev, border = BorderStroke(1.dp, palette.line)) {
                Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("数字选台提示：按遥控器数字键（如 001 / 005 / 011）可直接切台，左右键跨列切换焦点。", style = MaterialTheme.typography.bodyMedium, color = palette.tx2)
                    Text("当前：${current.number}", style = MaterialTheme.typography.labelLarge, color = palette.accent, fontWeight = FontWeight.SemiBold)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                Surface(modifier = Modifier.width(156.dp), shape = RoundedCornerShape(14.dp), color = palette.bgElev, border = BorderStroke(1.dp, palette.line)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("频道分组", style = MaterialTheme.typography.labelLarge, color = palette.tx2)
                        tvIptvGroups.forEach { group ->
                            TvFocusRowItem(selected = selectedGroup == group, onFocusOrClick = {
                                if (selectedGroup != group) {
                                    selectedGroup = group
                                    (if (group == "全部") tvIptvChannels else tvIptvChannels.filter { it.group == group }).firstOrNull()?.let {
                                        selectedChannelNum = it.number; selectedRouteIdx = 0
                                    }
                                }
                            }) { focused ->
                                Text(group, style = MaterialTheme.typography.titleSmall, color = if (focused) palette.accentTx else if (selectedGroup == group) palette.accent else palette.tx)
                            }
                        }
                    }
                }

                Surface(modifier = Modifier.weight(1.1f), shape = RoundedCornerShape(14.dp), color = palette.bgElev, border = BorderStroke(1.dp, palette.line)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("频道列表（${filtered.size}）", style = MaterialTheme.typography.labelLarge, color = palette.tx2)
                        filtered.forEach { ch ->
                            val selected = ch.number == current.number
                            TvFocusRowItem(selected = selected, onFocusOrClick = {
                                if (selectedChannelNum != ch.number) { selectedChannelNum = ch.number; selectedRouteIdx = 0 }
                            }) { focused ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(36.dp).background(if (focused || selected) palette.bgSunk else palette.fill2, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                        Text(ch.logoText, style = MaterialTheme.typography.labelLarge, color = if (focused) palette.accent else palette.tx, fontWeight = FontWeight.Bold)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${ch.number} · ${ch.name}", style = MaterialTheme.typography.titleSmall, color = if (focused) palette.accentTx else palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(ch.epgNow, style = MaterialTheme.typography.bodySmall, color = if (focused) palette.accentTx else palette.tx2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                Surface(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = palette.bgElev, border = BorderStroke(1.dp, palette.line)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${current.number} ${current.name}", style = MaterialTheme.typography.titleLarge, color = palette.tx)
                        Text("当前节目：${current.epgNow}", style = MaterialTheme.typography.bodyMedium, color = palette.tx)
                        Text("下一节目：${current.epgNext}", style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("线路切换", style = MaterialTheme.typography.labelLarge, color = palette.tx2)
                        current.routes.forEachIndexed { idx, rt ->
                            TvFocusRowItem(selected = idx == safeRouteIdx, onFocusOrClick = { selectedRouteIdx = idx }) { focused ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(rt.label, style = MaterialTheme.typography.bodyMedium, color = if (focused) palette.accentTx else palette.tx)
                                    Text(rt.protocol, style = MaterialTheme.typography.labelSmall, color = if (focused) palette.accentTx else palette.tx3)
                                }
                            }
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = palette.bg, border = BorderStroke(1.dp, if (current.catchupSupported) palette.accentLine else palette.line)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (current.catchupSupported) "回看状态：可用" else "回看状态：不可用", style = MaterialTheme.typography.labelLarge, color = if (current.catchupSupported) palette.ok else palette.tx3)
                                Text(current.catchupSummary, style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                                Text("说明：仅当源支持回看模板与窗口时可用。", style = MaterialTheme.typography.labelSmall, color = palette.tx3)
                            }
                        }
                        Button(onClick = onOpenTestPlayer, modifier = Modifier.fillMaxWidth()) { Text("打开当前线路播放") }
                    }
                }
            }
        } else {
            val filteredRooms = remember(selectedPlatform) { if (selectedPlatform == "全部") tvPlatformRooms else tvPlatformRooms.filter { it.platform == selectedPlatform } }
            val currentRoom = filteredRooms.find { it.id == selectedRoomId } ?: filteredRooms.firstOrNull() ?: tvPlatformRooms.first()

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                tvPlatformCategories.forEach { cat ->
                    TvFocusChip(cat, selectedPlatform == cat) {
                        selectedPlatform = cat
                        (if (cat == "全部") tvPlatformRooms else tvPlatformRooms.filter { it.platform == cat }).firstOrNull()?.let { selectedRoomId = it.id }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    filteredRooms.forEach { room ->
                        TvFocusRowItem(selected = room.id == currentRoom.id, onFocusOrClick = { selectedRoomId = room.id }) { focused ->
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("[${room.status.label}] ${room.platform} · ${room.category}", style = MaterialTheme.typography.labelMedium, color = if (focused) palette.accentTx else room.status.badgeColor())
                                    Text(room.viewers, style = MaterialTheme.typography.labelSmall, color = if (focused) palette.accentTx else palette.tx3)
                                }
                                Text(room.title, style = MaterialTheme.typography.titleMedium, color = if (focused) palette.accentTx else palette.tx)
                                Text("主播：${room.host} · 房间 ${room.id}", style = MaterialTheme.typography.bodySmall, color = if (focused) palette.accentTx else palette.tx2)
                            }
                        }
                    }
                }

                Surface(modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = palette.bgElev, border = BorderStroke(1.dp, palette.line)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(currentRoom.title, style = MaterialTheme.typography.titleMedium, color = palette.tx)
                        Text("清晰度", style = MaterialTheme.typography.labelLarge, color = palette.tx2)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            tvQualityOptions.forEachIndexed { idx, q -> TvFocusChip(q, idx == selectedQualityIdx) { selectedQualityIdx = idx } }
                        }
                        Text("同档备线", style = MaterialTheme.typography.labelLarge, color = palette.tx2)
                        tvPlatformLines.forEachIndexed { idx, line ->
                            TvFocusRowItem(selected = idx == selectedLineIdx, onFocusOrClick = { selectedLineIdx = idx }) { focused ->
                                Text(line, style = MaterialTheme.typography.bodyMedium, color = if (focused) palette.accentTx else palette.tx)
                            }
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = palette.bg, border = BorderStroke(1.dp, if (currentRoom.authRequiredForMax) palette.warn else palette.line)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (currentRoom.authRequiredForMax) "按需授权提示" else "免登录可播", style = MaterialTheme.typography.labelLarge, color = if (currentRoom.authRequiredForMax) palette.warn else palette.ok)
                                Text(currentRoom.authHint, style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                            }
                        }
                        Button(onClick = onOpenTestPlayer, enabled = currentRoom.status == TvRoomStatus.Live, modifier = Modifier.fillMaxWidth()) {
                            Text(if (currentRoom.status == TvRoomStatus.Live) "进入直播间播放" else "当前未开播")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvFocusChip(label: String, selected: Boolean, onSelect: () -> Unit) {
    val palette = IrisTheme.palette
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.onFocusChanged { focused = it.isFocused }.focusable().clickable(onClick = onSelect),
        shape = RoundedCornerShape(10.dp),
        color = when { focused -> palette.accent; selected -> palette.accentSoft; else -> palette.bgElev },
        border = when { focused -> BorderStroke(2.dp, palette.priBg); selected -> BorderStroke(1.dp, palette.accent); else -> BorderStroke(1.dp, palette.line2) },
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = when { focused -> palette.accentTx; selected -> palette.accent; else -> palette.tx2 },
        )
    }
}

@Composable
private fun TvFocusRowItem(selected: Boolean, onFocusOrClick: () -> Unit, content: @Composable (focused: Boolean) -> Unit) {
    val palette = IrisTheme.palette
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocusOrClick() }
            .focusable()
            .clickable(onClick = onFocusOrClick),
        shape = RoundedCornerShape(10.dp),
        color = when { focused -> palette.accent; selected -> palette.bgElev2; else -> palette.bg },
        border = when { focused -> BorderStroke(2.dp, palette.priBg); selected -> BorderStroke(1.dp, palette.accent); else -> BorderStroke(1.dp, palette.line) },
    ) {
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) { content(focused) }
    }
}
