pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: emb

    property string mediaUrl: ""
    property string mediaTitle: ""
    property string activeDeviceName: ""
    readonly property bool canCast: /^https?:\/\//i.test(mediaUrl)
    property var devices: []
    property bool discovering: false
    property bool sending: false
    property string pendingDeviceName: ""
    property string discoveryError: ""
    property string castError: ""
    property bool discoveryFinished: false

    signal castConnected(string deviceName)
    signal castDisconnected()
    signal closeRequested()

    function discover() {
        if (discovering || sending) return
        devices = []
        discoveryError = ""
        castError = ""
        discovering = true
        CoreBridge.discoverDlnaRenderersAsync(3000)
    }

    function sendToDevice(location: string, friendlyName: string) {
        if (!canCast || discovering || sending) return
        castError = ""
        pendingDeviceName = friendlyName || "DLNA 设备"
        sending = true
        CoreBridge.castToDlnaRendererAsync(location, mediaUrl, mediaTitle)
    }

    function disconnect() {
        activeDeviceName = ""
        pendingDeviceName = ""
        castError = ""
        castDisconnected()
    }

    onVisibleChanged: {
        if (visible) {
            embScroll.contentY = 0
            if (!discovering && (!discoveryFinished || devices.length === 0)) {
                discover()
            }
        }
    }

    Connections {
        target: CoreBridge
        function onDlnaRenderersDiscovered(ok, foundDevices, error) {
            if (!emb.discovering) return
            emb.discoveryFinished = true
            emb.discovering = false
            if (ok) emb.devices = foundDevices || []
            else emb.discoveryError = error || "未知错误"
        }
        function onDlnaCastFinished(ok, error) {
            if (!emb.sending) return
            emb.sending = false
            if (ok) {
                emb.activeDeviceName = emb.pendingDeviceName || "DLNA 设备"
                emb.pendingDeviceName = ""
                emb.castConnected(emb.activeDeviceName)
            } else {
                emb.pendingDeviceName = ""
                emb.castError = error || "未知错误"
            }
        }
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 12

        RowLayout {
            Layout.fillWidth: true
            spacing: 8

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Text {
                    Layout.fillWidth: true
                    text: "DLNA 投屏"
                    color: "#F5F7FC"
                    font.pixelSize: 15
                    font.bold: true
                    elide: Text.ElideRight
                }
                Text {
                    Layout.fillWidth: true
                    text: emb.activeDeviceName.length > 0
                        ? ("正在推送至 " + emb.activeDeviceName)
                        : emb.discovering
                            ? "正在扫描局域网设备…"
                            : emb.devices.length > 0
                                ? ("发现 " + emb.devices.length + " 台设备")
                                : "局域网直推当前流"
                    color: emb.activeDeviceName.length > 0 ? Theme.ok : "#8CF5F7FC"
                    font.pixelSize: 12
                    font.features: ({ "tnum": 1 })
                    elide: Text.ElideRight
                }
            }

            Button {
                id: refreshBtn
                enabled: !emb.discovering && !emb.sending
                implicitHeight: 28
                implicitWidth: refRow.implicitWidth + 16
                padding: 0
                hoverEnabled: true
                opacity: enabled ? 1.0 : 0.48
                onClicked: emb.discover()
                PressScale { enabled: refreshBtn.enabled; pressed: refreshBtn.down; hoverScale: 1.03; pressScale: 0.96 }
                HoverHandler { cursorShape: refreshBtn.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

                contentItem: Row {
                    id: refRow
                    anchors.centerIn: parent
                    spacing: 5
                    IrisIcon {
                        anchors.verticalCenter: parent.verticalCenter
                        name: "refresh"
                        size: 12
                        color: Theme.cinemaAccent
                    }
                    Text {
                        anchors.verticalCenter: parent.verticalCenter
                        text: emb.discovering ? "搜索中…" : "重新搜索"
                        color: "#F5F7FC"
                        font.pixelSize: 12
                        font.weight: Font.Medium
                    }
                }
                background: Rectangle {
                    radius: height / 2
                    color: refreshBtn.hovered ? "#24FFFFFF" : "#14FFFFFF"
                    border.width: 1
                    border.color: refreshBtn.hovered ? "#4DFFFFFF" : "#24FFFFFF"
                }
            }

            Button {
                id: closeBtn
                implicitWidth: 28
                implicitHeight: 28
                padding: 0
                hoverEnabled: true
                Accessible.name: "收起投屏面板"
                onClicked: emb.closeRequested()
                PressScale { pressed: closeBtn.down; hoverScale: 1.05; pressScale: 0.94 }
                HoverHandler { cursorShape: Qt.PointingHandCursor }

                contentItem: Item {
                    IrisIcon {
                        anchors.centerIn: parent
                        name: "x"
                        size: 14
                        color: closeBtn.hovered ? "#FFFFFF" : "#B3F5F7FC"
                    }
                }
                background: Rectangle {
                    radius: height / 2
                    color: closeBtn.hovered ? "#24FFFFFF" : "#12FFFFFF"
                }
            }
        }

        Item {
            visible: emb.discovering || emb.sending
            Layout.fillWidth: true
            implicitHeight: 2
            Rectangle { anchors.fill: parent; color: "#24FFFFFF" }
            PipelinePulse {
                anchors.fill: parent
                stages: []
                running: emb.visible && parent.visible
                bandColor: Theme.cinemaAccent
            }
        }

        Rectangle {
            Layout.fillWidth: true
            implicitHeight: 1
            color: "#17FFFFFF"
        }

        // Disconnect banner when cast is active
        Rectangle {
            visible: emb.activeDeviceName.length > 0
            Layout.fillWidth: true
            implicitHeight: 40
            radius: 10
            color: Qt.rgba(Theme.ok.r, Theme.ok.g, Theme.ok.b, 0.12)
            border.width: 1
            border.color: Qt.rgba(Theme.ok.r, Theme.ok.g, Theme.ok.b, 0.35)

            RowLayout {
                anchors.fill: parent
                anchors.leftMargin: 12
                anchors.rightMargin: 10
                spacing: 8

                IrisIcon { name: "cast"; size: 14; color: Theme.ok }
                Text {
                    Layout.fillWidth: true
                    text: "已连接 · " + emb.activeDeviceName
                    color: "#F5F7FC"
                    font.pixelSize: 12
                    font.weight: Font.Medium
                    elide: Text.ElideRight
                }
                Button {
                    id: discBtn
                    implicitHeight: 24
                    implicitWidth: discTxt.implicitWidth + 14
                    padding: 0
                    hoverEnabled: true
                    onClicked: emb.disconnect()
                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                    contentItem: Text {
                        id: discTxt
                        anchors.centerIn: parent
                        text: "断开"
                        color: Theme.cinemaAccent
                        font.pixelSize: 12
                        font.weight: Font.DemiBold
                    }
                    background: Rectangle {
                        radius: height / 2
                        color: discBtn.hovered ? "#24FFFFFF" : "#14FFFFFF"
                    }
                }
            }
        }

        Flickable {
            id: embScroll
            Layout.fillWidth: true
            Layout.fillHeight: true
            contentWidth: width
            contentHeight: embBody.implicitHeight
            clip: true
            boundsBehavior: Flickable.StopAtBounds

            ScrollBar.vertical: ScrollBar {
                width: 4
                policy: embScroll.contentHeight > embScroll.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff
                contentItem: Rectangle { implicitWidth: 4; radius: 2; color: "#40FFFFFF" }
            }

            ColumnLayout {
                id: embBody
                width: Math.max(0, embScroll.width - (embScroll.contentHeight > embScroll.height ? 8 : 0))
                spacing: 8

                Text {
                    Layout.fillWidth: true
                    visible: !emb.canCast
                    text: emb.mediaUrl.length > 0 ? "本地文件暂不支持 DLNA 投屏" : "当前没有可投屏的在线媒体流"
                    color: "#B3F5F7FC"
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                }

                Text {
                    Layout.fillWidth: true
                    visible: text.length > 0
                    text: {
                        if (emb.castError.length > 0) return "投屏失败：" + emb.castError
                        if (emb.discoveryError.length > 0) return "设备搜索失败：" + emb.discoveryError
                        if (!emb.discovering && emb.discoveryFinished && emb.devices.length === 0)
                            return "未发现局域网 DLNA 设备，请确认设备在同一 Wi-Fi 下"
                        return ""
                    }
                    color: (emb.castError.length > 0 || emb.discoveryError.length > 0) ? Theme.err : "#99F5F7FC"
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                }

                Repeater {
                    model: emb.devices
                    Button {
                        id: embDevice
                        required property var modelData
                        readonly property string friendlyName: String(modelData.friendly_name || "DLNA 设备")
                        readonly property string devLocation: String(modelData.location || "")
                        readonly property bool isCurrent: emb.activeDeviceName.length > 0 && emb.activeDeviceName === friendlyName
                        readonly property bool canSend: emb.canCast && !emb.sending && devLocation.length > 0

                        Layout.fillWidth: true
                        implicitHeight: 54
                        enabled: canSend
                        hoverEnabled: true
                        padding: 0
                        onClicked: if (canSend) emb.sendToDevice(devLocation, friendlyName)
                        PressScale { enabled: embDevice.canSend; pressed: embDevice.down; hoverScale: 1.01; pressScale: 0.98 }
                        HoverHandler { cursorShape: embDevice.canSend ? Qt.PointingHandCursor : Qt.ArrowCursor }

                        contentItem: RowLayout {
                            anchors.fill: parent
                            anchors.leftMargin: 12
                            anchors.rightMargin: 12
                            spacing: 10
                            IrisIcon { name: "cast"; size: 15; color: embDevice.isCurrent ? Theme.ok : "#B3F5F7FC" }
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 2
                                Text {
                                    Layout.fillWidth: true
                                    text: embDevice.friendlyName
                                    color: "#F5F7FC"
                                    font.pixelSize: 13
                                    font.weight: Font.Medium
                                    elide: Text.ElideRight
                                }
                                Text {
                                    Layout.fillWidth: true
                                    text: embDevice.isCurrent ? "投屏播放中 · DLNA" : "局域网就绪 · DLNA"
                                    color: "#80F5F7FC"
                                    font.pixelSize: 11
                                    elide: Text.ElideRight
                                }
                            }
                            Text {
                                text: embDevice.isCurrent
                                    ? "播放中"
                                    : (emb.sending && emb.pendingDeviceName === embDevice.friendlyName ? "推送中…" : "推送")
                                color: embDevice.isCurrent ? Theme.ok : Theme.cinemaAccent
                                font.pixelSize: 12
                                font.weight: Font.DemiBold
                            }
                        }

                        background: Rectangle {
                            radius: Theme.radiusMd
                            color: embDevice.isCurrent
                                ? Qt.rgba(Theme.ok.r, Theme.ok.g, Theme.ok.b, 0.12)
                                : (embDevice.hovered ? "#1AFFFFFF" : "#0AFFFFFF")
                            border.width: 1
                            border.color: embDevice.isCurrent
                                ? Qt.rgba(Theme.ok.r, Theme.ok.g, Theme.ok.b, 0.35)
                                : (embDevice.hovered ? "#33FFFFFF" : "#17FFFFFF")
                        }
                    }
                }
            }
        }
    }
}
