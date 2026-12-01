import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Player 1.0

Item {
    id: settingsPage
    property string mpvVersion: ""
    property string selectedCategory: "general" // general, accounts, runtime

    readonly property string activeRecMode: {
        var m = String(CoreBridge.homeRecommendMode || "douban").toLowerCase()
        if (m === "site" || m === "off") return m
        return "douban"
    }

    readonly property var categories: [
        { k: "general", name: "推荐与外观", icon: "sliders" },
        { k: "accounts", name: "账号与授权", icon: "key" },
        { k: "runtime", name: "解码与运行环境", icon: "monitor" }
    ]

    function openAccountsTab() {
        selectedCategory = "accounts"
    }

    Flickable {
        id: setScroll
        anchors.fill: parent
        contentWidth: width
        contentHeight: setRootCol.implicitHeight + 56
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

        ColumnLayout {
            id: setRootCol
            anchors { left: parent.left; right: parent.right; top: parent.top; topMargin: 64; leftMargin: 32; rightMargin: 32 }
            spacing: 24

            // Cinema Atelier Header
            ColumnLayout {
                Layout.fillWidth: true; spacing: 4
                Text { text: "系统设置与解码内核"; color: Theme.tx; font.pixelSize: 30; font.weight: Font.DemiBold }
                Text { text: "首页推荐来源 · Cinema Atelier 主题 · 账号授权 · libmpv / HDR10 诊断"; color: Theme.tx2; font.pixelSize: 13 }
            }

            // Left 200px Category List + Right .dk-panel
            RowLayout {
                Layout.fillWidth: true
                spacing: 24

                // Left 200px Category List
                ColumnLayout {
                    Layout.preferredWidth: 200
                    Layout.alignment: Qt.AlignTop
                    spacing: 4

                    Repeater {
                        model: settingsPage.categories
                        delegate: Rectangle {
                            required property var modelData
                            readonly property bool active: settingsPage.selectedCategory === modelData.k
                            Layout.fillWidth: true
                            height: 38
                            radius: 10
                            color: active ? Theme.priBg : (catMouse.containsMouse ? Theme.bgElev2 : "transparent")

                            RowLayout {
                                anchors { fill: parent; leftMargin: 12; rightMargin: 12 }
                                spacing: 10
                                IrisIcon { name: modelData.icon; size: 15; color: active ? Theme.priTx : Theme.tx2 }
                                Text {
                                    Layout.fillWidth: true
                                    text: modelData.name
                                    color: active ? Theme.priTx : (catMouse.containsMouse ? Theme.tx : Theme.tx2)
                                    font.pixelSize: 13
                                    font.weight: active ? Font.DemiBold : Font.Medium
                                    elide: Text.ElideRight
                                }
                            }

                            MouseArea {
                                id: catMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                                onClicked: settingsPage.selectedCategory = modelData.k
                            }
                        }
                    }
                }

                // Right Settings Content Panel (.dk-panel)
                Rectangle {
                    Layout.fillWidth: true
                    Layout.alignment: Qt.AlignTop
                    implicitHeight: rightStack.implicitHeight + 36
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line
                    clip: true

                    StackLayout {
                        id: rightStack
                        anchors { left: parent.left; right: parent.right; top: parent.top; margins: 18 }
                        currentIndex: settingsPage.selectedCategory === "general" ? 0 : (settingsPage.selectedCategory === "accounts" ? 1 : 2)

                        // Cat 0: 推荐与外观
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 16

                            // Home Recommendation Source
                            RowLayout {
                                Layout.fillWidth: true; spacing: 16
                                ColumnLayout {
                                    Layout.fillWidth: true; spacing: 3
                                    Text { text: "首页推荐来源"; color: Theme.tx; font.pixelSize: 15; font.weight: Font.DemiBold }
                                    Text {
                                        Layout.fillWidth: true
                                        text: settingsPage.activeRecMode === "douban"
                                            ? "豆瓣默认：放映室展示豆瓣实时榜单，点击影片自动跨站检索"
                                            : (settingsPage.activeRecMode === "site"
                                                ? "站点推荐：放映室直接展示当前激活站点的实时推荐"
                                                : "关闭：隐藏放映室推荐画册，仅保留继续观看与引擎面板")
                                        color: Theme.tx2; font.pixelSize: 12; wrapMode: Text.WordWrap
                                    }
                                }

                                Rectangle {
                                    implicitHeight: 34; implicitWidth: recSegRow.implicitWidth + 6
                                    radius: 10; color: Theme.bgSunk; border.width: 1; border.color: Theme.line
                                    Row {
                                        id: recSegRow
                                        anchors.centerIn: parent; spacing: 2
                                        Repeater {
                                            model: [
                                                { id: "douban", label: "豆瓣默认" },
                                                { id: "site", label: "站点推荐" },
                                                { id: "off", label: "关闭" }
                                            ]
                                            delegate: Button {
                                                required property var modelData
                                                readonly property bool on: settingsPage.activeRecMode === modelData.id
                                                text: modelData.label
                                                onClicked: CoreBridge.setHomeRecommendMode(modelData.id)
                                                contentItem: Text {
                                                    text: parent.text; color: on ? Theme.priTx : Theme.tx2
                                                    font.pixelSize: 12; font.weight: on ? Font.DemiBold : Font.Normal
                                                    horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                                                }
                                                background: Rectangle {
                                                    implicitHeight: 28; implicitWidth: Math.max(54, parent.contentItem.implicitWidth + 20); radius: 8
                                                    color: on ? Theme.priBg : (parent.hovered ? Theme.fill : "transparent")
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }

                            // Dark / Light Theme
                            RowLayout {
                                Layout.fillWidth: true; spacing: 16
                                ColumnLayout {
                                    Layout.fillWidth: true; spacing: 3
                                    Text { text: "深色主题（Cinema Atelier）"; color: Theme.tx; font.pixelSize: 15; font.weight: Font.DemiBold }
                                    Text {
                                        text: Theme.darkMode
                                            ? "当前：纯黑哑光暗房（#000000 / #101014）"
                                            : "当前：纯白哑光画册（#FFFFFF / #F4F4F7）"
                                        color: Theme.tx2; font.pixelSize: 12
                                    }
                                }
                                Switch {
                                    checked: Theme.darkMode
                                    onToggled: Theme.darkMode = checked
                                }
                            }
                        }

                        // Cat 1: 账号与授权 (embedded AccountSettingsPage)
                        AccountSettingsPage {
                            Layout.fillWidth: true
                            implicitHeight: 440
                            onBackRequested: settingsPage.selectedCategory = "general"
                        }

                        // Cat 2: 解码与运行环境
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 14

                            RowLayout {
                                Layout.fillWidth: true
                                Text { text: "Rust 核心版本 (iris-core)"; color: Theme.tx2; font.pixelSize: 13; Layout.fillWidth: true }
                                Text { text: CoreBridge.coreVersion.length > 0 ? CoreBridge.coreVersion : "未知"; color: Theme.tx; font.pixelSize: 13; font.family: "Consolas"; font.weight: Font.Medium }
                            }
                            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }
                            RowLayout {
                                Layout.fillWidth: true
                                Text { text: "播放器内核 (libmpv)"; color: Theme.tx2; font.pixelSize: 13; Layout.fillWidth: true }
                                Text { text: settingsPage.mpvVersion.length > 0 ? settingsPage.mpvVersion : "未就绪"; color: Theme.tx; font.pixelSize: 13; font.family: "Consolas"; font.weight: Font.Medium }
                            }
                            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }
                            RowLayout {
                                Layout.fillWidth: true
                                Text { text: "平台运行时"; color: Theme.tx2; font.pixelSize: 13; Layout.fillWidth: true }
                                Text { text: "windows-desktop (JS / HTTP 站点原生执行)"; color: Theme.tx; font.pixelSize: 13 }
                            }
                            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }
                            RowLayout {
                                Layout.fillWidth: true
                                Text { text: "原生 HDR 输出 (gpu-next / D3D11)"; color: Theme.tx2; font.pixelSize: 13; Layout.fillWidth: true }
                                Text {
                                    text: HdrPlayerController.hdrModeSupported ? "支持" : "不可用"
                                    color: HdrPlayerController.hdrModeSupported ? Theme.ok : Theme.warn
                                    font.pixelSize: 13; font.weight: Font.DemiBold
                                }
                            }
                            Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }
                            RowLayout {
                                Layout.fillWidth: true
                                Text { text: "Windows 媒体控制 (SMTC)"; color: Theme.tx2; font.pixelSize: 13; Layout.fillWidth: true }
                                Text {
                                    text: CoreBridge.smtcReady ? "已连接" : "未连接"
                                    color: CoreBridge.smtcReady ? Theme.ok : Theme.tx3
                                    font.pixelSize: 13; font.weight: Font.DemiBold
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
