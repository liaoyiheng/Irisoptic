pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: livePage

    signal playStreamRequested(string title, string url, var watchMeta)

    property Item backdropSource: null
    property var playlistGroups: []
    property var customChannels: []
    property var xmltvGuide: ({})
    property int activeSourceIndex: -1
    property string activeSourceUrl: ""
    property string activeGroupKey: "all"
    property var selectedChannelData: null
    property int selectedStreamLineIndex: 0
    property var channelLineMap: ({})
    property bool loadingPlaylist: false
    property string statusError: ""
    property string rawStatusError: ""
    property bool errorDetailsOpen: false
    property bool addDrawerOpen: false
    property string addMode: "playlist" // "playlist" | "channel"
    property string inputError: ""
    property string channelSearchQuery: ""

    readonly property var configLives: CoreBridge.activeLives || []
    readonly property var allChannels: {
        var list = []
        for (var i = 0; i < playlistGroups.length; ++i) {
            var g = playlistGroups[i]
            if (g && g.channels && g.channels.length > 0) {
                for (var j = 0; j < g.channels.length; ++j) {
                    list.push(g.channels[j])
                }
            }
        }
        for (var k = 0; k < customChannels.length; ++k) {
            list.push(customChannels[k])
        }
        return list
    }
    readonly property int totalChannelCount: allChannels.length
    readonly property var combinedGroups: {
        if (totalChannelCount === 0) return []
        var list = [{ key: "all", name: "全部", isAll: true, isCustom: false, channels: allChannels }]
        for (var i = 0; i < playlistGroups.length; ++i) {
            var g = playlistGroups[i]
            if (g && g.channels && g.channels.length > 0) {
                list.push({
                    key: "grp_" + i,
                    name: String(g.name || ("分组 " + (i + 1))),
                    isAll: false,
                    isCustom: false,
                    channels: g.channels
                })
            }
        }
        if (customChannels.length > 0) {
            list.push({ key: "custom", name: "自建直连", isAll: false, isCustom: true, channels: customChannels })
        }
        return list
    }
    readonly property var activeGroupObj: {
        var groups = combinedGroups
        if (groups.length === 0) return null
        for (var i = 0; i < groups.length; ++i) {
            if (groups[i].key === activeGroupKey) return groups[i]
        }
        return groups[0]
    }
    readonly property int activeGroupIndex: {
        var groups = combinedGroups
        if (groups.length === 0) return -1
        for (var i = 0; i < groups.length; ++i) {
            if (groups[i].key === activeGroupKey) return i
        }
        return 0
    }
    readonly property var activeChannels: activeGroupObj ? (activeGroupObj.channels || []) : []
    readonly property var filteredChannels: {
        var q = String(channelSearchQuery || "").trim().toLowerCase()
        if (q.length === 0) return activeChannels
        var results = []
        for (var i = 0; i < activeChannels.length; ++i) {
            var ch = activeChannels[i]
            var nm = String((ch && ch.name) || "").toLowerCase()
            var gp = String((ch && ch.group) || "").toLowerCase()
            if (nm.indexOf(q) >= 0 || gp.indexOf(q) >= 0) results.push(ch)
        }
        return results
    }

    function invokeHostToast(host: var, msg: string): void {
        if (host && typeof host["showToast"] === "function") host["showToast"](msg)
    }

    function notifyHost(msg) { invokeHostToast(Window.window, String(msg || "")) }

    function isSameChannel(a, b) {
        if (!a || !b) return false
        if (a === b) return true
        var ua = (a.urls && a.urls.length > 0) ? String(a.urls[0] || "") : String(a.url || "")
        var ub = (b.urls && b.urls.length > 0) ? String(b.urls[0] || "") : String(b.url || "")
        return String(a.name || "") === String(b.name || "") && ua === ub
    }

    function isCustomChannel(channelObj) {
        if (!channelObj) return false
        if (activeGroupObj && activeGroupObj.isCustom) return true
        for (var i = 0; i < customChannels.length; ++i) {
            if (isSameChannel(customChannels[i], channelObj)) return true
        }
        return false
    }

    function channelUrls(channelObj) {
        if (!channelObj) return []
        if (channelObj.urls && channelObj.urls.length > 0) return channelObj.urls
        return channelObj.url ? [String(channelObj.url)] : []
    }

    function channelKey(channelObj) {
        if (!channelObj) return ""
        var urls = channelUrls(channelObj)
        return String(channelObj.name || "") + "::" + (urls.length > 0 ? String(urls[0] || "") : "")
    }

    function selectedLineFor(channelObj) {
        var urls = channelUrls(channelObj)
        if (urls.length <= 1) return 0
        var idx = Number(channelLineMap[channelKey(channelObj)] || 0)
        return Math.max(0, Math.min(idx, urls.length - 1))
    }

    function setLineFor(channelObj, lineIdx) {
        var urls = channelUrls(channelObj)
        if (urls.length === 0) return
        var safeIdx = Math.max(0, Math.min(Number(lineIdx || 0), urls.length - 1))
        var nextMap = Object.assign({}, channelLineMap)
        nextMap[channelKey(channelObj)] = safeIdx
        channelLineMap = nextMap
        selectedChannelData = channelObj
        selectedStreamLineIndex = safeIdx
    }

    function detectProto(urlStr) {
        var lower = String(urlStr || "").toLowerCase()
        if (lower.indexOf(".m3u8") >= 0) return "HLS"
        if (lower.indexOf(".flv") >= 0) return "FLV"
        if (lower.indexOf("rtmp://") === 0) return "RTMP"
        if (lower.indexOf("rtsp://") === 0) return "RTSP"
        return "LIVE"
    }

    function formatChannelNo(idx) {
        var n = Math.max(0, idx) + 1
        return n < 10 ? ("0" + n) : String(n)
    }

    function formatLiveError(rawErr) {
        var raw = String(rawErr || "").trim()
        if (raw.length === 0) return "当前直播源无法连接，请检查网络或切换其他直播源"
        var lower = raw.toLowerCase()
        if (lower.indexOf("timeout") >= 0 || lower.indexOf("timed out") >= 0) return "直播源连接超时，请检查网络或切换其他直播源"
        if (lower.indexOf("404") >= 0 || lower.indexOf("not found") >= 0) return "直播源地址无效或已失效（404），请更换订阅链接"
        if (lower.indexOf("401") >= 0 || lower.indexOf("403") >= 0 || lower.indexOf("unauthorized") >= 0 || lower.indexOf("forbidden") >= 0) {
            return "直播源拒绝访问，请检查订阅权限或切换其他直播源"
        }
        if (lower.indexOf("network error") >= 0 || lower.indexOf("request failed") >= 0
                || lower.indexOf("http://") >= 0 || lower.indexOf("https://") >= 0
                || lower.indexOf("connect") >= 0 || lower.indexOf("dns") >= 0
                || lower.indexOf("tls") >= 0 || lower.indexOf("ssl") >= 0
                || lower.indexOf("socket") >= 0 || lower.indexOf("eof") >= 0
                || /^[A-Za-z0-9\s:_\-\/\.\?\=&%]+$/.test(raw)) {
            return "当前直播源无法连接，请检查网络或切换其他直播源"
        }
        return raw.length > 72 ? (raw.slice(0, 72) + "…") : raw
    }

    function findEpgInfo(channelObj) {
        if (!channelObj || !xmltvGuide || !xmltvGuide.programs || xmltvGuide.programs.length === 0) return { now: "", next: "" }
        var epgId = String(channelObj.epg_id || "").trim().toLowerCase()
        var chName = String(channelObj.name || "").trim().toLowerCase()
        var matchedIds = {}
        if (epgId.length > 0) matchedIds[epgId] = true
        var chs = xmltvGuide.channels || []
        for (var c = 0; c < chs.length; ++c) {
            var ec = chs[c] || {}, cid = String(ec.id || "").trim().toLowerCase()
            if (cid === epgId || cid === chName) matchedIds[cid] = true
            var names = ec.display_names || []
            for (var n = 0; n < names.length; ++n) {
                var dn = String(names[n] || "").trim().toLowerCase()
                if (dn === chName || (epgId.length > 0 && dn === epgId)) matchedIds[cid] = true
            }
        }
        var nowMs = Date.now(), nowProg = "", nextProg = "", earliestNext = 0, progs = xmltvGuide.programs || []
        for (var p = 0; p < progs.length; ++p) {
            var pr = progs[p] || {}, pCid = String(pr.channel_id || "").trim().toLowerCase()
            if (!matchedIds[pCid] && pCid !== chName) continue
            var s = Number(pr.start_ms || 0), e = Number(pr.end_ms || 0)
            if (s <= nowMs && e > nowMs) nowProg = String(pr.title || "")
            else if (s > nowMs && (earliestNext === 0 || s < earliestNext)) { earliestNext = s; nextProg = String(pr.title || "") }
        }
        return { now: nowProg, next: nextProg }
    }

    function openAddPanel(mode) {
        addMode = mode === "channel" ? "channel" : "playlist"
        inputError = ""
        addDrawerOpen = true
        if (addMode === "playlist") playlistUrlField.forceActiveFocus()
        else streamTitleField.forceActiveFocus()
    }

    function loadPersistedCustomChannels() {
        try {
            var parsed = JSON.parse(CoreBridge.getSetting("desktop_custom_lives_v1", "[]"))
            if (Array.isArray(parsed)) customChannels = parsed
        } catch (e) { customChannels = [] }
    }

    function saveCustomChannels(nextList) {
        customChannels = nextList
        CoreBridge.setSetting("desktop_custom_lives_v1", JSON.stringify(nextList))
    }

    function selectLiveSource(idx) {
        var lives = configLives
        if (idx < 0 || idx >= lives.length) return
        var src = lives[idx] || {}, url = String(src.url || "").trim()
        if (url.length === 0) return
        activeSourceIndex = idx; activeSourceUrl = url; statusError = ""; rawStatusError = ""; errorDetailsOpen = false
        loadingPlaylist = true; xmltvGuide = ({})
        CoreBridge.loadLivePlaylistAsync(url)
        var epgUrl = String(src.epg || "").trim()
        if (epgUrl.length > 0) CoreBridge.loadXmltvGuideAsync(epgUrl)
    }

    function retryActiveSource() {
        if (activeSourceUrl.length === 0) return
        statusError = ""; rawStatusError = ""; errorDetailsOpen = false; loadingPlaylist = true
        CoreBridge.loadLivePlaylistAsync(activeSourceUrl)
    }

    function loadCustomPlaylist(urlText) {
        var trimmed = String(urlText || "").trim()
        if (trimmed.length === 0) { inputError = "请输入 M3U / TXT 直播源订阅链接或直接粘贴频道文本"; return }
        inputError = ""; statusError = ""; rawStatusError = ""; errorDetailsOpen = false
        activeSourceIndex = -1; activeSourceUrl = trimmed; loadingPlaylist = true
        CoreBridge.setSetting("desktop_custom_live_playlist_v1", trimmed)
        CoreBridge.loadLivePlaylistAsync(trimmed)
        addDrawerOpen = false
    }

    function addCustomChannel(nameText, urlText, playNow) {
        var trimmedUrl = String(urlText || "").trim()
        if (trimmedUrl.length === 0) { inputError = "请输入有效的直播流地址（HLS .m3u8 / FLV / RTMP / HTTP 流）"; return }
        var lower = trimmedUrl.toLowerCase()
        if (lower.indexOf("http://") !== 0 && lower.indexOf("https://") !== 0 && lower.indexOf("rtmp://") !== 0 && lower.indexOf("rtsp://") !== 0) {
            inputError = "仅支持 http://、https://、rtmp:// 或 rtsp:// 直播流地址"; return
        }
        inputError = ""
        var title = String(nameText || "").trim()
        if (title.length === 0) title = "自定义直播流"
        var entry = { name: title, url: trimmedUrl, urls: [trimmedUrl], group: "自建直连", proto: detectProto(trimmedUrl), logo: "", epg_id: "" }
        var next = [entry]
        for (var i = 0; i < customChannels.length && next.length < 40; ++i) {
            if (String(customChannels[i].url || "") !== trimmedUrl) next.push(customChannels[i])
        }
        saveCustomChannels(next)
        activeGroupKey = "custom"
        channelSearchField.text = ""
        selectedChannelData = entry; selectedStreamLineIndex = 0; addDrawerOpen = false
        notifyHost("已保存直播频道「" + title + "」")
        if (playNow) launchChannel(entry, 0)
    }

    function removeCustomChannelByItem(channelObj) {
        if (!channelObj) return
        var targetUrl = String(channelObj.url || ""), next = [], removed = false
        for (var i = 0; i < customChannels.length; ++i) {
            if (!removed && isSameChannel(customChannels[i], channelObj) && String(customChannels[i].url || "") === targetUrl) {
                removed = true; continue
            }
            next.push(customChannels[i])
        }
        saveCustomChannels(next)
        if (selectedChannelData && isSameChannel(selectedChannelData, channelObj)) {
            selectedChannelData = next.length > 0 ? next[0] : null
            selectedStreamLineIndex = 0
        }
        notifyHost("已移除自建频道「" + String(channelObj.name || "未命名频道") + "」")
    }

    function launchChannel(channelObj, lineIdx) {
        if (!channelObj) return
        var urls = channelUrls(channelObj)
        if (urls.length === 0) return
        var safeIdx = Math.max(0, Math.min(Number(lineIdx || 0), urls.length - 1))
        var targetUrl = String(urls[safeIdx] || "")
        if (targetUrl.length === 0) return
        selectedChannelData = channelObj
        selectedStreamLineIndex = safeIdx
        var chName = String(channelObj.name || "直播频道")
        playStreamRequested(chName, targetUrl, {
            isLive: true, title: chName, channelName: chName,
            groupName: String(channelObj.group || (activeGroupObj ? activeGroupObj.name : "直播")),
            urls: urls, activeLineIdx: safeIdx
        })
    }

    function bootstrapLiveSources() {
        var lives = configLives
        for (var i = 0; i < lives.length; ++i) {
            if (lives[i] && String(lives[i].url || "").trim().length > 0) { selectLiveSource(i); return }
        }
        var savedUrl = String(CoreBridge.getSetting("desktop_custom_live_playlist_v1", "") || "").trim()
        if (savedUrl.length > 0) {
            if (savedUrl.indexOf("\n") < 0 && savedUrl.length < 300) playlistUrlField.text = savedUrl
            activeSourceIndex = -1; activeSourceUrl = savedUrl; loadingPlaylist = true
            CoreBridge.loadLivePlaylistAsync(savedUrl)
        } else {
            activeGroupKey = "all"
            selectedChannelData = customChannels.length > 0 ? customChannels[0] : null
        }
    }

    Component.onCompleted: { loadPersistedCustomChannels(); bootstrapLiveSources() }

    Connections {
        target: CoreBridge
        function onActiveLivesChanged() { if (livePage.configLives.length > 0) livePage.selectLiveSource(0) }
        function onLivePlaylistLoaded(ok, groups, error) {
            livePage.loadingPlaylist = false
            if (!ok) {
                livePage.rawStatusError = String(error || "未知错误")
                livePage.statusError = livePage.formatLiveError(error)
                return
            }
            livePage.statusError = ""; livePage.rawStatusError = ""; livePage.errorDetailsOpen = false
            livePage.playlistGroups = groups || []
            livePage.activeGroupKey = "all"
            var firstList = livePage.activeChannels
            livePage.selectedChannelData = firstList.length > 0 ? firstList[0] : null
            livePage.selectedStreamLineIndex = 0
        }
        function onXmltvGuideLoaded(ok, guide, error) { if (ok && guide) livePage.xmltvGuide = guide }
    }

    ColumnLayout {
        id: workbenchCol
        width: Math.min(1180, parent.width)
        anchors { horizontalCenter: parent.horizontalCenter; top: parent.top; bottom: parent.bottom; topMargin: 28 }
        spacing: 16

        // 1. Workbench Header Row
        RowLayout {
            Layout.fillWidth: true
            spacing: 12

            Text {
                text: "直播频道"
                color: Theme.tx
                font.pixelSize: Theme.fontPageTitle
                font.weight: Font.Bold
                font.letterSpacing: -0.35
            }

            Flickable {
                visible: livePage.configLives.length > 0
                Layout.preferredWidth: Math.min(sourceRow.implicitWidth, 420)
                Layout.preferredHeight: 30
                contentWidth: sourceRow.implicitWidth
                contentHeight: 30
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                Row {
                    id: sourceRow
                    spacing: 6
                    Repeater {
                        model: livePage.configLives
                        delegate: CinemaPillButton {
                            required property var modelData
                            required property int index
                            variant: livePage.activeSourceIndex === index ? "primary" : "glass"
                            buttonHeight: 28; fontSize: Theme.fontMicro; backdropSource: livePage.backdropSource
                            iconName: "tv"; iconSize: 12
                            text: String(modelData.name || ("直播源 " + (index + 1)))
                            onClicked: livePage.selectLiveSource(index)
                        }
                    }
                }
            }

            RowLayout {
                visible: livePage.totalChannelCount > 0 || livePage.loadingPlaylist
                spacing: 6
                SearchSpinner { visible: livePage.loadingPlaylist; implicitWidth: 13; implicitHeight: 13 }
                Text {
                    text: livePage.loadingPlaylist ? "正在同步…" : ("共 " + livePage.totalChannelCount + " 个频道")
                    color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 })
                }
            }

            Item { Layout.fillWidth: true }

            // Real-time search box (only shown when channels exist)
            TextField {
                id: channelSearchField
                visible: livePage.totalChannelCount > 0
                Layout.preferredWidth: Math.min(240, Math.max(170, workbenchCol.width * 0.24))
                implicitHeight: 36
                leftPadding: 34; rightPadding: text.length > 0 ? 32 : 12; topPadding: 0; bottomPadding: 0
                verticalAlignment: TextInput.AlignVCenter
                placeholderText: "搜索频道名称或分组…"
                color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: Theme.fontLabel
                selectionColor: Theme.accentSoft; selectedTextColor: Theme.tx; selectByMouse: true
                onTextChanged: livePage.channelSearchQuery = text
                background: Rectangle {
                    implicitHeight: 36; radius: Theme.radiusMd; color: Theme.surfaceWell
                    border.width: 1; border.color: channelSearchField.activeFocus ? Theme.accentLine : Theme.line
                }
                IrisIcon {
                    anchors { left: parent.left; leftMargin: 11; verticalCenter: parent.verticalCenter }
                    name: "search"; size: 14; color: channelSearchField.activeFocus ? Theme.accent : Theme.tx3
                }
                CinemaPillButton {
                    visible: channelSearchField.text.length > 0
                    anchors { right: parent.right; rightMargin: 4; verticalCenter: parent.verticalCenter }
                    variant: "circle"; buttonHeight: 26; iconName: "x"; iconSize: 12; backdropSource: livePage.backdropSource
                    Accessible.name: "清空搜索"; onClicked: channelSearchField.text = ""
                }
            }

            CinemaPillButton {
                visible: livePage.activeSourceUrl.length > 0
                variant: "glass"; buttonHeight: 36; fontSize: Theme.fontLabel; backdropSource: livePage.backdropSource
                iconName: "refresh"; iconSize: 13; enabled: !livePage.loadingPlaylist
                text: livePage.loadingPlaylist ? "同步中" : "刷新"
                onClicked: livePage.retryActiveSource()
            }

            CinemaPillButton {
                variant: livePage.addDrawerOpen ? "primary" : "glass"
                buttonHeight: 36; fontSize: Theme.fontLabel; backdropSource: livePage.backdropSource
                iconName: livePage.addDrawerOpen ? "x" : "plus"; iconSize: 13
                text: livePage.addDrawerOpen ? "收起" : "添加"
                onClicked: {
                    if (livePage.addDrawerOpen) { livePage.addDrawerOpen = false; livePage.inputError = "" }
                    else livePage.openAddPanel(livePage.addMode)
                }
            }
        }

        // 2. Collapsible Optical Glass Add Drawer
        Item {
            visible: livePage.addDrawerOpen
            Layout.fillWidth: true
            Layout.preferredHeight: livePage.addDrawerOpen ? addBox.implicitHeight + 28 : 0

            GlassSurface { anchors.fill: parent; variant: "surface"; radius: Theme.radiusXl; backdropSource: livePage.backdropSource }

            ColumnLayout {
                id: addBox
                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 18; rightMargin: 18 }
                spacing: 12

                RowLayout {
                    Layout.fillWidth: true; spacing: 8
                    CinemaPillButton {
                        variant: livePage.addMode === "playlist" ? "primary" : "glass"
                        buttonHeight: 32; fontSize: Theme.fontCaption; backdropSource: livePage.backdropSource
                        text: "导入 M3U / TXT 订阅"
                        onClicked: livePage.openAddPanel("playlist")
                    }
                    CinemaPillButton {
                        variant: livePage.addMode === "channel" ? "primary" : "glass"
                        buttonHeight: 32; fontSize: Theme.fontCaption; backdropSource: livePage.backdropSource
                        text: "添加直连频道"
                        onClicked: livePage.openAddPanel("channel")
                    }
                    Item { Layout.fillWidth: true }
                    Text {
                        text: livePage.addMode === "playlist" ? "解析后按分组展示在下方工作台" : "自动持久化至本地「自建直连」"
                        color: Theme.tx3; font.pixelSize: Theme.fontMicro
                    }
                }

                RowLayout {
                    Layout.fillWidth: true; spacing: 10; visible: livePage.addMode === "playlist"
                    LiveInput {
                        id: playlistUrlField
                        Layout.fillWidth: true
                        placeholderText: "粘贴 M3U / TXT 直播源 URL（如 https://.../iptv.m3u）"
                        onAccepted: livePage.loadCustomPlaylist(playlistUrlField.text)
                    }
                    CinemaPillButton {
                        variant: "primary"; buttonHeight: 36; fontSize: Theme.fontLabel
                        iconName: "download"; iconSize: 13; text: "解析订阅"
                        onClicked: livePage.loadCustomPlaylist(playlistUrlField.text)
                    }
                }

                RowLayout {
                    Layout.fillWidth: true; spacing: 10; visible: livePage.addMode === "channel"
                    LiveInput { id: streamTitleField; Layout.preferredWidth: 190; placeholderText: "频道名称（如 CCTV-1）" }
                    LiveInput {
                        id: streamUrlField
                        Layout.fillWidth: true
                        placeholderText: "直播流地址（https://.../live.m3u8 / .flv / rtmp://）"
                        onAccepted: livePage.addCustomChannel(streamTitleField.text, streamUrlField.text, true)
                    }
                    CinemaPillButton {
                        variant: "primary"; buttonHeight: 36; fontSize: Theme.fontLabel
                        iconName: "play"; iconSize: 13; text: "保存并放映"
                        onClicked: livePage.addCustomChannel(streamTitleField.text, streamUrlField.text, true)
                    }
                }

                Text {
                    visible: livePage.inputError.length > 0
                    Layout.fillWidth: true; text: livePage.inputError
                    color: Theme.err; font.pixelSize: Theme.fontCaption; wrapMode: Text.WordWrap
                }
            }
        }

        // 3. Friendly Chinese Error Banner
        Rectangle {
            visible: livePage.statusError.length > 0
            Layout.fillWidth: true
            Layout.preferredHeight: errorBannerCol.implicitHeight + 20
            radius: Theme.radiusLg
            color: Qt.alpha(Theme.err, Theme.darkMode ? 0.12 : 0.08)
            border.width: 1; border.color: Qt.alpha(Theme.err, 0.30)

            ColumnLayout {
                id: errorBannerCol
                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 14; rightMargin: 14 }
                spacing: 8

                RowLayout {
                    Layout.fillWidth: true; spacing: 10
                    IrisIcon { name: "info"; size: 15; color: Theme.err }
                    Text { Layout.fillWidth: true; text: livePage.statusError; color: Theme.err; font.pixelSize: Theme.fontCaption; font.weight: Font.Medium; elide: Text.ElideRight }
                    CinemaPillButton {
                        visible: livePage.rawStatusError.length > 0; variant: "glass"; buttonHeight: 28; fontSize: Theme.fontMicro; backdropSource: livePage.backdropSource
                        text: livePage.errorDetailsOpen ? "收起详情" : "详情"
                        ToolTip.visible: hovered && !livePage.errorDetailsOpen; ToolTip.text: livePage.rawStatusError
                        onClicked: livePage.errorDetailsOpen = !livePage.errorDetailsOpen
                    }
                    CinemaPillButton {
                        visible: livePage.activeSourceUrl.length > 0; variant: "primary"; buttonHeight: 28; fontSize: Theme.fontMicro; iconName: "refresh"; iconSize: 12
                        enabled: !livePage.loadingPlaylist; text: "重试"; onClicked: livePage.retryActiveSource()
                    }
                }

                Text {
                    visible: livePage.errorDetailsOpen && livePage.rawStatusError.length > 0; Layout.fillWidth: true
                    text: livePage.rawStatusError; color: Theme.tx3; font.pixelSize: Theme.fontMicro; font.family: "Consolas"; wrapMode: Text.WrapAnywhere
                }
            }
        }

        // 4. Centered Empty State (when 0 channels are configured)
        Item {
            visible: livePage.totalChannelCount === 0
            Layout.fillWidth: true
            Layout.fillHeight: true

            ColumnLayout {
                anchors.centerIn: parent
                width: Math.min(460, parent.width - 32)
                spacing: 14

                Item {
                    Layout.alignment: Qt.AlignHCenter
                    Layout.preferredWidth: 56; Layout.preferredHeight: 56
                    GlassSurface { anchors.fill: parent; variant: "surface"; radius: 16; backdropSource: livePage.backdropSource }
                    Rectangle {
                        anchors.fill: parent; radius: 16
                        color: Theme.accentSoft; opacity: 0.55
                        border.width: 1; border.color: Theme.accentLine
                    }
                    IrisIcon {
                        anchors.centerIn: parent; visible: !livePage.loadingPlaylist
                        name: "live"; size: 26; color: Theme.accent
                    }
                    SearchSpinner {
                        anchors.centerIn: parent; visible: livePage.loadingPlaylist
                        implicitWidth: 22; implicitHeight: 22
                    }
                }

                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: livePage.loadingPlaylist ? "正在同步直播频道…" : "尚未配置直播频道"
                    color: Theme.tx; font.pixelSize: Theme.fontModalTitle; font.weight: Font.Bold; font.letterSpacing: -0.3
                }

                Text {
                    Layout.fillWidth: true
                    horizontalAlignment: Text.AlignHCenter; wrapMode: Text.Wrap
                    text: livePage.loadingPlaylist
                        ? "正在拉取并解析直播源订阅与节目单，请稍候"
                        : "导入 M3U / TXT 直播源订阅链接，或添加单条 HLS / FLV / RTMP 直连流"
                    color: Theme.tx3; font.pixelSize: Theme.fontLabel; lineHeight: 1.45
                }

                RowLayout {
                    visible: !livePage.loadingPlaylist
                    Layout.alignment: Qt.AlignHCenter
                    Layout.topMargin: 4
                    spacing: 12

                    CinemaPillButton {
                        variant: "primary"; buttonHeight: 38; fontSize: Theme.fontLabel
                        iconName: "download"; iconSize: 14; text: "导入 M3U 订阅"
                        onClicked: livePage.openAddPanel("playlist")
                    }

                    CinemaPillButton {
                        variant: "glass"; buttonHeight: 38; fontSize: Theme.fontLabel; backdropSource: livePage.backdropSource
                        iconName: "plus"; iconSize: 14; text: "添加直连频道"
                        onClicked: livePage.openAddPanel("channel")
                    }
                }
            }
        }

        // 5. Horizontal Group Tabs (shown when channels exist)
        Item {
            visible: livePage.totalChannelCount > 0
            Layout.fillWidth: true
            Layout.preferredHeight: 38

            Rectangle { anchors { left: parent.left; right: parent.right; bottom: parent.bottom } height: 1; color: Theme.line }

            Flickable {
                anchors.fill: parent
                contentWidth: groupTabsContainer.width
                contentHeight: 38
                clip: true
                boundsBehavior: Flickable.StopAtBounds

                Item {
                    id: groupTabsContainer
                    width: groupTabsRow.implicitWidth
                    height: 38

                    Row {
                        id: groupTabsRow
                        height: 38
                        spacing: 24

                        Repeater {
                            id: groupRepeater
                            model: livePage.combinedGroups
                            delegate: Button {
                                id: grpBtn
                                required property var modelData
                                readonly property bool active: livePage.activeGroupObj && livePage.activeGroupObj.key === modelData.key
                                height: 38; hoverEnabled: true; padding: 0; leftPadding: 2; rightPadding: 2
                                onClicked: {
                                    livePage.activeGroupKey = modelData.key
                                    var chs = modelData.channels || []
                                    livePage.selectedChannelData = chs.length > 0 ? chs[0] : null
                                    livePage.selectedStreamLineIndex = 0
                                }
                                HoverHandler { cursorShape: Qt.PointingHandCursor }
                                PressScale { pressed: grpBtn.down; hoverScale: 1.02; pressScale: 0.96 }
                                background: null
                                contentItem: Text {
                                    text: grpBtn.modelData.name
                                    color: grpBtn.active ? Theme.tx : (grpBtn.hovered ? Theme.tx : Theme.tx3)
                                    font.pixelSize: Theme.fontBody
                                    font.weight: grpBtn.active ? Font.DemiBold : Font.Medium
                                    verticalAlignment: Text.AlignVCenter
                                    Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                                }
                            }
                        }
                    }

                    Rectangle {
                        id: activeTabIndicator
                        readonly property Item targetTab: {
                            var count = groupRepeater.count
                            if (count === 0) return null
                            var idx = livePage.activeGroupIndex
                            return (idx >= 0 && idx < count) ? groupRepeater.itemAt(idx) : null
                        }
                        visible: targetTab !== null
                        anchors.bottom: parent.bottom
                        height: 2
                        radius: 1
                        color: Theme.accent
                        x: targetTab ? targetTab.x : 0
                        width: targetTab ? targetTab.width : 0
                        Behavior on x { enabled: activeTabIndicator.targetTab !== null && !Motion.reduced; SpringAnimation { spring: 5.4; damping: 0.33; epsilon: 0.5 } }
                        Behavior on width { enabled: activeTabIndicator.targetTab !== null && !Motion.reduced; SpringAnimation { spring: 5.4; damping: 0.33; epsilon: 0.5 } }
                    }
                }
            }
        }

        // 6. Adaptive 3-4 Column Channel Card Grid
        Item {
            visible: livePage.totalChannelCount > 0
            Layout.fillWidth: true
            Layout.fillHeight: true

            GridView {
                id: channelGrid
                anchors { fill: parent; rightMargin: -gap }
                topMargin: 2
                bottomMargin: 28
                clip: true
                cacheBuffer: 420
                boundsBehavior: Flickable.StopAtBounds
                ScrollBar.vertical: CatalogScrollBar {}

                readonly property int gap: 14
                readonly property int columns: width >= 1040 ? 4 : (width >= 720 ? 3 : (width >= 440 ? 2 : 1))
                cellWidth: Math.floor(width / columns)
                cellHeight: 92 + gap
                model: livePage.filteredChannels

                delegate: Item {
                    id: cardItem
                    required property var modelData
                    required property int index

                    readonly property bool cardHovered: cardHover.hovered || cardMouse.containsMouse
                    readonly property var urls: livePage.channelUrls(modelData)
                    readonly property int activeLineIdx: livePage.selectedLineFor(modelData)
                    readonly property string activeLineUrl: urls.length > 0 ? String(urls[Math.min(activeLineIdx, urls.length - 1)] || "") : ""
                    readonly property string protoLabel: modelData.quality ? String(modelData.quality) : livePage.detectProto(activeLineUrl)
                    readonly property string logoUrl: modelData.logo ? String(modelData.logo) : ""
                    readonly property var epgInfo: livePage.findEpgInfo(modelData)
                    readonly property bool isCustomItem: livePage.isCustomChannel(modelData)
                    readonly property string groupBadge: (livePage.activeGroupObj && livePage.activeGroupObj.isAll && modelData.group) ? String(modelData.group) : ""

                    width: Math.max(0, channelGrid.cellWidth - channelGrid.gap)
                    height: 92

                    PressScale { target: cardSurfaceWrap; pressed: cardMouse.pressed; hoverScale: 1.014; pressScale: 0.986 }

                    Item {
                        id: cardSurfaceWrap
                        anchors.fill: parent

                        GlassSurface { anchors.fill: parent; variant: "surface"; radius: Theme.radiusLg; backdropSource: livePage.backdropSource }

                        Rectangle {
                            anchors.fill: parent
                            radius: Theme.radiusLg
                            color: cardItem.cardHovered ? Theme.fill : "transparent"
                            border.width: 1
                            border.color: cardItem.cardHovered ? Theme.accentLine : "transparent"
                            Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                            Behavior on border.color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                        }

                        HoverHandler { id: cardHover }

                        MouseArea {
                            id: cardMouse
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: livePage.launchChannel(cardItem.modelData, cardItem.activeLineIdx)
                        }

                        RowLayout {
                            anchors { fill: parent; leftMargin: 14; rightMargin: 14; topMargin: 12; bottomMargin: 12 }
                            spacing: 12

                            // Left: Channel Number Badge or Rounded Channel Logo
                            Rectangle {
                                Layout.preferredWidth: 40; Layout.preferredHeight: 40; radius: Theme.radiusMd
                                color: cardItem.cardHovered ? Theme.accentSoft : Theme.surfaceWell
                                border.width: 1; border.color: cardItem.cardHovered ? Theme.accentLine : Theme.line

                                Text {
                                    anchors.centerIn: parent
                                    visible: logoImg.status !== Image.Ready
                                    text: livePage.formatChannelNo(cardItem.index)
                                    color: cardItem.cardHovered ? Theme.accent : Theme.tx2
                                    font.pixelSize: Theme.fontLabel; font.weight: Font.Bold; font.features: ({ "tnum": 1 })
                                }

                                Image {
                                    id: logoImg
                                    anchors { fill: parent; margins: 5 }
                                    visible: cardItem.logoUrl.length > 0 && status === Image.Ready
                                    source: cardItem.logoUrl.length > 0 ? CoreBridge.posterImageUrl(cardItem.logoUrl) : ""
                                    fillMode: Image.PreserveAspectFit; asynchronous: true
                                }
                            }

                            // Center: Channel Title + EPG / Protocol + Quick Line Switcher
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 3

                                Text {
                                    Layout.fillWidth: true
                                    text: String(cardItem.modelData.name || "未命名频道")
                                    color: Theme.tx; font.pixelSize: Theme.fontBody; font.weight: Font.DemiBold; elide: Text.ElideRight
                                }

                                Text {
                                    Layout.fillWidth: true
                                    color: cardItem.epgInfo.now.length > 0 ? Theme.tx2 : Theme.tx3
                                    font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 }); elide: Text.ElideRight
                                    text: {
                                        if (cardItem.epgInfo.now.length > 0) return "正在播出 · " + cardItem.epgInfo.now
                                        var parts = [cardItem.protoLabel]
                                        if (cardItem.urls.length > 1) parts.push(cardItem.urls.length + " 条线路")
                                        else if (cardItem.groupBadge.length > 0) parts.push(cardItem.groupBadge)
                                        return parts.join(" · ")
                                    }
                                }

                                Row {
                                    visible: cardItem.urls.length > 1
                                    Layout.topMargin: 2
                                    spacing: 5
                                    Repeater {
                                        model: Math.min(cardItem.urls.length, 4)
                                        delegate: Rectangle {
                                            id: lineChip
                                            required property int index
                                            readonly property bool lineSelected: cardItem.activeLineIdx === index
                                            width: lineLabel.implicitWidth + 12; height: 20; radius: 6
                                            color: lineSelected ? Theme.accentSoft : (lineHover.hovered ? Theme.fill2 : Theme.fill)
                                            border.width: 1; border.color: lineSelected ? Theme.accentLine : Theme.line
                                            Text {
                                                id: lineLabel
                                                anchors.centerIn: parent
                                                text: "线" + (lineChip.index + 1)
                                                color: lineChip.lineSelected ? Theme.accent : Theme.tx3
                                                font.pixelSize: Theme.fontMicro; font.weight: lineChip.lineSelected ? Font.DemiBold : Font.Medium; font.features: ({ "tnum": 1 })
                                            }
                                            HoverHandler { id: lineHover }
                                            MouseArea {
                                                anchors.fill: parent
                                                cursorShape: Qt.PointingHandCursor
                                                onClicked: livePage.setLineFor(cardItem.modelData, lineChip.index)
                                            }
                                        }
                                    }
                                }
                            }

                            // Right: Optional Delete (Custom) + Play Indicator
                            RowLayout {
                                spacing: 6

                                CinemaPillButton {
                                    visible: cardItem.isCustomItem
                                    variant: "circle"; buttonHeight: 28; iconName: "trash"; iconSize: 13
                                    backdropSource: livePage.backdropSource
                                    opacity: (cardItem.cardHovered || hovered) ? 0.95 : 0.45
                                    ToolTip.visible: hovered; ToolTip.text: "删除自建频道"; Accessible.name: "删除自建频道"
                                    Behavior on opacity { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs } }
                                    onClicked: livePage.removeCustomChannelByItem(cardItem.modelData)
                                }

                                Rectangle {
                                    Layout.preferredWidth: 30; Layout.preferredHeight: 30; radius: 15
                                    color: cardItem.cardHovered ? Theme.accent : Theme.fill
                                    border.width: 1; border.color: cardItem.cardHovered ? Theme.accent : Theme.line
                                    Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                                    IrisIcon {
                                        anchors { centerIn: parent; horizontalCenterOffset: 1 }
                                        name: "play"; size: 11
                                        color: cardItem.cardHovered ? Theme.accentTx : Theme.tx2
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Empty Search Result Overlay inside populated state
            ColumnLayout {
                anchors.centerIn: parent
                width: Math.min(360, parent.width - 32)
                visible: channelGrid.count === 0
                spacing: 10

                IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "search"; size: 24; color: Theme.tx3 }
                Text {
                    Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.WordWrap
                    color: Theme.tx2; font.pixelSize: Theme.fontLabel
                    text: livePage.channelSearchQuery.trim().length > 0
                        ? ("未找到匹配「" + livePage.channelSearchQuery.trim() + "」的频道")
                        : "当前分组暂无可用频道"
                }
                RowLayout {
                    visible: livePage.channelSearchQuery.trim().length > 0
                    Layout.alignment: Qt.AlignHCenter
                    spacing: 8
                    CinemaPillButton {
                        visible: livePage.activeGroupKey !== "all"
                        variant: "primary"; buttonHeight: 32; fontSize: Theme.fontCaption
                        text: "在全部频道中搜索"
                        onClicked: livePage.activeGroupKey = "all"
                    }
                    CinemaPillButton {
                        variant: "glass"; buttonHeight: 32; fontSize: Theme.fontCaption; backdropSource: livePage.backdropSource
                        text: "清空搜索"
                        onClicked: channelSearchField.text = ""
                    }
                }
            }
        }
    }

    component LiveInput: TextField {
        id: inputCtrl
        implicitHeight: 36
        leftPadding: 12; rightPadding: 12; topPadding: 0; bottomPadding: 0
        verticalAlignment: TextInput.AlignVCenter
        color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: Theme.fontLabel
        selectionColor: Theme.accentSoft; selectedTextColor: Theme.tx; selectByMouse: true
        background: Rectangle {
            implicitHeight: 36; radius: Theme.radiusMd; color: Theme.surfaceWell
            border.width: 1; border.color: inputCtrl.activeFocus ? Theme.accentLine : Theme.line
        }
    }
}
