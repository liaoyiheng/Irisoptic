package app.irisoptic.uitv

import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.featurestate.CastResult
import app.irisoptic.featurestate.IrisPlaybackPrefs
import app.irisoptic.featurestate.IrisUiState
import app.irisoptic.featurestate.isDlnaCastUrl
import app.irisoptic.player.danmaku.DanmakuOverlayConfig
import app.irisoptic.player.danmaku.rememberIrisDanmakuController
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.util.ExternalPlayerLauncher
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDlnaDevice
import uniffi.iris_ffi.FfiLineProbeStatus
import uniffi.iris_ffi.FfiPlayLine
import uniffi.iris_ffi.FfiQualityOption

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
    candidateId: String? = null,
    onPlaybackStarted: (Long, String?, Long) -> Unit = { _, _, _ -> },
    castState: IrisUiState? = null,
    onDiscoverCastDevices: () -> Unit = {},
    onCastCurrent: (FfiDlnaDevice, String) -> Unit = { _, _ -> },
    playbackPrefs: IrisPlaybackPrefs = IrisPlaybackPrefs(),
    isLive: Boolean = false,
    historySiteKey: String = "",
    historyItemId: String = "",
    skipIntroMs: Long = 0L,
    skipOutroMs: Long = 0L,
    effectiveStartMs: Long = initialStartPositionMs,
    onReportProgress: (positionMs: Long, durationMs: Long, force: Boolean) -> Unit = { _, _, _ -> },
    onSaveSkipIntroOutro: (introMs: Long, outroMs: Long) -> Unit = { _, _ -> },
    onShouldSkipOutro: (positionMs: Long, durationMs: Long) -> Boolean = { _, _ -> false },
    onPlayNextEpisode: () -> Unit = {},
    onReprobeLines: () -> Unit = {},
    onUpdatePlaybackPrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit = {},
    qualityOptions: List<FfiQualityOption> = emptyList(),
    activeQualityIndex: Int = -1,
    activeQualityLabel: String = "",
    adaptiveSingleStream: Boolean = false,
    onSelectQuality: (FfiQualityOption) -> Unit = {},
) {
    val context = LocalContext.current
    val initialEngine = remember { playbackPrefs.toTvEngineKind() }
    val controller = remember(context) {
        UnifiedIrisPlayerController(
            context = context,
            initialEngine = initialEngine,
            preferSoftwareDecoder = playbackPrefs.softDecodePreferred,
        )
    }
    val danmakuController = rememberIrisDanmakuController()
    val snapshot by controller.snapshot.collectAsStateWithLifecycle()

    var currentUrl by remember(initialUrl, playbackRequestId) { mutableStateOf(initialUrl?.trim().orEmpty()) }
    var currentTitle by remember(initialTitle, playbackRequestId, isLive) {
        mutableStateOf(initialTitle?.ifBlank { null } ?: if (isLive) "实时直播" else "TV 播放器")
    }
    var preferSoftDecode by remember { mutableStateOf(playbackPrefs.softDecodePreferred) }
    var danmakuConfig by remember { mutableStateOf(DanmakuOverlayConfig(enabled = danmakuEnabled)) }
    var notice by remember { mutableStateOf<String?>(null) }
    var hudVisible by remember { mutableStateOf(true) }
    var hudTick by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<TvPlayerPanel?>(null) }
    var zenMode by remember { mutableStateOf(false) }
    var cinemaMode by remember { mutableStateOf(false) }
    var dismissedCastResult by remember { mutableStateOf<CastResult?>(null) }
    var hasLoadedCurrentStream by remember(initialUrl, playbackRequestId) { mutableStateOf(false) }
    var activeLoadedKey by remember { mutableStateOf<String?>(null) }
    var pendingStartup by remember(playbackRequestId, candidateId) { mutableStateOf<Triple<String, Long, Long>?>(null) }

    val feedback = remember(context) { TvPlayerFeedback(context.getSystemService(AudioManager::class.java)) }
    val latestReportProgress by rememberUpdatedState(onReportProgress)
    val latestIsLive by rememberUpdatedState(isLive)
    val latestIncognito by rememberUpdatedState(playbackPrefs.incognitoMode)
    val latestHistorySiteKey by rememberUpdatedState(historySiteKey)
    val latestHistoryItemId by rememberUpdatedState(historyItemId)

    val mappedDanmakuItems = remember(danmakuItems) { mapTvDanmakuItems(danmakuItems) }

    val rawCastSuccess = castState?.castResult as? CastResult.Success
    val activeCastDeviceName = rawCastSuccess?.takeUnless { it === dismissedCastResult }?.deviceName
    val showHud = hudVisible && !zenMode
    val currentLine = lines.getOrNull(currentLineIndex)
    val resolvedLinePlayback = castState?.activePlayback?.takeIf {
        currentLine != null && it.matches(playbackRequestId, candidateId) && it.url.trim() == currentUrl
    }
    val currentEpisodeIndex = currentLine?.episodes?.indexOfFirst { it.name == currentEpisodeName } ?: -1
    val nextEpisode = if (!isLive) {
        currentLine?.episodes?.let { episodes ->
            (currentEpisodeIndex + 1)
                .takeIf { currentEpisodeName.isNotBlank() && currentEpisodeIndex >= 0 && it < episodes.size }
                ?.let { it to episodes[it].name.ifBlank { "第 ${it + 1} 集" } }
        }
    } else null
    val lineProbe = currentLine?.let { lineProbeMap[it.key] ?: lineProbeMap[it.name] }
    val latencyLabel = lineProbe?.latencyMs
        ?.takeIf { lineProbe.status == IrisUiState.LINE_PROBE_STATUS_OK || lineProbe.status == IrisUiState.LINE_PROBE_STATUS_SLOW }
        ?.let { "$it ms" }

    val focus = remember { TvPlayerFocusHandles() }
    val scrubState = remember(playbackRequestId) { TvTimelineScrubState() }

    fun bumpHud() {
        hudVisible = true
        hudTick++
    }

    fun reportCurrentProgress(force: Boolean, overridePositionMs: Long? = null) {
        if (latestIsLive) return
        val progress = controller.progress.value
        if (progress.durationMs > 0L) {
            val pos = (overridePositionMs ?: progress.positionMs).coerceIn(0L, progress.durationMs)
            latestReportProgress(pos, progress.durationMs, force)
        }
        if (!latestIncognito && latestHistorySiteKey.isNotBlank() && latestHistoryItemId.isNotBlank()) {
            controller.captureHistoryThumbnail(
                siteKey = latestHistorySiteKey,
                itemId = latestHistoryItemId,
                force = force,
            )
        }
    }

    fun selectPanel(target: TvPlayerPanel?) {
        val next = target.takeUnless { it == panel }
        panel = next
        if (next == TvPlayerPanel.Cast && isDlnaCastUrl(currentUrl)) onDiscoverCastDevices()
        bumpHud()
    }

    fun restoreHud() {
        zenMode = false
        bumpHud()
    }

    fun handleBack() {
        reportCurrentProgress(force = true)
        onBack()
    }

    fun buildTvHeaders(): Map<String, String> =
        if (initialHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) }) initialHeaders
        else initialHeaders + ("User-Agent" to "IrisopticTV/0.1")

    fun loadMedia(spec: PlaybackMediaSpec) {
        currentUrl = spec.url.trim()
        pendingStartup = candidateId
            ?.takeIf { spec.url == initialUrl?.trim() }
            ?.let { Triple(it, SystemClock.elapsedRealtime(), spec.startPositionMs.coerceAtLeast(0L)) }
        controller.load(spec)
    }

    fun seekBy(delta: Long) {
        if (isLive) return
        val progress = controller.progress.value
        if (progress.durationMs <= 0L) return
        val target = (progress.positionMs + delta).coerceIn(0L, progress.durationMs)
        controller.seekTo(target)
        reportCurrentProgress(force = true, overridePositionMs = target)
        feedback.show(if (delta > 0L) TvPlaybackFlash.Forward else TvPlaybackFlash.Back)
    }

    fun togglePlayPause() {
        if (currentUrl.isBlank()) {
            bumpHud()
            return
        }
        if (controller.progress.value.durationMs <= 0L && !snapshot.isPlaying && snapshot.state == PlaybackLifecycleState.IDLE) {
            loadMedia(
                PlaybackMediaSpec(
                    url = currentUrl,
                    title = currentTitle,
                    headers = buildTvHeaders(),
                    startPositionMs = if (isLive) 0L else effectiveStartMs.coerceAtLeast(0L),
                ),
            )
        } else {
            val pausing = snapshot.isPlaying
            feedback.show(if (pausing) TvPlaybackFlash.Pause else TvPlaybackFlash.Play)
            controller.togglePlayPause()
            if (pausing) reportCurrentProgress(force = true)
        }
        bumpHud()
    }

    fun toggleDanmaku() {
        val nextEnabled = !danmakuConfig.enabled
        danmakuConfig = danmakuConfig.copy(enabled = nextEnabled)
        onDanmakuEnabledChange(nextEnabled)
        bumpHud()
    }

    fun disconnectCast() {
        dismissedCastResult = castState?.castResult
        if (!snapshot.isPlaying && currentUrl.isNotBlank()) controller.play()
        notice = "已断开投屏，恢复本机播放"
        bumpHud()
    }

    BackHandler {
        when {
            panel != null -> selectPanel(null)
            zenMode -> restoreHud()
            else -> handleBack()
        }
    }

    LaunchedEffect(playbackPrefs.engineName) {
        val desired = playbackPrefs.toTvEngineKind()
        if (controller.snapshot.value.engine != desired) controller.switchEngine(desired)
    }
    LaunchedEffect(playbackPrefs.softDecodePreferred) {
        if (preferSoftDecode != playbackPrefs.softDecodePreferred) preferSoftDecode = playbackPrefs.softDecodePreferred
        controller.setSoftwareDecodePreferred(playbackPrefs.softDecodePreferred)
    }
    LaunchedEffect(danmakuEnabled) {
        if (danmakuConfig.enabled != danmakuEnabled) danmakuConfig = danmakuConfig.copy(enabled = danmakuEnabled)
    }

    LaunchedEffect(initialUrl, initialTitle, initialHeaders, effectiveStartMs, playbackRequestId, autoPlay, isLive) {
        val trimmedUrl = initialUrl?.trim().orEmpty()
        if (autoPlay && trimmedUrl.isNotEmpty()) {
            val streamKey = "$trimmedUrl#$playbackRequestId"
            hasLoadedCurrentStream = false
            activeLoadedKey = null
            loadMedia(
                PlaybackMediaSpec(
                    url = trimmedUrl,
                    title = initialTitle?.ifBlank { null } ?: if (isLive) "实时直播" else "TV 播放",
                    headers = buildTvHeaders(),
                    startPositionMs = if (isLive) 0L else effectiveStartMs.coerceAtLeast(0L),
                ),
            )
            activeLoadedKey = streamKey
        }
    }

    LaunchedEffect(playbackRequestId, pendingStartup) {
        val startup = pendingStartup ?: return@LaunchedEffect
        val (startingCandidateId, startedAtMs, initialPos) = startup
        combine(controller.snapshot, controller.progress) { current, progress ->
            current.state == PlaybackLifecycleState.READY && current.isPlaying && progress.positionMs > initialPos
        }.first { it }
        if (pendingStartup !== startup) return@LaunchedEffect
        pendingStartup = null
        onPlaybackStarted(playbackRequestId, startingCandidateId, SystemClock.elapsedRealtime() - startedAtMs)
    }

    LaunchedEffect(activeLoadedKey, snapshot.state, snapshot.isPlaying) {
        val expectedKey = initialUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it#$playbackRequestId" }
        if (activeLoadedKey != null && activeLoadedKey == expectedKey && !hasLoadedCurrentStream) {
            if (snapshot.isPlaying || snapshot.state == PlaybackLifecycleState.READY) {
                hasLoadedCurrentStream = true
                onClearSwitchNotice()
            }
        }
    }

    TvPlayerRuntimeEffects(
        controller = controller,
        snapshot = snapshot,
        playbackRequestId = playbackRequestId,
        initialUrl = initialUrl,
        currentUrl = currentUrl,
        activeLoadedKey = activeLoadedKey,
        hasLoadedCurrentStream = hasLoadedCurrentStream,
        isLive = isLive,
        linesCount = lines.size,
        autoFallbackEnabled = playbackPrefs.autoFallbackLine,
        hasNextEpisode = nextEpisode != null,
        showHud = showHud,
        hudTick = hudTick,
        panel = panel,
        zenMode = zenMode,
        switchNotice = switchNotice,
        notice = notice,
        focus = focus,
        scrubState = scrubState,
        onCommitPreviewSeek = { target ->
            val beforePos = controller.progress.value.positionMs
            controller.seekTo(target)
            reportCurrentProgress(force = true, overridePositionMs = target)
            feedback.show(if (target >= beforePos) TvPlaybackFlash.Forward else TvPlaybackFlash.Back)
            bumpHud()
        },
        onReportProgress = { force -> reportCurrentProgress(force = force) },
        onTryAutoFallbackLine = onTryAutoFallbackLine,
        onAutoPlayNextEpisode = onPlayNextEpisode,
        onHideHud = { hudVisible = false },
        onClearNotice = { notice = null },
    )

    val openDocumentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            currentUrl = uri.toString()
            currentTitle = uri.lastPathSegment ?: "本地视频"
            loadMedia(PlaybackMediaSpec(url = currentUrl, title = currentTitle))
            panel = null
            notice = "已加载本地视频：$currentTitle"
        }
    }

    DisposableEffect(controller) {
        onDispose {
            reportCurrentProgress(force = true)
            controller.release()
        }
    }

    TvPlayerStage(
        controller = controller,
        danmakuController = danmakuController,
        snapshot = snapshot,
        feedback = feedback,
        focus = focus,
        scrubState = scrubState,
        model = TvPlayerStageModel(
            currentUrl = currentUrl,
            currentTitle = currentTitle,
            hudSubtitle = "",
            currentEpisodeName = currentEpisodeName,
            isLive = isLive,
            showHud = showHud,
            zenMode = zenMode,
            cinemaMode = cinemaMode,
            preferSoftDecode = preferSoftDecode,
            skipIntroMs = skipIntroMs,
            skipOutroMs = skipOutroMs,
            panel = panel,
            switchNotice = switchNotice,
            notice = notice,
            danmakuConfig = danmakuConfig,
            danmakuItems = mappedDanmakuItems,
            isLoadingDanmaku = isLoadingDanmaku,
            lines = lines,
            lineProbeMap = lineProbeMap,
            currentLineIndex = currentLineIndex,
            currentEpisodeIndex = currentEpisodeIndex,
            nextEpisode = nextEpisode,
            latencyLabel = latencyLabel,
            resolvedCurrentStream = resolvedLinePlayback != null,
            verifiedStartupLatencyMs = resolvedLinePlayback?.verifiedStartupLatencyMs,
            castState = castState,
            activeCastDeviceName = activeCastDeviceName,
            qualityOptions = qualityOptions,
            activeQualityIndex = activeQualityIndex,
            activeQualityLabel = activeQualityLabel,
            adaptiveSingleStream = adaptiveSingleStream,
        ),
        actions = TvPlayerStageActions(
            onBack = ::handleBack,
            onTogglePlayPause = ::togglePlayPause,
            onSeekBy = ::seekBy,
            onSeekTo = { controller.seekTo(it); bumpHud() },
            onSeekFinished = { reportCurrentProgress(force = true, overridePositionMs = it) },
            onSelectPanel = ::selectPanel,
            onEnterZen = { panel = null; zenMode = true },
            onRestoreHud = ::restoreHud,
            onToggleHudByClick = { hudVisible = !hudVisible; if (hudVisible) hudTick++ },
            onBumpHud = ::bumpHud,
            onResetHudTimer = { hudTick++ },
            onShowNotice = { notice = it },
            onToggleDanmaku = ::toggleDanmaku,
            onReloadDanmaku = onReloadDanmaku,
            onSendSampleDanmaku = { danmakuController.sendSampleDanmaku() },
            onSwitchEngine = { kind ->
                controller.switchEngine(kind)
                val name = if (kind == PlayerEngineKind.MPV) IrisPlaybackPrefs.ENGINE_MPV else IrisPlaybackPrefs.ENGINE_EXO
                onUpdatePlaybackPrefs { it.copy(engineName = name) }
            },
            onToggleSoftDecode = { prefer ->
                preferSoftDecode = prefer
                controller.setSoftwareDecodePreferred(prefer)
                onUpdatePlaybackPrefs { it.copy(softDecodePreferred = prefer) }
            },
            onSelectAspect = { mode ->
                cinemaMode = mode == null
                controller.setAspectMode(mode ?: VideoAspectMode.FIT)
            },
            onMarkIntro = { posMs ->
                onSaveSkipIntroOutro(posMs, skipOutroMs)
                notice = "已标记片头：${formatTvTime(posMs)}"
            },
            onMarkOutro = { outroDurationMs ->
                onSaveSkipIntroOutro(skipIntroMs, outroDurationMs)
                notice = "已标记片尾：剩余 ${formatTvTime(outroDurationMs)}"
            },
            onClearSkipMarkers = {
                onSaveSkipIntroOutro(0L, 0L)
                notice = "已清除片头片尾标记"
            },
            onSkipIntro = {
                controller.seekTo(skipIntroMs)
                reportCurrentProgress(force = true, overridePositionMs = skipIntroMs)
                feedback.show(TvPlaybackFlash.SkipIntro)
                bumpHud()
            },
            onShouldSkipOutro = onShouldSkipOutro,
            onPlayNextEpisode = {
                reportCurrentProgress(force = true)
                onPlayNextEpisode()
                bumpHud()
            },
            onSelectLineEpisode = { line, episode ->
                selectPanel(null)
                onSwitchLineEpisode(line, episode)
            },
            onReprobeLines = {
                onReprobeLines()
                notice = "正在测速探测可用线路…"
            },
            onRetryStream = {
                if (currentUrl.isNotBlank()) {
                    loadMedia(PlaybackMediaSpec(url = currentUrl, title = currentTitle, headers = buildTvHeaders()))
                }
            },
            onPickLocalFile = { openDocumentLauncher.launch(arrayOf("video/*", "audio/*")) },
            onLaunchExternal = {
                if (currentUrl.isNotBlank()) {
                    ExternalPlayerLauncher.launch(context, PlaybackMediaSpec(url = currentUrl, title = currentTitle))
                        .onFailure { notice = "外部播放器不可用: ${it.message}" }
                }
            },
            onDiscoverCastDevices = onDiscoverCastDevices,
            onCastToDevice = { device ->
                dismissedCastResult = null
                onCastCurrent(device, currentUrl)
            },
            onDisconnectCast = ::disconnectCast,
            onSelectQuality = { option ->
                reportCurrentProgress(force = true)
                onSelectQuality(option)
                bumpHud()
            },
        ),
        modifier = modifier,
    )
}
