package app.irisoptic.uimobile.live

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.LiveState
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.ui.IrisPlayerSurfaceView
import app.irisoptic.uimobile.navigation.MobileRoute
import app.irisoptic.uimobile.player.enterPlayerLandscapeOrientation
import app.irisoptic.uimobile.player.isActivityCurrentlyPortrait
import app.irisoptic.uimobile.player.restorePlayerPortraitOrientation
import app.irisoptic.uimobile.player.theaterPanelWidth
import kotlinx.coroutines.delay

private const val HUD_AUTO_HIDE_MS = 4_500L

/**
 * Live Room theater screen (`live-room.mjs` 1:1 implementation).
 * Public entry signature matches shell integration contract.
 */
@Composable
fun LiveRoomScreen(
    route: MobileRoute.Room,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onSwitchRoom: (MobileRoute.Room) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theaterConfig = IrisLiquidTheme.config.copy(darkTheme = true)
    IrisLiquidTheme(config = theaterConfig) {
        LiveRoomTheaterContent(
            route = route,
            model = model,
            onBack = onBack,
            onSwitchRoom = onSwitchRoom,
            modifier = modifier,
        )
    }
}

@Composable
private fun LiveRoomTheaterContent(
    route: MobileRoute.Room,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onSwitchRoom: (MobileRoute.Room) -> Unit,
    modifier: Modifier = Modifier,
) {
    val liveState by model.live.state.collectAsStateWithLifecycle()
    val settingsState by model.settings.state.collectAsStateWithLifecycle()
    var fullscreen by rememberSaveable { mutableStateOf(false) }

    val allRooms = remember(liveState.rooms) { LiveModelMapper.parseRooms(liveState.rooms) }
    val seedJson = remember(route.platform, route.roomId, route.title, route.coverUrl, allRooms) {
        allRooms.firstOrNull { it.platform == route.platform && it.roomId == route.roomId }?.raw
            ?: LiveModelMapper.seedRoomJson(route)
    }

    LaunchedEffect(route.platform, route.roomId) { model.live.enterRoom(seedJson) }
    DisposableEffect(Unit) { onDispose { model.live.stopRoom() } }
    LiveRoomFullscreenEffect(fullscreen = fullscreen)
    BackHandler(enabled = fullscreen) { fullscreen = false }

    val currentRoom = remember(
        liveState.room,
        seedJson,
        liveState.isReplay,
        liveState.popularityKind,
        liveState.popularityLabel,
    ) {
        val parsed = LiveModelMapper.parseRoom(liveState.room ?: seedJson)
        parsed.copy(
            isReplayCarousel = liveState.isReplay || parsed.isReplayCarousel,
            popularityKind = liveState.popularityKind.takeIf { it != "unknown" } ?: parsed.popularityKind,
            popularityLabel = liveState.popularityLabel ?: parsed.popularityLabel,
        )
    }
    val switchCandidates = remember(allRooms, currentRoom.key, currentRoom.platform) {
        allRooms.filter { it.key != currentRoom.key && it.platform == currentRoom.platform }
            .ifEmpty { allRooms.filter { it.key != currentRoom.key } }
    }
    val danmakuList = remember(liveState.danmaku) { LiveModelMapper.parseDanmaku(liveState.danmaku) }
    val filteredDanmaku = remember(danmakuList, settingsState.liveDanmakuBlocklist) {
        filterBlockedDanmaku(danmakuList, settingsState.liveDanmakuBlocklist)
    }
    val supportsSuperChat = route.platform.equals(LivePlatforms.Bilibili.id, ignoreCase = true)
    val stateSuperChats = remember(liveState.superChats) { LiveModelMapper.parseSuperChats(liveState.superChats) }
    val superChats = remember(supportsSuperChat, stateSuperChats, danmakuList, currentRoom.superChats) {
        if (supportsSuperChat) {
            LiveModelMapper.extractSuperChats(stateSuperChats, danmakuList, currentRoom.superChats)
        } else {
            emptyList()
        }
    }
    val accounts = remember(liveState.accounts) { LiveModelMapper.parseAccounts(liveState.accounts) }
    val needsBiliLogin = currentRoom.platform == LivePlatforms.Bilibili.id &&
        accounts.none { it.platform == LivePlatforms.Bilibili.id && it.authenticated }
    val isFollowed = liveState.isCurrentAnchorFollowed
    RoomLayout(
        model, currentRoom, filteredDanmaku, settingsState.liveDanmakuBlocklist, superChats,
        supportsSuperChat, switchCandidates, needsBiliLogin, isFollowed, liveState,
        fullscreen, { fullscreen = it }, onBack, onSwitchRoom, modifier,
    )
}

private fun toggleFollow(model: IrisAppViewModel, currentRoom: LiveRoomUi, isFollowed: Boolean) {
    if (isFollowed) {
        model.live.unfollowAnchor(currentRoom.platform, currentRoom.roomId)
    } else {
        model.live.followAnchor(
            platform = currentRoom.platform,
            roomId = currentRoom.roomId,
            anchorName = currentRoom.anchorName.ifBlank { currentRoom.title },
            avatar = currentRoom.avatarUrl,
            title = currentRoom.title,
        )
    }
}

@Composable
private fun RoomLayout(
    model: IrisAppViewModel, currentRoom: LiveRoomUi, filteredDanmaku: List<LiveDanmakuUi>,
    blocklist: List<String>, superChats: List<LiveSuperChatUi>, supportsSuperChat: Boolean,
    switchCandidates: List<LiveRoomUi>, needsBiliLogin: Boolean, isFollowed: Boolean,
    liveState: LiveState, fullscreen: Boolean, onFullscreen: (Boolean) -> Unit, onBack: () -> Unit,
    onSwitchRoom: (MobileRoute.Room) -> Unit, modifier: Modifier,
) {
    val playbackState by model.playback.stableState.collectAsStateWithLifecycle()
    val metrics = IrisLiquidTheme.metrics
    val panelWidth = theaterPanelWidth(metrics.viewportWidthDp, metrics.viewportHeightDp)
    val reducedMotion = IrisLiquidTheme.config.reducedMotion
    var selectedQualityId by rememberSaveable(currentRoom.key) { mutableStateOf<String?>(null) }
    var pickerOpen by rememberSaveable(currentRoom.key) { mutableStateOf(false) }
    val onToggleFollow = { toggleFollow(model, currentRoom, isFollowed) }
    val stageModifier = when {
        fullscreen || panelWidth != null -> Modifier.fillMaxSize()
        else -> Modifier.fillMaxWidth().statusBarsPadding().aspectRatio(16f / 9f)
    }

    val stageContent: @Composable () -> Unit = {
        LiveRoomPlayerStage(
            room = currentRoom,
            model = model,
            playbackState = playbackState,
            danmaku = filteredDanmaku,
            blocklist = blocklist,
            superChats = superChats,
            connecting = liveState.connecting,
            errorMessage = liveState.error?.message ?: playbackState.error?.message,
            fullscreen = fullscreen,
            isFollowed = isFollowed,
            selectedQualityId = selectedQualityId,
            currentLineIndex = liveState.currentLineIndex,
            reducedMotion = reducedMotion,
            onBack = { if (fullscreen) onFullscreen(false) else onBack() },
            onToggleFollow = onToggleFollow,
            onRefresh = { model.live.enterRoom(currentRoom.raw, selectedQualityId) },
            onOpenPicker = { pickerOpen = true },
            onToggleFullscreen = { onFullscreen(!fullscreen) },
            onSelectQuality = { quality ->
                selectedQualityId = quality.id
                model.live.enterRoom(currentRoom.raw, quality.id)
            },
            onSelectLine = { lineIndex -> model.live.switchLine(lineIndex) },
            modifier = stageModifier,
        )
    }

    val interactionContent: @Composable (Modifier) -> Unit = { panelModifier ->
        LiveInteractionPanel(
            room = currentRoom,
            danmaku = filteredDanmaku,
            superChats = superChats,
            supportsSuperChat = supportsSuperChat,
            switchCandidates = switchCandidates,
            danmakuEnabled = playbackState.danmaku,
            danmakuStyle = playbackState.danmakuStyle,
            blocklist = blocklist,
            isFollowed = isFollowed,
            needsBiliLogin = needsBiliLogin,
            startingQr = liveState.startingQr,
            onToggleFollow = onToggleFollow,
            onToggleDanmaku = model.playback::setDanmaku,
            onUpdateDanmakuStyle = model.playback::updateDanmakuStyle,
            onUpdateBlocklist = model.settings::setLiveDanmakuBlocklist,
            onStartBiliLogin = model.live::startQrLogin,
            onSwitchRoom = { target -> onSwitchRoom(target.toRoute()) },
            modifier = panelModifier,
        )
    }

    TheaterLayout(fullscreen, panelWidth, modifier, stageContent, interactionContent)
    LiveRoomPickerDialog(pickerOpen, switchCandidates, { target -> onSwitchRoom(target.toRoute()) }) {
        pickerOpen = false
    }
    liveState.qr?.let { qr -> LiveBiliQrLoginSheet(qr = qr, presenter = model.live) }
}

@Composable
private fun TheaterLayout(
    fullscreen: Boolean,
    panelWidth: Dp?,
    modifier: Modifier,
    stageContent: @Composable () -> Unit,
    interactionContent: @Composable (Modifier) -> Unit,
) {
    Box(modifier = modifier.fillMaxSize().background(if (fullscreen) Color.Black else IrisLiquidTheme.colors.bg)) {
        when {
            fullscreen -> stageContent()
            panelWidth != null -> Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) { stageContent() }
                interactionContent(Modifier.width(panelWidth).fillMaxHeight().background(Color(0xFF0D0D10)).statusBarsPadding())
            }
            else -> Column(modifier = Modifier.fillMaxSize()) {
                stageContent()
                interactionContent(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun LiveRoomPlayerStage(
    room: LiveRoomUi,
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    danmaku: List<LiveDanmakuUi>,
    blocklist: List<String>,
    superChats: List<LiveSuperChatUi>,
    connecting: Boolean,
    errorMessage: String?,
    fullscreen: Boolean,
    isFollowed: Boolean,
    selectedQualityId: String?,
    currentLineIndex: Int,
    reducedMotion: Boolean,
    onBack: () -> Unit,
    onToggleFollow: () -> Unit,
    onRefresh: () -> Unit,
    onOpenPicker: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSelectQuality: (LiveQualityUi) -> Unit,
    onSelectLine: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hud = remember(room.key) { RoomHudState() }
    var hudVisible by rememberSaveable(room.key) { mutableStateOf(true) }
    LaunchedEffect(hudVisible, hud.qualityMenuOpen, hud.lineMenuOpen, hud.interactionTick, hud.gestureFeedback, playbackState.engine.isPlaying) {
        if (hudVisible && !hud.qualityMenuOpen && !hud.lineMenuOpen && hud.gestureFeedback == null && playbackState.engine.isPlaying) {
            delay(HUD_AUTO_HIDE_MS)
            hudVisible = false
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        model.playback.controller?.let { controller ->
            IrisPlayerSurfaceView(
                controller = controller,
                modifier = Modifier.matchParentSize().semantics { contentDescription = "直播播放画面" },
            )
        }
        if (!playbackState.engine.hasConfirmedFirstFrame || connecting || errorMessage != null) {
            LiveStagePlaceholder(room, connecting, errorMessage, onRefresh, Modifier.matchParentSize())
        }
        LiveDanmakuOverlay(
            danmaku = danmaku,
            enabled = playbackState.danmaku,
            styleConfig = playbackState.danmakuStyle,
            reducedMotion = reducedMotion,
            blocklist = blocklist,
            modifier = Modifier.matchParentSize(),
        )
        RoomGestures(model, playbackState, hud, { hudVisible = !hudVisible }, onToggleFullscreen)
        RoomBadges(room, hudVisible, superChats, hud.gestureFeedback)
        RoomHud(
            room, model, playbackState, hud, hudVisible, reducedMotion, fullscreen, isFollowed,
            selectedQualityId, currentLineIndex, onBack, onToggleFollow, onRefresh,
            onToggleFullscreen, onOpenPicker, onSelectQuality, onSelectLine,
        )
    }
}

@Composable
private fun LiveRoomFullscreenEffect(fullscreen: Boolean) {
    val activity = LocalContext.current.findLiveActivity() ?: return
    if (!fullscreen) return
    val originalOrientation = rememberSaveable { activity.requestedOrientation }
    val enteredFromPortrait = rememberSaveable { isActivityCurrentlyPortrait(activity) }
    DisposableEffect(activity) {
        val window = activity.window
        val originalBrightness = window.attributes.screenBrightness
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val originalBehavior = controller.systemBarsBehavior
        enterPlayerLandscapeOrientation(activity)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = originalBrightness }
            controller.systemBarsBehavior = originalBehavior
            controller.show(WindowInsetsCompat.Type.systemBars())
            if (!activity.isChangingConfigurations) {
                restorePlayerPortraitOrientation(activity, originalOrientation, enteredFromPortrait)
            }
        }
    }
}

private tailrec fun Context.findLiveActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.findLiveActivity()
    else -> null
}

private class RoomHudState {
    var qualityMenuOpen by mutableStateOf(false)
    var lineMenuOpen by mutableStateOf(false)
    var interactionTick by mutableIntStateOf(0)
    var gestureFeedback by mutableStateOf<LiveGestureFeedback?>(null)
}

@Composable
private fun BoxScope.RoomGestures(
    model: IrisAppViewModel, playbackState: PlaybackState, hud: RoomHudState,
    onToggleHud: () -> Unit, onToggleFullscreen: () -> Unit,
) {
    val activity = LocalContext.current.findLiveActivity()
    val initialBrightness = remember(playbackState.brightness, activity) {
        when {
            playbackState.brightness in 0.05f..1f -> playbackState.brightness
            activity != null && activity.window.attributes.screenBrightness > 0f ->
                activity.window.attributes.screenBrightness.coerceIn(0.05f, 1f)
            else -> 0.55f
        }
    }
    var localBrightness by remember { mutableFloatStateOf(initialBrightness) }
    var localVolume by remember { mutableFloatStateOf(playbackState.volume.coerceIn(0f, 1f)) }

    LaunchedEffect(playbackState.volume) { localVolume = playbackState.volume.coerceIn(0f, 1f) }
    val currentBrightness by rememberUpdatedState(localBrightness)
    val currentVolume by rememberUpdatedState(localVolume)
    LiveStageGestureLayer(
        onTap = {
            if (hud.qualityMenuOpen || hud.lineMenuOpen) {
                hud.qualityMenuOpen = false
                hud.lineMenuOpen = false
            } else {
                onToggleHud()
            }
            hud.interactionTick++
        },
        onDoubleTap = {
            hud.qualityMenuOpen = false
            hud.lineMenuOpen = false
            hud.interactionTick++
            onToggleFullscreen()
        },
        onDragBrightness = { delta ->
            val next = (currentBrightness + delta).coerceIn(0.05f, 1f)
            localBrightness = next
            model.playback.setBrightness(next)
            activity?.let { act -> act.window.attributes = act.window.attributes.apply { screenBrightness = next } }
            hud.gestureFeedback = LiveGestureFeedback(LiveGestureKind.Brightness, next)
        },
        onDragVolume = { delta ->
            val next = (currentVolume + delta).coerceIn(0f, 1f)
            localVolume = next
            model.playback.setVolume(next)
            hud.gestureFeedback = LiveGestureFeedback(LiveGestureKind.Volume, next)
        },
        onDragEnd = { hud.gestureFeedback = null },
        modifier = Modifier.matchParentSize(),
    )
}

@Composable
private fun BoxScope.RoomBadges(
    room: LiveRoomUi, hudVisible: Boolean, superChats: List<LiveSuperChatUi>, gestureFeedback: LiveGestureFeedback?,
) {
    if (room.isReplayCarousel && !hudVisible) {
        LiveStatusPill(
            isReplay = true,
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        )
    }
    if (superChats.isNotEmpty()) {
        LiveSuperChatPinnedCapsule(
            superChats = superChats,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = if (hudVisible) 66.dp else 12.dp, end = 64.dp),
        )
    }
    gestureFeedback?.let { fb -> LiveGestureFeedbackPill(fb, Modifier.align(Alignment.Center)) }
}

@Composable
private fun BoxScope.RoomHud(
    room: LiveRoomUi, model: IrisAppViewModel, playbackState: PlaybackState, hud: RoomHudState,
    hudVisible: Boolean, reducedMotion: Boolean, fullscreen: Boolean, isFollowed: Boolean,
    selectedQualityId: String?, currentLineIndex: Int, onBack: () -> Unit, onToggleFollow: () -> Unit,
    onRefresh: () -> Unit, onToggleFullscreen: () -> Unit, onOpenPicker: () -> Unit,
    onSelectQuality: (LiveQualityUi) -> Unit, onSelectLine: (Int) -> Unit,
) {
    val fadeMs = if (reducedMotion) 0 else 180
    AnimatedVisibility(
        visible = hudVisible,
        enter = fadeIn(tween(fadeMs)),
        exit = fadeOut(tween(fadeMs)),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LiveRoomHudTopBar(
                room = room,
                fullscreen = fullscreen,
                isFollowed = isFollowed,
                onBack = onBack,
                onToggleFollow = { hud.interactionTick++; onToggleFollow() },
                onRefresh = { hud.interactionTick++; onRefresh() },
                onToggleFullscreen = { hud.interactionTick++; onToggleFullscreen() },
                modifier = Modifier.align(Alignment.TopCenter),
                onOpenPicker = { hud.interactionTick++; onOpenPicker() },
            )
            LiveRoomHudBottomBar(
                room = room,
                isPlaying = playbackState.engine.isPlaying,
                muted = playbackState.muted,
                danmakuEnabled = playbackState.danmaku,
                selectedQualityId = selectedQualityId,
                currentLineIndex = currentLineIndex,
                qualityMenuOpen = hud.qualityMenuOpen,
                lineMenuOpen = hud.lineMenuOpen,
                onTogglePlay = {
                    hud.interactionTick++
                    if (playbackState.engine.isPlaying) model.playback.pause() else model.playback.play()
                },
                onToggleMute = { hud.interactionTick++; model.playback.setMuted(!playbackState.muted) },
                onToggleDanmaku = { hud.interactionTick++; model.playback.setDanmaku(!playbackState.danmaku) },
                onToggleQualityMenu = {
                    hud.interactionTick++
                    hud.lineMenuOpen = false
                    hud.qualityMenuOpen = !hud.qualityMenuOpen
                },
                onToggleLineMenu = {
                    hud.interactionTick++
                    hud.qualityMenuOpen = false
                    hud.lineMenuOpen = !hud.lineMenuOpen
                },
                onSelectQuality = { q -> hud.qualityMenuOpen = false; hud.interactionTick++; onSelectQuality(q) },
                onSelectLine = { idx -> hud.lineMenuOpen = false; hud.interactionTick++; onSelectLine(idx) },
                modifier = Modifier.align(Alignment.BottomCenter),
                isFollowed = isFollowed,
                onToggleFollow = { hud.interactionTick++; onToggleFollow() },
            )
        }
    }
}
