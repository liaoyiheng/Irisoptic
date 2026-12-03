pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: compactRoot

    required property var player
    property Item backdropSource: null
    property color ambientHue: Theme.cinemaAccent
    property bool pipMode: false
    property bool liveStream: false
    property bool demoMode: false
    property bool isPlaying: false
    property real durationSec: 0
    property real positionSec: 0

    signal playRequested()
    signal pipToggled()

    function formatClock(sec: real): string {
        const total = Math.max(0, Math.floor(sec))
        const h = Math.floor(total / 3600)
        const m = Math.floor((total % 3600) / 60)
        const s = total % 60
        const pad = n => String(n).padStart(2, "0")
        return h > 0 ? (pad(h) + ":" + pad(m) + ":" + pad(s)) : (pad(m) + ":" + pad(s))
    }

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
        to: compactRoot.durationSec > 0 ? compactRoot.durationSec : 1
        isLive: compactRoot.liveStream
        enabled: !compactRoot.liveStream && compactRoot.durationSec > 0
        opacity: compactRoot.liveStream ? 0.4 : (compactRoot.durationSec > 0 ? 1.0 : 0.55)
        ambientHue: compactRoot.ambientHue
        backdropSource: compactRoot.backdropSource
        onPressedChanged: if (!pressed && !compactRoot.demoMode && compactRoot.durationSec > 0 && value !== compactRoot.player.position) compactRoot.player.seekTo(value)
        onMoved: if (!pressed && !compactRoot.demoMode && compactRoot.durationSec > 0) compactRoot.player.seekTo(value)
        Binding on value {
            when: compactRoot.visible && !compactTimeline.pressed
            delayed: true
            value: compactRoot.durationSec > 0 ? compactRoot.positionSec : 0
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
            backdropSource: compactRoot.backdropSource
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
                Accessible.name: compactRoot.isPlaying ? "暂停" : "播放"
                onClicked: compactRoot.playRequested()
                PressScale { pressed: compactPlayBtn.down; hoverScale: 1.05; pressScale: 0.95 }
                contentItem: Item {
                    IrisIcon {
                        anchors.centerIn: parent
                        anchors.horizontalCenterOffset: compactRoot.isPlaying ? 0 : 1
                        name: compactRoot.isPlaying ? "pause" : "play"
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
                color: compactRoot.liveStream ? Theme.cinemaAccent : "#D9F5F7FC"
                font.pixelSize: 11
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
                elide: Text.ElideRight
                Binding on text {
                    when: compactRoot.visible
                    value: compactRoot.liveStream
                        ? "LIVE"
                        : (compactRoot.durationSec > 0
                            ? (compactRoot.formatClock(compactTimeline.pressed ? compactTimeline.value : compactRoot.positionSec)
                                + " / " + compactRoot.formatClock(compactRoot.durationSec))
                            : "--:-- / --:--")
                    restoreMode: Binding.RestoreNone
                }
            }

            PlayerDockTextButton {
                iconName: "pip"
                label: compactRoot.width >= 340 ? "返回主窗" : ""
                active: compactRoot.pipMode
                Accessible.name: "返回主窗"
                onClicked: compactRoot.pipToggled()
            }
        }
    }
}
