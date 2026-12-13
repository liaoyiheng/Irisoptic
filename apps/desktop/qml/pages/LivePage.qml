pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"

Page {
    id: page
    required property var presenter
    readonly property var shell: Window.window
    readonly property var platforms: [
        {key: "", name: qsTr("全部广场"), mark: "", color: "transparent"},
        {key: "bilibili", name: qsTr("哔哩哔哩"), mark: "B", color: "#FB7299"},
        {key: "huya", name: qsTr("虎牙"), mark: "虎", color: "#F5A623"},
        {key: "douyu", name: qsTr("斗鱼"), mark: "斗", color: "#FF7849"}
    ]
    readonly property color liveInk: Theme.realmFg[2]
    readonly property var activeRoom: presenter.activeRoom
    readonly property bool inRoom: !!activeRoom.key
    readonly property string roomPlatform: activeRoom.key?.platform || ""
    property bool platformWall: false
    property var rooms: []
    property string roomsSignature: ""
    property real breath
    readonly property var categoryRows: categoryTree(presenter.categories)
    readonly property var account: presenter.accounts.find(a => a.platform === "bilibili" && a.authenticated)
    readonly property string activePlatform: presenter.platform || ""
    readonly property bool roomsLoading: presenter.roomsBusy && rooms.length === 0
    readonly property bool categoriesLoading: !!activePlatform && presenter.categories.length === 0 && presenter.busy
    property bool loaded: false
    property bool chatOpen: true
    property string selectedCategory: ""
    property int categoryPage: 1
    property var localMessages: []

    function enter() {
        if (!loaded) { loaded = true; presenter.browse(""); presenter.refreshAccounts() }
        syncShell()
    }
    function back() {
        if (inRoom) { presenter.leave(); return true }
        if (platformWall) { platformWall = false; return true }
        return false
    }
    function syncShell() {
        if (!shell) return
        if (visible && inRoom) {
            shell.setEmbedSlot(liveVideoSlot)
            shell.replaceRouteTitle(activeRoom.anchorName || activeRoom.title || "")
        } else {
            if (shell.activeEmbedSlot === liveVideoSlot) shell.setEmbedSlot(null)
            if (visible) shell.replaceRouteTitle(platformWall ? qsTr("平台分区目录") : "")
        }
    }
    function browse(platform) { selectedCategory = ""; categoryPage = 1; presenter.browse(platform) }
    function openPlatformWall() { platformWall = true; if (!presenter.platform) browse("bilibili") }
    function categoryTree(categories) {
        const rootIds = new Set(categories.filter(i => !i.parentId).map(i => i.id)), children = new Map()
        for (const item of categories) {
            if (!rootIds.has(item.parentId)) continue
            if (!children.has(item.parentId)) children.set(item.parentId, [])
            children.get(item.parentId).push({item, depth: 1})
        }
        const rows = []
        for (const item of categories) {
            if (rootIds.has(item.parentId)) continue
            rows.push({item, depth: 0}, ...(children.get(item.id) || []))
        }
        return rows
    }
    function syncRooms() {
        const src = presenter.rooms
        const list = inRoom ? src.filter(r => r.key?.platform === roomPlatform && r.key?.roomId !== activeRoom.key?.roomId) : src
        const roomFilter = inRoom ? roomPlatform + ":" + (activeRoom.key?.roomId || "") : ""
        const sig = presenter.roomsRevision + "|" + list.length + "|" + roomFilter
        if (sig === roomsSignature) return
        roomsSignature = sig; rooms = list
    }
    function platformInfo(platform) { return platforms.find(item => item.key === platform) || platforms[0] }
    function platformName(platform) { return platformInfo(platform).name }
    function roomDetail(room) { return [room.anchorName, room.categoryName || room.category?.name || platformName(room.key?.platform)].filter(Boolean).join(" · ") }
    function formatViewers(n) {
        if (!Number.isFinite(n)) return qsTr("直播中")
        if (n >= 10000) return (n / 10000).toFixed(1).replace(/\.0$/, "") + qsTr("万")
        return String(Math.round(n))
    }
    function openRoom(room) {
        localMessages = []; shell?.setAmbientImage(room.coverUrl || ""); presenter.enter(room, "")
    }
    function pickCategory(id) { selectedCategory = id; categoryPage = 1; presenter.category(id, 1) }
    function submitChat() {
        const msg = chatInput.text.trim()
        if (!msg) return
        if (!account) { qrDialog.open(); presenter.startQr(); return }
        localMessages = localMessages.concat([{sender: account.displayName || qsTr("我"), text: msg}]).slice(-40)
        chatInput.clear(); shell?.showToast(qsTr("已本地回显；平台弹幕发送将在后续版本开放"), "info")
    }

    onVisibleChanged: syncShell()
    onInRoomChanged: syncShell()
    onPlatformWallChanged: syncShell()
    onActiveRoomChanged: syncShell()
    Component.onCompleted: { syncRooms(); syncShell() }
    Component.onDestruction: if (shell && shell.activeEmbedSlot === liveVideoSlot) shell.setEmbedSlot(null)
    Connections {
        target: page.presenter
        function onChanged() { page.syncRooms() }
        function onQrLoginSucceeded() {
            if (!qrDialog.visible) return
            qrDialog.close()
            page.shell?.showToast(qsTr("哔哩哔哩账号已登录"), "success")
        }
    }
    SequentialAnimation on breath {
        running: page.visible && !Theme.reducedMotion && page.rooms.length > 0; loops: Animation.Infinite
        NumberAnimation { from: 1; to: 0.42; duration: 950; easing.type: Easing.InOutSine }
        NumberAnimation { from: 0.42; to: 1; duration: 950; easing.type: Easing.InOutSine }
    }

    background: Item {}
    component PlatformBadge: Rectangle {
        property string mark: ""; property color badgeColor: Theme.accentSolid
        Layout.preferredWidth: 18; Layout.preferredHeight: 18; implicitWidth: 18; implicitHeight: 18; radius: 5; color: badgeColor
        Label { anchors.centerIn: parent; text: parent.mark; color: "#FFFFFF"; font.pixelSize: 10; font.weight: Font.ExtraBold }
    }
    component RoomSkeletons: SkeletonGrid {
        visible: page.roomsLoading
        count: 6; columns: Math.min(count, Math.max(1, Math.floor(width / 220))); aspectRatio: 16 / 9
    }
    component EmptyRooms: Label {
        visible: !page.presenter.roomsBusy && page.rooms.length === 0
        Layout.fillWidth: true; topPadding: 32; horizontalAlignment: Text.AlignHCenter; color: Theme.textMuted; font.pixelSize: 14
        text: qsTr("当前筛选暂无直播间")
    }
    component RoomCard: ItemCard {
        id: roomCard
        wide: true; showHoverBar: false; actions: []; accent: page.liveInk
        detail: page.roomDetail(roomCard.entry)
        badge: page.inRoom ? (roomCard.entry.categoryName || page.platformName(roomCard.entry.key?.platform)) : page.platformName(roomCard.entry.key?.platform)
        onClicked: page.openRoom(roomCard.entry)
        Rectangle {
            anchors.right: parent.right; anchors.top: parent.top; anchors.margins: 10
            visible: roomCard.entry.isLive !== false; height: 22; width: viewerRow.implicitWidth + 14; radius: 999
            color: "#BA080A0F"; border.width: 1; border.color: Theme.white(0.16)
            RowLayout {
                id: viewerRow; anchors.centerIn: parent; spacing: 5
                Rectangle { Layout.preferredWidth: 7; Layout.preferredHeight: 7; radius: 4; color: Theme.realmSolid[2]; opacity: Theme.reducedMotion ? 1 : page.breath }
                Label { text: page.formatViewers(roomCard.entry.viewerCount); color: "#FFFFFF"; font.pixelSize: 11; font.bold: true }
            }
        }
    }

    // 1. 直播广场 (!inRoom && !platformWall)
    RowLayout {
        anchors.fill: parent; spacing: 14; visible: !page.inRoom && !page.platformWall
        LiquidGlassPanel {
            tier: "slab"; radius: 20; Layout.preferredWidth: 214; Layout.fillHeight: true
            ColumnLayout {
                anchors.fill: parent; anchors.margins: 12; spacing: 6
                Label { text: qsTr("直播平台"); font.pixelSize: 12; font.weight: Font.Bold; color: Theme.textMuted; leftPadding: 4; topPadding: 2 }
                Repeater {
                    model: page.platforms
                    delegate: LiquidGlassButton {
                        id: platBtn; required property var modelData
                        Layout.fillWidth: true; variant: "ghost"; compact: true; alignLeft: true
                        selected: modelData.key === page.activePlatform; accessibleName: modelData.name
                        onClicked: page.browse(modelData.key)
                        contentItem: RowLayout {
                            spacing: 8
                            IrisIcon { visible: !platBtn.modelData.mark; name: "grid"; size: 15; color: platBtn.selected ? page.liveInk : Theme.textSecondary }
                            PlatformBadge { visible: !!platBtn.modelData.mark; mark: platBtn.modelData.mark; badgeColor: platBtn.modelData.color }
                            Label { Layout.fillWidth: true; text: platBtn.modelData.name; font.pixelSize: 13; font.weight: platBtn.selected ? Font.DemiBold : Font.Medium; color: platBtn.selected ? page.liveInk : Theme.textPrimary; elide: Text.ElideRight }
                        }
                    }
                }
                Label { text: qsTr("热门分区"); font.pixelSize: 12; font.weight: Font.Bold; color: Theme.textMuted; leftPadding: 4; topPadding: 8 }
                SkeletonGrid { visible: page.categoriesLoading; count: 4; blockHeight: 22 }
                Item { Layout.fillHeight: true; visible: page.categoriesLoading }
                ListView {
                    id: tree; Layout.fillWidth: true; Layout.fillHeight: true; visible: !page.categoriesLoading; clip: true; reuseItems: true; spacing: 3
                    model: page.categoryRows; ScrollBar.vertical: ScrollBar {}
                    delegate: LiquidGlassButton {
                        required property var modelData
                        x: modelData.depth * 12; width: Math.max(0, tree.width - x - 4)
                        text: (modelData.depth > 0 ? "└ " : "") + modelData.item.name
                        variant: "ghost"; compact: true; alignLeft: true
                        selected: modelData.item.id === page.selectedCategory
                        onClicked: page.pickCategory(modelData.item.id)
                    }
                }
                Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.borderSubtle }
                LiquidGlassButton { Layout.fillWidth: true; variant: "accent"; compact: true; iconName: "filter"; text: qsTr("完整分类图标墙"); onClicked: page.openPlatformWall() }
                LiquidGlassButton { Layout.fillWidth: true; compact: true; iconName: "qr"; text: page.account?.displayName || qsTr("哔哩哔哩扫码登录"); onClicked: { qrDialog.open(); page.presenter.startQr() } }
            }
        }
        ColumnLayout {
            Layout.fillWidth: true; Layout.fillHeight: true; spacing: 10
            RowLayout {
                Layout.fillWidth: true; spacing: 8
                Rectangle { Layout.preferredWidth: 8; Layout.preferredHeight: 8; radius: 4; color: Theme.realmSolid[2]; opacity: Theme.reducedMotion ? 1 : page.breath }
                Label {
                    Layout.fillWidth: true; elide: Text.ElideRight; font.pixelSize: 18; font.weight: Font.Bold; color: Theme.textPrimary
                    text: (page.activePlatform ? page.platformName(page.activePlatform) : qsTr("全平台正在热播")) +
                        (page.selectedCategory ? " · " + (page.presenter.categories.find(c => c.id === page.selectedCategory)?.name || page.selectedCategory) : "") + " (" + page.rooms.length + ")"
                }
                LiquidGlassButton { visible: !!page.selectedCategory; compact: true; text: qsTr("清除分区"); onClicked: page.browse(page.activePlatform) }
                BusyIndicator { running: page.presenter.roomsBusy || page.presenter.loadingPlatforms.length > 0; visible: running; implicitWidth: 24; implicitHeight: 24 }
                LiquidGlassButton { compact: true; iconName: "refresh"; text: qsTr("刷新"); enabled: !page.presenter.roomsBusy; onClicked: page.selectedCategory ? page.pickCategory(page.selectedCategory) : page.browse(page.activePlatform) }
                LiquidGlassButton { visible: !!page.selectedCategory; compact: true; text: qsTr("下一页"); enabled: !page.presenter.roomsBusy; onClicked: page.presenter.category(page.selectedCategory, ++page.categoryPage) }
            }
            RoomSkeletons {}
            EmptyRooms {}
            Item { Layout.fillHeight: true; visible: page.rooms.length === 0 }
            GridView {
                id: plazaGrid; Layout.fillWidth: true; Layout.fillHeight: true; visible: page.rooms.length > 0; clip: true; reuseItems: true
                cellWidth: width / Math.max(1, Math.floor(width / 220)); cellHeight: Math.round((cellWidth - 12) * 9 / 16) + 56
                model: page.rooms; ScrollBar.vertical: ScrollBar {}
                delegate: RoomCard { required property var modelData; width: plazaGrid.cellWidth - 12; height: plazaGrid.cellHeight - 10; entry: modelData }
            }
        }
    }

    // 2. 完整分类图标墙 (!inRoom && platformWall)
    ColumnLayout {
        anchors.fill: parent; spacing: 12; visible: !page.inRoom && page.platformWall
        RowLayout {
            Layout.fillWidth: true; spacing: 8
            LiquidGlassButton { compact: true; iconName: "back"; text: qsTr("返回广场"); onClicked: page.platformWall = false }
            Repeater {
                model: page.platforms.slice(1)
                delegate: LiquidGlassButton {
                    id: wallPlat; required property var modelData
                    compact: true; selected: modelData.key === page.activePlatform; onClicked: page.browse(modelData.key)
                    contentItem: RowLayout {
                        spacing: 6
                        PlatformBadge { mark: wallPlat.modelData.mark; badgeColor: wallPlat.modelData.color }
                        Label { text: wallPlat.modelData.name; font.pixelSize: 12; font.weight: Font.DemiBold; color: wallPlat.selected ? page.liveInk : Theme.textPrimary }
                    }
                }
            }
            Item { Layout.fillWidth: true }
            BusyIndicator { running: page.presenter.roomsBusy || page.presenter.loadingPlatforms.length > 0; visible: running; implicitWidth: 24; implicitHeight: 24 }
            LiquidGlassButton { compact: true; iconName: "refresh"; text: qsTr("刷新"); enabled: !page.presenter.roomsBusy; onClicked: page.browse(page.activePlatform || "bilibili") }
        }
        SkeletonGrid { visible: page.categoriesLoading; columns: 4; count: 8; blockHeight: 24; blockRadius: 12 }
        Flow {
            Layout.fillWidth: true; visible: page.presenter.categories.length > 0; spacing: 8
            Repeater {
                model: page.presenter.categories.slice(0, 24)
                delegate: LiquidGlassButton { required property var modelData; compact: true; selected: modelData.id === page.selectedCategory; text: modelData.name; onClicked: page.pickCategory(modelData.id) }
            }
        }
        RoomSkeletons {}
        EmptyRooms {}
        Item { Layout.fillHeight: true; visible: page.rooms.length === 0 }
        GridView {
            id: wallGrid; Layout.fillWidth: true; Layout.fillHeight: true; visible: page.rooms.length > 0; clip: true; reuseItems: true
            cellWidth: width / Math.max(1, Math.floor(width / 220)); cellHeight: Math.round((cellWidth - 12) * 9 / 16) + 56
            model: page.rooms; ScrollBar.vertical: ScrollBar {}
            delegate: RoomCard { required property var modelData; width: wallGrid.cellWidth - 12; height: wallGrid.cellHeight - 10; entry: modelData }
        }
    }

    // 3. 独立直播间 (inRoom)
    ScrollView {
        id: roomScroll; anchors.fill: parent; visible: page.inRoom; contentWidth: availableWidth; clip: true
        ColumnLayout {
            width: roomScroll.availableWidth; spacing: 12
            RowLayout {
                Layout.fillWidth: true; spacing: 8
                LiquidGlassButton { compact: true; iconName: "back"; text: qsTr("返回直播广场"); onClicked: page.presenter.leave() }
                PlatformBadge { mark: page.platformInfo(page.roomPlatform).mark; badgeColor: page.platformInfo(page.roomPlatform).color }
                Label { Layout.fillWidth: true; elide: Text.ElideRight; font.pixelSize: 16; font.weight: Font.Bold; color: Theme.textPrimary; text: (page.activeRoom.title || qsTr("直播间")) + (page.activeRoom.anchorName ? " · " + page.activeRoom.anchorName : "") }
                Repeater {
                    model: page.presenter.activeQualities
                    delegate: LiquidGlassButton {
                        required property var modelData
                        compact: true; iconName: modelData.requiresAuth ? "lock" : "layers"; text: modelData.label
                        selected: modelData.id === page.shell?.playback.metadata.lineName
                        onClicked: page.presenter.enter(page.activeRoom, modelData.id)
                    }
                }
                LiquidGlassButton { compact: true; iconName: "refresh"; text: qsTr("刷新"); enabled: !page.presenter.busy; onClicked: page.presenter.enter(page.activeRoom, page.shell?.playback.metadata.lineName || "") }
                LiquidGlassButton { compact: true; iconName: "sidebar"; text: page.chatOpen ? qsTr("收起聊天") : qsTr("展开聊天"); onClicked: page.chatOpen = !page.chatOpen }
                LiquidGlassButton { compact: true; variant: "accent"; iconName: "fullscreen"; text: qsTr("全屏"); onClicked: page.shell?.toggleFullscreen() }
            }
            RowLayout {
                Layout.fillWidth: true; spacing: 14
                Rectangle {
                    id: liveVideoFrame; Layout.fillWidth: true; Layout.preferredHeight: Math.max(240, Math.round(width * 9 / 16))
                    radius: 18; color: "#050507"; clip: true
                    Item { id: liveVideoSlot; anchors.fill: parent; clip: true }
                }
                LiquidGlassPanel {
                    visible: page.inRoom && page.chatOpen; tier: "slab"; radius: 20
                    Layout.preferredWidth: 324; Layout.preferredHeight: liveVideoFrame.height
                    ColumnLayout {
                        anchors.fill: parent; anchors.margins: 12; spacing: 8
                        RowLayout {
                            Layout.fillWidth: true; spacing: 6
                            Rectangle { Layout.preferredWidth: 8; Layout.preferredHeight: 8; radius: 4; color: page.presenter.busy ? Theme.warningFg : Theme.successFg }
                            Label { Layout.fillWidth: true; text: qsTr("实时弹幕互动"); font.pixelSize: 14; font.weight: Font.Bold; color: Theme.textPrimary }
                            Label { text: page.presenter.busy ? qsTr("连接中") : qsTr("已连接"); font.pixelSize: 11; color: page.presenter.busy ? Theme.warningFg : Theme.successFg }
                        }
                        ListView {
                            id: chatList; Layout.fillWidth: true; Layout.fillHeight: true; clip: true; reuseItems: true; spacing: 5
                            model: page.presenter.danmaku.concat(page.localMessages)
                            onCountChanged: Qt.callLater(positionViewAtEnd); ScrollBar.vertical: ScrollBar {}
                            delegate: Label {
                                required property var modelData
                                width: Math.max(0, chatList.width - 8); padding: 8
                                text: modelData.sender ? modelData.sender + "： " + modelData.text : (modelData.text || "")
                                textFormat: Text.PlainText; wrapMode: Text.Wrap; font.pixelSize: 12; color: Theme.textPrimary
                                background: Rectangle { radius: Theme.radiusSm; color: Theme.infoBg }
                            }
                        }
                        RowLayout {
                            Layout.fillWidth: true; spacing: 6
                            LiquidGlassInput {
                                id: chatInput; Layout.fillWidth: true; compact: true; clearable: true
                                placeholderText: page.account ? qsTr("发条弹幕互动…") : qsTr("登录哔哩哔哩后可发弹幕")
                                onAccepted: page.submitChat()
                            }
                            LiquidGlassButton {
                                compact: true; variant: page.account ? "accent" : "secondary"
                                iconName: page.account ? "send" : "qr"; text: page.account ? "" : qsTr("去登录")
                                accessibleName: page.account ? qsTr("发送弹幕") : qsTr("去设置或扫码登录")
                                onClicked: page.account ? page.submitChat() : (qrDialog.open(), page.presenter.startQr())
                            }
                        }
                    }
                }
            }
            Label { text: qsTr("同平台更多直播间"); font.pixelSize: 15; font.weight: Font.Bold; color: Theme.textPrimary; topPadding: 4; visible: page.rooms.length > 0 }
            Flow {
                Layout.fillWidth: true; spacing: 12; visible: page.rooms.length > 0
                Repeater {
                    model: page.rooms.slice(0, 8)
                    delegate: RoomCard {
                        required property var modelData
                        width: Math.max(200, Math.floor((roomScroll.availableWidth - 36) / 4))
                        height: Math.round(width * 9 / 16) + 52; entry: modelData
                    }
                }
            }
        }
    }

    Dialog {
        id: qrDialog; anchors.centerIn: Overlay.overlay; width: 330; modal: true
        title: qsTr("哔哩哔哩扫码登录"); standardButtons: Dialog.Close
        Overlay.modal: Rectangle { color: Qt.rgba(0.02, 0.03, 0.05, 0.68) }
        background: LiquidGlassPanel { tier: "slab"; baseColor: Theme.surface }
        onClosed: page.presenter.cancelQr()
        contentItem: ColumnLayout {
            spacing: 10
            Image {
                Layout.alignment: Qt.AlignHCenter; Layout.preferredWidth: 192; Layout.preferredHeight: 192
                source: qrDialog.visible ? (page.presenter.qr.qrImage || "") : ""
                asynchronous: true; smooth: false; cache: false; sourceSize: Qt.size(192, 192); fillMode: Image.PreserveAspectFit
            }
            Label {
                Layout.fillWidth: true; wrapMode: Text.Wrap
                text: {
                    const state = page.presenter.qr.state || ""
                    if (state === "failed" || state === "expired")
                        return page.presenter.error || qsTr("二维码已失效，请刷新")
                    if (state === "waitingScan" && !!(page.presenter.qr.qrImage || ""))
                        return qsTr("请使用哔哩哔哩 App 扫码")
                    if (state === "pendingConfirm")
                        return qsTr("已扫码，请在手机上确认")
                    if (state === "confirmed" || state === "success" || state === "authenticated")
                        return qsTr("已登录")
                    return page.presenter.error || qsTr("正在获取登录二维码…")
                }
            }
            LiquidGlassButton {
                text: qsTr("刷新二维码"); compact: true
                visible: ["expired", "failed"].includes(page.presenter.qr.state)
                onClicked: page.presenter.startQr()
            }
        }
    }
}
