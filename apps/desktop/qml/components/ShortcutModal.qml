pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Popup {
    id: modal
    modal: true
    focus: true
    closePolicy: Popup.CloseOnPressOutside | Popup.CloseOnEscape
    anchors.centerIn: parent
    width: Math.min(540, parent ? parent.width - 32 : 540)
    leftPadding: 24
    rightPadding: 24
    topPadding: 22
    bottomPadding: 22
    Overlay.modal: Rectangle { color: "#8F06070A" }
    background: LiquidGlassPanel { tier: "slab"; radius: 26; baseColor: Theme.elevated }
    enter: Transition {
        ParallelAnimation {
            NumberAnimation { property: "opacity"; from: 0; to: 1; duration: Theme.reducedMotion ? 0 : 200; easing.type: Easing.OutQuad }
            NumberAnimation {
                property: "scale"
                from: Theme.reducedMotion ? 1 : 0.94
                to: 1
                duration: Theme.reducedMotion ? 0 : 240
                easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline
                easing.bezierCurve: Theme.easeSpring
            }
        }
    }

    readonly property var shortcutRows: [
        { keys: ["Ctrl+K", "/"], desc: qsTr("打开命令面板 / 聚焦全局搜索") },
        { keys: ["1–4"], desc: qsTr("切换追剧 / 追番 / 直播 / 电视") },
        { keys: ["["], desc: qsTr("折叠 / 展开左侧导航栏") },
        { keys: ["Alt+←", "Alt+→"], desc: qsTr("页面历史后退 / 前进") },
        { keys: ["Space", "←", "→"], desc: qsTr("播放暂停 / 快退快进 10 秒") },
        { keys: ["↑", "↓", "M"], desc: qsTr("音量调节或 IPTV 换台 / 静音") },
        { keys: ["F / 双击", "0–9", "Esc"], desc: qsTr("全屏切换 / 电视数字直选台 / 逐层返回") }
    ]

    contentItem: ColumnLayout {
        spacing: 14
        RowLayout {
            Layout.fillWidth: true
            Label {
                Layout.fillWidth: true
                text: qsTr("Windows 桌面键盘快捷键")
                font.pixelSize: 17
                font.bold: true
                color: Theme.textPrimary
            }
            LiquidGlassButton {
                variant: "orb"
                compact: true
                iconName: "close"
                accessibleName: qsTr("关闭")
                onClicked: modal.close()
            }
        }
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 8
            Repeater {
                model: modal.shortcutRows
                delegate: Rectangle {
                    id: sheetRow
                    required property var modelData
                    Layout.fillWidth: true
                    implicitHeight: Math.max(44, rowLayout.implicitHeight + 20)
                    radius: 15
                    color: rowHover.hovered ? Theme.infoBg : (Theme.dark ? Theme.white(0.045) : Theme.ink(0.035))
                    border.width: 1
                    border.color: rowHover.hovered ? Theme.edge : (Theme.dark ? Theme.white(0.08) : Theme.ink(0.07))
                    HoverHandler { id: rowHover }
                    RowLayout {
                        id: rowLayout
                        anchors.fill: parent
                        anchors.leftMargin: 14
                        anchors.rightMargin: 14
                        spacing: 12
                        Label {
                            Layout.fillWidth: true
                            text: sheetRow.modelData.desc
                            color: Theme.textSecondary
                            font.pixelSize: 13
                            wrapMode: Text.Wrap
                        }
                        Row {
                            spacing: 4
                            Repeater {
                                model: sheetRow.modelData.keys
                                delegate: Rectangle {
                                    id: kbdCap
                                    required property string modelData
                                    implicitWidth: kbdLabel.implicitWidth + 12
                                    height: 24
                                    radius: 6
                                    color: Theme.infoBg
                                    border.width: 1
                                    border.color: Theme.edge
                                    Label {
                                        id: kbdLabel
                                        anchors.centerIn: parent
                                        text: kbdCap.modelData
                                        color: Theme.textPrimary
                                        font.family: "Consolas"
                                        font.pixelSize: 11
                                        font.weight: Font.DemiBold
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
