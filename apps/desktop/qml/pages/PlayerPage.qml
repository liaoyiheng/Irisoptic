pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs
import Irisoptic.Player 1.0
import Irisoptic.Desktop
import "../components"

FocusScope {
    id: page
    required property var presenter
    readonly property var playback: presenter
    required property var sources
    required property var live
    required property var television
    required property var cast
    property bool fullscreen: false
    property bool hudShown: true
    property bool theaterOpen: true
    property bool receiverFullscreen: false
    property string drawer: ""
    property string retainedDrawer: ""
    readonly property alias videoItem: video
    readonly property var shell: Window.window
    readonly property var metadata: playback.metadata
    readonly property bool vod: playback.scene === "vod" && !receiver
    readonly property bool iptv: playback.scene === "iptv" && !receiver
    readonly property bool platformLive: playback.scene === "platformLive" && !receiver
    readonly property bool receiver: metadata.receiver === true
    readonly property bool castAvailable: !platformLive && !receiver && cast.canCast
    readonly property bool theater: vod && !fullscreen && theaterOpen && width >= 800
    readonly property bool canSeek: !platformLive && !iptv && video.seekable && video.seekWindowEndMs > video.seekWindowStartMs
    readonly property bool loadFailed: video.phase === "failed" || !!video.errorMessage
    readonly property bool showHud: hudShown || !!drawer || video.paused || loadFailed || !video.hasConfirmedFirstFrame
    readonly property bool mediaKeys: visible && !!shell && !shell.typing && !shell.anyPopup && !subtitlePicker.visible
    readonly property var lines: sources.detail.lines || []
    readonly property var currentLine: lines.find(line => line.key === metadata.lineKey)
    readonly property var channel: television.channels[television.channelIndex]
    readonly property color ink: Theme.darkRealmFg[Theme.activeRealm]
    readonly property bool metricsActive: page.visible && ((playback.infoPinned && !drawer) || (drawerPanel.visible && retainedDrawer === "stats"))
    readonly property real downloadRate: playback.proxySpeed >= 0 ? playback.proxySpeed : video.downloadBytesPerSec
    readonly property string rateLabel: (metricsActive || (vod && !fullscreen)) ? (video.isLocalFile ? qsTr("本地播放") : downloadRate < 0 ? qsTr("直连 · 等待测速") :
        (playback.proxySpeed >= 0 ? qsTr("代理 ") : qsTr("直连 ")) + (downloadRate >= 1048576 ?
            (downloadRate / 1048576).toFixed(1) + " MB/s" : Math.round(downloadRate / 1024) + " KB/s")) : ""
    readonly property var metrics: metricsActive ? [
        [qsTr("分辨率"), video.videoWidth > 0 ? video.videoWidth + " × " + video.videoHeight : ""],
        [qsTr("视频 / 音频"), [video.videoCodec, video.audioCodec].filter(Boolean).join(" / ")],
        [qsTr("帧率"), video.fps > 0 ? video.fps.toFixed(1) + " fps" : ""], [qsTr("硬件解码"), video.hwDecode],
        [qsTr("已缓冲"), video.bufferedDurationMs >= 0 ? (video.bufferedDurationMs / 1000).toFixed(1) + " s" : ""],
        [qsTr("传输"), rateLabel], [qsTr("媒体码率"), video.mediaBitrateBps >= 0 ? (video.mediaBitrateBps / 1000000).toFixed(1) + " Mb/s" : ""],
        [qsTr("渲染后端"), video.renderBackend]
    ] : []
    readonly property var aspects: [{key: "-1", name: qsTr("自动")}, {key: "fill", name: qsTr("铺满")},
        {key: "16:9", name: "16:9"}, {key: "4:3", name: "4:3"}, {key: "2.39:1", name: "2.39:1"}]
    readonly property string badge: [metadata.episodeName || metadata.anchor || (iptv && channel ? qsTr("频道 %1").arg(channel.number || television.channelIndex + 1) : ""),
        platformLive ? ((metadata.qualities || []).find(item => item.id === metadata.lineName)?.label || qsTr("默认清晰度")) : metadata.lineName].filter(Boolean).join(" · ")
    readonly property var altSites: computeAltSites()
    readonly property string currentFavKey: favKey(sources.detail?.card || metadata)
    readonly property bool isFav: currentFavKey ? Boolean(sources.favoriteKeys?.[currentFavKey]) : false
    signal toggleFull(); signal closeRequested(); signal castRequested(); signal changeEpisode(int delta)

    function favKey(card) {
        if (!card) return ""
        const raw = card.mediaKey || card.media_key
        const key = (raw && Object.keys(raw).length > 0) ? raw : card
        const cfg = key.config_id || key.configId || ""
        const site = key.site_key || key.siteKey || ""
        const item = key.item_id || key.itemId || ""
        return (cfg || site || item) ? [cfg, site, item].join("|") : ""
    }

    function siteKeyOf(card) {
        return card?.media_key?.site_key || card?.mediaKey?.site_key || card?.mediaKey?.siteKey ||
            card?.siteKey || card?.siteName || card?.site_name || ""
    }
    function computeAltSites() {
        const curCard = sources.detail.card, hits = sources.hits || [], bySite = new Map()
        if (curCard && siteKeyOf(curCard)) bySite.set(siteKeyOf(curCard), curCard)
        const targetTitle = (curCard?.title || metadata.title || "").trim().toLowerCase()
        for (const h of hits) {
            const sk = siteKeyOf(h)
            if (!sk || bySite.has(sk)) continue
            const ht = (h.title || "").trim().toLowerCase()
            if (!targetTitle || ht === targetTitle || ht.includes(targetTitle) || targetTitle.includes(ht)) bySite.set(sk, h)
        }
        return Array.from(bySite.values()).slice(0, 8)
    }
    function toggleFavorite() { sources.favorite(!isFav) }
    function displayTime(ms) {
        const s = Math.max(0, Math.floor(ms / 1000)), m = Math.floor(s / 60), h = Math.floor(m / 60)
        return h > 0 ? h + ":" + String(m % 60).padStart(2, "0") + ":" + String(s % 60).padStart(2, "0") : String(m) + ":" + String(s % 60).padStart(2, "0")
    }
    function wake() { hudShown = true; idle.restart() }
    function back() { if (!drawer) return false; drawer = ""; forceActiveFocus(); wake(); return true }
    function openDrawer(name) { if (drawer === name) { back(); return } retainedDrawer = name; drawer = name; wake() }
    function step(delta) { if (iptv) television.step(delta); else if (vod) changeEpisode(delta) }
    function seekDelta(delta) { if (canSeek) video.seekTo(Math.min(video.seekWindowEndMs, Math.max(video.seekWindowStartMs, video.positionMs + delta))) }
    function adjustVolume(delta) { video.setVolume(Math.max(0, Math.min(100, video.volume + delta))) }
    function leavePlayer() { if (!back()) { if (receiver) cast.stopIncomingPlayback(); else if (fullscreen) toggleFull(); else closeRequested() } }
    onVisibleChanged: if (visible) wake(); else { drawer = ""; idle.stop() }
    onFullscreenChanged: wake()
    onReceiverChanged: {
        if (receiver && !fullscreen) { receiverFullscreen = true; toggleFull() }
        else if (!receiver && receiverFullscreen) { receiverFullscreen = false; if (fullscreen) toggleFull() }
    }
    Connections { target: video; function onRequestIdChanged() { page.wake() } function onPausedChanged() { if (video.paused) page.hudShown = true; else page.wake() } }
    Timer {
        id: idle; interval: 3400
        running: page.visible && page.hudShown && !page.drawer && !video.paused && video.hasConfirmedFirstFrame
        onTriggered: if (!page.drawer && !seek.pressed && !volume.pressed && !video.paused) page.hudShown = false
    }
    Keys.onPressed: event => {
        if (!page.mediaKeys) return; page.wake()
        const actions = {
            [Qt.Key_Space]: () => video.togglePause(), [Qt.Key_F]: () => page.toggleFull(),
            [Qt.Key_M]: () => video.setMuted(!video.muted), [Qt.Key_I]: () => page.playback.setInfoPinned(!page.playback.infoPinned),
            [Qt.Key_D]: () => page.playback.setDanmakuEnabled(!page.playback.danmakuEnabled),
            [Qt.Key_Left]: () => page.seekDelta(-10000), [Qt.Key_Right]: () => page.seekDelta(10000),
            [Qt.Key_Up]: () => page.adjustVolume(5), [Qt.Key_Down]: () => page.adjustVolume(-5)
        }
        if (event.modifiers !== Qt.NoModifier) return
        if (event.isAutoRepeat && [Qt.Key_Space, Qt.Key_F, Qt.Key_M, Qt.Key_I, Qt.Key_D].includes(event.key)) { event.accepted = true; return }
        const action = actions[event.key]
        if (action) { action(); event.accepted = true }
        else if (page.iptv && (event.key === Qt.Key_PageUp || event.key === Qt.Key_PageDown)) { page.step(event.key === Qt.Key_PageUp ? -1 : 1); event.accepted = true }
    }

    component HudButton: LiquidGlassButton { forceDark: true; compact: true; ToolTip.visible: hovered && !text; ToolTip.text: accessibleName; onPressed: page.wake() }
    component Orb: HudButton { variant: "orb"; implicitWidth: implicitHeight; implicitHeight: 44; scale: Theme.reducedMotion ? 1 : down ? 0.92 : hovered ? 1.07 : 1 }
    component VideoLabel: Label { color: "#F5F5F8"; textFormat: Text.PlainText }
    component Glass: LiquidGlassPanel { forceDark: true; baseColor: "#DA0E1016" }
    component GlassSwitch: LiquidGlassSwitch { id: toggle; contentItem: VideoLabel { leftPadding: 52; text: toggle.text; verticalAlignment: Text.AlignVCenter; font.pixelSize: 13 } }
    component DarkSlider: Slider { palette.highlight: page.ink; palette.mid: "#4CFFFFFF"; palette.button: "#F5F5F8"; palette.dark: "#25262D"; onPressedChanged: page.wake() }
    component SheetRow: LiquidGlassButton {
        id: sRow
        property bool activeRow: false; property string tagText: activeRow ? qsTr("当前") : ""
        variant: "ghost"; forceDark: true; alignLeft: true; selected: activeRow; implicitHeight: 42
        contentItem: RowLayout {
            spacing: 8
            Label { Layout.fillWidth: true; text: sRow.text; elide: Text.ElideRight; color: sRow.activeRow ? page.ink : "#F5F5F8"; font.pixelSize: 13; font.weight: sRow.activeRow ? Font.DemiBold : Font.Medium }
            Rectangle {
                visible: sRow.tagText.length > 0; radius: 999; Layout.preferredHeight: 20; Layout.preferredWidth: tagLbl.implicitWidth + 12
                color: sRow.activeRow ? Theme.alpha(page.ink, 0.22) : Theme.white(0.10)
                Label { id: tagLbl; anchors.centerIn: parent; text: sRow.tagText; font.pixelSize: 11; font.bold: true; color: sRow.activeRow ? page.ink : "#B6B6C2" }
            }
        }
    }

    Rectangle { anchors.fill: parent; color: "#050507"; radius: page.fullscreen ? 0 : Theme.radiusSm; visible: !(page.vod && !page.fullscreen) }

    // 点播桌面影院 2 列等高布局 (vod && !fullscreen)
    RowLayout {
        id: vodTheater; anchors.fill: parent; spacing: 14; visible: page.vod && !page.fullscreen
        ScrollView {
            id: vodScroll; Layout.fillWidth: true; Layout.fillHeight: true; contentWidth: availableWidth; clip: true
            ColumnLayout {
                width: vodScroll.availableWidth; spacing: 12
                Rectangle { id: vodVideoBox; Layout.fillWidth: true; Layout.preferredHeight: Math.max(240, Math.round(width * 9 / 16)); radius: 18; color: "#050507"; clip: true }
                RowLayout {
                    Layout.fillWidth: true; spacing: 8
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 2
                        Label { Layout.fillWidth: true; text: page.metadata.title || qsTr("正在播放"); font.pixelSize: 19; font.weight: Font.Bold; color: Theme.textPrimary; elide: Text.ElideRight }
                        Label { Layout.fillWidth: true; text: [page.badge, page.rateLabel, page.sources.detail.card?.siteName].filter(Boolean).join(" · "); font.pixelSize: 12; color: Theme.accentFg; elide: Text.ElideRight }
                    }
                    LiquidGlassButton { compact: true; iconName: "layers"; text: qsTr("换线"); onClicked: page.openDrawer("lines") }
                    LiquidGlassButton { compact: true; iconName: page.isFav ? "heartFilled" : "heart"; selected: page.isFav; text: page.isFav ? qsTr("已收藏") : qsTr("收藏片源"); onClicked: page.toggleFavorite() }
                    LiquidGlassButton { compact: true; iconName: "subtitles"; text: qsTr("音轨字幕"); onClicked: page.openDrawer("tracks") }
                    LiquidGlassButton { compact: true; iconName: "cast"; text: qsTr("投屏"); visible: page.castAvailable; onClicked: page.castRequested() }
                    LiquidGlassButton { compact: true; iconName: "sidebar"; text: page.theaterOpen ? qsTr("收起选集") : qsTr("展开选集"); onClicked: page.theaterOpen = !page.theaterOpen }
                    LiquidGlassButton { compact: true; variant: "accent"; iconName: "fullscreen"; text: qsTr("全屏"); onClicked: page.toggleFull() }
                }
                LiquidGlassPanel {
                    tier: "slab"; radius: 18; Layout.fillWidth: true; visible: page.altSites.length > 0
                    Layout.preferredHeight: altCol.implicitHeight + 24
                    ColumnLayout {
                        id: altCol; anchors.fill: parent; anchors.margins: 12; spacing: 8
                        Label { text: qsTr("同片跨站片源比对 (%1 站)").arg(page.altSites.length); font.pixelSize: 13; font.weight: Font.Bold; color: Theme.textPrimary }
                        Flow {
                            Layout.fillWidth: true; spacing: 8
                            Repeater {
                                model: page.altSites
                                delegate: LiquidGlassButton {
                                    required property var modelData
                                    readonly property bool isCur: page.siteKeyOf(modelData) === page.siteKeyOf(page.sources.detail.card)
                                    compact: true; selected: isCur
                                    text: (modelData.siteName || modelData.site_name || qsTr("站点")) + (isCur ? qsTr(" · 当前") : (modelData.remarks ? " · " + modelData.remarks : ""))
                                    onClicked: if (!isCur) page.sources.open(modelData, page.sources.scope)
                                }
                            }
                        }
                    }
                }
            }
        }
        LiquidGlassPanel {
            id: theaterPanel; tier: "slab"; radius: 20; Layout.preferredWidth: 336; Layout.fillHeight: true; visible: page.theater
            ColumnLayout {
                anchors.fill: parent; anchors.margins: 14; spacing: 8
                RowLayout {
                    Label { Layout.fillWidth: true; text: qsTr("选集与线路"); font.pixelSize: 16; font.weight: Font.Bold; color: Theme.textPrimary }
                    LiquidGlassButton { variant: "orb"; compact: true; iconName: "sidebar"; accessibleName: qsTr("收起剧场边栏"); onClicked: page.theaterOpen = false }
                }
                Label { Layout.fillWidth: true; text: page.badge; color: Theme.accentFg; font.pixelSize: 12; elide: Text.ElideRight; visible: !!text }
                Loader { Layout.fillWidth: true; Layout.preferredHeight: Math.min(116, page.lines.length * 44); active: page.theater; sourceComponent: lineView }
                Loader { Layout.fillWidth: true; Layout.fillHeight: true; active: page.theater; sourceComponent: episodeView }
                Label { Layout.fillWidth: true; visible: page.loadFailed; text: video.errorMessage || qsTr("无法播放当前线路"); color: Theme.errorFg; font.pixelSize: 12; wrapMode: Text.Wrap }
                LiquidGlassButton { visible: page.loadFailed; compact: true; text: qsTr("重试"); iconName: "refresh"; onClicked: page.playback.retry() }
            }
        }
    }

    // 主视频层与 HUD（VOD 影院嵌进 vodVideoBox，其余铺满 page）
    Item {
        id: picture
        parent: (page.vod && !page.fullscreen) ? vodVideoBox : page
        anchors.fill: parent; clip: true
        MpvVideoItem { id: video; objectName: "irisMpvVideo"; anchors.fill: parent; Component.onCompleted: page.playback.attach(video) }
        HoverHandler { onPointChanged: page.wake() }
        MouseArea { anchors.fill: parent; onClicked: { page.forceActiveFocus(); page.wake() } onDoubleClicked: page.toggleFull() }
        PlayerDanmakuOverlay {
            anchors.fill: parent; anchors.topMargin: page.showHud ? 62 : 10; anchors.bottomMargin: page.showHud ? bottom.height + 16 : 12
            visible: page.platformLive && page.playback.danmakuEnabled; items: visible ? page.live.danmaku : []
            playing: video.hasConfirmedFirstFrame && !video.paused; fontSize: page.playback.danmakuFontSize; opacity: page.playback.danmakuOpacity
        }
        Rectangle {
            anchors.fill: parent; opacity: hud.opacity
            gradient: Gradient {
                GradientStop { position: 0.0; color: "#9905070A" }
                GradientStop { position: 0.25; color: "transparent" }
                GradientStop { position: 0.63; color: "transparent" }
                GradientStop { position: 1.0; color: "#BC05070A" }
            }
        }
        Item {
            id: hud; anchors.fill: parent; anchors.margins: page.fullscreen ? 24 : 12
            opacity: page.showHud ? 1 : 0; visible: opacity > 0; enabled: page.showHud
            Behavior on opacity { NumberAnimation { duration: Theme.reducedMotion ? 0 : 220 } }
            RowLayout {
                anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right; spacing: 8
                Orb { visible: !page.receiver; iconName: "back"; accessibleName: qsTr("返回"); onClicked: page.leavePlayer() }
                Rectangle {
                    visible: page.receiver; radius: 999; Layout.preferredHeight: 34; Layout.preferredWidth: recvRow.implicitWidth + 24
                    color: Theme.alpha("#10B981", 0.24); border.width: 1; border.color: Theme.alpha("#52E58E", 0.55)
                    RowLayout {
                        id: recvRow; anchors.centerIn: parent; spacing: 7
                        Rectangle { Layout.preferredWidth: 8; Layout.preferredHeight: 8; radius: 4; color: "#52E58E" }
                        VideoLabel { text: qsTr("正在接收来自 %1 的投屏").arg(page.cast.incomingSender || qsTr("局域网设备")); font.pixelSize: 12; font.bold: true }
                    }
                }
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 2
                    VideoLabel { Layout.fillWidth: true; text: page.metadata.title || qsTr("播放器"); font.bold: true; font.pixelSize: page.fullscreen ? 17 : 15; elide: Text.ElideRight }
                    VideoLabel { visible: !!text && !page.receiver; text: page.badge; elide: Text.ElideRight; font.pixelSize: 11; color: "#CBD5E1" }
                }
                HudButton { visible: page.receiver; variant: "danger"; text: qsTr("结束接收并返回"); onClicked: page.cast.stopIncomingPlayback() }
                Orb { visible: page.castAvailable; iconName: "cast"; accessibleName: qsTr("投屏"); onClicked: page.castRequested() }
                Orb { visible: !page.receiver; iconName: page.fullscreen ? "exitFullscreen" : "fullscreen"; accessibleName: qsTr("切换全屏 (F)"); onClicked: page.toggleFull() }
            }
            RowLayout {
                anchors.centerIn: parent; anchors.verticalCenterOffset: page.fullscreen ? -18 : -8; spacing: page.fullscreen ? 28 : 14
                visible: !page.receiver && video.hasConfirmedFirstFrame && !page.loadFailed && !page.drawer
                Orb { visible: !page.iptv && !page.platformLive; implicitHeight: page.fullscreen ? 54 : 42; iconName: "skipBack"; accessibleName: qsTr("快退 10 秒 (←)"); onClicked: page.seekDelta(-10000) }
                HudButton {
                    variant: "primary"; implicitWidth: implicitHeight; implicitHeight: page.fullscreen ? 68 : 52
                    leftPadding: 0; rightPadding: 0; iconName: video.paused ? "play" : "pause"
                    accessibleName: video.paused ? qsTr("播放 (Space)") : qsTr("暂停 (Space)")
                    onClicked: { video.togglePause(); page.forceActiveFocus() }
                }
                Orb { visible: !page.iptv && !page.platformLive; implicitHeight: page.fullscreen ? 54 : 42; iconName: "skipForward"; accessibleName: qsTr("快进 10 秒 (→)"); onClicked: page.seekDelta(10000) }
            }
            ColumnLayout {
                id: bottom; anchors.bottom: parent.bottom; anchors.left: parent.left; anchors.right: parent.right; spacing: 4; enabled: !page.drawer
                RowLayout {
                    Layout.fillWidth: true
                    VideoLabel {
                        font.family: "Consolas"; font.pixelSize: 12
                        text: (page.canSeek || (!page.platformLive && !page.iptv && video.durationMs > 0)) ? (page.displayTime(video.positionMs) + " / " + page.displayTime(seek.to))
                            : (page.platformLive ? qsTr("直播实时流") : qsTr("电视直播"))
                    }
                    Item { Layout.fillWidth: true }
                    VideoLabel { visible: page.fullscreen || picture.width >= 540; text: (page.platformLive || page.iptv) ? qsTr("Space 暂停 · F 全屏") : qsTr("Space 暂停 · ←/→ 10s · F 全屏"); font.pixelSize: 11; color: "#99FFFFFF" }
                }
                DarkSlider {
                    id: seek; Layout.fillWidth: true; visible: page.canSeek || (!page.platformLive && !page.iptv && video.durationMs > 0)
                    from: Math.max(0, video.seekWindowStartMs); to: page.canSeek ? video.seekWindowEndMs : Math.max(from + 1, video.durationMs)
                    enabled: page.canSeek; hoverEnabled: true; Accessible.name: qsTr("播放进度")
                    property real pointerX: width * visualPosition; property real pendingPosition: video.positionMs; property bool dragging: false
                    Binding on value { when: !seek.dragging; value: video.positionMs; restoreMode: Binding.RestoreNone }
                    HoverHandler { onPointChanged: seek.pointerX = point.position.x }
                    onPressedChanged: { if (!pressed && dragging && enabled) video.seekTo(pendingPosition); if (pressed) pendingPosition = value; dragging = pressed }
                    onMoved: { pendingPosition = value; if (!pressed && enabled) video.seekTo(value) }
                    Glass {
                        visible: seek.enabled && (seek.hovered || seek.pressed)
                        x: Math.max(0, Math.min(seek.width - width, seek.pointerX - width / 2)); y: -height - 5
                        width: preview.implicitWidth + 18; height: preview.implicitHeight + 10; radius: 10
                        VideoLabel {
                            id: preview; anchors.centerIn: parent; font.family: "Consolas"; font.pixelSize: 12
                            text: page.displayTime(seek.pressed ? seek.pendingPosition : seek.valueAt(Math.max(0, Math.min(1, (seek.pointerX - seek.leftPadding) / Math.max(1, seek.availableWidth)))))
                        }
                    }
                }
                RowLayout {
                    Layout.fillWidth: true; spacing: 8
                    Glass {
                        tier: "orb"; Layout.preferredWidth: leftIsland.implicitWidth + 14; Layout.preferredHeight: 44
                        RowLayout {
                            id: leftIsland; anchors.centerIn: parent; spacing: 3
                            HudButton { iconName: video.paused ? "play" : "pause"; accessibleName: video.paused ? qsTr("播放") : qsTr("暂停"); onClicked: { video.togglePause(); page.forceActiveFocus() } }
                            HudButton { visible: page.vod || page.iptv; iconName: "prev"; accessibleName: page.iptv ? qsTr("上一台") : qsTr("上一集"); onClicked: page.step(-1) }
                            HudButton { visible: page.vod || page.iptv; iconName: "next"; accessibleName: page.iptv ? qsTr("下一台") : qsTr("下一集"); onClicked: page.step(1) }
                            HudButton { iconName: video.muted ? "mute" : "volume"; accessibleName: qsTr("静音 (M)"); onClicked: video.setMuted(!video.muted) }
                            DarkSlider { id: volume; Layout.preferredWidth: page.fullscreen ? 84 : 52; from: 0; to: 100; stepSize: 1; value: video.volume; Accessible.name: qsTr("音量"); onMoved: video.setVolume(value) }
                        }
                    }
                    Item { Layout.fillWidth: true }
                    Glass {
                        tier: "orb"; Layout.preferredWidth: rightIsland.implicitWidth + 14; Layout.preferredHeight: 44
                        RowLayout {
                            id: rightIsland; anchors.centerIn: parent; spacing: 2
                            HudButton { visible: !page.iptv; iconName: "danmaku"; selected: page.playback.danmakuEnabled; accessibleName: qsTr("弹幕设置"); onClicked: page.openDrawer("danmaku") }
                            HudButton { visible: !page.iptv && !page.platformLive; iconName: "subtitles"; accessibleName: qsTr("音轨 / 字幕"); onClicked: page.openDrawer("subtitles") }
                            HudButton { visible: !page.iptv && !page.platformLive; text: video.speed + "×"; accessibleName: qsTr("播放倍速"); onClicked: page.openDrawer("speed") }
                            HudButton { visible: page.iptv || page.platformLive; iconName: "list"; text: page.iptv ? qsTr("频道") : qsTr("清晰度"); onClicked: page.openDrawer("channels") }
                            HudButton { text: page.aspects.find(i => i.key === video.aspectRatio)?.name || qsTr("比例"); onClicked: page.openDrawer("aspect") }
                            HudButton { visible: page.castAvailable; iconName: "cast"; accessibleName: qsTr("投屏"); onClicked: page.castRequested() }
                            HudButton { iconName: "stats"; selected: page.playback.infoPinned; accessibleName: qsTr("实时统计"); onClicked: page.openDrawer("stats") }
                            HudButton { iconName: page.fullscreen ? "exitFullscreen" : "fullscreen"; accessibleName: qsTr("全屏 (F)"); onClicked: page.toggleFull() }
                        }
                    }
                }
            }
        }
        Glass {
            id: metricBar
            anchors.top: parent.top; anchors.left: parent.left; anchors.margins: 12; anchors.topMargin: page.showHud ? (page.fullscreen ? 82 : 66) : 14
            visible: page.playback.infoPinned && !page.drawer; width: Math.min(picture.width - 28, metricLine.implicitWidth + 20); height: 28; radius: 14
            VideoLabel { id: metricLine; anchors.fill: parent; anchors.leftMargin: 10; anchors.rightMargin: 10; verticalAlignment: Text.AlignVCenter; elide: Text.ElideRight; font.pixelSize: 12; color: page.ink; text: metricBar.visible ? page.metrics.slice(0, 6).map(r => r[1]).filter(Boolean).join(" · ") : "" }
        }
        Glass {
            anchors.top: parent.top; anchors.right: parent.right; anchors.margins: 18; anchors.topMargin: page.showHud ? 76 : 18
            visible: page.iptv && !!page.shell?.tvDigits; width: digits.implicitWidth + 26; height: 48; tier: "orb"
            VideoLabel { id: digits; anchors.centerIn: parent; text: page.shell?.tvDigits || ""; font.family: "Consolas"; font.bold: true; font.pixelSize: 27; color: page.ink }
        }
        Glass {
            anchors.centerIn: parent; visible: !page.drawer && (page.loadFailed || !video.hasConfirmedFirstFrame || video.phase === "buffering")
            width: Math.min(picture.width - 30, Math.max(260, failure.implicitWidth + 32)); height: failure.implicitHeight + 28; radius: 18
            ColumnLayout {
                id: failure; anchors.fill: parent; anchors.margins: 14; spacing: 10
                RowLayout {
                    visible: !page.loadFailed; spacing: 8
                    BusyIndicator { running: visible; implicitWidth: 18; implicitHeight: 18 }
                    VideoLabel { Layout.fillWidth: true; wrapMode: Text.Wrap; font.pixelSize: 13; text: video.phase === "buffering" ? qsTr("网络缓冲中…") : qsTr("正在连接并等待首帧…") }
                }
                ColumnLayout {
                    visible: page.loadFailed; Layout.fillWidth: true; spacing: 10
                    VideoLabel { Layout.fillWidth: true; font.bold: true; font.pixelSize: 14; text: qsTr("播放加载失败") }
                    VideoLabel { Layout.fillWidth: true; wrapMode: Text.Wrap; font.pixelSize: 13; color: "#FCA5A5"; text: video.errorMessage || qsTr("无法播放当前地址，请重试或返回。") }
                    RowLayout {
                        spacing: 8
                        HudButton { variant: "accent"; text: qsTr("重试"); iconName: "refresh"; onClicked: page.playback.retry() }
                        HudButton { text: qsTr("返回"); iconName: "back"; onClicked: page.leavePlayer() }
                    }
                }
            }
        }
    }

    // 右侧滑出抽屉 (344px, radius 26)
    Glass {
        id: drawerPanel; z: 10; tier: "slab"; radius: 26
        anchors.top: parent.top; anchors.bottom: parent.bottom; anchors.right: parent.right
        anchors.topMargin: page.fullscreen ? 84 : 10; anchors.rightMargin: 16; anchors.bottomMargin: page.fullscreen ? 92 : 10
        width: Math.min(344, page.width - 24); opacity: page.drawer ? 1 : 0; visible: opacity > 0; enabled: !!page.drawer
        Behavior on opacity { NumberAnimation { duration: Theme.reducedMotion ? 0 : 240 } }
        transform: Translate { x: page.drawer || Theme.reducedMotion ? 0 : 36; Behavior on x { NumberAnimation { duration: Theme.reducedMotion ? 0 : 240; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeLiquid } } }
        ColumnLayout {
            anchors.fill: parent; anchors.margins: 16; spacing: 10
            RowLayout {
                VideoLabel { Layout.fillWidth: true; font.bold: true; font.pixelSize: 17; text: ({episodes: qsTr("选集"), lines: qsTr("切换线路"), speed: qsTr("播放倍速"), aspect: qsTr("画面比例"), tracks: qsTr("音频 / 字幕轨"), subtitles: qsTr("音轨与字幕"), danmaku: qsTr("弹幕设置"), channels: page.iptv ? qsTr("频道与线路") : qsTr("直播清晰度与换房"), stats: qsTr("实时播放信息")})[page.retainedDrawer] || "" }
                Orb { implicitHeight: 34; iconName: "close"; accessibleName: qsTr("关闭抽屉"); onClicked: page.back() }
            }
            Loader {
                Layout.fillWidth: true; Layout.fillHeight: true; active: drawerPanel.visible
                sourceComponent: ({episodes: episodeView, lines: lineView, speed: settingList, aspect: settingList,
                    tracks: trackView, subtitles: trackView, danmaku: danmakuView, channels: channelView, stats: statsView})[page.retainedDrawer] || null
            }
        }
    }

    FileDialog {
        id: subtitlePicker; title: qsTr("选择外挂字幕"); nameFilters: [qsTr("字幕 (*.srt *.ass *.ssa *.vtt *.sub *.sup)"), qsTr("全部文件 (*)")]
        onAccepted: video.addExternalSubtitle(selectedFile.toString(), ""); onVisibleChanged: if (!visible) page.wake()
    }
    Component {
        id: episodeView
        ColumnLayout {
            id: episodes
            readonly property var all: page.currentLine?.episodes || []
            readonly property int playingPage: Math.max(0, Math.floor(all.findIndex(e => e.key === page.metadata.episodeKey) / 24))
            property int chunk: playingPage; readonly property int chunks: Math.max(1, Math.ceil(all.length / 24))
            onPlayingPageChanged: chunk = playingPage; onChunksChanged: if (chunk >= chunks) chunk = playingPage
            RowLayout {
                visible: episodes.chunks > 1
                HudButton { iconName: "prev"; accessibleName: qsTr("上一组选集"); enabled: episodes.chunk > 0; onClicked: --episodes.chunk }
                VideoLabel { Layout.fillWidth: true; font.pixelSize: 12; text: qsTr("%1–%2 集").arg(episodes.chunk * 24 + 1).arg(Math.min(episodes.all.length, (episodes.chunk + 1) * 24)); horizontalAlignment: Text.AlignHCenter }
                HudButton { iconName: "next"; accessibleName: qsTr("下一组选集"); enabled: episodes.chunk + 1 < episodes.chunks; onClicked: ++episodes.chunk }
            }
            VideoLabel { visible: episodes.all.length === 0; text: qsTr("当前线路没有可选集数"); font.pixelSize: 13 }
            GridView {
                id: episodeGrid; Layout.fillWidth: true; Layout.fillHeight: true; reuseItems: true; clip: true
                model: episodes.all.slice(episodes.chunk * 24, (episodes.chunk + 1) * 24); cellWidth: width / 4; cellHeight: 42; ScrollBar.vertical: ScrollBar {}
                delegate: HudButton { required property var modelData; width: episodeGrid.cellWidth - 5; height: 36; text: modelData.name; selected: modelData.key === page.metadata.episodeKey; onClicked: { page.sources.play(page.currentLine, modelData, 0); page.back() } }
            }
        }
    }
    Component {
        id: lineView
        ListView {
            id: lineList; clip: true; reuseItems: true; spacing: 5; model: page.lines; ScrollBar.vertical: ScrollBar {}
            delegate: SheetRow { required property var modelData; width: Math.max(0, lineList.width - 4); text: modelData.name || qsTr("线路"); activeRow: modelData.key === page.metadata.lineKey; onClicked: { page.playback.switchLine(modelData); page.back() } }
        }
    }
    Component {
        id: settingList
        ListView {
            id: settings; clip: true; reuseItems: true; spacing: 6; readonly property bool speedMode: page.retainedDrawer === "speed"
            model: speedMode ? [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, 2.5, 3].map(key => ({key, name: key.toFixed(2).replace(/0$/, "") + "×"})) : page.aspects; ScrollBar.vertical: ScrollBar {}
            delegate: SheetRow { required property var modelData; width: Math.max(0, settings.width - 4); text: modelData.name; activeRow: modelData.key === (settings.speedMode ? video.speed : video.aspectRatio); onClicked: { if (settings.speedMode) video.setSpeed(modelData.key); else video.setAspectRatio(modelData.key); page.back() } }
        }
    }
    Component {
        id: trackView
        ListView {
            id: tracks; clip: true; reuseItems: true; spacing: 6
            model: [{title: qsTr("关闭字幕"), id: 0, sub: true, selected: !video.subtitleTracks.some(t => t.selected)}]
                .concat(video.subtitleTracks.map(t => ({title: t.title, lang: t.lang, id: t.id, sub: true, selected: t.selected})))
                .concat(video.audioTracks.map(t => ({title: t.title, lang: t.lang, id: t.id, audio: true, selected: t.selected})))
            header: HudButton { Layout.bottomMargin: 6; height: 36; iconName: "folder"; text: qsTr("加载外挂字幕"); onClicked: subtitlePicker.open() }
            ScrollBar.vertical: ScrollBar {}
            delegate: SheetRow { required property var modelData; width: Math.max(0, tracks.width - 4); text: (modelData.sub ? qsTr("字幕 · ") : qsTr("音轨 · ")) + (modelData.title || modelData.lang || qsTr("轨道 %1").arg(modelData.id)); activeRow: !!modelData.selected; onClicked: { if (modelData.sub) video.selectSubtitleTrack(modelData.id); else video.selectAudioTrack(modelData.id) } }
        }
    }
    Component {
        id: danmakuView
        ColumnLayout {
            spacing: 10
            GlassSwitch { text: qsTr("显示弹幕"); checked: page.playback.danmakuEnabled; onToggled: page.playback.setDanmakuEnabled(checked) }
            VideoLabel { text: qsTr("字号 · %1 px").arg(page.playback.danmakuFontSize); font.pixelSize: 13 }
            DarkSlider { Layout.fillWidth: true; from: 14; to: 32; stepSize: 1; value: page.playback.danmakuFontSize; Accessible.name: qsTr("弹幕字号"); onMoved: page.playback.setDanmakuFontSize(value) }
            VideoLabel { text: qsTr("不透明度 · %1%").arg(Math.round(page.playback.danmakuOpacity * 100)); font.pixelSize: 13 }
            DarkSlider { Layout.fillWidth: true; from: 0.15; to: 1; stepSize: 0.05; value: page.playback.danmakuOpacity; Accessible.name: qsTr("弹幕不透明度"); onMoved: page.playback.setDanmakuOpacity(value) }
            Item { Layout.fillHeight: true }
        }
    }
    Component {
        id: channelView
        ColumnLayout {
            spacing: 8
            Flow {
                Layout.fillWidth: true; spacing: 6
                Repeater {
                    model: page.iptv ? (page.channel?.lines || []) : page.live.activeQualities
                    delegate: HudButton { required property var modelData; required property int index; text: page.iptv ? qsTr("线路 %1").arg(index + 1) : modelData.label; selected: page.iptv ? index === page.metadata.lineIndex : modelData.id === page.metadata.lineName; onClicked: { if (page.iptv) page.television.select(page.television.channelIndex, index); else page.live.enter(page.live.activeRoom, modelData.id); page.back() } }
                }
            }
            IptvPicker { Layout.fillWidth: true; Layout.fillHeight: true; visible: page.iptv; presenter: page.television; switchSource: true; onChosen: page.back() }
            ListView {
                id: rooms; visible: page.platformLive; Layout.fillWidth: true; Layout.fillHeight: true; reuseItems: true; clip: true; spacing: 6
                model: page.platformLive ? page.live.rooms.filter(r => r.key?.platform === page.live.activeRoom.key?.platform) : []; ScrollBar.vertical: ScrollBar {}
                delegate: SheetRow { required property var modelData; width: Math.max(0, rooms.width - 4); text: modelData.title; activeRow: modelData.key?.roomId === page.live.activeRoom.key?.roomId; onClicked: { page.shell?.setAmbientImage(modelData.coverUrl || ""); page.live.enter(modelData, ""); page.back() } }
            }
        }
    }
    Component {
        id: statsView
        ListView {
            id: stats; clip: true; reuseItems: true; spacing: 6; model: page.metrics; ScrollBar.vertical: ScrollBar {}
            header: ColumnLayout {
                width: stats.width; spacing: 8
                GlassSwitch { text: qsTr("常驻信息条 (I)"); checked: page.playback.infoPinned; onToggled: page.playback.setInfoPinned(checked) }
                GlassSwitch { visible: page.vod; text: qsTr("自动连播"); checked: page.playback.autoNext; onToggled: page.playback.setAutoNext(checked) }
            }
            delegate: SheetRow { required property var modelData; width: Math.max(0, stats.width - 4); enabled: false; text: modelData[0]; tagText: modelData[1] || "—" }
        }
    }
}
