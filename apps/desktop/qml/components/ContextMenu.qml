pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Popup {
    id: menu
    property var items: []
    property point origin: Qt.point(0, 0)
    readonly property int viewportMargin: 8
    readonly property real computedWidth: {
        let maxW = 160
        for (let i = 0; i < items.length; ++i) {
            const it = items[i]
            if (!it || it.separator) continue
            const txt = String(it.text || it.label || "")
            const sc = String(it.shortcut || "")
            maxW = Math.max(maxW, 44 + txt.length * 13 + (sc ? sc.length * 8 + 18 : 0))
        }
        return maxW
    }

    modal: true; focus: true
    closePolicy: Popup.CloseOnPressOutside | Popup.CloseOnEscape
    width: Math.min(parent ? parent.width - 2 * viewportMargin : 248, Math.max(184, Math.min(248, computedWidth + 2 * padding)))
    height: Math.min(rows.implicitHeight + 2 * padding, parent ? parent.height - 2 * viewportMargin : 360)
    padding: 6
    x: {
        const pw = parent ? parent.width : 800
        return Math.max(viewportMargin, Math.min(origin.x + width <= pw - viewportMargin ? origin.x : origin.x - width, pw - width - viewportMargin))
    }
    y: {
        const ph = parent ? parent.height : 600
        return Math.max(viewportMargin, Math.min(origin.y + height <= ph - viewportMargin ? origin.y : origin.y - height, ph - height - viewportMargin))
    }

    function showAt(x, y, entries) {
        if (!entries || !entries.length) return
        origin = Qt.point(x, y)
        items = entries
        if (scroll.contentItem) scroll.contentItem.contentY = 0
        open()
    }
    function activate(entry) {
        close()
        if (typeof entry.action === "function") entry.action()
        else if (typeof entry.callback === "function") entry.callback()
    }

    enter: Transition {
        ParallelAnimation {
            NumberAnimation { property: "opacity"; from: 0; to: 1; duration: Theme.reducedMotion ? 0 : 130 }
            NumberAnimation {
                property: "scale"; from: Theme.reducedMotion ? 1 : 0.95; to: 1
                duration: Theme.reducedMotion ? 0 : 150; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeLiquid
            }
        }
    }
    background: LiquidGlassPanel { radius: 16; baseColor: Theme.elevated }
    contentItem: ScrollView {
        id: scroll
        clip: true; contentWidth: availableWidth
        ScrollBar.horizontal.policy: ScrollBar.AlwaysOff
        Column {
            id: rows
            width: scroll.availableWidth; spacing: 2
            Repeater {
                model: menu.items
                delegate: Item {
                    id: row
                    required property var modelData
                    readonly property bool isSep: Boolean(modelData && modelData.separator)
                    readonly property bool isDanger: Boolean(modelData && modelData.danger)
                    readonly property string iconKey: modelData ? (modelData.icon || modelData.iconName || "") : ""
                    readonly property string itemText: modelData ? (modelData.text || modelData.label || "") : ""
                    readonly property string shortcutText: modelData ? (modelData.shortcut || "") : ""
                    width: rows.width
                    implicitHeight: isSep ? 9 : 32

                    Rectangle {
                        visible: row.isSep
                        anchors.verticalCenter: parent.verticalCenter; x: 6; width: parent.width - 12; height: 1; color: Theme.edge
                    }
                    AbstractButton {
                        id: btn
                        visible: !row.isSep
                        anchors.fill: parent
                        hoverEnabled: true
                        enabled: !row.modelData || row.modelData.enabled !== false
                        opacity: enabled ? 1 : 0.4
                        onClicked: menu.activate(row.modelData)
                        background: Rectangle {
                            radius: 10
                            color: btn.hovered && btn.enabled ? (row.isDanger ? Theme.errorBg : Theme.accentTint) : "transparent"
                        }
                        contentItem: RowLayout {
                            anchors.fill: parent; anchors.leftMargin: 10; anchors.rightMargin: 10; spacing: 9
                            IrisIcon {
                                visible: row.iconKey.length > 0; name: row.iconKey; size: 15
                                color: row.isDanger ? Theme.errorFg : (btn.hovered && btn.enabled ? Theme.accentFg : Theme.textSecondary)
                            }
                            Label {
                                Layout.fillWidth: true; text: row.itemText; font.pixelSize: 13; font.weight: Font.Medium; elide: Text.ElideRight
                                color: row.isDanger ? Theme.errorFg : (btn.hovered && btn.enabled ? Theme.accentFg : Theme.textPrimary)
                            }
                            Label {
                                visible: row.shortcutText.length > 0; text: row.shortcutText; font.family: "Consolas"; font.pixelSize: 11
                                color: btn.hovered && btn.enabled ? (row.isDanger ? Theme.errorFg : Theme.accentFg) : Theme.textMuted
                            }
                        }
                    }
                }
            }
        }
    }
}
