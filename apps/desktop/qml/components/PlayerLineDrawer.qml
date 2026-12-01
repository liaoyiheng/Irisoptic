import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: lineDrawer

    property bool opened: false
    property var lines: []
    property int currentLineIndex: 0
    property int currentEpisodeIndex: 0
    property bool resolving: false
    property int viewingLineIndex: 0
    property bool reverseOrder: false

    signal lineSelected(int lineIndex)
    signal episodeSelected(int lineIndex, int episodeIndex)
    signal closeRequested()

    readonly property var safeLines: (lines && lines.length > 0) ? lines : []
    readonly property int clampedViewIndex: safeLines.length > 0
        ? Math.max(0, Math.min(viewingLineIndex, safeLines.length - 1)) : 0
    readonly property var viewingLine: safeLines.length > 0 ? safeLines[clampedViewIndex] : null
    readonly property var viewingEpisodes: (viewingLine && viewingLine.episodes) ? viewingLine.episodes : []

    visible: opened || slideTransform.x < 390

    onOpenedChanged: {
        if (opened) {
            viewingLineIndex = currentLineIndex
            drawerScroll.contentY = 0
            drawerFocus.forceActiveFocus()
        }
    }
    onCurrentLineIndexChanged: viewingLineIndex = currentLineIndex

    function realEpisodeIndex(displayIdx) {
        var total = viewingEpisodes.length
        return total <= 0 ? 0 : (reverseOrder ? (total - 1 - displayIdx) : displayIdx)
    }

    function episodeLabelAt(displayIdx) {
        var ep = viewingEpisodes[realEpisodeIndex(displayIdx)]
        return ep ? String(ep.name || ep.key || ("第 " + (displayIdx + 1) + " 集")) : ""
    }

    function extractEpNumber(name) {
        var m = String(name || "").match(/\d+/)
        return m ? parseInt(m[0], 10) : -1
    }

    function findEpisodeIndex(lineObj, targetName, fallbackIdx) {
        var eps = (lineObj && lineObj.episodes) ? lineObj.episodes : []
        if (eps.length === 0) return -1
        var normTarget = String(targetName || "").trim().toLowerCase()
        if (normTarget.length > 0) {
            for (var i = 0; i < eps.length; ++i) {
                if (String(eps[i].name || "").trim().toLowerCase() === normTarget) return i
            }
            var targetNum = extractEpNumber(normTarget)
            if (targetNum >= 0) {
                for (var j = 0; j < eps.length; ++j) {
                    if (extractEpNumber(eps[j].name || eps[j].key || "") === targetNum) return j
                }
            }
        }
        return (fallbackIdx >= 0 && fallbackIdx < eps.length) ? fallbackIdx : 0
    }

    function findNextUntriedLine(triedMap, targetName) {
        var total = safeLines.length
        if (total <= 1) return null
        for (var step = 1; step < total; ++step) {
            var idx = (currentLineIndex + step) % total
            if (triedMap && triedMap[String(idx)]) continue
            var epIdx = findEpisodeIndex(safeLines[idx], targetName, currentEpisodeIndex)
            if (epIdx >= 0) return { lineIndex: idx, episodeIndex: epIdx }
        }
        return null
    }

    FocusScope {
        id: drawerFocus
        anchors.fill: parent
        Keys.onEscapePressed: lineDrawer.closeRequested()

        // Dimmed backdrop scrim with wheel trap
        Rectangle {
            anchors.fill: parent
            color: "#6E000000"
            opacity: lineDrawer.opened ? 1.0 : 0.0
            Behavior on opacity { NumberAnimation { duration: Theme.durMediumMs; easing.type: Easing.OutCubic } }

            MouseArea {
                anchors.fill: parent
                enabled: lineDrawer.opened
                onClicked: lineDrawer.closeRequested()
                onWheel: function(wheel) { wheel.accepted = true }
            }
        }

        // Right-side 360px Cinema Atelier Frosted Drawer
        Rectangle {
            id: drawerCard
            anchors.top: parent.top; anchors.right: parent.right; anchors.bottom: parent.bottom
            anchors.margins: 14
            width: Math.min(360, Math.max(280, lineDrawer.width - 28))
            radius: 16
            color: "#F0121216"
            border.width: 1; border.color: "#26FFFFFF"
            clip: true

            transform: Translate {
                id: slideTransform
                x: lineDrawer.opened ? 0 : 400
                Behavior on x { NumberAnimation { duration: Theme.durMediumMs; easing.type: Easing.OutCubic } }
            }

            // Shield clicks & wheel events from reaching video canvas behind drawer
            MouseArea {
                anchors.fill: parent
                onWheel: function(wheel) { wheel.accepted = true }
            }

            ColumnLayout {
                anchors.fill: parent
                anchors.margins: 16
                spacing: 14

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8

                    IrisIcon { name: "layers"; size: 16; color: Theme.accent }
                    Text {
                        Layout.fillWidth: true
                        text: "线路与选集"
                        color: "#F5F5F7"; font.pixelSize: 15; font.weight: Font.DemiBold
                    }
                    Text {
                        visible: lineDrawer.resolving
                        text: "切换中..."
                        color: Theme.accent; font.pixelSize: 11; font.weight: Font.Medium
                    }
                    Button {
                        implicitWidth: 28; implicitHeight: 28; padding: 0; hoverEnabled: true
                        onClicked: lineDrawer.closeRequested()
                        contentItem: Item { IrisIcon { anchors.centerIn: parent; name: "x"; size: 14; color: "#D4D4D8" } }
                        background: Rectangle { radius: 8; color: parent.hovered ? "#2BFFFFFF" : "#14FFFFFF" }
                    }
                }

                Flickable {
                    id: drawerScroll
                    Layout.fillWidth: true; Layout.fillHeight: true
                    contentWidth: width; contentHeight: bodyCol.implicitHeight + 8
                    clip: true; boundsBehavior: Flickable.StopAtBounds
                    ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

                    ColumnLayout {
                        id: bodyCol
                        width: drawerScroll.width
                        spacing: 16

                        // Play lines capsule flow
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 8

                            Text {
                                text: "播放线路（" + lineDrawer.safeLines.length + "）"
                                color: "#A1A1AA"; font.pixelSize: 12; font.weight: Font.Medium
                            }

                            Flow {
                                Layout.fillWidth: true
                                spacing: 6

                                Repeater {
                                    model: lineDrawer.safeLines
                                    delegate: Button {
                                        required property var modelData
                                        required property int index
                                        readonly property bool isCurrentPlaying: index === lineDrawer.currentLineIndex
                                        readonly property bool isViewing: index === lineDrawer.clampedViewIndex

                                        enabled: !lineDrawer.resolving; hoverEnabled: true
                                        leftPadding: 10; rightPadding: 10; topPadding: 0; bottomPadding: 0
                                        onClicked: {
                                            lineDrawer.viewingLineIndex = index
                                            if (index !== lineDrawer.currentLineIndex) {
                                                lineDrawer.lineSelected(index)
                                            }
                                        }
                                        contentItem: RowLayout {
                                            spacing: 5
                                            Rectangle {
                                                width: 6; height: 6; radius: 3
                                                color: isCurrentPlaying ? Theme.ok : (isViewing ? Theme.accent : "#52525B")
                                            }
                                            Text {
                                                text: String(modelData.name || modelData.key || ("线路 " + (index + 1)))
                                                color: isCurrentPlaying ? "#FFFFFF" : (isViewing ? "#F5F5F7" : "#D4D4D8")
                                                font.pixelSize: 12
                                                font.weight: (isCurrentPlaying || isViewing) ? Font.DemiBold : Font.Normal
                                            }
                                        }
                                        background: Rectangle {
                                            implicitHeight: 30; implicitWidth: parent.contentItem.implicitWidth + 20
                                            radius: 8
                                            color: isCurrentPlaying ? "#380A84FF"
                                                : (isViewing ? "#24FFFFFF" : (parent.hovered ? "#1EFFFFFF" : "#12FFFFFF"))
                                            border.width: 1
                                            border.color: isCurrentPlaying ? "#800A84FF" : (isViewing ? "#44FFFFFF" : "#1FFFFFFF")
                                        }
                                    }
                                }
                            }
                        }

                        Rectangle { Layout.fillWidth: true; height: 1; color: "#1AFFFFFF" }

                        // Episodes 4-column grid
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 10

                            RowLayout {
                                Layout.fillWidth: true
                                Text {
                                    text: "选集（共 " + lineDrawer.viewingEpisodes.length + " 集）"
                                    color: "#A1A1AA"; font.pixelSize: 12; font.weight: Font.Medium
                                }
                                Item { Layout.fillWidth: true }
                                Button {
                                    visible: lineDrawer.viewingEpisodes.length > 1
                                    hoverEnabled: true; padding: 0
                                    onClicked: lineDrawer.reverseOrder = !lineDrawer.reverseOrder
                                    contentItem: Text {
                                        text: lineDrawer.reverseOrder ? "倒序" : "正序"
                                        color: "#D4D4D8"; font.pixelSize: 11
                                        horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                                    }
                                    background: Rectangle {
                                        implicitWidth: 46; implicitHeight: 24; radius: 6
                                        color: parent.hovered ? "#28FFFFFF" : "#16FFFFFF"
                                        border.width: 1; border.color: "#22FFFFFF"
                                    }
                                }
                            }

                            GridLayout {
                                visible: lineDrawer.viewingEpisodes.length > 0
                                Layout.fillWidth: true
                                columns: 4; columnSpacing: 7; rowSpacing: 7

                                Repeater {
                                    model: lineDrawer.viewingEpisodes.length
                                    delegate: Button {
                                        required property int index
                                        readonly property int realIdx: lineDrawer.realEpisodeIndex(index)
                                        readonly property bool active: lineDrawer.clampedViewIndex === lineDrawer.currentLineIndex
                                            && realIdx === lineDrawer.currentEpisodeIndex

                                        Layout.fillWidth: true
                                        enabled: !lineDrawer.resolving; hoverEnabled: true; padding: 0
                                        onClicked: lineDrawer.episodeSelected(lineDrawer.clampedViewIndex, realIdx)

                                        contentItem: Text {
                                            text: lineDrawer.episodeLabelAt(index)
                                            color: active ? "#FFFFFF" : "#E4E4E7"
                                            font.pixelSize: 12
                                            font.weight: active ? Font.DemiBold : Font.Normal
                                            horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                                            elide: Text.ElideRight; leftPadding: 6; rightPadding: 6
                                        }
                                        background: Rectangle {
                                            implicitHeight: 34; radius: 8
                                            color: active ? Theme.accent : (parent.hovered ? "#28FFFFFF" : "#14FFFFFF")
                                            border.width: active ? 0 : 1; border.color: "#22FFFFFF"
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
