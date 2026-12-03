pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

ColumnLayout {
    id: backupRoot

    property Item backdropSource: null
    property bool backupDrawerOpen: false
    property bool restoreOverwrite: true
    property string backupStatusText: ""
    property color backupStatusTone: Theme.tx2

    signal toastRequested(string message)

    spacing: 0

    TextEdit {
        id: clipboardHelper
        visible: false
    }

    function exportBackupToClipboard() {
        var json = CoreBridge.exportBackupJson()
        if (json && json.length > 0) {
            clipboardHelper.text = json
            clipboardHelper.selectAll()
            clipboardHelper.copy()
            backupJsonInput.text = json
            backupStatusTone = Theme.ok
            backupStatusText = "已导出脱敏备份 JSON（" + json.length + " 字节），已自动复制到剪贴板。"
            toastRequested("已导出备份 JSON 到剪贴板")
        } else {
            backupStatusTone = Theme.err
            backupStatusText = "导出失败：" + (CoreBridge.lastError || "未知错误")
        }
    }

    function restoreBackupFromText(rawText) {
        var trimmed = String(rawText || "").trim()
        if (trimmed.length === 0) {
            backupStatusTone = Theme.warn
            backupStatusText = "请先粘贴备份 JSON 内容，或点击「从剪贴板恢复」。"
            return
        }
        var res = CoreBridge.restoreBackupJson(trimmed, restoreOverwrite)
        if (res && res.ok) {
            var favs = Number(res.favorites_restored || 0)
            var hist = Number(res.history_restored || 0)
            var search = Number(res.search_history_restored || 0)
            backupStatusTone = Theme.ok
            backupStatusText = "恢复成功：收藏 " + favs + " 条 · 观看记录 " + hist + " 条 · 搜索记录 " + search + " 条。"
            toastRequested("本地备份已恢复")
        } else {
            backupStatusTone = Theme.err
            backupStatusText = "恢复失败：" + String((res && res.error) || CoreBridge.lastError || "JSON 格式无效")
        }
    }

    function restoreBackupFromClipboard() {
        clipboardHelper.text = ""
        clipboardHelper.paste()
        var pasted = String(clipboardHelper.text || "")
        if (pasted.trim().length > 0) {
            backupJsonInput.text = pasted
        }
        restoreBackupFromText(pasted)
    }

    HairlineSectionHeader {
        Layout.fillWidth: true
        title: "本地数据备份与恢复"
        subtitle: "导出内容仅包含配置元数据、片单与观看进度，绝不包含系统凭据"
        showBottomLine: true
    }

    CompactSettingRow {
        Layout.fillWidth: true
        showDivider: backupRoot.backupDrawerOpen || backupRoot.backupStatusText.length > 0
        title: "脱敏数据导出与 JSON 恢复"
        trailingItem: RowLayout {
            spacing: 8
            CinemaPillButton {
                variant: "glass"
                buttonHeight: 32
                fontSize: Theme.fontLabel
                backdropSource: backupRoot.backdropSource
                iconName: "upload"
                iconSize: 13
                text: "导出到剪贴板"
                onClicked: backupRoot.exportBackupToClipboard()
            }
            CinemaPillButton {
                variant: "primary"
                buttonHeight: 32
                fontSize: Theme.fontLabel
                iconName: "download"
                iconSize: 13
                text: "从剪贴板恢复"
                onClicked: backupRoot.restoreBackupFromClipboard()
            }
            CinemaPillButton {
                variant: "glass"
                buttonHeight: 32
                fontSize: Theme.fontLabel
                backdropSource: backupRoot.backdropSource
                active: backupRoot.backupDrawerOpen
                text: backupRoot.backupDrawerOpen ? "收起 JSON" : "粘贴 JSON"
                onClicked: backupRoot.backupDrawerOpen = !backupRoot.backupDrawerOpen
            }
        }
    }

    ColumnLayout {
        visible: backupRoot.backupDrawerOpen
        Layout.fillWidth: true
        Layout.topMargin: 12
        Layout.bottomMargin: 8
        spacing: 10

        ScrollView {
            Layout.fillWidth: true
            Layout.preferredHeight: 140
            background: Rectangle {
                radius: Theme.radiusMd
                color: Theme.surfaceWell
                border.width: 1
                border.color: backupJsonInput.activeFocus ? Theme.accentLine : Theme.line
            }
            TextArea {
                id: backupJsonInput
                padding: 10
                placeholderText: "在此粘贴导出的脱敏备份 JSON 文本..."
                color: Theme.tx
                placeholderTextColor: Theme.tx3
                font.pixelSize: Theme.fontCaption
                font.family: "Consolas"
                wrapMode: TextEdit.Wrap
                selectByMouse: true
            }
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: 12
            Text {
                text: "覆盖已有记录"
                color: Theme.tx2
                font.pixelSize: Theme.fontLabel
            }
            AppleSwitch {
                checked: backupRoot.restoreOverwrite
                Accessible.name: "覆盖已有记录"
                onToggled: backupRoot.restoreOverwrite = checked
            }
            Item { Layout.fillWidth: true }
            CinemaPillButton {
                variant: "glass"
                buttonHeight: 32
                fontSize: Theme.fontLabel
                backdropSource: backupRoot.backdropSource
                text: "清空"
                onClicked: {
                    backupJsonInput.text = ""
                    backupRoot.backupStatusText = ""
                }
            }
            CinemaPillButton {
                variant: "primary"
                buttonHeight: 32
                fontSize: Theme.fontLabel
                iconName: "check"
                iconSize: 13
                text: "确认恢复 JSON"
                onClicked: backupRoot.restoreBackupFromText(backupJsonInput.text)
            }
        }
    }

    Text {
        visible: backupRoot.backupStatusText.length > 0
        Layout.fillWidth: true
        Layout.topMargin: 8
        Layout.bottomMargin: 6
        text: backupRoot.backupStatusText
        color: backupRoot.backupStatusTone
        font.pixelSize: Theme.fontCaption
        wrapMode: Text.Wrap
    }
}
