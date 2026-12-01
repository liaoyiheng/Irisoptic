import QtQuick
import Irisoptic.Core 1.0

Item {
    id: backdropRoot

    property string ambientImageUrl: ""

    property bool _useSlotA: true
    property string _slotASource: ""
    property string _slotBSource: ""
    readonly property bool _hasAmbient: ambientImageUrl.length > 0
    readonly property string _opticSource: Theme.darkMode
        ? "qrc:/icons/optic_bg_dark.webp"
        : "qrc:/icons/optic_bg_light.webp"

    clip: true

    property string _pendingAmbientUrl: ""

    Timer {
        id: ambientDebounceTimer
        interval: 150
        repeat: false
        onTriggered: {
            var nextUrl = CoreBridge.posterImageUrl(backdropRoot._pendingAmbientUrl)
            if (nextUrl.length === 0) return
            var activeUrl = backdropRoot._useSlotA ? backdropRoot._slotASource : backdropRoot._slotBSource
            if (nextUrl === activeUrl) return
            if (backdropRoot._useSlotA) {
                backdropRoot._slotBSource = nextUrl
                backdropRoot._useSlotA = false
            } else {
                backdropRoot._slotASource = nextUrl
                backdropRoot._useSlotA = true
            }
        }
    }

    onAmbientImageUrlChanged: {
        var trimmed = String(ambientImageUrl || "").trim()
        _pendingAmbientUrl = trimmed
        if (trimmed.length === 0) {
            ambientDebounceTimer.stop()
            return
        }
        ambientDebounceTimer.restart()
    }

    // Base Cinema Atelier optical lens texture
    Image {
        id: baseOpticImage
        anchors.fill: parent
        source: backdropRoot._opticSource
        sourceSize.width: 640
        sourceSize.height: 360
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        cache: true
        smooth: true
        mipmap: true
        opacity: backdropRoot._hasAmbient
            ? (Theme.darkMode ? 0.14 : 0.10)
            : (Theme.darkMode ? 0.42 : 0.28)

        Behavior on opacity {
            NumberAnimation {
                duration: Theme.durSlowMs
                easing.type: Easing.OutCubic
            }
        }
    }

    // Dual-buffer ambient poster crossfade (Slot A)
    Image {
        id: ambientSlotA
        anchors.fill: parent
        source: backdropRoot._slotASource
        sourceSize.width: 640
        sourceSize.height: 360
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        cache: true
        smooth: true
        mipmap: true
        opacity: (backdropRoot._hasAmbient && backdropRoot._useSlotA && status === Image.Ready)
            ? (Theme.darkMode ? 0.34 : 0.22)
            : 0.0
        scale: opacity > 0.01 ? 1.06 : 1.02

        Behavior on opacity {
            NumberAnimation {
                duration: Theme.durSlowMs
                easing.type: Easing.OutCubic
            }
        }
        Behavior on scale {
            NumberAnimation {
                duration: Theme.durSlowMs
                easing.type: Easing.OutCubic
            }
        }
    }

    // Dual-buffer ambient poster crossfade (Slot B)
    Image {
        id: ambientSlotB
        anchors.fill: parent
        source: backdropRoot._slotBSource
        sourceSize.width: 640
        sourceSize.height: 360
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        cache: true
        smooth: true
        mipmap: true
        opacity: (backdropRoot._hasAmbient && !backdropRoot._useSlotA && status === Image.Ready)
            ? (Theme.darkMode ? 0.34 : 0.22)
            : 0.0
        scale: opacity > 0.01 ? 1.06 : 1.02

        Behavior on opacity {
            NumberAnimation {
                duration: Theme.durSlowMs
                easing.type: Easing.OutCubic
            }
        }
        Behavior on scale {
            NumberAnimation {
                duration: Theme.durSlowMs
                easing.type: Easing.OutCubic
            }
        }
    }

    // Horizontal atmospheric vignette to keep left content crisp
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            orientation: Gradient.Horizontal
            GradientStop { position: 0.0; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, Theme.darkMode ? 0.48 : 0.36) }
            GradientStop { position: 0.5; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.08) }
            GradientStop { position: 1.0; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, Theme.darkMode ? 0.38 : 0.26) }
        }
    }

    // Vertical dissolve seamlessly into Theme.bg
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, Theme.darkMode ? 0.14 : 0.18) }
            GradientStop { position: 0.42; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, Theme.darkMode ? 0.34 : 0.42) }
            GradientStop { position: 0.78; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.86) }
            GradientStop { position: 1.0; color: Theme.bg }
        }
    }
}
