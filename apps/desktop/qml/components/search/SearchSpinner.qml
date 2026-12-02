pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Shapes
import Irisoptic.Desktop

Item {
    id: spinner
    property color color: Theme.accent
    property bool running: visible
    property bool refresh: false
    implicitWidth: 16
    implicitHeight: 16

    RotationAnimator on rotation {
        from: 0
        to: 360
        duration: Theme.durSpinMs
        loops: Animation.Infinite
        running: spinner.running && spinner.visible && !Motion.reduced
    }

    IrisIcon {
        anchors.centerIn: parent
        visible: spinner.refresh
        name: "refresh"
        size: Math.min(spinner.width, spinner.height)
        color: spinner.color
    }

    Shape {
        anchors.fill: parent
        visible: !spinner.refresh
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            strokeColor: spinner.color
            strokeWidth: 1.7
            capStyle: ShapePath.RoundCap
            fillColor: "transparent"
            PathAngleArc {
                centerX: spinner.width / 2
                centerY: spinner.height / 2
                radiusX: Math.max(0, centerX - 2)
                radiusY: Math.max(0, centerY - 2)
                startAngle: -90
                sweepAngle: 270
            }
        }
    }
}
