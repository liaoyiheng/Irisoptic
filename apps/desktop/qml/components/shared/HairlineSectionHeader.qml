// Prototype section header with bold title, optional subtitle, and right
// action text/icon link or custom action slot.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root

    property string title: ""
    property string subtitle: ""
    property string actionText: ""
    property string actionIcon: ""
    property color titleColor: Theme.tx
    property color actionColor: Theme.accent
    property bool showBottomLine: false

    default property alias actionSlot: customActionSlot.data

    signal actionClicked()

    implicitWidth: 320
    implicitHeight: headerCol.implicitHeight

    ColumnLayout {
        id: headerCol
        anchors { left: parent.left; right: parent.right; top: parent.top }
        spacing: 10

        RowLayout {
            Layout.fillWidth: true
            spacing: 12

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 3

                Text {
                    Layout.fillWidth: true
                    text: root.title
                    color: root.titleColor
                    font.pixelSize: Theme.fontSectionTitle
                    font.weight: Font.Bold
                    font.letterSpacing: -0.35
                    elide: Text.ElideRight
                }

                Text {
                    visible: root.subtitle.length > 0
                    Layout.fillWidth: true
                    text: root.subtitle
                    color: Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    font.weight: Font.Normal
                    elide: Text.ElideRight
                }
            }

            RowLayout {
                id: customActionSlot
                visible: children.length > 0
                spacing: 8
            }

            Item {
                id: actionBtn
                visible: root.actionText.length > 0
                Layout.preferredWidth: actionRow.implicitWidth + 12
                Layout.preferredHeight: 28

                PressScale {
                    target: actionBtn
                    pressed: actionMouse.pressed
                    hoverScale: 1.03
                    pressScale: 0.96
                }

                HoverHandler { id: actionHover }

                MouseArea {
                    id: actionMouse
                    anchors.fill: parent
                    cursorShape: Qt.PointingHandCursor
                    onClicked: root.actionClicked()
                }

                Row {
                    id: actionRow
                    anchors.centerIn: parent
                    spacing: 5
                    opacity: actionHover.hovered ? 0.82 : 1.0

                    Behavior on opacity {
                        NumberAnimation {
                            duration: Motion.reduced ? 0 : Theme.durPressMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }

                    IrisIcon {
                        visible: root.actionIcon.length > 0
                        anchors.verticalCenter: parent.verticalCenter
                        name: root.actionIcon
                        size: 14
                        color: root.actionColor
                    }

                    Text {
                        anchors.verticalCenter: parent.verticalCenter
                        text: root.actionText
                        color: root.actionColor
                        font.pixelSize: Theme.fontLabel
                        font.weight: Font.Medium
                    }
                }
            }
        }

        Rectangle {
            visible: root.showBottomLine
            Layout.fillWidth: true
            Layout.preferredHeight: 1
            color: Theme.line
        }
    }
}
