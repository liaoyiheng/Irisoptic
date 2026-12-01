import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Player 1.0

ColumnLayout {
    id: controlBar

    required property var player
    property bool pipMode: false
    property bool isFullscreen: false
    property bool danmakuEnabled: true
    property string activeMediaUrl: ""
    property string activeUserAgent: ""
    property string activeReferer: ""
    property bool hasLines: false
    property bool lineDrawerOpen: false

    signal openLocalFileRequested()
    signal pipToggled()
    signal fullscreenToggled()
    signal danmakuToggled()
    signal lineDrawerRequested()
    signal menuRequested(var anchorItem)

    readonly property var speedSteps: [0.75, 1.0, 1.25, 1.5, 2.0]
    property bool seeking: false
    property real seekDraftValue: 0

    readonly property real durationSec: player && player.duration > 0 ? player.duration : 0
    readonly property real displayPosSec: seeking ? seekDraftValue : (player ? Math.max(0, player.position) : 0)
    readonly property real progressRatio: durationSec > 0 ? Math.max(0, Math.min(1, displayPosSec / durationSec)) : 0
    readonly property bool isMutedVisual: player ? (player.muted || player.volume <= 0) : false

    function formatTime(sec) {
        if (!isFinite(sec) || sec < 0) {
            return "00:00"
        }
        var total = Math.floor(sec)
        var hrs = Math.floor(total / 3600)
        var mins = Math.floor((total % 3600) / 60)
        var secs = total % 60
        var mm = (mins < 10 ? "0" : "") + mins
        var ss = (secs < 10 ? "0" : "") + secs
        return hrs > 0 ? (hrs + ":" + mm + ":" + ss) : (mm + ":" + ss)
    }

    function formatSpeed(val) {
        var rounded = Math.round(val * 100) / 100
        if (Math.abs(rounded - Math.round(rounded)) < 0.01) {
            return rounded.toFixed(1) + "×"
        }
        return String(rounded) + "×"
    }

    function cycleSpeed() {
        var cur = player ? player.speed : 1.0
        for (var i = 0; i < speedSteps.length; ++i) {
            if (speedSteps[i] > cur + 0.05) {
                player.speed = speedSteps[i]
                return
            }
        }
        player.speed = speedSteps[0]
    }

    component HudIconButton: Button {
        id: hudBtn
        property string iconName: "info"
        property int iconSize: 16
        property bool active: false
        property bool slashMuted: false
        property string tipText: ""

        implicitWidth: 32
        implicitHeight: 32
        padding: 0
        hoverEnabled: true
        scale: down ? 0.94 : 1.0
        Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }

        contentItem: Item {
            IrisIcon {
                anchors.centerIn: parent
                name: hudBtn.iconName
                size: hudBtn.iconSize
                color: !hudBtn.enabled
                    ? "#52525B"
                    : (hudBtn.active ? Theme.accent : (hudBtn.slashMuted ? "#8E8E93" : "#E4E4E7"))
            }
            Rectangle {
                visible: hudBtn.slashMuted
                anchors.centerIn: parent
                width: 18
                height: 1.5
                radius: 1
                rotation: -45
                color: "#E4E4E7"
            }
        }

        background: Rectangle {
            radius: 8
            color: hudBtn.active
                ? "#290A84FF"
                : (hudBtn.hovered && hudBtn.enabled ? "#24FFFFFF" : "transparent")
            border.width: hudBtn.active ? 1 : 0
            border.color: "#520A84FF"
            Behavior on color { ColorAnimation { duration: 120 } }
        }

        ToolTip.visible: hovered && tipText.length > 0
        ToolTip.delay: 400
        ToolTip.text: tipText
    }

    spacing: controlBar.pipMode ? 6 : 10

    // Upper layer: Full-width cinema progress bar (3px resting -> 6px hovered/scrubbing)
    Item {
        id: scrubContainer
        Layout.fillWidth: true
        Layout.preferredHeight: 20

        readonly property bool interactiveActive: scrubMouse.containsMouse || controlBar.seeking
        readonly property real hoverRatio: width > 0 ? Math.max(0, Math.min(1, scrubMouse.mouseX / width)) : 0

        // Floating hover/scrub time preview pill
        Rectangle {
            id: previewPill
            visible: scrubContainer.interactiveActive && controlBar.durationSec > 0
            x: Math.max(0, Math.min(scrubContainer.width - width, scrubMouse.mouseX - width / 2))
            y: -height - 8
            implicitWidth: previewText.implicitWidth + 16
            implicitHeight: 24
            radius: 6
            color: "#EB141418"
            border.width: 1
            border.color: "#26FFFFFF"

            Text {
                id: previewText
                anchors.centerIn: parent
                text: controlBar.formatTime(
                    controlBar.seeking
                        ? controlBar.seekDraftValue
                        : (scrubContainer.hoverRatio * controlBar.durationSec)
                )
                color: "#F5F5F7"
                font.family: "Consolas"
                font.pixelSize: 11
                font.weight: Font.Medium
            }
        }

        // Track background
        Rectangle {
            id: trackBg
            anchors.verticalCenter: parent.verticalCenter
            anchors.left: parent.left
            anchors.right: parent.right
            height: scrubContainer.interactiveActive ? 6 : 3
            radius: height / 2
            color: "#38FFFFFF"
            Behavior on height { NumberAnimation { duration: 120; easing.type: Easing.OutCubic } }

            // Subtle hover preview highlight
            Rectangle {
                visible: scrubMouse.containsMouse && !controlBar.seeking && controlBar.durationSec > 0
                anchors.left: parent.left
                anchors.top: parent.top
                anchors.bottom: parent.bottom
                width: Math.max(0, Math.min(parent.width, parent.width * scrubContainer.hoverRatio))
                radius: parent.radius
                color: "#24FFFFFF"
            }

            // Active progress fill (#0A84FF)
            Rectangle {
                anchors.left: parent.left
                anchors.top: parent.top
                anchors.bottom: parent.bottom
                width: Math.max(0, Math.min(parent.width, parent.width * controlBar.progressRatio))
                radius: parent.radius
                color: Theme.accent
            }
        }

        // Circular scrub thumb
        Rectangle {
            id: scrubThumb
            width: 12
            height: 12
            radius: 6
            color: "#F5F5F7"
            anchors.verticalCenter: parent.verticalCenter
            x: Math.max(-6, Math.min(scrubContainer.width - 6, scrubContainer.width * controlBar.progressRatio - 6))
            opacity: scrubContainer.interactiveActive && controlBar.durationSec > 0 ? 1.0 : 0.0
            scale: controlBar.seeking ? 1.15 : 1.0
            Behavior on opacity { NumberAnimation { duration: 120 } }
            Behavior on scale { NumberAnimation { duration: 100 } }
        }

        MouseArea {
            id: scrubMouse
            anchors.fill: parent
            hoverEnabled: true
            enabled: controlBar.durationSec > 0
            cursorShape: enabled ? Qt.PointingHandCursor : Qt.ArrowCursor

            function updateDraft(mx) {
                var ratio = Math.max(0, Math.min(1, mx / Math.max(1, width)))
                controlBar.seekDraftValue = ratio * controlBar.durationSec
            }

            onPressed: function(mouse) {
                controlBar.seeking = true
                updateDraft(mouse.x)
            }
            onPositionChanged: function(mouse) {
                if (pressed) {
                    updateDraft(mouse.x)
                }
            }
            onReleased: function(mouse) {
                updateDraft(mouse.x)
                var targetSec = controlBar.seekDraftValue
                controlBar.seeking = false
                if (controlBar.player) {
                    controlBar.player.seekTo(targetSec)
                }
            }
            onCanceled: {
                controlBar.seeking = false
            }
        }
    }

    // Lower layer: Icon-first Cinema Transport Bar (4px grid aligned)
    RowLayout {
        Layout.fillWidth: true
        spacing: controlBar.pipMode ? 6 : 8

        // Primary Play / Pause circular button (#F5F5F7 fill + #09090B icon)
        Button {
            id: playPauseBtn
            implicitWidth: controlBar.pipMode ? 32 : 38
            implicitHeight: controlBar.pipMode ? 32 : 38
            padding: 0
            hoverEnabled: true
            scale: down ? 0.95 : 1.0
            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
            onClicked: if (controlBar.player) controlBar.player.togglePause()

            contentItem: Item {
                IrisIcon {
                    anchors.centerIn: parent
                    anchors.horizontalCenterOffset: (controlBar.player && controlBar.player.playing) ? 0 : 1
                    name: (controlBar.player && controlBar.player.playing) ? "pause" : "play"
                    size: controlBar.pipMode ? 14 : 16
                    color: "#09090B"
                }
            }

            background: Rectangle {
                radius: width / 2
                color: playPauseBtn.hovered ? "#FFFFFF" : "#F5F5F7"
                Behavior on color { ColorAnimation { duration: 120 } }
            }

            ToolTip.visible: hovered
            ToolTip.delay: 400
            ToolTip.text: (controlBar.player && controlBar.player.playing) ? "暂停 (Space)" : "播放 (Space)"
        }

        // Rewind 10s
        HudIconButton {
            visible: !controlBar.pipMode
            iconName: "prev"
            iconSize: 15
            tipText: "快退 10 秒 (←)"
            onClicked: if (controlBar.player) controlBar.player.seekRelative(-10)
        }

        // Forward 10s
        HudIconButton {
            visible: !controlBar.pipMode
            iconName: "next"
            iconSize: 15
            tipText: "快进 10 秒 (→)"
            onClicked: if (controlBar.player) controlBar.player.seekRelative(10)
        }

        // Volume mute button + slim volume track
        RowLayout {
            spacing: 4

            HudIconButton {
                iconName: "vol"
                iconSize: 16
                slashMuted: controlBar.isMutedVisual
                tipText: controlBar.isMutedVisual ? "取消静音 (M)" : "静音 (M)"
                onClicked: if (controlBar.player) controlBar.player.muted = !controlBar.player.muted
            }

            Item {
                id: volSlider
                visible: !controlBar.pipMode
                Layout.preferredWidth: 72
                Layout.preferredHeight: 24
                readonly property real volRatio: controlBar.isMutedVisual
                    ? 0
                    : Math.max(0, Math.min(1, (controlBar.player ? controlBar.player.volume : 100) / 100.0))

                Rectangle {
                    anchors.verticalCenter: parent.verticalCenter
                    anchors.left: parent.left
                    anchors.right: parent.right
                    height: volMouse.containsMouse || volMouse.pressed ? 4 : 3
                    radius: height / 2
                    color: "#33FFFFFF"

                    Rectangle {
                        anchors.left: parent.left
                        anchors.top: parent.top
                        anchors.bottom: parent.bottom
                        width: parent.width * volSlider.volRatio
                        radius: parent.radius
                        color: "#F5F5F7"
                    }
                }

                Rectangle {
                    width: 10
                    height: 10
                    radius: 5
                    color: "#F5F5F7"
                    anchors.verticalCenter: parent.verticalCenter
                    x: Math.max(0, Math.min(parent.width - width, parent.width * volSlider.volRatio - width / 2))
                    opacity: volMouse.containsMouse || volMouse.pressed ? 1.0 : 0.0
                    Behavior on opacity { NumberAnimation { duration: 120 } }
                }

                MouseArea {
                    id: volMouse
                    anchors.fill: parent
                    hoverEnabled: true
                    cursorShape: Qt.PointingHandCursor
                    function applyVol(mx) {
                        if (!controlBar.player) return
                        var pct = Math.round(Math.max(0, Math.min(1, mx / Math.max(1, width))) * 100)
                        controlBar.player.volume = pct
                        if (pct > 0 && controlBar.player.muted) {
                            controlBar.player.muted = false
                        }
                    }
                    onPressed: function(mouse) { applyVol(mouse.x) }
                    onPositionChanged: function(mouse) { if (pressed) applyVol(mouse.x) }
                }
            }
        }

        // Tabular-nums timecode
        Row {
            Layout.leftMargin: controlBar.pipMode ? 2 : 6
            spacing: 4
            Text {
                text: controlBar.formatTime(controlBar.displayPosSec)
                color: "#F5F5F7"
                font.family: "Consolas"
                font.pixelSize: controlBar.pipMode ? 11 : 12
                font.weight: Font.Medium
            }
            Text {
                text: "/"
                color: "#6E6E77"
                font.family: "Consolas"
                font.pixelSize: controlBar.pipMode ? 11 : 12
            }
            Text {
                text: controlBar.formatTime(controlBar.durationSec)
                color: "#A1A1AA"
                font.family: "Consolas"
                font.pixelSize: controlBar.pipMode ? 11 : 12
            }
        }

        Item { Layout.fillWidth: true }

        // Lines & Episodes drawer capsule
        Button {
            id: linesBtn
            visible: !controlBar.pipMode && controlBar.hasLines
            implicitWidth: linesBtnRow.implicitWidth + 18; implicitHeight: 28
            leftPadding: 9; rightPadding: 9; topPadding: 0; bottomPadding: 0
            hoverEnabled: true; scale: down ? 0.95 : 1.0
            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
            onClicked: controlBar.lineDrawerRequested()
            contentItem: RowLayout {
                id: linesBtnRow; spacing: 5
                IrisIcon { name: "layers"; size: 13; color: controlBar.lineDrawerOpen ? Theme.accent : "#E4E4E7" }
                Text { text: "线路/选集"; color: controlBar.lineDrawerOpen ? Theme.accent : "#E4E4E7"; font.pixelSize: 12; font.weight: Font.Medium }
            }
            background: Rectangle {
                radius: 8
                color: controlBar.lineDrawerOpen ? "#290A84FF" : (linesBtn.hovered ? "#24FFFFFF" : "#14FFFFFF")
                border.width: 1; border.color: controlBar.lineDrawerOpen ? "#520A84FF" : "#20FFFFFF"
                Behavior on color { ColorAnimation { duration: 120 } }
            }
        }

        // Speed capsule (0.75x / 1.0x / 1.25x / 1.5x / 2.0x)
        Button {
            id: speedBtn
            readonly property bool customSpeed: controlBar.player && Math.abs(controlBar.player.speed - 1.0) > 0.04
            implicitWidth: Math.max(46, speedLabel.implicitWidth + 16); implicitHeight: 28
            padding: 0; hoverEnabled: true; scale: down ? 0.95 : 1.0
            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
            onClicked: controlBar.cycleSpeed()
            contentItem: Text {
                id: speedLabel
                text: controlBar.formatSpeed(controlBar.player ? controlBar.player.speed : 1.0)
                color: speedBtn.customSpeed ? Theme.accent : "#E4E4E7"
                font.family: "Consolas"; font.pixelSize: 12; font.weight: Font.DemiBold
                horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
            }
            background: Rectangle {
                radius: 8
                color: speedBtn.customSpeed ? "#290A84FF" : (speedBtn.hovered ? "#24FFFFFF" : "#14FFFFFF")
                border.width: 1; border.color: speedBtn.customSpeed ? "#520A84FF" : "#20FFFFFF"
                Behavior on color { ColorAnimation { duration: 120 } }
            }
            ToolTip.visible: hovered; ToolTip.delay: 400; ToolTip.text: "切换播放倍速"
        }

        // Danmaku toggle icon
        HudIconButton {
            visible: !controlBar.pipMode
            iconName: "danmaku"
            iconSize: 16
            active: controlBar.danmakuEnabled
            tipText: controlBar.danmakuEnabled ? "关闭弹幕" : "开启弹幕"
            onClicked: controlBar.danmakuToggled()
        }

        // Native HDR toggle icon (only when supported)
        HudIconButton {
            visible: !controlBar.pipMode && HdrPlayerController.hdrModeSupported
            enabled: controlBar.activeMediaUrl.length > 0 || HdrPlayerController.hdrActive
            iconName: "sun"
            iconSize: 16
            active: HdrPlayerController.hdrActive
            tipText: HdrPlayerController.hdrActive ? "退出原生 HDR" : "开启原生 HDR"
            onClicked: {
                if (HdrPlayerController.hdrActive) {
                    HdrPlayerController.closeNativeHdr()
                } else {
                    if (controlBar.player) controlBar.player.setPaused(true)
                    HdrPlayerController.openNativeHdr(
                        controlBar.activeMediaUrl,
                        controlBar.activeUserAgent,
                        controlBar.activeReferer
                    )
                }
            }
        }

        // Audio / Subtitle / Video Settings menu icon
        HudIconButton {
            id: trackBtn
            visible: !controlBar.pipMode
            iconName: "sliders"
            iconSize: 16
            tipText: "音轨 / 字幕 / 画面设置"
            onClicked: controlBar.menuRequested(trackBtn)
        }

        // Picture-in-Picture icon
        HudIconButton {
            iconName: "pip"
            iconSize: 16
            active: controlBar.pipMode
            tipText: controlBar.pipMode ? "还原窗口" : "画中画"
            onClicked: controlBar.pipToggled()
        }

        // Fullscreen icon
        HudIconButton {
            visible: !controlBar.pipMode
            iconName: controlBar.isFullscreen ? "exitfull" : "full"
            iconSize: 16
            tipText: controlBar.isFullscreen ? "退出全屏 (F)" : "全屏 (F)"
            onClicked: controlBar.fullscreenToggled()
        }
    }
}
