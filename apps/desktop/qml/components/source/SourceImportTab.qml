pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Flickable {
    id: importTab

    property Item backdropSource: null
    property bool importingRemote: false
    property string localError: ""
    property alias filePathText: filePathField.text

    signal loadSampleConfigRequested()
    signal chooseLocalFileRequested()
    signal importPathRequested(string rawPath)
    signal importTextRequested(string rawText)

    clip: true
    boundsBehavior: Flickable.StopAtBounds
    contentWidth: width
    contentHeight: importCol.implicitHeight + 40
    ScrollBar.vertical: CatalogScrollBar {}

    ColumnLayout {
        id: importCol
        anchors {
            left: parent.left
            right: parent.right
            top: parent.top
            margins: 24
        }
        spacing: 12

        RowLayout {
            Layout.fillWidth: true
            spacing: 10

            CinemaPillButton {
                variant: "primary"
                buttonHeight: 32
                fontSize: Theme.fontCaption
                leftPadding: 16
                rightPadding: 16
                text: "加载示例配置"
                enabled: CoreBridge.sampleConfigPath.length > 0
                onClicked: importTab.loadSampleConfigRequested()
            }

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 32
                fontSize: Theme.fontCaption
                leftPadding: 16
                rightPadding: 16
                text: "选择本地文件..."
                backdropSource: importTab.backdropSource
                onClicked: importTab.chooseLocalFileRequested()
            }

            Item { Layout.fillWidth: true }
        }

        Text {
            text: "远程配置 URL（支持 TVBox 配置或纯 JS 源包 manifest.json）或本地配置文件路径"
            color: Theme.tx2
            font.pixelSize: Theme.fontCaption
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: 8

            TextField {
                id: filePathField
                Layout.fillWidth: true
                Layout.preferredHeight: 36
                leftPadding: 12
                rightPadding: 12
                topPadding: 0
                bottomPadding: 0
                verticalAlignment: TextInput.AlignVCenter
                enabled: !importTab.importingRemote
                placeholderText: "支持 TVBox 配置地址或纯 JS 源包 manifest.json 地址"
                color: Theme.tx
                placeholderTextColor: Theme.tx3
                font.pixelSize: Theme.fontCaption
                onAccepted: importTab.importPathRequested(text)
                background: Rectangle {
                    implicitHeight: 36
                    radius: Theme.radiusMd
                    color: Theme.surfaceWell
                    border.width: 1
                    border.color: filePathField.activeFocus ? Theme.accentLine : Theme.line
                }
            }

            CinemaPillButton {
                variant: "primary"
                buttonHeight: 36
                fontSize: Theme.fontCaption
                leftPadding: 18
                rightPadding: 18
                text: importTab.importingRemote ? "导入中..." : "导入并激活"
                enabled: !importTab.importingRemote
                onClicked: importTab.importPathRequested(filePathField.text)
            }
        }

        Text {
            text: "或直接粘贴 TVBox JSON 配置文本"
            color: Theme.tx2
            font.pixelSize: Theme.fontCaption
        }

        Rectangle {
            Layout.fillWidth: true
            Layout.preferredHeight: 170
            radius: Theme.radiusMd
            color: Theme.surfaceWell
            border.width: 1
            border.color: jsonInput.activeFocus ? Theme.accentLine : Theme.line

            ScrollView {
                anchors { fill: parent; margins: 4 }
                TextArea {
                    id: jsonInput
                    placeholderText: "{\"sites\":[{\"key\":\"cms\",\"name\":\"示例站点\",\"type\":1,\"api\":\"https://...\"}]}"
                    color: Theme.tx
                    placeholderTextColor: Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    font.family: "Consolas"
                    wrapMode: TextEdit.WrapAnywhere
                    background: null
                }
            }
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: 10

            Text {
                Layout.fillWidth: true
                visible: importTab.localError.length > 0
                text: importTab.localError
                color: Theme.err
                font.pixelSize: Theme.fontCaption
                wrapMode: Text.WordWrap
            }

            Item {
                Layout.fillWidth: true
                visible: importTab.localError.length === 0
            }

            CinemaPillButton {
                variant: "primary"
                buttonHeight: 36
                fontSize: Theme.fontCaption
                leftPadding: 20
                rightPadding: 20
                text: "导入 JSON 文本"
                onClicked: importTab.importTextRequested(jsonInput.text)
            }
        }
    }
}
