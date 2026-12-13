package app.irisoptic.uitv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.VideoAspectMode
import kotlinx.serialization.json.JsonObject

internal fun IptvState.currentChannel(): TvChannel? {
    val current = selection ?: return null
    return copy(sourceId = current.text("sourceId")).channels().find { it.matches(current) }
}

@Composable
internal fun TvPlayerPanelContent(
    panel: TvPlayerPanel,
    model: IrisAppViewModel,
    state: PlaybackState,
    iptv: IptvState,
    openPanel: (TvPlayerPanel) -> Unit,
    dismiss: () -> Unit,
) {
    when (panel) {
        TvPlayerPanel.CHANNELS, TvPlayerPanel.SOURCES -> TvPlayerChannelPanel(panel, model, iptv, openPanel, dismiss)
        TvPlayerPanel.LINES -> TvIptvLinesDrawer(model, iptv, dismiss)
        TvPlayerPanel.EPISODES -> TvPlayerEpisodesDrawer(model, state, dismiss)
        TvPlayerPanel.VOD_LINES -> TvVodLinesDrawer(model, state, openPanel, dismiss)
        TvPlayerPanel.OPTIONS -> TvPlayerOptionsDrawer(model, state, openPanel, dismiss)
        TvPlayerPanel.ROOMS, TvPlayerPanel.QUALITY -> TvLivePlayerDrawer(panel, model, dismiss)
        TvPlayerPanel.TRACKS -> TvTrackDrawer(model.playback, state, dismiss)
        TvPlayerPanel.DANMAKU -> TvDanmakuDrawer(model.playback, state, dismiss)
        TvPlayerPanel.STATS -> TvPlayerStatsDialog(model, state, dismiss)
    }
}

@Composable
private fun TvIptvLinesDrawer(model: IrisAppViewModel, iptv: IptvState, dismiss: () -> Unit) {
    val lines = iptv.currentChannel()?.value?.items("lines").orEmpty()
    val currentIdx = iptv.selection?.number("lineIndex")?.toInt() ?: 0
    val initial: Any = if (lines.isNotEmpty()) currentIdx.coerceIn(0, lines.lastIndex) else "iptv-line-empty"
    TvDrawer("选择电视线路", dismiss, initial) {
        if (lines.isEmpty()) {
            TvAction("当前频道暂无切换线路", id = "iptv-line-empty", onClick = dismiss)
        } else {
            lines.forEachIndexed { index, line ->
                TvAction(
                    line.text("name", "线路 ${index + 1}"),
                    Modifier.fillMaxWidth(),
                    id = index,
                    selected = index == currentIdx,
                ) {
                    model.iptv.selectLine(index)
                    dismiss()
                }
            }
        }
    }
}

@Composable
private fun TvPlayerChannelPanel(
    panel: TvPlayerPanel,
    model: IrisAppViewModel,
    iptv: IptvState,
    openPanel: (TvPlayerPanel) -> Unit,
    dismiss: () -> Unit,
) {
    val current = iptv.currentChannel()
    val channels = (if (panel == TvPlayerPanel.CHANNELS && current != null) iptv.copy(sourceId = current.source) else iptv).channels()
    val initial: Any = when {
        panel == TvPlayerPanel.SOURCES -> "iptv-source" to (iptv.sourceId ?: "")
        current != null -> current.key
        channels.isNotEmpty() -> channels.first().key
        else -> "switch-sources"
    }
    val list = rememberLazyListState(channels.indexOfFirst { it.key == initial }.coerceAtLeast(0))
    TvDrawer(if (panel == TvPlayerPanel.SOURCES) "切换电视源" else "频道与换源", dismiss, initial) {
        if (panel == TvPlayerPanel.CHANNELS && iptv.sources.size > 1) {
            TvAction("切换电视源（共 ${iptv.sources.size} 个）", id = "switch-sources") {
                openPanel(TvPlayerPanel.SOURCES)
            }
        }
        if (panel == TvPlayerPanel.SOURCES) TvIptvSourceChoices(iptv, model.iptv)
        TvEpg(iptv.epg)
        if (channels.isEmpty()) Text("此源暂无频道")
        else LazyColumn(
            Modifier.height(270.dp).fillMaxWidth(),
            state = list,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(5.dp),
        ) {
            items(channels, key = { it.key }) { channel ->
                TvChannelAction(channel, channel.matches(iptv.selection)) {
                    channel.play(model.iptv)
                    dismiss()
                }
            }
        }
    }
}

@Composable
private fun TvVodLinesDrawer(
    model: IrisAppViewModel,
    state: PlaybackState,
    openPanel: (TvPlayerPanel) -> Unit,
    dismiss: () -> Unit,
) {
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val detail = source.detail?.takeIf { it.mediaKey() == state.target.mediaKey() }
    val lines = detail?.items("lines").orEmpty()
    val currentKey = state.target.text("lineKey")
    val initial: Any = currentKey.takeIf { key -> lines.any { it.text("lineKey") == key } }
        ?.let { "swline" to it }
        ?: lines.firstOrNull()?.let { "swline" to it.text("lineKey") }
        ?: "vod-line-empty"
    TvDrawer("切换播放线路", dismiss, initial) {
        Text(
            "同集可定位线路将从当前进度无缝续播；集数编排不同时交由你选集；故障线保留上次进度。",
            color = IrisTheme.tokens.textSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        if (lines.isEmpty()) {
            TvAction("当前片源暂无其他线路", id = "vod-line-empty", onClick = dismiss)
        } else {
            lines.forEach { line ->
                val lineKey = line.text("lineKey")
                val title = line.text("lineName", line.tvName())
                val quality = line.text("qualityTier")
                val epCount = line.items("episodes").size
                val desc = listOfNotNull(
                    quality.ifBlank { null },
                    if (epCount > 0) "共 $epCount 集" else null,
                    if (line.bool("exactEpisodeMap", true)) "同集无缝续播" else "需手动选集",
                ).joinToString(" · ")
                TvAction(
                    title,
                    Modifier.fillMaxWidth(),
                    id = "swline" to lineKey,
                    selected = lineKey == currentKey,
                    description = desc,
                ) {
                    model.sourceSearch.switchLine(line)
                    dismiss()
                }
            }
        }
    }
}

@Composable
private fun TvPlayerEpisodesDrawer(model: IrisAppViewModel, state: PlaybackState, dismiss: () -> Unit) {
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val detail = source.detail?.takeIf { it.mediaKey() == state.target.mediaKey() }
    val lines = detail?.items("lines").orEmpty()
    val currentLine = lines.find { it.text("lineKey") == state.target.text("lineKey") } ?: lines.firstOrNull()
    val episodes = currentLine?.items("episodes").orEmpty()
    val selectedEpKey = state.target.text("episodeKey")
    val initial: Any = when {
        state.ambiguousEpisodes.isNotEmpty() -> "ambig" to 0
        currentLine != null && selectedEpKey.isNotBlank() && episodes.any { it.text("episodeKey") == selectedEpKey } ->
            currentLine.text("lineKey") to selectedEpKey
        currentLine != null && episodes.isNotEmpty() -> currentLine.text("lineKey") to episodes.first().text("episodeKey")
        else -> "ep-empty"
    }
    TvDrawer(if (state.ambiguousEpisodes.isNotEmpty()) "请选择同一集" else "选择剧集", dismiss, initial) {
        if (state.ambiguousEpisodes.isNotEmpty()) {
            Text("不同线路集数编排不一致，请手动确认需要续播的集数：", color = IrisTheme.tokens.textSecondary)
            state.ambiguousEpisodes.forEachIndexed { index, episode ->
                TvAction(episode.text("episodeName", episode.tvName()), Modifier.fillMaxWidth(), id = "ambig" to index) {
                    model.playback.chooseAmbiguousEpisode(episode)
                    dismiss()
                }
            }
        } else if (currentLine == null || episodes.isEmpty()) {
            TvAction("暂无可选剧集", id = "ep-empty", onClick = dismiss)
        } else {
            val siteName = detail?.text("siteName", state.target.text("siteName")).orEmpty()
            val lineName = currentLine.text("lineName", currentLine.tvName())
            Text(
                listOfNotNull(siteName.ifBlank { null }, lineName.ifBlank { null }, "共 ${episodes.size} 集").joinToString(" · "),
                color = IrisTheme.tokens.textSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            val index = episodes.indexOfFirst { it.text("episodeKey") == selectedEpKey }
            val previous = episodes.getOrNull(index - 1)
            val next = if (index >= 0) episodes.getOrNull(index + 1) else null
            val scope = state.target.text("historyScope", "drama")
            if (previous != null || next != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvAction("上一集", id = "ep-prev", enabled = previous != null) {
                        previous?.let { model.sourceSearch.selectEpisode(currentLine, it, scope); dismiss() }
                    }
                    TvAction("下一集", id = "ep-next", enabled = next != null) {
                        next?.let { model.sourceSearch.selectEpisode(currentLine, it, scope); dismiss() }
                    }
                }
            }
            TvEpisodePicker(currentLine, selected = selectedEpKey) { episode ->
                model.sourceSearch.selectEpisode(currentLine, episode, scope)
                dismiss()
            }
        }
    }
}

@Composable
private fun TvPlayerOptionsDrawer(
    model: IrisAppViewModel,
    state: PlaybackState,
    openPanel: (TvPlayerPanel) -> Unit,
    dismiss: () -> Unit,
) {
    val playback = model.playback
    val initial: Any = if (state.scene == PlaybackScene.VOD) "speed" to state.engine.playbackSpeed else state.engine.aspectMode
    TvDrawer("画质 · 比例与设置", dismiss, initial) {
        if (state.scene == PlaybackScene.VOD) {
            TvTitle("倍速")
            TvActions {
                listOf(.75f, 1f, 1.25f, 1.5f, 2f).forEach { rate ->
                    TvAction("${rate}×", id = "speed" to rate, selected = rate == state.engine.playbackSpeed) { playback.setSpeed(rate) }
                }
            }
        }
        TvTitle("画面比例")
        TvActions {
            val labels = listOf("适应", "填满", "16:9", "4:3", "2.39:1")
            VideoAspectMode.entries.forEachIndexed { index, mode ->
                TvAction(labels[index], id = mode, selected = mode == state.engine.aspectMode) { playback.setAspectMode(mode) }
            }
        }
        TvAction(tvToggleLabel("播放信息常显", state.showInformation), id = "information") { playback.setInformation(!state.showInformation) }
        if (state.scene == PlaybackScene.VOD) {
            TvAction(tvToggleLabel("自动连播", state.autoNext), id = "auto-next") { playback.setAutoNext(!state.autoNext) }
        }
        if (state.scene in listOf(PlaybackScene.VOD, PlaybackScene.LIVE)) {
            TvAction(tvToggleLabel("弹幕", state.danmaku), id = "danmaku") { playback.setDanmaku(!state.danmaku) }
        }
        TvTitle("播放内核")
        TvActions {
            PlayerEngineKind.entries.forEach { engine ->
                TvAction(engine.tvLabel(), id = engine, selected = engine == state.engine.engineKind) { playback.switchEngine(engine) }
            }
        }
        TvAction("查看详细流统计", id = "open-stats") { openPanel(TvPlayerPanel.STATS) }
    }
}

@Composable
private fun TvPlayerStatsDialog(model: IrisAppViewModel, state: PlaybackState, dismiss: () -> Unit) {
    val stats = state.engine.stats
    val res = if (stats.videoWidth != null && stats.videoHeight != null) "${stats.videoWidth}×${stats.videoHeight}" else "未上报"
    val codecs = "${stats.videoCodec ?: "未上报"} / ${stats.audioCodec ?: "未上报"}"
    val fps = stats.fps?.let { "%.1f fps".format(it) } ?: "未上报"
    val decode = when (stats.hwDecode) {
        true -> "硬件加速 (HW)"
        false -> "软件解码 (SW)"
        null -> "未上报"
    }
    val bufSec = "%.1fs".format((stats.bufferedDurationMs ?: 0L) / 1000.0)
    val bitrate = stats.mediaBitrateBps?.let { "${it / 1000} kbps" } ?: "码率未上报"
    val speed = stats.downloadBytesPerSec?.let {
        if (it >= 1_048_576) "%.1f MB/s".format(it / 1_048_576.0) else "%.0f KB/s".format(it / 1024.0)
    } ?: if (stats.isLocalFile) "本地文件" else "未公开测速"
    val transport = "$speed · ${state.engine.engineKind.tvLabel()}"
    val tiles = listOf(
        "实际解码分辨率" to res,
        "视频 / 音频编码" to codecs,
        "输出帧率" to fps,
        "解码方式" to decode,
        "缓冲与码率" to "$bufSec · $bitrate",
        "网络传输与渲染后端" to transport,
    )
    TvDialog("详细播放技术指标", dismiss, initial = "st-always", showCloseButton = false) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (label, value) ->
                        Column(
                            Modifier.weight(1f)
                                .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(label, color = IrisTheme.tokens.textSecondary, fontSize = 12.sp)
                            Text(value, color = IrisTheme.tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvAction(tvToggleLabel("信息常显", state.showInformation), id = "st-always") {
                model.playback.setInformation(!state.showInformation)
            }
            TvAction("关闭", id = "st-close", onClick = dismiss)
        }
    }
}

internal fun IrisAppViewModel.enterTvLiveRoom(room: JsonObject, qualityId: String? = null) {
    val wasFullscreen = playback.state.value.fullscreen
    live.enterRoom(room, qualityId)
    if (wasFullscreen) playback.setFullscreen(true)
}

@Composable
private fun TvLivePlayerDrawer(panel: TvPlayerPanel, model: IrisAppViewModel, dismiss: () -> Unit) {
    val live by model.live.state.collectAsStateWithLifecycle()
    val room = live.room
    val rooms = live.rooms.filter { it.roomKey().first in tvLivePlatforms }.distinctBy { it.roomKey() }
    val quality = panel == TvPlayerPanel.QUALITY
    val options = room?.items("qualities").orEmpty()
    val initial: Any = if (quality) {
        options.firstOrNull()?.let { "quality" to it.text("id", it.text("qualityId")) } ?: "quality-empty"
    } else {
        room?.roomKey()?.takeIf { k -> rooms.any { it.roomKey() == k } } ?: rooms.firstOrNull()?.roomKey() ?: "room-empty"
    }
    TvDrawer(if (quality) "清晰度" else "切换房间", dismiss, initial) {
        if (quality) {
            if (options.isEmpty()) TvAction("当前房间暂无可选清晰度", id = "quality-empty", onClick = dismiss)
            options.forEach { item ->
                val id = item.text("id", item.text("qualityId"))
                TvAction(item.tvName(), Modifier.fillMaxWidth(), id = "quality" to id, enabled = id.isNotBlank()) {
                    room?.let { model.enterTvLiveRoom(it, id) }
                    dismiss()
                }
            }
        } else if (rooms.isEmpty()) {
            TvAction("暂无可切换房间", id = "room-empty", onClick = dismiss)
        } else {
            LazyColumn(Modifier.height(340.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(rooms, key = { it.roomKey().toString() }) { item ->
                    TvAction(
                        item.tvName(),
                        Modifier.fillMaxWidth(),
                        id = item.roomKey(),
                        selected = item.roomKey() == room?.roomKey(),
                        description = tvLivePlatforms[item.roomKey().first].orEmpty(),
                    ) {
                        model.enterTvLiveRoom(item)
                        dismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun TvTrackDrawer(playback: PlaybackPresenter, state: PlaybackState, dismiss: () -> Unit) {
    val firstAudio = state.engine.audioTracks.firstOrNull()?.let { "audio" to it.id }
    val initial: Any = firstAudio ?: "subtitles-off"
    TvDrawer("音轨 · 字幕", dismiss, initial) {
        TvTitle("音轨")
        if (state.engine.audioTracks.isEmpty()) Text("暂无可选音轨", color = IrisTheme.tokens.textSecondary)
        state.engine.audioTracks.forEach { track ->
            TvAction(track.label, Modifier.fillMaxWidth(), id = "audio" to track.id, selected = track.selected) {
                playback.selectAudioTrack(track.id)
            }
        }
        TvTitle("字幕")
        TvAction("关闭字幕", Modifier.fillMaxWidth(), id = "subtitles-off", selected = state.engine.subtitleTracks.none { it.selected }) {
            playback.selectSubtitleTrack(null)
        }
        state.engine.subtitleTracks.forEach { track ->
            TvAction(track.label, Modifier.fillMaxWidth(), id = "subtitle" to track.id, selected = track.selected) {
                playback.selectSubtitleTrack(track.id)
            }
        }
    }
}

@Composable
private fun TvDanmakuDrawer(playback: PlaybackPresenter, state: PlaybackState, dismiss: () -> Unit) {
    val style = state.danmakuStyle
    TvDrawer("弹幕样式", dismiss, initial = "danmaku-enabled") {
        TvAction(tvToggleLabel("弹幕", state.danmaku), id = "danmaku-enabled") { playback.setDanmaku(!state.danmaku) }
        TvDanmakuChoices("字号", listOf(15f, 20f, 26f), style.fontSizeSp, { "${it.toInt()} sp" }) {
            playback.updateDanmakuStyle(style.copy(fontSizeSp = it))
        }
        TvDanmakuChoices("透明度", listOf(.35f, .65f, .9f), style.opacity, { "${(it * 100).toInt()}%" }) {
            playback.updateDanmakuStyle(style.copy(opacity = it))
        }
        TvDanmakuChoices("显示区域", listOf(.25f, .45f, .85f), style.areaRatio, { "${(it * 100).toInt()}%" }) {
            playback.updateDanmakuStyle(style.copy(areaRatio = it))
        }
        TvDanmakuChoices("滚动速度", listOf(.75f, 1f, 1.5f), style.speedFactor, { "${it}×" }) {
            playback.updateDanmakuStyle(style.copy(speedFactor = it))
        }
    }
}

@Composable
private fun TvDanmakuChoices(title: String, options: List<Float>, selected: Float, label: (Float) -> String, change: (Float) -> Unit) {
    TvTitle(title)
    TvActions { options.forEach { value -> TvAction(label(value), id = title to value, selected = value == selected) { change(value) } } }
}

@Composable
internal fun TvEpisodePicker(line: JsonObject, selected: String? = null, open: (JsonObject) -> Unit) {
    val episodes = line.items("episodes")
    val lineId = line.text("lineKey")
    var descending by rememberSaveable(lineId) { mutableStateOf(false) }
    var page by rememberSaveable(lineId) {
        mutableIntStateOf((episodes.indexOfFirst { it.text("episodeKey") == selected }.coerceAtLeast(0)) / 24)
    }
    val pages = (episodes.size + 23) / 24
    if (pages == 0) return
    val visible = page.coerceIn(0, pages - 1)
    val ordered = if (descending) episodes.asReversed() else episodes
    TvActions {
        if (episodes.size > 4) {
            TvAction(if (descending) "倒序 ↓" else "正序 ↑", id = lineId to "order", selected = descending) {
                descending = !descending
                page = 0
            }
        }
        if (pages > 1) {
            repeat(pages) { index ->
                val start = index * 24 + 1
                TvAction("$start–${minOf(start + 23, episodes.size)}", id = lineId to index, selected = index == visible) { page = index }
            }
        }
    }
    val visibleEpisodes = ordered.drop(visible * 24).take(24)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        visibleEpisodes.chunked(4).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { episode ->
                    val id = episode.text("episodeKey")
                    key(id) {
                        TvAction(
                            episode.text("episodeName", episode.tvName()),
                            Modifier.weight(1f),
                            id = lineId to id,
                            selected = id == selected,
                        ) { open(episode) }
                    }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

internal fun PlayerEngineKind.tvLabel() = if (this == PlayerEngineKind.EXO) "Media3" else "mpv"
internal fun tvToggleLabel(label: String, enabled: Boolean) = "$label · ${if (enabled) "开" else "关"}"
