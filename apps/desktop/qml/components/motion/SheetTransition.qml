// API: wrap sheet content in this Item (size it as usual) and bind shown.
// Content stays visible during exit and is disabled as soon as shown is false.
// Shown on construction renders immediately. Set shown after creation to animate entry.
// durationMs, enterOffset, exitOffset, enterScale and exitScale customize the transition.
import QtQuick
import Irisoptic.Desktop

Item {
    id: root
    property bool shown: false
    property int durationMs: Theme.durSheetMs
    property real enterOffset: 12
    property real exitOffset: enterOffset
    property real enterScale: 0.97
    property real exitScale: enterScale
    property real progress: shown ? 1 : 0
    visible: shown || progress > 0
    enabled: shown
    opacity: progress
    scale: 1 + ((shown ? enterScale : exitScale) - 1) * (1 - progress)
    transform: Translate { y: (root.shown ? root.enterOffset : root.exitOffset) * (1 - root.progress) }

    Behavior on progress {
        NumberAnimation {
            duration: Motion.reduced ? 0 : root.durationMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: Theme.easeAppleCurve
        }
    }
}
