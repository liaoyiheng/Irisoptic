import QtQuick
import Irisoptic.Desktop

Rectangle {
    id: block
    property bool active: true
    property color baseColor: Theme.dark ? Theme.white(0.08) : Qt.rgba(0, 0, 0, 0.07)
    property color highlightColor: Theme.dark ? Theme.white(0.15) : Qt.rgba(0, 0, 0, 0.13)
    readonly property bool breathing: active && visible && !Theme.reducedMotion

    radius: 12
    color: baseColor

    Binding {
        block.opacity: Theme.reducedMotion ? 0.78 : 1.0
        when: !block.breathing
        restoreMode: Binding.RestoreNone
    }

    SequentialAnimation on opacity {
        running: block.breathing
        loops: Animation.Infinite
        NumberAnimation { from: 1.0; to: 0.55; duration: 700; easing.type: Easing.InOutSine }
        NumberAnimation { from: 0.55; to: 1.0; duration: 700; easing.type: Easing.InOutSine }
    }
}
