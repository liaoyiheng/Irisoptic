// 1:1 Optical Prism Desktop Home (472px Full-Bleed Cinema Hero + Continue Track + Poster Shelves)
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: homePage

    signal openDetail(var item)
    signal openTmdbDetail(var item)
    signal openTmdbSettings()
    signal openCatalogPreset(string categoryId, string sortValue)
    signal searchTitle(string title)
    signal compareSources(var item)
    signal openCatalog()
    signal openSourceModal()
    signal toggleFavorite(var item)
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property Item backdropSource: null
    property string activeSiteKey: ""
    property string ambientImageUrl: ""
    property int favoriteVersion: 0

    readonly property bool scrolled: scrollView.contentY - scrollView.originY > 40
    readonly property string heroImage: currentHero
        ? String(currentHero.backdropUrl || currentHero.posterUrl || "")
        : ""
    readonly property url heroArtworkUrl: heroImage.length > 0 ? CoreBridge.posterImageUrl(heroImage) : ""
    readonly property string stageImage: ambientImageUrl.length > 0 ? ambientImageUrl : ""
    readonly property url stageArtwork: stageImage.length > 0 ? CoreBridge.posterImageUrl(stageImage) : ""

    property int heroIndex: 0
    readonly property bool heroHovered: heroSection.heroHovered
    property string hoveredAmbientCardKey: ""
    property bool loadingRecs: false
    property bool recsSettled: false
    property string loadError: ""
    property bool tmdbMissingKey: false
    property bool demoActive: false
    property var liveRecommendations: []
    property var liveContinueItems: []
    property var tmdbHeroSlides: []
    property var tmdbTrending: []
    property var tmdbNowPlaying: []
    property var tmdbOnTheAir: []
    property var tmdbTopRated: []
    property var tmdbUpcoming: []
    readonly property bool homeResourcesReady: !loadingRecs
        && (recsSettled || tmdbHeroSlides.length > 0 || tmdbTrending.length > 0 || liveRecommendations.length > 0)

    readonly property var tonePalette: Theme.darkMode
        ? ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]
        : ["#E6EAF2", "#E2E7F0", "#EAECEF", "#E4E9F2"]
    readonly property string recommendMode: {
        var m = String(CoreBridge.homeRecommendMode || "tmdb").toLowerCase()
        return m === "off" ? "off" : "tmdb"
    }
    readonly property var heroSlides: {
        var src = demoActive ? liveRecommendations : tmdbHeroSlides
        return (src || []).filter(function(item) {
            return String(item.artworkUrl || item.posterUrl || "").length > 0
        }).slice(0, 5)
    }
    readonly property var currentHero: heroSlides.length > 0 ? heroSlides[heroIndex % heroSlides.length] : null
    readonly property bool isCurrentHeroFavorited: favoriteVersion >= 0
        && currentHero !== null
        && String(currentHero.siteKey || "").length > 0
        && String(currentHero.itemId || "").length > 0
        && CoreBridge.isItemFavorited(String(currentHero.siteKey), String(currentHero.itemId))

    function pickTone(idx) {
        return tonePalette[idx % tonePalette.length]
    }

    function resolveSiteDisplayName(siteKey) {
        var key = String(siteKey || "").trim()
        if (key.length === 0) return "本地记录"
        var sites = CoreBridge.activeSites || []
        for (var i = 0; i < sites.length; ++i) {
            if (String(sites[i].key || "") === key) return String(sites[i].name || key)
        }
        return key
    }

    function mapTmdbCards(cards) {
        var mapped = []
        if (!cards) return mapped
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
            var genre = String(c.type_name || c.genre || "").trim()
            if (genre.length === 0 && rem.length > 0) {
                genre = rem.replace(/^TMDB\s+\d+(?:\.\d+)?\s*(?:·\s*)?/i, "").trim()
            }
            var typeLabel = mType === "tv" ? "剧集" : "电影"
            if (genre.length === 0) genre = typeLabel
            var metaParts = []
            if (rawScore.length > 0) metaParts.push("TMDB " + rawScore)
            if (yr.length > 0) metaParts.push(yr)
            if (genre.length > 0) metaParts.push(genre)
            if (genre !== typeLabel) metaParts.push(typeLabel)
            var rawDesc = String(c.description || c.synopsis || c.overview || "").trim()
            var synopsis = rawDesc.length > 0
                ? rawDesc
                : ("TMDB 收录" + typeLabel + "作品，点击查看完整档案、演职员表与全网播放源。")
            var rawPoster = c.poster_url ? String(c.poster_url) : ""
            var rawBackdrop = c.backdrop_url ? String(c.backdrop_url) : (c.backdropUrl ? String(c.backdropUrl) : "")
            var resolvedArtwork = rawBackdrop.length > 0
                ? CoreBridge.posterImageUrl(rawBackdrop)
                : (rawPoster.length > 0 ? CoreBridge.posterImageUrl(rawPoster) : "")
            mapped.push({
                id: iId, itemId: iId, mediaType: mType, tmdbId: tId, siteKey: sKey,
                configId: String(mk.config_id || "builtin-tmdb"),
                title: String(c.title || "未命名作品"),
                subtitle: (yr.length > 0 ? (yr + " · ") : "") + genre,
                metaLine: metaParts.join(" · "),
                synopsis: synopsis, score: rawScore, genre: genre, year: yr,
                site: "TMDB", latencyMs: -1,
                badge: rawScore.length > 0 ? ("TMDB " + rawScore) : typeLabel,
                posterUrl: rawPoster, backdropUrl: rawBackdrop, artworkUrl: resolvedArtwork,
                posterTone: pickTone(i), isDemo: false, continueLabel: "", url: ""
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
        return hrs > 0 ? (hrs + ":" + mm + ":" + ss) : (mm + ":" + ss)
    }

    function formatRemainingLabel(posMs, durMs) {
        if (durMs > 0 && posMs > 0) {
            var leftMs = Math.max(0, durMs - posMs)
            return leftMs < 60000 ? "即将看完" : ("剩余 " + Math.ceil(leftMs / 60000) + " 分钟")
        }
        return posMs > 0 ? ("已看 " + formatDurationMs(posMs)) : ""
    }

    function refreshContinueWatching() {
        if (demoActive) return
        var hist = CoreBridge.listWatchHistory(6)
        var mapped = []
        if (hist) {
            for (var i = 0; i < hist.length; ++i) {
                var h = hist[i]
                var mk = h.media_key || {}
                var pos = Math.max(0, Number(h.position_ms || 0))
                var dur = Math.max(0, Number(h.duration_ms || 0))
                var hasProgress = dur > 0 && pos > 0
                var prog = hasProgress ? Math.min(1.0, Math.max(0.02, pos / dur)) : 0
                var epName = String(h.episode_name || "")
                var sKey = String(mk.site_key || "")
                var iId = String(mk.item_id || "")
                var cfgId = String(mk.config_id || "desktop-active-config")
                var lineKey = String(h.line_key || "")
                var epKey = String(h.episode_key || "")
                var rawPoster = h.poster_url ? String(h.poster_url) : ""
                var siteLabel = resolveSiteDisplayName(sKey)

                mapped.push({
                    id: iId.length > 0 ? iId : String(i),
                    itemId: iId, item_id: iId, siteKey: sKey, site_key: sKey,
                    configId: cfgId, config_id: cfgId, lineKey: lineKey, line_key: lineKey,
                    episodeKey: epKey, episode_key: epKey, episodeName: epName, episode_name: epName,
                    positionMs: pos, position_ms: pos, durationMs: dur, duration_ms: dur,
                    resumePlay: true, title: String(h.title || "未命名影片"),
                    subtitle: siteLabel, episodeLabel: epName.length > 0 ? epName : "正片",
                    remaining: formatRemainingLabel(pos, dur), site: siteLabel,
                    badge: epName.length > 0 ? epName : "续播", progress: prog,
                    posterUrl: rawPoster, artworkUrl: CoreBridge.historyArtworkUrl(sKey, iId, rawPoster),
                    posterTone: pickTone(i), url: ""
                })
            }
        }
        liveContinueItems = mapped
    }

    function clearTmdbFeed() {
        tmdbHeroSlides = []; tmdbTrending = []; tmdbNowPlaying = []
        tmdbOnTheAir = []; tmdbTopRated = []; tmdbUpcoming = []
    }

    function requestRecommendations() {
        demoActive = false
        refreshContinueWatching()
        heroIndex = 0
        loadError = ""
        tmdbMissingKey = false

        if (recommendMode === "off") {
            loadingRecs = false; recsSettled = true; liveRecommendations = []
            clearTmdbFeed()
            return
        }
        loadingRecs = true
        CoreBridge.loadTmdbHomeFeedAsync()
    }

    function loadCaptureDemo() {
        demoActive = true; loadingRecs = false; recsSettled = true
        loadError = ""; tmdbMissingKey = false; clearTmdbFeed()
        heroIndex = 0; scrollView.contentY = 0

        const darkArt = "qrc:/icons/optic_bg_dark.webp"
        const lightArt = "qrc:/icons/optic_bg_light.webp"
        const cwRows = [
            ["漫长的季节", "4K HDR10 · 玩偶 4K", "第 8 集", "剩余 26 分钟", 0.72, "玩偶 4K", darkArt],
            ["极昼观测站", "4K Dolby Vision · 玩偶 4K", "第 14 集", "剩余 19 分钟", 0.81, "玩偶 4K", lightArt],
            ["繁花·沪上夜曲", "4K HDR10 · 低端影视", "第 5 集", "剩余 34 分钟", 0.45, "低端影视", darkArt],
            ["蔚蓝深渊", "4K Dolby Atmos · 家庭 NAS", "第 3 集", "剩余 11 分钟", 0.88, "家庭 NAS", lightArt]
        ]
        liveContinueItems = cwRows.map(function(r, idx) {
            return {
                id: "cw-" + idx, itemId: "cw-" + idx, siteKey: "capture_4k",
                title: r[0], subtitle: r[1], episodeLabel: r[2], remaining: r[3],
                progress: r[4], site: r[5], posterUrl: r[6], artworkUrl: r[6],
                posterTone: pickTone(idx), resumePlay: true
            }
        })

        const demoRows = [
            ["漫长的季节", "4K HDR10", "玩偶 4K", 24, "9.4", "2023", darkArt, "继续观看第 8 集", "出租车司机王响在北方工业小城桦林与妹夫龚彪联手追查套牌车，一段尘封十八年的秋日往事再度浮出水面。"],
            ["极昼观测站", "Dolby Vision", "玩偶 4K", 28, "9.1", "2024", lightArt, "继续观看第 14 集", "极夜边缘的孤岛科考站在无线电静默七十二小时后重启信标，极光之下藏着被冰封的时间褶皱。"],
            ["繁花·沪上夜曲", "4K HDR10", "低端影视", 42, "8.9", "2024", darkArt, "继续观看第 5 集", "九十年代初黄河路霓虹初上，外滩浪潮与交易所数字交错出一段关于机会、信义与告别的长歌。"],
            ["蔚蓝深渊", "4K Atmos", "纪实视界", 36, "9.3", "2024", lightArt, "继续观看第 3 集", "潜航器下潜至马里亚纳海沟两千米深处的声学盲区，在黑暗生物荧光之间记录海洋最后的秘境。"],
            ["沙丘星海：原盘典藏", "4K REMUX", "臻彩 4K", 19, "9.0", "2024", darkArt, "", "4K UHD Blu-ray 原盘直出，支持杜比视界双层流与全景声音轨无缝切换，呈现荒漠帝国的宏大史诗。"],
            ["星际信号", "4K HDR", "极光影视", 31, "8.8", "2024", lightArt, "", "射电望远镜阵列捕获来自猎户座悬臂的周期脉冲。"],
            ["苍穹回响", "Dolby Vision", "玩偶 4K", 24, "8.7", "2024", darkArt, "", "高空试飞员跨越音障与大气层的极限航程。"],
            ["白夜行者", "4K HDR10", "低端影视", 48, "9.0", "2023", lightArt, "", "北欧凛冬的刑侦档案，每一帧冷峻构图皆为线索。"],
            ["量子潮汐", "4K 60fps", "星域动漫", 55, "8.6", "2025", darkArt, "", "近未来海岸线实验室中的时间对称实验。"],
            ["山河故影", "4K 修复", "极光影视", 29, "9.2", "2022", lightArt, "", "4K 胶片修复版，保留完整颗粒质感。"],
            ["雾港航标", "4K HDR", "纪实视界", 37, "8.9", "2024", darkArt, "", "百年灯塔守望者的日记与海雾中的远航船影。"],
            ["银翼纪元", "Dolby Vision", "臻彩 4K", 22, "9.1", "2024", lightArt, "", "雨夜霓虹与机械记忆交织的赛博寓言。"]
        ]
        liveRecommendations = demoRows.map(function(d, i) {
            return {
                id: "demo-" + i, itemId: "demo-" + i, siteKey: "capture_main", configId: "capture-demo",
                title: d[0], subtitle: d[4] + " · " + d[1],
                metaLine: "评分 " + d[4] + " · " + d[1] + " · " + d[5] + " · " + d[2],
                synopsis: d[8], score: d[4], genre: "口碑精选", year: d[5],
                site: d[2], latencyMs: d[3], badge: d[1],
                posterUrl: d[6], artworkUrl: d[6], posterTone: pickTone(i),
                isDemo: true, continueLabel: d[7], url: ""
            }
        })
    }

    function handleHistoryActivated(item) {
        if (!item) return
        if (item.siteKey && item.itemId) openDetail(Object.assign({}, item, { resumePlay: true }))
        else searchTitle(item.title)
    }

    function handleCardActivated(item) {
        if (!item) return
        if (item.isDemo) homePage.compareSources(item)
        else homePage.openTmdbDetail(item)
    }

    function handleCardAmbientHover(cardKey, imageUrl, hovered) {
        if (hovered) {
            if (imageUrl.length > 0) {
                hoveredAmbientCardKey = cardKey
                ambientHoverChanged(imageUrl)
            }
        } else if (hoveredAmbientCardKey === cardKey) {
            hoveredAmbientCardKey = ""
            ambientHoverChanged("")
        }
    }

    onVisibleChanged: {
        if (!visible) {
            hoveredAmbientCardKey = ""
            ambientHoverChanged("")
        }
    }
    onRecommendModeChanged: if (!demoActive) requestRecommendations()
    Component.onCompleted: requestRecommendations()

    Connections {
        target: CoreBridge
        function onTmdbHomeFeedLoaded(ok, data, error) {
            if (homePage.demoActive || homePage.recommendMode !== "tmdb") return
            homePage.loadingRecs = false
            homePage.recsSettled = true
            if (!ok) {
                homePage.clearTmdbFeed()
                var errText = String(error || "")
                if (errText.indexOf("TMDB_KEY_MISSING") >= 0) {
                    homePage.tmdbMissingKey = true
                    homePage.loadError = ""
                } else {
                    homePage.tmdbMissingKey = false
                    homePage.loadError = errText.length > 0 ? errText : "TMDB 推荐加载失败"
                }
                return
            }
            homePage.tmdbMissingKey = false
            homePage.loadError = ""
            homePage.heroIndex = 0
            var feed = data || ({})
            var trendingList = homePage.mapTmdbCards(feed.trending || [])
            var heroList = homePage.mapTmdbCards(feed.hero || [])
            homePage.tmdbHeroSlides = heroList.length > 0 ? heroList : trendingList.slice(0, 5)
            homePage.tmdbTrending = trendingList
            homePage.tmdbNowPlaying = homePage.mapTmdbCards(feed.now_playing || [])
            homePage.tmdbOnTheAir = homePage.mapTmdbCards(feed.on_the_air || [])
            homePage.tmdbTopRated = homePage.mapTmdbCards(feed.top_rated || [])
            homePage.tmdbUpcoming = homePage.mapTmdbCards(feed.upcoming || [])
        }
        function onTmdbConfigChanged() {
            if (!homePage.demoActive) homePage.requestRecommendations()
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
        topMargin: 0
        contentWidth: width
        contentHeight: mainColumn.implicitHeight + 40
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: CatalogScrollBar {}

        ColumnLayout {
            id: mainColumn
            width: scrollView.width
            spacing: 0

            HomeHeroSection {
                id: heroSection
                recommendMode: homePage.recommendMode
                heroArtworkUrl: homePage.heroArtworkUrl
                pageVisible: homePage.visible
                pageScrolled: homePage.scrolled
                tmdbMissingKey: homePage.tmdbMissingKey
                activeSiteKey: homePage.activeSiteKey
                heroSlides: homePage.heroSlides
                currentHero: homePage.currentHero
                heroIndex: homePage.heroIndex
                loadingRecs: homePage.loadingRecs
                loadError: homePage.loadError
                isCurrentFavorited: homePage.isCurrentHeroFavorited
                onHeroIndexSelected: function(idx) { homePage.heroIndex = idx }
                onCardActivated: function(item) { homePage.handleCardActivated(item) }
                onSearchHeroRequested: function(item) { if (item && item.title) homePage.searchTitle(item.title) }
                onCompareSourcesRequested: function(item) { homePage.compareSources(item) }
                onToggleFavoriteRequested: function(item) {
                    homePage.toggleFavorite(item)
                    homePage.favoriteVersion++
                }
                onOpenTmdbSettingsRequested: homePage.openTmdbSettings()
                onSwitchSourceRequested: homePage.openSourceModal()
                onReloadRequested: homePage.requestRecommendations()
            }

            Rectangle {
                visible: homePage.recommendMode === "off"
                Layout.fillWidth: true
                Layout.leftMargin: 40
                Layout.rightMargin: 40
                Layout.topMargin: 24
                implicitHeight: 80
                radius: Theme.radiusLg
                color: Theme.bgElev
                border.width: 1
                border.color: Theme.line

                RowLayout {
                    anchors { fill: parent; leftMargin: 20; rightMargin: 20 }
                    spacing: 14

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 3
                        Text { text: "首页推荐已关闭"; color: Theme.tx; font.pixelSize: Theme.fontModalTitle; font.weight: Font.Bold }
                        Text { text: "可在「偏好设置 → 外观与放映室推荐」中重新开启 TMDB 放映室。"; color: Theme.tx2; font.pixelSize: Theme.fontCaption }
                    }

                    CinemaPillButton {
                        variant: "primary"; buttonHeight: 32; fontSize: Theme.fontCaption
                        text: "浏览 TMDB 片库"
                        onClicked: homePage.openCatalog()
                    }
                }
            }

            ColumnLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 40
                Layout.rightMargin: 40
                Layout.topMargin: homePage.recommendMode === "off" ? 28 : (Theme.darkMode ? 4 : -12)
                spacing: 32

                HomeContinueTrack {
                    visible: homePage.liveContinueItems.length > 0
                    items: homePage.liveContinueItems
                    backdropSource: homePage.backdropSource
                    tonePalette: homePage.tonePalette
                    onItemActivated: function(item) { homePage.handleHistoryActivated(item) }
                    onCardAmbientHoverChanged: function(key, url, hovered) { homePage.handleCardAmbientHover(key, url, hovered) }
                    onContextMenuRequested: function(item, gx, gy) { homePage.contextMenuRequested(item, gx, gy) }
                }

                HomePosterShelf {
                    visible: homePage.recommendMode !== "off" && (!homePage.tmdbMissingKey || homePage.demoActive)
                    title: "本周热门趋势"
                    actionText: "探索电影片库"
                    items: homePage.demoActive ? homePage.liveRecommendations.slice(0, 6) : homePage.tmdbTrending.slice(0, 6)
                    showEmptyFallback: !homePage.tmdbMissingKey
                    loadingRecs: homePage.loadingRecs
                    loadError: homePage.loadError
                    backdropSource: homePage.backdropSource
                    tonePalette: homePage.tonePalette
                    onHeaderActionTriggered: homePage.openCatalogPreset("movie", "popularity.desc")
                    onReloadRequested: homePage.requestRecommendations()
                    onCardActivated: function(item) { homePage.handleCardActivated(item) }
                    onCardAmbientHoverChanged: function(key, url, hovered) { homePage.handleCardAmbientHover(key, url, hovered) }
                    onContextMenuRequested: function(item, gx, gy) { homePage.contextMenuRequested(item, gx, gy) }
                }

                HomePosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && (homePage.demoActive ? homePage.liveRecommendations.length > 6 : homePage.tmdbNowPlaying.length > 0)
                    title: "院线正在热映"
                    actionText: "查看全部电影"
                    items: homePage.demoActive ? homePage.liveRecommendations.slice(6, 12) : homePage.tmdbNowPlaying.slice(0, 6)
                    backdropSource: homePage.backdropSource
                    tonePalette: homePage.tonePalette
                    onHeaderActionTriggered: homePage.openCatalogPreset("movie", "release_date.desc")
                    onCardActivated: function(item) { homePage.handleCardActivated(item) }
                    onCardAmbientHoverChanged: function(key, url, hovered) { homePage.handleCardAmbientHover(key, url, hovered) }
                    onContextMenuRequested: function(item, gx, gy) { homePage.contextMenuRequested(item, gx, gy) }
                }

                HomePosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && !homePage.demoActive && homePage.tmdbOnTheAir.length > 0
                    title: "热播剧集"
                    actionText: "查看全部剧集"
                    items: homePage.tmdbOnTheAir.slice(0, 6)
                    backdropSource: homePage.backdropSource
                    tonePalette: homePage.tonePalette
                    onHeaderActionTriggered: homePage.openCatalogPreset("tv", "popularity.desc")
                    onCardActivated: function(item) { homePage.handleCardActivated(item) }
                    onCardAmbientHoverChanged: function(key, url, hovered) { homePage.handleCardAmbientHover(key, url, hovered) }
                    onContextMenuRequested: function(item, gx, gy) { homePage.contextMenuRequested(item, gx, gy) }
                }

                HomePosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && !homePage.demoActive && homePage.tmdbTopRated.length > 0
                    title: "口碑高分典藏"
                    actionText: "按评分浏览"
                    items: homePage.tmdbTopRated.slice(0, 6)
                    backdropSource: homePage.backdropSource
                    tonePalette: homePage.tonePalette
                    onHeaderActionTriggered: homePage.openCatalogPreset("movie", "vote_average.desc")
                    onCardActivated: function(item) { homePage.handleCardActivated(item) }
                    onCardAmbientHoverChanged: function(key, url, hovered) { homePage.handleCardAmbientHover(key, url, hovered) }
                    onContextMenuRequested: function(item, gx, gy) { homePage.contextMenuRequested(item, gx, gy) }
                }

                HomePosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && !homePage.demoActive && homePage.tmdbUpcoming.length > 0
                    title: "即将上映"
                    items: homePage.tmdbUpcoming.slice(0, 6)
                    backdropSource: homePage.backdropSource
                    tonePalette: homePage.tonePalette
                    onCardActivated: function(item) { homePage.handleCardActivated(item) }
                    onCardAmbientHoverChanged: function(key, url, hovered) { homePage.handleCardAmbientHover(key, url, hovered) }
                    onContextMenuRequested: function(item, gx, gy) { homePage.contextMenuRequested(item, gx, gy) }
                }
            }
        }
    }
}
