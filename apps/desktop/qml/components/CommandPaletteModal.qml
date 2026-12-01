import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: paletteRoot

    property bool opened: false
    property int selectedIndex: 0
    property var filteredItems: []

    signal navigateRequested(string pageId)
    signal sourceModalRequested()
    signal siteSelected(string siteKey, string siteName)
    signal searchRequested(string query)
    signal toggleSidebarRequested()
    signal closed()

    anchors.fill: parent
    visible: opened
    z: 110

    function openPalette() {
        queryInput.text = ""
        selectedIndex = 0
        rebuildItems()
        opened = true
        paletteEnterAnim.restart()
        queryInput.forceActiveFocus()
    }

    function closePalette() {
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
                icon: "list",
                label: "折叠 / 展开左侧导航栏",
                sub: "快捷键 Ctrl+B",
                keys: "侧栏 折叠 展开 sidebar collapse",
                action: "toggleSidebar",
                payload: ""
            },
            {
                icon: Theme.darkMode ? "sun" : "moon",
                label: Theme.darkMode ? "切换为浅色主题" : "切换为深色主题",
                sub: "Cinema Atelier 深黑哑光 / 纯白哑光",
                keys: "主题 深色 浅色 暗色 亮色 theme dark light",
                action: "toggleTheme",
                payload: ""
            }
        ]

        var sites = CoreBridge.activeSites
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

        filteredItems = result
        selectedIndex = result.length > 0 ? Math.min(selectedIndex, result.length - 1) : 0
    }

    function executeItem(item) {
        closePalette()
        if (item.action === "sourceModal") {
            sourceModalRequested()
        } else if (item.action === "nav") {
            navigateRequested(item.payload)
        } else if (item.action === "toggleTheme") {
            Theme.darkMode = !Theme.darkMode
        } else if (item.action === "toggleSidebar") {
            toggleSidebarRequested()
        } else if (item.action === "site") {
            siteSelected(item.payload, item.siteName || item.payload)
        }
    }

    function triggerEnter() {
        if (filteredItems.length > 0 && selectedIndex >= 0 && selectedIndex < filteredItems.length) {
            executeItem(filteredItems[selectedIndex])
            return
        }
        var q = queryInput.text.trim()
        if (q.length > 0) {
            closePalette()
            searchRequested(q)
        }
    }

    ParallelAnimation {
        id: paletteEnterAnim
        NumberAnimation {
            target: paletteBackdrop
            property: "opacity"
            from: 0.0
            to: 1.0
            duration: 180
            easing.type: Easing.OutCubic
        }
        NumberAnimation {
            target: card
            property: "opacity"
            from: 0.0
            to: 1.0
            duration: 240
            easing.type: Easing.OutCubic
        }
        NumberAnimation {
            target: card
            property: "scale"
            from: 0.96
            to: 1.0
            duration: 240
            easing.type: Easing.OutCubic
        }
    }

    // Dimmed backdrop with wheel trap
    Rectangle {
        id: paletteBackdrop
        anchors.fill: parent
        color: Theme.darkMode ? "#99000000" : "#440B0B0E"

        MouseArea {
            anchors.fill: parent
            onClicked: paletteRoot.closePalette()
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    // Top-centered command card (560px)
    Rectangle {
        id: card
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.top: parent.top
        anchors.topMargin: 72
        transformOrigin: Item.Top
        width: Math.min(560, Math.max(360, paletteRoot.width - 48))
        height: Math.min(460, cmdCol.implicitHeight)
        radius: Theme.radiusXl
        color: Theme.bgElev
        border.width: 1
        border.color: Theme.line2
        clip: true

        // Fallback wheel & click shield
        MouseArea {
            anchors.fill: parent
            onWheel: function(wheel) { wheel.accepted = true }
        }

        ColumnLayout {
            id: cmdCol
            anchors.left: parent.left
            anchors.right: parent.right
            spacing: 0

            // Input bar (50px)
            Rectangle {
                Layout.fillWidth: true
                height: 50
                color: Theme.bgElev

                Rectangle {
                    anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
                    height: 1; color: Theme.line
                }

                RowLayout {
                    anchors.fill: parent
                    anchors.leftMargin: 16
                    anchors.rightMargin: 14
                    spacing: 10

                    IrisIcon {
                        name: "search"
                        size: 16
                        color: Theme.tx2
                    }

                    TextInput {
                        id: queryInput
                        Layout.fillWidth: true
                        color: Theme.tx
                        selectionColor: Theme.accentSoft
                        selectedTextColor: Theme.tx
                        font.pixelSize: 14
                        clip: true

                        Text {
                            anchors.verticalCenter: parent.verticalCenter
                            visible: queryInput.text.length === 0
                            text: "搜索影片、切站或执行命令..."
                            color: Theme.tx3
                            font.pixelSize: 14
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

                    Rectangle {
                        implicitWidth: escTxt.implicitWidth + 10
                        implicitHeight: 20
                        radius: 5
                        color: Theme.bgSunk
                        border.width: 1
                        border.color: Theme.line

                        Text {
                            id: escTxt
                            anchors.centerIn: parent
                            text: "Esc"
                            color: Theme.tx3
                            font.pixelSize: 10
                            font.family: "Consolas"
                        }
                    }
                }
            }

            // Empty match hint
            Item {
                visible: paletteRoot.filteredItems.length === 0
                Layout.fillWidth: true
                height: 76

                Text {
                    anchors.centerIn: parent
                    width: parent.width - 40
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.WordWrap
                    text: "未匹配到「" + queryInput.text.trim() + "」，按 Enter 可执行多站聚合搜索"
                    color: Theme.tx3
                    font.pixelSize: 13
                }
            }

            // Filtered command list
            ListView {
                id: cmdListView
                visible: paletteRoot.filteredItems.length > 0
                Layout.fillWidth: true
                Layout.preferredHeight: Math.min(384, paletteRoot.filteredItems.length * 52)
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                model: paletteRoot.filteredItems
                currentIndex: paletteRoot.selectedIndex
                ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

                delegate: Rectangle {
                    required property int index
                    required property var modelData
                    readonly property bool active: paletteRoot.selectedIndex === index

                    width: cmdListView.width
                    height: 52
                    color: active ? Theme.accentSoft : (cmdHover.containsMouse ? Theme.fill : "transparent")

                    Rectangle {
                        anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
                        height: 1; color: Theme.line
                    }

                    RowLayout {
                        anchors.fill: parent
                        anchors.leftMargin: 16
                        anchors.rightMargin: 16
                        spacing: 12

                        IrisIcon {
                            name: modelData.icon
                            size: 16
                            color: active ? Theme.accent : Theme.tx2
                        }

                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 2

                            Text {
                                Layout.fillWidth: true
                                text: modelData.label
                                color: Theme.tx
                                font.pixelSize: 13
                                font.weight: Font.Medium
                                elide: Text.ElideRight
                            }

                            Text {
                                Layout.fillWidth: true
                                text: modelData.sub
                                color: Theme.tx2
                                font.pixelSize: 11
                                elide: Text.ElideRight
                            }
                        }

                        Rectangle {
                            visible: active
                            implicitWidth: enterTxt.implicitWidth + 10
                            implicitHeight: 20
                            radius: 5
                            color: Theme.bgSunk
                            border.width: 1
                            border.color: Theme.line

                            Text {
                                id: enterTxt
                                anchors.centerIn: parent
                                text: "Enter"
                                color: Theme.tx3
                                font.pixelSize: 10
                                font.family: "Consolas"
                            }
                        }
                    }

                    MouseArea {
                        id: cmdHover
                        anchors.fill: parent
                        hoverEnabled: true
                        cursorShape: Qt.PointingHandCursor
                        onEntered: paletteRoot.selectedIndex = index
                        onClicked: paletteRoot.executeItem(modelData)
                    }
                }
            }
        }
    }
}
