pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root

    required property var player
    property Item backdropSource: null
    property color ambientHue: Theme.cinemaAccent
    property url posterSource
    property bool pipMode: false
    property bool compactMode: pipMode || width < 540
    property bool isFullscreen: false
    property bool hasLines: false
    property bool liveStream: false
    property int episodeCount: 0
    property int episodeIndex: 0
    property bool hasPrevEpisode: false
    property bool hasNextEpisode: false
    property real skipIntroSec: 0
    property real skipOutroSec: 0
    property string latencyLabel: ""
    property string qualityLabel: ""
    property var qualityOptions: []
    property int currentQualityIndex: -1
    property bool hasMultipleQualities: false
    property string panel: ""
    property real heightLimit: 310

    property bool demoMode: false
    property bool demoPlaying: true
    property real demoPositionSec: 0
    property real demoDurationSec: 0
    property real demoBufferedUntil: -1

    property bool nativeHdrSupported: false
    property bool nativeHdrActive: false

    property bool speedMenuOpen: false
    property bool qualityMenuOpen: false
    readonly property bool hasOpenPopover: speedMenuOpen || qualityMenuOpen

    readonly property real durationSec: demoMode ? Math.max(0, demoDurationSec) : Math.max(0, player.duration)
    readonly property real positionSec: demoMode ? Math.max(0, demoPositionSec) : Math.max(0, player.position)
    readonly property bool isPlaying: demoMode ? demoPlaying : Boolean(player.playing)
    readonly property real playbackSpeed: player ? Number(player.speed || 1.0) : 1.0
    readonly property int volumePercent: player ? (player.muted ? 0 : Math.round(Number(player.volume || 0))) : 0
    readonly property var speedChoices: [0.5, 0.75, 1.0, 1.25, 1.5, 2.0]

    signal playRequested()
    signal prevEpisodeRequested()
    signal nextEpisodeRequested()
    signal seekRelativeRequested(int seconds)
    signal volumeRequested(int value)
    signal muteRequested()
    signal speedSelected(real speed)
    signal qualitySelected(int index)
    signal panelRequested(string name)
    signal pipToggled()
    signal fullscreenToggled()
    signal nativeHdrRequested()
    signal wakeRequested()

    function closePopovers() {
        speedMenuOpen = false
        qualityMenuOpen = false
    }

    function formatSpeed(sp: real): string {
        if (Math.abs(sp - 1.0) < 0.01) return "1.0×"
        if (Math.abs(sp - 2.0) < 0.01) return "2.0×"
        return sp + "×"
    }

    function formatClock(sec: real): string {
        const total = Math.max(0, Math.floor(sec))
        const h = Math.floor(total / 3600)
        const m = Math.floor((total % 3600) / 60)
        const s = total % 60
        const pad = n => String(n).padStart(2, "0")
        return h > 0 ? (pad(h) + ":" + pad(m) + ":" + pad(s)) : (pad(m) + ":" + pad(s))
    }

    onCompactModeChanged: if (compactMode) closePopovers()
    onPanelChanged: if (panel !== "") closePopovers()

    implicitHeight: compactMode ? 80 : 120

    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: "transparent" }
            GradientStop { position: 0.45; color: "#1A000000" }
            GradientStop { position: 1.0; color: "#52000000" }
        }
    }

    Item {
        anchors.fill: parent
        visible: !root.compactMode

        RowLayout {
            id: timelineRow
            anchors {
                bottom: floatingDock.top
                bottomMargin: 10
                horizontalCenter: floatingDock.horizontalCenter
            }
            width: Math.max(240, floatingDock.width - 8)
            spacing: 10

            TimecodeLabel {
                color: root.liveStream ? Theme.cinemaAccent : "#F5F7FC"
                font.weight: root.liveStream ? Font.DemiBold : Font.Medium
                Binding on text {
                    when: root.visible
                    value: root.liveStream
                        ? "LIVE"
                        : (root.durationSec > 0
                            ? root.formatClock(timeline.pressed ? timeline.value : root.positionSec)
                            : "--:--")
                    restoreMode: Binding.RestoreNone
                }
            }

            PlayerTimeline {
                id: timeline
                Layout.fillWidth: true
                from: 0
                to: root.durationSec > 0 ? root.durationSec : 1
                isLive: root.liveStream
                introSec: root.skipIntroSec
                outroSec: root.skipOutroSec
                bufferedUntil: root.demoMode ? root.demoBufferedUntil : -1
                enabled: !root.liveStream && root.durationSec > 0
                opacity: root.liveStream ? 0.4 : (root.durationSec > 0 ? 1.0 : 0.55)
                ambientHue: root.ambientHue
                backdropSource: root.backdropSource
                posterSource: root.posterSource
                onPressedChanged: if (!pressed && !root.demoMode && root.durationSec > 0 && value !== root.player.position) root.player.seekTo(value)
                onMoved: if (!pressed && !root.demoMode && root.durationSec > 0) root.player.seekTo(value)
                Binding on value {
                    when: root.visible && !timeline.pressed
                    delayed: true
                    value: root.durationSec > 0 ? root.positionSec : 0
                    restoreMode: Binding.RestoreNone
                }
            }

            TimecodeLabel {
                visible: !root.liveStream
                color: "#CCFFFFFF"
                Binding on text {
                    when: root.visible
                    value: root.durationSec > 0 ? root.formatClock(root.durationSec) : "--:--"
                    restoreMode: Binding.RestoreNone
                }
            }
        }

        Item {
            id: floatingDock
            anchors {
                bottom: parent.bottom
                bottomMargin: 18
                horizontalCenter: parent.horizontalCenter
            }
            width: Math.min(parent.width - 48, 920)
            height: 52

            GlassSurface {
                anchors.fill: parent
                variant: "playerDock"
                backdropSource: root.backdropSource
                radius: 26
            }

            Item {
                id: dockContent
                anchors { fill: parent; leftMargin: 10; rightMargin: 10 }

                RowLayout {
                    id: leftCluster
                    anchors { left: parent.left; verticalCenter: parent.verticalCenter }
                    spacing: 4

                    DockIconButton {
                        visible: !root.liveStream && root.episodeCount > 1
                        enabled: root.hasPrevEpisode
                        iconName: "prev"; iconSize: 15; buttonSize: 30
                        Accessible.name: "上一集"; ToolTip.visible: hovered && enabled; ToolTip.text: "上一集"
                        onClicked: root.prevEpisodeRequested()
                    }

                    Button {
                        id: playPauseBtn
                        implicitWidth: 36; implicitHeight: 36; padding: 0; hoverEnabled: true
                        Accessible.name: root.isPlaying ? "暂停" : "播放"
                        ToolTip.visible: hovered; ToolTip.text: root.isPlaying ? "暂停 (Space)" : "播放 (Space)"
                        onClicked: root.playRequested()
                        PressScale { pressed: playPauseBtn.down; hoverScale: 1.05; pressScale: 0.95 }
                        HoverHandler { cursorShape: Qt.PointingHandCursor }

                        contentItem: Item {
                            IrisIcon {
                                anchors.centerIn: parent
                                anchors.horizontalCenterOffset: root.isPlaying ? 0 : 1
                                name: root.isPlaying ? "pause" : "play"
                                size: 15; color: "#090A0E"
                            }
                        }
                        background: Rectangle {
                            radius: height / 2
                            color: playPauseBtn.hovered ? "#FFFFFF" : "#F0F4F8"
                            border.width: playPauseBtn.visualFocus ? 2 : 0; border.color: Theme.cinemaAccent
                        }
                    }

                    DockIconButton {
                        visible: !root.liveStream && root.episodeCount > 1
                        enabled: root.hasNextEpisode
                        iconName: "next"; iconSize: 15; buttonSize: 30
                        Accessible.name: "下一集"; ToolTip.visible: hovered && enabled; ToolTip.text: "下一集"
                        onClicked: root.nextEpisodeRequested()
                    }

                    SeekStepButton {
                        visible: !root.liveStream; enabled: root.durationSec > 0 || root.demoMode; forward: false
                        ToolTip.visible: hovered && enabled; ToolTip.text: "-10s (←)"
                        onClicked: root.seekRelativeRequested(-10)
                    }

                    SeekStepButton {
                        visible: !root.liveStream; enabled: root.durationSec > 0 || root.demoMode; forward: true
                        ToolTip.visible: hovered && enabled; ToolTip.text: "+10s (→)"
                        onClicked: root.seekRelativeRequested(10)
                    }

                    Rectangle {
                        visible: floatingDock.width >= 600
                        Layout.leftMargin: 2; Layout.rightMargin: 2
                        implicitWidth: 1; implicitHeight: 18; color: "#24FFFFFF"
                    }

                    DockIconButton {
                        iconName: "vol"; iconSize: 15; buttonSize: 30
                        Accessible.name: root.player.muted ? "取消静音" : "静音"
                        ToolTip.visible: hovered; ToolTip.text: root.player.muted ? "取消静音 (M)" : "静音 (M)"
                        onClicked: root.muteRequested()
                        Rectangle {
                            anchors.centerIn: parent
                            visible: root.player.muted || root.player.volume <= 0
                            width: 17; height: 1.6; rotation: -45; color: Theme.err
                        }
                    }

                    CinemaRange {
                        visible: floatingDock.width >= 600
                        Layout.preferredWidth: 68; prismFill: false; from: 0; to: 100; stepSize: 1; timePreviewEnabled: false
                        value: root.player.muted ? 0 : root.player.volume
                        Accessible.name: "音量"
                        onMoved: root.volumeRequested(Math.round(value))
                    }

                    Text {
                        visible: floatingDock.width >= 600
                        Layout.minimumWidth: 32
                        text: root.volumePercent + "%"
                        color: "#B3F5F7FC"; font.pixelSize: 11; font.weight: Font.Medium; font.features: ({ "tnum": 1 })
                    }
                }

                RowLayout {
                    id: rightCluster
                    anchors { right: parent.right; verticalCenter: parent.verticalCenter }
                    spacing: 4

                    PlayerDockTextButton {
                        id: qualityTrigger
                        visible: root.hasMultipleQualities && root.qualityLabel.length > 0
                        label: root.qualityLabel; active: root.qualityMenuOpen
                        Accessible.name: "清晰度 " + root.qualityLabel; ToolTip.visible: hovered; ToolTip.text: "清晰度"
                        onClicked: {
                            var next = !root.qualityMenuOpen
                            root.closePopovers()
                            root.qualityMenuOpen = next
                            root.wakeRequested()
                        }
                    }

                    PlayerDockTextButton {
                        id: speedTrigger
                        label: root.formatSpeed(root.playbackSpeed)
                        active: root.speedMenuOpen || Math.abs(root.playbackSpeed - 1.0) > 0.01
                        tabular: true
                        Accessible.name: "倍速 " + label; ToolTip.visible: hovered; ToolTip.text: "播放倍速"
                        onClicked: {
                            var next = !root.speedMenuOpen
                            root.closePopovers()
                            root.speedMenuOpen = next
                            root.wakeRequested()
                        }
                    }

                    PlayerDockTextButton {
                        visible: !root.liveStream && root.episodeCount > 1
                        iconName: "list"
                        label: floatingDock.width >= 760
                            ? ("选集 " + (root.episodeIndex + 1) + "/" + root.episodeCount)
                            : ((root.episodeIndex + 1) + "/" + root.episodeCount)
                        tabular: true; active: root.panel === "episodes"
                        Accessible.name: "选集"; ToolTip.visible: hovered; ToolTip.text: "选集列表"
                        onClicked: { root.closePopovers(); root.panelRequested("episodes") }
                    }

                    PlayerDockTextButton {
                        visible: root.hasLines
                        iconName: "layers"
                        label: floatingDock.width >= 700 ? "线路" : ""
                        active: root.panel === "lines"
                        Accessible.name: "线路"; ToolTip.visible: hovered; ToolTip.text: "切换线路" + root.latencyLabel
                        onClicked: { root.closePopovers(); root.panelRequested("lines") }
                    }

                    PlayerDockTextButton {
                        iconName: "sliders"
                        label: floatingDock.width >= 820 ? "音画与字幕" : (floatingDock.width >= 680 ? "音画" : "")
                        active: root.panel === "cinema"
                        Accessible.name: "音画与字幕"; ToolTip.visible: hovered; ToolTip.text: "画面、音轨与字幕"
                        onClicked: { root.closePopovers(); root.panelRequested("cinema") }
                    }

                    DockIconButton {
                        iconName: root.isFullscreen ? "exitfull" : "full"
                        iconSize: 16; buttonSize: 34; active: root.isFullscreen
                        Accessible.name: root.isFullscreen ? "退出全屏" : "全屏"
                        ToolTip.visible: hovered; ToolTip.text: root.isFullscreen ? "退出全屏 (F)" : "全屏 (F)"
                        onClicked: { root.closePopovers(); root.fullscreenToggled() }
                    }
                }
            }

            PlayerDockPopovers {
                anchors.fill: parent
                backdropSource: root.backdropSource
                compactMode: root.compactMode
                speedMenuOpen: root.speedMenuOpen
                qualityMenuOpen: root.qualityMenuOpen
                hasMultipleQualities: root.hasMultipleQualities
                speedChoices: root.speedChoices
                playbackSpeed: root.playbackSpeed
                qualityOptions: root.qualityOptions
                currentQualityIndex: root.currentQualityIndex
                speedAnchorCenterX: dockContent.x + rightCluster.x + speedTrigger.x + speedTrigger.width / 2
                qualityAnchorCenterX: dockContent.x + rightCluster.x + qualityTrigger.x + qualityTrigger.width / 2
                onSpeedSelected: function(sp) { root.speedSelected(sp); root.speedMenuOpen = false }
                onQualitySelected: function(idx) { root.qualitySelected(idx); root.qualityMenuOpen = false }
            }
        }
    }

    PlayerCompactDock {
        anchors.fill: parent
        visible: root.compactMode
        player: root.player
        backdropSource: root.backdropSource
        ambientHue: root.ambientHue
        pipMode: root.pipMode
        liveStream: root.liveStream
        demoMode: root.demoMode
        isPlaying: root.isPlaying
        durationSec: root.durationSec
        positionSec: root.positionSec
        onPlayRequested: root.playRequested()
        onPipToggled: root.pipToggled()
    }

    component DockIconButton: Button {
        id: iconBtn
        property string iconName: ""
        property int iconSize: 15
        property int buttonSize: 32
        property bool active: false

        implicitWidth: buttonSize; implicitHeight: buttonSize; padding: 0; hoverEnabled: true
        opacity: enabled ? 1.0 : 0.35
        PressScale { enabled: iconBtn.enabled; pressed: iconBtn.down; hoverScale: 1.05; pressScale: 0.94 }
        HoverHandler { cursorShape: iconBtn.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

        contentItem: Item {
            IrisIcon {
                anchors.centerIn: parent
                name: iconBtn.iconName; size: iconBtn.iconSize
                color: iconBtn.active ? Theme.cinemaAccent : (iconBtn.hovered ? "#FFFFFF" : "#D9F5F7FC")
            }
        }
        background: Rectangle {
            radius: height / 2
            color: iconBtn.active
                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.16)
                : (iconBtn.hovered && iconBtn.enabled ? "#1FFFFFFF" : "transparent")
            border.width: iconBtn.visualFocus ? 1.5 : 0; border.color: Theme.cinemaAccent
        }
    }

    component SeekStepButton: Button {
        id: stepBtn
        property bool forward: false

        implicitWidth: 32; implicitHeight: 30; padding: 0; hoverEnabled: true
        opacity: enabled ? 1.0 : 0.35
        Accessible.name: forward ? "快进 10 秒" : "快退 10 秒"
        PressScale { enabled: stepBtn.enabled; pressed: stepBtn.down; hoverScale: 1.05; pressScale: 0.94 }
        HoverHandler { cursorShape: stepBtn.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

        contentItem: Item {
            implicitWidth: stepRow.implicitWidth; implicitHeight: stepRow.implicitHeight
            Row {
                id: stepRow
                anchors.centerIn: parent; spacing: 1
                IrisIcon { visible: !stepBtn.forward; anchors.verticalCenter: parent.verticalCenter; name: "chevL"; size: 11; color: stepBtn.hovered ? "#FFFFFF" : "#CCF5F7FC" }
                Text { anchors.verticalCenter: parent.verticalCenter; text: "10"; color: stepBtn.hovered ? "#FFFFFF" : "#CCF5F7FC"; font.pixelSize: 10; font.weight: Font.DemiBold; font.features: ({ "tnum": 1 }) }
                IrisIcon { visible: stepBtn.forward; anchors.verticalCenter: parent.verticalCenter; name: "chevR"; size: 11; color: stepBtn.hovered ? "#FFFFFF" : "#CCF5F7FC" }
            }
        }
        background: Rectangle {
            radius: height / 2
            color: stepBtn.hovered && stepBtn.enabled ? "#1FFFFFFF" : "transparent"
            border.width: stepBtn.visualFocus ? 1.5 : 0; border.color: Theme.cinemaAccent
        }
    }

    component TimecodeLabel: Text {
        font.pixelSize: 12; font.weight: Font.Medium; font.features: ({ "tnum": 1 })
        style: Text.Raised; styleColor: "#8C000000"
    }
}
