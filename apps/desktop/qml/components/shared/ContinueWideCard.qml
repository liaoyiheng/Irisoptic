// Optical Prism 16:9 Continue Watching card (frosted glass base, bottom gradient scrim,
// episode label bottom-left, remaining minutes bottom-right tnum, 3px PrismBar
// progress track, hover zoom + play indicator, left/right click support).
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: root

    property url imageSource: ""
    property string title: ""
    property string subtitle: ""
    property string episodeLabel: ""
    property string remainingText: ""
    property real progress: 0
    property color placeholderColor: Theme.bgElev2
    property real cornerRadius: Theme.radiusCard
    property color glowColor: Theme.accent
    property Item backdropSource: null

    readonly property real placeholderLuma: 0.2126 * placeholderColor.r + 0.7152 * placeholderColor.g + 0.0722 * placeholderColor.b
    readonly property color effectivePlaceholderColor: (!Theme.darkMode && placeholderLuma < 0.35)
        ? Theme.bgElev2
        : placeholderColor

    signal clicked()
    signal hoveredChanged(bool hovered)
    signal contextMenuRequested(real gx, real gy)

    implicitWidth: 280
    implicitHeight: cardBox.height + 10 + textCol.implicitHeight

    PressScale {
        target: root
        pressed: cardMouse.pressed
        hoverScale: 1.02
        pressScale: 0.97
    }

    transform: Translate {
        y: cardHover.hovered ? -5 : 0
        Behavior on y {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durFastMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
    }

    HoverHandler {
        id: cardHover
        onHoveredChanged: root.hoveredChanged(hovered)
    }

    MouseArea {
        id: cardMouse
        anchors.fill: parent
        z: 1
        cursorShape: Qt.PointingHandCursor
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        onClicked: function(mouse) {
            if (mouse.button === Qt.RightButton) {
                const pt = mapToItem(null, mouse.x, mouse.y)
                root.contextMenuRequested(pt.x, pt.y)
            } else {
                root.clicked()
            }
        }
    }

    Item {
        id: cardBox
        width: root.width
        height: Math.round(width * 9 / 16)

        // Lightweight 2-layer GPU soft drop shadow (zero frosted/shadow FBOs behind opaque card).
        Rectangle {
            x: -3
            y: cardHover.hovered ? 6 : 3
            width: parent.width + 6
            height: parent.height + (cardHover.hovered ? 6 : 4)
            radius: root.cornerRadius + 3
            color: Theme.darkMode
                ? (cardHover.hovered ? "#26000000" : "#14000000")
                : (cardHover.hovered ? "#14111827" : "#0A111827")
            Behavior on y { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
            Behavior on height { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
            Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
        }
        Rectangle {
            x: -1
            y: cardHover.hovered ? 3 : 1
            width: parent.width + 2
            height: parent.height + (cardHover.hovered ? 4 : 2)
            radius: root.cornerRadius + 1
            color: Theme.darkMode
                ? (cardHover.hovered ? "#3D000000" : "#1F000000")
                : (cardHover.hovered ? "#1C111827" : "#10111827")
            Behavior on y { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
            Behavior on height { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
            Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
        }

        Rectangle {
            id: cardMask
            anchors.fill: parent
            visible: false
            layer.enabled: true
            antialiasing: true
            color: "#FFFFFF"
            radius: root.cornerRadius
        }

        Item {
            anchors.fill: parent
            clip: true
            layer.enabled: true
            layer.effect: MultiEffect {
                autoPaddingEnabled: false
                maskEnabled: true
                maskSource: cardMask
            }

            Rectangle {
                anchors.fill: parent
                color: root.effectivePlaceholderColor
            }

            Image {
                id: cardImage
                anchors.fill: parent
                visible: root.imageSource.toString().length > 0
                source: root.imageSource
                sourceSize.width: 640
                sourceSize.height: 360
                fillMode: Image.PreserveAspectCrop
                asynchronous: true
                cache: true
                smooth: true
                mipmap: false
                scale: cardHover.hovered ? 1.05 : 1.0

                Behavior on scale {
                    NumberAnimation {
                        duration: Motion.reduced ? 0 : Theme.durImageZoomMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }
            }

            // Centered subtle placeholder icon when cover artwork is absent or loading
            IrisIcon {
                anchors.centerIn: parent
                anchors.verticalCenterOffset: -8
                visible: cardImage.status !== Image.Ready && !cardHover.hovered
                name: "film"
                size: 26
                color: Theme.tx3
                opacity: 0.5
            }

            Rectangle {
                anchors.fill: parent
                gradient: Gradient {
                    GradientStop { position: 0.0; color: "transparent" }
                    GradientStop { position: 0.52; color: "transparent" }
                    GradientStop {
                        position: 1.0
                        color: cardImage.status === Image.Ready
                            ? "#D6000000"
                            : (Theme.darkMode ? "#B8000000" : "#80080A10")
                    }
                }
            }

            // Hover center play indicator
            GlassSurface {
                anchors.centerIn: parent
                width: 44
                height: 44
                radius: 22
                variant: "cinema"
                opacity: cardHover.hovered ? 1.0 : 0.0
                scale: cardHover.hovered ? 1.0 : 0.85

                Behavior on opacity {
                    NumberAnimation {
                        duration: Motion.reduced ? 0 : Theme.durFastMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }
                Behavior on scale {
                    NumberAnimation {
                        duration: Motion.reduced ? 0 : Theme.durFastMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }

                IrisIcon {
                    anchors.centerIn: parent
                    anchors.horizontalCenterOffset: 1
                    name: "play"
                    size: 16
                    color: "#FFFFFF"
                }
            }

            // Bottom overlay: episode left, remaining right, 3px glowing track
            Column {
                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 12 }
                spacing: 6

                Item {
                    width: parent.width
                    height: Math.max(epLbl.implicitHeight, remLbl.implicitHeight)

                    Text {
                        id: remLbl
                        anchors { right: parent.right; verticalCenter: parent.verticalCenter }
                        visible: text.length > 0
                        text: root.remainingText
                        color: "#E6FFFFFF"
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.Medium
                        font.features: ({ "tnum": 1 })
                    }

                    Text {
                        id: epLbl
                        anchors {
                            left: parent.left
                            right: remLbl.visible ? remLbl.left : parent.right
                            rightMargin: remLbl.visible ? 10 : 0
                            verticalCenter: parent.verticalCenter
                        }
                        text: root.episodeLabel
                        color: "#E6FFFFFF"
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.Medium
                        font.features: ({ "tnum": 1 })
                        elide: Text.ElideRight
                    }
                }

                Rectangle {
                    width: parent.width
                    height: 3
                    radius: 1.5
                    color: "#38FFFFFF"

                    PrismBar {
                        anchors.fill: parent
                        progress: root.progress
                        glowing: false
                        radius: 1.5
                    }
                }
            }

            Rectangle {
                anchors.fill: parent
                radius: root.cornerRadius
                color: "transparent"
                border.width: 1
                border.color: cardHover.hovered
                    ? (Theme.darkMode ? "#47FFFFFF" : "#3811131A")
                    : (Theme.darkMode ? "#24FFFFFF" : "#1411131A")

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

    Column {
        id: textCol
        anchors { top: cardBox.bottom; topMargin: 10; left: parent.left; right: parent.right }
        spacing: 3

        Text {
            width: parent.width
            text: root.title
            color: cardHover.hovered ? Theme.accent : Theme.tx
            font.pixelSize: Theme.fontBody
            font.weight: Font.DemiBold
            elide: Text.ElideRight

            Behavior on color {
                ColorAnimation {
                    duration: Motion.reduced ? 0 : Theme.durPressMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }

        Text {
            visible: root.subtitle.length > 0
            width: parent.width
            text: root.subtitle
            color: Theme.tx3
            font.pixelSize: Theme.fontCaption
            font.features: ({ "tnum": 1 })
            elide: Text.ElideRight
        }
    }
}
