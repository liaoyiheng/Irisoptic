pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

Item {
    id: stage

    property url artwork
    property bool cinema: false
    property bool paused: false
    readonly property color workspace: Theme.bg

    Rectangle {
        anchors.fill: parent
        color: stage.workspace
    }

    // Sample the cached artwork to drive CrossfadeBackdrop's ambient hue.
    Canvas {
        id: colorSample
        width: 8
        height: 8
        opacity: 0
        property string imageUrl: stage.artwork.toString()
        property string loadedUrl: ""
        property color hue: "transparent"
        onImageUrlChanged: {
            if (loadedUrl.length) unloadImage(loadedUrl)
            loadedUrl = imageUrl
            if (loadedUrl.length) loadImage(loadedUrl)
            else hue = "transparent"
        }
        onImageLoaded: requestPaint()
        onPaint: {
            if (!loadedUrl.length || !isImageLoaded(loadedUrl)) return
            const ctx = getContext("2d")
            ctx.clearRect(0, 0, width, height)
            ctx.drawImage(loadedUrl, 0, 0, width, height)
            const pixels = ctx.getImageData(0, 0, width, height).data
            let red = 0, green = 0, blue = 0, weight = 0
            for (let i = 0; i < pixels.length; i += 4) {
                const r = pixels[i], g = pixels[i + 1], b = pixels[i + 2]
                const w = (Math.max(r, g, b) - Math.min(r, g, b)) * pixels[i + 3]
                red += r * w
                green += g * w
                blue += b * w
                weight += w
            }
            hue = weight > 0
                ? Qt.rgba(red / weight / 255, green / weight / 255, blue / weight / 255, 1)
                : "transparent"
        }
    }

    CrossfadeBackdrop {
        anchors.fill: parent
        src: stage.artwork
        ambientHue: colorSample.hue
        blurStage: !stage.cinema
        kenBurns: stage.artwork.toString().length > 0 && !stage.paused
        kenBurnsPaused: stage.paused
    }

    // Optical Prism --veil-workspace overlay
    Rectangle {
        anchors.fill: parent
        opacity: 1.0
        gradient: Gradient {
            GradientStop { position: 0.0; color: Theme.darkMode ? "#96090A0E" : "#B3F7F8FB" }
            GradientStop { position: 1.0; color: Theme.darkMode ? "#DB090A0E" : "#E8F7F8FB" }
        }
    }
}
