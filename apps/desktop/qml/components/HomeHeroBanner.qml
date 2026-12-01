import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Rectangle {
    id: heroBanner

    property string recommendMode: "douban"
    property string activeSiteKey: ""
    property var heroSlides: []
    property var currentHero: null
    property int heroIndex: 0
    property bool loadingRecs: false
    property string loadError: ""

    property bool heroUseSlotA: true
    property string heroSourceA: ""
    property string heroSourceB: ""

    readonly property alias hovered: heroHoverHandler.hovered

    signal heroIndexSelected(int index)
    signal cardActivated(var item)
    signal openDetailRequested(var item)
    signal openCatalogRequested()
    signal reloadRequested()

    function syncHeroBackdrop() {
        var nextUrl = (currentHero && currentHero.posterUrl) ? CoreBridge.posterImageUrl(String(currentHero.posterUrl)) : ""
        if (nextUrl.length === 0) {
            heroSourceA = ""
            heroSourceB = ""
            return
        }
        var activeUrl = heroUseSlotA ? heroSourceA : heroSourceB
        if (nextUrl === activeUrl) return
        if (heroUseSlotA) {
            heroSourceB = nextUrl
            heroUseSlotA = false
        } else {
            heroSourceA = nextUrl
            heroUseSlotA = true
        }
    }

    onCurrentHeroChanged: syncHeroBackdrop()
    Component.onCompleted: syncHeroBackdrop()

    visible: heroBanner.recommendMode !== "off"
    Layout.fillWidth: true
    Layout.preferredHeight: heroBanner.currentHero ? 360 : 210
    color: "transparent"
    clip: true

    // Dual-buffer crossfade hero backdrops (480ms OutCubic)
    Image {
        anchors.fill: parent
        source: heroBanner.heroSourceA
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        cache: true
        smooth: true
        mipmap: true
        opacity: (heroBanner.heroUseSlotA && heroBanner.heroSourceA.length > 0 && status === Image.Ready) ? 0.52 : 0.0
        Behavior on opacity { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
    }
    Image {
        anchors.fill: parent
        source: heroBanner.heroSourceB
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        cache: true
        smooth: true
        mipmap: true
        opacity: (!heroBanner.heroUseSlotA && heroBanner.heroSourceB.length > 0 && status === Image.Ready) ? 0.52 : 0.0
        Behavior on opacity { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
    }

    // Horizontal & vertical atmospheric dissolves to Theme.bg
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            orientation: Gradient.Horizontal
            GradientStop { position: 0.0; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.94) }
            GradientStop { position: 0.45; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.54) }
            GradientStop { position: 0.88; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.06) }
        }
    }
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.16) }
            GradientStop { position: 0.48; color: "transparent" }
            GradientStop { position: 0.80; color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.86) }
            GradientStop { position: 1.0; color: Theme.bg }
        }
    }

    HoverHandler { id: heroHoverHandler }

    // Hero Left Metadata & CTA (.dk-hero-left)
    ColumnLayout {
        visible: heroBanner.currentHero !== null
        anchors { left: parent.left; bottom: parent.bottom; leftMargin: 32; bottomMargin: 28 }
        width: Math.min(540, parent.width - 340)
        spacing: 10

        RowLayout {
            spacing: 8
            Rectangle {
                implicitWidth: hBadge.implicitWidth + 14; implicitHeight: 22; radius: 5
                color: Theme.bgElev2; border.width: 1; border.color: Theme.line2
                Text { id: hBadge; anchors.centerIn: parent; text: heroBanner.currentHero ? heroBanner.currentHero.badge : ""; color: Theme.tx; font.pixelSize: 11; font.weight: Font.DemiBold }
            }
            Text {
                text: heroBanner.currentHero ? heroBanner.currentHero.subtitle : ""
                color: Theme.tx2; font.pixelSize: 13; elide: Text.ElideRight; Layout.fillWidth: true
            }
        }

        Text {
            Layout.fillWidth: true
            text: heroBanner.currentHero ? heroBanner.currentHero.title : ""
            color: Theme.tx; font.pixelSize: 40; font.weight: Font.DemiBold; elide: Text.ElideRight
        }

        Text {
            Layout.fillWidth: true
            text: heroBanner.recommendMode === "douban"
                ? "来自豆瓣实时片单。点击立即检索将在已启用的片源站点中并发查找播放线路。"
                : ("来自当前站点「" + heroBanner.activeSiteKey + "」实时推荐，点击立即放映或打开右侧影片档案。")
            color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.5; wrapMode: Text.WordWrap; maximumLineCount: 2
        }

        RowLayout {
            spacing: 10; Layout.topMargin: 6
            Button {
                onClicked: heroBanner.cardActivated(heroBanner.currentHero)
                scale: down ? 0.965 : 1.0
                Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                contentItem: RowLayout {
                    spacing: 7
                    IrisIcon { name: heroBanner.recommendMode === "douban" ? "search" : "play"; size: 14; color: Theme.priTx }
                    Text {
                        text: heroBanner.recommendMode === "douban" ? "立即检索" : "立即放映"
                        color: Theme.priTx; font.pixelSize: 13; font.weight: Font.DemiBold
                    }
                }
                background: Rectangle {
                    implicitWidth: parent.contentItem.implicitWidth + 32; implicitHeight: 40
                    radius: 11; color: Theme.priBg; opacity: parent.down ? 0.86 : (parent.hovered ? 0.92 : 1.0)
                }
            }

            Button {
                onClicked: {
                    if (heroBanner.recommendMode === "site" && heroBanner.currentHero) {
                        heroBanner.openDetailRequested(heroBanner.currentHero)
                    } else {
                        heroBanner.openCatalogRequested()
                    }
                }
                scale: down ? 0.965 : 1.0
                Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                contentItem: RowLayout {
                    spacing: 6
                    IrisIcon { name: heroBanner.recommendMode === "site" ? "info" : "grid"; size: 14; color: Theme.tx }
                    Text { text: heroBanner.recommendMode === "site" ? "影片档案" : "站源片库"; color: Theme.tx; font.pixelSize: 13; font.weight: Font.Medium }
                }
                background: Rectangle {
                    implicitWidth: 110; implicitHeight: 40; radius: 11
                    color: parent.hovered ? Theme.bgElev2 : Theme.bgElev; border.width: 1; border.color: Theme.line2
                }
            }

            Button {
                visible: heroBanner.recommendMode === "site" && heroBanner.currentHero !== null && heroBanner.currentHero.itemId.length > 0
                scale: down ? 0.965 : 1.0
                Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                onClicked: {
                    if (!heroBanner.currentHero) return
                    CoreBridge.toggleFavorite({
                        configId: heroBanner.currentHero.configId,
                        siteKey: heroBanner.currentHero.siteKey,
                        itemId: heroBanner.currentHero.itemId,
                        title: heroBanner.currentHero.title,
                        posterUrl: heroBanner.currentHero.posterUrl,
                        remarks: heroBanner.currentHero.badge
                    })
                }
                contentItem: IrisIcon { anchors.centerIn: parent; name: "plus"; size: 15; color: Theme.tx }
                background: Rectangle {
                    implicitWidth: 40; implicitHeight: 40; radius: 11
                    color: parent.hovered ? Theme.bgElev2 : Theme.bgElev; border.width: 1; border.color: Theme.line2
                }
                ToolTip.visible: hovered
                ToolTip.text: "加入 / 移出我的片单"
            }
        }
    }

    // Hero Empty / Loading State
    ColumnLayout {
        visible: heroBanner.currentHero === null
        anchors { left: parent.left; bottom: parent.bottom; leftMargin: 32; bottomMargin: 28 }
        width: Math.min(580, parent.width - 64)
        spacing: 10

        Text {
            text: heroBanner.loadingRecs
                ? (heroBanner.recommendMode === "douban" ? "正在加载豆瓣放映室片单..." : "正在加载站点推荐...")
                : (heroBanner.loadError.length > 0 ? "推荐加载失败" : "Irisoptic 放映室")
            color: Theme.tx; font.pixelSize: 28; font.weight: Font.DemiBold
        }
        Text {
            Layout.fillWidth: true
            text: heroBanner.loadError.length > 0
                ? heroBanner.loadError
                : (heroBanner.recommendMode === "site" && heroBanner.activeSiteKey.length === 0
                    ? "当前为站点推荐模式，请在右侧引擎面板导入配置仓，或在设置中切回豆瓣默认。"
                    : "纯黑哑光桌面影院，实时接入豆瓣片单与 TVBoxOSC 引擎。")
            color: heroBanner.loadError.length > 0 ? Theme.warn : Theme.tx2
            font.pixelSize: 13; wrapMode: Text.WordWrap
        }
        RowLayout {
            spacing: 10
            Button {
                visible: heroBanner.loadError.length > 0
                text: "重新加载"
                onClicked: heroBanner.reloadRequested()
                contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                background: Rectangle { implicitWidth: 92; implicitHeight: 34; radius: 10; color: Theme.priBg }
            }
        }
    }

    // Bottom-Right Scene Switcher Pills (.dk-scene-pills)
    Row {
        visible: heroBanner.heroSlides.length > 1
        anchors { right: parent.right; bottom: parent.bottom; rightMargin: 32; bottomMargin: 28 }
        spacing: 8
        Repeater {
            model: heroBanner.heroSlides
            delegate: Rectangle {
                required property var modelData
                required property int index
                readonly property bool active: index === heroBanner.heroIndex
                height: 36
                width: Math.min(132, chipRow.implicitWidth + 14)
                radius: 10
                color: chipArea.containsMouse ? Theme.bgElev2 : Theme.bgOverlay
                border.width: active ? 2 : 1
                border.color: active ? Theme.accent : Theme.line2
                scale: chipArea.pressed ? 0.965 : 1.0
                Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                Behavior on border.color { ColorAnimation { duration: Theme.durFastMs } }

                RowLayout {
                    id: chipRow
                    anchors.fill: parent
                    anchors.leftMargin: 5
                    anchors.rightMargin: 9
                    spacing: 7

                    Rectangle {
                        Layout.preferredWidth: 36; Layout.preferredHeight: 24; radius: 6; color: Theme.bgElev2; clip: true
                        Image {
                            anchors.fill: parent
                            visible: modelData.posterUrl.length > 0
                            source: CoreBridge.posterImageUrl(modelData.posterUrl)
                            fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true
                            smooth: true; mipmap: true
                        }
                    }
                    Text {
                        Layout.fillWidth: true
                        text: modelData.title
                        color: Theme.tx; font.pixelSize: 12
                        font.weight: active ? Font.DemiBold : Font.Normal
                        elide: Text.ElideRight
                    }
                }
                MouseArea {
                    id: chipArea; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                    onClicked: heroBanner.heroIndexSelected(index)
                }
            }
        }
    }
}
