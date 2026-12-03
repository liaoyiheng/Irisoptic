pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

ColumnLayout {
    id: queuePane

    required property var queueModel
    property string selectedSiteFilter: ""
    property bool searching: false

    signal siteFilterSelected(string siteKey)

    Layout.preferredWidth: 244
    Layout.minimumWidth: 244
    Layout.maximumWidth: 244
    Layout.fillWidth: false
    Layout.fillHeight: true
    spacing: 12

    function isPendingStatus(status) {
        return status === "pending" || status === "searching"
    }

    function syncSelectedRow() {
        var targetKey = queuePane.selectedSiteFilter
        var targetIdx = -1
        for (var i = 0; i < queuePane.queueModel.count; ++i) {
            if (queuePane.queueModel.get(i).siteKey === targetKey) {
                targetIdx = i
                break
            }
        }
        var item = targetIdx >= 0 ? queue.itemAtIndex(targetIdx) : null
        if (item !== queue.selectedRow) queue.selectedRow = item
    }

    component QueueEase: NumberAnimation {
        duration: Motion.reduced ? 0 : Theme.durPressMs
        easing.type: Easing.BezierSpline
        easing.bezierCurve: Theme.easeAppleCurve
    }

    RowLayout {
        spacing: 8
        IrisIcon { name: "hdd"; size: 14; color: Theme.tx3 }
        Text { text: "并发子站队列"; color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold }
    }

    ListView {
        id: queue
        Layout.fillWidth: true; Layout.fillHeight: true; clip: true; spacing: 2
        boundsBehavior: Flickable.StopAtBounds; ScrollBar.vertical: CatalogScrollBar {}
        model: queuePane.queueModel
        property Item selectedRow: null

        SlidingPill { parent: queue.contentItem; targetItem: queue.selectedRow; color: Theme.priBg; radius: Theme.radiusMd; z: -1 }

        delegate: Button {
            id: siteRow
            required property var model
            readonly property bool aggregate: model.siteKey === ""
            readonly property bool selected: queuePane.selectedSiteFilter === model.siteKey
            readonly property bool pending: !aggregate && queuePane.isPendingStatus(model.status)
            readonly property bool requesting: pending && model.status === "searching"
            readonly property bool isSlow: !aggregate && model.status === "results" && model.elapsedMs >= 3000
            property color ink: selected ? Theme.priTx : Theme.tx

            Behavior on ink { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
            onSelectedChanged: if (selected) queue.selectedRow = siteRow
            Component.onCompleted: if (selected) queue.selectedRow = siteRow

            width: queue.width - 6; padding: aggregate ? 12 : 10; leftPadding: 14; rightPadding: 14
            onClicked: queuePane.siteFilterSelected(model.siteKey)
            Accessible.name: model.name + (aggregate ? "" : " · " + model.caption)
            ToolTip.visible: hovered && !aggregate && !!model.error; ToolTip.text: model.error

            background: Item {
                Rectangle {
                    anchors.fill: parent; radius: Theme.radiusMd
                    color: !siteRow.selected && siteRow.hovered ? Theme.fill : "transparent"
                    border.width: siteRow.activeFocus ? 1 : 0; border.color: Theme.accentLine
                    Behavior on color { ColorAnimation { duration: Motion.reduced ? 0 : Theme.durPressMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve } }
                }
                Rectangle {
                    visible: !siteRow.aggregate && !siteRow.selected
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: 10; rightMargin: 10 }
                    height: 1; color: Theme.line; opacity: 0.65
                }
            }

            contentItem: RowLayout {
                spacing: 8
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 2
                    RowLayout {
                        Layout.fillWidth: true; spacing: 8
                        Item {
                            visible: !siteRow.aggregate; Layout.preferredWidth: 14; Layout.preferredHeight: 14
                            SearchSpinner {
                                anchors.fill: parent; running: siteRow.requesting
                                color: siteRow.selected ? siteRow.ink : Theme.accent
                                opacity: running ? 1 : 0; Behavior on opacity { QueueEase {} }
                            }
                            Rectangle {
                                anchors.centerIn: parent; width: 8; height: 8; radius: 4
                                color: (siteRow.model.status === "failed" || siteRow.isSlow) ? Theme.warn
                                    : (siteRow.model.status === "results" ? Theme.ok : Theme.tx3)
                                opacity: siteRow.requesting || siteRow.model.status === "cancelled" ? 0
                                    : ((siteRow.model.status === "results" || siteRow.model.status === "failed") ? 1 : 0.45)
                                Behavior on opacity { QueueEase {} }
                            }
                            IrisIcon {
                                anchors.centerIn: parent; size: 12; name: "x"; color: siteRow.ink
                                opacity: siteRow.model.status === "cancelled" ? 1 : 0; Behavior on opacity { QueueEase {} }
                            }
                        }
                        Text {
                            Layout.fillWidth: true; text: siteRow.model.name; color: siteRow.ink
                            elide: Text.ElideRight; font.pixelSize: Theme.fontLabel
                            font.weight: siteRow.aggregate ? Font.DemiBold : Font.Medium
                        }
                    }
                    Text {
                        visible: !siteRow.aggregate; Layout.fillWidth: true; Layout.leftMargin: 22
                        text: visible ? siteRow.model.caption : ""
                        color: siteRow.ink; opacity: 0.62; font.pixelSize: Theme.fontMicro
                        font.features: ({ "tnum": 1 }); elide: Text.ElideRight
                    }
                }
                Text {
                    text: siteRow.pending ? (queuePane.searching ? "…" : "—") : (siteRow.model.count + " 条")
                    color: siteRow.ink; opacity: siteRow.selected ? 0.9 : 0.72; font.pixelSize: Theme.fontCaption
                    font.weight: siteRow.aggregate ? Font.DemiBold : Font.Medium; font.features: ({ "tnum": 1 })
                }
            }
        }
    }
}
