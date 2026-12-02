// 1:1 prototype 2:3 media poster card with -4px hover lift, 500ms 1.04x artwork zoom,
// optional top-right quality badge, bottom score/meta gradient overlay, cleanStyle mode,
// unboxed title/metadata row, left-click activation and right-click contextMenuRequested(gx, gy).
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: root

    property url posterSource: ""
    property string title: ""
    property string subtitle: ""
    property string siteName: ""
    property int latencyMs: -1
    property string badgeText: ""
    property string secondaryBadgeText: ""
    property bool showTopBadge: false
    property bool showBottomMeta: false
    property bool showScoreOverlay: false
    property bool showLatency: showBottomMeta
    property string scoreText: ""
    property bool cleanStyle: false
    property color placeholderColor: Theme.bgElev2
    property real cornerRadius: Theme.radiusCard
    property bool hoverLiftEnabled: true

    readonly property real placeholderLuma: 0.2126 * placeholderColor.r + 0.7152 * placeholderColor.g + 0.0722 * placeholderColor.b
    readonly property color effectivePlaceholderColor: (!Theme.darkMode && placeholderLuma < 0.35)
        ? Theme.bgElev2
        : placeholderColor
    readonly property string resolvedSubtitle: {
        const sub = String(root.subtitle || "").trim()
        const badge = String(root.badgeText || "").trim()
        if (root.showBottomMeta || root.showTopBadge || badge.length === 0) return sub
        if (sub.length === 0) return badge
        if (sub.indexOf(badge) >= 0) return sub
        return sub + " · " + badge
    }

    signal clicked()
    signal hoveredChanged(bool hovered)
    signal contextMenuRequested(real gx, real gy)

    implicitWidth: 180
    implicitHeight: posterBox.height + 10 + textCol.implicitHeight

    PressScale {
        target: root
        pressed: cardMouse.pressed
        hoverScale: 1.02
        pressScale: 0.97
    }

    transform: Translate {
        y: root.hoverLiftEnabled && cardHover.hovered ? -4 : 0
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
        id: posterBox
        width: root.width
        height: Math.round(width * 1.5)

        // Lightweight 2-layer GPU soft drop shadow (zero offscreen shadow FBOs).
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
            id: posterMask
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
                maskSource: posterMask
            }

            Rectangle {
                anchors.fill: parent
                color: root.effectivePlaceholderColor
            }

            Image {
                id: posterImg
                anchors.fill: parent
                visible: root.posterSource.toString().length > 0
                source: root.posterSource
                sourceSize.width: 400
                sourceSize.height: 600
                fillMode: Image.PreserveAspectCrop
                asynchronous: true
                cache: true
                smooth: true
                mipmap: false
                scale: cardHover.hovered ? 1.04 : 1.0

                Behavior on scale {
                    NumberAnimation {
                        duration: Motion.reduced ? 0 : Theme.durImageZoomMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }
            }

            Column {
                visible: posterImg.status !== Image.Ready
                anchors.centerIn: parent
                width: Math.max(40, parent.width - 28)
                spacing: 8

                IrisIcon {
                    anchors.horizontalCenter: parent.horizontalCenter
                    name: "film"
                    size: 24
                    color: Theme.tx3
                    opacity: 0.65
                }

                Text {
                    visible: root.title.length > 0
                    width: parent.width
                    horizontalAlignment: Text.AlignHCenter
                    text: root.title
                    color: Theme.tx2
                    opacity: 0.55
                    font.pixelSize: Theme.fontLabel
                    font.weight: Font.Medium
                    wrapMode: Text.WordWrap
                    maximumLineCount: 2
                    elide: Text.ElideRight
                }
            }

            // Soft bottom gradient only when score or bottom metadata overlay is active
            Rectangle {
                visible: !root.cleanStyle && (
                    (root.showScoreOverlay && root.scoreText.length > 0) ||
                    (root.showBottomMeta && (root.badgeText.length > 0 || root.secondaryBadgeText.length > 0))
                )
                anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                height: Math.min(parent.height * 0.36, 64)
                gradient: Gradient {
                    GradientStop { position: 0.0; color: "transparent" }
                    GradientStop { position: 1.0; color: "#D90A0A09" }
                }
            }

            // Minimal top-right borderless quality badge (DesktopApp.tsx:559, 694)
            Rectangle {
                id: topRightBadge
                visible: root.showTopBadge && !root.cleanStyle && root.badgeText.length > 0
                anchors { top: parent.top; right: parent.right; margins: 8 }
                width: Math.min(parent.width - 16, topBadgeTxt.implicitWidth + 12)
                height: 20
                radius: 6
                color: "#99000000"

                Text {
                    id: topBadgeTxt
                    anchors { fill: parent; leftMargin: 6; rightMargin: 6 }
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                    text: root.badgeText
                    color: "#FFFFFF"
                    font.pixelSize: 10
                    font.weight: Font.DemiBold
                    font.features: ({ "tnum": 1 })
                    elide: Text.ElideRight
                }
            }

            // Bottom-right score overlay (HomePage shelves, DesktopApp.tsx:562)
            Text {
                visible: !root.cleanStyle && root.showScoreOverlay && !root.showBottomMeta && root.scoreText.length > 0
                anchors { right: parent.right; bottom: parent.bottom; rightMargin: 10; bottomMargin: 8 }
                text: root.scoreText
                color: "#F2FFFFFF"
                font.pixelSize: 11
                font.weight: Font.DemiBold
                font.features: ({ "tnum": 1 })
            }

            // Bottom quality + episode count metadata (SearchPage zero-pill style, MultiSiteSearchPage.tsx:435-440)
            RowLayout {
                visible: !root.cleanStyle && root.showBottomMeta && (root.badgeText.length > 0 || root.secondaryBadgeText.length > 0)
                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: 10; rightMargin: 10; bottomMargin: 8 }
                spacing: 8

                Text {
                    Layout.fillWidth: true
                    text: root.badgeText
                    color: "#F4F3EE"
                    font.pixelSize: 11
                    font.weight: Font.Medium
                    font.features: ({ "tnum": 1 })
                    elide: Text.ElideRight
                }

                Text {
                    visible: root.secondaryBadgeText.length > 0
                    text: root.secondaryBadgeText
                    color: "#BFF4F3EE"
                    font.pixelSize: 11
                    font.weight: Font.Medium
                    font.features: ({ "tnum": 1 })
                }
            }

            Rectangle {
                anchors.fill: parent
                radius: root.cornerRadius
                color: "transparent"
                border.width: 1
                border.color: cardHover.hovered
                    ? (Theme.darkMode ? "#47FFFFFF" : "#3811131A")
                    : (Theme.darkMode ? "#1FF5F7FC" : "#1411131A")
                Behavior on border.color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
            }
        }
    }

    Column {
        id: textCol
        anchors { top: posterBox.bottom; topMargin: 10; left: parent.left; right: parent.right }
        spacing: 2

        Text {
            width: parent.width
            text: root.title
            color: cardHover.hovered ? Theme.accent : Theme.tx
            font.pixelSize: Theme.fontBody
            font.weight: Font.DemiBold
            elide: Text.ElideRight
            Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
        }

        RowLayout {
            visible: !root.cleanStyle && (root.resolvedSubtitle.length > 0 || (root.showLatency && root.latencyMs >= 0))
            width: parent.width
            spacing: 8

            Text {
                Layout.fillWidth: true
                text: root.resolvedSubtitle
                color: Theme.tx3
                font.pixelSize: Theme.fontMicro
                font.features: ({ "tnum": 1 })
                elide: Text.ElideRight
            }

            Text {
                visible: root.showLatency && root.latencyMs >= 0
                text: root.latencyMs + " ms"
                color: root.latencyMs >= 6000 ? Theme.warn : Theme.tx3
                opacity: 0.85
                font.pixelSize: Theme.fontMicro
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
            }
        }
    }
}
