import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: livePage
    signal playStreamRequested(string title, string url)

    property string liveGroup: "direct" // direct, iptv
    property var customChannels: []
    property int selectedChannelIndex: -1
    property string inputError: ""

    readonly property var selectedChannel: (selectedChannelIndex >= 0 && selectedChannelIndex < customChannels.length)
        ? customChannels[selectedChannelIndex]
        : null

    function addAndPlayStream(nameText, urlText) {
        var trimmedUrl = String(urlText || "").trim()
        if (trimmedUrl.length === 0) {
            inputError = "请输入有效的直播流地址（HLS .m3u8 / FLV / RTMP / HTTP 流）"
            return
        }
        var lower = trimmedUrl.toLowerCase()
        if (lower.indexOf("http://") !== 0 && lower.indexOf("https://") !== 0 && lower.indexOf("rtmp://") !== 0 && lower.indexOf("rtsp://") !== 0) {
            inputError = "仅支持 http://、https://、rtmp:// 或 rtsp:// 直播流地址"
            return
        }
        inputError = ""
        var title = String(nameText || "").trim()
        if (title.length === 0) title = "自定义直播流"

        var next = [{ name: title, url: trimmedUrl, proto: lower.indexOf(".m3u8") !== -1 ? "HLS" : (lower.indexOf("rtmp") === 0 ? "RTMP" : "LIVE") }]
        for (var i = 0; i < customChannels.length && next.length < 20; ++i) {
            if (customChannels[i].url !== trimmedUrl) next.push(customChannels[i])
        }
        customChannels = next
        selectedChannelIndex = 0
        liveGroup = "direct"
        playStreamRequested(title, trimmedUrl)
    }

    RowLayout {
        anchors.fill: parent
        anchors.topMargin: 64
        anchors.leftMargin: 32
        anchors.rightMargin: 32
        anchors.bottomMargin: 28
        spacing: 24

        // Left: Large Cinema Live Stage
        ColumnLayout {
            Layout.fillWidth: true
            Layout.fillHeight: true
            spacing: 16

            Rectangle {
                Layout.fillWidth: true
                Layout.fillHeight: true
                radius: 20
                color: Theme.bgElev
                border.width: 1
                border.color: Theme.line2
                clip: true

                // Subtle cinema gradient stage
                Rectangle {
                    anchors.fill: parent
                    gradient: Gradient {
                        GradientStop { position: 0.0; color: Qt.rgba(Theme.accent.r, Theme.accent.g, Theme.accent.b, 0.08) }
                        GradientStop { position: 0.55; color: "transparent" }
                        GradientStop { position: 1.0; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.72) }
                    }
                }

                // Top status & line pills
                RowLayout {
                    anchors { top: parent.top; left: parent.left; right: parent.right; margins: 24 }
                    spacing: 10

                    Rectangle {
                        implicitHeight: 32; implicitWidth: livePillRow.implicitWidth + 20; radius: 9
                        color: Theme.bgOverlay; border.width: 1; border.color: Theme.line2
                        RowLayout {
                            id: livePillRow
                            anchors.centerIn: parent; spacing: 7
                            Rectangle { width: 7; height: 7; radius: 4; color: livePage.selectedChannel ? Theme.ok : Theme.tx3 }
                            Text {
                                text: livePage.selectedChannel
                                    ? ("LIVE · " + livePage.selectedChannel.proto)
                                    : "LIVE · 等待直播源"
                                color: Theme.tx; font.pixelSize: 12; font.weight: Font.DemiBold
                            }
                        }
                    }

                    Item { Layout.fillWidth: true }

                    Rectangle {
                        visible: livePage.selectedChannel !== null
                        implicitHeight: 32; implicitWidth: 74; radius: 9
                        color: Theme.bgOverlay; border.width: 1; border.color: Theme.accentLine
                        Text { anchors.centerIn: parent; text: "主线路"; color: Theme.accent; font.pixelSize: 12; font.weight: Font.DemiBold }
                    }
                }

                // Center icon when idle
                IrisIcon {
                    anchors.centerIn: parent
                    name: "live"
                    size: 56
                    color: Theme.tx3
                    opacity: 0.35
                }

                // Bottom stage info & play button
                ColumnLayout {
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 28 }
                    spacing: 10

                    Text {
                        Layout.fillWidth: true
                        text: livePage.selectedChannel
                            ? livePage.selectedChannel.name
                            : (livePage.liveGroup === "iptv" ? "尚未导入 IPTV 频道源" : "直播台 · 直连放映")
                        color: Theme.tx; font.pixelSize: 32; font.weight: Font.DemiBold; elide: Text.ElideRight
                    }

                    Text {
                        Layout.fillWidth: true
                        text: livePage.selectedChannel
                            ? livePage.selectedChannel.url
                            : "在下方输入 HLS (.m3u8) / FLV / RTMP 直播流地址，或导入包含 live 字段的 TVBox 配置源。"
                        color: Theme.tx2; font.pixelSize: 13; wrapMode: Text.WordWrap; maximumLineCount: 2
                    }

                    Button {
                        visible: livePage.selectedChannel !== null
                        Layout.topMargin: 4
                        onClicked: {
                            if (livePage.selectedChannel) {
                                livePage.playStreamRequested(livePage.selectedChannel.name, livePage.selectedChannel.url)
                            }
                        }
                        contentItem: RowLayout {
                            spacing: 7
                            IrisIcon { name: "play"; size: 14; color: Theme.priTx }
                            Text { text: "窗口放映"; color: Theme.priTx; font.pixelSize: 13; font.weight: Font.DemiBold }
                        }
                        background: Rectangle { implicitWidth: 118; implicitHeight: 40; radius: 10; color: Theme.priBg; opacity: parent.hovered ? 0.92 : 1.0 }
                    }
                }
            }

            // Direct Stream URL Input Panel
            Rectangle {
                Layout.fillWidth: true
                implicitHeight: formCol.implicitHeight + 28
                radius: 16
                color: Theme.bgElev
                border.width: 1
                border.color: Theme.line

                ColumnLayout {
                    id: formCol
                    anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 16 }
                    spacing: 8

                    RowLayout {
                        Layout.fillWidth: true
                        spacing: 8

                        TextField {
                            id: streamTitleField
                            Layout.preferredWidth: 150
                            placeholderText: "频道名称（可选）"
                            color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: 12
                            background: Rectangle {
                                implicitHeight: 36; radius: 9; color: Theme.bgSunk
                                border.width: 1; border.color: streamTitleField.activeFocus ? Theme.accentLine : Theme.line2
                            }
                        }

                        TextField {
                            id: streamUrlField
                            Layout.fillWidth: true
                            placeholderText: "输入直播流地址（https://.../live.m3u8 / .flv / rtmp://）"
                            color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: 12
                            onAccepted: livePage.addAndPlayStream(streamTitleField.text, streamUrlField.text)
                            background: Rectangle {
                                implicitHeight: 36; radius: 9; color: Theme.bgSunk
                                border.width: 1; border.color: streamUrlField.activeFocus ? Theme.accentLine : Theme.line2
                            }
                        }

                        Button {
                            text: "立即放映"
                            onClicked: livePage.addAndPlayStream(streamTitleField.text, streamUrlField.text)
                            contentItem: RowLayout {
                                spacing: 5
                                IrisIcon { name: "play"; size: 12; color: Theme.priTx }
                                Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold }
                            }
                            background: Rectangle { implicitWidth: 96; implicitHeight: 36; radius: 9; color: Theme.priBg; opacity: parent.hovered ? 0.92 : 1.0 }
                        }
                    }

                    Text {
                        visible: livePage.inputError.length > 0
                        text: livePage.inputError
                        color: Theme.warn; font.pixelSize: 12
                    }
                }
            }
        }

        // Right: Channel Group Pills & Real Channel List (320px)
        ColumnLayout {
            Layout.preferredWidth: 320
            Layout.fillHeight: true
            spacing: 12

            Text { text: "频道列表"; color: Theme.tx; font.pixelSize: 18; font.weight: Font.DemiBold }

            RowLayout {
                Layout.fillWidth: true
                spacing: 6
                Repeater {
                    model: [
                        { key: "direct", label: "直连直播流 (" + livePage.customChannels.length + ")" },
                        { key: "iptv", label: "IPTV 频道源" }
                    ]
                    delegate: Button {
                        required property var modelData
                        readonly property bool active: livePage.liveGroup === modelData.key
                        text: modelData.label
                        onClicked: livePage.liveGroup = modelData.key
                        contentItem: Text {
                            text: parent.text; color: active ? Theme.priTx : Theme.tx2
                            font.pixelSize: 12; font.weight: active ? Font.DemiBold : Font.Medium
                            horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                        }
                        background: Rectangle {
                            implicitHeight: 34; implicitWidth: parent.contentItem.implicitWidth + 22; radius: 10
                            color: active ? Theme.priBg : (parent.hovered ? Theme.bgElev2 : Theme.bgElev)
                            border.width: active ? 0 : 1; border.color: Theme.line
                        }
                    }
                }
            }

            ListView {
                id: channelList
                Layout.fillWidth: true
                Layout.fillHeight: true
                clip: true
                spacing: 6
                boundsBehavior: Flickable.StopAtBounds
                model: livePage.liveGroup === "direct" ? livePage.customChannels : []
                ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

                Rectangle {
                    anchors.fill: parent
                    visible: channelList.count === 0
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line

                    ColumnLayout {
                        anchors.centerIn: parent
                        width: parent.width - 36
                        spacing: 8
                        IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "live"; size: 26; color: Theme.tx3 }
                        Text {
                            Layout.fillWidth: true
                            horizontalAlignment: Text.AlignHCenter
                            wrapMode: Text.WordWrap
                            text: livePage.liveGroup === "iptv"
                                ? "当前配置未包含 M3U / IPTV 频道列表"
                                : "本次会话尚未添加直连直播流"
                            color: Theme.tx2; font.pixelSize: 13
                        }
                    }
                }

                delegate: Rectangle {
                    required property var modelData
                    required property int index
                    readonly property bool selected: livePage.selectedChannelIndex === index
                    width: channelList.width
                    height: 60
                    radius: 12
                    color: selected ? Theme.bgElev2 : (chHover.containsMouse ? Theme.fill : Theme.bgElev)
                    border.width: 1
                    border.color: selected ? Theme.accentLine : Theme.line

                    RowLayout {
                        anchors { fill: parent; leftMargin: 14; rightMargin: 12 }
                        spacing: 10

                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 2
                            Text { Layout.fillWidth: true; text: modelData.name; color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                            Text { Layout.fillWidth: true; text: modelData.url; color: Theme.tx3; font.pixelSize: 11; font.family: "Consolas"; elide: Text.ElideRight }
                        }

                        Rectangle {
                            implicitWidth: protoTxt.implicitWidth + 10; implicitHeight: 20; radius: 5; color: Theme.bgSunk
                            Text { id: protoTxt; anchors.centerIn: parent; text: modelData.proto; color: Theme.tx2; font.pixelSize: 10; font.family: "Consolas" }
                        }
                    }

                    MouseArea {
                        id: chHover; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                        onClicked: livePage.selectedChannelIndex = index
                        onDoubleClicked: livePage.playStreamRequested(modelData.name, modelData.url)
                    }
                }
            }
        }
    }
}
