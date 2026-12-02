package app.irisoptic.uimobile

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.IrisCustomLiveChannel
import app.irisoptic.featurestate.IrisUiState
import uniffi.iris_ffi.FfiEpgGuide
import uniffi.iris_ffi.FfiLiveChannel

@Composable
fun LiveTabScreen(
    state: IrisUiState,
    onLoadLiveChannels: (sourceUrl: String?) -> Unit,
    onSelectLiveGroup: (Int) -> Unit,
    onPlayLiveChannel: (name: String, url: String, group: String, headers: Map<String, String>) -> Unit,
    onAddCustomChannel: (name: String, url: String) -> Unit,
    onRemoveCustomChannel: (url: String) -> Unit,
    onOpenSourceSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var selectedSourceUrl by rememberSaveable(state.activeConfig?.id) { mutableStateOf<String?>(null) }
    var selectingCustomGroup by rememberSaveable { mutableStateOf(false) }
    var autoLoadedConfigId by rememberSaveable { mutableStateOf<String?>(null) }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val activeConfigId = state.activeConfig?.id ?: "__none__"
    LaunchedEffect(state.coreReady, activeConfigId) {
        if (state.coreReady && autoLoadedConfigId != activeConfigId) {
            autoLoadedConfigId = activeConfigId
            if (state.liveGroups.isEmpty() && !state.liveLoading) onLoadLiveChannels(selectedSourceUrl)
        }
    }

    val groupLabels = remember(state.liveGroups) {
        state.liveGroups.map { it.name.ifBlank { "默认分组" } } + IrisCustomLiveChannel.DEFAULT_GROUP
    }
    val customGroupIndex = state.liveGroups.size
    val effectiveSelectedGroupIdx = when {
        state.liveGroups.isEmpty() -> 0
        selectingCustomGroup -> customGroupIndex
        else -> state.selectedLiveGroupIndex.coerceIn(0, state.liveGroups.lastIndex)
    }
    val showingCustom = state.liveGroups.isEmpty() || effectiveSelectedGroupIdx == customGroupIndex
    val activeGroup = if (!showingCustom) state.liveGroups.getOrNull(effectiveSelectedGroupIdx) else null
    val nowMs = remember(state.liveEpgGuide, effectiveSelectedGroupIdx, state.liveGroups.size) { System.currentTimeMillis() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = navBottom + 104.dp),
    ) {
        item(key = "live_header", contentType = "live_header") {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("电视直播", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = IrisTracking.heading, color = palette.tx)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val refreshInteractions = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier.size(36.dp).pressScale(refreshInteractions, pressedScale = 0.94f)
                            .irisGlass(IrisGlassVariant.Surface, CircleShape).clip(CircleShape)
                            .clickable(refreshInteractions, indication = null, enabled = !state.liveLoading, role = Role.Button, onClickLabel = "刷新直播频道") {
                                onLoadLiveChannels(selectedSourceUrl)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.liveLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent)
                        else Icon(Icons.Rounded.Refresh, "刷新直播源", Modifier.size(18.dp), tint = palette.tx)
                    }
                    val addInteractions = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier.size(36.dp).pressScale(addInteractions, pressedScale = 0.94f)
                            .irisGlass(IrisGlassVariant.Surface, CircleShape).clip(CircleShape)
                            .clickable(addInteractions, indication = null, role = Role.Button, onClickLabel = "添加自定义频道") {
                                showAddDialog = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Add, "添加自定义频道", Modifier.size(18.dp), tint = palette.tx)
                    }
                }
            }
        }

        if (state.liveSources.size > 1) {
            item(key = "live_sources", contentType = "live_sources") {
                val activeUrl = selectedSourceUrl ?: state.liveSources.first().url
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    state.liveSources.forEach { src ->
                        MobileChipButton(
                            label = src.name.ifBlank { "直播源" },
                            selected = src.url == activeUrl,
                            onClick = {
                                selectedSourceUrl = src.url
                                selectingCustomGroup = false
                                onLoadLiveChannels(src.url)
                            },
                        )
                    }
                }
            }
        }

        item(key = "live_groups", contentType = "live_groups") {
            LiveGroupTabs(
                items = groupLabels,
                selectedIndex = effectiveSelectedGroupIdx,
                onSelect = { idx ->
                    if (idx == customGroupIndex) selectingCustomGroup = true
                    else {
                        selectingCustomGroup = false
                        onSelectLiveGroup(idx)
                    }
                },
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        if (state.liveLoading && state.liveGroups.isEmpty() && !showingCustom) {
            item(key = "live_loading", contentType = "live_status") { LoadingBlock("正在解析直播频道列表…") }
        }

        if (state.liveError != null && !showingCustom) {
            item(key = "live_error", contentType = "live_status") {
                Box(Modifier.padding(bottom = 12.dp)) {
                    EmptyStateCard(
                        title = "未加载到直播源",
                        subtitle = state.liveError.orEmpty(),
                        actionLabel = if (state.configs.isEmpty()) "导入多仓配置" else "重试加载",
                        onAction = { if (state.configs.isEmpty()) onOpenSourceSheet() else onLoadLiveChannels(selectedSourceUrl) },
                    )
                }
            }
        }

        if (showingCustom) {
            if (state.customLiveChannels.isEmpty()) {
                item(key = "custom_empty", contentType = "live_status") {
                    EmptyStateCard(
                        title = "暂无自定义频道",
                        subtitle = if (state.liveError != null) "${state.liveError}\n点击右上角「+」即可添加 M3U8 / FLV / RTMP 直播地址。" else "点击右上角「+」即可添加个人常看的 M3U8 / FLV / RTMP 直播流。",
                        actionLabel = "添加自定义频道",
                        onAction = { showAddDialog = true },
                    )
                }
            } else {
                val total = state.customLiveChannels.size
                itemsIndexed(
                    items = state.customLiveChannels,
                    key = { idx, ch -> "custom:$idx:${ch.url}" },
                    contentType = { _, _ -> "live_custom_channel" },
                ) { index, ch ->
                    LiveChannelRow(
                        index = index, total = total, number = (index + 1).toString().padStart(2, '0'),
                        name = ch.name, subtitle = extractHostOrScheme(ch.url),
                        onPlay = { onPlayLiveChannel(ch.name, ch.url, ch.group, emptyMap()) },
                        onRemove = { onRemoveCustomChannel(ch.url) },
                    )
                }
            }
        } else if (activeGroup != null) {
            if (activeGroup.channels.isEmpty()) {
                item(key = "group_empty", contentType = "live_status") { EmptyStateCard("该分组暂无频道", "可切换其他分组或点击右上角刷新直播源。") }
            } else {
                val total = activeGroup.channels.size
                itemsIndexed(
                    items = activeGroup.channels,
                    key = { idx, ch -> "${activeGroup.name}:$idx:${ch.name}" },
                    contentType = { _, _ -> "live_channel" },
                ) { index, channel ->
                    val primaryStream = channel.streams.firstOrNull()
                    val epgNow = remember(state.liveEpgGuide, channel, nowMs) { resolveCurrentEpgTitle(state.liveEpgGuide, channel, nowMs) }
                    val subtitle = buildList {
                        if (!epgNow.isNullOrBlank()) add(epgNow)
                        if (channel.streams.size > 1) add("${channel.streams.size} 条路线")
                        if (isEmpty()) add(primaryStream?.url?.let(::extractHostOrScheme) ?: "实时直播")
                    }.joinToString(" · ")

                    LiveChannelRow(
                        index = index, total = total, number = (index + 1).toString().padStart(2, '0'),
                        name = channel.name.ifBlank { "频道 ${index + 1}" }, subtitle = subtitle, enabled = primaryStream != null,
                        onPlay = {
                            primaryStream?.let { stream ->
                                onPlayLiveChannel(channel.name, stream.url, activeGroup.name, stream.headers.associate { it.name to it.value })
                            }
                        },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddCustomLiveChannelDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { name, url ->
                onAddCustomChannel(name, url)
                selectingCustomGroup = true
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun LiveGroupTabs(items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    val palette = IrisTheme.palette
    val hairline = palette.line
    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val stroke = 1.dp.toPx()
                val y = size.height - stroke / 2f
                drawLine(hairline, Offset(0f, y), Offset(size.width, y), stroke)
            }
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val interactions = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier.width(IntrinsicSize.Max).clickable(interactions, indication = null, role = Role.Tab) { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, Modifier.padding(bottom = 10.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) palette.tx else palette.tx3, maxLines = 1)
                if (selected) IrisPrismUnderline(height = 2.5.dp, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun LiveChannelRow(
    index: Int,
    total: Int,
    number: String,
    name: String,
    subtitle: String,
    enabled: Boolean = true,
    onPlay: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val palette = IrisTheme.palette
    val topRadius = if (index == 0) 16.dp else 0.dp
    val bottomRadius = if (index == total - 1) 16.dp else 0.dp
    val shape = RoundedCornerShape(topStart = topRadius, topEnd = topRadius, bottomStart = bottomRadius, bottomEnd = bottomRadius)
    Box(Modifier.fillMaxWidth().clip(shape).background(palette.bgElev.copy(alpha = 0.88f)).padding(horizontal = 14.dp)) {
        IrisHairlineRow(
            title = name,
            subtitle = subtitle,
            leading = { Text(number, style = IrisTypography.caption.merge(TabularNums), color = palette.tx3) },
            trailing = {
                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Rounded.DeleteOutline, "删除频道 $name", tint = palette.tx3, modifier = Modifier.size(18.dp))
                    }
                }
                val playInteractions = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier.size(36.dp).pressScale(playInteractions, pressedScale = 0.94f)
                        .irisGlass(IrisGlassVariant.Surface, CircleShape).clip(CircleShape)
                        .clickable(playInteractions, indication = null, enabled = enabled, role = Role.Button, onClickLabel = "播放 $name", onClick = onPlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                }
            },
            onClick = onPlay,
            enabled = enabled,
            showDivider = index < total - 1,
        )
    }
}

@Composable
private fun AddCustomLiveChannelDialog(onDismiss: () -> Unit, onConfirm: (name: String, url: String) -> Unit) {
    val palette = IrisTheme.palette
    val fieldColors = irisOutlinedTextFieldColors()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.sheetBg,
        titleContentColor = palette.tx,
        textContentColor = palette.tx2,
        title = { Text("添加自定义直播频道", style = IrisTypography.sectionTitle, color = palette.tx) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("频道名称") },
                    placeholder = { Text("例如：CCTV-1 综合") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("直播流地址") },
                    placeholder = { Text("https://...m3u8 或 rtmp://...") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            MobilePrimaryButton(
                onClick = { onConfirm(name.trim(), url.trim()) },
                enabled = name.isNotBlank() && url.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text("保存", style = IrisTypography.caption.copy(fontWeight = FontWeight.SemiBold, color = palette.priTx))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = palette.tx2) }
        },
    )
}

private fun resolveCurrentEpgTitle(guide: FfiEpgGuide?, channel: FfiLiveChannel, nowMs: Long): String? {
    if (guide == null || guide.programs.isEmpty()) return null
    val candidates = buildSet {
        channel.tvgId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
        channel.name.trim().takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
    }
    if (candidates.isEmpty()) return null
    val matchedIds = guide.channels.filter { ch ->
        ch.id.lowercase() in candidates || ch.displayNames.any { it.trim().lowercase() in candidates }
    }.mapTo(HashSet()) { it.id }
    matchedIds.addAll(candidates)
    return guide.programs.firstOrNull { prog ->
        (prog.channelId in matchedIds || prog.channelId.lowercase() in matchedIds) && nowMs in prog.startMs..prog.endMs
    }?.title?.takeIf { it.isNotBlank() }
}

private fun extractHostOrScheme(url: String): String =
    runCatching {
        val parsed = Uri.parse(url.trim())
        parsed.host?.takeIf { it.isNotBlank() } ?: parsed.scheme?.uppercase() ?: "自定义流"
    }.getOrDefault("自定义流")
