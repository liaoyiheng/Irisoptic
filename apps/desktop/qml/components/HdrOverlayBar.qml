import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Player 1.0

Window {
    id: hdrBar
    visible: HdrPlayerController.hdrActive
    flags: Qt.Tool | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint
    color: "transparent"

    readonly property rect targetGeo: HdrPlayerController.windowGeometry
    width: Math.max(420, Math.min(640, targetGeo.width > 0 ? targetGeo.width - 48 : 520))
    height: 54
    x: targetGeo.width > 0 ? Math.round(targetGeo.x + (targetGeo.width - width) / 2) : 120
    y: targetGeo.height > 0 ? Math.round(targetGeo.y + targetGeo.height - height - 20) : 120

    Rectangle {
        anchors.fill: parent
        radius: Theme.radiusLg
        color: Theme.bgOverlay
        border.color: Theme.accentLine
        border.width: 1

        RowLayout {
            anchors.fill: parent
            anchors.leftMargin: 14
            anchors.rightMargin: 14
            spacing: 10

            Rectangle {
                implicitWidth: 44
                implicitHeight: 22
                radius: Theme.radiusSm
                color: Theme.accentSoft
                border.color: Theme.accentLine
                Text {
                    anchors.centerIn: parent
                    text: "HDR"
                    color: Theme.accent
                    font.pixelSize: 11
                    font.weight: Font.Bold
                }
            }

            Text {
                Layout.fillWidth: true
                text: HdrPlayerController.statusText
                color: Theme.tx
                font.pixelSize: 12
                elide: Text.ElideRight
            }

            Button {
                text: HdrPlayerController.playing ? "暂停" : "播放"
                onClicked: HdrPlayerController.togglePause()
                contentItem: Text {
                    text: parent.text
                    color: Theme.tx
                    font.pixelSize: 12
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                }
                background: Rectangle {
                    implicitWidth: 62
                    implicitHeight: 30
                    radius: Theme.radiusSm
                    color: parent.hovered ? Theme.fill3 : Theme.fill2
                    border.color: Theme.line2
                }
            }

            Button {
                text: "退出原生 HDR"
                onClicked: HdrPlayerController.closeNativeHdr()
                contentItem: Text {
                    text: parent.text
                    color: Theme.accentTx
                    font.pixelSize: 12
                    font.weight: Font.DemiBold
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                }
                background: Rectangle {
                    implicitWidth: 96
                    implicitHeight: 30
                    radius: Theme.radiusSm
                    color: parent.hovered ? Theme.accentHover : Theme.accent
                }
            }
        }
    }
}
