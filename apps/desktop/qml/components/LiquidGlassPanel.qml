import QtQuick
import Irisoptic.Desktop

Item {
    id: panel
    property string tier: "glass"
    property real radius: tier === "orb" ? Theme.radiusPill : tier === "slab" ? Theme.radiusSlab : Theme.radiusMd
    property bool forceDark: false
    property bool accentBorder: false
    property bool interactive: false
    property bool shadow: true
    property color baseColor: "transparent"

    readonly property bool dim: forceDark || Theme.dark
    readonly property bool slab: tier === "slab"
    readonly property bool orbTier: tier === "orb"
    readonly property bool insetTier: tier === "inset"
    readonly property real effectiveRadius: Math.max(0, Math.min(radius, width / 2, height / 2))

    // Soft 2-layer drop shadow (native Rectangle, zero Shape tearing)
    Rectangle {
        visible: panel.shadow && !panel.insetTier
        x: -2
        y: 4
        width: panel.width + 4
        height: panel.height + 2
        radius: Math.min(panel.effectiveRadius + 2, height / 2)
        color: Qt.rgba(0, 0, 0, panel.dim ? 0.12 : 0.035)
    }
    Rectangle {
        visible: panel.shadow && !panel.insetTier
        x: 0
        y: 2
        width: panel.width
        height: panel.height
        radius: panel.effectiveRadius
        color: Qt.rgba(0, 0, 0, panel.dim ? 0.24 : 0.07)
    }

    // Optional solid base underlay
    Rectangle {
        anchors.fill: parent
        radius: panel.effectiveRadius
        color: panel.baseColor
        visible: panel.baseColor.a > 0
    }

    // Inset tier body (macOS 27 grouped inset block)
    Rectangle {
        anchors.fill: parent
        radius: panel.effectiveRadius
        visible: panel.insetTier
        color: panel.dim ? Theme.white(0.055) : Theme.white(0.78)
    }

    // Main Liquid Glass gradient body (glass / slab / orb)
    Rectangle {
        anchors.fill: parent
        radius: panel.effectiveRadius
        visible: !panel.insetTier
        gradient: Gradient {
            GradientStop {
                position: 0.0
                color: {
                    if (panel.slab) return panel.dim ? "#D614151B" : "#CCFFFFFF"
                    if (panel.orbTier) return panel.dim ? "#BD1A1C24" : "#E0FFFFFF"
                    return Theme.white(panel.dim ? 0.11 : 0.80)
                }
            }
            GradientStop {
                position: panel.slab || panel.orbTier ? 0.55 : 0.45
                color: {
                    if (panel.slab) return panel.dim ? "#DE101117" : "#94F7F6F3"
                    if (panel.orbTier) return panel.dim ? "#C615171E" : "#CEF9F9F7"
                    return Theme.white(panel.dim ? 0.045 : 0.56)
                }
            }
            GradientStop {
                position: 1.0
                color: {
                    if (panel.slab) return panel.dim ? "#E60D0E13" : "#C0FFFFFF"
                    if (panel.orbTier) return panel.dim ? "#CF111218" : "#BDF4F3F0"
                    return Theme.white(panel.dim ? 0.07 : 0.72)
                }
            }
        }
    }

    // Full-width top linear specular sheen (follows corner radius cleanly, zero radial spotlight)
    Rectangle {
        id: topSheen
        visible: !panel.insetTier && panel.height > 8 && panel.width > 8
        anchors.fill: parent
        anchors.margins: 1
        radius: Math.max(0, panel.effectiveRadius - 1)
        readonly property real sheenSpan: Math.min(28, panel.height * 0.42)
        readonly property real stopPos: height > 2 ? Math.max(0.01, Math.min(1.0, sheenSpan / height)) : 1.0
        gradient: Gradient {
            GradientStop { position: 0.0; color: Theme.white(panel.dim ? 0.08 : 0.36) }
            GradientStop { position: topSheen.stopPos; color: Theme.white(0) }
            GradientStop { position: 1.0; color: Theme.white(0) }
        }
    }

    // Top 1px crisp crystal highlight line (trimmed inside corner radii)
    Rectangle {
        visible: !panel.insetTier && panel.width > 12 && panel.height > 6
        anchors.top: parent.top
        anchors.topMargin: 1
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.leftMargin: Math.min(panel.effectiveRadius, panel.width / 3)
        anchors.rightMargin: Math.min(panel.effectiveRadius, panel.width / 3)
        height: 1
        color: Theme.white(panel.dim ? 0.24 : 0.72)
    }

    // Interactive pointer hover sheen (240px wide soft ellipse, zero Shape)
    HoverHandler {
        id: hover
        enabled: panel.interactive
    }
    Item {
        anchors.fill: parent
        anchors.margins: 1
        clip: true
        visible: panel.interactive
        Rectangle {
            id: glint
            width: Math.min(240, Math.max(48, panel.width * 0.78))
            height: Math.min(110, Math.max(28, panel.height * 0.72))
            radius: height / 2
            x: Math.max(0, Math.min(parent.width - width, hover.point.position.x - width / 2))
            y: Math.max(0, Math.min(parent.height - height, hover.point.position.y - height / 2))
            color: Theme.white(panel.dim ? 0.06 : 0.14)
            opacity: hover.hovered ? 1 : 0
            Behavior on opacity { NumberAnimation { duration: Theme.durFast } }
            Behavior on x { NumberAnimation { duration: 90; easing.type: Easing.OutQuad } }
            Behavior on y { NumberAnimation { duration: 90; easing.type: Easing.OutQuad } }
        }
    }

    // Light-mode inner 1px white highlight frame
    Rectangle {
        visible: !panel.dim && panel.width > 4 && panel.height > 4
        anchors.fill: parent
        anchors.margins: 1
        radius: Math.max(0, panel.effectiveRadius - 1)
        color: "transparent"
        border.width: 1
        border.color: Theme.white(0.78)
    }

    // Crisp 1px outer rim border
    Rectangle {
        anchors.fill: parent
        radius: panel.effectiveRadius
        color: "transparent"
        border.width: 1
        border.color: panel.accentBorder
            ? Theme.rim(Theme.activeRealm, panel.dim)
            : (panel.dim ? Theme.white(panel.slab ? 0.14 : 0.18) : Theme.ink(0.10))
    }
}
