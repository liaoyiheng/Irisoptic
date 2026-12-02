pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects

Item {
    id: artwork

    default property alias artworkContent: content.data
    property real cornerRadius: 20
    property color shadowColor: "#40000000"
    property real shadowOffset: 4
    property bool shadowEnabled: true

    Rectangle {
        anchors.fill: parent
        visible: artwork.shadowEnabled
        radius: artwork.cornerRadius
        color: Theme.bgElev2
        layer.enabled: artwork.shadowEnabled
        layer.effect: MultiEffect {
            shadowEnabled: true
            shadowColor: artwork.shadowColor
            shadowVerticalOffset: artwork.shadowOffset
            shadowBlur: 0.5
        }
    }

    Item {
        id: content
        anchors.fill: parent
        clip: true
        layer.enabled: true
        layer.effect: MultiEffect {
            autoPaddingEnabled: false
            maskEnabled: true
            maskSource: corners
        }
    }

    Rectangle {
        id: corners
        anchors.fill: parent
        visible: false
        layer.enabled: true
        antialiasing: true
        color: "white"
        radius: artwork.cornerRadius
    }
}
