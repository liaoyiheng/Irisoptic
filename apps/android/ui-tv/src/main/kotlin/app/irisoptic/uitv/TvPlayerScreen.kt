package app.irisoptic.uitv

import android.view.KeyEvent as NativeKey
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.ui.IrisPlayerSurfaceView
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

internal enum class TvPlayerPanel {
    CHANNELS, SOURCES, LINES, EPISODES, VOD_LINES, OPTIONS, ROOMS, QUALITY, TRACKS, DANMAKU, STATS
}

internal class TvPlayerUiState(scene: PlaybackScene? = null) {
    var hud by mutableStateOf(scene == PlaybackScene.VOD || scene == PlaybackScene.RECEIVER)
    var panel by mutableStateOf<TvPlayerPanel?>(null)
    var seekFocused by mutableStateOf(false)
    var digits by mutableStateOf("")
    var room by mutableStateOf<Pair<String, String>?>(null)
    var activity by mutableIntStateOf(0)
    var surf by mutableIntStateOf(0)
    var chat by mutableStateOf(true)
}

private val TvVideoBlack = Color(0xFF050507)

@Composable
internal fun TvInlinePlayer(model: IrisAppViewModel, modifier: Modifier) {
    Box(modifier) {
        TvPlayerScreen(model, fullscreen = false, onExit = { model.playback.setFullscreen(true) })
    }
}

@Composable
internal fun TvPlayerScreen(
    model: IrisAppViewModel,
    fullscreen: Boolean,
    hasExternalOverlay: Boolean = false,
    onExit: () -> Unit,
    onOpenDrawer: () -> Unit = {},
) {
    val state by model.playback.state.collectAsStateWithLifecycle()
    val live by model.live.state.collectAsStateWithLifecycle()
    val iptv by model.iptv.state.collectAsStateWithLifecycle()
    val scene = state.scene ?: if (IrisTheme.realm == IrisRealm.LIVE) PlaybackScene.LIVE else PlaybackScene.VOD

    if (!fullscreen) {
        IrisTheme(darkTheme = true, realm = IrisTheme.realm, reducedMotion = IrisTheme.reducedMotion) {
            Box(Modifier.fillMaxSize().background(TvVideoBlack)) {
                TvVideoSurface(model)
                if (scene == PlaybackScene.LIVE || scene == PlaybackScene.VOD) {
                    TvDanmakuLayer(model, scene, hudVisible = false, Modifier.matchParentSize())
                }
                TvPlayerStatus(model, state, scene, ui = null, onExit = onExit)
                TvOrb("全屏", IrisIcons.Fullscreen, "inline-fullscreen", 45.dp,
                    Modifier.align(Alignment.BottomEnd).padding(8.dp), forceDark = true, onClick = onExit)
            }
        }
        return
    }

    val scope = checkNotNull(LocalTvFocus.current)
    val engine = checkNotNull(LocalTvFocusEngine.current)
    val ui = remember(scene) { TvPlayerUiState(scene) }
    val hud = ui.hud || state.error != null || scene == PlaybackScene.RECEIVER
    val canDismissHud = ui.hud && state.error == null && scene != PlaybackScene.RECEIVER
    val candidate = live.rooms.firstOrNull { it.roomKey() == ui.room }

    TvPlayerEffects(model, state, ui, scope, hud, onOpenDrawer)
    BackHandler(enabled = !hasExternalOverlay && (ui.panel != null || canDismissHud)) {
        if (ui.panel != null) ui.panel = null else ui.hud = false
    }

    val surface = rememberTvFocusHandle("player")
    val nativeKeys = Modifier.onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        if (native.action != NativeKey.ACTION_DOWN || ui.panel != null || hasExternalOverlay) return@onPreviewKeyEvent false
        if (native.keyCode == NativeKey.KEYCODE_ESCAPE) {
            if (canDismissHud) ui.hud = false else onExit()
            return@onPreviewKeyEvent true
        }
        val direction = native.tvDirection()
        val key = native.tvPlayerKey()
        if (scene == PlaybackScene.IPTV && handleTvChannelDigits(native, model.iptv, ui)) return@onPreviewKeyEvent true
        val action = key?.let { TvPlayerKeyHandler.action(scene, it, hud, false, ui.seekFocused, candidate != null) }
        if (action == null || action == TvPlayerAction.PASS) {
            if (hud && direction != null) ui.activity++
            return@onPreviewKeyEvent false
        }
        ui.activity++
        executePlayerAction(action, model, state, ui, live, candidate)
        true
    }

    Box(Modifier.fillMaxSize().background(TvVideoBlack).then(nativeKeys).then(tvDirectionalInput(scope, engine))) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.matchParentSize().then(surface.modifier).focusProperties { canFocus = !hud }.focusable())
                TvVideoSurface(model)
                if (scene == PlaybackScene.LIVE || scene == PlaybackScene.VOD) {
                    TvDanmakuLayer(model, scene, hudVisible = hud, Modifier.matchParentSize())
                }
                TvPlayerStatus(model, state, scene, ui, onExit)
                TvPlayerMessages(ui, scene, iptv, candidate)
                if (hud) {
                    TvPlayerHud(model, ui, state, onExit)
                } else if (state.showInformation && state.engine.phase == PlaybackPhase.PLAYING) {
                    TvPlayerTelemetry(state, Modifier.align(Alignment.TopStart).padding(top = 24.dp, start = 40.dp))
                }
            }
            if (scene == PlaybackScene.LIVE && ui.chat) {
                TvLiveChatPanel(
                    live, state,
                    Modifier.width(304.dp).fillMaxHeight().padding(top = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
        }
        ui.panel?.let { panel ->
            TvPlayerPanelContent(panel, model, state, iptv, openPanel = { ui.panel = it }) { ui.panel = null }
        }
    }
}

@Composable
private fun TvPlayerEffects(
    model: IrisAppViewModel,
    state: PlaybackState,
    ui: TvPlayerUiState,
    scope: TvFocusScope,
    hud: Boolean,
    onOpenDrawer: () -> Unit,
) {
    val scene = state.scene
    val readyForTransport = state.engine.phase in setOf(PlaybackPhase.PLAYING, PlaybackPhase.PAUSED, PlaybackPhase.ENDED)
    LaunchedEffect(ui.panel) {
        if (ui.panel != null) onOpenDrawer()
    }
    LaunchedEffect(state.ambiguousEpisodes) {
        if (state.ambiguousEpisodes.isNotEmpty() && ui.panel != TvPlayerPanel.EPISODES) {
            ui.hud = true
            ui.panel = TvPlayerPanel.EPISODES
        }
    }
    LaunchedEffect(scene, hud, state.error != null, readyForTransport) {
        scope.request(when {
            !hud -> "player"
            state.error != null -> "pl-err-retry"
            scene == PlaybackScene.IPTV -> "pl-tv-channels"
            scene == PlaybackScene.LIVE -> "pl-live-rooms"
            readyForTransport -> "pl-play"
            else -> "pl-exit"
        })
    }
    LaunchedEffect(scene, state.engine.phase, state.engine.hasConfirmedFirstFrame) {
        if (scene == PlaybackScene.RECEIVER) model.cast.publishReceiverFeedback()
    }
    LaunchedEffect(ui.digits) {
        if (ui.digits.isNotEmpty()) {
            delay(1200)
            selectTvNumber(model.iptv, ui.digits)
            ui.digits = ""
            ui.surf++
        }
    }
    LaunchedEffect(ui.hud, ui.panel, ui.activity, scene, state.engine.phase) {
        val autoHideEligible = state.engine.phase != PlaybackPhase.PAUSED && state.engine.phase != PlaybackPhase.ENDED
        if (ui.hud && ui.panel == null && scene != PlaybackScene.RECEIVER && autoHideEligible) {
            delay(5500)
            ui.hud = false
        }
    }
}

@Composable
internal fun BoxScope.TvVideoSurface(model: IrisAppViewModel) {
    model.playback.controller?.let { IrisPlayerSurfaceView(it, Modifier.matchParentSize().focusProperties { canFocus = false }) }
}

@Composable
private fun BoxScope.TvPlayerStatus(
    model: IrisAppViewModel,
    state: PlaybackState,
    scene: PlaybackScene,
    ui: TvPlayerUiState?,
    onExit: () -> Unit,
) {
    val settings by model.settings.state.collectAsStateWithLifecycle()
    val error = state.error
    if (error != null) {
        LiquidGlassSurface(
            Modifier.align(Alignment.Center).widthIn(max = 520.dp).padding(24.dp),
            shape = RoundedCornerShape(24.dp),
            tier = LiquidGlassTier.SLAB,
            forceDark = true,
        ) {
            Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("播放失败", color = Color(0xFFFF8E8E), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(error.message, color = Color.White.copy(alpha = 0.80f), fontSize = 15.sp)
                if (ui != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvAction("重试", id = "pl-err-retry") { retryTvPlayback(model, scene, state.target) }
                        when (scene) {
                            PlaybackScene.VOD -> TvAction("切换线路", id = "pl-err-alt") { ui.panel = TvPlayerPanel.VOD_LINES }
                            PlaybackScene.LIVE -> TvAction("换房", id = "pl-err-alt") { ui.panel = TvPlayerPanel.ROOMS }
                            PlaybackScene.IPTV -> TvAction("选其他频道", id = "pl-err-alt") { ui.panel = TvPlayerPanel.CHANNELS }
                            PlaybackScene.RECEIVER -> Unit
                        }
                        TvAction("返回", id = "pl-err-exit", onClick = onExit)
                    }
                }
            }
        }
        return
    }
    val status = when {
        state.engine.phase == PlaybackPhase.CONNECTING -> "正在建立连接并等待首帧…"
        state.engine.phase == PlaybackPhase.BUFFERING -> "网络缓冲中…"
        state.engine.phase == PlaybackPhase.WAITING_FIRST_FRAME -> "正在等待首帧…"
        state.engine.phase == PlaybackPhase.IDLE -> "正在准备播放…"
        settings.preview -> state.target.tvName()
        else -> null
    }
    if (status != null) {
        LiquidGlassSurface(
            Modifier.align(Alignment.Center).padding(16.dp),
            shape = RoundedCornerShape(22.dp),
            tier = LiquidGlassTier.SLAB,
            forceDark = true,
        ) {
            Column(Modifier.padding(horizontal = 28.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(status, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                state.target.text("lineName").takeIf(String::isNotBlank)?.let {
                    Text(it, color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

private fun retryTvPlayback(model: IrisAppViewModel, scene: PlaybackScene, target: JsonObject) {
    when (scene) {
        PlaybackScene.LIVE -> {
            val room = model.live.state.value.room ?: target
            model.live.enterRoom(room)
            model.playback.setFullscreen(true)
        }
        PlaybackScene.IPTV -> {
            val selection = model.iptv.state.value.selection ?: target
            model.iptv.selectChannel(
                selection.text("sourceId"),
                selection.text("groupName"),
                selection.text("channelId"),
                selection.number("lineIndex").toInt(),
            )
        }
        else -> model.playback.retry()
    }
}

@Composable
private fun BoxScope.TvPlayerMessages(
    ui: TvPlayerUiState,
    scene: PlaybackScene,
    iptv: IptvState,
    candidate: JsonObject?,
) {
    if (ui.digits.isNotEmpty()) {
        LiquidGlassSurface(
            Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 56.dp),
            shape = RoundedCornerShape(20.dp),
            tier = LiquidGlassTier.SLAB,
            forceDark = true,
        ) {
            Column(Modifier.padding(horizontal = 26.dp, vertical = 16.dp), horizontalAlignment = Alignment.End) {
                Text("频道直选（1.2秒或确认提交）", color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp)
                Text(ui.digits, color = IrisTheme.accent.fg, fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            }
        }
    }
    if (scene == PlaybackScene.IPTV && !ui.hud) {
        TvSurfBanner(ui, iptv, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 38.dp))
    }
    if (scene == PlaybackScene.LIVE && candidate != null && !ui.hud) {
        LiquidGlassSurface(Modifier.align(Alignment.BottomCenter).padding(24.dp), forceDark = true) {
            Text("${candidate.tvName()} · ${candidate.text("anchorName")} · 确认换房", Modifier.padding(horizontal = 18.dp, vertical = 12.dp), color = Color.White)
        }
    }
}

internal fun NativeKey.tvDigit() = when (keyCode) {
    in NativeKey.KEYCODE_0..NativeKey.KEYCODE_9 -> keyCode - NativeKey.KEYCODE_0
    in NativeKey.KEYCODE_NUMPAD_0..NativeKey.KEYCODE_NUMPAD_9 -> keyCode - NativeKey.KEYCODE_NUMPAD_0
    else -> null
}

internal fun NativeKey.tvPlayerKey() = when (keyCode) {
    NativeKey.KEYCODE_DPAD_CENTER, NativeKey.KEYCODE_ENTER, NativeKey.KEYCODE_NUMPAD_ENTER -> TvPlayerKey.CONFIRM
    NativeKey.KEYCODE_DPAD_UP -> TvPlayerKey.UP
    NativeKey.KEYCODE_DPAD_DOWN -> TvPlayerKey.DOWN
    NativeKey.KEYCODE_DPAD_LEFT -> TvPlayerKey.LEFT
    NativeKey.KEYCODE_DPAD_RIGHT -> TvPlayerKey.RIGHT
    else -> null
}

private fun handleTvChannelDigits(native: NativeKey, presenter: IptvPresenter, ui: TvPlayerUiState): Boolean {
    val digit = native.tvDigit()
    if (digit != null) {
        if (native.repeatCount == 0) ui.digits = TvPlayerKeyHandler.appendDigit(ui.digits, digit)
        return true
    }
    if (ui.digits.isEmpty() || native.tvPlayerKey() != TvPlayerKey.CONFIRM) return false
    selectTvNumber(presenter, ui.digits)
    ui.digits = ""
    ui.surf++
    return true
}

private fun selectTvNumber(presenter: IptvPresenter, digits: String) {
    TvPlayerKeyHandler.channelNumber(digits)?.let(presenter::selectNumber)
}

private fun executePlayerAction(
    action: TvPlayerAction,
    model: IrisAppViewModel,
    state: PlaybackState,
    ui: TvPlayerUiState,
    live: LiveState,
    candidate: JsonObject?,
) {
    when (action) {
        TvPlayerAction.PASS -> Unit
        TvPlayerAction.SHOW_HUD -> ui.hud = true
        TvPlayerAction.PREVIOUS_CHANNEL -> { model.iptv.stepChannel(-1); ui.surf++ }
        TvPlayerAction.NEXT_CHANNEL -> { model.iptv.stepChannel(1); ui.surf++ }
        TvPlayerAction.SEEK_BACK, TvPlayerAction.SEEK_FORWARD -> {
            if (state.engine.seekWindow?.isValid == true) {
                model.playback.seek(state.engine.positionMs + TvPlayerKeyHandler.seekDelta(action))
            } else {
                model.container.showToast("当前片源暂不支持拖动进度")
            }
        }
        TvPlayerAction.PREVIOUS_ROOM, TvPlayerAction.NEXT_ROOM -> {
            if (live.rooms.isNotEmpty()) {
                val index = live.rooms.indexOfFirst { it.roomKey() == (ui.room ?: live.room?.roomKey()) }
                val step = if (action == TvPlayerAction.PREVIOUS_ROOM) -1 else 1
                ui.room = live.rooms[Math.floorMod(if (index < 0) 0 else index + step, live.rooms.size)].roomKey()
            }
        }
        TvPlayerAction.CONFIRM_ROOM -> { candidate?.let { model.enterTvLiveRoom(it) }; ui.room = null }
    }
}

internal fun tvTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
