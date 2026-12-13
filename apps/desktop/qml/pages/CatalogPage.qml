pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"

Page {
    id: page
    required property var presenter
    required property bool anime
    property Component landing
    property var detailStack: []
    property var seed: ({})
    readonly property bool detailOpen: detailStack.length > 0
    property bool loaded: false
    property string mode: "home"
    property string heading: anime ? qsTr("追番") : qsTr("追剧")
    property string kind: "movie"
    property bool table: false
    property var filters: ["", "", "", ""]
    readonly property var shell: Window.window
    readonly property color accent: Theme.realmFg[anime ? 1 : 0]
    property int animeSeason: 0
    readonly property var rows: presenter.items
    readonly property var dossierData: presenter.detail
    readonly property var detailItem: dossierData.person || dossierData.item || seed
    readonly property string backdrop: dossierData.backdropUrl || art(detailItem)
    readonly property var stills: (dossierData.stills || []).filter(Boolean)
    readonly property var largeImages: [...new Set([backdrop, ...stills].filter(Boolean))]
    readonly property var credits: dossierCredits(dossierData)
    readonly property var relatedSections: dossierSections(dossierData)
    readonly property var loadingSections: presenter.detailLoadingSections
    readonly property bool creditsLoading: presenter.detailBusy || ["characters", "persons", "counterparts"].some(section => loadingSections.indexOf(section) !== -1)
    readonly property bool relatedLoading: presenter.detailBusy || ["related", "subjects"].some(section => loadingSections.indexOf(section) !== -1)
    signal findSources(string title)
    signal configure()
    signal resume(var history)
    function reload() { if (loaded) run() }
    function dismissDialog() { if (lightbox.visible) { lightbox.close(); return true } return false }
    function syncRouteTitle() {
        if (!visible || !shell || !shell.replaceRouteTitle) return
        if (detailOpen) shell.replaceRouteTitle(detailItem.title || detailItem.name || (isPerson(detailItem) ? qsTr("人物档案") : qsTr("作品档案")))
        else if (mode === "browse") shell.replaceRouteTitle(anime ? qsTr("番剧多维筛选") : qsTr("独立多维筛选"))
        else if (mode === "search") shell.replaceRouteTitle(qsTr("资料搜索结果"))
        else shell.replaceRouteTitle("")
    }
    function back() {
        if (dismissDialog()) return true
        if (detailOpen) {
            detailStack = detailStack.slice(0, -1)
            if (detailOpen) { seed = detailStack[detailStack.length - 1]; presenter.open(seed.key) }
            return true
        }
        if (mode !== "home") { selectMode("home"); return true }
        return false
    }
    function enter() { if (!loaded) { loaded = true; run() }; syncRouteTitle() }
    function openItem(key) { openEntry({key: key}) }
    function openEntry(item) {
        if (!item?.key) return
        seed = item; detailStack = detailStack.concat([item]); presenter.open(item.key); dossier.contentY = 0
    }
    function selectMode(next) { if (next === "search" && !query.text.trim()) return; detailStack = []; mode = next; run() }
    function run() {
        if (mode === "search") {
            if (query.text.trim()) presenter.load("search", anime ? {keyword: query.text.trim()} : {query: query.text.trim(), scope: "multi"})
        } else if (mode === "browse") {
            const [genre, year, region, sort] = filters
            const filter = {}
            if (year) filter.year = Number(year)
            if (anime) {
                if (genre) filter.tag = genre; filter.sort = sort || "rank"
                if (animeSeason) filter.season = "Q" + animeSeason; presenter.load("browse", filter)
            } else {
                if (genre) filter.withGenres = genre; if (region) filter.region = region
                filter.sortBy = sort || "popularity.desc"; presenter.load("browse", {kind: kind, filter: filter})
            }
        } else presenter.load("home", {})
    }
    function setFilter(index, value) { const next = filters.slice(); next[index] = value; filters = next; selectMode("browse") }
    function dossierCredits(data) {
        const entities = [...(data.characters || []), ...(data.persons || []), ...(data.counterparts || [])], out = []
        if (!entities.length) return data.credits || []
        for (const entity of entities)
            out.push(entity, ...(entity.actors || []).map(actor => ({person: actor, role: qsTr("声优 · %1").arg(entity.person?.name || "")})))
        return out
    }
    function dossierSections(data) {
        const subjects = (data.relatedSubjects || data.subjects || []).map(row => Object.assign({relation: row.relation}, row.item))
        const groups = [
            {label: qsTr("参演作品"), entries: data.subjects?.length ? subjects : (data.appearances || [])},
            {label: qsTr("关联条目"), entries: data.relatedSubjects?.length ? subjects : []},
            {label: qsTr("推荐作品"), entries: data.recommendations || []},
            {label: qsTr("相似作品"), entries: data.similar || []},
            {label: qsTr("所属合集"), entries: data.collections || []}
        ].filter(group => group.entries.length)
        if (!groups.length && data.related?.length) groups.push({label: qsTr("关联作品"), entries: data.related})
        return groups
    }
    function isPerson(item) { return item?.key?.kind === "person" || item?.key?.kind === "character" }
    function art(item) { return item?.backdropUrl || item?.posterUrl || item?.imageUrl || "" }
    function kindLabel(item) { return ({movie: qsTr("电影"), tv: qsTr("剧集"), subject: qsTr("番剧")})[item?.key?.kind] || "" }
    function metadata(item) { return [item?.rating != null ? "★ " + Number(item.rating).toFixed(1) : "", item?.year, kindLabel(item)].filter(Boolean).join("  ·  ") }
    function genreText(item) { return (item?.genres || item?.genreLabels || item?.tags || []).slice(0, 2).join(" / ") }
    function ambient(item, url) { if (visible && shell && (!shell.overlay || shell.overlay === "catalogRecord")) shell.setAmbientImage(url || art(item)) }
    function isFav(item) {
        const k = item?.key, map = presenter.favoriteIds || ({})
        return !!k && !!(map[k.provider + ":" + k.kind + ":" + k.id] || map[String(k.id)])
    }
    function isFavorite(item) { return isFav(item) }
    function toggleFavorite(item) {
        if (!item?.key || !item?.title || isPerson(item)) return
        presenter.favorite(item, !isFav(item))
    }
    function actions(item) {
        const items = [{icon: "chevronRight", text: qsTr("查看详情"), action: () => openEntry(item)}]
        if (!isPerson(item) && item?.title) {
            items.push({icon: "search", text: qsTr("立即找源"), action: () => findSources(item.title)})
            items.push({icon: isFav(item) ? "heartFilled" : "heart", text: isFav(item) ? qsTr("取消收藏") : qsTr("收藏作品"), action: () => toggleFavorite(item)})
        }
        return items
    }
    function showMenu(card, item, x, y) { const pos = card.mapToItem(null, x, y); if (shell) shell.showContextMenu(pos.x, pos.y, actions(item)) }
    onBackdropChanged: if (detailOpen) ambient(detailItem, backdrop)
    onDetailOpenChanged: { if (detailOpen) ambient(detailItem, backdrop); else ambient(rows[0] || ({})); syncRouteTitle() }
    onDetailItemChanged: if (detailOpen) syncRouteTitle()
    onModeChanged: syncRouteTitle()
    onVisibleChanged: { if (visible && detailOpen) ambient(detailItem, backdrop); if (visible) syncRouteTitle() }
    background: null
    component Caption: Label { color: Theme.textMuted; font.pixelSize: Theme.small; font.weight: Font.DemiBold }
    component Title: Label { color: Theme.textPrimary; font.pixelSize: Theme.heading; font.bold: true }
    component PillTag: Rectangle {
        id: tagBox
        property string text: ""
        property color fgColor: Theme.infoFg; property color bgColor: Theme.infoBg; property color rimColor: "transparent"
        implicitHeight: 22; implicitWidth: tagText.implicitWidth + 16; radius: 11; color: bgColor
        border.width: rimColor.a > 0 ? 1 : 0; border.color: rimColor
        Label { id: tagText; anchors.centerIn: parent; text: tagBox.text; font.pixelSize: 11; font.weight: Font.DemiBold; color: tagBox.fgColor }
    }
    component DossierOverview: ColumnLayout {
        id: intro
        required property string summary; required property string fallback
        Layout.fillWidth: true
        Label { Layout.fillWidth: true; visible: !!intro.summary || (!page.presenter.detailBusy && !page.presenter.detailError); text: intro.summary || intro.fallback; wrapMode: Text.Wrap; lineHeight: 1.45; font.pixelSize: 13; color: Theme.textSecondary }
        SkeletonGrid { visible: !intro.summary && page.presenter.detailBusy; count: 3; blockHeight: 13; blockRadius: 6 }
    }
    component ActiveChip: AbstractButton {
        id: ac; property string label: ""; implicitHeight: 26; leftPadding: 10; rightPadding: 10; hoverEnabled: true
        background: Rectangle { radius: 13; color: Theme.accentTint; border.width: 1; border.color: Theme.accentRim }
        contentItem: Label { text: ac.label; color: page.accent; font.pixelSize: 12; font.weight: Font.DemiBold; verticalAlignment: Text.AlignVCenter }
    }
    component PosterCard: ItemCard {
        id: pc; wide: false; showHoverBar: true; favorited: page.isFav(entry); poster: entry.posterUrl || entry.imageUrl || ""; accent: page.accent; actions: page.actions(entry)
        onClicked: page.openEntry(entry); onSearchClicked: page.findSources(entry.title); onFavoriteClicked: page.toggleFavorite(entry); onContextRequested: (x, y) => page.showMenu(pc, entry, x, y)
    }
    component SectionHead: RowLayout {
        id: secHead; required property string text; property string hint: ""; spacing: 8; Layout.fillWidth: true
        Rectangle { Layout.preferredWidth: 3; Layout.preferredHeight: 16; radius: 2; color: Theme.accentSolid }
        Title { text: secHead.text; Layout.fillWidth: true }
        Caption { visible: !!secHead.hint; text: secHead.hint; font.weight: Font.Normal }
    }
    component AvatarCircle: Rectangle {
        id: av
        property url source: ""; property string fallback: "?"; property int size: 68
        implicitWidth: size; implicitHeight: size; radius: av.size / 2; clip: true
        color: avImg.status === Image.Ready ? "transparent" : Theme.accentTint
        border.width: 1; border.color: Theme.borderDefault
        Image { id: avImg; anchors.fill: parent; anchors.margins: 1; visible: status === Image.Ready; source: av.source; fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(av.size * 2, av.size * 2) }
        Label { anchors.centerIn: parent; visible: avImg.status !== Image.Ready; text: av.fallback.slice(0, 1); font.pixelSize: Math.round(av.size * 0.34); font.bold: true; color: page.accent }
    }
    component FilterChips: ColumnLayout {
        id: group; required property string title; required property var choices; required property string current; signal pick(string value); spacing: 5
        Caption { text: group.title; font.pixelSize: Theme.caption }
        Flow { Layout.fillWidth: true; spacing: 5; Repeater { model: group.choices; delegate: LiquidGlassButton { id: cb; required property var modelData; text: cb.modelData[0]; compact: true; selected: group.current === cb.modelData[1]; onClicked: group.pick(cb.modelData[1]) } } }
    }
    readonly property var filterGroups: [
        {title: anime ? qsTr("题材标签") : qsTr("类型"), choices: anime
            ? [[qsTr("全部"), ""], [qsTr("日常"), "日常"], [qsTr("科幻"), "科幻"], [qsTr("奇幻"), "奇幻"], [qsTr("校园"), "校园"]]
            : [[qsTr("全部"), ""], [qsTr("剧情"), "18"], [qsTr("喜剧"), "35"], [qsTr("动画"), "16"], [qsTr("纪录片"), "99"], [qsTr("动作"), kind === "tv" ? "10759" : "28"], [qsTr("科幻"), kind === "tv" ? "10765" : "878"]]},
        {title: qsTr("年份"), choices: [[qsTr("不限"), ""]].concat(Array.from({length: 6}, (_, i) => { const v = String(new Date().getFullYear() - i); return [v, v] }))},
        {title: qsTr("地区"), choices: [[qsTr("不限"), ""], [qsTr("中国"), "CN"], [qsTr("美国"), "US"], [qsTr("日本"), "JP"], [qsTr("韩国"), "KR"], [qsTr("英国"), "GB"]]},
        {title: qsTr("排序"), choices: anime ? [[qsTr("排行"), ""], [qsTr("评分"), "score"], [qsTr("日期"), "date"]]
            : [[qsTr("热度"), ""], [qsTr("评分"), "vote_average.desc"], [qsTr("最新"), kind === "tv" ? "first_air_date.desc" : "primary_release_date.desc"]]}
    ]
    ColumnLayout {
        anchors.fill: parent; spacing: 12
        RowLayout {
            Layout.fillWidth: true; visible: page.mode !== "home" && !page.detailOpen; spacing: 10
            LiquidGlassButton { text: qsTr("返回首页"); iconName: "back"; compact: true; onClicked: page.selectMode("home") }
            Rectangle { Layout.preferredWidth: 3; Layout.preferredHeight: 16; radius: 2; color: Theme.accentSolid }
            Title { Layout.fillWidth: true; text: page.mode === "search" ? qsTr("资料搜索结果") : (page.anime ? qsTr("番剧多维筛选") : qsTr("独立多维筛选")) }
            LiquidGlassInput {
                id: query; Layout.preferredWidth: 220; compact: true; iconName: "search"; clearable: true
                placeholderText: page.anime ? qsTr("页内搜索番剧资料") : qsTr("页内搜索作品或人物")
                Accessible.name: placeholderText; onTextEdited: suggestTimer.restart()
                onAccepted: { suggestTimer.stop(); page.selectMode("search") }
            }
            MacSegment { model: [qsTr("海报墙"), qsTr("紧凑表格")]; currentIndex: page.table ? 1 : 0; compact: true; onActivated: index => page.table = (index === 1) }
        }
        Timer { id: suggestTimer; interval: 220; onTriggered: page.presenter.suggest(query.text) }
        ListView {
            Layout.fillWidth: true; Layout.preferredHeight: 34; orientation: ListView.Horizontal; spacing: 5; clip: true; reuseItems: true; cacheBuffer: 180
            visible: page.mode !== "home" && !page.detailOpen && query.activeFocus && page.presenter.suggestions.length > 0
            model: page.presenter.suggestions
            delegate: LiquidGlassButton { id: sb; required property var modelData; compact: true; text: sb.modelData.title; onClicked: { query.text = sb.modelData.title; query.accepted() } }
        }
        Caption { Layout.fillWidth: true; visible: !!text; text: page.presenter.error; color: Theme.errorFg; wrapMode: Text.Wrap }
        LiquidGlassPanel {
            Layout.fillWidth: true; Layout.preferredHeight: 164; visible: page.presenter.needsKey && !page.detailOpen; tier: "slab"; radius: 22
            ColumnLayout {
                anchors.fill: parent; anchors.margins: 22; spacing: 10
                Title { text: qsTr("配置 TMDB 资料源") }
                Caption { Layout.fillWidth: true; wrapMode: Text.Wrap; text: qsTr("配置 API Key 后即可探索电影和剧集。未配置时仍可使用跨站找源。") }
                RowLayout { spacing: 10; LiquidGlassButton { text: qsTr("前往资料设置"); variant: "accent"; onClicked: page.configure() } LiquidGlassButton { text: qsTr("跨站找源"); iconName: "search"; onClicked: page.findSources(query.text.trim()) } }
            }
        }
        Loader { Layout.fillWidth: true; Layout.fillHeight: true; active: !page.detailOpen && page.mode === "home" && !page.presenter.needsKey; visible: active; sourceComponent: page.landing }
        RowLayout {
            Layout.fillWidth: true; Layout.fillHeight: true; visible: !page.detailOpen && page.mode !== "home" && !page.presenter.needsKey; spacing: 16
            LiquidGlassPanel {
                Layout.preferredWidth: 244; Layout.fillHeight: true; tier: "slab"; radius: 22
                ListView {
                    anchors.fill: parent; anchors.margins: 14; clip: true; spacing: 12; reuseItems: true; cacheBuffer: 140
                    model: page.anime ? [0, 1, 3] : [0, 1, 2, 3]; ScrollBar.vertical: ScrollBar {}
                    header: ColumnLayout {
                        width: 216; spacing: 8
                        RowLayout {
                            Title { text: page.anime ? qsTr("Bangumi 筛选") : qsTr("TMDB 多维筛选"); font.pixelSize: Theme.body; Layout.fillWidth: true }
                            LiquidGlassButton { variant: "ghost"; text: qsTr("重置全部"); compact: true; onClicked: { page.kind = "movie"; page.animeSeason = 0; page.filters = ["", "", "", ""]; page.selectMode("browse") } }
                        }
                        FilterChips { visible: !page.anime; Layout.fillWidth: true; title: qsTr("内容形态"); choices: [[qsTr("电影"), "movie"], [qsTr("剧集"), "tv"]]; current: page.kind; onPick: value => { if (page.mode === "search" || value !== page.kind) { page.kind = value; page.filters = ["", "", "", ""]; page.selectMode("browse") } } }
                        FilterChips { visible: page.anime; Layout.fillWidth: true; title: qsTr("季度"); choices: [[qsTr("不限"), "0"], [qsTr("冬"), "1"], [qsTr("春"), "2"], [qsTr("夏"), "3"], [qsTr("秋"), "4"]]; current: String(page.animeSeason); onPick: value => { page.animeSeason = Number(value); page.selectMode("browse") } }
                    }
                    delegate: FilterChips { id: fg; required property int modelData; width: ListView.view.width; title: page.filterGroups[fg.modelData].title; choices: page.filterGroups[fg.modelData].choices; current: page.filters[fg.modelData]; onPick: value => page.setFilter(fg.modelData, value) }
                }
            }
            ColumnLayout {
                Layout.fillWidth: true; Layout.fillHeight: true; spacing: 12
                Flow {
                    Layout.fillWidth: true; spacing: 6; visible: page.mode === "browse"
                    Caption { height: 26; verticalAlignment: Text.AlignVCenter; visible: !page.presenter.listBusy || page.rows.length > 0; text: qsTr("筛选结果（%1 部）").arg(page.rows.length); color: Theme.textSecondary }
                    ActiveChip { visible: page.anime && page.animeSeason > 0; label: qsTr("季度：%1 ×").arg(["", qsTr("冬"), qsTr("春"), qsTr("夏"), qsTr("秋")][page.animeSeason] || ""); onClicked: { page.animeSeason = 0; page.run() } }
                    Repeater {
                        model: page.filterGroups
                        delegate: ActiveChip { id: fc; required property var modelData; required property int index; visible: !!page.filters[fc.index]; label: fc.modelData.title + "：" + (fc.modelData.choices.find(c => c[1] === page.filters[fc.index])?.[0] || "") + " ×"; onClicked: page.setFilter(fc.index, "") }
                    }
                }
                BusyIndicator { Layout.alignment: Qt.AlignHCenter; running: page.presenter.listBusy && parent.visible; visible: running; implicitWidth: 24; implicitHeight: 24 }
                SkeletonGrid {
                    visible: page.presenter.listBusy && page.rows.length === 0
                    columns: page.table ? 1 : Math.max(1, Math.floor(width / 172))
                    count: page.table ? 6 : columns * 2; blockHeight: 62; aspectRatio: page.table ? 0 : 2 / 3
                }
                LiquidGlassPanel {
                    Layout.fillWidth: true; Layout.preferredHeight: 96; visible: !page.rows.length && !page.presenter.listBusy; tier: "slab"; radius: 20
                    Label { anchors.centerIn: parent; text: page.mode === "search" ? qsTr("没有找到匹配的作品或人物") : qsTr("当前筛选条件下暂无作品，可调整左侧筛选或点击「重置全部」"); color: Theme.textSecondary; font.pixelSize: 13 }
                }
                GridView {
                    Layout.fillWidth: true; Layout.fillHeight: true; visible: !page.table && page.rows.length > 0
                    clip: true; reuseItems: true; cacheBuffer: 320; ScrollBar.vertical: ScrollBar {}
                    cellWidth: width / Math.max(1, Math.floor(width / 172)); cellHeight: cellWidth * 1.5 + 48; model: visible ? page.rows : []
                    delegate: PosterCard {
                        id: posterCard; required property var modelData
                        width: GridView.view.cellWidth - 12; height: GridView.view.cellHeight - 12
                        entry: posterCard.modelData; detail: page.metadata(posterCard.modelData)
                    }
                }
                LiquidGlassPanel {
                    Layout.fillWidth: true; Layout.fillHeight: true; visible: page.table && page.rows.length > 0; tier: "slab"; radius: 20
                    ColumnLayout {
                        anchors.fill: parent; anchors.margins: 8; spacing: 2
                        RowLayout {
                            Layout.fillWidth: true; Layout.preferredHeight: 34; Layout.leftMargin: 8; Layout.rightMargin: 14; spacing: 10
                            Caption { Layout.preferredWidth: 38; text: qsTr("封面"); font.pixelSize: 11 }
                            Caption { Layout.fillWidth: true; Layout.minimumWidth: 150; text: qsTr("片名"); font.pixelSize: 11 }
                            Caption { Layout.preferredWidth: 110; text: qsTr("类型 / 标签"); font.pixelSize: 11 }
                            Caption { Layout.preferredWidth: 64; text: qsTr("年份 / 排名"); font.pixelSize: 11 }
                            Caption { Layout.preferredWidth: 62; text: qsTr("评分"); font.pixelSize: 11 }
                            Caption { Layout.preferredWidth: 72; text: qsTr("形态"); font.pixelSize: 11 }
                            Caption { Layout.preferredWidth: 108; horizontalAlignment: Text.AlignRight; text: qsTr("快捷操作"); font.pixelSize: 11 }
                        }
                        Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.borderSubtle }
                        ListView {
                            Layout.fillWidth: true; Layout.fillHeight: true; clip: true; reuseItems: true; cacheBuffer: 240; spacing: 2; model: page.table ? page.rows : []; ScrollBar.vertical: ScrollBar {}
                            delegate: Rectangle {
                                id: tableRow; required property var modelData; required property int index
                                width: ListView.view.width - 6; height: 62; radius: 12; color: rowHover.hovered ? Theme.cardHoverBg : "transparent"
                                HoverHandler { id: rowHover }
                                TapHandler { acceptedButtons: Qt.LeftButton; onTapped: page.openEntry(tableRow.modelData) }
                                TapHandler { acceptedButtons: Qt.RightButton; onTapped: p => page.showMenu(tableRow, tableRow.modelData, p.position.x, p.position.y) }
                                Rectangle { visible: tableRow.index > 0; anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right; anchors.leftMargin: 10; anchors.rightMargin: 10; height: 1; color: Theme.borderSubtle }
                                RowLayout {
                                    anchors.fill: parent; anchors.leftMargin: 8; anchors.rightMargin: 8; spacing: 10
                                    Rectangle {
                                        Layout.preferredWidth: 38; Layout.preferredHeight: 54; radius: 7; clip: true; color: Theme.accentTint
                                        Image { id: rt; anchors.fill: parent; source: tableRow.modelData.posterUrl || tableRow.modelData.imageUrl || ""; fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(76, 108) }
                                        Label { anchors.centerIn: parent; visible: rt.status !== Image.Ready; text: qsTr("无图"); font.pixelSize: 10; font.bold: true; color: page.accent }
                                    }
                                    ColumnLayout {
                                        Layout.fillWidth: true; Layout.minimumWidth: 150; spacing: 2
                                        Label { Layout.fillWidth: true; text: tableRow.modelData.title || ""; font.pixelSize: 13; font.weight: Font.DemiBold; color: Theme.textPrimary; elide: Text.ElideRight }
                                        Label { Layout.fillWidth: true; visible: !!text; text: tableRow.modelData.originalTitle || ""; font.pixelSize: 11; color: Theme.textMuted; elide: Text.ElideRight }
                                    }
                                    Label { Layout.preferredWidth: 110; text: page.genreText(tableRow.modelData) || "—"; font.pixelSize: 12; color: Theme.textSecondary; elide: Text.ElideRight }
                                    Label { Layout.preferredWidth: 64; text: tableRow.modelData.rank ? "#" + tableRow.modelData.rank : (tableRow.modelData.year ? String(tableRow.modelData.year) : "—"); font.pixelSize: 12; color: Theme.textMuted }
                                    Label { Layout.preferredWidth: 62; text: tableRow.modelData.rating != null ? "★ " + Number(tableRow.modelData.rating).toFixed(1) : "—"; font.pixelSize: 13; font.bold: true; color: page.accent }
                                    Item { Layout.preferredWidth: 72; Layout.preferredHeight: 24; PillTag { anchors.verticalCenter: parent.verticalCenter; width: Math.min(parent.width, implicitWidth); text: tableRow.modelData.statusLabel || page.kindLabel(tableRow.modelData) || "—" } }
                                    RowLayout {
                                        Layout.preferredWidth: 108; spacing: 6; Item { Layout.fillWidth: true }
                                        LiquidGlassButton { compact: true; variant: "accent"; text: qsTr("搜源"); onClicked: page.findSources(tableRow.modelData.title) }
                                        LiquidGlassButton { compact: true; variant: "orb"; selected: page.isFav(tableRow.modelData); iconName: selected ? "heartFilled" : "heart"; accessibleName: selected ? qsTr("取消收藏") : qsTr("收藏作品"); onClicked: page.toggleFavorite(tableRow.modelData) }
                                    }
                                }
                            }
                        }
                    }
                }
                Item { Layout.fillHeight: true; visible: page.rows.length === 0 }
                LiquidGlassButton { text: qsTr("加载更多"); visible: page.presenter.hasMore; enabled: !page.presenter.listBusy; onClicked: page.presenter.more() }
            }
        }
        Flickable {
            id: dossier; Layout.fillWidth: true; Layout.fillHeight: true; visible: page.detailOpen
            clip: true; contentWidth: width; contentHeight: dossierCol.implicitHeight + 16; boundsBehavior: Flickable.StopAtBounds; ScrollBar.vertical: ScrollBar {}
            ColumnLayout {
                id: dossierCol; width: Math.max(0, dossier.width - 12); spacing: 18
                RowLayout {
                    Layout.fillWidth: true; spacing: 10
                    LiquidGlassButton { text: qsTr("返回"); iconName: "back"; compact: true; onClicked: page.back() }
                    Caption { text: page.isPerson(page.detailItem) ? qsTr("人物档案") : qsTr("作品档案") }
                    BusyIndicator { running: page.detailOpen && (page.presenter.detailBusy || page.loadingSections.length > 0); visible: running; implicitWidth: 22; implicitHeight: 22 }
                }
                RowLayout {
                    Layout.fillWidth: true; visible: !!page.presenter.detailError && !page.presenter.detailBusy; spacing: 8
                    Caption { Layout.fillWidth: true; wrapMode: Text.Wrap; color: Theme.errorFg; text: page.presenter.detailError }
                    LiquidGlassButton { compact: true; text: qsTr("重试读取"); onClicked: page.presenter.open(page.seed.key, true) }
                }
                LiquidGlassPanel {
                    visible: page.isPerson(page.detailItem); Layout.fillWidth: true; tier: "slab"; radius: 22; implicitHeight: personRow.implicitHeight + 44
                    RowLayout {
                        id: personRow; anchors.fill: parent; anchors.margins: 22; spacing: 22
                        AvatarCircle { Layout.alignment: Qt.AlignTop; size: 116; source: page.detailItem.imageUrl || page.detailItem.posterUrl || ""; fallback: page.detailItem.name || page.detailItem.title || "?" }
                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 8
                            RowLayout {
                                Layout.fillWidth: true; spacing: 8
                                PillTag { text: page.detailItem.role || page.detailItem.knownForDepartment || qsTr("演职人员") }
                                Item { Layout.fillWidth: true }
                                LiquidGlassButton { compact: true; iconName: "back"; text: qsTr("返回原作品"); onClicked: page.back() }
                            }
                            RowLayout {
                                Layout.fillWidth: true; spacing: 10
                                Label { text: page.detailItem.name || page.detailItem.title || qsTr("人物档案"); font.pixelSize: 24; font.bold: true; color: Theme.textPrimary }
                                Label { visible: !!text; text: page.detailItem.originalName || page.detailItem.originalTitle || ""; font.pixelSize: 14; color: Theme.textMuted; elide: Text.ElideRight; Layout.fillWidth: true }
                            }
                            Caption { Layout.fillWidth: true; readonly property string birthInfo: [page.detailItem.birthPlace || page.detailItem.placeOfBirth, page.detailItem.birthday].map(v => String(v || "").trim()).filter(Boolean).join("  ·  "); visible: !!birthInfo; text: birthInfo }
                            DossierOverview { summary: page.dossierData.person?.biography || page.dossierData.overview || page.seed.biography || page.seed.overview || ""; fallback: qsTr("暂无人物简介") }
                        }
                    }
                }
                RowLayout {
                    visible: !page.isPerson(page.detailItem); Layout.fillWidth: true; spacing: 26
                    ColumnLayout {
                        Layout.preferredWidth: 260; Layout.alignment: Qt.AlignTop; spacing: 10
                        Rectangle {
                            Layout.preferredWidth: 260; Layout.preferredHeight: 390; radius: 18; clip: true; color: Theme.cardBg; border.width: 1; border.color: Theme.borderDefault
                            Image { id: workPoster; anchors.fill: parent; source: page.detailItem.posterUrl || page.detailItem.imageUrl || page.backdrop; fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(520, 780) }
                            Label { anchors.centerIn: parent; width: 220; visible: workPoster.status !== Image.Ready; text: page.detailItem.title || ""; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.Wrap; font.pixelSize: 16; font.bold: true; color: Theme.textSecondary }
                            Rectangle { visible: page.detailItem.rating != null; anchors.top: parent.top; anchors.right: parent.right; anchors.margins: 10; height: 24; width: posterRating.implicitWidth + 16; radius: 12; color: "#BA080A0F"; border.width: 1; border.color: Theme.white(0.16); Label { id: posterRating; anchors.centerIn: parent; text: "★ " + Number(page.detailItem.rating || 0).toFixed(1); font.pixelSize: 12; font.bold: true; color: "#F5C66D" } }
                            Rectangle { visible: page.largeImages.length > 0 && posterHover.hovered; anchors.bottom: parent.bottom; anchors.right: parent.right; anchors.margins: 10; height: 24; width: zoomLbl.implicitWidth + 16; radius: 12; color: "#C8080A0F"; Label { id: zoomLbl; anchors.centerIn: parent; text: qsTr("查看大图"); font.pixelSize: 11; color: "#FFFFFF" } }
                            HoverHandler { id: posterHover; cursorShape: page.largeImages.length > 0 ? Qt.PointingHandCursor : Qt.ArrowCursor }
                            TapHandler { enabled: page.largeImages.length > 0; onTapped: { lightbox.index = 0; lightbox.open() } }
                        }
                        LiquidGlassButton { Layout.fillWidth: true; variant: "accent"; iconName: "search"; text: qsTr("全站搜索片源"); visible: !!page.detailItem.title; onClicked: page.findSources(page.detailItem.title) }
                        LiquidGlassButton { Layout.fillWidth: true; variant: "secondary"; text: qsTr("使用原名搜源"); visible: !!(page.detailItem.originalTitle && page.detailItem.originalTitle !== page.detailItem.title); onClicked: page.findSources(page.detailItem.originalTitle) }
                        LiquidGlassButton { Layout.fillWidth: true; variant: "secondary"; selected: page.isFav(page.detailItem); iconName: selected ? "heartFilled" : "heart"; text: selected ? qsTr("已收藏作品") : qsTr("收藏作品档案"); visible: !!page.detailItem.title; onClicked: page.toggleFavorite(page.detailItem) }
                    }
                    ColumnLayout {
                        Layout.fillWidth: true; Layout.alignment: Qt.AlignTop; spacing: 14
                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 6
                            Label { visible: !!text; text: page.detailItem.originalTitle || ""; font.pixelSize: 13; color: Theme.textMuted; Layout.fillWidth: true; wrapMode: Text.Wrap }
                            Label { Layout.fillWidth: true; font.pixelSize: 28; font.bold: true; color: Theme.textPrimary; wrapMode: Text.Wrap; text: page.detailItem.title || qsTr("作品档案") }
                            Flow {
                                Layout.fillWidth: true; spacing: 6
                                Repeater {
                                    model: [page.kindLabel(page.detailItem)].concat(page.dossierData.genres || []).filter(Boolean)
                                    delegate: PillTag { id: gTag; required property string modelData; text: gTag.modelData; fgColor: Theme.textSecondary; rimColor: Theme.borderSubtle }
                                }
                            }
                        }
                        LiquidGlassPanel {
                            Layout.fillWidth: true; tier: "slab"; radius: 22; implicitHeight: kvCol.implicitHeight + 36
                            ColumnLayout {
                                id: kvCol; anchors.fill: parent; anchors.margins: 18; spacing: 14
                                DossierOverview { summary: page.dossierData.overview || page.seed.overview || page.seed.synopsis || ""; fallback: qsTr("该作品暂无剧情简介，仍可直接点击左侧全站搜源。") }
                                GridLayout {
                                    id: kvGrid; Layout.fillWidth: true; columns: 2; columnSpacing: 18; rowSpacing: 10
                                    readonly property var kvRows: [
                                        [qsTr("评分"), page.detailItem.rating != null ? "★ " + Number(page.detailItem.rating).toFixed(1) : page.presenter.detailBusy ? "—" : qsTr("暂无评分")],
                                        [qsTr("年份 / 开播日"), String(page.dossierData.airDate || page.detailItem.airDate || page.detailItem.year || "—")],
                                        [qsTr("类型 / 地区"), (page.dossierData.genres || []).join(" / ") || page.kindLabel(page.detailItem) || "—"],
                                        [qsTr("片长 / 季数或排名"), page.dossierData.runtimeMs ? qsTr("%1 分钟").arg(Math.round(page.dossierData.runtimeMs / 60000))
                                            : page.dossierData.seasons?.length ? qsTr("共 %1 季").arg(page.dossierData.seasons.length)
                                            : (page.dossierData.rank || page.detailItem.rank) ? qsTr("排名 #%1").arg(page.dossierData.rank || page.detailItem.rank) : "—"]
                                    ]
                                    Repeater {
                                        model: kvGrid.kvRows
                                        delegate: ColumnLayout { id: kv; required property var modelData; Layout.fillWidth: true; spacing: 2; Label { text: kv.modelData[0]; font.pixelSize: 11; color: Theme.textMuted } Label { text: kv.modelData[1]; font.pixelSize: 13; font.weight: Font.DemiBold; color: Theme.textPrimary; elide: Text.ElideRight; Layout.fillWidth: true } }
                                    }
                                }
                            }
                        }
                        Caption { Layout.fillWidth: true; wrapMode: Text.Wrap; visible: !!page.dossierData.partialErrors?.length; text: qsTr("部分关联资料暂时无法加载") }
                        SectionHead { text: qsTr("剧照与预告"); hint: qsTr("点击剧照可在灯箱放大浏览"); visible: page.stills.length > 0 || !!(page.dossierData.trailers?.length) }
                        ListView {
                            Layout.fillWidth: true; Layout.preferredHeight: 120; visible: page.stills.length > 0 || !!(page.dossierData.trailers?.length)
                            orientation: ListView.Horizontal; spacing: 10; clip: true; reuseItems: true; cacheBuffer: 220
                            model: (page.dossierData.trailers || []).map(t => ({isTrailer: true, url: page.backdrop, link: t.url || "", caption: t.name || qsTr("预告片")})).concat(page.stills.map(s => ({isTrailer: false, url: s, link: "", caption: ""})))
                            delegate: AbstractButton {
                                id: mediaItem; required property var modelData; width: 204; height: 115; hoverEnabled: true
                                onClicked: { if (mediaItem.modelData.isTrailer && mediaItem.modelData.link) Qt.openUrlExternally(mediaItem.modelData.link); else { lightbox.index = Math.max(0, page.largeImages.indexOf(mediaItem.modelData.url)); lightbox.open() } }
                                background: Rectangle {
                                    radius: 14; clip: true; color: "#12141A"; border.width: 1; border.color: mediaItem.hovered ? Theme.accentRim : Theme.borderSubtle
                                    Image { anchors.fill: parent; source: mediaItem.modelData.url; fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; sourceSize: Qt.size(408, 230) }
                                    PillTag { anchors.top: parent.top; anchors.left: parent.left; anchors.margins: 8; text: mediaItem.modelData.isTrailer ? qsTr("▶ 预告片") : qsTr("剧照"); bgColor: mediaItem.modelData.isTrailer ? Theme.accentSolid : "#BA080A0F"; fgColor: mediaItem.modelData.isTrailer ? Theme.accentInverseInk : "#FFFFFF" }
                                    Rectangle {
                                        visible: !!mediaItem.modelData.caption; anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; height: 28
                                        gradient: Gradient { GradientStop { position: 0.0; color: "transparent" } GradientStop { position: 1.0; color: "#CC08090D" } }
                                        Label { anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.margins: 8; text: mediaItem.modelData.caption; font.pixelSize: 11; color: "#FFFFFF"; elide: Text.ElideRight }
                                    }
                                }
                            }
                        }
                    }
                }
                ColumnLayout {
                    Layout.fillWidth: true; Layout.leftMargin: page.isPerson(page.detailItem) ? 0 : 286; spacing: 10
                    visible: page.credits.length > 0 || page.creditsLoading
                    SectionHead { text: page.anime ? qsTr("角色与声优") : qsTr("演职人员") }
                    SkeletonGrid { visible: page.creditsLoading && page.credits.length === 0; columns: 5; count: 5; blockWidth: 68; blockHeight: 68; blockRadius: 34; columnSpacing: 46 }
                    ListView {
                        Layout.fillWidth: true; Layout.preferredHeight: 124; visible: page.credits.length > 0
                        orientation: ListView.Horizontal; spacing: 10; clip: true; reuseItems: true; cacheBuffer: 220; model: visible ? page.credits : []
                        delegate: AbstractButton {
                            id: chip; required property var modelData; width: 104; height: 120; hoverEnabled: true; onClicked: page.openEntry(chip.modelData.person)
                            background: Rectangle { radius: 16; color: chip.hovered ? Theme.cardHoverBg : "transparent" }
                            contentItem: ColumnLayout {
                                spacing: 4
                                AvatarCircle { Layout.alignment: Qt.AlignHCenter; size: 68; source: chip.modelData.person?.imageUrl || ""; fallback: chip.modelData.person?.name || "?" }
                                Label { Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; text: chip.modelData.person?.name || ""; font.pixelSize: 12; font.weight: Font.DemiBold; color: Theme.textPrimary; elide: Text.ElideRight }
                                Label { Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; text: chip.modelData.character || chip.modelData.role || chip.modelData.relation || ""; font.pixelSize: 11; color: Theme.textMuted; elide: Text.ElideRight }
                            }
                        }
                    }
                }
                SectionHead { text: qsTr("关联作品"); visible: page.relatedLoading && page.relatedSections.length === 0 }
                SkeletonGrid { visible: page.relatedLoading && page.relatedSections.length === 0; columns: 5; count: 5; blockWidth: 136; blockHeight: 218 }
                Repeater {
                    model: page.detailOpen ? page.relatedSections : []
                    delegate: ColumnLayout {
                        id: relSec; required property var modelData; Layout.fillWidth: true; spacing: 10
                        SectionHead { text: relSec.modelData.label + "（" + relSec.modelData.entries.length + "）" }
                        ListView {
                            Layout.fillWidth: true; Layout.preferredHeight: 226; orientation: ListView.Horizontal; reuseItems: true; cacheBuffer: 260; clip: true; spacing: 12; model: relSec.modelData.entries
                            delegate: PosterCard { id: relCard; required property var modelData; width: 136; height: 218; entry: relCard.modelData; detail: relCard.modelData.relation || page.metadata(relCard.modelData) }
                        }
                    }
                }
            }
        }
    }
    Dialog {
        id: lightbox
        property int index: 0
        function step(delta) { if (page.largeImages.length) index = (index + delta + page.largeImages.length) % page.largeImages.length }
        width: Math.min(860, (parent?.width || 920) - 48); height: Math.min(Math.round(width * 9 / 16) + 128, (parent?.height || 700) - 40)
        padding: 18; anchors.centerIn: Overlay.overlay; modal: true; background: LiquidGlassPanel { tier: "slab"; radius: 24 }
        Shortcut { enabled: lightbox.visible; sequence: "Left"; onActivated: lightbox.step(-1) }
        Shortcut { enabled: lightbox.visible; sequence: "Right"; onActivated: lightbox.step(1) }
        contentItem: ColumnLayout {
            spacing: 12
            RowLayout {
                Layout.fillWidth: true; spacing: 8
                Title { Layout.fillWidth: true; font.pixelSize: 16; text: page.detailItem.title || page.detailItem.name || qsTr("大图预览"); elide: Text.ElideRight }
                PillTag { text: lightbox.index === 0 && page.backdrop === page.largeImages[0] ? qsTr("背景海报") : qsTr("剧照") }
                Caption { text: (lightbox.index + 1) + " / " + page.largeImages.length }
                LiquidGlassButton { variant: "orb"; compact: true; iconName: "close"; accessibleName: qsTr("关闭"); onClicked: lightbox.close() }
            }
            Rectangle {
                Layout.fillWidth: true; Layout.fillHeight: true; radius: 18; clip: true; color: "#06070A"
                Image { anchors.fill: parent; fillMode: Image.PreserveAspectFit; source: lightbox.visible ? (page.largeImages[lightbox.index] || "") : ""; asynchronous: true; cache: true; sourceSize: Qt.size(1440, 810) }
                LiquidGlassButton { anchors.left: parent.left; anchors.leftMargin: 12; anchors.verticalCenter: parent.verticalCenter; visible: page.largeImages.length > 1; variant: "orb"; forceDark: true; iconName: "back"; accessibleName: qsTr("上一张"); onClicked: lightbox.step(-1) }
                LiquidGlassButton { anchors.right: parent.right; anchors.rightMargin: 12; anchors.verticalCenter: parent.verticalCenter; visible: page.largeImages.length > 1; variant: "orb"; forceDark: true; iconName: "forward"; accessibleName: qsTr("下一张"); onClicked: lightbox.step(1) }
            }
            RowLayout { Layout.fillWidth: true; spacing: 8; LiquidGlassButton { compact: true; text: qsTr("上一张"); enabled: page.largeImages.length > 1; onClicked: lightbox.step(-1) } LiquidGlassButton { compact: true; text: qsTr("下一张"); enabled: page.largeImages.length > 1; onClicked: lightbox.step(1) } Item { Layout.fillWidth: true } LiquidGlassButton { variant: "accent"; iconName: "search"; visible: !!page.detailItem.title && !page.isPerson(page.detailItem); text: qsTr("全站搜索正片片源"); onClicked: { lightbox.close(); page.findSources(page.detailItem.title) } } }
        }
    }
}
