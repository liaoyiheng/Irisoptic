// 1:1 AvantGardePlayer single continuous liquid-glass morphing island.
// Expands smoothly upward in-place from compact capsule to rounded dock.
pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

Item {
    id: root

    property bool expanded: false
    property real compactWidth: 580
    property real expandedWidth: 760
    property real expandedContentHeight: 280
    property real barHeight: 58
    property Item backdropSource: null
    property real horizontalPadding: 14
    property real verticalPadding: 8
    property real maxWidth: parent ? parent.width : expandedWidth

    default property alias drawerContent: drawerContainer.data
    property alias barContent: barContainer.data

    readonly property real targetWidth: Math.max(0, Math.min(maxWidth, expanded ? expandedWidth : compactWidth))
    readonly property real targetDrawerHeight: expanded ? Math.max(0, expandedContentHeight) : 0
    readonly property real stableExpandedWidth: maxWidth > 0 ? Math.min(maxWidth, expandedWidth) : expandedWidth
    readonly property real stableContentWidth: Math.max(0, stableExpandedWidth - 2 * horizontalPadding)
    readonly property real morphSpring: Math.max(3.5, Math.min(6.0, Theme.springMorphStiffness / 85.0))
    readonly property real morphDamping: Math.max(0.20, Math.min(0.48, Theme.springMorphDamping / 105.0))

    property real animWidth: targetWidth
    property real animDrawerHeight: targetDrawerHeight

    width: implicitWidth
    height: implicitHeight
    implicitWidth: animWidth
    implicitHeight: animDrawerHeight + barHeight + verticalPadding * 2

    Behavior on animWidth {
        enabled: !Motion.reduced
        SpringAnimation {
            spring: root.morphSpring
            damping: root.morphDamping
            epsilon: 0.5
        }
    }

    Behavior on animDrawerHeight {
        enabled: !Motion.reduced
        NumberAnimation {
            duration: Theme.durMediumMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: Theme.easeAppleCurve
        }
    }

    GlassSurface {
        id: island
        anchors {
            bottom: root.bottom
            horizontalCenter: root.horizontalCenter
        }
        width: root.animWidth
        height: root.animDrawerHeight + root.barHeight + root.verticalPadding * 2
        variant: "playerDock"
        radius: 18
        backdropSource: root.backdropSource

        Item {
            id: drawerViewport
            anchors {
                left: parent.left
                right: parent.right
                top: parent.top
                bottom: dividerLine.top
            }
            clip: true
            enabled: root.expanded
            opacity: root.expanded ? 1.0 : 0.0

            Behavior on opacity {
                enabled: !Motion.reduced
                NumberAnimation {
                    duration: Theme.durMediumMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }

            Item {
                id: drawerContainer
                anchors {
                    horizontalCenter: parent.horizontalCenter
                    top: parent.top
                    topMargin: root.verticalPadding
                }
                width: root.stableContentWidth
                height: Math.max(0, root.expandedContentHeight - 2 * root.verticalPadding)
                transform: Translate {
                    y: root.expanded ? 0 : 8
                    Behavior on y {
                        enabled: !Motion.reduced
                        NumberAnimation {
                            duration: Theme.durMediumMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }
                }
            }
        }

        Rectangle {
            id: dividerLine
            anchors {
                left: parent.left
                right: parent.right
                bottom: barContainer.top
                bottomMargin: root.animDrawerHeight > 2 ? root.verticalPadding : 0
            }
            height: 1
            color: "#1FFFFFFF"
            opacity: root.animDrawerHeight > 4 ? 1.0 : 0.0
        }

        Item {
            id: barContainer
            anchors {
                left: parent.left
                right: parent.right
                bottom: parent.bottom
                leftMargin: root.horizontalPadding
                rightMargin: root.horizontalPadding
                bottomMargin: root.verticalPadding
            }
            height: root.barHeight
        }
    }
}
