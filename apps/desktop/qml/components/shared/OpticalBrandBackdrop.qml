// 1:1 port of OpticalBrandBackdrop.tsx — renders Irisoptic's crystal glass prism rings
// at the upper-right horizon with soft radial feathering (hero / workspace variants).
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: root

    property string variant: "workspace"
    property bool forceDark: false

    readonly property bool isHero: variant === "hero"
    readonly property bool useDark: forceDark || Theme.darkMode
    readonly property real ringWidth: (useDark && isHero) ? 480 : 460
    readonly property real ringHeight: (useDark && isHero) ? 340 : 320
    readonly property real ringOpacity: isHero ? 0.24 : (useDark ? 0.14 : 0.10)

    clip: true

    Item {
        id: ringFrame
        anchors { top: parent.top; topMargin: 8; right: parent.right; rightMargin: -32 }
        width: root.ringWidth
        height: root.ringHeight
        opacity: prismImg.status === Image.Ready ? root.ringOpacity : 0.0

        Behavior on opacity {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durSlowMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }

        Image {
            id: prismImg
            anchors.fill: parent
            visible: false
            layer.enabled: true
            source: root.useDark
                ? "qrc:/icons/optic_bg_dark.webp"
                : "qrc:/icons/optic_bg_light.webp"
            sourceSize.width: Math.round(ringFrame.width)
            sourceSize.height: Math.round(ringFrame.height)
            fillMode: Image.PreserveAspectFit
            asynchronous: true
            cache: true
            smooth: true
            mipmap: true
        }

        Canvas {
            id: featherMask
            anchors.fill: parent
            visible: false
            layer.enabled: true
            readonly property bool heroMode: root.isHero
            onHeroModeChanged: requestPaint()
            onWidthChanged: requestPaint()
            onHeightChanged: requestPaint()
            onPaint: {
                const ctx = getContext("2d")
                ctx.reset()
                ctx.clearRect(0, 0, width, height)
                if (width <= 0 || height <= 0)
                    return
                const cx = width * 0.62
                const cy = height * 0.46
                const rx = width * 0.62
                const ry = height * 0.62
                ctx.save()
                ctx.translate(cx, cy)
                ctx.scale(rx, ry)
                const grad = ctx.createRadialGradient(0, 0, 0, 0, 0, 1)
                grad.addColorStop(0.0, "rgba(255, 255, 255, 0.86)")
                grad.addColorStop(0.44, heroMode ? "rgba(255, 255, 255, 0.32)" : "rgba(255, 255, 255, 0.34)")
                grad.addColorStop(0.72, "rgba(255, 255, 255, 0.0)")
                grad.addColorStop(1.0, "rgba(255, 255, 255, 0.0)")
                ctx.fillStyle = grad
                ctx.fillRect(-cx / rx, -cy / ry, width / rx, height / ry)
                ctx.restore()
            }
        }

        MultiEffect {
            anchors.fill: parent
            source: prismImg
            autoPaddingEnabled: false
            maskEnabled: true
            maskSource: featherMask
        }
    }
}
