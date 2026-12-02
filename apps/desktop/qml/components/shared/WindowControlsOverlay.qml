pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

Item {
    id: overlay

    property bool maximized: false
    property bool useLightInk: Theme.darkMode
    property bool shown: true

    signal minimizeRequested()
    signal maximizeRequested()
    signal closeRequested()

    implicitWidth: controlsRow.implicitWidth
    implicitHeight: controlsRow.implicitHeight
    opacity: shown ? 1.0 : 0.0
    visible: opacity > 0.01

    Behavior on opacity {
        NumberAnimation {
            duration: Motion.reduced ? 0 : Theme.durFastMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: Theme.easeAppleCurve
        }
    }

    Row {
        id: controlsRow
        spacing: 7

        WindowControlButton {
            iconName: "win_min"
            Accessible.name: "最小化"
            onClicked: overlay.minimizeRequested()
        }

        WindowControlButton {
            iconName: "win_max"
            Accessible.name: overlay.maximized ? "还原" : "最大化"
            onClicked: overlay.maximizeRequested()
        }

        WindowControlButton {
            iconName: "win_close"
            isClose: true
            Accessible.name: "关闭"
            onClicked: overlay.closeRequested()
        }
    }

    component WindowControlButton: Button {
        id: control
        required property string iconName
        property bool isClose: false

        hoverEnabled: true
        padding: 0
        implicitWidth: 30
        implicitHeight: 30

        HoverHandler { cursorShape: Qt.PointingHandCursor }
        PressScale { pressed: control.down }

        background: Rectangle {
            radius: Theme.radiusSm
            color: !control.hovered && !control.visualFocus
                ? "transparent"
                : (control.isClose
                    ? Theme.err
                    : (overlay.useLightInk ? "#29FFFFFF" : Theme.fill2))

            Behavior on color {
                ColorAnimation {
                    duration: Motion.reduced ? 0 : Theme.durPressMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }

        contentItem: Item {
            implicitWidth: 30
            implicitHeight: 30

            IrisIcon {
                anchors.centerIn: parent
                name: control.iconName
                size: 12
                color: control.isClose && (control.hovered || control.visualFocus)
                    ? "#FFFFFF"
                    : (overlay.useLightInk ? "#F5F7FC" : Theme.tx2)
            }
        }
    }
}
