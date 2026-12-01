import QtQuick
import QtQuick.Layouts

Item {
    id: placeholderRoot
    property string heading: ""
    property string subtitle: ""
    property string badgeText: ""

    Rectangle {
        anchors.centerIn: parent
        width: Math.min(parent.width - 64, 520)
        implicitHeight: contentCol.implicitHeight + 56
        radius: Theme.radiusLg
        color: Theme.bgElev
        border.color: Theme.line2
        border.width: 1

        ColumnLayout {
            id: contentCol
            anchors.fill: parent
            anchors.margins: 28
            spacing: 12

            Rectangle {
                visible: placeholderRoot.badgeText.length > 0
                implicitWidth: badgeLabel.implicitWidth + 18
                implicitHeight: 24
                radius: Theme.radiusSm
                color: Theme.accentSoft
                border.color: Theme.accentLine
                border.width: 1

                Text {
                    id: badgeLabel
                    anchors.centerIn: parent
                    text: placeholderRoot.badgeText
                    color: Theme.accent
                    font.pixelSize: 11
                    font.weight: Font.DemiBold
                }
            }

            Text {
                Layout.fillWidth: true
                text: placeholderRoot.heading
                color: Theme.tx
                font.pixelSize: 22
                font.weight: Font.DemiBold
                wrapMode: Text.WordWrap
            }

            Text {
                Layout.fillWidth: true
                text: placeholderRoot.subtitle
                color: Theme.tx2
                font.pixelSize: 14
                lineHeight: 1.45
                wrapMode: Text.WordWrap
            }
        }
    }
}
