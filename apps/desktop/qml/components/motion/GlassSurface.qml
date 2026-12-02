// API: variant is "surface", "strong", "cinema", "sheet" or "playerDock".
// radius is in logical pixels. backdropSource is a separate, axis-aligned background Item.
// Supply the background only, excluding this glass and its foreground content.
// Leave backdropSource null for gradient glass. Declare foreground children normally.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: root

    property string variant: "surface"
    property Item backdropSource: null
    property real radius: Theme.radiusLg

    readonly property bool effectActive: root.backdropSource !== null && root.visible && root.opacity > 0.01 && root.width > 0 && root.height > 0

    readonly property bool cinema: variant === "cinema"
    readonly property bool strong: variant === "strong"
    readonly property bool sheet: variant === "sheet"
    readonly property bool playerDock: variant === "playerDock"
    readonly property bool fixedDark: cinema || playerDock
    readonly property bool dark: Theme.darkMode
    readonly property real blurPx: playerDock ? 24
                                 : cinema ? Theme.cinemaGlassBlurPx
                                 : (strong || sheet) ? Theme.glassStrongBlurPx
                                 : Theme.glassSurfaceBlurPx
    readonly property real materialSaturation: playerDock ? 1.55
                                             : sheet ? 1.60
                                             : cinema ? Theme.cinemaGlassSaturation
                                             : strong ? Theme.glassStrongSaturation
                                             : Theme.glassSurfaceSaturation
    readonly property color edge: playerDock ? Theme.playerDockBorder
                                : sheet ? Theme.sheetBorder
                                : cinema ? Theme.cinemaGlassBorder
                                : Theme.glassBorder
    readonly property color rimTop: playerDock ? "#1FFFFFFF"
                                  : cinema ? Theme.cinemaGlassRimTop
                                  : sheet ? (dark ? "#24FFFFFF" : "#EBFFFFFF")
                                  : Theme.glassRimTop
    readonly property color rimBottom: playerDock ? "#0AFFFFFF"
                                     : cinema ? Theme.cinemaGlassRimBottom
                                     : Theme.glassRimBottom
    readonly property color fillStart: playerDock ? Theme.playerDockBg
                                     : sheet ? Theme.sheetBg
                                     : cinema ? Theme.cinemaGlassFillStart
                                     : strong ? Theme.glassStrongStart
                                     : Theme.glassFillStart
    readonly property color fillMiddle: playerDock ? Theme.playerDockBg
                                      : sheet ? Theme.sheetBg
                                      : cinema ? Theme.cinemaGlassFillMid
                                      : strong ? Theme.glassStrongStart
                                      : Theme.glassFillMid
    readonly property color fillEnd: playerDock ? Theme.playerDockBg
                                   : sheet ? Theme.sheetBg
                                   : cinema ? Theme.cinemaGlassFillEnd
                                   : strong ? Theme.glassStrongEnd
                                   : Theme.glassFillEnd
    readonly property real middleStop: (playerDock || sheet || strong) ? 0
                                     : cinema ? 0.46
                                     : dark ? 0.48 : 0.52

    // Soft GPU-only drop shadow for elevated surfaces (zero 220px-padded blur FBOs).
    Rectangle {
        visible: root.sheet || root.playerDock || root.strong
        anchors.fill: parent
        anchors.margins: -1
        anchors.topMargin: 2
        anchors.bottomMargin: -4
        radius: root.radius + 2
        color: root.fixedDark ? "#4D000000" : (root.dark ? "#38000000" : "#18000000")
    }

    // Real frosted backdrop blur downsampled to 1/4 resolution (~16x lower GPU fill-rate,
    // visually indistinguishable from full-res blur since Gaussian blur removes high frequencies).
    Loader {
        anchors.fill: parent
        active: root.effectActive
        sourceComponent: Item {
            id: capture
            function trackGeometry(item: Item): void {
                for (let ancestor = item; ancestor; ancestor = ancestor.parent) {
                    const _g = [ancestor.x, ancestor.y, ancestor.width, ancestor.height]
                }
            }
            ShaderEffectSource {
                id: sample
                visible: false
                sourceItem: root.backdropSource
                live: root.effectActive
                smooth: true
                textureSize: Qt.size(
                    Math.max(32, Math.round(root.width / 4)),
                    Math.max(32, Math.round(root.height / 4))
                )
                sourceRect: {
                    capture.trackGeometry(root)
                    capture.trackGeometry(root.backdropSource)
                    return root.mapToItem(root.backdropSource, 0, 0, root.width, root.height)
                }
            }
            Rectangle {
                id: mask
                anchors.fill: parent
                radius: root.radius
                visible: false
                layer.enabled: true
                layer.smooth: true
                antialiasing: true
            }
            MultiEffect {
                anchors.fill: parent
                source: sample
                autoPaddingEnabled: false
                blurEnabled: true
                blurMax: Math.max(8, Math.min(20, Math.round(root.blurPx / 2)))
                blur: 0.9
                saturation: root.materialSaturation - 1
                maskEnabled: true
                maskSource: mask
                maskThresholdMin: 0.5
                maskSpreadAtMin: 0.5
            }
        }
    }

    // Fallback backing only when no backdropSource is supplied.
    Rectangle {
        visible: root.backdropSource === null && !root.sheet && !root.playerDock && !root.strong
        anchors.fill: parent
        radius: root.radius
        color: root.fixedDark ? "#C410121C"
             : root.dark ? "#CC12141D"
             : "#CCF7F9FC"
    }

    // Main glass body using native 3-stop vertical gradient + hairline border.
    Rectangle {
        anchors.fill: parent
        radius: root.radius
        border.width: 1
        border.color: root.edge
        gradient: Gradient {
            GradientStop { position: 0.0; color: root.fillStart }
            GradientStop { position: root.middleStop > 0 ? root.middleStop : 0.5; color: root.fillMiddle }
            GradientStop { position: 1.0; color: root.fillEnd }
        }
    }

    // Top and bottom 1px specular refraction rims.
    Rectangle {
        anchors.top: parent.top
        anchors.topMargin: 1
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.leftMargin: Math.min(root.radius, 16)
        anchors.rightMargin: Math.min(root.radius, 16)
        height: 1
        color: root.rimTop
    }

    Rectangle {
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 1
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.leftMargin: Math.min(root.radius, 16)
        anchors.rightMargin: Math.min(root.radius, 16)
        height: 1
        color: root.rimBottom
    }
}
