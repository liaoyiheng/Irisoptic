package app.irisoptic.uitv

import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.irisoptic.featurestate.IrisPlaybackPrefs
import app.irisoptic.player.danmaku.IrisDanmakuEntry
import app.irisoptic.player.danmaku.IrisDanmakuMode
import app.irisoptic.player.engine.PlaybackLifecycleState
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerSnapshot
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import kotlinx.coroutines.delay
import uniffi.iris_ffi.FfiDanmakuItem
import uniffi.iris_ffi.FfiDanmakuMode

private const val TV_HUD_AUTO_HIDE_MS = 4_000L
private const val TV_PROGRESS_REPORT_INTERVAL_MS = 10_000L
private const val TV_NOTICE_AUTO_HIDE_MS = 3_000L
internal const val TV_SCRUB_SETTLE_MS = 500L
private const val TV_SCRUB_STREAK_RESET_MS = 450L
private const val TV_SCRUB_REPEAT_THROTTLE_MS = 75L

@Stable
internal class TvTimelineScrubState {
    var previewPositionMs by mutableStateOf<Long?>(null)
        private set
    var stepLabel by mutableStateOf<String?>(null)
        private set
    var lastInputMs by mutableLongStateOf(0L)
        private set
    var focusTimelineOnOpen by mutableStateOf(false)

    private var streakStartMs by mutableLongStateOf(0L)
    private var lastDirection by mutableIntStateOf(0)

    fun step(
        direction: Int,
        currentPositionMs: Long,
        durationMs: Long,
        nowMs: Long = SystemClock.uptimeMillis(),
    ): Long? {
        if (durationMs <= 0L || direction == 0) return null
        if (nowMs - lastInputMs < TV_SCRUB_REPEAT_THROTTLE_MS && direction == lastDirection && previewPositionMs != null) {
            return previewPositionMs
        }
        val newStreak = previewPositionMs == null ||
            direction != lastDirection ||
            (nowMs - lastInputMs) > TV_SCRUB_STREAK_RESET_MS
        if (newStreak) {
            streakStartMs = nowMs
        }
        val elapsedMs = (nowMs - streakStartMs).coerceAtLeast(0L)
        val stepMs = when {
            elapsedMs < 800L -> 10_000L
            elapsedMs < 2_000L -> 30_000L
            elapsedMs < 4_000L -> 60_000L
            else -> 300_000L
        }
        val basePos = previewPositionMs ?: currentPositionMs.coerceIn(0L, durationMs)
        val nextPos = (basePos + direction * stepMs).coerceIn(0L, durationMs)
        previewPositionMs = nextPos
        stepLabel = formatStepBadge(direction, stepMs)
        lastDirection = direction
        lastInputMs = nowMs
        return nextPos
    }

    fun setSliderPosition(positionMs: Long) {
        previewPositionMs = positionMs
        stepLabel = null
        lastInputMs = SystemClock.uptimeMillis()
    }

    fun consumePreview(): Long? {
        val target = previewPositionMs ?: return null
        clear()
        return target
    }

    fun clear() {
        previewPositionMs = null
        stepLabel = null
        lastDirection = 0
        streakStartMs = 0L
        lastInputMs = 0L
        focusTimelineOnOpen = false
    }

    private fun formatStepBadge(direction: Int, stepMs: Long): String {
        val sign = if (direction > 0) "+" else "-"
        val seconds = stepMs / 1000L
        return if (seconds >= 60L && seconds % 60L == 0L) {
            "$sign${seconds / 60L}m"
        } else {
            "$sign${seconds}s"
        }
    }
}

internal fun Modifier.tvPlayerKeyHandler(
    showHud: Boolean,
    zenMode: Boolean,
    hasBlockingOverlay: Boolean,
    isLive: Boolean,
    canSeek: () -> Boolean,
    durationMsProvider: () -> Long,
    positionMsProvider: () -> Long,
    scrubState: TvTimelineScrubState,
    feedback: TvPlayerFeedback,
    onSeekBy: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onBumpHud: () -> Unit,
    onResetHudTimer: () -> Unit,
    onFixedVolumeNotice: (String) -> Unit,
): Modifier = onPreviewKeyEvent { event ->
    val hiddenHud = !showHud && !hasBlockingOverlay
    val isUpDown = event.key == Key.DirectionUp || event.key == Key.DirectionDown
    val volumeDirection = when (event.key) {
        Key.VolumeUp -> AudioManager.ADJUST_RAISE
        Key.VolumeDown -> AudioManager.ADJUST_LOWER
        Key.VolumeMute -> AudioManager.ADJUST_TOGGLE_MUTE
        Key.DirectionUp -> if (hiddenHud && !zenMode) AudioManager.ADJUST_RAISE else null
        Key.DirectionDown -> if (hiddenHud && !zenMode) AudioManager.ADJUST_LOWER else null
        else -> null
    }

    if (volumeDirection != null) {
        if (feedback.canAdjustVolume) {
            if (event.type == KeyEventType.KeyDown && feedback.adjustVolume(volumeDirection)) {
                return@onPreviewKeyEvent true
            }
            if (!isUpDown) return@onPreviewKeyEvent false
        } else {
            if (event.type == KeyEventType.KeyDown) {
                onFixedVolumeNotice("设备为固定音量输出，请使用电视遥控器调节音量")
                if (isUpDown) {
                    onBumpHud()
                    return@onPreviewKeyEvent true
                }
            }
            return@onPreviewKeyEvent false
        }
    }

    if (event.type != KeyEventType.KeyDown || event.key == Key.Back || event.key == Key.Escape) {
        return@onPreviewKeyEvent false
    }

    when (event.key) {
        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
            onTogglePlayPause()
            return@onPreviewKeyEvent true
        }
        Key.MediaFastForward -> {
            if (!isLive && canSeek()) {
                onSeekBy(10_000L)
                return@onPreviewKeyEvent true
            }
        }
        Key.MediaRewind -> {
            if (!isLive && canSeek()) {
                onSeekBy(-10_000L)
                return@onPreviewKeyEvent true
            }
        }
    }

    if (hiddenHud && !zenMode) {
        if (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar) {
            onTogglePlayPause()
            return@onPreviewKeyEvent true
        }
        if (!isLive && canSeek() && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)) {
            val dir = if (event.key == Key.DirectionRight) 1 else -1
            scrubState.focusTimelineOnOpen = true
            scrubState.step(dir, positionMsProvider(), durationMsProvider())
            onBumpHud()
            return@onPreviewKeyEvent true
        }
        onBumpHud()
        return@onPreviewKeyEvent true
    }

    onResetHudTimer()
    false
}

@Composable
internal fun TvPlayerRuntimeEffects(
    controller: UnifiedIrisPlayerController,
    snapshot: PlayerSnapshot,
    playbackRequestId: Long,
    initialUrl: String?,
    currentUrl: String,
    activeLoadedKey: String?,
    hasLoadedCurrentStream: Boolean,
    isLive: Boolean,
    linesCount: Int,
    autoFallbackEnabled: Boolean,
    hasNextEpisode: Boolean,
    showHud: Boolean,
    hudTick: Int,
    panel: TvPlayerPanel?,
    zenMode: Boolean,
    switchNotice: String?,
    notice: String?,
    focus: TvPlayerFocusHandles,
    scrubState: TvTimelineScrubState,
    onCommitPreviewSeek: (Long) -> Unit,
    onReportProgress: (Boolean) -> Unit,
    onTryAutoFallbackLine: (String) -> Boolean,
    onAutoPlayNextEpisode: () -> Unit,
    onHideHud: () -> Unit,
    onClearNotice: () -> Unit,
) {
    // Periodic 10s progress reporting & pause progress flush
    LaunchedEffect(snapshot.isPlaying, isLive, playbackRequestId) {
        if (isLive || !snapshot.isPlaying) return@LaunchedEffect
        while (true) {
            delay(TV_PROGRESS_REPORT_INTERVAL_MS)
            onReportProgress(false)
        }
    }
    var wasPlaying by remember(playbackRequestId) { mutableStateOf(false) }
    LaunchedEffect(snapshot.isPlaying) {
        if (wasPlaying && !snapshot.isPlaying) onReportProgress(true)
        wasPlaying = snapshot.isPlaying
    }

    // Auto fallback line on BOTH startup AND mid-playback errors
    var lastAutoFallbackKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activeLoadedKey, snapshot.state, snapshot.errorDetail, linesCount, autoFallbackEnabled) {
        val expectedKey = initialUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it#$playbackRequestId" }
        val loadedKey = activeLoadedKey ?: return@LaunchedEffect
        if (loadedKey != expectedKey || !autoFallbackEnabled || linesCount <= 1) return@LaunchedEffect
        val liveSnapshot = controller.snapshot.value
        val errorMessage = liveSnapshot.errorDetail
            ?: if (liveSnapshot.state == PlaybackLifecycleState.ERROR) "播放加载失败" else null
        if (errorMessage != null) {
            val fallbackKey = "$loadedKey|$errorMessage"
            if (lastAutoFallbackKey != fallbackKey) {
                lastAutoFallbackKey = fallbackKey
                onTryAutoFallbackLine(errorMessage)
            }
        }
    }

    // Auto-advance to next episode on ENDED
    var autoAdvancedKey by remember(playbackRequestId) { mutableStateOf<String?>(null) }
    LaunchedEffect(snapshot.state, hasNextEpisode, isLive, activeLoadedKey, hasLoadedCurrentStream) {
        val loadedKey = activeLoadedKey ?: return@LaunchedEffect
        if (!isLive && hasLoadedCurrentStream && snapshot.state == PlaybackLifecycleState.ENDED && hasNextEpisode) {
            if (autoAdvancedKey != loadedKey) {
                autoAdvancedKey = loadedKey
                onReportProgress(true)
                onAutoPlayNextEpisode()
            }
        }
    }

    // Commit timeline preview seek after 500ms settle pause
    LaunchedEffect(scrubState.previewPositionMs, scrubState.lastInputMs) {
        if (scrubState.previewPositionMs == null) return@LaunchedEffect
        delay(TV_SCRUB_SETTLE_MS)
        scrubState.consumePreview()?.let(onCommitPreviewSeek)
    }

    // Clear stale preview if HUD hides externally
    LaunchedEffect(showHud) {
        if (!showHud && scrubState.previewPositionMs != null) {
            scrubState.consumePreview()?.let(onCommitPreviewSeek)
        }
    }

    // HUD auto-hide (paused while scrubbing preview is active)
    LaunchedEffect(showHud, hudTick, snapshot.isPlaying, panel != null, currentUrl, scrubState.previewPositionMs != null) {
        if (showHud && snapshot.isPlaying && panel == null && currentUrl.isNotBlank() && scrubState.previewPositionMs == null) {
            delay(TV_HUD_AUTO_HIDE_MS)
            onHideHud()
        }
    }

    // D-pad focus orchestration (panel opens directly to selected/first item; Left/Right wake focuses timeline)
    LaunchedEffect(showHud, panel, zenMode, snapshot.errorDetail, switchNotice, currentUrl.isBlank(), scrubState.focusTimelineOnOpen) {
        withFrameNanos { }
        when {
            snapshot.errorDetail != null && panel == null && !zenMode && switchNotice == null ->
                runCatching { focus.errorPrimary.requestFocus() }
            currentUrl.isBlank() && panel == null && !zenMode ->
                runCatching { focus.emptyGuide.requestFocus() }
            zenMode -> runCatching { focus.restoreHud.requestFocus() }
            panel != null -> {
                val moved = runCatching { focus.panelEntry.requestFocus() }.isSuccess
                if (!moved) runCatching { focus.panelClose.requestFocus() }
            }
            showHud && scrubState.focusTimelineOnOpen && !isLive && controller.progress.value.durationMs > 0L -> {
                scrubState.focusTimelineOnOpen = false
                val moved = runCatching { focus.timeline.requestFocus() }.isSuccess
                if (!moved) runCatching { focus.playButton.requestFocus() }
            }
            showHud -> runCatching { focus.playButton.requestFocus() }
            else -> runCatching { focus.viewport.requestFocus() }
        }
    }

    // Notice auto-dismiss
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(TV_NOTICE_AUTO_HIDE_MS)
            onClearNotice()
        }
    }
}

internal fun mapTvDanmakuItems(items: List<FfiDanmakuItem>): List<IrisDanmakuEntry> =
    items.map { item ->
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

internal fun IrisPlaybackPrefs.toTvEngineKind(): PlayerEngineKind =
    if (engineName.equals(IrisPlaybackPrefs.ENGINE_MPV, ignoreCase = true)) {
        PlayerEngineKind.MPV
    } else {
        PlayerEngineKind.EXO
    }
