pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

ListView {
    id: parserListView

    property Item backdropSource: null
    property string activeParserId: ""

    signal parserSelected(string parserId, string parserName)

    topMargin: 12
    bottomMargin: 12
    clip: true
    boundsBehavior: Flickable.StopAtBounds
    ScrollBar.vertical: CatalogScrollBar {}

    delegate: HairlineRow {
        id: parserRow
        required property int index
        required property var modelData
        readonly property bool selected: parserListView.activeParserId === String(modelData.id || "")

        width: parserListView.width - 8
        minHeight: 60
        verticalPadding: 10
        horizontalPadding: 10
        highlighted: selected
        title: String(modelData.name || "")
        subtitle: String(modelData.type || "") + " · " + String(modelData.note || "")
        showDivider: index < parserListView.count - 1
        onClicked: parserListView.parserSelected(String(parserRow.modelData.id || ""), String(parserRow.modelData.name || ""))

        CinemaPillButton {
            Layout.alignment: Qt.AlignVCenter
            variant: parserRow.selected ? "primary" : "glass"
            buttonHeight: 30
            fontSize: Theme.fontCaption
            leftPadding: 14
            rightPadding: 14
            text: parserRow.selected ? "默认" : "选用"
            backdropSource: parserListView.backdropSource
            onClicked: parserListView.parserSelected(String(parserRow.modelData.id || ""), String(parserRow.modelData.name || ""))
        }
    }
}
