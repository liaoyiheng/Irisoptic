pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import QtQuick.Layouts
import Irisoptic.Desktop
import Irisoptic.Core 1.0

Item {
    id: paletteRoot

    property bool opened: false
    property int selectedIndex: 0
    property list<var> filteredItems: []
    property Item backdropSource: null
    readonly property string keyword: queryInput.text.trim()
    readonly property int searchableSiteCount: Array.from(CoreBridge.activeSites || []).filter(function(site) {
        return site.enabled && site.searchable
    }).length

    signal navigateRequested(string pageId)
    signal sourceModalRequested()
    signal siteSelected(string siteKey, string siteName)
    signal searchRequested(string query)
    signal closed()

    anchors.fill: parent
    visible: opened || card.visible || scrim.visible
    z: 110

    function openPalette() {
        queryInput.text = ""
        selectedIndex = 0
        rebuildItems()
        opened = true
        queryInput.forceActiveFocus()
    }

    function closePalette() {
        if (!opened) return
        opened = false
        closed()
    }

    function buildAllCommands() {
        var list = [
            {
                icon: "layers",
                label: "打开多仓与站点管理",
                sub: "配置导入 · 站点启停 · 解析器",
                keys: "多仓 站点 配置 管理 导入 source repo",
                action: "sourceModal",
                payload: ""
            },
            {
                icon: "home",
                label: "前往放映室",
                sub: "豆瓣精选与 TVBoxOSC 引擎工作台",
                keys: "放映室 推荐 主页 首页 豆瓣 home",
                action: "nav",
                payload: "home"
            },
            {
                icon: "grid",
                label: "前往站源片库",
                sub: "按子站动态浏览与条件筛选",
                keys: "站源片库 片库 分类 电影 剧集 catalog",
                action: "nav",
                payload: "catalog"
            },
            {
                icon: "live",
                label: "前往直播台",
                sub: "M3U / IPTV 与直连直播流",
                keys: "直播台 直播 频道 iptv live",
                action: "nav",
                payload: "live"
            },
            {
                icon: "search",
                label: "前往全站检索",
                sub: "跨站点流式并行检索影片",
                keys: "全站检索 搜索 聚合 search",
                action: "nav",
                payload: "search"
            },
            {
                icon: "heart",
                label: "前往我的片单",
                sub: "本地收藏片单 · 本地视频 · 网盘",
                keys: "我的片单 收藏 文件 网盘 library cloud",
                action: "nav",
                payload: "library"
            },
            {
                icon: "clock",
                label: "查看观看记录",
                sub: "本地 SQLite 续播与进度记录",
                keys: "观看记录 历史 续播 records history",
                action: "nav",
                payload: "records"
            },
            {
                icon: "cast",
                label: "前往多端互联",
                sub: "局域网推送 · 浏览器遥控 · 脱敏备份",
                keys: "多端互联 连接 投屏 dlna cast connect",
                action: "nav",
                payload: "connect"
            },
            {
                icon: "gear",
                label: "打开系统设置",
                sub: "首页推荐来源 · 外观 · 账号 · 诊断",
                keys: "设置 偏好 账号 豆瓣 settings",
                action: "nav",
                payload: "settings"
            },
            {
                icon: Theme.darkMode ? "sun" : "moon",
                label: Theme.darkMode ? "切换为浅色主题" : "切换为深色主题",
                sub: "Optical Prism 深色 / 浅色光学主题",
                keys: "主题 深色 浅色 暗色 亮色 theme dark light",
                action: "toggleTheme",
                payload: ""
            }
        ]

        var sites = CoreBridge.activeSites || []
        for (var i = 0; i < sites.length; i++) {
            var s = sites[i]
            var sKey = String(s.key || "")
            var sName = String(s.name || sKey)
            var sProto = String(s.protocol || "VOD")
            list.push({
                icon: "globe",
                label: "切换默认站点：" + sName,
                sub: sProto + " · key: " + sKey,
                keys: ("站点 切换 " + sName + " " + sKey + " " + sProto).toLowerCase(),
                action: "site",
                payload: sKey,
                siteName: sName
            })
        }
        return list
    }

    function rebuildItems() {
        var kw = queryInput.text.trim().toLowerCase()
        var all = buildAllCommands()
        var result = []

        if (kw.length === 0) {
            result = all.slice(0, 8)
        } else {
            for (var i = 0; i < all.length; i++) {
                var item = all[i]
                if (item.label.toLowerCase().indexOf(kw) !== -1
                    || item.sub.toLowerCase().indexOf(kw) !== -1
                    || item.keys.toLowerCase().indexOf(kw) !== -1) {
                    result.push(item)
                    if (result.length >= 8) break
                }
            }
        }

        if (kw.length > 0) {
            var searchLabel = searchableSiteCount > 0
                ? ("在全部 " + searchableSiteCount + " 个子站并发搜索“" + keyword + "”")
                : ("在全部子站并发搜索“" + keyword + "”")
            result.unshift({
                icon: "search",
                label: searchLabel,
                sub: "跨站并发模糊检索 · 回车直达",
                keys: keyword.toLowerCase(),
                action: "search",
                payload: keyword
            })
        }
        filteredItems = result
        selectedIndex = Math.max(0, Math.min(selectedIndex, result.length - 1))
    }

    function executeItem(item) {
        if (!opened) return
        closePalette()
        if (item.action === "search") {
            searchRequested(item.payload)
        } else if (item.action === "sourceModal") {
            sourceModalRequested()
        } else if (item.action === "nav") {
            navigateRequested(item.payload)
        } else if (item.action === "toggleTheme") {
            Theme.darkMode = !Theme.darkMode
        } else if (item.action === "site") {
            siteSelected(item.payload, item.siteName || item.payload)
        }
    }

    function triggerEnter() {
        if (filteredItems.length > 0) executeItem(filteredItems[selectedIndex])
    }

    ModalScrim {
        id: scrim
        anchors.fill: parent
        shown: paletteRoot.opened
        backdropSource: paletteRoot.backdropSource
        onDismissed: paletteRoot.closePalette()
    }

    SheetTransition {
        id: card
        shown: paletteRoot.opened
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.top: parent.top
        anchors.topMargin: 80
        transformOrigin: Item.Top
        width: Math.min(620, paletteRoot.width * 0.92)
        height: cmdCol.implicitHeight

        GlassSurface {
            anchors.fill: parent
            backdropSource: paletteRoot.backdropSource
            variant: "sheet"
            radius: Theme.radiusCard
        }

        MouseArea {
            anchors.fill: parent
            onWheel: function(wheel) { wheel.accepted = true }
        }

        ColumnLayout {
            id: cmdCol
            anchors {
                left: parent.left
                right: parent.right
            }
            spacing: 0

            Item {
                Layout.fillWidth: true
                implicitHeight: 56

                Rectangle {
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                    height: 1
                    color: Theme.line
                }

                RowLayout {
                    anchors {
                        fill: parent
                        leftMargin: 20
                        rightMargin: 20
                    }
                    spacing: 12

                    IrisIcon {
                        name: "search"
                        size: 18
                        color: Theme.tx3
                    }

                    TextInput {
                        id: queryInput
                        Layout.fillWidth: true
                        color: Theme.tx
                        selectionColor: Theme.accentSoft
                        selectedTextColor: Theme.tx
                        font.pixelSize: Theme.fontSectionTitle
                        clip: true

                        Text {
                            anchors.verticalCenter: parent.verticalCenter
                            visible: queryInput.text.length === 0
                            text: "输入片名、首字母（如 MCJJ / GDZW），回车并发检索多子站"
                            color: Theme.tx3
                            font.pixelSize: Theme.fontSectionTitle
                        }

                        onTextChanged: {
                            paletteRoot.selectedIndex = 0
                            paletteRoot.rebuildItems()
                        }

                        Keys.onEscapePressed: paletteRoot.closePalette()
                        Keys.onUpPressed: {
                            if (paletteRoot.filteredItems.length > 0) {
                                paletteRoot.selectedIndex = (paletteRoot.selectedIndex - 1 + paletteRoot.filteredItems.length)
                                    % paletteRoot.filteredItems.length
                            }
                        }
                        Keys.onDownPressed: {
                            if (paletteRoot.filteredItems.length > 0) {
                                paletteRoot.selectedIndex = (paletteRoot.selectedIndex + 1)
                                    % paletteRoot.filteredItems.length
                            }
                        }
                        Keys.onReturnPressed: paletteRoot.triggerEnter()
                        Keys.onEnterPressed: paletteRoot.triggerEnter()
                    }

                    CinemaPillButton {
                        visible: queryInput.text.length > 0
                        variant: "glass"
                        buttonHeight: 28
                        fontSize: Theme.fontCaption
                        leftPadding: 12
                        rightPadding: 12
                        focusPolicy: Qt.NoFocus
                        text: "清空"
                        backdropSource: paletteRoot.backdropSource
                        onClicked: {
                            queryInput.clear()
                            queryInput.forceActiveFocus()
                        }
                    }

                    Rectangle {
                        implicitWidth: escTxt.implicitWidth + 14
                        implicitHeight: 22
                        radius: Theme.radiusSm
                        color: Theme.surfaceWell
                        border.width: 1
                        border.color: Theme.line2

                        Text {
                            id: escTxt
                            anchors.centerIn: parent
                            text: "ESC"
                            color: Theme.tx3
                            font.pixelSize: 11
                            font.weight: Font.Medium
                            font.features: ({ "tnum": 1 })
                        }
                    }
                }
            }

            ListView {
                id: cmdListView
                Layout.fillWidth: true
                Layout.margins: 8
                Layout.leftMargin: 12
                Layout.rightMargin: 12
                Layout.preferredHeight: Math.min(416, cmdListView.contentHeight,
                    Math.max(52, paletteRoot.height - card.anchors.topMargin - 180))
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                model: paletteRoot.filteredItems
                currentIndex: paletteRoot.selectedIndex
                ScrollBar.vertical: CatalogScrollBar {}

                SlidingPill {
                    parent: cmdListView.contentItem
                    targetItem: cmdListView.currentItem
                    z: -1
                    radius: Theme.radiusMd
                    color: Theme.fill2
                }

                delegate: HairlineRow {
                    id: commandRow
                    required property int index
                    required property var modelData
                    readonly property bool active: paletteRoot.selectedIndex === index
                    readonly property bool searchAction: modelData.action === "search"
                    readonly property string posterUrl: modelData.posterUrl ? String(modelData.posterUrl) : ""
                    readonly property bool hasPoster: posterUrl.length > 0
                    readonly property bool canPlayItem: Boolean(modelData.canPlay) || hasPoster

                    width: cmdListView.width
                    minHeight: hasPoster ? 68 : 52
                    verticalPadding: 10
                    horizontalPadding: 12
                    iconName: ""
                    title: String(modelData.label || "")
                    subtitle: searchAction ? "" : String(modelData.sub || "")
                    highlighted: searchAction
                    showDivider: index < cmdListView.count - 1
                    onClicked: paletteRoot.executeItem(modelData)

                    leading: Item {
                        Layout.preferredWidth: commandRow.hasPoster ? 32 : 16
                        Layout.preferredHeight: commandRow.hasPoster ? 48 : 16
                        Layout.alignment: Qt.AlignVCenter

                        IrisIcon {
                            anchors.centerIn: parent
                            visible: !commandRow.hasPoster
                            name: String(commandRow.modelData.icon || "info")
                            size: 16
                            color: commandRow.searchAction || commandRow.active ? Theme.accent : Theme.tx2
                        }

                        Rectangle {
                            id: posterMask
                            anchors.fill: parent
                            radius: Theme.radiusSm
                            visible: false
                            layer.enabled: true
                        }

                        Image {
                            anchors.fill: parent
                            visible: commandRow.hasPoster
                            source: commandRow.posterUrl
                            sourceSize: Qt.size(64, 96)
                            fillMode: Image.PreserveAspectCrop
                            asynchronous: true
                            mipmap: true
                            layer.enabled: commandRow.hasPoster
                            layer.effect: MultiEffect {
                                maskEnabled: true
                                maskSource: posterMask
                                maskThresholdMin: 0.5
                                maskSpreadAtMin: 0.5
                            }
                        }
                    }

                    HoverHandler {
                        onHoveredChanged: {
                            if (hovered) paletteRoot.selectedIndex = commandRow.index
                        }
                    }

                    Text {
                        visible: commandRow.searchAction
                        text: "回车直达"
                        color: Theme.accent
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.Medium
                    }

                    Button {
                        id: rowPlayBtn
                        visible: commandRow.canPlayItem
                        width: 34
                        height: 34
                        padding: 0
                        hoverEnabled: true
                        Accessible.name: "播放 " + commandRow.title
                        onClicked: paletteRoot.executeItem(commandRow.modelData)
                        PressScale { pressed: rowPlayBtn.down; hoverScale: 1.05; pressScale: 0.95 }
                        background: Rectangle {
                            radius: 17
                            color: Theme.priBg
                            opacity: rowPlayBtn.hovered && !rowPlayBtn.down ? 0.92 : 1.0
                        }
                        contentItem: Item {
                            IrisIcon {
                                anchors.centerIn: parent
                                anchors.horizontalCenterOffset: 1
                                name: "play"
                                size: 14
                                color: Theme.priTx
                            }
                        }
                    }

                    Rectangle {
                        visible: commandRow.active && !commandRow.searchAction && !commandRow.canPlayItem
                        implicitWidth: enterTxt.implicitWidth + 10
                        implicitHeight: 20
                        radius: Theme.radiusSm
                        color: Theme.surfaceWell
                        border.width: 1
                        border.color: Theme.line2

                        Text {
                            id: enterTxt
                            anchors.centerIn: parent
                            text: "Enter"
                            color: Theme.tx3
                            font.pixelSize: Theme.fontMicro
                            font.weight: Font.Medium
                            font.features: ({ "tnum": 1 })
                        }
                    }
                }
            }

            Text {
                visible: paletteRoot.keyword.length > 0 && paletteRoot.filteredItems.length === 1
                Layout.fillWidth: true
                Layout.margins: 14
                Layout.topMargin: 16
                Layout.bottomMargin: 28
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                text: "未找到本地缓存匹配，按回车仍可向全部子站发起实时并发检索"
                color: Theme.tx3
                font.pixelSize: Theme.fontBody
            }
        }
    }
}
