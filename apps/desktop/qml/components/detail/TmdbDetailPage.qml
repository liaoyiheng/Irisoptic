pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import QtQuick.Window
import Irisoptic.Desktop
import Irisoptic.Core 1.0

Item {
    id: pageRoot

    property bool opened: false; property int favoriteVersion: 0
    signal searchTitle(string query); signal toggleFavorite(var item); signal closed()

    property string activeMediaType: ""; property real activeTmdbId: 0; property var seedData: ({})
    property var liveDetail: null; property var seasonDetail: null; property var collectionDetail: null
    property int selectedSeasonNumber: -1; property bool loadingDetail: false; property bool loadingSeason: false
    property string detailError: ""; property bool favorited: false; property var historyStack: []
    property bool lightboxOpen: false; property int lightboxIndex: 0

    readonly property var d: liveDetail || ({})
    readonly property string activeItemId: activeTmdbId > 0 ? (activeMediaType + ":" + Math.floor(activeTmdbId)) : ""
    readonly property string displayTitle: d.title ? String(d.title) : String((seedData && seedData.title) || "TMDB 作品详情")
    readonly property string displayOriginalTitle: d.original_title ? String(d.original_title) : String((seedData && seedData.originalTitle) || "")
    readonly property string displayTagline: d.tagline ? String(d.tagline).trim() : ""
    readonly property string displayOverview: (d.overview && String(d.overview).trim().length > 0) ? String(d.overview).trim() : String((seedData && (seedData.synopsis || seedData.description)) || "暂无剧情简介。")
    readonly property string displayPosterRaw: d.poster_url ? String(d.poster_url) : String((seedData && (seedData.posterUrl || seedData.poster_url)) || "")
    readonly property string displayBackdropRaw: d.backdrop_url ? String(d.backdrop_url) : String((seedData && (seedData.backdropUrl || seedData.backdrop_url)) || "")
    readonly property string resolvedPosterUrl: displayPosterRaw.length > 0 ? CoreBridge.posterImageUrl(displayPosterRaw) : ""
    readonly property string resolvedBackdropUrl: displayBackdropRaw.length > 0 ? CoreBridge.posterImageUrl(displayBackdropRaw) : ""
    readonly property string resolvedLogoUrl: (d.logo_url && String(d.logo_url).length > 0) ? CoreBridge.posterImageUrl(String(d.logo_url)) : ""
    readonly property real voteAverage: d.vote_average !== undefined ? Number(d.vote_average) : Number((seedData && seedData.score) || 0)
    readonly property int voteCount: Number(d.vote_count || 0)
    readonly property string displayYear: d.year ? String(d.year) : String((seedData && seedData.year) || "")
    readonly property string displayStatus: d.status ? String(d.status) : String((seedData && seedData.badge) || "")
    readonly property string displayCert: d.certification ? String(d.certification) : ""
    readonly property int runtimeMinutes: Number(d.runtime_minutes || 0)
    readonly property var genresList: d.genres || []; readonly property var networksList: d.networks || []
    readonly property var watchProvidersList: d.watch_providers || []; readonly property var videosList: d.videos || []
    readonly property var backdropsList: d.backdrops || []; readonly property var recommendationsList: d.recommendations || []
    readonly property bool useLightChrome: pageScroll.contentY < 220

    readonly property string creditsSummaryLine: {
        var parts = []
        if (d.directors && d.directors.length > 0) parts.push("导演：" + d.directors.join(" / "))
        if (d.created_by && d.created_by.length > 0) parts.push("主创：" + d.created_by.join(" / "))
        if (d.writers && d.writers.length > 0) parts.push("编剧：" + d.writers.slice(0, 3).join(" / "))
        return parts.join("   ·   ")
    }

    readonly property var archiveRows: {
        if (!liveDetail) return []
        var rows = []
        if (displayOriginalTitle.length > 0) rows.push({ label: "原名", value: displayOriginalTitle })
        if (d.original_language) {
            var langs = [String(d.original_language).toUpperCase()]
            if (d.spoken_languages && d.spoken_languages.length > 0) langs.push(d.spoken_languages.join(" / "))
            rows.push({ label: "语言", value: langs.join(" · ") })
        }
        var countries = (d.production_countries && d.production_countries.length > 0) ? d.production_countries : (d.origin_countries || [])
        if (countries.length > 0) rows.push({ label: "出品国家/地区", value: countries.join(" / ") })
        if (d.production_companies && d.production_companies.length > 0) {
            var cos = []
            for (var i = 0; i < Math.min(3, d.production_companies.length); ++i) cos.push(String(d.production_companies[i].name || ""))
            rows.push({ label: "制片公司", value: cos.filter(Boolean).join(" / ") })
        }
        if (activeMediaType === "movie") {
            rows.push({ label: "制作预算", value: formatUsd(d.budget) })
            rows.push({ label: "全球票房", value: formatUsd(d.revenue) })
        }
        if (d.next_episode_label || d.next_episode_air_date) {
            rows.push({ label: "下集播出", value: [d.next_episode_label || "", d.next_episode_air_date || ""].filter(Boolean).join(" · ") })
        }
        if (d.release_date) rows.push({ label: activeMediaType === "tv" ? "首播日期" : "上映日期", value: String(d.release_date) })
        if (d.last_air_date) rows.push({ label: "最近播出", value: String(d.last_air_date) })
        if (d.imdb_id) rows.push({ label: "IMDb", value: String(d.imdb_id) })
        return rows
    }

    visible: opened || opacity > 0.01
    opacity: opened ? 1.0 : 0.0
    transform: Translate {
        y: pageRoot.opened ? 0 : 10
        Behavior on y { NumberAnimation { duration: Motion.reduced ? 0 : 220; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
    }
    Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : 220; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }

    onFavoriteVersionChanged: syncFavoriteState()

    function formatCommaInt(n) { return String(Math.round(Number(n || 0))).replace(/\B(?=(\d{3})+(?!\d))/g, ",") }
    function formatUsd(amount) {
        var n = Number(amount || 0)
        if (!n || n <= 0) return "暂无"
        if (n >= 100000000) return "$" + (n / 100000000).toFixed(1) + " 亿"
        if (n >= 10000) return "$" + formatCommaInt(Math.round(n / 10000)) + " 万"
        return "$" + formatCommaInt(n)
    }
    function providerKindLabel(kind) {
        if (kind === "flatrate") return "订阅"
        if (kind === "free") return "免费"
        if (kind === "rent") return "租赁"
        if (kind === "buy") return "购买"
        return ""
    }
    function parseMediaTarget(item) {
        if (!item) return null
        var rawId = String(item.itemId || item.id || (item.media_key && item.media_key.item_id) || "").trim()
        var m = rawId.match(/^(movie|tv):(\d+)$/i)
        if (m) return { mediaType: m[1].toLowerCase(), tmdbId: Number(m[2]) }
        var mt = String(item.mediaType || item.media_type || "").toLowerCase().trim()
        var tid = Number(item.tmdbId || item.tmdb_id || 0)
        return ((mt === "movie" || mt === "tv") && tid > 0) ? { mediaType: mt, tmdbId: tid } : null
    }
    function loadMediaDirect(mediaType, tmdbId, seedItem) {
        var mt = String(mediaType || "").toLowerCase() === "tv" ? "tv" : "movie"
        var idNum = Math.floor(Number(tmdbId || 0))
        if (idNum <= 0) return
        activeMediaType = mt; activeTmdbId = idNum; seedData = seedItem || ({})
        liveDetail = null; seasonDetail = null; collectionDetail = null; selectedSeasonNumber = -1
        loadingDetail = true; loadingSeason = false; detailError = ""; lightboxOpen = false; lightboxIndex = 0
        opened = true; pageScroll.contentY = 0; pageScope.forceActiveFocus(); syncFavoriteState()
        CoreBridge.loadTmdbDetailAsync(mt, idNum)
    }
    function openForMedia(mediaType, tmdbId, seedItem) {
        var mt = String(mediaType || "").toLowerCase() === "tv" ? "tv" : "movie"
        var idNum = Math.floor(Number(tmdbId || 0))
        if (idNum <= 0) return
        if (opened && activeTmdbId > 0 && (activeMediaType !== mt || activeTmdbId !== idNum)) {
            var nextHist = historyStack.slice(), top = nextHist.length > 0 ? nextHist[nextHist.length - 1] : null
            if (!top || top.mediaType !== activeMediaType || Number(top.tmdbId) !== activeTmdbId) {
                nextHist.push({
                    mediaType: activeMediaType, tmdbId: activeTmdbId, itemId: activeItemId,
                    title: displayTitle, originalTitle: displayOriginalTitle, posterUrl: displayPosterRaw,
                    backdropUrl: displayBackdropRaw, year: displayYear, score: voteAverage, badge: displayStatus, synopsis: displayOverview
                })
                historyStack = nextHist
            }
        }
        loadMediaDirect(mt, idNum, seedItem)
    }
    function openForItem(item) { var target = parseMediaTarget(item); if (target) openForMedia(target.mediaType, target.tmdbId, item) }
    function goBackOrClose() {
        if (historyStack && historyStack.length > 0) {
            var nextHist = historyStack.slice(), prev = nextHist.pop()
            historyStack = nextHist; loadMediaDirect(prev.mediaType, prev.tmdbId, prev); return true
        }
        closePage(); return true
    }
    function closePage() { historyStack = []; lightboxOpen = false; opened = false; closed() }
    function syncFavoriteState() { favorited = activeItemId.length > 0 ? CoreBridge.isItemFavorited("tmdb", activeItemId) : false }

    Connections {
        target: CoreBridge
        function onTmdbDetailLoaded(ok, data, error) {
            if (!pageRoot.opened) return
            if (!ok || !data) {
                if (pageRoot.loadingDetail) { pageRoot.loadingDetail = false; pageRoot.detailError = String(error || "加载 TMDB 详情失败") }
                return
            }
            if (String(data.media_type || "").toLowerCase() !== pageRoot.activeMediaType || Number(data.tmdb_id || 0) !== pageRoot.activeTmdbId) return
            pageRoot.loadingDetail = false; pageRoot.detailError = ""; pageRoot.liveDetail = data; pageRoot.syncFavoriteState()
            if (pageRoot.activeMediaType === "tv" && data.seasons && data.seasons.length > 0) {
                var chosen = data.seasons[0]
                for (var i = 0; i < data.seasons.length; ++i) { if (Number(data.seasons[i].season_number) > 0) { chosen = data.seasons[i]; break } }
                pageRoot.selectedSeasonNumber = Number(chosen.season_number); pageRoot.loadingSeason = true
                CoreBridge.loadTmdbSeasonDetailAsync(Number(data.tmdb_id), pageRoot.selectedSeasonNumber)
            }
            if (Number(data.collection_id || 0) > 0) CoreBridge.loadTmdbCollectionDetailAsync(Number(data.collection_id))
        }
        function onTmdbSeasonDetailLoaded(ok, data, error) {
            if (!pageRoot.opened) return
            if (!ok || !data) { pageRoot.loadingSeason = false; return }
            if (Number(data.series_id || 0) !== pageRoot.activeTmdbId || Number(data.season_number) !== pageRoot.selectedSeasonNumber) return
            pageRoot.loadingSeason = false; pageRoot.seasonDetail = data
        }
        function onTmdbCollectionDetailLoaded(ok, data, error) {
            if (!pageRoot.opened || !ok || !data || !pageRoot.liveDetail) return
            if (Number(data.id || 0) !== Number(pageRoot.liveDetail.collection_id || 0)) return
            pageRoot.collectionDetail = data
        }
    }

    FocusScope {
        id: pageScope
        anchors.fill: parent
        Keys.onEscapePressed: { if (pageRoot.lightboxOpen) pageRoot.lightboxOpen = false; else if (pageRoot.opened) pageRoot.goBackOrClose() }
        Rectangle { anchors.fill: parent; color: Theme.bg }
        MouseArea { anchors.fill: parent; hoverEnabled: true; onWheel: function(w) { w.accepted = true } }

        Flickable {
            id: pageScroll
            anchors.fill: parent; contentWidth: width; contentHeight: mainCol.implicitHeight; clip: true; boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: CatalogScrollBar {}

            ColumnLayout {
                id: mainCol; width: pageScroll.width; spacing: 0

                // Hero Banner
                Item {
                    Layout.fillWidth: true; Layout.preferredHeight: Theme.darkMode ? 404 : 428; clip: true
                    Item {
                        id: heroBackdrop; anchors.fill: parent
                        Rectangle { anchors.fill: parent; color: "#090A0E" }
                        Image { anchors.fill: parent; visible: pageRoot.resolvedBackdropUrl.length > 0; source: pageRoot.resolvedBackdropUrl; sourceSize: Qt.size(2560, 1440); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                        Image {
                            anchors.fill: parent; visible: pageRoot.resolvedBackdropUrl.length === 0 && pageRoot.resolvedPosterUrl.length > 0; source: pageRoot.resolvedPosterUrl
                            sourceSize: Qt.size(240, 160); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false
                            layer.enabled: visible; layer.textureSize: Qt.size(240, 160)
                            layer.effect: MultiEffect { blurEnabled: true; blur: 0.72; blurMax: 32; autoPaddingEnabled: false }
                        }
                        Rectangle {
                            anchors.fill: parent
                            gradient: Gradient { GradientStop { position: 0.00; color: "#78090A0E" } GradientStop { position: 0.45; color: "#4A090A0E" } GradientStop { position: 0.75; color: Theme.darkMode ? "#9E090A0E" : "#52090A0E" } GradientStop { position: 1.00; color: Theme.darkMode ? Theme.bg : "transparent" } }
                        }
                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom } height: Theme.darkMode ? 116 : 132
                            gradient: Gradient { GradientStop { position: 0.00; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.00) } GradientStop { position: 0.25; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.12) } GradientStop { position: 0.52; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.44) } GradientStop { position: 0.78; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.82) } GradientStop { position: 1.00; color: Theme.bg } }
                        }
                    }

                    RowLayout {
                        anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
                        anchors.leftMargin: 40; anchors.rightMargin: 40; anchors.bottomMargin: Theme.darkMode ? 32 : 52; spacing: 28

                        Item {
                            visible: pageRoot.resolvedPosterUrl.length > 0; Layout.preferredWidth: 156; Layout.preferredHeight: 234; Layout.alignment: Qt.AlignBottom
                            Rectangle { anchors.fill: parent; radius: 14; color: "#1A1D26" }
                            Item {
                                anchors.fill: parent; visible: posterImg.status === Image.Ready; layer.enabled: visible
                                layer.effect: MultiEffect { autoPaddingEnabled: false; maskEnabled: true; maskSource: posterMask }
                                Image { id: posterImg; anchors.fill: parent; source: pageRoot.resolvedPosterUrl; sourceSize: Qt.size(400, 600); fillMode: Image.PreserveAspectCrop; asynchronous: true; smooth: true; mipmap: false }
                            }
                            Rectangle { id: posterMask; anchors.fill: parent; radius: 14; color: "#FFFFFF"; antialiasing: true; visible: false; layer.enabled: posterImg.status === Image.Ready }
                            Rectangle { anchors.fill: parent; radius: 14; color: "transparent"; border.width: 1; border.color: "#3DFFFFFF" }
                        }
                        ColumnLayout {
                            Layout.fillWidth: true; Layout.alignment: Qt.AlignBottom; spacing: 10
                            Image { id: logoImg; visible: pageRoot.resolvedLogoUrl.length > 0 && status === Image.Ready; Layout.maximumWidth: 400; Layout.maximumHeight: 74; Layout.preferredWidth: implicitWidth > 0 ? Math.min(400, implicitWidth) : 280; Layout.preferredHeight: implicitHeight > 0 ? Math.min(74, implicitHeight) : 56; source: pageRoot.resolvedLogoUrl; sourceSize: Qt.size(500, 180); fillMode: Image.PreserveAspectFit; horizontalAlignment: Image.AlignLeft; asynchronous: true; smooth: true; mipmap: false }
                            Text { visible: !logoImg.visible; Layout.fillWidth: true; text: pageRoot.displayTitle; color: "#FFFFFF"; font.pixelSize: 36; font.bold: true; font.letterSpacing: -0.8; elide: Text.ElideRight }
                            Text { visible: pageRoot.displayTagline.length > 0; Layout.fillWidth: true; text: "“" + pageRoot.displayTagline + "”"; color: "#D9E8F6FF"; font.pixelSize: 14; font.italic: true; elide: Text.ElideRight }

                            RowLayout {
                                Layout.fillWidth: true; spacing: 10
                                RowLayout {
                                    visible: pageRoot.voteAverage > 0; spacing: 4
                                    IrisIcon { name: "star"; size: 16; color: "#7AE2EC" }
                                    Text { text: pageRoot.voteAverage.toFixed(1); color: "#7AE2EC"; font.pixelSize: 20; font.bold: true; font.features: ({ "tnum": 1 }) }
                                    Text { visible: pageRoot.voteCount > 0; text: "(" + pageRoot.formatCommaInt(pageRoot.voteCount) + " 人评分)"; color: "#B8FFFFFF"; font.pixelSize: 12; font.features: ({ "tnum": 1 }) }
                                }
                                Rectangle {
                                    visible: pageRoot.displayCert.length > 0; implicitHeight: 22; implicitWidth: certTxt.implicitWidth + 14; radius: 6; color: "#2EFFFFFF"; border.width: 1; border.color: "#4DFFFFFF"
                                    Text { id: certTxt; anchors.centerIn: parent; text: pageRoot.displayCert; color: "#FFFFFF"; font.pixelSize: 11; font.bold: true }
                                }
                                Text {
                                    readonly property string metaStr: [pageRoot.displayYear, pageRoot.runtimeMinutes > 0 ? (pageRoot.runtimeMinutes + " 分钟") : "", (pageRoot.activeMediaType === "tv" && Number(pageRoot.d.number_of_seasons || 0) > 0) ? (pageRoot.d.number_of_seasons + " 季 · " + (pageRoot.d.number_of_episodes || 0) + " 集") : ""].filter(Boolean).join(" · ")
                                    visible: metaStr.length > 0; text: metaStr; color: "#DBFFFFFF"; font.pixelSize: 13; font.weight: Font.Medium; font.features: ({ "tnum": 1 })
                                }
                                Rectangle {
                                    visible: pageRoot.displayStatus.length > 0; implicitHeight: 22; implicitWidth: stTxt.implicitWidth + 14; radius: 11; color: "#386CCFF6"; border.width: 1; border.color: "#666CCFF6"
                                    Text { id: stTxt; anchors.centerIn: parent; text: pageRoot.displayStatus; color: "#BCEFFF"; font.pixelSize: 11; font.weight: Font.DemiBold }
                                }
                            }

                            Flow {
                                visible: pageRoot.genresList.length > 0; Layout.fillWidth: true; spacing: 6
                                Repeater {
                                    model: pageRoot.genresList
                                    delegate: Rectangle {
                                        required property var modelData
                                        implicitHeight: 24; implicitWidth: gTxt.implicitWidth + 18; radius: 12; color: "#24FFFFFF"; border.width: 1; border.color: "#33FFFFFF"
                                        Text { id: gTxt; anchors.centerIn: parent; text: String(modelData); color: "#EBFFFFFF"; font.pixelSize: 12 }
                                    }
                                }
                            }

                            RowLayout {
                                Layout.topMargin: 4; spacing: 10
                                CinemaPillButton { variant: "cinema"; buttonHeight: 42; fontSize: 14; iconName: "search"; iconSize: 15; leftPadding: 22; rightPadding: 22; text: "全站搜索片源"; onClicked: pageRoot.searchTitle(pageRoot.displayTitle) }
                                CinemaPillButton { visible: pageRoot.displayOriginalTitle.length > 0 && pageRoot.displayOriginalTitle !== pageRoot.displayTitle; variant: "frosted"; buttonHeight: 42; fontSize: 13; backdropSource: heroBackdrop; leftPadding: 16; rightPadding: 16; text: "搜原名"; onClicked: pageRoot.searchTitle(pageRoot.displayOriginalTitle) }
                                CinemaPillButton {
                                    visible: pageRoot.activeItemId.length > 0; variant: "frosted"; buttonHeight: 42; fontSize: 13; backdropSource: heroBackdrop; iconName: "heart"; iconSize: 14; active: pageRoot.favorited; leftPadding: 16; rightPadding: 16; text: pageRoot.favorited ? "已收藏" : "收藏"
                                    onClicked: { pageRoot.toggleFavorite({ configId: "builtin-tmdb", siteKey: "tmdb", itemId: pageRoot.activeItemId, title: pageRoot.displayTitle, posterUrl: pageRoot.displayPosterRaw, badge: pageRoot.displayStatus }); Qt.callLater(pageRoot.syncFavoriteState) }
                                }
                                CinemaPillButton { visible: pageRoot.videosList.length > 0; variant: "frosted"; buttonHeight: 42; fontSize: 13; backdropSource: heroBackdrop; iconName: "play"; iconSize: 13; leftPadding: 16; rightPadding: 16; text: "预告片"; onClicked: { var v = pageRoot.videosList[0]; if (v && v.url) Qt.openUrlExternally(String(v.url)) } }
                            }
                        }
                    }
                }

                // Body Content
                ColumnLayout {
                    Layout.fillWidth: true; Layout.leftMargin: 40; Layout.rightMargin: 40; Layout.topMargin: 20; Layout.bottomMargin: 56; spacing: 30

                    Rectangle {
                        visible: pageRoot.loadingDetail || pageRoot.detailError.length > 0; Layout.fillWidth: true; implicitHeight: statusRow.implicitHeight + 24; radius: Theme.radiusLg
                        color: pageRoot.detailError.length > 0 ? Qt.alpha(Theme.err, 0.14) : Theme.bgElev; border.width: 1; border.color: pageRoot.detailError.length > 0 ? Theme.err : Theme.line
                        RowLayout {
                            id: statusRow; anchors.left: parent.left; anchors.right: parent.right; anchors.verticalCenter: parent.verticalCenter; anchors.margins: 14; spacing: 10
                            SearchSpinner { visible: pageRoot.loadingDetail; width: 16; height: 16 }
                            IrisIcon { visible: !pageRoot.loadingDetail; name: "info"; size: 16; color: Theme.err }
                            Text { Layout.fillWidth: true; text: pageRoot.loadingDetail ? "正在从 TMDB 获取完整作品档案..." : pageRoot.detailError; color: pageRoot.detailError.length > 0 ? Theme.err : Theme.tx2; font.pixelSize: 13; wrapMode: Text.WordWrap }
                        }
                    }

                    // Synopsis + Credits + Networks/Watch Providers
                    Rectangle {
                        Layout.fillWidth: true; implicitHeight: overviewCol.implicitHeight + 36; radius: Theme.radiusXl; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                        ColumnLayout {
                            id: overviewCol; anchors.left: parent.left; anchors.right: parent.right; anchors.top: parent.top; anchors.margins: 18; spacing: 14
                            Text { text: "剧情简介"; color: Theme.tx; font.pixelSize: 16; font.bold: true }
                            Text { Layout.fillWidth: true; text: pageRoot.displayOverview; color: Theme.tx2; font.pixelSize: 14; lineHeight: 1.6; wrapMode: Text.WordWrap }
                            Text { visible: pageRoot.creditsSummaryLine.length > 0; Layout.fillWidth: true; text: pageRoot.creditsSummaryLine; color: Theme.tx3; font.pixelSize: 13; wrapMode: Text.WordWrap }
                            Flow {
                                visible: pageRoot.networksList.length > 0 || pageRoot.watchProvidersList.length > 0; Layout.fillWidth: true; spacing: 8
                                Repeater {
                                    model: pageRoot.networksList
                                    delegate: Rectangle {
                                        required property var modelData
                                        implicitHeight: 30; implicitWidth: netRow.implicitWidth + 18; radius: 8; color: Theme.bgElev2; border.width: 1; border.color: Theme.line
                                        RowLayout {
                                            id: netRow; anchors.centerIn: parent; spacing: 6
                                            Image { visible: Boolean(modelData.logo_url); Layout.preferredWidth: 20; Layout.preferredHeight: 16; source: modelData.logo_url ? CoreBridge.posterImageUrl(String(modelData.logo_url)) : ""; sourceSize: Qt.size(154, 154); fillMode: Image.PreserveAspectFit; asynchronous: true; smooth: true; mipmap: false }
                                            Text { text: String(modelData.name || ""); color: Theme.tx; font.pixelSize: 12; font.weight: Font.Medium }
                                            Text { text: "播出"; color: Theme.tx3; font.pixelSize: 11 }
                                        }
                                    }
                                }
                                Repeater {
                                    model: pageRoot.watchProvidersList
                                    delegate: Rectangle {
                                        required property var modelData
                                        readonly property string kindStr: pageRoot.providerKindLabel(String(modelData.kind || ""))
                                        implicitHeight: 30; implicitWidth: wpRow.implicitWidth + 18; radius: 8; color: Theme.accentSoft; border.width: 1; border.color: Theme.accentLine
                                        RowLayout {
                                            id: wpRow; anchors.centerIn: parent; spacing: 6
                                            Image { visible: Boolean(modelData.logo_url); Layout.preferredWidth: 18; Layout.preferredHeight: 18; source: modelData.logo_url ? CoreBridge.posterImageUrl(String(modelData.logo_url)) : ""; sourceSize: Qt.size(154, 154); fillMode: Image.PreserveAspectFit; asynchronous: true; smooth: true; mipmap: false }
                                            Text { text: String(modelData.name || ""); color: Theme.tx; font.pixelSize: 12; font.weight: Font.Medium }
                                            Text { visible: kindStr.length > 0; text: kindStr; color: Theme.accent; font.pixelSize: 11; font.weight: Font.DemiBold }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // TV Seasons & Episodes
                    TmdbSeasonSection {
                        Layout.fillWidth: true
                        visible: pageRoot.activeMediaType === "tv" && Boolean(pageRoot.d.seasons && pageRoot.d.seasons.length > 0)
                        seasons: pageRoot.d.seasons || []; seasonDetail: pageRoot.seasonDetail; selectedSeasonNumber: pageRoot.selectedSeasonNumber
                        loading: pageRoot.loadingSeason; showTitle: pageRoot.displayTitle
                        onSeasonSelected: function(seasonNumber) {
                            if (seasonNumber === pageRoot.selectedSeasonNumber && pageRoot.seasonDetail) return
                            pageRoot.selectedSeasonNumber = seasonNumber; pageRoot.seasonDetail = null; pageRoot.loadingSeason = true
                            CoreBridge.loadTmdbSeasonDetailAsync(pageRoot.activeTmdbId, seasonNumber)
                        }
                        onSearchSeason: function(query) { pageRoot.searchTitle(query) }
                    }

                    // Cast, Crew, Backdrops & Videos
                    TmdbCastAndMediaSection {
                        Layout.fillWidth: true
                        castList: pageRoot.d.cast || []; crewList: pageRoot.d.crew || []; backdrops: pageRoot.backdropsList; videos: pageRoot.videosList
                        onBackdropClicked: function(idx) { pageRoot.lightboxIndex = idx; pageRoot.lightboxOpen = true }
                    }

                    // Movie Collection
                    ColumnLayout {
                        visible: Boolean(pageRoot.collectionDetail && pageRoot.collectionDetail.parts && pageRoot.collectionDetail.parts.length > 0)
                        Layout.fillWidth: true; spacing: 14
                        RowLayout { Layout.fillWidth: true; spacing: 8; IrisIcon { name: "disc"; size: 16; color: Theme.accent } Text { text: String((pageRoot.collectionDetail && pageRoot.collectionDetail.name) || "同系列合集"); color: Theme.tx; font.pixelSize: 20; font.bold: true } Item { Layout.fillWidth: true } }
                        Text { visible: Boolean(pageRoot.collectionDetail && pageRoot.collectionDetail.overview); Layout.fillWidth: true; text: String((pageRoot.collectionDetail && pageRoot.collectionDetail.overview) || ""); color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.5; wrapMode: Text.WordWrap }
                        ListView {
                            Layout.fillWidth: true; Layout.preferredHeight: 294; orientation: ListView.Horizontal; spacing: 14; clip: true; boundsBehavior: Flickable.StopAtBounds
                            model: (pageRoot.collectionDetail && pageRoot.collectionDetail.parts) ? pageRoot.collectionDetail.parts : []
                            delegate: MediaPosterCard {
                                required property var modelData
                                required property int index
                                readonly property string pId: String((modelData.media_key && modelData.media_key.item_id) || modelData.itemId || "")
                                readonly property bool isCurrent: pId.length > 0 && pId === pageRoot.activeItemId
                                width: 148; cornerRadius: 12
                                posterSource: modelData.poster_url ? CoreBridge.posterImageUrl(String(modelData.poster_url)) : ""
                                title: String(modelData.title || ""); subtitle: String(modelData.year || "")
                                badgeText: isCurrent ? "当前" : ("第 " + (index + 1) + " 部"); showTopBadge: true; showScoreOverlay: true
                                scoreText: modelData.score ? String(modelData.score) : ""
                                onClicked: if (!isCurrent) pageRoot.openForItem(modelData)
                            }
                        }
                    }

                    // Film Archive Info Grid
                    ColumnLayout {
                        visible: pageRoot.archiveRows.length > 0; Layout.fillWidth: true; spacing: 14
                        RowLayout { Layout.fillWidth: true; spacing: 8; IrisIcon { name: "info"; size: 16; color: Theme.accent } Text { text: "影片档案"; color: Theme.tx; font.pixelSize: 20; font.bold: true } Item { Layout.fillWidth: true } }
                        GridLayout {
                            Layout.fillWidth: true; columns: pageRoot.width >= 960 ? 4 : (pageRoot.width >= 600 ? 2 : 1); columnSpacing: 12; rowSpacing: 12
                            Repeater {
                                model: pageRoot.archiveRows
                                delegate: Rectangle {
                                    required property var modelData
                                    Layout.fillWidth: true; implicitHeight: archCol.implicitHeight + 22; radius: Theme.radiusMd; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                                    ColumnLayout {
                                        id: archCol; anchors.left: parent.left; anchors.right: parent.right; anchors.top: parent.top; anchors.margins: 12; spacing: 4
                                        Text { text: String(modelData.label); color: Theme.tx3; font.pixelSize: 11; font.weight: Font.Medium }
                                        Text { Layout.fillWidth: true; text: String(modelData.value); color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; wrapMode: Text.WordWrap }
                                    }
                                }
                            }
                        }
                    }

                    // Similar Recommendations
                    ColumnLayout {
                        visible: pageRoot.recommendationsList.length > 0; Layout.fillWidth: true; spacing: 14
                        RowLayout { Layout.fillWidth: true; spacing: 8; IrisIcon { name: "grid"; size: 16; color: Theme.accent } Text { text: "相似推荐 · 猜你喜欢"; color: Theme.tx; font.pixelSize: 20; font.bold: true } Item { Layout.fillWidth: true } }
                        ListView {
                            Layout.fillWidth: true; Layout.preferredHeight: 304; orientation: ListView.Horizontal; spacing: 14; clip: true; boundsBehavior: Flickable.StopAtBounds
                            model: pageRoot.recommendationsList
                            delegate: MediaPosterCard {
                                required property var modelData
                                width: 156; cornerRadius: 12
                                posterSource: modelData.poster_url ? CoreBridge.posterImageUrl(String(modelData.poster_url)) : ""
                                title: String(modelData.title || ""); subtitle: [modelData.year || "", modelData.remarks || ""].filter(Boolean).join(" · ")
                                showScoreOverlay: true; scoreText: modelData.score ? String(modelData.score) : ""
                                onClicked: pageRoot.openForItem(modelData)
                            }
                        }
                    }
                }
            }
        }

        // Top Floating Header (leaves 148px on right for WindowControlsOverlay)
        Item {
            id: topBar; anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right; height: 56; z: 30
            Item {
                id: headerFrosted; anchors.fill: parent; opacity: pageScroll.contentY > 180 ? 1.0 : 0.0; visible: opacity > 0.01
                Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                ShaderEffectSource { id: headerSample; visible: false; live: headerFrosted.visible; smooth: true; sourceItem: pageScroll; textureSize: Qt.size(Math.max(32, Math.round(topBar.width / 4)), Math.max(16, Math.round(topBar.height / 4))); sourceRect: topBar.mapToItem(pageScroll, 0, 0, topBar.width, topBar.height) }
                MultiEffect { anchors.fill: parent; source: headerSample; autoPaddingEnabled: false; blurEnabled: true; blurMax: Theme.glassStrongBlurPx; blur: 1 }
                Rectangle { anchors.fill: parent; color: pageRoot.useLightChrome ? "#99090A0E" : Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.90) }
                Rectangle { anchors { left: parent.left; right: parent.right; bottom: parent.bottom } height: 1; color: Theme.line }
            }
            MouseArea { anchors.fill: parent; acceptedButtons: Qt.LeftButton; onPressed: if (Window.window) Window.window.startSystemMove(); onDoubleClicked: { var w = Window.window; if (w) { if (w.visibility === Window.Maximized) w.showNormal(); else w.showMaximized() } } }
            RowLayout {
                anchors.fill: parent; anchors.leftMargin: 32; anchors.rightMargin: 148; spacing: 12
                CinemaPillButton { variant: pageRoot.useLightChrome ? "frosted" : "glass"; buttonHeight: 36; fontSize: 13; iconName: "back"; iconSize: 14; backdropSource: pageRoot.useLightChrome ? heroBackdrop : pageScroll; text: pageRoot.historyStack.length > 0 ? "返回上一部" : "返回"; onClicked: pageRoot.goBackOrClose() }
                Text { Layout.fillWidth: true; visible: pageScroll.contentY > 180 && pageRoot.width >= 680; text: pageRoot.displayTitle; color: pageRoot.useLightChrome ? "#DBFFFFFF" : Theme.tx; font.pixelSize: 14; font.weight: Font.DemiBold; elide: Text.ElideRight }
            }
        }

        // Fullscreen Backdrop Lightbox
        Rectangle {
            id: lightbox; anchors.fill: parent; z: 80; visible: pageRoot.lightboxOpen && pageRoot.backdropsList.length > 0; color: "#EB040508"
            readonly property int safeIndex: Math.max(0, Math.min(pageRoot.backdropsList.length - 1, pageRoot.lightboxIndex))
            readonly property var curBackdrop: pageRoot.backdropsList.length > 0 ? pageRoot.backdropsList[safeIndex] : null
            readonly property string fullImageUrl: (curBackdrop && curBackdrop.full_url) ? CoreBridge.posterImageUrl(String(curBackdrop.full_url)) : ""
            MouseArea { anchors.fill: parent; onClicked: pageRoot.lightboxOpen = false }
            Image { anchors.fill: parent; anchors.margins: 64; source: lightbox.fullImageUrl; sourceSize: Qt.size(2560, 1440); fillMode: Image.PreserveAspectFit; asynchronous: true; smooth: true; mipmap: false }
            RowLayout {
                anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right; anchors.topMargin: 24; anchors.leftMargin: 32; anchors.rightMargin: 148
                Text { text: (lightbox.safeIndex + 1) + " / " + pageRoot.backdropsList.length; color: "#DBFFFFFF"; font.pixelSize: 14; font.weight: Font.DemiBold; font.features: ({ "tnum": 1 }) }
                Item { Layout.fillWidth: true }
                CinemaPillButton { variant: "frosted"; buttonHeight: 36; fontSize: 13; iconName: "x"; iconSize: 14; text: "关闭"; onClicked: pageRoot.lightboxOpen = false }
            }
            CinemaPillButton { visible: pageRoot.backdropsList.length > 1; anchors.left: parent.left; anchors.verticalCenter: parent.verticalCenter; anchors.leftMargin: 24; variant: "circle"; glassVariant: "cinema"; buttonHeight: 44; iconName: "chevL"; onClicked: pageRoot.lightboxIndex = (lightbox.safeIndex - 1 + pageRoot.backdropsList.length) % pageRoot.backdropsList.length }
            CinemaPillButton { visible: pageRoot.backdropsList.length > 1; anchors.right: parent.right; anchors.verticalCenter: parent.verticalCenter; anchors.rightMargin: 24; variant: "circle"; glassVariant: "cinema"; buttonHeight: 44; iconName: "chevR"; onClicked: pageRoot.lightboxIndex = (lightbox.safeIndex + 1) % pageRoot.backdropsList.length }
        }
    }
}
