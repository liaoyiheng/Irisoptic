package app.irisoptic.uimobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.danmaku.DanmakuComment
import app.irisoptic.player.danmaku.DanmakuMode
import app.irisoptic.player.danmaku.DanmakuState
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import app.irisoptic.player.danmaku.IrisDanmakuOverlay
import app.irisoptic.player.danmaku.parseBilibiliDanmaku
import app.irisoptic.player.engine.*
import app.irisoptic.player.ui.IrisPlayerSurfaceView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import android.os.SystemClock
import java.io.StringReader
import java.util.IdentityHashMap

internal enum class PlayerPanel { EPISODES, TRACKS, CHANNELS, LINES, ROOMS, QUALITY, CAST, SPEED, ASPECT, DANMAKU, INFO }

@Composable
internal fun MobilePlayerScreen(
    model: IrisAppViewModel,
    fullscreen: Boolean = false,
    embedded: Boolean = false,
    showEmbeddedBack: Boolean = false,
    onExit: () -> Unit = {},
) {
    val playback = model.playback
    val scene by remember(playback) { playback.state.map { it.scene }.distinctUntilChanged() }.collectAsStateWithLifecycle(playback.state.value.scene)
    val motion = IrisTheme.reducedMotion
    val realm = IrisTheme.realm
    var controls by rememberSaveable(scene) { mutableStateOf(true) }
    var locked by rememberSaveable(scene) { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<PlayerPanel?>(null) }
    var interaction by remember { mutableIntStateOf(0) }
    val feedback = remember { mutableStateOf<TouchFeedback?>(null) }
    var touching by remember { mutableStateOf(false) }
    val active by remember(playback) { playback.state.map { it.engine.isPlaying && it.engine.hasConfirmedFirstFrame && it.error == null }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(false)
    LaunchedEffect(controls, active, panel, interaction, touching) {
        if (controls && active && panel == null && !touching) { delay(3_400); controls = false }
    }
    BackHandler(panel != null || locked) {
        if (panel != null) panel = null else { locked = false; controls = true }
    }
    MobileImmersiveWindow(fullscreen)
    IrisTheme(darkTheme = true, realm = realm, reducedMotion = motion) {
        val aspect = if (embedded) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize()
        val renderSurface = fullscreen || !LocalMobileFullscreenActive.current
        Box(aspect.background(Color(0xFF050507))) {
            if (renderSurface) {
                playback.controller?.let { IrisPlayerSurfaceView(it, Modifier.matchParentSize().semantics { contentDescription = "播放画面" }) }
            }
            if (scene == PlaybackScene.VOD || scene == PlaybackScene.LIVE) {
                MobileDanmakuLayer(model, scene, controls && !locked, Modifier.matchParentSize())
            }
            MobilePlayerGestures(playback, locked, fullscreen, onTap = {
                if (!locked) controls = !controls
                interaction++
            }, onFeedback = { feedback.value = it }, onTouch = { touching = it })
            if (locked) {
                MobileOrb(IrisIcons.Unlock, "解除触控锁", { locked = false; controls = true; interaction++ },
                    Modifier.align(Alignment.CenterStart).safeDrawingPadding().padding(start = 18.dp), size = 44.dp, forceDark = true)
            }
            if (!locked && controls) MobilePlayerHud(model, fullscreen, embedded, showEmbeddedBack, onExit,
                onLock = { feedback.value = null; locked = true; controls = false },
                onPanel = { panel = it }, onInteract = { interaction++ })
            else if (!locked) PlayerPersistentInfo(playback, Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(12.dp))
            MobileGestureFeedback(feedback, fullscreen)
        }
        panel?.let { MobilePlayerPanel(model, it) { panel = null; interaction++ } }
        MobilePlaybackResolution(model)
    }
}

@Composable
private fun BoxScope.MobileGestureFeedback(feedback: MutableState<TouchFeedback?>, fullscreen: Boolean) {
    val hint = feedback.value ?: return
    val reduced = IrisTheme.reducedMotion
    LaunchedEffect(hint) {
        if (!hint.speed && !hint.dragging) { delay(1_500); if (feedback.value == hint) feedback.value = null }
    }
    hint.region?.takeIf { it != PlayerTouchRegion.CENTER && !reduced }?.let { region ->
        key(hint) {
            var active by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { active = true }
            val progress = animateFloatAsState(if (active) 1f else 0f, tween(440), label = "seek ripple")
            val alignment = if (region == PlayerTouchRegion.LEFT) Alignment.CenterStart else Alignment.CenterEnd
            val tint = IrisTheme.accent.fg
            Box(Modifier.align(alignment).padding(horizontal = 34.dp).size(100.dp).graphicsLayer {
                scaleX = .65f + .55f * progress.value; scaleY = scaleX; alpha = .76f * (1f - progress.value)
            }.border(2.dp, tint, CircleShape))
        }
    }
    if (hint.speed) {
        Box(Modifier.align(Alignment.TopCenter).let { if (fullscreen) it.safeDrawingPadding() else it }.padding(top = 14.dp)
            .clip(CircleShape).background(IrisTheme.accent.solid).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(hint.text, color = IrisTheme.tokens.accentInverseInk, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    } else {
        PlayerFeedbackPill(hint.text, Modifier.align(Alignment.Center), hint.progress)
    }
}

private data class MobileDanmakuMetaSlice(
    val requestId: Long,
    val enabled: Boolean,
    val style: DanmakuStyleConfig,
    val xml: String,
    val items: List<JsonObject>,
)

private fun PlaybackState.danmakuMetaSlice(scene: PlaybackScene?): MobileDanmakuMetaSlice = MobileDanmakuMetaSlice(
    requestId = engine.requestId,
    enabled = danmaku,
    style = danmakuStyle,
    xml = if (scene == PlaybackScene.LIVE) "" else coreState.text("danmakuXml").ifBlank { target.text("danmakuXml") },
    items = if (scene == PlaybackScene.LIVE) emptyList() else coreState.items("danmaku").ifEmpty { target.items("danmaku") },
)

private class LiveDanmakuClock(initial: PlayerSnapshot) {
    private var positionMs: Long = initial.positionMs
    private var playing: Boolean = initial.isPlaying && initial.hasConfirmedFirstFrame
    private var speed: Float = initial.playbackSpeed
    private var realtimeMs: Long = SystemClock.elapsedRealtime()

    fun sync(engine: PlayerSnapshot) {
        val nowPlaying = engine.isPlaying && engine.hasConfirmedFirstFrame
        if (positionMs != engine.positionMs || playing != nowPlaying || speed != engine.playbackSpeed) {
            positionMs = engine.positionMs
            playing = nowPlaying
            speed = engine.playbackSpeed
            realtimeMs = SystemClock.elapsedRealtime()
        }
    }

    fun currentPositionMs(): Long = positionMs + if (playing) {
        ((SystemClock.elapsedRealtime() - realtimeMs) * speed).toLong().coerceAtLeast(0L)
    } else 0L
}

@Composable
private fun MobileDanmakuLayer(model: IrisAppViewModel, scene: PlaybackScene?, hud: Boolean, modifier: Modifier) {
    val meta by remember(model.playback, scene) {
        model.playback.state.map { it.danmakuMetaSlice(scene) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.playback.state.value.danmakuMetaSlice(scene))
    if (!meta.enabled) return
    val subtitleInset = if (hud) 108.dp else 44.dp
    if (scene == PlaybackScene.LIVE) {
        MobileLiveDanmakuHost(model, meta, subtitleInset, modifier)
    } else {
        MobileVodDanmakuHost(model.playback, meta, subtitleInset, modifier)
    }
}

@Composable
private fun MobileLiveDanmakuHost(
    model: IrisAppViewModel,
    meta: MobileDanmakuMetaSlice,
    subtitleInset: Dp,
    modifier: Modifier,
) {
    val liveDanmaku by remember(model.live) {
        model.live.state.map { it.danmaku }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.live.state.value.danmaku)
    val clock = remember(meta.requestId) { LiveDanmakuClock(model.playback.state.value.engine) }
    LaunchedEffect(meta.requestId, model.playback) {
        model.playback.state.collect { clock.sync(it.engine) }
    }
    val cache = remember(meta.requestId) { IdentityHashMap<JsonObject, DanmakuComment>() }
    val state = remember(cache, liveDanmaku, meta.enabled, meta.requestId) {
        val liveNow = clock.currentPositionMs()
        val entries = liveDanmaku.map { entry ->
            cache[entry] ?: DanmakuComment(liveNow, DanmakuMode.SCROLL, entry.text("text")).also { cache[entry] = it }
        }
        cache.keys.retainAll(liveDanmaku.toSet())
        DanmakuState.empty(meta.requestId, meta.enabled).replace(meta.requestId, entries)
    }
    MobileDanmakuOverlayHost(model.playback, state, subtitleInset, meta.style, modifier)
}

@Composable
private fun MobileVodDanmakuHost(
    playback: PlaybackPresenter,
    meta: MobileDanmakuMetaSlice,
    subtitleInset: Dp,
    modifier: Modifier,
) {
    val state = remember(meta.requestId, meta.xml, meta.items, meta.enabled) {
        val parsed = when {
            meta.xml.isNotBlank() -> runCatching { parseBilibiliDanmaku(StringReader(meta.xml)) }.getOrDefault(emptyList())
            meta.items.isNotEmpty() -> meta.items.mapNotNull { entry ->
                val text = entry.text("text").trim()
                if (text.isEmpty()) null else DanmakuComment(entry.number("positionMs", entry.number("timeMs")),
                    DanmakuMode.SCROLL, text, entry.number("rgb", 0xFFFFFFL).toInt())
            }
            else -> emptyList()
        }
        DanmakuState.empty(meta.requestId, meta.enabled).replace(meta.requestId, parsed)
    }
    MobileDanmakuOverlayHost(playback, state, subtitleInset, meta.style, modifier)
}

private fun PlayerSnapshot.danmakuOverlaySlice() = copy(
    stats = PlayerStats(),
    videoTracks = emptyList(),
    audioTracks = emptyList(),
    subtitleTracks = emptyList(),
    seekWindow = null,
)

@Composable
private fun MobileDanmakuOverlayHost(
    playback: PlaybackPresenter,
    state: DanmakuState,
    subtitleInset: Dp,
    styleConfig: DanmakuStyleConfig,
    modifier: Modifier,
) {
    val engine by remember(playback) {
        playback.state.map { it.engine.danmakuOverlaySlice() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playback.state.value.engine.danmakuOverlaySlice())
    IrisDanmakuOverlay(state, engine, modifier, subtitleInset = subtitleInset, styleConfig = styleConfig)
}

private fun PlaybackState.hudSlice(): PlaybackState = copy(
    engine = engine.copy(
        positionMs = 0L,
        stats = if (showInformation) engine.stats else PlayerStats(),
    ),
)

@Composable
private fun MobilePlayerHud(
    model: IrisAppViewModel, fullscreen: Boolean, embedded: Boolean, showEmbeddedBack: Boolean, onExit: () -> Unit,
    onLock: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteract: () -> Unit,
) {
    val state by remember(model.playback) {
        model.playback.state.map { it.hudSlice() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.playback.state.value.hudSlice())
    val sourceDetail by remember(model.sourceSearch) {
        model.sourceSearch.state.map { it.detail }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(model.sourceSearch.state.value.detail)
    val cast by remember(model.cast) { model.cast.state.map { it.canSend }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    val engine = state.engine
    val scene = state.scene
    val episodesCtx = vodEpisodeContext(state, sourceDetail)
    val safeModifier = if (fullscreen) Modifier.safeDrawingPadding() else if (!embedded) Modifier.navigationBarsPadding() else Modifier
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xD0050507), .30f to Color.Transparent,
        .62f to Color.Transparent, 1f to Color(0xE0050507))).then(safeModifier).padding(if (embedded) 8.dp else 14.dp)) {
        PlayerTopBar(state, embedded, cast, if (fullscreen || !embedded || showEmbeddedBack) onExit else null, onPanel, Modifier.align(Alignment.TopCenter))
        when {
            state.error != null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerFeedbackPill(state.error?.message.orEmpty())
                MobileActions {
                    LiquidGlassButton("重试", { retryPlayer(model, scene) }, style = LiquidGlassButtonStyle.Primary, forceDark = true, compact = true)
                    when (scene) {
                        PlaybackScene.VOD -> PlayerPill("切换线路") { onPanel(PlayerPanel.EPISODES) }
                        PlaybackScene.LIVE -> PlayerPill("原地换房") { onPanel(PlayerPanel.ROOMS) }
                        PlaybackScene.IPTV -> PlayerPill("换频道") { onPanel(PlayerPanel.CHANNELS) }
                        else -> Unit
                    }
                }
            }
            !engine.hasConfirmedFirstFrame -> PlayerFeedbackPill(when {
                state.coreState.text("phase") == "resolving" -> "正在解析片源"
                engine.phase == PlaybackPhase.BUFFERING -> "网络缓冲中"
                else -> "正在连接并等待首帧"
            }, Modifier.align(Alignment.Center))
            !embedded -> PlayerCenterActions(model, state, episodesCtx, onInteract, Modifier.align(BiasAlignment(0f, -0.08f)))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (scene == PlaybackScene.VOD) engine.seekWindow?.takeIf { it.isValid }?.let { window ->
                MobilePlayerSeek(model.playback, window, onInteract)
            }
            PlayerDock(model, state, episodesCtx, fullscreen, embedded, cast, onLock, onPanel, onInteract) {
                model.playback.setFullscreen(!fullscreen)
            }
        }
    }
}

private data class VodEpisodeContext(val line: JsonObject?, val prev: JsonObject?, val next: JsonObject?)

private fun vodEpisodeContext(state: PlaybackState, detail: JsonObject?): VodEpisodeContext {
    val line = detail?.takeIf { it.child("mediaKey") == state.target.child("mediaKey") }
        ?.items("lines")?.firstOrNull { it.text("lineKey") == state.target.text("lineKey") }
    val episodes = line?.items("episodes").orEmpty()
    val current = episodes.indexOfFirst { it.text("episodeKey") == state.target.text("episodeKey") }
    return VodEpisodeContext(line, episodes.getOrNull(current - 1), episodes.getOrNull(current + 1)?.takeIf { current >= 0 })
}

private fun retryPlayer(model: IrisAppViewModel, scene: PlaybackScene?) {
    when (scene) {
        PlaybackScene.VOD -> model.playback.retry()
        PlaybackScene.LIVE -> model.live.state.value.room?.let { room -> model.live.enterRoom(room, room.text("qualityId").ifBlank { null }) }
        PlaybackScene.IPTV -> model.iptv.state.value.selection?.let { ch ->
            model.iptv.selectChannel(ch.text("sourceId"), ch.text("groupName"), ch.text("channelId"), ch.number("lineIndex").toInt())
        }
        else -> Unit
    }
}

@Composable
private fun PlayerTopBar(state: PlaybackState, embedded: Boolean, canCast: Boolean, onExit: (() -> Unit)?, onPanel: (PlayerPanel) -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (onExit != null) MobileOrb(IrisIcons.Back, "返回", onExit, size = 40.dp, forceDark = true)
        Column(Modifier.weight(1f)) {
            Text(state.target.displayName(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, color = Color.White)
            val description = listOf(state.target.text("episodeName"), state.target.text("qualityName", state.target.text("lineName"))).filter(String::isNotBlank)
            if (description.isNotEmpty()) Text(description.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, color = IrisTheme.accent.fg, style = MaterialTheme.typography.labelMedium)
            if (!embedded && state.showInformation) LiquidGlassSurface(shape = CircleShape, forceDark = true) {
                Text(playerInfo(state), Modifier.padding(horizontal = 8.dp, vertical = 3.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (canCast && state.scene != PlaybackScene.LIVE && state.scene in setOf(PlaybackScene.VOD, PlaybackScene.IPTV)) {
            MobileOrb(IrisIcons.Cast, "投屏", { onPanel(PlayerPanel.CAST) }, size = 40.dp, forceDark = true)
        }
        MobileOrb(IrisIcons.Stats, "播放信息", { onPanel(PlayerPanel.INFO) }, size = 40.dp, forceDark = true)
    }
}

@Composable
private fun PlayerCenterActions(model: IrisAppViewModel, state: PlaybackState, ctx: VodEpisodeContext, interact: () -> Unit, modifier: Modifier) {
    val iptv = state.scene == PlaybackScene.IPTV
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        if (iptv || state.scene == PlaybackScene.VOD) MobileOrb(IrisIcons.Prev, if (iptv) "上一台" else "上一集", {
            if (iptv) model.iptv.stepChannel(-1) else if (ctx.prev != null && ctx.line != null) model.sourceSearch.selectEpisode(ctx.line, ctx.prev, state.target.text("historyScope", "drama"))
            interact()
        }, size = 50.dp, enabled = iptv || ctx.prev != null, forceDark = true)
        MobileOrb(if (state.engine.isPlaying) IrisIcons.Pause else IrisIcons.Play, if (state.engine.isPlaying) "暂停" else "播放", {
            if (state.engine.isPlaying) model.playback.pause() else model.playback.play()
            interact()
        }, size = 68.dp, highlighted = true, forceDark = true)
        if (iptv || state.scene == PlaybackScene.VOD) MobileOrb(IrisIcons.Next, if (iptv) "下一台" else "下一集", {
            if (iptv) model.iptv.stepChannel(1) else if (ctx.next != null && ctx.line != null) model.sourceSearch.selectEpisode(ctx.line, ctx.next, state.target.text("historyScope", "drama"))
            interact()
        }, size = 50.dp, enabled = iptv || ctx.next != null, forceDark = true)
    }
}

@Composable
private fun PlayerDock(
    model: IrisAppViewModel, state: PlaybackState, ctx: VodEpisodeContext, fullscreen: Boolean, embedded: Boolean,
    canCast: Boolean, onLock: () -> Unit, onPanel: (PlayerPanel) -> Unit, onInteract: () -> Unit, toggleFullscreen: () -> Unit,
) {
    val scene = state.scene
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Row(Modifier.widthIn(min = maxWidth).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            LiquidGlassSurface(shape = CircleShape, forceDark = true) {
                Row(Modifier.padding(3.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    PlayerPill(if (state.engine.isPlaying) "暂停" else "播放") {
                        if (state.engine.isPlaying) model.playback.pause() else model.playback.play(); onInteract()
                    }
                    when (scene) {
                        PlaybackScene.LIVE -> {
                            PlayerPill("原位换房") { onPanel(PlayerPanel.ROOMS) }
                            PlayerPill("清晰度") { onPanel(PlayerPanel.QUALITY) }
                            PlayerPill("刷新") { retryPlayer(model, scene) }
                        }
                        PlaybackScene.IPTV -> {
                            PlayerPill("频道") { onPanel(PlayerPanel.CHANNELS) }
                            PlayerPill("上一台") { model.iptv.stepChannel(-1); onInteract() }
                            PlayerPill("下一台") { model.iptv.stepChannel(1); onInteract() }
                            PlayerPill("线路") { onPanel(PlayerPanel.LINES) }
                        }
                        PlaybackScene.VOD -> if (state.target.text("delivery") != "local_file") {
                            if (ctx.prev != null && ctx.line != null) PlayerPill("上一集") {
                                model.sourceSearch.selectEpisode(ctx.line, ctx.prev, state.target.text("historyScope", "drama")); onInteract()
                            }
                            if (ctx.next != null && ctx.line != null) PlayerPill("下一集") {
                                model.sourceSearch.selectEpisode(ctx.line, ctx.next, state.target.text("historyScope", "drama")); onInteract()
                            }
                            PlayerPill("选集 · 换线") { onPanel(PlayerPanel.EPISODES) }
                        }
                        else -> Unit
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            LiquidGlassSurface(shape = CircleShape, forceDark = true) {
                Row(Modifier.padding(3.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!embedded && scene == PlaybackScene.VOD) PlayerPill("轨道") { onPanel(PlayerPanel.TRACKS) }
                    if (scene == PlaybackScene.VOD || scene == PlaybackScene.LIVE) PlayerPill("弹幕", highlighted = state.danmaku) { onPanel(PlayerPanel.DANMAKU) }
                    if (scene == PlaybackScene.VOD) PlayerPill("${state.engine.playbackSpeed}×") { onPanel(PlayerPanel.SPEED) }
                    if (!embedded) PlayerPill(aspectLabel(state.engine.aspectMode)) { onPanel(PlayerPanel.ASPECT) }
                    if (canCast && scene != PlaybackScene.LIVE && scene in setOf(PlaybackScene.VOD, PlaybackScene.IPTV)) {
                        PlayerPill("投屏") { onPanel(PlayerPanel.CAST) }
                    }
                    PlayerPill("统计") { onPanel(PlayerPanel.INFO) }
                    if (fullscreen) MobileOrb(IrisIcons.Lock, "锁屏", onLock, size = 36.dp, forceDark = true)
                    MobileOrb(if (fullscreen) IrisIcons.ExitFullscreen else IrisIcons.Fullscreen,
                        if (fullscreen) "退出全屏" else "全屏", toggleFullscreen, size = 36.dp, forceDark = true)
                }
            }
        }
    }
}

@Composable
private fun PlayerPill(label: String, highlighted: Boolean = false, action: () -> Unit) =
    LiquidGlassButton(label, action, style = if (highlighted) LiquidGlassButtonStyle.Secondary else LiquidGlassButtonStyle.Ghost,
        selected = highlighted, forceDark = true, compact = true)

@Composable
private fun MobilePlayerSeek(playback: PlaybackPresenter, window: SeekWindow, onInteract: () -> Unit) {
    val position by remember(playback) { playback.state.map { it.engine.positionMs }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(playback.state.value.engine.positionMs)
    MobileSeekSlider(position, window) { playback.seek(it); onInteract() }
}

@Composable
internal fun MobileSeekSlider(position: Long, window: SeekWindow, onSeek: (Long) -> Unit) {
    var preview by remember { mutableStateOf<Float?>(null) }
    val span = (window.endMs - window.startMs).coerceAtLeast(1L).toFloat()
    val previewPosition = preview?.let { window.startMs + (it * span).toLong() }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${mobileTime(position)} / ${mobileTime(window.endMs)}", style = MaterialTheme.typography.labelMedium, color = Color.White)
            previewPosition?.let { PlayerFeedbackPill(mobileTime(it)) }
        }
        Slider(value = preview ?: ((position - window.startMs) / span).coerceIn(0f, 1f), onValueChange = { preview = it },
            onValueChangeFinished = { preview?.let { onSeek(window.startMs + (it * span).toLong()) }; preview = null },
            colors = SliderDefaults.colors(thumbColor = IrisTheme.accent.fg, activeTrackColor = IrisTheme.accent.solid, inactiveTrackColor = IrisTheme.accent.tint),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "播放进度" })
    }
}

@Composable
private fun PlayerPersistentInfo(playback: PlaybackPresenter, modifier: Modifier) {
    val showInformation by remember(playback) {
        playback.state.map { it.showInformation }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playback.state.value.showInformation)
    if (!showInformation) return
    val info by remember(playback) {
        playback.state.map { playerInfo(it.engine.stats) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(playerInfo(playback.state.value.engine.stats))
    PlayerFeedbackPill(info, modifier)
}

@Composable
private fun PlayerFeedbackPill(label: String, modifier: Modifier = Modifier, progress: Float? = null) {
    Box(modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xD60E0F14)).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(96.dp), color = IrisTheme.accent.solid)
        }
    }
}

internal fun playerInfo(state: PlaybackState): String = playerInfo(state.engine.stats)

private fun playerInfo(stats: PlayerStats): String {
    val dimensions = if (stats.videoWidth != null && stats.videoHeight != null) "${stats.videoWidth}×${stats.videoHeight}" else null
    val speed = stats.downloadBytesPerSec?.let { if (it >= 1_048_576) "%.1f MB/s".format(it / 1_048_576.0) else "%.0f KB/s".format(it / 1024.0) }
    return listOfNotNull(dimensions, stats.videoCodec, stats.audioCodec, stats.fps?.let { "%.1f FPS".format(it) },
        stats.hwDecode?.let { if (it) "硬解" else "软解" }, stats.bufferedDurationMs?.let { "缓冲 ${mobileTime(it)}" },
        if (stats.isLocalFile) "本地播放" else speed?.let { if (stats.speedFromUpstreamProxy) "代理 $it" else it }).joinToString(" · ").ifBlank { "等待播放信息" }
}
