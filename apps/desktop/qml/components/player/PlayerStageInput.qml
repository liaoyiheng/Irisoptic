import QtQuick

MouseArea {
    id: root
    property bool showCursor: true
    property int brightness: 0
    property real volume: 0
    property int edge: 0
    property real startY: 0
    property real startValue: 0
    property bool adjusting: false
    readonly property int dragThreshold: 10
    signal wakeRequested()
    signal singleTap()
    signal doubleTap(int seconds)
    signal doubleTapFullscreen()
    signal brightnessRequested(int value)
    signal volumeRequested(int value)
    signal wheelVolumeDelta(int delta)

    hoverEnabled: true
    acceptedButtons: Qt.LeftButton
    cursorShape: showCursor ? Qt.ArrowCursor : Qt.BlankCursor
    onPressed: mouse => {
        edge = mouse.x < width * 0.16 ? -1 : mouse.x > width * 0.84 ? 1 : 0
        startY = mouse.y
        startValue = edge < 0 ? brightness : volume
        adjusting = false
    }
    onPositionChanged: mouse => {
        wakeRequested()
        if (!pressed || edge === 0 || (!adjusting && Math.abs(mouse.y - startY) < dragThreshold)) return
        adjusting = true
        const value = Math.round(startValue + (startY - mouse.y) * 0.45)
        if (edge < 0) brightnessRequested(Math.max(-100, Math.min(100, value)))
        else volumeRequested(Math.max(0, Math.min(100, value)))
    }
    onClicked: if (!adjusting) singleTap()
    onDoubleClicked: mouse => {
        if (mouse.x < width * 0.25) doubleTap(-10)
        else if (mouse.x > width * 0.75) doubleTap(10)
        else doubleTapFullscreen()
    }
    onWheel: wheel => {
        if (wheel.angleDelta.y === 0) return
        wakeRequested()
        wheelVolumeDelta(wheel.angleDelta.y > 0 ? 5 : -5)
        wheel.accepted = true
    }
}
