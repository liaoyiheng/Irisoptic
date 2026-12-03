pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop
import "LiveChannelUtils.js" as LiveUtils

Item {
    id: gridPane

    property Item backdropSource: null
    property var channels: []
    property var customChannels: []
    property var xmltvGuide: ({})
    property var channelLineMap: ({})
    property var activeGroupObj: null
    property string activeGroupKey: "all"
    property string channelSearchQuery: ""

    signal channelLaunched(var channelObj, int lineIdx)
    signal channelLineSelected(var channelObj, int lineIdx)
    signal customChannelRemoved(var channelObj)
    signal searchAllGroupsRequested()
    signal clearSearchRequested()

    Layout.fillWidth: true
    Layout.fillHeight: true

    function selectedLineFor(channelObj) {
        var urls = LiveUtils.channelUrls(channelObj)
        if (urls.length <= 1) return 0
        var idx = Number(channelLineMap[LiveUtils.channelKey(channelObj)] || 0)
        return Math.max(0, Math.min(idx, urls.length - 1))
    }

    function isCustomChannel(channelObj) {
        if (!channelObj) return false
        if (activeGroupObj && activeGroupObj.isCustom) return true
        for (var i = 0; i < customChannels.length; ++i) {
            if (LiveUtils.isSameChannel(customChannels[i], channelObj)) return true
        }
        return false
    }

    GridView {
        id: channelGrid
        anchors { fill: parent; rightMargin: -gap }
        topMargin: 2
        bottomMargin: 28
        clip: true
        cacheBuffer: 420
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: CatalogScrollBar {}

        readonly property int gap: 14
        readonly property int columns: width >= 1040 ? 4 : (width >= 720 ? 3 : (width >= 440 ? 2 : 1))
        cellWidth: Math.floor(width / columns)
        cellHeight: 92 + gap
        model: gridPane.channels

        delegate: Item {
            id: cardItem
            required property var modelData
            required property int index

            readonly property bool cardHovered: cardHover.hovered || cardMouse.containsMouse
            readonly property var urls: LiveUtils.channelUrls(modelData)
            readonly property int activeLineIdx: gridPane.selectedLineFor(modelData)
            readonly property string activeLineUrl: urls.length > 0 ? String(urls[Math.min(activeLineIdx, urls.length - 1)] || "") : ""
            readonly property string protoLabel: modelData.quality ? String(modelData.quality) : LiveUtils.detectProto(activeLineUrl)
            readonly property string logoUrl: modelData.logo ? String(modelData.logo) : ""
            readonly property var epgInfo: LiveUtils.findEpgInfo(modelData, gridPane.xmltvGuide)
            readonly property bool isCustomItem: gridPane.isCustomChannel(modelData)
            readonly property string groupBadge: (gridPane.activeGroupObj && gridPane.activeGroupObj.isAll && modelData.group) ? String(modelData.group) : ""

            width: Math.max(0, channelGrid.cellWidth - channelGrid.gap)
            height: 92

            PressScale { target: cardSurfaceWrap; pressed: cardMouse.pressed; hoverScale: 1.014; pressScale: 0.986 }

            Item {
                id: cardSurfaceWrap
                anchors.fill: parent

                GlassSurface { anchors.fill: parent; variant: "surface"; radius: Theme.radiusLg; backdropSource: gridPane.backdropSource }

                Rectangle {
                    anchors.fill: parent
                    radius: Theme.radiusLg
                    color: cardItem.cardHovered ? Theme.fill : "transparent"
                    border.width: 1
                    border.color: cardItem.cardHovered ? Theme.accentLine : "transparent"
                    Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                    Behavior on border.color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                }

                HoverHandler { id: cardHover }

                MouseArea {
                    id: cardMouse
                    anchors.fill: parent
                    hoverEnabled: true
                    cursorShape: Qt.PointingHandCursor
                    onClicked: gridPane.channelLaunched(cardItem.modelData, cardItem.activeLineIdx)
                }

                RowLayout {
                    anchors { fill: parent; leftMargin: 14; rightMargin: 14; topMargin: 12; bottomMargin: 12 }
                    spacing: 12

                    Rectangle {
                        Layout.preferredWidth: 40; Layout.preferredHeight: 40; radius: Theme.radiusMd
                        color: cardItem.cardHovered ? Theme.accentSoft : Theme.surfaceWell
                        border.width: 1; border.color: cardItem.cardHovered ? Theme.accentLine : Theme.line

                        Text {
                            anchors.centerIn: parent
                            visible: logoImg.status !== Image.Ready
                            text: LiveUtils.formatChannelNo(cardItem.index)
                            color: cardItem.cardHovered ? Theme.accent : Theme.tx2
                            font.pixelSize: Theme.fontLabel; font.weight: Font.Bold; font.features: ({ "tnum": 1 })
                        }

                        Image {
                            id: logoImg
                            anchors { fill: parent; margins: 5 }
                            visible: cardItem.logoUrl.length > 0 && status === Image.Ready
                            source: cardItem.logoUrl.length > 0 ? CoreBridge.posterImageUrl(cardItem.logoUrl) : ""
                            fillMode: Image.PreserveAspectFit; asynchronous: true
                        }
                    }

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 3

                        Text {
                            Layout.fillWidth: true
                            text: String(cardItem.modelData.name || "未命名频道")
                            color: Theme.tx; font.pixelSize: Theme.fontBody; font.weight: Font.DemiBold; elide: Text.ElideRight
                        }

                        Text {
                            Layout.fillWidth: true
                            color: cardItem.epgInfo.now.length > 0 ? Theme.tx2 : Theme.tx3
                            font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 }); elide: Text.ElideRight
                            text: {
                                if (cardItem.epgInfo.now.length > 0) return "正在播出 · " + cardItem.epgInfo.now
                                var parts = [cardItem.protoLabel]
                                if (cardItem.urls.length > 1) parts.push(cardItem.urls.length + " 条线路")
                                else if (cardItem.groupBadge.length > 0) parts.push(cardItem.groupBadge)
                                return parts.join(" · ")
                            }
                        }

                        Row {
                            visible: cardItem.urls.length > 1
                            Layout.topMargin: 2
                            spacing: 5
                            Repeater {
                                model: Math.min(cardItem.urls.length, 4)
                                delegate: Rectangle {
                                    id: lineChip
                                    required property int index
                                    readonly property bool lineSelected: cardItem.activeLineIdx === index
                                    width: lineLabel.implicitWidth + 12; height: 20; radius: 6
                                    color: lineSelected ? Theme.accentSoft : (lineHover.hovered ? Theme.fill2 : Theme.fill)
                                    border.width: 1; border.color: lineSelected ? Theme.accentLine : Theme.line
                                    Text {
                                        id: lineLabel
                                        anchors.centerIn: parent
                                        text: "线" + (lineChip.index + 1)
                                        color: lineChip.lineSelected ? Theme.accent : Theme.tx3
                                        font.pixelSize: Theme.fontMicro; font.weight: lineChip.lineSelected ? Font.DemiBold : Font.Medium; font.features: ({ "tnum": 1 })
                                    }
                                    HoverHandler { id: lineHover }
                                    MouseArea {
                                        anchors.fill: parent
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: gridPane.channelLineSelected(cardItem.modelData, lineChip.index)
                                    }
                                }
                            }
                        }
                    }

                    RowLayout {
                        spacing: 6

                        CinemaPillButton {
                            visible: cardItem.isCustomItem
                            variant: "circle"; buttonHeight: 28; iconName: "trash"; iconSize: 13
                            backdropSource: gridPane.backdropSource
                            opacity: (cardItem.cardHovered || hovered) ? 0.95 : 0.45
                            ToolTip.visible: hovered; ToolTip.text: "删除自建频道"; Accessible.name: "删除自建频道"
                            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs } }
                            onClicked: gridPane.customChannelRemoved(cardItem.modelData)
                        }

                        Rectangle {
                            Layout.preferredWidth: 30; Layout.preferredHeight: 30; radius: 15
                            color: cardItem.cardHovered ? Theme.accent : Theme.fill
                            border.width: 1; border.color: cardItem.cardHovered ? Theme.accent : Theme.line
                            Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                            IrisIcon {
                                anchors { centerIn: parent; horizontalCenterOffset: 1 }
                                name: "play"; size: 11
                                color: cardItem.cardHovered ? Theme.accentTx : Theme.tx2
                            }
                        }
                    }
                }
            }
        }
    }

    ColumnLayout {
        anchors.centerIn: parent
        width: Math.min(360, parent.width - 32)
        visible: channelGrid.count === 0
        spacing: 10

        IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "search"; size: 24; color: Theme.tx3 }
        Text {
            Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.WordWrap
            color: Theme.tx2; font.pixelSize: Theme.fontLabel
            text: gridPane.channelSearchQuery.trim().length > 0
                ? ("未找到匹配「" + gridPane.channelSearchQuery.trim() + "」的频道")
                : "当前分组暂无可用频道"
        }
        RowLayout {
            visible: gridPane.channelSearchQuery.trim().length > 0
            Layout.alignment: Qt.AlignHCenter
            spacing: 8
            CinemaPillButton {
                visible: gridPane.activeGroupKey !== "all"
                variant: "primary"; buttonHeight: 32; fontSize: Theme.fontCaption
                text: "在全部频道中搜索"
                onClicked: gridPane.searchAllGroupsRequested()
            }
            CinemaPillButton {
                variant: "glass"; buttonHeight: 32; fontSize: Theme.fontCaption; backdropSource: gridPane.backdropSource
                text: "清空搜索"
                onClicked: gridPane.clearSearchRequested()
            }
        }
    }
}
