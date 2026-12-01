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

    onAmbientImageUrlChanged: {
        var nextUrl = CoreBridge.posterImageUrl(String(ambientImageUrl || "").trim())
        if (nextUrl.length === 0) return
        var activeUrl = _useSlotA ? _slotASource : _slotBSource
        if (nextUrl === activeUrl) return
        if (_useSlotA) {
            _slotBSource = nextUrl
            _useSlotA = false
        } else {
            _slotASource = nextUrl
            _useSlotA = true
        }
    }

    // Base Cinema Atelier optical lens texture
    Image {
        id: baseOpticImage
        anchors.fill: parent
        source: backdropRoot._opticSource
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
