// Signature Irisoptic Prism gradient bar (.prism-underline / .prism-progress)
// Horizontal optical spectrum gradient (prismStart -> prismMid -> prismEnd) with pill radius
// and progress clamping [0..1]. Keeps `glowing` property for API compatibility.
pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

Item {
    id: root

    property real progress: 1.0
    property bool glowing: false
    property real radius: height / 2

    readonly property real clampedProgress: Math.max(0, Math.min(1, progress))

    implicitWidth: 120
    implicitHeight: 3

    Rectangle {
        id: fillBar
        anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
        width: root.width * root.clampedProgress
        visible: width > 0
        radius: root.radius
        gradient: Gradient {
            orientation: Gradient.Horizontal
            GradientStop { position: 0.0; color: Theme.prismStart }
            GradientStop { position: 0.5; color: Theme.prismMid }
            GradientStop { position: 1.0; color: Theme.prismEnd }
        }
    }
}
