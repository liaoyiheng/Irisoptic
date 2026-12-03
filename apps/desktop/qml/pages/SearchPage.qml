pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Desktop
import Irisoptic.Core 1.0
import "SearchRanking.js" as SearchRanking
import "../components/shared/SiteCapabilityUtils.js" as SiteCap

Item {
    id: searchPage

    signal openDetail(var item)
    signal playItem(var item)
    signal openSourceModal()
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property Item backdropSource: null
    property string queryText: ""
    property string activeQuery: ""
    property string selectedSiteFilter: ""
    property var historyTags: []
    property bool searching: false
    property string searchError: ""
    property bool hasSearched: false
    property var requestedSites: []
    property var liveSiteStatuses: []
    property var liveResults: []
    property bool demoCaptureMode: false

    readonly property var hostWindow: Window.window
    readonly property var tonePalette: Theme.darkMode
        ? ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]
        : ["#EAEEF5", "#E6ECF5", "#ECEFF4", "#E5EBF2", "#E8ECF3", "#E9EDF4"]
    property var dismissedHistoryMap: ({})
    property var sessionFailedSites: ({})
    property int nextArrivalSeq: 0
    readonly property bool hasSources: demoCaptureMode || (CoreBridge.activeSites || []).length > 0
    readonly property var searchableSites: Array.from(CoreBridge.activeSites || []).filter(function(site) {
        if (!site.enabled || !site.searchable) return false
        var key = String(site.key || "")
        if (key.length > 0 && sessionFailedSites && sessionFailedSites[key]) return false
        return SiteCap.parseSitePlayCapability(site) !== "none"
    }).sort(function(a, b) {
        return SiteCap.playCapabilityRank(SiteCap.parseSitePlayCapability(a))
            - SiteCap.playCapabilityRank(SiteCap.parseSitePlayCapability(b))
    })
    readonly property var displayedSites: demoCaptureMode
        ? SearchRanking.sortSiteQueue(liveSiteStatuses)
        : siteQueue(hasSearched ? requestedSites : searchableSites, liveSiteStatuses)
    readonly property var selectedSite: displayedSites.find(function(site) { return site.key === selectedSiteFilter })
    readonly property int resolvedCount: demoCaptureMode
        ? displayedSites.length
        : liveSiteStatuses.filter(function(site) { return !isPending(site) }).length
    readonly property real progress: demoCaptureMode
        ? 1.0
        : (displayedSites.length > 0 ? resolvedCount / displayedSites.length : 0)
    property real animatedProgress: (hasSearched || demoCaptureMode) ? progress : 0
    Behavior on animatedProgress {
        NumberAnimation {
            duration: Motion.reduced ? 0 : Theme.durProgressMs
            easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve
        }
    }
    readonly property bool awaitingResults: searching && (!selectedSite || isPending(selectedSite))
    readonly property int totalMatchedSourceCount: {
        if (demoCaptureMode) {
            var sum = 0
            for (var i = 0; i < displayedSites.length; ++i) sum += Number(displayedSites[i].count || 0)
            return sum
        }
        return liveResults.length
    }
    readonly property string statusText: {
        if (demoCaptureMode) return "已完成 " + displayedSites.length + " 个子站并发检索 · 聚合 " + liveResults.length + " 个结果"
        if (searchError) return "检索未完成"
        if (searching) return "并发请求子站中（" + resolvedCount + " / " + displayedSites.length + "） · 已返回 " + liveResults.length + " 个结果"
        if (hasSearched) return "已完成 " + resolvedCount + " 个子站并发检索 · 聚合 " + liveResults.length + " 个结果"
        return "已启用 " + searchableSites.length + " 个可检索子站"
    }
    readonly property string statusHintText: "按标题匹配度与到达先后排序 · 点击封面直接进入详情与选集"
    readonly property string emptyTitle: {
        if (!hasSources) return "尚未导入配置站点"
        if (searchError) return searchError
        if (awaitingResults) return "正在并发拉取各子站搜索结果"
        if (!hasSearched) return "输入片名或关键词，开始跨站搜索"
        if (selectedSite && selectedSite.status !== "results") return siteCaption(selectedSite)
        if (displayedSites.length === 0) return "没有已启用的可检索子站"
        if (displayedSites.every(function(site) { return site.status === "failed" })) {
            var sampleError = ""
            for (var si = 0; si < displayedSites.length; ++si) {
                var errStr = displayedSites[si].error ? String(displayedSites[si].error).trim() : ""
                if (errStr.length > 0) {
                    sampleError = errStr.split("\n")[0]
                    if (sampleError.indexOf("UNSUPPORTED_NATIVE_LIB") >= 0 || sampleError.indexOf("Android ARM") >= 0 || sampleError.indexOf(".so") >= 0) {
                        sampleError = "需 Android .so 壳"
                    } else if (sampleError.length > 24) {
                        sampleError = sampleError.substring(0, 24) + "..."
                    }
                    break
                }
            }
            return sampleError.length > 0 ? ("所有子站请求失败（原因：" + sampleError + "）") : "所有子站请求失败，请重新并发检索"
        }
        return "未在已启用子站中检索到「" + activeQuery + "」"
    }

    ListModel { id: filteredModel }
    ListModel { id: queueModel }

    onDisplayedSitesChanged: syncQueue()
    onLiveResultsChanged: syncQueue()
    onSearchingChanged: syncQueue()
    onHasSearchedChanged: syncQueue()
    onSelectedSiteFilterChanged: {
        rebuildFilteredModel(false)
        searchGrid.positionViewAtBeginning()
        ambientHoverChanged("")
        queuePane.syncSelectedRow()
    }
    Component.onCompleted: { refreshHistory(); syncQueue() }
    onVisibleChanged: {
        if (visible) refreshHistory()
        else ambientHoverChanged("")
    }

    function syncQueue() {
        var totalCount = demoCaptureMode ? totalMatchedSourceCount : liveResults.length
        var rows = [{ key: "", name: "全部子站聚合", status: "", count: totalCount, elapsedMs: -1, error: "", elapsed: "" }].concat(displayedSites)
        for (var i = 0; i < rows.length; ++i) {
            var row = rows[i]
            var entry = {
                siteKey: String(row.key || ""), name: String(row.name || ""),
                status: String(row.status || ""), count: Number(row.count || 0),
                elapsed: String(row.elapsed || ""),
                elapsedMs: (typeof row.elapsedMs === "number") ? row.elapsedMs : -1,
                error: String(row.error || ""),
                caption: row.key ? siteCaption(row) : ""
            }
            if (i >= queueModel.count) queueModel.append(entry)
            else queueModel.set(i, entry)
        }
        if (queueModel.count > rows.length) queueModel.remove(rows.length, queueModel.count - rows.length)
        queuePane.syncSelectedRow()
        Qt.callLater(queuePane.syncSelectedRow)
    }

    function loadDismissedHistory() {
        try {
            var raw = String(CoreBridge.getSetting("desktop_search_history_dismissed", "{}") || "{}")
            var parsed = JSON.parse(raw)
            if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
                dismissedHistoryMap = parsed
                return
            }
        } catch (e) {
            console.debug("[SearchPage] ignored malformed dismissed search history:", e)
        }
        dismissedHistoryMap = ({})
    }

    function saveDismissedHistory(nextMap) {
        dismissedHistoryMap = nextMap || ({})
        try {
            CoreBridge.setSetting("desktop_search_history_dismissed", JSON.stringify(dismissedHistoryMap))
        } catch (e) {
            console.debug("[SearchPage] failed to persist dismissed search history:", e)
        }
    }

    function refreshHistory() {
        if (Object.keys(dismissedHistoryMap || ({})).length === 0) loadDismissedHistory()
        var dismissed = dismissedHistoryMap || ({})
        var raw = Array.from(CoreBridge.listSearchHistory(12) || [])
        historyTags = raw.map(function(value) { return String(value || "").trim() })
            .filter(function(tag) { return tag.length > 0 && !dismissed[tag] })
    }

    function removeHistoryTag(tag) {
        var key = String(tag || "").trim()
        if (key.length === 0) return
        var next = Object.assign({}, dismissedHistoryMap || ({}))
        next[key] = true
        saveDismissedHistory(next)
        var remaining = historyTags.filter(function(item) { return item !== key })
        historyTags = remaining
        if (remaining.length === 0) {
            CoreBridge.clearSearchHistory()
            saveDismissedHistory({})
        }
    }

    function clearHistory() {
        CoreBridge.clearSearchHistory()
        saveDismissedHistory({})
        refreshHistory()
    }

    function siteQueue(sites, statuses) {
        var byKey = new Map(statuses.map(function(site) { return [site.key, site] }))
        var rows = sites.map(function(site) {
            var key = String(site.key || "")
            var row = byKey.get(key)
            byKey.delete(key)
            return row || {
                key: key, name: String(site.name || key || "未命名站点"),
                status: "pending", count: 0, elapsedMs: -1,
                arrivalSeq: SearchRanking.UNSET_SEQ, hasRelevantMatch: false
            }
        })
        return SearchRanking.sortSiteQueue(rows.concat(Array.from(byKey.values())))
    }

    function isPending(site) { return site.status === "pending" || site.status === "searching" }

    function siteCaption(site) {
        var label = ""
        var rawErr = site.error ? String(site.error).trim() : ""
        switch (site.status) {
        case "results": return site.elapsed ? "响应 " + site.elapsed : "已响应"
        case "empty": label = "无匹配"; break
        case "failed":
            if (rawErr.length > 0) {
                var shortErr = rawErr.split("\n")[0]
                if (shortErr.indexOf("UNSUPPORTED_NATIVE_LIB") >= 0 || shortErr.indexOf("Android ARM") >= 0 || shortErr.indexOf(".so") >= 0) {
                    return "需 Android .so 壳"
                }
                if (shortErr.length > 24) shortErr = shortErr.substring(0, 24) + "..."
                return shortErr
            }
            label = "请求失败"; break
        case "cancelled": label = "已取消"; break
        default: label = searching ? "并发请求中" : (hasSearched ? "未返回" : "等待检索")
        }
        return site.elapsed ? label + " · " + site.elapsed : label
    }

    function elapsedLabel(entry) {
        var ms = entry.elapsed_ms
        return typeof ms === "number" && isFinite(ms) && ms >= 0 ? (ms + " ms") : ""
    }

    function markSessionFailedSite(siteKey) {
        var key = String(siteKey || "").trim()
        if (key.length === 0 || (sessionFailedSites && sessionFailedSites[key])) return
        var next = Object.assign({}, sessionFailedSites || ({}))
        next[key] = true
        sessionFailedSites = next
    }

    function sortSearchResults(items) {
        return SearchRanking.sortSearchResults(items, searchPage.activeQuery)
    }

    function rebuildFilteredModel(animateNew) {
        if (!animateNew) filteredModel.clear()
        var desired = sortSearchResults(liveResults.filter(function(item) {
            if (!selectedSiteFilter && item.playCapability === "none") return false
            return !selectedSiteFilter || item.siteKey === selectedSiteFilter
        }))
        var keyOf = function(item) { return JSON.stringify([item.siteKey, item.itemId]) }
        var keys = new Set(desired.map(keyOf))
        for (var i = filteredModel.count - 1; i >= 0; --i) {
            if (!keys.has(keyOf(filteredModel.get(i)))) filteredModel.remove(i)
        }
        for (var j = 0; j < desired.length; ++j) {
            var item = desired[j]
            var key = keyOf(item)
            if (j < filteredModel.count && keyOf(filteredModel.get(j)) === key) {
                filteredModel.set(j, item); continue
            }
            var existing = j + 1
            while (existing < filteredModel.count && keyOf(filteredModel.get(existing)) !== key) ++existing
            if (existing < filteredModel.count) {
                filteredModel.move(existing, j, 1); filteredModel.set(j, item)
            } else {
                filteredModel.insert(j, Object.assign({ animateArrival: animateNew }, item))
            }
        }
        if (filteredModel.count > desired.length) filteredModel.remove(desired.length, filteredModel.count - desired.length)
    }

    function buildSiteMatches(m) {
        var targetTitle = String(m.title || "").trim().toLowerCase()
        var matches = [], seenSites = {}
        var clickedSite = String(m.siteKey || "")
        if (clickedSite.length > 0) {
            seenSites[clickedSite] = true
            matches.push({
                id: m.itemId, itemId: m.itemId, siteKey: clickedSite, configId: m.configId,
                title: m.title, site: m.site, year: m.year, badge: m.badge, remarks: m.remarks,
                posterUrl: m.posterUrl, synopsis: m.synopsis, elapsed: m.elapsed, elapsedMs: m.elapsedMs
            })
        }
        for (var i = 0; i < liveResults.length; ++i) {
            var r = liveResults[i] || {}
            var rSite = String(r.siteKey || "")
            if (rSite.length === 0 || seenSites[rSite]) continue
            if (String(r.title || "").trim().toLowerCase() !== targetTitle) continue
            seenSites[rSite] = true
            matches.push({
                id: r.itemId, itemId: r.itemId, siteKey: rSite, configId: r.configId,
                title: r.title, site: r.site, year: r.year, badge: r.badge, remarks: r.remarks,
                posterUrl: r.posterUrl, synopsis: r.synopsis, elapsed: r.elapsed, elapsedMs: r.elapsedMs
            })
        }
        return matches
    }

    function toPlainItem(m) {
        return {
            id: m.itemId, itemId: m.itemId, siteKey: m.siteKey, configId: m.configId,
            title: m.title, subtitle: m.subtitle, site: m.site, year: m.year, badge: m.badge,
            remarks: m.remarks, posterUrl: m.posterUrl, synopsis: m.synopsis, posterTone: m.posterTone,
            url: m.url, elapsedMs: m.elapsedMs, fromSearch: true, siteMatches: buildSiteMatches(m)
        }
    }

    function mapSiteStatus(entry, arrivalSeq) {
        var site = entry.site || {}
        var key = String(site.key || "")
        var items = entry.items || []
        var playCap = SiteCap.parseSitePlayCapability(site) || SiteCap.resolveSitePlayCapability(CoreBridge.activeSites, key)
        var seq = (typeof arrivalSeq === "number" && isFinite(arrivalSeq) && arrivalSeq >= 0)
            ? arrivalSeq : SearchRanking.UNSET_SEQ
        return {
            key: key, name: String(site.name || key || "未命名站点"),
            status: String(entry.status || "empty"), count: items.length,
            elapsed: elapsedLabel(entry),
            elapsedMs: typeof entry.elapsed_ms === "number" && isFinite(entry.elapsed_ms) ? entry.elapsed_ms : -1,
            error: String(entry.error || ""),
            playCapability: playCap,
            arrivalSeq: seq,
            hasRelevantMatch: SearchRanking.hasRelevantItem(items, activeQuery)
        }
    }

    function parseEpisodeBadge(remarks) {
        var m = String(remarks || "").match(/(\d+)\s*集/)
        return m ? (m[1] + " 集") : ""
    }

    function mapSiteItems(entry, site, offset) {
        if (site.status !== "results" || site.playCapability === "none") return []
        var seq = SearchRanking.validArrivalSeq(site)
        return Array.from(entry.items || []).map(function(result, index) {
            var key = result.media_key || {}
            var remarks = String(result.remarks || ""), year = String(result.year || "")
            var metaParts = []
            if (remarks.length > 0) metaParts.push(remarks)
            if (year.length > 0) metaParts.push(year)
            var itemSiteKey = String(key.site_key || site.key)
            return {
                itemId: String(key.item_id || ""), siteKey: itemSiteKey,
                configId: String(key.config_id || "desktop-active-config"),
                title: String(result.title || "未命名影片"), subtitle: metaParts.join(" · "),
                site: site.name, year: year, badge: remarks || site.name, remarks: remarks,
                episodeBadge: parseEpisodeBadge(remarks), elapsed: site.elapsed, elapsedMs: site.elapsedMs,
                posterUrl: String(result.poster_url || ""),
                synopsis: "来自站点「" + site.name + "」实时检索结果，支持多站画质延迟对比与行内选集。",
                posterTone: tonePalette[(offset + index) % tonePalette.length], url: "",
                playCapability: String(site.playCapability || SiteCap.resolveSitePlayCapability(CoreBridge.activeSites, itemSiteKey) || ""),
                arrivalSeq: seq, itemIndex: index
            }
        })
    }

    function submitSearch(q) {
        var trimmed = String(q || "").trim()
        demoCaptureMode = false; nextArrivalSeq = 0
        queryText = trimmed; activeQuery = trimmed; hasSearched = trimmed.length > 0
        requestedSites = hasSearched ? searchableSites : []
        liveSiteStatuses = []; liveResults = []; selectedSiteFilter = ""; filteredModel.clear()
        searchGrid.positionViewAtBeginning(); ambientHoverChanged("")
        searchError = hasSearched && !hasSources ? "尚未导入配置仓站点，请先导入配置。" : ""
        searching = hasSearched && hasSources
        if (!searching) return
        if (dismissedHistoryMap && dismissedHistoryMap[trimmed]) {
            var nextDismissed = Object.assign({}, dismissedHistoryMap)
            delete nextDismissed[trimmed]
            saveDismissedHistory(nextDismissed)
        }
        CoreBridge.searchActiveSitesAsync(trimmed); refreshHistory()
    }

    function loadCaptureDemo(mode) {
        demoCaptureMode = true; nextArrivalSeq = 0
        searching = false; hasSearched = true; searchError = ""; selectedSiteFilter = ""
        queryText = "漫长的季节"; activeQuery = "漫长的季节"; requestedSites = []
        liveSiteStatuses = [
            { key: "demo_nas", name: "家庭 NAS · Emby", status: "results", count: 1, elapsed: "6 ms", elapsedMs: 6, error: "", arrivalSeq: 1, hasRelevantMatch: true },
            { key: "demo_wo", name: "玩偶 4K", status: "results", count: 2, elapsed: "24 ms", elapsedMs: 24, error: "", arrivalSeq: 2, hasRelevantMatch: true },
            { key: "demo_muou", name: "木偶云盘", status: "results", count: 2, elapsed: "38 ms", elapsedMs: 38, error: "", arrivalSeq: 3, hasRelevantMatch: true },
            { key: "demo_dd", name: "低端影视", status: "results", count: 2, elapsed: "48 ms", elapsedMs: 48, error: "", arrivalSeq: 4, hasRelevantMatch: true },
            { key: "demo_bg", name: "番剧聚合", status: "empty", count: 0, elapsed: "64 ms", elapsedMs: 64, error: "", arrivalSeq: 5, hasRelevantMatch: false },
            { key: "demo_xg", name: "星光原盘", status: "results", count: 1, elapsed: "112 ms", elapsedMs: 112, error: "", arrivalSeq: 6, hasRelevantMatch: true }
        ]
        var demoSeqMap = { demo_nas: 1, demo_wo: 2, demo_muou: 3, demo_dd: 4, demo_bg: 5, demo_xg: 6 }
        var darkArt = "qrc:/icons/optic_bg_dark.webp", lightArt = "qrc:/icons/optic_bg_light.webp"
        var demoSpecs = [
            { id: "demo_1", siteKey: "demo_nas", site: "家庭 NAS · Emby", title: "漫长的季节", remarks: "2160P 蓝光原盘 · 共 12 集", year: "2023", ep: "12 集", elapsed: "6 ms", ms: 6, art: darkArt },
            { id: "demo_2", siteKey: "demo_wo", site: "玩偶 4K", title: "漫长的季节", remarks: "2160P HDR10 · 共 12 集", year: "2023", ep: "12 集", elapsed: "24 ms", ms: 24, art: lightArt },
            { id: "demo_3", siteKey: "demo_muou", site: "木偶云盘", title: "漫长的季节", remarks: "2160P Dolby Vision · 共 12 集", year: "2023", ep: "12 集", elapsed: "38 ms", ms: 38, art: darkArt },
            { id: "demo_4", siteKey: "demo_dd", site: "低端影视", title: "漫长的季节", remarks: "1080P 高码 · 共 12 集", year: "2023", ep: "12 集", elapsed: "48 ms", ms: 48, art: lightArt },
            { id: "demo_5", siteKey: "demo_xg", site: "星光原盘", title: "漫长的季节", remarks: "2160P 4K · 共 12 集", year: "2023", ep: "12 集", elapsed: "112 ms", ms: 112, art: darkArt },
            { id: "demo_6", siteKey: "demo_wo", site: "玩偶 4K", title: "漫长的季节 · 幕后特辑", remarks: "1080P 特辑 · 共 3 集", year: "2023", ep: "3 集", elapsed: "24 ms", ms: 24, art: lightArt },
            { id: "demo_7", siteKey: "demo_muou", site: "木偶云盘", title: "漫长的季节 · 导演剪辑版", remarks: "2160P HDR10 · 共 12 集", year: "2023", ep: "12 集", elapsed: "38 ms", ms: 38, art: darkArt },
            { id: "demo_8", siteKey: "demo_dd", site: "低端影视", title: "桦林秋日往事", remarks: "1080P 纪录片 · 共 1 集", year: "2023", ep: "1 集", elapsed: "48 ms", ms: 48, art: lightArt }
        ]
        liveResults = sortSearchResults(demoSpecs.map(function(d, idx) {
            return {
                itemId: d.id, siteKey: d.siteKey, configId: "capture-demo",
                title: d.title, subtitle: d.remarks + " · " + d.year,
                site: d.site, year: d.year, badge: d.remarks, remarks: d.remarks,
                episodeBadge: d.ep, elapsed: d.elapsed, elapsedMs: d.ms, posterUrl: d.art,
                synopsis: "出租车司机王响在北方工业小城桦林与妹夫龚彪联手追查套牌车，一段尘封十八年的秋日往事再度浮出水面。",
                posterTone: tonePalette[idx % tonePalette.length], url: "",
                playCapability: "m3u8", arrivalSeq: demoSeqMap[d.siteKey] || (idx + 1), itemIndex: idx
            }
        }))
        syncQueue(); rebuildFilteredModel(false); searchGrid.positionViewAtBeginning(); ambientHoverChanged("")
    }

    Connections {
        target: CoreBridge
        function onSearchSiteUpdated(siteEntry) {
            if (!siteEntry || !searchPage.searching || searchPage.demoCaptureMode) return
            var rawSiteKey = String((siteEntry.site && siteEntry.site.key) || "")
            var statuses = searchPage.liveSiteStatuses.slice()
            var index = statuses.findIndex(function(row) { return row.key === rawSiteKey })
            var previous = index >= 0 ? statuses[index] : null
            var prevSeq = SearchRanking.validArrivalSeq(previous)
            var arrivalSeq = prevSeq < SearchRanking.UNSET_SEQ ? prevSeq : (++searchPage.nextArrivalSeq)
            var site = searchPage.mapSiteStatus(siteEntry, arrivalSeq)
            if (site.playCapability === "none") return
            if (site.status === "failed") searchPage.markSessionFailedSite(site.key)
            if (index < 0) statuses.push(site)
            else statuses[index] = site
            searchPage.liveSiteStatuses = statuses

            var results = searchPage.liveResults
            var next = searchPage.mapSiteItems(siteEntry, site, results.length)
            searchPage.liveResults = searchPage.sortSearchResults((!previous || searchPage.isPending(previous))
                ? results.concat(next)
                : results.filter(function(item) { return item.siteKey !== site.key }).concat(next))
            searchPage.rebuildFilteredModel(true)
        }
        function onSearchCompleted(ok, siteResults, error) {
            if (!searchPage.searching || searchPage.demoCaptureMode) return
            searchPage.searching = false; searchPage.refreshHistory()
            if (!ok) { searchPage.searchError = error || "全站搜索失败"; return }
            var prevSeqByKey = {}
            for (var p = 0; p < searchPage.liveSiteStatuses.length; ++p) {
                var prevRow = searchPage.liveSiteStatuses[p]
                var pSeq = SearchRanking.validArrivalSeq(prevRow)
                if (prevRow && prevRow.key && pSeq < SearchRanking.UNSET_SEQ) prevSeqByKey[prevRow.key] = pSeq
            }
            var statuses = [], results = []
            for (var entry of siteResults || []) {
                var entryKey = String((entry && entry.site && entry.site.key) || "")
                var seq = prevSeqByKey[entryKey] !== undefined ? prevSeqByKey[entryKey] : (++searchPage.nextArrivalSeq)
                var site = searchPage.mapSiteStatus(entry, seq)
                if (site.playCapability === "none") continue
                if (site.status === "failed") searchPage.markSessionFailedSite(site.key)
                statuses.push(site)
                results = results.concat(searchPage.mapSiteItems(entry, site, results.length))
            }
            searchPage.liveSiteStatuses = statuses
            searchPage.liveResults = searchPage.sortSearchResults(results)
            searchPage.rebuildFilteredModel(true)
        }
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        SearchHeaderBar {
            backdropSource: searchPage.backdropSource
            hostWindow: searchPage.hostWindow
            queryText: searchPage.queryText
            activeQuery: searchPage.activeQuery
            hasSearched: searchPage.hasSearched
            searching: searchPage.searching
            searchError: searchPage.searchError
            demoCaptureMode: searchPage.demoCaptureMode
            statusText: searchPage.statusText
            statusHintText: searchPage.statusHintText
            animatedProgress: searchPage.animatedProgress
            progress: searchPage.progress
            historyTags: searchPage.historyTags
            showStatusHint: searchPage.width >= 820
            onBackRequested: { if (searchPage.hostWindow) searchPage.hostWindow.goBack() }
            onQueryEdited: function(text) { searchPage.queryText = text }
            onSubmitRequested: function(query) { searchPage.submitSearch(query) }
            onClearRequested: searchPage.submitSearch("")
            onHistorySelected: function(tag) { searchPage.submitSearch(tag) }
            onHistoryRemoved: function(tag) { searchPage.removeHistoryTag(tag) }
            onClearHistoryRequested: searchPage.clearHistory()
        }

        Rectangle { Layout.fillWidth: true; implicitHeight: 1; color: Theme.line }

        RowLayout {
            Layout.fillWidth: true; Layout.fillHeight: true; Layout.topMargin: 16; spacing: 28

            SearchSiteQueuePane {
                id: queuePane
                queueModel: queueModel
                selectedSiteFilter: searchPage.selectedSiteFilter
                searching: searchPage.searching
                onSiteFilterSelected: function(siteKey) { searchPage.selectedSiteFilter = siteKey }
            }

            Item {
                Layout.fillWidth: true; Layout.fillHeight: true; Layout.minimumWidth: 0; Layout.preferredWidth: 600

                Text {
                    id: gridErrorBanner
                    anchors { left: parent.left; right: parent.right; top: parent.top }
                    visible: searchPage.searchError.length > 0 && filteredModel.count > 0
                    text: searchPage.searchError; color: Theme.warn; wrapMode: Text.Wrap; font.pixelSize: Theme.fontCaption
                }

                GridView {
                    id: searchGrid
                    anchors {
                        left: parent.left; right: parent.right
                        top: gridErrorBanner.visible ? gridErrorBanner.bottom : parent.top
                        topMargin: gridErrorBanner.visible ? 10 : 0; bottom: parent.bottom
                    }
                    visible: filteredModel.count > 0; clip: true; cacheBuffer: 360; bottomMargin: 48
                    boundsBehavior: Flickable.StopAtBounds; ScrollBar.vertical: CatalogScrollBar {}
                    readonly property real gap: 20
                    readonly property int columns: Math.max(2, Math.min(4, Math.floor((width + gap) / 215)))
                    cellWidth: Math.max(1, Math.floor(width / columns))
                    cellHeight: Math.round(Math.max(110, cellWidth - gap) * 1.5) + 64
                    model: filteredModel

                    delegate: Item {
                        id: gridCell
                        required property var model
                        required property int index
                        width: searchGrid.cellWidth; height: searchGrid.cellHeight

                        MediaPosterCard {
                            readonly property string rawRemarks: String(gridCell.model.remarks || "")
                            width: Math.max(110, gridCell.width - searchGrid.gap)
                            cornerRadius: 12; showTopBadge: false; showBottomMeta: true
                            posterSource: gridCell.model.posterUrl ? CoreBridge.posterImageUrl(gridCell.model.posterUrl) : ""
                            title: gridCell.model.title
                            subtitle: gridCell.model.year ? (gridCell.model.site + " · " + gridCell.model.year) : gridCell.model.site
                            siteName: gridCell.model.site; latencyMs: gridCell.model.elapsedMs
                            badgeText: rawRemarks
                            secondaryBadgeText: /\d+\s*集/.test(rawRemarks) ? "" : (gridCell.model.episodeBadge || "")
                            placeholderColor: searchPage.tonePalette[gridCell.index % searchPage.tonePalette.length]
                            onHoveredChanged: function(h) { searchPage.ambientHoverChanged(h ? gridCell.model.posterUrl : "") }
                            onClicked: searchPage.openDetail(searchPage.toPlainItem(gridCell.model))
                            onContextMenuRequested: function(gx, gy) {
                                searchPage.contextMenuRequested(searchPage.toPlainItem(gridCell.model), gx, gy)
                            }
                        }
                    }
                }

                Item {
                    visible: filteredModel.count === 0 && searchPage.awaitingResults
                    anchors.fill: parent
                    clip: true

                    Item {
                        id: skelPulse
                        visible: false
                        property real pulseOpacity: 0.85
                        SequentialAnimation {
                            running: filteredModel.count === 0 && searchPage.awaitingResults && !Motion.reduced
                            loops: Animation.Infinite
                            NumberAnimation { target: skelPulse; property: "pulseOpacity"; from: 0.85; to: 0.45; duration: 750; easing.type: Easing.InOutQuad }
                            NumberAnimation { target: skelPulse; property: "pulseOpacity"; from: 0.45; to: 0.85; duration: 750; easing.type: Easing.InOutQuad }
                        }
                    }

                    ColumnLayout {
                        anchors { left: parent.left; right: parent.right; top: parent.top }
                        spacing: 14

                        RowLayout {
                            spacing: 8
                            SearchSpinner { Layout.preferredWidth: 14; Layout.preferredHeight: 14 }
                            Text { text: "正在并发拉取各子站结果，最快响应的封面将优先呈现…"; color: Theme.tx2; font.pixelSize: Theme.fontCaption }
                        }

                        Grid {
                            Layout.fillWidth: true
                            columns: searchGrid.columns
                            columnSpacing: searchGrid.gap
                            rowSpacing: 20

                            Repeater {
                                model: searchGrid.columns * 2
                                delegate: Column {
                                    width: Math.max(110, searchGrid.cellWidth - searchGrid.gap)
                                    spacing: 8
                                    Rectangle {
                                        width: parent.width; height: Math.round(width * 1.5); radius: 12
                                        color: Theme.surfaceWell; border.width: 1; border.color: Theme.line
                                        opacity: skelPulse.pulseOpacity
                                    }
                                    Rectangle { width: Math.round(parent.width * 0.72); height: 13; radius: 4; color: Theme.fill2; opacity: skelPulse.pulseOpacity }
                                    Rectangle { width: Math.round(parent.width * 0.48); height: 11; radius: 4; color: Theme.fill; opacity: skelPulse.pulseOpacity }
                                }
                            }
                        }
                    }
                }

                ColumnLayout {
                    visible: filteredModel.count === 0 && !searchPage.awaitingResults; width: parent.width
                    y: Math.min(90, Math.max(0, (parent.height - height) / 2)); spacing: 10
                    Text {
                        Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.Wrap
                        text: searchPage.emptyTitle; color: searchPage.searchError ? Theme.warn : Theme.tx
                        font.pixelSize: Theme.fontBody; font.weight: Font.Medium
                    }
                    Text {
                        Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.Wrap
                        text: searchPage.selectedSite && searchPage.selectedSite.error ? searchPage.selectedSite.error : ""
                        visible: text.length > 0; color: Theme.tx3; font.pixelSize: Theme.fontCaption
                    }
                    CinemaPillButton {
                        Layout.alignment: Qt.AlignHCenter; variant: "primary"; buttonHeight: 36
                        visible: !searchPage.hasSources || (searchPage.hasSearched && !!searchPage.selectedSiteFilter)
                        text: !searchPage.hasSources ? "导入配置源" : "查看全部子站结果"
                        onClicked: { if (!searchPage.hasSources) searchPage.openSourceModal(); else searchPage.selectedSiteFilter = "" }
                    }
                }
            }
        }
    }
}
