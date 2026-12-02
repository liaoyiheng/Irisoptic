pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import Irisoptic.Desktop
import Irisoptic.Core 1.0

ColumnLayout {
    id: root

    property var castList: []
    property var crewList: []
    property var backdrops: []
    property var videos: []
    property string creditTab: "cast"

    signal backdropClicked(int index)

    readonly property bool hasCast: Boolean(castList && castList.length > 0)
    readonly property bool hasCrew: Boolean(crewList && crewList.length > 0)
    readonly property var activePeople: (creditTab === "crew" && hasCrew) ? crewList : (hasCast ? castList : (hasCrew ? crewList : []))
    readonly property bool hasPeople: activePeople.length > 0
    readonly property bool hasBackdrops: Boolean(backdrops && backdrops.length > 0)
    readonly property bool hasVideos: Boolean(videos && videos.length > 0)

    visible: hasPeople || hasBackdrops || hasVideos
    spacing: 28

    // 1. Cast & Crew
    ColumnLayout {
        visible: root.hasPeople; Layout.fillWidth: true; spacing: 14
        RowLayout {
            Layout.fillWidth: true; spacing: 12
            RowLayout {
                spacing: 8
                IrisIcon { name: "user"; size: 16; color: Theme.accent }
                Text { text: "演职员阵容"; color: Theme.tx; font.pixelSize: 20; font.bold: true }
            }
            Row {
                spacing: 6; visible: root.hasCast && root.hasCrew
                Repeater {
                    model: [{ key: "cast", label: "主演 (" + (root.castList ? root.castList.length : 0) + ")" }, { key: "crew", label: "主创 (" + (root.crewList ? root.crewList.length : 0) + ")" }]
                    delegate: Button {
                        id: tabBtn
                        required property var modelData
                        readonly property bool active: root.creditTab === modelData.key
                        implicitHeight: 30; implicitWidth: tabTxt.implicitWidth + 24; padding: 0; hoverEnabled: true
                        onClicked: root.creditTab = tabBtn.modelData.key
                        HoverHandler { cursorShape: Qt.PointingHandCursor }
                        PressScale { target: tabBtn; pressed: tabBtn.down; hoverScale: 1.03; pressScale: 0.97 }
                        background: Rectangle { radius: 15; color: tabBtn.active ? Theme.priBg : (tabBtn.hovered ? Theme.fill2 : Theme.fill); border.width: (!Theme.darkMode && !tabBtn.active) ? 1 : 0; border.color: Theme.line }
                        contentItem: Item {
                            implicitWidth: tabTxt.implicitWidth; implicitHeight: tabTxt.implicitHeight
                            Text { id: tabTxt; anchors.centerIn: parent; text: tabBtn.modelData.label; color: tabBtn.active ? Theme.priTx : Theme.tx2; font.pixelSize: 12; font.weight: tabBtn.active ? Font.DemiBold : Font.Medium; font.features: ({ "tnum": 1 }) }
                        }
                    }
                }
            }
            Item { Layout.fillWidth: true }
        }

        ListView {
            Layout.fillWidth: true; Layout.preferredHeight: 242; orientation: ListView.Horizontal; spacing: 14; clip: true; boundsBehavior: Flickable.StopAtBounds
            model: root.activePeople
            delegate: ColumnLayout {
                id: personCard
                required property var modelData
                readonly property string avatarUrl: modelData.profile_url ? CoreBridge.posterImageUrl(String(modelData.profile_url)) : ""
                readonly property int epCount: Number(modelData.episode_count || 0)
                width: 120; spacing: 6
                Item {
                    Layout.preferredWidth: 120; Layout.preferredHeight: 176
                    Rectangle { anchors.fill: parent; radius: 12; color: Theme.bgElev2; IrisIcon { anchors.centerIn: parent; visible: pImg.status !== Image.Ready; name: "user"; size: 28; color: Theme.tx3 } }
                    Item {
                        anchors.fill: parent; visible: personCard.avatarUrl.length > 0 && pImg.status === Image.Ready; layer.enabled: visible
                        layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: pMask }
                        Image { id: pImg; anchors.fill: parent; source: personCard.avatarUrl; sourceSize: Qt.size(240, 360); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                    }
                    Rectangle { id: pMask; anchors.fill: parent; radius: 12; color: "#FFFFFF"; antialiasing: true; visible: false; layer.enabled: pImg.status === Image.Ready }
                    Rectangle { anchors.fill: parent; radius: 12; color: "transparent"; border.width: 1; border.color: Theme.line }
                }
                Text { Layout.fillWidth: true; text: String(personCard.modelData.name || ""); color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                Text { Layout.fillWidth: true; text: String(personCard.modelData.role || personCard.modelData.department || ""); color: Theme.tx2; font.pixelSize: 11; elide: Text.ElideRight }
                Text { visible: personCard.epCount > 0; Layout.fillWidth: true; text: personCard.epCount + " 集"; color: Theme.tx3; font.pixelSize: 11; font.features: ({ "tnum": 1 }) }
            }
        }
    }

    // 2. Backdrops Gallery
    ColumnLayout {
        visible: root.hasBackdrops; Layout.fillWidth: true; spacing: 14
        RowLayout {
            Layout.fillWidth: true; spacing: 8
            IrisIcon { name: "film"; size: 16; color: Theme.accent }
            Text { text: "高清剧照画廊"; color: Theme.tx; font.pixelSize: 20; font.bold: true }
            Text { text: "· 点击查看大图 (" + (root.backdrops ? root.backdrops.length : 0) + ")"; color: Theme.tx3; font.pixelSize: 13; font.features: ({ "tnum": 1 }) }
            Item { Layout.fillWidth: true }
        }
        ListView {
            Layout.fillWidth: true; Layout.preferredHeight: 152; orientation: ListView.Horizontal; spacing: 14; clip: true; boundsBehavior: Flickable.StopAtBounds
            model: root.backdrops || []
            delegate: Item {
                id: bdCard
                required property var modelData
                required property int index
                readonly property string thumbUrl: modelData.thumb_url ? CoreBridge.posterImageUrl(String(modelData.thumb_url)) : ""
                width: 264; height: 148
                PressScale { target: bdCard; pressed: bdMouse.pressed; hoverScale: 1.02; pressScale: 0.98 }
                Rectangle { anchors.fill: parent; radius: 12; color: Theme.bgElev2 }
                Item {
                    anchors.fill: parent; visible: bdCard.thumbUrl.length > 0 && bdImg.status === Image.Ready; layer.enabled: visible
                    layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: bdMask }
                    Image { id: bdImg; anchors.fill: parent; source: bdCard.thumbUrl; sourceSize: Qt.size(480, 270); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                }
                Rectangle { id: bdMask; anchors.fill: parent; radius: 12; color: "#FFFFFF"; antialiasing: true; visible: false; layer.enabled: bdImg.status === Image.Ready }
                Rectangle { anchors.fill: parent; radius: 12; color: "transparent"; border.width: 1; border.color: bdMouse.containsMouse ? Theme.accent : Theme.line }
                Rectangle {
                    visible: bdMouse.containsMouse; anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.margins: 10; width: 28; height: 28; radius: 14; color: "#99090A0E"
                    IrisIcon { anchors.centerIn: parent; name: "full"; size: 13; color: "#FFFFFF" }
                }
                MouseArea { id: bdMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: root.backdropClicked(bdCard.index) }
            }
        }
    }

    // 3. Videos / Trailers
    ColumnLayout {
        visible: root.hasVideos; Layout.fillWidth: true; spacing: 14
        RowLayout {
            Layout.fillWidth: true; spacing: 8
            IrisIcon { name: "play"; size: 15; color: Theme.accent }
            Text { text: "预告与花絮"; color: Theme.tx; font.pixelSize: 20; font.bold: true }
            Text { text: "· 外部播放 (" + (root.videos ? root.videos.length : 0) + ")"; color: Theme.tx3; font.pixelSize: 13; font.features: ({ "tnum": 1 }) }
            Item { Layout.fillWidth: true }
        }
        ListView {
            Layout.fillWidth: true; Layout.preferredHeight: 204; orientation: ListView.Horizontal; spacing: 14; clip: true; boundsBehavior: Flickable.StopAtBounds
            model: root.videos || []
            delegate: ColumnLayout {
                id: vidCard
                required property var modelData
                readonly property string thumbUrl: modelData.thumb_url ? CoreBridge.posterImageUrl(String(modelData.thumb_url)) : ""
                readonly property string targetUrl: String(modelData.url || "")
                width: 256; spacing: 8
                Item {
                    Layout.preferredWidth: 256; Layout.preferredHeight: 144
                    PressScale { target: vidCard; pressed: vidMouse.pressed; hoverScale: 1.02; pressScale: 0.98 }
                    Rectangle { anchors.fill: parent; radius: 12; color: Theme.bgElev2 }
                    Item {
                        anchors.fill: parent; visible: vidCard.thumbUrl.length > 0 && vidImg.status === Image.Ready; layer.enabled: visible
                        layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: vidMask }
                        Image { id: vidImg; anchors.fill: parent; source: vidCard.thumbUrl; sourceSize: Qt.size(480, 270); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                    }
                    Rectangle { id: vidMask; anchors.fill: parent; radius: 12; color: "#FFFFFF"; antialiasing: true; visible: false; layer.enabled: vidImg.status === Image.Ready }
                    Rectangle { anchors.fill: parent; radius: 12; color: "#38090A0E"; border.width: 1; border.color: vidMouse.containsMouse ? Theme.accent : Theme.line }
                    Rectangle {
                        anchors.centerIn: parent; width: 42; height: 42; radius: 21; color: vidMouse.containsMouse ? Theme.accent : "#B8090A0E"; border.width: 1; border.color: "#4DFFFFFF"
                        IrisIcon { anchors.centerIn: parent; name: "play"; size: 16; color: vidMouse.containsMouse ? Theme.accentTx : "#FFFFFF" }
                    }
                    Rectangle {
                        anchors.left: parent.left; anchors.top: parent.top; anchors.margins: 10; implicitHeight: 22; implicitWidth: vBadgeTxt.implicitWidth + 14; radius: 6; color: "#A8090A0E"
                        Text { id: vBadgeTxt; anchors.centerIn: parent; text: String(vidCard.modelData.video_type || "Trailer") + (vidCard.modelData.official ? " · 官方" : ""); color: "#FFFFFF"; font.pixelSize: 11; font.weight: Font.Medium }
                    }
                    MouseArea { id: vidMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: if (vidCard.targetUrl.length > 0) Qt.openUrlExternally(vidCard.targetUrl) }
                }
                Text { Layout.fillWidth: true; text: String(vidCard.modelData.name || "官方预告片"); color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                Text { Layout.fillWidth: true; text: String(vidCard.modelData.site || "YouTube"); color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
            }
        }
    }
}
