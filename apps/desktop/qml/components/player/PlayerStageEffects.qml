pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

Item {
    id: root
    property bool cinema: false
    property bool hudVisible: false
    property color ambientHue: "transparent"
    readonly property real barHeight: cinema ? height * 0.115 : 0

    CrossfadeBackdrop {
        anchors.fill: parent
        ambientHue: root.ambientHue
    }
    Rectangle {
        anchors.fill: parent
        opacity: root.hudVisible ? 1 : 0.2
        Behavior on opacity {
            NumberAnimation {
                duration: Motion.reduced ? 0 : 2 * Theme.durFastMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
        gradient: Gradient {
            GradientStop { position: 0; color: "#94000000" }
            GradientStop { position: 0.22; color: "transparent" }
            GradientStop { position: 0.66; color: "transparent" }
            GradientStop { position: 1; color: "#C2000000" }
        }
    }
    Repeater {
        model: 2
        Rectangle {
            required property int index
            width: root.width
            anchors.top: index === 0 ? root.top : undefined
            anchors.bottom: index === 1 ? root.bottom : undefined
            color: "black"
            height: Math.max(0, root.barHeight)
            Behavior on height {
                enabled: !Motion.reduced
                SpringAnimation {
                    spring: Math.sqrt(Theme.springBarsStiffness) / 4
                    damping: Theme.springBarsDamping / (2 * Math.sqrt(Theme.springBarsStiffness))
                    epsilon: 0.5
                }
            }
        }
    }
}
