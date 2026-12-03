pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: popovers

    property Item backdropSource: null
    property bool compactMode: false
    property bool speedMenuOpen: false
    property bool qualityMenuOpen: false
    property bool hasMultipleQualities: false
    property var speedChoices: [0.5, 0.75, 1.0, 1.25, 1.5, 2.0]
    property real playbackSpeed: 1.0
    property var qualityOptions: []
    property int currentQualityIndex: -1
    property real speedAnchorCenterX: 0
    property real qualityAnchorCenterX: 0

    signal speedSelected(real speed)
    signal qualitySelected(int index)

    function formatSpeed(sp: real): string {
        if (Math.abs(sp - 1.0) < 0.01) return "1.0×"
        if (Math.abs(sp - 2.0) < 0.01) return "2.0×"
        return sp + "×"
    }

    PopoverTransition {
        id: speedPopover
        shown: popovers.speedMenuOpen && !popovers.compactMode
        width: 96
        height: speedCol.implicitHeight + 12
        x: Math.max(8, Math.min(popovers.width - width - 8, popovers.speedAnchorCenterX - width / 2))
        y: -height - 10
        z: 20

        GlassSurface {
            anchors.fill: parent
            variant: "playerDock"
            radius: Theme.radiusMd
            backdropSource: popovers.backdropSource

            Column {
                id: speedCol
                anchors.centerIn: parent
                width: parent.width - 10
                spacing: 2

                Repeater {
                    model: popovers.speedChoices
                    Button {
                        id: spBtn
                        required property real modelData
                        readonly property bool isCurrent: Math.abs(popovers.playbackSpeed - modelData) < 0.01
                        width: speedCol.width
                        height: 30
                        padding: 0
                        hoverEnabled: true
                        onClicked: popovers.speedSelected(spBtn.modelData)
                        HoverHandler { cursorShape: Qt.PointingHandCursor }

                        contentItem: RowLayout {
                            anchors.fill: parent
                            anchors.leftMargin: 10
                            anchors.rightMargin: 10
                            Text {
                                Layout.fillWidth: true
                                text: popovers.formatSpeed(spBtn.modelData)
                                color: spBtn.isCurrent ? Theme.cinemaAccent : (spBtn.hovered ? "#FFFFFF" : "#D9F5F7FC")
                                font.pixelSize: 12
                                font.weight: spBtn.isCurrent ? Font.DemiBold : Font.Medium
                                font.features: ({ "tnum": 1 })
                            }
                            IrisIcon {
                                visible: spBtn.isCurrent
                                name: "check"
                                size: 12
                                color: Theme.cinemaAccent
                            }
                        }
                        background: Rectangle {
                            radius: 7
                            color: spBtn.isCurrent
                                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.16)
                                : (spBtn.hovered ? "#1AFFFFFF" : "transparent")
                        }
                    }
                }
            }
        }
    }

    PopoverTransition {
        id: qualityPopover
        shown: popovers.qualityMenuOpen && !popovers.compactMode && popovers.hasMultipleQualities
        width: 148
        height: qualCol.implicitHeight + 12
        x: Math.max(8, Math.min(popovers.width - width - 8, popovers.qualityAnchorCenterX - width / 2))
        y: -height - 10
        z: 20

        GlassSurface {
            anchors.fill: parent
            variant: "playerDock"
            radius: Theme.radiusMd
            backdropSource: popovers.backdropSource

            Column {
                id: qualCol
                anchors.centerIn: parent
                width: parent.width - 10
                spacing: 2

                Repeater {
                    model: popovers.qualityOptions
                    Button {
                        id: qBtn
                        required property int index
                        required property var modelData
                        readonly property bool isCurrent: index === popovers.currentQualityIndex
                        readonly property string labelText: String((modelData && (modelData.label || modelData.quality)) ? (modelData.label || modelData.quality) : "默认")
                        readonly property string rawFmt: String((modelData && modelData.format) ? modelData.format : "").trim().toUpperCase()
                        readonly property string fmtBadge: rawFmt === "M3U8" ? "HLS" : rawFmt

                        width: qualCol.width
                        height: 32
                        padding: 0
                        hoverEnabled: true
                        onClicked: popovers.qualitySelected(qBtn.index)
                        HoverHandler { cursorShape: Qt.PointingHandCursor }

                        contentItem: RowLayout {
                            anchors.fill: parent
                            anchors.leftMargin: 10
                            anchors.rightMargin: 10
                            spacing: 6
                            Text {
                                Layout.fillWidth: true
                                text: qBtn.labelText
                                color: qBtn.isCurrent ? Theme.cinemaAccent : (qBtn.hovered ? "#FFFFFF" : "#D9F5F7FC")
                                font.pixelSize: 12
                                font.weight: qBtn.isCurrent ? Font.DemiBold : Font.Medium
                                elide: Text.ElideRight
                            }
                            Text {
                                visible: qBtn.fmtBadge.length > 0
                                text: qBtn.fmtBadge
                                color: "#80F5F7FC"
                                font.pixelSize: 10
                                font.weight: Font.Medium
                            }
                            IrisIcon {
                                visible: qBtn.isCurrent
                                name: "check"
                                size: 12
                                color: Theme.cinemaAccent
                            }
                        }
                        background: Rectangle {
                            radius: 7
                            color: qBtn.isCurrent
                                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.16)
                                : (qBtn.hovered ? "#1AFFFFFF" : "transparent")
                        }
                    }
                }
            }
        }
    }
}
