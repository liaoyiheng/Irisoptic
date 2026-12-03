pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: recordsPage

    signal openDetail(var item)
    signal playItem(var item)
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)
    signal incognitoToggled(bool enabled)

    property Item backdropSource: null
    property bool incognitoMode: false
    property var historyGroups: []
    property string clearHistoryError: ""
    property string searchQuery: ""

    readonly property var filteredHistoryGroups: {
        var q = String(searchQuery || "").trim().toLowerCase()
        if (q.length === 0) return historyGroups
        var out = []
        for (var i = 0; i < historyGroups.length; ++i) {
            var grp = historyGroups[i]
            if (!grp || !grp.entries) continue
            var matched = []
            for (var j = 0; j < grp.entries.length; ++j) {
                var e = grp.entries[j]
                if (!e) continue
                var t = String(e.title || "").toLowerCase()
                var ep = String(e.episodeName || "").toLowerCase()
                var sk = String(e.siteKey || "").toLowerCase()
                if (t.indexOf(q) >= 0 || ep.indexOf(q) >= 0 || sk.indexOf(q) >= 0) {
                    matched.push(e)
                }
            }
            if (matched.length > 0) {
                out.push({ heading: grp.heading, entries: matched })
            }
        }
        return out
    }

    readonly property var flatHistoryRows: {
        var out = []
        var groups = filteredHistoryGroups
        for (var i = 0; i < groups.length; ++i) {
            var grp = groups[i]
            if (!grp || !grp.entries || grp.entries.length === 0) continue
            out.push({
                rowType: "header",
                heading: String(grp.heading || ""),
                record: null,
                isLastInGroup: false
            })
            for (var j = 0; j < grp.entries.length; ++j) {
                out.push({
                    rowType: "item",
                    heading: "",
                    record: grp.entries[j],
                    isLastInGroup: j === grp.entries.length - 1
                })
            }
        }
        return out
    }

    function invokeHostToast(host: var, msg: string): void {
        if (host && typeof host["showToast"] === "function") host["showToast"](msg)
    }

    function notifyHost(msg) {
        invokeHostToast(Window.window, String(msg || ""))
    }

    function setIncognitoEnabled(enabled) {
        var next = Boolean(enabled)
        if (incognitoMode !== next) {
            incognitoMode = next
        }
        CoreBridge.setSetting("desktop_incognito_mode", next ? "true" : "false")
        incognitoToggled(next)
        notifyHost(next ? "已开启无痕播放，播放记录将不再保存" : "已关闭无痕播放")
    }

    function formatMs(ms) {
        var totalSec = Math.floor(ms / 1000)
        var h = Math.floor(totalSec / 3600)
        var m = Math.floor((totalSec % 3600) / 60)
        var s = totalSec % 60
        var mm = (m < 10 ? "0" : "") + m
        var ss = (s < 10 ? "0" : "") + s
        return h > 0 ? (h + ":" + mm + ":" + ss) : (mm + ":" + ss)
    }

    function refreshRecords() {
        var raw = CoreBridge.listWatchHistory(100) || []
        var today = new Date()
        var yesterday = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 1)
        var todayLabel = Qt.formatDate(today, "yyyy-MM-dd")
        var yesterdayLabel = Qt.formatDate(yesterday, "yyyy-MM-dd")
        var groups = []
        for (var i = 0; i < raw.length; ++i) {
            var h = raw[i]
            var mk = h.media_key || {}
            var pos = Math.max(0, Number(h.position_ms || 0))
            var dur = Number(h.duration_ms || 0)
            var ep = String(h.episode_name || "正片")
            var lineKey = String(h.line_key || "")
            var epKey = String(h.episode_key || "")
            var date = h.updated_at_ms ? Qt.formatDate(new Date(Number(h.updated_at_ms)), "yyyy-MM-dd") : ""
            var heading = date === todayLabel ? "今天" : date === yesterdayLabel ? "昨天" : (date || "日期未知")
            var group = groups[groups.length - 1]
            if (!group || group.heading !== heading) {
                group = { heading: heading, entries: [] }
                groups.push(group)
            }
            group.entries.push({
                id: String(mk.item_id || ""),
                itemId: String(mk.item_id || ""),
                siteKey: String(mk.site_key || ""),
                configId: String(mk.config_id || "desktop-active-config"),
                title: String(h.title || "未命名影片"),
                episodeName: ep,
                episode_name: ep,
                lineKey: lineKey,
                line_key: lineKey,
                episodeKey: epKey,
                episode_key: epKey,
                position_ms: pos,
                duration_ms: dur,
                subtitle: ep + " · " + (dur > 0 ? "剩余 " + formatMs(Math.max(0, dur - pos)) : "已看 " + formatMs(pos)) + " · " + String(mk.site_key || "本地"),
                progress: dur > 0 ? Math.min(1, pos / dur) : -1,
                posterUrl: h.poster_url ? String(h.poster_url) : "",
                artworkUrl: CoreBridge.historyArtworkUrl(
                    String(mk.site_key || ""),
                    String(mk.item_id || ""),
                    h.poster_url ? String(h.poster_url) : ""
                ),
                url: ""
            })
        }
        historyGroups = groups
    }

    function deleteSingleRecord(record) {
        if (!record) return
        if (CoreBridge.deleteWatchHistory(String(record.siteKey || ""), String(record.itemId || ""))) {
            clearHistoryError = ""
            refreshRecords()
            notifyHost("已删除「" + String(record.title || "影片") + "」的观看记录")
        } else {
            clearHistoryError = "删除观看记录失败：" + (CoreBridge.lastError || "未知错误")
        }
    }

    function clearHistory() {
        if (CoreBridge.clearWatchHistory()) {
            clearHistoryError = ""
            refreshRecords()
            notifyHost("已清空所有观看记录")
        } else {
            clearHistoryError = "清空观看记录失败：" + CoreBridge.lastError
        }
    }

    Component.onCompleted: {
        incognitoMode = CoreBridge.getSetting("desktop_incognito_mode", "false") === "true"
        refreshRecords()
    }
    onVisibleChanged: {
        if (visible) {
            incognitoMode = CoreBridge.getSetting("desktop_incognito_mode", "false") === "true"
            refreshRecords()
        } else {
            ambientHoverChanged("")
        }
    }

    Popup {
        id: clearHistoryDialog
        anchors.centerIn: Overlay.overlay
        width: Math.min(420, recordsPage.width - 32)
        height: sheetContent.implicitHeight + 48
        padding: 0
        modal: true
        focus: true
        closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside
        background: Item {}
        onAboutToShow: sheet.shown = true
        onAboutToHide: sheet.shown = false
        onOpened: cancelClear.forceActiveFocus()
        exit: Transition { PauseAnimation { duration: Motion.reduced ? 0 : Theme.durSheetMs } }
        Overlay.modal: Rectangle {
            color: "#73000000"
            Behavior on opacity {
                NumberAnimation {
                    duration: Motion.reduced ? 0 : Theme.durOverlayMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }
        contentItem: SheetTransition {
            id: sheet
            GlassSurface {
                anchors.fill: parent
                variant: "sheet"
                radius: Theme.radiusOverlay
                backdropSource: recordsPage.backdropSource
            }
            ColumnLayout {
                id: sheetContent
                anchors { left: parent.left; right: parent.right; top: parent.top; margins: 24 }
                spacing: 16

                Text {
                    text: "清空观看记录"
                    color: Theme.tx
                    font.pixelSize: Theme.fontModalTitle
                    font.weight: Font.Bold
                }
                Text {
                    Layout.fillWidth: true
                    text: "确定清空所有观看记录？此操作无法撤销。"
                    color: Theme.tx2
                    font.pixelSize: Theme.fontLabel
                    wrapMode: Text.Wrap
                }
                RowLayout {
                    Layout.alignment: Qt.AlignRight
                    spacing: 10
                    CinemaPillButton {
                        id: cancelClear
                        variant: "glass"
                        buttonHeight: 36
                        fontSize: Theme.fontLabel
                        backdropSource: recordsPage.backdropSource
                        text: "取消"
                        onClicked: clearHistoryDialog.close()
                    }
                    Button {
                        id: confirmClearBtn
                        implicitHeight: 36
                        padding: 0
                        leftPadding: 18
                        rightPadding: 18
                        hoverEnabled: true
                        Accessible.name: "确认清空"
                        onClicked: {
                            clearHistoryDialog.close()
                            recordsPage.clearHistory()
                        }
                        HoverHandler { cursorShape: Qt.PointingHandCursor }
                        PressScale { pressed: confirmClearBtn.down; hoverScale: 1.03; pressScale: 0.97 }
                        background: Rectangle {
                            radius: height / 2
                            color: confirmClearBtn.hovered ? Qt.darker(Theme.err, 1.12) : Theme.err
                            border.width: confirmClearBtn.visualFocus ? 2 : 0
                            border.color: "#FFFFFF"
                            Behavior on color {
                                ColorAnimation {
                                    duration: Motion.reduced ? 0 : Theme.durPressMs
                                    easing.type: Easing.BezierSpline
                                    easing.bezierCurve: Theme.easeAppleCurve
                                }
                            }
                        }
                        contentItem: Text {
                            text: "确认清空"
                            color: "#FFFFFF"
                            font.pixelSize: Theme.fontLabel
                            font.weight: Font.DemiBold
                            horizontalAlignment: Text.AlignHCenter
                            verticalAlignment: Text.AlignVCenter
                        }
                    }
                }
            }
        }
    }

    ListView {
        id: recordsListView
        width: Math.min(1180, Math.max(0, parent.width - 32))
        anchors { horizontalCenter: parent.horizontalCenter; top: parent.top; bottom: parent.bottom }
        clip: true
        cacheBuffer: 360
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: CatalogScrollBar {}
        model: recordsPage.flatHistoryRows

        header: Item {
            width: recordsListView.width
            height: contentCol.implicitHeight + 28 + (recordsPage.flatHistoryRows.length > 0 ? 16 : 0)

            ColumnLayout {
                id: contentCol
                y: 28
                anchors { left: parent.left; right: parent.right }
                spacing: 16

                // Top Header + Search Input + AppleSwitch Incognito Toggle + Actions
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 12

                    Text {
                        text: "观看记录"
                        color: Theme.tx
                        font.pixelSize: Theme.fontPageTitle
                        font.weight: Font.Bold
                        font.letterSpacing: -0.35
                    }

                    Item { Layout.fillWidth: true }

                    TextField {
                        id: recordSearchField
                        Layout.preferredWidth: Math.min(280, Math.max(180, contentCol.width * 0.25))
                        implicitHeight: 36
                        leftPadding: 34
                        rightPadding: recordSearchField.text.length > 0 ? 32 : 12
                        topPadding: 0
                        bottomPadding: 0
                        verticalAlignment: TextInput.AlignVCenter
                        placeholderText: "按片名或剧集搜索记录…"
                        color: Theme.tx
                        placeholderTextColor: Theme.tx3
                        font.pixelSize: Theme.fontLabel
                        onTextChanged: recordsPage.searchQuery = text
                        background: Rectangle {
                            implicitHeight: 36
                            radius: Theme.radiusMd
                            color: Theme.surfaceWell
                            border.width: 1
                            border.color: recordSearchField.activeFocus ? Theme.accentLine : Theme.line
                        }

                        IrisIcon {
                            anchors { left: parent.left; leftMargin: 11; verticalCenter: parent.verticalCenter }
                            name: "search"
                            size: 14
                            color: recordSearchField.activeFocus ? Theme.accent : Theme.tx3
                        }

                        CinemaPillButton {
                            visible: recordSearchField.text.length > 0
                            anchors { right: parent.right; rightMargin: 4; verticalCenter: parent.verticalCenter }
                            variant: "circle"
                            buttonHeight: 26
                            iconName: "x"
                            iconSize: 12
                            backdropSource: recordsPage.backdropSource
                            Accessible.name: "清空搜索"
                            onClicked: recordSearchField.text = ""
                        }
                    }

                    RowLayout {
                        spacing: 8
                        IrisIcon {
                            name: "eyeoff"
                            size: 15
                            color: recordsPage.incognitoMode ? Theme.accent : Theme.tx3
                        }
                        Text {
                            text: "无痕播放"
                            color: recordsPage.incognitoMode ? Theme.tx : Theme.tx2
                            font.pixelSize: Theme.fontLabel
                            font.weight: Font.Medium
                        }
                        AppleSwitch {
                            id: incognitoSwitch
                            checked: recordsPage.incognitoMode
                            Accessible.name: "无痕播放"
                            onToggled: recordsPage.setIncognitoEnabled(checked)
                        }
                    }

                    CinemaPillButton {
                        variant: "glass"
                        buttonHeight: 36
                        fontSize: Theme.fontLabel
                        backdropSource: recordsPage.backdropSource
                        iconName: "refresh"
                        iconSize: 13
                        text: "刷新"
                        onClicked: recordsPage.refreshRecords()
                    }

                    CinemaPillButton {
                        variant: "glass"
                        buttonHeight: 36
                        fontSize: Theme.fontLabel
                        backdropSource: recordsPage.backdropSource
                        iconName: "trash"
                        iconSize: 13
                        enabled: recordsPage.historyGroups.length > 0
                        text: "清空记录"
                        onClicked: clearHistoryDialog.open()
                    }
                }

                Text {
                    Layout.fillWidth: true
                    visible: text.length > 0
                    text: recordsPage.clearHistoryError
                    color: Theme.err
                    font.pixelSize: Theme.fontCaption
                    wrapMode: Text.Wrap
                }

                Rectangle {
                    Layout.fillWidth: true
                    Layout.preferredHeight: 40
                    visible: recordsPage.incognitoMode
                    radius: Theme.radiusLg
                    color: Theme.accentSoft
                    border.width: 1
                    border.color: Theme.accentLine

                    RowLayout {
                        anchors { fill: parent; leftMargin: 14; rightMargin: 14 }
                        spacing: 8
                        IrisIcon { name: "eyeoff"; size: 14; color: Theme.accent }
                        Text {
                            Layout.fillWidth: true
                            text: "无痕播放已开启：本次起播与观影进度将不会写入本地观看历史"
                            color: Theme.accent
                            font.pixelSize: Theme.fontMicro
                            elide: Text.ElideRight
                        }
                    }
                }

                // Empty Hairline State
                ColumnLayout {
                    Layout.fillWidth: true
                    visible: recordsPage.flatHistoryRows.length === 0
                    spacing: 0

                    Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.line }

                    Item {
                        Layout.fillWidth: true
                        Layout.preferredHeight: 168

                        ColumnLayout {
                            anchors.centerIn: parent
                            spacing: 8
                            IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "clock"; size: 24; color: Theme.tx3 }
                            Text {
                                Layout.alignment: Qt.AlignHCenter
                                text: recordsPage.historyGroups.length === 0 ? "暂无观看记录" : "未找到匹配的观看记录"
                                color: Theme.tx
                                font.pixelSize: Theme.fontBody
                                font.weight: Font.DemiBold
                            }
                            Text {
                                Layout.alignment: Qt.AlignHCenter
                                text: recordsPage.historyGroups.length === 0
                                    ? "播放影片后，可在这里查看进度并一键续播。"
                                    : "请尝试更换片名、剧集或站源关键词。"
                                color: Theme.tx3
                                font.pixelSize: Theme.fontCaption
                            }
                        }
                    }

                    Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.line }
                }
            }
        }

        footer: Item {
            width: recordsListView.width
            height: 56
        }

        delegate: Item {
            id: listRow
            required property var modelData
            required property int index
            readonly property bool isHeader: listRow.modelData.rowType === "header"
            readonly property bool isLastInGroup: Boolean(listRow.modelData.isLastInGroup)
            readonly property var record: listRow.modelData.record

            width: recordsListView.width
            height: isHeader ? (groupHeader.implicitHeight + 16) : (rowContent.implicitHeight + 30 + (isLastInGroup ? 24 : 0))

            // Clipped GlassSurface slice so grouped header + rows render as one continuous rounded glass card.
            Item {
                anchors {
                    left: parent.left
                    right: parent.right
                    top: parent.top
                    bottom: parent.bottom
                    bottomMargin: listRow.isLastInGroup ? 16 : 0
                }
                clip: true

                GlassSurface {
                    y: listRow.isHeader ? 0 : -(Theme.radiusXl + 2)
                    width: parent.width
                    height: listRow.isHeader
                        ? (parent.height + Theme.radiusXl + 2)
                        : (listRow.isLastInGroup ? (parent.height + Theme.radiusXl + 2) : (parent.height + (Theme.radiusXl + 2) * 2))
                    variant: "surface"
                    radius: Theme.radiusXl
                    backdropSource: recordsPage.backdropSource
                }
            }

            HairlineSectionHeader {
                id: groupHeader
                visible: listRow.isHeader
                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; bottomMargin: 2; leftMargin: 20; rightMargin: 20 }
                title: String(listRow.modelData.heading || "")
                showBottomLine: true
            }

            Item {
                id: itemRowBox
                visible: !listRow.isHeader
                anchors {
                    left: parent.left
                    right: parent.right
                    top: parent.top
                    bottom: parent.bottom
                    bottomMargin: listRow.isLastInGroup ? 24 : 0
                    leftMargin: 20
                    rightMargin: 20
                }

                Rectangle {
                    anchors { fill: parent; topMargin: 2; bottomMargin: 2 }
                    radius: Theme.radiusMd
                    color: rowHover.hovered ? Theme.fill : "transparent"

                    Behavior on color {
                        ColorAnimation {
                            duration: Motion.reduced ? 0 : Theme.durPressMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }
                }

                PressScale {
                    target: rowContent
                    pressed: rowMouse.pressed
                    hoverScale: 1.0
                    pressScale: 0.992
                }

                HoverHandler {
                    id: rowHover
                    enabled: !listRow.isHeader
                    onHoveredChanged: recordsPage.ambientHoverChanged(
                        hovered && listRow.record ? (listRow.record.artworkUrl || listRow.record.posterUrl) : ""
                    )
                }

                MouseArea {
                    id: rowMouse
                    anchors.fill: parent
                    enabled: !listRow.isHeader
                    cursorShape: Qt.PointingHandCursor
                    acceptedButtons: Qt.LeftButton | Qt.RightButton
                    onClicked: function(mouse) {
                        if (!listRow.record) return
                        if (mouse.button === Qt.RightButton) {
                            var pt = rowMouse.mapToItem(null, mouse.x, mouse.y)
                            recordsPage.contextMenuRequested(listRow.record, pt.x, pt.y)
                        } else {
                            recordsPage.playItem(listRow.record)
                        }
                    }
                }

                RowLayout {
                    id: rowContent
                    anchors {
                        left: parent.left
                        right: parent.right
                        verticalCenter: parent.verticalCenter
                        leftMargin: 4
                        rightMargin: 4
                    }
                    spacing: 16

                    CatalogArtwork {
                        Layout.preferredWidth: 104
                        Layout.preferredHeight: 60
                        radius: Theme.radiusMd
                        placeholderSize: 20
                        sourceSize: Qt.size(208, 120)
                        highlighted: rowHover.hovered
                        zoomed: rowHover.hovered
                        source: listRow.record
                            ? (listRow.record.artworkUrl || (listRow.record.posterUrl ? CoreBridge.posterImageUrl(listRow.record.posterUrl) : ""))
                            : ""
                    }

                    ColumnLayout {
                        id: middleCol
                        Layout.fillWidth: true
                        spacing: 2

                        Text {
                            Layout.fillWidth: true
                            text: listRow.record ? String(listRow.record.title || "未命名影片") : ""
                            color: rowHover.hovered ? Theme.accent : Theme.tx
                            font.pixelSize: Theme.fontSectionTitle
                            font.weight: Font.Bold
                            elide: Text.ElideRight

                            Behavior on color {
                                ColorAnimation {
                                    duration: Motion.reduced ? 0 : Theme.durPressMs
                                    easing.type: Easing.BezierSpline
                                    easing.bezierCurve: Theme.easeAppleCurve
                                }
                            }
                        }

                        Text {
                            Layout.fillWidth: true
                            text: listRow.record ? String(listRow.record.subtitle || "") : ""
                            color: Theme.tx3
                            font.pixelSize: Theme.fontCaption
                            font.features: ({ "tnum": 1 })
                            elide: Text.ElideRight
                        }

                        // Clean thin accent progress bar (no purple PrismBar glow)
                        Rectangle {
                            visible: Boolean(listRow.record && listRow.record.progress >= 0)
                            Layout.topMargin: 6
                            Layout.preferredWidth: Math.min(200, Math.max(0, middleCol.width))
                            Layout.preferredHeight: 3
                            radius: 2
                            color: Theme.fill2

                            Rectangle {
                                anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
                                width: Math.max(0, Math.min(1, listRow.record ? listRow.record.progress : 0)) * parent.width
                                radius: 2
                                color: Theme.accent
                            }
                        }
                    }

                    RowLayout {
                        spacing: 8

                        CinemaPillButton {
                            variant: "glass"
                            buttonHeight: 34
                            fontSize: Theme.fontLabel
                            backdropSource: recordsPage.backdropSource
                            text: "详情"
                            onClicked: if (listRow.record) recordsPage.openDetail(listRow.record)
                        }

                        CinemaPillButton {
                            variant: "primary"
                            buttonHeight: 34
                            fontSize: Theme.fontLabel
                            iconName: "play"
                            iconSize: 12
                            text: "继续播放"
                            onClicked: if (listRow.record) recordsPage.playItem(listRow.record)
                        }

                        CinemaPillButton {
                            variant: "circle"
                            buttonHeight: 32
                            iconName: "trash"
                            iconSize: 14
                            backdropSource: recordsPage.backdropSource
                            Accessible.name: "删除 " + (listRow.record ? listRow.record.title : "") + " 的观看记录"
                            ToolTip.visible: hovered
                            ToolTip.text: "删除该条记录"
                            onClicked: if (listRow.record) recordsPage.deleteSingleRecord(listRow.record)
                        }
                    }
                }

                Rectangle {
                    visible: !listRow.isLastInGroup
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                    height: 1
                    color: Theme.line
                }
            }
        }
    }
}
