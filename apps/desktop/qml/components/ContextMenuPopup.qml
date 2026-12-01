import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Popup {
    id: ctxPopup

    property var targetItem: null
    property bool isFavorited: false

    signal playRequested(var item)
    signal openDetailRequested(var item)
    signal toggleFavoriteRequested(var item)
    signal searchAllRequested(var item)

    readonly property bool isDoubanItem: targetItem ? Boolean(targetItem.isDouban) : false
    readonly property bool canFavorite: targetItem
        ? (String(targetItem.itemId || "").length > 0 && String(targetItem.siteKey || "").length > 0 && !isDoubanItem)
        : false

    modal: true
    dim: false
    padding: 6
    implicitWidth: 212
    closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside

    Overlay.modal: Item {
        MouseArea {
            anchors.fill: parent
            acceptedButtons: Qt.NoButton
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    enter: Transition {
        ParallelAnimation {
            NumberAnimation { property: "opacity"; from: 0.0; to: 1.0; duration: Theme.durFastMs; easing.type: Easing.OutCubic }
            NumberAnimation { property: "scale"; from: 0.94; to: 1.0; duration: Theme.durFastMs; easing.type: Easing.OutCubic }
        }
    }

    exit: Transition {
        ParallelAnimation {
            NumberAnimation { property: "opacity"; from: 1.0; to: 0.0; duration: 110; easing.type: Easing.OutCubic }
            NumberAnimation { property: "scale"; from: 1.0; to: 0.96; duration: 110; easing.type: Easing.OutCubic }
        }
    }

    function openAt(item, gx, gy, favorited) {
        if (!item) return
        targetItem = item
        isFavorited = Boolean(favorited)
        var maxX = parent ? Math.max(10, parent.width - implicitWidth - 10) : gx
        var estH = Math.max(188, menuCol.implicitHeight + 12)
        var maxY = parent ? Math.max(10, parent.height - estH - 10) : gy
        x = Math.max(10, Math.min(maxX, gx))
        y = Math.max(10, Math.min(maxY, gy))
        open()
    }

    component MenuRow: Rectangle {
        id: rowItem
        property string iconName: "play"
        property string label: ""
        property bool enabledItem: true
        property bool highlight: false
        signal triggered()

        Layout.fillWidth: true
        height: 34
        radius: 8
        color: !enabledItem ? "transparent" : (rowMouse.containsMouse ? Theme.fill2 : "transparent")
        opacity: enabledItem ? 1.0 : 0.42
        scale: (enabledItem && rowMouse.pressed) ? 0.965 : 1.0
        Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }

        RowLayout {
            anchors { fill: parent; leftMargin: 10; rightMargin: 10 }
            spacing: 9

            IrisIcon {
                name: rowItem.iconName
                size: 14
                color: rowItem.highlight ? Theme.accent : (rowMouse.containsMouse ? Theme.tx : Theme.tx2)
            }

            Text {
                Layout.fillWidth: true
                text: rowItem.label
                color: rowItem.highlight ? Theme.accent : Theme.tx
                font.pixelSize: 12
                font.weight: rowItem.highlight ? Font.DemiBold : Font.Medium
                elide: Text.ElideRight
            }
        }

        MouseArea {
            id: rowMouse
            anchors.fill: parent
            enabled: rowItem.enabledItem
            hoverEnabled: true
            cursorShape: rowItem.enabledItem ? Qt.PointingHandCursor : Qt.ArrowCursor
            onClicked: {
                ctxPopup.close()
                rowItem.triggered()
            }
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    background: Rectangle {
        radius: 12
        color: Theme.bgElev
        border.width: 1
        border.color: Theme.line2

        MouseArea {
            anchors.fill: parent
            acceptedButtons: Qt.NoButton
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    contentItem: ColumnLayout {
        id: menuCol
        spacing: 2

        // Compact header showing target film title
        Item {
            visible: ctxPopup.targetItem !== null && String(ctxPopup.targetItem.title || "").length > 0
            Layout.fillWidth: true
            height: 26

            Text {
                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 10; rightMargin: 10 }
                text: ctxPopup.targetItem ? String(ctxPopup.targetItem.title || "") : ""
                color: Theme.tx3
                font.pixelSize: 11
                font.weight: Font.Medium
                elide: Text.ElideRight
            }
        }

        Rectangle {
            visible: ctxPopup.targetItem !== null && String(ctxPopup.targetItem.title || "").length > 0
            Layout.fillWidth: true
            Layout.leftMargin: 6
            Layout.rightMargin: 6
            Layout.bottomMargin: 2
            height: 1
            color: Theme.line
        }

        MenuRow {
            iconName: ctxPopup.isDoubanItem ? "search" : "play"
            label: ctxPopup.isDoubanItem ? "立即检索" : "立即放映"
            highlight: true
            onTriggered: ctxPopup.playRequested(ctxPopup.targetItem)
        }

        MenuRow {
            iconName: "info"
            label: "打开影片档案"
            onTriggered: ctxPopup.openDetailRequested(ctxPopup.targetItem)
        }

        Rectangle {
            Layout.fillWidth: true
            Layout.leftMargin: 6
            Layout.rightMargin: 6
            Layout.topMargin: 2
            Layout.bottomMargin: 2
            height: 1
            color: Theme.line
        }

        MenuRow {
            iconName: ctxPopup.isFavorited ? "trash" : "heart"
            label: ctxPopup.isFavorited ? "移出片单" : "加入片单"
            enabledItem: ctxPopup.canFavorite
            onTriggered: ctxPopup.toggleFavoriteRequested(ctxPopup.targetItem)
        }

        MenuRow {
            iconName: "globe"
            label: "全站聚合检索"
            onTriggered: ctxPopup.searchAllRequested(ctxPopup.targetItem)
        }
    }
}
