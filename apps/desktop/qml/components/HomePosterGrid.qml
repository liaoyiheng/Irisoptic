import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

ColumnLayout {
    id: posterGrid

    property string recommendMode: "douban"
    property bool loadingRecs: false
    property string loadError: ""
    property var items: []

    signal nextBatchRequested()
    signal openCatalogRequested()
    signal reloadRequested()
    signal cardActivated(var item)
    signal openDetailRequested(var item)
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    visible: posterGrid.recommendMode !== "off"
    Layout.fillWidth: true
    spacing: 14

    RowLayout {
        Layout.fillWidth: true
        spacing: 10

        Text {
            text: posterGrid.recommendMode === "douban" ? "豆瓣推荐画册" : "站点推荐画册"
            color: Theme.tx; font.pixelSize: 18; font.weight: Font.DemiBold
        }

        Item { Layout.fillWidth: true }

        Button {
            visible: posterGrid.recommendMode === "douban"
            enabled: !posterGrid.loadingRecs
            text: "换一批"
            onClicked: posterGrid.nextBatchRequested()
            contentItem: RowLayout {
                spacing: 5
                IrisIcon { name: "refresh"; size: 13; color: Theme.tx2 }
                Text { text: parent.text; color: Theme.tx2; font.pixelSize: 12 }
            }
            background: Rectangle {
                implicitWidth: 74; implicitHeight: 28; radius: 8
                color: parent.hovered ? Theme.bgElev2 : Theme.bgElev; border.width: 1; border.color: Theme.line
            }
        }

        Button {
            onClicked: posterGrid.openCatalogRequested()
            contentItem: Text { text: "全部片库 ›"; color: Theme.accent; font.pixelSize: 13; font.weight: Font.Medium; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
            background: Rectangle { implicitWidth: 76; implicitHeight: 28; radius: 8; color: parent.hovered ? Theme.fill : "transparent" }
        }
    }

    // Loading / Empty state
    Rectangle {
        visible: posterGrid.items.length === 0
        Layout.fillWidth: true; implicitHeight: 140; radius: 16
        color: Theme.bgElev; border.width: 1; border.color: Theme.line
        ColumnLayout {
            anchors.centerIn: parent; spacing: 8
            Text {
                Layout.alignment: Qt.AlignHCenter
                text: posterGrid.loadingRecs
                    ? "正在获取实时推荐片单..."
                    : (posterGrid.loadError.length > 0 ? ("加载失败：" + posterGrid.loadError) : "暂无推荐影片")
                color: posterGrid.loadError.length > 0 ? Theme.warn : Theme.tx2; font.pixelSize: 13
            }
            Button {
                visible: !posterGrid.loadingRecs
                Layout.alignment: Qt.AlignHCenter; text: "刷新重试"
                onClicked: posterGrid.reloadRequested()
                contentItem: Text { text: parent.text; color: Theme.tx; font.pixelSize: 12; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                background: Rectangle { implicitWidth: 84; implicitHeight: 30; radius: 8; color: Theme.bgElev2; border.color: Theme.line2 }
            }
        }
    }

    // 5-column 2:3 Poster Grid
    GridLayout {
        visible: posterGrid.items.length > 0
        Layout.fillWidth: true; columns: 5; columnSpacing: 16; rowSpacing: 20

        Repeater {
            model: posterGrid.items.slice(0, 10)
            delegate: Item {
                required property var modelData
                Layout.fillWidth: true; implicitHeight: posterArt.height + 46
                HoverHandler {
                    id: posterHover
                    onHoveredChanged: {
                        if (hovered && modelData.posterUrl && modelData.posterUrl.length > 0) {
                            posterGrid.ambientHoverChanged(modelData.posterUrl)
                        } else if (!hovered) {
                            posterGrid.ambientHoverChanged("")
                        }
                    }
                }
                transform: Translate {
                    y: posterHover.hovered ? -4 : 0
                    Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                }

                Rectangle {
                    id: posterArt
                    width: parent.width; height: Math.round(width * 1.5); radius: 12
                    color: modelData.posterTone; border.width: 1; border.color: posterHover.hovered ? Theme.line2 : Theme.line; clip: true

                    Image {
                        id: posterImg
                        anchors.fill: parent; visible: modelData.posterUrl.length > 0; source: CoreBridge.posterImageUrl(modelData.posterUrl)
                        sourceSize.width: 360; sourceSize.height: 540
                        fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true
                        smooth: true; mipmap: true
                        scale: posterHover.hovered ? 1.04 : 1.0
                        Behavior on scale { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
                    }
                    Text {
                        visible: posterImg.status !== Image.Ready
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 10 }
                        text: modelData.title; color: Theme.tx; opacity: 0.18; font.pixelSize: 16; font.weight: Font.DemiBold; wrapMode: Text.WordWrap; maximumLineCount: 2
                    }
                    Rectangle {
                        anchors { top: parent.top; right: parent.right; margins: 7 }
                        implicitWidth: pBadge.implicitWidth + 10; implicitHeight: 20; radius: 5; color: Theme.bgOverlay; border.color: Theme.line2
                        Text { id: pBadge; anchors.centerIn: parent; text: modelData.badge; color: Theme.tx; font.pixelSize: 10 }
                    }
                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.PointingHandCursor
                        acceptedButtons: Qt.LeftButton | Qt.RightButton
                        onClicked: function(mouse) {
                            if (mouse.button === Qt.RightButton) {
                                var pt = mapToItem(null, mouse.x, mouse.y)
                                posterGrid.contextMenuRequested(modelData, pt.x, pt.y)
                            } else {
                                posterGrid.cardActivated(modelData)
                            }
                        }
                    }

                    // Hover bottom action bar (.dk-poster-hover)
                    RowLayout {
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 8 }
                        spacing: 6; opacity: posterHover.hovered ? 1.0 : 0.0; visible: opacity > 0.01
                        Behavior on opacity { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                        transform: Translate {
                            y: posterHover.hovered ? 0 : 6
                            Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                        }

                        Button {
                            Layout.fillWidth: true; onClicked: posterGrid.cardActivated(modelData)
                            scale: down ? 0.965 : 1.0
                            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                            contentItem: RowLayout {
                                spacing: 4; Item { Layout.fillWidth: true }
                                IrisIcon { name: modelData.isDouban ? "search" : "play"; size: 11; color: Theme.priTx }
                                Text { text: modelData.isDouban ? "检索" : "放映"; color: Theme.priTx; font.pixelSize: 11; font.weight: Font.DemiBold }
                                Item { Layout.fillWidth: true }
                            }
                            background: Rectangle { implicitHeight: 30; radius: 8; color: Theme.priBg }
                        }
                        Button {
                            visible: !modelData.isDouban; onClicked: posterGrid.openDetailRequested(modelData)
                            scale: down ? 0.965 : 1.0
                            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                            contentItem: IrisIcon { anchors.centerIn: parent; name: "info"; size: 12; color: Theme.tx }
                            background: Rectangle { implicitWidth: 30; implicitHeight: 30; radius: 8; color: Theme.bgOverlay; border.color: Theme.line2 }
                        }
                    }
                }

                Column {
                    anchors { top: posterArt.bottom; topMargin: 8 }
                    width: parent.width; spacing: 2
                    Text { width: parent.width; text: modelData.title; color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                    Text { width: parent.width; text: modelData.subtitle; color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
                }
            }
        }
    }
}
