package app.irisoptic.uitv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.engine.VideoAspectMode
import kotlinx.serialization.json.JsonObject

private val vodSpeedRates = listOf(.75f, 1f, 1.25f, 1.5f, 2f)

@Composable
internal fun BoxScope.TvPlayerHud(model: IrisAppViewModel, ui: TvPlayerUiState, state: PlaybackState, exit: () -> Unit) {
    val live by model.live.state.collectAsStateWithLifecycle()
    val iptv by model.iptv.state.collectAsStateWithLifecycle()
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val playing = state.engine.isPlaying
    val toggle = { if (playing) model.playback.pause() else model.playback.play() }
    val scene = state.scene ?: PlaybackScene.VOD

    Box(Modifier.matchParentSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(alpha = .74f), .34f to Color.Transparent,
        .60f to Color.Transparent, 1f to Color.Black.copy(alpha = .84f),
    )))

    TvPlayerTopOsd(model, ui, state, scene, live, iptv, exit, Modifier.align(Alignment.TopCenter))

    val showCenterOrbs = scene != PlaybackScene.IPTV &&
        state.engine.phase in setOf(PlaybackPhase.PLAYING, PlaybackPhase.PAUSED, PlaybackPhase.ENDED)
    if (showCenterOrbs) {
        TvTransport(model, state, source, Modifier.align(BiasAlignment(0f, -0.18f)), toggle)
    }

    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (scene) {
            PlaybackScene.VOD, PlaybackScene.RECEIVER -> TvPlayerTimeline(state, ui, toggle)
            PlaybackScene.LIVE -> TvLiveOsdStrip(state, live)
            PlaybackScene.IPTV -> TvIptvOsdEpgStrip(iptv)
        }
        TvPlayerIslands(state, ui, model, live, iptv, source, exit)
    }
}

@Composable
private fun TvPlayerTopOsd(
    model: IrisAppViewModel,
    ui: TvPlayerUiState,
    state: PlaybackState,
    scene: PlaybackScene,
    live: LiveState,
    iptv: IptvState,
    exit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = IrisTheme.accent
    val channel = iptv.currentChannel()
    val badge = when (scene) {
        PlaybackScene.VOD -> state.target.text("episodeName").takeIf(String::isNotBlank)
        PlaybackScene.IPTV -> channel?.value?.text("number")?.takeIf(String::isNotBlank)?.let { "CH ${it.padStart(2, '0')}" }
        PlaybackScene.LIVE -> "LIVE"
        PlaybackScene.RECEIVER -> "投屏接收"
    }
    val subtitle = when (scene) {
        PlaybackScene.VOD -> {
            val activeAudio = state.engine.audioTracks.firstOrNull { it.selected }?.label
            listOfNotNull(
                state.target.text("siteName").ifBlank { null },
                state.target.text("lineName").ifBlank { null },
                activeAudio?.let { "音轨：$it" },
            ).joinToString(" · ")
        }
        PlaybackScene.LIVE -> {
            val room = live.room
            listOfNotNull(
                tvLivePlatforms[room?.roomKey()?.first] ?: room?.text("platformName")?.ifBlank { null },
                room?.text("categoryName")?.ifBlank { null },
                room?.text("anchorName", room.text("host"))?.ifBlank { null },
            ).joinToString(" · ")
        }
        PlaybackScene.IPTV -> listOfNotNull(
            state.target.text("sourceName").ifBlank { null },
            state.target.text("lineName").ifBlank { null },
        ).joinToString(" · ")
        PlaybackScene.RECEIVER -> {
            val cast by model.cast.state.collectAsStateWithLifecycle()
            "来自 ${cast.senderName.ifBlank { "局域网设备" }} · ${if (state.engine.isPlaying) "播放中" else "已暂停"}"
        }
    }

    Row(
        modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 26.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TvHudOrb("退出播放", IrisIcons.Back, "pl-exit", 46.dp, 1.12f, onClick = exit)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        state.target.tvName(),
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    badge?.let {
                        Text(it, color = accent.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        TvTelemetryCapsule(state) { ui.panel = TvPlayerPanel.STATS }
    }
}

@Composable
private fun TvTelemetryCapsule(state: PlaybackState, onClick: () -> Unit) {
    val handle = rememberTvFocusHandle("pl-stats")
    val focused by handle.focus
    val motion = IrisTheme.motion
    val scale = animateFloatAsState(if (focused && !motion.reduced) 1.06f else 1f, motion.springOrFast(), label = "stats scale")
    val clock = rememberHudClock24()
    val info = formatTvTelemetry(state).ifBlank { "正在采样…" }
    val bufSec = state.engine.stats.bufferedDurationMs?.takeIf { it > 0L }?.let { "缓冲 %.1fs".format(it / 1000.0) }
    val ink = if (focused) Color(0xFF09090C) else Color.White.copy(alpha = 0.94f)
    LiquidGlassSurface(
        Modifier.then(handle.modifier).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
        CircleShape,
        forceDark = true,
        focused = focused,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(info, color = if (focused) ink else IrisTheme.accent.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            bufSec?.let { Text(it, color = ink.copy(alpha = if (focused) 0.75f else 0.65f), fontSize = 13.sp) }
            Text("|", color = ink.copy(alpha = 0.42f), fontSize = 13.sp)
            Text(clock, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TvHudOrb(
    label: String,
    icon: ImageVector,
    id: Any,
    size: Dp,
    focusScale: Float,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val handle = rememberTvFocusHandle(id)
    val focused by handle.focus
    val motion = IrisTheme.motion
    val scale = animateFloatAsState(if (focused && !motion.reduced) focusScale else 1f, motion.springOrFast(), label = "orb scale")
    val tint = if (focused) Color(0xFF09090C) else Color.White
    LiquidGlassSurface(
        Modifier.size(size).then(handle.modifier).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }.clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button, onClick = onClick),
        shape = CircleShape,
        tier = LiquidGlassTier.ORB,
        forceDark = true,
        focused = focused,
    ) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(size * 0.40f).graphicsLayer { alpha = if (enabled) 1f else 0.36f }, tint = tint)
        }
    }
}

@Composable
private fun TvTransport(
    model: IrisAppViewModel,
    state: PlaybackState,
    source: SourceSearchState,
    modifier: Modifier,
    toggle: () -> Unit,
) {
    val line = source.detail?.takeIf { it.mediaKey() == state.target.mediaKey() }?.items("lines")
        ?.find { it.text("lineKey") == state.target.text("lineKey") }
    val episodes = line?.items("episodes").orEmpty()
    val index = episodes.indexOfFirst { it.text("episodeKey") == state.target.text("episodeKey") }
    val previous = episodes.getOrNull(index - 1)
    val next = if (index >= 0) episodes.getOrNull(index + 1) else null
    fun select(episode: JsonObject?) {
        if (line != null && episode != null) model.sourceSearch.selectEpisode(line, episode, state.target.text("historyScope", "drama"))
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.scene == PlaybackScene.VOD) {
            TvHudOrb("上一集", IrisIcons.Prev, "pl-prev", 56.dp, 1.14f, enabled = previous != null) { select(previous) }
        }
        TvHudOrb(
            if (state.engine.isPlaying) "暂停" else "播放",
            if (state.engine.isPlaying) IrisIcons.Pause else IrisIcons.Play,
            "pl-play", 82.dp, 1.14f, onClick = toggle,
        )
        if (state.scene == PlaybackScene.VOD) {
            TvHudOrb("下一集", IrisIcons.Next, "pl-next", 56.dp, 1.14f, enabled = next != null) { select(next) }
        }
    }
}

@Composable
private fun TvLiveOsdStrip(state: PlaybackState, live: LiveState) {
    val room = live.room
    val platform = tvLivePlatforms[room?.roomKey()?.first] ?: room?.text("platformName").orEmpty()
    val category = room?.text("categoryName").orEmpty()
    val host = room?.text("anchorName", room.text("host")).orEmpty()
    val pop = room?.text("popularityLabel").orEmpty()
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.background(Color(0xFFF04A36).copy(alpha = 0.24f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).background(Color(0xFFF04A36), CircleShape))
                Text("LIVE", color = Color(0xFFFF9485), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text(listOfNotNull(platform.ifBlank { null }, category.ifBlank { null }, host.ifBlank { null }?.let { "主播 $it" }).joinToString(" · "),
                color = Color.White.copy(alpha = 0.84f), fontSize = 13.sp)
            if (pop.isNotBlank()) Text(pop, color = IrisTheme.accent.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        val style = state.danmakuStyle
        Text(
            if (state.danmaku) "弹幕 ${style.fontSizeSp.toInt()}sp · ${(style.opacity * 100).toInt()}%" else "弹幕 关",
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun TvIptvOsdEpgStrip(iptv: IptvState) {
    val current = iptv.epg.child("current")
    val next = iptv.epg.child("next")
    val start = current.number("startAtMs")
    val end = current.number("endAtMs")
    val progress = if (end > start) ((System.currentTimeMillis() - start).toFloat() / (end - start)).coerceIn(0f, 1f) else 1f
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (current.isNotEmpty()) "正在播出：${current.tvName()}" else "当前频道暂无节目单（实时直播中）",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            val rightText = buildString {
                val range = listOf(current.text("start"), current.text("end")).filter(String::isNotBlank).joinToString(" – ")
                append(range.ifBlank { "直播不可拖动" })
                if (next.isNotEmpty()) append(" · 下档：${next.tvName()}")
            }
            Text(rightText, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp)
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.24f))) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(IrisTheme.accent.solid, CircleShape))
        }
    }
}

@Composable
private fun TvPlayerIslands(
    state: PlaybackState,
    ui: TvPlayerUiState,
    model: IrisAppViewModel,
    live: LiveState,
    iptv: IptvState,
    source: SourceSearchState,
    exit: () -> Unit,
) {
    val scene = state.scene ?: PlaybackScene.VOD
    if (scene == PlaybackScene.RECEIVER) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            LiquidGlassSurface(shape = CircleShape, forceDark = true) {
                Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TvPlayerPill("停止接收并返回 TV 界面", id = "stop", active = true, onClick = exit)
                }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        LiquidGlassSurface(shape = CircleShape, forceDark = true) {
            Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (scene) {
                    PlaybackScene.VOD -> {
                        val lines = source.detail?.takeIf { it.mediaKey() == state.target.mediaKey() }?.items("lines").orEmpty()
                        val line = lines.find { it.text("lineKey") == state.target.text("lineKey") }
                        val epCount = line?.items("episodes")?.size ?: 0
                        val epIndex = line?.items("episodes")?.indexOfFirst { it.text("episodeKey") == state.target.text("episodeKey") } ?: -1
                        val epSub = if (epCount > 0 && epIndex >= 0) "${epIndex + 1}/$epCount" else null
                        val lineSub = line?.text("qualityTier")?.ifBlank { null } ?: state.target.text("lineName").ifBlank { null }
                        TvPlayerPill("选集", id = "pl-eps", sub = epSub, icon = IrisIcons.Grid) { ui.panel = TvPlayerPanel.EPISODES }
                        TvPlayerPill("换线", id = "pl-lines", sub = lineSub, icon = IrisIcons.Layers) { ui.panel = TvPlayerPanel.VOD_LINES }
                        val speed = state.engine.playbackSpeed
                        val speedLabel = if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed}×"
                        TvPlayerPill(speedLabel, id = "pl-speed") {
                            val idx = vodSpeedRates.indexOf(speed)
                            model.playback.setSpeed(vodSpeedRates[(idx + 1) % vodSpeedRates.size])
                        }
                        TvPlayerPill("连播:${if (state.autoNext) "开" else "关"}", id = "pl-auto", active = state.autoNext, showDot = state.autoNext) {
                            model.playback.setAutoNext(!state.autoNext)
                        }
                    }
                    PlaybackScene.LIVE -> {
                        TvPlayerPill("换房", id = "pl-live-rooms") { ui.panel = TvPlayerPanel.ROOMS }
                        TvPlayerPill("清晰度", id = "pl-live-lines", icon = IrisIcons.Layers) { ui.panel = TvPlayerPanel.QUALITY }
                        TvPlayerPill("刷新", id = "pl-live-refresh", icon = IrisIcons.Refresh) {
                            live.room?.let { model.enterTvLiveRoom(it) }
                        }
                        TvPlayerPill("最新时刻", id = "pl-backlive") {
                            live.room?.let { model.enterTvLiveRoom(it) }
                        }
                        TvPlayerPill("聊天:${if (ui.chat) "开" else "关"}", id = "pl-live-chat", active = ui.chat, showDot = ui.chat) {
                            ui.chat = !ui.chat
                        }
                    }
                    PlaybackScene.IPTV -> {
                        val chCount = iptv.channels().size
                        TvPlayerPill("频道指南", id = "pl-tv-channels", sub = chCount.takeIf { it > 0 }?.toString(), icon = IrisIcons.Tv) {
                            ui.panel = TvPlayerPanel.CHANNELS
                        }
                        TvPlayerPill("换线", id = "pl-tv-lines", icon = IrisIcons.Layers) { ui.panel = TvPlayerPanel.LINES }
                        TvPlayerPill("上一台", id = "pl-tv-prev") { model.iptv.stepChannel(-1); ui.surf++ }
                        TvPlayerPill("下一台", id = "pl-tv-next") { model.iptv.stepChannel(1); ui.surf++ }
                    }
                    PlaybackScene.RECEIVER -> Unit
                }
            }
        }
        LiquidGlassSurface(shape = CircleShape, forceDark = true) {
            Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (scene == PlaybackScene.VOD) {
                    TvPlayerPill("音轨 · 字幕", id = "pl-tracks", icon = IrisIcons.Subtitles) { ui.panel = TvPlayerPanel.TRACKS }
                }
                if (scene == PlaybackScene.VOD || scene == PlaybackScene.LIVE) {
                    TvPlayerPill("弹幕", id = "pl-dm-cfg", active = state.danmaku, showDot = state.danmaku) {
                        ui.panel = TvPlayerPanel.DANMAKU
                    }
                }
                val aspectLabel = when (state.engine.aspectMode) {
                    VideoAspectMode.FIT -> "适应"
                    VideoAspectMode.FILL -> "填满"
                    VideoAspectMode.RATIO_16_9 -> "16:9"
                    VideoAspectMode.RATIO_4_3 -> "4:3"
                    VideoAspectMode.RATIO_239 -> "2.39:1"
                }
                TvPlayerPill("画面:$aspectLabel", id = "pl-vid-cfg") { ui.panel = TvPlayerPanel.OPTIONS }
                if (scene == PlaybackScene.LIVE || scene == PlaybackScene.IPTV) {
                    TvPlayerPill(
                        if (state.muted) "静音" else "${(state.volume * 100).toInt()}%",
                        id = "pl-mute",
                        icon = if (state.muted) IrisIcons.Mute else IrisIcons.Volume,
                    ) { model.playback.setMuted(!state.muted) }
                }
                if (scene == PlaybackScene.VOD || scene == PlaybackScene.IPTV) {
                    TvPlayerPill("详情统计", id = "pl-stats-btn", icon = IrisIcons.Stats) { ui.panel = TvPlayerPanel.STATS }
                }
            }
        }
    }
}

@Composable
private fun TvPlayerPill(
    label: String,
    id: Any,
    sub: String? = null,
    icon: ImageVector? = null,
    active: Boolean = false,
    showDot: Boolean = false,
    onClick: () -> Unit,
) {
    val handle = rememberTvFocusHandle(id)
    val focused by handle.focus
    val motion = IrisTheme.motion
    val scale = animateFloatAsState(if (focused && !motion.reduced) 1.07f else 1f, motion.springOrFast(), label = "pill scale")
    val accent = IrisTheme.accent
    val bg = when {
        focused -> Color.White
        active -> accent.tint
        else -> Color.Transparent
    }
    val fg = when {
        focused -> Color(0xFF09090C)
        active -> accent.fg
        else -> Color.White.copy(alpha = 0.94f)
    }
    Row(
        Modifier.height(38.dp).then(handle.modifier).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .clip(CircleShape).background(bg)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDot) Box(Modifier.size(6.dp).background(if (focused) Color(0xFF09090C) else accent.solid, CircleShape))
        icon?.let { Icon(it, null, Modifier.size(15.dp), tint = fg) }
        Text(label, color = fg, fontSize = 13.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium)
        sub?.let { Text(it, color = fg.copy(alpha = 0.62f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
    }
}
