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
    readonly property bool heroHovered: heroBanner.hovered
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
            if (String(sites[i].key || "") === key)
                return String(sites[i].name || key)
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
                id: iId,
                itemId: iId,
                mediaType: mType,
                tmdbId: tId,
                siteKey: sKey,
                configId: String(mk.config_id || "builtin-tmdb"),
                title: String(c.title || "未命名作品"),
                subtitle: (yr.length > 0 ? (yr + " · ") : "") + genre,
                metaLine: metaParts.join(" · "),
                synopsis: synopsis,
                score: rawScore,
                genre: genre,
                year: yr,
                site: "TMDB",
                latencyMs: -1,
                badge: rawScore.length > 0 ? ("TMDB " + rawScore) : typeLabel,
                posterUrl: rawPoster,
                backdropUrl: rawBackdrop,
                artworkUrl: resolvedArtwork,
                posterTone: pickTone(i),
                isDemo: false,
                continueLabel: "",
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
                    itemId: iId,
                    item_id: iId,
                    siteKey: sKey,
                    site_key: sKey,
                    configId: cfgId,
                    config_id: cfgId,
                    lineKey: lineKey,
                    line_key: lineKey,
                    episodeKey: epKey,
                    episode_key: epKey,
                    episodeName: epName,
                    episode_name: epName,
                    positionMs: pos,
                    position_ms: pos,
                    durationMs: dur,
                    duration_ms: dur,
                    resumePlay: true,
                    title: String(h.title || "未命名影片"),
                    subtitle: siteLabel,
                    episodeLabel: epName.length > 0 ? epName : "正片",
                    remaining: formatRemainingLabel(pos, dur),
                    site: siteLabel,
                    badge: epName.length > 0 ? epName : "续播",
                    progress: prog,
                    posterUrl: rawPoster,
                    artworkUrl: rawPoster.length > 0 ? CoreBridge.posterImageUrl(rawPoster) : "",
                    posterTone: pickTone(i),
                    url: ""
                })
            }
        }
        liveContinueItems = mapped
    }

    function clearTmdbFeed() {
        tmdbHeroSlides = []
        tmdbTrending = []
        tmdbNowPlaying = []
        tmdbOnTheAir = []
        tmdbTopRated = []
        tmdbUpcoming = []
    }

    function requestRecommendations() {
        demoActive = false
        refreshContinueWatching()
        heroIndex = 0
        loadError = ""
        tmdbMissingKey = false

        if (recommendMode === "off") {
            loadingRecs = false
            recsSettled = true
            liveRecommendations = []
            clearTmdbFeed()
            return
        }
        loadingRecs = true
        CoreBridge.loadTmdbHomeFeedAsync()
    }

    function loadCaptureDemo() {
        demoActive = true
        loadingRecs = false
        recsSettled = true
        loadError = ""
        tmdbMissingKey = false
        clearTmdbFeed()
        heroIndex = 0
        scrollView.contentY = 0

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
            if (!homePage.demoActive) {
                homePage.requestRecommendations()
            }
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

            // Full-Bleed 472px Cinema Hero (bleeds seamlessly beneath the 56px transparent header)
            Item {
                id: heroSection
                Layout.fillWidth: true
                Layout.preferredHeight: homePage.recommendMode !== "off" ? (Theme.darkMode ? 488 : 524) : 56

                // Sibling backdrop item (never an ancestor of heroBanner -> zero Shader recursion)
                Item {
                    id: heroVisualBackdrop
                    anchors.fill: parent
                    visible: homePage.recommendMode !== "off"

                    Rectangle {
                        anchors.fill: parent
                        color: Theme.bg
                    }

                    Canvas {
                        id: heroColorSample
                        width: 8
                        height: 8
                        opacity: 0
                        property string imageUrl: homePage.heroArtworkUrl.toString()
                        property string loadedUrl: ""
                        property color hue: "transparent"
                        onImageUrlChanged: {
                            if (loadedUrl.length) unloadImage(loadedUrl)
                            loadedUrl = imageUrl
                            if (loadedUrl.length) loadImage(loadedUrl)
                            else hue = "transparent"
                        }
                        onImageLoaded: requestPaint()
                        onPaint: {
                            if (!loadedUrl.length || !isImageLoaded(loadedUrl)) return
                            const ctx = getContext("2d")
                            ctx.clearRect(0, 0, width, height)
                            ctx.drawImage(loadedUrl, 0, 0, width, height)
                            const pixels = ctx.getImageData(0, 0, width, height).data
                            let red = 0, green = 0, blue = 0, weight = 0
                            for (let i = 0; i < pixels.length; i += 4) {
                                const r = pixels[i], g = pixels[i + 1], b = pixels[i + 2]
                                const w = (Math.max(r, g, b) - Math.min(r, g, b)) * pixels[i + 3]
                                red += r * w; green += g * w; blue += b * w; weight += w
                            }
                            hue = weight > 0 ? Qt.rgba(red / weight / 255, green / weight / 255, blue / weight / 255, 1) : "transparent"
                        }
                    }

                    CrossfadeBackdrop {
                        anchors.fill: parent
                        src: homePage.heroArtworkUrl
                        ambientHue: heroColorSample.hue
                        blurStage: false
                        kenBurns: true
                        kenBurnsPaused: !homePage.visible || homePage.scrolled || homePage.heroHovered
                    }

                    // True Full-Bleed Optical Dissolve Veil:
                    // 1) Top header legibility scrim
                    // 2) Left-side cinema text-protection veil (never creates a dark knife edge across the bottom)
                    // 3) Silky multi-stop cubic dissolve melting the actual photograph smoothly into Theme.bg
                    Item {
                        anchors.fill: parent
                        visible: homePage.currentHero !== null

                        // Top edge scrim for crisp transparent header nav
                        Rectangle {
                            anchors { top: parent.top; left: parent.left; right: parent.right }
                            height: 112
                            gradient: Gradient {
                                GradientStop { position: 0.0; color: "#8C080A10" }
                                GradientStop { position: 0.55; color: "#36080A10" }
                                GradientStop { position: 1.0; color: "transparent" }
                            }
                        }

                        // Left-side horizontal text-protection veil (full height so zero internal seam)
                        Rectangle {
                            anchors.fill: parent
                            gradient: Gradient {
                                orientation: Gradient.Horizontal
                                GradientStop { position: 0.00; color: Theme.darkMode ? "#CC090A0E" : "#B2080A10" }
                                GradientStop { position: 0.42; color: Theme.darkMode ? "#54090A0E" : "#4A080A10" }
                                GradientStop { position: 0.72; color: Theme.darkMode ? "#12090A0E" : "#0D080A10" }
                                GradientStop { position: 1.00; color: "transparent" }
                            }
                        }

                        // Soft bell-curve dark cushion behind hero title & buttons (fades to transparent at both top & bottom in light mode -> ZERO seam!)
                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: 280
                            gradient: Gradient {
                                GradientStop { position: 0.00; color: "transparent" }
                                GradientStop { position: 0.42; color: Theme.darkMode ? "#52090A0E" : "#38080A10" }
                                GradientStop { position: 0.68; color: Theme.darkMode ? "#99090A0E" : "#4D080A10" }
                                GradientStop { position: 1.00; color: Theme.darkMode ? Theme.bg : "transparent" }
                            }
                        }

                        // Silky cubic full-bleed photo-to-canvas dissolve straight into Theme.bg
                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: Theme.darkMode ? 172 : 168
                            gradient: Gradient {
                                GradientStop { position: 0.00; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.00) }
                                GradientStop { position: 0.22; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.10) }
                                GradientStop { position: 0.46; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.36) }
                                GradientStop { position: 0.70; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.74) }
                                GradientStop { position: 0.88; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.94) }
                                GradientStop { position: 1.00; color: Theme.bg }
                            }
                        }
                    }
                }

                HomeHeroBanner {
                    id: heroBanner
                    anchors.fill: parent
                    backdropSource: heroVisualBackdrop
                    recommendMode: homePage.recommendMode
                    tmdbMissingKey: homePage.tmdbMissingKey
                    activeSiteKey: homePage.activeSiteKey
                    activeSiteName: "TMDB"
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
            }

            // Recommend Mode Off Notice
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
                        variant: "primary"
                        buttonHeight: 32
                        fontSize: Theme.fontCaption
                        text: "浏览 TMDB 片库"
                        onClicked: homePage.openCatalog()
                    }
                }
            }

            // Below Hero: Horizontal Continue Watching Track + Multi-Column MediaPosterCard Shelves
            ColumnLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 40
                Layout.rightMargin: 40
                Layout.topMargin: homePage.recommendMode === "off" ? 28 : (Theme.darkMode ? 4 : -12)
                spacing: 32

                // 1. Continue Watching Horizontal Frosted Glass Track (ContinueWideCard + PrismBar)
                ColumnLayout {
                    visible: homePage.liveContinueItems.length > 0
                    Layout.fillWidth: true
                    spacing: 14

                    HomeSectionHeader {
                        Layout.fillWidth: true
                        title: "继续观看"
                    }

                    Item {
                        id: cwTrackBox
                        Layout.fillWidth: true
                        Layout.preferredHeight: cwTrack.height

                        readonly property bool hasOverflow: cwTrack.contentWidth > cwTrack.width + 2
                        readonly property bool canScrollLeft: cwTrack.contentX > 2
                        readonly property bool canScrollRight: cwTrack.contentX < (cwTrack.contentWidth - cwTrack.width - 2)
                        readonly property real pageStep: Math.max(cwRow.cardWidth + cwRow.spacing, Math.floor(cwTrack.width * 0.72))

                        function scrollBy(delta) {
                            const maxX = Math.max(0, cwTrack.contentWidth - cwTrack.width)
                            const targetX = Math.max(0, Math.min(maxX, cwTrack.contentX + delta))
                            if (Motion.reduced) {
                                cwTrack.contentX = targetX
                            } else {
                                cwScrollAnim.stop()
                                cwScrollAnim.from = cwTrack.contentX
                                cwScrollAnim.to = targetX
                                cwScrollAnim.start()
                            }
                        }

                        HoverHandler { id: cwAreaHover }

                        NumberAnimation {
                            id: cwScrollAnim
                            target: cwTrack
                            property: "contentX"
                            duration: Theme.durProgressMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }

                        Flickable {
                            id: cwTrack
                            width: parent.width
                            height: cwRow.implicitHeight + 12
                            contentWidth: cwRow.implicitWidth
                            contentHeight: cwRow.implicitHeight + 12
                            clip: true
                            boundsBehavior: Flickable.StopAtBounds
                            ScrollBar.horizontal: ScrollBar { policy: ScrollBar.AsNeeded; height: 4 }

                            Row {
                                id: cwRow
                                y: 6
                                spacing: 20
                                readonly property real cardWidth: Math.max(240, Math.floor((cwTrack.width - spacing * 3) / 4))

                                Repeater {
                                    model: homePage.liveContinueItems
                                    delegate: ContinueWideCard {
                                        required property var modelData
                                        required property int index
                                        width: cwRow.cardWidth
                                        cornerRadius: Theme.radiusXl
                                        backdropSource: homePage.backdropSource
                                        imageSource: modelData.artworkUrl || CoreBridge.posterImageUrl(modelData.posterUrl)
                                        title: modelData.title
                                        subtitle: modelData.subtitle || modelData.site
                                        episodeLabel: modelData.episodeLabel
                                        remainingText: modelData.remaining
                                        progress: modelData.progress
                                        placeholderColor: homePage.pickTone(index)
                                        onClicked: homePage.handleHistoryActivated(modelData)
                                        onHoveredChanged: function(hovered) {
                                            const url = modelData.posterUrl ? String(modelData.posterUrl) : ""
                                            const cardKey = "cw:" + index + ":" + url
                                            if (hovered) {
                                                if (url.length > 0) {
                                                    homePage.hoveredAmbientCardKey = cardKey
                                                    homePage.ambientHoverChanged(url)
                                                }
                                            } else if (homePage.hoveredAmbientCardKey === cardKey) {
                                                homePage.hoveredAmbientCardKey = ""
                                                homePage.ambientHoverChanged("")
                                            }
                                        }
                                        onContextMenuRequested: function(gx, gy) {
                                            homePage.contextMenuRequested(modelData, gx, gy)
                                        }
                                    }
                                }
                            }
                        }

                        // Subtle edge fade hints only when horizontal track overflows significantly
                        Rectangle {
                            anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
                            width: 20
                            z: 2
                            visible: opacity > 0.01
                            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollLeft ? 1.0 : 0.0
                            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
                            gradient: Gradient {
                                orientation: Gradient.Horizontal
                                GradientStop { position: 0.0; color: Qt.alpha(Theme.bg, 0.72) }
                                GradientStop { position: 1.0; color: "transparent" }
                            }
                        }

                        Rectangle {
                            anchors { right: parent.right; top: parent.top; bottom: parent.bottom }
                            width: 20
                            z: 2
                            visible: opacity > 0.01
                            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollRight ? 1.0 : 0.0
                            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
                            gradient: Gradient {
                                orientation: Gradient.Horizontal
                                GradientStop { position: 0.0; color: "transparent" }
                                GradientStop { position: 1.0; color: Qt.alpha(Theme.bg, 0.72) }
                            }
                        }

                        CinemaPillButton {
                            id: cwPrevBtn
                            anchors { left: parent.left; leftMargin: 8 }
                            y: 6 + Math.max(0, Math.round((cwRow.cardWidth * 9 / 16) / 2) - 18)
                            z: 3
                            variant: "circle"
                            glassVariant: Theme.darkMode ? "cinema" : "surface"
                            buttonHeight: 36
                            iconName: "chevL"
                            iconSize: 16
                            backdropSource: homePage.backdropSource
                            visible: opacity > 0.01
                            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollLeft && (cwAreaHover.hovered || hovered) ? 1.0 : 0.0
                            Accessible.name: "向左翻页"
                            onClicked: cwTrackBox.scrollBy(-cwTrackBox.pageStep)
                            HoverHandler { cursorShape: Qt.PointingHandCursor }
                            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
                        }

                        CinemaPillButton {
                            id: cwNextBtn
                            anchors { right: parent.right; rightMargin: 8 }
                            y: 6 + Math.max(0, Math.round((cwRow.cardWidth * 9 / 16) / 2) - 18)
                            z: 3
                            variant: "circle"
                            glassVariant: Theme.darkMode ? "cinema" : "surface"
                            buttonHeight: 36
                            iconName: "chevR"
                            iconSize: 16
                            backdropSource: homePage.backdropSource
                            visible: opacity > 0.01
                            opacity: cwTrackBox.hasOverflow && cwTrackBox.canScrollRight && (cwAreaHover.hovered || hovered) ? 1.0 : 0.0
                            Accessible.name: "向右翻页"
                            onClicked: cwTrackBox.scrollBy(cwTrackBox.pageStep)
                            HoverHandler { cursorShape: Qt.PointingHandCursor }
                            Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs } }
                        }
                    }
                }

                // 2. TMDB Multi-Column Cinema Shelves
                PosterShelf {
                    visible: homePage.recommendMode !== "off" && (!homePage.tmdbMissingKey || homePage.demoActive)
                    title: "本周热门趋势"
                    actionText: "探索电影片库"
                    items: homePage.demoActive ? homePage.liveRecommendations.slice(0, 6) : homePage.tmdbTrending.slice(0, 6)
                    showEmptyFallback: !homePage.tmdbMissingKey
                    onHeaderActionTriggered: homePage.openCatalogPreset("movie", "popularity.desc")
                }

                PosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && (homePage.demoActive ? homePage.liveRecommendations.length > 6 : homePage.tmdbNowPlaying.length > 0)
                    title: "院线正在热映"
                    actionText: "查看全部电影"
                    items: homePage.demoActive ? homePage.liveRecommendations.slice(6, 12) : homePage.tmdbNowPlaying.slice(0, 6)
                    onHeaderActionTriggered: homePage.openCatalogPreset("movie", "release_date.desc")
                }

                PosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && !homePage.demoActive && homePage.tmdbOnTheAir.length > 0
                    title: "热播剧集"
                    actionText: "查看全部剧集"
                    items: homePage.tmdbOnTheAir.slice(0, 6)
                    onHeaderActionTriggered: homePage.openCatalogPreset("tv", "popularity.desc")
                }

                PosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && !homePage.demoActive && homePage.tmdbTopRated.length > 0
                    title: "口碑高分典藏"
                    actionText: "按评分浏览"
                    items: homePage.tmdbTopRated.slice(0, 6)
                    onHeaderActionTriggered: homePage.openCatalogPreset("movie", "vote_average.desc")
                }

                PosterShelf {
                    visible: homePage.recommendMode !== "off" && !homePage.tmdbMissingKey
                        && !homePage.demoActive && homePage.tmdbUpcoming.length > 0
                    title: "即将上映"
                    items: homePage.tmdbUpcoming.slice(0, 6)
                }
            }
        }
    }

    component HomeSectionHeader: RowLayout {
        id: secHeader
        property string title: ""
        property string helperText: ""
        property string actionText: ""
        default property alias extraSlot: secExtraSlot.data
        signal actionClicked()

        Layout.fillWidth: true
        spacing: 12

        Text {
            Layout.fillWidth: true
            text: secHeader.title
            color: Theme.tx
            font.pixelSize: 18
            font.weight: Font.Bold
            font.letterSpacing: -0.36
            elide: Text.ElideRight
        }

        Text {
            visible: secHeader.helperText.length > 0
            Layout.alignment: Qt.AlignBaseline | Qt.AlignVCenter
            text: secHeader.helperText
            color: Theme.tx3
            font.pixelSize: Theme.fontCaption
        }

        RowLayout {
            id: secExtraSlot
            visible: children.length > 0
            spacing: 8
        }

        Item {
            id: secActionBtn
            visible: secHeader.actionText.length > 0
            Layout.preferredWidth: secActionLabel.implicitWidth + 8
            Layout.preferredHeight: 32

            PressScale {
                target: secActionBtn
                pressed: secActionMouse.pressed
                hoverScale: 1.03
                pressScale: 0.96
            }

            HoverHandler { id: secActionHover }

            MouseArea {
                id: secActionMouse
                anchors.fill: parent
                cursorShape: Qt.PointingHandCursor
                onClicked: secHeader.actionClicked()
            }

            Text {
                id: secActionLabel
                anchors.centerIn: parent
                text: secHeader.actionText
                color: Theme.accent
                font.pixelSize: Theme.fontCaption
                font.weight: Font.DemiBold
                font.underline: secActionHover.hovered
                opacity: secActionHover.hovered ? 0.85 : 1.0
                Behavior on opacity {
                    NumberAnimation {
                        duration: Motion.reduced ? 0 : Theme.durPressMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }
            }
        }
    }

    component PosterShelf: ColumnLayout {
        id: shelf
        property string title: ""
        property string subtitle: ""
        property string actionText: ""
        property var items: []
        property bool showEmptyFallback: false
        signal headerActionTriggered()

        Layout.fillWidth: true
        spacing: 16

        HomeSectionHeader {
            Layout.fillWidth: true
            title: shelf.title
            helperText: shelf.subtitle
            actionText: shelf.actionText
            onActionClicked: shelf.headerActionTriggered()
        }

        // Loading skeleton grid (replaces bare box while fetching recommendations)
        Flow {
            id: skeletonFlow
            visible: shelf.showEmptyFallback && homePage.loadingRecs && shelf.items.length === 0
            Layout.fillWidth: true
            Layout.preferredHeight: implicitHeight
            spacing: 20
            readonly property int cols: width < 760 ? 4 : (width < 920 ? 5 : 6)
            readonly property real cardWidth: Math.max(130, Math.floor((width - spacing * (cols - 1)) / cols))
            property real pulseAlpha: 0.72

            SequentialAnimation {
                running: skeletonFlow.visible && !Motion.reduced
                loops: Animation.Infinite
                NumberAnimation { target: skeletonFlow; property: "pulseAlpha"; from: 0.52; to: 0.9; duration: 950; easing.type: Easing.InOutSine }
                NumberAnimation { target: skeletonFlow; property: "pulseAlpha"; from: 0.9; to: 0.52; duration: 950; easing.type: Easing.InOutSine }
            }

            Repeater {
                model: skeletonFlow.cols
                delegate: Column {
                    width: skeletonFlow.cardWidth
                    spacing: 10
                    opacity: skeletonFlow.pulseAlpha

                    Rectangle {
                        width: parent.width
                        height: Math.round(width * 1.5)
                        radius: 12
                        color: Theme.bgElev2
                        border.width: 1
                        border.color: Theme.line

                        IrisIcon {
                            anchors.centerIn: parent
                            name: "film"
                            size: 22
                            color: Theme.tx3
                            opacity: 0.48
                        }
                    }

                    Column {
                        width: parent.width
                        spacing: 5
                        Rectangle { width: Math.round(parent.width * 0.72); height: 13; radius: 6; color: Theme.fill2 }
                        Rectangle { width: Math.round(parent.width * 0.46); height: 11; radius: 5; color: Theme.fill }
                    }
                }
            }
        }

        Rectangle {
            visible: shelf.showEmptyFallback && !homePage.loadingRecs && shelf.items.length === 0
            Layout.fillWidth: true
            implicitHeight: 152
            radius: Theme.radiusLg
            color: Theme.bgElev
            border.width: 1
            border.color: Theme.line

            ColumnLayout {
                anchors.centerIn: parent
                spacing: 10

                IrisIcon {
                    Layout.alignment: Qt.AlignHCenter
                    name: homePage.loadError.length > 0 ? "info" : "film"
                    size: 20
                    color: homePage.loadError.length > 0 ? Theme.warn : Theme.tx3
                }

                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: homePage.loadError.length > 0 ? ("加载失败：" + homePage.loadError) : "暂无推荐影片"
                    color: homePage.loadError.length > 0 ? Theme.warn : Theme.tx2
                    font.pixelSize: Theme.fontCaption
                }

                CinemaPillButton {
                    Layout.alignment: Qt.AlignHCenter
                    buttonHeight: 32
                    fontSize: Theme.fontCaption
                    text: "刷新重试"
                    backdropSource: homePage.backdropSource
                    onClicked: homePage.requestRecommendations()
                }
            }
        }

        Flow {
            id: posterFlow
            visible: shelf.items.length > 0
            Layout.fillWidth: true
            Layout.preferredHeight: implicitHeight
            spacing: 20
            readonly property int cols: width < 760 ? 4 : (width < 920 ? 5 : 6)
            readonly property real cardWidth: Math.max(130, Math.floor((width - spacing * (cols - 1)) / cols))

            Repeater {
                model: shelf.items
                delegate: MediaPosterCard {
                    required property var modelData
                    required property int index
                    width: posterFlow.cardWidth
                    cornerRadius: 12
                    posterSource: modelData.posterUrl
                        ? CoreBridge.posterImageUrl(modelData.posterUrl)
                        : (modelData.artworkUrl || "")
                    title: modelData.title
                    subtitle: modelData.subtitle
                    siteName: modelData.site || ""
                    latencyMs: -1
                    badgeText: modelData.badge || ""
                    showScoreOverlay: true
                    scoreText: {
                        const s = String(modelData.score || "").trim()
                        if (s.length === 0) return ""
                        return s.indexOf("TMDB") >= 0 ? s : ("TMDB " + s)
                    }
                    placeholderColor: homePage.pickTone(index)
                    onClicked: homePage.handleCardActivated(modelData)
                    onHoveredChanged: function(hovered) {
                        const url = modelData.posterUrl ? String(modelData.posterUrl) : ""
                        const cardKey = shelf.title + ":" + index + ":" + url
                        if (hovered) {
                            if (url.length > 0) {
                                homePage.hoveredAmbientCardKey = cardKey
                                homePage.ambientHoverChanged(url)
                            }
                        } else if (homePage.hoveredAmbientCardKey === cardKey) {
                            homePage.hoveredAmbientCardKey = ""
                            homePage.ambientHoverChanged("")
                        }
                    }
                    onContextMenuRequested: function(gx, gy) {
                        homePage.contextMenuRequested(modelData, gx, gy)
                    }
                }
            }
        }
    }
}
