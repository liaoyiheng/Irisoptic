pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: heroSection

    property string recommendMode: "tmdb"
    property url heroArtworkUrl: ""
    property bool pageVisible: true
    property bool pageScrolled: false
    property bool tmdbMissingKey: false
    property string activeSiteKey: ""
    property var heroSlides: []
    property var currentHero: null
    property int heroIndex: 0
    property bool loadingRecs: false
    property string loadError: ""
    property bool isCurrentFavorited: false

    readonly property bool heroHovered: heroBanner.hovered

    signal heroIndexSelected(int index)
    signal cardActivated(var item)
    signal searchHeroRequested(var item)
    signal compareSourcesRequested(var item)
    signal toggleFavoriteRequested(var item)
    signal openTmdbSettingsRequested()
    signal switchSourceRequested()
    signal reloadRequested()

    Layout.fillWidth: true
    Layout.preferredHeight: recommendMode !== "off" ? (Theme.darkMode ? 488 : 524) : 56

    Item {
        id: heroVisualBackdrop
        anchors.fill: parent
        visible: heroSection.recommendMode !== "off"

        Rectangle {
            anchors.fill: parent
            color: Theme.bg
        }

        Canvas {
            id: heroColorSample
            width: 8
            height: 8
            opacity: 0
            property string imageUrl: heroSection.heroArtworkUrl.toString()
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
            src: heroSection.heroArtworkUrl
            ambientHue: heroColorSample.hue
            blurStage: false
            kenBurns: true
            kenBurnsPaused: !heroSection.pageVisible || heroSection.pageScrolled || heroSection.heroHovered
        }

        Item {
            anchors.fill: parent
            visible: heroSection.currentHero !== null

            Rectangle {
                anchors { top: parent.top; left: parent.left; right: parent.right }
                height: 112
                gradient: Gradient {
                    GradientStop { position: 0.0; color: "#8C080A10" }
                    GradientStop { position: 0.55; color: "#36080A10" }
                    GradientStop { position: 1.0; color: "transparent" }
                }
            }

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
        recommendMode: heroSection.recommendMode
        tmdbMissingKey: heroSection.tmdbMissingKey
        activeSiteKey: heroSection.activeSiteKey
        activeSiteName: "TMDB"
        heroSlides: heroSection.heroSlides
        currentHero: heroSection.currentHero
        heroIndex: heroSection.heroIndex
        loadingRecs: heroSection.loadingRecs
        loadError: heroSection.loadError
        isCurrentFavorited: heroSection.isCurrentFavorited
        onHeroIndexSelected: function(idx) { heroSection.heroIndexSelected(idx) }
        onCardActivated: function(item) { heroSection.cardActivated(item) }
        onSearchHeroRequested: function(item) { heroSection.searchHeroRequested(item) }
        onCompareSourcesRequested: function(item) { heroSection.compareSourcesRequested(item) }
        onToggleFavoriteRequested: function(item) { heroSection.toggleFavoriteRequested(item) }
        onOpenTmdbSettingsRequested: heroSection.openTmdbSettingsRequested()
        onSwitchSourceRequested: heroSection.switchSourceRequested()
        onReloadRequested: heroSection.reloadRequested()
    }
}
