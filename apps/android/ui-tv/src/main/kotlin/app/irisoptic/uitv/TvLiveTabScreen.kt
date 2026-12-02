package app.irisoptic.uitv

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.IrisCinemaButton
import app.irisoptic.designsystem.IrisCinemaButtonVariant
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.IrisTypography
import app.irisoptic.designsystem.irisGlass
import app.irisoptic.designsystem.tabularNums
import app.irisoptic.featurestate.IrisCustomLiveChannel
import app.irisoptic.featurestate.IrisUiState
import kotlinx.coroutines.delay
import uniffi.iris_ffi.FfiLiveStreamCandidate

@Composable
internal fun TvLiveTabScreen(
    state: IrisUiState,
    onLoadLiveChannels: (sourceUrl: String?) -> Unit,
    onSelectLiveGroup: (Int) -> Unit,
    onPlayLiveChannel: (name: String, url: String, group: String, headers: Map<String, String>) -> Unit,
    onAddCustomChannel: (name: String, url: String) -> Unit,
    onRemoveCustomChannel: (url: String) -> Unit,
    onOpenSourceDrawer: () -> Unit,
    modifier: Modifier = Modifier,
    onActiveChannelChange: (String?) -> Unit = {},
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var selectedSourceUrl by rememberSaveable(state.activeConfig?.id) { mutableStateOf<String?>(null) }
    var selectingCustomGroup by rememberSaveable { mutableStateOf(false) }
    var autoLoadedConfigId by rememberSaveable { mutableStateOf<String?>(null) }
    var previewIndex by rememberSaveable { mutableIntStateOf(0) }
    var digitBuffer by remember { mutableStateOf("") }
    var zapNotice by remember { mutableStateOf<String?>(null) }

    val activeConfigId = state.activeConfig?.id ?: "__none__"
    LaunchedEffect(state.coreReady, activeConfigId) {
        if (state.coreReady && autoLoadedConfigId != activeConfigId) {
            autoLoadedConfigId = activeConfigId
            if (state.liveGroups.isEmpty() && !state.liveLoading) {
                onLoadLiveChannels(selectedSourceUrl)
            }
        }
    }

    val groupLabels = remember(state.liveGroups) {
        state.liveGroups.map { it.name.ifBlank { "默认分组" } } + IrisCustomLiveChannel.DEFAULT_GROUP
    }
    val customGroupIndex = state.liveGroups.size
    val effectiveGroupIdx = when {
        state.liveGroups.isEmpty() -> 0
        selectingCustomGroup -> customGroupIndex
        else -> state.selectedLiveGroupIndex.coerceIn(0, state.liveGroups.lastIndex)
    }
    val showingCustom = state.liveGroups.isEmpty() || effectiveGroupIdx == customGroupIndex
    val activeGroup = if (!showingCustom) state.liveGroups.getOrNull(effectiveGroupIdx) else null
    val nowMs = remember(state.liveEpgGuide, effectiveGroupIdx, state.liveGroups.size) { System.currentTimeMillis() }

    val channels = remember(activeGroup, showingCustom, state.customLiveChannels, state.liveEpgGuide, nowMs) {
        if (showingCustom) {
            state.customLiveChannels.mapIndexed { idx, ch ->
                TvLiveDisplayItem(
                    number = (idx + 1).toString().padStart(3, '0'),
                    name = ch.name,
                    group = ch.group,
                    url = ch.url,
                    headers = emptyMap(),
                    epgNow = null,
                    epgNext = null,
                    routeHint = extractLiveHostOrScheme(ch.url),
                    isCustom = true,
                    playable = ch.url.isNotBlank(),
                )
            }
        } else {
            activeGroup?.channels.orEmpty().mapIndexed { idx, ch ->
                val primary: FfiLiveStreamCandidate? = ch.streams.firstOrNull()
                val (nowTitle, nextTitle) = resolveTvEpgPrograms(state.liveEpgGuide, ch, nowMs)
                val hint = buildList {
                    if (ch.streams.size > 1) add("${ch.streams.size} 线")
                    primary?.url?.let { add(extractLiveHostOrScheme(it)) }
                }.joinToString(" · ").ifBlank { "实时流" }
                TvLiveDisplayItem(
                    number = (idx + 1).toString().padStart(3, '0'),
                    name = ch.name.ifBlank { "频道 ${idx + 1}" },
                    group = activeGroup?.name.orEmpty(),
                    url = primary?.url.orEmpty(),
                    headers = primary?.headers?.associate { it.name to it.value }.orEmpty(),
                    epgNow = nowTitle,
                    epgNext = nextTitle,
                    routeHint = hint,
                    isCustom = false,
                    playable = primary != null && primary.url.isNotBlank(),
                )
            }
        }
    }

    LaunchedEffect(effectiveGroupIdx, channels.size) {
        previewIndex = if (channels.isEmpty()) 0 else previewIndex.coerceIn(0, channels.lastIndex)
    }

    fun jumpByDigits(digits: String) {
        val targetNumber = digits.toIntOrNull()
        val index = if (targetNumber != null) targetNumber - 1 else -1
        if (index in channels.indices) {
            previewIndex = index
            val ch = channels[index]
            if (ch.playable) {
                onPlayLiveChannel(ch.name, ch.url, ch.group, ch.headers)
            }
            zapNotice = null
        } else if (digits.isNotEmpty()) {
            zapNotice = "未找到频道 $digits"
        }
    }

    LaunchedEffect(digitBuffer) {
        if (digitBuffer.isEmpty()) return@LaunchedEffect
        delay(1_200L)
        val pending = digitBuffer
        digitBuffer = ""
        jumpByDigits(pending)
    }

    LaunchedEffect(zapNotice) {
        if (zapNotice == null) return@LaunchedEffect
        delay(2_000L)
        zapNotice = null
    }

    val activeChannel = channels.getOrNull(previewIndex)
    LaunchedEffect(activeChannel?.name) {
        onActiveChannelChange(activeChannel?.name)
    }
    val listState = rememberLazyListState()

    TvPageEntrance(
        modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (showAddDialog) return@onPreviewKeyEvent false
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val digit = mapTvNumberKey(event)
                if (digit != null) {
                    digitBuffer = (digitBuffer + digit).take(4)
                    zapNotice = null
                    true
                } else if (digitBuffer.isNotEmpty() && (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
                    val pending = digitBuffer
                    digitBuffer = ""
                    jumpByDigits(pending)
                    true
                } else {
                    false
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 48.dp, end = 48.dp, top = 16.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            TvLiveStageHero(
                channel = activeChannel,
                digitBuffer = digitBuffer,
                zapNotice = zapNotice,
                liveSources = state.liveSources.map { it.name.ifBlank { "直播源" } to it.url },
                selectedSourceUrl = selectedSourceUrl ?: state.liveSources.firstOrNull()?.url,
                liveLoading = state.liveLoading,
                liveError = if (!showingCustom) state.liveError else null,
                hasConfigs = state.configs.isNotEmpty(),
                onPlay = {
                    activeChannel?.takeIf { it.playable }?.let {
                        onPlayLiveChannel(it.name, it.url, it.group, it.headers)
                    }
                },
                onSelectSource = { url ->
                    selectedSourceUrl = url
                    selectingCustomGroup = false
                    previewIndex = 0
                    onLoadLiveChannels(url)
                },
                onRefresh = { onLoadLiveChannels(selectedSourceUrl) },
                onOpenAddCustom = { showAddDialog = true },
                onRemoveCustom = { url -> onRemoveCustomChannel(url) },
                onOpenSourceDrawer = onOpenSourceDrawer,
                modifier = Modifier.weight(7f).fillMaxHeight(),
            )

            TvLiveEpgGlassPanel(
                groupLabels = groupLabels,
                selectedGroupIndex = effectiveGroupIdx,
                channels = channels,
                previewIndex = previewIndex,
                listState = listState,
                loading = state.liveLoading && channels.isEmpty(),
                error = if (!showingCustom) state.liveError else null,
                onSelectGroup = { idx ->
                    previewIndex = 0
                    if (idx == customGroupIndex) {
                        selectingCustomGroup = true
                    } else {
                        selectingCustomGroup = false
                        onSelectLiveGroup(idx)
                    }
                },
                onPreviewChannel = { idx -> previewIndex = idx },
                onPlayChannel = { ch ->
                    if (ch.playable) onPlayLiveChannel(ch.name, ch.url, ch.group, ch.headers)
                },
                onOpenAddCustom = { showAddDialog = true },
                modifier = Modifier.weight(5f).fillMaxHeight(),
            )
        }
    }

    if (showAddDialog) {
        TvAddLiveChannelModal(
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
private fun TvLiveStageHero(
    channel: TvLiveDisplayItem?,
    digitBuffer: String,
    zapNotice: String?,
    liveSources: List<Pair<String, String>>,
    selectedSourceUrl: String?,
    liveLoading: Boolean,
    liveError: String?,
    hasConfigs: Boolean,
    onPlay: () -> Unit,
    onSelectSource: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenAddCustom: () -> Unit,
    onRemoveCustom: (String) -> Unit,
    onOpenSourceDrawer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = IrisTheme.palette
    Column(
        modifier = modifier.padding(bottom = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (digitBuffer.isNotEmpty() || zapNotice != null) {
                Box(
                    modifier = Modifier.irisGlass(IrisGlassVariant.Cinema, CircleShape),
                ) {
                    Text(
                        text = if (digitBuffer.isNotEmpty()) "数字选台：$digitBuffer · 1.2s 后跳转" else zapNotice.orEmpty(),
                        style = IrisTypography.label.tabularNums(),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }
            if (liveSources.size > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    liveSources.forEach { (name, url) ->
                        val active = url == selectedSourceUrl
                        IrisCinemaButton(
                            onClick = { onSelectSource(url) },
                            variant = if (active) IrisCinemaButtonVariant.PrimaryWhite else IrisCinemaButtonVariant.CinemaGlass,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = name,
                                style = IrisTypography.caption.copy(fontWeight = FontWeight.Medium),
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Radio, null, Modifier.size(16.dp), tint = palette.cinemaAccent)
                Text(
                    text = if (channel != null) "CH ${channel.number} · 正在直播" else "正在直播",
                    style = IrisTypography.label.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold).tabularNums(),
                    color = palette.cinemaAccent,
                    maxLines = 1,
                )
            }

            Text(
                text = channel?.name ?: when {
                    liveLoading -> "正在加载直播频道…"
                    liveError != null -> "直播源暂不可用"
                    else -> "直播剧场"
                },
                style = IrisTypography.tvHero.copy(fontSize = 62.sp, lineHeight = 64.sp),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = when {
                    channel != null && !channel.epgNow.isNullOrBlank() -> "正在播出：${channel.epgNow}"
                    channel != null -> "实时直播流 · ${channel.group.ifBlank { "默认分组" }}"
                    liveError != null -> liveError
                    else -> "按遥控器数字键 0-9 可快速跳转频道，方向键浏览节目单"
                },
                style = IrisTypography.body.copy(fontSize = 21.sp, lineHeight = 29.sp),
                color = Color.White.copy(alpha = 0.90f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val statusDetail = if (channel != null) {
                listOfNotNull(
                    channel.routeHint,
                    channel.epgNext?.let { "下档 $it" },
                ).joinToString(" · ")
            } else {
                "支持 M3U8 / FLV / 自定义直播流"
            }
            Text(
                text = statusDetail,
                style = IrisTypography.label.copy(fontSize = 14.5.sp).tabularNums(),
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (channel != null && channel.playable) {
                    IrisCinemaButton(
                        onClick = onPlay,
                        variant = IrisCinemaButtonVariant.PrimaryWhite,
                        modifier = Modifier.height(52.dp),
                        contentPadding = PaddingValues(horizontal = 32.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                        Text("全屏沉浸观看", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                } else if (liveError != null && !hasConfigs) {
                    IrisCinemaButton(
                        onClick = onOpenSourceDrawer,
                        variant = IrisCinemaButtonVariant.PrimaryWhite,
                        modifier = Modifier.height(52.dp),
                        contentPadding = PaddingValues(horizontal = 28.dp),
                    ) {
                        Text("导入多仓配置", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }

                IrisCinemaButton(
                    onClick = onRefresh,
                    variant = IrisCinemaButtonVariant.CinemaGlass,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(17.dp))
                    Text(if (liveLoading) "刷新中…" else "刷新频道", style = IrisTypography.label)
                }

                IrisCinemaButton(
                    onClick = onOpenAddCustom,
                    variant = IrisCinemaButtonVariant.CinemaGlass,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(17.dp))
                    Text("自定义频道", style = IrisTypography.label)
                }

                if (channel?.isCustom == true) {
                    IrisCinemaButton(
                        onClick = { onRemoveCustom(channel.url) },
                        variant = IrisCinemaButtonVariant.CinemaGlass,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(17.dp))
                        Text("移除", style = IrisTypography.label)
                    }
                }
            }
        }
    }
}

private fun mapTvNumberKey(event: KeyEvent): Char? = when (event.key) {
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    else -> null
}
