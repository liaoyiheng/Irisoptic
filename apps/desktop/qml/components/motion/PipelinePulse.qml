// API: overlay this visual on a pipeline track (stages: []) or render a full
// 4-stage optical diagnostic bar when stages is provided:
// [{ label/name, detail, status: "ok"|"busy"|"err"|"idle" }].
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root
    property bool running: true
    property color bandColor: Theme.accent
    property real bandWidth: width / 2
    property real progress: 0
    property real intensity: 0
    property var stages: []
    property bool compact: false

    readonly property bool hasStages: Boolean(stages && stages.length > 0)
    readonly property int cycleMs: Motion.reduced ? 0 : Theme.durPulseMs
    readonly property bool animateSweep: running && !Motion.reduced

    implicitWidth: hasStages ? stagesRow.implicitWidth : 120
    implicitHeight: hasStages ? stagesRow.implicitHeight : 4
    clip: !hasStages
    visible: hasStages || (running && !Motion.reduced)

    function stageStatus(item: var): string {
        if (!item) return "idle"
        if (item.status !== undefined && item.status !== null) return String(item.status)
        if (item.err) return "err"
        if (item.busy) return "busy"
        if (item.ok) return "ok"
        return "idle"
    }

    function statusTone(st: string): color {
        if (st === "ok") return Theme.ok
        if (st === "busy") return Theme.accent
        if (st === "err") return Theme.err
        return Theme.tx3
    }

    function statusGlyph(st: string): string {
        if (st === "ok") return "✓"
        if (st === "busy") return "…"
        if (st === "err") return "!"
        return "·"
    }

    // Track-overlay sweep mode (backward-compatible default when stages is empty)
    Rectangle {
        visible: !root.hasStages
        width: root.bandWidth
        height: root.height
        radius: height / 2
        x: (-1 + 4.2 * root.progress) * width
        color: root.bandColor
        opacity: root.intensity
    }

    // 4-stage optical light-flow diagnostic mode
    RowLayout {
        id: stagesRow
        visible: root.hasStages
        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter }
        spacing: root.compact ? 6 : 10

        Repeater {
            model: root.hasStages ? root.stages : []
            delegate: RowLayout {
                id: seg
                required property var modelData
                required property int index
                readonly property string st: root.stageStatus(modelData)
                readonly property color tone: root.statusTone(st)
                readonly property string labelText: String((modelData && (modelData.label || modelData.name)) || "")
                readonly property string detailText: String((modelData && modelData.detail) || "")

                Layout.fillWidth: true
                spacing: 8

                Rectangle {
                    Layout.preferredWidth: root.compact ? 20 : 24
                    Layout.preferredHeight: root.compact ? 20 : 24
                    radius: width / 2
                    color: Qt.rgba(seg.tone.r, seg.tone.g, seg.tone.b, seg.st === "idle" ? 0.14 : 0.22)
                    border.width: seg.st === "busy" ? 1 : 0
                    border.color: seg.tone

                    Text {
                        anchors.centerIn: parent
                        text: root.statusGlyph(seg.st)
                        color: seg.tone
                        font.pixelSize: root.compact ? 11 : 12
                        font.bold: true
                    }
                }

                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 1

                    Text {
                        Layout.fillWidth: true
                        text: seg.labelText
                        color: seg.st === "idle" ? Theme.tx2 : Theme.tx
                        font.pixelSize: root.compact ? Theme.fontMicro : Theme.fontCaption
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                    }

                    Text {
                        visible: seg.detailText.length > 0
                        Layout.fillWidth: true
                        text: seg.detailText
                        color: seg.st === "err" ? Theme.err : Theme.tx3
                        font.pixelSize: 11
                        font.features: ({ "tnum": 1 })
                        elide: Text.ElideRight
                    }
                }

                Item {
                    visible: seg.index < (root.stages ? root.stages.length - 1 : 0)
                    Layout.preferredWidth: root.compact ? 18 : 28
                    Layout.preferredHeight: 2
                    clip: true

                    Rectangle {
                        anchors.fill: parent
                        radius: 1
                        color: Theme.line2
                    }

                    Rectangle {
                        visible: root.animateSweep && seg.st !== "err"
                        width: Math.max(10, parent.width * 0.5)
                        height: parent.height
                        radius: 1
                        x: (-1 + 4.2 * root.progress) * width
                        color: seg.st === "ok" ? Theme.ok : root.bandColor
                        opacity: root.intensity
                    }
                }
            }
        }
    }

    ParallelAnimation {
        running: root.animateSweep
        loops: Animation.Infinite
        NumberAnimation {
            target: root
            property: "progress"
            from: 0
            to: 1
            duration: root.cycleMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: Theme.easeAppleCurve
        }
        SequentialAnimation {
            NumberAnimation {
                target: root
                property: "intensity"
                from: 0
                to: 1
                duration: Math.round(root.cycleMs * 0.3)
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
            PauseAnimation { duration: Math.round(root.cycleMs * 0.4) }
            NumberAnimation {
                target: root
                property: "intensity"
                from: 1
                to: 0
                duration: Math.round(root.cycleMs * 0.3)
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
    }
}
