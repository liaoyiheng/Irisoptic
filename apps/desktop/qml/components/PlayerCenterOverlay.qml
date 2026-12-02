pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: centerOverlay

    property bool isPlaying: true
    property bool compact: false
    property bool suppressPauseBadge: false
    property string pausedCaption: "已暂停 · 点击继续播放"
    property bool isBuffering: false
    property int bufferingPercent: 0
    property bool isIdleOrReady: true
    property string activeMediaTitle: ""
    property string activeMediaUrl: ""
    property string playerError: ""
    property Item backdropSource: null
    property string feedbackIcon: "play"
    property string feedbackText: ""
    property int feedbackSide: 0
    property bool feedbackShown: false
    property real feedbackProgress: 0
    readonly property int feedbackHoldMs: 780
    property bool hasLines: false
    property string switchToastText: ""

    readonly property bool showPausedOverlay: !isPlaying && !isBuffering && !isIdleOrReady && playerError.length === 0 && !suppressPauseBadge
    readonly property bool feedbackMuted: feedbackIcon === "vol" && feedbackText.indexOf("静音") >= 0

    signal openLocalFileRequested()
    signal clearErrorRequested()
    signal retryPlaybackRequested()
    signal switchLineRequested()
    signal exitRequested()
    signal resumeRequested()

    function showFeedback(iconName, label, side) {
        feedbackIcon = iconName
        feedbackText = label
        feedbackSide = side
        if (!feedbackShown) {
            feedbackMotion.stop()
            feedbackProgress = Motion.reduced ? 1 : 0
            feedbackShown = true
            feedbackMotion.to = 1
            feedbackMotion.start()
        }
        feedbackHold.restart()
    }

    Timer {
        id: feedbackHold
        interval: centerOverlay.feedbackHoldMs
        onTriggered: {
            centerOverlay.feedbackShown = false
            feedbackMotion.stop()
            feedbackMotion.to = 0
            feedbackMotion.start()
        }
    }
    NumberAnimation {
        id: feedbackMotion
        target: centerOverlay; property: "feedbackProgress"
        duration: Motion.reduced ? 0 : Theme.durOverlayMs
        easing.type: Easing.BezierSpline
        easing.bezierCurve: Theme.easeAppleCurve
    }

    // Measured Screening-Room Dim While Paused or Buffering (bg-black/32)
    Rectangle {
        anchors.fill: parent
        color: "#52000000"
        opacity: (centerOverlay.showPausedOverlay || centerOverlay.isBuffering) ? 1 : 0
        visible: opacity > 0
        Behavior on opacity {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durFastMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
    }

    // Soft top auto-switch / line-change status capsule
    GlassSurface {
        variant: "playerDock"
        backdropSource: centerOverlay.backdropSource
        visible: centerOverlay.switchToastText.length > 0
        anchors.top: parent.top
        anchors.topMargin: 76
        anchors.horizontalCenter: parent.horizontalCenter
        implicitWidth: Math.min(parent.width - 48, switchToastRow.implicitWidth + 28)
        implicitHeight: 34
        radius: 17
        z: 12

        RowLayout {
            id: switchToastRow
            anchors.centerIn: parent
            spacing: 8

            Rectangle {
                implicitWidth: 7
                implicitHeight: 7
                radius: 3.5
                color: Theme.cinemaAccent
            }

            Text {
                text: centerOverlay.switchToastText
                color: "#F5F7FC"
                font.pixelSize: 12
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
                elide: Text.ElideRight
                Layout.maximumWidth: Math.max(180, centerOverlay.width - 104)
            }
        }
    }

    // Transient Seek / Audio / Lock Feedback Readout (1:1 PlayerCenterOverlays.tsx)
    GlassSurface {
        anchors.centerIn: parent
        anchors.verticalCenterOffset: centerOverlay.showPausedOverlay ? -centerOverlay.height * 0.24 : 0
        anchors.horizontalCenterOffset: centerOverlay.feedbackSide * parent.width / 4
        width: feedbackRow.implicitWidth + 32
        height: 36
        radius: height / 2
        variant: "playerDock"
        backdropSource: centerOverlay.backdropSource
        opacity: centerOverlay.feedbackProgress
        visible: opacity > 0
        z: 5
        scale: Motion.reduced || centerOverlay.feedbackSide !== 0 ? 1
            : 1 + (1 - opacity) * (centerOverlay.feedbackShown ? -0.10 : 0.05)
        transform: Translate { x: Motion.reduced ? 0 : centerOverlay.feedbackSide * (1 - centerOverlay.feedbackProgress) * 12 }

        Rectangle {
            anchors.fill: parent
            radius: parent.radius
            color: "transparent"
            border.width: 1
            border.color: Qt.rgba(Theme.prismStart.r, Theme.prismStart.g, Theme.prismStart.b, 0.34)
        }

        RowLayout {
            id: feedbackRow
            anchors.centerIn: parent
            spacing: 8
            IrisIcon {
                name: centerOverlay.feedbackIcon
                size: 15
                color: centerOverlay.feedbackMuted ? "#FFFFFF" : Theme.cinemaAccent
            }
            Text {
                text: centerOverlay.feedbackText
                color: "#FFFFFF"
                font.pixelSize: 13
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
            }
        }
    }

    // 1. Optical Stream Handshake & Buffering HUD (1:1 PlayerCenterOverlays.tsx)
    GlassSurface {
        variant: "playerDock"
        backdropSource: centerOverlay.backdropSource
        visible: centerOverlay.isBuffering
        anchors.centerIn: parent
        implicitWidth: Math.min(parent.width - 32, bufRow.implicitWidth + (centerOverlay.compact ? 32 : 40))
        implicitHeight: centerOverlay.compact ? 52 : 66
        radius: 18
        z: 4

        Rectangle {
            anchors.fill: parent
            radius: parent.radius
            color: "transparent"
            border.width: 1
            border.color: Qt.rgba(Theme.prismStart.r, Theme.prismStart.g, Theme.prismStart.b, 0.30)
        }

        RowLayout {
            id: bufRow
            anchors.centerIn: parent
            spacing: 14

            // OpticalSpinner: spectral prism arc + counter-rotating reticle + cyan core
            Item {
                id: spinnerRoot
                readonly property int sz: centerOverlay.compact ? 30 : 38
                implicitWidth: sz
                implicitHeight: sz

                Canvas {
                    id: outerArc
                    anchors.fill: parent
                    onWidthChanged: requestPaint()
                    onPaint: {
                        var ctx = getContext("2d")
                        ctx.reset()
                        ctx.clearRect(0, 0, width, height)
                        var cx = width / 2
                        var cy = height / 2
                        var r = Math.max(4, Math.min(cx, cy) - 3)
                        ctx.beginPath()
                        ctx.arc(cx, cy, r, 0, Math.PI * 2)
                        ctx.strokeStyle = "rgba(245, 247, 252, 0.16)"
                        ctx.lineWidth = 2
                        ctx.stroke()

                        var grad = ctx.createLinearGradient(0, 0, width, height)
                        grad.addColorStop(0.0, Theme.prismStart.toString())
                        grad.addColorStop(0.48, Theme.prismMid.toString())
                        grad.addColorStop(0.92, Theme.prismEnd.toString())
                        grad.addColorStop(1.0, "rgba("
                            + Math.round(Theme.prismEnd.r * 255) + ", "
                            + Math.round(Theme.prismEnd.g * 255) + ", "
                            + Math.round(Theme.prismEnd.b * 255) + ", 0)")
                        ctx.beginPath()
                        ctx.arc(cx, cy, r, -Math.PI / 2, Math.PI * 0.65)
                        ctx.strokeStyle = grad
                        ctx.lineWidth = 2.8
                        ctx.lineCap = "round"
                        ctx.stroke()
                    }
                    RotationAnimator on rotation {
                        from: 0; to: 360; duration: 1100; loops: Animation.Infinite
                        running: centerOverlay.isBuffering && !Motion.reduced
                    }
                }

                Canvas {
                    id: innerReticle
                    anchors.fill: parent
                    onWidthChanged: requestPaint()
                    onPaint: {
                        var ctx = getContext("2d")
                        ctx.reset()
                        ctx.clearRect(0, 0, width, height)
                        var cx = width / 2
                        var cy = height / 2
                        var r = Math.max(3, Math.min(cx, cy) * 0.5)
                        ctx.setLineDash([3, 5])
                        ctx.beginPath()
                        ctx.arc(cx, cy, r, 0, Math.PI * 2)
                        ctx.strokeStyle = "rgba(245, 247, 252, 0.34)"
                        ctx.lineWidth = 1.2
                        ctx.stroke()
                    }
                    RotationAnimator on rotation {
                        from: 360; to: 0; duration: 2200; loops: Animation.Infinite
                        running: centerOverlay.isBuffering && !Motion.reduced
                    }
                }

                Rectangle {
                    anchors.centerIn: parent
                    width: 6
                    height: 6
                    radius: 3
                    color: Theme.cinemaAccent
                    layer.enabled: true
                    layer.effect: MultiEffect {
                        shadowEnabled: true
                        shadowColor: Theme.cinemaAccent
                        blurMax: 8
                        shadowBlur: 1
                    }
                }
            }

            ColumnLayout {
                spacing: 2
                Layout.maximumWidth: 280

                Text {
                    Layout.fillWidth: true
                    text: centerOverlay.bufferingPercent > 0 && centerOverlay.bufferingPercent < 100
                        ? ("正在缓冲 · " + centerOverlay.bufferingPercent + "%")
                        : "正在加载片源..."
                    color: "#FFFFFF"
                    font.pixelSize: centerOverlay.compact ? 12.5 : 14
                    font.weight: Font.DemiBold
                    font.features: ({ "tnum": 1 })
                    elide: Text.ElideRight
                }
                Text {
                    Layout.fillWidth: true
                    visible: text.length > 0
                    text: centerOverlay.activeMediaTitle.length > 0
                        ? centerOverlay.activeMediaTitle
                        : "光学流管线握手中"
                    color: "#A3F5F7FC"
                    font.pixelSize: centerOverlay.compact ? 10.5 : 11.5
                    font.features: ({ "tnum": 1 })
                    elide: Text.ElideRight
                }
            }
        }
    }

    // 2. Centered Optical Glass Play Trigger When Paused (1:1 PlayerCenterOverlays.tsx)
    ColumnLayout {
        anchors.centerIn: parent
        visible: centerOverlay.showPausedOverlay
        spacing: 12
        z: 4

        Button {
            id: resumeButton
            Layout.alignment: Qt.AlignHCenter
            readonly property int sz: centerOverlay.compact ? 56 : 72
            implicitWidth: sz
            implicitHeight: sz
            padding: 0
            hoverEnabled: true
            Accessible.name: "继续播放"
            onClicked: centerOverlay.resumeRequested()
            PressScale { pressed: resumeButton.down; hoverScale: 1.05; pressScale: 0.96 }

            contentItem: Item {
                IrisIcon {
                    anchors.centerIn: parent
                    anchors.horizontalCenterOffset: 2
                    name: "play"
                    size: centerOverlay.compact ? 24 : 28
                    color: resumeButton.hovered ? "#090A0E" : "#FFFFFF"
                }
            }

            background: Item {
                Rectangle {
                    anchors.fill: parent
                    anchors.margins: -1.5
                    radius: height / 2
                    color: "transparent"
                    border.width: 1.5
                    border.color: Qt.rgba(Theme.prismStart.r, Theme.prismStart.g, Theme.prismStart.b, 0.42)
                }
                Rectangle {
                    anchors.fill: parent
                    radius: height / 2
                    color: resumeButton.hovered ? "#FFFFFF" : "#C70D0F18"
                    border.width: 1
                    border.color: resumeButton.hovered ? "#FFFFFF" : "#4DFFFFFF"
                    Behavior on color {
                        ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs }
                    }
                    layer.enabled: true
                    layer.effect: MultiEffect {
                        shadowEnabled: true
                        shadowBlur: 0.85
                        shadowVerticalOffset: 10
                        shadowColor: "#E0000000"
                    }
                }
            }
        }

        GlassSurface {
            Layout.alignment: Qt.AlignHCenter
            visible: centerOverlay.pausedCaption.length > 0
            variant: "playerDock"
            radius: height / 2
            backdropSource: centerOverlay.backdropSource
            implicitWidth: pausedCaptionText.implicitWidth + 28
            implicitHeight: centerOverlay.compact ? 26 : 30

            Text {
                id: pausedCaptionText
                anchors.centerIn: parent
                text: centerOverlay.pausedCaption
                color: "#EBF5F7FC"
                font.pixelSize: centerOverlay.compact ? 10.5 : 12
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
            }
        }
    }

    // Idle / Ready Center Prompt
    ColumnLayout {
        anchors.centerIn: parent
        visible: centerOverlay.isIdleOrReady && centerOverlay.playerError.length === 0
        spacing: 14
        z: 3

        GlassSurface {
            Layout.alignment: Qt.AlignHCenter
            variant: "playerDock"
            radius: 18
            backdropSource: centerOverlay.backdropSource
            implicitWidth: 58
            implicitHeight: 58
            IrisIcon { anchors.centerIn: parent; isBrandMark: true; size: 26; color: Theme.cinemaAccent }
        }

        Text {
            Layout.alignment: Qt.AlignHCenter
            text: centerOverlay.activeMediaTitle.length > 0 ? centerOverlay.activeMediaTitle : "准备放映"
            color: "#F5F7FC"
            font.pixelSize: 18
            font.weight: Font.DemiBold
        }

        Text {
            Layout.alignment: Qt.AlignHCenter
            text: "选择剧集或打开本地视频开始播放"
            color: "#8CF5F7FC"
            font.pixelSize: 12
        }

        CinemaPillButton {
            Layout.alignment: Qt.AlignHCenter
            Layout.topMargin: 4
            variant: "cinema"
            buttonHeight: 38
            fontSize: 13
            iconName: "folder"
            iconSize: 14
            text: "打开本地视频"
            onClicked: centerOverlay.openLocalFileRequested()
        }
    }

    // Restrained Center-Upper Error Card (with Retry + Return)
    GlassSurface {
        variant: "playerDock"
        backdropSource: centerOverlay.backdropSource
        visible: centerOverlay.playerError.length > 0
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.verticalCenter: parent.verticalCenter
        anchors.verticalCenterOffset: -20
        width: Math.min(parent.width - 48, 460)
        implicitHeight: errCol.implicitHeight + 36
        radius: 18
        z: 10

        ColumnLayout {
            id: errCol
            anchors.fill: parent
            anchors.margins: 18
            spacing: 12

            RowLayout {
                Layout.fillWidth: true
                spacing: 8

                Rectangle {
                    implicitWidth: 8
                    implicitHeight: 8
                    radius: 4
                    color: Theme.err
                }

                Text {
                    Layout.fillWidth: true
                    text: "播放遇到问题"
                    color: "#F5F7FC"
                    font.pixelSize: 14
                    font.weight: Font.DemiBold
                }

                CinemaPillButton {
                    variant: "circle"
                    glassVariant: "playerDock"
                    buttonHeight: 28
                    iconName: "x"
                    iconSize: 13
                    Accessible.name: "关闭错误提示"
                    onClicked: centerOverlay.clearErrorRequested()
                }
            }

            Text {
                Layout.fillWidth: true
                text: centerOverlay.playerError
                color: "#BDF5F7FC"
                font.pixelSize: 12
                lineHeight: 1.45
                wrapMode: Text.Wrap
                maximumLineCount: 4
                elide: Text.ElideRight
            }

            RowLayout {
                Layout.fillWidth: true
                Layout.topMargin: 4
                spacing: 10

                CinemaPillButton {
                    variant: "cinema"
                    buttonHeight: 34
                    fontSize: 12
                    iconName: centerOverlay.activeMediaUrl.length > 0 ? "refresh" : "folder"
                    iconSize: 13
                    text: centerOverlay.activeMediaUrl.length > 0 ? "重试播放" : "打开本地文件"
                    onClicked: {
                        if (centerOverlay.activeMediaUrl.length > 0) {
                            centerOverlay.retryPlaybackRequested()
                        } else {
                            centerOverlay.openLocalFileRequested()
                        }
                    }
                }

                CinemaPillButton {
                    visible: centerOverlay.hasLines
                    variant: "frosted"
                    active: true
                    buttonHeight: 34
                    fontSize: 12
                    iconName: "layers"
                    iconSize: 13
                    text: "切换线路"
                    onClicked: centerOverlay.switchLineRequested()
                }

                CinemaPillButton {
                    variant: "frosted"
                    buttonHeight: 34
                    fontSize: 12
                    iconName: "chevL"
                    iconSize: 13
                    text: "返回"
                    onClicked: centerOverlay.exitRequested()
                }

                Item { Layout.fillWidth: true }
            }
        }
    }
}
