pragma ComponentBehavior: Bound

import QtQuick
import Irisoptic.Core 1.0
import "PlayerUtils.js" as PlayerUtils

Item {
    id: resolver
    visible: false

    property var lineDrawer: null
    property var activeWatchMeta: null
    property var playbackLines: []
    property int currentLineIndex: 0
    property int currentEpisodeIndex: 0
    property string activeEpisodeName: ""
    property string currentLineName: ""
    property bool hasLoadedCurrentStream: false

    property bool autoSelectFastest: true
    property int autoSwitchAttempts: 0
    property int midPlaybackRefreshAttempts: 0
    property var triedLineIndices: ({})
    property bool pendingLineResolve: false
    property bool pendingAutoResolve: false
    property bool pendingMidRefresh: false
    property double pendingResumeSec: 0
    property var pendingTargetMeta: null
    property bool pendingSniffResolve: false
    property bool pendingSniffAuto: false
    property var pendingSniffTarget: null
    property var pendingSniffHeaders: []
    property string pendingSniffPageUrl: ""
    property string lastFailureDetail: ""
    property string switchToastText: ""
    property int probeGeneration: 0
    property string probePrefix: ""
    property var lineProbes: ({})
    property string probeMessage: ""
    property var lastPanNotice: null

    readonly property bool resolving: pendingLineResolve || pendingSniffResolve

    signal saveWatchProgressRequested()
    signal prepareSwitchRequested(bool isAuto, double preserveSeekSec, bool isMidRefresh)
    signal resolvedStreamReady(string playUrl, var fullHeaders, string ua, string ref, var target, bool wasAuto)
    signal resolveFailed(string errorText)
    signal panNoticeReceived(var notice)

    function formatPanNoticeReason(notice, fallbackReason) {
        if (!notice || !notice.error_code) return String(fallbackReason || "")
        var code = String(notice.error_code)
        var pan = notice.pan ? String(notice.pan) : ""
        var msg = notice.message ? String(notice.message) : ""
        var actionHint = ""
        if (code === "PAN_AUTH_REQUIRED" || code === "PAN_AUTH_EXPIRED") {
            actionHint = "请前往「设置 -> 安全凭据」配置或更新" + (pan ? (" " + pan + " ") : "") + "网盘凭证"
        } else if (code === "PAN_QUOTA_FULL") {
            actionHint = "请前往「设置 -> 安全凭据」清理" + (pan ? (" " + pan + " ") : "") + "临时目录后重试"
        } else if (code === "SITE_UNAVAILABLE") {
            actionHint = "站源暂时不可用，请稍后重试或切换其他线路"
        }
        var parts = []
        if (msg.length > 0) parts.push(msg)
        if (actionHint.length > 0) parts.push(actionHint)
        if (parts.length === 0 && fallbackReason) parts.push(String(fallbackReason))
        return "[" + code + "] " + parts.join(" · ")
    }

    function initForPlayTarget(lineCount, lineIdx) {
        lastFailureDetail = ""
        lastPanNotice = null
        autoSwitchAttempts = 0
        midPlaybackRefreshAttempts = 0
        pendingMidRefresh = false
        pendingResumeSec = 0
        var initTried = {}
        if (lineCount > 0) initTried[String(lineIdx)] = true
        triedLineIndices = initTried
    }

    function reset() {
        probeTimeout.stop()
        if (pendingSniffResolve) CoreBridge.cancelSniff()
        pendingLineResolve = false
        pendingAutoResolve = false
        pendingMidRefresh = false
        pendingResumeSec = 0
        midPlaybackRefreshAttempts = 0
        pendingTargetMeta = null
        pendingSniffResolve = false
        pendingSniffAuto = false
        pendingSniffTarget = null
        pendingSniffHeaders = []
        pendingSniffPageUrl = ""
        probePrefix = ""
        lineProbes = ({})
        probeMessage = ""
        switchToastText = ""
        lastPanNotice = null
        switchToastTimer.stop()
    }

    function clearLineProbes() {
        lineProbes = ({})
        probeMessage = ""
    }

    function markStreamVerified() {
        autoSwitchAttempts = 0
        if (switchToastText.length > 0) switchToastTimer.restart()
    }

    function lookupEpisodeTarget(lineIdx, epIdx) {
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId || !playbackLines || lineIdx < 0 || lineIdx >= playbackLines.length) return null
        var ln = playbackLines[lineIdx]
        var eps = (ln && ln.episodes) ? ln.episodes : []
        if (epIdx < 0 || epIdx >= eps.length) return null
        var ep = eps[epIdx]
        return {
            siteKey: String(meta.siteKey),
            itemId: String(meta.itemId),
            lineIndex: lineIdx,
            episodeIndex: epIdx,
            lineKey: String(ln.key || ln.name || "default"),
            epKey: String(ep.key || ep.name || ("ep-" + (epIdx + 1))),
            epName: String(ep.name || ep.key || ("第 " + (epIdx + 1) + " 集")),
            lineName: String(ln.name || ln.key || ("线路 " + (lineIdx + 1))),
            epToken: String(ep.token || "")
        }
    }

    function startEpisodeResolve(info, isAuto, isMidRefresh, resumeSec, toastText, wasSiteUnavailable) {
        if (pendingSniffResolve) {
            CoreBridge.cancelSniff()
            pendingSniffResolve = false
            pendingSniffTarget = null
            pendingSniffHeaders = []
            pendingSniffPageUrl = ""
        }
        var safeResume = isMidRefresh ? Math.max(0, Number(resumeSec || 0)) : 0
        pendingAutoResolve = isAuto
        pendingMidRefresh = isMidRefresh
        pendingResumeSec = safeResume
        pendingLineResolve = true
        pendingTargetMeta = {
            lineIndex: info.lineIndex, episodeIndex: info.episodeIndex,
            lineKey: info.lineKey, epKey: info.epKey, epName: info.epName, lineName: info.lineName,
            isMidRefresh: isMidRefresh, resumeSec: safeResume, wasSiteUnavailable: Boolean(wasSiteUnavailable)
        }
        prepareSwitchRequested(isAuto, safeResume, isMidRefresh)
        lastPanNotice = null
        probePrefix = ""
        probeTimeout.stop()
        switchToastTimer.stop()
        switchToastText = toastText
        CoreBridge.resolveEpisodeAsync(info.siteKey, info.itemId, info.lineKey, info.epKey, info.epName, info.epToken)
    }

    function requestLineEpisodeSwitch(lineIdx, epIdx, isAuto, prevLineLabel, wasSiteUnavailable) {
        var info = lookupEpisodeTarget(lineIdx, epIdx)
        if (!info) return
        if (!isAuto) saveWatchProgressRequested()

        var nextTried = isAuto ? Object.assign({}, triedLineIndices) : {}
        nextTried[String(lineIdx)] = true
        triedLineIndices = nextTried
        autoSwitchAttempts = isAuto ? (autoSwitchAttempts + 1) : 0
        midPlaybackRefreshAttempts = 0
        var toast = wasSiteUnavailable
            ? "该源暂不可用，已切换"
            : (isAuto
                ? ("线路「" + prevLineLabel + "」不可用，正在自动切换至「" + info.lineName + "」...")
                : ("正在切换至「" + info.lineName + " · " + info.epName + "」..."))
        startEpisodeResolve(info, isAuto, false, 0, toast, Boolean(wasSiteUnavailable))
    }

    function requestMidPlaybackRefresh(lineIdx, epIdx, resumeSec) {
        var info = lookupEpisodeTarget(lineIdx, epIdx)
        if (!info) return false
        var safeResume = Math.max(0, Number(resumeSec || 0))
        if (safeResume > 0) saveWatchProgressRequested()
        midPlaybackRefreshAttempts = midPlaybackRefreshAttempts + 1
        startEpisodeResolve(info, false, true, safeResume, "直链已过期或中断，正在无感刷新并续播...")
        return true
    }

    function probeCurrentEpisode() {
        if (probePrefix !== "" || resolving || !lineDrawer) return
        probeMessage = ""
        probePrefix = "player-probe-" + (++probeGeneration) + ":"
        var candidates = playbackLines.map(function(line, index) {
            var episodeIndex = lineDrawer.findEpisodeIndex(line, activeEpisodeName, currentEpisodeIndex)
            return {
                key: probePrefix + index,
                name: String(line.name || line.key || ""),
                episodes: episodeIndex >= 0 ? [line.episodes[episodeIndex]] : []
            }
        })
        probeTimeout.restart()
        CoreBridge.probePlayLinesAsync(candidates, 6)
    }

    function applyLineProbeResults(ok, results) {
        if (!ok || probePrefix === "" || !results || !results.length || !String(results[0].line_key).startsWith(probePrefix)) return
        probeTimeout.stop()
        var probes = {}
        var bestIndex = -1
        var bestLatency = Infinity
        for (var i = 0; i < results.length; ++i) {
            var result = results[i]
            var index = Number(String(result.line_key).slice(probePrefix.length))
            probes[index] = result
            if ((result.status === "ok" || result.status === "slow") && result.latency_ms !== null && result.latency_ms < bestLatency) {
                bestLatency = result.latency_ms
                bestIndex = index
            }
        }
        lineProbes = probes
        probePrefix = ""
        if (bestIndex < 0) {
            probeMessage = "没有可测速的直连线路"
        } else if (bestIndex === currentLineIndex) {
            probeMessage = "当前线路最快 · " + bestLatency + " ms"
        } else if (autoSelectFastest && !resolving && lineDrawer) {
            probeMessage = "已自动择优 · " + bestLatency + " ms"
            lineDrawer.lineSelected(bestIndex)
        } else {
            var bestName = String(playbackLines[bestIndex].name || playbackLines[bestIndex].key || ("线路 " + (bestIndex + 1)))
            probeMessage = "最快线路：" + bestName + "（" + bestLatency + " ms）"
        }
    }

    function buildResolvedToast(target, wasAuto, wasMidRefresh) {
        if (wasMidRefresh) {
            var rSec = Number(target.resumeSec || 0)
            return rSec > 1
                ? ("直链已刷新，已续播至 " + PlayerUtils.formatTimecode(rSec))
                : "直链已刷新"
        }
        if (target && target.wasSiteUnavailable) {
            return "该源暂不可用，已切换"
        }
        if (wasAuto) {
            return "已自动切换至「" + String(target.lineName || ("线路 " + (Number(target.lineIndex || 0) + 1))) + "」"
        }
        return ""
    }

    function handleLineSwitchFailure(wasAuto, target, failReason, allowFallback, isSiteUnavailable) {
        var wasMidRefresh = Boolean(target && target.isMidRefresh)
        if (!wasMidRefresh && (wasAuto || allowFallback) && autoSwitchAttempts < 3 && playbackLines.length > 1 && lineDrawer) {
            var next = lineDrawer.findNextUntriedLine(triedLineIndices, activeEpisodeName)
            if (next !== null) {
                requestLineEpisodeSwitch(next.lineIndex, next.episodeIndex, true, String(target.lineName || "当前线路"), Boolean(isSiteUnavailable))
                return
            }
        }
        switchToastText = ""
        var errMsg = failReason
        if (wasMidRefresh && lastFailureDetail.length > 0) {
            errMsg = lastFailureDetail + "（直链刷新失败：" + failReason + "）"
        } else if (wasAuto && lastFailureDetail.length > 0) {
            errMsg = lastFailureDetail + "（自动换线失败：" + failReason + "）"
        }
        resolveFailed(errMsg)
    }

    function handleLineResolveResult(ok, outcome, error) {
        if (!pendingLineResolve) return
        var wasAuto = pendingAutoResolve
        var wasMidRefresh = pendingMidRefresh
        var target = pendingTargetMeta || {}
        if (wasMidRefresh && target.isMidRefresh === undefined) target.isMidRefresh = true
        if (wasMidRefresh && target.resumeSec === undefined) target.resumeSec = pendingResumeSec
        pendingLineResolve = false
        pendingAutoResolve = false
        pendingMidRefresh = false
        pendingResumeSec = 0
        pendingTargetMeta = null

        var notice = (ok && outcome && outcome.pan_notice && outcome.pan_notice.error_code) ? outcome.pan_notice : null
        if (notice) {
            lastPanNotice = notice
            panNoticeReceived(notice)
        }

        var kind = ok && outcome ? String(outcome.kind || "") : ""
        if (ok && kind === "direct") {
            var pr = outcome.play_request || {}
            var playUrl = String(pr.url || outcome.url || "")
            var rawHeaders = pr.headers || outcome.headers || []
            if (playUrl.length > 0) {
                var fullHeaders = PlayerUtils.ensurePlayReferer(rawHeaders, playUrl, "")
                var extracted = PlayerUtils.extractUaRef(fullHeaders)
                target.qualityOptions = outcome.quality_options || []
                target.panId = String(outcome.pan || "")
                switchToastText = buildResolvedToast(target, wasAuto, wasMidRefresh)
                if (wasAuto || wasMidRefresh) switchToastTimer.restart()
                resolvedStreamReady(playUrl, fullHeaders, extracted.ua, extracted.ref, target, wasAuto)
                return
            }
        }
        if (ok && kind === "needs_parser") {
            var parseUrl = String(outcome.raw_url || outcome.parse_url || outcome.url || "").trim()
            var parseHeaders = outcome.headers || []
            if (/^https?:\/\//i.test(parseUrl)) {
                pendingSniffResolve = true
                pendingSniffAuto = wasAuto
                pendingSniffTarget = target
                pendingSniffHeaders = parseHeaders
                pendingSniffPageUrl = parseUrl
                switchToastTimer.stop()
                switchToastText = "正在后台嗅探「" + String(target.lineName || "当前线路") + "」真实播放地址..."
                CoreBridge.sniffMediaUrlAsync(parseUrl, parseHeaders, 10000)
                return
            }
        }
        var isSiteUnavailable = Boolean(notice && String(notice.error_code || "") === "SITE_UNAVAILABLE")
        var failReason = !ok
            ? ("线路解析失败：" + (error || "未知错误"))
            : (notice ? formatPanNoticeReason(notice, outcome.reason)
                : (kind === "needs_parser" ? "线路缺少可嗅探网页地址"
                    : (kind === "direct" ? "线路未返回有效播放地址" : ("暂不支持播放：" + String(outcome.reason || "未知协议")))))
        handleLineSwitchFailure(wasAuto, target, failReason, kind === "needs_parser" || isSiteUnavailable, isSiteUnavailable)
    }

    function handleMediaSniffed(ok, mediaUrl, sniffHeaders, formatHint, error) {
        if (!pendingSniffResolve) return
        var wasAuto = pendingSniffAuto
        var target = pendingSniffTarget || {}
        var wasMidRefresh = Boolean(target.isMidRefresh)
        var baseHeaders = pendingSniffHeaders || []
        var pageUrl = pendingSniffPageUrl
        pendingSniffResolve = false
        pendingSniffAuto = false
        pendingSniffTarget = null
        pendingSniffHeaders = []
        pendingSniffPageUrl = ""

        if (ok && mediaUrl && String(mediaUrl).trim().length > 0) {
            var cleanUrl = String(mediaUrl).trim()
            var merged = PlayerUtils.ensurePlayReferer(PlayerUtils.mergeHeaderLists(sniffHeaders, baseHeaders), cleanUrl, pageUrl)
            var extracted = PlayerUtils.extractUaRef(merged)
            switchToastText = buildResolvedToast(target, wasAuto, wasMidRefresh)
            if (wasAuto || wasMidRefresh) switchToastTimer.restart()
            resolvedStreamReady(cleanUrl, merged, extracted.ua, extracted.ref, target, wasAuto)
            return
        }
        handleLineSwitchFailure(wasAuto, target, "网页嗅探未命中可用流：" + (error || "超时或无媒体流"), true, false)
    }

    function tryMidPlaybackRefresh(detail, resumeSec) {
        if (!hasLoadedCurrentStream || resolving || midPlaybackRefreshAttempts >= 2) return false
        lastFailureDetail = String(detail || "")
        return requestMidPlaybackRefresh(currentLineIndex, currentEpisodeIndex, resumeSec)
    }

    function tryFailoverOnPlaybackError(detail) {
        lastFailureDetail = detail
        if (!hasLoadedCurrentStream && !resolving && autoSwitchAttempts < 3 && playbackLines.length > 1
            && lineDrawer && activeWatchMeta && activeWatchMeta.siteKey && activeWatchMeta.itemId) {
            var next = lineDrawer.findNextUntriedLine(triedLineIndices, activeEpisodeName)
            if (next !== null) {
                var prevLabel = currentLineName || ("线路 " + (currentLineIndex + 1))
                requestLineEpisodeSwitch(next.lineIndex, next.episodeIndex, true, prevLabel)
                return true
            }
        }
        switchToastText = ""
        return false
    }

    Timer {
        id: switchToastTimer
        interval: 3500
        repeat: false
        onTriggered: resolver.switchToastText = ""
    }
    Timer {
        id: midRefreshStabilityTimer
        interval: 60000
        repeat: false
        running: resolver.hasLoadedCurrentStream && resolver.midPlaybackRefreshAttempts > 0
        onTriggered: resolver.midPlaybackRefreshAttempts = 0
    }
    Timer {
        id: probeTimeout
        interval: 5000
        onTriggered: {
            if (resolver.probePrefix === "") return
            resolver.probePrefix = ""
            resolver.probeMessage = "未收到线路测速结果"
        }
    }

    Connections {
        target: CoreBridge
        function onEpisodeResolved(ok, outcome, error) { resolver.handleLineResolveResult(ok, outcome, error) }
        function onMediaSniffed(ok, mediaUrl, headers, formatHint, error) { resolver.handleMediaSniffed(ok, mediaUrl, headers, formatHint, error) }
        function onPlayLinesProbed(ok, statuses, error) { resolver.applyLineProbeResults(ok, statuses) }
    }
}
