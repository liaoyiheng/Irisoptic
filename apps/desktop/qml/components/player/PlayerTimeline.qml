pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

CinemaRange {
    id: root
    property Item backdropSource: null
    property url posterSource
    property color ambientHue: Theme.cinemaAccent
    property bool isLive: false
    property real introSec: 0
    property real outroSec: 0
    // A cache end time is optional. The loading percentage is not a cache end time.
    property real bufferedUntil: -1
    readonly property bool engaged: hovered || pressed
    readonly property var skipMarks: {
        if (isLive || to <= 60) return []
        var d = to
        var marks = []
        if (introSec > 10 && introSec < d * 0.28) {
            marks.push({ label: "片头", sec: Math.round(introSec) })
        }
        var outroStart = outroSec > 10 ? (d - outroSec) : 0
        if (outroStart > d * 0.72 && outroStart < d - 5) {
            marks.push({ label: "片尾", sec: Math.round(outroStart) })
        }
        return marks
    }

    function markerHintFor(sec: real): string {
        if (isLive || to <= 60) return ""
        if (introSec > 10 && sec >= 0 && sec <= introSec) return "片头"
        var outroStart = outroSec > 10 ? (to - outroSec) : 0
        if (outroStart > 0 && outroStart < to && sec >= outroStart) return "片尾"
        return ""
    }

    function formatHoverTimecode(sec: real): string {
        const total = Math.max(0, Math.floor(sec))
        const h = Math.floor(total / 3600)
        const m = Math.floor((total % 3600) / 60)
        const s = total % 60
        const pad = n => String(n).padStart(2, "0")
        return h > 0 ? (pad(h) + ":" + pad(m) + ":" + pad(s)) : (pad(m) + ":" + pad(s))
    }

    timePreviewEnabled: false
    implicitHeight: 22
    Accessible.name: "播放进度"

    background: Rectangle {
        id: track
        x: root.handle.width / 2
        y: (root.height - height) / 2
        width: Math.max(0, root.width - root.handle.width)
        height: root.engaged && root.enabled ? 7 : 4
        radius: height / 2
        color: "#33FFFFFF"

        Behavior on height {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durPressMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }

        Rectangle {
            visible: root.bufferedUntil >= 0 && root.to > 0
            width: track.width * Math.max(0, Math.min(1, (root.bufferedUntil - root.from) / Math.max(1, root.to - root.from)))
            height: track.height
            radius: track.radius
            color: "#47FFFFFF"
        }

        Rectangle {
            anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
            width: Math.max(0, Math.min(track.width, track.width * root.visualPosition))
            visible: width > 0 && root.enabled
            radius: track.radius
            color: Theme.cinemaAccent
        }

        Repeater {
            model: root.isLive ? [] : root.skipMarks
            Rectangle {
                required property var modelData
                readonly property real markRatio: root.to > 0 ? Math.max(0, Math.min(1, modelData.sec / root.to)) : 0
                x: markRatio * track.width - width / 2
                anchors.verticalCenter: parent.verticalCenter
                width: 2
                height: root.engaged ? 9 : 6
                radius: 1
                color: "#D9FFFFFF"
            }
        }
    }

    handle: Rectangle {
        implicitWidth: 13
        implicitHeight: 13
        radius: width / 2
        x: root.visualPosition * (root.width - width)
        y: (root.height - height) / 2
        visible: root.enabled
        color: "#FFFFFF"
        scale: root.engaged ? 1.18 : 0.88
        opacity: root.engaged ? 1.0 : 0.92

        Behavior on scale {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durPressMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }

        // Lightweight 1px soft outer ring (zero offscreen shadow FBO)
        Rectangle {
            anchors.fill: parent
            anchors.margins: -1
            z: -1
            radius: width / 2
            color: "transparent"
            border.width: 1
            border.color: "#4D000000"
        }
    }

    PopoverTransition {
        id: preview
        shown: root.enabled && root.engaged && !root.isLive
        readonly property real ratio: root.pressed ? root.visualPosition : root.previewPosition
        readonly property real targetSec: root.pressed ? root.value : root.previewValue
        readonly property string hintText: root.markerHintFor(targetSec)
        readonly property real minX: 0
        readonly property real maxX: Math.max(0, root.width - width)
        width: previewRow.implicitWidth + 20
        height: 30
        x: Math.max(minX, Math.min(maxX, ratio * root.width - width / 2))
        y: -height - 10

        GlassSurface {
            anchors.fill: parent
            variant: "playerDock"
            radius: Theme.radiusSm
            backdropSource: root.backdropSource

            Row {
                id: previewRow
                anchors.centerIn: parent
                spacing: 6

                Text {
                    id: timeLabel
                    anchors.verticalCenter: parent.verticalCenter
                    text: root.formatHoverTimecode(preview.targetSec)
                    color: "#F5F7FC"
                    font.pixelSize: 12
                    font.weight: Font.DemiBold
                    font.features: ({ "tnum": 1 })
                }

                Text {
                    anchors.verticalCenter: parent.verticalCenter
                    visible: preview.hintText.length > 0
                    text: preview.hintText
                    color: Theme.cinemaAccent
                    font.pixelSize: 11
                    font.weight: Font.DemiBold
                }
            }
        }
    }
}
