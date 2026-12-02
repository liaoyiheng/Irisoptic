pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root
    property var labels: []
    property int selectedIndex: -1
    property int wrapThreshold: 0
    property bool tabularNums: false
    readonly property bool useWrapChips: wrapThreshold > 0 && labels && labels.length > wrapThreshold
    signal selected(int index)

    implicitHeight: useWrapChips ? Math.min(112, Math.max(36, chipFlow.implicitHeight + 8)) : 36
    implicitWidth: useWrapChips ? Math.max(160, chipFlow.implicitWidth + 8) : options.implicitWidth + 8

    Item {
        anchors.fill: parent
        visible: !root.useWrapChips
        Rectangle { anchors.fill: parent; radius: height / 2; color: "#1AFFFFFF" }
        SlidingPill {
            color: "white"
            targetItem: (!root.useWrapChips && choices.count > 0 && root.selectedIndex >= 0)
                ? choices.itemAt(root.selectedIndex) : null
        }
        RowLayout {
            id: options
            anchors.fill: parent
            anchors.margins: 4
            spacing: 2
            Repeater {
                id: choices
                model: root.useWrapChips ? [] : root.labels
                PlayerHudButton {
                    id: option
                    required property int index
                    required property string modelData
                    Layout.fillWidth: true
                    Layout.minimumWidth: 0
                    Layout.preferredWidth: 1
                    Layout.fillHeight: true
                    horizontalPadding: 4
                    label: modelData
                    darkInk: index === root.selectedIndex
                    onClicked: root.selected(option.index)
                }
            }
        }
    }

    Flickable {
        id: chipScroll
        anchors.fill: parent
        visible: root.useWrapChips
        contentWidth: width
        contentHeight: chipFlow.implicitHeight + 8
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {
            policy: chipScroll.contentHeight > chipScroll.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff
            width: 5
            contentItem: Rectangle { implicitWidth: 5; radius: 2.5; color: "#47FFFFFF" }
        }
        Flow {
            id: chipFlow
            x: 2; y: 4
            width: Math.max(0, chipScroll.width - 10)
            spacing: 6
            Repeater {
                model: root.useWrapChips ? root.labels : []
                Button {
                    id: chip
                    required property int index
                    required property string modelData
                    readonly property bool isSelected: index === root.selectedIndex
                    hoverEnabled: true
                    implicitHeight: 30
                    implicitWidth: Math.min(chipFlow.width, chipLabel.implicitWidth + 22)
                    padding: 0
                    horizontalPadding: 11
                    onClicked: root.selected(chip.index)
                    PressScale { pressed: chip.down; hoverScale: 1.03; pressScale: 0.96 }
                    contentItem: Text {
                        id: chipLabel
                        text: chip.modelData
                        color: chip.isSelected ? "#09090B" : "#E8FFFFFF"
                        font.pixelSize: 12
                        font.weight: chip.isSelected ? Font.DemiBold : Font.Medium
                        font.features: root.tabularNums ? ({ "tnum": 1 }) : ({})
                        elide: Text.ElideRight
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    background: Rectangle {
                        radius: height / 2
                        color: chip.isSelected ? "white" : chip.hovered ? "#2EFFFFFF" : "#1AFFFFFF"
                        border.width: chip.visualFocus ? 1 : 0
                        border.color: "#B3FFFFFF"
                    }
                }
            }
        }
    }
}
