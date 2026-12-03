pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Desktop

ColumnLayout {
    id: headerBar

    property Item backdropSource: null
    property var hostWindow: null
    property string queryText: ""
    property string activeQuery: ""
    property bool hasSearched: false
    property bool searching: false
    property string searchError: ""
    property bool demoCaptureMode: false
    property string statusText: ""
    property string statusHintText: ""
    property real animatedProgress: 0
    property real progress: 0
    property var historyTags: []
    property bool showStatusHint: false

    signal backRequested()
    signal queryEdited(string text)
    signal submitRequested(string query)
    signal clearRequested()
    signal historySelected(string tag)
    signal historyRemoved(string tag)
    signal clearHistoryRequested()

    Layout.fillWidth: true
    Layout.bottomMargin: 14
    spacing: 10

    component HeaderEase: NumberAnimation {
        duration: Motion.reduced ? 0 : Theme.durPressMs
        easing.type: Easing.BezierSpline
        easing.bezierCurve: Theme.easeAppleCurve
    }

    Item {
        Layout.fillWidth: true
        Layout.preferredHeight: 56

        MouseArea {
            anchors.fill: parent
            acceptedButtons: Qt.LeftButton
            onPressed: if (headerBar.hostWindow) headerBar.hostWindow.startSystemMove()
            onDoubleClicked: {
                var w = headerBar.hostWindow
                if (w) {
                    if (w.visibility === Window.Maximized) w.showNormal()
                    else w.showMaximized()
                }
            }
        }

        RowLayout {
            anchors {
                fill: parent
                rightMargin: 132
            }
            spacing: 12

            CinemaPillButton {
                variant: "glass"; buttonHeight: 36; iconSize: 14; fontSize: 13; iconName: "back"; text: "返回"
                backdropSource: headerBar.backdropSource
                onClicked: headerBar.backRequested()
            }

            Item {
                Layout.fillWidth: true
                Layout.fillHeight: true

                RowLayout {
                    anchors.centerIn: parent
                    width: Math.min(parent.width, 680 + searchSubmitBtn.implicitWidth + 10)
                    spacing: 10

                    Item {
                        Layout.fillWidth: true
                        Layout.maximumWidth: 680
                        implicitHeight: 36

                        Rectangle {
                            anchors.fill: parent
                            radius: Theme.radiusMd
                            color: Theme.surfaceWell
                            border.width: 1
                            border.color: searchField.activeFocus ? Theme.accentLine : Theme.line
                            Behavior on border.color { HeaderEase {} }
                        }
                        IrisIcon { x: 12; anchors.verticalCenter: parent.verticalCenter; name: "search"; size: 15; color: Theme.tx3 }
                        TextField {
                            id: searchField
                            anchors.fill: parent
                            leftPadding: 34
                            rightPadding: clearQuery.visible ? 36 : 12
                            topPadding: 0
                            bottomPadding: 0
                            verticalAlignment: TextInput.AlignVCenter
                            text: headerBar.queryText
                            placeholderText: "输入片名、关键词或首字母并发搜索全部子站"
                            color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: Theme.fontLabel
                            Accessible.name: "多站检索关键词"; background: Item {}
                            onTextEdited: headerBar.queryEdited(text)
                            onAccepted: headerBar.submitRequested(text)
                        }
                        Item {
                            id: clearQuery
                            anchors { right: parent.right; rightMargin: 4; verticalCenter: parent.verticalCenter }
                            width: 28; height: 28; visible: searchField.text.length > 0; Accessible.name: "清空关键词"
                            Rectangle { anchors.fill: parent; radius: height / 2; color: clearHover.hovered ? Theme.fill2 : "transparent" }
                            IrisIcon { anchors.centerIn: parent; name: "x"; size: 13; color: clearHover.hovered ? Theme.tx : Theme.tx3 }
                            HoverHandler { id: clearHover }
                            MouseArea {
                                anchors.fill: parent; cursorShape: Qt.PointingHandCursor
                                onClicked: {
                                    headerBar.clearRequested()
                                    searchField.forceActiveFocus()
                                }
                            }
                        }
                    }

                    CinemaPillButton {
                        id: searchSubmitBtn
                        readonly property string trimmedQuery: headerBar.queryText.trim()
                        readonly property bool retry: headerBar.hasSearched && trimmedQuery === headerBar.activeQuery
                        variant: "glass"; buttonHeight: 36; iconSize: 14; fontSize: 13
                        iconName: retry || headerBar.searching ? "refresh" : "search"
                        text: retry ? "重新并发" : "检索"
                        enabled: trimmedQuery.length > 0 && !headerBar.searching
                        backdropSource: headerBar.backdropSource
                        onClicked: headerBar.submitRequested(trimmedQuery)
                    }
                }
            }
        }
    }

    RowLayout {
        Layout.fillWidth: true; spacing: 8
        SearchSpinner { Layout.preferredWidth: 14; Layout.preferredHeight: 14; visible: headerBar.searching }
        IrisIcon {
            visible: !headerBar.searching
            name: headerBar.searchError ? "info" : "layers"; size: 14
            color: headerBar.searchError ? Theme.warn : (headerBar.hasSearched ? Theme.ok : Theme.tx3)
        }
        Text { text: headerBar.statusText; color: Theme.tx2; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 }) }
        Item { Layout.fillWidth: true }
        Text {
            visible: (headerBar.hasSearched || headerBar.demoCaptureMode) && headerBar.showStatusHint
            text: headerBar.statusHintText; color: Theme.tx3; font.pixelSize: Theme.fontCaption
        }
    }

    Rectangle {
        Layout.fillWidth: true; implicitHeight: 3; radius: 1.5; color: Theme.line; clip: true
        PrismBar {
            anchors.fill: parent
            progress: headerBar.animatedProgress
            glowing: false
        }
        PipelinePulse { anchors.fill: parent; running: headerBar.searching && headerBar.progress <= 0 }
    }

    RowLayout {
        visible: !headerBar.hasSearched && headerBar.historyTags.length > 0
        Layout.fillWidth: true; spacing: 10
        Text { text: "历史检索"; color: Theme.tx3; font.pixelSize: Theme.fontMicro }
        Flow {
            Layout.fillWidth: true; spacing: 6
            Repeater {
                model: headerBar.historyTags
                delegate: Rectangle {
                    id: histTag
                    required property string modelData
                    implicitHeight: 28
                    implicitWidth: histRow.implicitWidth + 16
                    radius: 14
                    color: histHover.hovered ? Theme.fill2 : Theme.fill
                    border.width: 1
                    border.color: histHover.hovered ? Theme.line2 : Theme.line

                    HoverHandler { id: histHover }
                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.PointingHandCursor
                        onClicked: headerBar.historySelected(histTag.modelData)
                    }

                    RowLayout {
                        id: histRow
                        anchors.centerIn: parent
                        spacing: 4

                        Text {
                            text: histTag.modelData
                            color: histHover.hovered ? Theme.tx : Theme.tx2
                            font.pixelSize: Theme.fontMicro
                            font.weight: Font.Medium
                        }

                        Item {
                            id: removeHistBtn
                            Layout.preferredWidth: 16
                            Layout.preferredHeight: 16
                            opacity: (histHover.hovered || removeHistHover.hovered) ? 1.0 : 0.45
                            Behavior on opacity { HeaderEase {} }

                            Rectangle {
                                anchors.fill: parent
                                radius: 8
                                color: removeHistHover.hovered ? Theme.fill2 : "transparent"
                            }
                            IrisIcon {
                                anchors.centerIn: parent
                                name: "x"
                                size: 10
                                color: removeHistHover.hovered ? Theme.tx : Theme.tx3
                            }
                            HoverHandler { id: removeHistHover }
                            MouseArea {
                                anchors.fill: parent
                                cursorShape: Qt.PointingHandCursor
                                onClicked: headerBar.historyRemoved(histTag.modelData)
                            }
                        }
                    }
                }
            }
        }
        CinemaPillButton {
            variant: "glass"; buttonHeight: 28; fontSize: Theme.fontMicro
            leftPadding: 12; rightPadding: 12; text: "清空"
            backdropSource: headerBar.backdropSource
            onClicked: headerBar.clearHistoryRequested()
        }
    }
}
