import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: connectPage

    readonly property bool lanRunning: CoreBridge.lanServerUrl.length > 0
    readonly property string lanPushUrl: lanRunning ? CoreBridge.lanServerUrl : "尚未启动局域网服务"
    property string syncFeedback: "点击下方按钮可导出本地脱敏备份（不含任何凭据）"
    property string copyFeedback: ""

    TextEdit {
        id: clipboardHelper
        visible: false
    }

    function copyLanAddress() {
        if (!lanRunning) {
            copyFeedback = "请先启动局域网服务"
            feedbackResetTimer.restart()
            return
        }
        clipboardHelper.text = lanPushUrl
        clipboardHelper.selectAll()
        clipboardHelper.copy()
        copyFeedback = "已复制局域网监听地址"
        feedbackResetTimer.restart()
    }

    function startLanService() {
        var url = CoreBridge.startLanServer("Irisoptic Desktop")
        if (url && url.length > 0) {
            copyFeedback = "局域网服务已启动：" + url
        } else {
            copyFeedback = "启动失败：" + (CoreBridge.lastError || "未知错误")
        }
        feedbackResetTimer.restart()
    }

    Timer {
        id: feedbackResetTimer
        interval: 3200
        onTriggered: connectPage.copyFeedback = ""
    }

    Flickable {
        id: connectScroll
        anchors.fill: parent
        contentWidth: width
        contentHeight: connectCol.implicitHeight + 56
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

        ColumnLayout {
            id: connectCol
            anchors { left: parent.left; right: parent.right; top: parent.top; topMargin: 64; leftMargin: 32; rightMargin: 32 }
            spacing: 24

            // Cinema Atelier Header
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 4
                Text { text: "多端互联与投屏"; color: Theme.tx; font.pixelSize: 30; font.weight: Font.DemiBold }
                Text { text: "局域网推送与浏览器遥控 · 跨端脱敏备份 · 凭据严格隔离"; color: Theme.tx2; font.pixelSize: 13 }
            }

            // Two-Column .dk-panel Grid
            GridLayout {
                Layout.fillWidth: true
                columns: 2
                columnSpacing: 24
                rowSpacing: 24

                // Left Panel: LAN Push & Remote Control
                Rectangle {
                    Layout.fillWidth: true
                    Layout.alignment: Qt.AlignTop
                    implicitHeight: lanPanelCol.implicitHeight + 40
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line

                    ColumnLayout {
                        id: lanPanelCol
                        anchors { left: parent.left; right: parent.right; top: parent.top; margins: 20 }
                        spacing: 14

                        RowLayout {
                            Layout.fillWidth: true
                            Text { text: "局域网推送与浏览器遥控"; color: Theme.tx; font.pixelSize: 18; font.weight: Font.DemiBold }
                            Item { Layout.fillWidth: true }
                            Rectangle {
                                implicitWidth: lanStatusTxt.implicitWidth + 16; implicitHeight: 24; radius: 6
                                color: connectPage.lanRunning ? Theme.accentSoft : Theme.bgElev2
                                Text {
                                    id: lanStatusTxt; anchors.centerIn: parent
                                    text: connectPage.lanRunning ? "LAN 在线" : "未启动"
                                    color: connectPage.lanRunning ? Theme.ok : Theme.tx3
                                    font.pixelSize: 11; font.weight: Font.DemiBold
                                }
                            }
                        }

                        Text {
                            Layout.fillWidth: true
                            text: "启动本机 Rust LAN HTTP 服务后，同一 Wi-Fi 下的手机或电视浏览器访问监听地址，即可推送视频直链、导入配置仓或远程控制播放。"
                            color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.55; wrapMode: Text.WordWrap
                        }

                        Rectangle {
                            Layout.fillWidth: true; implicitHeight: 42; radius: 10; color: Theme.bgSunk
                            border.width: 1; border.color: connectPage.lanRunning ? Theme.accentLine : Theme.line2
                            RowLayout {
                                anchors { fill: parent; leftMargin: 12; rightMargin: 12 }
                                spacing: 8
                                IrisIcon { name: "qr"; size: 16; color: connectPage.lanRunning ? Theme.accent : Theme.tx3 }
                                Text {
                                    Layout.fillWidth: true
                                    text: connectPage.lanPushUrl
                                    color: connectPage.lanRunning ? Theme.accent : Theme.tx3
                                    font.pixelSize: 13; font.family: "Consolas"; elide: Text.ElideRight
                                }
                            }
                        }

                        RowLayout {
                            Layout.fillWidth: true; spacing: 10
                            Button {
                                onClicked: connectPage.startLanService()
                                contentItem: RowLayout {
                                    spacing: 6
                                    IrisIcon { name: "remote"; size: 13; color: Theme.priTx }
                                    Text { text: connectPage.lanRunning ? "刷新监听地址" : "启动局域网服务"; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold }
                                }
                                background: Rectangle { implicitWidth: 130; implicitHeight: 36; radius: 10; color: Theme.priBg; opacity: parent.hovered ? 0.92 : 1.0 }
                            }
                            Button {
                                enabled: connectPage.lanRunning
                                onClicked: connectPage.copyLanAddress()
                                contentItem: Text { text: "复制地址"; color: Theme.tx; font.pixelSize: 12; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                                background: Rectangle { implicitWidth: 86; implicitHeight: 36; radius: 10; color: parent.hovered ? Theme.fill2 : Theme.bgElev2; border.color: Theme.line2; opacity: parent.enabled ? 1.0 : 0.45 }
                            }
                        }

                        Text {
                            visible: connectPage.copyFeedback.length > 0
                            Layout.fillWidth: true
                            text: connectPage.copyFeedback
                            color: Theme.ok; font.pixelSize: 12; elide: Text.ElideRight
                        }
                    }
                }

                // Right Panel: Multi-Device Sync & Desensitized Backup
                Rectangle {
                    Layout.fillWidth: true
                    Layout.alignment: Qt.AlignTop
                    implicitHeight: syncPanelCol.implicitHeight + 40
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line

                    ColumnLayout {
                        id: syncPanelCol
                        anchors { left: parent.left; right: parent.right; top: parent.top; margins: 20 }
                        spacing: 14

                        RowLayout {
                            Layout.fillWidth: true
                            Text { text: "多端同步与脱敏备份"; color: Theme.tx; font.pixelSize: 18; font.weight: Font.DemiBold }
                            Item { Layout.fillWidth: true }
                            Rectangle {
                                implicitWidth: secBadge.implicitWidth + 14; implicitHeight: 24; radius: 6
                                color: Theme.accentSoft; border.width: 1; border.color: Theme.accentLine
                                Text { id: secBadge; anchors.centerIn: parent; text: "不同步凭据"; color: Theme.accent; font.pixelSize: 11; font.weight: Font.DemiBold }
                            }
                        }

                        Text {
                            Layout.fillWidth: true
                            text: "导出的 JSON 备份仅包含配置元数据、观看记录进度与我的片单。网盘 Cookie、Token、WebDAV 密码等敏感凭据严格隔离在本机 Windows 凭据管理器中，绝不导出。"
                            color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.55; wrapMode: Text.WordWrap
                        }

                        Button {
                            text: "导出脱敏备份到剪贴板"
                            onClicked: {
                                var json = CoreBridge.exportBackupJson()
                                if (json && json.length > 0) {
                                    clipboardHelper.text = json
                                    clipboardHelper.selectAll()
                                    clipboardHelper.copy()
                                    connectPage.syncFeedback = "已导出脱敏备份 JSON（" + json.length + " 字节，已复制到剪贴板）"
                                } else {
                                    connectPage.syncFeedback = "导出失败：" + (CoreBridge.lastError || "未知错误")
                                }
                            }
                            contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                            background: Rectangle { implicitWidth: 168; implicitHeight: 36; radius: 10; color: Theme.priBg; opacity: parent.hovered ? 0.92 : 1.0 }
                        }

                        Text {
                            Layout.fillWidth: true
                            text: connectPage.syncFeedback
                            color: Theme.tx3; font.pixelSize: 12; wrapMode: Text.WordWrap
                        }
                    }
                }
            }
        }
    }
}
