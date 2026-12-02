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

    // Ultra-light bottom readability feather (transparent -> #52000000) so video stays full-bleed
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: "transparent" }
            GradientStop { position: 0.45; color: "#1A000000" }
            GradientStop { position: 1.0; color: "#52000000" }
        }
    }

    // Normal Desktop Mode: Floating Timeline above Floating Frosted-Glass Cinema Dock
    Item {
        anchors.fill: parent
        visible: !root.compactMode

        // Independent floating timeline with split left/right tabular timecodes (always visible)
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

        // Centered Floating Frosted-Glass Cinema Capsule Dock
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
                anchors {
                    fill: parent
                    leftMargin: 10
                    rightMargin: 10
                }

                // Left cluster: Prev Ep | Play/Pause | Next Ep | -10s / +10s | Volume
                RowLayout {
                    id: leftCluster
                    anchors {
                        left: parent.left
                        verticalCenter: parent.verticalCenter
                    }
                    spacing: 4

                    DockIconButton {
                        visible: !root.liveStream && root.episodeCount > 1
                        enabled: root.hasPrevEpisode
                        iconName: "prev"
                        iconSize: 15
                        buttonSize: 30
                        Accessible.name: "上一集"
                        ToolTip.visible: hovered && enabled
                        ToolTip.text: "上一集"
                        onClicked: root.prevEpisodeRequested()
                    }

                    // Prominent circular primary Play / Pause button (36x36)
                    Button {
                        id: playPauseBtn
                        implicitWidth: 36
                        implicitHeight: 36
                        padding: 0
                        hoverEnabled: true
                        Accessible.name: root.isPlaying ? "暂停" : "播放"
                        ToolTip.visible: hovered
                        ToolTip.text: root.isPlaying ? "暂停 (Space)" : "播放 (Space)"
                        onClicked: root.playRequested()
                        PressScale { pressed: playPauseBtn.down; hoverScale: 1.05; pressScale: 0.95 }
                        HoverHandler { cursorShape: Qt.PointingHandCursor }

                        contentItem: Item {
                            IrisIcon {
                                anchors.centerIn: parent
                                anchors.horizontalCenterOffset: root.isPlaying ? 0 : 1
                                name: root.isPlaying ? "pause" : "play"
                                size: 15
                                color: "#090A0E"
                            }
                        }
                        background: Rectangle {
                            radius: height / 2
                            color: playPauseBtn.hovered ? "#FFFFFF" : "#F0F4F8"
                            border.width: playPauseBtn.visualFocus ? 2 : 0
                            border.color: Theme.cinemaAccent
                        }
                    }

                    DockIconButton {
                        visible: !root.liveStream && root.episodeCount > 1
                        enabled: root.hasNextEpisode
                        iconName: "next"
                        iconSize: 15
                        buttonSize: 30
                        Accessible.name: "下一集"
                        ToolTip.visible: hovered && enabled
                        ToolTip.text: "下一集"
                        onClicked: root.nextEpisodeRequested()
                    }

                    SeekStepButton {
                        visible: !root.liveStream
                        enabled: root.durationSec > 0 || root.demoMode
                        forward: false
                        ToolTip.visible: hovered && enabled
                        ToolTip.text: "-10s (←)"
                        onClicked: root.seekRelativeRequested(-10)
                    }

                    SeekStepButton {
                        visible: !root.liveStream
                        enabled: root.durationSec > 0 || root.demoMode
                        forward: true
                        ToolTip.visible: hovered && enabled
                        ToolTip.text: "+10s (→)"
                        onClicked: root.seekRelativeRequested(10)
                    }

                    Rectangle {
                        visible: floatingDock.width >= 600
                        Layout.leftMargin: 2
                        Layout.rightMargin: 2
                        implicitWidth: 1
                        implicitHeight: 18
                        color: "#24FFFFFF"
                    }

                    // Mute + inline volume slider + live %
                    DockIconButton {
                        iconName: "vol"
                        iconSize: 15
                        buttonSize: 30
                        Accessible.name: root.player.muted ? "取消静音" : "静音"
                        ToolTip.visible: hovered
                        ToolTip.text: root.player.muted ? "取消静音 (M)" : "静音 (M)"
                        onClicked: root.muteRequested()
                        Rectangle {
                            anchors.centerIn: parent
                            visible: root.player.muted || root.player.volume <= 0
                            width: 17
                            height: 1.6
                            rotation: -45
                            color: Theme.err
                        }
                    }

                    CinemaRange {
                        visible: floatingDock.width >= 600
                        Layout.preferredWidth: 68
                        prismFill: false
                        from: 0
                        to: 100
                        stepSize: 1
                        timePreviewEnabled: false
                        value: root.player.muted ? 0 : root.player.volume
                        Accessible.name: "音量"
                        onMoved: root.volumeRequested(Math.round(value))
                    }

                    Text {
                        visible: floatingDock.width >= 600
                        Layout.minimumWidth: 32
                        text: root.volumePercent + "%"
                        color: "#B3F5F7FC"
                        font.pixelSize: 11
                        font.weight: Font.Medium
                        font.features: ({ "tnum": 1 })
                    }
                }

                // Right cluster: Quality | Speed | Episodes | Lines | Audio/Sub/Video | Fullscreen
                RowLayout {
                    id: rightCluster
                    anchors {
                        right: parent.right
                        verticalCenter: parent.verticalCenter
                    }
                    spacing: 4

                    DockTextButton {
                        id: qualityTrigger
                        visible: root.hasMultipleQualities && root.qualityLabel.length > 0
                        label: root.qualityLabel
                        active: root.qualityMenuOpen
                        Accessible.name: "清晰度 " + root.qualityLabel
                        ToolTip.visible: hovered
                        ToolTip.text: "清晰度"
                        onClicked: {
                            var next = !root.qualityMenuOpen
                            root.closePopovers()
                            root.qualityMenuOpen = next
                            root.wakeRequested()
                        }
                    }

                    DockTextButton {
                        id: speedTrigger
                        label: root.formatSpeed(root.playbackSpeed)
                        active: root.speedMenuOpen || Math.abs(root.playbackSpeed - 1.0) > 0.01
                        tabular: true
                        Accessible.name: "倍速 " + label
                        ToolTip.visible: hovered
                        ToolTip.text: "播放倍速"
                        onClicked: {
                            var next = !root.speedMenuOpen
                            root.closePopovers()
                            root.speedMenuOpen = next
                            root.wakeRequested()
                        }
                    }

                    DockTextButton {
                        visible: !root.liveStream && root.episodeCount > 1
                        iconName: "list"
                        label: floatingDock.width >= 760
                            ? ("选集 " + (root.episodeIndex + 1) + "/" + root.episodeCount)
                            : ((root.episodeIndex + 1) + "/" + root.episodeCount)
                        tabular: true
                        active: root.panel === "episodes"
                        Accessible.name: "选集"
                        ToolTip.visible: hovered
                        ToolTip.text: "选集列表"
                        onClicked: {
                            root.closePopovers()
                            root.panelRequested("episodes")
                        }
                    }

                    DockTextButton {
                        visible: root.hasLines
                        iconName: "layers"
                        label: floatingDock.width >= 700 ? "线路" : ""
                        active: root.panel === "lines"
                        Accessible.name: "线路"
                        ToolTip.visible: hovered
                        ToolTip.text: "切换线路" + root.latencyLabel
                        onClicked: {
                            root.closePopovers()
                            root.panelRequested("lines")
                        }
                    }

                    DockTextButton {
                        iconName: "sliders"
                        label: floatingDock.width >= 820 ? "音画与字幕" : (floatingDock.width >= 680 ? "音画" : "")
                        active: root.panel === "cinema"
                        Accessible.name: "音画与字幕"
                        ToolTip.visible: hovered
                        ToolTip.text: "画面、音轨与字幕"
                        onClicked: {
                            root.closePopovers()
                            root.panelRequested("cinema")
                        }
                    }

                    DockIconButton {
                        iconName: root.isFullscreen ? "exitfull" : "full"
                        iconSize: 16
                        buttonSize: 34
                        active: root.isFullscreen
                        Accessible.name: root.isFullscreen ? "退出全屏" : "全屏"
                        ToolTip.visible: hovered
                        ToolTip.text: root.isFullscreen ? "退出全屏 (F)" : "全屏 (F)"
                        onClicked: {
                            root.closePopovers()
                            root.fullscreenToggled()
                        }
                    }
                }
            }

            // Lightweight upward-floating Speed Popover
            PopoverTransition {
                id: speedPopover
                shown: root.speedMenuOpen && !root.compactMode
                width: 96
                height: speedCol.implicitHeight + 12
                x: Math.max(8, Math.min(floatingDock.width - width - 8, dockContent.x + rightCluster.x + speedTrigger.x + (speedTrigger.width - width) / 2))
                y: -height - 10
                z: 20

                GlassSurface {
                    anchors.fill: parent
                    variant: "playerDock"
                    radius: Theme.radiusMd
                    backdropSource: root.backdropSource

                    Column {
                        id: speedCol
                        anchors.centerIn: parent
                        width: parent.width - 10
                        spacing: 2

                        Repeater {
                            model: root.speedChoices
                            Button {
                                id: spBtn
                                required property real modelData
                                readonly property bool isCurrent: Math.abs(root.playbackSpeed - modelData) < 0.01
                                width: speedCol.width
                                height: 30
                                padding: 0
                                hoverEnabled: true
                                onClicked: {
                                    root.speedSelected(spBtn.modelData)
                                    root.speedMenuOpen = false
                                }
                                HoverHandler { cursorShape: Qt.PointingHandCursor }

                                contentItem: RowLayout {
                                    anchors.fill: parent
                                    anchors.leftMargin: 10
                                    anchors.rightMargin: 10
                                    Text {
                                        Layout.fillWidth: true
                                        text: root.formatSpeed(spBtn.modelData)
                                        color: spBtn.isCurrent ? Theme.cinemaAccent : (spBtn.hovered ? "#FFFFFF" : "#D9F5F7FC")
                                        font.pixelSize: 12
                                        font.weight: spBtn.isCurrent ? Font.DemiBold : Font.Medium
                                        font.features: ({ "tnum": 1 })
                                    }
                                    IrisIcon {
                                        visible: spBtn.isCurrent
                                        name: "check"
                                        size: 12
                                        color: Theme.cinemaAccent
                                    }
                                }
                                background: Rectangle {
                                    radius: 7
                                    color: spBtn.isCurrent
                                        ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.16)
                                        : (spBtn.hovered ? "#1AFFFFFF" : "transparent")
                                }
                            }
                        }
                    }
                }
            }

            // Lightweight upward-floating Quality Popover
            PopoverTransition {
                id: qualityPopover
                shown: root.qualityMenuOpen && !root.compactMode && root.hasMultipleQualities
                width: 148
                height: qualCol.implicitHeight + 12
                x: Math.max(8, Math.min(floatingDock.width - width - 8, dockContent.x + rightCluster.x + qualityTrigger.x + (qualityTrigger.width - width) / 2))
                y: -height - 10
                z: 20

                GlassSurface {
                    anchors.fill: parent
                    variant: "playerDock"
                    radius: Theme.radiusMd
                    backdropSource: root.backdropSource

                    Column {
                        id: qualCol
                        anchors.centerIn: parent
                        width: parent.width - 10
                        spacing: 2

                        Repeater {
                            model: root.qualityOptions
                            Button {
                                id: qBtn
                                required property int index
                                required property var modelData
                                readonly property bool isCurrent: index === root.currentQualityIndex
                                readonly property string labelText: String((modelData && (modelData.label || modelData.quality)) ? (modelData.label || modelData.quality) : "默认")
                                readonly property string rawFmt: String((modelData && modelData.format) ? modelData.format : "").trim().toUpperCase()
                                readonly property string fmtBadge: rawFmt === "M3U8" ? "HLS" : rawFmt

                                width: qualCol.width
                                height: 32
                                padding: 0
                                hoverEnabled: true
                                onClicked: {
                                    root.qualitySelected(qBtn.index)
                                    root.qualityMenuOpen = false
                                }
                                HoverHandler { cursorShape: Qt.PointingHandCursor }

                                contentItem: RowLayout {
                                    anchors.fill: parent
                                    anchors.leftMargin: 10
                                    anchors.rightMargin: 10
                                    spacing: 6
                                    Text {
                                        Layout.fillWidth: true
                                        text: qBtn.labelText
                                        color: qBtn.isCurrent ? Theme.cinemaAccent : (qBtn.hovered ? "#FFFFFF" : "#D9F5F7FC")
                                        font.pixelSize: 12
                                        font.weight: qBtn.isCurrent ? Font.DemiBold : Font.Medium
                                        elide: Text.ElideRight
                                    }
                                    Text {
                                        visible: qBtn.fmtBadge.length > 0
                                        text: qBtn.fmtBadge
                                        color: "#80F5F7FC"
                                        font.pixelSize: 10
                                        font.weight: Font.Medium
                                    }
                                    IrisIcon {
                                        visible: qBtn.isCurrent
                                        name: "check"
                                        size: 12
                                        color: Theme.cinemaAccent
                                    }
                                }
                                background: Rectangle {
                                    radius: 7
                                    color: qBtn.isCurrent
                                        ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.16)
                                        : (qBtn.hovered ? "#1AFFFFFF" : "transparent")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // PiP / Compact Mode: minimal progress track + floating glass pill + return to main window
    Item {
        anchors.fill: parent
        visible: root.compactMode

        PlayerTimeline {
            id: compactTimeline
            anchors {
                left: parent.left
                right: parent.right
                bottom: compactDock.top
                leftMargin: 14
                rightMargin: 14
                bottomMargin: 6
            }
            from: 0
            to: root.durationSec > 0 ? root.durationSec : 1
            isLive: root.liveStream
            enabled: !root.liveStream && root.durationSec > 0
            opacity: root.liveStream ? 0.4 : (root.durationSec > 0 ? 1.0 : 0.55)
            ambientHue: root.ambientHue
            backdropSource: root.backdropSource
            onPressedChanged: if (!pressed && !root.demoMode && root.durationSec > 0 && value !== root.player.position) root.player.seekTo(value)
            onMoved: if (!pressed && !root.demoMode && root.durationSec > 0) root.player.seekTo(value)
            Binding on value {
                when: root.visible && !compactTimeline.pressed
                delayed: true
                value: root.durationSec > 0 ? root.positionSec : 0
                restoreMode: Binding.RestoreNone
            }
        }

        Item {
            id: compactDock
            anchors {
                left: parent.left
                right: parent.right
                bottom: parent.bottom
                leftMargin: 10
                rightMargin: 10
                bottomMargin: 10
            }
            height: 40

            GlassSurface {
                anchors.fill: parent
                variant: "playerDock"
                backdropSource: root.backdropSource
                radius: height / 2
            }

            RowLayout {
                id: compactRow
                anchors {
                    fill: parent
                    leftMargin: 6
                    rightMargin: 6
                }
                spacing: 8

            Button {
                id: compactPlayBtn
                implicitWidth: 32
                implicitHeight: 32
                padding: 0
                hoverEnabled: true
                Accessible.name: root.isPlaying ? "暂停" : "播放"
                onClicked: root.playRequested()
                PressScale { pressed: compactPlayBtn.down; hoverScale: 1.05; pressScale: 0.95 }
                contentItem: Item {
                    IrisIcon {
                        anchors.centerIn: parent
                        anchors.horizontalCenterOffset: root.isPlaying ? 0 : 1
                        name: root.isPlaying ? "pause" : "play"
                        size: 14
                        color: "#090A0E"
                    }
                }
                background: Rectangle {
                    radius: height / 2
                    color: compactPlayBtn.hovered ? "#FFFFFF" : "#EBFFFFFF"
                }
            }

            Text {
                Layout.fillWidth: true
                color: root.liveStream ? Theme.cinemaAccent : "#D9F5F7FC"
                font.pixelSize: 11
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
                elide: Text.ElideRight
                Binding on text {
                    when: root.visible
                    value: root.liveStream
                        ? "LIVE"
                        : (root.durationSec > 0
                            ? (root.formatClock(compactTimeline.pressed ? compactTimeline.value : root.positionSec)
                                + " / " + root.formatClock(root.durationSec))
                            : "--:-- / --:--")
                    restoreMode: Binding.RestoreNone
                }
            }

                DockTextButton {
                    iconName: "pip"
                    label: root.width >= 340 ? "返回主窗" : ""
                    active: root.pipMode
                    Accessible.name: "返回主窗"
                    onClicked: root.pipToggled()
                }
            }
        }
    }

    component DockIconButton: Button {
        id: iconBtn
        property string iconName: ""
        property int iconSize: 15
        property int buttonSize: 32
        property bool active: false

        implicitWidth: buttonSize
        implicitHeight: buttonSize
        padding: 0
        hoverEnabled: true
        opacity: enabled ? 1.0 : 0.35
        PressScale { enabled: iconBtn.enabled; pressed: iconBtn.down; hoverScale: 1.05; pressScale: 0.94 }
        HoverHandler { cursorShape: iconBtn.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

        contentItem: Item {
            IrisIcon {
                anchors.centerIn: parent
                name: iconBtn.iconName
                size: iconBtn.iconSize
                color: iconBtn.active ? Theme.cinemaAccent : (iconBtn.hovered ? "#FFFFFF" : "#D9F5F7FC")
            }
        }
        background: Rectangle {
            radius: height / 2
            color: iconBtn.active
                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.16)
                : (iconBtn.hovered && iconBtn.enabled ? "#1FFFFFFF" : "transparent")
            border.width: iconBtn.visualFocus ? 1.5 : 0
            border.color: Theme.cinemaAccent
        }
    }

    component SeekStepButton: Button {
        id: stepBtn
        property bool forward: false

        implicitWidth: 32
        implicitHeight: 30
        padding: 0
        hoverEnabled: true
        opacity: enabled ? 1.0 : 0.35
        Accessible.name: forward ? "快进 10 秒" : "快退 10 秒"
        PressScale { enabled: stepBtn.enabled; pressed: stepBtn.down; hoverScale: 1.05; pressScale: 0.94 }
        HoverHandler { cursorShape: stepBtn.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

        contentItem: Item {
            implicitWidth: stepRow.implicitWidth
            implicitHeight: stepRow.implicitHeight

            Row {
                id: stepRow
                anchors.centerIn: parent
                spacing: 1
                IrisIcon {
                    visible: !stepBtn.forward
                    anchors.verticalCenter: parent.verticalCenter
                    name: "chevL"
                    size: 11
                    color: stepBtn.hovered ? "#FFFFFF" : "#CCF5F7FC"
                }
                Text {
                    anchors.verticalCenter: parent.verticalCenter
                    text: "10"
                    color: stepBtn.hovered ? "#FFFFFF" : "#CCF5F7FC"
                    font.pixelSize: 10
                    font.weight: Font.DemiBold
                    font.features: ({ "tnum": 1 })
                }
                IrisIcon {
                    visible: stepBtn.forward
                    anchors.verticalCenter: parent.verticalCenter
                    name: "chevR"
                    size: 11
                    color: stepBtn.hovered ? "#FFFFFF" : "#CCF5F7FC"
                }
            }
        }
        background: Rectangle {
            radius: height / 2
            color: stepBtn.hovered && stepBtn.enabled ? "#1FFFFFFF" : "transparent"
            border.width: stepBtn.visualFocus ? 1.5 : 0
            border.color: Theme.cinemaAccent
        }
    }

    component DockTextButton: Button {
        id: txtBtn
        property string iconName: ""
        property string label: ""
        property bool active: false
        property bool tabular: false

        readonly property color ink: active ? Theme.cinemaAccent : (hovered ? "#FFFFFF" : "#D9F5F7FC")

        padding: 0
        leftPadding: label.length > 0 ? 10 : 0
        rightPadding: label.length > 0 ? 10 : 0
        implicitHeight: 30
        implicitWidth: label.length > 0 ? (rowContent.implicitWidth + leftPadding + rightPadding) : 32
        hoverEnabled: true
        PressScale { pressed: txtBtn.down; hoverScale: 1.03; pressScale: 0.96 }
        HoverHandler { cursorShape: Qt.PointingHandCursor }

        contentItem: Item {
            implicitWidth: rowContent.implicitWidth
            implicitHeight: rowContent.implicitHeight

            Row {
                id: rowContent
                anchors.centerIn: parent
                spacing: 5
                IrisIcon {
                    visible: txtBtn.iconName.length > 0
                    anchors.verticalCenter: parent.verticalCenter
                    name: txtBtn.iconName
                    size: 13
                    color: txtBtn.ink
                }
                Text {
                    visible: txtBtn.label.length > 0
                    anchors.verticalCenter: parent.verticalCenter
                    text: txtBtn.label
                    color: txtBtn.ink
                    font.pixelSize: 12
                    font.weight: txtBtn.active ? Font.DemiBold : Font.Medium
                    font.features: txtBtn.tabular ? ({ "tnum": 1 }) : ({})
                }
            }
        }
        background: Rectangle {
            radius: height / 2
            color: txtBtn.active
                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.18)
                : (txtBtn.hovered ? "#1FFFFFFF" : "transparent")
            border.width: txtBtn.visualFocus || txtBtn.active ? 1 : 0
            border.color: txtBtn.visualFocus
                ? Theme.cinemaAccent
                : Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.5)
        }
    }

    component TimecodeLabel: Text {
        font.pixelSize: 12
        font.weight: Font.Medium
        font.features: ({ "tnum": 1 })
        style: Text.Raised
        styleColor: "#8C000000"
    }
}
