package app.irisoptic.uimobile

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import app.irisoptic.player.util.PipHelper
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDanmakuMode
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine

private val CinemaBlack = Color(0xFF000000)
private val CinemaSurface = Color(0xEB121216)
private val CinemaPill = Color(0xD91A1A1F)
private val CinemaHairline = Color(0x26FFFFFF)
private val CinemaPrimaryBtn = Color(0xFFF5F5F7)
private val CinemaPrimaryBtnFg = Color(0xFF09090B)
private val CinemaAccent = Color(0xFF0A84FF)
private val CinemaTextPrimary = Color(0xFFF5F5F7)
private val CinemaTextSecondary = Color(0xFFA1A1AA)
private val CinemaTextMuted = Color(0xFF71717A)
private val CinemaError = Color(0xFFFF453A)

private enum class MobileSettingsTab(val label: String) {
    Playback("播放"),
    Tracks("轨道"),
    Danmaku("弹幕"),
    Source("片源"),
}

@Composable
fun MobileTestPlayerScreen(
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

    var urlInput by remember(initialUrl, playbackRequestId) { mutableStateOf(initialUrl ?: DEFAULT_TEST_STREAM_URL) }
    var currentTitle by remember(initialTitle, playbackRequestId) { mutableStateOf(initialTitle ?: "Big Buck Bunny 测试流") }
    var preferSoftDecode by remember { mutableStateOf(false) }
    var danmakuConfig by remember { mutableStateOf(DanmakuOverlayConfig(enabled = danmakuEnabled)) }
    var actionNotice by remember { mutableStateOf<String?>(null) }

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
    var showLineSheet by remember { mutableStateOf(false) }
    var settingsTab by remember { mutableStateOf(MobileSettingsTab.Playback) }
    var scrubPositionMs by remember { mutableStateOf<Long?>(null) }

    var hasLoadedCurrentStream by remember(initialUrl, playbackRequestId) { mutableStateOf(false) }
    var activeLoadedKey by remember { mutableStateOf<String?>(null) }
    var lastAutoFallbackKey by remember { mutableStateOf<String?>(null) }

    val anyPanelOpen = showSettingsPanel || showLineSheet

    fun bumpHud() {
        hudVisible = true
        hudTick++
    }

    fun buildRequestHeaders(): Map<String, String> =
        if (initialHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            initialHeaders
        } else {
            initialHeaders + ("User-Agent" to "Irisoptic/0.1")
        }

    BackHandler {
        when {
            showLineSheet -> {
                showLineSheet = false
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
                    title = initialTitle ?: "正在播放",
                    headers = buildRequestHeaders(),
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

    LaunchedEffect(hudVisible, hudTick, snapshot.isPlaying, anyPanelOpen, scrubPositionMs) {
        if (hudVisible && snapshot.isPlaying && !anyPanelOpen && scrubPositionMs == null) {
            delay(HUD_AUTO_HIDE_MS)
            hudVisible = false
        }
    }

    LaunchedEffect(actionNotice) {
        if (actionNotice != null) {
            delay(2_800L)
            actionNotice = null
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
            urlInput = uri.toString()
            currentTitle = uri.lastPathSegment ?: "本地视频文件"
            controller.load(PlaybackMediaSpec(url = urlInput, title = currentTitle))
            showSettingsPanel = false
            actionNotice = "已加载本地媒体：$currentTitle"
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CinemaBlack)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                when {
                    showLineSheet -> {
                        showLineSheet = false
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
        // Full-bleed video stage + danmaku layer
        IrisVideoSurface(
            controller = controller,
            engine = snapshot.engine,
            aspectMode = snapshot.aspectMode,
            modifier = Modifier.fillMaxSize(),
        )
        MobileDanmakuLayer(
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
            MobilePlayerTopBar(
                title = currentTitle,
                subtitle = buildStatusSubtitle(snapshot),
                onBack = onBack,
                onCycleAspect = {
                    val modes = VideoAspectMode.entries
                    controller.setAspectMode(modes[(modes.indexOf(snapshot.aspectMode) + 1) % modes.size])
                    bumpHud()
                },
                onEnterPip = {
                    val ok = PipHelper.enterPip(context)
                    if (!ok) actionNotice = "当前设备或系统不支持画中画"
                    bumpHud()
                },
                onOpenSettings = {
                    showLineSheet = false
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
                    .padding(top = 72.dp, start = 16.dp, end = 16.dp),
                shape = RoundedCornerShape(999.dp),
                color = CinemaSurface,
                border = BorderStroke(1.dp, CinemaAccent.copy(alpha = 0.55f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = null,
                        tint = CinemaAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = switchNotice,
                        color = CinemaTextPrimary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else if (snapshot.errorDetail != null && !anyPanelOpen) {
            // Error card with quick line switch & retry actions
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 420.dp),
                shape = RoundedCornerShape(16.dp),
                color = CinemaSurface,
                border = BorderStroke(1.dp, CinemaError.copy(alpha = 0.5f)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "当前线路播放失败",
                        color = CinemaError,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = snapshot.errorDetail ?: "播放加载失败",
                        color = CinemaTextSecondary,
                        fontSize = 12.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (lines.isNotEmpty()) {
                            Button(
                                onClick = {
                                    showSettingsPanel = false
                                    showLineSheet = true
                                    hudVisible = true
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CinemaPrimaryBtn,
                                    contentColor = CinemaPrimaryBtnFg,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapVert,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("切换线路", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val target = urlInput.trim()
                                if (target.isNotEmpty()) {
                                    controller.load(
                                        PlaybackMediaSpec(
                                            url = target,
                                            title = currentTitle,
                                            headers = buildRequestHeaders(),
                                        ),
                                    )
                                }
                            },
                            border = BorderStroke(1.dp, CinemaHairline),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaTextPrimary),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("重试", fontSize = 13.sp)
                        }
                    }
                }
            }
        } else if (actionNotice != null && !anyPanelOpen) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp, start = 16.dp, end = 16.dp),
                shape = RoundedCornerShape(10.dp),
                color = CinemaSurface,
                border = BorderStroke(1.dp, CinemaHairline),
            ) {
                Text(
                    text = actionNotice.orEmpty(),
                    color = CinemaTextPrimary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        // Bottom floating cinema control bar
        AnimatedVisibility(
            visible = hudVisible && !anyPanelOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(260)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            MobilePlayerBottomBar(
                snapshot = snapshot,
                progressFlow = controller.progress,
                scrubPositionMs = scrubPositionMs,
                danmakuEnabled = danmakuConfig.enabled,
                hasLines = lines.isNotEmpty(),
                onScrubChange = {
                    scrubPositionMs = it
                    bumpHud()
                },
                onScrubCommit = {
                    controller.seekTo(it)
                    scrubPositionMs = null
                    bumpHud()
                },
                onTogglePlayPause = {
                    if (controller.progress.value.durationMs <= 0L && !snapshot.isPlaying && urlInput.isNotBlank()) {
                        controller.load(
                            PlaybackMediaSpec(
                                url = urlInput.trim(),
                                title = currentTitle,
                                headers = buildRequestHeaders(),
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
                onOpenLineSheet = {
                    showSettingsPanel = false
                    showLineSheet = true
                    hudVisible = true
                },
                onCycleSpeed = {
                    val idx = SPEED_OPTIONS.indexOfFirst { abs(it - snapshot.speed) < 0.05f }
                    val next = SPEED_OPTIONS[(idx + 1) % SPEED_OPTIONS.size]
                    controller.setSpeed(next)
                    bumpHud()
                },
                onToggleDanmaku = {
                    val nextEnabled = !danmakuConfig.enabled
                    danmakuConfig = danmakuConfig.copy(enabled = nextEnabled)
                    onDanmakuEnabledChange(nextEnabled)
                    bumpHud()
                },
                onOpenSettings = {
                    showLineSheet = false
                    showSettingsPanel = true
                    hudVisible = true
                },
            )
        }

        // Slide-up line / episode sheet
        AnimatedVisibility(
            visible = showLineSheet && lines.isNotEmpty(),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            MobilePlayerLineEpisodeSheet(
                lines = lines,
                currentLineIndex = currentLineIndex,
                currentEpisodeName = currentEpisodeName,
                lineProbeMap = lineProbeMap,
                onSelectLineEpisode = { lineIdx, epIdx ->
                    showLineSheet = false
                    onSwitchLineEpisode(lineIdx, epIdx)
                    bumpHud()
                },
                onClose = {
                    showLineSheet = false
                    bumpHud()
                },
            )
        }

        // Slide-up settings sheet (keeps main theater stage spotless)
        AnimatedVisibility(
            visible = showSettingsPanel,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 3 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            MobilePlayerSettingsSheet(
                snapshot = snapshot,
                activeTab = settingsTab,
                preferSoftDecode = preferSoftDecode,
                danmakuConfig = danmakuConfig,
                danmakuCount = danmakuItems.size,
                isLoadingDanmaku = isLoadingDanmaku,
                urlInput = urlInput,
                onSelectTab = { settingsTab = it },
                onClose = {
                    showSettingsPanel = false
                    bumpHud()
                },
                onSwitchEngine = controller::switchEngine,
                onToggleSoftDecode = {
                    preferSoftDecode = it
                    controller.setSoftwareDecodePreferred(it)
                },
                onSelectAspect = controller::setAspectMode,
                onSelectSpeed = controller::setSpeed,
                onSelectVideoTrack = controller::selectVideoTrack,
                onSelectAudioTrack = controller::selectAudioTrack,
                onSelectSubtitleTrack = controller::selectSubtitleTrack,
                onUpdateDanmaku = { updated ->
                    val toggled = updated.enabled != danmakuConfig.enabled
                    danmakuConfig = updated
                    if (toggled) onDanmakuEnabledChange(updated.enabled)
                },
                onReloadDanmaku = onReloadDanmaku,
                onSendSampleDanmaku = { danmakuController.sendSampleDanmaku() },
                onUrlChange = { urlInput = it },
                onLoadUrl = {
                    val trimmed = urlInput.trim()
                    if (trimmed.isNotEmpty()) {
                        controller.load(
                            PlaybackMediaSpec(
                                url = trimmed,
                                title = currentTitle,
                                headers = mapOf("User-Agent" to "Irisoptic/0.1"),
                            ),
                        )
                        showSettingsPanel = false
                        actionNotice = null
                    }
                },
                onPickLocalFile = { openDocumentLauncher.launch(arrayOf("video/*", "audio/*")) },
                onLaunchExternal = {
                    val spec = PlaybackMediaSpec(url = urlInput.trim(), title = currentTitle)
                    ExternalPlayerLauncher.launch(context, spec).onFailure {
                        actionNotice = "外部播放器唤起失败: ${it.message}"
                    }
                },
            )
        }
    }
}

@Composable
private fun MobilePlayerTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onCycleAspect: () -> Unit,
    onEnterPip: () -> Unit,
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Prominent matte back pill
        Surface(
            onClick = onBack,
            shape = RoundedCornerShape(999.dp),
            color = CinemaPill,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = CinemaTextPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "返回",
                    color = CinemaTextPrimary,
                    fontSize = 13.sp,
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
                color = CinemaTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = CinemaTextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MobileHudIconButton(
                icon = Icons.Rounded.AspectRatio,
                contentDescription = "切换画面比例",
                onClick = onCycleAspect,
            )
            MobileHudIconButton(
                icon = Icons.Rounded.PictureInPictureAlt,
                contentDescription = "画中画",
                onClick = onEnterPip,
            )
            MobileHudIconButton(
                icon = Icons.Rounded.Tune,
                contentDescription = "播放设置",
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun MobileDanmakuLayer(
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
private fun MobileTimelineRow(
    progressFlow: StateFlow<PlayerProgress>,
    scrubPositionMs: Long?,
    onScrubChange: (Long) -> Unit,
    onScrubCommit: (Long) -> Unit,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val durationMs = progress.durationMs.coerceAtLeast(0L)
    val displayPosMs = (scrubPositionMs ?: progress.positionMs).coerceIn(0L, durationMs.coerceAtLeast(1L))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = formatTimeMs(displayPosMs),
            color = CinemaTextPrimary,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
        )
        Slider(
            value = if (durationMs > 0L) displayPosMs.toFloat() else 0f,
            onValueChange = { if (durationMs > 0L) onScrubChange(it.toLong()) },
            onValueChangeFinished = { scrubPositionMs?.let(onScrubCommit) },
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            enabled = durationMs > 0L,
            modifier = Modifier
                .weight(1f)
                .height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = CinemaAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                disabledThumbColor = Color.White.copy(alpha = 0.4f),
                disabledActiveTrackColor = CinemaAccent.copy(alpha = 0.4f),
                disabledInactiveTrackColor = Color.White.copy(alpha = 0.14f),
            ),
        )
        Text(
            text = formatTimeMs(durationMs),
            color = CinemaTextSecondary,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun MobilePlayerBottomBar(
    snapshot: PlayerSnapshot,
    progressFlow: StateFlow<PlayerProgress>,
    scrubPositionMs: Long?,
    danmakuEnabled: Boolean,
    hasLines: Boolean,
    onScrubChange: (Long) -> Unit,
    onScrubCommit: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onReplay10: () -> Unit,
    onForward10: () -> Unit,
    onOpenLineSheet: () -> Unit,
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Full-width precision timeline with localized progress subscription
        MobileTimelineRow(
            progressFlow = progressFlow,
            scrubPositionMs = scrubPositionMs,
            onScrubChange = onScrubChange,
            onScrubCommit = onScrubCommit,
        )

        // Icon-first transport row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = CinemaPrimaryBtn,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (snapshot.isPlaying) "暂停" else "播放",
                            tint = CinemaPrimaryBtnFg,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                MobileHudIconButton(
                    icon = Icons.Rounded.Replay10,
                    contentDescription = "快退 10 秒",
                    onClick = onReplay10,
                )
                MobileHudIconButton(
                    icon = Icons.Rounded.Forward10,
                    contentDescription = "快进 10 秒",
                    onClick = onForward10,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasLines) {
                    Surface(
                        onClick = onOpenLineSheet,
                        shape = RoundedCornerShape(999.dp),
                        color = CinemaPill,
                        border = BorderStroke(1.dp, CinemaHairline),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapVert,
                                contentDescription = "线路与选集",
                                tint = CinemaTextPrimary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "线路/选集",
                                color = CinemaTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                Surface(
                    onClick = onCycleSpeed,
                    shape = RoundedCornerShape(999.dp),
                    color = CinemaPill,
                    border = BorderStroke(1.dp, CinemaHairline),
                ) {
                    Text(
                        text = formatSpeedLabel(snapshot.speed),
                        color = CinemaTextPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                MobileHudIconButton(
                    icon = if (danmakuEnabled) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                    contentDescription = if (danmakuEnabled) "关闭弹幕" else "开启弹幕",
                    tint = if (danmakuEnabled) CinemaAccent else CinemaTextSecondary,
                    onClick = onToggleDanmaku,
                )
                MobileHudIconButton(
                    icon = Icons.Rounded.Tune,
                    contentDescription = "内核与轨道设置",
                    onClick = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun MobileHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = CinemaTextPrimary,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobilePlayerSettingsSheet(
    snapshot: PlayerSnapshot,
    activeTab: MobileSettingsTab,
    preferSoftDecode: Boolean,
    danmakuConfig: DanmakuOverlayConfig,
    danmakuCount: Int,
    isLoadingDanmaku: Boolean,
    urlInput: String,
    onSelectTab: (MobileSettingsTab) -> Unit,
    onClose: () -> Unit,
    onSwitchEngine: (PlayerEngineKind) -> Unit,
    onToggleSoftDecode: (Boolean) -> Unit,
    onSelectAspect: (VideoAspectMode) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectVideoTrack: (String) -> Unit,
    onSelectAudioTrack: (String) -> Unit,
    onSelectSubtitleTrack: (String) -> Unit,
    onUpdateDanmaku: (DanmakuOverlayConfig) -> Unit,
    onReloadDanmaku: () -> Unit,
    onSendSampleDanmaku: () -> Unit,
    onUrlChange: (String) -> Unit,
    onLoadUrl: () -> Unit,
    onPickLocalFile: () -> Unit,
    onLaunchExternal: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
            .fillMaxHeight(0.72f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = CinemaSurface,
        border = BorderStroke(1.dp, CinemaHairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Sheet header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MobileSettingsTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        Surface(
                            onClick = { onSelectTab(tab) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) CinemaPrimaryBtn else Color.White.copy(alpha = 0.06f),
                        ) {
                            Text(
                                text = tab.label,
                                color = if (selected) CinemaPrimaryBtnFg else CinemaTextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                MobileHudIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "关闭设置",
                    tint = CinemaTextSecondary,
                    onClick = onClose,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (activeTab) {
                    MobileSettingsTab.Playback -> {
                        SettingsGroupLabel("播放内核与解码")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PlayerEngineKind.entries.forEach { kind ->
                                CinemaOptionPill(
                                    label = if (kind == PlayerEngineKind.EXO) "ExoPlayer + FFmpeg" else "libmpv",
                                    selected = snapshot.engine == kind,
                                    onClick = { onSwitchEngine(kind) },
                                )
                            }
                            CinemaOptionPill(
                                label = if (preferSoftDecode) "软解优先" else "硬解优先",
                                selected = preferSoftDecode,
                                onClick = { onToggleSoftDecode(!preferSoftDecode) },
                            )
                        }
                        SettingsGroupLabel("画面比例")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VideoAspectMode.entries.forEach { mode ->
                                CinemaOptionPill(
                                    label = mode.displayLabel(),
                                    selected = snapshot.aspectMode == mode,
                                    onClick = { onSelectAspect(mode) },
                                )
                            }
                        }
                        SettingsGroupLabel("播放倍速")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SPEED_OPTIONS.forEach { speed ->
                                CinemaOptionPill(
                                    label = formatSpeedLabel(speed),
                                    selected = abs(snapshot.speed - speed) < 0.05f,
                                    onClick = { onSelectSpeed(speed) },
                                )
                            }
                        }
                    }

                    MobileSettingsTab.Tracks -> {
                        TrackSection("画质轨", snapshot.videoTracks, onSelectVideoTrack)
                        TrackSection("音轨", snapshot.audioTracks, onSelectAudioTrack)
                        TrackSection("字幕轨", snapshot.subtitleTracks, onSelectSubtitleTrack)
                    }

                    MobileSettingsTab.Danmaku -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("启用弹幕叠加", color = CinemaTextPrimary, fontSize = 14.sp)
                                val danmakuStatusText = when {
                                    !danmakuConfig.enabled -> "已关闭直连弹幕"
                                    isLoadingDanmaku -> "正在匹配直连弹幕…"
                                    danmakuCount > 0 -> "已加载 $danmakuCount 条直连弹幕"
                                    else -> "暂无匹配直连弹幕"
                                }
                                Text(danmakuStatusText, color = CinemaTextSecondary, fontSize = 12.sp)
                            }
                            Switch(
                                checked = danmakuConfig.enabled,
                                onCheckedChange = { onUpdateDanmaku(danmakuConfig.copy(enabled = it)) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CinemaAccent,
                                ),
                            )
                        }
                        DanmakuSliderRow(
                            label = "透明度",
                            valueText = "${(danmakuConfig.alpha * 100).toInt()}%",
                            value = danmakuConfig.alpha,
                            range = 0.2f..1.0f,
                            onChange = { onUpdateDanmaku(danmakuConfig.copy(alpha = it)) },
                        )
                        DanmakuSliderRow(
                            label = "字号缩放",
                            valueText = "${String.format(Locale.US, "%.1f", danmakuConfig.textScale)}×",
                            value = danmakuConfig.textScale,
                            range = 0.6f..1.8f,
                            onChange = { onUpdateDanmaku(danmakuConfig.copy(textScale = it)) },
                        )
                        DanmakuSliderRow(
                            label = "弹幕速度",
                            valueText = "${String.format(Locale.US, "%.1f", danmakuConfig.speedFactor)}×",
                            value = danmakuConfig.speedFactor,
                            range = 0.5f..2.0f,
                            onChange = { onUpdateDanmaku(danmakuConfig.copy(speedFactor = it)) },
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onReloadDanmaku,
                                enabled = danmakuConfig.enabled && !isLoadingDanmaku,
                                border = BorderStroke(1.dp, CinemaHairline),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaTextPrimary),
                            ) {
                                Text(if (isLoadingDanmaku) "拉取中…" else "重新拉取弹幕", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = onSendSampleDanmaku,
                                border = BorderStroke(1.dp, CinemaHairline),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaTextPrimary),
                            ) {
                                Text("发送测试弹幕", fontSize = 13.sp)
                            }
                        }
                    }

                    MobileSettingsTab.Source -> {
                        SettingsGroupLabel("流媒体地址 / 本地 URI")
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = onUrlChange,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text("输入 HTTP / HLS / DASH 地址", color = CinemaTextMuted) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = CinemaTextPrimary,
                                unfocusedTextColor = CinemaTextPrimary,
                                focusedBorderColor = CinemaAccent,
                                unfocusedBorderColor = CinemaHairline,
                                cursorColor = CinemaAccent,
                            ),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onLoadUrl,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CinemaPrimaryBtn,
                                    contentColor = CinemaPrimaryBtnFg,
                                ),
                            ) {
                                Text("加载并播放", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                            OutlinedButton(
                                onClick = onPickLocalFile,
                                border = BorderStroke(1.dp, CinemaHairline),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaTextPrimary),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("本地文件", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = onLaunchExternal,
                                border = BorderStroke(1.dp, CinemaHairline),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaTextPrimary),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("外部播放器", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupLabel(text: String) {
    Text(
        text = text,
        color = CinemaTextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun CinemaOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) CinemaAccent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, if (selected) CinemaAccent else CinemaHairline),
    ) {
        Text(
            text = label,
            color = if (selected) CinemaTextPrimary else CinemaTextSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun DanmakuSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = CinemaTextSecondary, fontSize = 12.sp)
            Text(valueText, color = CinemaTextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = CinemaAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackSection(
    title: String,
    tracks: List<TrackOption>,
    onSelect: (String) -> Unit,
) {
    SettingsGroupLabel(title)
    if (tracks.isEmpty()) {
        Text(
            text = "暂无可选$title",
            style = MaterialTheme.typography.bodySmall,
            color = CinemaTextMuted,
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tracks.forEach { option ->
                CinemaOptionPill(
                    label = option.label,
                    selected = option.selected,
                    onClick = { onSelect(option.id) },
                )
            }
        }
    }
}

private fun buildStatusSubtitle(snapshot: PlayerSnapshot): String {
    val engineName = if (snapshot.engine == PlayerEngineKind.EXO) "ExoPlayer" else "libmpv"
    val stateLabel = when {
        snapshot.errorDetail != null -> "错误"
        snapshot.isPlaying -> "播放中"
        else -> snapshot.state.name.lowercase(Locale.US).replaceFirstChar { it.uppercase() }
    }
    return "$engineName · $stateLabel · 缓冲 ${snapshot.bufferedPercent}%"
}

private fun VideoAspectMode.displayLabel(): String = when (this) {
    VideoAspectMode.FIT -> "适应"
    VideoAspectMode.FILL -> "填充"
    VideoAspectMode.RATIO_16_9 -> "16:9"
    VideoAspectMode.RATIO_4_3 -> "4:3"
}

private fun formatSpeedLabel(speed: Float): String {
    return if (speed % 1f == 0f) {
        String.format(Locale.US, "%.1f×", speed)
    } else {
        "${speed}×"
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private const val HUD_AUTO_HIDE_MS = 4_000L
private val SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private const val DEFAULT_TEST_STREAM_URL = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
