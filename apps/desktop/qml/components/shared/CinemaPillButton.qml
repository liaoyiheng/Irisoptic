// Optical Prism pill button supporting "primary", "cinema", "frosted", "glass",
// and "circle" variants with built-in PressScale (hover 1.03 / press 0.97 / 150ms).
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import Irisoptic.Desktop

Button {
    id: root

    // "primary" | "cinema" | "frosted" | "glass" | "circle"
    property string variant: "glass"
    property string iconName: ""
    property int iconSize: variant === "circle" ? 16 : 14
    property string trailingIconName: ""
    property real trailingIconRotation: 0
    property bool cinemaContrast: false
    property Item backdropSource: null
    property string glassVariant: variant === "frosted" ? "cinema" : "surface"
    property int buttonHeight: variant === "circle" ? 36 : 38
    property int fontSize: (variant === "primary" || variant === "cinema") ? Theme.fontBody : Theme.fontLabel
    property int fontWeight: (variant === "primary" || variant === "cinema") ? Font.DemiBold : Font.Medium
    property bool active: false

    readonly property bool isPrimary: variant === "primary"
    readonly property bool isCinema: variant === "cinema"
    readonly property bool isFrosted: variant === "frosted"
    readonly property bool isCircle: variant === "circle"
    readonly property bool isSolidPill: isPrimary || isCinema
    readonly property bool isDarkGlass: isFrosted || glassVariant === "cinema" || glassVariant === "playerDock"
    readonly property color inkColor: {
        if (isCinema) return "#0B0D14"
        if (isPrimary) return cinemaContrast ? "#090A0E" : Theme.priTx
        if (isFrosted || (isCircle && (glassVariant === "cinema" || glassVariant === "playerDock"))) return "#F5F7FC"
        return active ? Theme.accent : Theme.tx
    }

    hoverEnabled: true
    padding: 0
    leftPadding: isCircle ? 0 : (isSolidPill ? 20 : 14)
    rightPadding: isCircle ? 0 : (isSolidPill ? 20 : 14)
    implicitWidth: isCircle ? buttonHeight : Math.max(buttonHeight, contentRow.implicitWidth + leftPadding + rightPadding)
    implicitHeight: buttonHeight
    opacity: enabled ? 1.0 : 0.48

    PressScale {
        pressed: root.down
        hoverScale: 1.03
        pressScale: 0.97
        durPressMs: Theme.durPressMs
    }

    contentItem: Item {
        implicitWidth: contentRow.implicitWidth
        implicitHeight: contentRow.implicitHeight

        Row {
            id: contentRow
            anchors.centerIn: parent
            spacing: 8

            IrisIcon {
                visible: root.iconName.length > 0
                anchors.verticalCenter: parent.verticalCenter
                name: root.iconName
                size: root.iconSize
                color: root.inkColor
            }

            Text {
                visible: !root.isCircle && root.text.length > 0
                anchors.verticalCenter: parent.verticalCenter
                text: root.text
                color: root.inkColor
                font.pixelSize: root.fontSize
                font.weight: root.fontWeight
                elide: Text.ElideRight
            }

            IrisIcon {
                visible: !root.isCircle && root.trailingIconName.length > 0
                anchors.verticalCenter: parent.verticalCenter
                name: root.trailingIconName
                size: 14
                color: root.inkColor
                rotation: root.trailingIconRotation

                Behavior on rotation {
                    NumberAnimation {
                        duration: Motion.reduced ? 0 : Theme.durFastMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }
            }
        }
    }

    background: Item {
        implicitWidth: root.buttonHeight
        implicitHeight: root.buttonHeight

        // .btn-primary-cinema: clean pure white cinema pill + soft black drop shadow
        Loader {
            anchors.fill: parent
            active: root.isCinema
            sourceComponent: Rectangle {
                radius: height / 2
                color: root.hovered && !root.down ? "#FFFFFF" : "#F5F7FC"
                border.width: root.visualFocus ? 2 : 1
                border.color: root.visualFocus ? Theme.accent : "#E6FFFFFF"

                Behavior on color {
                    ColorAnimation {
                        duration: Motion.reduced ? 0 : Theme.durPressMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }

                layer.enabled: true
                layer.effect: MultiEffect {
                    shadowEnabled: true
                    shadowBlur: 0.72
                    shadowVerticalOffset: 6
                    shadowColor: root.hovered ? "#9E000000" : "#80000000"
                }
            }
        }

        // .btn-primary-ui: Theme.priBg / Theme.priTx + subtle neutral shadow
        Loader {
            anchors.fill: parent
            active: root.isPrimary
            sourceComponent: Rectangle {
                radius: height / 2
                color: root.cinemaContrast ? "#FFFFFF" : Theme.priBg
                opacity: root.hovered && !root.down ? 0.92 : 1.0
                border.width: root.visualFocus ? 2 : 0
                border.color: Theme.accent

                layer.enabled: true
                layer.effect: MultiEffect {
                    shadowEnabled: true
                    shadowBlur: 0.65
                    shadowVerticalOffset: 5
                    shadowColor: "#3D000000"
                }
            }
        }

        // "frosted" (.btn-cinema-frosted) / "glass" / "circle"
        Loader {
            anchors.fill: parent
            active: !root.isSolidPill
            sourceComponent: GlassSurface {
                radius: height / 2
                variant: root.isFrosted ? "cinema" : root.glassVariant
                backdropSource: root.backdropSource
            }
        }

        Rectangle {
            anchors.fill: parent
            visible: !root.isSolidPill
            radius: height / 2
            color: root.active
                ? Theme.accentSoft
                : (root.hovered ? (root.isDarkGlass ? "#26FFFFFF" : Theme.fill2) : "transparent")
            border.width: root.visualFocus ? 2 : (root.active || root.isFrosted || root.hovered ? 1 : 0)
            border.color: root.visualFocus
                ? Theme.accent
                : (root.active
                    ? Theme.accentLine
                    : (root.hovered
                        ? (root.isDarkGlass ? "#4DFFFFFF" : Theme.line2)
                        : (root.isDarkGlass ? "#29FFFFFF" : Theme.line)))

            Behavior on color {
                ColorAnimation {
                    duration: Motion.reduced ? 0 : Theme.durPressMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
            Behavior on border.color {
                ColorAnimation {
                    duration: Motion.reduced ? 0 : Theme.durPressMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }
    }
}
