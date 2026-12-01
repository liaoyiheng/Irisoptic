import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: searchPage

    signal openDetail(var item)
    signal playItem(var item)
    signal openSourceModal()
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property string queryText: ""
    property string selectedSiteFilter: ""
    property var historyTags: []
    property bool searching: false
    property string searchError: ""
    property bool hasSearched: false
    property var liveSiteStatuses: []
    property var liveResults: []

    readonly property var tonePalette: ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]

    readonly property var displayedSites: hasSearched
        ? liveSiteStatuses
        : (CoreBridge.activeSites || [])

    ListModel {
        id: filteredModel
    }

    function refreshHistory() {
        var raw = CoreBridge.listSearchHistory(12)
        var out = []
        if (raw) {
            for (var i = 0; i < raw.length; ++i) {
                var s = String(raw[i] || "").trim()
                if (s.length > 0) out.push(s)
            }
        }
        historyTags = out
    }

    function clearHistory() {
        CoreBridge.clearSearchHistory()
        refreshHistory()
    }

    function rebuildFilteredModel() {
        filteredModel.clear()
        var filter = selectedSiteFilter
        for (var i = 0; i < liveResults.length; ++i) {
            var it = liveResults[i]
            if (filter.length > 0 && it.site !== filter) continue
            filteredModel.append(it)
        }
    }

    function toPlainItem(m) {
        return {
            id: m.itemId,
            itemId: m.itemId,
            siteKey: m.siteKey,
            configId: m.configId,
            title: m.title,
            subtitle: m.subtitle,
            site: m.site,
            year: m.year,
            badge: m.badge,
            posterUrl: m.posterUrl,
            synopsis: m.synopsis,
            posterTone: m.posterTone,
            url: m.url
        }
    }

    function mapSiteStatus(entry) {
        var s = entry.site || {}
        var sKey = String(s.key || "")
        var sName = String(s.name || sKey || "未命名站点")
        var st = String(entry.status || "empty")
        var items = entry.items || []
        var errTxt = entry.error ? String(entry.error) : ""
        var badgeLabel = st === "results"
            ? (items.length + " 条")
            : (st === "empty" ? "无结果" : (st === "failed" ? "失败" : "已取消"))
        return {
            key: sKey,
            name: sName,
            status: st === "failed" ? "warn" : (st === "results" ? "ok" : "muted"),
            latency: badgeLabel,
            support_reason: errTxt
        }
    }

    function mapSiteItems(entry, offset) {
        var out = []
        if (String(entry.status || "") !== "results") return out
        var s = entry.site || {}
        var sKey = String(s.key || "")
        var sName = String(s.name || sKey || "未命名站点")
        var items = entry.items || []
        for (var j = 0; j < items.length; ++j) {
            var c = items[j]
            var mk = c.media_key || {}
            var rem = c.remarks ? String(c.remarks) : ""
            var yr = c.year ? String(c.year) : ""
            out.push({
                id: String(mk.item_id || ""),
                itemId: String(mk.item_id || ""),
                siteKey: String(mk.site_key || sKey),
                configId: String(mk.config_id || "desktop-active-config"),
                title: String(c.title || "未命名影片"),
                subtitle: sName + (rem.length > 0 ? (" · " + rem) : (yr.length > 0 ? (" · " + yr) : "")),
                site: sName,
                year: yr,
                badge: rem.length > 0 ? rem : sName,
                posterUrl: c.poster_url ? String(c.poster_url) : "",
                synopsis: "来自站点「" + sName + "」实时检索结果，点击打开影片档案与选集。",
                posterTone: tonePalette[(offset + j) % tonePalette.length],
                url: ""
            })
        }
        return out
    }

    function submitSearch(q) {
        var trimmed = String(q || "").trim()
        queryText = trimmed
        selectedSiteFilter = ""
        searchError = ""

        if (trimmed.length === 0) {
            searching = false
            hasSearched = false
            liveSiteStatuses = []
            liveResults = []
            filteredModel.clear()
            return
        }

        if (!CoreBridge.activeSites || CoreBridge.activeSites.length === 0) {
            searching = false
            hasSearched = true
            liveSiteStatuses = []
            liveResults = []
            filteredModel.clear()
            searchError = "尚未导入配置仓站点，请先在右上角或侧栏底部导入配置。"
            return
        }

        searching = true
        hasSearched = true
        liveSiteStatuses = []
        liveResults = []
        filteredModel.clear()
        CoreBridge.searchActiveSitesAsync(trimmed)
        refreshHistory()
    }

    onSelectedSiteFilterChanged: rebuildFilteredModel()

    Component.onCompleted: refreshHistory()
    onVisibleChanged: {
        if (visible) refreshHistory()
        else ambientHoverChanged("")
    }

    Connections {
        target: CoreBridge
        function onSearchSiteUpdated(siteEntry) {
            if (!siteEntry || !searchPage.hasSearched) return
            var statusObj = searchPage.mapSiteStatus(siteEntry)
            var nextStatuses = searchPage.liveSiteStatuses.slice()
            var replaced = false
            for (var i = 0; i < nextStatuses.length; ++i) {
                if (nextStatuses[i].key === statusObj.key) {
                    nextStatuses[i] = statusObj
                    replaced = true
                    break
                }
            }
            if (!replaced) nextStatuses.push(statusObj)
            searchPage.liveSiteStatuses = nextStatuses

            var newItems = searchPage.mapSiteItems(siteEntry, searchPage.liveResults.length)
            if (newItems.length > 0) {
                if (!replaced) {
                    for (var m = 0; m < newItems.length; ++m) {
                        var item = newItems[m]
                        searchPage.liveResults.push(item)
                        if (searchPage.selectedSiteFilter.length === 0 || item.site === searchPage.selectedSiteFilter) {
                            filteredModel.append(item)
                        }
                    }
                    searchPage.liveResultsChanged()
                } else {
                    var kept = []
                    for (var k = 0; k < searchPage.liveResults.length; ++k) {
                        if (searchPage.liveResults[k].siteKey !== statusObj.key) kept.push(searchPage.liveResults[k])
                    }
                    for (var n = 0; n < newItems.length; ++n) kept.push(newItems[n])
                    searchPage.liveResults = kept
                    searchPage.rebuildFilteredModel()
                }
            }
        }
        function onSearchCompleted(ok, siteResults, error) {
            searchPage.searching = false
            searchPage.refreshHistory()
            if (!ok) {
                searchPage.searchError = error && error.length > 0 ? error : "全站搜索失败"
                return
            }
            searchPage.searchError = ""
            if (!siteResults) return
            var statuses = []
            var flat = []
            for (var i = 0; i < siteResults.length; ++i) {
                var entry = siteResults[i]
                statuses.push(searchPage.mapSiteStatus(entry))
                var items = searchPage.mapSiteItems(entry, flat.length)
                for (var j = 0; j < items.length; ++j) flat.push(items[j])
            }
            searchPage.liveSiteStatuses = statuses
            var needRebuild = flat.length !== searchPage.liveResults.length
            searchPage.liveResults = flat
            if (needRebuild) {
                searchPage.rebuildFilteredModel()
            }
        }
    }

    GridView {
        id: searchGrid
        anchors.fill: parent
        leftMargin: 32
        rightMargin: 14
        topMargin: 64
        bottomMargin: 40
        clip: true
        cacheBuffer: 900
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

        readonly property real gap: 18
        cellWidth: Math.max(158, Math.floor((width - 64 + gap) / 5))
        cellHeight: Math.round((cellWidth - gap) * 1.5) + 68
        model: filteredModel

        header: Item {
            width: Math.max(200, searchGrid.width - 64)
            height: searchHeaderCol.implicitHeight + 20

            ColumnLayout {
                id: searchHeaderCol
                anchors { left: parent.left; right: parent.right; top: parent.top }
                spacing: 20

                // Rounded Cinema Atelier Search Bar Panel (.dk-panel)
                Rectangle {
                    Layout.fillWidth: true
                    implicitHeight: 56
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: searchField.activeFocus ? Theme.accentLine : Theme.line2

                    RowLayout {
                        anchors { fill: parent; leftMargin: 18; rightMargin: 12 }
                        spacing: 12

                        IrisIcon { name: "search"; size: 17; color: Theme.tx2 }

                        TextField {
                            id: searchField
                            Layout.fillWidth: true
                            text: searchPage.queryText
                            placeholderText: "输入片名、演员或关键词，回车跨站流式检索..."
                            color: Theme.tx
                            placeholderTextColor: Theme.tx3
                            font.pixelSize: 15
                            background: Item {}
                            onTextEdited: searchPage.queryText = text
                            onAccepted: searchPage.submitSearch(text)
                        }

                        Button {
                            visible: searchField.text.length > 0
                            text: "清除"
                            onClicked: searchPage.submitSearch("")
                            contentItem: Text { text: parent.text; color: Theme.tx3; font.pixelSize: 12 }
                            background: Rectangle { implicitWidth: 42; implicitHeight: 28; radius: 7; color: parent.hovered ? Theme.fill2 : "transparent" }
                        }

                        Text {
                            visible: searchPage.hasSearched
                            text: searchPage.searching
                                ? (searchPage.liveSiteStatuses.length + " 站 · " + filteredModel.count + " 条")
                                : (filteredModel.count + " 条结果")
                            color: Theme.tx3
                            font.pixelSize: 12
                            font.family: "Consolas"
                        }

                        Button {
                            text: searchPage.searching ? "检索中..." : "全站检索"
                            enabled: !searchPage.searching
                            onClicked: searchPage.submitSearch(searchField.text)
                            contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 13; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                            background: Rectangle { implicitWidth: 92; implicitHeight: 36; radius: 10; color: Theme.priBg; opacity: parent.hovered ? 0.92 : 1.0 }
                        }
                    }
                }

                // History & Streaming Site Status Strip
                ColumnLayout {
                    visible: searchPage.historyTags.length > 0 || searchPage.displayedSites.length > 0 || searchPage.searchError.length > 0
                    Layout.fillWidth: true
                    spacing: 10

                    RowLayout {
                        visible: searchPage.historyTags.length > 0
                        Layout.fillWidth: true
                        spacing: 8
                        Text { text: "历史检索"; color: Theme.tx3; font.pixelSize: 12 }
                        Flow {
                            Layout.fillWidth: true; spacing: 6
                            Repeater {
                                model: searchPage.historyTags
                                delegate: Button {
                                    required property string modelData
                                    text: modelData
                                    onClicked: searchPage.submitSearch(modelData)
                                    contentItem: Text { text: parent.text; color: Theme.tx2; font.pixelSize: 12 }
                                    background: Rectangle { implicitHeight: 26; implicitWidth: parent.contentItem.implicitWidth + 16; radius: 7; color: parent.hovered ? Theme.bgElev2 : Theme.bgElev; border.width: 1; border.color: Theme.line }
                                }
                            }
                        }
                        Button {
                            text: "清空"; onClicked: searchPage.clearHistory()
                            contentItem: Text { text: parent.text; color: Theme.tx3; font.pixelSize: 11 }
                            background: Rectangle { implicitWidth: 40; implicitHeight: 24; radius: 6; color: parent.hovered ? Theme.fill : "transparent" }
                        }
                    }

                    RowLayout {
                        visible: searchPage.displayedSites.length > 0
                        Layout.fillWidth: true
                        spacing: 8
                        Text { text: "参与站点"; color: Theme.tx3; font.pixelSize: 12 }
                        Flow {
                            Layout.fillWidth: true; spacing: 6
                            Repeater {
                                model: searchPage.displayedSites
                                delegate: Button {
                                    required property var modelData
                                    readonly property string siteName: String(modelData.name || modelData.key || "未命名站点")
                                    readonly property bool selected: searchPage.selectedSiteFilter === siteName
                                    readonly property bool isWarn: modelData.status === "warn" || (Boolean(modelData.support_reason) && String(modelData.support_reason).length > 0)
                                    readonly property bool isMuted: modelData.status === "muted"
                                    onClicked: searchPage.selectedSiteFilter = selected ? "" : siteName
                                    contentItem: RowLayout {
                                        spacing: 6
                                        Rectangle { width: 6; height: 6; radius: 3; color: isWarn ? Theme.warn : (isMuted ? Theme.tx3 : Theme.ok) }
                                        Text {
                                            text: siteName + (modelData.latency ? (" · " + String(modelData.latency)) : "")
                                            color: selected ? Theme.accent : Theme.tx2; font.pixelSize: 11
                                        }
                                    }
                                    background: Rectangle {
                                        implicitHeight: 26; implicitWidth: parent.contentItem.implicitWidth + 16; radius: 7
                                        color: selected ? Theme.accentSoft : Theme.bgElev
                                        border.width: 1; border.color: selected ? Theme.accentLine : Theme.line
                                    }
                                }
                            }
                        }
                    }

                    Text {
                        visible: searchPage.searchError.length > 0
                        text: searchPage.searchError
                        color: Theme.warn; font.pixelSize: 12
                    }
                }

                // Empty / Searching State
                Rectangle {
                    visible: filteredModel.count === 0
                    Layout.fillWidth: true
                    implicitHeight: 200
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line

                    ColumnLayout {
                        anchors.centerIn: parent
                        spacing: 10
                        IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "search"; size: 28; color: Theme.tx3 }
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: searchPage.searching
                                ? ("正在跨站流式检索「" + searchPage.queryText + "」...")
                                : (!searchPage.hasSearched
                                    ? "输入关键词，在所有已启用站点中并行检索"
                                    : (CoreBridge.activeSites.length === 0
                                        ? "尚未导入配置站点，无法执行跨站检索"
                                        : ("未找到与「" + searchPage.queryText + "」匹配的结果")))
                            color: Theme.tx2; font.pixelSize: 13
                        }
                        Button {
                            visible: CoreBridge.activeSites.length === 0
                            Layout.alignment: Qt.AlignHCenter; text: "导入配置源"
                            onClicked: searchPage.openSourceModal()
                            contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                            background: Rectangle { implicitWidth: 106; implicitHeight: 34; radius: 10; color: Theme.priBg }
                        }
                    }
                }
            }
        }

        delegate: Item {
            id: searchDelegate
            required property var model
            width: searchGrid.cellWidth
            height: searchGrid.cellHeight

            Item {
                width: searchGrid.cellWidth - searchGrid.gap
                height: sArt.height + 46

                HoverHandler {
                    id: sHover
                    onHoveredChanged: {
                        if (hovered && model.posterUrl && model.posterUrl.length > 0) {
                            searchPage.ambientHoverChanged(model.posterUrl)
                        } else if (!hovered) {
                            searchPage.ambientHoverChanged("")
                        }
                    }
                }
                transform: Translate {
                    y: sHover.hovered ? -4 : 0
                    Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                }

                Rectangle {
                    id: sArt
                    width: parent.width; height: Math.round(width * 1.5); radius: 12
                    color: model.posterTone; border.width: 1; border.color: sHover.hovered ? Theme.line2 : Theme.line; clip: true

                    Image {
                        id: posterImg
                        anchors.fill: parent
                        visible: model.posterUrl.length > 0
                        source: CoreBridge.posterImageUrl(model.posterUrl)
                        sourceSize.width: 360; sourceSize.height: 540
                        fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; smooth: true; mipmap: true
                        scale: sHover.hovered ? 1.04 : 1.0
                        Behavior on scale { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
                    }
                    Text {
                        visible: posterImg.status !== Image.Ready
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 12 }
                        text: model.title; color: Theme.tx; opacity: 0.18; font.pixelSize: 18; font.weight: Font.DemiBold; wrapMode: Text.WordWrap; maximumLineCount: 2
                    }
                    Rectangle {
                        anchors { top: parent.top; right: parent.right; margins: 8 }
                        implicitWidth: sBadge.implicitWidth + 10; implicitHeight: 20; radius: 5; color: Theme.bgOverlay; border.color: Theme.line2
                        Text { id: sBadge; anchors.centerIn: parent; text: model.site; color: Theme.tx; font.pixelSize: 10 }
                    }
                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.PointingHandCursor
                        acceptedButtons: Qt.LeftButton | Qt.RightButton
                        onClicked: function(mouse) {
                            var plain = searchPage.toPlainItem(model)
                            if (mouse.button === Qt.RightButton) {
                                var pt = mapToItem(null, mouse.x, mouse.y)
                                searchPage.contextMenuRequested(plain, pt.x, pt.y)
                            } else {
                                searchPage.openDetail(plain)
                            }
                        }
                    }

                    // Hover bottom action bar
                    RowLayout {
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 8 }
                        spacing: 6
                        opacity: sHover.hovered ? 1.0 : 0.0
                        visible: opacity > 0.01
                        Behavior on opacity { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                        transform: Translate {
                            y: sHover.hovered ? 0 : 6
                            Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                        }

                        Button {
                            Layout.fillWidth: true
                            onClicked: searchPage.openDetail(searchPage.toPlainItem(model))
                            scale: down ? 0.965 : 1.0
                            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                            contentItem: RowLayout {
                                spacing: 4
                                Item { Layout.fillWidth: true }
                                IrisIcon { name: "play"; size: 11; color: Theme.priTx }
                                Text { text: "放映"; color: Theme.priTx; font.pixelSize: 11; font.weight: Font.DemiBold }
                                Item { Layout.fillWidth: true }
                            }
                            background: Rectangle { implicitHeight: 30; radius: 8; color: Theme.priBg }
                        }
                        Button {
                            onClicked: searchPage.openDetail(searchPage.toPlainItem(model))
                            scale: down ? 0.965 : 1.0
                            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                            contentItem: IrisIcon { anchors.centerIn: parent; name: "info"; size: 12; color: Theme.tx }
                            background: Rectangle { implicitWidth: 30; implicitHeight: 30; radius: 8; color: Theme.bgOverlay; border.color: Theme.line2 }
                        }
                    }
                }

                Column {
                    anchors { top: sArt.bottom; topMargin: 8 }
                    width: parent.width; spacing: 2
                    Text { width: parent.width; text: model.title; color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                    Text { width: parent.width; text: model.subtitle; color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
                }
            }
        }
    }
}
