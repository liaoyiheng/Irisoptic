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
    flags: Qt.Window
        | Qt.FramelessWindowHint
        | Qt.WindowMinimizeButtonHint
        | Qt.WindowMaximizeButtonHint
        | Qt.WindowSystemMenuHint
        | (pipMode ? Qt.WindowStaysOnTopHint : 0)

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

    readonly property var pageOrder: [
        "home", "catalog", "live", "search",
        "library", "records", "connect", "settings",
        "player"
    ]

    readonly property var homePage: pageStack.homePage
    readonly property var catalogPage: pageStack.catalogLoader.item
    readonly property var livePage: pageStack.liveLoader.item
    readonly property var searchPage: pageStack.searchLoader.item
    readonly property var libraryPage: pageStack.libraryLoader.item
    readonly property var recordsPage: pageStack.recordsLoader.item
    readonly property var connectPage: pageStack.connectLoader.item
    readonly property var settingsPage: pageStack.settingsLoader.item
    readonly property var playerPage: pageStack.playerLoader.item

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
        pageStack.playEnterAnimation()
    }

    function ensureLoaderReady(loader) {
        if (!loader) return null
        if (!loader.keepLoaded) loader.keepLoaded = true
        if (!loader.active) loader.active = true
        return loader.item
    }

    function ensurePlayerLoaded() {
        return ensureLoaderReady(pageStack.playerLoader)
    }

    function pageIndex(pageId) {
        const idx = pageOrder.indexOf(pageId)
        return idx >= 0 ? idx : 0
    }

    function stopActivePlaybackIfNeeded() {
        if (currentPage !== "player" || pipMode) return
        if (playerPage) {
            playerPage.saveWatchProgress()
            playerPage.resetTransientState()
            if (playerPage.mpvVideo) playerPage.mpvVideo.stop()
        }
        CoreBridge.setSmtcPlayback(false, 0)
    }

    function refreshPageOnArrival(pageId) {
        if (pageId === "records") {
            const rp = ensureLoaderReady(pageStack.recordsLoader)
            if (rp) rp.refreshRecords()
        } else if (pageId === "library") {
            const lp = ensureLoaderReady(pageStack.libraryLoader)
            if (lp) lp.refreshFavorites()
        } else if (pageId === "home") {
            homePage.refreshContinueWatching()
        }
    }

    function navigateTo(pageId, pushHistory) {
        if (tmdbDetailPage.opened) tmdbDetailPage.closePage()
        if (titleDetailPage.opened && pageId !== currentPage) titleDetailPage.closePage()
        if (pageId === currentPage) return
        if (pushHistory !== false) {
            const next = navHistory.slice()
            next.push(currentPage)
            if (next.length > 24) next.shift()
            navHistory = next
        }
        if (pageId !== "player") stopActivePlaybackIfNeeded()
        currentPage = pageId
        refreshPageOnArrival(pageId)
    }

    function goBack() {
        if (tmdbDetailPage.opened) { tmdbDetailPage.goBackOrClose(); return }
        if (titleDetailPage.opened) { titleDetailPage.closePage(); return }
        stopActivePlaybackIfNeeded()
        if (navHistory.length === 0) {
            if (currentPage === "player") currentPage = "home"
            return
        }
        const next = navHistory.slice()
        const prev = next.pop()
        navHistory = next
        currentPage = prev
        refreshPageOnArrival(currentPage)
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
        const sp = ensureLoaderReady(pageStack.settingsLoader)
        if (sp) sp.openAccountsTab()
    }

    function openTmdbSettings() {
        navigateTo("settings", true)
        const sp = ensureLoaderReady(pageStack.settingsLoader)
        if (sp && typeof sp.openTmdbSection === "function") {
            sp.openTmdbSection()
        } else {
            Qt.callLater(function() {
                const target = root.settingsPage || ensureLoaderReady(pageStack.settingsLoader)
                if (target && typeof target.openTmdbSection === "function") target.openTmdbSection()
            })
        }
    }

    function openCatalogPreset(categoryId, sortValue) {
        navigateTo("catalog", true)
        const cp = ensureLoaderReady(pageStack.catalogLoader)
        if (cp && typeof cp.openPreset === "function") {
            cp.openPreset(categoryId, sortValue)
        } else {
            Qt.callLater(function() {
                const target = root.catalogPage || ensureLoaderReady(pageStack.catalogLoader)
                if (target && typeof target.openPreset === "function") target.openPreset(categoryId, sortValue)
            })
        }
    }

    function searchByTitle(title, anchorItem) {
        const q = String(title || (anchorItem && anchorItem.title) || "").trim()
        navigateTo("search", true)
        if (q.length > 0) {
            const sp = ensureLoaderReady(pageStack.searchLoader)
            if (sp) sp.submitSearch(q)
        }
    }

    function prepareCaptureScene(sceneName) {
        const name = String(sceneName || "home-dark")
        Motion.reduced = true
        Theme.darkMode = (name !== "home-light" && name !== "detail-light")
        if (tmdbDetailPage.opened) tmdbDetailPage.closePage()
        if (titleDetailPage.opened) titleDetailPage.closePage()
        if (mainOverlays.sourceModal.opened) mainOverlays.sourceModal.closeModal()
        if (mainOverlays.commandPalette.opened) mainOverlays.commandPalette.closePalette()
        if (mainOverlays.contextMenu.opened) mainOverlays.contextMenu.close()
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
            const cp = ensureLoaderReady(pageStack.catalogLoader)
            if (cp && typeof cp.loadCaptureDemo === "function") cp.loadCaptureDemo()
        }
        if (name === "search") {
            const sp = ensureLoaderReady(pageStack.searchLoader)
            if (sp && typeof sp.loadCaptureDemo === "function") sp.loadCaptureDemo("grid")
        }
        if ((name === "detail" || name === "detail-light") && typeof titleDetailPage.loadCaptureDemo === "function") {
            titleDetailPage.loadCaptureDemo()
        }
        if (name === "settings-accounts") {
            const stp = ensureLoaderReady(pageStack.settingsLoader)
            if (stp && typeof stp.openAccountsTab === "function") stp.openAccountsTab()
        }
        if (name === "source") mainOverlays.sourceModal.openModal("sites")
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
        mainOverlays.contextMenu.openAt(item, gx, gy, isItemFavorited(item))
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
        if (!sites || sites.length === 0) { activeSiteKey = ""; currentSiteName = ""; return }
        for (let i = 0; i < sites.length; ++i) {
            if (sites[i].key === activeSiteKey && Boolean(sites[i].enabled)) {
                currentSiteName = String(sites[i].name || sites[i].key)
                return
            }
        }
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
            if (currentPage !== "player") navigateTo("player", true)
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
        function onSmtcActionReceived(action) { if (root.playerPage) root.playerPage.handleSmtcAction(action) }
        function onActiveSitesChanged() { root.syncActiveSite() }
        function onConfigReposChanged() { root.syncActiveRepo() }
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
                mainOverlays.mandatoryUpdatePopup.open()
            } else if (wasSilent) {
                root.showToast("发现新版本 v" + String(result.latest_version || "") + "，可前往设置 → 运行环境更新")
            }
        }
        function onAppUpdateDownloadStatusChanged(status) {
            if (mainOverlays.mandatoryUpdatePopup.opened && status) root.mandatoryDownloadStatus = status
        }
        function onAppUpdateDownloadFinished(ok, status, error) {
            if (!mainOverlays.mandatoryUpdatePopup.opened) return
            if (status) root.mandatoryDownloadStatus = status
            if (!ok && error) root.mandatoryUpdateError = String(error)
        }
    }

    Shortcut {
        sequence: "Ctrl+K"
        onActivated: mainOverlays.commandPalette.opened ? mainOverlays.commandPalette.closePalette() : mainOverlays.commandPalette.openPalette()
    }

    Shortcut {
        sequence: "Escape"
        enabled: mainOverlays.commandPalette.opened || mainOverlays.sourceModal.opened || tmdbDetailPage.opened || titleDetailPage.opened
        onActivated: {
            if (mainOverlays.commandPalette.opened) mainOverlays.commandPalette.closePalette()
            else if (mainOverlays.sourceModal.opened) mainOverlays.sourceModal.closeModal()
            else if (tmdbDetailPage.opened) tmdbDetailPage.goBackOrClose()
            else if (titleDetailPage.opened) titleDetailPage.closePage()
        }
    }

    Shortcut {
        sequence: "Alt+Left"
        onActivated: root.goBack()
    }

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
                        artwork: root.homePage.stageArtwork
                        cinema: false
                        paused: root.isChromeHidden
                    }

                    OpticalBrandBackdrop {
                        anchors.fill: parent
                        z: 1
                        visible: !root.isChromeHidden
                        variant: root.currentPage === "home" ? "hero" : "workspace"
                    }

                    MainPageStack {
                        id: pageStack
                        anchors.fill: parent
                        z: 2
                        backdropSource: pageBackdrop
                        currentPage: root.currentPage
                        currentIndex: root.pageIndex(root.currentPage)
                        isFullBleedPage: root.isFullBleedPage
                        activeSiteKey: root.activeSiteKey
                        ambientImageUrl: root.ambientImageUrl
                        pipMode: root.pipMode
                        settingsHydrated: root.settingsHydrated
                        incognitoMode: root.incognitoMode
                        onOpenDetail: function(item) { root.openDetailFor(item) }
                        onOpenTmdbDetail: function(item) { tmdbDetailPage.openForItem(item) }
                        onSearchTitle: function(title, anchorItem) { root.searchByTitle(title, anchorItem) }
                        onOpenCatalog: root.navigateTo("catalog", true)
                        onOpenCatalogPreset: function(catId, sortVal) { root.openCatalogPreset(catId, sortVal) }
                        onOpenTmdbSettings: root.openTmdbSettings()
                        onOpenSourceModal: function(tab) { mainOverlays.sourceModal.openModal(tab) }
                        onToggleFavorite: function(item) { root.toggleItemFavorite(item) }
                        onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                        onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                        onSiteSelected: function(siteKey, siteName) {
                            root.activeSiteKey = siteKey
                            root.currentSiteName = siteName || siteKey
                        }
                        onStartPlayback: function(title, url, epName, ua, ref, meta) {
                            root.startPlayback(title, url, epName, ua, ref, meta)
                        }
                        onOpenPanSettings: root.openPanSettings()
                        onRecordsIncognitoChanged: function(value) { root.incognitoMode = value }
                        onPlayerBackRequested: {
                            if (root.pipMode) root.togglePipMode()
                            root.goBack()
                        }
                        onTogglePipRequested: root.togglePipMode()
                    }
                }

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

                MouseArea {
                    anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right
                    height: 56; z: 20
                    visible: !root.isChromeHidden && !titleDetailPage.opened && !tmdbDetailPage.opened
                    acceptedButtons: Qt.LeftButton
                    onPressed: root.startSystemMove()
                    onDoubleClicked: root.visibility === Window.Maximized ? root.showNormal() : root.showMaximized()
                }

                DesktopHeader {
                    id: desktopHeader
                    anchors { top: parent.top; left: parent.left; right: parent.right }
                    z: 25
                    visible: !root.isChromeHidden && root.currentPage !== "search" && !titleDetailPage.opened && !tmdbDetailPage.opened
                    backdropSource: pageBackdrop
                    contentSource: pageSurface
                    currentPage: root.currentPage
                    scrolled: root.currentPage === "home" && root.homePage.scrolled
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
                    onSearchRequested: mainOverlays.commandPalette.openPalette()
                    onSitesRequested: mainOverlays.sourceModal.openModal("sites")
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
                onToggleFavorite: function(item) { root.toggleItemFavorite(item) }
            }

            TitleDetailPage {
                id: titleDetailPage
                anchors.fill: parent
                z: 90
                onPlayEpisode: function(title, url, episodeName, userAgent, referer, watchMeta) {
                    root.startPlayback(title, url, episodeName, userAgent || "", referer || "", watchMeta || null)
                }
                onCompareSourcesRequested: function(title, anchorItem) { root.searchByTitle(title, anchorItem) }
                onCastRequested: root.navigateTo("connect", true)
            }
        }

        FramelessResizeHandles {
            targetWindow: root
        }
    }

    MainOverlays {
        id: mainOverlays
        anchors.fill: parent
        z: 100
        backdropSource: pageSurface
        currentRepoName: root.currentRepoName
        activeSiteKey: root.activeSiteKey
        siteLatencies: root.siteLatencies
        benchmarkingSites: root.benchmarkingSites
        toastText: root.toastText
        toastVisible: root.toastVisible
        mandatoryUpdateInfo: root.mandatoryUpdateInfo
        mandatoryDownloadStatus: root.mandatoryDownloadStatus
        mandatoryUpdateError: root.mandatoryUpdateError
        currentPage: root.currentPage
        pipMode: root.pipMode
        maximized: root.visibility === Window.Maximized
        homeScrolled: root.homePage.scrolled
        homeResourcesReady: root.homePage.homeResourcesReady
        appearanceSettingsLocation: root.appearanceSettingsLocation
        tmdbDetailPage: tmdbDetailPage
        titleDetailPage: titleDetailPage
        playerPage: root.playerPage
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
        onConfigImported: function(siteCount, repoName) {
            if (siteCount > 0) {
                root.currentRepoName = repoName
                root.siteLatencies = ({})
                root.syncActiveRepo()
                root.syncActiveSite()
                root.showToast("已导入配置仓 · 激活 " + siteCount + " 个站源")
            }
        }
        onNavigateRequested: function(pageId) { root.navigateTo(pageId, true) }
        onSearchRequested: function(query) { root.searchByTitle(query, null) }
        onPlayContextItem: function(item) {
            if (!item) return
            if (item.isDouban) root.searchByTitle(item.title || "", null)
            else if (item.streamUrl && String(item.streamUrl).length > 0) root.startPlayback(item.title || "正在播放", item.streamUrl, item.episodeName || "", "", "", null)
            else root.openDetailFor(item)
        }
        onOpenDetailContextItem: function(item) {
            if (!item) return
            if (item.isDouban && (!item.itemId || String(item.itemId).length === 0)) root.searchByTitle(item.title || "", null)
            else root.openDetailFor(item)
        }
        onCastContextItem: function(item) {
            CoreBridge.discoverDlnaRenderersAsync()
            root.navigateTo("connect", true)
            root.showToast(item && item.title ? ("正在扫描客厅 TV · 准备推送「" + item.title + "」") : "正在扫描客厅 TV 设备")
        }
        onToggleFavoriteContextItem: function(item) { root.toggleItemFavorite(item) }
        onMandatoryErrorOccurred: function(message) { root.mandatoryUpdateError = message }
        onMinimizeRequested: root.showMinimized()
        onMaximizeRequested: root.visibility === Window.Maximized ? root.showNormal() : root.showMaximized()
        onCloseRequested: root.close()
    }

    HdrOverlayBar {
        id: hdrOverlayBar
        visible: HdrPlayerController.hdrActive
    }
}
