import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Player 1.0

Item {
    id: playerPage
    focus: true

    property alias mpvVideo: mpvVideo
    property bool pipMode: false
    property bool danmakuEnabled: true
    property var danmakuItems: []
    property string activeMediaTitle: ""
    property string activeEpisodeName: ""
    property string activeMediaUrl: ""
    property string activeUserAgent: ""
    property string activeReferer: ""
    property var activeHeaders: []
    property var activeWatchMeta: null
    property var playbackLines: []
    property int currentLineIndex: 0
    property int currentEpisodeIndex: 0
    property bool hasLoadedCurrentStream: false
    property int autoSwitchAttempts: 0
    property var triedLineIndices: ({})
    property bool pendingLineResolve: false
    property bool pendingAutoResolve: false
    property var pendingTargetMeta: null
    property string lastFailureDetail: ""
    property string switchToastText: ""
    property bool lineDrawerOpen: false
    property string playerError: ""
    property bool chromeVisible: true
    property string centerFeedbackIcon: "play"

    readonly property string mpvVersion: mpvVideo.mpvVersion
    readonly property bool isFullscreen: Window.window ? (Window.window.visibility === Window.FullScreen) : false
    readonly property bool isIdleOrReady: mpvVideo.stateText === "Idle" || mpvVideo.stateText === "Ready"
    readonly property bool hasLines: playbackLines && playbackLines.length > 0
    readonly property int danmakuCount: danmakuItems ? danmakuItems.length : 0
    readonly property string currentLineName: (hasLines && currentLineIndex >= 0 && currentLineIndex < playbackLines.length)
        ? String(playbackLines[currentLineIndex].name || playbackLines[currentLineIndex].key || ("线路 " + (currentLineIndex + 1)))
        : ""
    readonly property bool isBuffering: (!isIdleOrReady || pendingLineResolve)
        && playerError.length === 0
        && (activeMediaUrl.length > 0 || pendingLineResolve)
        && (pendingLineResolve || mpvVideo.bufferingPercent < 100
            || mpvVideo.stateText === "Loading" || mpvVideo.stateText === "Loading..." || mpvVideo.stateText === "Buffering")

    signal backRequested()
    signal togglePipRequested()

    function extractTitleFromPath(pathStr) {
        if (!pathStr) return "Irisoptic Media"
        var cleaned = String(pathStr).replace(/\\/g, "/")
        var parts = cleaned.split("/")
        var last = parts.length > 0 ? parts[parts.length - 1] : cleaned
        return last.length > 0 ? last : cleaned
    }

    function saveWatchProgress() {
        var meta = playerPage.activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId) return
        var posMs = Math.max(0, Math.round(Number(mpvVideo.position || 0) * 1000))
        var durMs = Math.max(0, Math.round(Number(mpvVideo.duration || 0) * 1000))
        if (posMs <= 0 && durMs <= 0) return
        CoreBridge.saveWatchHistory({
            configId: String(meta.configId || "desktop-active-config"),
            siteKey: String(meta.siteKey || ""),
            itemId: String(meta.itemId || ""),
            title: String(meta.title || playerPage.activeMediaTitle || "未命名影片"),
            posterUrl: String(meta.posterUrl || ""),
            lineKey: String(meta.lineKey || ""),
            episodeKey: String(meta.episodeKey || ""),
            episodeName: String(meta.episodeName || playerPage.activeEpisodeName || ""),
            position_ms: posMs,
            duration_ms: durMs
        })
    }

    function buildFullHeaders(rawHeaders, ua, ref) {
        var out = [], seen = {}
        if (rawHeaders && rawHeaders.length > 0) {
            for (var i = 0; i < rawHeaders.length; ++i) {
                var item = rawHeaders[i] || {}
                var hn = String(item.name || item.key || "").trim()
                var hv = String(item.value || "").trim()
                if (hn.length > 0 && hv.length > 0 && !seen[hn.toLowerCase()]) {
                    seen[hn.toLowerCase()] = true
                    out.push({ name: hn, value: hv })
                }
            }
        }
        var uaStr = String(ua || "").trim()
        if (uaStr.length > 0 && !seen["user-agent"]) out.push({ name: "User-Agent", value: uaStr })
        var refStr = String(ref || "").trim()
        if (refStr.length > 0 && !seen["referer"]) out.push({ name: "Referer", value: refStr })
        return out
    }

    function requestLineEpisodeSwitch(lineIdx, epIdx, isAuto, prevLineLabel) {
        var meta = activeWatchMeta
        if (!meta || !meta.siteKey || !meta.itemId || !playbackLines || lineIdx < 0 || lineIdx >= playbackLines.length) return
        var ln = playbackLines[lineIdx]
        var eps = (ln && ln.episodes) ? ln.episodes : []
        if (epIdx < 0 || epIdx >= eps.length) return
        var ep = eps[epIdx]
        var nextLineName = String(ln.name || ln.key || ("线路 " + (lineIdx + 1)))
        var nextEpName = String(ep.name || ep.key || ("第 " + (epIdx + 1) + " 集"))
        var nextLineKey = String(ln.key || ln.name || "default")
        var nextEpKey = String(ep.key || ep.name || ("ep-" + (epIdx + 1)))
        if (!isAuto && Number(mpvVideo.position || 0) > 0) saveWatchProgress()

        var nextTried = isAuto ? Object.assign({}, triedLineIndices) : {}
        nextTried[String(lineIdx)] = true
        triedLineIndices = nextTried
        autoSwitchAttempts = isAuto ? (autoSwitchAttempts + 1) : 0
        pendingAutoResolve = isAuto
        pendingLineResolve = true
        pendingTargetMeta = { lineIndex: lineIdx, episodeIndex: epIdx, lineKey: nextLineKey, epKey: nextEpKey, epName: nextEpName, lineName: nextLineName }
        hasLoadedCurrentStream = false
        playerError = ""
        if (!isAuto) lineDrawerOpen = false
        switchToastTimer.stop()
        switchToastText = isAuto
            ? ("线路「" + prevLineLabel + "」不可用，正在自动切换至「" + nextLineName + "」...")
            : ("正在切换至「" + nextLineName + " · " + nextEpName + "」...")
        CoreBridge.resolveEpisodeAsync(String(meta.siteKey), String(meta.itemId), nextLineKey, nextEpKey, nextEpName, String(ep.token || ""))
    }

    function resetTransientState() {
        pendingLineResolve = false
        pendingAutoResolve = false
        pendingTargetMeta = null
        lineDrawerOpen = false
        switchToastText = ""
        danmakuItems = []
        switchToastTimer.stop()
    }

    function playTarget(title, url, userAgent, referer, episodeName, watchMeta) {
        if (playerPage.activeWatchMeta !== null && Number(mpvVideo.position || 0) > 0) playerPage.saveWatchProgress()
        resetTransientState()
        playerError = ""
        lastFailureDetail = ""
        activeMediaTitle = title && String(title).length > 0 ? String(title) : extractTitleFromPath(url)
        activeEpisodeName = episodeName ? String(episodeName) : ""
        activeMediaUrl = url ? String(url) : ""
        activeUserAgent = userAgent ? String(userAgent) : ""
        activeReferer = referer ? String(referer) : ""
        activeWatchMeta = watchMeta || null
        playbackLines = (watchMeta && watchMeta.lines) ? watchMeta.lines : []
        currentLineIndex = (watchMeta && watchMeta.lineIndex !== undefined) ? Number(watchMeta.lineIndex) : 0
        currentEpisodeIndex = (watchMeta && watchMeta.episodeIndex !== undefined) ? Number(watchMeta.episodeIndex) : 0
        hasLoadedCurrentStream = false
        autoSwitchAttempts = 0
        var initTried = {}
        if (playbackLines.length > 0) initTried[String(currentLineIndex)] = true
        triedLineIndices = initTried
        activeHeaders = buildFullHeaders(watchMeta ? watchMeta.headers : null, activeUserAgent, activeReferer)
        chromeVisible = true
        hideChromeTimer.restart()

        if (activeMediaUrl.length > 0) {
            mpvVideo.loadMediaWithHeaders(activeMediaUrl, activeHeaders)
            CoreBridge.updateSmtcMetadata(activeMediaTitle, "Irisoptic Desktop", mpvVideo.duration)
            CoreBridge.setSmtcPlayback(true, 0)
            if (title && String(title).trim().length > 0) CoreBridge.fetchDanmakuAsync(String(title).trim(), activeEpisodeName, "", "")
        } else {
            playerError = "当前条目无直连流地址，可点击「打开本地文件」测试 libmpv 播放。"
        }
    }

    function exitPlayer() {
        saveWatchProgress()
        resetTransientState()
        var win = Window.window
        if (win && win.visibility === Window.FullScreen) win.showNormal()
        mpvVideo.stop()
        activeMediaUrl = ""
        activeWatchMeta = null
        backRequested()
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
        if (isIdleOrReady) return
        var willPause = mpvVideo.playing
        mpvVideo.togglePause()
        centerFeedbackIcon = willPause ? "pause" : "play"
        centerOverlay.showFeedback(centerFeedbackIcon)
        wakeChrome()
    }

    function handleSmtcAction(action) {
        if (action === CoreBridge.SmtcPlay) mpvVideo.setPaused(false)
        else if (action === CoreBridge.SmtcPause) mpvVideo.setPaused(true)
        else if (action === CoreBridge.SmtcToggle) mpvVideo.togglePause()
        else if (action === CoreBridge.SmtcStop) mpvVideo.stop()
    }

    function wakeChrome() {
        chromeVisible = true
        if (mpvVideo.playing) hideChromeTimer.restart()
    }

    function handleLineResolveResult(ok, outcome, error) {
        if (!pendingLineResolve) return
        var wasAuto = pendingAutoResolve
        var target = pendingTargetMeta || {}
        pendingLineResolve = false
        pendingAutoResolve = false
        pendingTargetMeta = null

        var kind = ok && outcome ? String(outcome.kind || "") : ""
        if (ok && kind === "direct") {
            var pr = outcome.play_request || {}
            var playUrl = String(pr.url || outcome.url || "")
            var rawHeaders = pr.headers || outcome.headers || []
            var ua = "", ref = ""
            for (var i = 0; i < rawHeaders.length; ++i) {
                var hn = String(rawHeaders[i].name || "").toLowerCase()
                if (hn === "user-agent") ua = String(rawHeaders[i].value || "")
                else if (hn === "referer") ref = String(rawHeaders[i].value || "")
            }
            if (playUrl.length > 0) {
                var fullHeaders = buildFullHeaders(rawHeaders, ua, ref)
                var prevEpName = activeEpisodeName
                currentLineIndex = Number(target.lineIndex || 0)
                currentEpisodeIndex = Number(target.episodeIndex || 0)
                activeEpisodeName = String(target.epName || "")
                if (prevEpName !== activeEpisodeName && activeMediaTitle.length > 0) {
                    danmakuItems = []
                    CoreBridge.fetchDanmakuAsync(activeMediaTitle, activeEpisodeName, "", "")
                }
                activeMediaUrl = playUrl
                activeUserAgent = ua
                activeReferer = ref
                activeHeaders = fullHeaders
                if (activeWatchMeta) {
                    var nextMeta = Object.assign({}, activeWatchMeta, {
                        lineKey: String(target.lineKey || ""),
                        episodeKey: String(target.epKey || ""),
                        episodeName: activeEpisodeName,
                        headers: fullHeaders,
                        lineIndex: currentLineIndex,
                        episodeIndex: currentEpisodeIndex
                    })
                    activeWatchMeta = nextMeta
                }
                switchToastText = wasAuto ? ("已自动切换至「" + currentLineName + "」") : ""
                if (wasAuto) switchToastTimer.restart()
                mpvVideo.loadMediaWithHeaders(playUrl, fullHeaders)
                return
            }
        }
        var failReason = !ok
            ? ("线路解析失败：" + (error || "未知错误"))
            : (kind === "needs_parser" ? "线路需网页解析，暂不支持直连"
                : (kind === "direct" ? "线路未返回有效播放地址" : ("暂不支持播放：" + String(outcome.reason || "未知协议"))))
        if (wasAuto && autoSwitchAttempts < 3) {
            var next = lineDrawer.findNextUntriedLine(triedLineIndices, activeEpisodeName)
            if (next !== null) {
                requestLineEpisodeSwitch(next.lineIndex, next.episodeIndex, true, String(target.lineName || "当前线路"))
                return
            }
        }
        switchToastText = ""
        playerError = (wasAuto && lastFailureDetail.length > 0)
            ? (lastFailureDetail + "（自动换线失败：" + failReason + "）")
            : failReason
        chromeVisible = true
    }

    Keys.onPressed: function(event) {
        if (event.key === Qt.Key_Space) { togglePlayWithFeedback(); event.accepted = true }
        else if (event.key === Qt.Key_Left) { mpvVideo.seekRelative(-10); wakeChrome(); event.accepted = true }
        else if (event.key === Qt.Key_Right) { mpvVideo.seekRelative(10); wakeChrome(); event.accepted = true }
        else if (event.key === Qt.Key_Up) { mpvVideo.volume = Math.min(100, mpvVideo.volume + 5); if (mpvVideo.muted) mpvVideo.muted = false; wakeChrome(); event.accepted = true }
        else if (event.key === Qt.Key_Down) { mpvVideo.volume = Math.max(0, mpvVideo.volume - 5); wakeChrome(); event.accepted = true }
        else if (event.key === Qt.Key_M) { mpvVideo.muted = !mpvVideo.muted; wakeChrome(); event.accepted = true }
        else if (event.key === Qt.Key_F || event.key === Qt.Key_F11) { toggleFullscreen(); event.accepted = true }
        else if (event.key === Qt.Key_Escape) {
            if (lineDrawerOpen) lineDrawerOpen = false
            else exitPlayer()
            event.accepted = true
        }
    }

    Timer {
        id: hideChromeTimer
        interval: 3500; repeat: false
        onTriggered: {
            if (mpvVideo.playing && playerPage.playerError.length === 0
                && !topOverlayBar.hovered && !bottomBarHover.hovered
                && !playerMenuPopup.visible && !playerPage.lineDrawerOpen) {
                playerPage.chromeVisible = false
            }
        }
    }
    Timer { id: switchToastTimer; interval: 3500; repeat: false; onTriggered: playerPage.switchToastText = "" }
    Timer { id: singleClickTimer; interval: 210; repeat: false; onTriggered: playerPage.togglePlayWithFeedback() }
    Timer { id: watchProgressTimer; interval: 5000; running: mpvVideo.playing && playerPage.activeWatchMeta !== null; repeat: true; onTriggered: playerPage.saveWatchProgress() }

    FileDialog {
        id: localVideoDialog
        title: "选择本地视频文件"
        nameFilters: ["视频文件 (*.mp4 *.mkv *.mov *.avi *.webm *.ts *.flv *.m3u8)", "所有文件 (*)"]
        onAccepted: {
            var path = selectedFile.toString()
            playerPage.playTarget(playerPage.extractTitleFromPath(path), path, "", "", "本地文件", null)
        }
    }

    PlayerMenuPopup { id: playerMenuPopup; player: mpvVideo }

    Connections {
        target: HdrPlayerController
        function onHdrError(detail) { playerPage.playerError = detail; playerPage.chromeVisible = true }
    }
    Connections {
        target: CoreBridge
        function onEpisodeResolved(ok, outcome, error) { playerPage.handleLineResolveResult(ok, outcome, error) }
        function onDanmakuLoaded(ok, items, error) {
            if (playerPage.activeMediaUrl.length > 0) playerPage.danmakuItems = (ok && items) ? items : []
        }
    }

    // Pure-black Cinema Canvas
    Rectangle {
        anchors.fill: parent
        color: "#000000"

        MpvVideoItem {
            id: mpvVideo
            objectName: "mpvVideo"
            anchors.fill: parent

            onPlaybackError: function(detail) {
                playerPage.lastFailureDetail = detail
                if (!playerPage.hasLoadedCurrentStream && !playerPage.pendingLineResolve
                    && playerPage.autoSwitchAttempts < 3 && playerPage.playbackLines.length > 1
                    && playerPage.activeWatchMeta && playerPage.activeWatchMeta.siteKey && playerPage.activeWatchMeta.itemId) {
                    var next = lineDrawer.findNextUntriedLine(playerPage.triedLineIndices, playerPage.activeEpisodeName)
                    if (next !== null) {
                        var prevLabel = playerPage.currentLineName || ("线路 " + (playerPage.currentLineIndex + 1))
                        playerPage.requestLineEpisodeSwitch(next.lineIndex, next.episodeIndex, true, prevLabel)
                        return
                    }
                }
                playerPage.switchToastText = ""
                playerPage.playerError = detail
                playerPage.chromeVisible = true
            }
            onPlayingChanged: {
                CoreBridge.setSmtcPlayback(playing, position)
                if (playing) {
                    playerPage.hasLoadedCurrentStream = true
                    playerPage.autoSwitchAttempts = 0
                    if (playerPage.switchToastText.length > 0) switchToastTimer.restart()
                    hideChromeTimer.restart()
                } else {
                    playerPage.chromeVisible = true
                    playerPage.saveWatchProgress()
                }
            }
            onStateTextChanged: {
                if (stateText === "Playing") {
                    playerPage.hasLoadedCurrentStream = true
                    playerPage.autoSwitchAttempts = 0
                    if (playerPage.switchToastText.length > 0) switchToastTimer.restart()
                }
            }
            onDurationChanged: {
                if (playerPage.activeMediaTitle.length > 0) {
                    CoreBridge.updateSmtcMetadata(playerPage.activeMediaTitle, "Irisoptic Desktop", duration)
                }
            }
        }

        // Video interaction surface: move wakes HUD, single-click toggles play/pause, double-click toggles fullscreen
        MouseArea {
            anchors.fill: parent
            hoverEnabled: true; acceptedButtons: Qt.LeftButton
            cursorShape: (playerPage.chromeVisible || !mpvVideo.playing) ? Qt.ArrowCursor : Qt.BlankCursor
            onPositionChanged: playerPage.wakeChrome()
            onClicked: {
                playerPage.forceActiveFocus()
                playerPage.wakeChrome()
                if (!playerPage.isIdleOrReady) singleClickTimer.restart()
            }
            onDoubleClicked: { singleClickTimer.stop(); playerPage.toggleFullscreen() }
        }

        PlayerDanmakuOverlay {
            anchors.fill: parent; z: 2
            items: playerPage.danmakuItems
            positionSec: mpvVideo.position
            playing: mpvVideo.playing
            enabled: playerPage.danmakuEnabled
        }

        PlayerCenterOverlay {
            id: centerOverlay
            anchors.fill: parent
            z: playerPage.playerError.length > 0 ? 10 : 4
            isBuffering: playerPage.isBuffering
            bufferingPercent: mpvVideo.bufferingPercent
            isIdleOrReady: playerPage.isIdleOrReady && !playerPage.pendingLineResolve
            activeMediaTitle: playerPage.activeMediaTitle
            activeMediaUrl: playerPage.activeMediaUrl
            playerError: playerPage.playerError
            feedbackIcon: playerPage.centerFeedbackIcon
            hasLines: playerPage.hasLines
            switchToastText: playerPage.switchToastText
            onOpenLocalFileRequested: localVideoDialog.open()
            onClearErrorRequested: playerPage.playerError = ""
            onSwitchLineRequested: playerPage.lineDrawerOpen = true
            onRetryPlaybackRequested: playerPage.playTarget(
                playerPage.activeMediaTitle, playerPage.activeMediaUrl,
                playerPage.activeUserAgent, playerPage.activeReferer,
                playerPage.activeEpisodeName, playerPage.activeWatchMeta
            )
            onExitRequested: playerPage.exitPlayer()
        }

        PlayerTopOverlay {
            id: topOverlayBar
            anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right; z: 5
            pipMode: playerPage.pipMode; isFullscreen: playerPage.isFullscreen
            shown: playerPage.chromeVisible || !mpvVideo.playing || playerPage.playerError.length > 0
            activeMediaTitle: playerPage.activeMediaTitle
            activeEpisodeName: playerPage.activeEpisodeName
            activeLineName: playerPage.currentLineName
            stateText: mpvVideo.stateText
            onExitRequested: playerPage.exitPlayer()
            onOpenLocalFileRequested: localVideoDialog.open()
            onTogglePipRequested: playerPage.togglePipRequested()
            onToggleFullscreenRequested: playerPage.toggleFullscreen()
            onLineDrawerRequested: if (playerPage.hasLines) playerPage.lineDrawerOpen = !playerPage.lineDrawerOpen
        }

        Item {
            id: bottomOverlayBar
            anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; z: 5
            implicitHeight: controlBar.implicitHeight + (playerPage.pipMode ? 22 : 42)
            opacity: (playerPage.chromeVisible || !mpvVideo.playing || playerMenuPopup.visible || playerPage.lineDrawerOpen || playerPage.playerError.length > 0) ? 1.0 : 0.0
            visible: opacity > 0.01
            Behavior on opacity { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }

            Rectangle {
                anchors.fill: parent
                gradient: Gradient {
                    GradientStop { position: 0.0; color: "#00000000" }
                    GradientStop { position: 0.42; color: "#99000000" }
                    GradientStop { position: 1.0; color: "#E6000000" }
                }
            }

            HoverHandler { id: bottomBarHover }

            PlayerControlBar {
                id: controlBar
                anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
                anchors.leftMargin: playerPage.pipMode ? 12 : 24
                anchors.rightMargin: playerPage.pipMode ? 12 : 24
                anchors.bottomMargin: playerPage.pipMode ? 10 : 18
                player: mpvVideo; pipMode: playerPage.pipMode; isFullscreen: playerPage.isFullscreen
                danmakuEnabled: playerPage.danmakuEnabled
                activeMediaUrl: playerPage.activeMediaUrl; activeUserAgent: playerPage.activeUserAgent; activeReferer: playerPage.activeReferer
                hasLines: playerPage.hasLines; lineDrawerOpen: playerPage.lineDrawerOpen
                onOpenLocalFileRequested: localVideoDialog.open()
                onPipToggled: playerPage.togglePipRequested()
                onFullscreenToggled: playerPage.toggleFullscreen()
                onDanmakuToggled: playerPage.danmakuEnabled = !playerPage.danmakuEnabled
                onLineDrawerRequested: playerPage.lineDrawerOpen = !playerPage.lineDrawerOpen
                onMenuRequested: function(anchorItem) {
                    var pt = anchorItem.mapToItem(playerPage, 0, -playerMenuPopup.height - 12)
                    playerMenuPopup.x = Math.max(12, Math.min(playerPage.width - playerMenuPopup.width - 12, pt.x - playerMenuPopup.width + anchorItem.width))
                    playerMenuPopup.y = Math.max(12, pt.y)
                    playerMenuPopup.open()
                }
            }
        }

        PlayerLineDrawer {
            id: lineDrawer
            anchors.fill: parent; z: 20
            opened: playerPage.lineDrawerOpen && !playerPage.pipMode
            lines: playerPage.playbackLines
            currentLineIndex: playerPage.currentLineIndex
            currentEpisodeIndex: playerPage.currentEpisodeIndex
            resolving: playerPage.pendingLineResolve
            onLineSelected: function(lineIdx) {
                var epIdx = lineDrawer.findEpisodeIndex(playerPage.playbackLines[lineIdx], playerPage.activeEpisodeName, playerPage.currentEpisodeIndex)
                if (epIdx >= 0) playerPage.requestLineEpisodeSwitch(lineIdx, epIdx, false, "")
            }
            onEpisodeSelected: function(lineIdx, epIdx) { playerPage.requestLineEpisodeSwitch(lineIdx, epIdx, false, "") }
            onCloseRequested: { playerPage.lineDrawerOpen = false; playerPage.forceActiveFocus() }
        }
    }
}
