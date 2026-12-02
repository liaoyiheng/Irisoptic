// API: nest inside an Item or set target explicitly. hoverScale, pressScale and
// baseScale configure the active, pressed and resting scales. durPressMs and
// easeApple default to the shared timing and curve. enabled gates feedback.
// For keyboard/gamepad press feedback bind pressed to the host control's pressed state.
import QtQuick
import Irisoptic.Desktop

Item {
    id: root
    property Item target: parent
    property real baseScale: 1
    property real hoverScale: 1.02
    property real pressScale: 0.96
    property int durPressMs: Theme.durPressMs
    property var easeApple: Theme.easeAppleCurve
    property bool pressed: tap.pressed
    readonly property bool hovered: hover.hovered
    property real feedbackScale: !enabled || !target || !target.enabled ? baseScale
                                 : pressed ? baseScale * pressScale
                                 : hovered || target.activeFocus ? baseScale * hoverScale : baseScale

    HoverHandler { id: hover; parent: root.target; enabled: root.enabled && root.target !== null }
    TapHandler {
        id: tap
        parent: root.target
        enabled: root.enabled && root.target !== null
        gesturePolicy: TapHandler.DragThreshold
    }
    Binding {
        target: root.target
        property: "scale"
        value: root.feedbackScale
        when: root.target !== null
    }
    Behavior on feedbackScale {
        NumberAnimation {
            duration: Motion.reduced ? 0 : root.durPressMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: root.easeApple
        }
    }
}
