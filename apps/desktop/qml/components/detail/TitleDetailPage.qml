pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import QtQuick.Window
import Irisoptic.Desktop
import Irisoptic.Core 1.0
import "../shared/SiteCapabilityUtils.js" as SiteCap

// 1:1 Desktop Full-Screen Cinema Detail Page (Search -> Detail -> Back without Destroying SearchPage)
Item {
    id: pageRoot

    property bool opened: false
    property bool fromSearch: false
    property bool incognitoMode: false
    property var currentItem: null
    property var siteMatches: []
    property bool favorited: false
    property int selectedLineIndex: 0
    property int selectedEpisodeIndex: 0
    property string routeFilter: "all"
    property string statusHint: ""
    property bool loadingDetail: false
    property bool resolvingEpisode: false
    property bool probingLines: false
    property bool sniffingMedia: false
    property bool castPopoverOpen: false
    property string resolvedCastUrl: ""
    property string resolvedCastTitle: ""
    property var liveDetail: null
    property var lineProbeMap: ({})
    property bool userSelectedLine: false
    property string probeDetailTag: ""
    property var pending: ({ lineKey: "", epKey: "", epName: "", cast: false, fallbackTried: false, sniffHeaders: [], sniffPageUrl: "" })
    property var resume: ({ posMs: 0, durMs: 0, lineKey: "", epKey: "", epName: "" })
    property var discoveredCastDevices: []
    property var activePanNotice: null

    signal playEpisode(string title, string url, string episodeName, string userAgent, string referer, var watchMeta)
    signal compareSourcesRequested(string title, var anchorItem)
    signal castRequested()
    signal closed()

    readonly property var baseItem: currentItem || ({})
    readonly property string activeSiteKey: !currentItem ? "" : String(currentItem.siteKey || (currentItem.media_key && currentItem.media_key.site_key) || "")
    readonly property string activeItemId: !currentItem ? "" : String(currentItem.itemId || (currentItem.media_key && currentItem.media_key.item_id) || "")
    readonly property string activeConfigId: String((liveDetail && liveDetail.media_key && liveDetail.media_key.config_id) || (currentItem && currentItem.configId) || "desktop-active-config")
    readonly property string displayTitle: liveDetail && liveDetail.title ? String(liveDetail.title) : String(baseItem.title || "影片详情")
    readonly property string displayPoster: liveDetail && liveDetail.poster_url ? String(liveDetail.poster_url) : String(baseItem.posterUrl || "")
    readonly property string displayBackdrop: (liveDetail && liveDetail.backdrop_url) ? String(liveDetail.backdrop_url) : String(baseItem.backdropUrl || "")
    readonly property string displayRemarks: liveDetail && liveDetail.remarks ? String(liveDetail.remarks) : String(baseItem.badge || baseItem.remarks || "")
    readonly property string displayYear: liveDetail && liveDetail.year ? String(liveDetail.year) : String(baseItem.year || "")
    readonly property string displayArea: liveDetail && liveDetail.area ? String(liveDetail.area) : ""
    readonly property string displaySynopsis: liveDetail && liveDetail.description ? String(liveDetail.description) : String(baseItem.synopsis || "暂无剧情简介。")
    readonly property string displaySite: String(baseItem.site || resolveSiteName(activeSiteKey))
    readonly property string activeSitePlayCapability: resolveSitePlayCapability(activeSiteKey)
    readonly property bool siteUnplayable: activeSitePlayCapability === "none"
    readonly property string displayScore: {
        var raw = (liveDetail && liveDetail.score !== undefined && liveDetail.score !== null) ? String(liveDetail.score).trim() : ((baseItem.score !== undefined && baseItem.score !== null) ? String(baseItem.score).trim() : "")
        if (raw.length > 0) return raw
        var m = displayRemarks.match(/^(?:评分\s*)?(\d+(?:\.\d+)?)\s*(?:分)?(?:\s*[·•|/]|$)/); return m ? m[1] : ""
    }
    readonly property url resolvedArtworkUrl: toImageUrl(displayPoster)
    readonly property url resolvedBackdropUrl: toImageUrl(displayBackdrop)
    readonly property bool hasLandscape: String(resolvedBackdropUrl).length > 0
    readonly property bool hasPortraitBlur: !hasLandscape && String(resolvedArtworkUrl).length > 0
    readonly property var activeLines: (liveDetail !== null) ? (liveDetail.lines || liveDetail.play_lines || []) : []
    readonly property var currentLine: activeLines.length > 0 ? activeLines[Math.min(selectedLineIndex, activeLines.length - 1)] : null
    readonly property var currentEpisodes: (currentLine && currentLine.episodes) ? currentLine.episodes : []
    readonly property int episodeCount: currentEpisodes.length
    readonly property bool isIncognitoActive: incognitoMode || CoreBridge.getSetting("desktop_incognito_mode", "false") === "true"
    readonly property string heroResumeText: [resume.epName.length > 0 ? ("上次看到 " + resume.epName) : "", resume.posMs > 0 ? formatMs(resume.posMs) : ""].filter(Boolean).join(" · ")
    readonly property var siteCapsules: (siteMatches && siteMatches.length > 0) ? siteMatches : (activeSiteKey.length > 0 ? [{ siteKey: activeSiteKey, site: displaySite, itemId: activeItemId, configId: activeConfigId, elapsed: baseItem.elapsed || "", elapsedMs: baseItem.elapsedMs || 0 }] : [])
    readonly property var filteredLineEntries: buildFilteredLines()
    readonly property bool useLightChrome: pageScroll.contentY < 220
    readonly property string heroMetaLine: [displayYear, displayArea, displayScore.length > 0 ? displayRemarks.replace(/^(?:评分\s*)?\d+(?:\.\d+)?\s*(?:分)?\s*(?:[·•|/]\s*)?/, "").trim() : displayRemarks, currentLine ? lineQualityHint(currentLine) : "", episodeCount > 1 ? ("全 " + episodeCount + " 集") : (episodeCount === 1 ? "正片" : "")].filter(Boolean).join(" · ")

    visible: opened || opacity > 0.01; opacity: opened ? 1.0 : 0.0
    transform: Translate { y: pageRoot.opened ? 0 : 10; Behavior on y { NumberAnimation { duration: Motion.reduced ? 0 : 220; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } } }
    Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : 220; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }

    function buildFilteredLines() {
        var out = [], allOut = []
        for (var i = 0; i < activeLines.length; ++i) {
            var ln = activeLines[i] || {}, lk = String(ln.key || ln.name || ("line_" + i)), probe = lineProbeMap ? (lineProbeMap[lk] || null) : null
            var lat = (probe && probe.latency_ms !== undefined && probe.latency_ms !== null) ? Number(probe.latency_ms) : 999999
            var entry = { rawIndex: i, lineObj: ln, lineKey: lk, probe: probe, latencyMs: lat }, nm = String(ln.name || ln.key || "").toLowerCase(), hint = String(ln.specHint || "").toLowerCase()
            allOut.push(entry)
            if (routeFilter !== "4k" || nm.indexOf("4k") >= 0 || nm.indexOf("2160") >= 0 || nm.indexOf("蓝光") >= 0 || hint.indexOf("2160") >= 0) out.push(entry)
        }
        var res = (routeFilter === "4k" && out.length === 0) ? allOut : out
        if (routeFilter === "fast") res.sort(function(a, b) {
            var ra = (a.probe && a.probe.status === "ok") ? 0 : ((a.probe && a.probe.status === "slow") ? 1 : 2), rb = (b.probe && b.probe.status === "ok") ? 0 : ((b.probe && b.probe.status === "slow") ? 1 : 2)
            return ra !== rb ? (ra - rb) : (a.latencyMs - b.latencyMs)
        })
        return res
    }
    function toImageUrl(raw) { return (!raw || raw.length === 0) ? "" : ((raw.indexOf("qrc:/") === 0 || raw.indexOf("file:/") === 0) ? raw : CoreBridge.posterImageUrl(raw)) }
    function resolveSiteName(siteKey) { var key = String(siteKey || "").trim(), sites = CoreBridge.activeSites || []; for (var i = 0; i < sites.length; ++i) if (String(sites[i].key || "") === key) return String(sites[i].name || key); return key }
    function resolveSitePlayCapability(siteKey) {
        return SiteCap.resolveSitePlayCapability(CoreBridge.activeSites, siteKey)
    }
    function extractUrlOrigin(rawUrl) {
        var m = String(rawUrl || "").trim().match(/^(https?):\/\/([^\/?#]+)/i)
        return m ? (m[1].toLowerCase() + "://" + m[2] + "/") : ""
    }
    function isLocalProxyUrl(rawUrl) {
        return /^https?:\/\/(?:127\.0\.0\.1|localhost|\[::1\])(?::\d+)?(?:\/|$)/i.test(String(rawUrl || "").trim())
    }
    function ensurePlayReferer(headers, playUrl, pageUrl) {
        var out = mergeHeaders(headers, [])
        for (var i = 0; i < out.length; ++i) {
            if (String(out[i].name || "").toLowerCase() === "referer") return out
        }
        var fallbackRef = extractUrlOrigin(pageUrl)
        if (fallbackRef.length === 0 && !isLocalProxyUrl(playUrl)) fallbackRef = extractUrlOrigin(playUrl)
        if (fallbackRef.length > 0) out.push({ name: "Referer", value: fallbackRef })
        return out
    }
    function formatMs(ms) { var s = Math.max(0, Math.floor(Number(ms || 0) / 1000)), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = s % 60, mm = (m < 10 ? "0" : "") + m, ss = (sec < 10 ? "0" : "") + sec; return h > 0 ? (h + ":" + mm + ":" + ss) : (mm + ":" + ss) }
    function lineQualityHint(lineObj) {
        if (!lineObj) return "标准线路"; if (lineObj.specHint) return String(lineObj.specHint)
        var name = String(lineObj.name || lineObj.key || "").toLowerCase(), eps = lineObj.episodes || [], tok = eps.length > 0 ? String(eps[0].token || "").toLowerCase() : "", tags = []
        if (name.indexOf("4k") >= 0 || name.indexOf("2160") >= 0) tags.push("2160P HDR10")
        else if (name.indexOf("蓝光") >= 0 || name.indexOf("原盘") >= 0) tags.push("2160P 蓝光")
        else if (name.indexOf("1080") >= 0) tags.push("1080P 高码")
        else if (name.indexOf("超清") >= 0 || name.indexOf("hd") >= 0) tags.push("超清 HEVC")
        tags.push((tok.indexOf(".m3u8") >= 0 || name.indexOf("m3u8") >= 0) ? "HLS 直连" : (tok.indexOf(".mp4") >= 0 ? "MP4 直连" : ((tok.indexOf("http://") === 0 || tok.indexOf("https://") === 0) ? "直连/解析" : "站点解析")))
        if (eps.length > 0) tags.push(eps.length + " 集"); return tags.join(" · ")
    }
    function probeStatusText(probeObj) { if (probingLines && !probeObj) return "测速中"; if (!probeObj) return "待测"; var st = String(probeObj.status || ""); return st === "ok" ? "极速" : (st === "slow" ? "较慢" : (st === "failed" ? "不可用" : "待测")) }
    function episodeLabelAt(realIdx) { if (!currentEpisodes || realIdx < 0 || realIdx >= currentEpisodes.length) return ""; var ep = currentEpisodes[realIdx] || {}; return String(ep.name || ep.key || ("第 " + (realIdx + 1) + " 集")) }
    function primaryPlayLabel() {
        var lineSuffix = currentLine ? (" · " + String(currentLine.name || currentLine.key || "")) : ""
        if (episodeCount <= 1) return (resume.posMs > 0 ? "继续播放" : "立即播放正片") + lineSuffix
        var lbl = episodeLabelAt(selectedEpisodeIndex)
        return ((lbl.indexOf("第") === 0 || lbl.indexOf("集") >= 0) ? ((resume.posMs > 0 ? "续播 " : "播放 ") + lbl) : ((resume.posMs > 0 ? "续播第 " : "播放第 ") + lbl + " 集")) + lineSuffix
    }
    function resetTransientState() { lineProbeMap = ({}); userSelectedLine = false; sniffingMedia = false; probingLines = false; probeDetailTag = ""; pending = ({ lineKey: "", epKey: "", epName: "", cast: false, fallbackTried: false, sniffHeaders: [], sniffPageUrl: "" }); CoreBridge.cancelSniff() }
    function loadItemState(item) {
        currentItem = item; selectedLineIndex = 0; selectedEpisodeIndex = 0; routeFilter = "all"; statusHint = ""; liveDetail = null
        resolvingEpisode = false; resolvedCastUrl = ""; resolvedCastTitle = ""; activePanNotice = null; castPopoverOpen = false
        resetTransientState(); extractResumeSeed(item); syncFavoriteState(); episodeMatrix.resetFilters()
        if (activeSiteKey.length > 0 && activeItemId.length > 0) { loadingDetail = true; CoreBridge.loadSiteDetailAsync(activeSiteKey, activeItemId) } else loadingDetail = false
    }
    function openForItem(item) { if (!item) return; fromSearch = Boolean(item.fromSearch); siteMatches = Array.isArray(item.siteMatches) ? item.siteMatches : []; loadItemState(item); opened = true; pageScroll.contentY = 0; pageScope.forceActiveFocus(); CoreBridge.discoverDlnaRenderersAsync(2500) }
    function loadCaptureDemo() {
        resetTransientState()
        fromSearch = false
        loadingDetail = false
        resolvingEpisode = false
        probingLines = false
        sniffingMedia = false
        castPopoverOpen = false
        statusHint = ""
        resolvedCastUrl = ""
        resolvedCastTitle = ""
        activePanNotice = null
        siteMatches = [
            { siteKey: "wo", site: "玩偶 4K", itemId: "capture_autumn", configId: "capture-demo", elapsed: "24 ms", elapsedMs: 24 },
            { siteKey: "nas", site: "家庭 NAS · Emby", itemId: "capture_autumn_nas", configId: "capture-demo", elapsed: "6 ms", elapsedMs: 6 },
            { siteKey: "muou", site: "木偶云盘", itemId: "capture_autumn_muou", configId: "capture-demo", elapsed: "38 ms", elapsedMs: 38 },
            { siteKey: "ld", site: "低端影视", itemId: "capture_autumn_ld", configId: "capture-demo", elapsed: "48 ms", elapsedMs: 48 }
        ]
        currentItem = {
            id: "capture_autumn",
            itemId: "capture_autumn",
            siteKey: "wo",
            configId: "capture-demo",
            title: "漫长的季节",
            score: "9.4",
            badge: "9.4 分 · 悬疑 · 剧情 · 4K HDR10",
            remarks: "评分 9.4 · 悬疑 · 剧情 · 4K HDR10",
            year: "2023",
            site: "玩偶 4K",
            posterUrl: "qrc:/icons/optic_bg_dark.webp",
            backdropUrl: "qrc:/icons/optic_bg_dark.webp",
            synopsis: "出租车司机王响在北方工业小城桦林与妹夫龚彪联手追查套牌车，一段尘封十八年的秋日往事再度浮出水面。",
            elapsed: "24 ms",
            elapsedMs: 24
        }
        var demoEpisodes = []
        for (var i = 1; i <= 12; ++i) {
            var numStr = i < 10 ? ("0" + i) : String(i)
            demoEpisodes.push({
                key: "ep_" + i,
                name: numStr,
                token: "https://cdn.example.invalid/autumn/ep" + numStr + ".m3u8"
            })
        }
        liveDetail = {
            media_key: { config_id: "capture-demo", site_key: "wo", item_id: "capture_autumn" },
            title: "漫长的季节",
            poster_url: "qrc:/icons/optic_bg_dark.webp",
            backdrop_url: "qrc:/icons/optic_bg_dark.webp",
            score: "9.4",
            year: "2023",
            area: "中国大陆",
            remarks: "评分 9.4 · 悬疑 · 剧情 · 4K HDR10",
            description: "出租车司机王响在北方工业小城桦林与妹夫龚彪联手追查套牌车，一段尘封十八年的秋日往事再度浮出水面。",
            lines: [
                { key: "wo_4k", name: "玩偶 4K · 极速专线", specHint: "2160P HDR10 · HLS 直连", episodes: demoEpisodes },
                { key: "nas_bd", name: "家庭 NAS · 蓝光原盘", specHint: "2160P 蓝光 · MP4 直连", episodes: demoEpisodes },
                { key: "ld_hd", name: "低端影视 · 高码备线", specHint: "1080P 高码 · HLS 直连", episodes: demoEpisodes }
            ]
        }
        lineProbeMap = {
            "wo_4k": { line_key: "wo_4k", status: "ok", latency_ms: 24 },
            "nas_bd": { line_key: "nas_bd", status: "ok", latency_ms: 6 },
            "ld_hd": { line_key: "ld_hd", status: "slow", latency_ms: 196 }
        }
        discoveredCastDevices = [
            { name: "客厅 Apple TV 4K", hint: "192.168.1.24" },
            { name: "卧室小米电视 4K", hint: "192.168.1.38" }
        ]
        resume = ({ posMs: 1560000, durMs: 2700000, lineKey: "wo_4k", epKey: "ep_8", epName: "第 08 集" })
        selectedLineIndex = 0
        selectedEpisodeIndex = 7
        routeFilter = "all"
        favorited = true
        episodeMatrix.resetFilters()
        episodeMatrix.syncChunkForEpisode(7)
        opened = true
        pageScroll.contentY = 0
        pageScope.forceActiveFocus()
    }
    function switchSiteMatch(matchObj) { if (!matchObj || (String(matchObj.siteKey || "") === activeSiteKey && String(matchObj.itemId || "") === activeItemId)) return; loadItemState(Object.assign({}, baseItem, matchObj, { fromSearch: fromSearch, siteMatches: siteMatches })) }
    function closePage() { resetTransientState(); castPopoverOpen = false; activePanNotice = null; opened = false; closed() }
    function syncFavoriteState() { var checkId = activeItemId.length > 0 ? activeItemId : String(baseItem.id || ""), checkSite = activeSiteKey.length > 0 ? activeSiteKey : String(baseItem.site || ""); favorited = (checkId.length > 0 && checkSite.length > 0) ? CoreBridge.isItemFavorited(checkSite, checkId) : false }
    function extractResumeSeed(item) {
        var posMs = Math.max(0, Number((item && (item.position_ms !== undefined ? item.position_ms : item.positionMs)) || 0)), durMs = Math.max(0, Number((item && (item.duration_ms !== undefined ? item.duration_ms : item.durationMs)) || 0))
        var lk = String((item && (item.line_key || item.lineKey)) || ""), ek = String((item && (item.episode_key || item.episodeKey)) || ""), en = String((item && (item.episode_name || item.episodeName)) || "")
        if (posMs === 0 && lk.length === 0 && ek.length === 0 && activeSiteKey.length > 0 && activeItemId.length > 0) {
            var hist = CoreBridge.listWatchHistory(100) || []
            for (var i = 0; i < hist.length; ++i) { var h = hist[i] || {}, mk = h.media_key || {}; if (String(mk.site_key || "") === activeSiteKey && String(mk.item_id || "") === activeItemId) { posMs = Math.max(0, Number(h.position_ms || 0)); durMs = Math.max(0, Number(h.duration_ms || 0)); lk = String(h.line_key || ""); ek = String(h.episode_key || ""); en = String(h.episode_name || ""); break } }
        }
        resume = ({ posMs: posMs, durMs: durMs, lineKey: lk, epKey: ek, epName: en })
    }
    function applyResumeSelection() {
        var lines = activeLines || [], targetLineIdx = 0, matchedLine = false; if (lines.length === 0) return
        if (resume.lineKey.length > 0) for (var li = 0; li < lines.length; ++li) { var ln = lines[li] || {}; if (String(ln.key || "") === resume.lineKey || String(ln.name || "") === resume.lineKey) { targetLineIdx = li; matchedLine = true; break } }
        selectedLineIndex = targetLineIdx; if (matchedLine) userSelectedLine = true
        var eps = (lines[targetLineIdx] && lines[targetLineIdx].episodes) ? lines[targetLineIdx].episodes : [], targetRealEpIdx = 0
        if (eps.length > 0 && (resume.epKey.length > 0 || resume.epName.length > 0)) for (var ei = 0; ei < eps.length; ++ei) { var ep = eps[ei] || {}; if ((resume.epKey.length > 0 && String(ep.key || "") === resume.epKey) || (resume.epName.length > 0 && String(ep.name || "") === resume.epName)) { targetRealEpIdx = ei; break } }
        selectedEpisodeIndex = targetRealEpIdx; episodeMatrix.syncChunkForEpisode(targetRealEpIdx)
    }
    function isDirectLineOrEpisode(lineObj, epObj) { var tok = epObj ? String(epObj.token || "").toLowerCase() : "", lname = lineObj ? String(lineObj.name || lineObj.key || "").toLowerCase() : ""; return tok.indexOf(".m3u8") >= 0 || tok.indexOf(".mp4") >= 0 || tok.indexOf(".flv") >= 0 || lname.indexOf("m3u8") >= 0 }
    function findDirectFallbackLine(excludeIdx, targetEpName, curRealIdx) {
        var lines = activeLines || []
        for (var li = 0; li < lines.length; ++li) {
            if (li === excludeIdx) continue
            var ln = lines[li], eps = ln.episodes || [], matchedIdx = -1; if (eps.length === 0) continue
            if (targetEpName && targetEpName.length > 0) for (var ei = 0; ei < eps.length; ++ei) if (String(eps[ei].name || "") === targetEpName) { matchedIdx = ei; break }
            if (matchedIdx < 0 && curRealIdx >= 0 && curRealIdx < eps.length) matchedIdx = curRealIdx
            if (matchedIdx >= 0 && isDirectLineOrEpisode(ln, eps[matchedIdx])) return { lineIndex: li, lineName: String(ln.name || ln.key || ("线路 " + (li + 1))), realIndex: matchedIdx }
        }
        return null
    }
    function triggerPlayEpisode(realIdx, isFallback, forCast, customHint) {
        if (siteUnplayable) { statusHint = "该站暂不可用，请切换其他片源站"; return }
        if (!currentLine || episodeCount === 0) return
        selectedEpisodeIndex = Math.max(0, Math.min(episodeCount - 1, realIdx)); episodeMatrix.syncChunkForEpisode(selectedEpisodeIndex)
        var ep = currentEpisodes[selectedEpisodeIndex]; if (!ep) return; var epName = episodeLabelAt(selectedEpisodeIndex)
        var lk = String(currentLine.key || currentLine.name || "default"), ek = String(ep.key || ep.name || "ep-1"), en = String(ep.name || epName)
        pending = ({ lineKey: lk, epKey: ek, epName: en, cast: Boolean(forCast), fallbackTried: Boolean(isFallback), sniffHeaders: [], sniffPageUrl: "" })
        if (activeSiteKey.length > 0 && activeItemId.length > 0) { resolvingEpisode = true; statusHint = customHint && customHint.length > 0 ? customHint : (pending.cast ? ("正在解析「" + en + "」投屏流地址...") : (isFallback ? ("已自动切换直连线路，正在解析「" + en + "」...") : ("正在解析「" + en + "」播放地址..."))); CoreBridge.resolveEpisodeAsync(activeSiteKey, activeItemId, lk, ek, en, String(ep.token || "")); return }
        var targetUrl = baseItem.url ? String(baseItem.url) : String(ep.token || ""); if (targetUrl.length === 0) return
        if (pending.cast) { pending = Object.assign({}, pending, { cast: false }); resolvedCastUrl = targetUrl; resolvedCastTitle = displayTitle + (epName ? (" · " + epName) : ""); castPanel.open(); return }
        closePage(); playEpisode(displayTitle, targetUrl, epName, "", "", { configId: activeConfigId, siteKey: activeSiteKey, itemId: activeItemId, title: displayTitle, posterUrl: displayPoster, lineKey: "", episodeKey: "", episodeName: epName, headers: [], lines: [], lineIndex: 0, episodeIndex: 0, activeLineIdx: 0, activeEpIdx: 0, startPositionMs: resume.posMs, incognitoMode: isIncognitoActive })
    }
    function launchResolvedMedia(playUrl, headers, startPos, qualityOptions, panId, fallbackPageUrl) {
        if (pending.cast) { pending = Object.assign({}, pending, { cast: false }); resolvedCastUrl = playUrl; resolvedCastTitle = displayTitle + (pending.epName.length > 0 ? (" · " + pending.epName) : ""); statusHint = "已获取投屏流地址，请选择局域网 DLNA 设备"; castPanel.open(); return }
        var hdrs = ensurePlayReferer(headers, playUrl, fallbackPageUrl || pending.sniffPageUrl || "")
        var ua = "", ref = ""; for (var i = 0; i < hdrs.length; ++i) { var hn = String(hdrs[i].name || hdrs[i].key || "").toLowerCase(), hv = String(hdrs[i].value || ""); if (hn === "user-agent") ua = hv; else if (hn === "referer") ref = hv }
        var fromResolver = Math.max(0, Number(startPos || 0)), sameEp = (resume.epKey.length > 0 && resume.epKey === pending.epKey) || (resume.epName.length > 0 && resume.epName === pending.epName) || (episodeCount <= 1), effectiveStartPos = fromResolver > 0 ? fromResolver : (sameEp ? resume.posMs : 0)
        var watchMeta = { configId: activeConfigId, siteKey: activeSiteKey, itemId: activeItemId, title: displayTitle, posterUrl: displayPoster, lineKey: pending.lineKey, episodeKey: pending.epKey, episodeName: pending.epName, headers: hdrs, lines: activeLines, lineIndex: selectedLineIndex, episodeIndex: selectedEpisodeIndex, activeLineIdx: selectedLineIndex, activeEpIdx: selectedEpisodeIndex, startPositionMs: effectiveStartPos, incognitoMode: isIncognitoActive, qualityOptions: qualityOptions || [], panId: String(panId || "") }
        if (!isIncognitoActive) CoreBridge.saveWatchHistory({ configId: watchMeta.configId, siteKey: watchMeta.siteKey, itemId: watchMeta.itemId, title: watchMeta.title, posterUrl: watchMeta.posterUrl, lineKey: watchMeta.lineKey, episodeKey: watchMeta.episodeKey, episodeName: watchMeta.episodeName, position_ms: effectiveStartPos, duration_ms: 0 })
        statusHint = ""; var t = watchMeta.title, en = watchMeta.episodeName; closePage(); playEpisode(t, playUrl, en, ua, ref, watchMeta)
    }
    function requestCastCurrentEpisode() {
        castPopoverOpen = false; var existingUrl = resolvedCastUrl.length > 0 ? resolvedCastUrl : String(baseItem.streamUrl || baseItem.url || "")
        if (/^https?:\/\//i.test(existingUrl)) { resolvedCastUrl = existingUrl; if (resolvedCastTitle.length === 0) resolvedCastTitle = displayTitle + (episodeLabelAt(selectedEpisodeIndex) ? (" · " + episodeLabelAt(selectedEpisodeIndex)) : ""); castPanel.open(); return }
        if (episodeCount > 0) { triggerPlayEpisode(selectedEpisodeIndex, false, true); return }
        statusHint = "当前暂无可解析的剧集流地址，仅扫描局域网 DLNA 设备"; castPanel.open()
    }
    function invokeHostNavigate(host: var, pageId: string): void { if (host && typeof host["navigateTo"] === "function") host["navigateTo"](pageId, true) }
    function invokeHostPanSettings(host: var): bool {
        if (host && typeof host["openPanSettings"] === "function") {
            host["openPanSettings"]()
            return true
        }
        return false
    }
    function navigateToPanSettings() {
        var host = pageRoot.Window.window
        closePage()
        if (!invokeHostPanSettings(host)) {
            invokeHostNavigate(host, "settings")
        }
    }
    function retryAfterPanNotice() {
        activePanNotice = null
        if ((!liveDetail || activeLines.length === 0) && activeSiteKey.length > 0 && activeItemId.length > 0) { loadingDetail = true; statusHint = "正在重新加载详情..."; CoreBridge.loadSiteDetailAsync(activeSiteKey, activeItemId); return }
        if (episodeCount > 0) triggerPlayEpisode(selectedEpisodeIndex, false, pending.cast)
    }
    function mergeHeaders(primaryHeaders, secondaryHeaders) {
        var out = [], seen = {}, groups = [primaryHeaders || [], secondaryHeaders || []]
        for (var g = 0; g < groups.length; ++g) for (var i = 0; i < groups[g].length; ++i) { var it = groups[g][i] || {}, hn = String(it.name || it.key || "").trim(), hv = String(it.value || "").trim(); if (hn.length > 0 && hv.length > 0 && !seen[hn.toLowerCase()]) { seen[hn.toLowerCase()] = true; out.push({ name: hn, value: hv }) } }
        return out
    }

    Connections {
        target: CoreBridge
        function onDlnaRenderersDiscovered(ok, devices, error) {
            if (!ok || !devices) return; var out = []
            for (var i = 0; i < devices.length && out.length < 4; ++i) { var dev = devices[i] || {}, loc = String(dev.location || ""), match = loc.match(/^https?:\/\/([^\/]+)/i); out.push({ name: String(dev.friendly_name || "未命名 DLNA 设备"), hint: match && match[1] ? match[1] : "局域网渲染器", raw: dev }) }
            pageRoot.discoveredCastDevices = out
        }
        function onSiteDetailLoaded(ok, detail, error) {
            if (!pageRoot.opened) return; pageRoot.loadingDetail = false
            if (!ok) { pageRoot.activePanNotice = null; pageRoot.statusHint = "详情加载失败：" + (error || "未知错误"); return }
            pageRoot.activePanNotice = (detail && detail.pan_notice && detail.pan_notice.error_code) ? detail.pan_notice : null
            pageRoot.liveDetail = detail; pageRoot.selectedEpisodeIndex = 0
            var bestLine = 0, lines = detail ? (detail.lines || detail.play_lines || []) : []
            for (var li = 0; li < lines.length; ++li) { var ln = lines[li], eps = ln ? (ln.episodes || []) : []; if (pageRoot.isDirectLineOrEpisode(ln, eps.length > 0 ? eps[0] : null)) { bestLine = li; break } }
            pageRoot.selectedLineIndex = bestLine; pageRoot.lineProbeMap = ({}); pageRoot.userSelectedLine = false; pageRoot.statusHint = ""
            pageRoot.applyResumeSelection(); pageRoot.syncFavoriteState()
            if (!pageRoot.siteUnplayable && pageRoot.activeLines && pageRoot.activeLines.length > 0) { pageRoot.probingLines = true; pageRoot.probeDetailTag = pageRoot.activeSiteKey + "::" + pageRoot.activeItemId; CoreBridge.probePlayLinesAsync(pageRoot.activeLines, Math.min(pageRoot.activeLines.length, 12)) }
            else { pageRoot.probingLines = false; pageRoot.probeDetailTag = "" }
        }
        function onPlayLinesProbed(ok, statuses, error) {
            if (!pageRoot.opened || pageRoot.probeDetailTag !== (pageRoot.activeSiteKey + "::" + pageRoot.activeItemId)) return
            pageRoot.probingLines = false; if (!ok || !statuses) return
            var nextMap = {}; for (var i = 0; i < statuses.length; ++i) { var st = statuses[i] || {}, lk = String(st.line_key || st.line_name || ""); if (lk.length > 0) nextMap[lk] = st }
            pageRoot.lineProbeMap = nextMap
            var curLine = pageRoot.currentLine, curKey = curLine ? String(curLine.key || curLine.name || ("line_" + pageRoot.selectedLineIndex)) : "", curProbe = curKey.length > 0 ? nextMap[curKey] : null
            if (pageRoot.userSelectedLine || !curProbe || String(curProbe.status || "") !== "failed") return
            var bestIdx = -1, bestRank = 99, bestLat = 999999999, lines = pageRoot.activeLines || []
            for (var li = 0; li < lines.length; ++li) { var ln = lines[li] || {}; if (!ln.episodes || ln.episodes.length === 0) continue; var p = nextMap[String(ln.key || ln.name || ("line_" + li))]; if (!p) continue; var rank = p.status === "ok" ? 0 : (p.status === "slow" ? 1 : 99), lat = (p.latency_ms !== undefined && p.latency_ms !== null) ? Number(p.latency_ms) : 999999; if (rank < bestRank || (rank === bestRank && lat < bestLat)) { bestRank = rank; bestLat = lat; bestIdx = li } }
            if (bestIdx >= 0 && bestIdx !== pageRoot.selectedLineIndex) { pageRoot.selectedLineIndex = bestIdx; pageRoot.selectedEpisodeIndex = 0; episodeMatrix.syncChunkForEpisode(0); pageRoot.statusHint = "已自动优选可用线路「" + String(lines[bestIdx].name || lines[bestIdx].key || ("线路 " + (bestIdx + 1))) + "」" }
        }
        function onEpisodeResolved(ok, outcome, error) {
            if (!pageRoot.opened) return; pageRoot.resolvingEpisode = false
            if (!ok) { pageRoot.pending = Object.assign({}, pageRoot.pending, { cast: false }); pageRoot.statusHint = "选集解析失败：" + (error || "未知错误"); return }
            pageRoot.activePanNotice = (outcome && outcome.pan_notice && outcome.pan_notice.error_code) ? outcome.pan_notice : null
            var kind = String(outcome.kind || "")
            if (kind === "direct") {
                var pr = outcome.play_request || {}, playUrl = String(pr.url || outcome.url || "")
                if (playUrl.length === 0) { pageRoot.pending = Object.assign({}, pageRoot.pending, { cast: false }); pageRoot.statusHint = "选集解析未返回有效播放地址"; return }
                pageRoot.launchResolvedMedia(playUrl, pr.headers || outcome.headers || [], Number(pr.start_position_ms || outcome.start_position_ms || 0), outcome.quality_options || [], outcome.pan || "", "")
            } else if (kind === "needs_parser") {
                var fb = pageRoot.pending.fallbackTried ? null : pageRoot.findDirectFallbackLine(pageRoot.selectedLineIndex, pageRoot.pending.epName, pageRoot.selectedEpisodeIndex)
                if (fb !== null) { var keepCast = pageRoot.pending.cast; pageRoot.selectedLineIndex = fb.lineIndex; pageRoot.triggerPlayEpisode(fb.realIndex, true, keepCast, "当前线路需网页解析，已自动切换直连线路「" + fb.lineName + "」...") }
                else {
                    var rawUrl = String(outcome.raw_url || "").trim(), rawLower = rawUrl.toLowerCase()
                    if (rawLower.indexOf("http://") === 0 || rawLower.indexOf("https://") === 0) { pageRoot.sniffingMedia = true; pageRoot.pending = Object.assign({}, pageRoot.pending, { sniffHeaders: outcome.headers || [], sniffPageUrl: rawUrl }); pageRoot.statusHint = pageRoot.pending.cast ? "正在后台嗅探可投屏真实流地址..." : "正在后台极速嗅探真实播放地址..."; CoreBridge.sniffMediaUrlAsync(rawUrl, pageRoot.pending.sniffHeaders, 10000) }
                    else { pageRoot.pending = Object.assign({}, pageRoot.pending, { cast: false }); pageRoot.statusHint = "该资源需要解析器或嗅探：" + rawUrl }
                }
            } else {
                var isSiteUnavailable = Boolean(outcome && outcome.pan_notice && String(outcome.pan_notice.error_code || "") === "SITE_UNAVAILABLE")
                if (isSiteUnavailable && !pageRoot.siteUnplayable && !pageRoot.pending.fallbackTried) {
                    var unavailFb = pageRoot.findDirectFallbackLine(pageRoot.selectedLineIndex, pageRoot.pending.epName, pageRoot.selectedEpisodeIndex)
                    if (unavailFb !== null) {
                        var keepCastUnavail = pageRoot.pending.cast
                        pageRoot.selectedLineIndex = unavailFb.lineIndex
                        pageRoot.triggerPlayEpisode(unavailFb.realIndex, true, keepCastUnavail, "该源暂不可用，已切换")
                        return
                    }
                }
                pageRoot.pending = Object.assign({}, pageRoot.pending, { cast: false })
                pageRoot.statusHint = isSiteUnavailable ? "该源暂不可用，请切换其他片源站或线路" : ("暂不支持直接播放：" + String(outcome.reason || "未知协议"))
            }
        }
        function onMediaSniffed(ok, mediaUrl, sniffHeaders, formatHint, error) {
            if (!pageRoot.opened || !pageRoot.sniffingMedia) return; pageRoot.sniffingMedia = false
            var pageUrl = String(pageRoot.pending.sniffPageUrl || "")
            var merged = pageRoot.mergeHeaders(sniffHeaders, pageRoot.pending.sniffHeaders); pageRoot.pending = Object.assign({}, pageRoot.pending, { sniffHeaders: [], sniffPageUrl: "" })
            if (ok && mediaUrl && String(mediaUrl).length > 0) pageRoot.launchResolvedMedia(String(mediaUrl), merged, 0, [], "", pageUrl)
            else { pageRoot.pending = Object.assign({}, pageRoot.pending, { cast: false }); pageRoot.statusHint = "网页解析/嗅探未命中可用流：" + (error || "未知错误") }
        }
    }

    CastPanel { id: castPanel; backdropSource: pageScroll; mediaTitle: pageRoot.resolvedCastTitle.length > 0 ? pageRoot.resolvedCastTitle : pageRoot.displayTitle; mediaUrl: pageRoot.resolvedCastUrl.length > 0 ? pageRoot.resolvedCastUrl : String(pageRoot.baseItem.streamUrl || pageRoot.baseItem.url || ""); discoveryOnly: !/^https?:\/\//i.test(mediaUrl) }

    FocusScope {
        id: pageScope; anchors.fill: parent
        Keys.onEscapePressed: { if (pageRoot.castPopoverOpen) pageRoot.castPopoverOpen = false; else if (pageRoot.opened) pageRoot.closePage() }
        Rectangle { anchors.fill: parent; color: Theme.bg }
        MouseArea { anchors.fill: parent; hoverEnabled: true; onWheel: function(w) { w.accepted = true } }

        Flickable {
            id: pageScroll; anchors.fill: parent; contentWidth: width; contentHeight: mainCol.implicitHeight; clip: true; boundsBehavior: Flickable.StopAtBounds; ScrollBar.vertical: CatalogScrollBar {}
            ColumnLayout {
                id: mainCol; width: pageScroll.width; spacing: 0

                Item {
                    Layout.fillWidth: true; Layout.preferredHeight: Theme.darkMode ? 336 : 368; clip: true
                    Item {
                        id: heroBackdrop; anchors.fill: parent
                        Rectangle { anchors.fill: parent; color: "#090A0E" }
                        Image { anchors.fill: parent; visible: pageRoot.hasLandscape; source: pageRoot.hasLandscape ? pageRoot.resolvedBackdropUrl : ""; sourceSize: Qt.size(2560, 1440); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                        Image {
                            anchors.fill: parent; visible: pageRoot.hasPortraitBlur; source: pageRoot.hasPortraitBlur ? pageRoot.resolvedArtworkUrl : ""
                            sourceSize: Qt.size(240, 160); fillMode: Image.PreserveAspectCrop; asynchronous: true; layer.enabled: visible; layer.textureSize: Qt.size(240, 160)
                            layer.effect: MultiEffect { blurEnabled: true; blur: 0.72; blurMax: 32; autoPaddingEnabled: false }
                        }
                        Rectangle {
                            anchors.fill: parent
                            gradient: Gradient {
                                GradientStop { position: 0.00; color: "#78090A0E" }
                                GradientStop { position: 0.45; color: "#4A090A0E" }
                                GradientStop { position: 0.75; color: Theme.darkMode ? "#9E090A0E" : "#52090A0E" }
                                GradientStop { position: 1.00; color: Theme.darkMode ? Theme.bg : "transparent" }
                            }
                        }
                        // Silky cubic full-bleed bottom dissolve into Theme.bg
                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: Theme.darkMode ? 110 : 120
                            gradient: Gradient {
                                GradientStop { position: 0.00; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.00) }
                                GradientStop { position: 0.25; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.12) }
                                GradientStop { position: 0.52; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.44) }
                                GradientStop { position: 0.78; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.82) }
                                GradientStop { position: 1.00; color: Theme.bg }
                            }
                        }
                    }
                    RowLayout {
                        anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.leftMargin: 40; anchors.rightMargin: 40; anchors.bottomMargin: Theme.darkMode ? 28 : 54; spacing: 28
                        Item {
                            visible: String(pageRoot.resolvedArtworkUrl).length > 0; Layout.preferredWidth: 144; Layout.preferredHeight: 214; Layout.alignment: Qt.AlignBottom
                            Rectangle { anchors.fill: parent; radius: 14; color: "#1A1D26" }
                            Item {
                                anchors.fill: parent; visible: posterImg.status === Image.Ready; layer.enabled: visible
                                layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: posterMask }
                                Image { id: posterImg; anchors.fill: parent; source: pageRoot.resolvedArtworkUrl; sourceSize: Qt.size(400, 600); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                            }
                            Rectangle { id: posterMask; anchors.fill: parent; radius: 14; color: "#FFFFFF"; antialiasing: true; visible: false; layer.enabled: posterImg.status === Image.Ready }
                            Rectangle { anchors.fill: parent; radius: 14; color: "transparent"; border.width: 1; border.color: "#3DFFFFFF" }
                        }
                        ColumnLayout {
                            Layout.fillWidth: true; Layout.alignment: Qt.AlignBottom; spacing: 8
                            RowLayout {
                                Layout.fillWidth: true; spacing: 10
                                Text { visible: pageRoot.displayScore.length > 0; text: pageRoot.displayScore + "分"; color: "#7AE2EC"; font.pixelSize: 22; font.bold: true; font.features: ({ "tnum": 1 }) }
                                Text { Layout.fillWidth: true; visible: pageRoot.heroMetaLine.length > 0; text: pageRoot.heroMetaLine; color: "#DBFFFFFF"; font.pixelSize: 14; font.weight: Font.Medium; font.features: ({ "tnum": 1 }); elide: Text.ElideRight }
                            }
                            Text { Layout.fillWidth: true; text: pageRoot.displayTitle; color: "#FFFFFF"; font.pixelSize: 38; font.bold: true; font.letterSpacing: -0.9; elide: Text.ElideRight }
                            Text { Layout.fillWidth: true; Layout.maximumWidth: 760; text: pageRoot.displaySynopsis; color: "#D9FFFFFF"; font.pixelSize: 15; lineHeight: 1.5; maximumLineCount: 2; wrapMode: Text.WordWrap; elide: Text.ElideRight }
                            RowLayout {
                                Layout.topMargin: 6; spacing: 12
                                CinemaPillButton { visible: !pageRoot.siteUnplayable; variant: "cinema"; buttonHeight: 44; fontSize: 14; iconName: "play"; iconSize: 15; leftPadding: 24; rightPadding: 24; text: pageRoot.primaryPlayLabel(); enabled: pageRoot.episodeCount > 0 && !pageRoot.resolvingEpisode && !pageRoot.sniffingMedia; onClicked: pageRoot.triggerPlayEpisode(pageRoot.selectedEpisodeIndex, false, false) }
                                Rectangle {
                                    visible: pageRoot.siteUnplayable; implicitHeight: 44; implicitWidth: unavailBadgeRow.implicitWidth + 28; radius: 22; color: "#52000000"; border.width: 1; border.color: "#4DFFFFFF"
                                    RowLayout { id: unavailBadgeRow; anchors.centerIn: parent; spacing: 8; IrisIcon { name: "info"; size: 14; color: Theme.warn } Text { text: "该站暂不可用"; color: "#FFFFFF"; font.pixelSize: 14; font.weight: Font.DemiBold } }
                                }
                                CinemaPillButton { visible: pageRoot.activeItemId.length > 0; variant: "frosted"; buttonHeight: 44; fontSize: 14; backdropSource: heroBackdrop; leftPadding: 18; rightPadding: 18; iconName: "heart"; iconSize: 15; active: pageRoot.favorited; text: pageRoot.favorited ? "已在片单" : "加入片单"; onClicked: pageRoot.favorited = CoreBridge.toggleFavorite({ configId: pageRoot.activeConfigId, siteKey: pageRoot.activeSiteKey, itemId: pageRoot.activeItemId, title: pageRoot.displayTitle, posterUrl: pageRoot.displayPoster, remarks: pageRoot.displayRemarks }) }
                                Rectangle {
                                    visible: !pageRoot.siteUnplayable && pageRoot.heroResumeText.length > 0; implicitHeight: 34; implicitWidth: resRow.implicitWidth + 20; radius: 17; color: "#52000000"; border.width: 1; border.color: "#38FFFFFF"
                                    RowLayout { id: resRow; anchors.centerIn: parent; spacing: 6; IrisIcon { name: "clock"; size: 13; color: "#7AE2EC" } Text { text: pageRoot.heroResumeText; color: "#FFFFFF"; font.pixelSize: 12; font.features: ({ "tnum": 1 }) } }
                                }
                            }
                        }
                    }
                }

                ColumnLayout {
                    Layout.fillWidth: true; Layout.leftMargin: 40; Layout.rightMargin: 40; Layout.topMargin: 22; Layout.bottomMargin: 52; spacing: 24
                    ColumnLayout {
                        visible: pageRoot.siteCapsules.length > 0; Layout.fillWidth: true; spacing: 14
                        RowLayout {
                            Layout.fillWidth: true; spacing: 14
                            RowLayout { spacing: 6; IrisIcon { name: "globe"; size: 14; color: Theme.accent } Text { text: "切换站源"; color: Theme.tx2; font.pixelSize: 14; font.bold: true } }
                            Flickable {
                                Layout.fillWidth: true; Layout.preferredHeight: 36; contentWidth: siteRow.implicitWidth; contentHeight: 36; clip: true; boundsBehavior: Flickable.StopAtBounds
                                Row {
                                    id: siteRow; spacing: 8
                                    Repeater {
                                        model: pageRoot.siteCapsules
                                        delegate: Button {
                                            id: sitePill; required property var modelData
                                            readonly property bool isCurrentSite: String(modelData.siteKey || "") === pageRoot.activeSiteKey
                                            readonly property int msVal: Number(modelData.elapsedMs || 0)
                                            implicitHeight: 34; implicitWidth: pillRow.implicitWidth + 24; hoverEnabled: true; onClicked: pageRoot.switchSiteMatch(sitePill.modelData)
                                            HoverHandler { cursorShape: Qt.PointingHandCursor }
                                            PressScale { pressed: sitePill.down; hoverScale: 1.03; pressScale: 0.97 }
                                            background: Rectangle { radius: 17; color: sitePill.isCurrentSite ? Theme.priBg : (sitePill.hovered ? Theme.fill2 : Theme.fill); border.width: (!Theme.darkMode && !sitePill.isCurrentSite) ? 1 : 0; border.color: Theme.line }
                                            contentItem: RowLayout {
                                                id: pillRow; anchors.centerIn: parent; spacing: 6
                                                Rectangle { Layout.preferredWidth: 7; Layout.preferredHeight: 7; radius: 3.5; color: (sitePill.msVal > 0 && sitePill.msVal > 180) ? Theme.warn : Theme.ok }
                                                Text { text: String(sitePill.modelData.site || sitePill.modelData.siteKey || "站源"); color: sitePill.isCurrentSite ? Theme.priTx : Theme.tx; font.pixelSize: 14; font.weight: Font.DemiBold }
                                                Text { visible: sitePill.msVal > 0; text: sitePill.msVal + "ms"; color: sitePill.isCurrentSite ? Qt.alpha(Theme.priTx, 0.72) : Theme.tx3; font.pixelSize: 12; font.features: ({ "tnum": 1 }) }
                                            }
                                        }
                                    }
                                }
                            }
                            Text { visible: pageRoot.currentLine !== null; text: pageRoot.lineQualityHint(pageRoot.currentLine); color: Theme.tx3; font.pixelSize: 12; font.features: ({ "tnum": 1 }) }
                        }
                        Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.line }
                    }

                    PanNoticeBanner {
                        Layout.fillWidth: true; notice: pageRoot.activePanNotice; busy: pageRoot.loadingDetail || pageRoot.resolvingEpisode
                        onOpenSettingsRequested: function(_panId) { pageRoot.navigateToPanSettings() }
                        onRetryRequested: pageRoot.retryAfterPanNotice()
                    }
                    Rectangle { visible: pageRoot.statusHint.length > 0; Layout.fillWidth: true; implicitHeight: hintLbl.implicitHeight + 16; radius: Theme.radiusMd; color: Theme.accentSoft; border.width: 1; border.color: Theme.accentLine; Text { id: hintLbl; anchors.fill: parent; anchors.margins: 8; text: pageRoot.statusHint; color: Theme.accent; font.pixelSize: Theme.fontCaption; wrapMode: Text.WordWrap } }

                    Rectangle {
                        visible: pageRoot.siteUnplayable
                        Layout.fillWidth: true
                        implicitHeight: unavailCardRow.implicitHeight + 28
                        radius: Theme.radiusLg
                        color: Theme.bgElev
                        border.width: 1
                        border.color: Theme.line
                        RowLayout {
                            id: unavailCardRow
                            anchors.fill: parent
                            anchors.margins: 14
                            spacing: 12
                            IrisIcon { name: "info"; size: 18; color: Theme.warn }
                            Text {
                                Layout.fillWidth: true
                                text: "该站当前暂不可用（无有效可播线路），请从上方切换其他片源站或点击「全站比源」。"
                                color: Theme.tx2
                                font.pixelSize: 14
                                wrapMode: Text.WordWrap
                            }
                        }
                    }

                    RowLayout {
                        visible: !pageRoot.siteUnplayable
                        Layout.fillWidth: true; spacing: 32
                        ColumnLayout {
                            Layout.preferredWidth: Math.max(280, Math.floor((mainCol.width - 112) * 0.34)); Layout.alignment: Qt.AlignTop; spacing: 14
                            RowLayout {
                                Layout.fillWidth: true; spacing: 8
                                IrisIcon { name: "sliders"; size: 16; color: Theme.accent }
                                Text { text: "播放线路"; color: Theme.tx; font.pixelSize: 20; font.bold: true }
                                Text { Layout.fillWidth: true; text: "· 共 " + pageRoot.filteredLineEntries.length + " 条"; color: Theme.tx3; font.pixelSize: 12; font.features: ({ "tnum": 1 }) }
                                Rectangle {
                                    Layout.preferredHeight: 30; Layout.preferredWidth: filterRow.implicitWidth + 6; radius: 15; color: Theme.surfaceWell
                                    RowLayout {
                                        id: filterRow; anchors.centerIn: parent; spacing: 2
                                        Repeater {
                                            model: [{ id: "all", label: "全部" }, { id: "4k", label: "4K" }, { id: "fast", label: "低延迟" }]
                                            delegate: Button {
                                                id: filterBtn; required property var modelData
                                                readonly property bool active: pageRoot.routeFilter === filterBtn.modelData.id
                                                implicitHeight: 24; implicitWidth: fLbl.implicitWidth + 16; padding: 0; hoverEnabled: true; onClicked: pageRoot.routeFilter = filterBtn.modelData.id
                                                HoverHandler { cursorShape: Qt.PointingHandCursor }
                                                background: Rectangle { radius: 12; color: filterBtn.active ? Theme.priBg : "transparent" }
                                                contentItem: Text { id: fLbl; text: filterBtn.modelData.label; color: filterBtn.active ? Theme.priTx : Theme.tx3; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                                            }
                                        }
                                    }
                                }
                            }
                            Rectangle { visible: pageRoot.activeLines.length === 0; Layout.fillWidth: true; Layout.preferredHeight: 70; radius: Theme.radiusLg; color: Theme.bgElev; border.width: Theme.darkMode ? 0 : 1; border.color: Theme.line; Text { anchors.centerIn: parent; text: pageRoot.loadingDetail ? "正在探测可用播放线路..." : "暂无可用播放线路"; color: Theme.tx3; font.pixelSize: 14 } }
                            Flickable {
                                visible: pageRoot.filteredLineEntries.length > 0; Layout.fillWidth: true; Layout.preferredHeight: Math.min(440, routesCol.implicitHeight); contentWidth: width; contentHeight: routesCol.implicitHeight; clip: true; boundsBehavior: Flickable.StopAtBounds; ScrollBar.vertical: CatalogScrollBar {}
                                ColumnLayout {
                                    id: routesCol; width: parent.width; spacing: 10
                                    Repeater {
                                        model: pageRoot.filteredLineEntries
                                        delegate: Rectangle {
                                            id: routeCard; required property var modelData
                                            readonly property int rawIdx: modelData.rawIndex; readonly property var lineObj: modelData.lineObj; readonly property var probe: modelData.probe
                                            readonly property bool isSelected: rawIdx === pageRoot.selectedLineIndex; readonly property bool hasLatency: !!probe && probe.latency_ms !== undefined && probe.latency_ms !== null
                                            readonly property color dotColor: !probe ? Theme.tx3 : (probe.status === "ok" ? Theme.ok : (probe.status === "slow" ? Theme.warn : (probe.status === "failed" ? Theme.err : Theme.tx3)))
                                            Layout.fillWidth: true; Layout.preferredHeight: 70; radius: 14
                                            color: isSelected ? Theme.accentSoft : (cardMouse.containsMouse ? Theme.fill2 : (Theme.darkMode ? Theme.fill : Theme.bgElev))
                                            border.width: isSelected ? 1 : (Theme.darkMode ? 0 : 1)
                                            border.color: isSelected ? Theme.accentLine : Theme.line
                                            MouseArea { id: cardMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: { pageRoot.userSelectedLine = true; pageRoot.selectedLineIndex = routeCard.rawIdx; pageRoot.selectedEpisodeIndex = 0; episodeMatrix.syncChunkForEpisode(0) } }
                                            RowLayout {
                                                anchors.fill: parent; anchors.leftMargin: 16; anchors.rightMargin: 14; spacing: 12
                                                Rectangle { Layout.preferredWidth: 8; Layout.preferredHeight: 8; radius: 4; color: routeCard.dotColor }
                                                ColumnLayout {
                                                    Layout.fillWidth: true; spacing: 4
                                                    RowLayout {
                                                        Layout.fillWidth: true; spacing: 8
                                                        Text { Layout.fillWidth: true; text: String(routeCard.lineObj.name || routeCard.lineObj.key || ("线路 " + (routeCard.rawIdx + 1))); color: Theme.tx; font.pixelSize: 14; font.weight: Font.DemiBold; elide: Text.ElideRight }
                                                        Text { visible: routeCard.rawIdx === 0; text: "推荐"; color: Theme.accent; font.pixelSize: 12; font.weight: Font.Bold }
                                                    }
                                                    Text { Layout.fillWidth: true; text: pageRoot.lineQualityHint(routeCard.lineObj); color: Theme.tx3; font.pixelSize: 12; font.features: ({ "tnum": 1 }); elide: Text.ElideRight }
                                                }
                                                Text { text: routeCard.hasLatency ? (routeCard.probe.latency_ms + " ms") : pageRoot.probeStatusText(routeCard.probe); color: routeCard.dotColor; font.pixelSize: 12; font.weight: Font.DemiBold; font.features: ({ "tnum": 1 }) }
                                                CinemaPillButton { variant: "circle"; active: routeCard.isSelected; buttonHeight: 32; iconName: "play"; iconSize: 12; backdropSource: null; enabled: !pageRoot.resolvingEpisode && !pageRoot.sniffingMedia && !!routeCard.lineObj.episodes && routeCard.lineObj.episodes.length > 0; onClicked: { if (routeCard.rawIdx !== pageRoot.selectedLineIndex) { pageRoot.userSelectedLine = true; pageRoot.selectedLineIndex = routeCard.rawIdx }; pageRoot.triggerPlayEpisode(pageRoot.selectedEpisodeIndex, false, false) } }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        DetailEpisodeMatrix {
                            id: episodeMatrix; Layout.fillWidth: true; Layout.alignment: Qt.AlignTop
                            episodes: pageRoot.currentEpisodes; selectedEpisodeIndex: pageRoot.selectedEpisodeIndex; titleText: pageRoot.displayTitle
                            qualitySpec: pageRoot.currentLine ? pageRoot.lineQualityHint(pageRoot.currentLine) : ""
                            resumeEpisodeKey: pageRoot.resume.epKey; resumeEpisodeName: pageRoot.resume.epName; hasResume: pageRoot.resume.posMs > 0
                            resumeProgress: pageRoot.resume.durMs > 0 ? Math.min(1, pageRoot.resume.posMs / pageRoot.resume.durMs) : 0.38
                            loading: pageRoot.loadingDetail; busy: pageRoot.resolvingEpisode || pageRoot.sniffingMedia
                            onEpisodeActivated: function(realIdx) { pageRoot.triggerPlayEpisode(realIdx, false, false) }
                        }
                    }
                }
            }
        }

        Item {
            id: topBar
            anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right; height: 56; z: 30

            Item {
                id: detailHeaderFrosted
                anchors.fill: parent
                opacity: pageScroll.contentY > 180 ? 1.0 : 0.0
                visible: opacity > 0.01
                Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }

                ShaderEffectSource {
                    id: detailHeaderSample
                    visible: false
                    live: detailHeaderFrosted.visible
                    smooth: true
                    sourceItem: pageScroll
                    textureSize: Qt.size(
                        Math.max(32, Math.round(topBar.width / 4)),
                        Math.max(16, Math.round(topBar.height / 4))
                    )
                    sourceRect: topBar.mapToItem(pageScroll, 0, 0, topBar.width, topBar.height)
                }
                MultiEffect {
                    anchors.fill: parent
                    source: detailHeaderSample
                    autoPaddingEnabled: false
                    blurEnabled: true
                    blurMax: Theme.glassStrongBlurPx
                    blur: 1
                }
                Rectangle {
                    anchors.fill: parent
                    color: pageRoot.useLightChrome ? "#99090A0E" : Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.90)
                    Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                }
                Rectangle {
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                    height: 1
                    color: Theme.line
                }
            }

            MouseArea { anchors.fill: parent; acceptedButtons: Qt.LeftButton; onPressed: if (Window.window) Window.window.startSystemMove(); onDoubleClicked: { var w = Window.window; if (w) { if (w.visibility === Window.Maximized) w.showNormal(); else w.showMaximized() } } }
            RowLayout {
                anchors.fill: parent; anchors.leftMargin: 32; anchors.rightMargin: 132; spacing: 12
                CinemaPillButton { variant: pageRoot.useLightChrome ? "frosted" : "glass"; buttonHeight: 36; fontSize: 13; iconName: "back"; iconSize: 14; backdropSource: pageRoot.useLightChrome ? heroBackdrop : pageScroll; text: pageRoot.fromSearch ? "返回搜索结果" : "返回"; onClicked: pageRoot.closePage() }
                Text {
                    Layout.fillWidth: true; visible: pageRoot.width >= 720
                    text: pageRoot.displayTitle + (pageRoot.displaySite.length > 0 ? ("  ·  " + pageRoot.displaySite) : "")
                    color: pageRoot.useLightChrome ? "#DBFFFFFF" : Theme.tx
                    font.pixelSize: 14; font.weight: Font.DemiBold; elide: Text.ElideRight
                    Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                }
                CinemaPillButton { visible: !pageRoot.fromSearch; variant: pageRoot.useLightChrome ? "frosted" : "glass"; buttonHeight: 36; fontSize: 13; iconName: "layers"; iconSize: 14; backdropSource: pageRoot.useLightChrome ? heroBackdrop : pageScroll; text: "全站比源"; onClicked: { var t = pageRoot.displayTitle, it = pageRoot.baseItem; pageRoot.closePage(); pageRoot.compareSourcesRequested(t, it) } }
                CinemaPillButton { visible: !pageRoot.siteUnplayable; variant: pageRoot.useLightChrome ? "frosted" : "glass"; buttonHeight: 36; fontSize: 13; iconName: "cast"; iconSize: 14; backdropSource: pageRoot.useLightChrome ? heroBackdrop : pageScroll; text: "投屏推送"; onClicked: pageRoot.castPopoverOpen = !pageRoot.castPopoverOpen }
            }
        }

        MouseArea {
            anchors.fill: parent
            z: 45
            visible: pageRoot.castPopoverOpen
            acceptedButtons: Qt.LeftButton | Qt.RightButton
            onClicked: pageRoot.castPopoverOpen = false
        }

        Item {
            visible: pageRoot.castPopoverOpen; anchors.top: parent.top; anchors.right: parent.right; anchors.topMargin: 60; anchors.rightMargin: 32; width: 284; height: castPopCol.implicitHeight + 20; z: 50
            GlassSurface { anchors.fill: parent; variant: "strong"; radius: 16; backdropSource: pageScroll }
            ColumnLayout {
                id: castPopCol; anchors.left: parent.left; anchors.right: parent.right; anchors.top: parent.top; anchors.margins: 10; spacing: 4
                Text { Layout.leftMargin: 8; Layout.bottomMargin: 4; text: "局域网流式推送设备"; color: Theme.tx3; font.pixelSize: 12; font.weight: Font.DemiBold }
                Repeater {
                    model: pageRoot.discoveredCastDevices
                    delegate: Button {
                        id: devBtn; required property var modelData; Layout.fillWidth: true; implicitHeight: 40; padding: 0; hoverEnabled: true; onClicked: pageRoot.requestCastCurrentEpisode()
                        HoverHandler { cursorShape: Qt.PointingHandCursor }
                        background: Rectangle { radius: 10; color: devBtn.hovered ? Theme.fill2 : "transparent" }
                        contentItem: RowLayout {
                            anchors.fill: parent; anchors.leftMargin: 8; anchors.rightMargin: 8; spacing: 8
                            IrisIcon { name: "cast"; size: 14; color: Theme.tx3 }
                            Text { Layout.fillWidth: true; text: String(devBtn.modelData.name || "DLNA 设备"); color: Theme.tx; font.pixelSize: 13; elide: Text.ElideRight }
                            Text { text: "推送"; color: Theme.accent; font.pixelSize: 12; font.weight: Font.DemiBold }
                        }
                    }
                }
                Button {
                    id: scanCastBtn; Layout.fillWidth: true; implicitHeight: 36; padding: 0; hoverEnabled: true; onClicked: pageRoot.requestCastCurrentEpisode()
                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                    background: Rectangle { radius: 10; color: scanCastBtn.hovered ? Theme.fill2 : Theme.fill }
                    contentItem: Text { anchors.centerIn: parent; text: pageRoot.discoveredCastDevices.length > 0 ? "扫描更多 / 解析投屏" : "扫描局域网 DLNA 设备"; color: Theme.accent; font.pixelSize: 13; font.weight: Font.DemiBold }
                }
            }
        }
    }
}
