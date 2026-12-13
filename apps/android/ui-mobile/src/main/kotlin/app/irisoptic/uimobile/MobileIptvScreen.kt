package app.irisoptic.uimobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

@Composable
internal fun MobileIptvScreen(model: IrisAppViewModel) {
    val state by model.iptv.state.collectAsStateWithLifecycle()
    val cast by model.cast.state.collectAsStateWithLifecycle()
    val scene by remember(model) { model.playback.state.map { it.scene }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(model.playback.state.value.scene)
    var manageSources by rememberSaveable { mutableStateOf(false) }
    var add by rememberSaveable { mutableStateOf(false) }
    var remove by rememberSaveable { mutableStateOf<String?>(null) }
    var castPicker by rememberSaveable { mutableStateOf(false) }
    var selectedGroup by rememberSaveable(state.sourceId) { mutableStateOf("") }
    val playing = scene == PlaybackScene.IPTV
    val activeGroup = selectedGroup.takeIf { name -> state.groups.any { it.text("name") == name } }
        ?: state.groups.firstOrNull()?.text("name").orEmpty()
    val activeSourceName = state.sources.firstOrNull { it.text("sourceId", it.text("id")) == state.sourceId }?.displayName().orEmpty()
    val currentChannel = remember(state.groups, state.selection) {
        val targetId = state.selection?.text("channelId")
        state.groups.asSequence().flatMap { it.items("channels").asSequence() }.firstOrNull { it.channelId() == targetId }
    }
    val isRefreshing = state.loading || state.sourceId?.let { it in state.refreshing } == true
    val onRefresh: () -> Unit = { state.sourceId?.let(model.iptv::refreshSource) ?: model.iptv.load(restore = false) }
    if (LocalMobileTablet.current) {
        TabletIptvBody(
            model, state, playing, currentChannel, activeGroup, activeSourceName, cast.canSend, isRefreshing, onRefresh,
            { selectedGroup = it }, { manageSources = true }, { add = true }, { castPicker = true },
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            if (playing) MobilePlayerScreen(model, embedded = true)
            IptvChannelList(
                model, state, activeGroup, activeSourceName, isRefreshing, onRefresh,
                { selectedGroup = it }, { manageSources = true }, { add = true },
                PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 108.dp), 10.dp, Modifier.weight(1f).fillMaxWidth(),
            ) {
                if (playing && (state.epg.child("current").isNotEmpty() || state.epg.child("next").isNotEmpty())) {
                    item("iptv-now-next", "epg") { MobileNowNext(state.epg) }
                }
            }
        }
    }
    if (manageSources) MobileIptvSourcesSheet(model.iptv, { manageSources = false }, { manageSources = false; add = true }, { remove = it })
    if (add) MobileAddIptvSourceDialog(model.iptv) { add = false }
    remove?.let { id -> MobileRemoveIptvSourceDialog(model.iptv, id) { remove = null } }
    if (castPicker) MobileIptvCastSheet(model.cast) { castPicker = false }
}

@Composable
private fun TabletIptvBody(
    model: IrisAppViewModel, state: IptvState, playing: Boolean, currentChannel: JsonObject?,
    activeGroup: String, activeSourceName: String, canCast: Boolean, isRefreshing: Boolean,
    onRefresh: () -> Unit, selectGroup: (String) -> Unit, openSourcesSheet: () -> Unit,
    openAddSource: () -> Unit, openCastPicker: () -> Unit,
) {
    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1.35f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (playing) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))) { MobilePlayerScreen(model, embedded = true) }
            } else {
                LiquidGlassSurface(Modifier.fillMaxWidth().aspectRatio(16f / 9f), RoundedCornerShape(20.dp), LiquidGlassTier.SLAB) {
                    IrisEmptyState("选择频道", description = "从右侧频道列表打开电视直播。", modifier = Modifier.align(Alignment.Center))
                }
            }
            TabletIptvEpgCard(
                state, currentChannel, activeSourceName, canCast, model.iptv::stepChannel,
                model.iptv::selectLine, openCastPicker, { model.playback.setFullscreen(true) },
            )
        }
        LiquidGlassSurface(Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(24.dp), LiquidGlassTier.SLAB) {
            IptvChannelList(
                model, state, activeGroup, activeSourceName, isRefreshing, onRefresh,
                selectGroup, openSourcesSheet, openAddSource, PaddingValues(14.dp), 8.dp, Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IptvChannelList(
    model: IrisAppViewModel, state: IptvState, activeGroup: String, activeSourceName: String,
    isRefreshing: Boolean, onRefresh: () -> Unit, selectGroup: (String) -> Unit,
    openSourcesSheet: () -> Unit, openAddSource: () -> Unit, contentPadding: PaddingValues,
    itemSpacing: Dp, modifier: Modifier = Modifier, prependContent: (LazyListScope.() -> Unit)? = null,
) {
    val (groupName, channels) = remember(state.groups, activeGroup) {
        val groupObj = state.groups.firstOrNull { it.text("name") == activeGroup } ?: state.groups.firstOrNull()
        val name = groupObj?.text("name").orEmpty()
        name to groupObj?.items("channels").orEmpty().distinctBy { it.channelId() }
    }
    PullToRefreshBox(isRefreshing = isRefreshing && state.groups.isNotEmpty(), onRefresh = onRefresh, modifier = modifier) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(itemSpacing)) {
            prependContent?.invoke(this)
            iptvChannelListItems(
                model, state, activeGroup, activeSourceName, groupName, channels, isRefreshing,
                selectGroup, openSourcesSheet, openAddSource,
            )
        }
    }
}

private fun LazyListScope.iptvChannelListItems(
    model: IrisAppViewModel, state: IptvState, activeGroup: String, activeSourceName: String,
    groupName: String, channels: List<JsonObject>, isRefreshing: Boolean,
    selectGroup: (String) -> Unit, openSourcesSheet: () -> Unit, openAddSource: () -> Unit,
) {
    item("iptv-source-bar", "chips") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                if (state.sources.isEmpty() && isRefreshing) IrisSkeletonChipRow(3)
                else MobileIptvSourceChoices(model.iptv)
            }
            MobileOrb(IrisIcons.Settings, "源管理与刷新", openSourcesSheet, size = 34.dp)
        }
    }
    if (state.sources.isEmpty() && !isRefreshing && state.groups.isEmpty()) {
        item("iptv-empty-sources", "slab") {
            MobileSlab("添加电视订阅源") {
                Text("支持添加多个 M3U / 网络电视源，目录仅在你手动刷新时更新。", color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                LiquidGlassButton("添加电视订阅源", openAddSource, style = LiquidGlassButtonStyle.Accent)
            }
        }
        return
    }
    if (isRefreshing && state.groups.isNotEmpty()) {
        item("iptv-refreshing", "status") { IrisStatusBanner("正在刷新频道列表…") }
    }
    state.sourceId?.let { state.refreshErrors[it] }?.let { failure ->
        item("iptv-warning", "status") { IrisStatusBanner("刷新失败 · ${failure.message}", tone = IrisStatusTone.Warning) }
    }
    if (state.groups.isNotEmpty()) {
        item("iptv-groups", "chips") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.groups.forEach { entry ->
                    val name = entry.text("name")
                    val count = entry.items("channels").size
                    LiquidGlassButton(
                        "${entry.displayName()} ($count)", { selectGroup(name) }, selected = activeGroup == name,
                        style = if (activeGroup == name) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary, compact = true,
                    )
                }
            }
        }
    } else if (isRefreshing) {
        item("skel-iptv-groups", "skeleton") { IrisSkeletonChipRow(4) }
    }
    when {
        channels.isEmpty() && isRefreshing -> item("skel-iptv-channels", "skeleton") { IrisSkeletonCardRows(6, 56.dp) }
        channels.isEmpty() -> item("iptv-empty-channels", "status") { IrisEmptyState("当前分组暂无频道") }
        else -> itemsIndexed(channels, key = { _, ch -> "iptv-$groupName-${ch.channelId()}" }, contentType = { _, _ -> "channel" }) { index, channel ->
            val selected = state.selection?.text("channelId") == channel.channelId() && state.selection?.text("sourceId") == state.sourceId
            MobileChannelRow(index, channel, selected, state.epg.takeIf { selected }, activeSourceName) {
                state.sourceId?.let { model.iptv.selectChannel(it, groupName, channel.channelId()) }
            }
        }
    }
}

@Composable
private fun MobileChannelRow(
    index: Int,
    channel: JsonObject,
    selected: Boolean,
    epg: JsonObject?,
    sourceName: String,
    select: () -> Unit,
) {
    val tokens = IrisTheme.tokens
    val num = channel.number("number", (index + 1).toLong()).toString().padStart(2, '0')
    val name = channel.displayName()
    val logo = channel.text("logoUrl", channel.poster().orEmpty()).ifBlank { null }
    val currentTitle = epg?.child("current")?.text("title")?.takeIf(String::isNotBlank)
        ?: channel.text("currentProgram").takeIf(String::isNotBlank)
        ?: if (selected) "正在播放" else sourceName.ifBlank { "实时频道" }
    val lineCount = channel.items("lines").size.coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) IrisTheme.accent.tint else Color.Transparent)
            .clickable(onClick = select).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Text(
            num,
            color = IrisTheme.accent.fg,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.widthIn(min = 24.dp),
        )
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tokens.infoBg),
            contentAlignment = Alignment.Center,
        ) {
            if (logo != null) {
                MobileArtwork(logo, name, Modifier.matchParentSize())
            } else {
                Text(
                    name.take(2),
                    color = tokens.textPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, color = tokens.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(currentTitle, color = tokens.textMuted, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            "${lineCount}线",
            color = tokens.textSecondary,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(tokens.infoBg).padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun TabletIptvEpgCard(
    state: IptvState,
    channel: JsonObject?,
    sourceName: String,
    canCast: Boolean,
    onStep: (Int) -> Unit,
    onSelectLine: (Int) -> Unit,
    onCast: () -> Unit,
    onFullscreen: () -> Unit,
) {
    val current = state.epg.child("current")
    val next = state.epg.child("next")
    val chNum = (channel?.number("number", 1) ?: 1).toString().padStart(2, '0')
    val title = current.text("title").ifBlank { channel?.displayName() ?: "未选择频道" }
    val lines = channel?.items("lines").orEmpty()
    val activeLineIndex = state.selection?.number("lineIndex", 0)?.toInt() ?: 0
    LiquidGlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), LiquidGlassTier.SLAB) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("当前频道节目单 · CH $chNum", color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sourceName.ifBlank { "网络电视" }, color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LiquidGlassButton("上一台", { onStep(-1) }, compact = true)
                    LiquidGlassButton("下一台", { onStep(1) }, compact = true)
                }
            }
            if (current.isNotEmpty() || next.isNotEmpty()) {
                EpgProgressSection(current, next)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (lines.isNotEmpty()) {
                        Text("主备线路", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelSmall)
                        lines.forEachIndexed { index, line ->
                            LiquidGlassButton(
                                line.text("name", "线路 ${index + 1}"),
                                { onSelectLine(index) },
                                selected = index == activeLineIndex,
                                style = if (index == activeLineIndex) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary,
                                compact = true,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (canCast) {
                        LiquidGlassButton("投屏电视", onCast, leadingIcon = { Icon(IrisIcons.Cast, null, Modifier.size(13.dp)) }, compact = true)
                    }
                    LiquidGlassButton("全屏看台", onFullscreen, style = LiquidGlassButtonStyle.Accent, leadingIcon = { Icon(IrisIcons.Fullscreen, null, Modifier.size(13.dp)) }, compact = true)
                }
            }
        }
    }
}

@Composable
private fun EpgProgressSection(current: JsonObject, next: JsonObject) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                if (current.isNotEmpty()) "正在播出：${current.displayName()}" else "暂无当前节目",
                color = IrisTheme.tokens.textSecondary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (next.isNotEmpty()) {
                Text(
                    "下档 ${next.displayName()}",
                    color = IrisTheme.tokens.textMuted,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val start = current.number("startAtMs")
        val end = current.number("stopAtMs", current.number("endAtMs"))
        val progress = if (start > 0 && end > start) {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(start, end) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
            ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
        } else 0.5f
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
            color = IrisTheme.accent.solid,
            trackColor = IrisTheme.tokens.infoBg,
        )
    }
}

@Composable
internal fun MobileNowNext(epg: JsonObject) {
    val current = epg.child("current")
    val next = epg.child("next")
    if (current.isEmpty() && next.isEmpty()) return
    MobileSlab("节目单") {
        EpgProgressSection(current, next)
    }
}

@Composable
internal fun MobileIptvSourceChoices(model: IptvPresenter) {
    val state by model.state.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.sources.forEach { source ->
            val id = source.text("sourceId", source.text("id"))
            LiquidGlassButton(
                source.displayName(),
                { model.showSource(id) },
                selected = id == state.sourceId,
                style = if (id == state.sourceId) LiquidGlassButtonStyle.Accent else LiquidGlassButtonStyle.Secondary,
                compact = true,
            )
        }
    }
}

@Composable
private fun MobileIptvSourcesSheet(
    model: IptvPresenter,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    MobilePanel("电视订阅源管理", onDismiss) {
        state.sources.forEach { source ->
            val id = source.text("sourceId", source.text("id"))
            val refreshing = id in state.refreshing
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(IrisTheme.tokens.infoBg).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(source.displayName(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(if (refreshing) "刷新中…" else "已同步", color = if (refreshing) IrisTheme.accent.fg else IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelSmall)
                }
                state.refreshErrors[id]?.let { Text(it.message, color = IrisTheme.tokens.warning, style = MaterialTheme.typography.labelSmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidGlassButton("手动刷新", { model.refreshSource(id) }, enabled = !refreshing, style = LiquidGlassButtonStyle.Accent, compact = true)
                    LiquidGlassButton("删除", { onRemove(id) }, style = LiquidGlassButtonStyle.Danger, compact = true)
                }
            }
        }
        LiquidGlassButton("添加新订阅源", onAdd, style = LiquidGlassButtonStyle.Primary)
    }
}

@Composable
private fun MobileIptvCastSheet(cast: CastPresenter, onDismiss: () -> Unit) {
    val state by cast.state.collectAsStateWithLifecycle()
    LaunchedEffect(cast) { cast.discover() }
    MobilePanel("投屏设备", onDismiss) {
        state.error?.let { IrisStatusBanner(it.message, tone = IrisStatusTone.Error) }
        if (state.devices.isEmpty()) IrisEmptyState("暂无可用设备", description = "请确认电视和手机连接到同一局域网。")
        state.devices.forEach { device ->
            MobileRow(device.displayName()) {
                cast.start(device.text("id", device.text("deviceId")))
                onDismiss()
            }
        }
        LiquidGlassButton("重新扫描", { cast.discover() }, compact = true)
    }
}

@Composable
internal fun MobileIptvChannelDialog(model: IptvPresenter, onDismiss: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    var number by rememberSaveable { mutableStateOf("") }
    MobileLazyPanel("电视源与频道", onDismiss) {
        item("source-choices", "sources") { MobileIptvSourceChoices(model) }
        item("channel-number", "input") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IrisCapsuleInput(
                    value = number,
                    onValueChange = { ch -> number = ch.filter { it.isDigit() } },
                    modifier = Modifier.weight(1f),
                    placeholder = "输入频道号",
                    onSubmit = { number.toIntOrNull()?.let { model.selectNumber(it); onDismiss() } },
                )
                LiquidGlassButton("换台", { number.toIntOrNull()?.let(model::selectNumber); onDismiss() }, enabled = number.toIntOrNull() != null, style = LiquidGlassButtonStyle.Accent)
            }
        }
        state.groups.forEachIndexed { groupIndex, group ->
            val name = group.text("name")
            item("heading-$groupIndex-$name", "heading") { MobileTitle(group.displayName()) }
            val channels = group.items("channels").distinctBy { it.channelId() }
            itemsIndexed(channels, key = { _, ch -> "$groupIndex-$name-${ch.channelId()}" }, contentType = { _, _ -> "channel" }) { idx, channel ->
                val selected = state.selection?.text("channelId") == channel.channelId() && state.selection?.text("sourceId") == state.sourceId
                MobileChannelRow(idx, channel, selected, state.epg.takeIf { selected }, "") {
                    state.sourceId?.let { model.selectChannel(it, name, channel.channelId()) }
                    onDismiss()
                }
            }
        }
    }
}

@Composable
internal fun MobileRemoveIptvSourceDialog(model: IptvPresenter, id: String, onDismiss: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    MobilePanel("删除电视源？", onDismiss) {
        state.sources.firstOrNull { it.text("sourceId", it.text("id")) == id }?.let { Text(it.displayName()) }
        LiquidGlassButton("删除电视源", { model.removeSource(id); onDismiss() }, style = LiquidGlassButtonStyle.Danger)
    }
}

@Composable
internal fun MobileAddIptvSourceDialog(model: IptvPresenter, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var epg by rememberSaveable { mutableStateOf("") }
    MobilePanel("添加电视源", onDismiss) {
        IrisCapsuleInput(name, { name = it }, placeholder = "名称（如：运营商高清源）")
        IrisCapsuleInput(url, { url = it }, placeholder = "M3U 或 TVBox 订阅地址")
        IrisCapsuleInput(epg, { epg = it }, placeholder = "节目单 EPG 地址（可选）")
        LiquidGlassButton("添加", { model.addSource(name, url, epg); onDismiss() }, enabled = name.isNotBlank() && url.isNotBlank(), style = LiquidGlassButtonStyle.Primary)
    }
}

internal fun JsonObject.channelId() = text("channelId", text("id", child("key").text("channelId")))
