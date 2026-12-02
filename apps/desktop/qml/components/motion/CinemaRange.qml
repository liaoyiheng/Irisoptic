// API: Slider value/from/to/stepSize and moved() work as in Qt Quick Controls.
// Values represent seconds by default. Set timePreviewEnabled false for non-time
// ranges, or override formatTime(value) for a custom time unit/label.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects
import QtQuick.Templates as T
import Irisoptic.Desktop

T.Slider {
    id: root
    property bool timePreviewEnabled: true
    property bool prismFill: false
    function formatTime(value: real): string {
        const seconds = Math.max(0, Math.floor(value))
        const minutes = Math.floor(seconds / 60)
        const remainder = String(seconds % 60).padStart(2, "0")
        return minutes < 60 ? minutes + ":" + remainder
                            : Math.floor(minutes / 60) + ":" + String(minutes % 60).padStart(2, "0") + ":" + remainder
    }
    readonly property real previewPosition: Math.max(0, Math.min(1,
        (hover.point.position.x - leftPadding - thumb.width / 2) / Math.max(1, availableWidth - thumb.width)))
    readonly property real previewValue: valueAt(mirrored ? 1 - previewPosition : previewPosition)

    implicitWidth: 160
    implicitHeight: 24
    hoverEnabled: true
    focusPolicy: Qt.StrongFocus

    background: Rectangle {
        x: root.leftPadding
        y: root.topPadding + (root.availableHeight - height) / 2
        width: root.availableWidth
        height: root.prismFill ? (root.hovered || root.pressed ? 5 : 4) : 3
        radius: height / 2
        color: root.prismFill ? Qt.rgba(1, 1, 1, 0.22) : Qt.rgba(1, 1, 1, 0.26)

        Behavior on height {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durPressMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }

        Rectangle {
            visible: !root.prismFill
            anchors {
                left: parent.left
                top: parent.top
                bottom: parent.bottom
            }
            width: Math.max(0, Math.min(parent.width, parent.width * root.visualPosition))
            radius: parent.radius
            color: "#F5F7FC"
        }

        PrismBar {
            visible: root.prismFill
            anchors.fill: parent
            progress: root.visualPosition
            glowing: root.hovered || root.pressed
            radius: height / 2
        }
    }
    handle: Rectangle {
        id: thumb
        x: root.leftPadding + root.visualPosition * (root.availableWidth - width)
        y: root.topPadding + (root.availableHeight - height) / 2
        implicitWidth: root.prismFill ? 14 : 12
        implicitHeight: root.prismFill ? 14 : 12
        radius: width / 2
        color: root.prismFill ? "#FFFFFF" : "#F5F7FC"
        scale: root.pressed || thumbHover.hovered ? 1.2 : 1
        layer.enabled: true
        layer.effect: MultiEffect {
            shadowEnabled: true
            blurMax: 12
            shadowBlur: 1
            shadowVerticalOffset: 0
            shadowColor: (root.prismFill && (root.pressed || thumbHover.hovered || root.hovered))
                ? Qt.rgba(Theme.prismEnd.r, Theme.prismEnd.g, Theme.prismEnd.b, 0.65)
                : (root.prismFill ? Qt.rgba(1, 1, 1, 0.45) : Qt.rgba(0, 0, 0, 0.35))
        }
        HoverHandler { id: thumbHover; cursorShape: Qt.PointingHandCursor }
        Behavior on scale {
            NumberAnimation {
                duration: Motion.reduced ? 0 : 160
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
    }
    HoverHandler { id: hover; cursorShape: Qt.PointingHandCursor }
    PopoverTransition {
        id: tooltip
        shown: root.timePreviewEnabled && root.hovered
        width: timeLabel.implicitWidth + 16
        height: timeLabel.implicitHeight + 8
        x: Math.min(Math.max(0, root.width - width), Math.max(0, hover.point.position.x - width / 2))
        y: -height - 8
        GlassSurface {
            anchors.fill: parent
            variant: "cinema"
            radius: Theme.radiusMd
            Text {
                id: timeLabel
                anchors.centerIn: parent
                text: root.formatTime(root.previewValue)
                color: "white"
                font.pixelSize: 13
                font.weight: Font.DemiBold
            }
        }
    }
}
