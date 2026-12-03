pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

ColumnLayout {
    id: cwSection

    property var items: []
    property Item backdropSource: null
    property var tonePalette: Theme.darkMode
        ? ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]
        : ["#E6EAF2", "#E2E7F0", "#EAECEF", "#E4E9F2"]

    signal itemActivated(var item)
    signal cardAmbientHoverChanged(string cardKey, string imageUrl, bool hovered)
    signal contextMenuRequested(var item, real gx, real gy)

    Layout.fillWidth: true
    spacing: 14

    function pickTone(idx) {
        return tonePalette[idx % tonePalette.length]
    }

    HomeSectionHeader {
        Layout.fillWidth: true
        title: "继续观看"
    }

    Item {
        id: cwTrackBox
        Layout.fillWidth: true
        Layout.preferredHeight: cwTrack.height

        readonly property bool hasOverflow: cwTrack.contentWidth > cwTrack.width + 2
        readonly property bool canScrollLeft: cwTrack.contentX > 2
        readonly property bool canScrollRight: cwTrack.contentX < (cwTrack.contentWidth - cwTrack.width - 2)
        readonly property real pageStep: Math.max(cwRow.cardWidth + cwRow.spacing, Math.floor(cwTrack.width * 0.72))

        function scrollBy(delta) {
            const maxX = Math.max(0, cwTrack.contentWidth - cwTrack.width)
            const targetX = Math.max(0, Math.min(maxX, cwTrack.contentX + delta))
            if (Motion.reduced) {
                cwTrack.contentX = targetX
            } else {
                cwScrollAnim.stop()
                cwScrollAnim.from = cwTrack.contentX
                cwScrollAnim.to = targetX
                cwScrollAnim.start()
            }
        }

        HoverHandler { id: cwAreaHover }

        NumberAnimation {
            id: cwScrollAnim
            target: cwTrack
            property: "contentX"
            duration: Theme.durProgressMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: Theme.easeAppleCurve
        }

        Flickable {
            id: cwTrack
            width: parent.width
            height: cwRow.implicitHeight + 12
            contentWidth: cwRow.implicitWidth
            contentHeight: cwRow.implicitHeight + 12
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.horizontal: ScrollBar { policy: ScrollBar.AsNeeded; height: 4 }

            Row {
                id: cwRow
                y: 6
                spacing: 20
                readonly property real cardWidth: Math.max(240, Math.floor((cwTrack.width - spacing * 3) / 4))

                Repeater {
                    model: cwSection.items
                    delegate: ContinueWideCard {
                        required property var modelData
                        required property int index
                        width: cwRow.cardWidth
                        cornerRadius: Theme.radiusXl
                        backdropSource: cwSection.backdropSource
                        imageSource: modelData.artworkUrl || CoreBridge.posterImageUrl(modelData.posterUrl)
                        title: modelData.title
                        subtitle: modelData.subtitle || modelData.site
                        episodeLabel: modelData.episodeLabel
                        remainingText: modelData.remaining
                        progress: modelData.progress
                        placeholderColor: cwSection.pickTone(index)
                        onClicked: cwSection.itemActivated(modelData)
                        onHoveredChanged: function(hovered) {
                            const url = modelData.artworkUrl ? String(modelData.artworkUrl)
                                : (modelData.posterUrl ? String(modelData.posterUrl) : "")
                            const cardKey = "cw:" + index + ":" + url
                            cwSection.cardAmbientHoverChanged(cardKey, url, hovered)
                        }
                        onContextMenuRequested: function(gx, gy) {
                            cwSection.contextMenuRequested(modelData, gx, gy)
                        }
                    }
                }
            }
        }

        Rectangle {
            anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
            width: 20
            z: 2
            visible: opacity > 0.01
            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollLeft ? 1.0 : 0.0
            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
            gradient: Gradient {
                orientation: Gradient.Horizontal
                GradientStop { position: 0.0; color: Qt.alpha(Theme.bg, 0.72) }
                GradientStop { position: 1.0; color: "transparent" }
            }
        }

        Rectangle {
            anchors { right: parent.right; top: parent.top; bottom: parent.bottom }
            width: 20
            z: 2
            visible: opacity > 0.01
            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollRight ? 1.0 : 0.0
            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
            gradient: Gradient {
                orientation: Gradient.Horizontal
                GradientStop { position: 0.0; color: "transparent" }
                GradientStop { position: 1.0; color: Qt.alpha(Theme.bg, 0.72) }
            }
        }

        CinemaPillButton {
            id: cwPrevBtn
            anchors { left: parent.left; leftMargin: 8 }
            y: 6 + Math.max(0, Math.round((cwRow.cardWidth * 9 / 16) / 2) - 18)
            z: 3
            variant: "circle"
            glassVariant: Theme.darkMode ? "cinema" : "surface"
            buttonHeight: 36
            iconName: "chevL"
            iconSize: 16
            backdropSource: cwSection.backdropSource
            visible: opacity > 0.01
            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollLeft && (cwAreaHover.hovered || hovered) ? 1.0 : 0.0
            Accessible.name: "向左翻页"
            onClicked: cwTrackBox.scrollBy(-cwTrackBox.pageStep)
            HoverHandler { cursorShape: Qt.PointingHandCursor }
            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
        }

        CinemaPillButton {
            id: cwNextBtn
            anchors { right: parent.right; rightMargin: 8 }
            y: 6 + Math.max(0, Math.round((cwRow.cardWidth * 9 / 16) / 2) - 18)
            z: 3
            variant: "circle"
            glassVariant: Theme.darkMode ? "cinema" : "surface"
            buttonHeight: 36
            iconName: "chevR"
            iconSize: 16
            backdropSource: cwSection.backdropSource
            visible: opacity > 0.01
            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollRight && (cwAreaHover.hovered || hovered) ? 1.0 : 0.0
            Accessible.name: "向右翻页"
            onClicked: cwTrackBox.scrollBy(cwTrackBox.pageStep)
            HoverHandler { cursorShape: Qt.PointingHandCursor }
            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
        }
    }
}
