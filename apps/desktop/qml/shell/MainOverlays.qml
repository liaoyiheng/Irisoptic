pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: overlays

    property Item backdropSource: null
    property string currentRepoName: ""
    property string activeSiteKey: ""
    property var siteLatencies: ({})
    property bool benchmarkingSites: false
    property string toastText: ""
    property bool toastVisible: false
    property var mandatoryUpdateInfo: null
    property var mandatoryDownloadStatus: ({ state: "idle", percent: 0, downloaded_bytes: 0, total_bytes: 0, speed_bytes_per_sec: 0 })
    property string mandatoryUpdateError: ""
    property string currentPage: "home"
    property bool pipMode: false
    property bool maximized: false
    property bool homeScrolled: false
    property bool homeResourcesReady: false
    property url appearanceSettingsLocation: ""
    property var tmdbDetailPage: null
    property var titleDetailPage: null
    property var playerPage: null

    readonly property alias sourceModal: sourceModal
    readonly property alias commandPalette: commandPalette
    readonly property alias contextMenu: contextMenu
    readonly property alias mandatoryUpdatePopup: mandatoryUpdatePopup

    signal defaultSiteSelected(string siteKey, string siteName)
    signal repoSwitched(string configId, string repoName)
    signal benchmarkRequested()
    signal parserSelected(string parserId, string parserName)
    signal configImported(int siteCount, string repoName)
    signal navigateRequested(string pageId)
    signal searchRequested(string query)
    signal playContextItem(var item)
    signal openDetailContextItem(var item)
    signal castContextItem(var item)
    signal toggleFavoriteContextItem(var item)
    signal mandatoryErrorOccurred(string message)
    signal minimizeRequested()
    signal maximizeRequested()
    signal closeRequested()

    SourceModal {
        id: sourceModal
        anchors.fill: parent
        backdropSource: overlays.backdropSource
        z: 100
        currentRepoName: overlays.currentRepoName
        defaultSiteKey: overlays.activeSiteKey
        siteLatencies: overlays.siteLatencies
        benchmarking: overlays.benchmarkingSites
        onDefaultSiteSelected: function(siteKey, siteName) { overlays.defaultSiteSelected(siteKey, siteName) }
        onRepoSwitched: function(configId, repoName) { overlays.repoSwitched(configId, repoName) }
        onBenchmarkRequested: overlays.benchmarkRequested()
        onParserSelected: function(parserId, parserName) { overlays.parserSelected(parserId, parserName) }
        onConfigImported: function(siteCount) { overlays.configImported(siteCount, sourceModal.currentRepoName) }
    }

    CommandPaletteModal {
        id: commandPalette
        anchors.fill: parent
        backdropSource: overlays.backdropSource
        z: 110
        onNavigateRequested: function(pageId) { overlays.navigateRequested(pageId) }
        onSourceModalRequested: sourceModal.openModal("sites")
        onSiteSelected: function(siteKey, siteName) { overlays.defaultSiteSelected(siteKey, siteName) }
        onSearchRequested: function(query) { overlays.searchRequested(query) }
    }

    ContextMenuPopup {
        id: contextMenu
        backdropSource: overlays.backdropSource
        z: 120
        onPlayRequested: function(item) { overlays.playContextItem(item) }
        onOpenDetailRequested: function(item) { overlays.openDetailContextItem(item) }
        onCastRequested: function(item) { overlays.castContextItem(item) }
        onToggleFavoriteRequested: function(item) { overlays.toggleFavoriteContextItem(item) }
        onSearchAllRequested: function(item) { if (item) overlays.searchRequested(item.title || "") }
    }

    Item {
        id: toastCapsule
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 28
        z: 140
        width: Math.min(overlays.width - 80, toastLabel.implicitWidth + 36)
        height: 40
        opacity: overlays.toastVisible ? 1.0 : 0.0
        visible: opacity > 0.01
        transform: Translate {
            y: overlays.toastVisible ? 0 : 12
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
            backdropSource: overlays.backdropSource
        }
        Text {
            id: toastLabel
            anchors.centerIn: parent
            width: Math.min(implicitWidth, overlays.width - 116)
            text: overlays.toastText
            color: "white"
            font.pixelSize: 13
            font.weight: Font.Medium
            elide: Text.ElideRight
            horizontalAlignment: Text.AlignHCenter
        }
    }

    MandatoryUpdatePopup {
        id: mandatoryUpdatePopup
        backdropSource: overlays.backdropSource
        updateInfo: overlays.mandatoryUpdateInfo
        downloadStatus: overlays.mandatoryDownloadStatus
        errorText: overlays.mandatoryUpdateError
        onErrorOccurred: function(message) { overlays.mandatoryErrorOccurred(message) }
    }

    WindowControlsOverlay {
        id: windowControlsOverlay
        anchors {
            top: parent.top
            right: parent.right
            topMargin: 12
            rightMargin: 16
        }
        z: 160
        maximized: overlays.maximized
        shown: !overlays.pipMode && (
            overlays.currentPage !== "player"
            || sourceModal.opened
            || commandPalette.opened
            || Boolean(overlays.tmdbDetailPage && overlays.tmdbDetailPage.opened)
            || Boolean(overlays.titleDetailPage && overlays.titleDetailPage.opened)
            || Boolean(overlays.playerPage && (overlays.playerPage.hudVisible !== undefined ? overlays.playerPage.hudVisible : overlays.playerPage.showHud))
        )
        useLightInk: Theme.darkMode
            || overlays.currentPage === "player"
            || (overlays.currentPage === "home" && !overlays.homeScrolled
                && !(overlays.titleDetailPage && overlays.titleDetailPage.opened)
                && !(overlays.tmdbDetailPage && overlays.tmdbDetailPage.opened))
            || Boolean(overlays.tmdbDetailPage && overlays.tmdbDetailPage.opened && (
                overlays.tmdbDetailPage.overHeroHeader !== undefined
                    ? overlays.tmdbDetailPage.overHeroHeader
                    : (overlays.tmdbDetailPage.useLightChrome !== undefined ? overlays.tmdbDetailPage.useLightChrome : true)
            ))
            || Boolean(overlays.titleDetailPage && overlays.titleDetailPage.opened && (
                overlays.titleDetailPage.overHeroHeader !== undefined
                    ? overlays.titleDetailPage.overHeroHeader
                    : overlays.titleDetailPage.useLightChrome
            ))
        onMinimizeRequested: overlays.minimizeRequested()
        onMaximizeRequested: overlays.maximizeRequested()
        onCloseRequested: overlays.closeRequested()
    }

    SplashScreen {
        id: splashScreen
        anchors.fill: parent
        z: 180
        active: String(overlays.appearanceSettingsLocation).length === 0
        homeReady: overlays.homeResourcesReady
    }
}
