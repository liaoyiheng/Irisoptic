// 1:1 multi-site comparison hairline row with site/line/preferred badge, tnum specs
// + latency ms, "选集 (N) ⌄" glass pill + primary play pill, and 8-column episode drawer.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root

    property string siteName: ""
    property string lineName: ""
    property bool preferred: false
    property string preferredText: "优选线路"
    property string qualityTag: ""
    property string codecTag: ""
    property string bitrateTag: ""
    property int latencyMs: -1
    property string noteText: ""
    property var episodes: []
    property int currentEpisodeIndex: 0
    property bool isResuming: false
    property bool episodesExpanded: false
    property bool showDivider: true
    property Item backdropSource: null

    signal playRequested()
    signal episodePlayRequested(int epIndex, var ep)

    readonly property int episodeCount: episodes ? episodes.length : 0
    readonly property string specSummary: {
        const parts = []
        if (qualityTag.length > 0) parts.push(qualityTag)
        if (codecTag.length > 0) parts.push(codecTag)
        if (bitrateTag.length > 0) parts.push(bitrateTag)
        return parts.join(" · ")
    }

    implicitWidth: 680
    implicitHeight: rowCol.implicitHeight

    function episodeLabel(ep: var, idx: int): string {
        if (typeof ep === "string") return ep
        if (ep && (ep.name || ep.title || ep.label))
            return String(ep.name || ep.title || ep.label)
        return (idx + 1 < 10 ? "0" : "") + (idx + 1)
    }

    ColumnLayout {
        id: rowCol
        anchors { left: parent.left; right: parent.right; top: parent.top }
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.topMargin: 14
            Layout.bottomMargin: 14
            spacing: 16

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 5

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8

                    Rectangle {
                        Layout.preferredWidth: 8
                        Layout.preferredHeight: 8
                        radius: 4
                        color: root.latencyMs < 0 ? Theme.tx3 : (root.latencyMs < 90 ? Theme.ok : Theme.warn)
                    }

                    Text {
                        text: root.siteName
                        color: Theme.tx
                        font.pixelSize: Theme.fontBody
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                    }

                    Text {
                        visible: root.lineName.length > 0
                        Layout.fillWidth: true
                        text: root.lineName
                        color: Theme.tx2
                        font.pixelSize: Theme.fontCaption
                        elide: Text.ElideRight
                    }

                    Rectangle {
                        visible: root.preferred
                        Layout.preferredWidth: prefLabel.implicitWidth + 16
                        Layout.preferredHeight: 22
                        radius: 11
                        color: Theme.accentSoft
                        border.width: 1
                        border.color: Theme.accentLine

                        Text {
                            id: prefLabel
                            anchors.centerIn: parent
                            text: root.preferredText
                            color: Theme.accent
                            font.pixelSize: 11
                            font.weight: Font.DemiBold
                        }
                    }
                }

                RowLayout {
                    Layout.fillWidth: true
                    Layout.leftMargin: 16
                    spacing: 8

                    Text {
                        visible: root.specSummary.length > 0
                        text: root.specSummary
                        color: Theme.tx3
                        font.pixelSize: Theme.fontCaption
                        font.features: ({ "tnum": 1 })
                    }

                    Text {
                        visible: root.latencyMs >= 0
                        text: (root.specSummary.length > 0 ? "·  " : "") + root.latencyMs + " ms"
                        color: root.latencyMs < 90 ? Theme.ok : Theme.warn
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.DemiBold
                        font.features: ({ "tnum": 1 })
                    }

                    Text {
                        visible: root.noteText.length > 0
                        Layout.fillWidth: true
                        text: ((root.specSummary.length > 0 || root.latencyMs >= 0) ? "·  " : "") + root.noteText
                        color: Theme.tx3
                        font.pixelSize: Theme.fontCaption
                        font.features: ({ "tnum": 1 })
                        elide: Text.ElideRight
                    }
                }
            }

            RowLayout {
                spacing: 10

                CinemaPillButton {
                    visible: root.episodeCount > 0
                    variant: "glass"
                    buttonHeight: 36
                    fontSize: Theme.fontCaption
                    text: "选集 (" + root.episodeCount + ")"
                    trailingIconName: "chevD"
                    trailingIconRotation: root.episodesExpanded ? 180 : 0
                    active: root.episodesExpanded
                    backdropSource: root.backdropSource
                    onClicked: root.episodesExpanded = !root.episodesExpanded
                }

                CinemaPillButton {
                    variant: "primary"
                    buttonHeight: 36
                    fontSize: Theme.fontCaption
                    iconName: "play"
                    iconSize: 12
                    text: (root.isResuming && root.episodeCount > 1)
                        ? ("续播第 " + (root.currentEpisodeIndex + 1) + " 集")
                        : "立即播放"
                    onClicked: root.playRequested()
                }
            }
        }

        // Smoothly expanding 8-column episode grid
        Item {
            id: epDrawer
            Layout.fillWidth: true
            Layout.preferredHeight: root.episodesExpanded && root.episodeCount > 0 ? epGrid.implicitHeight + 16 : 0
            clip: true
            opacity: root.episodesExpanded ? 1.0 : 0.0

            Behavior on Layout.preferredHeight {
                enabled: !Motion.reduced
                NumberAnimation {
                    duration: Theme.durMediumMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }

            Behavior on opacity {
                enabled: !Motion.reduced
                NumberAnimation {
                    duration: Theme.durFastMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }

            GridLayout {
                id: epGrid
                anchors { left: parent.left; right: parent.right; top: parent.top; leftMargin: 16; bottomMargin: 16 }
                columns: 8
                columnSpacing: 8
                rowSpacing: 8

                Repeater {
                    model: root.episodes || []
                    delegate: Button {
                        id: epBtn
                        required property var modelData
                        required property int index
                        readonly property bool active: index === root.currentEpisodeIndex

                        Layout.fillWidth: true
                        Layout.preferredWidth: 1
                        Layout.preferredHeight: 36
                        padding: 0
                        hoverEnabled: true
                        text: root.episodeLabel(modelData, index)
                        onClicked: root.episodePlayRequested(index, modelData)

                        PressScale { pressed: epBtn.down; hoverScale: 1.02; pressScale: 0.95 }

                        contentItem: Text {
                            text: epBtn.text
                            horizontalAlignment: Text.AlignHCenter
                            verticalAlignment: Text.AlignVCenter
                            color: epBtn.active ? "#FFFFFF" : Theme.tx
                            font.pixelSize: Theme.fontCaption
                            font.weight: epBtn.active ? Font.DemiBold : Font.Medium
                            font.features: ({ "tnum": 1 })
                            elide: Text.ElideRight
                        }

                        background: Rectangle {
                            radius: Theme.radiusMd
                            color: epBtn.active ? Theme.accent : (epBtn.hovered ? Theme.fill2 : Theme.fill)
                            border.width: epBtn.activeFocus ? 1 : 0
                            border.color: Theme.accentLine

                            Behavior on color {
                                ColorAnimation {
                                    duration: Motion.reduced ? 0 : Theme.durPressMs
                                    easing.type: Easing.BezierSpline
                                    easing.bezierCurve: Theme.easeAppleCurve
                                }
                            }
                        }
                    }
                }
            }
        }

        Rectangle {
            visible: root.showDivider
            Layout.fillWidth: true
            Layout.preferredHeight: 1
            color: Theme.line
        }
    }
}
