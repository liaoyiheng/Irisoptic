pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import Irisoptic.Desktop
import Irisoptic.Core 1.0

ColumnLayout {
    id: root

    property var seasons: []
    property var seasonDetail: null
    property int selectedSeasonNumber: -1
    property bool loading: false
    property string showTitle: ""

    signal seasonSelected(int seasonNumber)
    signal searchSeason(string query)

    readonly property var activeSeasonSummary: {
        var list = root.seasons || []
        for (var i = 0; i < list.length; ++i) {
            if (Number(list[i].season_number) === root.selectedSeasonNumber) return list[i]
        }
        return list.length > 0 ? list[0] : null
    }
    readonly property var episodeList: (root.seasonDetail && root.seasonDetail.episodes) ? root.seasonDetail.episodes : []
    readonly property string displaySeasonName: (root.seasonDetail && root.seasonDetail.name) ? String(root.seasonDetail.name) : ((root.activeSeasonSummary && root.activeSeasonSummary.name) ? String(root.activeSeasonSummary.name) : (root.selectedSeasonNumber >= 0 ? ("第 " + root.selectedSeasonNumber + " 季") : "剧集分季"))
    readonly property string displaySeasonPoster: {
        var raw = (root.seasonDetail && root.seasonDetail.poster_url) ? String(root.seasonDetail.poster_url) : ((root.activeSeasonSummary && root.activeSeasonSummary.poster_url) ? String(root.activeSeasonSummary.poster_url) : "")
        return raw.length > 0 ? CoreBridge.posterImageUrl(raw) : ""
    }
    readonly property string displaySeasonOverview: {
        if (root.seasonDetail && root.seasonDetail.overview && String(root.seasonDetail.overview).trim().length > 0) return String(root.seasonDetail.overview).trim()
        if (root.activeSeasonSummary && root.activeSeasonSummary.overview && String(root.activeSeasonSummary.overview).trim().length > 0) return String(root.activeSeasonSummary.overview).trim()
        return "暂无本季简介。"
    }
    readonly property string displaySeasonYear: {
        var ad = (root.seasonDetail && root.seasonDetail.air_date) ? String(root.seasonDetail.air_date) : ((root.activeSeasonSummary && root.activeSeasonSummary.air_date) ? String(root.activeSeasonSummary.air_date) : "")
        return ad.length >= 4 ? ad.slice(0, 4) : ""
    }
    readonly property real displaySeasonVote: (root.seasonDetail && Number(root.seasonDetail.vote_average || 0) > 0) ? Number(root.seasonDetail.vote_average) : (root.activeSeasonSummary ? Number(root.activeSeasonSummary.vote_average || 0) : 0)
    readonly property int displayEpisodeCount: root.episodeList.length > 0 ? root.episodeList.length : (root.activeSeasonSummary ? Number(root.activeSeasonSummary.episode_count || 0) : 0)

    function padEp(num) {
        var n = Number(num || 0)
        return n < 10 ? ("0" + n) : String(n)
    }

    visible: Boolean(seasons && seasons.length > 0)
    spacing: 16

    RowLayout {
        Layout.fillWidth: true; spacing: 10
        IrisIcon { name: "layers"; size: 16; color: Theme.accent }
        Text { text: "分季与剧集"; color: Theme.tx; font.pixelSize: 20; font.bold: true }
        Text { Layout.fillWidth: true; text: "共 " + (root.seasons ? root.seasons.length : 0) + " 季"; color: Theme.tx3; font.pixelSize: 13; font.features: ({ "tnum": 1 }) }
    }

    Flickable {
        Layout.fillWidth: true; Layout.preferredHeight: 38
        contentWidth: seasonTabRow.implicitWidth; contentHeight: 38; clip: true; boundsBehavior: Flickable.StopAtBounds
        Row {
            id: seasonTabRow; spacing: 8
            Repeater {
                model: root.seasons || []
                delegate: Button {
                    id: sBtn
                    required property var modelData
                    readonly property int sNum: Number(modelData.season_number)
                    readonly property bool active: sNum === root.selectedSeasonNumber
                    implicitHeight: 36; implicitWidth: sLblRow.implicitWidth + 28; padding: 0; hoverEnabled: true
                    onClicked: root.seasonSelected(sBtn.sNum)
                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                    PressScale { target: sBtn; pressed: sBtn.down; hoverScale: 1.03; pressScale: 0.97 }
                    background: Rectangle { radius: 18; color: sBtn.active ? Theme.priBg : (sBtn.hovered ? Theme.fill2 : Theme.fill); border.width: (!Theme.darkMode && !sBtn.active) ? 1 : 0; border.color: Theme.line }
                    contentItem: Item {
                        implicitWidth: sLblRow.implicitWidth; implicitHeight: sLblRow.implicitHeight
                        RowLayout {
                            id: sLblRow; anchors.centerIn: parent; spacing: 6
                            Text { text: String(sBtn.modelData.name || ("第 " + sBtn.sNum + " 季")); color: sBtn.active ? Theme.priTx : Theme.tx; font.pixelSize: 13; font.weight: sBtn.active ? Font.DemiBold : Font.Medium }
                            Text { visible: Number(sBtn.modelData.episode_count || 0) > 0; text: Number(sBtn.modelData.episode_count || 0) + "集"; color: sBtn.active ? Qt.alpha(Theme.priTx, 0.72) : Theme.tx3; font.pixelSize: 11; font.features: ({ "tnum": 1 }) }
                        }
                    }
                }
            }
        }
    }

    Rectangle {
        Layout.fillWidth: true; implicitHeight: summaryRow.implicitHeight + 32
        radius: Theme.radiusXl; color: Theme.bgElev; border.width: 1; border.color: Theme.line
        RowLayout {
            id: summaryRow; anchors.left: parent.left; anchors.right: parent.right; anchors.top: parent.top; anchors.margins: 16; spacing: 18
            Item {
                visible: root.displaySeasonPoster.length > 0; Layout.preferredWidth: 92; Layout.preferredHeight: 138; Layout.alignment: Qt.AlignTop
                Rectangle { anchors.fill: parent; radius: 10; color: Theme.bgElev2 }
                Item {
                    anchors.fill: parent; visible: sPosterImg.status === Image.Ready; layer.enabled: visible
                    layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: sPosterMask }
                    Image { id: sPosterImg; anchors.fill: parent; source: root.displaySeasonPoster; sourceSize: Qt.size(400, 600); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                }
                Rectangle { id: sPosterMask; anchors.fill: parent; radius: 10; color: "#FFFFFF"; antialiasing: true; visible: false; layer.enabled: sPosterImg.status === Image.Ready }
                Rectangle { anchors.fill: parent; radius: 10; color: "transparent"; border.width: 1; border.color: Theme.line }
            }
            ColumnLayout {
                Layout.fillWidth: true; Layout.alignment: Qt.AlignTop; spacing: 8
                RowLayout {
                    Layout.fillWidth: true; spacing: 10
                    Text { text: root.displaySeasonName; color: Theme.tx; font.pixelSize: 18; font.bold: true; elide: Text.ElideRight; Layout.fillWidth: true }
                    CinemaPillButton {
                        variant: "primary"; buttonHeight: 34; fontSize: 13; iconName: "search"; iconSize: 13; leftPadding: 14; rightPadding: 14; text: "搜本季片源"
                        onClicked: { var q = [root.showTitle, root.displaySeasonName].filter(Boolean).join(" ").trim(); if (q.length > 0) root.searchSeason(q) }
                    }
                }
                RowLayout {
                    spacing: 12
                    Text { visible: root.displaySeasonYear.length > 0; text: root.displaySeasonYear; color: Theme.tx2; font.pixelSize: 13; font.features: ({ "tnum": 1 }) }
                    Text { visible: root.displayEpisodeCount > 0; text: root.displayEpisodeCount + " 集"; color: Theme.tx2; font.pixelSize: 13; font.features: ({ "tnum": 1 }) }
                    RowLayout {
                        visible: root.displaySeasonVote > 0; spacing: 4
                        IrisIcon { name: "star"; size: 13; color: Theme.accent }
                        Text { text: root.displaySeasonVote.toFixed(1); color: Theme.accent; font.pixelSize: 13; font.bold: true; font.features: ({ "tnum": 1 }) }
                    }
                }
                Text { Layout.fillWidth: true; text: root.displaySeasonOverview; color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.5; wrapMode: Text.WordWrap }
            }
        }
    }

    Rectangle {
        visible: root.loading; Layout.fillWidth: true; implicitHeight: 68; radius: Theme.radiusLg; color: Theme.bgElev2; border.width: 1; border.color: Theme.line
        RowLayout { anchors.centerIn: parent; spacing: 10; SearchSpinner { width: 16; height: 16 } Text { text: "正在加载本季分集详情..."; color: Theme.tx2; font.pixelSize: 13 } }
    }

    ColumnLayout {
        visible: !root.loading && root.episodeList.length > 0; Layout.fillWidth: true; spacing: 10
        Repeater {
            model: root.episodeList
            delegate: Rectangle {
                id: epCard
                required property var modelData
                readonly property string stillUrl: modelData.still_url ? CoreBridge.posterImageUrl(String(modelData.still_url)) : ""
                readonly property string epTitle: "E" + root.padEp(modelData.episode_number) + " · " + String(modelData.name || ("第 " + modelData.episode_number + " 集"))
                readonly property real epScore: Number(modelData.vote_average || 0)
                readonly property string epDirs: (modelData.directors && modelData.directors.length > 0) ? ("导演: " + modelData.directors.join(" / ")) : ""
                readonly property string epGuests: (modelData.guest_stars && modelData.guest_stars.length > 0) ? ("客串: " + modelData.guest_stars.slice(0, 4).join(" / ")) : ""
                Layout.fillWidth: true; implicitHeight: epRow.implicitHeight + 24; radius: Theme.radiusLg; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                RowLayout {
                    id: epRow; anchors.left: parent.left; anchors.right: parent.right; anchors.top: parent.top; anchors.margins: 12; spacing: 16
                    Item {
                        Layout.preferredWidth: 192; Layout.preferredHeight: 108; Layout.alignment: Qt.AlignTop
                        Rectangle { anchors.fill: parent; radius: 10; color: Theme.bgElev2; IrisIcon { anchors.centerIn: parent; visible: epStill.status !== Image.Ready; name: "film"; size: 22; color: Theme.tx3 } }
                        Item {
                            anchors.fill: parent; visible: epCard.stillUrl.length > 0 && epStill.status === Image.Ready; layer.enabled: visible
                            layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: epStillMask }
                            Image { id: epStill; anchors.fill: parent; source: epCard.stillUrl; sourceSize: Qt.size(480, 270); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                        }
                        Rectangle { id: epStillMask; anchors.fill: parent; radius: 10; color: "#FFFFFF"; antialiasing: true; visible: false; layer.enabled: epStill.status === Image.Ready }
                        Rectangle { anchors.fill: parent; radius: 10; color: "transparent"; border.width: 1; border.color: Theme.line }
                    }
                    ColumnLayout {
                        Layout.fillWidth: true; Layout.alignment: Qt.AlignTop; spacing: 6
                        RowLayout {
                            Layout.fillWidth: true; spacing: 10
                            Text { Layout.fillWidth: true; text: epCard.epTitle; color: Theme.tx; font.pixelSize: 15; font.bold: true; font.features: ({ "tnum": 1 }); elide: Text.ElideRight }
                            RowLayout {
                                visible: epCard.epScore > 0; spacing: 4
                                IrisIcon { name: "star"; size: 12; color: Theme.accent }
                                Text { text: epCard.epScore.toFixed(1); color: Theme.accent; font.pixelSize: 13; font.bold: true; font.features: ({ "tnum": 1 }) }
                            }
                        }
                        RowLayout {
                            spacing: 12
                            Text { visible: Boolean(epCard.modelData.air_date); text: String(epCard.modelData.air_date || ""); color: Theme.tx3; font.pixelSize: 12; font.features: ({ "tnum": 1 }) }
                            Text { visible: Number(epCard.modelData.runtime_minutes || 0) > 0; text: Number(epCard.modelData.runtime_minutes || 0) + " 分钟"; color: Theme.tx3; font.pixelSize: 12; font.features: ({ "tnum": 1 }) }
                        }
                        Text { Layout.fillWidth: true; text: (epCard.modelData.overview && String(epCard.modelData.overview).trim().length > 0) ? String(epCard.modelData.overview).trim() : "暂无单集简介。"; color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.5; wrapMode: Text.WordWrap }
                        Text { visible: epCard.epDirs.length > 0 || epCard.epGuests.length > 0; Layout.fillWidth: true; text: [epCard.epDirs, epCard.epGuests].filter(Boolean).join("   ·   "); color: Theme.tx3; font.pixelSize: 12; wrapMode: Text.WordWrap }
                    }
                }
            }
        }
    }
}
