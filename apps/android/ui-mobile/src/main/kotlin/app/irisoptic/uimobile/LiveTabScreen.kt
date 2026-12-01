package app.irisoptic.uimobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisSectionHeader
import app.irisoptic.designsystem.IrisStatusCard
import app.irisoptic.designsystem.IrisTheme

private enum class MobileLiveMode(val label: String) { Iptv("IPTV 直播"), Platform("平台直播") }
private enum class MobileRoomStatus(val label: String) { Live("在线"), Upcoming("预告"), Offline("离线") }

private data class MobileIptvRoute(val label: String, val protocol: String)
private data class MobileIptvChannel(
    val number: String, val name: String, val logoText: String, val group: String,
    val epgNow: String, val epgNext: String, val catchupSupported: Boolean,
    val catchupSummary: String, val routes: List<MobileIptvRoute>,
)
private data class MobilePlatformRoom(
    val id: String, val platform: String, val title: String, val host: String,
    val category: String, val status: MobileRoomStatus, val viewers: String,
    val authRequiredForMax: Boolean, val authHint: String,
)

private val mobileIptvGroups = listOf("全部", "央视", "卫视", "影视体育", "地方台")
private val mobilePlatformCategories = listOf("全部", "哔哩哔哩", "斗鱼", "虎牙", "抖音")
private val mobileQualityOptions = listOf("原画", "蓝光", "高清", "标清")
private val mobilePlatformLines = listOf("主线 CDN", "同档备线 A", "同档备线 B")

private val mobileIptvChannels = listOf(
    MobileIptvChannel("001", "CCTV-1 综合", "C1", "央视", "19:00-19:30 新闻联播", "19:30-19:35 天气预报",
        true, "支持 7 天时移回看（源已提供回看模板）",
        listOf(MobileIptvRoute("线路 1 · 电信 IPv6", "HLS 1080P"), MobileIptvRoute("线路 2 · 联通备线", "HLS 1080P"), MobileIptvRoute("线路 3 · 移动 CDN", "FLV 720P"))),
    MobileIptvChannel("005", "CCTV-5 体育", "C5", "影视体育", "19:30-21:30 国际足球赛事集锦", "21:30-22:15 体育世界",
        true, "支持 3 天回看窗口（源已提供回看模板）",
        listOf(MobileIptvRoute("线路 1 · 高帧率主线", "HLS 50fps"), MobileIptvRoute("线路 2 · 常规备线", "HLS 1080P"))),
    MobileIptvChannel("006", "CCTV-6 电影", "C6", "影视体育", "19:15-21:10 佳片有约：经典展映", "21:10-21:35 中国电影报道",
        false, "当前源未提供回看模板，仅支持实时播放",
        listOf(MobileIptvRoute("线路 1 · 影视频道主线", "HLS 1080P"), MobileIptvRoute("线路 2 · 备用线路", "HLS 720P"))),
    MobileIptvChannel("011", "湖南卫视", "HN", "卫视", "19:30-21:00 黄金剧场", "21:00-22:30 综艺晚间档",
        true, "支持 48 小时回看（源已提供回看模板）",
        listOf(MobileIptvRoute("线路 1 · 卫视高清", "HLS 1080P"), MobileIptvRoute("线路 2 · 备用源", "HLS 720P"))),
    MobileIptvChannel("028", "东方都市频道", "DF", "地方台", "19:00-20:00 城市新闻眼", "20:00-20:45 民生直通车",
        false, "当前源未声明回看窗口，仅支持实时直播",
        listOf(MobileIptvRoute("线路 1 · 地方主线", "HLS 720P"))),
)

private val mobilePlatformRooms = listOf(
    MobilePlatformRoom("bili-1024", "哔哩哔哩", "4K HDR 影视修复与调色现场", "胶片放映室", "影音技术",
        MobileRoomStatus.Live, "1.8 万", true, "标清/高清可匿名观看；切换「原画」需在设置-账号与授权按需绑定哔哩哔哩账号。"),
    MobilePlatformRoom("douyu-8848", "斗鱼", "主机大作高帧率实机演示", "帧率研究所", "主机游戏",
        MobileRoomStatus.Live, "3.2 万", false, "当前房间支持匿名拉取高清与蓝光档位，无需额外授权。"),
    MobilePlatformRoom("huya-6601", "虎牙", "周末电子竞技总决赛预热场", "赛事解说台", "电竞赛事",
        MobileRoomStatus.Upcoming, "预约 9.4 千", true, "预计 20:00 开播；开播后高码率档位可能需按需授权。"),
    MobilePlatformRoom("douyin-3009", "抖音", "独立音乐人夜间不插电专场", "声场实验室", "音乐现场",
        MobileRoomStatus.Offline, "上次开播 2 小时前", false, "主播当前未开播，可稍后刷新或切换其他在线房间。"),
)

@Composable
private fun MobileRoomStatus.badgeColor(): Color = when (this) {
    MobileRoomStatus.Live -> IrisTheme.palette.ok
    MobileRoomStatus.Upcoming -> IrisTheme.palette.warn
    MobileRoomStatus.Offline -> IrisTheme.palette.tx3
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveTabScreen(onOpenTestPlayer: () -> Unit, modifier: Modifier = Modifier) {
    val palette = IrisTheme.palette
    var mode by rememberSaveable { mutableStateOf(MobileLiveMode.Iptv) }
    var selectedGroup by rememberSaveable { mutableStateOf("全部") }
    var selectedChannelNum by rememberSaveable { mutableStateOf(mobileIptvChannels.first().number) }
    var selectedRouteIdx by rememberSaveable { mutableIntStateOf(0) }
    var digitInput by rememberSaveable { mutableStateOf("") }
    var digitFeedback by rememberSaveable { mutableStateOf("") }
    var selectedPlatform by rememberSaveable { mutableStateOf("全部") }
    var selectedRoomId by rememberSaveable { mutableStateOf(mobilePlatformRooms.first().id) }
    var selectedQualityIdx by rememberSaveable { mutableIntStateOf(0) }
    var selectedLineIdx by rememberSaveable { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        IrisSectionHeader(
            title = "直播",
            subtitle = if (mode == MobileLiveMode.Iptv) "IPTV 频道分组、数字选台、EPG 与多线路切换" else "平台直播房间、清晰度与同档备线切换",
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MobileLiveMode.entries.forEach { entry ->
                val active = mode == entry
                Surface(
                    modifier = Modifier.weight(1f).clickable { mode = entry },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) palette.accent else palette.bgElev,
                    border = BorderStroke(1.dp, if (active) palette.accent else palette.line2),
                ) {
                    Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(entry.label, style = MaterialTheme.typography.labelLarge, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) palette.accentTx else palette.tx2)
                    }
                }
            }
        }

        if (mode == MobileLiveMode.Iptv) {
            val filtered = remember(selectedGroup) { if (selectedGroup == "全部") mobileIptvChannels else mobileIptvChannels.filter { it.group == selectedGroup } }
            val current = filtered.find { it.number == selectedChannelNum } ?: filtered.firstOrNull() ?: mobileIptvChannels.first()
            val safeRouteIdx = selectedRouteIdx.coerceIn(0, (current.routes.size - 1).coerceAtLeast(0))

            fun jumpByDigit() {
                val digits = digitInput.filter { it.isDigit() }
                val num = digits.toIntOrNull()
                if (num == null) { digitFeedback = "请输入数字频道号（如 001、5、11）"; return }
                val target = mobileIptvChannels.find { it.number.toIntOrNull() == num }
                if (target != null) {
                    selectedGroup = "全部"; selectedChannelNum = target.number; selectedRouteIdx = 0
                    digitFeedback = "已跳转至 ${target.number} ${target.name}"
                } else {
                    digitFeedback = "未找到频道号 $digits"
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = digitInput, onValueChange = { digitInput = it }, modifier = Modifier.weight(1f), singleLine = true,
                    label = { Text("数字选台（如 001 / 005）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { jumpByDigit() }),
                )
                OutlinedButton(onClick = { jumpByDigit() }) { Text("选台") }
            }
            if (digitFeedback.isNotEmpty()) Text(digitFeedback, style = MaterialTheme.typography.bodySmall, color = palette.accent)

            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                mobileIptvGroups.forEach { group ->
                    MobileChip(group, selectedGroup == group) {
                        selectedGroup = group
                        (if (group == "全部") mobileIptvChannels else mobileIptvChannels.filter { it.group == group }).firstOrNull()?.let {
                            selectedChannelNum = it.number; selectedRouteIdx = 0
                        }
                    }
                }
            }

            IrisStatusCard(title = "${current.number} · ${current.name}") {
                Text("当前：${current.epgNow}", style = MaterialTheme.typography.bodyMedium, color = palette.tx)
                Text("下一：${current.epgNext}", style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                Spacer(modifier = Modifier.height(6.dp))
                Text("线路切换", style = MaterialTheme.typography.labelMedium, color = palette.tx2)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    current.routes.forEachIndexed { idx, rt ->
                        MobileChip("${rt.label} (${rt.protocol})", idx == safeRouteIdx) { selectedRouteIdx = idx }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Surface(shape = RoundedCornerShape(8.dp), color = palette.bg, border = BorderStroke(1.dp, if (current.catchupSupported) palette.accentLine else palette.line)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (current.catchupSupported) "回看：可用" else "回看：不可用", style = MaterialTheme.typography.labelMedium, color = if (current.catchupSupported) palette.ok else palette.tx3)
                        Text(current.catchupSummary, style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                        Text("说明：仅当源支持回看模板与窗口时可用。", style = MaterialTheme.typography.labelSmall, color = palette.tx3)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Button(onClick = onOpenTestPlayer) { Text("在播放器中打开当前线路") }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filtered.forEach { ch ->
                    val active = ch.number == current.number
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { selectedChannelNum = ch.number; selectedRouteIdx = 0 },
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) palette.bgElev2 else palette.bgElev,
                        border = BorderStroke(1.dp, if (active) palette.accent else palette.line),
                    ) {
                        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(42.dp).background(if (active) palette.accent else palette.fill2, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Text(ch.logoText, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = if (active) palette.accentTx else palette.tx) }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${ch.number} · ${ch.name}", style = MaterialTheme.typography.titleSmall, color = palette.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("当前：${ch.epgNow}", style = MaterialTheme.typography.bodySmall, color = palette.tx2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("下一：${ch.epgNext}", style = MaterialTheme.typography.labelSmall, color = palette.tx3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${ch.routes.size} 线", style = MaterialTheme.typography.labelSmall, color = palette.tx3)
                        }
                    }
                }
            }
        } else {
            val filteredRooms = remember(selectedPlatform) { if (selectedPlatform == "全部") mobilePlatformRooms else mobilePlatformRooms.filter { it.platform == selectedPlatform } }
            val currentRoom = filteredRooms.find { it.id == selectedRoomId } ?: filteredRooms.firstOrNull() ?: mobilePlatformRooms.first()

            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                mobilePlatformCategories.forEach { cat ->
                    MobileChip(cat, selectedPlatform == cat) {
                        selectedPlatform = cat
                        (if (cat == "全部") mobilePlatformRooms else mobilePlatformRooms.filter { it.platform == cat }).firstOrNull()?.let { selectedRoomId = it.id }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredRooms.forEach { room ->
                    val active = room.id == currentRoom.id
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { selectedRoomId = room.id },
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) palette.bgElev2 else palette.bgElev,
                        border = BorderStroke(1.dp, if (active) palette.accent else palette.line),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = RoundedCornerShape(6.dp), color = room.status.badgeColor()) {
                                        Text(room.status.label, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = palette.priTx)
                                    }
                                    Text("${room.platform} · ${room.category}", style = MaterialTheme.typography.labelMedium, color = palette.tx2)
                                }
                                Text(room.viewers, style = MaterialTheme.typography.labelSmall, color = palette.tx3)
                            }
                            Text(room.title, style = MaterialTheme.typography.titleSmall, color = palette.tx)
                            Text("主播：${room.host} · 房间 ${room.id}", style = MaterialTheme.typography.bodySmall, color = palette.tx3)
                        }
                    }
                }
            }

            IrisStatusCard(title = "直播间清晰度与线路") {
                Text("${currentRoom.platform} · ${currentRoom.title}", style = MaterialTheme.typography.bodyMedium, color = palette.tx)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    mobileQualityOptions.forEachIndexed { idx, q -> MobileChip(q, idx == selectedQualityIdx) { selectedQualityIdx = idx } }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    mobilePlatformLines.forEachIndexed { idx, line -> MobileChip(line, idx == selectedLineIdx) { selectedLineIdx = idx } }
                }
                Surface(shape = RoundedCornerShape(8.dp), color = palette.bg, border = BorderStroke(1.dp, if (currentRoom.authRequiredForMax) palette.warn else palette.line)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (currentRoom.authRequiredForMax) "按需授权提示" else "免登录可播", style = MaterialTheme.typography.labelMedium, color = if (currentRoom.authRequiredForMax) palette.warn else palette.ok)
                        Text(currentRoom.authHint, style = MaterialTheme.typography.bodySmall, color = palette.tx2)
                    }
                }
                Button(onClick = onOpenTestPlayer, enabled = currentRoom.status == MobileRoomStatus.Live) {
                    Text(if (currentRoom.status == MobileRoomStatus.Live) "打开直播间播放" else "当前未开播")
                }
            }
        }
    }
}

@Composable
private fun MobileChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = IrisTheme.palette
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) palette.accent else palette.bgElev,
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.line2),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) palette.accentTx else palette.tx2,
        )
    }
}
