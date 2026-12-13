package app.irisoptic.uimobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

private fun PlaybackState.panelSlice(includeStats: Boolean): PlaybackState = copy(
    engine = engine.copy(
        positionMs = 0L,
        seekWindow = null,
        stats = if (includeStats) engine.stats else PlayerStats(),
    ),
)

@Composable
internal fun MobilePlayerPanel(model: IrisAppViewModel, panel: PlayerPanel, close: () -> Unit) {
    when (panel) {
        PlayerPanel.CHANNELS -> return MobileIptvChannelDialog(model.iptv, close)
        PlayerPanel.LINES -> return MobilePlayerLines(model.iptv, close)
        PlayerPanel.ROOMS, PlayerPanel.QUALITY -> return MobileLivePlayerPanel(model.live, panel, close)
        PlayerPanel.CAST -> return MobileCastPicker(model.cast, close)
        else -> Unit
    }
    val includeStats = panel == PlayerPanel.INFO
    val playback by remember(model.playback, includeStats) {
        model.playback.state.map { it.panelSlice(includeStats) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.playback.state.value.panelSlice(includeStats))
    val presenter = model.playback
    when (panel) {
        PlayerPanel.EPISODES -> MobilePlayerEpisodes(model, playback, close)
        PlayerPanel.TRACKS -> MobilePanel("音轨、字幕与视频轨", close) {
            TrackChoices("视频轨", playback.engine.videoTracks, presenter::selectVideoTrack)
            TrackChoices("音轨", playback.engine.audioTracks, presenter::selectAudioTrack)
            TrackChoices("字幕", playback.engine.subtitleTracks, presenter::selectSubtitleTrack)
            if (playback.engine.videoTracks.isEmpty() && playback.engine.audioTracks.isEmpty() && playback.engine.subtitleTracks.isEmpty()) {
                IrisEmptyState("暂无可切换轨道")
            }
        }
        PlayerPanel.SPEED -> MobilePanel("播放倍速", close) {
            MobileActions {
                listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f).forEach { speed ->
                    MobileChip("${speed}×", playback.engine.playbackSpeed == speed) { presenter.setSpeed(speed) }
                }
            }
        }
        PlayerPanel.ASPECT -> MobilePanel("画面比例", close) {
            MobileActions {
                VideoAspectMode.entries.forEach { mode ->
                    MobileChip(aspectLabel(mode), playback.engine.aspectMode == mode) { presenter.setAspectMode(mode) }
                }
            }
        }
        PlayerPanel.DANMAKU -> MobilePanel("弹幕设置", close) { MobileDanmakuSettings(presenter, playback) }
        PlayerPanel.INFO -> MobilePanel("播放信息与设置", close) {
            Text(playerInfo(playback), style = MaterialTheme.typography.bodyMedium)
            ToggleSetting("播放信息常显", playback.showInformation) { presenter.setInformation(it) }
            MobileTitle("播放引擎")
            MobileActions {
                PlayerEngineKind.entries.forEach { kind ->
                    MobileChip(if (kind == PlayerEngineKind.EXO) "ExoPlayer" else "mpv", playback.engine.engineKind == kind) {
                        presenter.switchEngine(kind)
                    }
                }
            }
        }
        else -> Unit
    }
}

internal fun aspectLabel(mode: VideoAspectMode) = when (mode) {
    VideoAspectMode.FIT -> "适应"
    VideoAspectMode.FILL -> "填充"
    VideoAspectMode.RATIO_16_9 -> "16:9"
    VideoAspectMode.RATIO_4_3 -> "4:3"
    VideoAspectMode.RATIO_239 -> "2.39:1"
}

@Composable
private fun MobileDanmakuSettings(model: PlaybackPresenter, state: PlaybackState) {
    val style = state.danmakuStyle
    ToggleSetting("显示弹幕", state.danmaku, model::setDanmaku)
    Text("字号 · ${style.fontSizeSp.toInt()}sp", style = MaterialTheme.typography.labelMedium, color = IrisTheme.tokens.textSecondary)
    MobileActions {
        listOf(15f to "小", 17f to "标准", 21f to "大", 25f to "特大").forEach { (size, label) ->
            MobileChip(label, kotlin.math.abs(style.fontSizeSp - size) < 1f) { model.updateDanmakuStyle(style.copy(fontSizeSp = size)) }
        }
    }
    DanmakuSlider("不透明度 · ${(style.opacity * 100).toInt()}%", style.opacity, .15f..1f) { model.updateDanmakuStyle(style.copy(opacity = it)) }
    Text("显示区域", style = MaterialTheme.typography.labelMedium, color = IrisTheme.tokens.textSecondary)
    MobileActions {
        listOf(.25f to "顶部 1/4", .45f to "半屏", .75f to "3/4 屏", 1f to "全屏").forEach { (area, label) ->
            MobileChip(label, kotlin.math.abs(style.areaRatio - area) < .06f) { model.updateDanmakuStyle(style.copy(areaRatio = area)) }
        }
    }
    DanmakuSlider("滚动速度 · ${"%.2f".format(style.speedFactor)}×", style.speedFactor, .5f..2f) { model.updateDanmakuStyle(style.copy(speedFactor = it)) }
}

@Composable
private fun DanmakuSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = IrisTheme.tokens.textSecondary)
        Slider(value.coerceIn(range), change, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = IrisTheme.accent.fg, activeTrackColor = IrisTheme.accent.solid, inactiveTrackColor = IrisTheme.accent.tint),
            modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TrackChoices(label: String, tracks: List<TrackOption>, select: (String?) -> Unit) {
    if (tracks.isEmpty()) return
    MobileTitle(label)
    MobileActions {
        LiquidGlassButton(if (label == "字幕") "关闭字幕" else "自动", { select(null) }, compact = true)
        tracks.forEach { track -> MobileChip(track.label, track.selected) { select(track.id) } }
    }
}

@Composable
private fun MobilePlayerEpisodes(model: IrisAppViewModel, playback: PlaybackState, close: () -> Unit) {
    val detail by remember(model.sourceSearch) {
        model.sourceSearch.state.map { it.detail }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.sourceSearch.state.value.detail)
    val lines = detail?.takeIf { it.child("mediaKey") == playback.target.child("mediaKey") }?.items("lines").orEmpty()
    MobilePanel("选集与换线", close) {
        MobileEpisodeChoices(lines, playback.target.text("lineKey"), switch = { model.sourceSearch.switchLine(it); close() }) { line, episode ->
            model.sourceSearch.selectEpisode(line, episode, playback.target.text("historyScope", "drama"))
            close()
        }
        ToggleSetting("自动连播", playback.autoNext) { model.playback.setAutoNext(it) }
    }
}

@Composable
private fun MobilePlayerLines(model: IptvPresenter, close: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val selected = state.selection
    val lines = state.snapshots[selected?.text("sourceId")]?.items("groups")?.asSequence()?.flatMap { it.items("channels").asSequence() }
        ?.firstOrNull { it.channelId() == selected?.text("channelId") }?.items("lines").orEmpty()
    MobilePanel("频道线路", close) {
        if (lines.isEmpty()) IrisEmptyState("暂无其他线路")
        lines.forEachIndexed { index, line ->
            MobileChip(line.text("name", "线路 ${index + 1}"), selected?.number("lineIndex") == index.toLong()) { model.selectLine(index); close() }
        }
    }
}

@Composable
private fun MobileLivePlayerPanel(model: LivePresenter, panel: PlayerPanel, close: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val active = state.room?.takeIf { it.isMobileLiveRoom() }
    if (panel == PlayerPanel.QUALITY) {
        val qualities = active?.items("qualities").orEmpty()
        MobilePanel("直播清晰度", close) {
            if (qualities.isEmpty()) IrisEmptyState("暂无其他清晰度")
            qualities.forEach { quality ->
                val needsLogin = quality.bool("requiresAuth") && active?.text("platform") == "bilibili" &&
                    state.accounts.none { it.text("platform") == "bilibili" }
                MobileRow(quality.displayName(), if (needsLogin) "需要哔哩哔哩登录" else "") {
                    if (needsLogin) model.startQrLogin() else active?.let { model.enterRoom(it, quality.text("id")) }
                    close()
                }
            }
        }
    } else {
        val rooms = state.rooms.filter { it.isMobileLiveRoom() && it.text("platform") == active?.text("platform") && it.mobileKey() != active?.mobileKey() }
            .distinctBy { it.mobileKey() }
        MobileLazyPanel("原地换房", close) {
            if (rooms.isEmpty()) item("empty-rooms", "status") { IrisEmptyState("当前平台暂无其他直播") }
            items(rooms, key = { it.mobileKey() }, contentType = { "live-room" }) { room ->
                MobileRow(room.displayName(), room.text("anchorName")) { model.enterRoom(room); close() }
            }
        }
    }
}

@Composable
private fun MobileCastPicker(cast: CastPresenter, close: () -> Unit) {
    val state by cast.state.collectAsStateWithLifecycle()
    LaunchedEffect(cast) { cast.discover() }
    MobilePanel("投屏到局域网设备", close) {
        state.error?.let { IrisStatusBanner(it.message, tone = IrisStatusTone.Error) }
        if (state.devices.isEmpty()) IrisEmptyState("暂无可用设备", description = "请确认电视和手机连接到同一局域网。")
        state.devices.forEach { device ->
            MobileRow(device.displayName(), device.text("kindLabel", device.text("ip"))) {
                cast.start(device.text("id", device.text("deviceId")))
                close()
            }
        }
        LiquidGlassButton("重新扫描", { cast.discover() }, compact = true)
    }
}

private data class MobileResolutionPlaybackSlice(
    val coreRequestId: Long,
    val engineRequestId: Long,
    val scene: PlaybackScene?,
    val ambiguousEpisodes: List<JsonObject>,
    val target: JsonObject,
)

private data class MobileResolutionSourceSlice(
    val selection: JsonObject?,
    val files: List<JsonObject>,
)

private fun PlaybackState.resolutionSlice() = MobileResolutionPlaybackSlice(
    coreRequestId = coreState.number("requestId"),
    engineRequestId = engine.requestId,
    scene = scene,
    ambiguousEpisodes = ambiguousEpisodes,
    target = target,
)

private fun SourceSearchState.resolutionSlice() = MobileResolutionSourceSlice(selection = selection, files = files)

@Composable
internal fun MobilePlaybackResolution(model: IrisAppViewModel) {
    val playback by remember(model.playback) {
        model.playback.state.map { it.resolutionSlice() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.playback.state.value.resolutionSlice())
    val source by remember(model.sourceSearch) {
        model.sourceSearch.state.map { it.resolutionSlice() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.sourceSearch.state.value.resolutionSlice())
    var dismissed by rememberSaveable(playback.coreRequestId, playback.engineRequestId) { mutableStateOf(false) }
    if (dismissed || playback.scene != PlaybackScene.VOD) return
    if (playback.ambiguousEpisodes.isNotEmpty()) MobilePanel("选择对应剧集", { dismissed = true }) {
        playback.ambiguousEpisodes.forEach { episode ->
            MobileRow(episode.text("episodeName", episode.displayName())) { model.playback.chooseAmbiguousEpisode(episode) }
        }
    } else if (source.selection == playback.target && source.files.isNotEmpty()) {
        MobileFileChoices(model.sourceSearch, source.files) { dismissed = true }
    }
}
