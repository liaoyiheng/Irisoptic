pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

Item {
    id: overlay
    required property var items
    property bool playing: false
    property bool showMessages: true
    property int fontSize: 19
    property var seen: []
    clip: true

    function key(message) {
        return JSON.stringify([message.receivedAtMs, message.sender, message.text, message.colorRgb])
    }
    function ingest() {
        if (!visible || !showMessages || Theme.reducedMotion) return
        const batch = (items || []).slice(-12)
        const next = batch.map(message => key(message))
        if (playing) {
            for (let i = 0; i < batch.length; ++i) {
                if (seen.includes(next[i]) || !batch[i].text) continue
                for (let lane = 0; lane < lanes.count; ++lane) {
                    const slot = lanes.itemAt(lane) as DanmakuLane
                    if (!slot || slot.y + slot.height > height || slot.text) continue
                    slot.launch(batch[i])
                    break
                }
            }
        }
        seen = next
    }
    function reset() {
        for (let i = 0; i < lanes.count; ++i) (lanes.itemAt(i) as DanmakuLane)?.clear()
        seen = []
    }
    onItemsChanged: {
        if (!items?.length) reset()
        else ingest()
    }
    onVisibleChanged: if (visible) ingest(); else reset()
    onShowMessagesChanged: if (showMessages) ingest(); else reset()
    Connections {
        target: Theme
        function onReducedMotionChanged() { overlay.reset(); overlay.ingest() }
    }
    Component.onCompleted: ingest()

    Repeater { id: lanes; model: 4; delegate: DanmakuLane {} }
    component DanmakuLane: Text {
        id: message
        required property int index
        x: overlay.width
        y: 12 + index * (overlay.fontSize + 9)
        visible: !!text && overlay.showMessages && !Theme.reducedMotion
        font.pixelSize: overlay.fontSize; font.weight: Font.DemiBold
        textFormat: Text.PlainText; style: Text.Outline; styleColor: "#09090B"
        function launch(item) {
            text = item.text
            const rgb = item.colorRgb
            color = typeof rgb === "number" ? Qt.rgba((rgb >> 16 & 255) / 255, (rgb >> 8 & 255) / 255,
                (rgb & 255) / 255, 1) : "white"
            motion.restart()
        }
        function clear() { motion.stop(); text = "" }
        NumberAnimation {
            id: motion
            target: message; property: "x"
            from: overlay.width; to: -message.width
            duration: Math.max(4500, Math.round((overlay.width + message.width) * 7))
            paused: running && !overlay.playing
            onFinished: message.text = ""
        }
    }
    Text {
        anchors.horizontalCenter: parent.horizontalCenter
        y: 12; width: Math.max(0, Math.min(implicitWidth, overlay.width - 24))
        visible: overlay.showMessages && Theme.reducedMotion && !!text
        text: overlay.items?.[overlay.items.length - 1]?.text || ""
        textFormat: Text.PlainText; elide: Text.ElideRight
        font.pixelSize: overlay.fontSize; color: "white"; style: Text.Outline; styleColor: "#09090B"
    }
}
