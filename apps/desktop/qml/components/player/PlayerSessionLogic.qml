import QtQuick
import Irisoptic.Desktop
import Irisoptic.Core 1.0
import Irisoptic.Player 1.0
import "PlayerUtils.js" as PlayerUtils

Item {
    id: session
    visible: false

    property var mpvVideo: null
    property var lineDrawer: null
    property bool incognitoMode: false

    property bool danmakuEnabled: true
    property var danmakuItems: []
    property string activeMediaTitle: ""
    property string activeEpisodeName: ""
    property string activeMediaUrl: ""
    property string activeUserAgent: ""
    property string activeReferer: ""
    property var activeHeaders: []
    property var activeWatchMeta: null
    property double playbackStartedAt: 0
    property bool playbackPositionUpdated: false
    property var playbackLines: []
    property int currentLineIndex: 0
    property int currentEpisodeIndex: 0
    property bool hasLoadedCurrentStream: false
    property bool streamDurationReady: false
    property double pendingSeekSeconds: 0
    property bool pendingMidRefreshSeekFeedback: false
    property double savedIntroSec: 0
    property double savedOutroSec: 0
    property bool skipIntroDismissed: false
    property bool autoIntroSkipped: false
    property bool autoNextTriggered: false
    property bool autoSkipIntroEnabled: true
    property bool autoNextEpisodeEnabled: true
    property bool hwdecEnabled: true
    property int startupLatency: -1
    property string playerError: ""
    property var qualityOptions: []
    property var failedQualityUrls: ({})
    property string activePanId: ""
    property double lastThumbCaptureAtMs: 0
    property string lastThumbCaptureTargetKey: ""

    property alias autoSelectFastest: resolver.autoSelectFastest
    readonly property alias pendingLineResolve: resolver.pendingLineResolve
    readonly property alias pendingSniffResolve: resolver.pendingSniffResolve
    readonly property alias switchToastText: resolver.switchToastText
    readonly property alias probePrefix: resolver.probePrefix
    readonly property alias lineProbes: resolver.lineProbes
    readonly property alias probeMessage: resolver.probeMessage

    readonly property bool effectiveIncognito: incognitoMode || Boolean(activeWatchMeta && activeWatchMeta.incognitoMode)
    readonly property bool liveStream: Boolean(activeWatchMeta && activeWatchMeta.isLive)
        || (activeWatchMeta === null && activeEpisodeName === "直播")
    readonly property string latencyLabel: startupLatency >= 0 ? " · " + startupLatency + " ms" : ""
    readonly property color ambientHue: {
        var explicit = activeWatchMeta && activeWatchMeta.ambientHue ? String(activeWatchMeta.ambientHue).trim() : ""
        return explicit.length > 0 ? explicit : PlayerUtils.computeAmbientHue(activeMediaTitle)
    }
    readonly property bool isIdleOrReady: !mpvVideo || mpvVideo.stateText === "Idle" || mpvVideo.stateText === "Ready"
    readonly property bool seekable: !liveStream && Boolean(mpvVideo) && mpvVideo.duration > 0 && !isIdleOrReady
    readonly property bool hasLines: playbackLines && playbackLines.length > 0
    readonly property var currentLineEpisodes: (hasLines && currentLineIndex >= 0 && currentLineIndex < playbackLines.length
        && playbackLines[currentLineIndex].episodes) ? playbackLines[currentLineIndex].episodes : []
    readonly property bool hasNextEpisode: !liveStream && currentLineEpisodes.length > 1
        && currentEpisodeIndex >= 0 && (currentEpisodeIndex + 1) < currentLineEpisodes.length
    readonly property bool hasPrevEpisode: !liveStream && currentLineEpisodes.length > 1 && currentEpisodeIndex > 0
    readonly property string nextEpisodeLabel: hasNextEpisode
        ? String(currentLineEpisodes[currentEpisodeIndex + 1].name || currentLineEpisodes[currentEpisodeIndex + 1].key || ("第 " + (currentEpisodeIndex + 2) + " 集"))
        : ""
    readonly property double effectiveSkipIntroSec: savedIntroSec > 0
        ? savedIntroSec
        : (!liveStream && mpvVideo && mpvVideo.duration > 300 ? 90 : 0)
    readonly property bool showSkipIntroPill: !liveStream && !skipIntroDismissed
        && Boolean(mpvVideo) && effectiveSkipIntroSec > 15 && mpvVideo.position >= 3 && mpvVideo.position < effectiveSkipIntroSec
    readonly property bool showNextEpisodePill: hasNextEpisode && !liveStream
        && Boolean(mpvVideo) && mpvVideo.duration > 60 && mpvVideo.position >= mpvVideo.duration - Math.max(savedOutroSec, 15)
    readonly property int danmakuCount: danmakuItems ? danmakuItems.length : 0
    readonly property var visibleQualityOptions: PlayerUtils.filterAvailableQualities(qualityOptions, failedQualityUrls)
    readonly property bool isAdaptiveSingleStream: qualityOptions.length === 1 && Boolean(qualityOptions[0] && qualityOptions[0].adaptive)
    readonly property int currentQualityIndex: {
        for (var i = 0; i < visibleQualityOptions.length; ++i) {
            if (visibleQualityOptions[i].url === activeMediaUrl) return i
        }
        return visibleQualityOptions.length > 0 ? 0 : -1
    }
    readonly property string currentQualityLabel: (currentQualityIndex >= 0 && currentQualityIndex < visibleQualityOptions.length)
        ? String(visibleQualityOptions[currentQualityIndex].label || "") : ""
    readonly property string currentLineName: (hasLines && currentLineIndex >= 0 && currentLineIndex < playbackLines.length)
        ? String(playbackLines[currentLineIndex].name || playbackLines[currentLineIndex].key || ("线路 " + (currentLineIndex + 1)))
        : ""
    readonly property string selectedVideoCodec: PlayerUtils.findSelectedVideoCodec(mpvVideo ? mpvVideo.videoTracks : [])
    readonly property bool isBuffering: (!isIdleOrReady || resolver.resolving)
        && playerError.length === 0
        && (activeMediaUrl.length > 0 || resolver.resolving)
        && (resolver.resolving
            || (mpvVideo && (mpvVideo.stateText === "Loading" || mpvVideo.stateText === "Loading..." || mpvVideo.stateText === "Buffering")))
    readonly property var pipelineStages: PlayerUtils.buildPipelineStages({
        hasLines: hasLines,
        lineCount: playbackLines ? playbackLines.length : 0,
        activeMediaUrl: activeMediaUrl,
        pendingLineResolve: pendingLineResolve,
        pendingSniffResolve: pendingSniffResolve,
        playerError: playerError,
        hasLoadedCurrentStream: hasLoadedCurrentStream,
        bufferingPercent: mpvVideo ? mpvVideo.bufferingPercent : 0,
        isBuffering: isBuffering,
        startupLatency: startupLatency,
        hwdecEnabled: hwdecEnabled,
        selectedVideoCodec: selectedVideoCodec
    })
    readonly property string headerDetails: PlayerUtils.buildHeaderDetails(
        activeWatchMeta ? activeWatchMeta.siteKey : "",
        currentLineName,
        selectedVideoCodec,
        startupLatency
    )

    signal feedbackRequested(string icon, string label, int direction)
    signal wakeChromeRequested()
    signal forceChromeVisibleRequested()
    signal panelCloseRequested()
    signal transientUiResetRequested()
    signal hideChromeTimerRestartRequested()

    PlayerResolveController {
        id: resolver
        lineDrawer: session.lineDrawer
        activeWatchMeta: session.activeWatchMeta
        playbackLines: session.playbackLines
        currentLineIndex: session.currentLineIndex
        currentEpisodeIndex: session.currentEpisodeIndex
        activeEpisodeName: session.activeEpisodeName
        currentLineName: session.currentLineName
        hasLoadedCurrentStream: session.hasLoadedCurrentStream
        onSaveWatchProgressRequested: {
            if (session.mpvVideo && Number(session.mpvVideo.position || 0) > 0) session.saveWatchProgress()
        }
        onPrepareSwitchRequested: function(isAuto, preserveSeekSec, isMidRefresh) {
            session.hasLoadedCurrentStream = false
            session.pendingSeekSeconds = (isMidRefresh && preserveSeekSec > 1) ? preserveSeekSec : 0
            session.pendingMidRefreshSeekFeedback = isMidRefresh
            session.autoNextTriggered = false
            session.playerError = ""
            session.qualityOptions = []
            session.failedQualityUrls = ({})
            session.activePanId = ""
            if (!isAuto && !isMidRefresh) session.panelCloseRequested()
        }
        onResolvedStreamReady: function(playUrl, fullHeaders, ua, ref, target, wasAuto) {
            session.applyResolvedStream(playUrl, fullHeaders, ua, ref, target)
        }
        onResolveFailed: function(errorText) {
            session.playerError = errorText
            session.forceChromeVisibleRequested()
        }
    }

    function readBoolSetting(key, fallback) {
        return PlayerUtils.parseBoolSetting(CoreBridge.getSetting(key, fallback ? "true" : "false"), fallback)
    }

    function refreshPlayerSettings() {
        autoSkipIntroEnabled = readBoolSetting("desktop_auto_skip_intro_outro",
            readBoolSetting("desktop_auto_skip_intro", true))
        autoNextEpisodeEnabled = readBoolSetting("desktop_auto_play_next",
            readBoolSetting("desktop_auto_next_episode", true))
        danmakuEnabled = readBoolSetting("desktop_danmaku_enabled", danmakuEnabled)
        hwdecEnabled = readBoolSetting("desktop_hwdec_enabled", true)
        if (mpvVideo) mpvVideo.applyMpvOption("hwdec", hwdecEnabled ? "d3d11va-copy,auto-copy" : "no")
    }

    function setHwdecEnabled(enabled) {
        hwdecEnabled = enabled
        CoreBridge.setSetting("desktop_hwdec_enabled", enabled ? "true" : "false")
        if (mpvVideo) mpvVideo.applyMpvOption("hwdec", enabled ? "d3d11va-copy,auto-copy" : "no")
        feedbackRequested("sliders", enabled ? "已开启硬件解码" : "已切换软件解码", 0)
    }

    function loadSkipIntroOutroConfig() {
        savedIntroSec = 0
        savedOutroSec = 0
        skipIntroDismissed = false
        autoIntroSkipped = false
        autoNextTriggered = false
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId || liveStream) return
        var data = CoreBridge.getSkipIntroOutro(String(meta.siteKey), String(meta.itemId))
        if (data) {
            var introMs = Number(data.intro_ms || 0)
            var outroMs = Number(data.outro_ms || 0)
            if (introMs > 0) savedIntroSec = introMs / 1000.0
            if (outroMs > 0) savedOutroSec = outroMs / 1000.0
        }
    }

    function markCurrentAsIntro() {
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId || liveStream || !mpvVideo) return
        var posSec = Math.max(0, Math.round(Number(mpvVideo.position || 0)))
        if (posSec < 5) {
            feedbackRequested("info", "当前位置过靠前，无法设为片头", 0)
            return
        }
        savedIntroSec = posSec
        skipIntroDismissed = true
        CoreBridge.setSkipIntroOutro(String(meta.siteKey), String(meta.itemId), Math.round(savedIntroSec * 1000), Math.round(savedOutroSec * 1000))
        feedbackRequested("check", "已设片头 " + PlayerUtils.formatTimecode(savedIntroSec), 0)
    }

    function markCurrentAsOutro() {
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId || liveStream || !mpvVideo || mpvVideo.duration <= 30) return
        var remainSec = Math.max(0, Math.round(mpvVideo.duration - Number(mpvVideo.position || 0)))
        if (remainSec < 5) {
            feedbackRequested("info", "距片尾过近，无法标记", 0)
            return
        }
        savedOutroSec = remainSec
        CoreBridge.setSkipIntroOutro(String(meta.siteKey), String(meta.itemId), Math.round(savedIntroSec * 1000), Math.round(savedOutroSec * 1000))
        feedbackRequested("check", "已设片尾剩余 " + PlayerUtils.formatTimecode(savedOutroSec), 0)
    }

    function clearSkipMarks() {
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId) return
        savedIntroSec = 0
        savedOutroSec = 0
        CoreBridge.setSkipIntroOutro(String(meta.siteKey), String(meta.itemId), 0, 0)
        feedbackRequested("check", "已清除片头片尾标记", 0)
    }

    function skipIntroNow() {
        if (!mpvVideo) return
        skipIntroDismissed = true
        mpvVideo.seekTo(effectiveSkipIntroSec)
        feedbackRequested("next", "已跳过片头", 0)
    }

    function maybeCaptureHistoryThumb(force, syncCapture) {
        if (effectiveIncognito || liveStream || !mpvVideo || !hasLoadedCurrentStream) return
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId) return
        var state = String(mpvVideo.stateText || "")
        if (state !== "Playing" && state !== "Paused") return
        var posSec = Number(mpvVideo.position || 0)
        if (!force && posSec < 8) return
        if (force && posSec < 3) return
        var targetKey = String(meta.siteKey) + "|" + String(meta.itemId)
        var now = Date.now()
        if (!force && lastThumbCaptureTargetKey === targetKey && lastThumbCaptureAtMs > 0
            && (now - lastThumbCaptureAtMs) < 45000) {
            return
        }
        lastThumbCaptureTargetKey = targetKey
        lastThumbCaptureAtMs = now
        mpvVideo.captureHistoryThumbnail(String(meta.siteKey), String(meta.itemId), Boolean(syncCapture))
    }

    function saveWatchProgress(forceThumb, syncThumb) {
        if (effectiveIncognito || liveStream || !mpvVideo) return
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId) return
        var posMs = Math.max(0, Math.round(Number(mpvVideo.position || 0) * 1000))
        var durMs = Math.max(0, Math.round(Number(mpvVideo.duration || 0) * 1000))
        if (posMs <= 0 && durMs <= 0) return
        CoreBridge.saveWatchHistory(PlayerUtils.buildWatchHistoryRecord(meta, activeMediaTitle, activeEpisodeName, posMs, durMs))
        maybeCaptureHistoryThumb(Boolean(forceThumb), Boolean(syncThumb))
    }

    function resetTransientState() {
        resolver.reset()
        pendingMidRefreshSeekFeedback = false
        danmakuItems = []
        qualityOptions = []
        failedQualityUrls = ({})
        activePanId = ""
        lastThumbCaptureAtMs = 0
        lastThumbCaptureTargetKey = ""
        transientUiResetRequested()
    }

    function initQualitiesForStream(rawOptions, panId, fallbackUrl) {
        failedQualityUrls = ({})
        activePanId = String(panId || "").trim().toLowerCase()
        var normalized = PlayerUtils.normalizeQualityOptions(rawOptions)
        qualityOptions = normalized
        if (normalized.length === 0) return String(fallbackUrl || "")
        var pref = activePanId.length > 0
            ? String(CoreBridge.getSetting("desktop_preferred_quality_" + activePanId, "") || "") : ""
        var idx = PlayerUtils.pickPreferredQualityIndex(normalized, pref)
        return normalized[idx >= 0 ? idx : 0].url
    }

    function selectQualityByIndex(visibleIdx) {
        var list = visibleQualityOptions
        if (visibleIdx < 0 || visibleIdx >= list.length) return
        var opt = list[visibleIdx]
        if (!opt || !opt.url) return
        if (activePanId.length > 0 && opt.quality && opt.quality !== "unknown") {
            CoreBridge.setSetting("desktop_preferred_quality_" + activePanId, opt.quality)
        }
        if (opt.url === activeMediaUrl) return
        if (!liveStream && mpvVideo && Number(mpvVideo.position || 0) > 2) {
            pendingSeekSeconds = Number(mpvVideo.position)
        }
        hasLoadedCurrentStream = false
        playerError = ""
        activeMediaUrl = opt.url
        feedbackRequested("sliders", "已切换至「" + opt.label + "」", 0)
        loadPlayback(opt.url, activeHeaders)
    }

    function requestLineEpisodeSwitch(lineIdx, epIdx, isAuto, prevLineLabel) {
        resolver.requestLineEpisodeSwitch(lineIdx, epIdx, isAuto, prevLineLabel)
    }

    function probeCurrentEpisode() {
        resolver.probeCurrentEpisode()
    }

    function playNextEpisode() {
        if (!hasNextEpisode) return
        autoNextTriggered = true
        resolver.requestLineEpisodeSwitch(currentLineIndex, currentEpisodeIndex + 1, false, "")
        feedbackRequested("next", "下一集 · " + nextEpisodeLabel, 0)
    }

    function playPrevEpisode() {
        if (!hasPrevEpisode) return
        var prevName = String(currentLineEpisodes[currentEpisodeIndex - 1].name || currentLineEpisodes[currentEpisodeIndex - 1].key || ("第 " + currentEpisodeIndex + " 集"))
        resolver.requestLineEpisodeSwitch(currentLineIndex, currentEpisodeIndex - 1, false, "")
        feedbackRequested("prev", "上一集 · " + prevName, 0)
    }

    function loadPlayback(url, headers) {
        if (!mpvVideo) return
        startupLatency = -1
        playbackPositionUpdated = false
        streamDurationReady = false
        playbackStartedAt = Date.now()
        mpvVideo.loadMediaWithHeaders(url, headers)
    }

    function applyPendingSeekIfReady() {
        if (!mpvVideo || streamDurationReady || mpvVideo.duration <= 0) return
        if (mpvVideo.stateText !== "Playing" && mpvVideo.stateText !== "Paused") return
        streamDurationReady = true
        var isMidRefresh = pendingMidRefreshSeekFeedback
        pendingMidRefreshSeekFeedback = false
        if (pendingSeekSeconds > 1) {
            var targetSec = pendingSeekSeconds
            pendingSeekSeconds = 0
            if (targetSec < mpvVideo.duration - 2) {
                mpvVideo.seekTo(targetSec)
                feedbackRequested(
                    "next",
                    (isMidRefresh ? "直链已刷新，已续播至 " : "已续播至 ") + PlayerUtils.formatTimecode(targetSec),
                    0
                )
            }
        }
    }

    function evaluatePlaybackAutomations() {
        if (!mpvVideo || liveStream || !mpvVideo.playing || mpvVideo.duration <= 0) return
        var pos = Number(mpvVideo.position || 0)
        if (autoSkipIntroEnabled && savedIntroSec > 15 && !autoIntroSkipped && pendingSeekSeconds <= 0
            && pos >= 1 && pos < savedIntroSec - 2) {
            autoIntroSkipped = true
            skipIntroDismissed = true
            mpvVideo.seekTo(savedIntroSec)
            feedbackRequested("next", "已自动跳过片头", 0)
            return
        }
        if (autoSkipIntroEnabled && autoNextEpisodeEnabled && savedOutroSec > 15 && hasNextEpisode
            && !autoNextTriggered && mpvVideo.duration > savedOutroSec + 30
            && pos >= mpvVideo.duration - savedOutroSec) {
            autoNextTriggered = true
            resolver.requestLineEpisodeSwitch(currentLineIndex, currentEpisodeIndex + 1, false, "")
            feedbackRequested("next", "已跳过片尾 · 切入下一集", 0)
        }
    }

    function reportPlaybackIfVerified() {
        if (!mpvVideo || !playbackStartedAt || !playbackPositionUpdated || !mpvVideo.playing
            || mpvVideo.position <= 0 || mpvVideo.stateText !== "Playing") return
        var latencyMs = Math.max(0, Date.now() - playbackStartedAt)
        startupLatency = latencyMs
        playbackStartedAt = 0
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId || !meta.lineKey || !meta.episodeKey) return
        CoreBridge.reportPlaybackVerified([meta.siteKey, meta.itemId, meta.lineKey, meta.episodeKey].join("/"), latencyMs)
    }

    function playTarget(arg0, arg1, arg2, arg3, arg4, arg5) {
        playTargetWithCount(arguments.length, arg0, arg1, arg2, arg3, arg4, arg5)
    }

    function playTargetWithCount(argCount, arg0, arg1, arg2, arg3, arg4, arg5) {
        var parsed = PlayerUtils.parsePlayTargetArgs(argCount, arg0, arg1, arg2, arg3, arg4, arg5)
        var watchMeta = parsed.watchMeta

        playbackStartedAt = 0
        if (activeWatchMeta !== null && mpvVideo && Number(mpvVideo.position || 0) > 0) saveWatchProgress(true, true)
        resetTransientState()
        refreshPlayerSettings()

        if (mpvVideo) {
            mpvVideo.speed = 1.0
            mpvVideo.resetVideoFilters()
            mpvVideo.setSubtitleDelay(0)
        }

        playerError = ""
        activeWatchMeta = watchMeta || null
        activeMediaTitle = parsed.title.length > 0 ? parsed.title
            : (watchMeta && watchMeta.title ? String(watchMeta.title) : PlayerUtils.extractTitleFromPath(parsed.url))
        activeEpisodeName = parsed.episodeName.length > 0 ? parsed.episodeName
            : (watchMeta && watchMeta.episodeName ? String(watchMeta.episodeName) : "")
        activeMediaUrl = initQualitiesForStream(
            watchMeta ? watchMeta.qualityOptions : null,
            watchMeta ? watchMeta.panId : "",
            parsed.url
        )
        var rawHdrs = parsed.explicitHeaders || (watchMeta ? watchMeta.headers : null)
        var parsedHdr = PlayerUtils.extractUaRef(rawHdrs)
        activeUserAgent = parsed.userAgent.length > 0 ? parsed.userAgent : parsedHdr.ua
        activeReferer = parsed.referer.length > 0 ? parsed.referer : parsedHdr.ref
        activeHeaders = PlayerUtils.buildFullHeaders(rawHdrs, activeUserAgent, activeReferer)

        playbackLines = (watchMeta && watchMeta.lines) ? watchMeta.lines : []
        var initial = PlayerUtils.resolveInitialIndices(watchMeta)
        currentLineIndex = initial.lineIndex
        currentEpisodeIndex = initial.episodeIndex
        hasLoadedCurrentStream = false
        resolver.initForPlayTarget(playbackLines.length, currentLineIndex)
        pendingSeekSeconds = initial.pendingSeekSeconds
        loadSkipIntroOutroConfig()

        forceChromeVisibleRequested()
        hideChromeTimerRestartRequested()

        if (activeMediaUrl.length > 0) {
            loadPlayback(activeMediaUrl, activeHeaders)
            CoreBridge.updateSmtcMetadata(activeMediaTitle, "Irisoptic Desktop", mpvVideo ? mpvVideo.duration : 0)
            CoreBridge.setSmtcPlayback(true, pendingSeekSeconds)
            if (!liveStream && activeMediaTitle.trim().length > 0) {
                CoreBridge.fetchDanmakuAsync(activeMediaTitle.trim(), activeEpisodeName, "", "")
            }
        } else {
            playerError = "当前条目无直连流地址，可点击「打开本地文件」测试 libmpv 播放。"
        }
    }

    function retryCurrentTarget() {
        playTarget(activeMediaTitle, activeMediaUrl, activeUserAgent, activeReferer, activeEpisodeName, activeWatchMeta)
    }

    function applyResolvedStream(playUrl, fullHeaders, ua, ref, target) {
        var isMidRefresh = Boolean(target && target.isMidRefresh)
        var prevEpName = activeEpisodeName
        currentLineIndex = Number(target.lineIndex || 0)
        currentEpisodeIndex = Number(target.episodeIndex || 0)
        activeEpisodeName = String(target.epName || "")
        if (!isMidRefresh && prevEpName !== activeEpisodeName && activeMediaTitle.length > 0) {
            resolver.clearLineProbes()
            danmakuItems = []
            loadSkipIntroOutroConfig()
            if (!liveStream) CoreBridge.fetchDanmakuAsync(activeMediaTitle, activeEpisodeName, "", "")
        }
        if (isMidRefresh) {
            var resumeSec = Number(target.resumeSec || 0)
            if (resumeSec > 1 && pendingSeekSeconds <= 1) pendingSeekSeconds = resumeSec
            pendingMidRefreshSeekFeedback = true
        }
        activeMediaUrl = initQualitiesForStream(target.qualityOptions, target.panId, playUrl)
        activeUserAgent = ua
        activeReferer = ref
        activeHeaders = fullHeaders
        if (activeWatchMeta) {
            activeWatchMeta = PlayerUtils.mergeResolvedWatchMeta(
                activeWatchMeta, target, activeEpisodeName, fullHeaders, currentLineIndex, currentEpisodeIndex
            )
        }
        loadPlayback(activeMediaUrl, fullHeaders)
    }

    function isMidPlaybackRefreshEligible(detail) {
        if (liveStream || !hasLoadedCurrentStream) return false
        var url = String(activeMediaUrl || "").trim()
        if (url.length === 0) return false
        if (/^(file:\/\/|[a-zA-Z]:[\\/]|\\\\|\/)/i.test(url)) return false
        var msg = String(detail || "").trim()
        if (msg.length === 0) return false
        if (/file not found|no such file|本地文件不存在/i.test(msg)) return false
        return true
    }

    function handlePlaybackError(detail) {
        if (!hasLoadedCurrentStream && qualityOptions.length > 1 && activeMediaUrl.length > 0) {
            var nextFailed = Object.assign({}, failedQualityUrls)
            nextFailed[activeMediaUrl] = true
            failedQualityUrls = nextFailed
            var fallbackOpt = PlayerUtils.findNextUntriedQuality(qualityOptions, nextFailed, activeMediaUrl)
            if (fallbackOpt && fallbackOpt.url) {
                activeMediaUrl = fallbackOpt.url
                playerError = ""
                feedbackRequested("info", "清晰度不可用，已自动回退至「" + fallbackOpt.label + "」", 0)
                loadPlayback(fallbackOpt.url, activeHeaders)
                return
            }
        }
        if (isMidPlaybackRefreshEligible(detail)) {
            var resumeSec = mpvVideo ? Math.max(0, Number(mpvVideo.position || 0)) : 0
            if (resolver.tryMidPlaybackRefresh(detail, resumeSec)) return
        }
        if (resolver.tryFailoverOnPlaybackError(detail)) return
        playerError = detail
        forceChromeVisibleRequested()
    }

    function handlePositionChanged() {
        if (!mpvVideo) return
        if (mpvVideo.stateText === "Playing" || mpvVideo.stateText === "Paused") playbackPositionUpdated = true
        reportPlaybackIfVerified()
        evaluatePlaybackAutomations()
    }

    function handlePlayingChanged(playing, position) {
        reportPlaybackIfVerified()
        CoreBridge.setSmtcPlayback(playing, position)
        if (playing) {
            hasLoadedCurrentStream = true
            resolver.markStreamVerified()
            applyPendingSeekIfReady()
            hideChromeTimerRestartRequested()
        } else {
            forceChromeVisibleRequested()
            saveWatchProgress(true, false)
        }
    }

    function handleStateTextChanged(stateText) {
        if (stateText === "Playing" || stateText === "Paused") applyPendingSeekIfReady()
        if (stateText === "Playing") {
            reportPlaybackIfVerified()
            hasLoadedCurrentStream = true
            resolver.markStreamVerified()
        } else if (stateText === "Ended") {
            saveWatchProgress()
            if (autoNextEpisodeEnabled && hasNextEpisode && !autoNextTriggered) playNextEpisode()
        }
    }

    function handleDurationChanged(duration) {
        applyPendingSeekIfReady()
        if (activeMediaTitle.length > 0) {
            CoreBridge.updateSmtcMetadata(activeMediaTitle, "Irisoptic Desktop", duration)
        }
    }

    function handleSmtcAction(action) {
        if (!mpvVideo) return
        if (action === CoreBridge.SmtcPlay) mpvVideo.setPaused(false)
        else if (action === CoreBridge.SmtcPause) mpvVideo.setPaused(true)
        else if (action === CoreBridge.SmtcToggle) mpvVideo.togglePause()
        else if (action === CoreBridge.SmtcNext) playNextEpisode()
        else if (action === CoreBridge.SmtcPrev) playPrevEpisode()
        else if (action === CoreBridge.SmtcStop) mpvVideo.stop()
    }

    function stopAndClear() {
        playbackStartedAt = 0
        if (HdrPlayerController.hdrActive) HdrPlayerController.closeNativeHdr()
        saveWatchProgress(true, true)
        resetTransientState()
        if (mpvVideo) mpvVideo.stop()
        activeMediaUrl = ""
        activeWatchMeta = null
    }

    Timer {
        id: watchProgressTimer
        interval: 5000
        running: Boolean(session.mpvVideo) && session.mpvVideo.playing && session.activeWatchMeta !== null
            && !session.effectiveIncognito && !session.liveStream
        repeat: true
        onTriggered: session.saveWatchProgress()
    }

    Connections {
        target: HdrPlayerController
        function onHdrError(detail) {
            session.playerError = detail
            session.forceChromeVisibleRequested()
        }
        function onNativeHdrClosed(lastPositionSeconds) {
            if (lastPositionSeconds > 0 && session.activeMediaUrl.length > 0 && session.mpvVideo) {
                session.mpvVideo.seekTo(lastPositionSeconds)
            }
            if (session.activeMediaUrl.length > 0 && session.mpvVideo) {
                session.mpvVideo.setPaused(false)
            }
            session.wakeChromeRequested()
        }
    }

    Connections {
        target: CoreBridge
        function onDanmakuLoaded(ok, items, error) {
            if (session.activeMediaUrl.length > 0) session.danmakuItems = (ok && items) ? items : []
        }
    }
}
