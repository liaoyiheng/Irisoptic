package app.irisoptic.uimobile.local

import androidx.compose.ui.unit.dp
import app.irisoptic.corebridge.obj
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerStats
import app.irisoptic.uimobile.live.liveHeroHeight
import app.irisoptic.uimobile.live.usesCompactLiveHero
import app.irisoptic.uimobile.player.PlayerRecoveryAction
import app.irisoptic.uimobile.player.alternatePlayerEngineKind
import app.irisoptic.uimobile.player.buildPlayerStatsRows
import app.irisoptic.uimobile.player.torrentTelemetry
import app.irisoptic.uimobile.player.cinemaDrawerWidth
import app.irisoptic.uimobile.player.resolveCinemaEdgePaddingDp
import app.irisoptic.uimobile.player.resolvePlaybackErrorMessage
import app.irisoptic.uimobile.player.resolvePlayerRecoveryActions
import app.irisoptic.uimobile.player.screenState
import app.irisoptic.uimobile.player.shouldEmitThrottledGestureUpdate
import app.irisoptic.uimobile.player.singleRowCinemaDock
import app.irisoptic.uimobile.player.theaterPanelWidth

/**
 * Standalone dependency-free JVM checks for local player active URI persistence across
 * rotation/recomposition, local vs VOD failure recovery card actions, and Wave 1 diagnostic
 * message precedence.
 */
object LocalPlayerStateTest {
    @JvmStatic
    fun main(args: Array<String>) {
        initialRouteUriIsResolvedAndOpenedOnce()
        rotationPreservesUserPickedUriInsteadOfStaleRouteUri()
        newNavigationRouteUriOverridesPreviousSelection()
        blankRouteWithNoSelectionReturnsNullAndSkipsOpen()
        localRecoveryActionsHideSwitchLineAndSearchSources()
        vodRecoveryActionsFollowCapabilities()
        diagnosticDetailTakesPrecedenceOverCoreAndEngineErrors()
        alternateEngineKindTogglesBetweenExoAndMpv()
        gestureWritesRespectIntervalAndFinalCommit()
        playerBodyIgnoresGestureAndTransferSamples()
        cinemaDrawerAndDockBreakpoints()
        compactLiveBannerBreakpoint()
        cinemaEdgePaddingAndStatsRowsCheck()
        torrentHudAndStats()
        println("15 local player, gesture & recovery state checks passed")
    }

    private fun torrentHudAndStats() {
        check(null.torrentTelemetry() == null)
        val event = obj(
            "kind" to "torrent_stats", "state" to "streaming",
            "downloadSpeedBps" to 2516582L, "uploadSpeedBps" to 512L,
            "peersConnected" to 3, "peersTotal" to 8, "bufferedBytes" to (18L shl 20),
            "progress" to 0.425, "cacheBytes" to (480L shl 20), "cacheLimitBytes" to (2L shl 30),
        )
        val sample = checkNotNull(event.torrentTelemetry())
        check(sample.hud(false, false) == null)
        check(sample.hud(true, false) == "磁力缓冲中… · 2.4 MB/s · 3/8 节点 · 已缓冲 18.0 MB")
        check(sample.hud(false, true)?.startsWith("传输中") == true)
        check(sample.rows().map { it.value } == listOf(
            "P2P 磁力边下边播", "传输中", "2.4 MB/s", "512 B/s", "3/8", "18.0 MB", "42.5%", "480 MB / 2.0 GB",
        ))
        fun hidden(state: String) = sample.copy(state = state).hud(false, false).orEmpty()
        check(hidden("fetching_metadata") == "正在解析磁力元数据… · 已连 3/8 节点")
        check(hidden("buffering").contains("2.4 MB/s"))
        check(hidden("error").contains("失败"))
        val stalled = checkNotNull(obj("state" to "stalled", "progress" to 5).torrentTelemetry())
        check(stalled.hud(false, false) == "正在寻找更多加速节点… · 0 B/s · 0 节点")
        check(stalled.progress == "100.0%")
    }

    fun cinemaEdgePaddingAndStatsRowsCheck() {
        check(resolveCinemaEdgePaddingDp(360f) == 12f)
        check(resolveCinemaEdgePaddingDp(1000f) == 30f)
        check(resolveCinemaEdgePaddingDp(1400f) == 36f)
        val rows = buildPlayerStatsRows(
            stats = PlayerStats(videoWidth = 1920, videoHeight = 1080, fps = 60f, hwDecode = true, videoCodec = "hevc"),
            engineKind = PlayerEngineKind.EXO,
            isProtectedSurface = true,
            protectionReason = "SurfaceView",
        ).associate { it.label to it.value }
        check(rows["引擎"] == "Media3")
        check(rows["分辨率"] == "1920×1080")
        check(rows["帧率"] == "60 fps")
        check(rows["解码"] == "硬解")
        check(rows["编码"] == "HEVC")
        check(rows["输出"] == "SurfaceView")
    }

    fun cinemaDrawerAndDockBreakpoints() {
        check(cinemaDrawerWidth(759.dp) == null)
        check(cinemaDrawerWidth(760.dp) == 760.dp * 0.44f)
        check(cinemaDrawerWidth(1024.dp) == 390.dp)
        check(!singleRowCinemaDock(619.dp, 520.dp))
        check(singleRowCinemaDock(620.dp, 520.dp))
        check(singleRowCinemaDock(740.dp, 520.dp))
        check(!singleRowCinemaDock(740.dp, 521.dp))
        check(!singleRowCinemaDock(390.dp, 520.dp))
        check(theaterPanelWidth(720.dp, 540.dp) == 288.dp)
        check(theaterPanelWidth(720.dp, 541.dp) == null)
        check(theaterPanelWidth(760.dp, 960.dp) == null)
        check(theaterPanelWidth(959.dp, 960.dp) == null)
        check(theaterPanelWidth(960.dp, 960.dp) == 260.dp)
        check(theaterPanelWidth(1440.dp, 900.dp) == 320.dp)
    }

    fun compactLiveBannerBreakpoint() {
        check(usesCompactLiveHero(759.dp, 400.dp))
        check(!usesCompactLiveHero(760.dp, 760.dp))
        check(!usesCompactLiveHero(800.dp, 1257.dp))
        check(liveHeroHeight(800.dp, 1257.dp) == 350.dp)
        check(!usesCompactLiveHero(1257.dp, 800.dp))
        check(liveHeroHeight(400.dp, 900.dp) == 225.dp)
        check(liveHeroHeight(1000.dp, 800.dp) == 416.dp)
        check(liveHeroHeight(1400.dp, 1000.dp) == 470.dp)
    }

    fun playerBodyIgnoresGestureAndTransferSamples() {
        val state = PlaybackState(coreState = obj("phase" to "playing"))
        val updated = state.copy(
            coreState = obj("phase" to "playing", "positionMs" to 1250L),
            volume = 0f,
            muted = true,
            brightness = 0.2f,
            engine = state.engine.copy(
                volume = 0f, muted = true,
                stats = state.engine.stats.copy(downloadBytesPerSec = 2048L),
            ),
        )
        check(state.screenState() == updated.screenState())
        check(state.screenState() != updated.copy(coreState = obj("phase" to "resolving")).screenState())
        check(state.screenState() != updated.copy(engine = state.engine.copy(isPlaying = true)).screenState())
    }

    fun gestureWritesRespectIntervalAndFinalCommit() {
        check(shouldEmitThrottledGestureUpdate(null, 0L, false))
        check(!shouldEmitThrottledGestureUpdate(0L, 31_999_999L, false))
        check(shouldEmitThrottledGestureUpdate(0L, 32_000_000L, false))
        check(shouldEmitThrottledGestureUpdate(100L, 100L, true))
        check(!shouldEmitThrottledGestureUpdate(100L, 99L, false))
        var last: Long? = null
        val emitted = (0..12).filter { frame ->
            val now = frame * 8_333_333L
            shouldEmitThrottledGestureUpdate(last, now, false).also { if (it) last = now }
        }
        check(emitted == listOf(0, 4, 8, 12))
        check(shouldEmitThrottledGestureUpdate(last, 100_000_000L, true))
    }

    fun initialRouteUriIsResolvedAndOpenedOnce() {
        val routeUri = "content://media/external/video/media/101"
        val resolved = resolveActiveLocalMediaUri(
            routeUri = routeUri,
            savedActiveUri = null,
            lastRouteUri = null,
        )
        check(resolved == routeUri) { "Expected initial route URI, got $resolved" }
        check(shouldOpenLocalMediaOnRouteEffect(resolved, lastOpenedUri = null))
        check(!shouldOpenLocalMediaOnRouteEffect(resolved, lastOpenedUri = routeUri))
    }

    fun rotationPreservesUserPickedUriInsteadOfStaleRouteUri() {
        val initialRoute = "content://media/external/video/media/101"
        val pickedViaSaf = "content://com.android.providers.downloads.documents/document/42"

        // After rotation, route.uriString still carries initialRoute, while rememberSaveable
        // holds pickedViaSaf and lastRouteUri == initialRoute.
        val resolved = resolveActiveLocalMediaUri(
            routeUri = initialRoute,
            savedActiveUri = pickedViaSaf,
            lastRouteUri = initialRoute,
        )
        check(resolved == pickedViaSaf) {
            "Rotation must keep SAF-picked URI ($pickedViaSaf), but got $resolved"
        }
        check(!shouldOpenLocalMediaOnRouteEffect(resolved, lastOpenedUri = pickedViaSaf)) {
            "Rotation must not redundantly reopen already active URI"
        }
    }

    fun newNavigationRouteUriOverridesPreviousSelection() {
        val previousRoute = "content://media/external/video/media/101"
        val pickedViaSaf = "content://com.android.providers.downloads.documents/document/42"
        val nextRoute = "content://media/external/video/media/202"

        val resolved = resolveActiveLocalMediaUri(
            routeUri = nextRoute,
            savedActiveUri = pickedViaSaf,
            lastRouteUri = previousRoute,
        )
        check(resolved == nextRoute) { "New route URI should override previous selection, got $resolved" }
        check(shouldOpenLocalMediaOnRouteEffect(resolved, lastOpenedUri = pickedViaSaf))
    }

    fun blankRouteWithNoSelectionReturnsNullAndSkipsOpen() {
        val resolved = resolveActiveLocalMediaUri(
            routeUri = "   ",
            savedActiveUri = null,
            lastRouteUri = null,
        )
        check(resolved == null) { "Expected null for blank route without saved URI, got $resolved" }
        check(!shouldOpenLocalMediaOnRouteEffect(resolved, lastOpenedUri = null))
    }

    fun localRecoveryActionsHideSwitchLineAndSearchSources() {
        val actions = resolvePlayerRecoveryActions(
            isLocal = true,
            canSwitchLine = true,
            canSearchSources = true,
            canPickLocalVideo = true,
        )
        check(PlayerRecoveryAction.SWITCH_LINE !in actions) {
            "Local playback must never expose SWITCH_LINE: $actions"
        }
        check(PlayerRecoveryAction.SEARCH_SOURCES !in actions) {
            "Local playback must never expose SEARCH_SOURCES: $actions"
        }
        check(PlayerRecoveryAction.RETRY in actions)
        check(PlayerRecoveryAction.SWITCH_ENGINE in actions)
        check(PlayerRecoveryAction.PICK_LOCAL_VIDEO in actions)
        check(PlayerRecoveryAction.BACK in actions)
    }

    fun vodRecoveryActionsFollowCapabilities() {
        val fullVod = resolvePlayerRecoveryActions(
            isLocal = false,
            canSwitchLine = true,
            canSearchSources = true,
            canPickLocalVideo = true,
        )
        check(PlayerRecoveryAction.RETRY in fullVod)
        check(PlayerRecoveryAction.SWITCH_LINE in fullVod)
        check(PlayerRecoveryAction.SEARCH_SOURCES in fullVod)
        check(PlayerRecoveryAction.SWITCH_ENGINE in fullVod)
        check(PlayerRecoveryAction.BACK in fullVod)
        check(PlayerRecoveryAction.PICK_LOCAL_VIDEO !in fullVod)

        val limitedVod = resolvePlayerRecoveryActions(
            isLocal = false,
            canSwitchLine = false,
            canSearchSources = true,
        )
        check(PlayerRecoveryAction.SWITCH_LINE !in limitedVod)
        check(PlayerRecoveryAction.SEARCH_SOURCES in limitedVod)
    }

    fun diagnosticDetailTakesPrecedenceOverCoreAndEngineErrors() {
        val fromDiagnostic = resolvePlaybackErrorMessage(
            diagnosticDetail = "HTTP 403：源站拒绝访问或防盗链校验失败",
            coreErrorMessage = "播放失败",
            engineErrorMessage = "Source error",
            isLocal = false,
        )
        check(fromDiagnostic == "HTTP 403：源站拒绝访问或防盗链校验失败")

        val fromCoreError = resolvePlaybackErrorMessage(
            diagnosticDetail = "   ",
            coreErrorMessage = "该线路需要网页嗅探解析",
            engineErrorMessage = "Source error",
            isLocal = false,
        )
        check(fromCoreError == "该线路需要网页嗅探解析")

        val fromEngineError = resolvePlaybackErrorMessage(
            diagnosticDetail = null,
            coreErrorMessage = "",
            engineErrorMessage = "解码器初始化失败",
            isLocal = true,
        )
        check(fromEngineError == "解码器初始化失败")

        val localFallback = resolvePlaybackErrorMessage(
            diagnosticDetail = null,
            coreErrorMessage = null,
            engineErrorMessage = null,
            isLocal = true,
        )
        check(localFallback.contains("本地"))

        val vodFallback = resolvePlaybackErrorMessage(
            diagnosticDetail = null,
            coreErrorMessage = null,
            engineErrorMessage = null,
            isLocal = false,
        )
        check(vodFallback.contains("切换线路"))
    }

    fun alternateEngineKindTogglesBetweenExoAndMpv() {
        check(alternatePlayerEngineKind(PlayerEngineKind.EXO) == PlayerEngineKind.MPV)
        check(alternatePlayerEngineKind(PlayerEngineKind.MPV) == PlayerEngineKind.EXO)
    }
}
