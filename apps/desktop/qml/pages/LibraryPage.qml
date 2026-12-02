pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: libraryPage

    signal openDetail(var item)
    signal playLocalFile(string title, string fileUrl)
    signal openAccountsRequested()
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property Item backdropSource: null
    property var favoritesList: []
    property var localRecentFiles: []
    property var mountsList: []
    property bool addingMount: false
    property string newMountType: "AList"
    property string mountError: ""
    property string expandedMountId: ""
    property string favSearchQuery: ""
    property string favSiteFilter: ""
    property string favSortMode: "recent" // "recent" | "title"

    readonly property bool isWide: workbenchGrid.width >= 820
    readonly property var availableFavSites: {
        var seen = {}, list = []
        for (var i = 0; i < favoritesList.length; ++i) {
            var sk = String((favoritesList[i] && favoritesList[i].siteKey) || "").trim()
            if (sk.length > 0 && !seen[sk]) { seen[sk] = true; list.push(sk) }
        }
        return list
    }
    readonly property var filteredFavorites: {
        var q = String(favSearchQuery || "").trim().toLowerCase(), site = String(favSiteFilter || ""), list = []
        for (var i = 0; i < favoritesList.length; ++i) {
            var item = favoritesList[i]
            if (!item) continue
            if (site.length > 0 && String(item.siteKey || "") !== site) continue
            if (q.length > 0) {
                if (String(item.title || "").toLowerCase().indexOf(q) < 0 && String(item.siteKey || "").toLowerCase().indexOf(q) < 0) continue
            }
            list.push(item)
        }
        if (favSortMode === "title") list.sort(function(a, b) { return String(a.title || "").localeCompare(String(b.title || "")) })
        return list
    }

    TextEdit { id: clipboardHelper; visible: false }

    function invokeHostToast(host: var, msg: string): void {
        if (host && typeof host["showToast"] === "function") host["showToast"](msg)
    }

    function notifyHost(msg) { invokeHostToast(Window.window, String(msg || "")) }

    function copyToClipboard(textVal, okMessage) {
        clipboardHelper.text = String(textVal || "")
        clipboardHelper.selectAll(); clipboardHelper.copy()
        notifyHost(okMessage)
    }

    function cycleFavSiteFilter() {
        var sites = availableFavSites
        if (sites.length === 0) { favSiteFilter = ""; return }
        if (favSiteFilter.length === 0) { favSiteFilter = sites[0]; return }
        var idx = sites.indexOf(favSiteFilter)
        favSiteFilter = (idx >= 0 && idx + 1 < sites.length) ? sites[idx + 1] : ""
    }

    function extractTitle(urlStr) {
        var parts = String(urlStr || "").replace(/\\/g, "/").split("/")
        return parts.length > 0 ? parts[parts.length - 1] : String(urlStr || "")
    }

    function loadPersistedLists() {
        try {
            var rawRecent = JSON.parse(CoreBridge.getSetting("desktop_local_recent_v1", "[]"))
            if (Array.isArray(rawRecent)) localRecentFiles = rawRecent
        } catch (e) { localRecentFiles = [] }
        try {
            var rawMounts = JSON.parse(CoreBridge.getSetting("desktop_mounts_v1", "[]"))
            if (Array.isArray(rawMounts)) mountsList = rawMounts
        } catch (e2) { mountsList = [] }
    }

    function saveLocalRecent(nextList) {
        localRecentFiles = nextList
        CoreBridge.setSetting("desktop_local_recent_v1", JSON.stringify(nextList))
    }

    function clearLocalRecent() { saveLocalRecent([]); notifyHost("已清空本地最近播放记录") }

    function saveMounts(nextList) {
        mountsList = nextList
        CoreBridge.setSetting("desktop_mounts_v1", JSON.stringify(nextList))
    }

    function addMount(nameText, typeText, urlText) {
        var nm = String(nameText || "").trim(), ep = String(urlText || "").trim()
        if (nm.length === 0) { mountError = "请输入挂载名称（如 客厅群晖 NAS 或 个人 AList）"; return }
        var lower = ep.toLowerCase()
        if (lower.indexOf("http://") !== 0 && lower.indexOf("https://") !== 0 && lower.indexOf("dav://") !== 0 && lower.indexOf("davs://") !== 0) {
            mountError = "请输入有效的 http://、https:// 或 dav:// 挂载地址"; return
        }
        mountError = ""
        var newId = "mnt_" + Date.now()
        var next = [{ id: newId, name: nm, type: String(typeText || "AList"), url: ep, status: "已配置" }]
        for (var i = 0; i < mountsList.length; ++i) if (String(mountsList[i].url || "") !== ep) next.push(mountsList[i])
        saveMounts(next); addingMount = false; expandedMountId = newId
        notifyHost("已添加 " + typeText + " 挂载「" + nm + "」")
    }

    function removeMount(index) {
        if (index < 0 || index >= mountsList.length) return
        var removed = mountsList[index] || {}, removedId = String(removed.id || ""), removedName = String(removed.name || ""), next = []
        for (var i = 0; i < mountsList.length; ++i) if (i !== index) next.push(mountsList[i])
        if (expandedMountId === removedId) expandedMountId = ""
        saveMounts(next); notifyHost("已移除挂载「" + removedName + "」")
    }

    function removeLocalRecent(index) {
        if (index < 0 || index >= localRecentFiles.length) return
        var next = []
        for (var i = 0; i < localRecentFiles.length; ++i) if (i !== index) next.push(localRecentFiles[i])
        saveLocalRecent(next)
    }

    function refreshFavorites() {
        var raw = CoreBridge.listFavorites(100) || [], mapped = []
        for (var i = 0; i < raw.length; ++i) {
            var f = raw[i], mk = f.media_key || {}, rem = f.remarks ? String(f.remarks) : "已收藏"
            mapped.push({
                id: String(mk.item_id || ""), itemId: String(mk.item_id || ""), siteKey: String(mk.site_key || ""),
                configId: String(mk.config_id || "desktop-active-config"), title: String(f.title || "未命名影片"),
                subtitle: String(mk.site_key || "本地") + " · " + rem, badge: rem,
                posterUrl: f.poster_url ? String(f.poster_url) : "", url: ""
            })
        }
        favoritesList = mapped
        if (favSiteFilter.length > 0 && availableFavSites.indexOf(favSiteFilter) < 0) favSiteFilter = ""
    }

    Component.onCompleted: { loadPersistedLists(); refreshFavorites() }
    onVisibleChanged: { if (visible) refreshFavorites(); else ambientHoverChanged("") }

    FileDialog {
        id: localFileDialog
        title: "选择本地视频文件直接播放"
        nameFilters: ["视频文件 (*.mp4 *.mkv *.mov *.avi *.webm *.ts *.flv *.m3u8)", "所有文件 (*)"]
        onAccepted: {
            var fileUrl = selectedFile.toString(), title = libraryPage.extractTitle(fileUrl), next = [{ name: title, path: fileUrl }]
            for (var i = 0; i < libraryPage.localRecentFiles.length && next.length < 20; ++i) {
                if (libraryPage.localRecentFiles[i].path !== fileUrl) next.push(libraryPage.localRecentFiles[i])
            }
            libraryPage.saveLocalRecent(next); libraryPage.playLocalFile(title, fileUrl)
        }
    }

    Flickable {
        id: viewport
        width: Math.min(1212, parent.width)
        anchors { horizontalCenter: parent.horizontalCenter; top: parent.top; bottom: parent.bottom }
        contentWidth: width; contentHeight: workbenchGrid.y + workbenchGrid.implicitHeight + 48
        clip: true; boundsBehavior: Flickable.StopAtBounds; ScrollBar.vertical: CatalogScrollBar {}

        GridLayout {
            id: workbenchGrid
            y: 28; width: Math.min(1180, viewport.width); x: Math.round(Math.max(0, (viewport.width - width) / 2))
            columns: libraryPage.isWide ? 2 : 1; columnSpacing: 24; rowSpacing: 24

            // Left 7 cols: Favorites Workbench (Unified Hairline + Light GlassSurface)
            Item {
                Layout.fillWidth: true; Layout.preferredWidth: libraryPage.isWide ? 7 : 1
                Layout.preferredHeight: favoritesCol.implicitHeight + 40; Layout.alignment: Qt.AlignTop
                GlassSurface { anchors.fill: parent; variant: "surface"; radius: Theme.radiusXl; backdropSource: libraryPage.backdropSource }

                ColumnLayout {
                    id: favoritesCol
                    anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 20; rightMargin: 20 }
                    spacing: 14

                    HairlineSectionHeader {
                        Layout.fillWidth: true
                        title: "收藏片单 · " + libraryPage.favoritesList.length
                        subtitle: "点击卡片查看详情与多站比源，右键打开快捷操作"
                        showBottomLine: true
                        CinemaPillButton {
                            visible: libraryPage.availableFavSites.length > 0
                            variant: libraryPage.favSiteFilter.length > 0 ? "primary" : "glass"
                            buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource
                            iconName: "filter"; iconSize: 12
                            text: libraryPage.favSiteFilter.length > 0 ? libraryPage.favSiteFilter : "全部站源"
                            onClicked: libraryPage.cycleFavSiteFilter()
                        }
                        CinemaPillButton {
                            variant: "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource
                            iconName: "sliders"; iconSize: 12; active: libraryPage.favSortMode === "title"
                            text: libraryPage.favSortMode === "title" ? "按名称" : "最近收藏"
                            onClicked: libraryPage.favSortMode = libraryPage.favSortMode === "recent" ? "title" : "recent"
                        }
                    }

                    LibInput {
                        id: favSearchField
                        visible: libraryPage.favoritesList.length > 0; Layout.fillWidth: true
                        leftPadding: 34; rightPadding: favSearchField.text.length > 0 ? 32 : 12
                        placeholderText: "按片名或站源过滤收藏…"
                        onTextChanged: libraryPage.favSearchQuery = text
                        IrisIcon { anchors { left: parent.left; leftMargin: 11; verticalCenter: parent.verticalCenter } name: "search"; size: 14; color: favSearchField.activeFocus ? Theme.accent : Theme.tx3 }
                        CinemaPillButton {
                            visible: favSearchField.text.length > 0; anchors { right: parent.right; rightMargin: 4; verticalCenter: parent.verticalCenter }
                            variant: "circle"; buttonHeight: 26; iconName: "x"; iconSize: 12; backdropSource: libraryPage.backdropSource
                            Accessible.name: "清空收藏搜索"; onClicked: favSearchField.text = ""
                        }
                    }

                    Item {
                        visible: libraryPage.filteredFavorites.length === 0; Layout.fillWidth: true; Layout.preferredHeight: emptyFavCol.implicitHeight + 56
                        ColumnLayout {
                            id: emptyFavCol; anchors.centerIn: parent; width: Math.max(0, parent.width - 32); spacing: 8
                            IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "heart"; size: 24; color: Theme.tx3 }
                            Text { Layout.alignment: Qt.AlignHCenter; text: libraryPage.favoritesList.length === 0 ? "暂无收藏" : "未找到匹配的收藏影片"; color: Theme.tx; font.pixelSize: Theme.fontBody; font.weight: Font.DemiBold }
                            Text {
                                Layout.fillWidth: true; color: Theme.tx3; font.pixelSize: Theme.fontCaption; wrapMode: Text.Wrap; horizontalAlignment: Text.AlignHCenter
                                text: libraryPage.favoritesList.length === 0 ? "在影片详情中加入片单，收藏的影片会显示在这里。" : "尝试更换搜索关键词或重置站源筛选。"
                            }
                        }
                    }

                    Item {
                        id: posterGridHost
                        visible: libraryPage.filteredFavorites.length > 0
                        Layout.fillWidth: true
                        readonly property real maxViewportHeight: Math.max(380, viewport.height - 210)
                        Layout.preferredHeight: libraryPage.filteredFavorites.length === 0
                            ? 0
                            : Math.min(Math.max(posterGrid.cellHeight, posterGrid.contentHeight), maxViewportHeight)
                        clip: true

                        GridView {
                            id: posterGrid
                            anchors { fill: parent; rightMargin: -gap }
                            clip: true
                            cacheBuffer: 360
                            interactive: contentHeight > height
                            boundsBehavior: Flickable.StopAtBounds
                            ScrollBar.vertical: CatalogScrollBar {}

                            readonly property int gap: 18
                            readonly property int columns: libraryPage.isWide
                                ? Math.max(3, Math.min(4, Math.floor((width + gap) / 165)))
                                : Math.max(2, Math.floor((width + gap) / 165))
                            cellWidth: Math.max(100, Math.floor(width / columns))
                            cellHeight: Math.round(Math.max(80, cellWidth - gap) * 1.5) + 34 + 22
                            model: libraryPage.filteredFavorites

                            delegate: Item {
                                id: favoriteCard
                                required property var modelData
                                property bool cardHovered: false
                                width: posterGrid.cellWidth
                                height: posterGrid.cellHeight

                                MediaPosterCard {
                                    id: posterCard
                                    width: Math.max(80, favoriteCard.width - posterGrid.gap)
                                    cornerRadius: 12
                                    cleanStyle: true
                                    posterSource: favoriteCard.modelData.posterUrl ? CoreBridge.posterImageUrl(favoriteCard.modelData.posterUrl) : ""
                                    title: favoriteCard.modelData.title
                                    subtitle: favoriteCard.modelData.subtitle
                                    siteName: favoriteCard.modelData.siteKey
                                    badgeText: favoriteCard.modelData.badge
                                    onHoveredChanged: function(hovered) {
                                        favoriteCard.cardHovered = hovered
                                        libraryPage.ambientHoverChanged(hovered ? favoriteCard.modelData.posterUrl : "")
                                    }
                                    onClicked: libraryPage.openDetail(favoriteCard.modelData)
                                    onContextMenuRequested: function(gx, gy) { libraryPage.contextMenuRequested(favoriteCard.modelData, gx, gy) }
                                }

                                Button {
                                    id: removeFavorite
                                    anchors { top: posterCard.top; right: posterCard.right; margins: 8 }
                                    z: 5
                                    width: 28
                                    height: 28
                                    padding: 0
                                    hoverEnabled: true
                                    opacity: (favoriteCard.cardHovered || hovered || activeFocus) ? 1.0 : 0.68
                                    ToolTip.visible: hovered
                                    ToolTip.text: "移出片单"
                                    Accessible.name: "移出片单"
                                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                                    Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                                    background: Rectangle {
                                        radius: 14
                                        color: removeFavorite.down ? "#CC14161F" : (removeFavorite.hovered ? "#B814161F" : "#8C0A0C12")
                                        border.width: 1
                                        border.color: removeFavorite.visualFocus ? Theme.accent : "#2EFFFFFF"
                                    }
                                    contentItem: IrisIcon {
                                        anchors.centerIn: parent
                                        name: "trash"
                                        size: 13
                                        color: "#F5F7FC"
                                    }
                                    onClicked: {
                                        var item = favoriteCard.modelData
                                        CoreBridge.toggleFavorite({ configId: item.configId, siteKey: item.siteKey, itemId: item.itemId, title: item.title })
                                        libraryPage.refreshFavorites()
                                        libraryPage.notifyHost("已从片单移除「" + item.title + "」")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Right 5 cols: NAS/Cloud Mounts + Local Media (Unified Hairline + Light GlassSurface)
            ColumnLayout {
                id: sourcesCol
                Layout.fillWidth: true; Layout.preferredWidth: libraryPage.isWide ? 5 : 1; Layout.alignment: Qt.AlignTop; spacing: 20

                Item {
                    Layout.fillWidth: true; Layout.preferredHeight: mountsCardCol.implicitHeight + 40
                    GlassSurface { anchors.fill: parent; variant: "surface"; radius: Theme.radiusXl; backdropSource: libraryPage.backdropSource }

                    ColumnLayout {
                        id: mountsCardCol
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 20; rightMargin: 20 }
                        spacing: 0

                        HairlineSectionHeader {
                            Layout.fillWidth: true; Layout.bottomMargin: 6
                            title: "NAS 与网盘挂载"; subtitle: "AList / WebDAV 远程片源目录"; showBottomLine: true
                            CinemaPillButton {
                                variant: "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource
                                iconName: libraryPage.addingMount ? "x" : "plus"; iconSize: 12; active: libraryPage.addingMount
                                text: libraryPage.addingMount ? "取消" : "添加挂载"
                                onClicked: { libraryPage.addingMount = !libraryPage.addingMount; libraryPage.mountError = "" }
                            }
                            CinemaPillButton {
                                variant: "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource
                                iconName: "shield"; iconSize: 12; text: "凭据管理"; onClicked: libraryPage.openAccountsRequested()
                            }
                        }

                        Rectangle {
                            visible: libraryPage.addingMount; Layout.fillWidth: true; Layout.topMargin: 10; Layout.bottomMargin: 10
                            Layout.preferredHeight: mountFormCol.implicitHeight + 24; radius: Theme.radiusLg; color: Theme.surfaceWell; border.width: 1; border.color: Theme.line2

                            ColumnLayout {
                                id: mountFormCol
                                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 14 }
                                spacing: 10

                                RowLayout {
                                    Layout.fillWidth: true; spacing: 8
                                    CinemaPillButton { variant: libraryPage.newMountType === "AList" ? "primary" : "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource; text: "AList"; onClicked: libraryPage.newMountType = "AList" }
                                    CinemaPillButton { variant: libraryPage.newMountType === "WebDAV" ? "primary" : "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource; text: "WebDAV"; onClicked: libraryPage.newMountType = "WebDAV" }
                                    Item { Layout.fillWidth: true }
                                }

                                LibInput { id: mountNameField; Layout.fillWidth: true; fieldFill: Theme.bgElev; placeholderText: "挂载名称（如 客厅群晖 NAS / 家庭 AList）" }
                                LibInput {
                                    id: mountUrlField; Layout.fillWidth: true; fieldFill: Theme.bgElev
                                    placeholderText: libraryPage.newMountType === "AList" ? "AList 地址（如 http://192.168.1.10:5244）" : "WebDAV 地址（如 https://nas.local/dav）"
                                    onAccepted: {
                                        libraryPage.addMount(mountNameField.text, libraryPage.newMountType, mountUrlField.text)
                                        if (libraryPage.mountError.length === 0) { mountNameField.text = ""; mountUrlField.text = "" }
                                    }
                                }

                                Text { visible: libraryPage.mountError.length > 0; Layout.fillWidth: true; text: libraryPage.mountError; color: Theme.err; font.pixelSize: Theme.fontCaption; wrapMode: Text.Wrap }

                                RowLayout {
                                    Layout.fillWidth: true; Item { Layout.fillWidth: true }
                                    CinemaPillButton {
                                        variant: "primary"; buttonHeight: 32; fontSize: Theme.fontCaption; iconName: "check"; iconSize: 13; text: "保存挂载"
                                        onClicked: {
                                            libraryPage.addMount(mountNameField.text, libraryPage.newMountType, mountUrlField.text)
                                            if (libraryPage.mountError.length === 0) { mountNameField.text = ""; mountUrlField.text = "" }
                                        }
                                    }
                                }
                            }
                        }

                        HairlineRow {
                            visible: libraryPage.mountsList.length === 0; Layout.fillWidth: true; clickable: false; showDivider: false; iconName: "hdd"; iconSize: 16
                            title: "尚未配置远程挂载"; subtitle: "点击右上角「添加挂载」配置 AList 或 WebDAV 目录，密钥可在「凭据管理」中加密保存。"
                        }

                        Repeater {
                            model: libraryPage.mountsList
                            delegate: ColumnLayout {
                                id: mountBlock
                                required property var modelData
                                required property int index
                                readonly property string mountId: String(modelData.id || ("idx_" + index))
                                readonly property bool expanded: libraryPage.expandedMountId === mountId
                                Layout.fillWidth: true; spacing: 0

                                HairlineRow {
                                    Layout.fillWidth: true; clickable: true; highlighted: mountBlock.expanded
                                    showDivider: !mountBlock.expanded && mountBlock.index < libraryPage.mountsList.length - 1; minHeight: 56
                                    iconName: "hdd"; iconSize: 16; iconColor: mountBlock.expanded ? Theme.accent : Theme.tx2
                                    title: String(mountBlock.modelData.name || "未命名挂载")
                                    subtitle: String(mountBlock.modelData.type || "AList") + " · " + String(mountBlock.modelData.url || "")
                                    onClicked: libraryPage.expandedMountId = mountBlock.expanded ? "" : mountBlock.mountId

                                    Text { text: String(mountBlock.modelData.status || "已配置"); color: Theme.ok; font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold; font.features: ({ "tnum": 1 }) }
                                    IrisIcon { name: mountBlock.expanded ? "chevU" : "chevD"; size: 14; color: Theme.tx3 }
                                    CinemaPillButton {
                                        variant: "circle"; buttonHeight: 30; iconName: "trash"; iconSize: 13; backdropSource: libraryPage.backdropSource
                                        ToolTip.visible: hovered; ToolTip.text: "移除挂载"; Accessible.name: "移除挂载"
                                        onClicked: libraryPage.removeMount(mountBlock.index)
                                    }
                                }

                                Rectangle {
                                    visible: mountBlock.expanded; Layout.fillWidth: true; Layout.topMargin: 4; Layout.bottomMargin: 10
                                    Layout.preferredHeight: mountDetailCol.implicitHeight + 20; radius: Theme.radiusMd; color: Theme.surfaceWell; border.width: 1; border.color: Theme.line
                                    ColumnLayout {
                                        id: mountDetailCol
                                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 12 }
                                        spacing: 8
                                        Text { Layout.fillWidth: true; text: "挂载协议：" + String(mountBlock.modelData.type || "AList"); color: Theme.tx2; font.pixelSize: Theme.fontCaption; font.weight: Font.Medium }
                                        Text { Layout.fillWidth: true; text: String(mountBlock.modelData.url || ""); color: Theme.tx; font.pixelSize: Theme.fontCaption; font.family: "Consolas"; wrapMode: Text.WrapAnywhere }
                                        RowLayout {
                                            Layout.fillWidth: true; spacing: 8
                                            CinemaPillButton { variant: "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource; iconName: "link"; iconSize: 12; text: "复制地址"; onClicked: libraryPage.copyToClipboard(mountBlock.modelData.url, "已复制挂载地址") }
                                            CinemaPillButton { variant: "primary"; buttonHeight: 30; fontSize: Theme.fontCaption; iconName: "shield"; iconSize: 12; text: "前往凭据管理"; onClicked: libraryPage.openAccountsRequested() }
                                            Item { Layout.fillWidth: true }
                                        }
                                    }
                                }

                                Rectangle { visible: mountBlock.expanded && mountBlock.index < libraryPage.mountsList.length - 1; Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.line }
                            }
                        }
                    }
                }

                Item {
                    Layout.fillWidth: true; Layout.preferredHeight: localCardCol.implicitHeight + 40
                    GlassSurface { anchors.fill: parent; variant: "surface"; radius: Theme.radiusXl; backdropSource: libraryPage.backdropSource }

                    ColumnLayout {
                        id: localCardCol
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 20; rightMargin: 20 }
                        spacing: 0

                        HairlineSectionHeader {
                            Layout.fillWidth: true; Layout.bottomMargin: 6
                            title: "本地媒体"; subtitle: "直连硬解本机视频文件"; showBottomLine: true
                            CinemaPillButton { visible: libraryPage.localRecentFiles.length > 0; variant: "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource; iconName: "trash"; iconSize: 12; text: "清空最近播放"; onClicked: libraryPage.clearLocalRecent() }
                            CinemaPillButton { variant: "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource; iconName: "folder"; iconSize: 12; text: "选择本地视频"; onClicked: localFileDialog.open() }
                        }

                        HairlineRow {
                            visible: libraryPage.localRecentFiles.length === 0; Layout.fillWidth: true; clickable: true; showDivider: false
                            iconName: "film"; iconSize: 16; title: "选取本机视频文件直接硬解放映"; subtitle: "最近播放的本地文件会自动保留在这里"; showChevron: true
                            onClicked: localFileDialog.open()
                        }

                        Repeater {
                            model: libraryPage.localRecentFiles
                            delegate: HairlineRow {
                                id: localEntry
                                required property var modelData
                                required property int index
                                Layout.fillWidth: true; showDivider: localEntry.index < libraryPage.localRecentFiles.length - 1; minHeight: 56
                                iconName: "film"; iconSize: 16; title: String(localEntry.modelData.name || ""); subtitle: String(localEntry.modelData.path || "")
                                onClicked: libraryPage.playLocalFile(localEntry.modelData.name, localEntry.modelData.path)
                                CinemaPillButton { variant: "glass"; buttonHeight: 30; fontSize: Theme.fontCaption; backdropSource: libraryPage.backdropSource; iconName: "play"; iconSize: 12; text: "播放"; onClicked: libraryPage.playLocalFile(localEntry.modelData.name, localEntry.modelData.path) }
                                CinemaPillButton { variant: "circle"; buttonHeight: 30; iconName: "x"; iconSize: 12; backdropSource: libraryPage.backdropSource; ToolTip.visible: hovered; ToolTip.text: "从列表移除"; Accessible.name: "从列表移除"; onClicked: libraryPage.removeLocalRecent(localEntry.index) }
                            }
                        }
                    }
                }
            }
        }
    }

    component LibInput: TextField {
        id: inputCtrl
        property color fieldFill: Theme.surfaceWell
        implicitHeight: 36; leftPadding: 12; rightPadding: 12; topPadding: 0; bottomPadding: 0
        verticalAlignment: TextInput.AlignVCenter; color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: Theme.fontLabel
        background: Rectangle {
            implicitHeight: 36; radius: Theme.radiusMd; color: inputCtrl.fieldFill
            border.width: 1; border.color: inputCtrl.activeFocus ? Theme.accentLine : Theme.line
        }
    }
}
