import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Player 1.0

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

    property string currentPage: "home"
    property var navHistory: []
    property bool pipMode: false
    property bool sidebarCollapsed: false
    property int savedWidth: 1360
    property int savedHeight: 840
    property string currentRepoName: "当前配置"
    property string currentSiteName: ""
    property string activeSiteKey: ""
    property string ambientImageUrl: ""

    readonly property bool isChromeHidden: pipMode || currentPage === "player"
    readonly property bool hasActiveSites: CoreBridge.activeSites && CoreBridge.activeSites.length > 0

    onCurrentPageChanged: {
        ambientImageUrl = ""
        if (currentPage !== "player") {
            pageEnterAnim.restart()
        } else {
            pageEnterAnim.stop()
            contentStack.opacity = 1.0
            contentStack.scale = 1.0
            pageEnterTranslate.y = 0
        }
    }

    readonly property var pageOrder: [
        "home", "catalog", "live", "search",
        "library", "records", "connect", "settings",
        "detail", "player"
    ]

    function pageIndex(pageId) {
        const idx = pageOrder.indexOf(pageId)
        return idx >= 0 ? idx : 0
    }

    function navigateTo(pageId, pushHistory) {
        if (dossierDrawer.opened && pageId !== currentPage) {
            dossierDrawer.closeDrawer()
        }
        if (pageId === currentPage) return
        if (pushHistory !== false) {
            const next = navHistory.slice()
            next.push(currentPage)
            if (next.length > 24) next.shift()
            navHistory = next
        }
        if (currentPage === "player" && pageId !== "player" && !pipMode) {
            playerPage.saveWatchProgress()
            playerPage.resetTransientState()
            playerPage.mpvVideo.stop()
            CoreBridge.setSmtcPlayback(false, 0)
        }
        currentPage = pageId
        if (pageId === "records") {
            recordsPage.refreshRecords()
        } else if (pageId === "library") {
            libraryPage.refreshFavorites()
        } else if (pageId === "home") {
            homePage.refreshContinueWatching()
        }
    }

    function goBack() {
        if (dossierDrawer.opened) {
            dossierDrawer.closeDrawer()
            return
        }
        if (currentPage === "player" && !pipMode) {
            playerPage.saveWatchProgress()
            playerPage.resetTransientState()
            playerPage.mpvVideo.stop()
            CoreBridge.setSmtcPlayback(false, 0)
        }
        if (navHistory.length === 0) {
            if (currentPage === "detail" || currentPage === "player") {
                currentPage = "home"
            }
            return
        }
        const next = navHistory.slice()
        const prev = next.pop()
        navHistory = next
        currentPage = prev
        if (currentPage === "records") {
            recordsPage.refreshRecords()
        } else if (currentPage === "library") {
            libraryPage.refreshFavorites()
        } else if (currentPage === "home") {
            homePage.refreshContinueWatching()
        }
    }

    function openDetailFor(item) {
        if (!item) return
        dossierDrawer.openForItem(item)
    }

    function searchByTitle(title) {
        const q = String(title || "").trim()
        navigateTo("search", true)
        if (q.length > 0) {
            searchPage.submitSearch(q)
        }
    }

    function startPlayback(title, url, episodeName, userAgent, referer, watchMeta) {
        const targetTitle = title && title.length > 0 ? title : "Irisoptic 播放"
        const targetUrl = url && url.length > 0 ? url : ""
        navigateTo("player", true)
        playerPage.playTarget(targetTitle, targetUrl, userAgent || "", referer || "", episodeName || "", watchMeta || null)
    }

    function isItemFavorited(item) {
        if (!item) return false
        const sKey = String(item.siteKey || "")
        const iId = String(item.itemId || "")
        if (sKey.length === 0 || iId.length === 0) return false
        const favs = CoreBridge.listFavorites(100) || []
        for (let i = 0; i < favs.length; ++i) {
            const mk = favs[i].media_key || {}
            if (String(mk.site_key || "") === sKey && String(mk.item_id || "") === iId) {
                return true
            }
        }
        return false
    }

    function openContextMenu(item, gx, gy) {
        if (!item) return
        contextMenu.openAt(item, gx, gy, isItemFavorited(item))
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

    Component.onCompleted: {
        CoreBridge.initSmtc(root)
        syncActiveSite()
    }

    Connections {
        target: CoreBridge
        function onSmtcActionReceived(action) {
            playerPage.handleSmtcAction(action)
        }
        function onActiveSitesChanged() {
            root.syncActiveSite()
        }
    }

    Shortcut {
        sequence: "Ctrl+K"
        onActivated: commandPalette.openPalette()
    }

    Shortcut {
        sequence: "Ctrl+B"
        onActivated: root.sidebarCollapsed = !root.sidebarCollapsed
    }

    Shortcut {
        sequence: "Alt+Left"
        onActivated: root.goBack()
    }

    // Pure-black Cinema Atelier Root Frame (.dk-frame)
    Rectangle {
        anchors.fill: parent
        color: Theme.bg
        border.width: root.visibility === Window.Maximized ? 0 : 1
        border.color: Theme.line2

        RowLayout {
            anchors.fill: parent
            anchors.margins: root.isChromeHidden ? 0 : 14
            spacing: root.isChromeHidden ? 0 : 14

            // Left: Floating Rounded Source List (.dk-source-list)
            SidebarNav {
                Layout.fillHeight: true
                visible: !root.isChromeHidden
                collapsed: root.sidebarCollapsed
                currentPage: root.currentPage === "detail" ? "home" : root.currentPage
                repoLabel: root.currentRepoName
                siteCount: CoreBridge.activeSites ? CoreBridge.activeSites.length : 0
                onPageSelected: function(pageId) {
                    root.navigateTo(pageId, true)
                }
                onToggleCollapsedRequested: root.sidebarCollapsed = !root.sidebarCollapsed
                onCommandPaletteRequested: commandPalette.openPalette()
                onSourceModalRequested: sourceModal.openModal("sites")
            }

            // Right: Rounded Cinema Canvas (.dk-canvas)
            Rectangle {
                id: canvasRoot
                Layout.fillWidth: true
                Layout.fillHeight: true
                radius: root.isChromeHidden ? 0 : 16
                color: Theme.bg
                clip: true

                // Global Optical Lens & Ambient Poster Backdrop (.optic-canvas)
                OpticBackdrop {
                    id: opticBackdrop
                    anchors.top: parent.top
                    anchors.left: parent.left
                    anchors.right: parent.right
                    height: Math.min(parent.height, 460)
                    visible: !root.isChromeHidden
                    ambientImageUrl: root.ambientImageUrl
                    z: 0
                }

                ParallelAnimation {
                    id: pageEnterAnim
                    NumberAnimation {
                        target: contentStack
                        property: "opacity"
                        from: 0.0
                        to: 1.0
                        duration: Theme.durMediumMs
                        easing.type: Easing.OutCubic
                    }
                    NumberAnimation {
                        target: pageEnterTranslate
                        property: "y"
                        from: 12
                        to: 0
                        duration: Theme.durMediumMs
                        easing.type: Easing.OutCubic
                    }
                    NumberAnimation {
                        target: contentStack
                        property: "scale"
                        from: 0.992
                        to: 1.0
                        duration: Theme.durMediumMs
                        easing.type: Easing.OutCubic
                    }
                }

                StackLayout {
                    id: contentStack
                    anchors.fill: parent
                    z: 1
                    transformOrigin: Item.Center
                    transform: Translate { id: pageEnterTranslate; y: 0 }
                    currentIndex: root.pageIndex(root.currentPage)

                    HomePage {
                        id: homePage
                        activeSiteKey: root.activeSiteKey
                        currentRepoName: root.currentRepoName
                        onOpenDetail: function(item) { root.openDetailFor(item) }
                        onSearchTitle: function(title) { root.searchByTitle(title) }
                        onPlayItem: function(item) {
                            root.startPlayback(item.title || "正在播放", item.streamUrl || "", item.episodeName || "", "", "")
                        }
                        onSiteSelected: function(siteKey, siteName) {
                            root.activeSiteKey = siteKey
                            root.currentSiteName = siteName || siteKey
                        }
                        onOpenSourceModal: sourceModal.openModal("sites")
                        onOpenCatalog: root.navigateTo("catalog", true)
                        onOpenConnect: root.navigateTo("connect", true)
                        onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                        onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                    }

                    CatalogPage {
                        activeSiteKey: root.activeSiteKey
                        onSiteSelected: function(siteKey, siteName) {
                            root.activeSiteKey = siteKey
                            root.currentSiteName = siteName || siteKey
                        }
                        onSearchTitle: function(title) { root.searchByTitle(title) }
                        onOpenDetail: function(item) { root.openDetailFor(item) }
                        onPlayItem: function(item) {
                            root.startPlayback(item.title || "正在播放", item.streamUrl || "", "", "", "")
                        }
                        onOpenSourceModal: sourceModal.openModal("sites")
                        onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                        onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                    }

                    LivePage {
                        onPlayStreamRequested: function(title, url) {
                            root.startPlayback(title, url, "直播", "", "")
                        }
                    }

                    SearchPage {
                        id: searchPage
                        onOpenDetail: function(item) { root.openDetailFor(item) }
                        onPlayItem: function(item) {
                            root.startPlayback(item.title || "正在播放", item.streamUrl || "", "", "", "")
                        }
                        onOpenSourceModal: sourceModal.openModal("import")
                        onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                        onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                    }

                    LibraryPage {
                        id: libraryPage
                        onOpenDetail: function(item) { root.openDetailFor(item) }
                        onPlayLocalFile: function(title, fileUrl) {
                            root.startPlayback(title, fileUrl, "本地媒体", "", "")
                        }
                        onOpenAccountsRequested: {
                            settingsPage.openAccountsTab()
                            root.navigateTo("settings", true)
                        }
                        onAmbientHoverChanged: function(url) { root.ambientImageUrl = url }
                        onContextMenuRequested: function(item, gx, gy) { root.openContextMenu(item, gx, gy) }
                    }

                    RecordsPage {
                        id: recordsPage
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

                    ConnectPage {}

                    SettingsPage {
                        id: settingsPage
                        mpvVersion: playerPage.mpvVersion
                    }

                    DetailPage {
                        id: detailPage
                        onBackRequested: root.goBack()
                        onPlayEpisode: function(title, url, episodeName, userAgent, referer) {
                            root.startPlayback(title, url, episodeName, userAgent || "", referer || "")
                        }
                    }

                    PlayerPage {
                        id: playerPage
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

                // Transparent top frameless window drag region
                MouseArea {
                    anchors.top: parent.top
                    anchors.left: parent.left
                    anchors.right: parent.right
                    height: 44
                    z: 20
                    visible: !root.isChromeHidden && !dossierDrawer.opened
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

                // Top-Right Floating Corner Tools (.dk-corner-tools)
                RowLayout {
                    id: cornerTools
                    anchors.top: parent.top
                    anchors.right: parent.right
                    anchors.topMargin: 16
                    anchors.rightMargin: 20
                    spacing: 8
                    z: 25
                    visible: !root.isChromeHidden

                    // Active site status pill
                    Rectangle {
                        implicitHeight: 34
                        implicitWidth: Math.min(220, sitePillRow.implicitWidth + 22)
                        radius: 10
                        color: sitePillArea.containsMouse ? Theme.bgElev2 : Theme.bgOverlay
                        border.width: 1
                        border.color: Theme.line2

                        RowLayout {
                            id: sitePillRow
                            anchors.fill: parent
                            anchors.leftMargin: 11
                            anchors.rightMargin: 11
                            spacing: 7

                            Rectangle {
                                width: 7
                                height: 7
                                radius: 4
                                color: root.hasActiveSites ? Theme.ok : Theme.warn
                            }

                            Text {
                                Layout.fillWidth: true
                                text: root.hasActiveSites
                                    ? (root.currentSiteName.length > 0 ? root.currentSiteName : root.activeSiteKey)
                                    : "未导入配置源"
                                color: Theme.tx
                                font.pixelSize: 12
                                font.weight: Font.Medium
                                elide: Text.ElideRight
                            }
                        }

                        MouseArea {
                            id: sitePillArea
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: sourceModal.openModal("sites")
                        }
                    }

                    // Cast pill
                    Rectangle {
                        implicitHeight: 34
                        implicitWidth: castRow.implicitWidth + 20
                        radius: 10
                        color: castArea.containsMouse ? Theme.bgElev2 : Theme.bgOverlay
                        border.width: 1
                        border.color: Theme.line2

                        RowLayout {
                            id: castRow
                            anchors.centerIn: parent
                            spacing: 6

                            IrisIcon { name: "cast"; size: 14; color: Theme.tx }
                            Text { text: "投屏"; color: Theme.tx; font.pixelSize: 12; font.weight: Font.Medium }
                        }

                        MouseArea {
                            id: castArea
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: root.navigateTo("connect", true)
                        }
                    }

                    // Theme toggle button
                    Rectangle {
                        implicitWidth: 34
                        implicitHeight: 34
                        radius: 10
                        color: themeArea.containsMouse ? Theme.bgElev2 : Theme.bgOverlay
                        border.width: 1
                        border.color: Theme.line2

                        IrisIcon {
                            anchors.centerIn: parent
                            name: Theme.darkMode ? "sun" : "moon"
                            size: 15
                            color: Theme.tx
                        }

                        MouseArea {
                            id: themeArea
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: Theme.darkMode = !Theme.darkMode
                        }

                        ToolTip.visible: themeArea.containsMouse
                        ToolTip.text: Theme.darkMode ? "切换浅色主题" : "切换深色主题"
                        ToolTip.delay: 300
                    }

                    // Compact Frameless Window Controls
                    Rectangle {
                        implicitHeight: 34
                        implicitWidth: winCtrlRow.implicitWidth + 6
                        radius: 10
                        color: Theme.bgOverlay
                        border.width: 1
                        border.color: Theme.line2

                        Row {
                            id: winCtrlRow
                            anchors.centerIn: parent
                            spacing: 2

                            Rectangle {
                                width: 28; height: 28; radius: 7
                                color: minArea.containsMouse ? Theme.fill2 : "transparent"
                                IrisIcon { anchors.centerIn: parent; name: "win_min"; size: 13; color: Theme.tx2 }
                                MouseArea { id: minArea; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: root.showMinimized() }
                            }

                            Rectangle {
                                width: 28; height: 28; radius: 7
                                color: maxArea.containsMouse ? Theme.fill2 : "transparent"
                                IrisIcon { anchors.centerIn: parent; name: "win_max"; size: 12; color: Theme.tx2 }
                                MouseArea {
                                    id: maxArea; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                                    onClicked: root.visibility === Window.Maximized ? root.showNormal() : root.showMaximized()
                                }
                            }

                            Rectangle {
                                width: 28; height: 28; radius: 7
                                color: clsArea.containsMouse ? Theme.err : "transparent"
                                IrisIcon { anchors.centerIn: parent; name: "win_close"; size: 13; color: clsArea.containsMouse ? "#FFFFFF" : Theme.tx2 }
                                MouseArea { id: clsArea; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: root.close() }
                            }
                        }
                    }
                }

                // Right-Side Sliding Movie Dossier Drawer (.dk-dossier)
                DossierDrawer {
                    id: dossierDrawer
                    anchors.fill: parent
                    z: 46
                    onPlayEpisode: function(title, url, episodeName, userAgent, referer, watchMeta) {
                        root.startPlayback(title, url, episodeName, userAgent || "", referer || "", watchMeta || null)
                    }
                    onCastRequested: root.navigateTo("connect", true)
                }
            }
        }

        // Frameless resize edges
        MouseArea {
            anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
            height: 5; enabled: root.visibility !== Window.Maximized; cursorShape: Qt.SizeVerCursor
            onPressed: root.startSystemResize(Qt.BottomEdge)
        }
        MouseArea {
            anchors.top: parent.top; anchors.bottom: parent.bottom; anchors.right: parent.right
            width: 5; enabled: root.visibility !== Window.Maximized; cursorShape: Qt.SizeHorCursor
            onPressed: root.startSystemResize(Qt.RightEdge)
        }
        MouseArea {
            anchors.right: parent.right; anchors.bottom: parent.bottom
            width: 12; height: 12; enabled: root.visibility !== Window.Maximized; cursorShape: Qt.SizeFDiagCursor
            onPressed: root.startSystemResize(Qt.RightEdge | Qt.BottomEdge)
        }
    }

    SourceModal {
        id: sourceModal
        anchors.fill: parent
        z: 100
        currentRepoName: root.currentRepoName
        defaultSiteKey: root.activeSiteKey
        onDefaultSiteSelected: function(siteKey, siteName) {
            root.activeSiteKey = siteKey
            root.currentSiteName = siteName || siteKey
        }
        onConfigImported: function(siteCount) {
            if (siteCount > 0) {
                root.currentRepoName = "已激活配置"
                root.syncActiveSite()
            }
        }
    }

    CommandPaletteModal {
        id: commandPalette
        anchors.fill: parent
        z: 110
        onNavigateRequested: function(pageId) {
            root.navigateTo(pageId, true)
        }
        onSourceModalRequested: sourceModal.openModal("sites")
        onSiteSelected: function(siteKey, siteName) {
            root.activeSiteKey = siteKey
            root.currentSiteName = siteName || siteKey
        }
        onSearchRequested: function(query) {
            root.searchByTitle(query)
        }
        onToggleSidebarRequested: root.sidebarCollapsed = !root.sidebarCollapsed
    }

    ContextMenuPopup {
        id: contextMenu
        parent: root.contentItem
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
        onToggleFavoriteRequested: function(item) {
            if (!item || !item.siteKey || !item.itemId) return
            CoreBridge.toggleFavorite({
                configId: item.configId || "desktop-active-config",
                siteKey: item.siteKey,
                itemId: item.itemId,
                title: item.title || "未命名影片",
                posterUrl: item.posterUrl || "",
                remarks: item.badge || ""
            })
            libraryPage.refreshFavorites()
        }
        onSearchAllRequested: function(item) {
            if (!item) return
            root.searchByTitle(item.title || "")
        }
    }

    HdrOverlayBar {
        id: hdrOverlayBar
        visible: HdrPlayerController.hdrActive
    }
}
