import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

ScrollBar {
    id: bar
    policy: ScrollBar.AsNeeded
    padding: 0
    implicitWidth: 6
    contentItem: Rectangle {
        implicitWidth: 6
        radius: width / 2
        color: Theme.line2
        opacity: bar.active || bar.hovered ? 1 : 0.7
    }
    background: Item {}
}
