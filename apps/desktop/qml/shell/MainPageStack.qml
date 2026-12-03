pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: stackHost

    property Item backdropSource: null
    property string currentPage: "home"
    property int currentIndex: 0
    property bool isFullBleedPage: false
    property string activeSiteKey: ""
    property string ambientImageUrl: ""
    property bool pipMode: false
    property bool settingsHydrated: false
    property bool incognitoMode: false

    readonly property alias homePage: homePage
    readonly property alias catalogLoader: catalogLoader
    readonly property alias liveLoader: liveLoader
    readonly property alias searchLoader: searchLoader
    readonly property alias libraryLoader: libraryLoader
    readonly property alias recordsLoader: recordsLoader
    readonly property alias connectLoader: connectLoader
    readonly property alias settingsLoader: settingsLoader
    readonly property alias playerLoader: playerLoader

    signal openDetail(var item)
    signal openTmdbDetail(var item)
    signal searchTitle(string title, var anchorItem)
    signal openCatalog()
    signal openCatalogPreset(string categoryId, string sortValue)
    signal openTmdbSettings()
    signal openSourceModal(string tab)
    signal toggleFavorite(var item)
    signal ambientHoverChanged(string url)
    signal contextMenuRequested(var item, real gx, real gy)
    signal siteSelected(string siteKey, string siteName)
    signal startPlayback(string title, string url, string episodeName, string userAgent, string referer, var watchMeta)
    signal openPanSettings()
    signal recordsIncognitoChanged(bool value)
    signal playerBackRequested()
    signal togglePipRequested()

    function playEnterAnimation() {
        if (currentPage !== "player" && !Motion.reduced) {
            pageEnterAnim.restart()
        } else {
            pageEnterAnim.stop()
            contentStack.opacity = 1.0
            pageEnterTranslate.y = 0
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
            from: stackHost.currentPage === "search" ? 0 : 6
            to: 0
            duration: Theme.durFastMs
            easing.type: Easing.BezierSpline
            easing.bezierCurve: Theme.easeAppleCurve
        }
    }

    StackLayout {
        id: contentStack
        anchors.fill: parent
        anchors.leftMargin: stackHost.isFullBleedPage ? 0 : 40
        anchors.rightMargin: stackHost.isFullBleedPage ? 0 : 40
        anchors.topMargin: stackHost.isFullBleedPage ? 0 : (stackHost.currentPage === "search" ? 16 : 56)
        transform: Translate { id: pageEnterTranslate }
        currentIndex: stackHost.currentIndex

        HomePage {
            id: homePage
            activeSiteKey: stackHost.activeSiteKey
            backdropSource: stackHost.backdropSource
            ambientImageUrl: stackHost.ambientImageUrl
            onOpenDetail: function(item) { stackHost.openDetail(item) }
            onOpenTmdbDetail: function(item) { stackHost.openTmdbDetail(item) }
            onSearchTitle: function(title) { stackHost.searchTitle(title, null) }
            onCompareSources: function(item) { stackHost.searchTitle(item ? item.title : "", item) }
            onOpenCatalog: stackHost.openCatalog()
            onOpenCatalogPreset: function(catId, sortVal) { stackHost.openCatalogPreset(catId, sortVal) }
            onOpenTmdbSettings: stackHost.openTmdbSettings()
            onOpenSourceModal: stackHost.openSourceModal("sites")
            onToggleFavorite: function(item) { stackHost.toggleFavorite(item) }
            onAmbientHoverChanged: function(url) { stackHost.ambientHoverChanged(url) }
            onContextMenuRequested: function(item, gx, gy) { stackHost.contextMenuRequested(item, gx, gy) }
        }

        Loader {
            id: catalogLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "catalog"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                CatalogPage {
                    backdropSource: stackHost.backdropSource
                    activeSiteKey: stackHost.activeSiteKey
                    onSiteSelected: function(siteKey, siteName) { stackHost.siteSelected(siteKey, siteName) }
                    onSearchTitle: function(title) { stackHost.searchTitle(title, null) }
                    onOpenDetail: function(item) { stackHost.openDetail(item) }
                    onOpenTmdbDetail: function(item) { stackHost.openTmdbDetail(item) }
                    onOpenTmdbSettings: stackHost.openTmdbSettings()
                    onPlayItem: function(item) {
                        stackHost.startPlayback(item.title || "正在播放", item.streamUrl || "", "", "", "", null)
                    }
                    onOpenSourceModal: stackHost.openSourceModal("sites")
                    onAmbientHoverChanged: function(url) { stackHost.ambientHoverChanged(url) }
                    onContextMenuRequested: function(item, gx, gy) { stackHost.contextMenuRequested(item, gx, gy) }
                }
            }
        }

        Loader {
            id: liveLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "live"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                LivePage {
                    backdropSource: stackHost.backdropSource
                    onPlayStreamRequested: function(title, url, watchMeta) {
                        var meta = watchMeta ? watchMeta : ({ isLive: true, title: title })
                        if (meta.isLive === undefined) meta.isLive = true
                        stackHost.startPlayback(title, url, "直播", "", "", meta)
                    }
                }
            }
        }

        Loader {
            id: searchLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "search"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                SearchPage {
                    backdropSource: stackHost.backdropSource
                    onOpenDetail: function(item) { stackHost.openDetail(item) }
                    onPlayItem: function(item) {
                        stackHost.startPlayback(item.title || "正在播放", item.streamUrl || "", "", "", "", null)
                    }
                    onOpenSourceModal: stackHost.openSourceModal("import")
                    onAmbientHoverChanged: function(url) { stackHost.ambientHoverChanged(url) }
                    onContextMenuRequested: function(item, gx, gy) { stackHost.contextMenuRequested(item, gx, gy) }
                }
            }
        }

        Loader {
            id: libraryLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "library"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                LibraryPage {
                    backdropSource: stackHost.backdropSource
                    onOpenDetail: function(item) { stackHost.openDetail(item) }
                    onPlayLocalFile: function(title, fileUrl) {
                        stackHost.startPlayback(title, fileUrl, "本地媒体", "", "", null)
                    }
                    onOpenAccountsRequested: stackHost.openPanSettings()
                    onAmbientHoverChanged: function(url) { stackHost.ambientHoverChanged(url) }
                    onContextMenuRequested: function(item, gx, gy) { stackHost.contextMenuRequested(item, gx, gy) }
                }
            }
        }

        Loader {
            id: recordsLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "records"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                RecordsPage {
                    id: recordsPageItem
                    backdropSource: stackHost.backdropSource
                    onIncognitoModeChanged: {
                        if (stackHost.settingsHydrated && stackHost.incognitoMode !== recordsPageItem.incognitoMode) {
                            stackHost.recordsIncognitoChanged(recordsPageItem.incognitoMode)
                        }
                    }
                    onOpenDetail: function(item) { stackHost.openDetail(item) }
                    onPlayItem: function(item) {
                        if (item.siteKey && item.itemId) {
                            stackHost.openDetail(item)
                        } else {
                            stackHost.startPlayback(item.title || "续播", item.streamUrl || "", item.episodeName || "", "", "", null)
                        }
                    }
                    onAmbientHoverChanged: function(url) { stackHost.ambientHoverChanged(url) }
                    onContextMenuRequested: function(item, gx, gy) { stackHost.contextMenuRequested(item, gx, gy) }
                }
            }
        }

        Loader {
            id: connectLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "connect"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                ConnectPage {
                    backdropSource: stackHost.backdropSource
                }
            }
        }

        Loader {
            id: settingsLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "settings"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                SettingsPage {
                    backdropSource: stackHost.backdropSource
                    mpvVersion: playerLoader.item ? playerLoader.item.mpvVersion : ""
                    sourceManagerAvailable: true
                    onSourceManagerRequested: stackHost.openSourceModal("sites")
                }
            }
        }

        Loader {
            id: playerLoader
            property bool keepLoaded: false
            active: keepLoaded || stackHost.currentPage === "player"
            onLoaded: Qt.callLater(function() { keepLoaded = true })
            sourceComponent: Component {
                PlayerPage {
                    pipMode: stackHost.pipMode
                    onBackRequested: stackHost.playerBackRequested()
                    onTogglePipRequested: stackHost.togglePipRequested()
                }
            }
        }
    }
}
