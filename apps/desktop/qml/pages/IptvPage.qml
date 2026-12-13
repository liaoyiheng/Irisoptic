pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"

Page {
    id: page
    required property var presenter
    readonly property var shell: Window.window
    readonly property color tvInk: Theme.realmFg[3]
    readonly property var channel: presenter.channels[presenter.channelIndex] || ({})
    readonly property bool channelsLoading: presenter.busy && presenter.channels.length === 0
    readonly property var programmes: presenter.epg.programmes || []
    readonly property var currentShow: programmes.find(p => p.startAtMs <= now && now < p.endAtMs)
    readonly property var nextShow: programmes.find(p => now < p.startAtMs)
    readonly property string sourceError: presenter.sourceErrors[presenter.sourceId] || ""
    readonly property var activeSource: presenter.sources.find(s => s.sourceId === presenter.sourceId)
    readonly property var groups: [...new Set(presenter.channels.map(c => c.key?.groupName || "").filter(Boolean))]
    readonly property int activeLine: shell?.playback.scene === "iptv" &&
        shell?.playback.metadata.sourceId === presenter.sourceId &&
        shell?.playback.metadata.channelId === channel.key?.channelId ? (shell.playback.metadata.lineIndex || 0) : -1
    readonly property var embeddedPlayer: {
        for (let i = 0; i < tvVideoSlot.children.length; ++i)
            if (tvVideoSlot.children[i] && tvVideoSlot.children[i].videoItem) return tvVideoSlot.children[i]
        return null
    }
    readonly property var activeVideo: embeddedPlayer ? embeddedPlayer.videoItem : null
    readonly property bool audioReady: !!activeVideo && !!shell?.playback.active
    property string group: ""
    property string groupSource: ""
    property bool loaded: false
    property double now: Date.now()
    signal configure()

    function enter() {
        if (!loaded) { loaded = true; presenter.start() }
        syncEmbed()
    }
    function syncEmbed() {
        if (!shell) return
        if (visible) shell.setEmbedSlot(tvVideoSlot)
        else if (shell.activeEmbedSlot === tvVideoSlot) shell.setEmbedSlot(null)
    }
    function schedule(program) {
        if (!program?.startAtMs || !program?.endAtMs) return ""
        return Qt.formatTime(new Date(program.startAtMs), "hh:mm") + " – " + Qt.formatTime(new Date(program.endAtMs), "hh:mm")
    }
    function progress(program, clock) {
        if (!program || program.endAtMs <= program.startAtMs) return 0
        return Math.max(0, Math.min(1, (clock - program.startAtMs) / (program.endAtMs - program.startAtMs)))
    }
    function openCast() {
        if (embeddedPlayer) embeddedPlayer.castRequested()
        else shell?.handleStatusAction(3)
    }

    onVisibleChanged: { syncEmbed(); if (visible) now = Date.now() }
    onProgrammesChanged: now = Date.now()
    Component.onCompleted: syncEmbed()
    Component.onDestruction: if (shell && shell.activeEmbedSlot === tvVideoSlot) shell.setEmbedSlot(null)
    Connections {
        target: page.presenter
        function onChanged() {
            if (page.groupSource === page.presenter.sourceId) return
            page.groupSource = page.presenter.sourceId
            page.group = ""
        }
    }
    Timer { interval: 15000; repeat: true; running: page.visible && (!!page.currentShow || !!page.nextShow); onTriggered: page.now = Date.now() }
    background: Item {}
    component Section: Label { color: Theme.textPrimary; font.weight: Font.DemiBold; font.pixelSize: 15 }
    component Caption: Label { color: Theme.textSecondary; font.pixelSize: Theme.small; wrapMode: Text.Wrap }
    component TvPane: LiquidGlassPanel { tier: "slab"; radius: 20; Layout.fillHeight: true }

    ColumnLayout {
        anchors.fill: parent; spacing: 10
        LiquidGlassPanel {
            visible: warning.text.length > 0
            Layout.fillWidth: true; Layout.preferredHeight: warning.implicitHeight + 18
            radius: Theme.radiusSm; shadow: false; baseColor: Theme.warningBg
            Label {
                id: warning; anchors.fill: parent; anchors.margins: 9; wrapMode: Text.Wrap; font.pixelSize: 12
                color: page.sourceError ? Theme.warningFg : Theme.errorFg
                text: page.sourceError ? qsTr("刷新失败，保留上次成功的频道列表：%1").arg(page.sourceError) : page.presenter.error
            }
        }
        RowLayout {
            Layout.fillHeight: true; Layout.fillWidth: true; spacing: 12
            // 左列 204px: 订阅源 + 频道分组
            TvPane {
                Layout.preferredWidth: 204
                ColumnLayout {
                    anchors.fill: parent; anchors.margins: 12; spacing: 6
                    RowLayout {
                        Section { Layout.fillWidth: true; text: qsTr("订阅源") }
                        LiquidGlassButton { compact: true; iconName: "settings"; accessibleName: qsTr("订阅设置"); onClicked: page.configure() }
                    }
                    ListView {
                        id: sources; Layout.fillWidth: true; Layout.preferredHeight: Math.min(118, contentHeight)
                        clip: true; reuseItems: true; spacing: 3; model: page.presenter.sources
                        ScrollBar.vertical: ScrollBar {}
                        delegate: LiquidGlassButton {
                            required property var modelData
                            width: Math.max(0, sources.width - 4); compact: true; alignLeft: true; iconName: "tv"
                            selected: modelData.sourceId === page.presenter.sourceId; text: modelData.name
                            onClicked: page.presenter.source(modelData.sourceId)
                        }
                    }
                    RowLayout {
                        Layout.fillWidth: true; spacing: 4
                        LiquidGlassButton {
                            Layout.fillWidth: true; compact: true; iconName: "refresh"
                            text: page.presenter.busy ? qsTr("刷新中") : qsTr("刷新")
                            enabled: !!page.presenter.sourceId && !page.presenter.busy; onClicked: page.presenter.refresh()
                        }
                        LiquidGlassButton {
                            compact: true; iconName: "trash"; accessibleName: qsTr("删除当前订阅")
                            enabled: !!page.activeSource && !page.presenter.busy
                            onClicked: { removal.source = page.activeSource; removal.open() }
                        }
                    }
                    Caption { text: qsTr("频道分组"); topPadding: 6 }
                    ListView {
                        id: groups; Layout.fillWidth: true; Layout.fillHeight: true
                        clip: true; reuseItems: true; spacing: 3; model: [""].concat(page.groups)
                        ScrollBar.vertical: ScrollBar {}
                        delegate: LiquidGlassButton {
                            required property string modelData
                            width: Math.max(0, groups.width - 4); compact: true; alignLeft: true; variant: "ghost"
                            text: modelData || qsTr("全部频道"); selected: modelData === page.group
                            onClicked: page.group = modelData
                        }
                    }
                    LiquidGlassButton { Layout.fillWidth: true; compact: true; text: qsTr("＋ 添加电视源"); onClicked: addSource.open() }
                }
            }

            // 中列 1fr: 顶部 16:9 嵌入式视频槽 + 下方 EPG 与控制台卡
            ColumnLayout {
                Layout.fillWidth: true; Layout.fillHeight: true; spacing: 12
                Rectangle {
                    id: tvVideoFrame
                    Layout.fillWidth: true
                    Layout.preferredHeight: Math.min(Math.round(width * 9 / 16), Math.max(200, Math.round(page.height * 0.58)))
                    radius: 18; color: "#050507"; clip: true
                    Item { id: tvVideoSlot; anchors.fill: parent; clip: true }
                    ColumnLayout {
                        anchors.centerIn: parent; spacing: 10
                        visible: !page.shell?.embedActive
                        IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "tv"; size: 36; color: Theme.white(0.45) }
                        Label {
                            Layout.alignment: Qt.AlignHCenter; color: Theme.white(0.75); font.pixelSize: 13
                            text: qsTr("从右侧选择频道或按 0–9 数字直选台")
                        }
                        LiquidGlassButton {
                            Layout.alignment: Qt.AlignHCenter; compact: true; forceDark: true
                            visible: page.presenter.sources.length > 0 && page.presenter.channels.length > 0
                            text: qsTr("恢复上次频道"); onClicked: page.presenter.restore()
                        }
                    }
                }
                LiquidGlassPanel {
                    tier: "slab"; radius: 18; Layout.fillWidth: true; Layout.fillHeight: true
                    ColumnLayout {
                        anchors.fill: parent; anchors.margins: 14; spacing: 10
                        RowLayout {
                            Layout.fillWidth: true; spacing: 10
                            Rectangle {
                                visible: !!page.channel.name
                                Layout.preferredWidth: numLabel.implicitWidth + 16; Layout.preferredHeight: 26; radius: 8
                                color: Theme.realmTint[3]; border.width: 1; border.color: Theme.realmRim[3]
                                Label {
                                    id: numLabel; anchors.centerIn: parent; font.family: "Consolas"; font.pixelSize: 13; font.bold: true; color: page.tvInk
                                    text: String(page.channel.number || (page.presenter.channelIndex + 1)).padStart(2, "0")
                                }
                            }
                            ColumnLayout {
                                Layout.fillWidth: true; spacing: 1
                                Label { Layout.fillWidth: true; elide: Text.ElideRight; font.pixelSize: 16; font.weight: Font.Bold; color: Theme.textPrimary; text: page.channel.name || qsTr("尚未选台") }
                                Caption { Layout.fillWidth: true; elide: Text.ElideRight; text: [page.activeSource?.name, page.channel.key?.groupName].filter(Boolean).join(" · ") }
                            }
                            Label {
                                visible: !!page.currentShow; font.family: "Consolas"; font.pixelSize: 12; color: Theme.textMuted
                                text: page.schedule(page.currentShow)
                            }
                        }
                        LiquidGlassPanel {
                            Layout.fillWidth: true; Layout.preferredHeight: epgCol.implicitHeight + 16
                            shadow: false; radius: 12; baseColor: Theme.realmTint[3]
                            ColumnLayout {
                                id: epgCol; anchors.fill: parent; anchors.margins: 8; spacing: 4
                                RowLayout {
                                    Layout.fillWidth: true; spacing: 8
                                    Label { text: qsTr("正在播出"); font.pixelSize: 11; font.bold: true; color: page.tvInk }
                                    Label { Layout.fillWidth: true; visible: !!page.currentShow || !page.presenter.busy; elide: Text.ElideRight; font.pixelSize: 13; font.weight: Font.DemiBold; color: Theme.textPrimary; text: page.currentShow?.title || qsTr("暂无 XMLTV 节目单（不影响正常收看）") }
                                    SkeletonBlock { Layout.fillWidth: true; Layout.preferredHeight: 14; visible: !page.currentShow && page.presenter.busy }
                                }
                                Rectangle {
                                    Layout.fillWidth: true; Layout.preferredHeight: 4; radius: 2; color: Theme.infoBg; visible: !!page.currentShow
                                    Rectangle { width: parent.width * page.progress(page.currentShow, page.now); height: parent.height; radius: 2; color: Theme.realmSolid[3] }
                                }
                                RowLayout {
                                    Layout.fillWidth: true; spacing: 8; visible: !!page.nextShow
                                    Label { text: qsTr("下档预告"); font.pixelSize: 11; color: Theme.textMuted }
                                    Label { Layout.fillWidth: true; elide: Text.ElideRight; font.pixelSize: 12; color: Theme.textSecondary; text: page.nextShow?.title || "" }
                                    Label { font.family: "Consolas"; font.pixelSize: 11; color: Theme.textMuted; text: page.schedule(page.nextShow) }
                                }
                            }
                        }
                        Flow {
                            Layout.fillWidth: true; spacing: 6; visible: (page.channel.lines || []).length > 0
                            Label { text: qsTr("信号线："); font.pixelSize: 12; font.weight: Font.Bold; color: Theme.textMuted; height: 28; verticalAlignment: Text.AlignVCenter }
                            Repeater {
                                model: (page.channel.lines || []).length
                                delegate: LiquidGlassButton {
                                    required property int index
                                    compact: true; selected: index === page.activeLine; text: qsTr("线路 %1").arg(index + 1)
                                    onClicked: page.presenter.select(page.presenter.channelIndex, index)
                                }
                            }
                        }
                        Item { Layout.fillHeight: true }
                        RowLayout {
                            Layout.fillWidth: true; spacing: 6
                            RowLayout {
                                id: volumeControls; spacing: 6
                                HoverHandler { id: volumeHover }
                                ToolTip.visible: volumeHover.hovered && !page.audioReady
                                ToolTip.text: qsTr("请先选择频道播放后再调节音量")
                                LiquidGlassButton {
                                    compact: true; iconName: page.activeVideo && page.activeVideo.muted ? "mute" : "volume"
                                    enabled: page.audioReady
                                    accessibleName: page.audioReady ? (page.activeVideo.muted ? qsTr("取消静音") : qsTr("静音")) : qsTr("未播放频道，暂不可静音")
                                    ToolTip.visible: hovered && page.audioReady; ToolTip.text: accessibleName
                                    onClicked: page.activeVideo.setMuted(!page.activeVideo.muted)
                                }
                                Slider {
                                    Layout.preferredWidth: 96; from: 0; to: 100; stepSize: 1
                                    enabled: page.audioReady; opacity: enabled ? 1.0 : 0.4
                                    value: page.audioReady ? (page.activeVideo.muted ? 0 : page.activeVideo.volume) : 100
                                    Accessible.name: page.audioReady ? qsTr("音量") : qsTr("未播放频道，暂不可调节音量")
                                    onMoved: { if (page.audioReady) { if (page.activeVideo.muted && value > 0) page.activeVideo.setMuted(false); page.activeVideo.setVolume(value) } }
                                }
                            }
                            Caption {
                                Layout.fillWidth: true; elide: Text.ElideRight; visible: !page.audioReady
                                text: qsTr("未播放频道，音量暂不可用")
                            }
                            Item { Layout.fillWidth: true; visible: page.audioReady }
                            LiquidGlassButton { compact: true; iconName: "prev"; text: qsTr("上一台"); enabled: page.presenter.channels.length > 0; onClicked: page.presenter.step(-1) }
                            LiquidGlassButton { compact: true; iconName: "next"; text: qsTr("下一台"); enabled: page.presenter.channels.length > 0; onClicked: page.presenter.step(1) }
                            LiquidGlassButton { compact: true; iconName: "cast"; text: qsTr("投屏"); enabled: page.shell?.cast.canCast || false; onClicked: page.openCast() }
                            LiquidGlassButton { compact: true; variant: "accent"; iconName: "fullscreen"; text: qsTr("全屏"); enabled: !!page.shell?.playback.active; onClicked: page.shell?.toggleFullscreen() }
                        }
                    }
                }
            }

            // 右列 264px: 频道筛选列表
            TvPane {
                Layout.preferredWidth: 264
                ColumnLayout {
                    anchors.fill: parent; anchors.margins: 12; spacing: 8
                    RowLayout {
                        Layout.fillWidth: true
                        Section { Layout.fillWidth: true; text: page.group || qsTr("全部频道") }
                        Label { text: "0–9"; font.family: "Consolas"; font.pixelSize: 11; color: Theme.textMuted; padding: 4; background: Rectangle { radius: 6; color: Theme.infoBg } }
                    }
                    SkeletonGrid { visible: page.channelsLoading; count: 6; blockHeight: 36 }
                    Item { Layout.fillHeight: true; visible: page.channelsLoading }
                    IptvPicker { Layout.fillWidth: true; Layout.fillHeight: true; visible: !page.channelsLoading; presenter: page.presenter; group: page.group; forceDark: Theme.dark }
                }
            }
        }
    }

    Dialog {
        id: addSource; anchors.centerIn: Overlay.overlay; width: 440; modal: true
        title: qsTr("添加电视订阅"); standardButtons: Dialog.Cancel
        background: LiquidGlassPanel { tier: "slab"; baseColor: Theme.surface }
        onOpened: sourceName.forceActiveFocus()
        contentItem: ColumnLayout {
            Caption { Layout.fillWidth: true; text: qsTr("支持 M3U、TVBox lives.txt 和可选 XMLTV 节目表。") }
            LiquidGlassInput { id: sourceName; Layout.fillWidth: true; placeholderText: qsTr("订阅名称") }
            LiquidGlassInput { id: playlist; Layout.fillWidth: true; placeholderText: qsTr("播放列表 URL"); inputMethodHints: Qt.ImhUrlCharactersOnly }
            LiquidGlassInput { id: epgUrl; Layout.fillWidth: true; placeholderText: qsTr("EPG URL（可选）"); inputMethodHints: Qt.ImhUrlCharactersOnly }
            LiquidGlassButton {
                text: qsTr("添加订阅"); variant: "accent"
                enabled: !!sourceName.text.trim() && /^https?:\/\/\S+$/i.test(playlist.text.trim()) && (!epgUrl.text.trim() || /^https?:\/\/\S+$/i.test(epgUrl.text.trim()))
                onClicked: { page.presenter.add(sourceName.text.trim(), playlist.text.trim(), epgUrl.text.trim()); sourceName.clear(); playlist.clear(); epgUrl.clear(); addSource.close() }
            }
        }
    }
    Dialog {
        id: removal; property var source; anchors.centerIn: Overlay.overlay; width: 390; modal: true
        title: qsTr("删除电视订阅"); standardButtons: Dialog.Ok | Dialog.Cancel
        background: LiquidGlassPanel { tier: "slab"; baseColor: Theme.surface }
        contentItem: Caption { text: qsTr("确定删除「%1」及其本地频道表？").arg(removal.source?.name || "") }
        onAccepted: if (source) page.presenter.remove(source.sourceId)
    }
}
