package app.irisoptic.uimobile.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisImageUsage
import app.irisoptic.designsystem.LazyListPrefetchAheadEffect
import app.irisoptic.designsystem.liquid.components.controls.FilterChipBar
import app.irisoptic.designsystem.liquid.components.controls.FilterChipItem
import app.irisoptic.designsystem.liquid.components.controls.LiquidSearchField
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.uimobile.player.CinemaDarkTheme
import kotlinx.coroutines.launch

@Composable
internal fun ChannelEpgTimelinePanel(
    epg: IptvEpgTimelineUi,
    activeCatchupProgramme: IptvProgrammeUi? = null,
    onPlayCatchup: (IptvProgrammeUi) -> Unit = {},
    onReturnToLive: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val defaultDate = epg.current?.dateKey?.takeIf { it.isNotBlank() } ?: epg.dateKeys.firstOrNull().orEmpty()
    var selectedDate by rememberSaveable(epg.dateKeys) { mutableStateOf(defaultDate) }
    val activeDate = selectedDate.takeIf { it in epg.dateKeys } ?: defaultDate
    val visibleProgrammes = remember(epg.programmes, activeDate) {
        if (activeDate.isBlank()) epg.programmes else epg.programmes.filter { it.dateKey == activeDate }
    }
    val liveIndex = remember(visibleProgrammes) { visibleProgrammes.indexOfFirst { it.status == EpgStatus.Live } }
    LaunchedEffect(activeDate) {
        listState.scrollToItem(0)
    }

    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (activeCatchupProgramme != null) {
            EpgCatchupBanner(
                programmeTitle = activeCatchupProgramme.title,
                onReturnToLive = onReturnToLive,
            )
        }
        EpgPanelHeader(
            totalCount = epg.programmes.size,
            visibleCount = visibleProgrammes.size,
            hasCurrent = epg.current != null,
            onJumpToLive = {
                val liveDate = epg.current?.dateKey.orEmpty()
                if (liveDate.isNotBlank()) selectedDate = liveDate
                if (liveIndex >= 0) scope.launch { listState.animateScrollToItem(liveIndex) }
            },
        )

        if (epg.dateKeys.size > 1) EpgDateFilters(epg, activeDate) { selectedDate = it }

        if (visibleProgrammes.isEmpty()) {
            LiquidEmptyState(
                title = "暂无节目单数据",
                description = "当前订阅源未提供此频道的 EPG 节目排期，仍可正常收看直播画面。",
                icon = LiquidIcons.Clock,
                useCardContainer = false,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        } else {
            ProgrammeList(listState, visibleProgrammes, activeCatchupProgramme, onPlayCatchup)
        }
    }
}

@Composable
private fun EpgCatchupBanner(programmeTitle: String, onReturnToLive: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.accentSoft)
            .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "回看中 · $programmeTitle",
            color = colors.fg,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        LiquidGlassPill(
            modifier = Modifier.tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onReturnToLive),
        ) {
            Text(
                text = "回到直播",
                color = colors.accent,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun EpgPanelHeader(
    totalCount: Int,
    visibleCount: Int,
    hasCurrent: Boolean,
    onJumpToLive: () -> Unit,
) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = if (totalCount > 0) "节目单 · $visibleCount 档" else "节目单",
            color = colors.muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        if (!hasCurrent) return@Row
        LiquidGlassPill(
            modifier = Modifier.tactilePress(scale = TactilePressScale.Pill, role = Role.Button, onClick = onJumpToLive),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(LiquidIcons.Clock, null, tint = colors.accent, modifier = Modifier.size(14.dp))
                Text("回到正在播出", color = colors.fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun ChannelQuickSwitcherPanel(
    snapshot: IptvGuideSnapshotUi,
    activeChannelId: String,
    activeGroupName: String,
    onSelectChannel: (IptvChannelUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedGroup by rememberSaveable(activeGroupName) { mutableStateOf(activeGroupName) }
    val validGroup = selectedGroup.takeIf { name -> snapshot.groups.any { it.name == name } }.orEmpty()
    val chips = remember(snapshot.groups, snapshot.totalChannelCount, validGroup) {
        buildList {
            add(FilterChipItem(id = "", label = "全部 (${snapshot.totalChannelCount})", selected = validGroup.isEmpty()))
            snapshot.groups.forEach { group ->
                add(FilterChipItem(id = group.name, label = "${group.name} (${group.channels.size})", selected = validGroup == group.name))
            }
        }
    }
    val listState = rememberLazyListState()
    val filtered = remember(snapshot.allChannels, query, validGroup) {
        filterIptvChannels(snapshot.allChannels, query, validGroup.ifBlank { null })
    }
    LazyListPrefetchAheadEffect(
        listState = listState,
        itemCount = filtered.size,
        resolveUrl = { filtered.getOrNull(it)?.logoUrl },
        usage = IrisImageUsage.Logo,
        targetWidthPx = IPTV_LOGO_WIDTH_PX,
    )
    LaunchedEffect(query, validGroup) {
        listState.scrollToItem(0)
    }

    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LiquidSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索频道名或节目…",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (chips.size > 1) {
            FilterChipBar(
                items = chips,
                onSelect = { chip -> selectedGroup = chip.id },
                contentPadding = PaddingValues(horizontal = 16.dp),
            )
        }
        if (filtered.isEmpty()) {
            LiquidEmptyState(
                title = "没有匹配的频道",
                description = "尝试更换关键词或切换到全部频道。",
                icon = LiquidIcons.Search,
                useCardContainer = false,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        } else {
            QuickSwitchList(listState, filtered, activeChannelId, onSelectChannel)
        }
    }
}

@Composable
private fun QuickSwitchChannelRow(channel: IptvChannelUi, selected: Boolean, onClick: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) colors.accentSoft else colors.grouped.copy(alpha = 0.72f))
            .border(1.dp, if (selected) colors.accent.copy(alpha = 0.55f) else colors.hairline, shape)
            .tactilePress(scale = TactilePressScale.Row, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ChannelLogoMark(channel.name, channel.groupName, channel.logoUrl, size = 52.dp, logoHeight = 36.dp, cornerRadius = 10.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChannelNumberBadge(number = channel.number)
                Text(
                    text = channel.name,
                    color = if (selected) colors.accent else colors.fg,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                channel.qualityBadge?.let { QualityPillBadge(label = it) }
            }
            Text(
                text = channel.currentProgramme?.title ?: "${channel.groupName} · ${channel.lineCount} 线路",
                color = colors.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(LiquidIcons.Check, contentDescription = "当前频道", tint = colors.accent, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun ChannelQuickSwitchSheetOverlay(
    snapshot: IptvGuideSnapshotUi,
    activeChannelId: String,
    activeGroupName: String,
    onSelectChannel: (IptvChannelUi) -> Unit,
    lines: List<IptvLineUi>,
    activeLineIndex: Int,
    onSelectLine: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ChannelModalSheetFrame(title = "快速选台", onDismiss = onDismiss) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickSwitchLines(lines, activeLineIndex, onSelectLine)
            ChannelQuickSwitcherPanel(
                snapshot = snapshot,
                activeChannelId = activeChannelId,
                activeGroupName = activeGroupName,
                onSelectChannel = { ch -> onSelectChannel(ch); onDismiss() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun ChannelModalSheetFrame(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val metrics = IrisLiquidTheme.metrics
    val wide = metrics.isWideLayout
    val frame = if (wide) {
        Modifier.padding(16.dp).width(minOf(392.dp, metrics.viewportWidthDp - 32.dp)).fillMaxHeight()
    } else {
        Modifier.fillMaxWidth().fillMaxHeight(.76f)
    }
    CinemaDarkTheme {
        val colors = IrisLiquidTheme.colors
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.56f))
                .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
            contentAlignment = if (wide) Alignment.CenterEnd else Alignment.BottomCenter,
        ) {
            LiquidGlassSheet(
                shape = if (wide) RoundedCornerShape(26.dp)
                    else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                modifier = frame
                    .clickable(remember { MutableInteractionSource() }, null, onClick = {}),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize()
                        .then(if (wide) Modifier else Modifier.statusBarsPadding())
                        .navigationBarsPadding()
                        .padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!wide) Box(
                        modifier = Modifier.align(Alignment.CenterHorizontally).width(38.dp).height(4.dp)
                            .clip(CircleShape).background(colors.muted.copy(alpha = 0.45f)),
                    )
                    ChannelSheetHeader(title, onDismiss)
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) { content() }
                }
            }
        }
    }
}

@Composable
private fun ProgrammeList(listState: LazyListState, visibleProgrammes: List<IptvProgrammeUi>, activeCatchupProgramme: IptvProgrammeUi?, onPlayCatchup: (IptvProgrammeUi) -> Unit) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
    ) {
        itemsIndexed(
            items = visibleProgrammes,
            key = { _, item -> "epg-${item.startAtMs}-${item.endAtMs}-${item.title}" },
            contentType = { _, _ -> "iptv_programme" },
        ) { index, programme ->
            val playingCatchup = activeCatchupProgramme != null &&
                activeCatchupProgramme.startAtMs == programme.startAtMs &&
                activeCatchupProgramme.title == programme.title
            EpgProgrammeRow(
                programme = programme,
                isPlayingCatchup = playingCatchup,
                onPlayCatchup = { onPlayCatchup(programme) },
                isFirst = index == 0,
                isLast = index == visibleProgrammes.lastIndex,
            )
        }
        item(key = "epg-bottom-spacer", contentType = "iptv_spacer") { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun QuickSwitchList(listState: LazyListState, filtered: List<IptvChannelUi>, activeChannelId: String, onSelectChannel: (IptvChannelUi) -> Unit) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = filtered,
            contentType = { "iptv_switch_channel" },
            key = { "switch-${it.sourceId}-${it.groupName}-${it.channelId}" },
        ) { channel ->
            QuickSwitchChannelRow(
                channel = channel,
                selected = channel.channelId == activeChannelId,
                onClick = { onSelectChannel(channel) },
            )
        }
        item(key = "switch-bottom-spacer", contentType = "iptv_spacer") { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun ChannelSheetHeader(title: String, onDismiss: () -> Unit) {
    val colors = IrisLiquidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = colors.fg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        LiquidGlassCircle(
            modifier = Modifier.size(34.dp).tactilePress(scale = TactilePressScale.Icon, role = Role.Button, onClick = onDismiss),
        ) {
            Icon(LiquidIcons.Close, "关闭", tint = colors.fg, modifier = Modifier.align(Alignment.Center).size(16.dp))
        }
    }
}

@Composable
private fun EpgDateFilters(epg: IptvEpgTimelineUi, activeDate: String, onDate: (String) -> Unit) {
    val chips = remember(epg.dateKeys, epg.dateLabels, activeDate) {
        epg.dateKeys.map { FilterChipItem(id = it, label = epg.dateLabels[it] ?: it, selected = it == activeDate) }
    }
    FilterChipBar(items = chips, onSelect = { onDate(it.id) }, contentPadding = PaddingValues(horizontal = 16.dp))
}
