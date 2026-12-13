pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"
import "." as Pages

Pages.CatalogPage {
    id: drama
    anime: false
    property int heroIndex: 0
    readonly property var heroRows: rows.filter(item => item.key?.kind !== "person").slice(0, 4)
    readonly property var trending: rows.slice(0, 4)
    readonly property var featured: rows.slice(rows.length > 7 ? 4 : 0, rows.length > 7 ? 8 : 4)
    readonly property var curated: rows.length > 4 ? rows.slice(4) : rows
    readonly property var hero: heroRows[heroIndex] || heroRows[0] || ({})
    readonly property var heroHistory: matchingHistory(hero)
    readonly property bool initialLoading: !drama.presenter.needsKey && drama.presenter.listBusy && drama.presenter.items.length === 0

    function matchingHistory(item) {
        if (!item?.title || !presenter.watching?.length) return null
        const id = item.key?.id ? String(item.key.id) : ""
        return presenter.watching.find(h => (id && String(h.workId || h.key?.id || "") === id) || h.title === item.title) || null
    }
    function historyActions(record) {
        return [{text: qsTr("继续观看"), icon: "play", action: () => drama.resume(record)},
            {text: qsTr("查看全部历史"), icon: "bookmark", action: () => { if (drama.shell) drama.shell.showRecords() }},
            {text: qsTr("移出观看历史"), icon: "trash", action: () => { if (drama.shell) drama.shell.records.removeHistory(record) }}]
    }
    function openDiscoverPreset(mediaKind, genreId) {
        drama.kind = mediaKind || "movie"
        drama.filters = [genreId || "", "", "", ""]
        drama.selectMode("browse")
    }
    onHeroChanged: if (mode === "home" && !detailOpen) ambient(hero)
    onVisibleChanged: if (visible && mode === "home" && !detailOpen) ambient(hero)
    onDetailOpenChanged: if (!detailOpen && mode === "home") ambient(hero)
    Timer {
        running: drama.visible && drama.mode === "home" && !drama.detailOpen && !Theme.reducedMotion && drama.heroRows.length > 1
        repeat: true; interval: 9500
        onTriggered: drama.heroIndex = (drama.heroIndex + 1) % drama.heroRows.length
    }
    component DeckSectionHead: RowLayout {
        id: head
        required property string text
        spacing: 8; Layout.fillWidth: true
        Rectangle { Layout.preferredWidth: 3; Layout.preferredHeight: 16; radius: 2; color: Theme.accentSolid }
        Label { text: head.text; color: Theme.textPrimary; font.pixelSize: 18; font.bold: true; Layout.fillWidth: true }
    }
    landing: Component {
        Item {
            Flickable {
                id: homeFlick
                anchors.fill: parent
                clip: true; contentWidth: homeFlick.width; contentHeight: homeCol.implicitHeight + 18
                boundsBehavior: Flickable.StopAtBounds
                ScrollBar.vertical: ScrollBar {}
                ColumnLayout {
                id: homeCol
                width: Math.max(0, homeFlick.width - 12); spacing: 20

                // 1. Asymmetric Desktop Command Deck: Hero Spotlight + Continue-Watching Queue
                RowLayout {
                    Layout.fillWidth: true; Layout.preferredHeight: 274; spacing: 14
                    Rectangle {
                        Layout.fillWidth: true; Layout.preferredHeight: 274; Layout.minimumWidth: 380
                        radius: 22; color: "#101116"; clip: true
                        Image {
                            anchors.fill: parent; fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(1200, 675)
                            source: drama.art(drama.hero)
                            opacity: status === Image.Ready ? (drama.hero.backdropUrl ? 1 : 0.72) : 0
                            Behavior on opacity { NumberAnimation { duration: Theme.durBase; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeCinema } }
                        }
                        Rectangle {
                            anchors.fill: parent
                            gradient: Gradient {
                                orientation: Gradient.Horizontal
                                GradientStop { position: 0.0; color: "#E808090D" }
                                GradientStop { position: 0.48; color: "#8F08090D" }
                                GradientStop { position: 1.0; color: "#2408090D" }
                            }
                        }
                        Rectangle {
                            anchors.fill: parent
                            gradient: Gradient {
                                GradientStop { position: 0.0; color: "#1A08090D" }
                                GradientStop { position: 1.0; color: "#C408090D" }
                            }
                        }
                        Rectangle { anchors.fill: parent; radius: 22; color: "transparent"; border.width: 1; border.color: Theme.white(0.10) }
                        Column {
                            anchors.left: parent.left; anchors.bottom: parent.bottom; anchors.margins: 24; spacing: 10
                            visible: drama.initialLoading
                            SkeletonBlock { width: 220; height: 32 }
                            SkeletonBlock { width: 144; height: 14 }
                            Row {
                                spacing: 10
                                SkeletonBlock { width: 106; height: 32; radius: 16 }
                                SkeletonBlock { width: 84; height: 32; radius: 16 }
                            }
                        }
                        ColumnLayout {
                            anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.margins: 24; spacing: 6
                            visible: !drama.initialLoading
                            Label {
                                Layout.fillWidth: true; text: (drama.hero.originalTitle || qsTr("TMDB FEATURED")).toUpperCase()
                                color: Theme.darkRealmFg[0]; font.pixelSize: 12; font.bold: true; font.letterSpacing: 1.4; elide: Text.ElideRight
                            }
                            Label {
                                Layout.fillWidth: true; text: drama.hero.title || qsTr("追剧影院")
                                color: "#FFFFFF"; font.pixelSize: 30; font.bold: true; elide: Text.ElideRight
                            }
                            Label { Layout.fillWidth: true; visible: !!text; text: drama.metadata(drama.hero); color: "#E6FFFFFF"; font.pixelSize: 13; elide: Text.ElideRight }
                            Label {
                                Layout.fillWidth: true; Layout.maximumWidth: 580; visible: !!text
                                text: drama.hero.overview || drama.hero.synopsis || ""
                                color: "#C2FFFFFF"; font.pixelSize: 13; wrapMode: Text.Wrap; maximumLineCount: 2; elide: Text.ElideRight
                            }
                            RowLayout {
                                Layout.fillWidth: true; Layout.topMargin: 6; spacing: 10
                                visible: !!drama.hero.title
                                LiquidGlassButton {
                                    variant: "primary"; forceDark: true
                                    iconName: drama.heroHistory ? "play" : "search"
                                    text: drama.heroHistory ? qsTr("继续观看 · %1").arg(drama.heroHistory.episodeName || drama.heroHistory.episode_name || drama.heroHistory.epLabel || qsTr("上次进度")) : qsTr("全站搜源")
                                    onClicked: drama.heroHistory ? drama.resume(drama.heroHistory) : drama.findSources(drama.hero.title)
                                }
                                LiquidGlassButton { forceDark: true; text: qsTr("作品档案"); onClicked: drama.openEntry(drama.hero) }
                                LiquidGlassButton { forceDark: true; iconName: "filter"; text: qsTr("多维筛选"); onClicked: drama.selectMode("browse") }
                                Item { Layout.fillWidth: true }
                                RowLayout {
                                    spacing: 6
                                    Repeater {
                                        model: drama.heroRows
                                        delegate: AbstractButton {
                                            id: heroThumb
                                            required property var modelData
                                            required property int index
                                            readonly property bool current: drama.heroIndex === index
                                            Layout.preferredWidth: 54; Layout.preferredHeight: 32; hoverEnabled: true
                                            Accessible.name: qsTr("展示 %1").arg(modelData.title || "")
                                            opacity: current || hovered ? 1.0 : 0.70
                                            onClicked: drama.heroIndex = index
                                            background: Rectangle {
                                                radius: 8; clip: true; color: "#14161D"
                                                border.width: heroThumb.current ? 2 : 1
                                                border.color: heroThumb.current ? Theme.darkRealmFg[0] : Theme.white(0.28)
                                                Image { anchors.fill: parent; anchors.margins: heroThumb.current ? 2 : 1; source: drama.art(heroThumb.modelData); fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(108, 64) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    LiquidGlassPanel {
                        Layout.preferredWidth: 332; Layout.preferredHeight: 274; tier: "slab"; radius: 22
                        ColumnLayout {
                            anchors.fill: parent; anchors.margins: 14; spacing: 8
                            RowLayout {
                                Layout.fillWidth: true; spacing: 7
                                Rectangle { Layout.preferredWidth: 3; Layout.preferredHeight: 14; radius: 2; color: Theme.accentSolid }
                                Label { Layout.fillWidth: true; text: qsTr("继续观看队列"); font.pixelSize: 14; font.bold: true; color: Theme.textPrimary }
                                LiquidGlassButton { variant: "ghost"; compact: true; text: qsTr("全部历史 ›"); onClicked: { if (drama.shell) drama.shell.showRecords() } }
                            }
                            Item {
                                Layout.fillWidth: true; Layout.fillHeight: true; visible: !drama.presenter.watching.length
                                Label { anchors.centerIn: parent; width: parent.width - 16; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.Wrap; text: qsTr("暂无续播记录，右键任意海报可直接全站搜源"); font.pixelSize: 12; color: Theme.textMuted }
                            }
                            ListView {
                                Layout.fillWidth: true; Layout.fillHeight: true; visible: drama.presenter.watching.length > 0
                                spacing: 4; clip: true; reuseItems: true; cacheBuffer: 120
                                model: drama.presenter.watching
                                ScrollBar.vertical: ScrollBar {}
                                delegate: Rectangle {
                                    id: watchRow
                                    required property var modelData
                                    readonly property real dur: modelData.durationMs || modelData.duration_ms || 0
                                    readonly property real pos: modelData.positionMs || modelData.position_ms || 0
                                    readonly property real prog: dur > 0 ? Math.min(1, Math.max(0.04, pos / dur)) : 0.2
                                    width: ListView.view.width - 4; height: 56; radius: 12
                                    color: watchHover.hovered ? Theme.cardHoverBg : "transparent"
                                    HoverHandler { id: watchHover; cursorShape: Qt.PointingHandCursor }
                                    TapHandler { acceptedButtons: Qt.LeftButton; onTapped: drama.resume(watchRow.modelData) }
                                    TapHandler {
                                        acceptedButtons: Qt.RightButton
                                        onTapped: p => {
                                            const pt = watchRow.mapToItem(null, p.position.x, p.position.y)
                                            if (drama.shell) drama.shell.showContextMenu(pt.x, pt.y, drama.historyActions(watchRow.modelData))
                                        }
                                    }
                                    RowLayout {
                                        anchors.fill: parent; anchors.leftMargin: 6; anchors.rightMargin: 6; spacing: 10
                                        Rectangle {
                                            Layout.preferredWidth: 88; Layout.preferredHeight: 50; radius: 8; clip: true; color: "#14161D"
                                            Image { id: wThumb; anchors.fill: parent; source: drama.shell ? drama.shell.records.thumbnail(watchRow.modelData) : (watchRow.modelData.frameUrl || watchRow.modelData.coverUrl || ""); fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(176, 100) }
                                            Label { anchors.centerIn: parent; width: 78; visible: wThumb.status !== Image.Ready; horizontalAlignment: Text.AlignHCenter; text: (watchRow.modelData.title || "").slice(0, 4); font.pixelSize: 10; font.bold: true; color: "#FFFFFF"; elide: Text.ElideRight }
                                            Rectangle {
                                                anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.margins: 4; height: 3; radius: 2; color: Theme.white(0.28)
                                                Rectangle { width: parent.width * watchRow.prog; height: parent.height; radius: 2; color: Theme.accentSolid }
                                            }
                                        }
                                        ColumnLayout {
                                            Layout.fillWidth: true; spacing: 1
                                            Label { Layout.fillWidth: true; text: watchRow.modelData.title || ""; font.pixelSize: 13; font.weight: Font.DemiBold; color: Theme.textPrimary; elide: Text.ElideRight }
                                            Label {
                                                Layout.fillWidth: true; font.pixelSize: 11; font.weight: Font.DemiBold; color: Theme.accentFg; elide: Text.ElideRight
                                                text: [watchRow.modelData.episodeName || watchRow.modelData.episode_name || watchRow.modelData.epLabel || "",
                                                    watchRow.pos > 0 ? qsTr("%1 分钟").arg(Math.max(1, Math.floor(watchRow.pos / 60000))) : ""].filter(Boolean).join(" · ")
                                            }
                                            Label { Layout.fillWidth: true; visible: !!text; text: watchRow.modelData.siteName || watchRow.modelData.site_name || ""; font.pixelSize: 11; color: Theme.textMuted; elide: Text.ElideRight }
                                        }
                                    }
                                }
                            }
                            Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.borderSubtle }
                            RowLayout {
                                Layout.fillWidth: true; spacing: 8
                                LiquidGlassButton { Layout.fillWidth: true; compact: true; iconName: "folder"; text: qsTr("本地原盘直读"); onClicked: { if (drama.shell) drama.shell.openLocalFileDialog() } }
                                LiquidGlassButton { Layout.fillWidth: true; compact: true; iconName: "bookmark"; text: qsTr("收藏夹速开"); onClicked: { if (drama.shell) drama.shell.showRecords() } }
                            }
                        }
                    }
                }

                // 2. Weekly TOP 4 Magazine Cards
                RowLayout {
                    Layout.fillWidth: true; visible: drama.initialLoading || drama.trending.length > 0; spacing: 8
                    DeckSectionHead { text: qsTr("本周热播 TOP 榜") }
                    LiquidGlassButton { compact: true; text: qsTr("剧集片库"); onClicked: drama.openDiscoverPreset("tv", "") }
                    LiquidGlassButton { compact: true; text: qsTr("电影片库"); onClicked: drama.openDiscoverPreset("movie", "") }
                    LiquidGlassButton { compact: true; text: qsTr("纪录片"); onClicked: drama.openDiscoverPreset("tv", "99") }
                    LiquidGlassButton { compact: true; variant: "accent"; iconName: "filter"; text: qsTr("独立多维筛选页"); onClicked: drama.selectMode("browse") }
                }
                SkeletonGrid { visible: drama.initialLoading; columns: 4; count: 4; blockHeight: 112 }
                RowLayout {
                    id: topStrip
                    Layout.fillWidth: true; visible: drama.trending.length > 0; spacing: 12
                    readonly property real cardWidth: Math.max(200, Math.floor((homeCol.width - 36) / 4))
                    Repeater {
                        model: drama.trending
                        delegate: Rectangle {
                            id: rankCard
                            required property var modelData
                            required property int index
                            Layout.preferredWidth: topStrip.cardWidth; Layout.maximumWidth: topStrip.cardWidth; Layout.preferredHeight: 112
                            radius: 16; color: Theme.cardBg; border.width: 1
                            border.color: rankHover.hovered ? Theme.accentRim : Theme.borderDefault
                            HoverHandler { id: rankHover; cursorShape: Qt.PointingHandCursor }
                            TapHandler { acceptedButtons: Qt.LeftButton; onTapped: drama.openEntry(rankCard.modelData) }
                            TapHandler { acceptedButtons: Qt.RightButton; onTapped: p => drama.showMenu(rankCard, rankCard.modelData, p.position.x, p.position.y) }
                            RowLayout {
                                anchors.fill: parent; anchors.margins: 12; spacing: 10
                                Label {
                                    Layout.preferredWidth: 32; horizontalAlignment: Text.AlignHCenter; text: "0" + (rankCard.index + 1)
                                    font.pixelSize: 28; font.weight: Font.Black
                                    color: rankCard.index === 0 ? (Theme.dark ? "#F5C469" : "#C2820A")
                                        : rankCard.index === 1 ? (Theme.dark ? "#CBD5E1" : "#475569")
                                        : rankCard.index === 2 ? (Theme.dark ? "#FDBA74" : "#C25E1A") : Theme.textMuted
                                }
                                Rectangle {
                                    Layout.preferredWidth: 58; Layout.preferredHeight: 86; radius: 10; clip: true; color: Theme.accentTint
                                    Image { id: rPoster; anchors.fill: parent; source: rankCard.modelData.posterUrl || rankCard.modelData.imageUrl || drama.art(rankCard.modelData); fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(116, 172) }
                                    Label { anchors.centerIn: parent; visible: rPoster.status !== Image.Ready; text: qsTr("无图"); font.pixelSize: 10; font.bold: true; color: drama.accent }
                                }
                                ColumnLayout {
                                    Layout.fillWidth: true; spacing: 2
                                    Label { Layout.fillWidth: true; text: rankCard.modelData.title || ""; font.pixelSize: 14; font.bold: true; color: Theme.textPrimary; elide: Text.ElideRight }
                                    Label {
                                        Layout.fillWidth: true; font.pixelSize: 12; font.weight: Font.DemiBold; color: Theme.accentFg; elide: Text.ElideRight
                                        text: [rankCard.modelData.rating != null ? "★ " + Number(rankCard.modelData.rating).toFixed(1) : "—", drama.kindLabel(rankCard.modelData)].filter(Boolean).join(" · ")
                                    }
                                    Label {
                                        Layout.fillWidth: true; font.pixelSize: 11; color: Theme.textMuted; elide: Text.ElideRight
                                        text: [drama.genreText(rankCard.modelData), rankCard.modelData.year || ""].filter(Boolean).join(" · ")
                                    }
                                    RowLayout {
                                        Layout.topMargin: 4; spacing: 6
                                        AbstractButton {
                                            id: rSearchBtn
                                            Layout.preferredHeight: 24; leftPadding: 10; rightPadding: 10; hoverEnabled: true; onClicked: drama.findSources(rankCard.modelData.title)
                                            background: Rectangle { radius: 12; color: Theme.accentSolid; opacity: rSearchBtn.hovered ? 0.88 : 1.0 }
                                            contentItem: Label { text: qsTr("搜源"); font.pixelSize: 11; font.bold: true; color: Theme.accentInverseInk; verticalAlignment: Text.AlignVCenter }
                                        }
                                        AbstractButton {
                                            id: rDetailBtn
                                            Layout.preferredHeight: 24; leftPadding: 10; rightPadding: 10; hoverEnabled: true; onClicked: drama.openEntry(rankCard.modelData)
                                            background: Rectangle { radius: 12; color: rDetailBtn.hovered ? Theme.cardHoverBg : Theme.infoBg; border.width: 1; border.color: Theme.borderDefault }
                                            contentItem: Label { text: qsTr("档案"); font.pixelSize: 11; font.weight: Font.DemiBold; color: Theme.textPrimary; verticalAlignment: Text.AlignVCenter }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Item { Layout.fillWidth: true; visible: drama.trending.length < 4 }
                }

                // 3. On The Air / Now Playing 4-Col Widescreen Showcase
                RowLayout {
                    Layout.fillWidth: true; visible: drama.initialLoading || drama.featured.length > 0
                    DeckSectionHead { text: qsTr("正在热播与院线精选") }
                    Label { text: qsTr("右键卡片可快捷搜源或收藏"); font.pixelSize: 12; color: Theme.textMuted }
                }
                SkeletonGrid { visible: drama.initialLoading; columns: 4; count: 4; aspectRatio: 2 / 3 }
                GridLayout {
                    id: wideGrid
                    Layout.fillWidth: true; visible: drama.featured.length > 0
                    columns: 4; columnSpacing: 14; rowSpacing: 14
                    readonly property real cardWidth: Math.max(180, Math.floor((homeCol.width - 42) / 4))
                    Repeater {
                        model: drama.featured
                        delegate: ItemCard {
                            id: wideCard
                            required property var modelData
                            Layout.preferredWidth: wideGrid.cardWidth; Layout.maximumWidth: wideGrid.cardWidth
                            Layout.preferredHeight: Math.round(wideGrid.cardWidth * 9 / 16) + 48
                            wide: true; showHoverBar: true; favorited: drama.isFavorite(wideCard.modelData); accent: drama.accent
                            entry: wideCard.modelData; thumbnail: drama.art(wideCard.modelData); poster: wideCard.modelData.posterUrl || wideCard.modelData.imageUrl || ""
                            badge: [drama.kindLabel(wideCard.modelData), wideCard.modelData.year || ""].filter(Boolean).join(" · ")
                            detail: wideCard.modelData.tagline || drama.genreText(wideCard.modelData) || drama.metadata(wideCard.modelData)
                            actions: drama.actions(wideCard.modelData)
                            onClicked: drama.openEntry(wideCard.modelData)
                            onSearchClicked: drama.findSources(wideCard.modelData.title)
                            onFavoriteClicked: drama.toggleFavorite(wideCard.modelData)
                            onContextRequested: (x, y) => drama.showMenu(wideCard, wideCard.modelData, x, y)
                        }
                    }
                }

                // 4. High-Rated Curated 2:3 Poster Wall
                RowLayout {
                    Layout.fillWidth: true; visible: drama.curated.length > 0
                    DeckSectionHead { text: qsTr("口碑高分推荐") }
                    LiquidGlassButton { variant: "ghost"; compact: true; text: qsTr("按地区 / 年份 / 题材进入独立筛选页 ›"); onClicked: drama.selectMode("browse") }
                }
                GridLayout {
                    id: curatedGrid
                    Layout.fillWidth: true; visible: drama.curated.length > 0
                    readonly property int cols: Math.max(4, Math.floor((homeCol.width + 14) / 186))
                    readonly property real cardWidth: Math.min(200, Math.floor((homeCol.width - (cols - 1) * 14) / cols))
                    columns: cols; columnSpacing: 14; rowSpacing: 16
                    Repeater {
                        model: drama.curated
                        delegate: ItemCard {
                            id: posterItem
                            required property var modelData
                            Layout.preferredWidth: curatedGrid.cardWidth; Layout.maximumWidth: 200
                            Layout.preferredHeight: Math.round(curatedGrid.cardWidth * 1.5) + 48
                            wide: false; showHoverBar: true; favorited: drama.isFavorite(posterItem.modelData); accent: drama.accent
                            entry: posterItem.modelData; poster: posterItem.modelData.posterUrl || posterItem.modelData.imageUrl || ""; thumbnail: ""
                            detail: drama.metadata(posterItem.modelData); actions: drama.actions(posterItem.modelData)
                            onClicked: drama.openEntry(posterItem.modelData)
                            onSearchClicked: drama.findSources(posterItem.modelData.title)
                            onFavoriteClicked: drama.toggleFavorite(posterItem.modelData)
                            onContextRequested: (x, y) => drama.showMenu(posterItem, posterItem.modelData, x, y)
                        }
                    }
                }
                LiquidGlassButton { visible: drama.presenter.hasMore; enabled: !drama.presenter.listBusy; text: qsTr("加载更多"); onClicked: drama.presenter.more() }
            }
        }
        }
    }
}
