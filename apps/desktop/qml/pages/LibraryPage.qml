import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: libraryPage

    signal openDetail(var item)
    signal playLocalFile(string title, string fileUrl)
    signal openAccountsRequested()
    signal ambientHoverChanged(string imageUrl)
    signal contextMenuRequested(var item, real gx, real gy)

    property string activeTab: "favorites" // favorites, local, cloud
    property var favoritesList: []
    property var localRecentFiles: []

    readonly property var tonePalette: ["#141418", "#16171C", "#181517", "#141819", "#17161B"]

    function extractTitle(urlStr) {
        var cleaned = String(urlStr || "").replace(/\\/g, "/")
        var parts = cleaned.split("/")
        return parts.length > 0 ? parts[parts.length - 1] : cleaned
    }

    function refreshFavorites() {
        var raw = CoreBridge.listFavorites(100) || []
        var mapped = []
        for (var i = 0; i < raw.length; ++i) {
            var f = raw[i]
            var mk = f.media_key || {}
            var rem = f.remarks ? String(f.remarks) : "已收藏"
            mapped.push({
                id: String(mk.item_id || ""),
                itemId: String(mk.item_id || ""),
                siteKey: String(mk.site_key || ""),
                configId: String(mk.config_id || "desktop-active-config"),
                title: String(f.title || "未命名影片"),
                subtitle: String(mk.site_key || "本地") + " · " + rem,
                badge: rem,
                posterUrl: f.poster_url ? String(f.poster_url) : "",
                posterTone: tonePalette[i % tonePalette.length],
                url: ""
            })
        }
        favoritesList = mapped
    }

    Component.onCompleted: refreshFavorites()
    onVisibleChanged: {
        if (visible) refreshFavorites()
        else ambientHoverChanged("")
    }

    FileDialog {
        id: localFileDialog
        title: "选择本地视频文件直接播放"
        nameFilters: [
            "视频文件 (*.mp4 *.mkv *.mov *.avi *.webm *.ts *.flv *.m3u8)",
            "所有文件 (*)"
        ]
        onAccepted: {
            var fileUrl = selectedFile.toString()
            var title = libraryPage.extractTitle(fileUrl)
            var next = [{ name: title, codec: "本地直连 · libmpv", path: fileUrl }]
            for (var i = 0; i < libraryPage.localRecentFiles.length && next.length < 20; ++i) {
                if (libraryPage.localRecentFiles[i].path !== fileUrl) next.push(libraryPage.localRecentFiles[i])
            }
            libraryPage.localRecentFiles = next
            libraryPage.activeTab = "local"
            libraryPage.playLocalFile(title, fileUrl)
        }
    }

    Flickable {
        id: libScroll
        anchors.fill: parent
        contentWidth: width
        contentHeight: libCol.implicitHeight + 56
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

        ColumnLayout {
            id: libCol
            anchors { left: parent.left; right: parent.right; top: parent.top; topMargin: 64; leftMargin: 32; rightMargin: 32 }
            spacing: 22

            // Cinema Atelier Header
            RowLayout {
                Layout.fillWidth: true
                spacing: 14

                ColumnLayout {
                    Layout.fillWidth: true; spacing: 4
                    Text { text: "我的片单"; color: Theme.tx; font.pixelSize: 30; font.weight: Font.DemiBold }
                    Text { text: "本地 SQLite 收藏片单 · 本地视频直连 · 网盘与 AList"; color: Theme.tx2; font.pixelSize: 13 }
                }

                RowLayout {
                    spacing: 6
                    Repeater {
                        model: [
                            { k: "favorites", l: "收藏片单 (" + libraryPage.favoritesList.length + ")" },
                            { k: "local", l: "本地媒体" },
                            { k: "cloud", l: "网盘挂载" }
                        ]
                        delegate: Button {
                            required property var modelData
                            readonly property bool active: libraryPage.activeTab === modelData.k
                            text: modelData.l
                            onClicked: libraryPage.activeTab = modelData.k
                            contentItem: Text {
                                text: parent.text; color: active ? Theme.priTx : Theme.tx2
                                font.pixelSize: 12; font.weight: active ? Font.DemiBold : Font.Medium
                                horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                            }
                            background: Rectangle {
                                implicitHeight: 34; implicitWidth: parent.contentItem.implicitWidth + 22; radius: 10
                                color: active ? Theme.priBg : (parent.hovered ? Theme.bgElev2 : Theme.bgElev)
                                border.width: active ? 0 : 1; border.color: Theme.line
                            }
                        }
                    }
                }
            }

            // Tab 1: Favorites 5-column 2:3 Poster Grid (pure real SQLite)
            ColumnLayout {
                visible: libraryPage.activeTab === "favorites"
                Layout.fillWidth: true
                spacing: 16

                Rectangle {
                    visible: libraryPage.favoritesList.length === 0
                    Layout.fillWidth: true; implicitHeight: 200; radius: 16; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                    ColumnLayout {
                        anchors.centerIn: parent; spacing: 10
                        IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "heart"; size: 28; color: Theme.tx3 }
                        Text { Layout.alignment: Qt.AlignHCenter; text: "我的片单为空，在任意影片档案中点击「+」即可收藏"; color: Theme.tx2; font.pixelSize: 13 }
                    }
                }

                GridLayout {
                    visible: libraryPage.favoritesList.length > 0
                    Layout.fillWidth: true
                    columns: 5
                    columnSpacing: 18
                    rowSpacing: 22

                    Repeater {
                        model: libraryPage.favoritesList
                        delegate: Item {
                            required property var modelData
                            Layout.fillWidth: true; implicitHeight: fArt.height + 46
                            HoverHandler {
                                id: fHover
                                onHoveredChanged: {
                                    if (hovered && modelData.posterUrl && modelData.posterUrl.length > 0) {
                                        libraryPage.ambientHoverChanged(modelData.posterUrl)
                                    } else if (!hovered) {
                                        libraryPage.ambientHoverChanged("")
                                    }
                                }
                            }
                            transform: Translate {
                                y: fHover.hovered ? -4 : 0
                                Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                            }

                            Rectangle {
                                id: fArt
                                width: parent.width; height: Math.round(width * 1.5); radius: 12
                                color: modelData.posterTone; border.width: 1; border.color: fHover.hovered ? Theme.line2 : Theme.line; clip: true

                                Image {
                                    anchors.fill: parent
                                    visible: modelData.posterUrl.length > 0
                                    source: CoreBridge.posterImageUrl(modelData.posterUrl)
                                    fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true; smooth: true; mipmap: true
                                    scale: fHover.hovered ? 1.04 : 1.0
                                    Behavior on scale { NumberAnimation { duration: Theme.durSlowMs; easing.type: Easing.OutCubic } }
                                }
                                Text {
                                    visible: modelData.posterUrl.length === 0
                                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 12 }
                                    text: modelData.title; color: Theme.tx; opacity: 0.18; font.pixelSize: 18; font.weight: Font.DemiBold; wrapMode: Text.WordWrap; maximumLineCount: 2
                                }
                                MouseArea {
                                    anchors.fill: parent
                                    cursorShape: Qt.PointingHandCursor
                                    acceptedButtons: Qt.LeftButton | Qt.RightButton
                                    onClicked: function(mouse) {
                                        if (mouse.button === Qt.RightButton) {
                                            var pt = mapToItem(null, mouse.x, mouse.y)
                                            libraryPage.contextMenuRequested(modelData, pt.x, pt.y)
                                        } else {
                                            libraryPage.openDetail(modelData)
                                        }
                                    }
                                }

                                RowLayout {
                                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 8 }
                                    spacing: 6
                                    opacity: fHover.hovered ? 1.0 : 0.0
                                    visible: opacity > 0.01
                                    Behavior on opacity { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                                    transform: Translate {
                                        y: fHover.hovered ? 0 : 6
                                        Behavior on y { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }
                                    }

                                    Button {
                                        Layout.fillWidth: true
                                        onClicked: libraryPage.openDetail(modelData)
                                        scale: down ? 0.965 : 1.0
                                        Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                                        contentItem: Text { text: "打开档案"; color: Theme.priTx; font.pixelSize: 11; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                                        background: Rectangle { implicitHeight: 30; radius: 8; color: Theme.priBg }
                                    }
                                    Button {
                                        scale: down ? 0.965 : 1.0
                                        Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                                        onClicked: {
                                            CoreBridge.toggleFavorite({
                                                configId: modelData.configId,
                                                siteKey: modelData.siteKey,
                                                itemId: modelData.itemId,
                                                title: modelData.title
                                            })
                                            libraryPage.refreshFavorites()
                                        }
                                        contentItem: IrisIcon { anchors.centerIn: parent; name: "trash"; size: 12; color: Theme.err }
                                        background: Rectangle { implicitWidth: 30; implicitHeight: 30; radius: 8; color: Theme.bgOverlay; border.color: Theme.line2 }
                                    }
                                }
                            }

                            Column {
                                anchors { top: fArt.bottom; topMargin: 8 }
                                width: parent.width; spacing: 2
                                Text { width: parent.width; text: modelData.title; color: Theme.tx; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight }
                                Text { width: parent.width; text: modelData.subtitle; color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
                            }
                        }
                    }
                }
            }

            // Tab 2: Local Media
            ColumnLayout {
                visible: libraryPage.activeTab === "local"
                Layout.fillWidth: true
                spacing: 14

                Rectangle {
                    Layout.fillWidth: true; implicitHeight: 84; radius: 16; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                    RowLayout {
                        anchors { fill: parent; leftMargin: 20; rightMargin: 20 }
                        spacing: 14
                        IrisIcon { name: "film"; size: 22; color: Theme.accent }
                        ColumnLayout {
                            Layout.fillWidth: true; spacing: 3
                            Text { text: "直连 libmpv 播放本地视频"; color: Theme.tx; font.pixelSize: 15; font.weight: Font.DemiBold }
                            Text { text: "支持 MKV / MP4 / MOV / TS / M3U8 · 自动加载同目录字幕与 HDR10 直通"; color: Theme.tx2; font.pixelSize: 12 }
                        }
                        Button {
                            text: "选择本地视频"
                            onClicked: localFileDialog.open()
                            contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                            background: Rectangle { implicitWidth: 112; implicitHeight: 36; radius: 10; color: Theme.priBg }
                        }
                    }
                }

                Repeater {
                    model: libraryPage.localRecentFiles
                    delegate: Rectangle {
                        required property var modelData
                        Layout.fillWidth: true; height: 58; radius: 12; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                        RowLayout {
                            anchors { fill: parent; leftMargin: 16; rightMargin: 16 }
                            spacing: 12
                            IrisIcon { name: "film"; size: 16; color: Theme.tx2 }
                            ColumnLayout {
                                Layout.fillWidth: true; spacing: 2
                                Text { Layout.fillWidth: true; text: modelData.name; color: Theme.tx; font.pixelSize: 13; font.weight: Font.Medium; elide: Text.ElideRight }
                                Text { Layout.fillWidth: true; text: modelData.codec; color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideRight }
                            }
                            Button {
                                text: "放映"
                                onClicked: libraryPage.playLocalFile(modelData.name, modelData.path)
                                contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                                background: Rectangle { implicitWidth: 64; implicitHeight: 30; radius: 8; color: Theme.priBg }
                            }
                        }
                    }
                }
            }

            // Tab 3: Cloud & AList
            Rectangle {
                visible: libraryPage.activeTab === "cloud"
                Layout.fillWidth: true; implicitHeight: 200; radius: 16; color: Theme.bgElev; border.width: 1; border.color: Theme.line
                ColumnLayout {
                    anchors.centerIn: parent; width: Math.min(440, parent.width - 40); spacing: 10
                    IrisIcon { Layout.alignment: Qt.AlignHCenter; name: "cloud"; size: 28; color: Theme.tx3 }
                    Text { Layout.alignment: Qt.AlignHCenter; text: "尚未挂载网盘或 AList 目录"; color: Theme.tx; font.pixelSize: 15; font.weight: Font.DemiBold }
                    Text {
                        Layout.fillWidth: true; horizontalAlignment: Text.AlignHCenter; wrapMode: Text.WordWrap
                        text: "请在「系统设置 → 账号与授权」中绑定网盘会话或配置 WebDAV / AList，凭据仅保存于本机 Windows 凭据管理器。"
                        color: Theme.tx2; font.pixelSize: 12; lineHeight: 1.5
                    }
                    Button {
                        Layout.alignment: Qt.AlignHCenter; text: "前往账号与授权"
                        onClicked: libraryPage.openAccountsRequested()
                        contentItem: Text { text: parent.text; color: Theme.priTx; font.pixelSize: 12; font.weight: Font.DemiBold; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter }
                        background: Rectangle { implicitWidth: 124; implicitHeight: 34; radius: 10; color: Theme.priBg }
                    }
                }
            }
        }
    }
}
