import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: drawerRoot

    property bool opened: false
    property var currentItem: null
    property bool favorited: false
    property int selectedLineIndex: 0
    property int selectedEpisodeIndex: 0
    property bool reverseOrder: false
    property string statusHint: ""
    property bool loadingDetail: false
    property bool resolvingEpisode: false
    property var liveDetail: null
    property string pendingEpKey: ""
    property string pendingEpName: ""
    property string pendingLineKey: ""
    property bool autoFallbackTried: false
    property var lineProbeMap: ({})
    property bool userSelectedLine: false
    property bool sniffingMedia: false
    property string probeDetailTag: ""
    property var pendingSniffHeaders: []

    signal playEpisode(string title, string url, string episodeName, string userAgent, string referer, var watchMeta)
    signal castRequested()
    signal closed()

    readonly property var baseItem: currentItem || ({})
    readonly property string activeSiteKey: {
        if (!currentItem) return ""
        if (currentItem.siteKey) return String(currentItem.siteKey)
        if (currentItem.media_key && currentItem.media_key.site_key) return String(currentItem.media_key.site_key)
        return ""
    }
    readonly property string activeItemId: {
        if (!currentItem) return ""
        if (currentItem.itemId) return String(currentItem.itemId)
        if (currentItem.media_key && currentItem.media_key.item_id) return String(currentItem.media_key.item_id)
        return ""
    }
    readonly property string activeConfigId: {
        if (liveDetail && liveDetail.media_key && liveDetail.media_key.config_id) return String(liveDetail.media_key.config_id)
        if (currentItem && currentItem.configId) return String(currentItem.configId)
        if (currentItem && currentItem.media_key && currentItem.media_key.config_id) return String(currentItem.media_key.config_id)
        return "desktop-active-config"
    }

    readonly property string displayTitle: liveDetail && liveDetail.title ? String(liveDetail.title) : String(baseItem.title || "影片档案")
    readonly property string displayPoster: liveDetail && liveDetail.poster_url ? String(liveDetail.poster_url) : (baseItem.posterUrl ? String(baseItem.posterUrl) : "")
    readonly property string displayRemarks: liveDetail && liveDetail.remarks ? String(liveDetail.remarks) : String(baseItem.badge || "")
    readonly property string displayYear: liveDetail && liveDetail.year ? String(liveDetail.year) : String(baseItem.year || "")
    readonly property string displayArea: liveDetail && liveDetail.area ? String(liveDetail.area) : ""
    readonly property string displayDirector: liveDetail && liveDetail.director ? String(liveDetail.director) : ""
    readonly property string displayActors: liveDetail && liveDetail.actors ? String(liveDetail.actors) : ""
    readonly property string displaySynopsis: liveDetail && liveDetail.description ? String(liveDetail.description) : String(baseItem.synopsis || "暂无剧情简介。")
    readonly property string displaySite: activeSiteKey.length > 0 ? activeSiteKey : String(baseItem.site || "")

    readonly property var activeLines: (liveDetail !== null) ? (liveDetail.lines || liveDetail.play_lines || []) : []
    readonly property var currentLine: activeLines.length > 0 ? activeLines[Math.min(selectedLineIndex, activeLines.length - 1)] : null
    readonly property int episodeCount: (currentLine && currentLine.episodes) ? currentLine.episodes.length : 0

    visible: opened || slideTransform.x < 495

    function resetProbeAndSniff() {
        lineProbeMap = ({}); userSelectedLine = false; sniffingMedia = false
        probeDetailTag = ""; pendingSniffHeaders = []
        CoreBridge.cancelSniff()
    }

    function openForItem(item) {
        currentItem = item
        selectedLineIndex = 0; selectedEpisodeIndex = 0; reverseOrder = false
        statusHint = ""; liveDetail = null; resolvingEpisode = false; autoFallbackTried = false
        resetProbeAndSniff()
        opened = true
        drawerScroll.contentY = 0
        drawerScope.forceActiveFocus()
        syncFavoriteState()
        if (activeSiteKey.length > 0 && activeItemId.length > 0) {
            loadingDetail = true
            CoreBridge.loadSiteDetailAsync(activeSiteKey, activeItemId)
        } else {
            loadingDetail = false
        }
    }

    function closeDrawer() {
        resetProbeAndSniff()
        opened = false
        closed()
    }

    function syncFavoriteState() {
        var checkId = activeItemId.length > 0 ? activeItemId : String(baseItem.id || "")
        var checkSite = activeSiteKey.length > 0 ? activeSiteKey : String(baseItem.site || "")
        if (checkId.length === 0) {
            favorited = false
            return
        }
        var favs = CoreBridge.listFavorites(500)
        if (favs) {
            for (var i = 0; i < favs.length; ++i) {
                var mk = favs[i].media_key || {}
                if (String(mk.item_id || "") === checkId && String(mk.site_key || "") === checkSite) {
                    favorited = true
                    return
                }
            }
        }
        favorited = false
    }

    function episodeObjAt(displayIdx) {
        if (!currentLine || !currentLine.episodes || currentLine.episodes.length === 0) return null
        var realIdx = reverseOrder ? (currentLine.episodes.length - 1 - displayIdx) : displayIdx
        return currentLine.episodes[realIdx] || null
    }

    function episodeLabelAt(displayIdx) {
        var ep = episodeObjAt(displayIdx)
        return ep ? String(ep.name || ep.key || ("第 " + (displayIdx + 1) + " 集")) : ""
    }

    function isDirectLineOrEpisode(lineObj, epObj) {
        var tok = epObj ? String(epObj.token || "").toLowerCase() : ""
        var lname = lineObj ? String(lineObj.name || lineObj.key || "").toLowerCase() : ""
        return tok.indexOf(".m3u8") >= 0 || tok.indexOf(".mp4") >= 0 || tok.indexOf(".flv") >= 0 || lname.indexOf("m3u8") >= 0
    }

    function findDirectFallbackLine(excludeLineIdx, targetEpName, currentDisplayIdx) {
        var lines = activeLines || []
        for (var li = 0; li < lines.length; ++li) {
            if (li === excludeLineIdx) continue
            var ln = lines[li]
            var eps = ln.episodes || []
            if (eps.length === 0) continue
            var matchedRealIdx = -1
            if (targetEpName && targetEpName.length > 0) {
                for (var ei = 0; ei < eps.length; ++ei) {
                    if (String(eps[ei].name || "") === targetEpName) {
                        matchedRealIdx = ei
                        break
                    }
                }
            }
            if (matchedRealIdx < 0) {
                var curRealIdx = (currentLine && currentLine.episodes)
                    ? (reverseOrder ? (currentLine.episodes.length - 1 - currentDisplayIdx) : currentDisplayIdx)
                    : currentDisplayIdx
                if (curRealIdx >= 0 && curRealIdx < eps.length) {
                    matchedRealIdx = curRealIdx
                }
            }
            if (matchedRealIdx >= 0 && isDirectLineOrEpisode(ln, eps[matchedRealIdx])) {
                var targetDisplayIdx = reverseOrder ? (eps.length - 1 - matchedRealIdx) : matchedRealIdx
                return {
                    lineIndex: li,
                    lineName: String(ln.name || ln.key || ("线路 " + (li + 1))),
                    displayIndex: targetDisplayIdx
                }
            }
        }
        return null
    }

    function triggerPlayEpisode(epIndex, isFallback) {
        if (!currentLine || episodeCount === 0) return
        autoFallbackTried = Boolean(isFallback)
        selectedEpisodeIndex = epIndex
        var ep = episodeObjAt(epIndex)
        if (!ep) return
        var epName = episodeLabelAt(epIndex)
        if (activeSiteKey.length > 0 && activeItemId.length > 0) {
            resolvingEpisode = true
            pendingLineKey = String(currentLine.key || currentLine.name || "default")
            pendingEpKey = String(ep.key || ep.name || "ep-1")
            pendingEpName = String(ep.name || epName)
            statusHint = isFallback
                ? ("已自动切换直连线路，正在解析「" + pendingEpName + "」...")
                : ("正在解析「" + pendingEpName + "」播放地址...")
            CoreBridge.resolveEpisodeAsync(
                activeSiteKey, activeItemId, pendingLineKey,
                pendingEpKey, pendingEpName, String(ep.token || "")
            )
            return
        }
        var targetUrl = baseItem.url ? String(baseItem.url) : ""
        if (targetUrl.length > 0) {
            closeDrawer()
            playEpisode(displayTitle, targetUrl, epName, "", "", null)
        }
    }

    function mergeHeaders(primaryHeaders, secondaryHeaders) {
        var out = [], seen = {}
        var groups = [primaryHeaders || [], secondaryHeaders || []]
        for (var g = 0; g < groups.length; ++g) {
            for (var i = 0; i < groups[g].length; ++i) {
                var item = groups[g][i] || {}
                var hn = String(item.name || item.key || "").trim()
                var hv = String(item.value || "").trim()
                if (hn.length > 0 && hv.length > 0 && !seen[hn.toLowerCase()]) {
                    seen[hn.toLowerCase()] = true
                    out.push({ name: hn, value: hv })
                }
            }
        }
        return out
    }

    function launchResolvedMedia(playUrl, headers, startPos) {
        var ua = "", ref = "", hdrs = headers || []
        for (var i = 0; i < hdrs.length; ++i) {
            var hn = String(hdrs[i].name || hdrs[i].key || "").toLowerCase(), hv = String(hdrs[i].value || "")
            if (hn === "user-agent") ua = hv
            else if (hn === "referer") ref = hv
        }
        var realEpIndex = (currentLine && currentLine.episodes && reverseOrder)
            ? Math.max(0, currentLine.episodes.length - 1 - selectedEpisodeIndex) : selectedEpisodeIndex
        var watchMeta = {
            configId: activeConfigId, siteKey: activeSiteKey, itemId: activeItemId,
            title: displayTitle, posterUrl: displayPoster, lineKey: pendingLineKey,
            episodeKey: pendingEpKey, episodeName: pendingEpName, headers: hdrs,
            lines: activeLines, lineIndex: selectedLineIndex, episodeIndex: realEpIndex
        }
        CoreBridge.saveWatchHistory({
            configId: watchMeta.configId, siteKey: watchMeta.siteKey, itemId: watchMeta.itemId,
            title: watchMeta.title, posterUrl: watchMeta.posterUrl, lineKey: watchMeta.lineKey,
            episodeKey: watchMeta.episodeKey, episodeName: watchMeta.episodeName,
            position_ms: startPos || 0, duration_ms: 0
        })
        statusHint = ""
        var title = watchMeta.title, epName = watchMeta.episodeName
        closeDrawer()
        playEpisode(title, playUrl, epName, ua, ref, watchMeta)
    }

    Connections {
        target: CoreBridge
        function onSiteDetailLoaded(ok, detail, error) {
            if (!drawerRoot.opened) return
            drawerRoot.loadingDetail = false
            if (!ok) {
                drawerRoot.statusHint = "详情加载失败：" + (error || "未知错误")
                return
            }
            drawerRoot.liveDetail = detail
            drawerRoot.selectedLineIndex = 0
            drawerRoot.selectedEpisodeIndex = 0
            drawerRoot.lineProbeMap = ({})
            drawerRoot.userSelectedLine = false
            drawerRoot.statusHint = ""
            drawerRoot.syncFavoriteState()
            if (drawerRoot.activeLines && drawerRoot.activeLines.length > 0) {
                drawerRoot.probeDetailTag = drawerRoot.activeSiteKey + "::" + drawerRoot.activeItemId
                CoreBridge.probePlayLinesAsync(drawerRoot.activeLines, 6)
            } else {
                drawerRoot.probeDetailTag = ""
            }
        }
        function onPlayLinesProbed(ok, statuses, error) {
            if (!drawerRoot.opened || !ok || !statuses) return
            if (drawerRoot.probeDetailTag !== (drawerRoot.activeSiteKey + "::" + drawerRoot.activeItemId)) return
            var nextMap = {}
            for (var i = 0; i < statuses.length; ++i) {
                var st = statuses[i] || {}, lk = String(st.line_key || st.line_name || "")
                if (lk.length > 0) nextMap[lk] = st
            }
            drawerRoot.lineProbeMap = nextMap
            var curLine = drawerRoot.currentLine
            var curKey = curLine ? String(curLine.key || curLine.name || ("line_" + drawerRoot.selectedLineIndex)) : ""
            var curProbe = curKey.length > 0 ? nextMap[curKey] : null
            if (drawerRoot.userSelectedLine || !curProbe || String(curProbe.status || "") !== "failed") return
            var bestIdx = -1, bestRank = 99, bestLatency = 999999999, lines = drawerRoot.activeLines || []
            for (var li = 0; li < lines.length; ++li) {
                var ln = lines[li] || {}
                if (!ln.episodes || ln.episodes.length === 0) continue
                var p = nextMap[String(ln.key || ln.name || ("line_" + li))]
                if (!p) continue
                var pSt = String(p.status || ""), rank = pSt === "ok" ? 0 : (pSt === "slow" ? 1 : 99)
                if (rank >= 99) continue
                var lat = (p.latency_ms !== undefined && p.latency_ms !== null) ? Number(p.latency_ms) : 999999
                if (rank < bestRank || (rank === bestRank && lat < bestLatency)) {
                    bestRank = rank; bestLatency = lat; bestIdx = li
                }
            }
            if (bestIdx >= 0 && bestIdx !== drawerRoot.selectedLineIndex) {
                drawerRoot.selectedLineIndex = bestIdx; drawerRoot.selectedEpisodeIndex = 0
                drawerRoot.statusHint = "已自动优选可用线路「" + String(lines[bestIdx].name || lines[bestIdx].key || ("线路 " + (bestIdx + 1))) + "」"
            }
        }
        function onEpisodeResolved(ok, outcome, error) {
            if (!drawerRoot.opened) return
            drawerRoot.resolvingEpisode = false
            if (!ok) {
                drawerRoot.statusHint = "选集解析失败：" + (error || "未知错误")
                return
            }
            var kind = String(outcome.kind || "")
            if (kind === "direct") {
                var pr = outcome.play_request || {}
                var playUrl = String(pr.url || outcome.url || "")
                if (playUrl.length === 0) {
                    drawerRoot.statusHint = "选集解析未返回有效播放地址"
                    return
                }
                drawerRoot.launchResolvedMedia(playUrl, pr.headers || outcome.headers || [], Number(pr.start_position_ms || outcome.start_position_ms || 0))
            } else if (kind === "needs_parser") {
                var fallback = drawerRoot.autoFallbackTried
                    ? null
                    : drawerRoot.findDirectFallbackLine(drawerRoot.selectedLineIndex, drawerRoot.pendingEpName, drawerRoot.selectedEpisodeIndex)
                if (fallback !== null) {
                    drawerRoot.selectedLineIndex = fallback.lineIndex
                    drawerRoot.statusHint = "当前线路需网页解析，已自动切换直连线路「" + fallback.lineName + "」..."
                    drawerRoot.triggerPlayEpisode(fallback.displayIndex, true)
                } else {
                    var rawUrl = String(outcome.raw_url || "").trim()
                    var rawLower = rawUrl.toLowerCase()
                    if (rawLower.indexOf("http://") === 0 || rawLower.indexOf("https://") === 0) {
                        drawerRoot.sniffingMedia = true
                        drawerRoot.pendingSniffHeaders = outcome.headers || []
                        drawerRoot.statusHint = "正在后台极速嗅探真实播放地址..."
                        CoreBridge.sniffMediaUrlAsync(rawUrl, drawerRoot.pendingSniffHeaders, 10000)
                    } else {
                        drawerRoot.statusHint = "该资源需要解析器或嗅探：" + rawUrl
                    }
                }
            } else {
                drawerRoot.statusHint = "暂不支持直接播放：" + String(outcome.reason || "未知协议")
            }
        }
        function onMediaSniffed(ok, mediaUrl, sniffHeaders, formatHint, error) {
            if (!drawerRoot.opened || !drawerRoot.sniffingMedia) return
            drawerRoot.sniffingMedia = false
            var merged = drawerRoot.mergeHeaders(sniffHeaders, drawerRoot.pendingSniffHeaders)
            drawerRoot.pendingSniffHeaders = []
            if (ok && mediaUrl && String(mediaUrl).length > 0) {
                drawerRoot.launchResolvedMedia(String(mediaUrl), merged, 0)
            } else {
                drawerRoot.statusHint = "网页解析/嗅探未命中可用流：" + (error || "未知错误")
            }
        }
    }

    FocusScope {
        id: drawerScope
        anchors.fill: parent
        Keys.onEscapePressed: drawerRoot.closeDrawer()

        // Dimmed backdrop scrim (.dk-dossier-scrim) with wheel trap
        Rectangle {
            anchors.fill: parent
            color: Theme.darkMode ? "#75000000" : "#440B0B0E"
            opacity: drawerRoot.opened ? 1.0 : 0.0
            Behavior on opacity { NumberAnimation { duration: Theme.durMediumMs; easing.type: Easing.OutCubic } }

            MouseArea {
                anchors.fill: parent
                enabled: drawerRoot.opened
                onClicked: drawerRoot.closeDrawer()
                onWheel: function(wheel) { wheel.accepted = true }
            }
        }

        // Sliding 460px Cinema Atelier Dossier Card (.dk-dossier)
        Rectangle {
            id: dossierCard
            anchors.top: parent.top
            anchors.right: parent.right
            anchors.bottom: parent.bottom
            anchors.topMargin: 14
            anchors.rightMargin: 14
            anchors.bottomMargin: 14
            width: Math.min(460, Math.max(340, drawerRoot.width - 28))
            radius: 20
            color: Theme.bgElev
            border.width: 1
            border.color: Theme.line2
            clip: true

            transform: Translate {
                id: slideTransform
                x: drawerRoot.opened ? 0 : 500
                Behavior on x { NumberAnimation { duration: Theme.durMediumMs; easing.type: Easing.OutCubic } }
            }

            // Fallback wheel & click shield
            MouseArea {
                anchors.fill: parent
                onWheel: function(wheel) { wheel.accepted = true }
            }

            Flickable {
                id: drawerScroll
                anchors.fill: parent
                contentWidth: width
                contentHeight: dossierCol.implicitHeight + 32
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

                ColumnLayout {
                    id: dossierCol
                    width: drawerScroll.width
                    spacing: 0

                    // Top 220px Dissolve Hero Banner
                    Rectangle {
                        Layout.fillWidth: true
                        Layout.preferredHeight: 220
                        color: Theme.bgElev2
                        clip: true

                        Image {
                            anchors.fill: parent
                            visible: drawerRoot.displayPoster.length > 0
                            source: CoreBridge.posterImageUrl(drawerRoot.displayPoster)
                            fillMode: Image.PreserveAspectCrop
                            asynchronous: true
                            cache: true
                            smooth: true
                            mipmap: true
                        }

                        // Dissolve gradient into Theme.bgElev
                        Rectangle {
                            anchors.fill: parent
                            gradient: Gradient {
                                GradientStop { position: 0.0; color: Qt.rgba(Theme.bgElev.r, Theme.bgElev.g, Theme.bgElev.b, 0.12) }
                                GradientStop { position: 0.55; color: Qt.rgba(Theme.bgElev.r, Theme.bgElev.g, Theme.bgElev.b, 0.72) }
                                GradientStop { position: 1.0; color: Theme.bgElev }
                            }
                        }

                        // Top-right close pill
                        Rectangle {
                            anchors.top: parent.top
                            anchors.right: parent.right
                            anchors.margins: 14
                            width: 34
                            height: 34
                            radius: 10
                            color: closeArea.containsMouse ? Theme.bgElev2 : Theme.bgOverlay
                            border.width: 1
                            border.color: Theme.line2

                            IrisIcon {
                                anchors.centerIn: parent
                                name: "x"
                                size: 15
                                color: Theme.tx
                            }

                            MouseArea {
                                id: closeArea
                                anchors.fill: parent
                                hoverEnabled: true
                                cursorShape: Qt.PointingHandCursor
                                onClicked: drawerRoot.closeDrawer()
                            }
                        }

                        // Bottom title & metadata chips
                        ColumnLayout {
                            anchors.left: parent.left
                            anchors.right: parent.right
                            anchors.bottom: parent.bottom
                            anchors.leftMargin: 22
                            anchors.rightMargin: 22
                            anchors.bottomMargin: 14
                            spacing: 6

                            RowLayout {
                                spacing: 6
                                Rectangle {
                                    visible: drawerRoot.displayRemarks.length > 0
                                    implicitWidth: remTxt.implicitWidth + 12
                                    implicitHeight: 22
                                    radius: 5
                                    color: Theme.bgElev2
                                    Text { id: remTxt; anchors.centerIn: parent; text: drawerRoot.displayRemarks; color: Theme.tx; font.pixelSize: 11; font.weight: Font.DemiBold }
                                }
                                Rectangle {
                                    visible: drawerRoot.displayYear.length > 0
                                    implicitWidth: yrTxt.implicitWidth + 12
                                    implicitHeight: 22
                                    radius: 5
                                    color: Theme.bgElev2
                                    Text { id: yrTxt; anchors.centerIn: parent; text: drawerRoot.displayYear; color: Theme.tx2; font.pixelSize: 11 }
                                }
                                Text {
                                    visible: drawerRoot.displaySite.length > 0
                                    text: drawerRoot.displaySite + (drawerRoot.displayArea.length > 0 ? (" · " + drawerRoot.displayArea) : "")
                                    color: Theme.tx2
                                    font.pixelSize: 12
                                    elide: Text.ElideRight
                                    Layout.fillWidth: true
                                }
                            }

                            Text {
                                Layout.fillWidth: true
                                text: drawerRoot.displayTitle
                                color: Theme.tx
                                font.pixelSize: 24
                                font.weight: Font.DemiBold
                                elide: Text.ElideRight
                            }
                        }
                    }

                    // Body content
                    ColumnLayout {
                        Layout.fillWidth: true
                        Layout.leftMargin: 22
                        Layout.rightMargin: 22
                        Layout.topMargin: 14
                        spacing: 16

                        // Primary action bar
                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 8

                            Button {
                                Layout.fillWidth: true
                                enabled: !drawerRoot.resolvingEpisode && !drawerRoot.sniffingMedia && drawerRoot.episodeCount > 0
                                onClicked: drawerRoot.triggerPlayEpisode(drawerRoot.selectedEpisodeIndex)
                                contentItem: RowLayout {
                                    spacing: 8
                                    Item { Layout.fillWidth: true }
                                    IrisIcon { name: "play"; size: 14; color: Theme.priTx }
                                    Text {
                                        text: drawerRoot.sniffingMedia
                                            ? "后台嗅探播放流..."
                                            : (drawerRoot.resolvingEpisode
                                                ? "解析播放地址..."
                                                : (drawerRoot.episodeCount > 0
                                                    ? ("立即放映 · " + drawerRoot.episodeLabelAt(drawerRoot.selectedEpisodeIndex))
                                                    : (drawerRoot.loadingDetail ? "加载选集中..." : "暂无可播选集")))
                                        color: Theme.priTx
                                        font.pixelSize: 13
                                        font.weight: Font.DemiBold
                                        elide: Text.ElideRight
                                    }
                                    Item { Layout.fillWidth: true }
                                }
                                background: Rectangle {
                                    implicitHeight: 40
                                    radius: 11
                                    color: Theme.priBg
                                    opacity: parent.enabled ? (parent.hovered ? 0.92 : 1.0) : 0.45
                                }
                            }

                            Button {
                                visible: drawerRoot.activeItemId.length > 0
                                onClicked: {
                                    drawerRoot.favorited = CoreBridge.toggleFavorite({
                                        configId: drawerRoot.activeConfigId,
                                        siteKey: drawerRoot.activeSiteKey,
                                        itemId: drawerRoot.activeItemId,
                                        title: drawerRoot.displayTitle,
                                        posterUrl: drawerRoot.displayPoster,
                                        remarks: drawerRoot.displayRemarks
                                    })
                                    drawerRoot.statusHint = drawerRoot.favorited ? "已加入我的片单" : "已从片单移除"
                                }
                                contentItem: IrisIcon {
                                    anchors.centerIn: parent
                                    name: drawerRoot.favorited ? "check" : "plus"
                                    size: 16
                                    color: drawerRoot.favorited ? Theme.accent : Theme.tx
                                }
                                background: Rectangle {
                                    implicitWidth: 42
                                    implicitHeight: 40
                                    radius: 11
                                    color: drawerRoot.favorited ? Theme.accentSoft : (parent.hovered ? Theme.fill2 : Theme.bgElev2)
                                    border.width: 1
                                    border.color: drawerRoot.favorited ? Theme.accentLine : Theme.line2
                                }
                                ToolTip.visible: hovered
                                ToolTip.text: drawerRoot.favorited ? "移出我的片单" : "加入我的片单"
                            }

                            Button {
                                onClicked: {
                                    drawerRoot.closeDrawer()
                                    drawerRoot.castRequested()
                                }
                                contentItem: IrisIcon {
                                    anchors.centerIn: parent
                                    name: "cast"
                                    size: 15
                                    color: Theme.tx
                                }
                                background: Rectangle {
                                    implicitWidth: 42
                                    implicitHeight: 40
                                    radius: 11
                                    color: parent.hovered ? Theme.fill2 : Theme.bgElev2
                                    border.width: 1
                                    border.color: Theme.line2
                                }
                                ToolTip.visible: hovered
                                ToolTip.text: "多端互联与投屏"
                            }
                        }

                        // Status / Error hint
                        Rectangle {
                            visible: drawerRoot.statusHint.length > 0
                            Layout.fillWidth: true
                            implicitHeight: hintTxt.implicitHeight + 16
                            radius: 10
                            color: Theme.bgElev2
                            border.width: 1
                            border.color: Theme.line2
                            Text {
                                id: hintTxt
                                anchors.fill: parent
                                anchors.margins: 8
                                text: drawerRoot.statusHint
                                color: Theme.accent
                                font.pixelSize: 12
                                wrapMode: Text.WordWrap
                            }
                        }

                        // Director / Actors + Synopsis
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 6

                            Text {
                                visible: drawerRoot.displayDirector.length > 0
                                Layout.fillWidth: true
                                text: "导演：" + drawerRoot.displayDirector
                                color: Theme.tx3
                                font.pixelSize: 12
                                elide: Text.ElideRight
                            }
                            Text {
                                visible: drawerRoot.displayActors.length > 0
                                Layout.fillWidth: true
                                text: "主演：" + drawerRoot.displayActors
                                color: Theme.tx3
                                font.pixelSize: 12
                                elide: Text.ElideRight
                            }
                            Text {
                                Layout.fillWidth: true
                                text: drawerRoot.displaySynopsis
                                color: Theme.tx2
                                font.pixelSize: 13
                                lineHeight: 1.58
                                wrapMode: Text.WordWrap
                            }
                        }

                        // Play lines
                        ColumnLayout {
                            visible: drawerRoot.activeLines.length > 0
                            Layout.fillWidth: true
                            spacing: 8

                            Text {
                                text: "播放线路（" + drawerRoot.activeLines.length + "）"
                                color: Theme.tx
                                font.pixelSize: 13
                                font.weight: Font.DemiBold
                            }

                            Flow {
                                Layout.fillWidth: true
                                spacing: 6
                                Repeater {
                                    model: drawerRoot.activeLines
                                    delegate: Button {
                                        required property var modelData
                                        required property int index
                                        readonly property bool active: drawerRoot.selectedLineIndex === index
                                        readonly property string lineKey: String(modelData.key || modelData.name || ("line_" + index))
                                        readonly property var probeInfo: drawerRoot.lineProbeMap ? (drawerRoot.lineProbeMap[lineKey] || null) : null
                                        readonly property string probeStatus: probeInfo ? String(probeInfo.status || "") : ""
                                        readonly property int probeLatency: (probeInfo && probeInfo.latency_ms !== undefined && probeInfo.latency_ms !== null) ? Number(probeInfo.latency_ms) : 0
                                        onClicked: {
                                            drawerRoot.userSelectedLine = true
                                            drawerRoot.selectedLineIndex = index
                                            drawerRoot.selectedEpisodeIndex = 0
                                        }
                                        contentItem: RowLayout {
                                            spacing: 5
                                            Rectangle {
                                                width: 6; height: 6; radius: 3
                                                color: probeStatus === "ok" ? Theme.ok
                                                    : (probeStatus === "slow" ? Theme.warn
                                                    : (probeStatus === "failed" ? Theme.err : Theme.tx3))
                                            }
                                            Text {
                                                text: String(modelData.name || modelData.key || "线路")
                                                color: active ? Theme.priTx : Theme.tx2
                                                font.pixelSize: 12
                                                font.weight: active ? Font.DemiBold : Font.Normal
                                            }
                                            Text {
                                                visible: probeLatency > 0
                                                text: probeLatency + "ms"
                                                color: active ? Qt.rgba(Theme.priTx.r, Theme.priTx.g, Theme.priTx.b, 0.72) : Theme.tx3
                                                font.pixelSize: 10
                                            }
                                        }
                                        background: Rectangle {
                                            implicitHeight: 30
                                            implicitWidth: parent.contentItem.implicitWidth + 20
                                            radius: 8
                                            color: active ? Theme.priBg : (parent.hovered ? Theme.fill2 : Theme.bgElev2)
                                            border.width: active ? 0 : 1
                                            border.color: Theme.line
                                        }
                                    }
                                }
                            }
                        }

                        // Episodes 6-column grid
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 10

                            RowLayout {
                                Layout.fillWidth: true
                                Text {
                                    text: drawerRoot.loadingDetail
                                        ? "正在加载选集..."
                                        : ("选集（共 " + drawerRoot.episodeCount + " 集）")
                                    color: Theme.tx
                                    font.pixelSize: 13
                                    font.weight: Font.DemiBold
                                }
                                Item { Layout.fillWidth: true }
                                Button {
                                    visible: drawerRoot.episodeCount > 1
                                    onClicked: drawerRoot.reverseOrder = !drawerRoot.reverseOrder
                                    contentItem: Text {
                                        text: drawerRoot.reverseOrder ? "倒序" : "正序"
                                        color: Theme.tx2
                                        font.pixelSize: 11
                                        horizontalAlignment: Text.AlignHCenter
                                        verticalAlignment: Text.AlignVCenter
                                    }
                                    background: Rectangle {
                                        implicitWidth: 48
                                        implicitHeight: 24
                                        radius: 6
                                        color: parent.hovered ? Theme.fill2 : Theme.bgElev2
                                        border.color: Theme.line
                                    }
                                }
                            }

                            Rectangle {
                                visible: drawerRoot.episodeCount === 0
                                Layout.fillWidth: true
                                implicitHeight: 68
                                radius: 10
                                color: Theme.bgElev2
                                Text {
                                    anchors.centerIn: parent
                                    text: drawerRoot.loadingDetail ? "正在向站点请求线路与选集..." : "该站点暂未返回可用选集"
                                    color: Theme.tx3
                                    font.pixelSize: 12
                                }
                            }

                            GridLayout {
                                visible: drawerRoot.episodeCount > 0
                                Layout.fillWidth: true
                                columns: 6
                                columnSpacing: 7
                                rowSpacing: 7

                                Repeater {
                                    model: drawerRoot.episodeCount
                                    delegate: Button {
                                        required property int index
                                        readonly property bool active: drawerRoot.selectedEpisodeIndex === index
                                        Layout.fillWidth: true
                                        enabled: !drawerRoot.resolvingEpisode && !drawerRoot.sniffingMedia
                                        text: drawerRoot.episodeLabelAt(index)
                                        onClicked: drawerRoot.triggerPlayEpisode(index)
                                        contentItem: Text {
                                            text: parent.text
                                            color: active ? Theme.priTx : Theme.tx
                                            font.pixelSize: 12
                                            font.weight: active ? Font.DemiBold : Font.Normal
                                            horizontalAlignment: Text.AlignHCenter
                                            verticalAlignment: Text.AlignVCenter
                                            elide: Text.ElideRight
                                        }
                                        background: Rectangle {
                                            implicitHeight: 36
                                            radius: 9
                                            color: active ? Theme.priBg : (parent.hovered ? Theme.fill2 : Theme.bgElev2)
                                            border.width: active ? 0 : 1
                                            border.color: Theme.line
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
