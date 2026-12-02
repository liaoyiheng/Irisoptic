pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

// 1:1 Desktop Multi-Episode Matrix (Search + Asc/Desc + Grid/List + 20-ep Chunks + Prism Resume Bar)
ColumnLayout {
    id: matrixRoot

    property var episodes: []
    property int selectedEpisodeIndex: 0
    property string titleText: ""
    property string qualitySpec: ""
    property string resumeEpisodeKey: ""
    property string resumeEpisodeName: ""
    property real resumeProgress: 0.0
    property bool hasResume: false
    property bool loading: false
    property bool busy: false
    signal episodeActivated(int realIndex)

    property bool reverseOrder: false
    property string epQuery: ""
    property string viewMode: "grid"
    property int activeChunkIndex: 0
    readonly property int chunkSize: 20
    readonly property int totalEps: episodes ? episodes.length : 0
    readonly property int clampedActiveEp: totalEps > 0 ? Math.max(0, Math.min(totalEps - 1, selectedEpisodeIndex)) : 0
    readonly property string activeEpLabel: labelForRealIndex(clampedActiveEp)
    readonly property int chunkCount: totalEps > chunkSize ? Math.ceil(totalEps / chunkSize) : (totalEps > 0 ? 1 : 0)

    readonly property var visibleIndices: {
        var n = totalEps
        if (n <= 0) return []
        var q = String(epQuery || "").trim().toLowerCase(), ordered = []
        if (reverseOrder) for (var r = n - 1; r >= 0; --r) ordered.push(r)
        else for (var f = 0; f < n; ++f) ordered.push(f)
        if (q.length > 0) {
            var matched = []
            for (var i = 0; i < ordered.length; ++i) {
                var idx = ordered[i], ep = episodes[idx] || {}, epNum = String(idx + 1), epPad = pad2(idx + 1), lbl = String(ep.name || ep.key || "").toLowerCase()
                if (epNum.indexOf(q) >= 0 || epPad.indexOf(q) >= 0 || lbl.indexOf(q) >= 0) matched.push(idx)
            }
            return matched
        }
        var safeChunk = Math.max(0, Math.min(Math.max(0, chunkCount - 1), activeChunkIndex)), start = safeChunk * chunkSize
        return ordered.slice(start, Math.min(n, start + chunkSize))
    }

    function pad2(num) { return num < 10 ? ("0" + num) : String(num) }
    function labelForRealIndex(realIdx) {
        if (!episodes || realIdx < 0 || realIdx >= episodes.length) return ""
        var ep = episodes[realIdx] || {}
        return String(ep.name || ep.key || pad2(realIdx + 1))
    }
    function isResumeEpisode(realIdx) {
        if (!hasResume || !episodes || realIdx < 0 || realIdx >= episodes.length) return false
        var ep = episodes[realIdx] || {}, k = String(ep.key || ""), n = String(ep.name || "")
        if ((resumeEpisodeKey.length > 0 && k === resumeEpisodeKey) || (resumeEpisodeName.length > 0 && n === resumeEpisodeName)) return true
        return episodes.length === 1
    }
    function syncChunkForEpisode(realIdx) {
        if (totalEps <= chunkSize) { activeChunkIndex = 0; return }
        var dispIdx = reverseOrder ? Math.max(0, totalEps - 1 - realIdx) : realIdx
        activeChunkIndex = Math.max(0, Math.min(chunkCount - 1, Math.floor(dispIdx / chunkSize)))
    }
    function resetFilters() { epQuery = ""; reverseOrder = false; viewMode = "grid"; syncChunkForEpisode(clampedActiveEp) }

    onReverseOrderChanged: syncChunkForEpisode(clampedActiveEp)
    onTotalEpsChanged: syncChunkForEpisode(clampedActiveEp)
    spacing: 12

    Rectangle {
        visible: matrixRoot.totalEps === 0; Layout.fillWidth: true; Layout.preferredHeight: 68
        radius: Theme.radiusLg; color: Theme.bgElev; border.width: 1; border.color: Theme.line
        RowLayout {
            anchors.fill: parent; anchors.leftMargin: 16; anchors.rightMargin: 16; spacing: 10
            IrisIcon { name: "film"; size: 16; color: Theme.tx3 }
            Text { Layout.fillWidth: true; text: matrixRoot.loading ? "正在向站点请求线路与选集..." : "该站点暂未返回可用选集"; color: Theme.tx2; font.pixelSize: Theme.fontLabel; elide: Text.ElideRight }
        }
    }

    ColumnLayout {
        visible: matrixRoot.totalEps === 1; Layout.fillWidth: true; spacing: 12
        RowLayout {
            Layout.fillWidth: true; spacing: 8
            IrisIcon { name: "film"; size: 16; color: Theme.accent }
            Text { text: "正片播放"; color: Theme.tx; font.pixelSize: Theme.fontSectionTitle; font.bold: true }
        }
        Button {
            id: singlePlayCard
            Layout.fillWidth: true; implicitHeight: 72; padding: 0; hoverEnabled: true; enabled: !matrixRoot.busy
            onClicked: matrixRoot.episodeActivated(0)
            HoverHandler { cursorShape: Qt.PointingHandCursor }
            PressScale { pressed: singlePlayCard.down; hoverScale: 1.01; pressScale: 0.985 }
            background: Rectangle {
                radius: Theme.radiusLg
                color: singlePlayCard.hovered ? Theme.fill2 : (Theme.darkMode ? Theme.fill : Theme.bgElev)
                border.width: 1
                border.color: singlePlayCard.hovered ? Theme.accentLine : Theme.line
            }
            contentItem: Item {
                RowLayout {
                    anchors.fill: parent; anchors.leftMargin: 16; anchors.rightMargin: 16; spacing: 14
                    Rectangle {
                        Layout.preferredWidth: 40; Layout.preferredHeight: 40; radius: 20
                        color: Theme.accentSoft
                        IrisIcon { anchors.centerIn: parent; name: "play"; size: 15; color: Theme.accent }
                    }
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 3
                        Text {
                            Layout.fillWidth: true
                            text: (matrixRoot.titleText.length > 0 ? (matrixRoot.titleText + " · ") : "") + (matrixRoot.labelForRealIndex(0) || "正片")
                            color: Theme.tx; font.pixelSize: Theme.fontBody; font.weight: Font.DemiBold; elide: Text.ElideRight
                        }
                        Text {
                            Layout.fillWidth: true
                            text: matrixRoot.qualitySpec.length > 0 ? matrixRoot.qualitySpec : "直连播放正片"
                            color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 }); elide: Text.ElideRight
                        }
                    }
                    Text {
                        text: matrixRoot.hasResume ? "继续播放" : "立即播放"
                        color: Theme.accent; font.pixelSize: Theme.fontLabel; font.weight: Font.DemiBold
                    }
                    IrisIcon { name: "chevR"; size: 14; color: Theme.accent }
                }
                PrismBar {
                    visible: matrixRoot.hasResume
                    glowing: false
                    height: 2.5
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: 16; rightMargin: 16; bottomMargin: 6 }
                    progress: Math.max(0.08, Math.min(1.0, matrixRoot.resumeProgress))
                }
            }
        }
    }

    ColumnLayout {
        visible: matrixRoot.totalEps > 1; Layout.fillWidth: true; spacing: 12

        RowLayout {
            Layout.fillWidth: true; spacing: 10
            Text { text: "选集列表"; color: Theme.tx; font.pixelSize: Theme.fontSectionTitle; font.bold: true }
            Text { Layout.fillWidth: true; text: "共 " + matrixRoot.totalEps + " 集 · 当前定位 " + matrixRoot.activeEpLabel; color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 }); elide: Text.ElideRight }

            Rectangle {
                Layout.preferredWidth: 160; Layout.preferredHeight: 36; radius: Theme.radiusMd; color: Theme.bgElev
                border.width: 1; border.color: epSearchField.activeFocus ? Theme.accent : Theme.line2
                RowLayout {
                    anchors.fill: parent; anchors.leftMargin: 12; anchors.rightMargin: 8; spacing: 6
                    IrisIcon { name: "search"; size: 13; color: Theme.tx3 }
                    TextInput {
                        id: epSearchField; Layout.fillWidth: true; Layout.fillHeight: true; text: matrixRoot.epQuery; color: Theme.tx
                        font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 }); verticalAlignment: TextInput.AlignVCenter; clip: true; selectByMouse: true
                        onTextChanged: if (matrixRoot.epQuery !== text) matrixRoot.epQuery = text
                        Text { anchors.fill: parent; verticalAlignment: Text.AlignVCenter; text: "输入集数定位…"; color: Theme.tx3; font: parent.font; visible: parent.text.length === 0 }
                    }
                    Button {
                        visible: matrixRoot.epQuery.length > 0; implicitWidth: 20; implicitHeight: 20; padding: 0; hoverEnabled: true
                        onClicked: matrixRoot.epQuery = ""
                        HoverHandler { cursorShape: Qt.PointingHandCursor }
                        background: Item {}
                        contentItem: IrisIcon { anchors.centerIn: parent; name: "x"; size: 11; color: Theme.tx3 }
                    }
                }
            }

            CinemaPillButton {
                variant: "glass"; buttonHeight: 36; fontSize: Theme.fontCaption
                iconName: matrixRoot.reverseOrder ? "chevU" : "chevD"; iconSize: 12
                text: matrixRoot.reverseOrder ? "倒序" : "正序"
                onClicked: matrixRoot.reverseOrder = !matrixRoot.reverseOrder
            }

            Rectangle {
                Layout.preferredWidth: 72; Layout.preferredHeight: 36; radius: 18; color: Theme.surfaceWell; border.width: 1; border.color: Theme.line
                RowLayout {
                    anchors.fill: parent; anchors.margins: 3; spacing: 2
                    Repeater {
                        model: [{ id: "grid", icon: "grid", label: "网格视图" }, { id: "list", icon: "list", label: "列表视图" }]
                        delegate: Button {
                            id: modeBtn; required property var modelData
                            readonly property bool active: matrixRoot.viewMode === modeBtn.modelData.id
                            Layout.fillWidth: true; Layout.fillHeight: true; padding: 0; hoverEnabled: true
                            Accessible.name: modeBtn.modelData.label
                            onClicked: matrixRoot.viewMode = modeBtn.modelData.id
                            HoverHandler { cursorShape: Qt.PointingHandCursor }
                            background: Rectangle { radius: 15; color: modeBtn.active ? Theme.priBg : "transparent" }
                            contentItem: Item { IrisIcon { anchors.centerIn: parent; name: modeBtn.modelData.icon; size: 13; color: modeBtn.active ? Theme.priTx : Theme.tx3 } }
                        }
                    }
                }
            }
        }

        Flow {
            visible: matrixRoot.chunkCount > 1 && matrixRoot.epQuery.trim().length === 0; Layout.fillWidth: true; spacing: 8
            Repeater {
                model: matrixRoot.chunkCount
                delegate: CinemaPillButton {
                    required property int index
                    readonly property int startOffset: index * matrixRoot.chunkSize
                    readonly property int endOffset: Math.min(matrixRoot.totalEps, (index + 1) * matrixRoot.chunkSize)
                    readonly property string rangeLabel: matrixRoot.reverseOrder
                        ? ("第 " + matrixRoot.pad2(matrixRoot.totalEps - startOffset) + "-" + matrixRoot.pad2(matrixRoot.totalEps - endOffset + 1) + " 集")
                        : ("第 " + matrixRoot.pad2(startOffset + 1) + "-" + matrixRoot.pad2(endOffset) + " 集")
                    variant: matrixRoot.activeChunkIndex === index ? "primary" : "glass"
                    buttonHeight: 34; fontSize: Theme.fontCaption; text: rangeLabel
                    onClicked: matrixRoot.activeChunkIndex = index
                }
            }
        }

        Rectangle {
            visible: matrixRoot.visibleIndices.length === 0; Layout.fillWidth: true; Layout.preferredHeight: 96
            radius: Theme.radiusLg; color: Theme.bgElev; border.width: 1; border.color: Theme.line
            Text { anchors.centerIn: parent; text: "未找到匹配 “" + matrixRoot.epQuery + "” 的剧集编号"; color: Theme.tx3; font.pixelSize: Theme.fontLabel }
        }

        GridLayout {
            visible: matrixRoot.visibleIndices.length > 0 && matrixRoot.viewMode === "grid"; Layout.fillWidth: true
            columns: Math.max(5, Math.min(10, Math.floor((width + 10) / 68))); columnSpacing: 10; rowSpacing: 10
            Repeater {
                model: matrixRoot.visibleIndices
                delegate: Button {
                    id: epBtn; required property int modelData
                    readonly property bool isCurrent: modelData === matrixRoot.clampedActiveEp
                    readonly property bool isResume: matrixRoot.isResumeEpisode(modelData)
                    Layout.fillWidth: true; implicitHeight: 44; padding: 0; hoverEnabled: true; enabled: !matrixRoot.busy
                    onClicked: matrixRoot.episodeActivated(modelData)
                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                    PressScale { pressed: epBtn.down; hoverScale: 1.03; pressScale: 0.96 }
                    background: Rectangle {
                        radius: 11; color: epBtn.isCurrent ? Theme.accent : (epBtn.hovered ? Theme.fill2 : Theme.bgElev)
                        border.width: 1; border.color: epBtn.isCurrent ? Theme.accentLine : (epBtn.hovered ? Theme.accent : Theme.line2)
                        Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs } }
                    }
                    contentItem: Item {
                        Text {
                            anchors.centerIn: parent; width: parent.width - 10; text: matrixRoot.labelForRealIndex(epBtn.modelData)
                            color: epBtn.isCurrent ? "#FFFFFF" : Theme.tx; font.pixelSize: Theme.fontLabel
                            font.weight: epBtn.isCurrent ? Font.Bold : Font.DemiBold; font.features: ({ "tnum": 1 })
                            horizontalAlignment: Text.AlignHCenter; elide: Text.ElideRight
                        }
                        PrismBar {
                            visible: epBtn.isResume; glowing: false; height: 2.5
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: 6; rightMargin: 6; bottomMargin: 4 }
                            progress: Math.max(0.08, Math.min(1.0, matrixRoot.resumeProgress))
                        }
                    }
                }
            }
        }

        Rectangle {
            visible: matrixRoot.visibleIndices.length > 0 && matrixRoot.viewMode === "list"
            Layout.fillWidth: true; Layout.preferredHeight: Math.min(380, listCol.implicitHeight + 4)
            radius: Theme.radiusLg; color: Qt.alpha(Theme.bgElev, 0.72); border.width: 1; border.color: Theme.line; clip: true
            Flickable {
                anchors.fill: parent; contentWidth: width; contentHeight: listCol.implicitHeight; clip: true
                boundsBehavior: Flickable.StopAtBounds; ScrollBar.vertical: CatalogScrollBar {}
                ColumnLayout {
                    id: listCol; width: parent.width; spacing: 0
                    Repeater {
                        model: matrixRoot.visibleIndices
                        delegate: Rectangle {
                            id: epRow; required property int modelData; required property int index
                            readonly property bool isCurrent: modelData === matrixRoot.clampedActiveEp
                            readonly property bool isResume: matrixRoot.isResumeEpisode(modelData)
                            Layout.fillWidth: true; Layout.preferredHeight: 54
                            color: isCurrent ? Theme.accentSoft : (rowMouse.containsMouse ? Theme.fill : "transparent")
                            Rectangle { visible: epRow.index > 0; anchors { top: parent.top; left: parent.left; right: parent.right } height: 1; color: Theme.line }
                            RowLayout {
                                anchors.fill: parent; anchors.leftMargin: 16; anchors.rightMargin: 16; spacing: 12
                                Rectangle {
                                    Layout.preferredWidth: 42; Layout.preferredHeight: 30; radius: 8; color: epRow.isCurrent ? Theme.accent : Theme.fill2
                                    Text { anchors.centerIn: parent; text: matrixRoot.pad2(epRow.modelData + 1); color: epRow.isCurrent ? "#FFFFFF" : Theme.tx2; font.pixelSize: Theme.fontCaption; font.bold: true; font.features: ({ "tnum": 1 }) }
                                }
                                ColumnLayout {
                                    Layout.fillWidth: true; spacing: 2
                                    Text { Layout.fillWidth: true; text: matrixRoot.titleText + " · " + matrixRoot.labelForRealIndex(epRow.modelData); color: Theme.tx; font.pixelSize: Theme.fontLabel; font.weight: Font.DemiBold; elide: Text.ElideRight }
                                    Text { Layout.fillWidth: true; text: matrixRoot.qualitySpec.length > 0 ? matrixRoot.qualitySpec : (epRow.isResume ? "上次续播进度" : "点击立即解析播放"); color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 }); elide: Text.ElideRight }
                                }
                                Text { text: epRow.isCurrent ? "当前进度 · 播放" : "播放"; color: Theme.accent; font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold }
                            }
                            MouseArea { id: rowMouse; anchors.fill: parent; hoverEnabled: true; enabled: !matrixRoot.busy; cursorShape: Qt.PointingHandCursor; onClicked: matrixRoot.episodeActivated(epRow.modelData) }
                        }
                    }
                }
            }
        }
    }
}
