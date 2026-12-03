pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

ColumnLayout {
    id: shelf

    property string title: ""
    property string subtitle: ""
    property string actionText: ""
    property var items: []
    property bool showEmptyFallback: false
    property bool loadingRecs: false
    property string loadError: ""
    property Item backdropSource: null
    property var tonePalette: Theme.darkMode
        ? ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]
        : ["#E6EAF2", "#E2E7F0", "#EAECEF", "#E4E9F2"]

    signal headerActionTriggered()
    signal reloadRequested()
    signal cardActivated(var item)
    signal cardAmbientHoverChanged(string cardKey, string imageUrl, bool hovered)
    signal contextMenuRequested(var item, real gx, real gy)

    Layout.fillWidth: true
    spacing: 16

    function pickTone(idx) {
        return tonePalette[idx % tonePalette.length]
    }

    HomeSectionHeader {
        Layout.fillWidth: true
        title: shelf.title
        helperText: shelf.subtitle
        actionText: shelf.actionText
        onActionClicked: shelf.headerActionTriggered()
    }

    Flow {
        id: skeletonFlow
        visible: shelf.showEmptyFallback && shelf.loadingRecs && shelf.items.length === 0
        Layout.fillWidth: true
        Layout.preferredHeight: implicitHeight
        spacing: 20
        readonly property int cols: width < 760 ? 4 : (width < 920 ? 5 : 6)
        readonly property real cardWidth: Math.max(130, Math.floor((width - spacing * (cols - 1)) / cols))
        property real pulseAlpha: 0.72

        SequentialAnimation {
            running: skeletonFlow.visible && !Motion.reduced
            loops: Animation.Infinite
            NumberAnimation { target: skeletonFlow; property: "pulseAlpha"; from: 0.52; to: 0.9; duration: 950; easing.type: Easing.InOutSine }
            NumberAnimation { target: skeletonFlow; property: "pulseAlpha"; from: 0.9; to: 0.52; duration: 950; easing.type: Easing.InOutSine }
        }

        Repeater {
            model: skeletonFlow.cols
            delegate: Column {
                width: skeletonFlow.cardWidth
                spacing: 10
                opacity: skeletonFlow.pulseAlpha

                Rectangle {
                    width: parent.width
                    height: Math.round(width * 1.5)
                    radius: 12
                    color: Theme.bgElev2
                    border.width: 1
                    border.color: Theme.line

                    IrisIcon {
                        anchors.centerIn: parent
                        name: "film"
                        size: 22
                        color: Theme.tx3
                        opacity: 0.48
                    }
                }

                Column {
                    width: parent.width
                    spacing: 5
                    Rectangle { width: Math.round(parent.width * 0.72); height: 13; radius: 6; color: Theme.fill2 }
                    Rectangle { width: Math.round(parent.width * 0.46); height: 11; radius: 5; color: Theme.fill }
                }
            }
        }
    }

    Rectangle {
        visible: shelf.showEmptyFallback && !shelf.loadingRecs && shelf.items.length === 0
        Layout.fillWidth: true
        implicitHeight: 152
        radius: Theme.radiusLg
        color: Theme.bgElev
        border.width: 1
        border.color: Theme.line

        ColumnLayout {
            anchors.centerIn: parent
            spacing: 10

            IrisIcon {
                Layout.alignment: Qt.AlignHCenter
                name: shelf.loadError.length > 0 ? "info" : "film"
                size: 20
                color: shelf.loadError.length > 0 ? Theme.warn : Theme.tx3
            }

            Text {
                Layout.alignment: Qt.AlignHCenter
                text: shelf.loadError.length > 0 ? ("加载失败：" + shelf.loadError) : "暂无推荐影片"
                color: shelf.loadError.length > 0 ? Theme.warn : Theme.tx2
                font.pixelSize: Theme.fontCaption
            }

            CinemaPillButton {
                Layout.alignment: Qt.AlignHCenter
                buttonHeight: 32
                fontSize: Theme.fontCaption
                text: "刷新重试"
                backdropSource: shelf.backdropSource
                onClicked: shelf.reloadRequested()
            }
        }
    }

    Flow {
        id: posterFlow
        visible: shelf.items.length > 0
        Layout.fillWidth: true
        Layout.preferredHeight: implicitHeight
        spacing: 20
        readonly property int cols: width < 760 ? 4 : (width < 920 ? 5 : 6)
        readonly property real cardWidth: Math.max(130, Math.floor((width - spacing * (cols - 1)) / cols))

        Repeater {
            model: shelf.items
            delegate: MediaPosterCard {
                required property var modelData
                required property int index
                width: posterFlow.cardWidth
                cornerRadius: 12
                posterSource: modelData.posterUrl
                    ? CoreBridge.posterImageUrl(modelData.posterUrl)
                    : (modelData.artworkUrl || "")
                title: modelData.title
                subtitle: modelData.subtitle
                siteName: modelData.site || ""
                latencyMs: -1
                badgeText: modelData.badge || ""
                showScoreOverlay: true
                scoreText: {
                    const s = String(modelData.score || "").trim()
                    if (s.length === 0) return ""
                    return s.indexOf("TMDB") >= 0 ? s : ("TMDB " + s)
                }
                placeholderColor: shelf.pickTone(index)
                onClicked: shelf.cardActivated(modelData)
                onHoveredChanged: function(hovered) {
                    const url = modelData.posterUrl ? String(modelData.posterUrl) : ""
                    const cardKey = shelf.title + ":" + index + ":" + url
                    shelf.cardAmbientHoverChanged(cardKey, url, hovered)
                }
                onContextMenuRequested: function(gx, gy) {
                    shelf.contextMenuRequested(modelData, gx, gy)
                }
            }
        }
    }
}
