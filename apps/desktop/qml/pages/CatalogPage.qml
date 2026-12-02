pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: catalogPage

    signal siteSelected(string siteKey, string siteName)
    signal searchTitle(string title)
    signal openDetail(var item)
    signal openTmdbDetail(var item)
    signal openTmdbSettings()
    signal playItem(var item)
    signal openSourceModal()
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property Item backdropSource
    property string activeSiteKey: ""
    readonly property string catalogSourceKey: "tmdb"
    property string pendingHomeSourceKey: ""
    property string pendingListSourceKey: ""
    property var pendingPreset: null
    property bool loadingCatalog: false
    property string catalogError: ""
    property bool demoActive: false
    property var demoAllItems: []
    property var liveCategories: []
    property var siteFiltersMap: ({})
    property string selectedLiveCatId: ""
    property var selectedFilters: ({})
    property int currentPage: 1
    property var liveItems: []
    property var siteHomeCache: ({})
    property string hoveredAmbientCardKey: ""

    readonly property var tonePalette: Theme.darkMode
        ? ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]
        : ["#EAEEF5", "#E6ECF5", "#ECEFF4", "#E5EBF2", "#E8ECF3", "#E9EDF4"]

    readonly property var currentCategoryFilters: {
        if (!selectedLiveCatId || selectedLiveCatId.length === 0) return []
        var groups = siteFiltersMap[selectedLiveCatId]
        if (!groups || !groups.length) return []
        return Array.from(groups).filter(function(group) { return group.options && group.options.length > 0 })
    }
    readonly property bool hasSelectedFilters: Object.keys(selectedFilters).length > 0
    readonly property var combinedFilterGroups: currentCategoryFilters
    readonly property var combinedSelectedFilters: selectedFilters || ({})
    readonly property bool missingTmdbKey: !demoActive
        && (!CoreBridge.tmdbConfigured || String(catalogError || "").indexOf("TMDB_KEY_MISSING") >= 0)

    function openPreset(categoryId, sortValue) {
        var targetCat = String(categoryId || "").trim()
        var targetSort = String(sortValue || "").trim()
        demoActive = false
        if (liveCategories && liveCategories.length > 0) {
            var matched = ""
            for (var i = 0; i < liveCategories.length; ++i) {
                var cid = String(liveCategories[i].id !== undefined ? liveCategories[i].id : (liveCategories[i].name || ""))
                if (cid === targetCat) {
                    matched = cid
                    break
                }
            }
            if (matched.length === 0) {
                matched = String(liveCategories[0].id !== undefined ? liveCategories[0].id : (liveCategories[0].name || ""))
            }
            if (matched.length > 0) {
                pendingPreset = null
                selectedFilters = targetSort.length > 0 ? ({ sort: targetSort }) : ({})
                loadCategoryPage(matched, 1)
                return
            }
        }
        pendingPreset = { categoryId: targetCat, sortValue: targetSort }
        if (!loadingCatalog) refreshLiveCatalog()
    }

    function handleCardActivated(item) {
        if (!item) return
        if (item.isDemo) {
            catalogPage.searchTitle(item.title || "")
        } else {
            catalogPage.openTmdbDetail(item)
        }
    }

    function mapCards(cards) {
        var out = []
        if (!cards) return out
        for (var i = 0; i < cards.length; ++i) {
            var c = cards[i]
            var mk = c.media_key || {}
            var sKey = String(mk.site_key || "tmdb")
            var iId = String(mk.item_id || c.item_id || "").trim()
            var parts = iId.split(":")
            var mType = (parts.length === 2 && (parts[0] === "movie" || parts[0] === "tv"))
                ? parts[0]
                : String(c.media_type || "movie")
            var tId = parts.length === 2 ? Number(parts[1] || 0) : Number(c.tmdb_id || 0)
            var rem = c.remarks ? String(c.remarks).trim() : ""
            var yr = c.year ? String(c.year).trim() : ""
            var rawScore = c.score !== undefined && c.score !== null ? String(c.score).trim() : ""
            if (rawScore.length === 0 && rem.length > 0) {
                var scoreMatch = rem.match(/TMDB\s+(\d+(?:\.\d+)?)/i) || rem.match(/^(\d+(?:\.\d+)?)\s*分?$/)
                if (scoreMatch) rawScore = scoreMatch[1]
            }
            var cleanGenre = rem.replace(/^TMDB\s+\d+(?:\.\d+)?\s*(?:·\s*)?/i, "").trim()
            var typeLabel = mType === "tv" ? "剧集" : "电影"
            var scoreBadge = rawScore.length > 0 ? ("TMDB " + rawScore) : "TMDB"
            var rawPoster = c.poster_url ? String(c.poster_url) : ""
            var rawBackdrop = c.backdrop_url ? String(c.backdrop_url) : (c.backdropUrl ? String(c.backdropUrl) : "")
            out.push({
                id: iId,
                itemId: iId,
                mediaType: mType,
                tmdbId: tId,
                siteKey: sKey,
                configId: String(mk.config_id || "builtin-tmdb"),
                title: String(c.title || "未命名作品"),
                subtitle: (yr.length > 0 ? (yr + " · ") : "") + (cleanGenre.length > 0 ? cleanGenre : typeLabel),
                synopsis: String(c.synopsis || c.description || c.overview || ""),
                score: rawScore,
                year: yr,
                site: "TMDB",
                latencyMs: -1,
                badge: scoreBadge,
                posterUrl: rawPoster,
                backdropUrl: rawBackdrop,
                artworkUrl: rawPoster.length > 0 ? CoreBridge.posterImageUrl(rawPoster) : "",
                posterTone: tonePalette[i % tonePalette.length],
                isDemo: false,
                url: ""
            })
        }
        return out
    }

    function applyDemoFilters() {
        var list = demoAllItems || []
        var cat = selectedLiveCatId
        var sel = selectedFilters || ({})
        var region = String(sel.countries || "")
        var yearRange = String(sel.year_range || "")
        var sortBy = String(sel.sort || "")

        var filtered = list.filter(function(item) {
            if (cat && cat !== "all" && item.category !== cat) return false
            if (region.length > 0 && item.region !== region) return false
            if (yearRange.length > 0) {
                var bounds = yearRange.split(",")
                var yrNum = Number(item.year || 0)
                if (bounds.length === 2 && (yrNum < Number(bounds[0]) || yrNum > Number(bounds[1]))) return false
            }
            return true
        })

        if (sortBy === "vote_average.desc") {
            filtered.sort(function(a, b) { return Number(b.score || 0) - Number(a.score || 0) })
        } else if (sortBy === "release_date.desc") {
            filtered.sort(function(a, b) { return Number(b.year || 0) - Number(a.year || 0) })
        }
        liveItems = filtered
    }

    function loadCategoryPage(catId, pageNum) {
        if (demoActive) {
            selectedLiveCatId = catId
            currentPage = 1
            applyDemoFilters()
            return
        }
        if (!catalogSourceKey || catalogSourceKey.length === 0 || !catId || catId.length === 0) return
        selectedLiveCatId = catId
        currentPage = Math.max(1, pageNum || 1)
        loadingCatalog = true
        catalogError = ""
        pendingListSourceKey = catalogSourceKey
        CoreBridge.loadSiteListAsync(catalogSourceKey, catId, JSON.stringify(selectedFilters || {}), currentPage)
    }

    function selectCategory(catId) {
        selectedFilters = ({})
        loadCategoryPage(catId, 1)
    }

    function selectFilterOption(groupKey, optValue) {
        var next = {}
        var keys = Object.keys(selectedFilters || {})
        for (var i = 0; i < keys.length; ++i) next[keys[i]] = selectedFilters[keys[i]]
        var val = String(optValue || "")
        if (val.length === 0) delete next[groupKey]
        else next[groupKey] = val
        selectedFilters = next
        if (demoActive) {
            applyDemoFilters()
        } else {
            loadCategoryPage(selectedLiveCatId, 1)
        }
    }

    function resetSecondaryFilters() {
        selectedFilters = ({})
        if (demoActive) {
            applyDemoFilters()
        } else {
            loadCategoryPage(selectedLiveCatId, 1)
        }
    }

    function applySiteHomeData(data) {
        catalogError = ""
        var cats = (data && data.categories) ? data.categories : []
        var recs = (data && data.recommendations) ? data.recommendations : []
        liveCategories = cats
        siteFiltersMap = (data && data.filters) ? data.filters : ({})

        if (recs.length > 0) {
            liveItems = mapCards(recs)
        }
        if (cats.length > 0) {
            var targetId = ""
            var targetSort = ""
            if (pendingPreset !== null) {
                var wanted = String(pendingPreset.categoryId || "")
                targetSort = String(pendingPreset.sortValue || "")
                for (var i = 0; i < cats.length; ++i) {
                    var cid = cats[i].id !== undefined && cats[i].id !== null ? String(cats[i].id) : ""
                    if (cid === wanted) {
                        targetId = cid
                        break
                    }
                }
                pendingPreset = null
            }
            if (targetId.length === 0) {
                var rawId = cats[0].id
                targetId = (rawId !== undefined && rawId !== null) ? String(rawId) : ""
            }
            if (targetId.length > 0) {
                selectedLiveCatId = targetId
                selectedFilters = targetSort.length > 0 ? ({ sort: targetSort }) : ({})
                if (recs.length === 0 || targetSort.length > 0 || targetId !== String(cats[0].id)) {
                    loadCategoryPage(targetId, 1)
                    return
                }
            }
        }
        loadingCatalog = false
    }

    function refreshLiveCatalog() {
        demoActive = false
        liveCategories = []
        siteFiltersMap = ({})
        selectedLiveCatId = ""
        selectedFilters = ({})
        currentPage = 1
        liveItems = []
        catalogError = ""
        pendingHomeSourceKey = ""
        pendingListSourceKey = ""

        if (siteHomeCache && siteHomeCache[catalogSourceKey]) {
            applySiteHomeData(siteHomeCache[catalogSourceKey])
            return
        }
        loadingCatalog = true
        pendingHomeSourceKey = catalogSourceKey
        CoreBridge.loadSiteHomeAsync(catalogSourceKey)
    }

    function loadCaptureDemo() {
        demoActive = true
        loadingCatalog = false
        catalogError = ""
        pendingHomeSourceKey = ""
        pendingListSourceKey = ""
        pendingPreset = null
        currentPage = 1

        const cats = [
            { id: "movie", name: "电影" },
            { id: "tv", name: "剧集" },
            { id: "anime", name: "动漫" },
            { id: "documentary", name: "纪录片" },
            { id: "variety", name: "综艺" }
        ]
        const filterDefs = [
            {
                key: "genres",
                name: "类型",
                defaultValue: "",
                options: [
                    { value: "", label: "全部" },
                    { value: "18", label: "剧情" },
                    { value: "878", label: "科幻" },
                    { value: "9648", label: "悬疑" }
                ]
            },
            {
                key: "countries",
                name: "地区",
                defaultValue: "",
                options: [
                    { value: "", label: "全部" },
                    { value: "CN", label: "中国大陆" },
                    { value: "US", label: "美国" },
                    { value: "JP", label: "日本" },
                    { value: "KR", label: "韩国" }
                ]
            },
            {
                key: "year_range",
                name: "年代",
                defaultValue: "",
                options: [
                    { value: "", label: "全部" },
                    { value: "2025,2025", label: "2025" },
                    { value: "2024,2024", label: "2024" },
                    { value: "2023,2023", label: "2023" },
                    { value: "2022,2022", label: "2022" }
                ]
            },
            {
                key: "sort",
                name: "排序",
                defaultValue: "popularity.desc",
                options: [
                    { value: "popularity.desc", label: "近期热门" },
                    { value: "vote_average.desc", label: "口碑最高" },
                    { value: "release_date.desc", label: "最新上映" }
                ]
            }
        ]

        var fMap = {}
        for (var i = 0; i < cats.length; ++i) {
            fMap[cats[i].id] = filterDefs
        }
        liveCategories = cats
        siteFiltersMap = fMap
        selectedLiveCatId = "movie"
        selectedFilters = ({})

        const darkArt = "qrc:/icons/optic_bg_dark.webp"
        const lightArt = "qrc:/icons/optic_bg_light.webp"
        const demoSpecs = [
            { title: "漫长的季节", score: "9.4", year: "2023", region: "CN", category: "tv", hdr: "剧情/悬疑", art: darkArt },
            { title: "极昼观测站", score: "9.1", year: "2024", region: "US", category: "tv", hdr: "科幻", art: lightArt },
            { title: "繁花·沪上夜曲", score: "8.9", year: "2024", region: "CN", category: "tv", hdr: "剧情", art: darkArt },
            { title: "蔚蓝深渊", score: "9.3", year: "2024", region: "US", category: "documentary", hdr: "自然", art: lightArt },
            { title: "沙丘星海", score: "9.0", year: "2024", region: "US", category: "movie", hdr: "科幻", art: darkArt },
            { title: "星际信号", score: "8.8", year: "2024", region: "US", category: "movie", hdr: "科幻", art: lightArt },
            { title: "苍穹回响", score: "8.7", year: "2025", region: "US", category: "movie", hdr: "剧情", art: darkArt },
            { title: "白夜行者", score: "9.0", year: "2023", region: "JP", category: "tv", hdr: "悬疑", art: lightArt },
            { title: "量子潮汐", score: "8.6", year: "2025", region: "JP", category: "anime", hdr: "动画/科幻", art: darkArt },
            { title: "山河故影", score: "9.2", year: "2022", region: "CN", category: "documentary", hdr: "人文", art: lightArt },
            { title: "银翼纪元", score: "9.1", year: "2024", region: "JP", category: "anime", hdr: "动画", art: darkArt },
            { title: "雾港航标", score: "8.9", year: "2024", region: "KR", category: "movie", hdr: "剧情", art: lightArt }
        ]

        var built = []
        for (var j = 0; j < demoSpecs.length; ++j) {
            var sp = demoSpecs[j]
            built.push({
                id: "cat-demo-" + j,
                itemId: "cat-demo-" + j,
                siteKey: "tmdb",
                configId: "capture-demo",
                title: sp.title,
                subtitle: sp.year + " · " + sp.hdr,
                score: sp.score,
                year: sp.year,
                region: sp.region,
                category: sp.category,
                site: "TMDB",
                latencyMs: -1,
                badge: "TMDB " + sp.score,
                posterUrl: sp.art,
                artworkUrl: sp.art,
                posterTone: tonePalette[j % tonePalette.length],
                isDemo: true,
                url: ""
            })
        }
        demoAllItems = built
        applyDemoFilters()
    }

    onVisibleChanged: {
        if (!visible) {
            hoveredAmbientCardKey = ""
            ambientHoverChanged("")
        }
    }
    Component.onCompleted: {
        refreshLiveCatalog()
    }

    Connections {
        target: CoreBridge
        function onSiteHomeLoaded(ok, data, error) {
            if (catalogPage.demoActive) return
            if (!catalogPage.pendingHomeSourceKey || catalogPage.pendingHomeSourceKey !== catalogPage.catalogSourceKey) return
            var loadedKey = catalogPage.pendingHomeSourceKey
            catalogPage.pendingHomeSourceKey = ""
            if (!ok) {
                catalogPage.loadingCatalog = false
                catalogPage.catalogError = error && error.length > 0 ? error : "获取 TMDB 分类失败"
                catalogPage.liveCategories = []
                catalogPage.siteFiltersMap = ({})
                catalogPage.liveItems = []
                return
            }
            var nextCache = Object.assign({}, catalogPage.siteHomeCache || ({}))
            nextCache[loadedKey] = data
            catalogPage.siteHomeCache = nextCache
            catalogPage.applySiteHomeData(data)
        }
        function onSiteListLoaded(ok, data, error) {
            if (catalogPage.demoActive) return
            if (catalogPage.pendingListSourceKey.length > 0 && catalogPage.pendingListSourceKey !== catalogPage.catalogSourceKey) return
            catalogPage.pendingListSourceKey = ""
            catalogPage.loadingCatalog = false
            if (!ok) {
                catalogPage.catalogError = error && error.length > 0 ? error : "加载 TMDB 列表失败"
                catalogPage.liveItems = []
                return
            }
            catalogPage.catalogError = ""
            catalogPage.liveItems = catalogPage.mapCards((data && data.items) ? data.items : [])
        }
        function onTmdbConfigChanged() {
            if (catalogPage.demoActive) return
            catalogPage.siteHomeCache = ({})
            catalogPage.refreshLiveCatalog()
        }
    }

    GridView {
        id: catalogGrid
        anchors { fill: parent; rightMargin: -gap }
        topMargin: 28
        bottomMargin: 28
        clip: true
        cacheBuffer: 360
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: CatalogScrollBar {}

        readonly property int gap: 20
        readonly property int columns: width < 760 ? 4 : (width < 920 ? 5 : 6)
        cellWidth: Math.floor(width / columns)
        cellHeight: Math.round(Math.max(0, cellWidth - gap) * 1.5) + 46 + gap
        model: (catalogPage.loadingCatalog || catalogPage.catalogError.length > 0 || catalogPage.missingTmdbKey)
            ? []
            : catalogPage.liveItems

        header: Item {
            width: Math.max(0, catalogGrid.width - catalogGrid.gap)
            height: pageCol.implicitHeight + (catalogState.shown ? 0 : 24)

            ColumnLayout {
                id: pageCol
                anchors { left: parent.left; right: parent.right; top: parent.top }
                spacing: 14

                LibraryFilterBar {
                    Layout.fillWidth: true
                    categories: catalogPage.liveCategories
                    selectedCategory: catalogPage.selectedLiveCatId
                    filterGroups: catalogPage.combinedFilterGroups
                    selectedFilters: catalogPage.combinedSelectedFilters
                    totalCount: catalogPage.liveItems.length
                    backdropSource: catalogPage.backdropSource
                    onCategorySelected: function(categoryId) {
                        catalogPage.selectCategory(categoryId)
                    }
                    onFilterSelected: function(groupKey, value) {
                        catalogPage.selectFilterOption(groupKey, value)
                    }
                    onResetFiltersRequested: catalogPage.resetSecondaryFilters()
                }

                ColumnLayout {
                    id: catalogState
                    readonly property bool failed: !catalogPage.missingTmdbKey && catalogPage.catalogError.length > 0
                    readonly property bool shown: catalogPage.loadingCatalog || catalogPage.missingTmdbKey || failed || catalogPage.liveItems.length === 0
                    visible: shown || opacity > 0
                    opacity: shown ? 1 : 0
                    enabled: shown
                    Layout.fillWidth: true
                    Layout.topMargin: catalogPage.loadingCatalog ? 8 : 56
                    Layout.bottomMargin: catalogPage.loadingCatalog ? 24 : 56
                    spacing: 12

                    Behavior on opacity {
                        NumberAnimation {
                            duration: Motion.reduced ? 0 : Theme.durFastMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }

                    Item {
                        visible: catalogPage.loadingCatalog
                        Layout.fillWidth: true
                        implicitHeight: skelGrid.implicitHeight

                        Item {
                            id: catSkelPulse
                            visible: false
                            property real pulseOpacity: 0.85
                            SequentialAnimation {
                                running: catalogPage.loadingCatalog && !Motion.reduced
                                loops: Animation.Infinite
                                NumberAnimation { target: catSkelPulse; property: "pulseOpacity"; from: 0.85; to: 0.45; duration: 750; easing.type: Easing.InOutQuad }
                                NumberAnimation { target: catSkelPulse; property: "pulseOpacity"; from: 0.45; to: 0.85; duration: 750; easing.type: Easing.InOutQuad }
                            }
                        }

                        Grid {
                            id: skelGrid
                            width: parent.width
                            columns: catalogGrid.columns
                            columnSpacing: catalogGrid.gap
                            rowSpacing: catalogGrid.gap

                            Repeater {
                                model: catalogGrid.columns * 2
                                delegate: Column {
                                    width: Math.max(0, catalogGrid.cellWidth - catalogGrid.gap)
                                    spacing: 8

                                    Rectangle {
                                        width: parent.width
                                        height: Math.round(width * 1.5)
                                        radius: 12
                                        color: Theme.surfaceWell
                                        border.width: 1
                                        border.color: Theme.line
                                        opacity: catSkelPulse.pulseOpacity
                                    }
                                    Rectangle {
                                        width: Math.round(parent.width * 0.72)
                                        height: 13
                                        radius: 4
                                        color: Theme.fill2
                                        opacity: catSkelPulse.pulseOpacity
                                    }
                                    Rectangle {
                                        width: Math.round(parent.width * 0.5)
                                        height: 11
                                        radius: 4
                                        color: Theme.fill
                                        opacity: catSkelPulse.pulseOpacity
                                    }
                                }
                            }
                        }
                    }

                    // TMDB API Key Missing CTA Card
                    Rectangle {
                        visible: !catalogPage.loadingCatalog && catalogPage.missingTmdbKey
                        Layout.alignment: Qt.AlignHCenter
                        Layout.fillWidth: true
                        Layout.maximumWidth: 560
                        implicitHeight: missingKeyCol.implicitHeight + 48
                        radius: Theme.radiusXl
                        color: Theme.bgElev
                        border.width: 1
                        border.color: Theme.line

                        ColumnLayout {
                            id: missingKeyCol
                            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 32; rightMargin: 32 }
                            spacing: 12

                            Rectangle {
                                Layout.alignment: Qt.AlignHCenter
                                width: 44
                                height: 44
                                radius: 22
                                color: Theme.accentSoft
                                border.width: 1
                                border.color: Theme.accentLine

                                IrisIcon {
                                    anchors.centerIn: parent
                                    name: "key"
                                    size: 20
                                    color: Theme.accent
                                }
                            }

                            Text {
                                Layout.fillWidth: true
                                horizontalAlignment: Text.AlignHCenter
                                wrapMode: Text.Wrap
                                text: "配置 TMDB API Key 以浏览高清片库"
                                color: Theme.tx
                                font.pixelSize: Theme.fontModalTitle
                                font.weight: Font.Bold
                            }

                            Text {
                                Layout.fillWidth: true
                                horizontalAlignment: Text.AlignHCenter
                                wrapMode: Text.Wrap
                                text: "设置 TMDB v3 API Key 或 v4 Read Access Token 后，即可按类型、地区、年代与评分探索电影、剧集、动漫、纪录片与综艺。"
                                color: Theme.tx2
                                font.pixelSize: Theme.fontCaption
                            }

                            RowLayout {
                                Layout.alignment: Qt.AlignHCenter
                                Layout.topMargin: 4
                                spacing: 10

                                CinemaPillButton {
                                    variant: "primary"
                                    buttonHeight: 36
                                    fontSize: Theme.fontLabel
                                    iconName: "gear"
                                    iconSize: 14
                                    text: "前往设置配置 TMDB"
                                    onClicked: catalogPage.openTmdbSettings()
                                }

                                CinemaPillButton {
                                    variant: "glass"
                                    buttonHeight: 36
                                    fontSize: Theme.fontLabel
                                    iconName: "refresh"
                                    iconSize: 14
                                    backdropSource: catalogPage.backdropSource
                                    text: "刷新检测"
                                    onClicked: catalogPage.refreshLiveCatalog()
                                }
                            }
                        }
                    }

                    Text {
                        id: stateHeading
                        visible: !catalogPage.loadingCatalog && !catalogPage.missingTmdbKey
                        Layout.fillWidth: true
                        horizontalAlignment: Text.AlignHCenter
                        wrapMode: Text.Wrap
                        color: catalogState.failed ? Theme.warn : Theme.tx2
                        font.pixelSize: Theme.fontSectionTitle
                        font.weight: Font.Medium
                        onTextChanged: stateReveal.restart()
                        text: {
                            if (catalogState.failed) return "TMDB 片库加载失败"
                            return catalogPage.hasSelectedFilters ? "当前筛选条件下暂无匹配作品" : "当前分类暂无作品"
                        }

                        NumberAnimation {
                            id: stateReveal
                            target: stateHeading
                            property: "opacity"
                            from: 0
                            to: 1
                            duration: Motion.reduced ? 0 : Theme.durFastMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }

                    Text {
                        Layout.fillWidth: true
                        visible: !catalogPage.loadingCatalog && !catalogPage.missingTmdbKey && catalogState.failed
                        horizontalAlignment: Text.AlignHCenter
                        wrapMode: Text.Wrap
                        text: catalogPage.catalogError
                        color: Theme.tx3
                        font.pixelSize: Theme.fontCaption
                    }

                    RowLayout {
                        Layout.alignment: Qt.AlignHCenter
                        visible: !catalogPage.loadingCatalog && !catalogPage.missingTmdbKey && (catalogState.failed || catalogPage.selectedLiveCatId.length > 0)
                        spacing: 10

                        CinemaPillButton {
                            variant: "primary"
                            buttonHeight: 36
                            fontSize: Theme.fontLabel
                            text: catalogState.failed ? "重试" : "重置筛选"
                            onClicked: {
                                if (!catalogState.failed) catalogPage.resetSecondaryFilters()
                                else if (catalogPage.selectedLiveCatId) catalogPage.loadCategoryPage(catalogPage.selectedLiveCatId, catalogPage.currentPage)
                                else catalogPage.refreshLiveCatalog()
                            }
                        }
                    }
                }
            }
        }

        delegate: Item {
            id: cellWrap
            required property var modelData
            required property int index
            width: catalogGrid.cellWidth
            height: catalogGrid.cellHeight

            MediaPosterCard {
                width: Math.max(0, catalogGrid.cellWidth - catalogGrid.gap)
                cornerRadius: 12
                showTopBadge: false
                posterSource: cellWrap.modelData.artworkUrl || CoreBridge.posterImageUrl(cellWrap.modelData.posterUrl)
                title: cellWrap.modelData.title
                subtitle: cellWrap.modelData.subtitle
                siteName: cellWrap.modelData.site || ""
                latencyMs: -1
                badgeText: cellWrap.modelData.badge || ""
                placeholderColor: catalogPage.tonePalette[cellWrap.index % catalogPage.tonePalette.length]
                onClicked: catalogPage.handleCardActivated(cellWrap.modelData)
                onHoveredChanged: function(hovered) {
                    const url = cellWrap.modelData.posterUrl ? String(cellWrap.modelData.posterUrl) : ""
                    const cardKey = "cat:" + cellWrap.index + ":" + url
                    if (hovered) {
                        if (url.length > 0) {
                            catalogPage.hoveredAmbientCardKey = cardKey
                            catalogPage.ambientHoverChanged(url)
                        }
                    } else if (catalogPage.hoveredAmbientCardKey === cardKey) {
                        catalogPage.hoveredAmbientCardKey = ""
                        catalogPage.ambientHoverChanged("")
                    }
                }
                onContextMenuRequested: function(gx, gy) {
                    catalogPage.contextMenuRequested(cellWrap.modelData, gx, gy)
                }
            }
        }

        footer: Item {
            readonly property bool showPager: !catalogPage.demoActive
                && catalogPage.selectedLiveCatId.length > 0
                && !catalogPage.missingTmdbKey
                && catalogGrid.count > 0
            width: Math.max(0, catalogGrid.width - catalogGrid.gap)
            height: showPager ? 52 : 0
            visible: showPager

            Row {
                anchors.centerIn: parent
                spacing: 10

                CinemaPillButton {
                    visible: catalogPage.currentPage > 1
                    enabled: !catalogPage.loadingCatalog
                    variant: "circle"
                    buttonHeight: 30
                    iconName: "chevL"
                    iconSize: 13
                    backdropSource: catalogPage.backdropSource
                    ToolTip.visible: hovered
                    ToolTip.text: "上一页"
                    Accessible.name: "上一页"
                    onClicked: catalogPage.loadCategoryPage(catalogPage.selectedLiveCatId, catalogPage.currentPage - 1)
                }

                Text {
                    anchors.verticalCenter: parent.verticalCenter
                    text: "第 " + catalogPage.currentPage + " 页"
                    color: Theme.tx3
                    font.pixelSize: Theme.fontMicro
                    font.features: ({ "tnum": 1 })
                }

                CinemaPillButton {
                    enabled: !catalogPage.loadingCatalog
                    variant: "circle"
                    buttonHeight: 30
                    iconName: "chevR"
                    iconSize: 13
                    backdropSource: catalogPage.backdropSource
                    ToolTip.visible: hovered
                    ToolTip.text: "下一页"
                    Accessible.name: "下一页"
                    onClicked: catalogPage.loadCategoryPage(catalogPage.selectedLiveCatId, catalogPage.currentPage + 1)
                }
            }
        }
    }
}
