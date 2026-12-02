pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Desktop
import "PlayerUtils.js" as PlayerUtils

Item {
    id: root

    property var mpvVideo: null
    property Item backdropSource: null
    property bool compactWindow: false
    property bool pipMode: false
    property bool isFullscreen: false
    property bool zenMode: false
    property bool showHud: true
    property string panel: ""
    property string pillar: ""
    property bool liveStream: false
    property bool danmakuEnabled: true
    property var danmakuItems: []
    property bool isPlaying: true
    property string pausedCaption: "已暂停 · 点击继续播放"
    property bool isBuffering: false
    property bool isIdleOrReady: true
    property string activeMediaTitle: ""
    property string activeMediaUrl: ""
    property string playerError: ""
    property bool hasLines: false
    property string switchToastText: ""
    property bool showSkipIntroPill: false
    property bool showNextEpisodePill: false
    property string nextEpisodeLabel: ""
    property double effectiveSkipIntroSec: 0
    property real controlBarHeight: 0

    signal wakeRequested()
    signal stageTapRequested()
    signal pipExitRequested()
    signal openLocalFileRequested()
    signal clearErrorRequested()
    signal switchLineRequested()
    signal retryPlaybackRequested()
    signal exitRequested()
    signal playNextEpisodeRequested()
    signal skipIntroRequested()
    signal exitZenRequested()
    signal resumeRequested()

    function showFeedback(icon, label, direction) {
        centerOverlay.showFeedback(icon, label, direction)
    }

    // Compact / PiP stage drag-anywhere to move window while preserving tap & double-tap
    MouseArea {
        anchors.fill: parent
        visible: root.compactWindow
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton
        property real pressX: 0
        property real pressY: 0
        property bool draggingWindow: false
        onPressed: function(mouse) {
            pressX = mouse.x
            pressY = mouse.y
            draggingWindow = false
            root.wakeRequested()
        }
        onPositionChanged: function(mouse) {
            root.wakeRequested()
            if (pressed && !draggingWindow && (Math.abs(mouse.x - pressX) > 6 || Math.abs(mouse.y - pressY) > 6)) {
                draggingWindow = true
                var win = root.Window.window
                if (win && !root.isFullscreen) win.startSystemMove()
            }
        }
        onClicked: if (!draggingWindow) root.stageTapRequested()
        onDoubleClicked: {
            if (root.pipMode) root.pipExitRequested()
        }
    }

    PlayerEdgePillar {
        z: 3
        anchors.left: parent.left
        anchors.leftMargin: 32
        anchors.verticalCenter: parent.verticalCenter
        leftEdge: true
        shown: !root.zenMode && !root.compactWindow && root.pillar === "brightness"
        value: root.mpvVideo ? Math.round((root.mpvVideo.brightness + 100) / 2) : 50
        backdropSource: root.backdropSource
    }

    PlayerEdgePillar {
        z: 3
        anchors.right: parent.right
        anchors.rightMargin: 32
        anchors.verticalCenter: parent.verticalCenter
        shown: !root.zenMode && !root.compactWindow && root.pillar === "volume"
        value: root.mpvVideo ? (root.mpvVideo.muted ? 0 : Math.round(root.mpvVideo.volume)) : 0
        backdropSource: root.backdropSource
    }

    PlayerDanmakuOverlay {
        anchors.fill: parent
        z: 2
        items: root.danmakuItems
        positionSec: root.mpvVideo ? root.mpvVideo.position : 0
        playing: root.mpvVideo ? root.mpvVideo.playing : false
        playbackSpeed: root.mpvVideo ? root.mpvVideo.speed : 1.0
        enabled: root.danmakuEnabled && !root.liveStream && !root.compactWindow
    }

    PlayerCenterOverlay {
        id: centerOverlay
        anchors.fill: parent
        z: root.playerError.length > 0 ? 10 : 4
        isPlaying: root.isPlaying
        compact: root.compactWindow
        suppressPauseBadge: root.zenMode || root.panel.length > 0 || root.compactWindow
        pausedCaption: root.pausedCaption
        isBuffering: root.isBuffering
        bufferingPercent: root.mpvVideo ? root.mpvVideo.bufferingPercent : 0
        isIdleOrReady: root.isIdleOrReady
        activeMediaTitle: root.activeMediaTitle
        activeMediaUrl: root.activeMediaUrl
        playerError: root.playerError
        backdropSource: root.backdropSource
        hasLines: root.hasLines
        switchToastText: root.switchToastText
        onOpenLocalFileRequested: root.openLocalFileRequested()
        onClearErrorRequested: root.clearErrorRequested()
        onSwitchLineRequested: root.switchLineRequested()
        onRetryPlaybackRequested: root.retryPlaybackRequested()
        onExitRequested: root.exitRequested()
        onResumeRequested: root.resumeRequested()
    }

    // Smart Skip Intro / Next Episode floating glass capsule (bottom-right)
    SheetTransition {
        anchors.right: parent.right
        anchors.rightMargin: 32
        anchors.bottom: parent.bottom
        anchors.bottomMargin: root.showHud ? (root.controlBarHeight + 36) : 32
        width: smartActionPill.implicitWidth
        height: smartActionPill.implicitHeight
        z: 7
        shown: !root.zenMode && !root.compactWindow && root.panel === ""
            && (root.showSkipIntroPill || root.showNextEpisodePill)
        enterOffset: 14
        enterScale: 1
        Behavior on anchors.bottomMargin {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durFastMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
        GlassSurface {
            id: smartActionPill
            variant: "playerDock"
            radius: height / 2
            backdropSource: root.backdropSource
            implicitWidth: smartActionRow.implicitWidth + 32
            implicitHeight: 38
            Rectangle {
                anchors.fill: parent
                radius: parent.radius
                color: smartActionArea.containsMouse ? "#24FFFFFF" : "transparent"
                border.width: 1
                border.color: smartActionArea.containsMouse
                    ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.55)
                    : "transparent"
            }
            RowLayout {
                id: smartActionRow
                anchors.centerIn: parent
                spacing: 8
                IrisIcon {
                    name: root.showNextEpisodePill ? "chevR" : "next"
                    size: 14
                    color: Theme.cinemaAccent
                }
                Text {
                    text: root.showNextEpisodePill
                        ? ("下一集 · " + root.nextEpisodeLabel)
                        : ("跳过片头 · " + PlayerUtils.formatTimecode(root.effectiveSkipIntroSec))
                    color: "#F5F7FC"
                    font.pixelSize: 13
                    font.weight: Font.DemiBold
                    font.features: ({ "tnum": 1 })
                }
            }
            MouseArea {
                id: smartActionArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: {
                    if (root.showNextEpisodePill) {
                        root.playNextEpisodeRequested()
                    } else {
                        root.skipIntroRequested()
                    }
                }
            }
        }
    }

    SheetTransition {
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        anchors.margins: 24
        width: restoreButton.implicitWidth
        height: restoreButton.implicitHeight
        z: 5
        shown: root.zenMode
        enterScale: 1
        PlayerHudButton {
            id: restoreButton
            anchors.fill: parent
            glass: true
            backdropSource: root.backdropSource
            label: "恢复控台"
            onClicked: root.exitZenRequested()
        }
    }
}
