pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: rowRoot

    property string title: ""
    property string subtitle: ""
    property bool showDivider: true
    default property alias trailingItem: rowTrailing.data

    implicitWidth: 320
    implicitHeight: Math.max(50, rowContent.implicitHeight + 20)

    RowLayout {
        id: rowContent
        anchors {
            left: parent.left
            right: parent.right
            verticalCenter: parent.verticalCenter
            leftMargin: 4
            rightMargin: 4
        }
        spacing: 16

        ColumnLayout {
            Layout.fillWidth: true
            spacing: 2

            Text {
                Layout.fillWidth: true
                text: rowRoot.title
                color: Theme.tx
                font.pixelSize: Theme.fontBody
                font.weight: Font.Medium
                elide: Text.ElideRight
            }

            Text {
                visible: rowRoot.subtitle.length > 0
                Layout.fillWidth: true
                text: rowRoot.subtitle
                color: Theme.tx3
                font.pixelSize: Theme.fontCaption
                elide: Text.ElideRight
            }
        }

        RowLayout {
            id: rowTrailing
            spacing: 8
        }
    }

    Rectangle {
        visible: rowRoot.showDivider
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        height: 1
        color: Theme.line
    }
}
