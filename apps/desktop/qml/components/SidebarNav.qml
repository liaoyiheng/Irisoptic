import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Rectangle {
    id: sidebar

    property string currentPage: "home"
    property bool collapsed: false
    property string repoLabel: "导入配置仓"
    property int siteCount: 0

    signal pageSelected(string pageId)
    signal toggleCollapsedRequested()
    signal commandPaletteRequested()
    signal sourceModalRequested()

    readonly property var discoveryItems: [
        { id: "home", icon: "home", label: "放映室" },
        { id: "catalog", icon: "grid", label: "站源片库" },
        { id: "live", icon: "live", label: "直播台" },
        { id: "search", icon: "search", label: "全站检索" }
    ]

    readonly property var libraryItems: [
        { id: "library", icon: "heart", label: "我的片单" },
        { id: "records", icon: "clock", label: "观看记录" }
    ]

    readonly property var systemItems: [
        { id: "connect", icon: "cast", label: "多端互联" },
        { id: "settings", icon: "sliders", label: "系统设置" }
    ]

    Layout.preferredWidth: collapsed ? 64 : 224
    implicitWidth: collapsed ? 64 : 224
    radius: 16
    color: Theme.bgElev
    border.width: 1
    border.color: Theme.line
    clip: true

    Behavior on Layout.preferredWidth {
        NumberAnimation { duration: Theme.durMediumMs; easing.type: Easing.OutCubic }
    }

    // Top 1px specular sheen
    Rectangle {
        anchors.top: parent.top
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.leftMargin: 16
        anchors.rightMargin: 16
        height: 1
        color: Theme.line2
        opacity: 0.7
    }

    component NavRow: Rectangle {
        id: navItem
        required property string itemId
        required property string iconName
        required property string labelText

        readonly property bool selected: sidebar.currentPage === itemId

        Layout.fillWidth: true
        height: 38
        radius: 10
        color: selected ? Theme.priBg : (rowArea.containsMouse ? Theme.bgElev2 : "transparent")
        scale: rowArea.pressed ? 0.975 : 1.0

        Behavior on scale { NumberAnimation { duration: Theme.durPressMs } }

        RowLayout {
            anchors.fill: parent
            anchors.leftMargin: sidebar.collapsed ? 0 : 10
            anchors.rightMargin: sidebar.collapsed ? 0 : 10
            spacing: sidebar.collapsed ? 0 : 11

            Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }

            IrisIcon {
                name: navItem.iconName
                size: 16
                color: navItem.selected
                    ? Theme.priTx
                    : (rowArea.containsMouse ? Theme.tx : Theme.tx2)
            }

            Text {
                visible: !sidebar.collapsed
                Layout.fillWidth: true
                text: navItem.labelText
                color: navItem.selected ? Theme.priTx : (rowArea.containsMouse ? Theme.tx : Theme.tx2)
                font.pixelSize: 13
                font.weight: navItem.selected ? Font.DemiBold : Font.Medium
                elide: Text.ElideRight
            }

            Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }
        }

        MouseArea {
            id: rowArea
            anchors.fill: parent
            hoverEnabled: true
            cursorShape: Qt.PointingHandCursor
            onClicked: sidebar.pageSelected(navItem.itemId)
        }

        ToolTip.visible: sidebar.collapsed && rowArea.containsMouse
        ToolTip.text: navItem.labelText
        ToolTip.delay: 250
    }

    ColumnLayout {
        anchors.fill: parent
        anchors.topMargin: 16
        anchors.bottomMargin: 14
        anchors.leftMargin: sidebar.collapsed ? 10 : 12
        anchors.rightMargin: sidebar.collapsed ? 10 : 12
        spacing: 2

        // Top Brand Header (.dk-sl-head)
        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: sidebar.collapsed ? 0 : 4
            Layout.rightMargin: sidebar.collapsed ? 0 : 2
            Layout.bottomMargin: 12
            spacing: 8

            Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }

            Image {
                visible: !sidebar.collapsed
                source: Theme.darkMode
                    ? "qrc:/icons/brand_mark_transparent_dark.png"
                    : "qrc:/icons/brand_mark_transparent_light.png"
                Layout.preferredWidth: 28
                Layout.preferredHeight: 28
                sourceSize: Qt.size(56, 56)
                fillMode: Image.PreserveAspectFit
                smooth: true
                mipmap: true
            }

            Text {
                visible: !sidebar.collapsed
                Layout.fillWidth: true
                text: "Irisoptic"
                color: Theme.tx
                font.pixelSize: 15
                font.weight: Font.DemiBold
                elide: Text.ElideRight
            }

            Rectangle {
                width: 28
                height: 28
                radius: 8
                color: toggleArea.containsMouse ? Theme.bgElev2 : "transparent"

                IrisIcon {
                    anchors.centerIn: parent
                    name: sidebar.collapsed ? "chevR" : "list"
                    size: 15
                    color: toggleArea.containsMouse ? Theme.tx : Theme.tx3
                }

                MouseArea {
                    id: toggleArea
                    anchors.fill: parent
                    hoverEnabled: true
                    cursorShape: Qt.PointingHandCursor
                    onClicked: sidebar.toggleCollapsedRequested()
                }

                ToolTip.visible: toggleArea.containsMouse
                ToolTip.text: sidebar.collapsed ? "展开源列表 (Ctrl+B)" : "收起源列表 (Ctrl+B)"
                ToolTip.delay: 300
            }

            Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }
        }

        // Embedded Spotlight Command Bar (.dk-sl-cmd)
        Rectangle {
            Layout.fillWidth: true
            Layout.bottomMargin: 10
            height: 36
            radius: 10
            color: cmdArea.containsMouse ? Theme.fill2 : Theme.bgElev2
            border.width: 1
            border.color: cmdArea.containsMouse ? Theme.line2 : Theme.line

            RowLayout {
                anchors.fill: parent
                anchors.leftMargin: sidebar.collapsed ? 0 : 10
                anchors.rightMargin: sidebar.collapsed ? 0 : 8
                spacing: sidebar.collapsed ? 0 : 8

                Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }

                IrisIcon {
                    name: "search"
                    size: 14
                    color: cmdArea.containsMouse ? Theme.tx : Theme.tx2
                }

                Text {
                    visible: !sidebar.collapsed
                    Layout.fillWidth: true
                    text: "快速检索"
                    color: cmdArea.containsMouse ? Theme.tx : Theme.tx2
                    font.pixelSize: 13
                    elide: Text.ElideRight
                }

                Rectangle {
                    visible: !sidebar.collapsed
                    implicitWidth: kbdTxt.implicitWidth + 10
                    implicitHeight: 20
                    radius: 5
                    color: Theme.bgElev
                    border.width: 1
                    border.color: Theme.line

                    Text {
                        id: kbdTxt
                        anchors.centerIn: parent
                        text: "Ctrl K"
                        color: Theme.tx2
                        font.pixelSize: 10
                        font.family: "Consolas"
                    }
                }

                Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }
            }

            MouseArea {
                id: cmdArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: sidebar.commandPaletteRequested()
            }

            ToolTip.visible: sidebar.collapsed && cmdArea.containsMouse
            ToolTip.text: "快速检索 (Ctrl+K)"
            ToolTip.delay: 250
        }

        // Group 1: 发现
        Text {
            visible: !sidebar.collapsed
            Layout.fillWidth: true
            Layout.leftMargin: 10
            Layout.topMargin: 4
            Layout.bottomMargin: 4
            text: "发现"
            color: Theme.tx3
            font.pixelSize: 11
            font.weight: Font.DemiBold
        }

        Repeater {
            model: sidebar.discoveryItems
            delegate: NavRow {
                required property var modelData
                itemId: modelData.id
                iconName: modelData.icon
                labelText: modelData.label
            }
        }

        Rectangle {
            visible: sidebar.collapsed
            Layout.fillWidth: true
            Layout.topMargin: 6
            Layout.bottomMargin: 6
            height: 1
            color: Theme.line
        }

        // Group 2: 资料库
        Text {
            visible: !sidebar.collapsed
            Layout.fillWidth: true
            Layout.leftMargin: 10
            Layout.topMargin: 12
            Layout.bottomMargin: 4
            text: "资料库"
            color: Theme.tx3
            font.pixelSize: 11
            font.weight: Font.DemiBold
        }

        Repeater {
            model: sidebar.libraryItems
            delegate: NavRow {
                required property var modelData
                itemId: modelData.id
                iconName: modelData.icon
                labelText: modelData.label
            }
        }

        Rectangle {
            visible: sidebar.collapsed
            Layout.fillWidth: true
            Layout.topMargin: 6
            Layout.bottomMargin: 6
            height: 1
            color: Theme.line
        }

        // Group 3: 引擎与设备
        Text {
            visible: !sidebar.collapsed
            Layout.fillWidth: true
            Layout.leftMargin: 10
            Layout.topMargin: 12
            Layout.bottomMargin: 4
            text: "引擎与设备"
            color: Theme.tx3
            font.pixelSize: 11
            font.weight: Font.DemiBold
        }

        Repeater {
            model: sidebar.systemItems
            delegate: NavRow {
                required property var modelData
                itemId: modelData.id
                iconName: modelData.icon
                labelText: modelData.label
            }
        }

        Item { Layout.fillHeight: true }

        // Bottom Config Repo Switcher Button
        Rectangle {
            Layout.fillWidth: true
            height: 38
            radius: 10
            color: repoArea.containsMouse ? Theme.fill2 : Theme.bgElev2
            border.width: 1
            border.color: repoArea.containsMouse ? Theme.line2 : Theme.line

            RowLayout {
                anchors.fill: parent
                anchors.leftMargin: sidebar.collapsed ? 0 : 10
                anchors.rightMargin: sidebar.collapsed ? 0 : 10
                spacing: sidebar.collapsed ? 0 : 10

                Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }

                IrisIcon {
                    name: "layers"
                    size: 15
                    color: sidebar.siteCount > 0 ? Theme.ok : Theme.tx2
                }

                Text {
                    visible: !sidebar.collapsed
                    Layout.fillWidth: true
                    text: sidebar.siteCount > 0
                        ? (sidebar.repoLabel + " · " + sidebar.siteCount + " 站")
                        : "导入配置仓"
                    color: Theme.tx
                    font.pixelSize: 12
                    font.weight: Font.Medium
                    elide: Text.ElideRight
                }

                Item { Layout.fillWidth: sidebar.collapsed; visible: sidebar.collapsed }
            }

            MouseArea {
                id: repoArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: sidebar.sourceModalRequested()
            }

            ToolTip.visible: sidebar.collapsed && repoArea.containsMouse
            ToolTip.text: sidebar.siteCount > 0
                ? (sidebar.repoLabel + " (" + sidebar.siteCount + " 站)")
                : "配置仓管理"
            ToolTip.delay: 250
        }
    }
}
