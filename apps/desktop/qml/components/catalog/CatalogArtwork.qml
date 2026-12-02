pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: artwork
    property url source
    property size sourceSize: Qt.size(360, 540)
    property real radius: 16
    property bool highlighted: false
    property bool zoomed: false
    property bool shadow: false
    property color fillColor: Theme.fill
    property color placeholderColor: Theme.tx3
    property int placeholderSize: 26

    Rectangle {
        id: plate
        anchors.fill: parent
        radius: artwork.radius
        color: artwork.fillColor
        layer.enabled: artwork.shadow
        layer.effect: MultiEffect {
            shadowEnabled: true
            shadowColor: "#33000000"
            shadowOpacity: artwork.highlighted ? 0.95 : 0.6
            shadowVerticalOffset: artwork.highlighted ? 8 : 5
            shadowBlur: 0.65
            Behavior on shadowOpacity {
                NumberAnimation {
                    duration: Motion.reduced ? 0 : Theme.durPressMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }
    }
    IrisIcon {
        anchors.centerIn: parent
        visible: picture.status !== Image.Ready
        name: "film"
        size: artwork.placeholderSize
        color: artwork.placeholderColor
    }
    Item {
        anchors.fill: parent
        clip: true
        visible: opacity > 0
        opacity: picture.status === Image.Ready ? 1 : 0
        layer.enabled: visible
        layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: mask }
        Behavior on opacity {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durFastMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
        Image {
            id: picture
            anchors.fill: parent
            source: artwork.source
            sourceSize: artwork.sourceSize
            fillMode: Image.PreserveAspectCrop
            asynchronous: true
            smooth: true
            mipmap: false
            scale: artwork.zoomed ? 1.05 : 1
            Behavior on scale {
                NumberAnimation {
                    duration: Motion.reduced ? 0 : Theme.durImageZoomMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }
    }
    Rectangle {
        id: mask
        anchors.fill: parent
        radius: artwork.radius
        color: "#FFFFFF"
        antialiasing: true
        visible: false
        layer.enabled: picture.status === Image.Ready
    }
    Rectangle {
        anchors.fill: parent
        radius: artwork.radius
        color: "transparent"
        border.color: artwork.highlighted ? Theme.accentLine : Theme.darkMode ? "#24FFFFFF" : "#14000000"
    }
}
