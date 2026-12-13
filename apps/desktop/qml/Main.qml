pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs
import Irisoptic.Desktop
import "pages"
import "components"

ApplicationWindow {
    id: window
    required property var bridge; required property var drama; required property var anime
    required property var sources; required property var records; required property var live
    required property var television; required property var playback; required property var cast
    required property var preferences; required property bool smoke
    property int column: 0
    property var overlays: []
    readonly property string overlay: overlays.length ? overlays[overlays.length - 1] : ""
    property string activeRoute: "drama"
    property var routeParams: ({})
    property string breadcrumbTitle: ""
    property Item activeEmbedSlot: null
    property bool full: false
    property int beforeFull: Window.Windowed
    property var past: []; property var future: []
    property string sourceQuery: ""; property string sourceScope: "drama"
    property int settingsSection: 0; property url ambientImage: ""
    property string suggestionQuery: ""; property string tvDigits: ""
    readonly property var names: [qsTr("追剧"), qsTr("追番"), qsTr("直播"), qsTr("电视")]
    readonly property var icons: ["drama", "anime", "live", "tv"]
    readonly property string scope: column === 1 ? "anime" : "drama"
    readonly property bool collapsed: preferences.sideCollapsed
    readonly property bool receiverOn: !!cast.receiver.running
    readonly property var receiverItems: [
        {text: receiverOn ? qsTr("停止监听") : qsTr("开启接收器"), icon: "cast", action: () => cast.setReceiver(!receiverOn)},
        {text: qsTr("投屏连接详情"), icon: "monitor", action: () => castPanel.open()}
    ]
    readonly property bool anyPopup: contextMenu.visible || shortcuts.visible || commandPalette.visible || castPanel.visible || panDialog.visible
    readonly property bool typing: {
        for (let item = activeFocusItem; item; item = item.parent)
            if (item instanceof TextInput || item instanceof TextEdit) return true
        return false
    }
    readonly property bool shellKeys: !typing && !anyPopup && !full
    readonly property bool viewing: playback.active && (full || playback.metadata.receiver || playback.scene === "local" ||
        (playback.scene === "vod" && (["vod-watch", "search", "library"].includes(activeRoute) || ["sources", "records", ""].includes(overlay))) ||
        (playback.scene === "platformLive" && column === 2 && (activeRoute === "live" || activeRoute === "live-room") && overlay === "") ||
        (playback.scene === "iptv" && column === 3 && activeRoute === "tv" && overlay === ""))
    readonly property bool embedded: playback.scene === "platformLive" || playback.scene === "iptv"
    readonly property bool embedActive: !full && viewing && !playback.metadata.receiver && !!activeEmbedSlot && activeEmbedSlot.visible
    readonly property bool tvDialReady: !typing && !anyPopup && column === 3 && (activeRoute === "tv" || viewing)

    flags: Qt.Window | Qt.FramelessWindowHint | Qt.WindowMinMaxButtonsHint
    width: 1360; height: 860; minimumWidth: 960; minimumHeight: 640; visible: !smoke
    title: bridge.preview ? qsTr("Irisoptic · 离线预览") : "Irisoptic"; color: Theme.canvas
    font.family: Theme.fontFamilies[0]; font.pixelSize: Theme.body
    palette.window: Theme.canvas; palette.base: Theme.surface; palette.alternateBase: Theme.raised
    palette.windowText: Theme.text; palette.text: Theme.text; palette.button: Theme.surface
    palette.buttonText: Theme.text; palette.mid: Theme.edge
    palette.highlight: Theme.accents[window.column]; palette.highlightedText: Theme.focusInk
    Binding { target: Theme; property: "dark"; value: window.preferences.dark }
    Binding { target: Theme; property: "reducedMotion"; value: window.preferences.reducedMotion }
    Binding { target: Theme; property: "activeRealm"; value: window.column }

    function defaultRouteForColumn(index) { return ["drama", "anime", "live", "tv"][index] || "drama" }
    function route() {
        return {route: activeRoute, column, overlays: overlays.slice(), params: Object.assign({}, routeParams || {}),
            query: sourceQuery, scope: sourceScope, section: settingsSection, title: breadcrumbTitle, scrollTop: 0}
    }
    function rememberRoute() { past = past.concat([route()]).slice(-30); future = [] }
    function switchColumn(index, nextRoute) {
        if (index === column) return
        if (column === 2) live.leave()
        if (column === 3) television.leave()
        if (playback.active && !(nextRoute === "vod-watch" && playback.scene === "vod")) playback.stop()
        column = index
    }
    function overlaysForRoute(routeName) { return ({search: ["sources"], library: ["records"], settings: ["settings"]})[routeName] || [] }
    function columnForRoute(routeName, params) {
        const direct = ({drama: 0, discover: 0, anime: 1, "anime-discover": 1, live: 2, "live-room": 2, "live-platform": 2, tv: 3})[routeName]
        if (direct !== undefined) return direct
        if (params && params.column !== undefined) return Number(params.column)
        return params && params.scope === "anime" ? 1 : params && params.scope === "drama" ? 0 : column
    }
    function enterActivePage() {
        if (activeRoute === "settings" || overlay === "settings") settingsPage.enter(settingsSection)
        else if (activeRoute === "library" || overlay === "records") libraryPage.enter()
        else if (activeRoute === "search" || overlay === "sources") {
            if (sourcePage.submitted !== sourceQuery || sourcePage.scope !== sourceScope || !sourceQuery) sourcePage.begin(sourceQuery, sourceScope)
        } else currentColumn().enter()
        if (overlay === "catalogRecord" && routeParams.record && currentColumn().openEntry) currentColumn().openEntry(routeParams.record)
    }
    function transitionTo(routeName, nextCol, nextOverlays, nextParams, nextTitle) {
        if ((overlays.includes("sources") || activeRoute === "search") && routeName !== "search" && routeName !== "vod-watch") sources.leave()
        if (playback.active && !["vod-watch", "live-room", "tv"].includes(routeName) && !playback.metadata.receiver) closePlayback()
        switchColumn(nextCol, routeName)
        overlays = nextOverlays; activeRoute = routeName; routeParams = nextParams; breadcrumbTitle = nextTitle
        if (["live", "tv", "search", "library", "settings"].includes(routeName)) ambientImage = ""
    }
    function pushRoute(routeName, params, title) {
        const nextParams = params ? Object.assign({}, params) : ({}), nextTitle = title || ""
        if (routeName === activeRoute && nextTitle === breadcrumbTitle && JSON.stringify(nextParams) === JSON.stringify(routeParams)) return
        rememberRoute()
        if (routeName === "settings" && nextParams.section !== undefined) settingsSection = Number(nextParams.section)
        if (routeName === "search") {
            if (nextParams.query !== undefined) sourceQuery = String(nextParams.query)
            if (nextParams.scope !== undefined) sourceScope = String(nextParams.scope)
        }
        transitionTo(routeName, columnForRoute(routeName, nextParams), overlaysForRoute(routeName), nextParams, nextTitle)
        enterActivePage()
    }
    function replaceRouteTitle(title) { breadcrumbTitle = title || "" }
    function setEmbedSlot(slot) { activeEmbedSlot = slot || null }
    function navigate(forward) {
        const target = forward ? future : past
        if (!target.length) return
        const next = target[target.length - 1]
        if (forward) { past = past.concat([route()]).slice(-30); future = future.slice(0, -1) }
        else { future = future.concat([route()]).slice(-30); past = past.slice(0, -1) }
        sourceQuery = next.query || ""; sourceScope = next.scope || "drama"; settingsSection = next.section || 0
        transitionTo(next.route || defaultRouteForColumn(next.column), next.column, (next.overlays || []).slice(),
            Object.assign({}, next.params || {}), next.title || "")
        enterActivePage()
    }
    function visit(index) {
        const targetRoute = defaultRouteForColumn(index)
        if (index !== column || overlays.length || activeRoute !== targetRoute) rememberRoute()
        transitionTo(targetRoute, index, [], ({}), ""); currentColumn().enter()
    }
    function currentColumn() { return [dramaPage, animePage, livePage, tvPage][column] }
    function pushOverlay(routeName, nextRoute, params, title) {
        if (overlay === routeName && (!nextRoute || activeRoute === nextRoute)) return
        rememberRoute(); overlays = overlays.concat([routeName])
        if (nextRoute) activeRoute = nextRoute
        if (["live", "tv", "search", "library", "settings"].includes(activeRoute)) ambientImage = ""
        routeParams = params ? Object.assign({}, params) : ({}); breadcrumbTitle = title || ""
    }
    function settings(section) {
        if (full) toggleFullscreen()
        if (overlay === "settings" && settingsSection !== section) rememberRoute()
        settingsSection = section || 0; pushOverlay("settings", "settings", {section: settingsSection}, ""); settingsPage.enter(settingsSection)
    }
    function findSources(title, requestedScope) {
        if (playback.active) closePlayback()
        const q = title || "", sc = requestedScope || scope
        if (overlay === "sources" && (sourceQuery !== q || sourceScope !== sc)) rememberRoute()
        sourceQuery = q; sourceScope = sc; pushOverlay("sources", "search", {query: q, scope: sc}, q); sourcePage.begin(q, sc)
    }
    function leaveOverlay() {
        if (past.length > 0 && (overlays.length > 0 || !["drama", "anime", "live", "tv"].includes(activeRoute))) { navigate(false); return }
        if (overlay === "sources" || activeRoute === "search") sources.leave()
        if (overlays.length) overlays = overlays.slice(0, -1)
        activeRoute = defaultRouteForColumn(column); routeParams = ({}); breadcrumbTitle = ""
    }
    function showRecords() {
        if (playback.active) closePlayback()
        pushOverlay("records", "library", {}, ""); libraryPage.enter()
    }
    function resumeRecord(record, scope) {
        if (playback.active) closePlayback()
        sourceQuery = record.title || ""; sourceScope = scope || "drama"
        pushOverlay("sources", "search", {query: sourceQuery, scope: sourceScope}, sourceQuery)
        sourcePage.scope = sourceScope; sourcePage.detailOpen = true; sources.resume(record)
    }
    function openLibraryRecord(record, section) {
        if (section === 0) {
            switchColumn(record.key.provider === "bangumi" ? 1 : 0, "work"); currentColumn().enter()
            pushOverlay("catalogRecord", "work", {record, section: 0}, record.title || ""); currentColumn().openEntry(record)
        } else if (section === 1) { findSources("", column === 1 ? "anime" : "drama"); sourcePage.openCard(record) }
        else resumeRecord(record, record.historyScope || record.history_scope || "drama")
    }
    function toggleMaximize() { if (visibility === Window.Maximized) showNormal(); else showMaximized() }
    function toggleFullscreen() {
        if (!playback.active && !full) return
        full = !full
        if (full) { beforeFull = visibility; showFullScreen(); player.forceActiveFocus() }
        else if (beforeFull === Window.Maximized) showMaximized()
        else showNormal()
    }
    function closePlayback() {
        if (full) toggleFullscreen()
        if (playback.scene === "platformLive") live.leave()
        else { if (playback.scene === "iptv") television.leave(); if (playback.scene === "vod") sources.cancelSelection(); playback.stop() }
    }
    function activeStagePage() {
        if (overlay === "sources" || activeRoute === "search") return sourcePage
        if (overlay === "records" || activeRoute === "library") return libraryPage
        if (overlay === "settings" || activeRoute === "settings") return settingsPage
        return currentColumn()
    }
    function back() {
        if (contextMenu.visible) { contextMenu.close(); return }
        if (shortcuts.visible) { shortcuts.close(); return }
        if (commandPalette.visible) { commandPalette.close(); return }
        if (castPanel.visible) { castPanel.close(); return }
        if (panDialog.visible) { panDialog.close(); return }
        if (typing) { stage.forceActiveFocus(); return }
        if (viewing && player.back()) return
        if (full) { toggleFullscreen(); return }
        const page = activeStagePage()
        if (page && page.dismissDialog && page.dismissDialog()) return
        const isEmbeddedScene = embedActive || activeRoute === "vod-watch" || activeRoute === "live-room" || (column === 3 && activeRoute === "tv")
        if (viewing && !isEmbeddedScene) { closePlayback(); return }
        if (page && page.back && page.back()) { if (overlay === "catalogRecord" && !page.detailOpen) leaveOverlay(); return }
        if (overlays.length) { leaveOverlay(); return }
        if (past.length) navigate(false)
    }
    function breadcrumbs() {
        const sec = names[column] || "Irisoptic"
        const two = ({discover: [qsTr("追剧"), 0, qsTr("独立多维筛选")], "anime-discover": [qsTr("追番"), 1, qsTr("番剧筛选")],
            work: [sec, column, qsTr("作品档案")], person: [sec, column, qsTr("人物档案")],
            "live-room": [qsTr("直播"), 2, live.activeRoom?.title || qsTr("独立直播间")],
            "live-platform": [qsTr("直播"), 2, qsTr("平台分区目录")],
            "vod-watch": [sec, column, playback.metadata.title || qsTr("影院播放")]})[activeRoute]
        if (two) return [{label: two[0], realm: two[1]}, {label: breadcrumbTitle || two[2], realm: -1}]
        if (activeRoute === "search") return breadcrumbTitle ? [{label: qsTr("全网搜源"), realm: -2}, {label: breadcrumbTitle, realm: -1}] : [{label: qsTr("全网搜源"), realm: -1}]
        return [{label: ({library: qsTr("收藏与历史"), settings: qsTr("设置")})[activeRoute] || sec, realm: -1}]
    }
    function handleStatusAction(action) {
        if (action === 0) settings(1); else if (action === 1) settings(2)
        else if (action === 2) visit(3); else if (action === 3) castPanel.open()
    }
    function showToast(msg, tone, actionLabel, callback) { toast.show(msg, tone, actionLabel, callback) }
    readonly property string preferencesNotice: preferences.notice
    readonly property string sourceNotice: sources.notice
    readonly property string preferencesError: preferences.error
    readonly property string sourceError: sources.error
    readonly property string liveError: live.error
    readonly property string televisionError: television.error
    readonly property string playbackError: playback.error
    onPreferencesNoticeChanged: if (preferencesNotice) showToast(preferencesNotice, "success")
    onSourceNoticeChanged: if (sourceNotice) showToast(sourceNotice, "success")
    onPreferencesErrorChanged: if (preferencesError) showToast(preferencesError, "error")
    onSourceErrorChanged: if (sourceError) showToast(sourceError, "error")
    onLiveErrorChanged: if (liveError) showToast(liveError, "error")
    onTelevisionErrorChanged: if (televisionError) showToast(televisionError, "error")
    onPlaybackErrorChanged: if (playbackError) {
        if (playback.scene === "platformLive") Qt.callLater(handleLivePlaybackError)
        else showToast(playbackError, "error")
    }
    function handleLivePlaybackError() {
        if (playbackError && playback.scene === "platformLive" && !live.tryNextStream())
            showToast(playbackError, "error")
    }
    function showContextMenu(x, y, items) { contextMenu.showAt(x, y, items) }
    function setAmbientImage(url) { ambientImage = url || "" }
    function openCommandPalette() { if (commandPalette.visible) commandPalette.close(); else { contextMenu.close(); shortcuts.close(); commandPalette.open() } }
    function openLocalFileDialog() { localFile.open() }
    function toggleSidebar() { preferences.setSideCollapsed(!collapsed) }
    function toggleTheme() { preferences.setDark(!preferences.dark) }
    function suggest(query) { suggestionQuery = query; sources.suggest(query) }
    function suggestions(query) { return !query || query !== suggestionQuery ? [] : sources.suggestions.map(i => i.title).filter(Boolean).slice(0, 6) }
    function search(title) { if (title.trim()) { stage.forceActiveFocus(); findSources(title.trim(), scope) } }
    function findEpisode(delta) {
        for (const line of (sources.detail.lines || [])) {
            if (line.key !== playback.metadata.lineKey) continue
            const eps = line.episodes || [], idx = eps.findIndex(e => e.key === playback.metadata.episodeKey)
            if (idx >= 0 && idx + delta >= 0 && idx + delta < eps.length) sources.play(line, eps[idx + delta], 0)
            return
        }
    }
    function retry(scene, metadata) {
        if (scene === "platformLive") live.enter(metadata.room, metadata.lineName || "")
        else if (scene === "iptv") television.select(television.channelIndex, metadata.lineIndex || 0)
        else findEpisode(0)
    }

    Shortcut { sequence: "Escape"; onActivated: window.back() }
    Shortcut { sequence: "Ctrl+K"; onActivated: window.openCommandPalette() }
    Shortcut { sequence: "/"; enabled: window.shellKeys; onActivated: window.openCommandPalette() }
    Shortcut { sequence: "?"; enabled: !window.typing && !window.anyPopup; onActivated: shortcuts.open() }
    Shortcut { sequence: "["; enabled: window.shellKeys; onActivated: window.toggleSidebar() }
    Shortcut { sequence: "Alt+Left"; enabled: window.shellKeys; onActivated: window.navigate(false) }
    Shortcut { sequence: "Alt+Right"; enabled: window.shellKeys; onActivated: window.navigate(true) }
    Instantiator {
        model: 10
        delegate: Shortcut {
            required property int index
            sequence: String(index)
            enabled: window.tvDialReady || (window.shellKeys && index >= 1 && index <= 4)
            onActivated: if (window.tvDialReady) { window.tvDigits = (window.tvDigits + String(index)).slice(-2); dial.restart() } else window.visit(index - 1)
        }
    }
    Timer { id: dial; interval: 650; onTriggered: { if (window.column === 3) window.television.selectByNumber(Number(window.tvDigits)); window.tvDigits = "" } }
    onViewingChanged: if (viewing) player.forceActiveFocus()
    onClosing: { live.leave(); television.leave(); sources.leave(); playback.stop() }
    Component.onCompleted: if (!smoke && bridge.coreReady) { playback.refresh(); preferences.load(); sources.refresh(); visit(0) }
    Connections { target: window.playback; function onNextEpisode(t) { if (!t.episodeKey) window.findEpisode(1); else window.sources.playTarget(t) } function onRetryTarget(s, m) { window.retry(s, m) } }
    Connections { target: window.preferences; function onCatalogSettingsChanged() { dramaPage.reload(); animePage.reload() } function onBackupRestored() { libraryPage.enter(); window.drama.refreshWatching(); window.anime.refreshWatching() } }
    Connections { target: window.records; function onHistoryRemoved() { window.drama.refreshWatching(); window.anime.refreshWatching(); window.showToast(qsTr("已移出观看历史"), "info") } }
    Connections {
        target: window.sources
        function onAuthenticationRequested() { panDialog.open() }
        function onAuthorizationFinished() { if (window.overlay === "settings" || window.activeRoute === "settings") window.preferences.load() }
    }

    component WinControl: Button {
        id: wbtn
        property string iconName: ""; property bool isClose: false; property string accessibleName: ""
        implicitWidth: 30; implicitHeight: 26; hoverEnabled: true; padding: 0
        Accessible.name: accessibleName; ToolTip.visible: hovered && accessibleName.length > 0; ToolTip.text: accessibleName
        background: Rectangle {
            radius: 7
            color: wbtn.isClose && wbtn.hovered ? "#E81123" :
                wbtn.down ? (Theme.dark ? Theme.white(0.16) : Theme.ink(0.12)) :
                wbtn.hovered ? (Theme.dark ? Theme.white(0.09) : Theme.ink(0.07)) : "transparent"
        }
        contentItem: Item { IrisIcon { anchors.centerIn: parent; name: wbtn.iconName; size: 12; color: wbtn.isClose && wbtn.hovered ? "#FFFFFF" : Theme.textSecondary } }
    }

    AmbientBackdrop { anchors.fill: parent; source: window.ambientImage; forceDark: window.full || !!window.playback.metadata.receiver }
    RowLayout {
        anchors.fill: parent; anchors.margins: window.full ? 0 : 12; spacing: 14
        Loader {
            id: sidebarHost; visible: !window.full
            Layout.fillHeight: true; Layout.preferredWidth: (item as Item)?.implicitWidth ?? (window.collapsed ? 72 : 232)
            sourceComponent: AmbientBackdrop.Sidebar {
                id: sidebar
                collapsed: window.collapsed; currentRealm: window.column; route: window.activeRoute
                receiverOn: window.receiverOn; names: window.names; icons: window.icons
                onActivated: index => window.visit(index); onShowRecords: window.showRecords()
                onFindSources: window.findSources("", window.scope); onOpenLocalFile: window.openLocalFileDialog()
                onToggleSidebar: window.toggleSidebar(); onToggleTheme: window.toggleTheme()
                onShowSettings: window.settings(0); onToggleReceiver: window.cast.setReceiver(!window.receiverOn)
                onReceiverMenuRequested: position => { const pos = sidebar.mapToItem(window.contentItem, position); window.showContextMenu(pos.x, pos.y, window.receiverItems) }
            }
        }
        ColumnLayout {
            Layout.fillWidth: true; Layout.fillHeight: true; spacing: window.full ? 0 : 10
            Item {
                id: titlebar; objectName: "d-titlebar"; z: 2; visible: !window.full; Layout.fillWidth: true; Layout.preferredHeight: 52
                MouseArea { anchors.fill: parent; acceptedButtons: Qt.LeftButton; onPressed: window.startSystemMove(); onDoubleClicked: window.toggleMaximize() }
                RowLayout {
                    id: navigation; anchors.left: parent.left; anchors.leftMargin: 6; anchors.verticalCenter: parent.verticalCenter; spacing: 5
                    LiquidGlassButton { variant: "icon"; compact: true; implicitWidth: 34; implicitHeight: 34; iconName: "back"; accessibleName: qsTr("后退"); enabled: window.past.length > 0; ToolTip.visible: hovered; ToolTip.text: accessibleName; onClicked: window.navigate(false) }
                    LiquidGlassButton { variant: "icon"; compact: true; implicitWidth: 34; implicitHeight: 34; iconName: "forward"; accessibleName: qsTr("前进"); enabled: window.future.length > 0; ToolTip.visible: hovered; ToolTip.text: accessibleName; onClicked: window.navigate(true) }
                    Repeater {
                        model: window.breadcrumbs()
                        delegate: RowLayout {
                            id: crumbItem; required property int index; required property var modelData; spacing: 4
                            Label { visible: crumbItem.index > 0; text: "›"; color: Theme.textMuted; opacity: 0.55; font.pixelSize: 13 }
                            LiquidGlassButton {
                                visible: crumbItem.modelData.realm !== -1; variant: "ghost"; compact: true; text: crumbItem.modelData.label; ink: Theme.textMuted
                                onClicked: crumbItem.modelData.realm === -2 ? window.findSources("", window.scope) : window.visit(crumbItem.modelData.realm)
                            }
                            Label { visible: crumbItem.modelData.realm === -1; Layout.maximumWidth: 220; text: crumbItem.modelData.label; color: Theme.textPrimary; font.pixelSize: 16; font.bold: true; elide: Text.ElideRight }
                        }
                    }
                }
                Loader {
                    id: omniHost; anchors.verticalCenter: parent.verticalCenter
                    width: Math.max(160, Math.min(460, tools.x - navigation.width - 32))
                    x: Math.max(navigation.width + 14, Math.min((titlebar.width - width) / 2, tools.x - width - 14))
                    sourceComponent: CommandPalette.Omnibox {
                        results: window.suggestions(query)
                        onSuggest: text => window.suggest(text); onSearch: text => window.search(text); onCommandRequested: window.openCommandPalette()
                    }
                }
                RowLayout {
                    id: tools; anchors.right: parent.right; anchors.rightMargin: 6; anchors.verticalCenter: parent.verticalCenter; spacing: 6
                    LiquidGlassButton {
                        variant: window.receiverOn ? "accent" : "secondary"; compact: true; iconName: "cast"
                        text: window.receiverOn ? qsTr("桌面接收中") : qsTr("开启桌面接收")
                        ink: window.receiverOn ? Theme.successFg : Theme.textSecondary; accessibleName: text
                        onClicked: window.receiverOn ? castPanel.open() : window.cast.setReceiver(true)
                        Rectangle { visible: window.receiverOn; width: 6; height: 6; radius: 3; color: "#52E58E"; anchors.right: parent.right; anchors.top: parent.top; anchors.margins: 4 }
                    }
                    LiquidGlassButton { variant: "orb"; compact: true; text: "?"; accessibleName: qsTr("快捷键"); ToolTip.visible: hovered; ToolTip.text: accessibleName; onClicked: shortcuts.open() }
                    Rectangle { Layout.preferredWidth: 1; Layout.preferredHeight: 16; color: Theme.edge }
                    RowLayout {
                        spacing: 2
                        WinControl { iconName: "minimize"; accessibleName: qsTr("最小化"); onClicked: window.showMinimized() }
                        WinControl { iconName: window.visibility === Window.Maximized ? "restore" : "maximize"; accessibleName: window.visibility === Window.Maximized ? qsTr("还原") : qsTr("最大化"); onClicked: window.toggleMaximize() }
                        WinControl { iconName: "close"; isClose: true; accessibleName: qsTr("关闭"); onClicked: window.close() }
                    }
                }
            }
            Label { Layout.fillWidth: true; visible: !window.bridge.coreReady; text: window.bridge.error; color: Theme.danger; wrapMode: Text.Wrap }
            Item {
                id: fullscreenPlayerSlot; z: window.full ? 40 : 0
                Layout.fillWidth: true; Layout.fillHeight: window.smoke || window.full || !window.embedded
                Layout.preferredHeight: window.embedded && !window.full ? Math.min(390, window.height * 0.49) : -1
                visible: window.smoke || (window.viewing && !window.embedActive)
                PlayerPage {
                    id: player; parent: window.embedActive ? window.activeEmbedSlot : fullscreenPlayerSlot; anchors.fill: parent
                    presenter: window.playback; sources: window.sources; television: window.television
                    live: window.live; cast: window.cast; fullscreen: window.full; visible: window.smoke || window.viewing
                    onToggleFull: window.toggleFullscreen(); onCloseRequested: window.closePlayback()
                    onCastRequested: castPanel.open(); onChangeEpisode: delta => window.findEpisode(delta)
                }
            }
            FocusScope {
                id: stage; objectName: "d-stage"; Layout.fillWidth: true; Layout.fillHeight: true; clip: true
                visible: !window.full && (!window.viewing || window.embedded || window.embedActive)
                transform: Translate { id: stageShift }
                ParallelAnimation {
                    id: routeTransition
                    NumberAnimation { target: stage; property: "opacity"; from: 0.45; to: 1; duration: Theme.durBase }
                    NumberAnimation { target: stageShift; property: "y"; from: Theme.reducedMotion ? 0 : 5; to: 0; duration: Theme.durBase; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeCinema }
                }
                Connections { target: window; function onColumnChanged() { routeTransition.restart() } function onActiveRouteChanged() { routeTransition.restart() } }
                StackLayout {
                    anchors.fill: parent; currentIndex: window.column
                    visible: (window.overlay === "" || window.overlay === "catalogRecord") && !["search", "library", "settings"].includes(window.activeRoute)
                    DramaPage { id: dramaPage; presenter: window.drama; onFindSources: title => window.findSources(title, "drama"); onConfigure: window.settings(1); onResume: history => window.resumeRecord(history, "drama") }
                    AnimePage { id: animePage; presenter: window.anime; onFindSources: title => window.findSources(title, "anime"); onConfigure: window.settings(1); onResume: history => window.resumeRecord(history, "anime") }
                    LivePage { id: livePage; presenter: window.live }
                    IptvPage { id: tvPage; presenter: window.television; onConfigure: window.settings(5) }
                }
                SearchSourcePage { id: sourcePage; anchors.fill: parent; visible: window.overlay === "sources" || window.activeRoute === "search"; presenter: window.sources; onConfigure: window.settings(2); onCloseRequested: window.leaveOverlay() }
                LibraryPage { id: libraryPage; anchors.fill: parent; visible: window.overlay === "records" || window.activeRoute === "library"; presenter: window.records; onOpenRecord: (record, section) => window.openLibraryRecord(record, section) }
                SettingsPage { id: settingsPage; anchors.fill: parent; visible: window.overlay === "settings" || window.activeRoute === "settings"; presenter: window.preferences; sources: window.sources; telemetry: window.television; live: window.live; preview: window.bridge.preview }
            }
            LiquidGlassPanel {
                objectName: "d-statusbar"; visible: !window.full; Layout.fillWidth: true; Layout.preferredHeight: 30; radius: 12; shadow: false
                RowLayout {
                    anchors.fill: parent; anchors.leftMargin: 12; anchors.rightMargin: 12; spacing: 14
                    Repeater {
                        model: [
                            {label: window.preferences.tmdb.configured ? qsTr("TMDB 已配置") : qsTr("TMDB 待配置"), dotColor: window.preferences.tmdb.configured ? "#52E58E" : "#F59E0B", action: 0},
                            {label: window.sources.pack.installed ? qsTr("%1 · %2站").arg(window.sources.pack.name || qsTr("源包")).arg((window.sources.pack.sites || []).filter(s => s.enabled ?? true).length) : qsTr("源包待安装"), dotColor: window.sources.pack.installed ? "#52E58E" : "#F59E0B", action: 1},
                            {label: qsTr("IPTV %1源 · %2频道").arg((window.television.sources || []).length).arg((window.television.channels || []).length), dotColor: (window.television.sources || []).length > 0 ? "#52E58E" : "#94A3B8", action: 2},
                            {label: window.receiverOn ? qsTr("桌面投屏接收: 监听中") : qsTr("桌面投屏接收: 关"), dotColor: window.receiverOn ? "#52E58E" : "#94A3B8", action: 3}
                        ]
                        delegate: Item {
                            id: sbItem; required property var modelData
                            Layout.preferredWidth: Math.min(210, sbRow.implicitWidth)
                            Layout.preferredHeight: 24
                            RowLayout {
                                id: sbRow; anchors.left: parent.left; anchors.verticalCenter: parent.verticalCenter; spacing: 6
                                Rectangle { Layout.preferredWidth: 6; Layout.preferredHeight: 6; radius: 3; color: sbItem.modelData.dotColor }
                                Label { Layout.maximumWidth: 194; text: sbItem.modelData.label; font.pixelSize: 12; color: Theme.textSecondary; elide: Text.ElideRight }
                            }
                            MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: window.handleStatusAction(sbItem.modelData.action) }
                        }
                    }
                    Item { Layout.fillWidth: true }
                    LiquidGlassButton { variant: "ghost"; compact: true; Layout.preferredHeight: 24; text: qsTr("Ctrl+K 命令面板"); onClicked: window.openCommandPalette() }
                    LiquidGlassButton { variant: "ghost"; compact: true; Layout.preferredHeight: 24; text: qsTr("? 快捷键"); onClicked: shortcuts.open() }
                    LiquidGlassButton { variant: "ghost"; compact: true; Layout.preferredHeight: 24; text: Theme.dark ? qsTr("深色影院") : qsTr("浅色毛玻璃"); onClicked: window.toggleTheme() }
                }
            }
        }
    }

    Repeater {
        model: [
            {edges: Qt.TopEdge, cursor: Qt.SizeVerCursor, x: 5, y: 0, w: -10, h: 5},
            {edges: Qt.BottomEdge, cursor: Qt.SizeVerCursor, x: 5, y: -5, w: -10, h: 5},
            {edges: Qt.LeftEdge, cursor: Qt.SizeHorCursor, x: 0, y: 5, w: 5, h: -10},
            {edges: Qt.RightEdge, cursor: Qt.SizeHorCursor, x: -5, y: 5, w: 5, h: -10},
            {edges: Qt.TopEdge | Qt.LeftEdge, cursor: Qt.SizeFDiagCursor, x: 0, y: 0, w: 5, h: 5},
            {edges: Qt.TopEdge | Qt.RightEdge, cursor: Qt.SizeBDiagCursor, x: -5, y: 0, w: 5, h: 5},
            {edges: Qt.BottomEdge | Qt.LeftEdge, cursor: Qt.SizeBDiagCursor, x: 0, y: -5, w: 5, h: 5},
            {edges: Qt.BottomEdge | Qt.RightEdge, cursor: Qt.SizeFDiagCursor, x: -5, y: -5, w: 5, h: 5}
        ]
        delegate: MouseArea {
            id: edgeArea; required property var modelData; z: 100
            visible: !window.full && window.visibility === Window.Windowed
            x: modelData.x < 0 ? window.width + modelData.x : modelData.x
            y: modelData.y < 0 ? window.height + modelData.y : modelData.y
            width: modelData.w < 0 ? window.width + modelData.w : modelData.w
            height: modelData.h < 0 ? window.height + modelData.h : modelData.h
            cursorShape: modelData.cursor; acceptedButtons: Qt.LeftButton
            onPressed: window.startSystemResize(edgeArea.modelData.edges)
        }
    }

    CommandPalette {
        id: commandPalette; parent: window.contentItem; suggestions: window.suggestions(query)
        onSuggest: text => window.suggest(text); onSearch: text => window.search(text)
        commands: window.names.map((name, index) => ({text: name, icon: window.icons[index], section: qsTr("切换板块"), shortcut: String(index + 1), action: () => window.visit(index)})).concat([
            {text: qsTr("收藏与历史"), icon: "bookmark", section: qsTr("桌面命令"), action: () => window.showRecords()},
            {text: qsTr("设置"), icon: "settings", section: qsTr("桌面命令"), action: () => window.settings(0)},
            {text: qsTr("打开本地视频"), icon: "folder", section: qsTr("桌面命令"), action: () => window.openLocalFileDialog()},
            {text: qsTr("切换亮暗主题"), icon: "moon", section: qsTr("桌面命令"), action: () => window.toggleTheme()},
            {text: window.receiverItems[0].text, icon: "cast", section: qsTr("桌面命令"), action: window.receiverItems[0].action}
        ])
    }
    ShortcutModal { id: shortcuts; parent: Overlay.overlay }
    ContextMenu { id: contextMenu; parent: window.contentItem }
    ToastLayer { id: toast; anchors.fill: parent; z: 50 }
    FileDialog { id: localFile; title: qsTr("打开本地视频"); onAccepted: window.playback.openLocalFile(selectedFile) }
    CastPanel { id: castPanel; presenter: window.cast; closePolicy: Popup.CloseOnPressOutside }
    PanAuthDialog { id: panDialog; presenter: window.sources; closePolicy: Popup.CloseOnPressOutside; onAuthorized: window.showToast(qsTr("网盘授权成功"), "success") }
}
