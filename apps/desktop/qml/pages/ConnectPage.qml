pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: connectPage

    property Item backdropSource: null
    property var dlnaDevices: []
    property bool discoveringDlna: false
    property bool dlnaInitialized: false
    property string dlnaError: ""
    property bool lanPausedLocally: false
    property bool qrPanelOpen: true

    readonly property bool isWide: workbenchGrid.width >= 820
    readonly property bool lanRunning: CoreBridge.lanServerUrl.length > 0 && !lanPausedLocally
    readonly property string lanPushUrl: lanRunning ? CoreBridge.lanServerUrl : "尚未启动局域网服务"

    TextEdit {
        id: clipboardHelper
        visible: false
    }

    function invokeHostToast(host: var, msg: string): void {
        if (host && typeof host["showToast"] === "function") host["showToast"](msg)
    }

    function notifyHost(msg) {
        invokeHostToast(Window.window, String(msg || ""))
    }

    function refreshDlnaDevices() {
        if (discoveringDlna) return
        discoveringDlna = true
        dlnaError = ""
        CoreBridge.discoverDlnaRenderersAsync(3000)
    }

    function formatDeviceType(rawType, locationUrl) {
        var t = String(rawType || "")
        var label = t.indexOf("MediaRenderer") >= 0 ? "DLNA 媒体渲染器" : (t.length > 0 ? t : "DLNA 终端")
        var loc = String(locationUrl || "")
        var match = loc.match(/^https?:\/\/([^\/]+)/i)
        return match && match[1] ? (label + " · " + match[1]) : label
    }

    function copyTextToClipboard(textVal, okMessage) {
        clipboardHelper.text = String(textVal || "")
        clipboardHelper.selectAll()
        clipboardHelper.copy()
        notifyHost(okMessage)
    }

    function copyLanAddress() {
        if (!lanRunning) {
            notifyHost("请先开启局域网推送服务")
            return
        }
        copyTextToClipboard(lanPushUrl, "已复制局域网监听地址")
    }

    function startLanService() {
        var url = CoreBridge.startLanServer("Irisoptic Desktop")
        if (url && url.length > 0) {
            lanPausedLocally = false
            qrPanelOpen = true
            notifyHost("局域网服务已启动：" + url)
        } else {
            notifyHost("启动失败：" + (CoreBridge.lastError || "未知错误"))
        }
    }

    function stopLanService() {
        var stopFn = CoreBridge["stopLanServer"]
        if (typeof stopFn === "function") {
            stopFn.call(CoreBridge)
        }
        lanPausedLocally = true
        qrPanelOpen = false
        notifyHost("已停止局域网推送服务")
    }

    Component.onCompleted: {
        if (visible) {
            dlnaInitialized = true
            refreshDlnaDevices()
        }
    }

    onVisibleChanged: {
        if (visible && !dlnaInitialized) {
            dlnaInitialized = true
            refreshDlnaDevices()
        }
    }

    Connections {
        target: CoreBridge
        function onDlnaRenderersDiscovered(ok, devices, error) {
            if (!connectPage.discoveringDlna) return
            connectPage.discoveringDlna = false
            if (ok) {
                connectPage.dlnaDevices = devices || []
                connectPage.dlnaError = ""
            } else {
                connectPage.dlnaError = error || "搜索局域网设备失败"
            }
        }
    }

    Flickable {
        id: connectScroll
        width: Math.min(1212, parent.width)
        anchors { horizontalCenter: parent.horizontalCenter; top: parent.top; bottom: parent.bottom }
        contentWidth: width
        contentHeight: mainCol.y + mainCol.implicitHeight + 48
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: CatalogScrollBar {}

        ColumnLayout {
            id: mainCol
            y: 28
            width: Math.min(1180, connectScroll.width)
            x: Math.round(Math.max(0, (connectScroll.width - width) / 2))
            spacing: 20

            // Top Page Header
            RowLayout {
                Layout.fillWidth: true
                spacing: 14

                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 3

                    Text {
                        Layout.fillWidth: true
                        text: "局域网互联与投屏"
                        color: Theme.tx
                        font.pixelSize: Theme.fontPageTitle
                        font.weight: Font.Bold
                        font.letterSpacing: -0.35
                        elide: Text.ElideRight
                    }

                    Text {
                        Layout.fillWidth: true
                        text: connectPage.discoveringDlna
                            ? "正在扫描同一局域网内的 DLNA 电视、盒子与投屏终端…"
                            : (connectPage.dlnaError.length > 0
                                ? ("扫描异常：" + connectPage.dlnaError)
                                : (connectPage.dlnaDevices.length > 0
                                    ? ("已发现 " + connectPage.dlnaDevices.length + " 台在线 DLNA 终端 · 支持手机浏览器扫码直连推送")
                                    : "扫描局域网 DLNA 投屏设备，或开启本机 HTTP 推送服务与手机配对"))
                        color: connectPage.dlnaError.length > 0 ? Theme.err : Theme.tx3
                        font.pixelSize: Theme.fontCaption
                        elide: Text.ElideRight
                    }
                }

                CinemaPillButton {
                    variant: "glass"
                    buttonHeight: 34
                    fontSize: Theme.fontLabel
                    backdropSource: connectPage.backdropSource
                    iconName: "refresh"
                    iconSize: 13
                    enabled: !connectPage.discoveringDlna
                    text: connectPage.discoveringDlna ? "扫描中…" : "刷新设备"
                    onClicked: connectPage.refreshDlnaDevices()
                }
            }

            // Two-Column Workbench (1180px max width)
            GridLayout {
                id: workbenchGrid
                Layout.fillWidth: true
                columns: connectPage.isWide ? 2 : 1
                columnSpacing: 24
                rowSpacing: 20

                // Left Column: LAN Device Discovery & DLNA Casting
                Item {
                    Layout.fillWidth: true
                    Layout.preferredWidth: connectPage.isWide ? 1 : 1
                    Layout.preferredHeight: dlnaCol.implicitHeight + 36
                    Layout.alignment: Qt.AlignTop

                    GlassSurface {
                        anchors.fill: parent
                        variant: "surface"
                        radius: Theme.radiusXl
                        backdropSource: connectPage.backdropSource
                    }

                    ColumnLayout {
                        id: dlnaCol
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 20; rightMargin: 20 }
                        spacing: 0

                        HairlineSectionHeader {
                            Layout.fillWidth: true
                            Layout.bottomMargin: 4
                            title: "局域网设备发现与 DLNA 投屏"
                            subtitle: connectPage.dlnaDevices.length > 0
                                ? ("共 " + connectPage.dlnaDevices.length + " 台可用渲染器")
                                : "SSDP 自动发现同一局域网下的电视与投影仪"
                            showBottomLine: true

                            CinemaPillButton {
                                variant: "circle"
                                buttonHeight: 30
                                iconName: "refresh"
                                iconSize: 13
                                backdropSource: connectPage.backdropSource
                                enabled: !connectPage.discoveringDlna
                                ToolTip.visible: hovered
                                ToolTip.text: "重新扫描 DLNA 设备"
                                Accessible.name: "重新扫描 DLNA 设备"
                                onClicked: connectPage.refreshDlnaDevices()
                            }
                        }

                        Rectangle {
                            Layout.fillWidth: true
                            Layout.topMargin: 8
                            Layout.bottomMargin: 8
                            Layout.preferredHeight: 3
                            radius: 2
                            visible: connectPage.discoveringDlna
                            color: Theme.accentSoft
                            PipelinePulse { anchors.fill: parent; running: connectPage.visible && parent.visible }
                        }

                        Item {
                            visible: connectPage.dlnaDevices.length === 0
                            Layout.fillWidth: true
                            Layout.preferredHeight: emptyDeviceRow.implicitHeight + 36

                            RowLayout {
                                id: emptyDeviceRow
                                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
                                spacing: 14

                                Rectangle {
                                    Layout.preferredWidth: 36
                                    Layout.preferredHeight: 36
                                    radius: 10
                                    color: Theme.fill
                                    border.width: 1
                                    border.color: Theme.line

                                    IrisIcon {
                                        anchors.centerIn: parent
                                        name: "tv"
                                        size: 16
                                        color: connectPage.discoveringDlna ? Theme.accent : Theme.tx3
                                    }
                                }

                                ColumnLayout {
                                    Layout.fillWidth: true
                                    spacing: 3

                                    Text {
                                        Layout.fillWidth: true
                                        text: connectPage.discoveringDlna ? "正在等待局域网 SSDP 响应…" : "未发现 DLNA 渲染器"
                                        color: Theme.tx
                                        font.pixelSize: Theme.fontBody
                                        font.weight: Font.DemiBold
                                        elide: Text.ElideRight
                                    }

                                    Text {
                                        Layout.fillWidth: true
                                        text: "请确认电视或盒子与本机处于同一 Wi-Fi，且已开启 DLNA / 投屏接收服务。播放影片时也可在播放器内直接投屏。"
                                        color: Theme.tx3
                                        font.pixelSize: Theme.fontCaption
                                        wrapMode: Text.WordWrap
                                    }
                                }
                            }
                        }

                        Repeater {
                            model: connectPage.dlnaDevices
                            delegate: Item {
                                id: deviceRow
                                required property var modelData
                                required property int index

                                Layout.fillWidth: true
                                Layout.preferredHeight: deviceContent.implicitHeight + 28

                                Rectangle {
                                    anchors { fill: parent; topMargin: 2; bottomMargin: 2 }
                                    radius: Theme.radiusMd
                                    color: deviceHover.hovered ? Theme.fill : "transparent"

                                    Behavior on color {
                                        ColorAnimation {
                                            duration: Motion.reduced ? 0 : Theme.durPressMs
                                            easing.type: Easing.BezierSpline
                                            easing.bezierCurve: Theme.easeAppleCurve
                                        }
                                    }
                                }

                                HoverHandler { id: deviceHover }

                                RowLayout {
                                    id: deviceContent
                                    anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
                                    spacing: 12

                                    Rectangle {
                                        Layout.preferredWidth: 32
                                        Layout.preferredHeight: 32
                                        radius: 10
                                        color: Qt.rgba(Theme.ok.r, Theme.ok.g, Theme.ok.b, Theme.darkMode ? 0.14 : 0.10)
                                        border.width: 1
                                        border.color: Qt.rgba(Theme.ok.r, Theme.ok.g, Theme.ok.b, 0.24)

                                        IrisIcon {
                                            anchors.centerIn: parent
                                            name: "cast"
                                            size: 16
                                            color: Theme.ok
                                        }
                                    }

                                    ColumnLayout {
                                        Layout.fillWidth: true
                                        spacing: 2

                                        Text {
                                            Layout.fillWidth: true
                                            text: String(deviceRow.modelData.friendly_name || "未命名 DLNA 设备")
                                            color: Theme.tx
                                            font.pixelSize: Theme.fontBody
                                            font.weight: Font.DemiBold
                                            elide: Text.ElideRight
                                        }

                                        Text {
                                            Layout.fillWidth: true
                                            text: connectPage.formatDeviceType(deviceRow.modelData.device_type, deviceRow.modelData.location)
                                            color: Theme.tx3
                                            font.pixelSize: Theme.fontCaption
                                            font.features: ({ "tnum": 1 })
                                            elide: Text.ElideRight
                                        }
                                    }

                                    Text {
                                        text: "在线"
                                        color: Theme.ok
                                        font.pixelSize: Theme.fontCaption
                                        font.weight: Font.DemiBold
                                    }

                                    CinemaPillButton {
                                        visible: String(deviceRow.modelData.location || "").length > 0
                                        variant: "glass"
                                        buttonHeight: 32
                                        fontSize: Theme.fontCaption
                                        backdropSource: connectPage.backdropSource
                                        text: "复制地址"
                                        onClicked: connectPage.copyTextToClipboard(deviceRow.modelData.location, "已复制 DLNA 设备描述地址")
                                    }
                                }

                                Rectangle {
                                    visible: deviceRow.index < connectPage.dlnaDevices.length - 1
                                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                                    height: 1
                                    color: Theme.line
                                }
                            }
                        }
                    }
                }

                // Right Column: Local LAN HTTP Push Service + Stop Button + Real QrCodeView Pairing
                Item {
                    Layout.fillWidth: true
                    Layout.preferredWidth: connectPage.isWide ? 1 : 1
                    Layout.preferredHeight: lanCol.implicitHeight + 36
                    Layout.alignment: Qt.AlignTop

                    GlassSurface {
                        anchors.fill: parent
                        variant: "surface"
                        radius: Theme.radiusXl
                        backdropSource: connectPage.backdropSource
                    }

                    ColumnLayout {
                        id: lanCol
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 20; rightMargin: 20 }
                        spacing: 0

                        HairlineSectionHeader {
                            Layout.fillWidth: true
                            Layout.bottomMargin: 4
                            title: "本机局域网推送服务"
                            subtitle: "LAN 地址控制、直链推送与手机扫码配对"
                            showBottomLine: true

                            RowLayout {
                                spacing: 6
                                Rectangle {
                                    Layout.preferredWidth: 7
                                    Layout.preferredHeight: 7
                                    radius: 4
                                    color: connectPage.lanRunning ? Theme.ok : Theme.tx3
                                }
                                Text {
                                    text: connectPage.lanRunning ? "LAN 在线" : "未启动"
                                    color: connectPage.lanRunning ? Theme.ok : Theme.tx3
                                    font.pixelSize: Theme.fontCaption
                                    font.weight: Font.DemiBold
                                }
                            }
                        }

                        HairlineRow {
                            Layout.fillWidth: true
                            clickable: false
                            minHeight: 68
                            iconName: "globe"
                            iconSize: 16
                            title: "HTTP 推送与远程控制服务"
                            subtitle: "开启后，同一 Wi-Fi 下的手机或电视浏览器访问本机地址即可推送视频或远程控制。"

                            CinemaPillButton {
                                visible: connectPage.lanRunning
                                variant: "glass"
                                buttonHeight: 32
                                fontSize: Theme.fontCaption
                                backdropSource: connectPage.backdropSource
                                iconName: "x"
                                iconSize: 12
                                text: "停止服务"
                                onClicked: connectPage.stopLanService()
                            }

                            CinemaPillButton {
                                variant: connectPage.lanRunning ? "glass" : "primary"
                                buttonHeight: 32
                                fontSize: Theme.fontCaption
                                backdropSource: connectPage.backdropSource
                                iconName: "globe"
                                iconSize: 12
                                text: connectPage.lanRunning ? "刷新服务" : "开启 LAN 服务"
                                onClicked: connectPage.startLanService()
                            }
                        }

                        HairlineRow {
                            Layout.fillWidth: true
                            clickable: connectPage.lanRunning
                            showDivider: connectPage.lanRunning && connectPage.qrPanelOpen
                            minHeight: 60
                            iconName: "link"
                            iconSize: 16
                            iconColor: connectPage.lanRunning ? Theme.accent : Theme.tx3
                            title: connectPage.lanPushUrl
                            subtitle: connectPage.lanRunning ? "点击复制局域网监听地址" : "启动局域网服务后生成可扫码配对地址"
                            onClicked: connectPage.copyLanAddress()

                            CinemaPillButton {
                                visible: connectPage.lanRunning
                                variant: "glass"
                                buttonHeight: 32
                                fontSize: Theme.fontCaption
                                backdropSource: connectPage.backdropSource
                                iconName: "qr"
                                iconSize: 12
                                active: connectPage.qrPanelOpen
                                text: connectPage.qrPanelOpen ? "收起二维码" : "扫码配对"
                                onClicked: connectPage.qrPanelOpen = !connectPage.qrPanelOpen
                            }

                            CinemaPillButton {
                                variant: "glass"
                                buttonHeight: 32
                                fontSize: Theme.fontCaption
                                backdropSource: connectPage.backdropSource
                                iconName: "link"
                                iconSize: 12
                                enabled: connectPage.lanRunning
                                text: "复制地址"
                                onClicked: connectPage.copyLanAddress()
                            }
                        }

                        // Real QrCodeView Mobile Pairing Panel
                        Rectangle {
                            visible: connectPage.lanRunning && connectPage.qrPanelOpen
                            Layout.fillWidth: true
                            Layout.topMargin: 12
                            Layout.bottomMargin: 4
                            Layout.preferredHeight: qrPairingRow.implicitHeight + 28
                            radius: Theme.radiusLg
                            color: Theme.surfaceWell
                            border.width: 1
                            border.color: Theme.line

                            RowLayout {
                                id: qrPairingRow
                                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 14 }
                                spacing: 18

                                // Crisp white quiet-zone backing for reliable camera scanning in dark & light themes
                                Rectangle {
                                    Layout.preferredWidth: 156
                                    Layout.preferredHeight: 156
                                    radius: Theme.radiusMd
                                    color: "#FFFFFF"
                                    border.width: 1
                                    border.color: Theme.line

                                    QrCodeView {
                                        anchors.centerIn: parent
                                        width: 140
                                        height: 140
                                        payload: connectPage.lanRunning ? connectPage.lanPushUrl : ""
                                        quietZone: 2
                                    }
                                }

                                ColumnLayout {
                                    Layout.fillWidth: true
                                    spacing: 8

                                    Text {
                                        Layout.fillWidth: true
                                        text: "手机扫码配对"
                                        color: Theme.tx
                                        font.pixelSize: Theme.fontSectionTitle
                                        font.weight: Font.Bold
                                    }

                                    Text {
                                        Layout.fillWidth: true
                                        text: "使用同一局域网下的手机浏览器或相机扫描左侧二维码，即可打开遥控与推送页面，向桌面端发送播放直链。"
                                        color: Theme.tx2
                                        font.pixelSize: Theme.fontCaption
                                        wrapMode: Text.WordWrap
                                    }

                                    Text {
                                        Layout.fillWidth: true
                                        text: connectPage.lanPushUrl
                                        color: Theme.accent
                                        font.pixelSize: Theme.fontCaption
                                        font.family: "Consolas"
                                        elide: Text.ElideMiddle
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Minimal footer note (replaces duplicate backup card)
            RowLayout {
                Layout.fillWidth: true
                spacing: 8

                IrisIcon { name: "info"; size: 14; color: Theme.tx3 }
                Text {
                    Layout.fillWidth: true
                    text: "多端脱敏备份与 JSON 恢复已归整至「设置 → 常规与播放」。"
                    color: Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    elide: Text.ElideRight
                }
            }
        }
    }
}
