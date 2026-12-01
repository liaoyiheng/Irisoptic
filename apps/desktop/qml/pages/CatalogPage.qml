import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: catalogPage

    signal siteSelected(string siteKey, string siteName)
    signal searchTitle(string title)
    signal openDetail(var item)
    signal playItem(var item)
    signal openSourceModal()
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property string activeSiteKey: ""
    property string catalogSourceKey: "douban"
    property string pendingHomeSourceKey: ""
    property string pendingListSourceKey: ""
    property bool loadingCatalog: false
    property string catalogError: ""
    property var liveCategories: []
    property var siteFiltersMap: ({})
    property string selectedLiveCatId: ""
    property var selectedFilters: ({})
    property int currentPage: 1
    property var liveItems: []
    property var siteHomeCache: ({})
    property var nonCatalogSites: ({})

    readonly property var tonePalette: ["#141418", "#16171C", "#181517", "#141819", "#17161B", "#15171A"]

    readonly property var enabledSites: {
        var all = CoreBridge.activeSites || []
        var hidden = nonCatalogSites || ({})
        var out = []
        for (var i = 0; i < all.length; ++i) {
            var s = all[i]
            if (!Boolean(s.enabled)) continue
            var k = String(s.key || "")
            if (hidden[k]) continue
            // Hide pure search-only sites (changeable === false && searchable === true) from catalog bar
            if (s.changeable === false && Boolean(s.searchable)) continue
            out.push(s)
        }
        return out.length > 0 ? out : all
    }

    readonly property bool isDoubanSource: catalogSourceKey === "douban"

    readonly property var currentSiteObj: {
        if (isDoubanSource) {
            return { key: "douban", name: "豆瓣片库", filterable: true }
        }
        var all = CoreBridge.activeSites || []
        for (var i = 0; i < all.length; ++i) {
            if (String(all[i].key || "") === catalogSourceKey) return all[i]
        }
        return null
    }

    readonly property string currentSiteDisplayName: isDoubanSource
        ? "豆瓣片库"
        : (currentSiteObj
            ? String(currentSiteObj.name || currentSiteObj.key || catalogSourceKey)
            : (catalogSourceKey.length > 0 ? catalogSourceKey : "未选择站点"))

    readonly property bool currentSiteFilterable: isDoubanSource
        ? true
        : (currentSiteObj ? Boolean(currentSiteObj.filterable) : false)

    readonly property var currentCategoryFilters: {
        if (!selectedLiveCatId || selectedLiveCatId.length === 0) return []
        var groups = siteFiltersMap[selectedLiveCatId]
        if (!groups || !groups.length) return []
        return groups
    }

    readonly property bool isUnsupportedNativeError: {
        var err = String(catalogError || "")
        if (err.length === 0) return false
        return err.indexOf("UNSUPPORTED_NATIVE_LIB") !== -1
            || err.indexOf("ftyguard") !== -1
            || err.indexOf(".so") !== -1
            || err.indexOf("ARM") !== -1
            || err.indexOf("Android") !== -1
            || err.indexOf("JAR") !== -1
    }

    readonly property var fallbackUsableSite: {
        var all = enabledSites || []
        for (var i = 0; i < all.length; ++i) {
            var s = all[i]
            var k = String(s.key || "")
            if (k === catalogSourceKey) continue
            var hasReason = s.support_reason && String(s.support_reason).length > 0
            if (!hasReason) return s
        }
        return null
    }

    function selectCatalogSource(key, name) {
        var targetKey = String(key || "douban")
        if (targetKey === catalogSourceKey) return
        catalogSourceKey = targetKey
        if (targetKey !== "douban") {
            catalogPage.siteSelected(targetKey, name || targetKey)
        }
    }

    function handleCardActivated(item) {
        if (!item) return
        if (item.isDouban || catalogPage.isDoubanSource) {
            catalogPage.searchTitle(item.title || "")
        } else {
            catalogPage.openDetail(item)
        }
    }

    function mapCards(cards) {
        var out = []
        if (!cards) return out
        var isDb = catalogPage.isDoubanSource
        for (var i = 0; i < cards.length; ++i) {
            var c = cards[i]
            var mk = c.media_key || {}
            var sKey = String(mk.site_key || catalogSourceKey)
            var iId = String(mk.item_id || "")
            var rem = c.remarks ? String(c.remarks) : ""
            var yr = c.year ? String(c.year) : ""
            out.push({
                id: iId,
                itemId: iId,
                siteKey: sKey,
                configId: String(mk.config_id || "desktop-active-config"),
                title: String(c.title || "未命名影片"),
                subtitle: (yr.length > 0 ? (yr + " · ") : "") + (rem.length > 0 ? rem : (isDb ? "豆瓣精选" : sKey)),
                year: yr,
                site: isDb ? "豆瓣片库" : sKey,
                badge: rem.length > 0 ? rem : (isDb ? "豆瓣" : "VOD"),
                posterUrl: c.poster_url ? String(c.poster_url) : "",
                posterTone: tonePalette[i % tonePalette.length],
                isDouban: isDb,
                url: ""
            })
        }
        return out
    }

    function loadCategoryPage(catId, pageNum) {
        if (!catalogSourceKey || catalogSourceKey.length === 0 || !catId || catId.length === 0) return
        selectedLiveCatId = catId
        currentPage = Math.max(1, pageNum || 1)
        loadingCatalog = true
        catalogError = ""
        pendingListSourceKey = catalogSourceKey
        CoreBridge.loadSiteListAsync(catalogSourceKey, catId, JSON.stringify(selectedFilters || {}), currentPage)
    }

    function selectCategory(catId) {
        selectedFilters = ({})
        loadCategoryPage(catId, 1)
    }

    function selectFilterOption(groupKey, optValue) {
        var next = {}
        var keys = Object.keys(selectedFilters || {})
        for (var i = 0; i < keys.length; ++i) next[keys[i]] = selectedFilters[keys[i]]
        var val = String(optValue || "")
        if (val.length === 0) delete next[groupKey]
        else next[groupKey] = val
        selectedFilters = next
        loadCategoryPage(selectedLiveCatId, 1)
    }

    function isFilterSelected(groupKey, optValue) {
        var cur = selectedFilters && selectedFilters[groupKey] !== undefined ? String(selectedFilters[groupKey]) : ""
        return cur === String(optValue || "")
    }

    function applySiteHomeData(data) {
        catalogError = ""
        var cats = (data && data.categories) ? data.categories : []
        var recs = (data && data.recommendations) ? data.recommendations : []
        liveCategories = cats
        siteFiltersMap = (data && data.filters) ? data.filters : ({})

        if (!isDoubanSource && cats.length === 0) {
            if (catalogSourceKey.length > 0) {
                // Mark as non-catalog (no category tabs) so it is hidden from Catalog bar
                var nextHidden = Object.assign({}, nonCatalogSites || ({}))
                nextHidden[catalogSourceKey] = true
                nonCatalogSites = nextHidden
            }
            if (recs.length > 0) {
                liveItems = mapCards(recs)
            }
            loadingCatalog = false
            return
        }

        if (recs.length > 0) {
            liveItems = mapCards(recs)
        }
        if (cats.length > 0) {
            var rawId = cats[0].id
            var firstId = (rawId !== undefined && rawId !== null) ? String(rawId) : ""
            if (firstId.length > 0) {
                selectedLiveCatId = firstId
                selectedFilters = ({})
                // If home already gave recommendations, display them immediately AND still load first category if empty
                if (recs.length === 0) {
                    loadCategoryPage(firstId, 1)
                    return
                }
            }
        }
        loadingCatalog = false
    }

    function refreshLiveCatalog() {
        liveCategories = []
        siteFiltersMap = ({})
        selectedLiveCatId = ""
        selectedFilters = ({})
        currentPage = 1
        liveItems = []
        catalogError = ""
        pendingHomeSourceKey = ""
        pendingListSourceKey = ""

        if (!catalogSourceKey || catalogSourceKey.length === 0) {
            loadingCatalog = false
            return
        }
        if (siteHomeCache && siteHomeCache[catalogSourceKey]) {
            applySiteHomeData(siteHomeCache[catalogSourceKey])
            return
        }
        loadingCatalog = true
        pendingHomeSourceKey = catalogSourceKey
        CoreBridge.loadSiteHomeAsync(catalogSourceKey)
    }

    onCatalogSourceKeyChanged: refreshLiveCatalog()
    onVisibleChanged: {
        if (!visible) ambientHoverChanged("")
    }
    Component.onCompleted: {
        refreshLiveCatalog()
    }

    Connections {
        target: CoreBridge
        function onSiteHomeLoaded(ok, data, error) {
            if (!catalogPage.pendingHomeSourceKey || catalogPage.pendingHomeSourceKey !== catalogPage.catalogSourceKey) return
            var loadedKey = catalogPage.pendingHomeSourceKey
            catalogPage.pendingHomeSourceKey = ""
            if (!ok) {
                catalogPage.loadingCatalog = false
                catalogPage.catalogError = error && error.length > 0 ? error : "获取站点分类失败"
                catalogPage.liveCategories = []
                catalogPage.siteFiltersMap = ({})
                catalogPage.liveItems = []
                return
            }
            var nextCache = Object.assign({}, catalogPage.siteHomeCache || ({}))
            nextCache[loadedKey] = data
            catalogPage.siteHomeCache = nextCache
            catalogPage.applySiteHomeData(data)
        }
        function onSiteListLoaded(ok, data, error) {
            if (catalogPage.pendingListSourceKey.length > 0 && catalogPage.pendingListSourceKey !== catalogPage.catalogSourceKey) return
            catalogPage.pendingListSourceKey = ""
            catalogPage.loadingCatalog = false
            if (!ok) {
                catalogPage.catalogError = error && error.length > 0 ? error : "加载分类列表失败"
                return
            }
            catalogPage.catalogError = ""
            catalogPage.liveItems = catalogPage.mapCards((data && data.items) ? data.items : [])
        }
    }

    GridView {
        id: catalogGrid
        anchors.fill: parent
        leftMargin: 32
        rightMargin: 14
        topMargin: 64
        bottomMargin: 40
        clip: true
        cacheBuffer: 900
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

        readonly property real gap: 18
        cellWidth: Math.max(158, Math.floor((width - 64 + gap) / 5))
        cellHeight: Math.round((cellWidth - gap) * 1.5) + 68
        model: catalogPage.liveItems

        header: Item {
            width: Math.max(200, catalogGrid.width - 64)
            height: pageCol.implicitHeight + 20

            ColumnLayout {
                id: pageCol
                anchors { left: parent.left; right: parent.right; top: parent.top }
                spacing: 20

                // Cinema Atelier Page Header
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 14

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 4
                        Text { text: "站源片库"; color: Theme.tx; font.pixelSize: 30; font.weight: Font.DemiBold }
                        Text {
                            text: catalogPage.isDoubanSource
                                ? "豆瓣片库 · 点击任意海报发起全站跨源检索"
                                : (catalogPage.catalogSourceKey.length > 0
                                    ? (catalogPage.currentSiteDisplayName + " · 点击任意海报滑出右侧影片档案")
                                    : "尚未导入配置仓，导入后即可按子站浏览片库")
                            color: Theme.tx2; font.pixelSize: 13
                        }
                    }

                    // Pagination controls
                    RowLayout {
                        visible: catalogPage.catalogSourceKey.length > 0 && !catalogPage.isUnsupportedNativeError
                        spacing: 8

                        Text {
                            text: catalogPage.loadingCatalog ? "加载中..." : ("本页 " + catalogPage.liveItems.length + " 部")
                            color: Theme.tx3; font.pixelSize: 12
                        }

                        Button {
                            visible: catalogPage.selectedLiveCatId.length > 0 && catalogPage.currentPage > 1
                            enabled: !catalogPage.loadingCatalog
                            text: "◂ 上一页"
                            onClicked: catalogPage.loadCategoryPage(catalogPage.selectedLiveCatId, catalogPage.currentPage - 1)
                            contentItem: Text { text: parent.text; color: Theme.tx2; font.pixelSize: 12 }
                            background: Rectangle { implicitHeight: 32; implicitWidth: parent.contentItem.implicitWidth + 18; radius: 9; color: Theme.bgElev; border.width: 1; border.color: Theme.line }
                        }

                        Button {
                            visible: catalogPage.selectedLiveCatId.length > 0
                            enabled: !catalogPage.loadingCatalog
                            text: "第 " + catalogPage.currentPage + " 页 · 下一页 ▸"
                            onClicked: catalogPage.loadCategoryPage(catalogPage.selectedLiveCatId, catalogPage.currentPage + 1)
                            contentItem: Text { text: parent.text; color: Theme.tx; font.pixelSize: 12 }
                            background: Rectangle { implicitHeight: 32; implicitWidth: parent.contentItem.implicitWidth + 20; radius: 9; color: Theme.bgElev; border.width: 1; border.color: Theme.line2 }
                        }
                    }
                }

                // Sub-Site Horizontal Capsule Strip (pinned Douban Catalog first)
                Flickable {
                    Layout.fillWidth: true
                    Layout.preferredHeight: 38
                    contentWidth: siteRow.implicitWidth + 8
                    contentHeight: 38
                    clip: true
                    flickableDirection: Flickable.HorizontalFlick

                    Row {
                        id: siteRow
                        anchors.verticalCenter: parent.verticalCenter
                        spacing: 8

                        // Pinned Douban Catalog Capsule
                        Button {
                            readonly property bool active: catalogPage.isDoubanSource
                            onClicked: catalogPage.selectCatalogSource("douban", "豆瓣片库")
                            contentItem: RowLayout {
                                spacing: 6
                                Rectangle { width: 6; height: 6; radius: 3; color: active ? Theme.priTx : Theme.accent }
                                Text {
                                    text: "豆瓣片库"
                                    color: active ? Theme.priTx : Theme.tx2
                                    font.pixelSize: 13
                                    font.weight: active ? Font.DemiBold : Font.Medium
                                }
                            }
                            background: Rectangle {
                                implicitHeight: 34
                                implicitWidth: Math.max(76, parent.contentItem.implicitWidth + 22)
                                radius: 10
                                color: active ? Theme.priBg : (parent.hovered ? Theme.bgElev2 : Theme.bgElev)
                                border.width: active ? 0 : 1
                                border.color: Theme.line
                            }
                        }

                        Repeater {
                            model: catalogPage.enabledSites
                            delegate: Button {
                                required property var modelData
                                readonly property string sKey: String(modelData.key || "")
                                readonly property string sName: String(modelData.name || sKey)
                                readonly property bool hasWarn: modelData.support_reason && String(modelData.support_reason).length > 0
                                readonly property bool active: catalogPage.catalogSourceKey === sKey
                                onClicked: catalogPage.selectCatalogSource(sKey, sName)
                                contentItem: RowLayout {
                                    spacing: 6
                                    Rectangle { width: 6; height: 6; radius: 3; color: hasWarn ? Theme.warn : Theme.ok }
                                    Text {
                                        text: sName
                                        color: active ? Theme.priTx : Theme.tx2
                                        font.pixelSize: 13
                                        font.weight: active ? Font.DemiBold : Font.Medium
                                    }
                                }
                                background: Rectangle {
                                    implicitHeight: 34
                                    implicitWidth: Math.max(64, parent.contentItem.implicitWidth + 22)
                                    radius: 10
                                    color: active ? Theme.priBg : (parent.hovered ? Theme.bgElev2 : Theme.bgElev)
                                    border.width: active ? 0 : 1
                                    border.color: Theme.line
                                }
                            }
                        }
                    }
                }

                // Dynamic Categories Strip
                Flickable {
                    visible: catalogPage.liveCategories.length > 0
                    Layout.fillWidth: true
                    Layout.preferredHeight: 36
                    contentWidth: catRow.implicitWidth + 8
                    contentHeight: 36
                    clip: true
                    flickableDirection: Flickable.HorizontalFlick

                    Row {
                        id: catRow
                        anchors.verticalCenter: parent.verticalCenter
                        spacing: 6

                        Repeater {
                            model: catalogPage.liveCategories
                            delegate: Button {
                                required property var modelData
                                readonly property string catId: String(modelData.id || "")
                                readonly property string catLabel: String(modelData.name || catId)
                                readonly property bool active: catalogPage.selectedLiveCatId === catId
                                text: catLabel
                                onClicked: catalogPage.selectCategory(catId)
                                contentItem: Text {
                                    text: parent.text
                                    color: active ? Theme.accent : Theme.tx2
                                    font.pixelSize: 13
                                    font.weight: active ? Font.DemiBold : Font.Normal
                                    horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                                }
                                background: Rectangle {
                                    implicitHeight: 32; implicitWidth: Math.max(54, parent.contentItem.implicitWidth + 22); radius: 9
                                    color: active ? Theme.accentSoft : (parent.hovered ? Theme.fill : "transparent")
                                    border.width: active ? 1 : 0; border.color: Theme.accentLine
                                }
                            }
                        }
                    }
                }

                // Strict Conditional Dynamic Filter Panel (ONLY when filterable === true && filters[catId] non-empty)
                Rectangle {
                    visible: catalogPage.currentSiteFilterable && catalogPage.currentCategoryFilters.length > 0
                    Layout.fillWidth: true
                    implicitHeight: filterCol.implicitHeight + 28
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line

                    ColumnLayout {
                        id: filterCol
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 16 }
                        spacing: 10

                        Repeater {
                            model: catalogPage.currentCategoryFilters
                            delegate: RowLayout {
                                required property var modelData
                                readonly property string gKey: String(modelData.key || "")
                                readonly property string gName: String(modelData.name || gKey)
                                readonly property var gOptions: modelData.options || []
                                Layout.fillWidth: true; spacing: 10

                                Text { text: gName; color: Theme.tx3; font.pixelSize: 12; Layout.preferredWidth: 48; elide: Text.ElideRight }

                                Flow {
                                    Layout.fillWidth: true; spacing: 6
                                    Repeater {
                                        model: gOptions
                                        delegate: Button {
                                            required property var modelData
                                            readonly property string optLabel: String(modelData.label || modelData.value || "")
                                            readonly property string optVal: String(modelData.value || "")
                                            readonly property bool active: catalogPage.isFilterSelected(gKey, optVal)
                                            text: optLabel
                                            onClicked: catalogPage.selectFilterOption(gKey, optVal)
                                            contentItem: Text {
                                                text: parent.text; color: active ? Theme.accent : Theme.tx2
                                                font.pixelSize: 12; font.weight: active ? Font.DemiBold : Font.Normal
                                            }
                                            background: Rectangle {
                                                implicitHeight: 26; implicitWidth: parent.contentItem.implicitWidth + 16; radius: 7
                                                color: active ? Theme.accentSoft : (parent.hovered ? Theme.fill : "transparent")
                                                border.width: active ? 1 : 0; border.color: Theme.accentLine
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Friendly UNSUPPORTED_NATIVE_LIB / Android ARM Card
                Rectangle {
                    visible: catalogPage.isUnsupportedNativeError
                    Layout.fillWidth: true
                    implicitHeight: nativeErrCol.implicitHeight + 44
                    radius: 16
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line2

                    ColumnLayout {
                        id: nativeErrCol
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 24 }
                        spacing: 12

                        RowLayout {
                            spacing: 10
                            Rectangle {
                                width: 36; height: 36; radius: 10; color: Theme.bgElev2; border.color: Theme.line2
                                IrisIcon { anchors.centerIn: parent; name: "shield"; size: 18; color: Theme.warn }
                            }
                            ColumnLayout {
                                Layout.fillWidth: true; spacing: 2
                                Text { text: "当前站点使用 Android ARM 原生加密壳，无法在 Windows 桌面端运行"; color: Theme.tx; font.pixelSize: 16; font.weight: Font.DemiBold; wrapMode: Text.WordWrap }
                                Text { text: "站点「" + catalogPage.currentSiteDisplayName + "」依赖 ARM 原生库（如 ftyguard_*.so）或 Android 专属 JAR 运行时"; color: Theme.tx3; font.pixelSize: 12 }
                            }
                        }

                        Text {
                            Layout.fillWidth: true
                            text: "该站点爬虫包使用 Android ARM 原生加密壳（ftyguard_*.so），Windows 桌面端无法直接运行，请切换同配置内的 JS / HTTP 站点或在 Android 端使用。"
                            color: Theme.tx2; font.pixelSize: 13; lineHeight: 1.55; wrapMode: Text.WordWrap
                        }

                        RowLayout {
                            spacing: 10
                            Layout.topMargin: 4

                            Button {
                                visible: catalogPage.fallbackUsableSite !== null
                                onClicked: {
                                    var fb = catalogPage.fallbackUsableSite
                                    if (fb) catalogPage.selectCatalogSource(String(fb.key || ""), String(fb.name || fb.key || ""))
                                }
                                contentItem: RowLayout {
                                    spacing: 6
                                    IrisIcon { name: "arrowR"; size: 14; color: Theme.priTx }
                                    Text {
                                        text: catalogPage.fallbackUsableSite
                                            ? ("一键切换至可用站点「" + String(catalogPage.fallbackUsableSite.name || catalogPage.fallbackUsableSite.key) + "」")
                                            : "切换可用站点"
                                        color: Theme.priTx; font.pixelSize: 13; font.weight: Font.DemiBold
                                    }
                                }
                                background: Rectangle {
                                    implicitHeight: 36; implicitWidth: parent.contentItem.implicitWidth + 28; radius: 10; color: Theme.priBg
                                }
                            }

                            Button {
                                text: "打开配置仓管理"
                                onClicked: catalogPage.openSourceModal()
                                contentItem: Text { text: parent.text; color: Theme.tx; font.pixelSize: 12; font.weight: Font.Medium; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                                background: Rectangle { implicitWidth: 118; implicitHeight: 36; radius: 10; color: parent.hovered ? Theme.fill2 : Theme.bgElev2; border.color: Theme.line2 }
                            }
                        }
                    }
                }

                // Generic Error Banner (non-native error)
                Rectangle {
                    visible: catalogPage.catalogError.length > 0 && !catalogPage.isUnsupportedNativeError
                    Layout.fillWidth: true; implicitHeight: 52; radius: 12; color: Theme.bgElev; border.width: 1; border.color: Theme.line2
                    RowLayout {
                        anchors { fill: parent; leftMargin: 16; rightMargin: 16 }
                        spacing: 12
                        Text { Layout.fillWidth: true; text: "加载失败：" + catalogPage.catalogError; color: Theme.warn; font.pixelSize: 12; elide: Text.ElideRight }
                        Button {
                            text: "重试"
                            onClicked: catalogPage.selectedLiveCatId.length > 0
                                ? catalogPage.loadCategoryPage(catalogPage.selectedLiveCatId, catalogPage.currentPage)
                                : catalogPage.refreshLiveCatalog()
                            contentItem: Text { text: parent.text; color: Theme.accent; font.pixelSize: 12 }
                            background: Rectangle { implicitWidth: 56; implicitHeight: 28; radius: 8; color: Theme.accentSoft; border.color: Theme.accentLine }
                        }
                    }
                }

                // Empty / Loading State
                Rectangle {
                    visible: catalogPage.liveItems.length === 0 && !catalogPage.isUnsupportedNativeError
                    Layout.fillWidth: true; implicitHeight: 200; radius: 16; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                    ColumnLayout {
                        anchors.centerIn: parent; spacing: 12
                        IrisIcon { Layout.alignment: Qt.AlignHCenter; name: catalogPage.catalogSourceKey.length === 0 ? "layers" : "grid"; size: 28; color: Theme.tx3 }
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: catalogPage.catalogSourceKey.length === 0
                                ? "尚未导入配置仓，导入后即可按子站浏览片库"
                                : (catalogPage.loadingCatalog ? "正在加载分类片库..." : "当前分类下暂无影片")
                            color: Theme.tx2; font.pixelSize: 14
                        }
                        Button {
                            visible: catalogPage.catalogSourceKey.length === 0
                            Layout.alignment: Qt.AlignHCenter; text: "导入配置源"
                            onClicked: catalogPage.openSourceModal()
                            contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                            background: Rectangle { implicitWidth: 108; implicitHeight: 34; radius: 10; color: Theme.priBg }
                        }
                    }
                }
            }
        }

        delegate: Item {
            required property var modelData
            width: catalogGrid.cellWidth
            height: catalogGrid.cellHeight

            Item {
                width: catalogGrid.cellWidth - catalogGrid.gap
                height: cArt.height + 46

                HoverHandler {
                    id: cHover
                    onHoveredChanged: {
                        if (hovered && modelData.posterUrl && modelData.posterUrl.length > 0) {
                            catalogPage.ambientHoverChanged(modelData.posterUrl)
                        } else if (!hovered) {
                            catalogPage.ambientHoverChanged("")
                        }
                    }
                }
                transform: Translate {
                    y: cHover.hovered ? -4 : 0
                    Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                }

                Rectangle {
                    id: cArt
                    width: parent.width; height: Math.round(width * 1.5); radius: 12
                    color: modelData.posterTone; border.width: 1; border.color: cHover.hovered ? Theme.line2 : Theme.line; clip: true

                    Image {
                        id: posterImg
                        anchors.fill: parent
                        visible: modelData.posterUrl.length > 0
                        source: CoreBridge.posterImageUrl(modelData.posterUrl)
                        sourceSize.width: 360; sourceSize.height: 540
                        fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; smooth: true; mipmap: true
                        scale: cHover.hovered ? 1.04 : 1.0
                        Behavior on scale { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
                    }
                    Text {
                        visible: posterImg.status !== Image.Ready
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 12 }
                        text: modelData.title; color: Theme.tx; opacity: 0.18; font.pixelSize: 18; font.weight: Font.DemiBold; wrapMode: Text.WordWrap; maximumLineCount: 2
                    }
                    Rectangle {
                        anchors { top: parent.top; right: parent.right; margins: 8 }
                        implicitWidth: cBadge.implicitWidth + 10; implicitHeight: 20; radius: 5; color: Theme.bgOverlay; border.color: Theme.line2
                        Text { id: cBadge; anchors.centerIn: parent; text: modelData.badge; color: Theme.tx; font.pixelSize: 10 }
                    }
                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.PointingHandCursor
                        acceptedButtons: Qt.LeftButton | Qt.RightButton
                        onClicked: function(mouse) {
                            if (mouse.button === Qt.RightButton) {
                                var pt = mapToItem(null, mouse.x, mouse.y)
                                catalogPage.contextMenuRequested(modelData, pt.x, pt.y)
                            } else {
                                catalogPage.handleCardActivated(modelData)
                            }
                        }
                    }

                    // Hover bottom action bar
                    RowLayout {
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 8 }
                        spacing: 6
                        opacity: cHover.hovered ? 1.0 : 0.0
                        visible: opacity > 0.01
                        Behavior on opacity { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                        transform: Translate {
                            y: cHover.hovered ? 0 : 6
                            Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                        }

                        Button {
                            Layout.fillWidth: true
                            onClicked: catalogPage.handleCardActivated(modelData)
                            scale: down ? 0.965 : 1.0
                            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                            contentItem: RowLayout {
                                spacing: 4
                                Item { Layout.fillWidth: true }
                                IrisIcon { name: modelData.isDouban ? "search" : "play"; size: 11; color: Theme.priTx }
                                Text { text: modelData.isDouban ? "检索" : "放映"; color: Theme.priTx; font.pixelSize: 11; font.weight: Font.DemiBold }
                                Item { Layout.fillWidth: true }
                            }
                            background: Rectangle { implicitHeight: 30; radius: 8; color: Theme.priBg }
                        }
                        Button {
                            visible: !modelData.isDouban
                            onClicked: catalogPage.openDetail(modelData)
                            scale: down ? 0.965 : 1.0
                            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                            contentItem: IrisIcon { anchors.centerIn: parent; name: "info"; size: 12; color: Theme.tx }
                            background: Rectangle { implicitWidth: 30; implicitHeight: 30; radius: 8; color: Theme.bgOverlay; border.color: Theme.line2 }
                        }
                    }
                }

                Column {
                    anchors { top: cArt.bottom; topMargin: 8 }
                    width: parent.width; spacing: 2
                    Text { width: parent.width; text: modelData.title; color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                    Text { width: parent.width; text: modelData.subtitle; color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
                }
            }
        }
    }
}
