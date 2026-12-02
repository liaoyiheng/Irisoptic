pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Player 1.0
import Irisoptic.Desktop

ApplicationWindow {
    id: root
    width: Math.min(1440, Math.max(1080, Screen.desktopAvailableWidth - 80))
    height: Math.min(900, Math.max(680, Screen.desktopAvailableHeight - 80))
    minimumWidth: pipMode ? 360 : 960
    minimumHeight: pipMode ? 220 : 620
    visible: true
    color: Theme.bg
    title: pipMode ? "Irisoptic 小窗" : "Irisoptic"
    flags: Qt.Window | Qt.FramelessWindowHint | (pipMode ? Qt.WindowStaysOnTopHint : 0)

    property url appearanceSettingsLocation: ""
    property string currentPage: "home"
    property bool settingsHydrated: false
    property bool incognitoMode: false
    property var siteLatencies: ({})
    property bool benchmarkingSites: false
    property string toastText: ""
    property bool toastVisible: false
    property bool silentUpdateCheckPending: false
    property var mandatoryUpdateInfo: null
    property var mandatoryDownloadStatus: ({ state: "idle", percent: 0, downloaded_bytes: 0, total_bytes: 0, speed_bytes_per_sec: 0 })
    property string mandatoryUpdateError: ""

    onIncognitoModeChanged: {
        if (settingsHydrated) {
            CoreBridge.setSetting("desktop_incognito_mode", incognitoMode ? "true" : "false")
        }
    }

    Connections {
        target: Theme
        function onDarkModeChanged() {
            if (root.settingsHydrated) {
                CoreBridge.setSetting("desktop_dark_mode", Theme.darkMode ? "true" : "false")
            }
        }
    }
    property var navHistory: []
    property bool pipMode: false
    property int savedWidth: 1360
    property int savedHeight: 840
    property string currentRepoName: ""
    property string currentSiteName: ""
    property string activeSiteKey: ""
    property string ambientImageUrl: ""
    property int favoriteVersion: 0

    readonly property bool isChromeHidden: pipMode || currentPage === "player"
    readonly property bool isFullBleedPage: isChromeHidden || currentPage === "home"
    readonly property bool hasActiveSites: CoreBridge.activeSites && CoreBridge.activeSites.length > 0

    function showToast(message) {
        const msg = String(message || "").trim()
        if (msg.length === 0) return
        toastText = msg
        toastVisible = true
        toastTimer.restart()
    }

    Timer {
        id: toastTimer
        interval: 2600
        onTriggered: root.toastVisible = false
    }

    onCurrentPageChanged: {
        ambientImageUrl = ""
        if (currentPage !== "player" && !Motion.reduced) {
            pageEnterAnim.restart()
        } else {
            pageEnterAnim.stop()
            contentStack.opacity = 1.0
            pageEnterTranslate.y = 0
        }
    }

    readonly property var pageOrder: [
        "home", "catalog", "live", "search",
        "library", "records", "connect", "settings",
        "player"
    ]

    readonly property var catalogPage: catalogLoader.item
    readonly property var livePage: liveLoader.item
    readonly property var searchPage: searchLoader.item
    readonly property var libraryPage: libraryLoader.item
    readonly property var recordsPage: recordsLoader.item
    readonly property var connectPage: connectLoader.item
    readonly property var settingsPage: settingsLoader.item
    readonly property var playerPage: playerLoader.item

    function ensureLoaderReady(loader) {
        if (!loader) return null
        if (!loader.keepLoaded) loader.keepLoaded = true
        if (!loader.active) loader.active = true
        return loader.item
    }

    function ensurePlayerLoaded() {
        return ensureLoaderReady(playerLoader)
    }

    function pageIndex(pageId) {
        const idx = pageOrder.indexOf(pageId)
        return idx >= 0 ? idx : 0
    }

    function navigateTo(pageId, pushHistory) {
        if (tmdbDetailPage.opened) {
            tmdbDetailPage.closePage()
        }
        if (titleDetailPage.opened && pageId !== currentPage) {
            titleDetailPage.closePage()
        }
        if (pageId === currentPage) return
        if (pushHistory !== false) {
            const next = navHistory.slice()
            next.push(currentPage)
            if (next.length > 24) next.shift()
            navHistory = next
        }
        if (currentPage === "player" && pageId !== "player" && !pipMode) {
            if (playerPage) {
                playerPage.saveWatchProgress()
                playerPage.resetTransientState()
                if (playerPage.mpvVideo) playerPage.mpvVideo.stop()
            }
            CoreBridge.setSmtcPlayback(false, 0)
        }
        currentPage = pageId
        if (pageId === "records") {
            const rp = ensureLoaderReady(recordsLoader)
            if (rp) rp.refreshRecords()
        } else if (pageId === "library") {
            const lp = ensureLoaderReady(libraryLoader)
            if (lp) lp.refreshFavorites()
        } else if (pageId === "home") {
            homePage.refreshContinueWatching()
        }
    }

    function goBack() {
        if (tmdbDetailPage.opened) {
            tmdbDetailPage.goBackOrClose()
            return
        }
        if (titleDetailPage.opened) {
            titleDetailPage.closePage()
            return
        }
        if (currentPage === "player" && !pipMode) {
            if (playerPage) {
                playerPage.saveWatchProgress()
                playerPage.resetTransientState()
                if (playerPage.mpvVideo) playerPage.mpvVideo.stop()
            }
            CoreBridge.setSmtcPlayback(false, 0)
        }
        if (navHistory.length === 0) {
            if (currentPage === "player") {
                currentPage = "home"
            }
            return
        }
        const next = navHistory.slice()
        const prev = next.pop()
        navHistory = next
        currentPage = prev
        if (currentPage === "records") {
            const rp = ensureLoaderReady(recordsLoader)
            if (rp) rp.refreshRecords()
        } else if (currentPage === "library") {
            const lp = ensureLoaderReady(libraryLoader)
            if (lp) lp.refreshFavorites()
        } else if (currentPage === "home") {
            homePage.refreshContinueWatching()
        }
    }

    function openDetailFor(item) {
        if (!item) return
        const siteKey = String(item.siteKey || (item.media_key && item.media_key.site_key) || "")
        const itemId = String(item.itemId || item.id || (item.media_key && item.media_key.item_id) || "")
        if (siteKey === "tmdb" || itemId.indexOf("movie:") === 0 || itemId.indexOf("tv:") === 0) {
            if (titleDetailPage.opened) titleDetailPage.closePage()
            tmdbDetailPage.openForItem(item)
            return
        }
        if (tmdbDetailPage.opened) tmdbDetailPage.closePage()
        titleDetailPage.openForItem(item)
    }

    function openPanSettings() {
        navigateTo("settings", true)
        const sp = ensureLoaderReady(settingsLoader)
        if (sp) sp.openAccountsTab()
    }

    function openTmdbSettings() {
        navigateTo("settings", true)
        const sp = ensureLoaderReady(settingsLoader)
        if (sp && typeof sp.openTmdbSection === "function") {
            sp.openTmdbSection()
        } else {
            Qt.callLater(function() {
                const target = root.settingsPage || ensureLoaderReady(settingsLoader)
                if (target && typeof target.openTmdbSection === "function") {
                    target.openTmdbSection()
                }
            })
        }
    }

    function openCatalogPreset(categoryId, sortValue) {
        navigateTo("catalog", true)
        const cp = ensureLoaderReady(catalogLoader)
        if (cp && typeof cp.openPreset === "function") {
            cp.openPreset(categoryId, sortValue)
        } else {
            Qt.callLater(function() {
                const target = root.catalogPage || ensureLoaderReady(catalogLoader)
                if (target && typeof target.openPreset === "function") {
                    target.openPreset(categoryId, sortValue)
                }
            })
        }
    }

    function searchByTitle(title, anchorItem) {
        const q = String(title || (anchorItem && anchorItem.title) || "").trim()
        navigateTo("search", true)
        if (q.length > 0) {
            const sp = ensureLoaderReady(searchLoader)
            if (sp) sp.submitSearch(q)
        }
    }

    function prepareCaptureScene(sceneName) {
        const name = String(sceneName || "home-dark")
        Motion.reduced = true
        Theme.darkMode = (name !== "home-light" && name !== "detail-light")
        if (tmdbDetailPage.opened) tmdbDetailPage.closePage()
        if (titleDetailPage.opened) titleDetailPage.closePage()
        if (sourceModal.opened) sourceModal.closeModal()
        if (commandPalette.opened) commandPalette.closePalette()
        if (contextMenu.opened) contextMenu.close()
        root.pipMode = false
        root.toastVisible = false

        const navTarget = (name === "home-dark" || name === "home-light" || name === "detail" || name === "detail-light" || name === "source")
            ? "home"
            : (name === "settings-accounts")
                ? "settings"
                : (name === "player-lines" || name === "player-cinema")
                    ? "player"
                    : (pageOrder.indexOf(name) >= 0 ? name : "home")
        if (navTarget === "player") {
            const pp = ensurePlayerLoaded()
            if (pp && typeof pp.loadCaptureDemo === "function") {
                pp.loadCaptureDemo(name === "player-cinema" ? "cinema" : "lines")
            }
        }
        navigateTo(navTarget, false)

        if (navTarget === "home" && typeof homePage.loadCaptureDemo === "function") homePage.loadCaptureDemo()
        if (name === "catalog") {
            const cp = ensureLoaderReady(catalogLoader)
            if (cp && typeof cp.loadCaptureDemo === "function") cp.loadCaptureDemo()
        }
        if (name === "search") {
            const sp = ensureLoaderReady(searchLoader)
            if (sp && typeof sp.loadCaptureDemo === "function") sp.loadCaptureDemo("grid")
        }
        if ((name === "detail" || name === "detail-light") && typeof titleDetailPage.loadCaptureDemo === "function") {
            titleDetailPage.loadCaptureDemo()
        }
        if (name === "settings-accounts") {
            const stp = ensureLoaderReady(settingsLoader)
            if (stp && typeof stp.openAccountsTab === "function") stp.openAccountsTab()
        }
        if (name === "source") sourceModal.openModal("sites")
    }

    function startPlayback(title, url, episodeName, userAgent, referer, watchMeta) {
        const targetTitle = title && title.length > 0 ? title : "Irisoptic 播放"
        const targetUrl = url && url.length > 0 ? url : ""
        const pp = ensurePlayerLoaded()
        navigateTo("player", true)
        if (pp) {
            pp.playTarget(targetTitle, targetUrl, userAgent || "", referer || "", episodeName || "", watchMeta || null)
        }
    }

    function isItemFavorited(item) {
        if (!item) return false
        const sKey = String(item.siteKey || "")
        const iId = String(item.itemId || "")
        if (sKey.length === 0 || iId.length === 0) return false
        return CoreBridge.isItemFavorited(sKey, iId)
    }

    function openContextMenu(item, gx, gy) {
        if (!item) return
        contextMenu.openAt(item, gx, gy, isItemFavorited(item))
    }

    function toggleItemFavorite(item) {
        if (!item || !item.siteKey || !item.itemId) return
        const wasFav = isItemFavorited(item)
        CoreBridge.toggleFavorite({
            configId: item.configId || "desktop-active-config",
            siteKey: item.siteKey,
            itemId: item.itemId,
            title: item.title || "未命名影片",
            posterUrl: item.posterUrl || "",
            remarks: item.badge || ""
        })
        root.favoriteVersion += 1
        homePage.favoriteVersion += 1
        if (libraryPage) libraryPage.refreshFavorites()
        showToast(wasFav ? "已移出我的片单" : "已加入我的片单")
    }

    function syncActiveSite() {
        const sites = CoreBridge.activeSites
        if (!sites || sites.length === 0) {
            activeSiteKey = ""
            currentSiteName = ""
            return
        }
        for (let i = 0; i < sites.length; ++i) {
            if (sites[i].key === activeSiteKey && Boolean(sites[i].enabled)) {
                currentSiteName = String(sites[i].name || sites[i].key)
                return
            }
        }
        // Prefer first enabled site without support_reason
        for (let j = 0; j < sites.length; ++j) {
            const hasReason = sites[j].support_reason && String(sites[j].support_reason).length > 0
            if (Boolean(sites[j].enabled) && !hasReason) {
                activeSiteKey = String(sites[j].key || "")
                currentSiteName = String(sites[j].name || sites[j].key || "")
                return
            }
        }
        for (let k = 0; k < sites.length; ++k) {
            if (Boolean(sites[k].enabled)) {
                activeSiteKey = String(sites[k].key || "")
                currentSiteName = String(sites[k].name || sites[k].key || "")
                return
            }
        }
        activeSiteKey = String(sites[0].key || "")
        currentSiteName = String(sites[0].name || sites[0].key || "")
    }

    function togglePipMode() {
        if (!pipMode) {
            savedWidth = width
            savedHeight = height
            if (currentPage !== "player") {
                navigateTo("player", true)
            }
            pipMode = true
            width = 480
            height = 300
        } else {
            pipMode = false
            width = Math.max(960, savedWidth)
            height = Math.max(620, savedHeight)
        }
    }

    function syncActiveRepo() {
        const repos = CoreBridge.configRepos || []
        for (let i = 0; i < repos.length; ++i) {
            if (Boolean(repos[i].active)) {
                currentRepoName = String(repos[i].name || repos[i].config_id || "")
                return
            }
        }
        if (repos.length > 0 && currentRepoName.length === 0) {
            currentRepoName = String(repos[0].name || repos[0].config_id || "")
        }
    }

    function runSiteBenchmark() {
        if (benchmarkingSites) return
        benchmarkingSites = true
        CoreBridge.benchmarkSitesAsync()
    }

    Component.onCompleted: {
        Theme.darkMode = CoreBridge.getSetting("desktop_dark_mode", "true") !== "false"
        incognitoMode = CoreBridge.getSetting("desktop_incognito_mode", "false") === "true"
        settingsHydrated = true
        CoreBridge.initSmtc(root)
        syncActiveRepo()
        syncActiveSite()
        if (String(root.appearanceSettingsLocation).length === 0) {
            silentUpdateCheckTimer.start()
        }
    }

    Timer {
        id: silentUpdateCheckTimer
        interval: 2500
        repeat: false
        onTriggered: {
            if (String(root.appearanceSettingsLocation).length > 0) return
            const cfg = CoreBridge.getAppUpdateConfig()
            if (cfg && String(cfg.manifest_url || "").trim().length > 0) {
                root.silentUpdateCheckPending = true
                CoreBridge.checkAppUpdateAsync(false)
            }
        }
    }

    Connections {
        target: CoreBridge
        function onSmtcActionReceived(action) {
            if (root.playerPage) root.playerPage.handleSmtcAction(action)
        }
        function onActiveSitesChanged() {
            root.syncActiveSite()
        }
        function onConfigReposChanged() {
            root.syncActiveRepo()
        }
        function onSitesBenchmarked(ok, results, error) {
            root.benchmarkingSites = false
            if (!ok || !results) {
                if (error && error.length > 0) root.showToast("全站测速失败：" + error)
                return
            }
            var next = Object.assign({}, root.siteLatencies || ({}))
            var okCount = 0
            for (var i = 0; i < results.length; ++i) {
                var r = results[i] || {}
                var sKey = String(r.site_key || r.siteKey || "")
                if (sKey.length === 0) continue
                var isOk = Boolean(r.ok)
                if (isOk) okCount++
                next[sKey] = {
                    latencyMs: Number(r.latency_ms !== undefined ? r.latency_ms : (r.latencyMs || 0)),
                    ok: isOk,
                    bars: Number(r.bars || 0),
                    status: String(r.status || (isOk ? "ok" : "err"))
                }
            }
            root.siteLatencies = next
            root.showToast("全站测速完成：" + okCount + " / " + results.length + " 个站源可用")
        }
        function onAppUpdateCheckFinished(ok, result, error) {
            const wasSilent = root.silentUpdateCheckPending
            root.silentUpdateCheckPending = false
            if (!ok || !result || !result.has_update) return
            if (Boolean(result.mandatory)) {
                root.mandatoryUpdateInfo = result
                root.mandatoryUpdateError = ""
                mandatoryUpdatePopup.open()
            } else if (wasSilent) {
                root.showToast("发现新版本 v" + String(result.latest_version || "") + "，可前往设置 → 运行环境更新")
            }
        }
        function onAppUpdateDownloadStatusChanged(status) {
            if (mandatoryUpdatePopup.opened && status) {
                root.mandatoryDownloadStatus = status
            }
        }
        function onAppUpdateDownloadFinished(ok, status, error) {
            if (!mandatoryUpdatePopup.opened) return
            if (status) root.mandatoryDownloadStatus = status
            if (!ok && error) root.mandatoryUpdateError = String(error)
        }
    }

    Shortcut {
        sequence: "Ctrl+K"
        onActivated: commandPalette.opened ? commandPalette.closePalette() : commandPalette.openPalette()
    }

    Shortcut {
        sequence: "Escape"
        enabled: commandPalette.opened || sourceModal.opened || tmdbDetailPage.opened || titleDetailPage.opened
        onActivated: {
            if (commandPalette.opened) commandPalette.closePalette()
            else if (sourceModal.opened) sourceModal.closeModal()
            else if (tmdbDetailPage.opened) tmdbDetailPage.goBackOrClose()
            else if (titleDetailPage.opened) titleDetailPage.closePage()
        }
    }

    Shortcut {
        sequence: "Alt+Left"
        onActivated: root.goBack()
    }

    // Optical Prism Root Frame
    Rectangle {
        anchors.fill: parent
        color: Theme.bg
        border.width: root.visibility === Window.Maximized ? 0 : 1
        border.color: Theme.line2

        Item {
            anchors.fill: parent

            Item {
                anchors.fill: parent
                clip: true

                Item {
                    id: pageSurface
                    anchors.fill: parent
                    z: 1

                    HomeStage {
                        id: pageBackdrop
                        anchors.fill: parent
                        artwork: homePage.stageArtwork
                        cinema: false
                        paused: root.isChromeHidden
                    }

                    OpticalBrandBackdrop {
                        anchors.fill: parent
                        z: 1
                        visible: !root.isChromeHidden
                        variant: root.currentPage === "home" ? "hero" : "workspace"
                    }
                }

                ParallelAnimation {
                    id: pageEnterAnim
                    NumberAnimation {
                        target: contentStack
                        property: "opacity"
                        from: 0
                        to: 1
                        duration: Theme.durFastMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                    NumberAnimation {
                        target: pageEnterTranslate
                        property: "y"
                        from: root.currentPage === "search" ? 0 : 6
                        to: 0
                        duration: Theme.durFastMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }

                StackLayout {
                    id: contentStack
                    parent: pageSurface
                    anchors.fill: parent
                    anchors.leftMargin: root.isFullBleedPage ? 0 : 40
                    anchors.rightMargin: root.isFullBleedPage ? 0 : 40
                    anchors.topMargin: root.isFullBleedPage ? 0 : (root.currentPage === "search" ? 16 : 56)
                    z: 2
                    transform: Translate { id: pageEnterTranslate }
                    currentIndex: root.pageIndex(root.currentPage)

                    HomePage {
                        id: homePage
                        activeSiteKey: root.activeSiteKey
                        backdropSource: pageBackdrop
                        ambientImageUrl: root.ambientImageUrl
                        onOpenDetail: function(item) { root.openDetailFor(item) }
                        onOpenTmdbDetail: function(item) { tmdbDetailPage.openForItem(item) }
                        onSearchTitle: function(title) { root.searchByTitle(title, null) }
                        onCompareSources: function(item) { root.searchByTitle(item ? item.title : "", item) }
                        onOpenCatalog: root.navigateTo("catalog", true)
                        onOpenCatalogPreset: function(catId, sortVal) { root.openCatalogPreset(catId, sortVal) }
                        onOpenTmdbSettings: root.openTmdbSettings()
                        onOpenSourceModal: sourceModal.openModal("sites")
                        onToggleFavorite: function(item) { root.toggleItemFavorite(item) }
                        onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                        onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                    }

                    Loader {
                        id: catalogLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "catalog"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            CatalogPage {
                                backdropSource: pageBackdrop
                                activeSiteKey: root.activeSiteKey
                                onSiteSelected: function(siteKey, siteName) {
                                    root.activeSiteKey = siteKey
                                    root.currentSiteName = siteName || siteKey
                                }
                                onSearchTitle: function(title) { root.searchByTitle(title, null) }
                                onOpenDetail: function(item) { root.openDetailFor(item) }
                                onOpenTmdbDetail: function(item) { tmdbDetailPage.openForItem(item) }
                                onOpenTmdbSettings: root.openTmdbSettings()
                                onPlayItem: function(item) {
                                    root.startPlayback(item.title || "正在播放", item.streamUrl || "", "", "", "")
                                }
                                onOpenSourceModal: sourceModal.openModal("sites")
                                onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                                onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                            }
                        }
                    }

                    Loader {
                        id: liveLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "live"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            LivePage {
                                backdropSource: pageBackdrop
                                onPlayStreamRequested: function(title, url, watchMeta) {
                                    var meta = watchMeta ? watchMeta : ({ isLive: true, title: title })
                                    if (meta.isLive === undefined) meta.isLive = true
                                    root.startPlayback(title, url, "直播", "", "", meta)
                                }
                            }
                        }
                    }

                    Loader {
                        id: searchLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "search"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            SearchPage {
                                backdropSource: pageBackdrop
                                onOpenDetail: function(item) { root.openDetailFor(item) }
                                onPlayItem: function(item) {
                                    root.startPlayback(item.title || "正在播放", item.streamUrl || "", "", "", "")
                                }
                                onOpenSourceModal: sourceModal.openModal("import")
                                onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                                onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                            }
                        }
                    }

                    Loader {
                        id: libraryLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "library"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            LibraryPage {
                                backdropSource: pageBackdrop
                                onOpenDetail: function(item) { root.openDetailFor(item) }
                                onPlayLocalFile: function(title, fileUrl) {
                                    root.startPlayback(title, fileUrl, "本地媒体", "", "")
                                }
                                onOpenAccountsRequested: root.openPanSettings()
                                onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                                onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                            }
                        }
                    }

                    Loader {
                        id: recordsLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "records"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            RecordsPage {
                                id: recordsPageItem
                                backdropSource: pageBackdrop
                                onIncognitoModeChanged: {
                                    if (root.settingsHydrated && root.incognitoMode !== recordsPageItem.incognitoMode) {
                                        root.incognitoMode = recordsPageItem.incognitoMode
                                    }
                                }
                                onOpenDetail: function(item) { root.openDetailFor(item) }
                                onPlayItem: function(item) {
                                    if (item.siteKey && item.itemId) {
                                        root.openDetailFor(item)
                                    } else {
                                        root.startPlayback(item.title || "续播", item.streamUrl || "", item.episodeName || "", "", "")
                                    }
                                }
                                onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                                onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                            }
                        }
                    }

                    Loader {
                        id: connectLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "connect"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            ConnectPage {
                                backdropSource: pageBackdrop
                            }
                        }
                    }

                    Loader {
                        id: settingsLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "settings"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            SettingsPage {
                                backdropSource: pageBackdrop
                                mpvVersion: root.playerPage ? root.playerPage.mpvVersion : ""
                                sourceManagerAvailable: true
                                onSourceManagerRequested: sourceModal.openModal("sites")
                            }
                        }
                    }

                    Loader {
                        id: playerLoader
                        property bool keepLoaded: false
                        active: keepLoaded || root.currentPage === "player"
                        onLoaded: Qt.callLater(function() { keepLoaded = true })
                        sourceComponent: Component {
                            PlayerPage {
                                pipMode: root.pipMode
                                onBackRequested: {
                                    if (root.pipMode) {
                                        root.togglePipMode()
                                    }
                                    root.goBack()
                                }
                                onTogglePipRequested: root.togglePipMode()
                            }
                        }
                    }
                }

                // Shared incognitoMode synchronization across records, title detail page and player
                Binding {
                    target: root.recordsPage
                    property: "incognitoMode"
                    value: root.incognitoMode
                    when: root.recordsPage !== null
                    restoreMode: Binding.RestoreNone
                }
                Binding {
                    target: titleDetailPage
                    property: "incognitoMode"
                    value: root.incognitoMode
                    when: "incognitoMode" in titleDetailPage
                    restoreMode: Binding.RestoreNone
                }
                Binding {
                    target: root.playerPage
                    property: "incognitoMode"
                    value: root.incognitoMode
                    when: root.playerPage !== null && ("incognitoMode" in root.playerPage)
                    restoreMode: Binding.RestoreNone
                }

                // Frameless drag area behind the interactive header controls.
                MouseArea {
                    anchors.top: parent.top
                    anchors.left: parent.left
                    anchors.right: parent.right
                    height: 56
                    z: 20
                    visible: !root.isChromeHidden && !titleDetailPage.opened && !tmdbDetailPage.opened
                    acceptedButtons: Qt.LeftButton
                    onPressed: root.startSystemMove()
                    onDoubleClicked: {
                        if (root.visibility === Window.Maximized) {
                            root.showNormal()
                        } else {
                            root.showMaximized()
                        }
                    }
                }

                DesktopHeader {
                    id: desktopHeader
                    anchors { top: parent.top; left: parent.left; right: parent.right }
                    z: 25
                    visible: !root.isChromeHidden && root.currentPage !== "search" && !titleDetailPage.opened && !tmdbDetailPage.opened
                    backdropSource: pageBackdrop
                    contentSource: pageSurface
                    currentPage: root.currentPage
                    scrolled: root.currentPage === "home" && homePage.scrolled
                    activeSiteKey: root.activeSiteKey
                    siteLatencies: root.siteLatencies
                    siteName: root.currentSiteName || root.activeSiteKey
                    repoName: root.currentRepoName
                    siteReady: root.hasActiveSites && root.activeSiteKey.length > 0
                    onHomeRequested: root.navigateTo("home", true)
                    onTabSelected: function(pageId) { root.navigateTo(pageId, true) }
                    onToggleThemeRequested: {
                        Theme.darkMode = !Theme.darkMode
                        root.showToast(Theme.darkMode ? "已切换至深色影院主题" : "已切换至浅色陶瓷主题")
                    }
                    onSearchRequested: commandPalette.openPalette()
                    onSitesRequested: sourceModal.openModal("sites")
                }
            }

            TmdbDetailPage {
                id: tmdbDetailPage
                anchors.fill: parent
                z: 52
                favoriteVersion: root.favoriteVersion
                onSearchTitle: function(query) {
                    tmdbDetailPage.closePage()
                    root.searchByTitle(query, null)
                }
                onToggleFavorite: function(item) {
                    root.toggleItemFavorite(item)
                }
            }

            TitleDetailPage {
                id: titleDetailPage
                anchors.fill: parent
                z: 90
                onPlayEpisode: function(title, url, episodeName, userAgent, referer, watchMeta) {
                    root.startPlayback(title, url, episodeName, userAgent || "", referer || "", watchMeta || null)
                }
                onCompareSourcesRequested: function(title, anchorItem) {
                    root.searchByTitle(title, anchorItem)
                }
                onCastRequested: root.navigateTo("connect", true)
            }
        }

        // Frameless 8-direction resize edges & corners
        readonly property bool canResizeWindow: root.visibility !== Window.Maximized && root.visibility !== Window.FullScreen

        MouseArea {
            anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right
            height: 5; z: 200; enabled: parent.canResizeWindow; cursorShape: Qt.SizeVerCursor
            onPressed: root.startSystemResize(Qt.TopEdge)
        }
        MouseArea {
            anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
            height: 5; z: 200; enabled: parent.canResizeWindow; cursorShape: Qt.SizeVerCursor
            onPressed: root.startSystemResize(Qt.BottomEdge)
        }
        MouseArea {
            anchors.top: parent.top; anchors.bottom: parent.bottom; anchors.left: parent.left
            width: 5; z: 200; enabled: parent.canResizeWindow; cursorShape: Qt.SizeHorCursor
            onPressed: root.startSystemResize(Qt.LeftEdge)
        }
        MouseArea {
            anchors.top: parent.top; anchors.bottom: parent.bottom; anchors.right: parent.right
            width: 5; z: 200; enabled: parent.canResizeWindow; cursorShape: Qt.SizeHorCursor
            onPressed: root.startSystemResize(Qt.RightEdge)
        }
        MouseArea {
            anchors.left: parent.left; anchors.top: parent.top
            width: 12; height: 12; z: 201; enabled: parent.canResizeWindow; cursorShape: Qt.SizeFDiagCursor
            onPressed: root.startSystemResize(Qt.LeftEdge | Qt.TopEdge)
        }
        MouseArea {
            anchors.right: parent.right; anchors.top: parent.top
            width: 12; height: 12; z: 201; enabled: parent.canResizeWindow; cursorShape: Qt.SizeBDiagCursor
            onPressed: root.startSystemResize(Qt.RightEdge | Qt.TopEdge)
        }
        MouseArea {
            anchors.left: parent.left; anchors.bottom: parent.bottom
            width: 12; height: 12; z: 201; enabled: parent.canResizeWindow; cursorShape: Qt.SizeBDiagCursor
            onPressed: root.startSystemResize(Qt.LeftEdge | Qt.BottomEdge)
        }
        MouseArea {
            anchors.right: parent.right; anchors.bottom: parent.bottom
            width: 12; height: 12; z: 201; enabled: parent.canResizeWindow; cursorShape: Qt.SizeFDiagCursor
            onPressed: root.startSystemResize(Qt.RightEdge | Qt.BottomEdge)
        }
    }

    SourceModal {
        id: sourceModal
        anchors.fill: parent
        backdropSource: pageSurface
        z: 100
        currentRepoName: root.currentRepoName
        defaultSiteKey: root.activeSiteKey
        siteLatencies: root.siteLatencies
        benchmarking: root.benchmarkingSites
        onDefaultSiteSelected: function(siteKey, siteName) {
            root.activeSiteKey = siteKey
            root.currentSiteName = siteName || siteKey
            root.showToast("已切换默认站源：" + (siteName || siteKey))
        }
        onRepoSwitched: function(configId, repoName) {
            root.currentRepoName = repoName || configId
            root.siteLatencies = ({})
            root.syncActiveRepo()
            root.syncActiveSite()
            root.showToast("已切换配置仓：" + (repoName || configId))
        }
        onBenchmarkRequested: root.runSiteBenchmark()
        onParserSelected: function(parserId, parserName) {
            CoreBridge.selectedParserId = parserId
            root.showToast("已切换解析器：" + parserName)
        }
        onConfigImported: function(siteCount) {
            if (siteCount > 0) {
                root.currentRepoName = sourceModal.currentRepoName
                root.siteLatencies = ({})
                root.syncActiveRepo()
                root.syncActiveSite()
                root.showToast("已导入配置仓 · 激活 " + siteCount + " 个站源")
            }
        }
    }

    CommandPaletteModal {
        id: commandPalette
        anchors.fill: parent
        backdropSource: pageSurface
        z: 110
        onNavigateRequested: function(pageId) {
            root.navigateTo(pageId, true)
        }
        onSourceModalRequested: sourceModal.openModal("sites")
        onSiteSelected: function(siteKey, siteName) {
            root.activeSiteKey = siteKey
            root.currentSiteName = siteName || siteKey
            root.showToast("已切换默认站源：" + (siteName || siteKey))
        }
        onSearchRequested: function(query) {
            root.searchByTitle(query)
        }
    }

    ContextMenuPopup {
        id: contextMenu
        parent: root.contentItem
        backdropSource: pageSurface
        z: 120
        onPlayRequested: function(item) {
            if (!item) return
            if (item.isDouban) {
                root.searchByTitle(item.title || "")
            } else if (item.streamUrl && String(item.streamUrl).length > 0) {
                root.startPlayback(item.title || "正在播放", item.streamUrl, item.episodeName || "", "", "")
            } else {
                root.openDetailFor(item)
            }
        }
        onOpenDetailRequested: function(item) {
            if (!item) return
            if (item.isDouban && (!item.itemId || String(item.itemId).length === 0)) {
                root.searchByTitle(item.title || "")
            } else {
                root.openDetailFor(item)
            }
        }
        onCastRequested: function(item) {
            CoreBridge.discoverDlnaRenderersAsync()
            root.navigateTo("connect", true)
            root.showToast(item && item.title ? ("正在扫描客厅 TV · 准备推送「" + item.title + "」") : "正在扫描客厅 TV 设备")
        }
        onToggleFavoriteRequested: function(item) {
            root.toggleItemFavorite(item)
        }
        onSearchAllRequested: function(item) {
            if (!item) return
            root.searchByTitle(item.title || "")
        }
    }

    Item {
        id: toastCapsule
        parent: root.contentItem
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 28
        z: 140
        width: Math.min(root.width - 80, toastLabel.implicitWidth + 36)
        height: 40
        opacity: root.toastVisible ? 1.0 : 0.0
        visible: opacity > 0.01
        transform: Translate {
            y: root.toastVisible ? 0 : 12
            Behavior on y {
                enabled: !Motion.reduced
                SpringAnimation {
                    spring: Math.sqrt(Math.max(1, Theme.springToastStiffness)) / 4
                    damping: Theme.springToastDamping / (2 * Math.sqrt(Math.max(1, Theme.springToastStiffness)))
                    epsilon: 0.5
                }
            }
        }
        Behavior on opacity {
            NumberAnimation {
                duration: Motion.reduced ? 0 : Theme.durFastMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }

        GlassSurface {
            anchors.fill: parent
            variant: "cinema"
            radius: height / 2
            backdropSource: pageSurface
        }
        Text {
            id: toastLabel
            anchors.centerIn: parent
            width: Math.min(implicitWidth, root.width - 116)
            text: root.toastText
            color: "white"
            font.pixelSize: 13
            font.weight: Font.Medium
            elide: Text.ElideRight
            horizontalAlignment: Text.AlignHCenter
        }
    }

    Popup {
        id: mandatoryUpdatePopup
        anchors.centerIn: Overlay.overlay
        width: Math.min(480, Overlay.overlay ? Overlay.overlay.width - 48 : 480)
        height: mandatoryCol.implicitHeight + 48
        padding: 0
        modal: true
        focus: true
        closePolicy: Popup.NoEscape
        background: Item {}

        readonly property string dlState: String((root.mandatoryDownloadStatus && root.mandatoryDownloadStatus.state) || "idle")
        readonly property bool busy: dlState === "downloading" || dlState === "verifying"

        Overlay.modal: Rectangle {
            color: Qt.rgba(0, 0, 0, 0.62)
        }

        GlassSurface {
            anchors.fill: parent
            variant: "strong"
            radius: Theme.radiusXl
            backdropSource: pageSurface
        }

        ColumnLayout {
            id: mandatoryCol
            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 24; rightMargin: 24 }
            spacing: 12

            RowLayout {
                Layout.fillWidth: true
                spacing: 8
                Rectangle {
                    Layout.preferredWidth: mandTag.implicitWidth + 16; Layout.preferredHeight: 24; radius: 12
                    color: Qt.alpha(Theme.err, 0.16)
                    Text {
                        id: mandTag; anchors.centerIn: parent
                        text: "强制更新"; color: Theme.err
                        font.pixelSize: Theme.fontCaption; font.weight: Font.Bold
                    }
                }
                Text {
                    Layout.fillWidth: true
                    text: "Irisoptic v" + String((root.mandatoryUpdateInfo && root.mandatoryUpdateInfo.latest_version) || "")
                    color: Theme.tx; font.pixelSize: Theme.fontModalTitle; font.weight: Font.Bold
                    font.features: ({ "tnum": 1 })
                }
            }

            Text {
                Layout.fillWidth: true
                text: "当前版本需升级后方可继续使用，请下载并安装最新版本。"
                color: Theme.tx2; font.pixelSize: Theme.fontLabel; wrapMode: Text.WordWrap
            }

            Rectangle {
                Layout.fillWidth: true
                Layout.preferredHeight: Math.min(180, mandNotes.implicitHeight + 20)
                radius: Theme.radiusMd; color: Theme.surfaceWell; border.width: 1; border.color: Theme.line
                ScrollView {
                    anchors { fill: parent; margins: 10 }
                    clip: true
                    Text {
                        id: mandNotes
                        width: parent.width
                        text: String((root.mandatoryUpdateInfo && root.mandatoryUpdateInfo.release_notes) || "包含重要稳定性与安全更新。")
                        color: Theme.tx2; font.pixelSize: Theme.fontLabel; wrapMode: Text.WordWrap
                    }
                }
            }

            ColumnLayout {
                visible: mandatoryUpdatePopup.dlState !== "idle"
                Layout.fillWidth: true
                spacing: 6
                RowLayout {
                    Layout.fillWidth: true
                    Text {
                        Layout.fillWidth: true
                        text: mandatoryUpdatePopup.dlState === "ready" ? "安装包已就绪"
                            : (mandatoryUpdatePopup.dlState === "verifying" ? "正在校验 SHA-256…"
                            : (mandatoryUpdatePopup.dlState === "failed" ? "下载失败" : "正在下载更新…"))
                        color: mandatoryUpdatePopup.dlState === "ready" ? Theme.ok
                            : (mandatoryUpdatePopup.dlState === "failed" ? Theme.err : Theme.tx)
                        font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold
                    }
                    Text {
                        text: Number((root.mandatoryDownloadStatus && root.mandatoryDownloadStatus.percent) || 0) + "%"
                        color: Theme.tx2; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 })
                    }
                }
                Rectangle {
                    Layout.fillWidth: true; Layout.preferredHeight: 6; radius: 3; color: Theme.surfaceWell; clip: true
                    Rectangle {
                        height: parent.height; radius: 3
                        width: Math.max(0, Math.min(1, Number((root.mandatoryDownloadStatus && root.mandatoryDownloadStatus.percent) || 0) / 100)) * parent.width
                        gradient: Gradient {
                            orientation: Gradient.Horizontal
                            GradientStop { position: 0.0; color: Theme.prismStart }
                            GradientStop { position: 1.0; color: Theme.prismEnd }
                        }
                    }
                }
            }

            Text {
                visible: root.mandatoryUpdateError.length > 0
                Layout.fillWidth: true
                text: root.mandatoryUpdateError
                color: Theme.err; font.pixelSize: Theme.fontCaption; wrapMode: Text.WordWrap
            }

            RowLayout {
                Layout.fillWidth: true
                Item { Layout.fillWidth: true }
                CinemaPillButton {
                    variant: "cinema"; buttonHeight: 38; fontSize: Theme.fontLabel
                    iconName: mandatoryUpdatePopup.dlState === "ready" ? "check" : "download"
                    enabled: !mandatoryUpdatePopup.busy && Boolean(root.mandatoryUpdateInfo && root.mandatoryUpdateInfo.package)
                    text: mandatoryUpdatePopup.dlState === "ready"
                        ? "立即安装并重启"
                        : (mandatoryUpdatePopup.busy ? "下载中…" : "立即下载")
                    onClicked: {
                        root.mandatoryUpdateError = ""
                        if (mandatoryUpdatePopup.dlState === "ready") {
                            const res = CoreBridge.installDownloadedUpdate(
                                String(root.mandatoryDownloadStatus.local_path || ""),
                                String(root.mandatoryDownloadStatus.package_type || "")
                            )
                            if (!res || !res.ok) {
                                root.mandatoryUpdateError = String((res && res.error) || "启动安装失败")
                            }
                        } else {
                            CoreBridge.startAppUpdateDownloadAsync(
                                String((root.mandatoryUpdateInfo && root.mandatoryUpdateInfo.latest_version) || ""),
                                root.mandatoryUpdateInfo.package
                            )
                        }
                    }
                }
            }
        }
    }

    WindowControlsOverlay {
        id: windowControlsOverlay
        parent: root.contentItem
        anchors {
            top: parent.top
            right: parent.right
            topMargin: 12
            rightMargin: 16
        }
        z: 160
        maximized: root.visibility === Window.Maximized
        shown: !root.pipMode && (
            root.currentPage !== "player"
            || sourceModal.opened
            || commandPalette.opened
            || tmdbDetailPage.opened
            || titleDetailPage.opened
            || Boolean(root.playerPage && (root.playerPage.hudVisible !== undefined ? root.playerPage.hudVisible : root.playerPage.showHud))
        )
        useLightInk: Theme.darkMode
            || root.currentPage === "player"
            || (root.currentPage === "home" && !homePage.scrolled && !titleDetailPage.opened && !tmdbDetailPage.opened)
            || Boolean(tmdbDetailPage && tmdbDetailPage.opened && (
                tmdbDetailPage.overHeroHeader !== undefined
                    ? tmdbDetailPage.overHeroHeader
                    : (tmdbDetailPage.useLightChrome !== undefined ? tmdbDetailPage.useLightChrome : true)
            ))
            || Boolean(titleDetailPage && titleDetailPage.opened && (
                titleDetailPage.overHeroHeader !== undefined
                    ? titleDetailPage.overHeroHeader
                    : titleDetailPage.useLightChrome
            ))
        onMinimizeRequested: root.showMinimized()
        onMaximizeRequested: root.visibility === Window.Maximized ? root.showNormal() : root.showMaximized()
        onCloseRequested: root.close()
    }

    SplashScreen {
        id: splashScreen
        parent: root.contentItem
        anchors.fill: parent
        z: 180
        active: String(root.appearanceSettingsLocation).length === 0
        homeReady: homePage.homeResourcesReady
    }

    HdrOverlayBar {
        id: hdrOverlayBar
        visible: HdrPlayerController.hdrActive
    }
}
