pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

TextField {
    id: field

    property color fillColor: Theme.surfaceWell

    implicitWidth: 200
    implicitHeight: 36
    leftPadding: 12
    rightPadding: 12
    topPadding: 0
    bottomPadding: 0
    verticalAlignment: TextInput.AlignVCenter
    font.pixelSize: Theme.fontLabel
    color: Theme.tx
    placeholderTextColor: Theme.tx3
    selectionColor: Theme.accentSoft
    selectedTextColor: Theme.tx
    selectByMouse: true

    background: Rectangle {
        implicitWidth: 200
        implicitHeight: 36
        radius: Theme.radiusMd
        color: field.fillColor
        border.width: 1
        border.color: field.activeFocus ? Theme.accentLine : Theme.line

        Behavior on border.color {
            ColorAnimation {
                duration: Motion.reduced ? 0 : Theme.durPressMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
    }
}
