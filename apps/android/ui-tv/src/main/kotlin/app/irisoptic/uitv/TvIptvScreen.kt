package app.irisoptic.uitv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import java.text.DateFormat
import java.util.Date

internal data class TvChannel(val source: String, val group: String, val value: JsonObject) {
    val id get() = value.channelId()
    val key: String get() = obj("sourceId" to source, "groupName" to group, "channelId" to id).toString()
    fun matches(selection: JsonObject?) = selection?.text("sourceId") == source && selection.text("groupName") == group && selection.text("channelId") == id
    fun play(presenter: IptvPresenter) = presenter.selectChannel(source, group, id)
}

internal fun IptvState.channels() = groups.flatMap { group ->
    group.items("channels").map { TvChannel(sourceId.orEmpty(), group.text("name"), it) }
}.distinctBy { it.key }

@Composable
internal fun TvIptvScreen(model: IrisAppViewModel) {
    val state by model.iptv.state.collectAsStateWithLifecycle()
    val playback by model.playback.state.collectAsStateWithLifecycle()
    var showSources by remember { mutableStateOf(false) }
    var showLines by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var digits by remember { mutableStateOf("") }
    var autoPlayed by remember { mutableStateOf(false) }
    val allChannels = remember(state.sourceId, state.groups) { state.channels() }

    LaunchedEffect(state.selection, state.lastConfirmed, allChannels.isNotEmpty()) {
        if (autoPlayed || playback.scene == PlaybackScene.IPTV) return@LaunchedEffect
        val target = state.selection ?: state.lastConfirmed
        if (target != null && target.text("channelId").isNotBlank()) {
            autoPlayed = true
            model.iptv.selectChannel(target.text("sourceId"), target.text("groupName"), target.text("channelId"), target.number("lineIndex", 0).toInt())
        } else if (state.sources.isNotEmpty() && allChannels.isNotEmpty()) {
            autoPlayed = true
            allChannels.first().play(model.iptv)
        }
    }
    fun commitDigits() {
        TvPlayerKeyHandler.channelNumber(digits)?.let(model.iptv::selectNumber)
        digits = ""
    }
    LaunchedEffect(digits) {
        if (digits.isNotBlank()) { delay(1200); commitDigits() }
    }

    val currentChannel = allChannels.find { it.matches(state.selection) } ?: allChannels.firstOrNull()
    val activeSource = state.sources.firstOrNull { it.sourceId() == state.sourceId }
    Box(
        Modifier.fillMaxSize().padding(top = 104.dp, start = 56.dp, end = 56.dp, bottom = 32.dp).onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            if (key.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            val digit = key.tvDigit()
            if (digit != null) {
                if (key.repeatCount == 0) digits = TvPlayerKeyHandler.appendDigit(digits, digit)
                true
            } else if (digits.isNotBlank() && key.tvPlayerKey() == TvPlayerKey.CONFIRM) {
                commitDigits(); true
            } else false
        },
    ) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1.38f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.sourceId?.let(state.refreshErrors::get)?.let { IrisStatusBanner(it.message, tone = IrisStatusTone.Warning) }
                TvIptvStageWindow(model, playback, state, currentChannel, activeSource?.tvName().orEmpty(), Modifier.fillMaxWidth().weight(1f, fill = false).aspectRatio(16f / 9f))
                TvIptvBelowBar(model, playback, state.epg, currentChannel) { showLines = true }
            }
            TvIptvGuide(state, model.iptv, allChannels, activeSource, Modifier.weight(1f).fillMaxHeight(),
                openManager = { showSources = true }, addSource = { showAdd = true }) { ch ->
                if (ch.matches(state.selection) && playback.scene == PlaybackScene.IPTV) model.playback.setFullscreen(true)
                else ch.play(model.iptv)
            }
        }
        if (digits.isNotEmpty()) {
            LiquidGlassSurface(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp), shape = RoundedCornerShape(18.dp), tier = LiquidGlassTier.SLAB) {
                Column(Modifier.padding(horizontal = 22.dp, vertical = 12.dp), horizontalAlignment = Alignment.End) {
                    Text("频道直选", color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.labelSmall)
                    Text(digits, fontSize = 42.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
    if (showLines && currentChannel != null) {
        val currentIdx = state.selection?.number("lineIndex")?.toInt() ?: 0
        TvDrawer("切换频道线路 · ${currentChannel.value.tvName()}", { showLines = false }, initial = "tv-line" to currentIdx) {
            currentChannel.value.items("lines").forEachIndexed { idx, line ->
                TvAction(line.text("name", "线路 ${idx + 1}"), Modifier.fillMaxWidth(), id = "tv-line" to idx, selected = idx == currentIdx) {
                    model.iptv.selectLine(idx)
                    showLines = false
                }
            }
        }
    }
    if (showSources) TvIptvSourcesManagerDialog(state, model.iptv, { showSources = false }) { showSources = false; showAdd = true }
    if (showAdd) TvAddIptvSource(model.iptv) { showAdd = false }
}

@Composable
private fun TvIptvStageWindow(model: IrisAppViewModel, playback: PlaybackState, state: IptvState, channel: TvChannel?, sourceName: String, modifier: Modifier) {
    val handle = rememberTvFocusHandle("tv-stage-box")
    val focused by handle.focus
    val shape = RoundedCornerShape(22.dp)
    val rim = remember { Brush.linearGradient(listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.24f))) }
    val chNum = (channel?.value?.number("number", 1) ?: 1).toString().padStart(2, '0')
    val currentEpg = state.epg.child("current").text("title")
    Box(
        modifier.then(handle.modifier).clip(shape).background(Color(0xFF050507))
            .then(if (focused) Modifier.border(2.dp, rim, shape) else Modifier)
            .clickable(remember { MutableInteractionSource() }, null, enabled = channel != null || playback.scene == PlaybackScene.IPTV, role = Role.Button) {
                if (playback.scene == PlaybackScene.IPTV) model.playback.setFullscreen(true)
                else channel?.play(model.iptv)
            },
    ) {
        if (playback.scene == PlaybackScene.IPTV) TvInlinePlayer(model, Modifier.matchParentSize())
        else if (state.loading && channel == null) IrisSkeletonBox(Modifier.matchParentSize(), 22.dp)
        else Text(if (channel != null) "正在准备频道…" else "电视预览", Modifier.align(Alignment.Center), color = Color.White.copy(alpha = 0.72f))
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.clip(CircleShape).background(Color(0xAD08080C)).padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (channel != null) Text("CH $chNum", color = Color(0xFF4DE0C5), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                Text(sourceName, color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
            TvMicroBadge("数字键 0-9 直选频道")
        }
        if (channel != null) Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xC8060609))))
                .padding(start = 18.dp, end = 64.dp, top = 26.dp, bottom = 13.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(channel?.value?.tvName().orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (currentEpg.isNotBlank()) "正在播出：$currentEpg" else "暂无节目单（仍可正常观看）",
                    color = Color.White.copy(alpha = 0.74f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("按确认或点击全屏", color = Color.White.copy(alpha = 0.76f), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun TvIptvBelowBar(model: IrisAppViewModel, playback: PlaybackState, epg: JsonObject, channel: TvChannel?, openLines: () -> Unit) {
    val current = epg.child("current")
    val next = epg.child("next")
    LiquidGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), tier = LiquidGlassTier.GLASS) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    if (current.isNotEmpty()) current.tvName() else "${channel?.value?.tvName().orEmpty()} · 暂无节目单",
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (current.isNotEmpty()) TvProgrammeProgress(current)
                Text(
                    listOfNotNull(formatInlineTelemetry(playback), next.takeIf { it.isNotEmpty() }?.let { "下档：${it.tvName()}" }).joinToString(" · "),
                    color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvAction("全屏看台", id = "tv-go-full", selected = true) {
                    if (playback.scene == PlaybackScene.IPTV) model.playback.setFullscreen(true) else channel?.play(model.iptv)
                }
                TvAction("切换线路", id = "tv-lines-btn", enabled = (channel?.value?.items("lines")?.size ?: 0) > 1, onClick = openLines)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvIptvGuide(
    state: IptvState,
    presenter: IptvPresenter,
    allChannels: List<TvChannel>,
    activeSource: JsonObject?,
    modifier: Modifier,
    openManager: () -> Unit,
    addSource: () -> Unit,
    play: (TvChannel) -> Unit,
) {
    var group by remember(state.sourceId) { mutableStateOf<String?>(null) }
    val channels = remember(allChannels, group) { allChannels.filter { group == null || it.group == group } }
    val channelsLoading = state.loading || state.sourceId in state.refreshing
    val focus = LocalTvFocus.current
    val channelIndex = channels.indexOfFirst { it.key == focus?.pending }
    val list = rememberLazyListState(channelIndex.coerceAtLeast(0))
    LaunchedEffect(focus, channelIndex) { if (channelIndex >= 0 && focus?.pending != null) list.scrollToItem(channelIndex) }
    val refreshedAt = state.sourceId?.let(state.lastRefreshedAt::get)
    val refreshedLabel = remember(refreshedAt) {
        if (refreshedAt != null) "更新 ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(refreshedAt))}" else "手动刷新"
    }

    LiquidGlassSurface(modifier, shape = RoundedCornerShape(26.dp), tier = LiquidGlassTier.SLAB) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.sources, key = { it.sourceId() }) { src ->
                        val id = src.sourceId()
                        TvAction(src.tvName(), id = "iptv-source" to id, selected = id == state.sourceId) { presenter.showSource(id) }
                    }
                }
                TvOrb("订阅源管理", IrisIcons.Settings, "tv-source-mgr", 38.dp, onClick = openManager)
            }
            if (state.groups.size > 1) {
                LazyRow(
                    Modifier.fillMaxWidth().focusProperties {
                        exit = { if (it == FocusDirection.Left || it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
                    },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item("all") { TvAction("全部 (${allChannels.size})", id = "all-groups", selected = group == null) { group = null } }
                    items(state.groups.distinctBy { it.text("name") }, key = { it.text("name") }) { entry ->
                        val id = entry.text("name")
                        TvAction("$id (${entry.items("channels").size})", id = "group" to id, selected = id == group) { group = id }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 25.dp), verticalArrangement = Arrangement.spacedBy(6.dp), state = list) {
                    when {
                        channels.isNotEmpty() -> itemsIndexed(channels, key = { _, ch -> ch.key }) { idx, channel ->
                            TvIptvGuideRow(channel, idx + 1, channel.matches(state.selection), activeSource?.tvName().orEmpty()) { play(channel) }
                        }
                        channelsLoading -> item("channels-loading") { IrisSkeletonCardRows(6, 60.dp) }
                        state.sources.isEmpty() -> item("channels-no-source") { TvIptvNoSource(addSource) }
                        else -> item("channels-empty") { IrisEmptyState("当前订阅源暂无频道") }
                    }
                }
                Box(Modifier.fillMaxWidth().height(25.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, IrisTheme.tokens.canvas.copy(alpha = 0.78f)))))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (channelsLoading && allChannels.isEmpty()) "正在加载频道…" else "共 ${allChannels.size} 个频道 · $refreshedLabel",
                    color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelSmall)
                Text("0–9 直选台", color = IrisTheme.tokens.textMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TvIptvNoSource(addSource: () -> Unit) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("添加电视订阅源", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
        Text("支持添加多个 M3U 或 TVBox 电视源，各源独立保留原分组、频道与备用线路，仅在你手动刷新时更新目录。",
            color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodyLarge)
        TvAction("添加电视源订阅", id = "tv-empty-add", selected = true, onClick = addSource)
    }
}

@Composable
private fun TvIptvGuideRow(channel: TvChannel, fallbackNum: Int, selected: Boolean, sourceName: String, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle(channel.key)
    val focused by handle.focus
    val tokens = IrisTheme.tokens
    val reduced = IrisTheme.motion.reduced
    val num = channel.value.number("number", fallbackNum.toLong()).toString().padStart(2, '0')
    val name = channel.value.tvName()
    val lines = channel.value.items("lines").size.coerceAtLeast(1)
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        focused -> tokens.focusBg
        selected -> IrisTheme.accent.tint
        else -> Color.Transparent
    }
    Row(
        Modifier.fillMaxWidth().then(handle.modifier).graphicsLayer {
            val s = if (focused && !reduced) 1.03f else 1f
            scaleX = s; scaleY = s
        }.clip(shape).background(bg, shape)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(num, color = if (focused) tokens.focusInk else IrisTheme.accent.fg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(if (focused) tokens.focusInk.copy(alpha = 0.12f) else tokens.infoBg),
            contentAlignment = Alignment.Center) {
            Text(name.take(2), color = if (focused) tokens.focusInk else tokens.textPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, color = if (focused) tokens.focusInk else tokens.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(channel.value.text("currentProgram").ifBlank { "${channel.group} · $sourceName" },
                color = if (focused) tokens.focusInk.copy(alpha = 0.72f) else tokens.textMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${lines}线", color = if (focused) tokens.focusInk else IrisTheme.accent.fg, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.clip(CircleShape).background(if (focused) tokens.focusInk.copy(alpha = 0.12f) else IrisTheme.accent.tint).padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

@Composable
private fun TvIptvSourcesManagerDialog(state: IptvState, presenter: IptvPresenter, dismiss: () -> Unit, openAdd: () -> Unit) {
    TvDialog("电视订阅源管理", dismiss, initial = "tsm-add") {
        Text("仅在手动刷新时更新目录；坏源刷新失败时保留原有效频道。", color = IrisTheme.tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
        TvAction("+ 添加电视源", id = "tsm-add", selected = true, onClick = openAdd)
        state.sources.forEach { src ->
            val id = src.sourceId()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(src.tvName(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TvAction(if (id in state.refreshing) "刷新中" else "刷新", id = "tsm-ref" to id, enabled = id !in state.refreshing) { presenter.refreshSource(id) }
                TvAction("移除", id = "tsm-rm" to id) { presenter.removeSource(id) }
            }
        }
    }
}

@Composable
internal fun TvIptvSourceChoices(state: IptvState, presenter: IptvPresenter) {
    TvActions {
        state.sources.forEach { source ->
            val id = source.sourceId()
            TvAction(source.tvName(), id = "iptv-source" to id, selected = id == state.sourceId) { presenter.showSource(id) }
        }
    }
}

@Composable
internal fun TvChannelAction(channel: TvChannel, selected: Boolean, click: () -> Unit) {
    val lines = channel.value.items("lines").size
    TvAction("${channel.value.text("number")} ${channel.value.tvName()}".trim(), Modifier.fillMaxWidth(), id = channel.key,
        selected = selected, description = if (lines > 1) "${channel.group} · $lines 条线路" else channel.group, onClick = click)
}

@Composable
internal fun TvEpg(epg: JsonObject) {
    val current = epg.child("current")
    if (current.isNotEmpty()) {
        Text("正在播出 · ${current.tvName()}")
        TvProgrammeProgress(current)
    }
    epg.child("next").takeIf(JsonObject::isNotEmpty)?.let { Text("下一档 · ${it.tvName()}") }
}

@Composable
private fun TvProgrammeProgress(programme: JsonObject) {
    val start = programme.number("startAtMs")
    val end = programme.number("endAtMs")
    if (end <= start) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(start, end) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    LinearProgressIndicator(progress = { ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f) },
        modifier = Modifier.widthIn(max = 650.dp).fillMaxWidth(), color = IrisTheme.accent.solid)
}

@Composable
internal fun TvAddIptvSource(presenter: IptvPresenter, dismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var epg by remember { mutableStateOf("") }
    TvDialog("添加电视源", dismiss, initial = TvFieldFocus("名称（如：运营商高清源）")) {
        TvField("名称（如：运营商高清源）", name, { name = it })
        TvField("M3U 或 TVBox 订阅地址", url, { url = it })
        TvField("节目单地址（可选）", epg, { epg = it })
        TvAction("添加", id = "add-submit", enabled = name.isNotBlank() && url.isNotBlank()) { presenter.addSource(name, url, epg); dismiss() }
    }
}
