import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: homePage

    signal openDetail(var item)
    signal searchTitle(string title)
    signal playItem(var item)
    signal siteSelected(string siteKey, string siteName)
    signal openSourceModal()
    signal openCatalog()
    signal openConnect()
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property string activeSiteKey: ""
    property string currentRepoName: "当前配置"
    property int heroIndex: 0
    readonly property bool heroHovered: heroBanner.hovered
    property string selectedDoubanCat: "全部"
    property int doubanPage: 1
    property bool loadingRecs: false
    property string loadError: ""
    property var liveRecommendations: []
    property var liveContinueItems: []

    readonly property var doubanCategories: ["全部", "电影", "剧集", "综艺", "动漫", "纪录片", "短剧"]
    readonly property var tonePalette: ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]
    readonly property string recommendMode: {
        var m = String(CoreBridge.homeRecommendMode || "douban").toLowerCase()
        if (m === "site" || m === "off") return m
        return "douban"
    }
    readonly property var heroSlides: liveRecommendations.slice(0, Math.min(4, liveRecommendations.length))
    readonly property var currentHero: heroSlides.length > 0 ? heroSlides[heroIndex % heroSlides.length] : null

    function pickTone(idx) {
        return tonePalette[idx % tonePalette.length]
    }

    function mapMediaCards(cards, sourceTag, isDouban) {
        var mapped = []
        if (!cards) return mapped
        for (var i = 0; i < cards.length; ++i) {
            var c = cards[i]
            var mk = c.media_key || {}
            var sKey = String(mk.site_key || sourceTag || "")
            var iId = String(mk.item_id || "")
            var rem = c.remarks ? String(c.remarks) : ""
            var yr = c.year ? String(c.year) : ""
            mapped.push({
                id: iId,
                itemId: iId,
                siteKey: sKey,
                configId: String(mk.config_id || "desktop-active-config"),
                title: String(c.title || "未命名影片"),
                subtitle: (yr.length > 0 ? (yr + " · ") : "") + (rem.length > 0 ? rem : (isDouban ? "豆瓣精选" : sKey)),
                year: yr,
                site: isDouban ? "豆瓣推荐" : sKey,
                badge: rem.length > 0 ? rem : (isDouban ? "豆瓣" : "推荐"),
                posterUrl: c.poster_url ? String(c.poster_url) : "",
                posterTone: pickTone(i),
                isDouban: isDouban,
                url: ""
            })
        }
        return mapped
    }

    function formatDurationMs(ms) {
        var totalSec = Math.max(0, Math.floor(Number(ms || 0) / 1000))
        var hrs = Math.floor(totalSec / 3600)
        var mins = Math.floor((totalSec % 3600) / 60)
        var secs = totalSec % 60
        var mm = (mins < 10 ? "0" : "") + mins
        var ss = (secs < 10 ? "0" : "") + secs
        if (hrs > 0) return hrs + ":" + mm + ":" + ss
        return mm + ":" + ss
    }

    function refreshContinueWatching() {
        var hist = CoreBridge.listWatchHistory(4)
        var mapped = []
        if (hist) {
            for (var i = 0; i < hist.length; ++i) {
                var h = hist[i]
                var mk = h.media_key || {}
                var pos = Number(h.position_ms || 0)
                var dur = Number(h.duration_ms || 0)
                var hasProgress = dur > 0 && pos > 0
                var prog = hasProgress ? Math.min(1.0, Math.max(0.02, pos / dur)) : 0
                var epLabel = String(h.episode_name || "正片")
                var subText = "续播 " + epLabel
                if (hasProgress) {
                    subText += " · " + formatDurationMs(pos) + " / " + formatDurationMs(dur)
                } else if (pos > 0) {
                    subText += " · " + formatDurationMs(pos)
                }
                mapped.push({
                    id: String(mk.item_id || i),
                    itemId: String(mk.item_id || ""),
                    siteKey: String(mk.site_key || ""),
                    configId: String(mk.config_id || "desktop-active-config"),
                    title: String(h.title || "未命名影片"),
                    subtitle: subText,
                    site: String(mk.site_key || "本地记录"),
                    badge: String(h.episode_name || "续播"),
                    progress: prog,
                    posterUrl: h.poster_url ? String(h.poster_url) : "",
                    posterTone: pickTone(i),
                    episodeName: String(h.episode_name || ""),
                    url: ""
                })
            }
        }
        liveContinueItems = mapped
    }

    function doubanApiCategory(label) {
        if (label === "电影") return "movie"
        if (label === "剧集") return "tv"
        if (label === "综艺") return "variety"
        if (label === "动漫") return "anime"
        if (label === "纪录片") return "documentary"
        if (label === "短剧") return "short_drama"
        return "all"
    }

    function requestRecommendations() {
        refreshContinueWatching()
        heroIndex = 0
        loadError = ""

        if (recommendMode === "off") {
            loadingRecs = false
            liveRecommendations = []
            return
        }
        if (recommendMode === "douban") {
            loadingRecs = true
            CoreBridge.loadDoubanRecommendationsAsync(doubanApiCategory(selectedDoubanCat), doubanPage)
            return
        }
        if (!activeSiteKey || activeSiteKey.length === 0) {
            loadingRecs = false
            liveRecommendations = []
            return
        }
        loadingRecs = true
        CoreBridge.loadSiteHomeAsync(activeSiteKey)
    }

    function handleCardActivated(item) {
        if (!item) return
        if (item.isDouban || recommendMode === "douban") {
            homePage.searchTitle(item.title || "")
        } else {
            homePage.openDetail(item)
        }
    }

    onVisibleChanged: {
        if (!visible) ambientHoverChanged("")
    }
    onActiveSiteKeyChanged: {
        if (recommendMode === "site") requestRecommendations()
    }
    onRecommendModeChanged: requestRecommendations()
    Component.onCompleted: requestRecommendations()

    Connections {
        target: CoreBridge
        function onDoubanRecommendationsLoaded(ok, data, error) {
            if (homePage.recommendMode !== "douban") return
            homePage.loadingRecs = false
            if (!ok) {
                homePage.loadError = error && error.length > 0 ? error : "豆瓣推荐加载失败"
                homePage.liveRecommendations = []
                return
            }
            homePage.loadError = ""
            homePage.heroIndex = 0
            homePage.liveRecommendations = homePage.mapMediaCards(data ? data.items : [], "douban", true)
        }
        function onSiteHomeLoaded(ok, data, error) {
            if (homePage.recommendMode !== "site") return
            homePage.loadingRecs = false
            if (!ok) {
                homePage.loadError = error && error.length > 0 ? error : "加载站点推荐失败"
                homePage.liveRecommendations = []
                return
            }
            homePage.loadError = ""
            homePage.heroIndex = 0
            homePage.liveRecommendations = homePage.mapMediaCards(data ? data.recommendations : [], homePage.activeSiteKey, false)
        }
    }

    Timer {
        interval: 8000
        running: homePage.visible && !homePage.heroHovered && homePage.heroSlides.length > 1
        repeat: true
        onTriggered: homePage.heroIndex = (homePage.heroIndex + 1) % homePage.heroSlides.length
    }

    Flickable {
        id: scrollView
        anchors.fill: parent
        contentWidth: width
        contentHeight: mainColumn.implicitHeight + 48
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

        ColumnLayout {
            id: mainColumn
            width: scrollView.width
            spacing: 0

            // 360px Cinema Atelier Hero Banner (.dk-hero)
            HomeHeroBanner {
                id: heroBanner
                recommendMode: homePage.recommendMode
                activeSiteKey: homePage.activeSiteKey
                heroSlides: homePage.heroSlides
                currentHero: homePage.currentHero
                heroIndex: homePage.heroIndex
                loadingRecs: homePage.loadingRecs
                loadError: homePage.loadError
                onHeroIndexSelected: function(idx) { homePage.heroIndex = idx }
                onCardActivated: function(item) { homePage.handleCardActivated(item) }
                onOpenDetailRequested: function(item) { homePage.openDetail(item) }
                onOpenCatalogRequested: homePage.openCatalog()
                onReloadRequested: homePage.requestRecommendations()
            }

            // Recommend Mode Off Notice
            Rectangle {
                visible: homePage.recommendMode === "off"
                Layout.fillWidth: true; Layout.leftMargin: 32; Layout.rightMargin: 32; Layout.topMargin: 64
                implicitHeight: 80; radius: 16; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                RowLayout {
                    anchors { fill: parent; leftMargin: 20; rightMargin: 20 }
                    spacing: 14
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 3
                        Text { text: "首页推荐已关闭"; color: Theme.tx; font.pixelSize: 16; font.weight: Font.DemiBold }
                        Text { text: "可在「系统设置 → 首页推荐来源」中重新开启豆瓣推荐或站点推荐。"; color: Theme.tx2; font.pixelSize: 12 }
                    }
                    Button {
                        text: "浏览站源片库"
                        onClicked: homePage.openCatalog()
                        contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                        background: Rectangle { implicitWidth: 104; implicitHeight: 34; radius: 10; color: Theme.priBg }
                    }
                }
            }

            // Two-Column Cinema Workbench (.dk-workbench)
            RowLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 32
                Layout.rightMargin: 32
                Layout.topMargin: 22
                spacing: 24

                // Left Main Area
                ColumnLayout {
                    Layout.fillWidth: true
                    Layout.alignment: Qt.AlignTop
                    spacing: 26

                    // Continue Watching (4-col 16:9 cards, real SQLite history only)
                    ColumnLayout {
                        visible: homePage.liveContinueItems.length > 0
                        Layout.fillWidth: true
                        spacing: 12

                        RowLayout {
                            Layout.fillWidth: true
                            Text { text: "继续观看 · 跨端进度"; color: Theme.tx; font.pixelSize: 18; font.weight: Font.DemiBold }
                            Item { Layout.fillWidth: true }
                            Text { text: homePage.liveContinueItems.length + " 项记录"; color: Theme.tx3; font.pixelSize: 12 }
                        }

                        GridLayout {
                            Layout.fillWidth: true
                            columns: 4
                            columnSpacing: 14
                            rowSpacing: 14

                            Repeater {
                                model: homePage.liveContinueItems
                                delegate: Rectangle {
                                    required property var modelData
                                    Layout.fillWidth: true
                                    implicitHeight: cwThumb.height + 52
                                    radius: 13
                                    color: Theme.bgElev
                                    border.width: 1
                                    border.color: cwMouse.containsMouse ? Theme.line2 : Theme.line
                                    clip: true
                                    scale: cwMouse.pressed ? 0.965 : 1.0
                                    Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                                    transform: Translate {
                                        y: cwMouse.containsMouse ? -4 : 0
                                        Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                                    }

                                    Item {
                                        id: cwThumb
                                        anchors { top: parent.top; left: parent.left; right: parent.right }
                                        height: Math.round(width * 9 / 16)
                                        clip: true

                                        Rectangle { anchors.fill: parent; color: modelData.posterTone }
                                        Image {
                                            anchors.fill: parent
                                            visible: modelData.posterUrl.length > 0
                                            source: CoreBridge.posterImageUrl(modelData.posterUrl)
                                            fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true
                                            smooth: true; mipmap: true
                                            scale: cwMouse.containsMouse ? 1.04 : 1.0
                                            Behavior on scale { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
                                        }
                                        Rectangle {
                                            visible: (modelData.progress || 0) > 0
                                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                                            height: 3; color: Theme.fill3
                                            Rectangle { width: parent.width * (modelData.progress || 0); height: parent.height; color: Theme.accent }
                                        }
                                    }

                                    Column {
                                        anchors { top: cwThumb.bottom; left: parent.left; right: parent.right; margins: 10 }
                                        spacing: 2
                                        Text { width: parent.width; text: modelData.title; color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                                        Text { width: parent.width; text: modelData.subtitle; color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
                                    }

                                    MouseArea {
                                        id: cwMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                                        acceptedButtons: Qt.LeftButton | Qt.RightButton
                                        onEntered: {
                                            if (modelData.posterUrl && modelData.posterUrl.length > 0) {
                                                homePage.ambientHoverChanged(modelData.posterUrl)
                                            }
                                        }
                                        onExited: homePage.ambientHoverChanged("")
                                        onClicked: function(mouse) {
                                            if (mouse.button === Qt.RightButton) {
                                                var pt = mapToItem(null, mouse.x, mouse.y)
                                                homePage.contextMenuRequested(modelData, pt.x, pt.y)
                                            } else {
                                                if (modelData.siteKey) homePage.openDetail(modelData)
                                                else homePage.playItem(modelData)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Recommendations Gallery (.dk-poster-grid, 5 cols 2:3)
                    HomePosterGrid {
                        recommendMode: homePage.recommendMode
                        loadingRecs: homePage.loadingRecs
                        loadError: homePage.loadError
                        items: homePage.liveRecommendations
                        onNextBatchRequested: {
                            homePage.doubanPage = (homePage.doubanPage % 5) + 1
                            homePage.requestRecommendations()
                        }
                        onOpenCatalogRequested: homePage.openCatalog()
                        onReloadRequested: homePage.requestRecommendations()
                        onCardActivated: function(item) { homePage.handleCardActivated(item) }
                        onOpenDetailRequested: function(item) { homePage.openDetail(item) }
                        onAmbientHoverChanged: function(url) { homePage.ambientHoverChanged(url) }
                        onContextMenuRequested: function(item, gx, gy) { homePage.contextMenuRequested(item, gx, gy) }
                    }
                }

                // Right 300px Engine Panel (.dk-panel)
                Rectangle {
                    Layout.preferredWidth: 300; Layout.alignment: Qt.AlignTop; implicitHeight: engineCol.implicitHeight + 36
                    radius: 16; color: Theme.bgElev; border.width: 1; border.color: Theme.line

                    ColumnLayout {
                        id: engineCol
                        anchors { top: parent.top; left: parent.left; right: parent.right; margins: 18 }
                        spacing: 12

                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 2
                            Text { text: "TVBoxOSC 引擎"; color: Theme.tx; font.pixelSize: 16; font.weight: Font.DemiBold }
                            Text {
                                Layout.fillWidth: true
                                text: CoreBridge.activeSites.length > 0 ? (homePage.currentRepoName + " · " + CoreBridge.activeSites.length + " 个站点") : "尚未导入配置仓"
                                color: Theme.tx3; font.pixelSize: 12; elide: Text.ElideRight
                            }
                        }

                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 3

                            Text {
                                visible: !CoreBridge.activeSites || CoreBridge.activeSites.length === 0
                                Layout.fillWidth: true; Layout.topMargin: 6; Layout.bottomMargin: 6
                                text: "导入 TVBox JSON 配置后，所有可用站点与协议状态将在此实时显示。"
                                color: Theme.tx3; font.pixelSize: 12; wrapMode: Text.WordWrap; lineHeight: 1.45
                            }

                            Repeater {
                                model: CoreBridge.activeSites ? CoreBridge.activeSites.slice(0, 10) : []
                                delegate: Rectangle {
                                    required property var modelData
                                    readonly property string sKey: String(modelData.key || "")
                                    readonly property string sName: String(modelData.name || sKey)
                                    readonly property string sProto: String(modelData.protocol || "VOD")
                                    readonly property bool hasWarn: modelData.support_reason && String(modelData.support_reason).length > 0
                                    readonly property bool active: homePage.activeSiteKey === sKey
                                    Layout.fillWidth: true; height: 36; radius: 9
                                    color: active ? Theme.bgElev2 : (siteRowMouse.containsMouse ? Theme.fill : "transparent")

                                    RowLayout {
                                        anchors { fill: parent; leftMargin: 10; rightMargin: 10 }
                                        spacing: 8
                                        Rectangle { width: 7; height: 7; radius: 4; color: hasWarn ? Theme.warn : Theme.ok }
                                        Text { Layout.fillWidth: true; text: sName; color: active ? Theme.accent : Theme.tx; font.pixelSize: 13; font.weight: active ? Font.DemiBold : Font.Normal; elide: Text.ElideRight }
                                        Text { text: sProto; color: hasWarn ? Theme.warn : Theme.tx3; font.pixelSize: 10; font.family: "Consolas" }
                                    }
                                    MouseArea { id: siteRowMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: homePage.siteSelected(sKey, sName) }
                                }
                            }
                        }

                        ColumnLayout {
                            Layout.fillWidth: true; Layout.topMargin: 4; spacing: 8
                            Button {
                                Layout.fillWidth: true; onClicked: homePage.openSourceModal()
                                contentItem: RowLayout {
                                    spacing: 6; Item { Layout.fillWidth: true }
                                    IrisIcon { name: "layers"; size: 14; color: Theme.tx }
                                    Text { text: "切换多仓配置"; color: Theme.tx; font.pixelSize: 12; font.weight: Font.Medium }
                                    Item { Layout.fillWidth: true }
                                }
                                background: Rectangle { implicitHeight: 36; radius: 9; color: parent.hovered ? Theme.fill2 : Theme.bgElev2; border.width: 1; border.color: Theme.line }
                            }
                            Button {
                                Layout.fillWidth: true; onClicked: homePage.openConnect()
                                contentItem: RowLayout {
                                    spacing: 6; Item { Layout.fillWidth: true }
                                    IrisIcon { name: "cast"; size: 14; color: Theme.tx }
                                    Text { text: "多端互联与投屏"; color: Theme.tx; font.pixelSize: 12; font.weight: Font.Medium }
                                    Item { Layout.fillWidth: true }
                                }
                                background: Rectangle { implicitHeight: 36; radius: 9; color: parent.hovered ? Theme.fill2 : Theme.bgElev2; border.width: 1; border.color: Theme.line }
                            }
                        }
                    }
                }
            }
        }
    }
}
