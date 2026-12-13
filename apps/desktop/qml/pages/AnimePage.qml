pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"
import "." as Pages

Pages.CatalogPage {
    id: animePage
    anime: true
    property bool week: true
    readonly property bool calendarLoading: animePage.presenter.listBusy && animePage.mode === "home" && animePage.presenter.days.length === 0
    readonly property int todayIndex: ((new Date(Date.now() + 8 * 3600000).getUTCDay() + 6) % 7)
    property int dayIndex: todayIndex
    property var picked: ({})
    readonly property var days: [qsTr("周一"), qsTr("周二"), qsTr("周三"), qsTr("周四"), qsTr("周五"), qsTr("周六"), qsTr("周日")]
    readonly property var otherDays: [0, 1, 2, 3, 4, 5, 6].filter(d => d !== todayIndex)
    readonly property var current: picked?.key ? picked : (entries(todayIndex)[0] || rows?.[0] || ({}))
    readonly property string currentId: current.key?.id || ""
    readonly property var inspection: currentId && dossierData.item?.key?.id === currentId && dossierData.item.key.kind === "subject" ? dossierData : ({})
    readonly property var ratingCounts: inspection.ratingCounts || current.ratingCounts || ({})
    readonly property var episodes: inspection.episodes || []
    property int episodeType: 0
    readonly property var episodeGroups: [episodes.filter(ep => ep.epType === 0), episodes.filter(ep => ep.epType === 1)]
    readonly property int activeEpisodeType: episodeGroups[episodeType].length ? episodeType : 1 - episodeType
    readonly property var profile: Object.assign({}, current, inspection.item || ({}), {
        airDate: inspection.airDate || inspection.item?.airDate || current.airDate,
        rank: inspection.rank || inspection.item?.rank || current.rank
    })
    readonly property var topRanked: {
        const list = (rows && rows.length ? rows : []).slice()
        list.sort((a, b) => (a.rank || 9999) - (b.rank || 9999) || (Number(b.rating) || 0) - (Number(a.rating) || 0))
        return list.slice(0, 6)
    }

    function entries(day) {
        const items = presenter.days.find(row => row.weekday === day + 1)?.items || []
        return items.slice().sort((a, b) => (a.airTime || "").localeCompare(b.airTime || ""))
    }
    function inspect(item) { picked = item || ({}) }
    function changeDay(day) { dayIndex = day; inspect(entries(day)[0]) }
    function airLabel(item) { return [item.airTime, item.airDate || item.startDate, metadata(item)].filter(Boolean).join(" · ") }
    function isInspected(item) { return !!item?.key?.id && item.key.id === currentId }

    onCurrentIdChanged: episodeType = 0
    onCurrentChanged: if (!detailOpen && mode === "home") ambient(current)
    onDetailOpenChanged: if (!detailOpen && mode === "home") ambient(current)
    onVisibleChanged: if (visible && !detailOpen && mode === "home") ambient(current)
    onModeChanged: if (mode !== "home") picked = ({})

    component DeskTitle: Label { color: Theme.textPrimary; font.pixelSize: Theme.heading; font.bold: true; elide: Text.ElideRight }
    component DeskCaption: Label { color: Theme.textMuted; font.pixelSize: Theme.small; elide: Text.ElideRight }
    component SectionBar: RowLayout {
        required property string headingText
        property string linkText: ""
        signal linkClicked()
        Layout.fillWidth: true; spacing: 8
        Rectangle { Layout.preferredWidth: 4; Layout.preferredHeight: 15; radius: 2; color: Theme.realmSolid[1] }
        DeskTitle { text: parent.headingText; font.pixelSize: 16; Layout.fillWidth: true }
        LiquidGlassButton { visible: parent.linkText.length > 0; variant: "ghost"; compact: true; iconName: "chevronRight"; text: parent.linkText; ink: Theme.realmFg[1]; onClicked: parent.linkClicked() }
    }
    component CardSurface: Rectangle {
        property bool active: false
        radius: 12; color: active ? Theme.realmTint[1] : (cardHover.hovered ? Theme.cardHoverBg : Theme.cardBg)
        border.width: 1; border.color: active ? Theme.realmRim[1] : Theme.borderSubtle
        HoverHandler { id: cardHover }
    }
    component AnimeThumb: Rectangle {
        id: thumbBox
        property url imageUrl: ""
        property string fallbackText: ""
        property int cornerRadius: 10
        radius: cornerRadius; clip: true; color: Theme.dark ? "#16171F" : "#DCD9D2"
        gradient: Gradient {
            GradientStop { position: 0.0; color: Theme.dark ? "#25202D" : "#E5E2DC" }
            GradientStop { position: 1.0; color: Theme.dark ? "#13141B" : "#D1CEC7" }
        }
        Image { anchors.fill: parent; source: thumbBox.imageUrl; fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(280, 280); visible: status === Image.Ready }
        Label { anchors.centerIn: parent; width: parent.width - 10; visible: thumbBox.imageUrl.toString() === ""; text: thumbBox.fallbackText; color: Theme.textMuted; font.pixelSize: 10; horizontalAlignment: Text.AlignHCenter; maximumLineCount: 2; wrapMode: Text.Wrap; elide: Text.ElideRight }
    }
    component BangumiStats: ColumnLayout {
        id: stats
        property int barHeight: 54
        readonly property var counts: animePage.ratingCounts
        readonly property var votes: Object.values(counts).map(Number)
        readonly property real peak: Math.max(1, ...votes)
        readonly property real total: votes.reduce((sum, count) => sum + count, 0)
        spacing: 5
        DeskCaption {
            Layout.fillWidth: true
            text: [animePage.profile.rank ? qsTr("Rank #%1").arg(animePage.profile.rank) : "",
                stats.votes.length ? qsTr("%1 人评分").arg(stats.total.toLocaleString(Qt.locale(), 'f', 0)) : qsTr("Bangumi 评分分布")].filter(Boolean).join(" · ")
        }
        RowLayout {
            Layout.fillWidth: true; Layout.preferredHeight: stats.barHeight; visible: stats.votes.length > 0; spacing: 3
            Repeater {
                model: 10
                delegate: ColumnLayout {
                    id: bar
                    required property int index
                    readonly property int star: 10 - index
                    readonly property real votes: Number(stats.counts[star] || 0)
                    Layout.fillWidth: true; Layout.fillHeight: true; spacing: 2
                    Accessible.name: qsTr("%1 ★ · %2 票").arg(star).arg(votes)
                    Item {
                        Layout.fillWidth: true; Layout.fillHeight: true
                        Rectangle { anchors.bottom: parent.bottom; width: parent.width; height: Math.max(3, parent.height * bar.votes / stats.peak); radius: 3; color: Theme.realmSolid[1] }
                    }
                    DeskCaption { Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; text: String(bar.star); font.pixelSize: 10 }
                    HoverHandler { id: barHover }
                    ToolTip.visible: barHover.hovered; ToolTip.text: bar.Accessible.name
                }
            }
        }
        Label {
            Layout.fillWidth: true; wrapMode: Text.Wrap; maximumLineCount: 2; elide: Text.ElideRight
            visible: !stats.votes.length; color: Theme.realmFg[1]; font.pixelSize: Theme.small
            text: [animePage.metadata(animePage.profile), (animePage.inspection.genres || []).slice(0, 4).join(" / ")].filter(Boolean).join(" · ") || qsTr("暂无评分分布样本")
        }
        RowLayout {
            Layout.fillWidth: true; spacing: 5; visible: animePage.episodeGroups.some(group => group.length > 0)
            Repeater {
                model: ["EP", "SP"]
                delegate: LiquidGlassButton {
                    required property int index; required property string modelData
                    readonly property int episodeCount: animePage.episodeGroups[index].length
                    compact: true; enabled: episodeCount > 0; selected: index === animePage.activeEpisodeType
                    text: modelData + " · " + episodeCount; onClicked: animePage.episodeType = index
                }
            }
        }
        ListView {
            Layout.fillWidth: true; Layout.preferredHeight: 30; visible: !!model?.length
            orientation: ListView.Horizontal; clip: true; spacing: 4; reuseItems: true; cacheBuffer: 95
            model: animePage.episodeGroups[animePage.activeEpisodeType]
            delegate: LiquidGlassButton {
                required property var modelData
                readonly property string epTitle: modelData.nameCn || modelData.name || ""
                compact: true; text: (modelData.epType === 0 ? "EP " : "SP ") + (modelData.ep ?? modelData.sort)
                accessibleName: [text, epTitle].filter(Boolean).join(" · ")
                ToolTip.visible: hovered; ToolTip.text: [epTitle, modelData.airDate, modelData.duration].filter(Boolean).join(" · ")
                onClicked: animePage.findSources(animePage.current.title)
            }
        }
    }

    landing: Component {
        Flickable {
            id: scroller
            clip: true; contentWidth: width; contentHeight: desk.implicitHeight + 16
            ScrollBar.vertical: ScrollBar {}
            ColumnLayout {
                id: desk
                width: scroller.width - 10; spacing: 18

                RowLayout {
                    Layout.fillWidth: true; spacing: 12
                    MacSegment { model: [qsTr("7 日全景放送"), qsTr("今日时间轴")]; currentIndex: animePage.week ? 0 : 1; onActivated: idx => animePage.week = (idx === 0) }
                    DeskCaption { Layout.fillWidth: true; text: qsTr("点击番剧条目，实时展开 Bangumi 评分分布与简介") }
                    BusyIndicator { running: animePage.presenter.listBusy && animePage.mode === "home" && !animePage.detailOpen; visible: running; implicitWidth: 24; implicitHeight: 24 }
                    LiquidGlassButton { variant: "accent"; compact: true; iconName: "filter"; text: qsTr("番剧多维筛选"); onClicked: animePage.selectMode("browse") }
                }

                // 7-day Panorama Desk (.d-cal-desk)
                RowLayout {
                    Layout.fillWidth: true; Layout.preferredHeight: 500; spacing: 14; visible: animePage.week
                    LiquidGlassPanel {
                        Layout.preferredWidth: 274; Layout.fillHeight: true; tier: "slab"; radius: 20; accentBorder: true; shadow: false
                        ColumnLayout {
                            anchors.fill: parent; anchors.margins: 12; spacing: 8
                            RowLayout {
                                Layout.fillWidth: true
                                DeskTitle { text: qsTr("今日放送 · ") + animePage.days[animePage.todayIndex]; color: Theme.realmFg[1]; font.pixelSize: Theme.body; Layout.fillWidth: true }
                                Label { visible: !animePage.calendarLoading; text: qsTr("%1 部").arg(animePage.entries(animePage.todayIndex).length); font.pixelSize: 11; font.bold: true; color: Theme.realmFg[1]; leftPadding: 8; rightPadding: 8; topPadding: 2; bottomPadding: 2; background: Rectangle { radius: Theme.radiusPill; color: Theme.realmTint[1] } }
                            }
                            Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.borderSubtle }
                            DeskCaption { visible: !animePage.calendarLoading && !animePage.entries(animePage.todayIndex).length; text: qsTr("今日暂无更新条目") }
                            SkeletonGrid { visible: animePage.calendarLoading; count: 4; blockHeight: 50 }
                            ListView {
                                visible: !animePage.calendarLoading
                                Layout.fillWidth: true; Layout.fillHeight: true; clip: true; spacing: 7; reuseItems: true; cacheBuffer: 160
                                model: animePage.entries(animePage.todayIndex)
                                ScrollBar.vertical: ScrollBar {}
                                delegate: CardSurface {
                                    id: todayCard
                                    required property var modelData
                                    active: animePage.isInspected(modelData); width: ListView.view.width; height: 84
                                    TapHandler {
                                        acceptedButtons: Qt.LeftButton | Qt.RightButton
                                        onTapped: (p, b) => b === Qt.RightButton ? animePage.showMenu(todayCard, todayCard.modelData, p.position.x, p.position.y) : (animePage.dayIndex = animePage.todayIndex, animePage.inspect(todayCard.modelData))
                                        onDoubleTapped: animePage.openEntry(todayCard.modelData)
                                    }
                                    RowLayout {
                                        anchors.fill: parent; anchors.margins: 7; spacing: 9
                                        AnimeThumb { Layout.preferredWidth: 52; Layout.preferredHeight: 70; cornerRadius: 8; imageUrl: todayCard.modelData.posterUrl || animePage.art(todayCard.modelData); fallbackText: todayCard.modelData.title || "" }
                                        ColumnLayout {
                                            Layout.fillWidth: true; spacing: 3
                                            Label { Layout.fillWidth: true; text: todayCard.modelData.title || ""; color: Theme.textPrimary; font.pixelSize: 13; font.bold: true; elide: Text.ElideRight }
                                            Label { Layout.fillWidth: true; color: Theme.realmFg[1]; font.pixelSize: 11; font.bold: true; elide: Text.ElideRight; text: [todayCard.modelData.airTime, todayCard.modelData.rating != null ? "★ " + Number(todayCard.modelData.rating).toFixed(1) : ""].filter(Boolean).join(" · ") || qsTr("今日放送") }
                                            DeskCaption { Layout.fillWidth: true; text: animePage.metadata(todayCard.modelData) || todayCard.modelData.studio || ""; font.pixelSize: 11 }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ColumnLayout {
                        Layout.fillWidth: true; Layout.fillHeight: true; spacing: 12
                        RowLayout {
                            Layout.fillWidth: true; Layout.fillHeight: true; spacing: 8
                            Repeater {
                                model: animePage.otherDays
                                delegate: LiquidGlassPanel {
                                    id: dayCol
                                    required property int modelData
                                    readonly property var dayItems: animePage.entries(modelData)
                                    Layout.fillWidth: true; Layout.fillHeight: true; Layout.minimumWidth: 96
                                    tier: "slab"; radius: 16; shadow: false; accentBorder: animePage.dayIndex === modelData
                                    ColumnLayout {
                                        anchors.fill: parent; anchors.margins: 8; spacing: 6
                                        RowLayout {
                                            Layout.fillWidth: true
                                            DeskTitle { text: animePage.days[dayCol.modelData]; font.pixelSize: 13; color: animePage.dayIndex === dayCol.modelData ? Theme.realmFg[1] : Theme.textPrimary; Layout.fillWidth: true }
                                            DeskCaption { visible: !animePage.calendarLoading; text: qsTr("%1部").arg(dayCol.dayItems.length); font.pixelSize: 10 }
                                        }
                                        Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.borderSubtle }
                                        SkeletonGrid { visible: animePage.calendarLoading; count: 3; blockHeight: 40 }
                                        ListView {
                                            visible: !animePage.calendarLoading
                                            Layout.fillWidth: true; Layout.fillHeight: true; clip: true; spacing: 6; reuseItems: true; cacheBuffer: 120
                                            model: dayCol.dayItems
                                            delegate: CardSurface {
                                                id: cell
                                                required property var modelData
                                                active: animePage.isInspected(modelData); width: ListView.view.width; height: Math.round(width * 9 / 16) + 46; radius: 10
                                                TapHandler {
                                                    acceptedButtons: Qt.LeftButton | Qt.RightButton
                                                    onTapped: (p, b) => b === Qt.RightButton ? animePage.showMenu(cell, cell.modelData, p.position.x, p.position.y) : (animePage.dayIndex = dayCol.modelData, animePage.inspect(cell.modelData))
                                                    onDoubleTapped: animePage.openEntry(cell.modelData)
                                                }
                                                ColumnLayout {
                                                    anchors.fill: parent; anchors.margins: 5; spacing: 3
                                                    AnimeThumb { Layout.fillWidth: true; Layout.fillHeight: true; cornerRadius: 7; imageUrl: animePage.art(cell.modelData); fallbackText: cell.modelData.title || "" }
                                                    Label { Layout.fillWidth: true; text: cell.modelData.title || ""; color: Theme.textPrimary; font.pixelSize: 11; font.bold: true; elide: Text.ElideRight }
                                                    RowLayout {
                                                        Layout.fillWidth: true; spacing: 4
                                                        DeskCaption { Layout.fillWidth: true; text: cell.modelData.airTime || ""; font.pixelSize: 10 }
                                                        Label { visible: cell.modelData.rating != null; font.pixelSize: 10; font.bold: true; color: Theme.realmFg[1]; text: cell.modelData.rating != null ? "★" + Number(cell.modelData.rating).toFixed(1) : "" }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        LiquidGlassPanel {
                            Layout.fillWidth: true; Layout.preferredHeight: 206
                            visible: !!animePage.current.title; tier: "slab"; radius: 20; shadow: false
                            RowLayout {
                                anchors.fill: parent; anchors.margins: 14; spacing: 14
                                AnimeThumb { Layout.preferredWidth: 112; Layout.preferredHeight: 160; cornerRadius: 12; imageUrl: animePage.current.posterUrl || animePage.art(animePage.current); fallbackText: animePage.current.title || "" }
                                ColumnLayout {
                                    Layout.fillWidth: true; Layout.fillHeight: true; spacing: 5
                                    RowLayout {
                                        Layout.fillWidth: true; spacing: 8
                                        Label { text: qsTr("BANGUMI 番剧检视"); font.pixelSize: 11; font.bold: true; color: Theme.realmFg[1]; leftPadding: 7; rightPadding: 7; topPadding: 2; bottomPadding: 2; background: Rectangle { radius: 6; color: Theme.realmTint[1] } }
                                        DeskCaption { Layout.fillWidth: true; text: animePage.airLabel(animePage.profile) }
                                    }
                                    DeskTitle { Layout.fillWidth: true; text: animePage.current.title || "" }
                                    Label { Layout.fillWidth: true; Layout.fillHeight: true; color: Theme.textSecondary; font.pixelSize: Theme.small; text: animePage.inspection.overview || animePage.current.overview || qsTr("暂无简介，仍可直接点击右侧按钮跨站找源。"); maximumLineCount: 2; wrapMode: Text.Wrap; elide: Text.ElideRight }
                                    RowLayout {
                                        spacing: 7
                                        LiquidGlassButton { text: qsTr("全站搜源"); compact: true; iconName: "search"; variant: "accent"; onClicked: animePage.findSources(animePage.current.title) }
                                        LiquidGlassButton { text: qsTr("完整档案"); compact: true; onClicked: animePage.openEntry(animePage.current) }
                                        LiquidGlassButton { compact: true; variant: "orb"; selected: animePage.isFavorite(animePage.current); iconName: selected ? "heartFilled" : "heart"; accessibleName: selected ? qsTr("取消收藏") : qsTr("收藏番剧"); onClicked: animePage.toggleFavorite(animePage.current) }
                                    }
                                }
                                BangumiStats { Layout.preferredWidth: 256; Layout.fillHeight: true; barHeight: 54 }
                            }
                        }
                    }
                }

                // Daily Timeline Workbench (.d-anime-workbench)
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 12; visible: !animePage.week
                    Flow {
                        Layout.fillWidth: true; spacing: 6
                        Repeater {
                            model: 7
                            delegate: LiquidGlassButton { required property int index; compact: true; selected: animePage.dayIndex === index; text: animePage.days[index] + (index === animePage.todayIndex ? qsTr("·今日") : "") + (animePage.calendarLoading ? "" : " (" + animePage.entries(index).length + ")"); onClicked: animePage.changeDay(index) }
                        }
                    }
                    RowLayout {
                        Layout.fillWidth: true; spacing: 14
                        ColumnLayout {
                            Layout.fillWidth: true; Layout.alignment: Qt.AlignTop; spacing: 8
                            DeskCaption { visible: !animePage.calendarLoading && !animePage.entries(animePage.dayIndex).length; text: qsTr("当天暂无放送条目") }
                            SkeletonGrid { visible: animePage.calendarLoading; count: 4; blockHeight: 62 }
                            Repeater {
                                model: animePage.entries(animePage.dayIndex)
                                delegate: RowLayout {
                                    id: timeRow
                                    required property var modelData
                                    Layout.fillWidth: true; spacing: 10
                                    ColumnLayout {
                                        Layout.preferredWidth: 62; Layout.fillHeight: true; spacing: 4
                                        Label { Layout.alignment: Qt.AlignHCenter; text: timeRow.modelData.airTime || "23:00"; color: Theme.realmFg[1]; font.pixelSize: 12; font.bold: true }
                                        Rectangle { Layout.alignment: Qt.AlignHCenter; Layout.preferredWidth: 8; Layout.preferredHeight: 8; radius: 4; color: Theme.realmSolid[1] }
                                        Rectangle { Layout.alignment: Qt.AlignHCenter; Layout.preferredWidth: 2; Layout.fillHeight: true; Layout.minimumHeight: 20; color: Theme.borderSubtle }
                                    }
                                    LiquidGlassPanel {
                                        Layout.fillWidth: true; Layout.preferredHeight: 74; tier: "slab"; radius: 14; shadow: false; interactive: true
                                        accentBorder: animePage.isInspected(timeRow.modelData)
                                        TapHandler {
                                            acceptedButtons: Qt.LeftButton | Qt.RightButton
                                            onTapped: (p, b) => b === Qt.RightButton ? animePage.showMenu(timeRow, timeRow.modelData, p.position.x, p.position.y) : animePage.inspect(timeRow.modelData)
                                        }
                                        RowLayout {
                                            anchors.fill: parent; anchors.margins: 10; spacing: 10
                                            AnimeThumb { Layout.preferredWidth: 88; Layout.preferredHeight: 50; cornerRadius: 8; imageUrl: animePage.art(timeRow.modelData); fallbackText: timeRow.modelData.title || "" }
                                            ColumnLayout {
                                                Layout.fillWidth: true; spacing: 2
                                                DeskTitle { Layout.fillWidth: true; text: timeRow.modelData.title || ""; font.pixelSize: Theme.body }
                                                DeskCaption { Layout.fillWidth: true; text: animePage.airLabel(timeRow.modelData) || qsTr("Bangumi 词条") }
                                            }
                                            LiquidGlassButton { text: qsTr("搜源"); variant: "accent"; compact: true; onClicked: animePage.findSources(timeRow.modelData.title) }
                                            LiquidGlassButton { text: qsTr("档案"); compact: true; onClicked: animePage.openEntry(timeRow.modelData) }
                                        }
                                    }
                                }
                            }
                        }
                        LiquidGlassPanel {
                            Layout.preferredWidth: 332; Layout.alignment: Qt.AlignTop; implicitHeight: dayInspector.implicitHeight + 28
                            visible: !!animePage.current.title; tier: "slab"; radius: 20; shadow: false
                            ColumnLayout {
                                id: dayInspector
                                anchors.fill: parent; anchors.margins: 14; spacing: 10
                                DeskCaption { text: qsTr("BANGUMI 番剧检视"); color: Theme.realmFg[1]; font.bold: true }
                                RowLayout {
                                    Layout.fillWidth: true; spacing: 10
                                    AnimeThumb { Layout.preferredWidth: 72; Layout.preferredHeight: 102; cornerRadius: 10; imageUrl: animePage.current.posterUrl || animePage.art(animePage.current); fallbackText: animePage.current.title || "" }
                                    ColumnLayout {
                                        Layout.fillWidth: true; spacing: 4
                                        DeskTitle { Layout.fillWidth: true; text: animePage.current.title || ""; font.pixelSize: 16 }
                                        DeskCaption { Layout.fillWidth: true; text: animePage.airLabel(animePage.profile) }
                                        RowLayout {
                                            spacing: 6
                                            LiquidGlassButton { text: qsTr("全站搜源"); compact: true; iconName: "search"; variant: "accent"; onClicked: animePage.findSources(animePage.current.title) }
                                            LiquidGlassButton { compact: true; variant: "orb"; selected: animePage.isFavorite(animePage.current); iconName: selected ? "heartFilled" : "heart"; onClicked: animePage.toggleFavorite(animePage.current) }
                                        }
                                    }
                                }
                                Label { Layout.fillWidth: true; color: Theme.textSecondary; font.pixelSize: Theme.small; text: animePage.inspection.overview || animePage.current.overview || qsTr("暂无简介，仍可直接跨站找源。"); maximumLineCount: 3; wrapMode: Text.Wrap; elide: Text.ElideRight }
                                BangumiStats { Layout.fillWidth: true; barHeight: 62 }
                            }
                        }
                    }
                }

                // Continue Watching Anime
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 10; visible: animePage.presenter.watching.length > 0
                    SectionBar { headingText: qsTr("追番继续观看") }
                    ListView {
                        Layout.fillWidth: true; Layout.preferredHeight: 162; orientation: ListView.Horizontal; spacing: 12; clip: true
                        model: animePage.presenter.watching; ScrollBar.horizontal: ScrollBar {}
                        delegate: ItemCard {
                            required property var modelData; width: 224; height: 158; wide: true; entry: modelData; accent: Theme.realmFg[1]
                            thumbnail: animePage.shell ? animePage.shell.records.thumbnail(modelData) : ""
                            detail: [subtitle, mediaPosition > 0 ? qsTr("%1 分钟").arg(Math.floor(mediaPosition / 60000)) : ""].filter(Boolean).join(" · ")
                            onClicked: animePage.resume(modelData)
                        }
                    }
                }

                // Bangumi Top Ranked Strip
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 10; visible: animePage.topRanked.length > 0
                    SectionBar { headingText: qsTr("Bangumi 当季高分排行榜 TOP"); linkText: qsTr("按季度 / 题材筛选"); onLinkClicked: animePage.selectMode("browse") }
                    GridLayout {
                        Layout.fillWidth: true; columns: 3; columnSpacing: 12; rowSpacing: 12
                        Repeater {
                            model: animePage.topRanked
                            delegate: LiquidGlassPanel {
                                id: rankCard
                                required property var modelData; required property int index
                                Layout.fillWidth: true; Layout.preferredHeight: 106; tier: "slab"; radius: 18; shadow: false; interactive: true
                                TapHandler { onTapped: animePage.inspect(rankCard.modelData) }
                                RowLayout {
                                    anchors.fill: parent; anchors.margins: 11; spacing: 10
                                    Label { Layout.preferredWidth: 30; horizontalAlignment: Text.AlignHCenter; font.pixelSize: 22; font.bold: true; text: String(rankCard.index + 1).padStart(2, "0"); color: rankCard.index === 0 ? "#F5C469" : rankCard.index === 1 ? "#CBD5E1" : rankCard.index === 2 ? "#FDBA74" : Theme.textMuted }
                                    AnimeThumb { Layout.preferredWidth: 56; Layout.preferredHeight: 82; cornerRadius: 9; imageUrl: rankCard.modelData.posterUrl || animePage.art(rankCard.modelData); fallbackText: rankCard.modelData.title || "" }
                                    ColumnLayout {
                                        Layout.fillWidth: true; spacing: 3
                                        DeskTitle { Layout.fillWidth: true; text: rankCard.modelData.title || ""; font.pixelSize: Theme.body }
                                        Label { Layout.fillWidth: true; color: Theme.realmFg[1]; font.pixelSize: 12; font.bold: true; elide: Text.ElideRight; text: [rankCard.modelData.rating != null ? "★ " + Number(rankCard.modelData.rating).toFixed(1) : "", rankCard.modelData.rank ? "Rank #" + rankCard.modelData.rank : ""].filter(Boolean).join(" · ") || animePage.metadata(rankCard.modelData) }
                                        RowLayout {
                                            spacing: 5
                                            LiquidGlassButton { text: qsTr("搜源"); variant: "accent"; compact: true; onClicked: animePage.findSources(rankCard.modelData.title) }
                                            LiquidGlassButton { text: qsTr("档案"); compact: true; onClicked: animePage.openEntry(rankCard.modelData) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
