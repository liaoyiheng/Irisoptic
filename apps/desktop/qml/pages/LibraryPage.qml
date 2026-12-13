pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"

Page {
    id: page
    required property var presenter
    property int section: 0
    property bool deletingHistory: false
    readonly property var shell: Window.window
    readonly property var tabs: [qsTr("作品收藏"), qsTr("片源收藏"), qsTr("观看历史")]
    signal openRecord(var record, int section)

    function enter() { presenter.load(section) }
    function dismissDialog() {
        if (confirm.visible) { confirm.close(); return true }
        return false
    }
    function back() { return dismissDialog() }
    function select(index) {
        section = index === 2 ? 3 : index
        recordsGrid.positionViewAtBeginning()
        recordsList.positionViewAtBeginning()
        enter()
    }
    function remove(record) {
        if (deletingHistory) return
        deletingHistory = section === 3
        presenter.remove(record)
    }
    function duration(ms) {
        const seconds = Math.max(0, Math.floor((ms || 0) / 1000))
        return Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0")
    }
    function actions(record) {
        return [
            {text: section === 3 ? qsTr("继续观看") : qsTr("打开选集"), icon: section === 3 ? "play" : "chevronRight", action: () => openRecord(record, section)},
            {text: section === 3 ? qsTr("删除记录") : qsTr("取消收藏"), icon: "trash", action: () => remove(record)}
        ]
    }
    Connections {
        target: page.presenter
        function onChanged() {
            if (!page.deletingHistory || page.presenter.busy) return
            page.deletingHistory = false
            if (!page.presenter.error && page.shell) page.shell.showToast(qsTr("已删除该条记录"), "info")
        }
    }

    background: null
    ColumnLayout {
        anchors.fill: parent; spacing: 14
        RowLayout {
            Layout.fillWidth: true; spacing: 12
            MacSegment {
                model: page.tabs
                currentIndex: Math.min(page.section, 2)
                onActivated: idx => page.select(idx)
            }
            Item { Layout.fillWidth: true }
            BusyIndicator {
                running: page.presenter.busy; visible: running
                Layout.preferredWidth: 22; Layout.preferredHeight: 22
            }
            LiquidGlassButton {
                visible: page.section === 3 && page.presenter.items.length > 0
                text: qsTr("清空全部历史"); variant: "danger"; compact: true; iconName: "trash"
                onClicked: confirm.open()
            }
        }
        Label {
            Layout.fillWidth: true; visible: text.length > 0
            text: page.presenter.error; color: Theme.errorFg; font.pixelSize: 12; wrapMode: Text.Wrap
        }
        LiquidGlassPanel {
            Layout.fillWidth: true; Layout.preferredHeight: 112; tier: "inset"; radius: 18; shadow: false
            visible: !page.presenter.busy && page.presenter.items.length === 0
            Label {
                anchors.centerIn: parent
                text: qsTr("暂无%1").arg(page.tabs[Math.min(page.section, 2)])
                color: Theme.textMuted; font.pixelSize: 13
            }
        }
        Item { Layout.fillHeight: true; visible: !page.presenter.busy && page.presenter.items.length === 0 }
        GridView {
            id: recordsGrid
            Layout.fillWidth: true; Layout.fillHeight: true
            visible: page.section === 0 && page.presenter.items.length > 0
            clip: true; reuseItems: true; cacheBuffer: 360
            cellWidth: width / Math.max(1, Math.floor(width / 168))
            cellHeight: Math.round(cellWidth * 1.5) + 46
            model: page.section === 0 ? page.presenter.items : []
            ScrollBar.vertical: ScrollBar {}
            delegate: ItemCard {
                id: workCard
                required property var modelData
                width: recordsGrid.cellWidth - 10; height: recordsGrid.cellHeight - 10
                entry: modelData; wide: false; showHoverBar: true; favorited: true
                detail: [subtitle, modelData.year ? String(modelData.year) : ""].filter((v, i, a) => v && a.indexOf(v) === i).join(" · ")
                onClicked: page.openRecord(modelData, 0)
                onSearchClicked: if (page.shell) page.shell.findSources(title, modelData.key?.provider === "bangumi" ? "anime" : "drama")
                onFavoriteClicked: page.remove(modelData)
                onContextRequested: (x, y) => {
                    if (!page.shell) return
                    const pos = workCard.mapToItem(null, x, y)
                    page.shell.showContextMenu(pos.x, pos.y, page.actions(modelData))
                }
            }
            footer: Item {
                width: recordsGrid.width; height: page.presenter.hasMore ? 52 : 0; visible: page.presenter.hasMore
                LiquidGlassButton {
                    anchors.centerIn: parent; text: qsTr("加载更多"); compact: true
                    enabled: !page.presenter.busy; onClicked: page.presenter.more()
                }
            }
        }
        Item {
            Layout.fillWidth: true; Layout.fillHeight: true
            visible: page.section !== 0 && page.presenter.items.length > 0
            LiquidGlassPanel {
                width: parent.width
                height: Math.min(parent.height, recordsList.count * 72 + (page.presenter.hasMore ? 52 : 0))
                tier: "inset"; radius: 18; shadow: false; clip: true
                ListView {
                    id: recordsList
                    anchors.fill: parent; clip: true; reuseItems: true; cacheBuffer: 360
                    model: page.section === 0 ? [] : page.presenter.items
                    ScrollBar.vertical: ScrollBar {}
                    delegate: Item {
                        id: rowItem
                        required property var modelData
                        required property int index
                        readonly property bool isHistory: page.section === 3
                        readonly property string titleText: modelData.title || modelData.name || qsTr("未命名")
                        readonly property string siteName: modelData.siteName || modelData.site_name || ""
                        readonly property string epLabel: modelData.episodeName || modelData.episode_name || ""
                        readonly property real posMs: modelData.positionMs || modelData.position_ms || 0
                        readonly property real durMs: modelData.durationMs || modelData.duration_ms || 0
                        readonly property string thumbSrc: isHistory
                            ? (page.presenter.thumbnail(modelData) || modelData.posterUrl || modelData.poster_url || "")
                            : (modelData.posterUrl || modelData.poster_url || modelData.coverUrl || modelData.cover_url || "")
                        width: recordsList.width; height: 72
                        Rectangle {
                            anchors.fill: parent
                            color: rowHover.hovered ? Theme.cardHoverBg : "transparent"
                            Behavior on color { ColorAnimation { duration: Theme.durFast } }
                        }
                        HoverHandler { id: rowHover }
                        TapHandler {
                            acceptedButtons: Qt.RightButton
                            onTapped: (point, button) => {
                                if (!page.shell) return
                                const pos = rowItem.mapToItem(null, point.position.x, point.position.y)
                                page.shell.showContextMenu(pos.x, pos.y, page.actions(rowItem.modelData))
                            }
                        }
                        MouseArea {
                            anchors.fill: parent; z: 0
                            acceptedButtons: Qt.LeftButton; cursorShape: Qt.PointingHandCursor
                            onClicked: page.openRecord(rowItem.modelData, page.section)
                        }
                        RowLayout {
                            anchors.fill: parent; anchors.leftMargin: 16; anchors.rightMargin: 16; spacing: 12; z: 1
                            Rectangle {
                                Layout.preferredWidth: rowItem.isHistory ? 96 : 48
                                Layout.preferredHeight: rowItem.isHistory ? 54 : 66
                                Layout.alignment: Qt.AlignVCenter; radius: 8; clip: true
                                color: Theme.dark ? "#16171F" : "#DFDDD7"; border.width: 1; border.color: Theme.borderSubtle
                                Image {
                                    id: rowThumb; anchors.fill: parent; source: rowItem.thumbSrc
                                    fillMode: Image.PreserveAspectCrop; asynchronous: true; cache: true
                                    sourceSize: rowItem.isHistory ? Qt.size(192, 108) : Qt.size(96, 132)
                                }
                                IrisIcon {
                                    anchors.centerIn: parent; visible: rowThumb.status !== Image.Ready
                                    name: rowItem.isHistory ? "film" : "drama"; size: rowItem.isHistory ? 20 : 16; color: Theme.textMuted
                                }
                                Rectangle {
                                    visible: rowItem.isHistory && rowItem.durMs > 0
                                    anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
                                    height: 3; color: Theme.white(0.28)
                                    Rectangle {
                                        width: parent.width * Math.min(1, Math.max(0, rowItem.posMs / rowItem.durMs))
                                        height: parent.height; color: Theme.accentSolid
                                    }
                                }
                            }
                            ColumnLayout {
                                Layout.fillWidth: true; Layout.alignment: Qt.AlignVCenter; spacing: 4
                                Label {
                                    Layout.fillWidth: true; text: rowItem.titleText; color: Theme.textPrimary
                                    font.pixelSize: 14; font.weight: Font.DemiBold; elide: Text.ElideRight
                                }
                                RowLayout {
                                    Layout.fillWidth: true; spacing: 6
                                    Rectangle {
                                        visible: rowItem.siteName.length > 0; radius: 6; color: Theme.infoBg
                                        implicitWidth: siteText.implicitWidth + 12; implicitHeight: 20
                                        Label { id: siteText; anchors.centerIn: parent; text: rowItem.siteName; font.pixelSize: 11; color: Theme.textSecondary }
                                    }
                                    Label {
                                        Layout.fillWidth: true; elide: Text.ElideRight; font.pixelSize: 12; color: Theme.textMuted
                                        text: rowItem.isHistory
                                            ? ([rowItem.epLabel, rowItem.durMs > 0 ? page.duration(rowItem.posMs) + " / " + page.duration(rowItem.durMs) : ""].filter(Boolean).join(" · ") || qsTr("观看历史"))
                                            : (rowItem.epLabel || (rowItem.modelData.year ? String(rowItem.modelData.year) : qsTr("站点独立片源收藏")))
                                    }
                                }
                            }
                            LiquidGlassButton {
                                z: 2; text: rowItem.isHistory ? qsTr("继续观看") : qsTr("打开选集")
                                variant: "accent"; compact: true
                                onClicked: page.openRecord(rowItem.modelData, page.section)
                            }
                            LiquidGlassButton {
                                z: 2; variant: "orb"; compact: true; iconName: "trash"
                                accessibleName: rowItem.isHistory ? qsTr("删除记录") : qsTr("取消收藏")
                                onClicked: page.remove(rowItem.modelData)
                            }
                        }
                        Rectangle {
                            anchors.bottom: parent.bottom; anchors.left: parent.left; anchors.right: parent.right
                            anchors.leftMargin: rowItem.isHistory ? 124 : 76; anchors.rightMargin: 16
                            height: 1; color: Theme.borderSubtle; visible: rowItem.index < recordsList.count - 1
                        }
                    }
                    footer: Item {
                        width: recordsList.width; height: page.presenter.hasMore ? 52 : 0; visible: page.presenter.hasMore
                        LiquidGlassButton {
                            anchors.centerIn: parent; text: qsTr("加载更多"); compact: true
                            enabled: !page.presenter.busy; onClicked: page.presenter.more()
                        }
                    }
                }
            }
        }
    }
    Dialog {
        id: confirm
        width: 390; modal: true; anchors.centerIn: Overlay.overlay
        title: qsTr("清空观看历史？")
        background: LiquidGlassPanel { tier: "slab"; radius: 22 }
        contentItem: ColumnLayout {
            spacing: 14
            Label {
                Layout.fillWidth: true; text: qsTr("此操作会清除所有观看进度，收藏内容不会受影响。")
                color: Theme.textSecondary; font.pixelSize: 13; wrapMode: Text.Wrap
            }
            RowLayout {
                Layout.alignment: Qt.AlignRight; spacing: 8
                LiquidGlassButton { text: qsTr("取消"); compact: true; onClicked: confirm.close() }
                LiquidGlassButton {
                    text: qsTr("清空全部历史"); variant: "danger"; compact: true
                    onClicked: { confirm.close(); page.presenter.clearHistory() }
                }
            }
        }
    }
}
