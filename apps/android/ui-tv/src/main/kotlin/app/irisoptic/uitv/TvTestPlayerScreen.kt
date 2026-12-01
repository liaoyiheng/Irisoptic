package app.irisoptic.uitv

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.player.danmaku.DanmakuOverlayConfig
import app.irisoptic.player.danmaku.IrisDanmakuEntry
import app.irisoptic.player.danmaku.IrisDanmakuMode
import app.irisoptic.player.danmaku.IrisDanmakuOverlay
import app.irisoptic.player.danmaku.rememberIrisDanmakuController
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerProgress
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.TrackOption
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.ui.IrisVideoSurface
import app.irisoptic.player.util.ExternalPlayerLauncher
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDanmakuMode
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine

private val TvCinemaBlack = Color(0xFF000000)
private val TvCinemaPanel = Color(0xEB111115)
private val TvCinemaPill = Color(0xD91A1A20)
private val TvCinemaHairline = Color(0x28FFFFFF)
private val TvCinemaPrimaryBtn = Color(0xFFF5F5F7)
private val TvCinemaPrimaryBtnFg = Color(0xFF09090B)
private val TvCinemaAccent = Color(0xFF0A84FF)
private val TvCinemaFocusRing = Color(0xFFFFFFFF)
private val TvCinemaTextPrimary = Color(0xFFF5F5F7)
private val TvCinemaTextSecondary = Color(0xFFA1A1AA)
private val TvCinemaTextMuted = Color(0xFF71717A)
private val TvCinemaError = Color(0xFFFF453A)

@Composable
fun TvTestPlayerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialUrl: String? = null,
    initialTitle: String? = null,
    autoPlay: Boolean = false,
    initialHeaders: Map<String, String> = emptyMap(),
    initialStartPositionMs: Long = 0L,
    playbackRequestId: Long = 0L,
    lines: List<FfiPlayLine> = emptyList(),
    lineProbeMap: Map<String, FfiLineProbeStatus> = emptyMap(),
    currentLineIndex: Int = 0,
    currentEpisodeName: String = "",
    switchNotice: String? = null,
    danmakuEnabled: Boolean = true,
    danmakuItems: List<FfiDanmakuItem> = emptyList(),
    isLoadingDanmaku: Boolean = false,
    onDanmakuEnabledChange: (Boolean) -> Unit = {},
    onReloadDanmaku: () -> Unit = {},
    onTryAutoFallbackLine: (String) -> Boolean = { false },
    onSwitchLineEpisode: (Int, Int) -> Unit = { _, _ -> },
    onClearSwitchNotice: () -> Unit = {},
) {
    val context = LocalContext.current
    val controller = remember(context) { UnifiedIrisPlayerController(context) }
    val danmakuController = rememberIrisDanmakuController()
    val snapshot by controller.snapshot.collectAsStateWithLifecycle()

    var currentUrl by remember(initialUrl, playbackRequestId) { mutableStateOf(initialUrl ?: DEFAULT_TV_STREAM_URL) }
    var currentTitle by remember(initialTitle, playbackRequestId) { mutableStateOf(initialTitle ?: "TV 测试流") }
    var danmakuConfig by remember { mutableStateOf(DanmakuOverlayConfig(enabled = danmakuEnabled)) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(danmakuEnabled) {
        if (danmakuConfig.enabled != danmakuEnabled) {
            danmakuConfig = danmakuConfig.copy(enabled = danmakuEnabled)
        }
    }

    val mappedDanmakuItems = remember(danmakuItems) {
        danmakuItems.map { item ->
            IrisDanmakuEntry(
                timeMs = item.timeMs.toLong(),
                mode = when (item.mode) {
                    FfiDanmakuMode.SCROLL -> IrisDanmakuMode.SCROLL
                    FfiDanmakuMode.TOP -> IrisDanmakuMode.TOP
                    FfiDanmakuMode.BOTTOM -> IrisDanmakuMode.BOTTOM
                },
                colorRgb = item.colorRgb.toInt(),
                text = item.text,
            )
        }
    }

    var hudVisible by remember { mutableStateOf(true) }
    var hudTick by remember { mutableIntStateOf(0) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    var showLineDrawer by remember { mutableStateOf(false) }

    var hasLoadedCurrentStream by remember(initialUrl, playbackRequestId) { mutableStateOf(false) }
    var activeLoadedKey by remember { mutableStateOf<String?>(null) }
    var lastAutoFallbackKey by remember { mutableStateOf<String?>(null) }

    val anyPanelOpen = showSettingsPanel || showLineDrawer

    val playButtonFocus = remember { FocusRequester() }
    val panelCloseFocus = remember { FocusRequester() }
    val lineDrawerFocus = remember { FocusRequester() }
    val errorSwitchFocus = remember { FocusRequester() }

    fun bumpHud() {
        hudVisible = true
        hudTick++
    }

    fun buildTvHeaders(): Map<String, String> =
        if (initialHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            initialHeaders
        } else {
            initialHeaders + ("User-Agent" to "IrisopticTV/0.1")
        }

    // Remote back key: close drawers first, then exit player
    BackHandler {
        when {
            showLineDrawer -> {
                showLineDrawer = false
                bumpHud()
            }
            showSettingsPanel -> {
                showSettingsPanel = false
                bumpHud()
            }
            else -> onBack()
        }
    }

    LaunchedEffect(initialUrl, initialTitle, initialHeaders, initialStartPositionMs, playbackRequestId, autoPlay) {
        if (autoPlay && !initialUrl.isNullOrBlank()) {
            val trimmedUrl = initialUrl.trim()
            val streamKey = "$trimmedUrl#$playbackRequestId"
            hasLoadedCurrentStream = false
            activeLoadedKey = null
            controller.load(
                PlaybackMediaSpec(
                    url = trimmedUrl,
                    title = initialTitle ?: "TV 播放",
                    headers = buildTvHeaders(),
                    startPositionMs = initialStartPositionMs.coerceAtLeast(0L),
                ),
            )
            activeLoadedKey = streamKey
        }
    }

    LaunchedEffect(activeLoadedKey, snapshot.state, snapshot.isPlaying) {
        val expectedKey = initialUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it#$playbackRequestId" }
        if (activeLoadedKey != null && activeLoadedKey == expectedKey) {
            if (!hasLoadedCurrentStream && (snapshot.isPlaying || snapshot.state == PlaybackLifecycleState.READY)) {
                hasLoadedCurrentStream = true
                onClearSwitchNotice()
            }
        }
    }

    LaunchedEffect(activeLoadedKey, snapshot.state, snapshot.errorDetail, lines.size) {
        val expectedKey = initialUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it#$playbackRequestId" }
        val loadedKey = activeLoadedKey ?: return@LaunchedEffect
        if (loadedKey != expectedKey) return@LaunchedEffect
        val liveSnapshot = controller.snapshot.value
        val errorMessage = liveSnapshot.errorDetail
            ?: if (liveSnapshot.state == PlaybackLifecycleState.ERROR) "播放加载失败" else null
        if (errorMessage != null && !hasLoadedCurrentStream && lines.size > 1) {
            val fallbackKey = "$loadedKey|$errorMessage"
            if (lastAutoFallbackKey != fallbackKey) {
                lastAutoFallbackKey = fallbackKey
                onTryAutoFallbackLine(errorMessage)
            }
        }
    }

    LaunchedEffect(hudVisible, hudTick, snapshot.isPlaying, anyPanelOpen) {
        if (hudVisible && snapshot.isPlaying && !anyPanelOpen) {
            delay(TV_HUD_AUTO_HIDE_MS)
            hudVisible = false
        }
    }

    LaunchedEffect(hudVisible, showSettingsPanel, showLineDrawer, snapshot.errorDetail, switchNotice, lines.size) {
        when {
            showLineDrawer -> runCatching { lineDrawerFocus.requestFocus() }
            showSettingsPanel -> runCatching { panelCloseFocus.requestFocus() }
            snapshot.errorDetail != null && switchNotice == null && lines.isNotEmpty() -> {
                runCatching { errorSwitchFocus.requestFocus() }
            }
            hudVisible -> runCatching { playButtonFocus.requestFocus() }
        }
    }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3_000L)
            notice = null
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            currentUrl = uri.toString()
            currentTitle = uri.lastPathSegment ?: "本地视频"
            controller.load(PlaybackMediaSpec(url = currentUrl, title = currentTitle))
            showSettingsPanel = false
            notice = "已加载本地视频：$currentTitle"
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvCinemaBlack)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    val key = event.key
                    if (key == Key.Back || key == Key.Escape) {
                        return@onPreviewKeyEvent false
                    }
                    if (!hudVisible && !anyPanelOpen && snapshot.errorDetail == null) {
                        bumpHud()
                        return@onPreviewKeyEvent true
                    }
                    hudTick++
                }
                false
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                when {
                    showLineDrawer -> {
                        showLineDrawer = false
                        bumpHud()
                    }
                    showSettingsPanel -> {
                        showSettingsPanel = false
                        bumpHud()
                    }
                    else -> {
                        hudVisible = !hudVisible
                        if (hudVisible) hudTick++
                    }
                }
            },
    ) {
        // Full-bleed video canvas + danmaku
        IrisVideoSurface(
            controller = controller,
            engine = snapshot.engine,
            aspectMode = snapshot.aspectMode,
            modifier = Modifier.fillMaxSize(),
        )
        TvDanmakuLayer(
            controller = danmakuController,
            config = danmakuConfig,
            isPlaying = snapshot.isPlaying,
            progressFlow = controller.progress,
            danmakuItems = mappedDanmakuItems,
            modifier = Modifier.fillMaxSize(),
        )

        // Top gradient bar
        AnimatedVisibility(
            visible = hudVisible && !anyPanelOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(260)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            TvPlayerTopBar(
                title = currentTitle,
                subtitle = buildTvStatusSubtitle(snapshot),
                onBack = onBack,
                onCycleAspect = {
                    val modes = VideoAspectMode.entries
                    controller.setAspectMode(modes[(modes.indexOf(snapshot.aspectMode) + 1) % modes.size])
                    bumpHud()
                },
                onOpenSettings = {
                    showLineDrawer = false
                    showSettingsPanel = true
                    hudVisible = true
                },
            )
        }

        // Top soft translucent auto-switch notice capsule
        if (switchNotice != null && !anyPanelOpen) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 84.dp, start = 32.dp, end = 32.dp),
                shape = RoundedCornerShape(999.dp),
                color = TvCinemaPanel,
                border = BorderStroke(1.dp, TvCinemaAccent.copy(alpha = 0.6f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = null,
                        tint = TvCinemaAccent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = switchNotice,
                        color = TvCinemaTextPrimary,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else if (snapshot.errorDetail != null && !anyPanelOpen) {
            // TV D-pad focusable error card with quick line switch & retry
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 48.dp)
                    .width(520.dp),
                shape = RoundedCornerShape(18.dp),
                color = TvCinemaPanel,
                border = BorderStroke(1.dp, TvCinemaError.copy(alpha = 0.55f)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "当前线路播放失败",
                        color = TvCinemaError,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = snapshot.errorDetail ?: "播放加载失败",
                        color = TvCinemaTextSecondary,
                        fontSize = 14.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (lines.isNotEmpty()) {
                            TvFocusablePill(
                                onClick = {
                                    showSettingsPanel = false
                                    showLineDrawer = true
                                    hudVisible = true
                                },
                                bgColor = TvCinemaAccent.copy(alpha = 0.28f),
                                selected = true,
                                modifier = Modifier.focusRequester(errorSwitchFocus),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapVert,
                                        contentDescription = null,
                                        tint = TvCinemaTextPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "切换线路",
                                        color = TvCinemaTextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        TvFocusablePill(
                            onClick = {
                                if (currentUrl.isNotBlank()) {
                                    controller.load(
                                        PlaybackMediaSpec(
                                            url = currentUrl,
                                            title = currentTitle,
                                            headers = buildTvHeaders(),
                                        ),
                                    )
                                }
                            },
                            bgColor = TvCinemaPill,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = TvCinemaTextPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "重试",
                                    color = TvCinemaTextPrimary,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }
            }
        } else if (notice != null && !anyPanelOpen) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 84.dp, start = 32.dp, end = 32.dp),
                shape = RoundedCornerShape(10.dp),
                color = TvCinemaPanel,
                border = BorderStroke(1.dp, TvCinemaHairline),
            ) {
                Text(
                    text = notice.orEmpty(),
                    color = TvCinemaTextPrimary,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        // Bottom floating 10-ft control bar
        AnimatedVisibility(
            visible = hudVisible && !anyPanelOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(260)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            TvPlayerBottomBar(
                snapshot = snapshot,
                progressFlow = controller.progress,
                danmakuEnabled = danmakuConfig.enabled,
                hasLines = lines.isNotEmpty(),
                playButtonFocus = playButtonFocus,
                onTogglePlayPause = {
                    if (controller.progress.value.durationMs <= 0L && !snapshot.isPlaying && currentUrl.isNotBlank()) {
                        controller.load(
                            PlaybackMediaSpec(
                                url = currentUrl,
                                title = currentTitle,
                                headers = buildTvHeaders(),
                            ),
                        )
                    } else {
                        controller.togglePlayPause()
                    }
                    bumpHud()
                },
                onReplay10 = {
                    controller.seekTo((controller.progress.value.positionMs - 10_000L).coerceAtLeast(0L))
                    bumpHud()
                },
                onForward10 = {
                    controller.seekTo(controller.progress.value.positionMs + 10_000L)
                    bumpHud()
                },
                onOpenLineDrawer = {
                    showSettingsPanel = false
                    showLineDrawer = true
                    hudVisible = true
                },
                onCycleSpeed = {
                    val idx = TV_SPEEDS.indexOfFirst { abs(it - snapshot.speed) < 0.05f }
                    controller.setSpeed(TV_SPEEDS[(idx + 1) % TV_SPEEDS.size])
                    bumpHud()
                },
                onToggleDanmaku = {
                    val nextEnabled = !danmakuConfig.enabled
                    danmakuConfig = danmakuConfig.copy(enabled = nextEnabled)
                    onDanmakuEnabledChange(nextEnabled)
                    bumpHud()
                },
                onOpenSettings = {
                    showLineDrawer = false
                    showSettingsPanel = true
                    hudVisible = true
                },
            )
        }

        // Right-side D-pad line & episode drawer
        AnimatedVisibility(
            visible = showLineDrawer && lines.isNotEmpty(),
            enter = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutHorizontally(tween(180)) { it / 2 },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            TvPlayerLineEpisodeDrawer(
                lines = lines,
                currentLineIndex = currentLineIndex,
                currentEpisodeName = currentEpisodeName,
                lineProbeMap = lineProbeMap,
                initialFocus = lineDrawerFocus,
                onSelectLineEpisode = { lineIdx, epIdx ->
                    showLineDrawer = false
                    onSwitchLineEpisode(lineIdx, epIdx)
                    bumpHud()
                },
                onClose = {
                    showLineDrawer = false
                    bumpHud()
                },
            )
        }

        // Right-side settings drawer
        AnimatedVisibility(
            visible = showSettingsPanel,
            enter = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutHorizontally(tween(180)) { it / 2 },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            TvPlayerSettingsDrawer(
                snapshot = snapshot,
                danmakuEnabled = danmakuConfig.enabled,
                danmakuCount = danmakuItems.size,
                isLoadingDanmaku = isLoadingDanmaku,
                closeFocus = panelCloseFocus,
                onClose = {
                    showSettingsPanel = false
                    bumpHud()
                },
                onSwitchEngine = controller::switchEngine,
                onSelectAspect = controller::setAspectMode,
                onSelectVideoTrack = controller::selectVideoTrack,
                onSelectAudioTrack = controller::selectAudioTrack,
                onSelectSubtitleTrack = controller::selectSubtitleTrack,
                onToggleDanmaku = {
                    val nextEnabled = !danmakuConfig.enabled
                    danmakuConfig = danmakuConfig.copy(enabled = nextEnabled)
                    onDanmakuEnabledChange(nextEnabled)
                },
                onReloadDanmaku = onReloadDanmaku,
                onSendSampleDanmaku = { danmakuController.sendSampleDanmaku() },
                onReloadStream = {
                    controller.load(
                        PlaybackMediaSpec(
                            url = currentUrl,
                            title = currentTitle,
                            headers = mapOf("User-Agent" to "IrisopticTV/0.1"),
                        ),
                    )
                    showSettingsPanel = false
                },
                onPickLocalFile = { openDocumentLauncher.launch(arrayOf("video/*", "audio/*")) },
                onLaunchExternal = {
                    ExternalPlayerLauncher.launch(
                        context,
                        PlaybackMediaSpec(url = currentUrl, title = currentTitle),
                    ).onFailure { notice = "外部播放器不可用: ${it.message}" }
                },
            )
        }
    }
}

@Composable
private fun TvPlayerTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onCycleAspect: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent),
                ),
            )
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TvFocusablePill(
            onClick = onBack,
            bgColor = TvCinemaPill,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = TvCinemaTextPrimary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "返回",
                    color = TvCinemaTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = TvCinemaTextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = TvCinemaTextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvHudIconButton(
                icon = Icons.Rounded.AspectRatio,
                contentDescription = "切换画面比例",
                onClick = onCycleAspect,
            )
            TvHudIconButton(
                icon = Icons.Rounded.Tune,
                contentDescription = "播放设置",
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun TvDanmakuLayer(
    controller: app.irisoptic.player.danmaku.IrisDanmakuController,
    config: DanmakuOverlayConfig,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlayerProgress>,
    danmakuItems: List<IrisDanmakuEntry>,
    modifier: Modifier = Modifier,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    IrisDanmakuOverlay(
        controller = controller,
        config = config,
        isPlaying = isPlaying,
        positionMs = progress.positionMs,
        danmakuItems = danmakuItems,
        modifier = modifier,
    )
}

@Composable
private fun TvTimelineRow(
    progressFlow: StateFlow<PlayerProgress>,
) {
    val progressState by progressFlow.collectAsStateWithLifecycle()
    val durationMs = progressState.durationMs.coerceAtLeast(0L)
    val progress = if (durationMs > 0L) (progressState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val buffered = (progressState.bufferedPercent / 100f).coerceIn(0f, 1f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = formatTvTime(progressState.positionMs),
            color = TvCinemaTextPrimary,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
        )
        TvCinemaProgressBar(
            progress = progress,
            buffered = buffered,
            modifier = Modifier
                .weight(1f)
                .height(16.dp),
        )
        Text(
            text = formatTvTime(durationMs),
            color = TvCinemaTextSecondary,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun TvPlayerBottomBar(
    snapshot: PlayerSnapshot,
    progressFlow: StateFlow<PlayerProgress>,
    danmakuEnabled: Boolean,
    hasLines: Boolean,
    playButtonFocus: FocusRequester,
    onTogglePlayPause: () -> Unit,
    onReplay10: () -> Unit,
    onForward10: () -> Unit,
    onOpenLineDrawer: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f)),
                ),
            )
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Full-width precision progress bar with localized progress subscription
        TvTimelineRow(progressFlow = progressFlow)

        // Icon-first transport bar with 3dp white focus rings
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvHudIconButton(
                    icon = if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (snapshot.isPlaying) "暂停" else "播放",
                    onClick = onTogglePlayPause,
                    size = 52.dp,
                    iconSize = 28.dp,
                    bgColor = TvCinemaPrimaryBtn,
                    tint = TvCinemaPrimaryBtnFg,
                    modifier = Modifier.focusRequester(playButtonFocus),
                )
                TvHudIconButton(
                    icon = Icons.Rounded.Replay10,
                    contentDescription = "快退 10 秒",
                    onClick = onReplay10,
                )
                TvHudIconButton(
                    icon = Icons.Rounded.Forward10,
                    contentDescription = "快进 10 秒",
                    onClick = onForward10,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (hasLines) {
                    TvFocusablePill(
                        onClick = onOpenLineDrawer,
                        bgColor = TvCinemaPill,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapVert,
                                contentDescription = "线路与选集",
                                tint = TvCinemaTextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "线路/选集",
                                color = TvCinemaTextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                TvFocusablePill(
                    onClick = onCycleSpeed,
                    bgColor = TvCinemaPill,
                ) {
                    Text(
                        text = formatTvSpeed(snapshot.speed),
                        color = TvCinemaTextPrimary,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                TvHudIconButton(
                    icon = if (danmakuEnabled) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                    contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
                    tint = if (danmakuEnabled) TvCinemaAccent else TvCinemaTextSecondary,
                    onClick = onToggleDanmaku,
                )
                TvHudIconButton(
                    icon = Icons.Rounded.Tune,
                    contentDescription = "内核与轨道设置",
                    onClick = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun TvCinemaProgressBar(
    progress: Float,
    buffered: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val trackHeight = 4.dp.toPx()
        val y = (size.height - trackHeight) / 2f
        val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        drawRoundRect(
            color = Color.White.copy(alpha = 0.18f),
            topLeft = Offset(0f, y),
            size = Size(size.width, trackHeight),
            cornerRadius = radius,
        )
        if (buffered > 0f) {
            drawRoundRect(
                color = Color.White.copy(alpha = 0.30f),
                topLeft = Offset(0f, y),
                size = Size(size.width * buffered, trackHeight),
                cornerRadius = radius,
            )
        }
        val activeWidth = size.width * progress
        if (activeWidth > 0f) {
            drawRoundRect(
                color = TvCinemaAccent,
                topLeft = Offset(0f, y),
                size = Size(activeWidth, trackHeight),
                cornerRadius = radius,
            )
        }
        drawCircle(
            color = Color.White,
            radius = 6.dp.toPx(),
            center = Offset(activeWidth.coerceIn(6.dp.toPx(), (size.width - 6.dp.toPx()).coerceAtLeast(6.dp.toPx())), size.height / 2f),
        )
    }
}

@Composable
private fun TvHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconSize: Dp = 24.dp,
    bgColor: Color = TvCinemaPill,
    tint: Color = TvCinemaTextPrimary,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "tvHudIconScale",
    )

    Surface(
        modifier = modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(
            width = if (focused) 3.dp else 1.dp,
            color = if (focused) TvCinemaFocusRing else TvCinemaHairline,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun TvFocusablePill(
    onClick: () -> Unit,
    bgColor: Color,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "tvPillScale",
    )

    Surface(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) TvCinemaAccent.copy(alpha = 0.24f) else bgColor,
        border = BorderStroke(
            width = if (focused) 3.dp else 1.dp,
            color = when {
                focused -> TvCinemaFocusRing
                selected -> TvCinemaAccent
                else -> TvCinemaHairline
            },
        ),
        content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvPlayerSettingsDrawer(
    snapshot: PlayerSnapshot,
    danmakuEnabled: Boolean,
    danmakuCount: Int,
    isLoadingDanmaku: Boolean,
    closeFocus: FocusRequester,
    onClose: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
    onSelectAspect: (VideoAspectMode) -> Unit,
    onSelectVideoTrack: (String) -> Unit,
    onSelectAudioTrack: (String) -> Unit,
    onSelectSubtitleTrack: (String) -> Unit,
    onToggleDanmaku: () -> Unit,
    onReloadDanmaku: () -> Unit,
    onSendSampleDanmaku: () -> Unit,
    onReloadStream: () -> Unit,
    onPickLocalFile: () -> Unit,
    onLaunchExternal: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .width(360.dp)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
        color = TvCinemaPanel,
        border = BorderStroke(1.dp, TvCinemaHairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "播放设置",
                    color = TvCinemaTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                )
                TvHudIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "关闭设置",
                    onClick = onClose,
                    size = 40.dp,
                    iconSize = 20.dp,
                    modifier = Modifier.focusRequester(closeFocus),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TvDrawerSectionTitle("播放内核")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PlayerEngineKind.entries.forEach { kind ->
                        TvDrawerOption(
                            label = if (kind == PlayerEngineKind.EXO) "ExoPlayer + FFmpeg" else "libmpv",
                            selected = snapshot.engine == kind,
                            onClick = { onSwitchEngine(kind) },
                        )
                    }
                }

                TvDrawerSectionTitle("画面比例")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VideoAspectMode.entries.forEach { mode ->
                        TvDrawerOption(
                            label = mode.tvLabel(),
                            selected = snapshot.aspectMode == mode,
                            onClick = { onSelectAspect(mode) },
                        )
                    }
                }

                TvTrackRow("画质轨", snapshot.videoTracks, onSelectVideoTrack)
                TvTrackRow("音轨", snapshot.audioTracks, onSelectAudioTrack)
                TvTrackRow("字幕轨", snapshot.subtitleTracks, onSelectSubtitleTrack)

                TvDrawerSectionTitle("弹幕 (AkDanmaku)")
                val danmakuSummary = when {
                    !danmakuEnabled -> "直连弹幕已关闭"
                    isLoadingDanmaku -> "正在匹配直连弹幕…"
                    danmakuCount > 0 -> "已加载 $danmakuCount 条直连弹幕"
                    else -> "暂无匹配直连弹幕"
                }
                Text(
                    text = danmakuSummary,
                    color = TvCinemaTextMuted,
                    fontSize = 12.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvDrawerOption(
                        label = if (danmakuEnabled) "弹幕：开" else "弹幕：关",
                        selected = danmakuEnabled,
                        onClick = onToggleDanmaku,
                    )
                    if (danmakuEnabled) {
                        TvDrawerOption(
                            label = if (isLoadingDanmaku) "拉取中…" else "重新拉取",
                            selected = false,
                            onClick = onReloadDanmaku,
                        )
                    }
                    TvDrawerOption(
                        label = "发送测试弹幕",
                        selected = false,
                        onClick = onSendSampleDanmaku,
                    )
                }

                TvDrawerSectionTitle("片源与工具")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvDrawerActionChip(
                        icon = Icons.Rounded.Refresh,
                        label = "重新加载流",
                        onClick = onReloadStream,
                    )
                    TvDrawerActionChip(
                        icon = Icons.Rounded.FolderOpen,
                        label = "本地文件",
                        onClick = onPickLocalFile,
                    )
                    TvDrawerActionChip(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = "外部播放器",
                        onClick = onLaunchExternal,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvDrawerSectionTitle(text: String) {
    Text(
        text = text,
        color = TvCinemaTextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun TvDrawerOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    TvFocusablePill(
        onClick = onClick,
        bgColor = Color.White.copy(alpha = 0.06f),
        selected = selected,
    ) {
        Text(
            text = label,
            color = if (selected) TvCinemaTextPrimary else TvCinemaTextSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun TvDrawerActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    TvFocusablePill(
        onClick = onClick,
        bgColor = Color.White.copy(alpha = 0.06f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TvCinemaTextPrimary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                color = TvCinemaTextPrimary,
                fontSize = 13.sp,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvTrackRow(
    label: String,
    tracks: List<TrackOption>,
    onSelect: (String) -> Unit,
) {
    TvDrawerSectionTitle(label)
    if (tracks.isEmpty()) {
        Text(
            text = "暂无可选$label",
            color = TvCinemaTextMuted,
            fontSize = 12.sp,
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            tracks.forEach { option ->
                TvDrawerOption(
                    label = option.label,
                    selected = option.selected,
                    onClick = { onSelect(option.id) },
                )
            }
        }
    }
}

private fun buildTvStatusSubtitle(snapshot: PlayerSnapshot): String {
    val engine = if (snapshot.engine == PlayerEngineKind.EXO) "ExoPlayer" else "libmpv"
    val state = when {
        snapshot.errorDetail != null -> "错误"
        snapshot.isPlaying -> "播放中"
        else -> snapshot.state.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }
    }
    return "$engine · $state · 缓冲 ${snapshot.bufferedPercent}%"
}

private fun VideoAspectMode.tvLabel(): String = when (this) {
    VideoAspectMode.FIT -> "适应"
    VideoAspectMode.FILL -> "填充"
    VideoAspectMode.RATIO_16_9 -> "16:9"
    VideoAspectMode.RATIO_4_3 -> "4:3"
}

private fun formatTvSpeed(speed: Float): String {
    return if (speed % 1f == 0f) {
        String.format(Locale.US, "%.1f×", speed)
    } else {
        "${speed}×"
    }
}

private fun formatTvTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val min = (totalSec % 3600L) / 60L
    val sec = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, min, sec)
    } else {
        String.format(Locale.US, "%02d:%02d", min, sec)
    }
}

private const val TV_HUD_AUTO_HIDE_MS = 4_000L
private val TV_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private const val DEFAULT_TV_STREAM_URL = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
