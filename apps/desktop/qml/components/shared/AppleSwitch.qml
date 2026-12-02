// iOS-style liquid switch (44x24 default) with smooth Theme.surfaceWell <-> Theme.accent
// track transition and spring-animated elevated white thumb.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import Irisoptic.Desktop

Switch {
    id: root

    property real trackWidth: 44
    property real trackHeight: 24
    property color offColor: Theme.surfaceWell
    property color onColor: Theme.accent
    property real thumbInset: 2

    padding: 0
    hoverEnabled: true
    implicitWidth: trackWidth
    implicitHeight: trackHeight
    opacity: enabled ? 1.0 : 0.48
    background: null
    contentItem: null

    HoverHandler { cursorShape: Qt.PointingHandCursor }

    PressScale {
        pressed: root.down
        hoverScale: 1.03
        pressScale: 0.96
    }

    indicator: Rectangle {
        id: track
        implicitWidth: root.trackWidth
        implicitHeight: root.trackHeight
        radius: height / 2
        x: 0
        y: (root.height - height) / 2
        color: root.checked ? root.onColor : root.offColor
        border.width: root.visualFocus ? 2 : (root.checked ? 0 : 1)
        border.color: root.visualFocus ? Theme.accentLine : Theme.line2

        Behavior on color {
            ColorAnimation {
                duration: Motion.reduced ? 0 : Theme.durFastMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }

        Rectangle {
            id: thumb
            readonly property real thumbSize: Math.max(8, track.height - 2 * root.thumbInset)
            width: thumbSize
            height: thumbSize
            radius: thumbSize / 2
            y: (track.height - height) / 2
            x: root.checked ? (track.width - width - root.thumbInset) : root.thumbInset
            color: "#FFFFFF"

            layer.enabled: true
            layer.effect: MultiEffect {
                shadowEnabled: true
                shadowBlur: 0.35
                shadowVerticalOffset: 2
                shadowColor: "#40000000"
            }

            Behavior on x {
                enabled: !Motion.reduced
                SpringAnimation {
                    spring: Math.max(3.5, Math.min(6.0, Theme.springPillStiffness / 85.0))
                    damping: Math.max(0.20, Math.min(0.48, Theme.springPillDamping / 105.0))
                    epsilon: 0.3
                }
            }
        }
    }
}
