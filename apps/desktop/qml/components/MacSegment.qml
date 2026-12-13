pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

Rectangle {
    id: seg
    property var model: []
    property int currentIndex: 0
    property bool compact: false
    property bool forceDark: false
    signal activated(int index)

    readonly property bool dim: forceDark || Theme.dark
    property bool ready: false
    Component.onCompleted: Qt.callLater(() => seg.ready = true)

    implicitWidth: row.implicitWidth + 6
    implicitHeight: (compact ? 26 : 28) + 6
    radius: 11
    color: dim ? Theme.white(0.06) : Theme.ink(0.06)
    border.width: 1
    border.color: Theme.borderSubtle
    readonly property Item activeItem: (currentIndex >= 0 && currentIndex < rep.count) ? rep.itemAt(currentIndex) : null

    Rectangle {
        visible: !seg.dim && thumb.visible
        x: thumb.x; y: thumb.y + 1; width: thumb.width; height: thumb.height; radius: thumb.radius
        color: Qt.rgba(0, 0, 0, 0.08)
    }
    Rectangle {
        id: thumb
        visible: seg.activeItem !== null && seg.activeItem.width > 0
        x: seg.activeItem ? (row.x + seg.activeItem.x) : 3; y: 3
        width: seg.activeItem ? seg.activeItem.width : 0; height: seg.height - 6; radius: 8
        color: seg.dim ? Theme.white(0.14) : "#FFFFFF"
        border.width: seg.dim ? 0 : 1; border.color: Qt.rgba(0, 0, 0, 0.05)
        Behavior on x {
            enabled: seg.ready
            NumberAnimation { duration: Theme.reducedMotion ? 50 : 240; easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline; easing.bezierCurve: Theme.easeSpring }
        }
        Behavior on width {
            enabled: seg.ready
            NumberAnimation { duration: Theme.reducedMotion ? 50 : 240; easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline; easing.bezierCurve: Theme.easeSpring }
        }
    }

    Row {
        id: row
        anchors.verticalCenter: parent.verticalCenter
        x: 3; spacing: 2

        Repeater {
            id: rep
            model: seg.model
            delegate: Item {
                id: item
                required property var modelData
                required property int index
                readonly property bool isObj: typeof modelData === "object" && modelData !== null
                readonly property string itemLabel: isObj
                    ? String(modelData.label ?? modelData.text ?? modelData.title ?? modelData.key ?? "")
                    : String(modelData)
                readonly property bool hasCount: isObj && modelData.count !== undefined && modelData.count !== null
                readonly property bool active: index === seg.currentIndex

                height: seg.compact ? 26 : 28
                width: itemRow.implicitWidth + (seg.compact ? 18 : 24)
                scale: area.pressed && !Theme.reducedMotion ? 0.95 : 1.0
                Behavior on scale { NumberAnimation { duration: 120; easing.type: Easing.OutQuad } }

                Row {
                    id: itemRow
                    anchors.centerIn: parent; spacing: 5
                    Label {
                        anchors.verticalCenter: parent.verticalCenter
                        text: item.itemLabel
                        font.pixelSize: seg.compact ? 12 : 12.5
                        font.weight: item.active ? Font.DemiBold : Font.Medium
                        color: item.active || area.containsMouse
                            ? (seg.dim ? Theme.white(0.96) : Theme.textPrimary)
                            : (seg.dim ? Theme.white(0.68) : Theme.textSecondary)
                        Behavior on color { ColorAnimation { duration: Theme.durFast } }
                    }
                    Label {
                        anchors.verticalCenter: parent.verticalCenter
                        visible: item.hasCount
                        text: item.hasCount ? String(item.modelData.count) : ""
                        font.pixelSize: Theme.caption; font.weight: Font.DemiBold
                        color: item.active ? Theme.accentFg : (seg.dim ? Theme.white(0.48) : Theme.textMuted)
                    }
                }

                MouseArea {
                    id: area
                    anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                    onClicked: {
                        const prev = seg.currentIndex
                        seg.activated(item.index)
                        if (seg.currentIndex === prev && prev !== item.index) seg.currentIndex = item.index
                    }
                }
            }
        }
    }
}
