import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Button {
    id: control
    property string variant: "secondary"
    property string iconName: ""
    property string badgeText: ""
    property bool selected: false
    property bool forceDark: false
    property bool compact: false
    property bool alignLeft: false
    property string accessibleName: text || iconName

    readonly property bool dim: forceDark || Theme.dark
    readonly property bool current: selected || checked
    readonly property bool orb: variant === "orb"
    readonly property bool iconBtn: variant === "icon"
    readonly property bool squareBtn: orb || iconBtn
    readonly property color accentInk: (dim ? Theme.darkRealmFg : Theme.lightRealmFg)[Theme.activeRealm]
    readonly property color accentSolidColor: (dim ? Theme.darkRealmSolid : Theme.lightRealmSolid)[Theme.activeRealm]
    readonly property real cornerRadius: orb ? Theme.radiusPill : iconBtn ? 11 : variant === "ghost" ? 12 : Theme.radiusPill

    property color ink: {
        if (variant === "primary") return dim ? "#0B0B0E" : "#FFFFFF"
        if (variant === "accent") return dim ? "#0B0B0E" : "#FFFFFF"
        if (variant === "danger") return dim ? "#F87171" : "#B91C1C"
        if (current) return accentInk
        return dim ? Theme.white(0.96) : Theme.textPrimary
    }

    implicitHeight: squareBtn ? (compact ? 30 : 34) : (compact ? 31 : 36)
    implicitWidth: squareBtn ? implicitHeight : Math.max(implicitHeight, row.implicitWidth + leftPadding + rightPadding)
    leftPadding: squareBtn ? 0 : (compact ? 12 : 16)
    rightPadding: leftPadding
    topPadding: 0
    bottomPadding: 0
    hoverEnabled: true
    opacity: !enabled ? 0.34 : (variant === "primary" && hovered && !down ? 0.90 : 1.0)
    scale: down && !Theme.reducedMotion ? 0.955 : 1.0

    Behavior on scale {
        NumberAnimation {
            duration: Theme.reducedMotion ? 0 : 130
            easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline
            easing.bezierCurve: Theme.easeSpring
        }
    }
    Behavior on opacity { NumberAnimation { duration: Theme.durFast } }

    Accessible.name: accessibleName

    background: Item {
        LiquidGlassPanel {
            anchors.fill: parent
            radius: control.cornerRadius
            tier: control.orb ? "orb" : "glass"
            visible: control.variant === "secondary" || control.variant === "pill" || control.orb || control.iconBtn
            forceDark: control.forceDark
            accentBorder: control.current
            shadow: false
        }

        Rectangle {
            anchors.fill: parent
            radius: control.cornerRadius
            color: {
                if (control.variant === "primary") return control.dim ? "#FFFFFF" : "#141416"
                if (control.variant === "accent") return control.accentSolidColor
                if (control.variant === "danger") return Theme.alpha(control.ink, control.down ? 0.24 : control.hovered ? 0.19 : 0.14)
                if (control.current) return Theme.tint(Theme.activeRealm, control.dim)
                if (control.variant === "ghost") {
                    if (control.down) return control.dim ? Theme.white(0.14) : Theme.ink(0.10)
                    if (control.hovered) return control.dim ? Theme.white(0.08) : Theme.ink(0.055)
                    return "transparent"
                }
                if (control.down) return control.dim ? Theme.white(0.16) : Theme.ink(0.11)
                if (control.hovered) return control.dim ? Theme.white(0.08) : Theme.white(0.28)
                return "transparent"
            }
            border.width: {
                if (control.visualFocus) return 2
                if (control.variant === "danger") return 1
                if (control.variant === "ghost" && control.current) return 1
                return 0
            }
            border.color: {
                if (control.visualFocus) return control.accentInk
                if (control.variant === "danger") return Theme.alpha(control.ink, 0.36)
                if (control.variant === "ghost" && control.current) return Theme.rim(Theme.activeRealm, control.dim)
                return "transparent"
            }
            Behavior on color { ColorAnimation { duration: Theme.durFast } }
        }

        // Accent hover brighten overlay
        Rectangle {
            anchors.fill: parent
            radius: control.cornerRadius
            visible: control.variant === "accent"
            color: control.down ? Theme.ink(0.10) : control.hovered ? Theme.white(0.14) : "transparent"
            Behavior on color { ColorAnimation { duration: Theme.durFast } }
        }
    }

    contentItem: Item {
        implicitWidth: control.squareBtn ? control.implicitHeight : row.implicitWidth
        implicitHeight: control.squareBtn ? control.implicitHeight : row.implicitHeight

        // Strictly centered glyph/character for orb and icon buttons
        IrisIcon {
            anchors.centerIn: parent
            visible: control.squareBtn && control.iconName.length > 0
            name: control.iconName
            color: control.ink
            size: control.compact ? 15 : 17
        }
        Label {
            anchors.centerIn: parent
            visible: control.squareBtn && control.iconName.length === 0 && control.text.length > 0
            text: control.text
            color: control.ink
            font.pixelSize: control.compact ? 13 : 14
            font.weight: Font.DemiBold
            horizontalAlignment: Text.AlignHCenter
            verticalAlignment: Text.AlignVCenter
        }

        // Horizontal layout for pill / nav buttons
        RowLayout {
            id: row
            visible: !control.squareBtn
            anchors.verticalCenter: parent.verticalCenter
            anchors.left: control.alignLeft ? parent.left : undefined
            anchors.right: control.alignLeft ? parent.right : undefined
            anchors.horizontalCenter: control.alignLeft ? undefined : parent.horizontalCenter
            width: control.alignLeft ? parent.width : Math.min(parent.width, implicitWidth)
            spacing: control.alignLeft ? 10 : 7

            IrisIcon {
                name: control.iconName
                color: control.ink
                size: control.compact ? 14 : 16
                visible: name.length > 0
                Layout.alignment: Qt.AlignVCenter
            }
            Label {
                Layout.fillWidth: true
                Layout.alignment: Qt.AlignVCenter
                visible: text.length > 0
                text: control.text
                color: control.ink
                font.pixelSize: control.compact ? Theme.small : 13
                font.weight: control.variant === "primary" || control.variant === "accent" || control.current ? Font.DemiBold : Font.Medium
                elide: Text.ElideRight
                horizontalAlignment: control.alignLeft ? Text.AlignLeft : Text.AlignHCenter
                verticalAlignment: Text.AlignVCenter
            }
            Rectangle {
                visible: badge.text.length > 0
                Layout.alignment: Qt.AlignVCenter
                implicitWidth: badge.implicitWidth + 12
                implicitHeight: 19
                radius: Theme.radiusPill
                color: control.dim ? Theme.white(0.12) : Theme.infoBg
                Label {
                    id: badge
                    anchors.centerIn: parent
                    text: control.badgeText
                    color: control.ink
                    font.pixelSize: Theme.caption
                }
            }
        }
    }
}
