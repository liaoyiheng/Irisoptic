pragma ComponentBehavior: Bound

import QtQuick
import Irisoptic.Desktop

// 1:1 Pure Light-Mode Optical Prism Splash Screen (Static, No Text/Bars/Rings)
Item {
    id: root

    property bool homeReady: false
    property bool active: true
    property int minDisplayMs: 1000
    property int maxDurationMs: 3000
    signal finished()

    property int elapsedMs: 0
    property double startedAtMs: 0
    property bool dismissing: false
    property bool completed: false

    function startDismiss() {
        if (dismissing || completed || !active) return
        dismissing = true
        fadeOutAnim.start()
    }

    function checkCompletion() {
        if (!active || dismissing || completed) return
        if (elapsedMs >= maxDurationMs || (elapsedMs >= minDisplayMs && homeReady)) startDismiss()
    }

    visible: active && !completed
    opacity: 1.0

    Component.onCompleted: {
        if (!active) { completed = true; return }
        startedAtMs = Date.now()
    }
    onActiveChanged: if (!active && !completed) { dismissing = false; completed = true }
    onHomeReadyChanged: checkCompletion()

    Rectangle { anchors.fill: parent; color: "#F6F8FC" }

    Image {
        anchors.fill: parent
        source: "qrc:/icons/splash_wide.jpg"
        fillMode: Image.PreserveAspectCrop
        asynchronous: false
        smooth: true
    }

    MouseArea {
        anchors.fill: parent; enabled: root.visible; hoverEnabled: true; acceptedButtons: Qt.AllButtons
        onWheel: function(wheel) { wheel.accepted = true }
    }

    Timer {
        interval: 50; repeat: true
        running: root.active && !root.dismissing && !root.completed
        onTriggered: {
            var now = Date.now()
            root.elapsedMs = root.startedAtMs > 0 ? Math.max(0, Math.round(now - root.startedAtMs)) : (root.elapsedMs + 50)
            root.checkCompletion()
        }
    }

    Timer {
        interval: Math.max(100, root.maxDurationMs); repeat: false
        running: root.active && !root.dismissing && !root.completed
        onTriggered: { root.elapsedMs = root.maxDurationMs; root.startDismiss() }
    }

    NumberAnimation {
        id: fadeOutAnim
        target: root; property: "opacity"; to: 0.0
        duration: Motion.reduced ? 0 : 350
        easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve
        onFinished: { if (!root.completed) { root.completed = true; root.finished() } }
    }
}
