package app.irisoptic.uimobile

import android.content.Context
import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.featurestate.IrisPlaybackPrefs
import app.irisoptic.player.danmaku.DanmakuOverlayConfig
import app.irisoptic.player.danmaku.IrisDanmakuController
import app.irisoptic.player.danmaku.IrisDanmakuEntry
import app.irisoptic.player.danmaku.IrisDanmakuMode
import app.irisoptic.player.danmaku.rememberIrisDanmakuController
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlaybackMediaSpec
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import app.irisoptic.player.engine.VideoAspectMode
import app.irisoptic.player.util.ExternalPlayerLauncher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDanmakuMode
import uniffi.iris_ffi.FfiEpisodeItem
import uniffi.iris_ffi.FfiPlayLine

private const val HUD_AUTO_HIDE_MS = 4_000L
private const val PROGRESS_REPORT_INTERVAL_MS = 10_000L
private const val DOUBLE_TAP_ACCUM_WINDOW_MS = 1_200L

@Stable
internal class MobilePlayerSession(
    val controller: UnifiedIrisPlayerController,
    val danmakuController: IrisDanmakuController,
    initialUrl: String?,
    initialTitle: String?,
    initialSoftDecode: Boolean,
    initialDanmakuEnabled: Boolean,
) {
    var playbackUrl by mutableStateOf(initialUrl)
    var currentTitle by mutableStateOf(initialTitle ?: "正在播放")
    var preferSoftDecode by mutableStateOf(initialSoftDecode)
    var danmakuConfig by mutableStateOf(DanmakuOverlayConfig(enabled = initialDanmakuEnabled))
    var actionNotice by mutableStateOf<String?>(null)
    var castBannerDismissed by mutableStateOf(false)

    var hudVisible by mutableStateOf(true)
    var hudTick by mutableIntStateOf(0)
    var islandPanel by mutableStateOf<MobileIslandPanel?>(null)
    var cinema by mutableStateOf(false)
    var flash by mutableStateOf<PlayerFlash?>(null)
    var flashVisible by mutableStateOf(false)
    var flashTick by mutableIntStateOf(0)
    var activeEdge by mutableStateOf<PlayerEdge?>(null)
    var levelTick by mutableIntStateOf(0)
    var brightness by mutableFloatStateOf(0f)
    var volume by mutableFloatStateOf(0f)
    var settingsTab by mutableStateOf(MobileSettingsTab.Playback)
    var scrubPositionMs by mutableStateOf<Long?>(null)
    var gestureScrubStartMs by mutableLongStateOf(0L)
    var gestureScrubTargetMs by mutableStateOf<Long?>(null)
    var showCastSheet by mutableStateOf(false)
    var longPressSpeedActive by mutableStateOf(false)
    private var speedBeforeLongPress by mutableFloatStateOf(1.0f)

    var doubleTapAccumDirection by mutableIntStateOf(0)
    var doubleTapAccumSeconds by mutableIntStateOf(0)
    var doubleTapAccumTick by mutableIntStateOf(0)
    private var lastSeekTargetMs by mutableLongStateOf(0L)
    private var lastSeekUptimeMs by mutableLongStateOf(0L)

    var hasLoadedCurrentStream by mutableStateOf(false)
    var activeLoadedKey by mutableStateOf<String?>(null)
    var lastAutoFallbackKey by mutableStateOf<String?>(null)
    var autoNextTriggeredForRequestId by mutableLongStateOf(-1L)
    var wasPlaying by mutableStateOf(false)
    var pendingStartup by mutableStateOf<Triple<String, Long, Long>?>(null)

    val islandExpanded: Boolean get() = islandPanel != null
    val anyPanelOpen: Boolean get() = islandExpanded || showCastSheet
    val controlsVisible: Boolean get() = hudVisible && !showCastSheet

    fun bumpHud() {
        hudVisible = true
        hudTick++
    }

    fun closeIsland() {
        islandPanel = null
    }

    fun showFlash(value: PlayerFlash) {
        flash = value
        flashVisible = true
        flashTick++
    }

    fun closeCastSheet() {
        showCastSheet = false
        bumpHud()
    }

    fun startLongPressSpeed() {
        if (longPressSpeedActive) return
        speedBeforeLongPress = controller.snapshot.value.speed
        longPressSpeedActive = true
        controller.setSpeed(2.0f)
    }

    fun stopLongPressSpeed() {
        if (!longPressSpeedActive) return
        longPressSpeedActive = false
        controller.setSpeed(speedBeforeLongPress)
    }

    fun buildRequestHeaders(initialHeaders: Map<String, String>): Map<String, String> =
        if (initialHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            initialHeaders
        } else {
            initialHeaders + ("User-Agent" to "Irisoptic/0.1")
        }

    fun loadMedia(spec: PlaybackMediaSpec, candidateId: String?, initialUrl: String?) {
        playbackUrl = spec.url
        pendingStartup = candidateId
            ?.takeIf { spec.url == initialUrl?.trim() }
            ?.let { Triple(it, SystemClock.elapsedRealtime(), spec.startPositionMs.coerceAtLeast(0L)) }
        controller.load(spec)
    }

    fun seekRelative(delta: Long, isLive: Boolean, onReportProgress: (Long, Long, Boolean) -> Unit) {
        if (isLive) return
        val progress = controller.progress.value
        if (progress.durationMs <= 0L) return
        val now = SystemClock.elapsedRealtime()
        val basePos = if (now - lastSeekUptimeMs <= DOUBLE_TAP_ACCUM_WINDOW_MS) {
            lastSeekTargetMs
        } else {
            progress.positionMs
        }
        val target = (basePos + delta).coerceIn(0L, progress.durationMs)
        lastSeekTargetMs = target
        lastSeekUptimeMs = now
        controller.seekTo(target)
        onReportProgress(target, progress.durationMs, true)

        val dir = if (delta < 0L) -1 else 1
        val stepSec = (kotlin.math.abs(delta) / 1000L).toInt().coerceAtLeast(1)
        if (flashVisible && doubleTapAccumDirection == dir) {
            doubleTapAccumSeconds += stepSec
        } else {
            doubleTapAccumDirection = dir
            doubleTapAccumSeconds = stepSec
        }
        doubleTapAccumTick++
        val prefix = if (dir < 0) "-" else "+"
        val icon = if (dir < 0) Icons.Rounded.Replay10 else Icons.Rounded.Forward10
        showFlash(PlayerFlash("$prefix${doubleTapAccumSeconds}s", icon, dir))
        if (hudVisible) bumpHud()
    }

    fun togglePlayback(
        snapshot: PlayerSnapshot,
        initialHeaders: Map<String, String>,
        candidateId: String?,
        initialUrl: String?,
    ) {
        val activeUrl = playbackUrl?.trim().orEmpty()
        if (snapshot.state == PlaybackLifecycleState.IDLE && activeUrl.isNotEmpty()) {
            loadMedia(PlaybackMediaSpec(activeUrl, currentTitle, buildRequestHeaders(initialHeaders)), candidateId, initialUrl)
        } else {
            controller.togglePlayPause()
        }
        val feedback = if (snapshot.isPlaying) {
            PlayerFlash("已暂停", Icons.Rounded.Pause)
        } else {
            PlayerFlash("继续播放", Icons.Rounded.PlayArrow)
        }
        showFlash(feedback)
        if (hudVisible) bumpHud()
    }

    fun switchEngine(kind: PlayerEngineKind, onUpdatePrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit) {
        controller.switchEngine(kind)
        val name = if (kind == PlayerEngineKind.MPV) IrisPlaybackPrefs.ENGINE_MPV else IrisPlaybackPrefs.ENGINE_EXO
        onUpdatePrefs { it.copy(engineName = name) }
    }

    fun toggleSoftDecode(prefer: Boolean, onUpdatePrefs: ((IrisPlaybackPrefs) -> IrisPlaybackPrefs) -> Unit) {
        preferSoftDecode = prefer
        controller.setSoftwareDecodePreferred(prefer)
        onUpdatePrefs { it.copy(softDecodePreferred = prefer) }
    }

    fun selectAspect(aspect: VideoAspectMode?) {
        cinema = aspect == null
        controller.setAspectMode(aspect ?: VideoAspectMode.FIT)
    }

    fun markIntro(skipOutroMs: Long, onSave: (Long, Long) -> Unit) {
        val pos = controller.progress.value.positionMs
        onSave(pos, skipOutroMs)
        actionNotice = "已设片头位置：${formatTimeMs(pos)}"
    }

    fun markOutro(skipIntroMs: Long, onSave: (Long, Long) -> Unit) {
        val prog = controller.progress.value
        val remaining = (prog.durationMs - prog.positionMs).coerceAtLeast(0L)
        if (prog.durationMs > 0L && remaining > 0L) {
            onSave(skipIntroMs, remaining)
            actionNotice = "已设片尾剩余：${formatTimeMs(remaining)}"
        } else {
            actionNotice = "暂未获取总时长，无法标记片尾"
        }
    }

    fun launchExternal(context: Context, initialHeaders: Map<String, String>) {
        val target = playbackUrl?.trim().orEmpty()
        if (target.isEmpty()) {
            actionNotice = "暂无可用播放地址"
            return
        }
        val spec = PlaybackMediaSpec(target, currentTitle, buildRequestHeaders(initialHeaders))
        ExternalPlayerLauncher.launch(context, spec).onFailure {
            actionNotice = "外部播放器唤起失败: ${it.message}"
        }
    }
}

@Composable
internal fun rememberMobilePlayerSession(
    context: Context,
    initialUrl: String?,
    initialTitle: String?,
    autoPlay: Boolean,
    initialHeaders: Map<String, String>,
    initialStartPositionMs: Long,
    effectiveStartMs: Long,
    playbackRequestId: Long,
    isLive: Boolean,
    historySiteKey: String = "",
    historyItemId: String = "",
    playbackPrefs: IrisPlaybackPrefs,
    danmakuEnabled: Boolean,
    danmakuItems: List<FfiDanmakuItem>,
    lines: List<FfiPlayLine>,
    currentLineIndex: Int,
    currentEpisodeIndex: Int,
    nextEpisode: FfiEpisodeItem?,
    candidateId: String?,
    castResultKey: Any?,
    onReportProgress: (Long, Long, Boolean) -> Unit,
    onPlayNextEpisode: () -> Boolean,
    onSwitchLineEpisode: (Int, Int) -> Unit,
    onTryAutoFallbackLine: (String) -> Boolean,
    onClearSwitchNotice: () -> Unit,
    onPlaybackStarted: (Long, String?, Long) -> Unit,
): Pair<MobilePlayerSession, List<IrisDanmakuEntry>> {
    val controller = remember(context) {
        val initEngine = if (playbackPrefs.engineName.equals(IrisPlaybackPrefs.ENGINE_MPV, ignoreCase = true)) {
            PlayerEngineKind.MPV
        } else {
            PlayerEngineKind.EXO
        }
        UnifiedIrisPlayerController(
            context = context,
            initialEngine = initEngine,
            preferSoftwareDecoder = playbackPrefs.softDecodePreferred,
        )
    }
    val danmakuController = rememberIrisDanmakuController()
    val session = remember(controller) {
        MobilePlayerSession(
            controller = controller,
            danmakuController = danmakuController,
            initialUrl = initialUrl,
            initialTitle = initialTitle,
            initialSoftDecode = playbackPrefs.softDecodePreferred,
            initialDanmakuEnabled = danmakuEnabled && !isLive,
        )
    }
    val snapshot by controller.snapshot.collectAsStateWithLifecycle()
    val latestReport = rememberUpdatedState(onReportProgress)
    val latestIsLive = rememberUpdatedState(isLive)
    val latestIncognito = rememberUpdatedState(playbackPrefs.incognitoMode)
    val latestHistorySiteKey = rememberUpdatedState(historySiteKey)
    val latestHistoryItemId = rememberUpdatedState(historyItemId)

    fun flushProgress(force: Boolean) {
        if (latestIsLive.value) return
        val prog = controller.progress.value
        if (prog.positionMs > 0L || force) {
            latestReport.value(prog.positionMs, prog.durationMs, force)
            if (!latestIncognito.value &&
                latestHistorySiteKey.value.isNotBlank() &&
                latestHistoryItemId.value.isNotBlank()
            ) {
                controller.captureHistoryThumbnail(
                    siteKey = latestHistorySiteKey.value,
                    itemId = latestHistoryItemId.value,
                    force = force,
                )
            }
        }
    }

    LaunchedEffect(initialUrl, initialTitle, playbackRequestId) {
        session.playbackUrl = initialUrl
        session.currentTitle = initialTitle ?: "正在播放"
        session.hasLoadedCurrentStream = false
        session.showCastSheet = false
        session.scrubPositionMs = null
        session.gestureScrubTargetMs = null
        session.pendingStartup = null
        session.doubleTapAccumDirection = 0
        session.doubleTapAccumSeconds = 0
    }
    LaunchedEffect(playbackRequestId, castResultKey) {
        session.castBannerDismissed = false
    }
    LaunchedEffect(playbackPrefs.softDecodePreferred) {
        if (session.preferSoftDecode != playbackPrefs.softDecodePreferred) {
            session.preferSoftDecode = playbackPrefs.softDecodePreferred
            controller.setSoftwareDecodePreferred(playbackPrefs.softDecodePreferred)
        }
    }
    LaunchedEffect(playbackPrefs.engineName) {
        val desired = if (playbackPrefs.engineName.equals(IrisPlaybackPrefs.ENGINE_MPV, ignoreCase = true)) {
            PlayerEngineKind.MPV
        } else {
            PlayerEngineKind.EXO
        }
        if (controller.snapshot.value.engine != desired) {
            controller.switchEngine(desired)
        }
    }
    LaunchedEffect(danmakuEnabled, isLive) {
        val target = danmakuEnabled && !isLive
        if (session.danmakuConfig.enabled != target) {
            session.danmakuConfig = session.danmakuConfig.copy(enabled = target)
        }
    }
    LaunchedEffect(initialUrl, initialTitle, initialHeaders, initialStartPositionMs, effectiveStartMs, playbackRequestId, autoPlay, isLive) {
        if (autoPlay && !initialUrl.isNullOrBlank()) {
            val trimmed = initialUrl.trim()
            val targetStart = if (isLive) 0L else effectiveStartMs.takeIf { it > 0L } ?: initialStartPositionMs.coerceAtLeast(0L)
            session.hasLoadedCurrentStream = false
            session.activeLoadedKey = null
            session.loadMedia(
                spec = PlaybackMediaSpec(
                    url = trimmed,
                    title = initialTitle ?: "正在播放",
                    headers = session.buildRequestHeaders(initialHeaders),
                    startPositionMs = targetStart,
                ),
                candidateId = candidateId,
                initialUrl = initialUrl,
            )
            session.activeLoadedKey = "$trimmed#$playbackRequestId"
        }
    }
    LaunchedEffect(playbackRequestId, session.pendingStartup) {
        val startup = session.pendingStartup ?: return@LaunchedEffect
        val (startingCandidateId, startedAtMs, initialPositionMs) = startup
        combine(controller.snapshot, controller.progress) { current, progress ->
            current.state == PlaybackLifecycleState.READY && current.isPlaying && progress.positionMs > initialPositionMs
        }.first { it }
        if (session.pendingStartup !== startup) return@LaunchedEffect
        session.pendingStartup = null
        onPlaybackStarted(playbackRequestId, startingCandidateId, SystemClock.elapsedRealtime() - startedAtMs)
    }
    LaunchedEffect(session.activeLoadedKey, snapshot.state, snapshot.isPlaying) {
        val expectedKey = initialUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it#$playbackRequestId" }
        if (session.activeLoadedKey != null && session.activeLoadedKey == expectedKey) {
            if (!session.hasLoadedCurrentStream && (snapshot.isPlaying || snapshot.state == PlaybackLifecycleState.READY)) {
                session.hasLoadedCurrentStream = true
                onClearSwitchNotice()
            }
        }
    }
    LaunchedEffect(session.activeLoadedKey, snapshot.state, snapshot.errorDetail, lines.size, isLive, playbackPrefs.autoFallbackLine) {
        if (isLive || !playbackPrefs.autoFallbackLine) return@LaunchedEffect
        val expectedKey = initialUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it#$playbackRequestId" }
        val loadedKey = session.activeLoadedKey ?: return@LaunchedEffect
        if (loadedKey != expectedKey) return@LaunchedEffect
        val live = controller.snapshot.value
        val errorMessage = live.errorDetail ?: if (live.state == PlaybackLifecycleState.ERROR) "播放加载失败" else null
        if (errorMessage != null && lines.size > 1) {
            val fallbackKey = "$loadedKey|$errorMessage"
            if (session.lastAutoFallbackKey != fallbackKey) {
                session.lastAutoFallbackKey = fallbackKey
                flushProgress(force = true)
                onTryAutoFallbackLine(errorMessage)
            }
        }
    }
    LaunchedEffect(playbackRequestId, isLive, snapshot.isPlaying) {
        if (isLive || !snapshot.isPlaying) return@LaunchedEffect
        while (true) {
            delay(PROGRESS_REPORT_INTERVAL_MS)
            flushProgress(force = false)
        }
    }
    LaunchedEffect(snapshot.isPlaying) {
        if (session.wasPlaying && !snapshot.isPlaying) flushProgress(force = true)
        session.wasPlaying = snapshot.isPlaying
    }
    LaunchedEffect(snapshot.state, playbackRequestId, isLive, nextEpisode) {
        if (snapshot.state == PlaybackLifecycleState.ENDED) {
            flushProgress(force = true)
            if (!isLive && nextEpisode != null && session.autoNextTriggeredForRequestId != playbackRequestId) {
                session.autoNextTriggeredForRequestId = playbackRequestId
                if (!onPlayNextEpisode()) {
                    onSwitchLineEpisode(currentLineIndex, currentEpisodeIndex + 1)
                }
            } else {
                session.bumpHud()
            }
        }
    }
    LaunchedEffect(session.hudVisible, session.hudTick, snapshot.isPlaying, session.anyPanelOpen, session.scrubPositionMs, session.gestureScrubTargetMs) {
        if (session.hudVisible && snapshot.isPlaying && !session.anyPanelOpen && session.scrubPositionMs == null && session.gestureScrubTargetMs == null) {
            delay(HUD_AUTO_HIDE_MS)
            session.hudVisible = false
        }
    }
    LaunchedEffect(session.flashTick) {
        if (session.flashTick == 0) return@LaunchedEffect
        delay(MobilePlayerMotion.flashHoldMs)
        session.flashVisible = false
    }
    LaunchedEffect(session.doubleTapAccumTick) {
        if (session.doubleTapAccumTick == 0) return@LaunchedEffect
        delay(DOUBLE_TAP_ACCUM_WINDOW_MS)
        session.doubleTapAccumDirection = 0
        session.doubleTapAccumSeconds = 0
    }
    LaunchedEffect(session.levelTick) {
        if (session.levelTick == 0) return@LaunchedEffect
        delay(MobilePlayerMotion.levelHoldMs)
        session.activeEdge = null
    }
    LaunchedEffect(session.actionNotice) {
        if (session.actionNotice != null) {
            delay(2_800L)
            session.actionNotice = null
        }
    }
    DisposableEffect(controller) {
        onDispose {
            flushProgress(force = true)
            controller.release()
        }
    }

    val mappedDanmaku = remember(danmakuItems) {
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
    return session to mappedDanmaku
}
