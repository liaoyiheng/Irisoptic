pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: scrim
    property bool shown: false
    property Item backdropSource: null
    signal dismissed()

    opacity: shown ? 1 : 0
    visible: shown || opacity > 0
    enabled: shown

    Behavior on opacity {
        NumberAnimation {
            duration: Motion.reduced ? 0 : Theme.durOverlayMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: Theme.easeAppleCurve
        }
    }

    Loader {
        anchors.fill: parent
        active: scrim.visible && scrim.backdropSource !== null
        sourceComponent: Item {
            ShaderEffectSource {
                id: backdropSample
                visible: false
                sourceItem: scrim.backdropSource
                sourceRect: scrim.mapToItem(scrim.backdropSource, 0, 0, scrim.width, scrim.height)
            }
            MultiEffect {
                anchors.fill: parent
                source: backdropSample
                autoPaddingEnabled: false
                blurEnabled: true
                blurMax: Theme.glassSurfaceBlurPx / 2
                blur: 1
            }
        }
    }

    Rectangle { anchors.fill: parent; color: Qt.rgba(0, 0, 0, 0.45) }

    MouseArea {
        anchors.fill: parent
        onClicked: scrim.dismissed()
        onWheel: function(wheel) { wheel.accepted = true }
    }
}
