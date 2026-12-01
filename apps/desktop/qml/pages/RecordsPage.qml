import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: recordsPage

    signal openDetail(var item)
    signal playItem(var item)
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property bool incognitoMode: false
    property var historyList: []

    readonly property var tonePalette: ["#141418", "#16171C", "#181517", "#141819", "#17161B"]

    function formatMs(ms) {
        var totalSec = Math.max(0, Math.floor(Number(ms || 0) / 1000))
        var h = Math.floor(totalSec / 3600)
        var m = Math.floor((totalSec % 3600) / 60)
        var s = totalSec % 60
        var mm = (m < 10 ? "0" : "") + m
        var ss = (s < 10 ? "0" : "") + s
        return h > 0 ? (h + ":" + mm + ":" + ss) : (mm + ":" + ss)
    }

    function refreshRecords() {
        var rawHist = CoreBridge.listWatchHistory(100) || []
        var mappedHist = []
        for (var i = 0; i < rawHist.length; ++i) {
            var h = rawHist[i]
            var mk = h.media_key || {}
            var pos = Number(h.position_ms || 0)
            var dur = Number(h.duration_ms || 0)
            var prog = dur > 0 ? Math.min(1.0, Math.max(0.05, pos / dur)) : 0.25
            var ep = String(h.episode_name || "正片")
            mappedHist.push({
                id: String(mk.item_id || ""),
                itemId: String(mk.item_id || ""),
                siteKey: String(mk.site_key || ""),
                configId: String(mk.config_id || "desktop-active-config"),
                title: String(h.title || "未命名影片"),
                episodeName: ep,
                subtitle: ep + " · " + (dur > 0 ? (formatMs(pos) + " / " + formatMs(dur)) : ("已看 " + formatMs(pos))),
                progress: prog,
                site: String(mk.site_key || "本地"),
                posterUrl: h.poster_url ? String(h.poster_url) : "",
                posterTone: tonePalette[i % tonePalette.length],
                url: ""
            })
        }
        historyList = mappedHist
    }

    Component.onCompleted: refreshRecords()
    onVisibleChanged: {
        if (visible) refreshRecords()
        else ambientHoverChanged("")
    }

    Flickable {
        id: recScroll
        anchors.fill: parent
        contentWidth: width
        contentHeight: recCol.implicitHeight + 56
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

        ColumnLayout {
            id: recCol
            anchors { left: parent.left; right: parent.right; top: parent.top; topMargin: 64; leftMargin: 32; rightMargin: 32 }
            spacing: 22

            // Cinema Atelier Header
            RowLayout {
                Layout.fillWidth: true
                spacing: 14

                ColumnLayout {
                    Layout.fillWidth: true; spacing: 4
                    Text { text: "观看记录"; color: Theme.tx; font.pixelSize: 30; font.weight: Font.DemiBold }
                    Text { text: "精准记录每集播放进度 · 纯本地 SQLite 持久化"; color: Theme.tx2; font.pixelSize: 13 }
                }

                RowLayout {
                    spacing: 10
                    Text { text: "无痕播放"; color: recordsPage.incognitoMode ? Theme.accent : Theme.tx2; font.pixelSize: 12 }
                    Switch { checked: recordsPage.incognitoMode; onToggled: recordsPage.incognitoMode = checked }
                    Button {
                        text: "刷新"
                        onClicked: recordsPage.refreshRecords()
                        contentItem: Text { text: parent.text; color: Theme.tx; font.pixelSize: 12; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                        background: Rectangle { implicitWidth: 64; implicitHeight: 32; radius: 9; color: parent.hovered ? Theme.bgElev2 : Theme.bgElev; border.width: 1; border.color: Theme.line2 }
                    }
                }
            }

            // Incognito notice
            Rectangle {
                visible: recordsPage.incognitoMode
                Layout.fillWidth: true; implicitHeight: 40; radius: 10; color: Theme.accentSoft; border.width: 1; border.color: Theme.accentLine
                RowLayout {
                    anchors { fill: parent; leftMargin: 14; rightMargin: 14 }
                    spacing: 8
                    IrisIcon { name: "eyeoff"; size: 14; color: Theme.accent }
                    Text { Layout.fillWidth: true; text: "无痕播放已开启：本次观看进度不会写入本地历史记录。"; color: Theme.accent; font.pixelSize: 12; elide: Text.ElideRight }
                }
            }

            // Empty State
            Rectangle {
                visible: recordsPage.historyList.length === 0
                Layout.fillWidth: true; implicitHeight: 200; radius: 16; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                ColumnLayout {
                    anchors.centerIn: parent; spacing: 10
                    IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "clock"; size: 28; color: Theme.tx3 }
                    Text { Layout.alignment: Qt.AlignHCenter; text: "本地 SQLite 暂无观看记录，播放影片后将自动记录进度"; color: Theme.tx2; font.pixelSize: 13 }
                }
            }

            // 5-Column 2:3 Poster Grid with Progress Bar
            GridLayout {
                visible: recordsPage.historyList.length > 0
                Layout.fillWidth: true
                columns: 5
                columnSpacing: 18
                rowSpacing: 22

                Repeater {
                    model: recordsPage.historyList
                    delegate: Item {
                        required property var modelData
                        Layout.fillWidth: true; implicitHeight: rArt.height + 46
                        HoverHandler {
                            id: rHover
                            onHoveredChanged: {
                                if (hovered && modelData.posterUrl && modelData.posterUrl.length > 0) {
                                    recordsPage.ambientHoverChanged(modelData.posterUrl)
                                } else if (!hovered) {
                                    recordsPage.ambientHoverChanged("")
                                }
                            }
                        }
                        transform: Translate {
                            y: rHover.hovered ? -4 : 0
                            Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                        }

                        Rectangle {
                            id: rArt
                            width: parent.width; height: Math.round(width * 1.5); radius: 12
                            color: modelData.posterTone; border.width: 1; border.color: rHover.hovered ? Theme.line2 : Theme.line; clip: true

                            Image {
                                anchors.fill: parent
                                visible: modelData.posterUrl.length > 0
                                source: CoreBridge.posterImageUrl(modelData.posterUrl)
                                fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; smooth: true; mipmap: true
                                scale: rHover.hovered ? 1.04 : 1.0
                                Behavior on scale { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
                            }
                            Text {
                                visible: modelData.posterUrl.length === 0
                                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 12 }
                                text: modelData.title; color: Theme.tx; opacity: 0.18; font.pixelSize: 18; font.weight: Font.DemiBold; wrapMode: Text.WordWrap; maximumLineCount: 2
                            }
                            Rectangle {
                                anchors { top: parent.top; right: parent.right; margins: 8 }
                                implicitWidth: rBadge.implicitWidth + 10; implicitHeight: 20; radius: 5; color: Theme.bgOverlay; border.color: Theme.line2
                                Text { id: rBadge; anchors.centerIn: parent; text: modelData.site; color: Theme.tx; font.pixelSize: 10 }
                            }
                            Rectangle {
                                anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                                height: 3; color: Theme.fill3
                                Rectangle { width: parent.width * (modelData.progress || 0); height: parent.height; color: Theme.accent }
                            }
                            MouseArea {
                                anchors.fill: parent
                                cursorShape: Qt.PointingHandCursor
                                acceptedButtons: Qt.LeftButton | Qt.RightButton
                                onClicked: function(mouse) {
                                    if (mouse.button === Qt.RightButton) {
                                        var pt = mapToItem(null, mouse.x, mouse.y)
                                        recordsPage.contextMenuRequested(modelData, pt.x, pt.y)
                                    } else {
                                        recordsPage.playItem(modelData)
                                    }
                                }
                            }

                            // Hover bottom action bar
                            RowLayout {
                                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 8; bottomMargin: 10 }
                                spacing: 6
                                opacity: rHover.hovered ? 1.0 : 0.0
                                visible: opacity > 0.01
                                Behavior on opacity { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                                transform: Translate {
                                    y: rHover.hovered ? 0 : 6
                                    Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                                }

                                Button {
                                    Layout.fillWidth: true
                                    onClicked: recordsPage.playItem(modelData)
                                    scale: down ? 0.965 : 1.0
                                    Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                                    contentItem: RowLayout {
                                        spacing: 4
                                        Item { Layout.fillWidth: true }
                                        IrisIcon { name: "play"; size: 11; color: Theme.priTx }
                                        Text { text: "继续放映"; color: Theme.priTx; font.pixelSize: 11; font.weight: Font.DemiBold }
                                        Item { Layout.fillWidth: true }
                                    }
                                    background: Rectangle { implicitHeight: 30; radius: 8; color: Theme.priBg }
                                }
                                Button {
                                    onClicked: recordsPage.openDetail(modelData)
                                    scale: down ? 0.965 : 1.0
                                    Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                                    contentItem: IrisIcon { anchors.centerIn: parent; name: "info"; size: 12; color: Theme.tx }
                                    background: Rectangle { implicitWidth: 30; implicitHeight: 30; radius: 8; color: Theme.bgOverlay; border.color: Theme.line2 }
                                }
                            }
                        }

                        Column {
                            anchors { top: rArt.bottom; topMargin: 8 }
                            width: parent.width; spacing: 2
                            Text { width: parent.width; text: modelData.title; color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                            Text { width: parent.width; text: modelData.subtitle; color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
                        }
                    }
                }
            }
        }
    }
}
