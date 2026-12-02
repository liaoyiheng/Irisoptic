// API: src is the requested image URL and ambientHue is its ambient color.
// dimmed and blurStage change image treatment. kenBurns enables drift;
// kenBurnsPaused freezes it in place. The component does not accept input.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects
import QtQuick.Shapes as Shapes
import Irisoptic.Desktop

Item {
    id: root
    property url src
    property color ambientHue: "transparent"
    property bool dimmed: false
    property bool blurStage: false
    property bool kenBurns: false
    property bool kenBurnsPaused: false

    clip: true

    QtObject {
        id: state
        property Image pending: null
        property Image current: null
        property Image outgoing: null
        property bool ready: false
        property bool revealing: false
        property real drift: 0

        function request(): void {
            if (pending) {
                pending.destroy()
                pending = null
            }
            const requested = root.src.toString()
            if (requested.length === 0) {
                retireCurrent(true)
                return
            }
            if (current && current.source.toString() === requested)
                return
            pending = artwork.createObject(stage, { source: root.src }) as Image
            update(pending)
        }
        function update(image: Image): void {
            if (pending !== image)
                return
            if (image.status === Image.Error) {
                pending = null
                image.destroy()
            } else if (image.status === Image.Ready) {
                pending = null
                retireCurrent(false)
                current = image
                current.z = 1
                current.opacity = 1
                if (!Motion.reduced) {
                    revealing = true
                    revealTimer.restart()
                }
            }
        }
        function retireCurrent(fadeOut: bool): void {
            clearOutgoing()
            if (!current)
                return
            outgoing = current
            outgoing.z = 0
            current = null
            if (fadeOut && !Motion.reduced)
                outgoing.opacity = 0
            if (Motion.reduced)
                clearOutgoing()
            else
                retireTimer.restart()
        }
        function clearOutgoing(): void {
            retireTimer.stop()
            if (!outgoing)
                return
            outgoing.destroy()
            outgoing = null
        }
    }

    onSrcChanged: if (state.ready) state.request()
    Component.onCompleted: {
        state.ready = true
        state.request()
    }
    Timer {
        id: retireTimer
        interval: Motion.reduced ? 0 : Theme.durBackdropMs
        onTriggered: state.clearOutgoing()
    }
    Timer {
        id: revealTimer
        interval: Motion.reduced ? 0 : Theme.durBackdropRevealMs + 30
        onTriggered: state.revealing = false
    }
    Connections {
        target: Motion
        function onReducedChanged(): void {
            if (Motion.reduced) {
                revealTimer.stop()
                state.revealing = false
                state.clearOutgoing()
            }
        }
    }

    Shapes.Shape {
        id: ambient
        readonly property real radiusX: root.width * 0.85
        readonly property real radiusY: root.height * 0.75
        property color hue: root.ambientHue
        x: root.width * 0.62 - radiusX
        y: root.height * 0.28 - radiusY
        width: 2 * radiusX
        height: width
        transform: Scale { yScale: ambient.radiusX > 0 ? ambient.radiusY / ambient.radiusX : 1 }
        Behavior on hue {
            ColorAnimation {
                duration: Motion.reduced ? 0 : Theme.durAmbientMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
        Shapes.ShapePath {
            strokeWidth: -1
            fillGradient: Shapes.RadialGradient {
                centerX: ambient.radiusX
                centerY: ambient.radiusX
                focalX: centerX
                focalY: centerY
                centerRadius: ambient.radiusX
                GradientStop { position: 0; color: Qt.rgba(ambient.hue.r, ambient.hue.g, ambient.hue.b, ambient.hue.a * 72 / 255) }
                GradientStop { position: 0.72; color: Qt.rgba(ambient.hue.r, ambient.hue.g, ambient.hue.b, 0) }
            }
            PathRectangle { width: ambient.width; height: ambient.height }
        }
    }

    Item {
        id: treatment
        anchors.fill: parent
        opacity: root.blurStage ? (Theme.darkMode ? 0.65 : 0.55) : root.dimmed ? 0.45 : 1
        Behavior on opacity {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durImageZoomMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
        Item {
            anchors.fill: parent
            scale: (root.blurStage ? 1.1 : 1) * (root.kenBurns && !Motion.reduced ? 1.03 + state.drift * 0.06 : 1)
            transform: Translate {
                x: root.kenBurns && !Motion.reduced ? -root.width * 0.012 * state.drift : 0
                y: root.kenBurns && !Motion.reduced ? -root.height * 0.007 * state.drift : 0
            }
            Item { id: stage; anchors.fill: parent }
            Loader {
                anchors.fill: parent
                active: root.blurStage
                sourceComponent: MultiEffect {
                    source: ShaderEffectSource {
                        id: blurSource
                        visible: false
                        sourceItem: stage
                        hideSource: true
                        live: root.blurStage && (state.outgoing !== null || state.pending !== null || state.revealing)
                        textureSize: Qt.size(Math.max(64, Math.round(root.width / 6)),
                                             Math.max(64, Math.round(root.height / 6)))
                        Component.onCompleted: scheduleUpdate()
                        Connections {
                            target: stage
                            function onWidthChanged(): void { blurSource.scheduleUpdate() }
                            function onHeightChanged(): void { blurSource.scheduleUpdate() }
                        }
                        Connections {
                            target: state
                            function onCurrentChanged(): void { blurSource.scheduleUpdate() }
                            function onOutgoingChanged(): void { blurSource.scheduleUpdate() }
                            function onRevealingChanged(): void {
                                if (!state.revealing)
                                    blurSource.scheduleUpdate()
                            }
                        }
                    }
                    autoPaddingEnabled: false
                    blurEnabled: true
                    blurMax: 24
                    blur: 0.85
                }
            }
        }
    }

    Component {
        id: artwork
        Image {
            anchors.fill: parent
            asynchronous: true
            smooth: true
            mipmap: false
            sourceSize: root.blurStage ? Qt.size(640, 360) : Qt.size(2560, 1440)
            fillMode: Image.PreserveAspectCrop
            opacity: 0
            onStatusChanged: state.update(this)
            Behavior on opacity {
                NumberAnimation {
                    duration: Motion.reduced ? 0 : Theme.durBackdropRevealMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }
    }
    SequentialAnimation {
        running: root.kenBurns && !Motion.reduced
        paused: running && root.kenBurnsPaused
        loops: Animation.Infinite
        NumberAnimation {
            target: state
            property: "drift"
            from: 0
            to: 1
            duration: Motion.reduced ? 0 : Math.round(Theme.durKenBurnsMs / 2)
            easing.type: Easing.InOutQuad
        }
        NumberAnimation {
            target: state
            property: "drift"
            from: 1
            to: 0
            duration: Motion.reduced ? 0 : Math.round(Theme.durKenBurnsMs / 2)
            easing.type: Easing.InOutQuad
        }
    }
}
