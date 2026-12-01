import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: detailPage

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

    signal backRequested()
    signal playEpisode(string title, string url, string episodeName, string userAgent, string referer)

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

    readonly property string displayTitle: liveDetail && liveDetail.title ? String(liveDetail.title) : String(baseItem.title || "未选择影片")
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

    readonly property var metaChips: {
        var list = []
        if (displayYear.length > 0) list.push(displayYear)
        if (displayArea.length > 0) list.push(displayArea)
        if (displayRemarks.length > 0) list.push(displayRemarks)
        if (displaySite.length > 0) list.push(displaySite)
        return list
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

    onCurrentItemChanged: {
        selectedLineIndex = 0
        selectedEpisodeIndex = 0
        reverseOrder = false
        statusHint = ""
        liveDetail = null
        resolvingEpisode = false
        autoFallbackTried = false
        syncFavoriteState()
        if (activeSiteKey.length > 0 && activeItemId.length > 0) {
            loadingDetail = true
            CoreBridge.loadSiteDetailAsync(activeSiteKey, activeItemId)
        } else {
            loadingDetail = false
        }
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
            detailPage.playEpisode(displayTitle, targetUrl, epName, "", "")
        }
    }

    Connections {
        target: CoreBridge
        function onSiteDetailLoaded(ok, detail, error) {
            detailPage.loadingDetail = false
            if (!ok) {
                detailPage.statusHint = "详情加载失败：" + (error || "未知错误")
                return
            }
            detailPage.liveDetail = detail
            var bestLine = 0
            var lines = detail ? (detail.lines || detail.play_lines || []) : []
            for (var li = 0; li < lines.length; ++li) {
                var ln = lines[li]
                var eps = ln.episodes || []
                if (detailPage.isDirectLineOrEpisode(ln, eps.length > 0 ? eps[0] : null)) {
                    bestLine = li
                    break
                }
            }
            detailPage.selectedLineIndex = bestLine
            detailPage.selectedEpisodeIndex = 0
            detailPage.statusHint = ""
            detailPage.syncFavoriteState()
        }
        function onEpisodeResolved(ok, outcome, error) {
            detailPage.resolvingEpisode = false
            if (!ok) {
                detailPage.statusHint = "选集解析失败：" + (error || "未知错误")
                return
            }
            var kind = String(outcome.kind || "")
            if (kind === "direct") {
                var pr = outcome.play_request || {}
                var playUrl = String(pr.url || outcome.url || "")
                var ua = ""
                var ref = ""
                var headers = pr.headers || outcome.headers || []
                for (var i = 0; i < headers.length; ++i) {
                    var hn = String(headers[i].name || "").toLowerCase()
                    var hv = String(headers[i].value || "")
                    if (hn === "user-agent") ua = hv
                    else if (hn === "referer") ref = hv
                }
                var startPos = Number(pr.start_position_ms || outcome.start_position_ms || 0)
                if (playUrl.length === 0) {
                    detailPage.statusHint = "选集解析未返回有效播放地址"
                    return
                }
                CoreBridge.saveWatchHistory({
                    configId: detailPage.activeConfigId,
                    siteKey: detailPage.activeSiteKey,
                    itemId: detailPage.activeItemId,
                    title: detailPage.displayTitle,
                    posterUrl: detailPage.displayPoster,
                    lineKey: detailPage.pendingLineKey,
                    episodeKey: detailPage.pendingEpKey,
                    episodeName: detailPage.pendingEpName,
                    position_ms: startPos
                })
                detailPage.statusHint = ""
                detailPage.playEpisode(detailPage.displayTitle, playUrl, detailPage.pendingEpName, ua, ref)
            } else if (kind === "needs_parser") {
                var fallback = detailPage.autoFallbackTried
                    ? null
                    : detailPage.findDirectFallbackLine(detailPage.selectedLineIndex, detailPage.pendingEpName, detailPage.selectedEpisodeIndex)
                if (fallback !== null) {
                    detailPage.selectedLineIndex = fallback.lineIndex
                    detailPage.statusHint = "当前线路需网页解析，已自动切换直连线路「" + fallback.lineName + "」..."
                    detailPage.triggerPlayEpisode(fallback.displayIndex, true)
                } else {
                    detailPage.statusHint = "该资源需要解析器或嗅探：" + String(outcome.raw_url || "")
                }
            } else {
                detailPage.statusHint = "暂不支持直接播放：" + String(outcome.reason || "未知协议")
            }
        }
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        // Top 52px Return Toolbar
        Rectangle {
            Layout.fillWidth: true; Layout.preferredHeight: 52; color: Theme.bg
            RowLayout {
                anchors { fill: parent; leftMargin: 20; rightMargin: 24 }
                spacing: 12

                Button {
                    onClicked: detailPage.backRequested()
                    contentItem: RowLayout {
                        spacing: 6
                        IrisIcon { name: "back"; size: 15; color: Theme.tx }
                        Text { text: "返回"; color: Theme.tx; font.pixelSize: 13; font.weight: Font.Medium }
                    }
                    background: Rectangle { implicitWidth: 74; implicitHeight: 32; radius: Theme.radiusMd; color: parent.hovered ? Theme.fill2 : "transparent" }
                }

                Rectangle { width: 1; height: 18; color: Theme.line2 }

                Text {
                    Layout.fillWidth: true
                    text: detailPage.displayTitle + (detailPage.displaySite.length > 0 ? (" · " + detailPage.displaySite) : "")
                    color: Theme.tx; font.pixelSize: 15; font.weight: Font.DemiBold; elide: Text.ElideRight
                }

                Text {
                    visible: detailPage.loadingDetail || detailPage.statusHint.length > 0
                    text: detailPage.loadingDetail ? "正在加载详情与选集..." : detailPage.statusHint
                    color: Theme.accent; font.pixelSize: 12; elide: Text.ElideRight; Layout.maximumWidth: 420
                }
            }
            Rectangle { anchors { left: parent.left; right: parent.right; bottom: parent.bottom } height: 1; color: Theme.line }
        }

        // Empty state if no item selected
        Item {
            visible: detailPage.currentItem === null
            Layout.fillWidth: true; Layout.fillHeight: true
            ColumnLayout {
                anchors.centerIn: parent; spacing: 10
                IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "film"; size: 28; color: Theme.tx3 }
                Text { Layout.alignment: Qt.AlignHCenter; text: "尚未选择影片"; color: Theme.tx2; font.pixelSize: 14 }
                Button {
                    Layout.alignment: Qt.AlignHCenter; text: "返回上一页"
                    onClicked: detailPage.backRequested()
                    contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                    background: Rectangle { implicitWidth: 104; implicitHeight: 32; radius: Theme.radiusMd; color: Theme.priBg }
                }
            }
        }

        // Scrollable Detail Body
        Flickable {
            id: detailScroll
            visible: detailPage.currentItem !== null
            Layout.fillWidth: true; Layout.fillHeight: true
            contentWidth: width; contentHeight: detailCol.implicitHeight + 52
            clip: true; boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

            ColumnLayout {
                id: detailCol
                anchors { left: parent.left; right: parent.right; top: parent.top; leftMargin: 32; rightMargin: 32; topMargin: 24 }
                spacing: 24

                RowLayout {
                    Layout.fillWidth: true; spacing: 28

                    // 2:3 Large Poster
                    Rectangle {
                        Layout.preferredWidth: 210; Layout.preferredHeight: 315; Layout.alignment: Qt.AlignTop
                        radius: Theme.radiusLg; color: Theme.bgElev
                        border.color: Theme.line2; clip: true

                        Image {
                            anchors.fill: parent
                            visible: detailPage.displayPoster.length > 0
                            source: CoreBridge.posterImageUrl(detailPage.displayPoster)
                            fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; smooth: true; mipmap: true
                        }
                        Text {
                            visible: detailPage.displayPoster.length === 0
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 16 }
                            text: detailPage.displayTitle; color: Theme.tx; opacity: 0.18; font.pixelSize: 24; font.weight: Font.DemiBold; wrapMode: Text.WordWrap
                        }
                        Rectangle {
                            visible: detailPage.displayRemarks.length > 0
                            anchors { top: parent.top; right: parent.right; margins: 10 }
                            implicitWidth: qTxt.implicitWidth + 14; implicitHeight: 22; radius: Theme.radiusSm; color: Theme.bgOverlay; border.color: Theme.line2
                            Text { id: qTxt; anchors.centerIn: parent; text: detailPage.displayRemarks; color: Theme.tx; font.pixelSize: 11; font.weight: Font.Medium }
                        }
                    }

                    // Right Metadata & Actions
                    ColumnLayout {
                        Layout.fillWidth: true; Layout.alignment: Qt.AlignTop; spacing: 12

                        Text { Layout.fillWidth: true; text: detailPage.displayTitle; color: Theme.tx; font.pixelSize: 30; font.weight: Font.DemiBold; wrapMode: Text.WordWrap }

                        Flow {
                            visible: detailPage.metaChips.length > 0
                            Layout.fillWidth: true; spacing: 8
                            Repeater {
                                model: detailPage.metaChips
                                delegate: Rectangle {
                                    required property string modelData
                                    implicitWidth: mTxt.implicitWidth + 14; implicitHeight: 24; radius: Theme.radiusSm; color: Theme.bgElev; border.color: Theme.line
                                    Text { id: mTxt; anchors.centerIn: parent; text: modelData; color: Theme.tx2; font.pixelSize: 12 }
                                }
                            }
                        }

                        ColumnLayout {
                            visible: detailPage.displayDirector.length > 0 || detailPage.displayActors.length > 0
                            Layout.fillWidth: true; spacing: 4
                            Text { visible: detailPage.displayDirector.length > 0; Layout.fillWidth: true; text: "导演：" + detailPage.displayDirector; color: Theme.tx2; font.pixelSize: 13; elide: Text.ElideRight }
                            Text { visible: detailPage.displayActors.length > 0; Layout.fillWidth: true; text: "主演：" + detailPage.displayActors; color: Theme.tx2; font.pixelSize: 13; elide: Text.ElideRight }
                        }

                        Text { Layout.fillWidth: true; text: detailPage.displaySynopsis; color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.55; wrapMode: Text.WordWrap }

                        RowLayout {
                            Layout.topMargin: 8; spacing: 10

                            Button {
                                enabled: !detailPage.resolvingEpisode && detailPage.episodeCount > 0
                                onClicked: detailPage.triggerPlayEpisode(detailPage.selectedEpisodeIndex)
                                contentItem: RowLayout {
                                    spacing: 8
                                    IrisIcon { name: "play"; size: 15; color: Theme.priTx }
                                    Text {
                                        text: detailPage.resolvingEpisode
                                            ? "解析中..."
                                            : (detailPage.episodeCount > 0 ? ("立即播放 · " + detailPage.episodeLabelAt(detailPage.selectedEpisodeIndex)) : (detailPage.loadingDetail ? "加载选集中..." : "暂无可播选集"))
                                        color: Theme.priTx; font.pixelSize: 13; font.weight: Font.DemiBold
                                    }
                                }
                                background: Rectangle {
                                    implicitHeight: 38; implicitWidth: parent.contentItem.implicitWidth + 32; radius: Theme.radiusMd
                                    color: Theme.priBg; opacity: parent.enabled ? (parent.hovered ? 0.92 : 1.0) : 0.45
                                }
                            }

                            Button {
                                visible: detailPage.activeItemId.length > 0
                                onClicked: {
                                    detailPage.favorited = CoreBridge.toggleFavorite({
                                        configId: detailPage.activeConfigId,
                                        siteKey: detailPage.activeSiteKey,
                                        itemId: detailPage.activeItemId,
                                        title: detailPage.displayTitle,
                                        posterUrl: detailPage.displayPoster,
                                        remarks: detailPage.displayRemarks
                                    })
                                    detailPage.statusHint = detailPage.favorited ? "已写入我的收藏" : "已从收藏移除"
                                }
                                contentItem: RowLayout {
                                    spacing: 6
                                    IrisIcon { name: "heart"; size: 15; color: detailPage.favorited ? Theme.accent : Theme.tx2 }
                                    Text { text: detailPage.favorited ? "已收藏" : "收藏"; color: detailPage.favorited ? Theme.accent : Theme.tx; font.pixelSize: 13 }
                                }
                                background: Rectangle {
                                    implicitWidth: 94; implicitHeight: 38; radius: Theme.radiusMd
                                    color: detailPage.favorited ? Theme.accentSoft : (parent.hovered ? Theme.bgElev2 : Theme.bgElev)
                                    border.color: detailPage.favorited ? Theme.accentLine : Theme.line2
                                }
                            }
                        }
                    }
                }

                Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }

                // Line Switcher Section
                ColumnLayout {
                    visible: detailPage.activeLines.length > 0
                    Layout.fillWidth: true; spacing: 10
                    RowLayout {
                        Layout.fillWidth: true
                        Text { text: "播放线路"; color: Theme.tx; font.pixelSize: 16; font.weight: Font.DemiBold }
                        Text { text: detailPage.currentLine ? ("当前：" + String(detailPage.currentLine.name || detailPage.currentLine.key || "")) : ""; color: Theme.ok; font.pixelSize: 12 }
                        Item { Layout.fillWidth: true }
                    }
                    Flow {
                        Layout.fillWidth: true; spacing: 8
                        Repeater {
                            model: detailPage.activeLines
                            delegate: Button {
                                required property var modelData
                                required property int index
                                readonly property bool active: detailPage.selectedLineIndex === index
                                onClicked: {
                                    detailPage.selectedLineIndex = index
                                    detailPage.selectedEpisodeIndex = 0
                                    detailPage.statusHint = "线路已切换：" + String(modelData.name || modelData.key || "")
                                }
                                contentItem: RowLayout {
                                    spacing: 6
                                    Rectangle { width: 6; height: 6; radius: 3; color: Theme.ok }
                                    Text {
                                        text: String(modelData.name || modelData.key || "线路")
                                        color: active ? Theme.priTx : Theme.tx2; font.pixelSize: 12; font.weight: active ? Font.DemiBold : Font.Normal
                                    }
                                }
                                background: Rectangle {
                                    implicitHeight: 32; implicitWidth: parent.contentItem.implicitWidth + 24; radius: Theme.radiusMd
                                    color: active ? Theme.priBg : (parent.hovered ? Theme.bgElev2 : Theme.bgElev)
                                    border.width: active ? 0 : 1; border.color: Theme.line
                                }
                            }
                        }
                    }
                }

                // Episode Grid Section
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 12
                    RowLayout {
                        Layout.fillWidth: true
                        Text { text: "选集列表"; color: Theme.tx; font.pixelSize: 16; font.weight: Font.DemiBold }
                        Text { text: detailPage.loadingDetail ? "加载中..." : ("共 " + detailPage.episodeCount + " 集"); color: Theme.tx3; font.pixelSize: 12 }
                        Item { Layout.fillWidth: true }
                        Button {
                            visible: detailPage.episodeCount > 1
                            onClicked: detailPage.reverseOrder = !detailPage.reverseOrder
                            contentItem: RowLayout {
                                spacing: 6
                                IrisIcon { name: "layers"; size: 13; color: Theme.tx2 }
                                Text { text: detailPage.reverseOrder ? "当前：倒序" : "当前：正序"; color: Theme.tx2; font.pixelSize: 12 }
                            }
                            background: Rectangle { implicitWidth: 102; implicitHeight: 28; radius: Theme.radiusSm; color: parent.hovered ? Theme.fill2 : Theme.bgElev; border.color: Theme.line }
                        }
                    }

                    Rectangle {
                        visible: detailPage.episodeCount === 0
                        Layout.fillWidth: true; implicitHeight: 96; radius: Theme.radiusLg
                        color: Theme.bgElev; border.color: Theme.line
                        Text {
                            anchors.centerIn: parent
                            text: detailPage.loadingDetail ? "正在向站点请求线路与选集信息..." : "该站点暂未返回可用播放线路或选集"
                            color: Theme.tx3; font.pixelSize: 13
                        }
                    }

                    GridLayout {
                        visible: detailPage.episodeCount > 0
                        Layout.fillWidth: true
                        columns: Math.max(4, Math.min(8, Math.floor((detailCol.width) / 128)))
                        columnSpacing: 10; rowSpacing: 10

                        Repeater {
                            model: detailPage.episodeCount
                            delegate: Button {
                                required property int index
                                readonly property bool active: detailPage.selectedEpisodeIndex === index
                                Layout.fillWidth: true; enabled: !detailPage.resolvingEpisode
                                text: detailPage.episodeLabelAt(index)
                                onClicked: detailPage.triggerPlayEpisode(index)
                                contentItem: Text {
                                    text: parent.text; color: active ? Theme.priTx : Theme.tx
                                    font.pixelSize: 13; font.weight: active ? Font.DemiBold : Font.Normal
                                    horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter; elide: Text.ElideRight
                                }
                                background: Rectangle {
                                    implicitHeight: 38; radius: Theme.radiusMd
                                    color: active ? Theme.priBg : (parent.hovered ? Theme.bgElev2 : Theme.bgElev)
                                    border.width: active ? 0 : 1; border.color: Theme.line
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
