pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"

Page {
    id: page
    required property var presenter
    property string scope: "drama"
    property bool detailOpen: false
    property string siteFilter: ""
    property string submitted: ""
    property var picked: ({})
    property var pendingFavorite: null
    property var catalogFavorites: ({})
    property int lineIndex: 0
    property int chunk: 0
    property bool reverse: false
    property string episodeKey: ""
    readonly property var episode: pageEpisodes.find(item => item.key === episodeKey) || null
    property bool choosingFiles: false
    readonly property var shell: Window.window
    readonly property var lines: presenter.detail.lines || []
    readonly property var selectedLine: lines[lineIndex] || ({})
    readonly property var episodes: selectedLine.episodes || []
    readonly property int chunks: Math.ceil(episodes.length / 24)
    readonly property int activeChunk: Math.max(0, Math.min(chunk, chunks - 1))
    readonly property var pageEpisodes: episodes.slice(activeChunk * 24, activeChunk * 24 + 24)
    readonly property var orderedEpisodes: reverse ? pageEpisodes.slice().reverse() : pageEpisodes
    readonly property var displayCard: presenter.detail.card || picked
    readonly property var siteEvents: presenter.siteResults
    readonly property var sites: (presenter.pack.sites || []).filter(site => site.enabled ?? site.irisMeta?.enabled ?? true)
    readonly property var rows: presenter.hits.filter(card => !siteFilter || siteKey(card) === siteFilter)
        .map(card => ({card: card, rank: card.titleTier ?? tier(card.title)})).sort((a, b) => a.rank - b.rank)
    readonly property var catalogHits: submitted ? presenter.catalogHits : []
    signal configure()
    signal closeRequested()

    function begin(title, requestedScope) {
        scope = requestedScope === "anime" ? "anime" : "drama"
        detailOpen = false; choosingFiles = false; pendingFavorite = null
        lineIndex = 0; resetEpisodes(); siteFilter = ""; submitted = ""; picked = ({})
        query.text = title || ""
        presenter.refresh()
        if (query.text.trim()) search()
        else query.forceActiveFocus()
    }
    function search() {
        const text = query.text.trim()
        if (!text) return
        suggestTimer.stop()
        detailOpen = false; choosingFiles = false; pendingFavorite = null; siteFilter = ""; submitted = text
        presenter.search(text, scope); presenter.suggest(text)
    }
    function openCard(card) {
        detailOpen = true; choosingFiles = false; pendingFavorite = null; picked = card
        lineIndex = 0; resetEpisodes(); presenter.open(card, scope)
    }
    function back() {
        if (choosingFiles) { choosingFiles = false; presenter.cancelSelection(); return true }
        if (detailOpen) { detailOpen = false; pendingFavorite = null; picked = ({}); presenter.cancelSelection(); return true }
        presenter.cancel(); return false
    }
    function resetEpisodes() { chunk = 0; reverse = false; episodeKey = "" }
    function normalize(raw) {
        return (raw || "").replace(/[！-～]/g, ch => String.fromCharCode(ch.charCodeAt(0) - 0xfee0))
            .trim().toLowerCase().replace(/\s*\(\d{4}\)$/, "").replace(/[^\p{L}\p{N}]+/gu, " ").trim()
    }
    function tier(raw) {
        const text = normalize(raw), key = normalize(submitted)
        if (!text || !key) return 4
        if (text === key) return 0
        if (text.startsWith(key)) return 1
        if (text.includes(key) || key.split(" ").every(word => text.includes(word))) return 2
        const letters = [...new Set(key.replace(/ /g, ""))]
        const hits = letters.filter(letter => text.includes(letter)).length
        return hits >= 2 && hits * 5 >= letters.length * 3 ? 3 : 4
    }
    function siteKey(card) {
        return card.media_key?.site_key || card.mediaKey?.site_key || card.mediaKey?.siteKey || card.siteKey || ""
    }
    function cardKey(card) {
        const key = card.mediaKey || card.media_key
        return key ? [siteKey(card), key.itemId || key.item_id || key.vodId || key.vod_id || JSON.stringify(key)].join(":") : ""
    }
    function eventFor(site) { return siteEvents.find(event => event.siteKey === site.key || event.siteKey === site.siteKey) || ({}) }
    function range(index) { return (index * 24 + 1) + "–" + Math.min((index + 1) * 24, episodes.length) }
    function favKey(card) {
        if (!card) return ""
        const raw = card.mediaKey || card.media_key
        const key = (raw && Object.keys(raw).length > 0) ? raw : card
        const cfg = key.config_id || key.configId || ""
        const site = key.site_key || key.siteKey || ""
        const item = key.item_id || key.itemId || ""
        return (cfg || site || item) ? [cfg, site, item].join("|") : ""
    }
    function isCardFav(card) {
        const key = favKey(card)
        return key ? Boolean(presenter.favoriteKeys && presenter.favoriteKeys[key]) : false
    }
    function favorite(card) {
        const key = cardKey(card)
        if (!key) return
        if (!detailOpen || cardKey(presenter.detail.card || ({})) !== key) { openCard(card); pendingFavorite = key; return }
        presenter.favorite(!isCardFav(card))
    }
    function catalogKey(item) { return item?.key ? [item.key.provider, item.key.kind, item.key.id].join(":") : "" }
    function isCatalogFav(item) { return catalogFavorites[catalogKey(item)] ?? !!item?.favorite }
    function toggleCatalogFav(item) {
        const key = catalogKey(item)
        if (!key) return
        const next = !isCatalogFav(item)
        const cat = item.key?.provider === "bangumi" ? page.shell?.anime : page.shell?.drama
        if (cat && cat.favorite) cat.favorite(item, next)
        catalogFavorites = Object.assign({}, catalogFavorites, {[key]: next})
    }
    function showMenu(control, card, x, y) {
        if (!shell) return
        const pos = control.mapToItem(null, x, y)
        shell.showContextMenu(pos.x, pos.y, [
            {text: qsTr("打开选集"), icon: "play", action: () => openCard(card)},
            {text: qsTr("按片名重新找源"), icon: "search", action: () => { query.text = card.title; search() }},
            {text: isCardFav(card) ? qsTr("取消收藏") : qsTr("收藏片源"), icon: "heart", action: () => favorite(card)}
        ])
    }

    background: null
    Connections {
        target: page.presenter
        function onFileSelectionRequested() { page.choosingFiles = true }
        function onChanged() {
            if (!page.pendingFavorite || page.cardKey(page.presenter.detail.card || ({})) !== page.pendingFavorite) return
            page.pendingFavorite = null; page.favorite(page.presenter.detail.card)
        }
    }
    Timer { id: suggestTimer; interval: 220; onTriggered: page.presenter.suggest(query.text) }
    component Title: Label { font.bold: true; font.pixelSize: Theme.heading; color: Theme.textPrimary; elide: Text.ElideRight }
    component Caption: Label { font.pixelSize: Theme.small; color: Theme.textMuted; elide: Text.ElideRight }
    component PosterThumb: Rectangle {
        id: thumb
        property url imageUrl: ""
        property string fallbackLabel: ""
        property int cornerRadius: 10
        radius: cornerRadius; clip: true; color: Theme.dark ? "#14161D" : "#D6D3CB"
        gradient: Gradient {
            GradientStop { position: 0.0; color: Theme.dark ? "#222532" : "#E6E3DC" }
            GradientStop { position: 1.0; color: Theme.dark ? "#121319" : "#CCC9C1" }
        }
        Image { anchors.fill: parent; source: thumb.imageUrl; fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(220, 140); visible: status === Image.Ready }
        ColumnLayout {
            anchors.centerIn: parent; width: parent.width - 12; spacing: 3; visible: thumb.imageUrl.toString() === ""
            IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "film"; size: 16; color: Theme.textMuted }
            Label { Layout.fillWidth: true; text: thumb.fallbackLabel; color: Theme.textMuted; font.pixelSize: 10; horizontalAlignment: Text.AlignHCenter; elide: Text.ElideRight }
        }
    }

    ColumnLayout {
        anchors.fill: parent; spacing: 10
        RowLayout {
            Layout.fillWidth: true; spacing: 8
            LiquidGlassButton { variant: "ghost"; compact: true; iconName: "back"; text: qsTr("返回"); onClicked: { if (!page.back()) page.closeRequested() } }
            LiquidGlassInput {
                id: query
                Layout.fillWidth: true; Layout.maximumWidth: 420; Layout.minimumWidth: 180
                pill: true; compact: true; clearable: true; iconName: "search"
                placeholderText: qsTr("输入片名、原名或关键词搜源…"); Accessible.name: placeholderText
                onTextEdited: suggestTimer.restart(); onAccepted: page.search()
            }
            LiquidGlassButton { iconName: "search"; compact: true; variant: "accent"; text: qsTr("搜源"); enabled: !!query.text.trim(); onClicked: page.search() }
            MacSegment {
                model: [qsTr("影视"), qsTr("番剧")]; currentIndex: page.scope === "anime" ? 1 : 0; compact: true
                onActivated: idx => { const next = idx === 1 ? "anime" : "drama"; if (page.scope !== next) { page.scope = next; page.search() } }
            }
            Item { Layout.fillWidth: true }
            BusyIndicator { running: page.presenter.searching; visible: running; implicitWidth: 22; implicitHeight: 22 }
            LiquidGlassButton { text: qsTr("停止"); compact: true; visible: page.presenter.searching; onClicked: page.presenter.cancel() }
            LiquidGlassButton {
                compact: true; iconName: page.presenter.pack.installed === false ? "download" : "settings"
                variant: page.presenter.pack.installed === false ? "accent" : "secondary"
                text: page.presenter.pack.installed === false ? qsTr("前往安装源包") : (page.presenter.pack.name || qsTr("管理源包"))
                onClicked: page.configure()
            }
        }
        ListView {
            Layout.fillWidth: true; Layout.preferredHeight: 30; orientation: ListView.Horizontal
            visible: page.presenter.suggestions.length > 0 && query.activeFocus; clip: true; spacing: 5; reuseItems: true; cacheBuffer: 120
            model: page.presenter.suggestions
            delegate: LiquidGlassButton { required property var modelData; compact: true; text: modelData.title; onClicked: { query.text = modelData.title; page.search() } }
        }

        // Catalog hits (.is-banner for single hit, compact strip for multiple)
        ColumnLayout {
            Layout.fillWidth: true; visible: !!page.submitted && page.presenter.catalogSearching && page.catalogHits.length === 0; spacing: 6
            Title { text: qsTr("资料库条目"); font.pixelSize: Theme.body }
            SkeletonGrid { columns: 4; count: 4; blockHeight: 96 }
        }
        ColumnLayout {
            Layout.fillWidth: true; visible: page.catalogHits.length > 0; spacing: 6
            Caption { text: qsTr("TMDB / Bangumi 资料档案 · %1 条").arg(page.catalogHits.length); font.bold: true }
            LiquidGlassPanel {
                id: singleBanner
                readonly property var item: page.catalogHits[0] || ({})
                visible: page.catalogHits.length === 1; Layout.fillWidth: true; Layout.preferredHeight: 110; tier: "slab"; radius: 18; shadow: false
                RowLayout {
                    anchors.fill: parent; anchors.margins: 12; spacing: 14
                    PosterThumb { Layout.preferredWidth: 64; Layout.preferredHeight: 88; cornerRadius: 10; imageUrl: singleBanner.item.posterUrl || "" }
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 3
                        RowLayout {
                            spacing: 6
                            Label {
                                text: singleBanner.item.key?.provider === "bangumi" ? "Bangumi" : "TMDB"; font.pixelSize: 10; font.bold: true; color: Theme.accentFg
                                leftPadding: 6; rightPadding: 6; topPadding: 2; bottomPadding: 2
                                background: Rectangle { radius: 6; color: Theme.accentTint }
                            }
                            Label { visible: singleBanner.item.rating != null; font.pixelSize: 12; font.bold: true; color: Theme.accentFg; text: singleBanner.item.rating != null ? "★ " + Number(singleBanner.item.rating).toFixed(1) : "" }
                            Caption { text: [singleBanner.item.year, singleBanner.item.originalTitle].filter(Boolean).join(" · "); Layout.fillWidth: true }
                        }
                        Title { Layout.fillWidth: true; text: singleBanner.item.title || ""; font.pixelSize: 16 }
                        Label { Layout.fillWidth: true; color: Theme.textSecondary; font.pixelSize: Theme.small; text: singleBanner.item.overview || singleBanner.item.synopsis || qsTr("点击打开演职人员与完整资料档案。"); maximumLineCount: 2; wrapMode: Text.Wrap; elide: Text.ElideRight }
                    }
                    RowLayout {
                        spacing: 7
                        LiquidGlassButton { text: qsTr("打开作品档案"); compact: true; variant: "accent"; onClicked: if (page.shell && singleBanner.item.key) page.shell.openLibraryRecord(singleBanner.item, 0) }
                        LiquidGlassButton { compact: true; variant: "orb"; selected: page.isCatalogFav(singleBanner.item); iconName: selected ? "heartFilled" : "heart"; accessibleName: selected ? qsTr("取消收藏") : qsTr("收藏作品"); onClicked: page.toggleCatalogFav(singleBanner.item) }
                    }
                }
            }
            ListView {
                Layout.fillWidth: true; Layout.preferredHeight: 98; visible: page.catalogHits.length > 1
                orientation: ListView.Horizontal; spacing: 8; clip: true; reuseItems: true; cacheBuffer: 200
                model: visible ? page.catalogHits : []; ScrollBar.horizontal: ScrollBar {}
                delegate: LiquidGlassPanel {
                    id: matchCard
                    required property var modelData
                    width: 280; height: 96; tier: "slab"; radius: 14; shadow: false
                    RowLayout {
                        anchors.fill: parent; anchors.margins: 9; spacing: 9
                        PosterThumb { Layout.preferredWidth: 52; Layout.preferredHeight: 76; cornerRadius: 8; imageUrl: matchCard.modelData.posterUrl || "" }
                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 2
                            Caption { Layout.fillWidth: true; color: Theme.accentFg; text: [matchCard.modelData.key?.provider === "bangumi" ? "Bangumi" : "TMDB", matchCard.modelData.year, matchCard.modelData.rating != null ? "★ " + Number(matchCard.modelData.rating).toFixed(1) : ""].filter(Boolean).join(" · ") }
                            Title { Layout.fillWidth: true; text: matchCard.modelData.title || ""; font.pixelSize: Theme.body }
                            RowLayout {
                                spacing: 5
                                LiquidGlassButton { text: qsTr("档案"); compact: true; onClicked: if (page.shell && matchCard.modelData.key) page.shell.openLibraryRecord(matchCard.modelData, 0) }
                                LiquidGlassButton { iconName: "search"; compact: true; accessibleName: qsTr("按片名重新找源"); onClicked: { query.text = matchCard.modelData.title; page.search() } }
                            }
                        }
                    }
                }
            }
        }

        // 3-Column Workbench (188px | 1fr | 364px)
        RowLayout {
            Layout.fillWidth: true; Layout.fillHeight: true; spacing: 14
            LiquidGlassPanel {
                Layout.preferredWidth: 188; Layout.fillHeight: true; tier: "slab"; radius: 20; shadow: false
                ColumnLayout {
                    anchors.fill: parent; anchors.margins: 10; spacing: 7
                    RowLayout {
                        Layout.fillWidth: true
                        Title { Layout.fillWidth: true; text: qsTr("站点筛选"); font.pixelSize: Theme.body }
                        Caption { text: page.presenter.searching ? qsTr("并发中") : qsTr("%1站").arg(page.sites.length) }
                    }
                    LiquidGlassButton { Layout.fillWidth: true; compact: true; alignLeft: true; selected: !page.siteFilter; text: qsTr("全部站点"); badgeText: String(page.presenter.hits.length); onClicked: page.siteFilter = "" }
                    ListView {
                        Layout.fillWidth: true; Layout.fillHeight: true; clip: true; reuseItems: true; cacheBuffer: 150; spacing: 4
                        model: page.sites.length ? page.sites : page.siteEvents; ScrollBar.vertical: ScrollBar {}
                        delegate: RowLayout {
                            id: siteRow
                            required property var modelData
                            width: ListView.view.width; spacing: 4
                            readonly property string key: modelData.key || modelData.siteKey
                            readonly property var result: page.eventFor(modelData)
                            readonly property string state: typeof result.status === "string" ? result.status : result.status?.status || ""
                            readonly property bool failed: state === "failed" || state === "timedOut"
                            Rectangle {
                                Layout.preferredWidth: 7; Layout.preferredHeight: 7; radius: 4
                                color: siteRow.failed ? Theme.errorFg : siteRow.state === "ready" ? Theme.successFg : (!siteRow.state && page.presenter.searching) ? Theme.accentFg : Theme.textMuted
                            }
                            LiquidGlassButton {
                                Layout.fillWidth: true; Layout.minimumWidth: 0; compact: true; alignLeft: true; selected: page.siteFilter === siteRow.key
                                text: siteRow.modelData.name || siteRow.key
                                badgeText: siteRow.state === "timedOut" ? qsTr("超时") : (!siteRow.state && page.presenter.searching) ? "…" : String(siteRow.result.items?.length || 0)
                                ToolTip.visible: hovered; ToolTip.text: text + " · " + badgeText
                                onClicked: page.siteFilter = selected ? "" : siteRow.key
                            }
                            LiquidGlassButton { visible: siteRow.failed; compact: true; iconName: "refresh"; accessibleName: qsTr("重试该站点"); onClicked: page.presenter.retrySite(siteRow.key) }
                        }
                    }
                }
            }

            ColumnLayout {
                Layout.fillWidth: true; Layout.minimumWidth: 220; Layout.fillHeight: true; spacing: 8
                LiquidGlassPanel {
                    Layout.fillWidth: true; Layout.preferredHeight: install.implicitHeight + 24
                    visible: page.presenter.pack.installed === false; tier: "slab"; radius: 16; shadow: false
                    ColumnLayout {
                        id: install
                        anchors.fill: parent; anchors.margins: 12; spacing: 7
                        Title { Layout.fillWidth: true; text: qsTr("安装点播源包"); font.pixelSize: Theme.body }
                        Caption { Layout.fillWidth: true; wrapMode: Text.Wrap; text: qsTr("输入订阅地址，启用多站并行检索与选集直播。") }
                        LiquidGlassInput { id: subscription; Layout.fillWidth: true; compact: true; clearable: true; placeholderText: qsTr("源包订阅 URL"); Accessible.name: placeholderText }
                        RowLayout {
                            spacing: 7
                            LiquidGlassButton { text: qsTr("安装源包"); compact: true; variant: "accent"; enabled: !!subscription.text.trim() && !page.presenter.busy; onClicked: page.presenter.install(subscription.text.trim()) }
                            LiquidGlassButton { text: qsTr("去设置"); compact: true; onClicked: page.configure() }
                        }
                    }
                }
                Caption {
                    Layout.fillWidth: true
                    text: page.presenter.searching ? qsTr("多站并发检索中 · %1 条命中").arg(page.rows.length)
                        : page.rows.length ? qsTr("%1 条命中 · 按片名匹配度排序").arg(page.rows.length)
                        : page.submitted && page.presenter.outcome ? qsTr("当前范围未命中片源") : qsTr("搜索后可在此比对多站片源与线路")
                }
                SkeletonGrid { visible: !!page.submitted && page.presenter.searching && page.rows.length === 0; count: 4; blockHeight: 82 }
                Item { Layout.fillHeight: true; visible: !page.submitted || page.rows.length === 0 }
                ListView {
                    Layout.fillWidth: true; Layout.fillHeight: true; visible: !!page.submitted && page.rows.length > 0; clip: true; reuseItems: true; cacheBuffer: 250; spacing: 7
                    model: page.submitted ? page.rows : []; ScrollBar.vertical: ScrollBar {}
                    delegate: LiquidGlassPanel {
                        id: hit
                        required property var modelData
                        readonly property var entry: modelData.card
                        readonly property int matchTier: modelData.rank
                        readonly property bool active: page.detailOpen && page.cardKey(entry) === page.cardKey(page.displayCard)
                        readonly property string siteLabel: entry.siteName || entry.site_name || page.siteKey(entry)
                        width: ListView.view.width - 8; height: 82; tier: "slab"; radius: 14; shadow: false; interactive: true; accentBorder: active
                        TapHandler {
                            acceptedButtons: Qt.LeftButton | Qt.RightButton
                            onTapped: (point, button) => {
                                if (button === Qt.RightButton) page.showMenu(hit, hit.entry, point.position.x, point.position.y)
                                else page.openCard(hit.entry)
                            }
                        }
                        RowLayout {
                            anchors.fill: parent; anchors.margins: 10; spacing: 11
                            PosterThumb { Layout.preferredWidth: 104; Layout.preferredHeight: 62; cornerRadius: 9; imageUrl: hit.entry.posterUrl || hit.entry.poster_url || hit.entry.coverUrl || ""; fallbackLabel: hit.siteLabel }
                            ColumnLayout {
                                Layout.fillWidth: true; spacing: 3
                                RowLayout {
                                    spacing: 6
                                    Label { visible: !!hit.siteLabel; text: hit.siteLabel; font.pixelSize: 10; font.bold: true; color: Theme.accentFg; leftPadding: 6; rightPadding: 6; topPadding: 1; bottomPadding: 1; background: Rectangle { radius: 5; color: Theme.accentTint } }
                                    Label { visible: hit.matchTier === 0; text: qsTr("精准匹配"); font.pixelSize: 10; font.bold: true; color: Theme.successFg; leftPadding: 6; rightPadding: 6; topPadding: 1; bottomPadding: 1; background: Rectangle { radius: 5; color: Theme.successBg } }
                                    Caption { Layout.fillWidth: true; text: hit.entry.remarks || ""; visible: !!text; font.pixelSize: 11 }
                                }
                                Title { Layout.fillWidth: true; text: hit.entry.title || ""; font.pixelSize: Theme.body }
                                Caption { Layout.fillWidth: true; font.pixelSize: 11; text: (hit.entry.lines || []).map(l => l.qualityTier || l.name).filter(Boolean).slice(0, 3).join(" · ") || [qsTr("精准匹配"), qsTr("标题前缀"), qsTr("包含关键词"), qsTr("近似命中"), qsTr("其他结果")][hit.matchTier] }
                            }
                            LiquidGlassButton { compact: true; variant: "orb"; selected: page.isCardFav(hit.entry); iconName: selected ? "heartFilled" : "heart"; accessibleName: selected ? qsTr("取消收藏") : qsTr("收藏片源"); onClicked: page.favorite(hit.entry) }
                            IrisIcon { name: "chevronRight"; size: 14; color: Theme.textMuted }
                        }
                    }
                }
            }

            LiquidGlassPanel {
                Layout.preferredWidth: 364; Layout.minimumWidth: 300; Layout.fillHeight: true; tier: "slab"; radius: 20; shadow: false
                ColumnLayout {
                    anchors.fill: parent; anchors.margins: 14; spacing: 9
                    Item {
                        Layout.fillWidth: true; Layout.fillHeight: true; visible: !page.detailOpen
                        ColumnLayout {
                            anchors.centerIn: parent; width: parent.width - 24; spacing: 8
                            IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "layers"; size: 28; color: Theme.textMuted }
                            Title { Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; text: qsTr("选择片源"); font.pixelSize: Theme.body }
                            Caption { Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.Wrap; text: qsTr("点击中间的搜索结果，在此切换线路并点击集数直接起播。") }
                        }
                    }
                    RowLayout {
                        Layout.fillWidth: true; visible: page.detailOpen && !!(page.displayCard.title || page.picked.title)
                        PosterThumb {
                            Layout.preferredWidth: 54; Layout.preferredHeight: 72
                            imageUrl: page.displayCard.posterUrl || page.displayCard.poster_url || page.displayCard.coverUrl
                                || page.picked.posterUrl || page.picked.poster_url || page.picked.coverUrl || ""
                        }
                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 2
                            Caption { text: page.displayCard.siteName || page.displayCard.site_name || page.picked.siteName || page.picked.site_name || qsTr("实时线路检视器"); color: Theme.accentFg; font.bold: true }
                            Title { Layout.fillWidth: true; text: page.displayCard.title || page.picked.title || ""; font.pixelSize: 16 }
                        }
                        LiquidGlassButton { visible: !!page.presenter.detail.card; compact: true; variant: "orb"; selected: page.isCardFav(page.displayCard); iconName: selected ? "heartFilled" : "heart"; accessibleName: selected ? qsTr("取消收藏") : qsTr("收藏片源"); onClicked: page.favorite(page.displayCard) }
                    }
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 7
                        visible: page.detailOpen && !page.choosingFiles && page.presenter.detailBusy && page.lines.length === 0
                        SkeletonGrid { columns: 3; count: 3; blockHeight: 28; blockRadius: 14 }
                        SkeletonGrid { columns: 4; count: 8; blockHeight: 26; blockRadius: 13 }
                    }
                    LiquidGlassPanel {
                        Layout.fillWidth: true; Layout.preferredHeight: detailErrorRow.implicitHeight + 16
                        visible: page.detailOpen && !page.presenter.detailBusy && !!page.presenter.detailError
                        baseColor: Theme.errorBg; shadow: false; radius: 12
                        RowLayout {
                            id: detailErrorRow; anchors.fill: parent; anchors.margins: 8; spacing: 8
                            Caption { Layout.fillWidth: true; wrapMode: Text.Wrap; color: Theme.errorFg; text: page.presenter.detailError }
                            LiquidGlassButton { compact: true; text: qsTr("重试"); onClicked: page.presenter.retryDetail() }
                        }
                    }
                    LiquidGlassPanel {
                        Layout.fillWidth: true; Layout.preferredHeight: resolvingRow.implicitHeight + 16
                        visible: page.detailOpen && page.presenter.resolving
                        baseColor: Theme.accentTint; shadow: false; radius: 12
                        RowLayout {
                            id: resolvingRow; anchors.fill: parent; anchors.margins: 8; spacing: 8
                            BusyIndicator { running: visible; implicitWidth: 16; implicitHeight: 16 }
                            Caption { Layout.fillWidth: true; color: Theme.accentFg; text: qsTr("正在解析播放地址…") }
                        }
                    }
                    Caption { Layout.fillWidth: true; wrapMode: Text.Wrap; maximumLineCount: 2; visible: page.detailOpen && !!text; text: page.presenter.detail.overview || "" }
                    ListView {
                        Layout.fillWidth: true; Layout.preferredHeight: 32; orientation: ListView.Horizontal
                        clip: true; reuseItems: true; cacheBuffer: 140; spacing: 5
                        visible: page.detailOpen && !page.choosingFiles && page.lines.length > 0
                        model: visible ? page.lines : []
                        delegate: LiquidGlassButton { required property var modelData; required property int index; text: modelData.name || qsTr("线路 %1").arg(index + 1); compact: true; selected: page.lineIndex === index; onClicked: { page.lineIndex = index; page.resetEpisodes() } }
                    }
                    LiquidGlassPanel {
                        Layout.fillWidth: true; Layout.preferredHeight: gate.implicitHeight + 20
                        visible: page.detailOpen && !page.choosingFiles && !!page.presenter.shareAuth.requirementId
                        baseColor: Theme.accentTint; shadow: false; radius: 14
                        ColumnLayout {
                            id: gate
                            anchors.fill: parent; anchors.margins: 10; spacing: 6
                            Title { Layout.fillWidth: true; text: qsTr("整季网盘分享 · 等待授权"); font.pixelSize: Theme.body }
                            Caption { Layout.fillWidth: true; wrapMode: Text.Wrap; text: qsTr("完成授权后，即可展开分享包内全部集数或选择播放文件。") }
                            LiquidGlassButton { text: qsTr("授权并展开"); compact: true; variant: "accent"; enabled: !page.presenter.busy; onClicked: page.presenter.authorizeShare() }
                        }
                    }
                    RowLayout {
                        Layout.fillWidth: true; visible: page.detailOpen && !page.choosingFiles && page.episodes.length > 0
                        Caption { Layout.fillWidth: true; text: qsTr("点击集数直播 · 共 %1 集").arg(page.episodes.length); font.bold: true }
                        LiquidGlassButton { compact: true; text: page.reverse ? qsTr("倒序 ↓") : qsTr("正序 ↑"); selected: page.reverse; onClicked: page.reverse = !page.reverse }
                    }
                    ListView {
                        Layout.fillWidth: true; Layout.preferredHeight: 30; orientation: ListView.Horizontal
                        clip: true; reuseItems: true; cacheBuffer: 125; spacing: 4
                        visible: page.detailOpen && !page.choosingFiles && page.chunks > 1; model: page.chunks
                        delegate: LiquidGlassButton { required property int index; compact: true; text: page.range(index); selected: page.activeChunk === index; onClicked: { page.chunk = index; page.episodeKey = "" } }
                    }
                    Flickable {
                        id: epScroll
                        Layout.fillWidth: true; Layout.fillHeight: true; clip: true
                        visible: page.detailOpen && !page.choosingFiles && page.episodes.length > 0
                        contentWidth: width; contentHeight: epGrid.implicitHeight + 4; ScrollBar.vertical: ScrollBar {}
                        GridLayout {
                            id: epGrid
                            width: epScroll.width - (epScroll.ScrollBar.vertical.visible ? 10 : 0); columns: 4; columnSpacing: 6; rowSpacing: 6
                            Repeater {
                                model: page.detailOpen ? page.orderedEpisodes : []
                                delegate: LiquidGlassButton {
                                    required property var modelData
                                    Layout.fillWidth: true; compact: true; text: modelData.name; selected: page.episodeKey === modelData.key
                                    onClicked: { page.episodeKey = modelData.key; page.presenter.play(page.selectedLine, modelData, 0) }
                                }
                            }
                        }
                    }
                    Item {
                        Layout.fillWidth: true; Layout.fillHeight: true
                        visible: page.detailOpen && !page.presenter.detailBusy && !!page.presenter.detail.card && !page.choosingFiles && page.lines.length === 0 && !page.presenter.shareAuth.requirementId && !page.presenter.detailError
                        ColumnLayout {
                            anchors.centerIn: parent; width: parent.width - 24; spacing: 8
                            IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "layers"; size: 28; color: Theme.textMuted }
                            Title { Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; text: qsTr("暂无可用播放线路"); font.pixelSize: Theme.body }
                            Caption { Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.Wrap; text: qsTr("该站点未返回可播剧集，可点击重试或切换左侧其他站点。") }
                            LiquidGlassButton { Layout.alignment: Qt.AlignHCenter; text: qsTr("重试"); onClicked: page.presenter.retryDetail() }
                        }
                    }
                    Item { Layout.fillHeight: true; visible: page.detailOpen && !page.choosingFiles && page.episodes.length === 0 && (page.presenter.detailBusy || !!page.presenter.detailError) }
                    Title { visible: page.choosingFiles; text: qsTr("选择网盘播放文件 · %1 个").arg(page.presenter.files.length); font.pixelSize: Theme.body }
                    ListView {
                        Layout.fillWidth: true; Layout.fillHeight: true; visible: page.choosingFiles
                        model: visible ? page.presenter.files : []; clip: true; reuseItems: true; cacheBuffer: 150; spacing: 5; ScrollBar.vertical: ScrollBar {}
                        delegate: LiquidGlassButton {
                            required property var modelData
                            readonly property string fileId: modelData.fileId || modelData.file_id || modelData.id || ""
                            width: ListView.view.width - 8; compact: true; alignLeft: true; iconName: "play"
                            text: modelData.name || modelData.title || fileId || qsTr("播放文件"); enabled: !!fileId || !!modelData.playRequest
                            ToolTip.visible: hovered; ToolTip.text: text
                            onClicked: { page.choosingFiles = false; page.presenter.chooseFile(modelData) }
                        }
                    }
                }
            }
        }
    }
}
