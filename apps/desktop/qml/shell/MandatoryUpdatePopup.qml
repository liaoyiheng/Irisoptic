pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Popup {
    id: popup

    property Item backdropSource: null
    property var updateInfo: null
    property var downloadStatus: ({ state: "idle", percent: 0, downloaded_bytes: 0, total_bytes: 0, speed_bytes_per_sec: 0 })
    property string errorText: ""

    signal errorOccurred(string message)

    anchors.centerIn: Overlay.overlay
    width: Math.min(480, Overlay.overlay ? Overlay.overlay.width - 48 : 480)
    height: mandatoryCol.implicitHeight + 48
    padding: 0
    modal: true
    focus: true
    closePolicy: Popup.NoEscape
    background: Item {}

    readonly property string dlState: String((downloadStatus && downloadStatus.state) || "idle")
    readonly property bool busy: dlState === "downloading" || dlState === "verifying"

    Overlay.modal: Rectangle {
        color: Qt.rgba(0, 0, 0, 0.62)
    }

    GlassSurface {
        anchors.fill: parent
        variant: "strong"
        radius: Theme.radiusXl
        backdropSource: popup.backdropSource
    }

    ColumnLayout {
        id: mandatoryCol
        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 24; rightMargin: 24 }
        spacing: 12

        RowLayout {
            Layout.fillWidth: true
            spacing: 8
            Rectangle {
                Layout.preferredWidth: mandTag.implicitWidth + 16; Layout.preferredHeight: 24; radius: 12
                color: Qt.alpha(Theme.err, 0.16)
                Text {
                    id: mandTag; anchors.centerIn: parent
                    text: "强制更新"; color: Theme.err
                    font.pixelSize: Theme.fontCaption; font.weight: Font.Bold
                }
            }
            Text {
                Layout.fillWidth: true
                text: "Irisoptic v" + String((popup.updateInfo && popup.updateInfo.latest_version) || "")
                color: Theme.tx; font.pixelSize: Theme.fontModalTitle; font.weight: Font.Bold
                font.features: ({ "tnum": 1 })
            }
        }

        Text {
            Layout.fillWidth: true
            text: "当前版本需升级后方可继续使用，请下载并安装最新版本。"
            color: Theme.tx2; font.pixelSize: Theme.fontLabel; wrapMode: Text.WordWrap
        }

        Rectangle {
            Layout.fillWidth: true
            Layout.preferredHeight: Math.min(180, mandNotes.implicitHeight + 20)
            radius: Theme.radiusMd; color: Theme.surfaceWell; border.width: 1; border.color: Theme.line
            ScrollView {
                anchors { fill: parent; margins: 10 }
                clip: true
                Text {
                    id: mandNotes
                    width: parent.width
                    text: String((popup.updateInfo && popup.updateInfo.release_notes) || "包含重要稳定性与安全更新。")
                    color: Theme.tx2; font.pixelSize: Theme.fontLabel; wrapMode: Text.WordWrap
                }
            }
        }

        ColumnLayout {
            visible: popup.dlState !== "idle"
            Layout.fillWidth: true
            spacing: 6
            RowLayout {
                Layout.fillWidth: true
                Text {
                    Layout.fillWidth: true
                    text: popup.dlState === "ready" ? "安装包已就绪"
                        : (popup.dlState === "verifying" ? "正在校验 SHA-256…"
                        : (popup.dlState === "failed" ? "下载失败" : "正在下载更新…"))
                    color: popup.dlState === "ready" ? Theme.ok
                        : (popup.dlState === "failed" ? Theme.err : Theme.tx)
                    font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold
                }
                Text {
                    text: Number((popup.downloadStatus && popup.downloadStatus.percent) || 0) + "%"
                    color: Theme.tx2; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 })
                }
            }
            Rectangle {
                Layout.fillWidth: true; Layout.preferredHeight: 6; radius: 3; color: Theme.surfaceWell; clip: true
                Rectangle {
                    height: parent.height; radius: 3
                    width: Math.max(0, Math.min(1, Number((popup.downloadStatus && popup.downloadStatus.percent) || 0) / 100)) * parent.width
                    gradient: Gradient {
                        orientation: Gradient.Horizontal
                        GradientStop { position: 0.0; color: Theme.prismStart }
                        GradientStop { position: 1.0; color: Theme.prismEnd }
                    }
                }
            }
        }

        Text {
            visible: popup.errorText.length > 0
            Layout.fillWidth: true
            text: popup.errorText
            color: Theme.err; font.pixelSize: Theme.fontCaption; wrapMode: Text.WordWrap
        }

        RowLayout {
            Layout.fillWidth: true
            Item { Layout.fillWidth: true }
            CinemaPillButton {
                variant: "cinema"; buttonHeight: 38; fontSize: Theme.fontLabel
                iconName: popup.dlState === "ready" ? "check" : "download"
                enabled: !popup.busy && Boolean(popup.updateInfo && popup.updateInfo.package)
                text: popup.dlState === "ready"
                    ? "立即安装并重启"
                    : (popup.busy ? "下载中…" : "立即下载")
                onClicked: {
                    popup.errorOccurred("")
                    if (popup.dlState === "ready") {
                        const res = CoreBridge.installDownloadedUpdate(
                            String(popup.downloadStatus.local_path || ""),
                            String(popup.downloadStatus.package_type || "")
                        )
                        if (!res || !res.ok) {
                            popup.errorOccurred(String((res && res.error) || "启动安装失败"))
                        }
                    } else {
                        CoreBridge.startAppUpdateDownloadAsync(
                            String((popup.updateInfo && popup.updateInfo.latest_version) || ""),
                            popup.updateInfo.package
                        )
                    }
                }
            }
        }
    }
}
