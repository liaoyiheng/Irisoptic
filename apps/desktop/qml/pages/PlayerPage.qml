pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Desktop
import Irisoptic.Player 1.0
import "../components/player/PlayerUtils.js" as PlayerUtils

Item {
    id: playerPage
    focus: true
    clip: true

    readonly property bool compactWindow: pipMode || width < 540
    readonly property int chromeInset: compactWindow ? 10 : 18
    property alias mpvVideo: mpvVideo
    readonly property string mpvVersion: mpvVideo.mpvVersion
    property bool pipMode: false
    property bool incognitoMode: false

    property string panel: ""
    property bool zenMode: false
    property bool shortcutHelpVisible: false
    property string aspectPreset: "fit"
    readonly property bool cinemaMode: aspectPreset === "cinema"
    property string pillar: ""
    property bool chromeVisible: true
    property string activeCastDevice: ""
    property bool demoMode: false
    property bool demoPlaying: true
    property var demoState: ({})

    readonly property bool isFullscreen: Window.window ? (Window.window.visibility === Window.FullScreen) : false
    readonly property bool hudVisible: !zenMode && (
        demoMode
        || chromeVisible
        || !mpvVideo.playing
        || session.isIdleOrReady
        || panel !== ""
        || shortcutHelpVisible
        || controlBar.hasOpenPopover
        || session.playerError !== ""
    )
    readonly property bool showHud: hudVisible

    signal backRequested()
    signal togglePipRequested()

    function playTarget(arg0, arg1, arg2, arg3, arg4, arg5) {
        demoMode = false
        shortcutHelpVisible = false
        session.playTargetWithCount(arguments.length, arg0, arg1, arg2, arg3, arg4, arg5)
    }
    function playMedia(arg0, arg1, arg2, arg3, arg4, arg5) {
        playTarget(arg0, arg1, arg2, arg3, arg4, arg5)
    }
    function stopPlayback() {
        demoMode = false
        shortcutHelpVisible = false
        session.stopAndClear()
    }
    function handleSmtcAction(action) { session.handleSmtcAction(action) }
    function saveWatchProgress() { session.saveWatchProgress() }
    function resetTransientState() { demoMode = false; shortcutHelpVisible = false; session.resetTransientState() }

    function loadCaptureDemo(panelName) {
        demoMode = true; demoPlaying = true; shortcutHelpVisible = false
        demoState = {
            positionSec: 862, durationSec: 2710, bufferedUntil: 1420,
            backdropUrl: "qrc:/icons/optic_bg_dark.webp",
            details: "2160P HDR10 · HEVC Main10 · 38.4 Mbps · 24 ms",
            probes: { 0: { status: "ok", latency_ms: 24 }, 1: { status: "ok", latency_ms: 46 }, 2: { status: "ok", latency_ms: 68 }, 3: { status: "ok", latency_ms: 192 } },
            subs: [{ id: 0, label: "关闭字幕", selected: false }, { id: 1, label: "简中特效", selected: true }, { id: 2, label: "双语字幕", selected: false }],
            audio: [{ id: 1, label: "国语 5.1", selected: true }, { id: 2, label: "原声 Atmos", selected: false }]
        }
        var eps = []
        for (var i = 1; i <= 12; ++i) { var n = String(i).padStart(2, "0"); eps.push({ name: n, key: n, url: "https://demo.irisoptic.local/ep" + i }) }
        session.activeMediaTitle = "漫长的季节"; session.activeEpisodeName = "第 8 集"
        session.activeMediaUrl = "https://demo.irisoptic.local/long-season-ep8.mkv"
        session.qualityOptions = [
            { quality: "original", label: "原画", url: "https://demo.irisoptic.local/long-season-ep8.mkv", format: "mkv", adaptive: false },
            { quality: "4k", label: "4K", url: "https://demo.irisoptic.local/long-season-ep8-4k.m3u8", format: "m3u8", adaptive: false },
            { quality: "1080", label: "1080P", url: "https://demo.irisoptic.local/long-season-ep8-1080.m3u8", format: "m3u8", adaptive: false }
        ]
        session.failedQualityUrls = ({})
        session.activeWatchMeta = { title: "漫长的季节", episodeName: "第 8 集", siteKey: "demo", itemId: "long-season" }
        session.playbackLines = [
            { name: "4K 原盘主线 · 夸克直连", spec: "2160P HDR10 · 38.4 Mbps", episodes: eps },
            { name: "高码备用线 · 阿里直连", spec: "2160P SDR · 24.6 Mbps", episodes: eps },
            { name: "标准高清直连", spec: "1080P · 11.2 Mbps", episodes: eps },
            { name: "海外 CDN 线路", spec: "1080P · 7.8 Mbps", episodes: eps }
        ]
        session.currentLineIndex = 0; session.currentEpisodeIndex = 7; session.startupLatency = 24
        session.danmakuEnabled = true; session.danmakuItems = [{ text: "4K HDR10 暗部细节通透得像原盘", time_ms: 860000, mode: "scroll" }]
        session.savedIntroSec = 90; session.savedOutroSec = 135; session.playerError = ""
        zenMode = false; chromeVisible = true; aspectPreset = "fit"; activeCastDevice = ""
        audioVideoPanel.activeTab = 0
        var nextPanel = panelName ? String(panelName) : ""
        if (nextPanel === "cast") {
            castPanelEmbedded.discovering = false; castPanelEmbedded.discoveryFinished = true
            castPanelEmbedded.devices = [
                { friendly_name: "客厅 · Android TV", location: "http://192.168.1.20:8060" },
                { friendly_name: "Pixel 9 Pro", location: "http://192.168.1.31:8060" },
                { friendly_name: "书房 · Windows", location: "http://192.168.1.45:8060" }
            ]
        }
        panel = nextPanel
    }

    function applyAspectPreset(preset) {
        var next = (preset === "cinema" || preset === "fill") ? preset : "fit"
        aspectPreset = next
        mpvVideo.aspectMode = next === "fill" ? "fill" : "auto"
    }

    function exitPlayer() {
        demoMode = false
        shortcutHelpVisible = false
        activeCastDevice = ""
        session.stopAndClear()
        var win = Window.window
        if (win && win.visibility === Window.FullScreen) win.showNormal()
        backRequested()
    }

    function toggleNativeHdr() {
        if (HdrPlayerController.hdrActive) {
            HdrPlayerController.closeNativeHdr()
        } else {
            mpvVideo.setPaused(true)
            var meta = session.activeWatchMeta
            if (!session.effectiveIncognito && !session.liveStream && meta && meta.siteKey && meta.itemId) {
                HdrPlayerController.setHistoryTarget(String(meta.siteKey), String(meta.itemId))
            } else {
                HdrPlayerController.setHistoryTarget("", "")
            }
            HdrPlayerController.openNativeHdrEx(session.activeMediaUrl, session.activeHeaders, mpvVideo.position)
        }
    }

    function toggleFullscreen() {
        var win = Window.window
        if (!win) return
        if (win.visibility === Window.FullScreen) {
            win.showNormal()
        } else {
            if (pipMode) togglePipRequested()
            win.showFullScreen()
        }
        wakeChrome()
    }

    function togglePlayWithFeedback() {
        if (demoMode) {
            demoPlaying = !demoPlaying
            overlayWidgets.showFeedback(demoPlaying ? "play" : "pause", demoPlaying ? "继续播放" : "已暂停", 0)
            return
        }
        if (session.isIdleOrReady || (!session.hasLoadedCurrentStream && mpvVideo.stateText === "Loading...")) return
        var willPause = mpvVideo.playing
        mpvVideo.togglePause()
        overlayWidgets.showFeedback(willPause ? "pause" : "play", willPause ? "已暂停" : "继续播放", 0)
        wakeChrome()
    }

    function wakeChrome() {
        if (zenMode) return
        chromeVisible = true
        if (mpvVideo.playing) hideChromeTimer.restart()
    }

    function seekWithFeedback(seconds) {
        if (!session.seekable) return
        mpvVideo.seekRelative(seconds)
        overlayWidgets.showFeedback(seconds < 0 ? "prev" : "next", seconds < 0 ? "−10 秒" : "+10 秒", seconds < 0 ? -1 : 1)
        wakeChrome()
    }

    function changeVolume(value) {
        mpvVideo.volume = Math.max(0, Math.min(100, value))
        if (mpvVideo.volume > 0) mpvVideo.muted = false
        showPillar("volume")
    }

    function changeVolumeWithFeedback(value) {
        changeVolume(value)
        var pct = mpvVideo.muted ? 0 : Math.round(mpvVideo.volume)
        overlayWidgets.showFeedback("vol", pct === 0 ? "已静音" : ("音量 " + pct + "%"), 0)
    }

    function toggleMute() {
        mpvVideo.muted = !mpvVideo.muted
        overlayWidgets.showFeedback("vol", mpvVideo.muted ? "已静音" : "恢复音量", 0)
        showPillar("volume")
    }

    function toggleDanmakuWithFeedback() {
        session.danmakuEnabled = !session.danmakuEnabled
        overlayWidgets.showFeedback("danmaku", session.danmakuEnabled ? "弹幕已开启" : "弹幕已关闭", 0)
        wakeChrome()
    }

    function showPillar(kind) {
        pillar = kind
        pillarTimer.restart()
        wakeChrome()
    }

    function handleStageTap() {
        forceActiveFocus()
        if (shortcutHelpVisible) { shortcutHelpVisible = false; wakeChrome() }
        else if (controlBar.hasOpenPopover) { controlBar.closePopovers(); wakeChrome() }
        else if (panel !== "") panel = ""
        else if (zenMode) zenMode = false
        else if (!session.isIdleOrReady) singleClickTimer.restart()
    }

    onPanelChanged: {
        if (panel !== "") {
            shortcutHelpVisible = false
            controlBar.closePopovers()
        } else {
            forceActiveFocus()
            wakeChrome()
        }
    }
    onZenModeChanged: if (!zenMode) wakeChrome()
    onCompactWindowChanged: if (compactWindow) { panel = ""; zenMode = false; shortcutHelpVisible = false }

    Keys.onPressed: function(event) {
        if (event.key === Qt.Key_Space) { togglePlayWithFeedback(); event.accepted = true }
        else if (event.key === Qt.Key_Left) { seekWithFeedback(-10); event.accepted = true }
        else if (event.key === Qt.Key_Right) { seekWithFeedback(10); event.accepted = true }
        else if (event.key === Qt.Key_Up) { changeVolumeWithFeedback(mpvVideo.volume + 8); event.accepted = true }
        else if (event.key === Qt.Key_Down) { changeVolumeWithFeedback(mpvVideo.volume - 8); event.accepted = true }
        else if (event.key === Qt.Key_M) { toggleMute(); event.accepted = true }
        else if (event.key === Qt.Key_D && !session.liveStream) { toggleDanmakuWithFeedback(); event.accepted = true }
        else if (event.key === Qt.Key_F || event.key === Qt.Key_F11) { toggleFullscreen(); event.accepted = true }
        else if (event.key === Qt.Key_Question || event.text === "?") {
            shortcutHelpVisible = !shortcutHelpVisible
            wakeChrome()
            event.accepted = true
        }
        else if (event.key === Qt.Key_Escape) {
            if (shortcutHelpVisible) shortcutHelpVisible = false
            else if (controlBar.hasOpenPopover) controlBar.closePopovers()
            else if (panel !== "") panel = ""
            else if (zenMode) zenMode = false
            else exitPlayer()
            event.accepted = true
        }
    }

    PlayerSessionLogic {
        id: session
        mpvVideo: mpvVideo
        lineDrawer: lineDrawer
        incognitoMode: playerPage.incognitoMode
        onFeedbackRequested: function(icon, label, direction) {
            overlayWidgets.showFeedback(icon, label, direction)
        }
        onWakeChromeRequested: playerPage.wakeChrome()
        onForceChromeVisibleRequested: playerPage.chromeVisible = true
        onPanelCloseRequested: playerPage.panel = ""
        onTransientUiResetRequested: {
            singleClickTimer.stop()
            playerPage.panel = ""
            playerPage.zenMode = false
            playerPage.shortcutHelpVisible = false
            playerPage.pillar = ""
        }
        onHideChromeTimerRestartRequested: hideChromeTimer.restart()
    }

    Timer {
        id: hideChromeTimer
        interval: 3500
        onTriggered: {
            if (mpvVideo.playing
                && !playerPage.demoMode
                && session.playerError.length === 0
                && !header.hovered
                && !bottomBarHover.hovered
                && !drawerHover.hovered
                && !playerPage.shortcutHelpVisible
                && !controlBar.hasOpenPopover
                && playerPage.panel === "") {
                playerPage.chromeVisible = false
            }
        }
    }
    Timer { id: singleClickTimer; property var styleHints: Qt.styleHints; interval: styleHints.mouseDoubleClickInterval; onTriggered: playerPage.togglePlayWithFeedback() }
    Timer { id: pillarTimer; interval: 1300; onTriggered: playerPage.pillar = "" }

    FileDialog {
        id: localVideoDialog
        title: "选择本地视频文件"
        nameFilters: ["视频文件 (*.mp4 *.mkv *.mov *.avi *.webm *.ts *.flv *.m3u8)", "所有文件 (*)"]
        onAccepted: {
            var path = selectedFile.toString()
            playerPage.playTarget(PlayerUtils.extractTitleFromPath(path), path, "", "", "本地文件", null)
        }
    }

    // Pure-black Cinema Canvas
    Rectangle {
        anchors.fill: parent
        color: "#000000"

        Item {
            id: stageBackdrop
            anchors.fill: parent

            MpvVideoItem {
                id: mpvVideo
                objectName: "mpvVideo"
                anchors.fill: parent
                visible: !playerPage.demoMode

                onPlaybackError: function(detail) { session.handlePlaybackError(detail) }
                onPositionChanged: session.handlePositionChanged()
                onPlayingChanged: session.handlePlayingChanged(playing, position)
                onStateTextChanged: session.handleStateTextChanged(stateText)
                onDurationChanged: session.handleDurationChanged(duration)
            }

            Image {
                anchors.fill: parent
                visible: playerPage.demoMode && Boolean(playerPage.demoState.backdropUrl)
                source: String(playerPage.demoState.backdropUrl || "")
                fillMode: Image.PreserveAspectCrop
                asynchronous: false
            }

            PlayerStageEffects {
                anchors.fill: parent
                cinema: playerPage.cinemaMode && !playerPage.compactWindow
                hudVisible: playerPage.hudVisible
                ambientHue: session.activeMediaUrl ? session.ambientHue : "transparent"
            }
        }

        PlayerStageInput {
            anchors.fill: parent
            visible: !playerPage.compactWindow
            showCursor: playerPage.hudVisible || playerPage.zenMode || !mpvVideo.playing
            brightness: mpvVideo.brightness
            volume: mpvVideo.volume
            onWakeRequested: playerPage.wakeChrome()
            onSingleTap: playerPage.handleStageTap()
            onDoubleTap: function(seconds) {
                singleClickTimer.stop()
                if (playerPage.panel === "" && !playerPage.zenMode && !playerPage.shortcutHelpVisible) {
                    playerPage.seekWithFeedback(seconds)
                }
            }
            onDoubleTapFullscreen: {
                singleClickTimer.stop()
                if (playerPage.panel === "" && !playerPage.zenMode && !playerPage.shortcutHelpVisible) {
                    playerPage.toggleFullscreen()
                }
            }
            onBrightnessRequested: function(value) { mpvVideo.brightness = value; playerPage.showPillar("brightness") }
            onVolumeRequested: function(value) { playerPage.changeVolume(value) }
            onWheelVolumeDelta: function(delta) { playerPage.changeVolumeWithFeedback(mpvVideo.volume + delta) }
        }

        PlayerOverlayWidgets {
            id: overlayWidgets
            anchors.fill: parent
            mpvVideo: mpvVideo
            backdropSource: stageBackdrop
            compactWindow: playerPage.compactWindow
            pipMode: playerPage.pipMode
            isFullscreen: playerPage.isFullscreen
            zenMode: playerPage.zenMode
            showHud: playerPage.hudVisible
            panel: playerPage.panel
            pillar: playerPage.pillar
            liveStream: session.liveStream
            danmakuEnabled: session.danmakuEnabled
            danmakuItems: session.danmakuItems
            isPlaying: playerPage.demoMode ? playerPage.demoPlaying : mpvVideo.playing
            pausedCaption: "已暂停 · 空格或点击继续播放"
            isBuffering: !playerPage.demoMode && session.isBuffering
            isIdleOrReady: !playerPage.demoMode && session.isIdleOrReady && !session.pendingLineResolve && !session.pendingSniffResolve
            activeMediaTitle: session.activeMediaTitle
            activeMediaUrl: session.activeMediaUrl
            playerError: session.playerError
            hasLines: session.hasLines
            switchToastText: session.switchToastText
            showSkipIntroPill: session.showSkipIntroPill
            showNextEpisodePill: session.showNextEpisodePill
            nextEpisodeLabel: session.nextEpisodeLabel
            effectiveSkipIntroSec: session.effectiveSkipIntroSec
            controlBarHeight: controlBar.implicitHeight - 20
            onWakeRequested: playerPage.wakeChrome()
            onStageTapRequested: playerPage.handleStageTap()
            onPipExitRequested: { singleClickTimer.stop(); if (playerPage.pipMode) playerPage.togglePipRequested() }
            onOpenLocalFileRequested: localVideoDialog.open()
            onClearErrorRequested: session.playerError = ""
            onSwitchLineRequested: { playerPage.zenMode = false; playerPage.panel = "lines" }
            onRetryPlaybackRequested: session.retryCurrentTarget()
            onExitRequested: playerPage.exitPlayer()
            onPlayNextEpisodeRequested: session.playNextEpisode()
            onSkipIntroRequested: session.skipIntroNow()
            onExitZenRequested: playerPage.zenMode = false
            onResumeRequested: playerPage.togglePlayWithFeedback()
        }

        // Top Full-Width Cinema Bar
        SheetTransition {
            id: topHudContainer
            anchors {
                top: parent.top
                left: parent.left
                right: parent.right
            }
            height: header.implicitHeight
            z: 6
            shown: playerPage.hudVisible
            enterOffset: -14
            enterScale: 1
            durationMs: (Theme.durMediumMs + Theme.durFastMs) / 2

            PlayerHeader {
                id: header
                anchors.fill: parent
                compact: playerPage.compactWindow
                pipMode: playerPage.pipMode
                backdropSource: stageBackdrop
                title: session.activeMediaTitle || "未选择媒体"
                episode: session.liveStream ? "正在播出" : session.activeEpisodeName
                liveStream: session.liveStream
                incognitoMode: session.effectiveIncognito
                details: playerPage.demoMode ? String(playerPage.demoState.details || "") : session.headerDetails
                hasDanmaku: session.danmakuCount > 0 && !session.liveStream
                danmakuEnabled: session.danmakuEnabled
                canCast: session.activeMediaUrl.length > 0
                castPanelOpen: playerPage.panel === "cast"
                shortcutsOpen: playerPage.shortcutHelpVisible
                activeCastDevice: playerPage.activeCastDevice
                onHoveredChanged: if (!hovered) playerPage.wakeChrome()
                onDanmakuRequested: playerPage.toggleDanmakuWithFeedback()
                onBackRequested: playerPage.exitPlayer()
                onCastRequested: playerPage.panel = playerPage.panel === "cast" ? "" : "cast"
                onDisconnectCastRequested: {
                    castPanelEmbedded.disconnect()
                    overlayWidgets.showFeedback("cast", "已断开投屏，恢复本机播放", 0)
                }
                onShortcutsRequested: {
                    playerPage.shortcutHelpVisible = !playerPage.shortcutHelpVisible
                    playerPage.wakeChrome()
                }
                onLocalRequested: localVideoDialog.open()
                onZenRequested: { playerPage.panel = ""; playerPage.zenMode = true }
                onPipRequested: playerPage.togglePipRequested()
                onFullscreenRequested: playerPage.toggleFullscreen()
                onWindowMoveRequested: {
                    var win = playerPage.Window.window
                    if (win && !playerPage.isFullscreen) win.startSystemMove()
                }
            }
        }

        // Bottom Full-Width Cinema Dock (Row 1 Timeline + Row 2 3-part transport)
        SheetTransition {
            id: bottomDockContainer
            anchors {
                left: parent.left
                right: parent.right
                bottom: parent.bottom
            }
            height: controlBar.implicitHeight
            z: controlBar.hasOpenPopover ? 9 : 7
            shown: playerPage.hudVisible
            enterOffset: 20
            enterScale: 1

            PlayerControlBar {
                id: controlBar
                anchors.fill: parent
                player: mpvVideo
                demoMode: playerPage.demoMode
                demoPlaying: playerPage.demoPlaying
                demoPositionSec: Number(playerPage.demoState.positionSec || 0)
                demoDurationSec: Number(playerPage.demoState.durationSec || 0)
                demoBufferedUntil: playerPage.demoMode ? Number(playerPage.demoState.bufferedUntil || -1) : -1
                pipMode: playerPage.pipMode
                compactMode: playerPage.compactWindow
                isFullscreen: playerPage.isFullscreen
                backdropSource: stageBackdrop
                ambientHue: session.ambientHue
                posterSource: session.activeWatchMeta?.posterUrl || ""
                hasLines: session.hasLines
                liveStream: session.liveStream
                qualityLabel: session.currentQualityLabel
                qualityOptions: session.visibleQualityOptions
                currentQualityIndex: session.currentQualityIndex
                hasMultipleQualities: session.visibleQualityOptions.length > 1
                episodeCount: lineDrawer.episodes.length
                episodeIndex: session.currentEpisodeIndex
                hasPrevEpisode: session.hasPrevEpisode
                hasNextEpisode: session.hasNextEpisode
                skipIntroSec: session.effectiveSkipIntroSec
                skipOutroSec: session.savedOutroSec
                latencyLabel: session.latencyLabel
                panel: playerPage.panel
                nativeHdrSupported: HdrPlayerController.hdrModeSupported && (session.activeMediaUrl !== "" || nativeHdrActive)
                nativeHdrActive: HdrPlayerController.hdrActive
                HoverHandler { id: bottomBarHover; onHoveredChanged: if (!hovered) playerPage.wakeChrome() }
                onPlayRequested: playerPage.togglePlayWithFeedback()
                onPrevEpisodeRequested: { session.playPrevEpisode(); playerPage.wakeChrome() }
                onNextEpisodeRequested: { session.playNextEpisode(); playerPage.wakeChrome() }
                onSeekRelativeRequested: function(seconds) { playerPage.seekWithFeedback(seconds) }
                onVolumeRequested: function(value) { playerPage.changeVolume(value) }
                onMuteRequested: playerPage.toggleMute()
                onSpeedSelected: function(sp) {
                    mpvVideo.speed = sp
                    overlayWidgets.showFeedback("sliders", "倍速 " + controlBar.formatSpeed(sp), 0)
                    playerPage.wakeChrome()
                }
                onQualitySelected: function(idx) {
                    session.selectQualityByIndex(idx)
                    playerPage.wakeChrome()
                }
                onPanelRequested: function(name) { playerPage.panel = playerPage.panel === name ? "" : name }
                onPipToggled: playerPage.togglePipRequested()
                onFullscreenToggled: playerPage.toggleFullscreen()
                onNativeHdrRequested: playerPage.toggleNativeHdr()
                onWakeRequested: playerPage.wakeChrome()
            }
        }

        // Right-side 360px Frosted Slide-Out Drawer (between Top HUD and Bottom Dock)
        Item {
            id: rightDrawerHost
            readonly property bool shown: !playerPage.compactWindow && !playerPage.zenMode && playerPage.panel !== ""
            property string displayedPanel: ""
            property real progress: shown ? 1 : 0

            anchors {
                top: topHudContainer.bottom
                bottom: bottomDockContainer.top
                right: parent.right
                rightMargin: 18
                topMargin: 8
                bottomMargin: 14
            }
            width: Math.min(360, Math.max(260, parent.width - 36))
            z: 8
            visible: shown || progress > 0
            enabled: shown
            opacity: progress
            transform: Translate { x: 28 * (1 - rightDrawerHost.progress) }

            Component.onCompleted: if (playerPage.panel !== "") displayedPanel = playerPage.panel
            Connections {
                target: playerPage
                function onPanelChanged() {
                    if (playerPage.panel !== "") rightDrawerHost.displayedPanel = playerPage.panel
                }
            }

            Behavior on progress {
                NumberAnimation {
                    duration: Motion.reduced ? 0 : Theme.durSheetMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }

            HoverHandler { id: drawerHover; onHoveredChanged: if (!hovered) playerPage.wakeChrome() }

            GlassSurface {
                anchors.fill: parent
                variant: "playerDock"
                radius: Theme.radiusLg
                backdropSource: stageBackdrop
            }

            Item {
                anchors.fill: parent
                anchors.margins: 16

                PlayerLineDrawer {
                    id: lineDrawer
                    anchors.fill: parent
                    fixedExpandedWidth: rightDrawerHost.width - 32
                    visible: rightDrawerHost.displayedPanel === "lines" || rightDrawerHost.displayedPanel === "episodes"
                    showEpisodes: rightDrawerHost.displayedPanel === "episodes"
                    lines: session.playbackLines
                    currentLineIndex: session.currentLineIndex
                    currentEpisodeIndex: session.currentEpisodeIndex
                    resolving: session.pendingLineResolve || session.pendingSniffResolve
                    title: session.activeMediaTitle
                    lineLabel: session.currentLineName
                    latencyLabel: session.latencyLabel
                    probes: playerPage.demoMode ? (playerPage.demoState.probes || ({})) : session.lineProbes
                    probing: session.probePrefix !== ""
                    autoSelectFastest: session.autoSelectFastest
                    probeMessage: session.probeMessage
                    onProbeRequested: session.probeCurrentEpisode()
                    onAutoSelectFastestToggled: function(enabled) { session.autoSelectFastest = enabled }
                    onLineSelected: function(lineIdx) {
                        var epIdx = lineDrawer.findEpisodeIndex(session.playbackLines[lineIdx], session.activeEpisodeName, session.currentEpisodeIndex)
                        if (epIdx >= 0) session.requestLineEpisodeSwitch(lineIdx, epIdx, false, "")
                    }
                    onEpisodeSelected: function(lineIdx, epIdx) { session.requestLineEpisodeSwitch(lineIdx, epIdx, false, "") }
                    onCloseRequested: playerPage.panel = ""
                }

                PlayerMenuPopup {
                    id: audioVideoPanel
                    anchors.fill: parent
                    fixedExpandedWidth: rightDrawerHost.width - 32
                    visible: rightDrawerHost.displayedPanel === "cinema"
                    player: mpvVideo
                    aspectPreset: playerPage.aspectPreset
                    canMarkSkip: playerPage.demoMode || (!session.liveStream && Boolean(session.activeWatchMeta && session.activeWatchMeta.siteKey && session.activeWatchMeta.itemId))
                    savedIntroSec: session.savedIntroSec
                    savedOutroSec: session.savedOutroSec
                    hwdecEnabled: session.hwdecEnabled
                    adaptiveSingleStream: session.isAdaptiveSingleStream
                    nativeHdrSupported: controlBar.nativeHdrSupported
                    nativeHdrActive: controlBar.nativeHdrActive
                    demoMode: playerPage.demoMode
                    demoSubtitles: playerPage.demoState.subs || []
                    demoAudioTracks: playerPage.demoState.audio || []
                    onAspectPresetSelected: function(preset) { playerPage.applyAspectPreset(preset) }
                    onMarkIntroRequested: session.markCurrentAsIntro()
                    onMarkOutroRequested: session.markCurrentAsOutro()
                    onClearSkipMarksRequested: session.clearSkipMarks()
                    onHwdecToggled: function(enabled) { session.setHwdecEnabled(enabled) }
                    onNativeHdrRequested: playerPage.toggleNativeHdr()
                    onCloseRequested: playerPage.panel = ""
                }

                PlayerCastPanel {
                    id: castPanelEmbedded
                    anchors.fill: parent
                    visible: rightDrawerHost.displayedPanel === "cast"
                    mediaUrl: session.activeMediaUrl
                    mediaTitle: session.activeMediaTitle
                    activeDeviceName: playerPage.activeCastDevice
                    onCastConnected: function(deviceName) {
                        playerPage.activeCastDevice = deviceName
                        playerPage.panel = ""
                        overlayWidgets.showFeedback("cast", "已推送至 " + deviceName, 0)
                    }
                    onCastDisconnected: playerPage.activeCastDevice = ""
                    onCloseRequested: playerPage.panel = ""
                }
            }
        }

        // Keyboard Shortcut Cheat Sheet Overlay
        PopoverTransition {
            id: shortcutOverlay
            shown: playerPage.shortcutHelpVisible && !playerPage.compactWindow && !playerPage.zenMode
            anchors.centerIn: parent
            width: Math.min(380, parent.width - 48)
            height: shortcutCol.implicitHeight + 32
            z: 12

            GlassSurface {
                anchors.fill: parent
                variant: "playerDock"
                radius: Theme.radiusLg
                backdropSource: stageBackdrop
            }

            ColumnLayout {
                id: shortcutCol
                anchors.fill: parent
                anchors.margins: 16
                spacing: 12

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Text {
                        Layout.fillWidth: true
                        text: "键盘快捷键"
                        color: "#F5F7FC"
                        font.pixelSize: 15
                        font.bold: true
                    }
                    Button {
                        id: scCloseBtn
                        implicitWidth: 28
                        implicitHeight: 28
                        padding: 0
                        hoverEnabled: true
                        Accessible.name: "关闭快捷键速查"
                        onClicked: playerPage.shortcutHelpVisible = false
                        HoverHandler { cursorShape: Qt.PointingHandCursor }
                        contentItem: Item {
                            IrisIcon {
                                anchors.centerIn: parent
                                name: "x"
                                size: 14
                                color: scCloseBtn.hovered ? "#FFFFFF" : "#B3F5F7FC"
                            }
                        }
                        background: Rectangle {
                            radius: height / 2
                            color: scCloseBtn.hovered ? "#24FFFFFF" : "#12FFFFFF"
                        }
                    }
                }

                Rectangle { Layout.fillWidth: true; implicitHeight: 1; color: "#17FFFFFF" }

                Repeater {
                    model: [
                        { key: "Space", desc: "播放 / 暂停" },
                        { key: "← / →", desc: "快退 / 快进 10 秒" },
                        { key: "↑ / ↓ / 滚轮", desc: "调节音量" },
                        { key: "F / 双击", desc: "进入或退出全屏" },
                        { key: "M", desc: "静音切换" },
                        { key: "D", desc: "弹幕开关" },
                        { key: "Esc", desc: "关闭面板 / 退出播放" }
                    ]

                    RowLayout {
                        id: scRow
                        required property var modelData
                        Layout.fillWidth: true
                        spacing: 12

                        Rectangle {
                            Layout.preferredWidth: 108
                            implicitHeight: 26
                            radius: 6
                            color: "#14FFFFFF"
                            border.width: 1
                            border.color: "#29FFFFFF"

                            Text {
                                anchors.centerIn: parent
                                text: scRow.modelData.key
                                color: Theme.cinemaAccent
                                font.pixelSize: 12
                                font.weight: Font.DemiBold
                                font.features: ({ "tnum": 1 })
                            }
                        }

                        Text {
                            Layout.fillWidth: true
                            text: scRow.modelData.desc
                            color: "#E6F5F7FC"
                            font.pixelSize: 13
                        }
                    }
                }
            }
        }
    }
}
