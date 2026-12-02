pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Popup {
    id: panel

    property Item backdropSource: null
    property bool sheetShown: false
    property bool discoveryOnly: false
    property string mediaUrl: ""
    property string mediaTitle: ""
    readonly property bool canCast: !discoveryOnly && /^https?:\/\//i.test(mediaUrl)
    property var devices: []
    property bool discovering: false
    property bool sending: false
    property bool sent: false
    property string discoveryError: ""
    property string castError: ""
    property bool discoveryFinished: false
    readonly property string discoverySummary: {
        if (discovering) return "正在查找设备…"
        if (discoveryError) return "查找失败"
        if (!discoveryFinished) return "尚未搜索"
        return devices.length ? "发现 " + devices.length + " 台设备" : "未发现设备"
    }

    parent: Overlay.overlay
    anchors.centerIn: parent
    modal: true
    focus: true
    closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside
    width: Math.min(420, parent ? parent.width - 32 : 420)
    padding: 20

    function discover() {
        if (discovering || sending) return
        devices = []
        discoveryError = ""
        castError = ""
        sent = false
        discovering = true
        CoreBridge.discoverDlnaRenderersAsync(3000)
    }

    function send(location: string) {
        if (!canCast || discovering || sending) return
        castError = ""
        sent = false
        sending = true
        CoreBridge.castToDlnaRendererAsync(location, mediaUrl, mediaTitle)
    }

    onAboutToShow: {
        sheetShown = true
        discover()
    }
    onAboutToHide: sheetShown = false

    exit: Transition {
        PauseAnimation { duration: Motion.reduced ? 0 : Theme.durSheetMs }
    }

    Overlay.modal: Rectangle {
        color: Qt.rgba(0, 0, 0, 0.46)
        Behavior on opacity {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durOverlayMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
    }

    Connections {
        target: CoreBridge
        function onDlnaRenderersDiscovered(ok, devices, error) {
            if (!panel.discovering) return
            panel.discoveryFinished = true
            panel.discovering = false
            if (ok) panel.devices = devices
            else panel.discoveryError = error || "未知错误"
        }
        function onDlnaCastFinished(ok, error) {
            if (!panel.sending) return
            panel.sending = false
            panel.sent = ok
            if (!ok) panel.castError = error || "未知错误"
        }
    }

    background: SheetTransition {
        shown: panel.sheetShown
        GlassSurface {
            anchors.fill: parent
            variant: "strong"
            radius: Theme.radiusXl
            backdropSource: panel.backdropSource
        }
    }

    contentItem: SheetTransition {
        shown: panel.sheetShown
        implicitWidth: panelBody.implicitWidth
        implicitHeight: panelBody.implicitHeight
        CastBody { id: panelBody; anchors.fill: parent }
    }

    component CastBody: ColumnLayout {
        spacing: 12

        RowLayout {
            Layout.fillWidth: true
            spacing: 8

            IrisIcon { name: "cast"; size: 18; color: Theme.accent }
            Label {
                Layout.fillWidth: true
                text: panel.discoveryOnly ? "DLNA 设备" : "DLNA 投屏"
                color: Theme.tx
                font.pixelSize: 18
                font.weight: Font.DemiBold
            }
            CastAction { text: "关闭"; onClicked: panel.close() }
        }

        Label {
            Layout.fillWidth: true
            visible: !panel.discoveryOnly && !panel.canCast
            text: panel.mediaUrl.length > 0 ? "本地文件暂不支持投屏" : "当前没有可投屏媒体"
            color: Theme.tx2
            wrapMode: Text.Wrap
        }

        Label {
            Layout.fillWidth: true
            visible: text.length > 0
            text: {
                if (panel.discovering) return "正在搜索局域网内的 DLNA 设备…"
                if (panel.discoveryError.length > 0) return "搜索失败：" + panel.discoveryError
                return panel.devices.length === 0 ? "未发现 DLNA 设备" : ""
            }
            color: panel.discoveryError.length > 0 ? Theme.err : Theme.tx2
            textFormat: Text.PlainText
            wrapMode: Text.Wrap
        }

        ListView {
            id: deviceList
            Layout.fillWidth: true
            Layout.preferredHeight: Math.min(count * 56, 224)
            visible: count > 0
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            model: panel.devices
            ScrollBar.vertical: ScrollBar {
                policy: ScrollBar.AsNeeded
                width: 6
                padding: 0
                contentItem: Rectangle { radius: width / 2; color: Theme.line2 }
            }

            delegate: ItemDelegate {
                id: deviceRow
                required property var modelData
                width: deviceList.width - 10
                height: 56
                readonly property bool canSend: panel.canCast && !panel.sending && !!modelData.location
                enabled: panel.discoveryOnly || canSend
                hoverEnabled: true
                focusPolicy: canSend ? Qt.StrongFocus : Qt.NoFocus
                Accessible.name: deviceName.text
                onClicked: { if (canSend) panel.send(String(modelData.location)) }

                PressScale { enabled: deviceRow.canSend; pressed: deviceRow.down; hoverScale: 1 }
                background: Rectangle {
                    radius: Theme.radiusSm
                    color: deviceRow.down ? Theme.fill2 : deviceRow.hovered || deviceRow.visualFocus ? Theme.fill : "transparent"
                    border.width: deviceRow.visualFocus ? 1 : 0
                    border.color: Theme.accentLine
                    Behavior on color { ToneAnimation {} }
                    Rectangle {
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                        height: 1
                        color: Theme.line
                    }
                }

                contentItem: RowLayout {
                    spacing: 8
                    IrisIcon { name: "cast"; size: 16; color: Theme.tx3 }
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 2
                        Label {
                            id: deviceName
                            Layout.fillWidth: true
                            text: String(deviceRow.modelData.friendly_name || "DLNA 设备")
                            color: Theme.tx
                            font.pixelSize: 16
                            font.weight: Font.DemiBold
                            textFormat: Text.PlainText
                            elide: Text.ElideRight
                        }
                        Label {
                            visible: panel.discoveryOnly
                            text: "已发现 · DLNA"
                            color: Theme.tx3
                            font.pixelSize: 13
                        }
                    }
                    Label {
                        visible: deviceRow.canSend
                        text: "推送"
                        color: Theme.accent
                        font.pixelSize: 13
                        font.weight: Font.Medium
                    }
                }
            }
        }

        PopoverTransition {
            Layout.fillWidth: true
            implicitHeight: shown || progress > 0 ? castStatus.implicitHeight : 0
            shown: panel.sending || panel.sent || panel.castError.length > 0

            Label {
                id: castStatus
                width: parent.width
                text: {
                    if (panel.sending) return "正在发送投屏请求…"
                    if (panel.sent) return "投屏请求已发送"
                    if (panel.castError.length > 0) return "投屏失败：" + panel.castError
                    return ""
                }
                color: panel.castError.length > 0 ? Theme.err : panel.sent ? Theme.ok : Theme.tx2
                textFormat: Text.PlainText
                wrapMode: Text.Wrap
                Behavior on color { ToneAnimation {} }
            }
        }

        Rectangle {
            Layout.fillWidth: true
            implicitHeight: 4
            radius: height / 2
            visible: panel.discovering || panel.sending
            color: Theme.accentSoft
            PipelinePulse { anchors.fill: parent; running: panel.visible && parent.visible }
        }

        CastAction {
            text: panel.discoveryError.length > 0 || deviceList.count === 0 ? "重试搜索" : "重新搜索"
            enabled: !panel.discovering && !panel.sending
            visible: !panel.discovering
            onClicked: panel.discover()
        }
    }

    component CastAction: Button {
        id: action
        hoverEnabled: true
        horizontalPadding: 16
        verticalPadding: 6
        PressScale { pressed: action.down }

        contentItem: Label {
            text: action.text
            color: action.enabled ? Theme.tx : Theme.tx3
            font.pixelSize: 13
            font.weight: Font.Medium
            horizontalAlignment: Text.AlignHCenter
            verticalAlignment: Text.AlignVCenter
        }
        background: Rectangle {
            radius: height / 2
            color: action.down ? Theme.fill3 : action.hovered ? Theme.fill2 : Theme.fill
            border.width: action.visualFocus ? 1 : 0
            border.color: Theme.accent
            Behavior on color { ToneAnimation {} }
        }
    }

    component ToneAnimation: ColorAnimation {
        duration: Motion.reduced ? 0 : Theme.durPressMs
        easing.type: Easing.BezierSpline
        easing.bezierCurve: Theme.easeAppleCurve
    }

    component EmbeddedView: Item {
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

        implicitHeight: Math.min(300, embBody.implicitHeight + 16)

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

        Flickable {
            id: embScroll
            anchors.fill: parent
            contentWidth: width
            contentHeight: embBody.implicitHeight + 16
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {
                width: 6
                contentItem: Rectangle { implicitWidth: 6; radius: 3; color: "#47FFFFFF" }
            }

            ColumnLayout {
                id: embBody
                x: 12; y: 6
                width: Math.max(0, embScroll.width - 24)
                spacing: 10

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 2
                        Text {
                            Layout.fillWidth: true
                            text: "DLNA 空间投屏"
                            color: "white"; font.pixelSize: 16; font.bold: true
                            elide: Text.ElideRight
                        }
                        Text {
                            Layout.fillWidth: true
                            text: emb.activeDeviceName.length > 0
                                ? ("正在推送至 " + emb.activeDeviceName)
                                : emb.discovering
                                    ? "正在扫描局域网内的 DLNA 设备…"
                                    : emb.devices.length > 0
                                        ? ("发现 " + emb.devices.length + " 台设备 · 局域网直推当前流")
                                        : "局域网零转码直推当前在线媒体流"
                            color: emb.activeDeviceName.length > 0 ? Theme.ok : "#99FFFFFF"
                            font.pixelSize: 13
                            font.features: ({ "tnum": 1 })
                            elide: Text.ElideRight
                        }
                    }
                    PlayerHudButton {
                        visible: emb.activeDeviceName.length > 0
                        label: "断开投屏"
                        onClicked: emb.disconnect()
                    }
                    PlayerHudButton {
                        enabled: !emb.discovering && !emb.sending
                        iconName: "refresh"
                        label: emb.discovering ? "搜索中…" : "重新搜索"
                        onClicked: emb.discover()
                    }
                    PlayerHudButton {
                        implicitHeight: 32
                        iconName: "x"
                        Accessible.name: "收起投屏面板"
                        onClicked: emb.closeRequested()
                    }
                }

                Item {
                    visible: emb.discovering || emb.sending
                    Layout.fillWidth: true
                    implicitHeight: 2
                    Rectangle { anchors.fill: parent; color: "#33FFFFFF" }
                    PipelinePulse { anchors.fill: parent; running: emb.visible && parent.visible; bandColor: Theme.accent }
                }

                Text {
                    Layout.fillWidth: true
                    visible: !emb.canCast
                    text: emb.mediaUrl.length > 0 ? "本地文件暂不支持 DLNA 投屏" : "当前没有可投屏的在线媒体流"
                    color: "#B3FFFFFF"
                    font.pixelSize: 13
                    wrapMode: Text.Wrap
                }

                Text {
                    Layout.fillWidth: true
                    visible: text.length > 0
                    text: {
                        if (emb.castError.length > 0) return "投屏失败：" + emb.castError
                        if (emb.discoveryError.length > 0) return "设备搜索失败：" + emb.discoveryError
                        if (!emb.discovering && emb.discoveryFinished && emb.devices.length === 0) return "未发现局域网 DLNA 设备，请确认设备在同一 Wi-Fi 下"
                        return ""
                    }
                    color: (emb.castError.length > 0 || emb.discoveryError.length > 0) ? Theme.err : "#99FFFFFF"
                    font.pixelSize: 13
                    wrapMode: Text.Wrap
                }

                GridLayout {
                    Layout.fillWidth: true
                    visible: emb.devices.length > 0
                    columns: width >= 500 ? 2 : 1
                    columnSpacing: 20
                    rowSpacing: 4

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
                            Layout.preferredWidth: 1
                            Layout.minimumWidth: 0
                            enabled: canSend
                            hoverEnabled: true
                            onClicked: if (canSend) emb.sendToDevice(devLocation, friendlyName)
                            PressScale { enabled: embDevice.canSend; pressed: embDevice.down; hoverScale: 1.01; pressScale: 0.98 }

                            contentItem: RowLayout {
                                spacing: 10
                                IrisIcon { name: "cast"; size: 16; color: embDevice.isCurrent ? Theme.ok : "#B3FFFFFF" }
                                ColumnLayout {
                                    Layout.fillWidth: true
                                    spacing: 1
                                    Text {
                                        Layout.fillWidth: true
                                        text: embDevice.friendlyName
                                        color: "white"
                                        font.pixelSize: 14
                                        font.weight: Font.Medium
                                        elide: Text.ElideRight
                                    }
                                    Text {
                                        Layout.fillWidth: true
                                        text: embDevice.isCurrent ? "投屏连接中 · DLNA" : "局域网就绪 · DLNA"
                                        color: "#8CFFFFFF"
                                        font.pixelSize: 12
                                        elide: Text.ElideRight
                                    }
                                }
                                Text {
                                    text: embDevice.isCurrent ? "播放中" : (emb.sending && emb.pendingDeviceName === embDevice.friendlyName ? "推送中…" : "推送")
                                    color: embDevice.isCurrent ? Theme.ok : Theme.accent
                                    font.pixelSize: 13
                                    font.weight: Font.Medium
                                }
                            }
                            background: Rectangle {
                                implicitHeight: 48
                                radius: 10
                                color: embDevice.hovered ? "#24FFFFFF" : "transparent"
                                border.width: embDevice.visualFocus ? 1 : 0
                                border.color: "#80FFFFFF"
                                Rectangle { anchors.bottom: parent.bottom; width: parent.width; height: 1; color: "#1AFFFFFF" }
                            }
                        }
                    }
                }
            }
        }
    }
}
