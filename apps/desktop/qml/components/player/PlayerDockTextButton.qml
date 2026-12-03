pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

Button {
    id: txtBtn

    property string iconName: ""
    property string label: ""
    property bool active: false
    property bool tabular: false

    readonly property color ink: active ? Theme.cinemaAccent : (hovered ? "#FFFFFF" : "#D9F5F7FC")

    padding: 0
    leftPadding: label.length > 0 ? 10 : 0
    rightPadding: label.length > 0 ? 10 : 0
    implicitHeight: 30
    implicitWidth: label.length > 0 ? (rowContent.implicitWidth + leftPadding + rightPadding) : 32
    hoverEnabled: true
    PressScale { pressed: txtBtn.down; hoverScale: 1.03; pressScale: 0.96 }
    HoverHandler { cursorShape: Qt.PointingHandCursor }

    contentItem: Item {
        implicitWidth: rowContent.implicitWidth
        implicitHeight: rowContent.implicitHeight

        Row {
            id: rowContent
            anchors.centerIn: parent
            spacing: 5
            IrisIcon {
                visible: txtBtn.iconName.length > 0
                anchors.verticalCenter: parent.verticalCenter
                name: txtBtn.iconName
                size: 13
                color: txtBtn.ink
            }
            Text {
                visible: txtBtn.label.length > 0
                anchors.verticalCenter: parent.verticalCenter
                text: txtBtn.label
                color: txtBtn.ink
                font.pixelSize: 12
                font.weight: txtBtn.active ? Font.DemiBold : Font.Medium
                font.features: txtBtn.tabular ? ({ "tnum": 1 }) : ({})
            }
        }
    }
    background: Rectangle {
        radius: height / 2
        color: txtBtn.active
            ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.18)
            : (txtBtn.hovered ? "#1FFFFFFF" : "transparent")
        border.width: txtBtn.visualFocus || txtBtn.active ? 1 : 0
        border.color: txtBtn.visualFocus
            ? Theme.cinemaAccent
            : Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.5)
    }
}
