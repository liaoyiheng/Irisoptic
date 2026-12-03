pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: drawer

    property Item backdropSource: null
    property bool drawerOpen: false
    property string addMode: "playlist"
    property string inputError: ""

    signal modeSelected(string mode)
    signal playlistSubmitted(string urlText)
    signal channelSubmitted(string nameText, string urlText)

    visible: drawerOpen
    Layout.fillWidth: true
    Layout.preferredHeight: drawerOpen ? addBox.implicitHeight + 28 : 0

    function focusActiveField(mode) {
        if (mode === "channel") streamTitleField.forceActiveFocus()
        else playlistUrlField.forceActiveFocus()
    }

    function setPlaylistUrl(urlText) {
        playlistUrlField.text = String(urlText || "")
    }

    component LiveInput: TextField {
        id: inputCtrl
        implicitHeight: 36
        leftPadding: 12; rightPadding: 12; topPadding: 0; bottomPadding: 0
        verticalAlignment: TextInput.AlignVCenter
        color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: Theme.fontLabel
        selectionColor: Theme.accentSoft; selectedTextColor: Theme.tx; selectByMouse: true
        background: Rectangle {
            implicitHeight: 36; radius: Theme.radiusMd; color: Theme.surfaceWell
            border.width: 1; border.color: inputCtrl.activeFocus ? Theme.accentLine : Theme.line
        }
    }

    GlassSurface {
        anchors.fill: parent
        variant: "surface"
        radius: Theme.radiusXl
        backdropSource: drawer.backdropSource
    }

    ColumnLayout {
        id: addBox
        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 18; rightMargin: 18 }
        spacing: 12

        RowLayout {
            Layout.fillWidth: true; spacing: 8
            CinemaPillButton {
                variant: drawer.addMode === "playlist" ? "primary" : "glass"
                buttonHeight: 32; fontSize: Theme.fontCaption; backdropSource: drawer.backdropSource
                text: "导入 M3U / TXT 订阅"
                onClicked: drawer.modeSelected("playlist")
            }
            CinemaPillButton {
                variant: drawer.addMode === "channel" ? "primary" : "glass"
                buttonHeight: 32; fontSize: Theme.fontCaption; backdropSource: drawer.backdropSource
                text: "添加直连频道"
                onClicked: drawer.modeSelected("channel")
            }
            Item { Layout.fillWidth: true }
            Text {
                text: drawer.addMode === "playlist" ? "解析后按分组展示在下方工作台" : "自动持久化至本地「自建直连」"
                color: Theme.tx3; font.pixelSize: Theme.fontMicro
            }
        }

        RowLayout {
            Layout.fillWidth: true; spacing: 10; visible: drawer.addMode === "playlist"
            LiveInput {
                id: playlistUrlField
                Layout.fillWidth: true
                placeholderText: "粘贴 M3U / TXT 直播源 URL（如 https://.../iptv.m3u）"
                onAccepted: drawer.playlistSubmitted(playlistUrlField.text)
            }
            CinemaPillButton {
                variant: "primary"; buttonHeight: 36; fontSize: Theme.fontLabel
                iconName: "download"; iconSize: 13; text: "解析订阅"
                onClicked: drawer.playlistSubmitted(playlistUrlField.text)
            }
        }

        RowLayout {
            Layout.fillWidth: true; spacing: 10; visible: drawer.addMode === "channel"
            LiveInput { id: streamTitleField; Layout.preferredWidth: 190; placeholderText: "频道名称（如 CCTV-1）" }
            LiveInput {
                id: streamUrlField
                Layout.fillWidth: true
                placeholderText: "直播流地址（https://.../live.m3u8 / .flv / rtmp://）"
                onAccepted: drawer.channelSubmitted(streamTitleField.text, streamUrlField.text)
            }
            CinemaPillButton {
                variant: "primary"; buttonHeight: 36; fontSize: Theme.fontLabel
                iconName: "play"; iconSize: 13; text: "保存并放映"
                onClicked: drawer.channelSubmitted(streamTitleField.text, streamUrlField.text)
            }
        }

        Text {
            visible: drawer.inputError.length > 0
            Layout.fillWidth: true; text: drawer.inputError
            color: Theme.err; font.pixelSize: Theme.fontCaption; wrapMode: Text.WordWrap
        }
    }
}
