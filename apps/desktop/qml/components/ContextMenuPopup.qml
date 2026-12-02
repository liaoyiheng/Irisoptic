pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Popup {
    id: ctxPopup

    property Item backdropSource: null
    property var targetItem: null
    property bool isFavorited: false
    property Item activeNavRow: null

    signal playRequested(var item)
    signal openDetailRequested(var item)
    signal toggleFavoriteRequested(var item)
    signal searchAllRequested(var item)
    signal castRequested(var item)

    readonly property bool isDoubanItem: targetItem ? Boolean(targetItem.isDouban) : false
    readonly property bool canFavorite: targetItem
        ? (String(targetItem.itemId || "").length > 0 && String(targetItem.siteKey || "").length > 0 && !isDoubanItem)
        : false
    readonly property bool hasHeaderTitle: targetItem !== null && String(targetItem.title || "").length > 0
    readonly property var menuRows: [playRow, detailRow, castRow, favRow, searchAllRow]

    modal: true
    dim: false
    focus: true
    padding: 0
    implicitWidth: 218
    implicitHeight: popover.implicitHeight
    closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside

    Overlay.modal: Item {
        MouseArea {
            anchors.fill: parent
            acceptedButtons: Qt.NoButton
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    onAboutToShow: {
        activeNavRow = null
        popover.shown = true
    }
    onOpened: menuCol.forceActiveFocus()
    onAboutToHide: {
        activeNavRow = null
        popover.shown = false
    }

    exit: Transition {
        PauseAnimation { duration: Motion.reduced ? 0 : Theme.durPopoverMs }
    }

    function openAt(item, gx, gy, favorited) {
        if (!item) return
        targetItem = item
        isFavorited = Boolean(favorited)
        var maxX = parent ? Math.max(10, parent.width - implicitWidth - 10) : gx
        var estH = Math.max(48, menuCol.implicitHeight + 12)
        var maxY = parent ? Math.max(10, parent.height - estH - 10) : gy
        x = Math.max(10, Math.min(maxX, gx))
        y = Math.max(10, Math.min(maxY, gy))
        open()
    }

    function enabledMenuRows() {
        var out = []
        for (var i = 0; i < menuRows.length; ++i) {
            var r = menuRows[i]
            if (r && r.enabledItem) out.push(r)
        }
        return out
    }

    function moveNav(delta) {
        var rows = enabledMenuRows()
        if (rows.length === 0) return
        var idx = rows.indexOf(activeNavRow)
        if (idx < 0) {
            activeNavRow = delta >= 0 ? rows[0] : rows[rows.length - 1]
        } else {
            activeNavRow = rows[(idx + delta + rows.length) % rows.length]
        }
    }

    component MenuRow: Item {
        id: rowItem
        property string iconName: "play"
        property string label: ""
        property bool enabledItem: true
        property bool highlight: false
        readonly property bool isActive: enabledItem && (rowHover.hovered || ctxPopup.activeNavRow === rowItem)
        signal triggered()

        Layout.fillWidth: true
        Layout.preferredHeight: 34
        implicitHeight: 34
        opacity: enabledItem ? 1.0 : 0.42

        PressScale {
            target: rowItem
            enabled: rowItem.enabledItem
            pressed: rowMouse.pressed
            hoverScale: 1.01
            pressScale: 0.965
        }

        Rectangle {
            anchors.fill: parent
            radius: 11
            color: rowItem.isActive ? Theme.fill : "transparent"

            Behavior on color {
                ColorAnimation {
                    duration: Motion.reduced ? 0 : Theme.durPressMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }

        HoverHandler {
            id: rowHover
            enabled: rowItem.enabledItem
            onHoveredChanged: {
                if (hovered) ctxPopup.activeNavRow = rowItem
                else if (ctxPopup.activeNavRow === rowItem) ctxPopup.activeNavRow = null
            }
        }

        RowLayout {
            anchors { fill: parent; leftMargin: 10; rightMargin: 10 }
            spacing: 10

            IrisIcon {
                name: rowItem.iconName
                size: 14
                color: rowItem.highlight ? Theme.accent : (rowItem.isActive ? Theme.tx : Theme.tx2)
            }

            Text {
                Layout.fillWidth: true
                text: rowItem.label
                color: rowItem.highlight ? Theme.accent : Theme.tx
                font.pixelSize: Theme.fontCaption
                font.weight: rowItem.highlight ? Font.DemiBold : Font.Medium
                elide: Text.ElideRight
            }
        }

        MouseArea {
            id: rowMouse
            anchors.fill: parent
            enabled: rowItem.enabledItem
            cursorShape: rowItem.enabledItem ? Qt.PointingHandCursor : Qt.ArrowCursor
            onClicked: {
                ctxPopup.close()
                rowItem.triggered()
            }
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    background: Item {}

    contentItem: PopoverTransition {
        id: popover
        durationMs: Theme.durPopoverMs
        implicitWidth: 218
        implicitHeight: menuCol.implicitHeight + 12

        GlassSurface {
            anchors.fill: parent
            variant: "strong"
            radius: 18
            backdropSource: ctxPopup.backdropSource

            MouseArea {
                anchors.fill: parent
                acceptedButtons: Qt.NoButton
                onWheel: function(wheel) { wheel.accepted = true }
            }
        }

        ColumnLayout {
            id: menuCol
            focus: true
            anchors {
                left: parent.left
                right: parent.right
                top: parent.top
                margins: 6
            }
            spacing: 2

            Keys.onDownPressed: function(event) {
                ctxPopup.moveNav(1)
                event.accepted = true
            }
            Keys.onUpPressed: function(event) {
                ctxPopup.moveNav(-1)
                event.accepted = true
            }
            Keys.onReturnPressed: function(event) {
                if (ctxPopup.activeNavRow && ctxPopup.activeNavRow.enabledItem) {
                    var target = ctxPopup.activeNavRow
                    ctxPopup.close()
                    target.triggered()
                }
                event.accepted = true
            }
            Keys.onEnterPressed: function(event) {
                if (ctxPopup.activeNavRow && ctxPopup.activeNavRow.enabledItem) {
                    var target = ctxPopup.activeNavRow
                    ctxPopup.close()
                    target.triggered()
                }
                event.accepted = true
            }
            Keys.onEscapePressed: function(event) {
                ctxPopup.close()
                event.accepted = true
            }

            Item {
                visible: ctxPopup.hasHeaderTitle
                Layout.fillWidth: true
                Layout.preferredHeight: 26

                Text {
                    anchors {
                        left: parent.left
                        right: parent.right
                        verticalCenter: parent.verticalCenter
                        leftMargin: 10
                        rightMargin: 10
                    }
                    text: ctxPopup.targetItem ? String(ctxPopup.targetItem.title || "") : ""
                    color: Theme.tx3
                    font.pixelSize: 11
                    font.weight: Font.Medium
                    elide: Text.ElideRight
                }
            }

            Rectangle {
                visible: ctxPopup.hasHeaderTitle
                Layout.fillWidth: true
                Layout.leftMargin: 6
                Layout.rightMargin: 6
                Layout.bottomMargin: 2
                Layout.preferredHeight: 1
                color: Theme.line
            }

            MenuRow {
                id: playRow
                iconName: ctxPopup.isDoubanItem ? "search" : "play"
                label: ctxPopup.isDoubanItem ? "立即检索" : "立即放映"
                highlight: true
                onTriggered: ctxPopup.playRequested(ctxPopup.targetItem)
            }

            MenuRow {
                id: detailRow
                iconName: "info"
                label: "打开影片档案"
                onTriggered: ctxPopup.openDetailRequested(ctxPopup.targetItem)
            }

            MenuRow {
                id: castRow
                iconName: "cast"
                label: "推送至客厅 TV"
                onTriggered: ctxPopup.castRequested(ctxPopup.targetItem)
            }

            Rectangle {
                Layout.fillWidth: true
                Layout.leftMargin: 6
                Layout.rightMargin: 6
                Layout.topMargin: 2
                Layout.bottomMargin: 2
                Layout.preferredHeight: 1
                color: Theme.line
            }

            MenuRow {
                id: favRow
                iconName: ctxPopup.isFavorited ? "trash" : "heart"
                label: ctxPopup.isFavorited ? "移出片单" : "加入片单"
                enabledItem: ctxPopup.canFavorite
                onTriggered: ctxPopup.toggleFavoriteRequested(ctxPopup.targetItem)
            }

            MenuRow {
                id: searchAllRow
                iconName: "globe"
                label: "全站聚合检索"
                onTriggered: ctxPopup.searchAllRequested(ctxPopup.targetItem)
            }
        }
    }
}
