import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Player 1.0

Item {
    id: vodPage

    property bool pipMode: false
    signal pipToggled()

    readonly property string mpvVersion: mpvVideo.mpvVersion
    property string playerError: ""
    property string lastResolveSummary: ""
    property string activeMediaUrl: ""
    property string activeUserAgent: ""
    property string activeReferer: ""
    property string activeMediaTitle: ""
    property bool danmakuEnabled: true

    function extractTitleFromPath(pathStr) {
        if (!pathStr) {
            return "Irisoptic Media"
        }
        var cleaned = String(pathStr).replace(/\\/g, "/")
        var parts = cleaned.split("/")
        var last = parts.length > 0 ? parts[parts.length - 1] : cleaned
        return last.length > 0 ? last : cleaned
    }

    function playTarget(url, userAgent, referer, title) {
        vodPage.playerError = ""
        vodPage.activeMediaUrl = url
        vodPage.activeUserAgent = userAgent || ""
        vodPage.activeReferer = referer || ""
        vodPage.activeMediaTitle = title || extractTitleFromPath(url)
        mpvVideo.loadMedia(url, vodPage.activeUserAgent, vodPage.activeReferer)
        CoreBridge.updateSmtcMetadata(vodPage.activeMediaTitle, "Irisoptic Desktop", mpvVideo.duration)
        CoreBridge.setSmtcPlayback(true, 0)
    }

    function handleSmtcAction(action) {
        if (action === CoreBridge.SmtcPlay) {
            mpvVideo.setPaused(false)
        } else if (action === CoreBridge.SmtcPause) {
            mpvVideo.setPaused(true)
        } else if (action === CoreBridge.SmtcToggle) {
            mpvVideo.togglePause()
        } else if (action === CoreBridge.SmtcStop) {
            mpvVideo.stop()
        }
    }

    function importFromInput() {
        var input = configInput.text.trim()
        if (input.length === 0) {
            return
        }
        if (input.startsWith("{") || input.startsWith("[")) {
            CoreBridge.importConfigText("local://inline-config.json", input)
        } else {
            CoreBridge.importConfigFile(input)
        }
    }

    FileDialog {
        id: localVideoDialog
        title: "选择本地视频文件"
        nameFilters: [
            "视频文件 (*.mp4 *.mkv *.mov *.avi *.webm *.ts *.flv *.m3u8)",
            "所有文件 (*)"
        ]
        onAccepted: {
            var path = selectedFile.toString()
            mediaUrlInput.text = path
            vodPage.lastResolveSummary = "本地文件直连 libmpv"
            vodPage.playTarget(path, "", "", vodPage.extractTitleFromPath(path))
        }
    }

    PlayerMenuPopup {
        id: playerMenuPopup
        player: mpvVideo
    }

    Connections {
        target: HdrPlayerController
        function onHdrError(detail) {
            vodPage.playerError = detail
        }
    }

    ColumnLayout {
        anchors.fill: parent
        anchors.margins: vodPage.pipMode ? 8 : 24
        spacing: vodPage.pipMode ? 6 : 16

        RowLayout {
            visible: !vodPage.pipMode
            Layout.fillWidth: true
            spacing: 12

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2

                Text {
                    text: "点播"
                    color: Theme.tx
                    font.pixelSize: 24
                    font.weight: Font.DemiBold
                }

                Text {
                    text: "导入 TVBox 配置、查看桌面端协议支持状态，并通过 libmpv / 原生 HDR 播放"
                    color: Theme.tx2
                    font.pixelSize: 13
                }
            }

            Button {
                text: "加载示例配置"
                enabled: CoreBridge.sampleConfigPath.length > 0
                onClicked: CoreBridge.importConfigFile(CoreBridge.sampleConfigPath)
                contentItem: Text {
                    text: parent.text; color: Theme.accentTx; font.pixelSize: 13; font.weight: Font.DemiBold
                    horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                }
                background: Rectangle {
                    implicitWidth: 124; implicitHeight: 36; radius: Theme.radiusMd
                    color: parent.hovered ? Theme.accentHover : Theme.accent
                    opacity: parent.enabled ? 1.0 : 0.45
                }
            }
        }

        RowLayout {
            visible: !vodPage.pipMode
            Layout.fillWidth: true
            spacing: 10

            TextField {
                id: configInput
                Layout.fillWidth: true
                placeholderText: "输入本地配置文件路径，或直接粘贴 TVBox JSON 文本..."
                color: Theme.tx
                placeholderTextColor: Theme.tx3
                onAccepted: vodPage.importFromInput()
                background: Rectangle {
                    radius: Theme.radiusMd; color: Theme.bgElev2
                    border.color: configInput.activeFocus ? Theme.accent : Theme.line2
                }
            }

            Button {
                text: "导入并激活"
                onClicked: vodPage.importFromInput()
                contentItem: Text {
                    text: parent.text; color: Theme.tx; font.pixelSize: 13
                    horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                }
                background: Rectangle {
                    implicitWidth: 104; implicitHeight: 36; radius: Theme.radiusMd
                    color: parent.hovered ? Theme.fill3 : Theme.bgElev; border.color: Theme.line2
                }
            }
        }

        Rectangle {
            visible: !vodPage.pipMode && CoreBridge.lastError.length > 0
            Layout.fillWidth: true
            implicitHeight: errText.implicitHeight + 16
            radius: Theme.radiusMd
            color: Theme.bgElev
            border.color: Theme.err
            border.width: 1

            Text {
                id: errText
                anchors.fill: parent
                anchors.margins: 8
                text: "核心错误: " + CoreBridge.lastError
                color: Theme.err
                font.pixelSize: 12
                wrapMode: Text.WordWrap
            }
        }

        RowLayout {
            Layout.fillWidth: true
            Layout.fillHeight: true
            spacing: 16

            // Left: Active sites list
            Rectangle {
                visible: !vodPage.pipMode
                Layout.preferredWidth: 380
                Layout.fillHeight: true
                radius: Theme.radiusLg
                color: Theme.bgElev
                border.color: Theme.line2
                border.width: 1

                ColumnLayout {
                    anchors.fill: parent
                    anchors.margins: 14
                    spacing: 10

                    RowLayout {
                        Layout.fillWidth: true
                        Text {
                            text: "当前激活站点"
                            color: Theme.tx
                            font.pixelSize: 15
                            font.weight: Font.DemiBold
                            Layout.fillWidth: true
                        }
                        Text {
                            text: CoreBridge.activeSites.length + " 个站点"
                            color: Theme.tx3
                            font.pixelSize: 12
                        }
                    }

                    Rectangle { Layout.fillWidth: true; height: 1; color: Theme.line }

                    ListView {
                        id: siteListView
                        Layout.fillWidth: true
                        Layout.fillHeight: true
                        clip: true
                        spacing: 8
                        model: CoreBridge.activeSites

                        Text {
                            anchors.centerIn: parent
                            visible: siteListView.count === 0
                            text: "尚未加载配置，点击右上角“加载示例配置”开始"
                            color: Theme.tx3
                            font.pixelSize: 13
                        }

                        delegate: Rectangle {
                            required property var modelData
                            readonly property bool hasUnsupported: modelData.support_reason !== undefined
                                                                   && modelData.support_reason !== null
                                                                   && String(modelData.support_reason).length > 0

                            width: siteListView.width
                            implicitHeight: siteRow.implicitHeight + 20
                            radius: Theme.radiusMd
                            color: Theme.fill
                            border.color: hasUnsupported ? Theme.warn : Theme.line
                            border.width: 1

                            RowLayout {
                                id: siteRow
                                anchors.fill: parent
                                anchors.margins: 10
                                spacing: 10

                                ColumnLayout {
                                    Layout.fillWidth: true
                                    spacing: 4

                                    RowLayout {
                                        Layout.fillWidth: true
                                        spacing: 8

                                        Text {
                                            text: modelData.name || modelData.key
                                            color: Theme.tx
                                            font.pixelSize: 14
                                            font.weight: Font.Medium
                                            elide: Text.ElideRight
                                            Layout.fillWidth: true
                                        }

                                        Rectangle {
                                            implicitWidth: protoLabel.implicitWidth + 12
                                            implicitHeight: 20
                                            radius: Theme.radiusSm
                                            color: Theme.fill2

                                            Text {
                                                id: protoLabel
                                                anchors.centerIn: parent
                                                text: String(modelData.protocol || "")
                                                color: Theme.tx2
                                                font.pixelSize: 10
                                            }
                                        }
                                    }

                                    Text {
                                        Layout.fillWidth: true
                                        text: hasUnsupported
                                              ? String(modelData.support_reason)
                                              : ("可用 · key: " + modelData.key)
                                        color: hasUnsupported ? Theme.warn : Theme.ok
                                        font.pixelSize: 11
                                        elide: Text.ElideRight
                                    }
                                }

                                Switch {
                                    checked: Boolean(modelData.enabled)
                                    onToggled: CoreBridge.setSiteEnabled(String(modelData.key), checked)
                                }
                            }
                        }
                    }
                }
            }

            // Right: Embedded libmpv player
            Rectangle {
                Layout.fillWidth: true
                Layout.fillHeight: true
                radius: Theme.radiusLg
                color: Theme.bgElev
                border.color: Theme.line2
                border.width: 1

                ColumnLayout {
                    anchors.fill: parent
                    anchors.margins: vodPage.pipMode ? 8 : 14
                    spacing: vodPage.pipMode ? 6 : 10

                    RowLayout {
                        visible: !vodPage.pipMode
                        Layout.fillWidth: true
                        spacing: 12

                        Text {
                            text: "播放器 (libmpv)"
                            color: Theme.tx
                            font.pixelSize: 15
                            font.weight: Font.DemiBold
                        }

                        Text {
                            text: mpvVideo.stateText + (vodPage.activeMediaTitle.length > 0 ? (" · " + vodPage.activeMediaTitle) : "")
                            color: Theme.tx2
                            font.pixelSize: 12
                            elide: Text.ElideRight
                            Layout.fillWidth: true
                        }
                    }

                    Rectangle {
                        Layout.fillWidth: true
                        Layout.fillHeight: true
                        radius: Theme.radiusMd
                        color: "#000000"
                        clip: true

                        MpvVideoItem {
                            id: mpvVideo
                            objectName: "mpvVideo"
                            anchors.fill: parent

                            onPlaybackError: function(detail) {
                                vodPage.playerError = detail
                            }
                            onPlayingChanged: {
                                CoreBridge.setSmtcPlayback(playing, position)
                            }
                            onDurationChanged: {
                                if (vodPage.activeMediaTitle.length > 0) {
                                    CoreBridge.updateSmtcMetadata(vodPage.activeMediaTitle, "Irisoptic Desktop", duration)
                                }
                            }
                        }

                        Text {
                            anchors.centerIn: parent
                            visible: mpvVideo.stateText === "Idle" || mpvVideo.stateText === "Ready"
                            text: "输入流地址或点击“本地文件”开始播放"
                            color: "#A8A196"
                            font.pixelSize: 13
                        }

                        Rectangle {
                            visible: vodPage.danmakuEnabled && mpvVideo.playing
                            anchors.top: parent.top
                            anchors.right: parent.right
                            anchors.margins: 10
                            implicitWidth: dmLabel.implicitWidth + 14
                            implicitHeight: 22
                            radius: Theme.radiusSm
                            color: Theme.bgOverlay
                            border.color: Theme.line2

                            Text {
                                id: dmLabel
                                anchors.centerIn: parent
                                text: "弹幕层已开启"
                                color: Theme.tx2
                                font.pixelSize: 10
                            }
                        }
                    }

                    PlayerControlBar {
                        Layout.fillWidth: true
                        player: mpvVideo
                        pipMode: vodPage.pipMode
                        danmakuEnabled: vodPage.danmakuEnabled
                        activeMediaUrl: vodPage.activeMediaUrl
                        activeUserAgent: vodPage.activeUserAgent
                        activeReferer: vodPage.activeReferer
                        onOpenLocalFileRequested: localVideoDialog.open()
                        onPipToggled: vodPage.pipToggled()
                        onDanmakuToggled: vodPage.danmakuEnabled = !vodPage.danmakuEnabled
                        onMenuRequested: function(anchorItem) {
                            var pt = anchorItem.mapToItem(vodPage, 0, -playerMenuPopup.height - 8)
                            playerMenuPopup.x = Math.max(12, Math.min(vodPage.width - playerMenuPopup.width - 12, pt.x - playerMenuPopup.width + anchorItem.width))
                            playerMenuPopup.y = Math.max(12, pt.y)
                            playerMenuPopup.open()
                        }
                    }

                    RowLayout {
                        visible: !vodPage.pipMode
                        Layout.fillWidth: true
                        spacing: 8

                        TextField {
                            id: mediaUrlInput
                            Layout.fillWidth: true
                            placeholderText: "输入测试视频 URL 或本地文件路径..."
                            color: Theme.tx
                            placeholderTextColor: Theme.tx3
                            background: Rectangle {
                                radius: Theme.radiusMd
                                color: Theme.bgElev2
                                border.color: mediaUrlInput.activeFocus ? Theme.accent : Theme.line2
                            }
                        }

                        Button {
                            text: "解析并播放"
                            onClicked: {
                                var raw = mediaUrlInput.text.trim()
                                if (raw.length === 0) {
                                    return
                                }
                                if (raw.startsWith("http://") || raw.startsWith("https://")) {
                                    var res = CoreBridge.resolveDemoPlay(raw)
                                    if (res.ok) {
                                        vodPage.lastResolveSummary = "gen=" + res.requestGeneration
                                            + " · UA=" + res.userAgent
                                        vodPage.playTarget(res.url, res.userAgent, res.referer, vodPage.extractTitleFromPath(res.url))
                                    } else {
                                        vodPage.playerError = res.error || "解析失败"
                                    }
                                } else {
                                    vodPage.lastResolveSummary = "本地路径直连 libmpv"
                                    vodPage.playTarget(raw, "", "", vodPage.extractTitleFromPath(raw))
                                }
                            }
                            contentItem: Text {
                                text: parent.text
                                color: Theme.accentTx
                                font.pixelSize: 12
                                font.weight: Font.DemiBold
                                horizontalAlignment: Text.AlignHCenter
                                verticalAlignment: Text.AlignVCenter
                            }
                            background: Rectangle {
                                implicitWidth: 96
                                implicitHeight: 34
                                radius: Theme.radiusMd
                                color: parent.hovered ? Theme.accentHover : Theme.accent
                            }
                        }
                    }

                    Text {
                        visible: !vodPage.pipMode && (vodPage.playerError.length > 0 || vodPage.lastResolveSummary.length > 0)
                        Layout.fillWidth: true
                        text: vodPage.playerError.length > 0
                              ? ("播放错误: " + vodPage.playerError)
                              : ("播放源: " + vodPage.lastResolveSummary)
                        color: vodPage.playerError.length > 0 ? Theme.err : Theme.tx3
                        font.pixelSize: 11
                        elide: Text.ElideRight
                    }
                }
            }
        }
    }
}
