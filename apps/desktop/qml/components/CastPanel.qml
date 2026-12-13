pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Popup {
    id: panel
    required property var presenter
    readonly property bool activeCast: !!presenter.target
    readonly property bool receiving: !!presenter.incomingSender
    readonly property bool running: !!presenter.receiver.running
    readonly property var hostWindow: Window.window
    readonly property bool hostFull: Boolean(hostWindow && hostWindow.full)
    readonly property bool dockShown: activeCast && !visible && !hostFull
    width: Math.min(518, parent ? parent.width - 32 : 518)
    height: Math.min(600, parent ? parent.height - 44 : 600, content.implicitHeight + 36)
    padding: 18
    anchors.centerIn: Overlay.overlay
    modal: true; focus: true
    onOpened: if (!activeCast && presenter.canCast) presenter.discover()
    background: LiquidGlassPanel { tier: "slab"; baseColor: Theme.surface }
    enter: Transition {
        NumberAnimation { property: "opacity"; from: 0; to: 1; duration: Theme.reducedMotion ? 0 : Theme.durBase }
        NumberAnimation { property: "scale"; from: Theme.reducedMotion ? 1 : 0.96; to: 1; duration: Theme.reducedMotion ? 0 : Theme.durBase; easing.type: Easing.OutCubic }
    }
    exit: Transition { NumberAnimation { property: "opacity"; from: 1; to: 0; duration: Theme.durFast } }

    function statusText() {
        return ({playing: qsTr("远端播放中"), paused: qsTr("远端已暂停"), connecting: qsTr("连接中"),
            disconnected: qsTr("等待远端反馈"), stopping: qsTr("正在结束"), failed: qsTr("操作失败")})[presenter.state] || ""
    }
    function displayTime(ms) {
        const seconds = Math.max(0, Math.floor(ms / 1000))
        return Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0")
    }
    function shift(delta) {
        const end = presenter.remoteDuration > 0 ? presenter.remoteDuration : Infinity
        presenter.control("seek", Math.max(0, Math.min(end, presenter.remotePosition + delta)))
    }
    component Section: Label { color: Theme.textPrimary; font.weight: Font.DemiBold; font.pixelSize: Theme.heading }
    component Caption: Label { color: Theme.textSecondary; wrapMode: Text.Wrap; font.pixelSize: Theme.small }

    contentItem: ScrollView {
        id: scroll
        contentWidth: availableWidth; clip: true
        ColumnLayout {
            id: content
            width: scroll.availableWidth; spacing: 10
            RowLayout {
                Layout.fillWidth: true
                IrisIcon { name: "cast"; color: Theme.accentFg }
                Section { Layout.fillWidth: true; text: qsTr("局域网投屏") }
                LiquidGlassButton { variant: "orb"; iconName: "close"; accessibleName: qsTr("关闭投屏面板"); onClicked: panel.close() }
            }
            Caption { Layout.fillWidth: true; text: panel.presenter.error; color: Theme.errorFg; visible: !!text }
            LiquidGlassPanel {
                Layout.fillWidth: true; Layout.preferredHeight: remote.implicitHeight + 20
                visible: panel.activeCast
                radius: Theme.radiusMd; baseColor: Theme.accentTint; shadow: false
                ColumnLayout {
                    id: remote
                    anchors.fill: parent; anchors.margins: 10
                    Caption { Layout.fillWidth: true; text: panel.presenter.target + " · " + panel.statusText(); color: Theme.accentFg }
                    Section { Layout.fillWidth: true; text: panel.presenter.castTitle || qsTr("远端媒体"); elide: Text.ElideRight }
                    Caption { Layout.fillWidth: true; text: panel.presenter.castSubtitle; visible: !!text }
                    Caption {
                        Layout.fillWidth: true
                        text: !panel.presenter.supportsProgressReport ? qsTr("接收端未上报实时进度") :
                            panel.presenter.remotePosition < 0 ? qsTr("等待接收端上报进度…") :
                            panel.displayTime(panel.presenter.remotePosition) + (panel.presenter.remoteDuration > 0 ? " / " + panel.displayTime(panel.presenter.remoteDuration) : "")
                    }
                    Slider {
                        id: seek
                        Layout.fillWidth: true
                        from: 0; to: Math.max(1, panel.presenter.remoteDuration)
                        visible: panel.presenter.supportsProgressReport && panel.presenter.remoteDuration > 0
                        enabled: panel.presenter.canSeek && !panel.presenter.busy
                        Accessible.name: qsTr("调整远端进度")
                        property bool pendingSeek: false
                        property real requestedPosition: 0
                        Binding on value { when: !seek.pendingSeek; value: Math.max(0, panel.presenter.remotePosition); restoreMode: Binding.RestoreNone }
                        onPressedChanged: {
                            if (!pressed && pendingSeek && enabled) panel.presenter.control("seek", requestedPosition)
                            if (pressed) requestedPosition = value
                            pendingSeek = pressed
                        }
                        onMoved: { requestedPosition = value; if (!pressed && enabled) panel.presenter.control("seek", value) }
                    }
                    Flow {
                        Layout.fillWidth: true; spacing: 5
                        LiquidGlassButton {
                            compact: true; iconName: panel.presenter.state === "paused" ? "play" : "pause"
                            text: panel.presenter.state === "paused" ? qsTr("播放") : qsTr("暂停")
                            enabled: !panel.presenter.busy && ["playing", "paused"].includes(panel.presenter.state)
                            onClicked: panel.presenter.control(panel.presenter.state === "paused" ? "play" : "pause", 0)
                        }
                        LiquidGlassButton { compact: true; text: "−15 s"; enabled: panel.presenter.canSeek && panel.presenter.remotePosition >= 0 && !panel.presenter.busy; onClicked: panel.shift(-15000) }
                        LiquidGlassButton { compact: true; text: "+15 s"; enabled: panel.presenter.canSeek && panel.presenter.remotePosition >= 0 && !panel.presenter.busy; onClicked: panel.shift(15000) }
                    }
                    Flow {
                        Layout.fillWidth: true; spacing: 5
                        LiquidGlassButton { compact: true; text: qsTr("切回本机继续播放"); variant: "accent"; enabled: !panel.presenter.busy; onClicked: panel.presenter.control("transfer_back", 0) }
                        LiquidGlassButton { compact: true; text: qsTr("结束投屏"); variant: "danger"; enabled: !panel.presenter.busy; onClicked: panel.presenter.control("stop", 0) }
                    }
                }
            }
            RowLayout {
                Layout.fillWidth: true; visible: !panel.activeCast
                Section { Layout.fillWidth: true; text: qsTr("附近设备") }
                LiquidGlassButton { compact: true; iconName: "refresh"; text: panel.presenter.busy ? qsTr("扫描中") : qsTr("扫描"); enabled: !panel.presenter.busy; onClicked: panel.presenter.discover() }
            }
            Caption {
                Layout.fillWidth: true; visible: !panel.activeCast && (!panel.presenter.canCast || devices.count === 0)
                text: !panel.presenter.canCast ? qsTr("开始播放可投屏的媒体后，即可选择设备。") : panel.presenter.busy ? qsTr("正在查找同一局域网中的设备…") : qsTr("尚未发现设备，请确认电视与电脑在同一网络。")
            }
            ListView {
                id: devices
                Layout.fillWidth: true; Layout.preferredHeight: Math.min(180, contentHeight)
                visible: !panel.activeCast && count > 0
                clip: true; reuseItems: true; spacing: 5
                model: panel.presenter.devices
                ScrollBar.vertical: ScrollBar {}
                delegate: LiquidGlassButton {
                    required property var modelData
                    width: Math.max(0, devices.width - 6); iconName: "monitor"
                    text: modelData.name || qsTr("播放设备")
                    badgeText: [modelData.supportsProgressReport ? qsTr("支持进度") : "", modelData.supportsSeek ? qsTr("支持拖拽") : ""].filter(Boolean).join(" · ")
                    enabled: panel.presenter.canCast && !panel.presenter.busy
                    onClicked: panel.presenter.start(modelData)
                }
            }
            LiquidGlassPanel {
                Layout.fillWidth: true; Layout.preferredHeight: listener.implicitHeight + 20
                radius: Theme.radiusMd; shadow: false
                ColumnLayout {
                    id: listener
                    anchors.fill: parent; anchors.margins: 10
                    RowLayout {
                        Layout.fillWidth: true
                        Rectangle { Layout.preferredWidth: 8; Layout.preferredHeight: 8; radius: 4; color: panel.running ? Theme.successFg : Theme.muted }
                        Section { Layout.fillWidth: true; text: qsTr("本机接收器") }
                        LiquidGlassSwitch { checked: panel.running; enabled: !panel.presenter.busy; Accessible.name: qsTr("接收局域网投屏"); onToggled: panel.presenter.setReceiver(checked) }
                    }
                    Caption {
                        Layout.fillWidth: true
                        text: panel.running ? qsTr("%1 · 正在监听").arg(panel.presenter.receiver.deviceName || qsTr("Irisoptic（本机）")) : qsTr("未监听局域网投屏")
                        color: panel.running ? Theme.successFg : Theme.textSecondary
                    }
                    Caption { Layout.fillWidth: true; text: panel.presenter.receiver.url || ""; visible: panel.running && !!text; wrapMode: Text.WrapAnywhere }
                    Caption { Layout.fillWidth: true; text: qsTr("正在接收来自 %1 的投屏").arg(panel.presenter.incomingSender); visible: panel.receiving }
                    LiquidGlassButton { compact: true; text: qsTr("退出接收播放"); visible: panel.receiving; onClicked: panel.presenter.stopIncomingPlayback() }
                }
            }
        }
    }
    LiquidGlassPanel {
        id: dock
        objectName: "d-cast-dock"
        parent: panel.hostWindow ? panel.hostWindow.contentItem : null
        z: 35
        anchors.right: parent ? parent.right : undefined
        anchors.bottom: parent ? parent.bottom : undefined
        anchors.rightMargin: 24; anchors.bottomMargin: 22
        width: Math.min(410, parent ? parent.width - 48 : 410); height: 64
        radius: 20; tier: "slab"; baseColor: Theme.surface
        opacity: panel.dockShown ? 1 : 0
        enabled: panel.dockShown
        visible: opacity > 0
        Behavior on opacity { NumberAnimation { duration: Theme.durFast } }
        transform: Translate { y: dock.enabled || Theme.reducedMotion ? 0 : 18; Behavior on y { NumberAnimation { duration: Theme.reducedMotion ? 0 : Theme.durLiquid; easing.type: Easing.OutCubic } } }
        RowLayout {
            anchors.fill: parent; anchors.margins: 10; spacing: 12
            Rectangle {
                Layout.preferredWidth: 36; Layout.preferredHeight: 36; radius: 11; color: Theme.accentTint
                IrisIcon { anchors.centerIn: parent; name: "cast"; size: 18; color: Theme.accentFg }
            }
            ColumnLayout {
                Layout.fillWidth: true; spacing: 2
                Label { Layout.fillWidth: true; text: qsTr("投屏至 %1").arg(panel.presenter.target); elide: Text.ElideRight; font.pixelSize: 13; font.weight: Font.Bold; color: Theme.textPrimary }
                Caption { Layout.fillWidth: true; text: panel.presenter.castTitle || panel.statusText(); wrapMode: Text.NoWrap; elide: Text.ElideRight }
            }
            LiquidGlassButton { compact: true; variant: "accent"; text: qsTr("遥控"); onClicked: panel.open() }
        }
    }
}
