pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import QtQuick.Layouts
import Irisoptic.Desktop

Button {
    id: root
    property string iconName: ""
    property string label: ""
    property int iconSize: label.length > 0 ? 14 : 16
    property int fontSize: 12
    property bool selected: false
    property bool solid: false
    property bool darkInk: solid || selected
    property Item backdropSource: null
    property bool glass: false

    readonly property color inkColor: root.darkInk ? "#0B0D14" : "#F5F7FC"

    text: label
    implicitWidth: Math.max(implicitHeight, implicitContentWidth + 2 * horizontalPadding)
    implicitHeight: 34
    horizontalPadding: label.length > 0 ? 12 : 0
    verticalPadding: 0
    hoverEnabled: true
    Accessible.name: label
    PressScale { pressed: root.down; hoverScale: 1.04; pressScale: 0.96 }

    contentItem: RowLayout {
        spacing: 5
        IrisIcon {
            visible: root.iconName.length > 0
            name: root.iconName
            size: root.iconSize
            color: root.inkColor
            Layout.alignment: Qt.AlignHCenter
        }
        Text {
            visible: root.label.length > 0
            Layout.fillWidth: true
            Layout.minimumWidth: 0
            horizontalAlignment: Text.AlignHCenter
            elide: Text.ElideRight
            text: root.label
            color: root.inkColor
            font.pixelSize: root.fontSize
            font.weight: (root.solid || root.selected || root.darkInk) ? Font.DemiBold : Font.Medium
            font.features: ({ "tnum": 1 })
        }
    }
    background: Item {
        // .btn-primary-cinema subtle prism halo for solid primary transport button
        Rectangle {
            anchors.fill: parent
            anchors.margins: root.hovered ? -2 : -1.5
            visible: root.solid
            radius: height / 2
            opacity: root.hovered ? 0.64 : 0.38
            gradient: Gradient {
                orientation: Gradient.Horizontal
                GradientStop { position: 0.0; color: Theme.prismStart }
                GradientStop { position: 1.0; color: Theme.prismEnd }
            }
            Behavior on opacity {
                NumberAnimation {
                    duration: Motion.reduced ? 0 : Theme.durFastMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }
        GlassSurface {
            anchors.fill: parent
            visible: root.glass && !root.solid && !root.selected
            variant: "playerDock"
            radius: height / 2
            backdropSource: root.backdropSource
        }
        Rectangle {
            anchors.fill: parent
            radius: height / 2
            color: (root.solid || root.selected) ? "#FFFFFF"
                : root.hovered ? "#22FFFFFF" : "transparent"
            border.width: root.visualFocus ? 1.5 : (root.solid ? 1 : 0)
            border.color: root.visualFocus
                ? Theme.cinemaAccent
                : (root.solid ? "#EBFFFFFF" : "transparent")
            layer.enabled: root.solid
            layer.effect: MultiEffect {
                shadowEnabled: true
                shadowBlur: 0.72
                shadowVerticalOffset: 4
                shadowColor: root.hovered
                    ? Qt.rgba(Theme.prismEnd.r, Theme.prismEnd.g, Theme.prismEnd.b, 0.48)
                    : "#8C000000"
            }
        }
    }
}
