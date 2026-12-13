import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

Switch {
    id: control
    property bool forceDark: false
    readonly property bool dim: forceDark || Theme.dark

    implicitWidth: 42 + (text.length ? spacing + contentItem.implicitWidth : 0)
    implicitHeight: 24
    padding: 0
    spacing: 8
    hoverEnabled: true
    opacity: enabled ? 1 : 0.38

    indicator: Rectangle {
        x: control.mirrored ? control.width - width : 0
        y: (control.height - height) / 2
        width: 42
        height: 24
        radius: 12
        color: control.checked ? Theme.accentSolid : (control.dim ? Theme.white(0.20) : Theme.ink(0.18))
        border.width: control.visualFocus ? 2 : (control.checked ? 0 : 1)
        border.color: control.visualFocus ? Theme.focusColor : Theme.borderSubtle
        Behavior on color { ColorAnimation { duration: Theme.durFast } }

        // Soft knob drop shadow
        Rectangle {
            x: knob.x
            y: knob.y + 1.5
            width: 18
            height: 18
            radius: 9
            color: Qt.rgba(0, 0, 0, 0.24)
        }

        Rectangle {
            id: knob
            x: (control.checked !== control.mirrored) ? 21 : 3
            anchors.verticalCenter: parent.verticalCenter
            width: 18
            height: 18
            radius: 9
            color: "#FFFFFF"
            scale: control.down && !Theme.reducedMotion ? 0.94 : 1
            Behavior on x {
                NumberAnimation {
                    duration: Theme.reducedMotion ? 50 : 220
                    easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline
                    easing.bezierCurve: Theme.easeSpring
                }
            }
        }
    }

    contentItem: Label {
        leftPadding: control.text.length && !control.mirrored ? 42 + control.spacing : 0
        rightPadding: control.text.length && control.mirrored ? 42 + control.spacing : 0
        text: control.text
        color: Theme.textPrimary
        verticalAlignment: Text.AlignVCenter
    }
}
