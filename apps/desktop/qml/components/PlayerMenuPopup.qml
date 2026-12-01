import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts

Popup {
    id: menuPopup
    required property var player

    modal: true
    focus: true
    closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside
    width: 340
    height: Math.min(460, contentCol.implicitHeight + 28)
    padding: 14

    background: Rectangle {
        radius: Theme.radiusLg
        color: Theme.bgElev
        border.color: Theme.line2
        border.width: 1

        MouseArea {
            anchors.fill: parent
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    FileDialog {
        id: subtitleFileDialog
        title: "选择外挂字幕文件"
        nameFilters: ["字幕文件 (*.srt *.ass *.ssa *.vtt *.sub)", "所有文件 (*)"]
        onAccepted: {
            if (menuPopup.player) {
                menuPopup.player.loadExternalSubtitle(selectedFile.toString())
            }
        }
    }

    ScrollView {
        anchors.fill: parent
        clip: true
        contentWidth: availableWidth

        ColumnLayout {
            id: contentCol
            width: parent.width
            spacing: 12

            Text {
                text: "音轨"
                color: Theme.tx
                font.pixelSize: 13
                font.weight: Font.DemiBold
            }

            Flow {
                Layout.fillWidth: true
                spacing: 6

                Button {
                    text: "关闭音频"
                    onClicked: menuPopup.player.selectAudioTrack(0)
                    contentItem: Text { text: parent.text; color: Theme.tx2; font.pixelSize: 11 }
                    background: Rectangle {
                        implicitHeight: 26; implicitWidth: 68; radius: Theme.radiusSm
                        color: Theme.fill; border.color: Theme.line2
                    }
                }

                Repeater {
                    model: menuPopup.player ? menuPopup.player.audioTracks : []
                    delegate: Button {
                        required property var modelData
                        text: modelData.label || ("#" + modelData.id)
                        onClicked: menuPopup.player.selectAudioTrack(modelData.id)
                        contentItem: Text {
                            text: parent.text
                            color: modelData.selected ? Theme.accentTx : Theme.tx
                            font.pixelSize: 11
                            elide: Text.ElideRight
                        }
                        background: Rectangle {
                            implicitHeight: 26
                            radius: Theme.radiusSm
                            color: modelData.selected ? Theme.accent : Theme.fill2
                            border.color: modelData.selected ? Theme.accent : Theme.line2
                        }
                    }
                }
            }

            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }

            RowLayout {
                Layout.fillWidth: true
                Text {
                    text: "字幕轨"
                    color: Theme.tx
                    font.pixelSize: 13
                    font.weight: Font.DemiBold
                    Layout.fillWidth: true
                }
                Button {
                    text: "加载外挂字幕"
                    onClicked: subtitleFileDialog.open()
                    contentItem: Text { text: parent.text; color: Theme.accent; font.pixelSize: 11 }
                    background: Rectangle {
                        implicitHeight: 24; implicitWidth: 88; radius: Theme.radiusSm
                        color: Theme.accentSoft; border.color: Theme.accentLine
                    }
                }
            }

            Flow {
                Layout.fillWidth: true
                spacing: 6

                Button {
                    text: "关闭字幕"
                    onClicked: menuPopup.player.selectSubtitleTrack(0)
                    contentItem: Text { text: parent.text; color: Theme.tx2; font.pixelSize: 11 }
                    background: Rectangle {
                        implicitHeight: 26; implicitWidth: 68; radius: Theme.radiusSm
                        color: Theme.fill; border.color: Theme.line2
                    }
                }

                Repeater {
                    model: menuPopup.player ? menuPopup.player.subtitleTracks : []
                    delegate: Button {
                        required property var modelData
                        text: modelData.label || ("#" + modelData.id)
                        onClicked: menuPopup.player.selectSubtitleTrack(modelData.id)
                        contentItem: Text {
                            text: parent.text
                            color: modelData.selected ? Theme.accentTx : Theme.tx
                            font.pixelSize: 11
                            elide: Text.ElideRight
                        }
                        background: Rectangle {
                            implicitHeight: 26
                            radius: Theme.radiusSm
                            color: modelData.selected ? Theme.accent : Theme.fill2
                            border.color: modelData.selected ? Theme.accent : Theme.line2
                        }
                    }
                }
            }

            RowLayout {
                Layout.fillWidth: true
                spacing: 6
                Text {
                    text: "字幕延迟: " + (menuPopup.player ? menuPopup.player.subtitleDelay.toFixed(1) : "0.0") + "s"
                    color: Theme.tx2
                    font.pixelSize: 11
                    Layout.fillWidth: true
                }
                Button {
                    text: "-0.5s"
                    onClicked: menuPopup.player.setSubtitleDelay(menuPopup.player.subtitleDelay - 0.5)
                    contentItem: Text { text: parent.text; color: Theme.tx; font.pixelSize: 11 }
                    background: Rectangle { implicitWidth: 44; implicitHeight: 24; radius: Theme.radiusSm; color: Theme.fill2 }
                }
                Button {
                    text: "重置"
                    onClicked: menuPopup.player.setSubtitleDelay(0.0)
                    contentItem: Text { text: parent.text; color: Theme.tx2; font.pixelSize: 11 }
                    background: Rectangle { implicitWidth: 40; implicitHeight: 24; radius: Theme.radiusSm; color: Theme.fill }
                }
                Button {
                    text: "+0.5s"
                    onClicked: menuPopup.player.setSubtitleDelay(menuPopup.player.subtitleDelay + 0.5)
                    contentItem: Text { text: parent.text; color: Theme.tx; font.pixelSize: 11 }
                    background: Rectangle { implicitWidth: 44; implicitHeight: 24; radius: Theme.radiusSm; color: Theme.fill2 }
                }
            }

            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }

            Text {
                text: "画面比例"
                color: Theme.tx
                font.pixelSize: 13
                font.weight: Font.DemiBold
            }

            RowLayout {
                Layout.fillWidth: true
                spacing: 6
                Repeater {
                    model: ["auto", "16:9", "4:3", "fill"]
                    delegate: Button {
                        required property string modelData
                        readonly property bool active: menuPopup.player && menuPopup.player.aspectMode === modelData
                        text: modelData === "auto" ? "自动" : (modelData === "fill" ? "铺满" : modelData)
                        Layout.fillWidth: true
                        onClicked: menuPopup.player.aspectMode = modelData
                        contentItem: Text {
                            text: parent.text
                            color: active ? Theme.accentTx : Theme.tx
                            font.pixelSize: 11
                            horizontalAlignment: Text.AlignHCenter
                            verticalAlignment: Text.AlignVCenter
                        }
                        background: Rectangle {
                            implicitHeight: 26
                            radius: Theme.radiusSm
                            color: active ? Theme.accent : Theme.fill2
                            border.color: active ? Theme.accent : Theme.line2
                        }
                    }
                }
            }

            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }

            RowLayout {
                Layout.fillWidth: true
                Text {
                    text: "色彩调节"
                    color: Theme.tx
                    font.pixelSize: 13
                    font.weight: Font.DemiBold
                    Layout.fillWidth: true
                }
                Button {
                    text: "恢复默认"
                    onClicked: menuPopup.player.resetVideoFilters()
                    contentItem: Text { text: parent.text; color: Theme.tx2; font.pixelSize: 11 }
                    background: Rectangle { implicitWidth: 64; implicitHeight: 24; radius: Theme.radiusSm; color: Theme.fill }
                }
            }

            RowLayout {
                Layout.fillWidth: true
                Text { text: "亮度 " + (menuPopup.player ? menuPopup.player.brightness : 0); color: Theme.tx2; font.pixelSize: 11; Layout.preferredWidth: 62 }
                Slider {
                    Layout.fillWidth: true
                    from: -100; to: 100; stepSize: 1
                    value: menuPopup.player ? menuPopup.player.brightness : 0
                    onMoved: menuPopup.player.brightness = Math.round(value)
                }
            }

            RowLayout {
                Layout.fillWidth: true
                Text { text: "对比 " + (menuPopup.player ? menuPopup.player.contrast : 0); color: Theme.tx2; font.pixelSize: 11; Layout.preferredWidth: 62 }
                Slider {
                    Layout.fillWidth: true
                    from: -100; to: 100; stepSize: 1
                    value: menuPopup.player ? menuPopup.player.contrast : 0
                    onMoved: menuPopup.player.contrast = Math.round(value)
                }
            }

            RowLayout {
                Layout.fillWidth: true
                Text { text: "饱和 " + (menuPopup.player ? menuPopup.player.saturation : 0); color: Theme.tx2; font.pixelSize: 11; Layout.preferredWidth: 62 }
                Slider {
                    Layout.fillWidth: true
                    from: -100; to: 100; stepSize: 1
                    value: menuPopup.player ? menuPopup.player.saturation : 0
                    onMoved: menuPopup.player.saturation = Math.round(value)
                }
            }
        }
    }
}
