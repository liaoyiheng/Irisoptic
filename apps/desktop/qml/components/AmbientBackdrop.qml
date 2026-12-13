import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: backdrop
    property url source: ""
    property bool forceDark: false
    readonly property bool dim: forceDark || Theme.dark
    property int currentLayer: 0
    clip: true

    onSourceChanged: debounce.restart()
    function commit(index, image) {
        if (image.source.toString() === source.toString() && image.status === Image.Ready)
            currentLayer = index
    }

    Timer {
        id: debounce
        interval: 60
        onTriggered: {
            if (backdrop.source.toString() === (backdrop.currentLayer === 0 ? first.source : second.source).toString()) return
            const target = backdrop.currentLayer === 0 ? second : first
            target.source = backdrop.source
            if (!backdrop.source.toString()) backdrop.currentLayer = 1 - backdrop.currentLayer
            else backdrop.commit(1 - backdrop.currentLayer, target)
        }
    }
    component AmbientImage: Image {
        required property int index
        anchors.fill: parent
        asynchronous: true; cache: true; sourceSize: Qt.size(640, 360)
        fillMode: Image.PreserveAspectCrop; verticalAlignment: Image.AlignTop
        opacity: backdrop.currentLayer === index && status === Image.Ready ? (backdrop.dim ? 0.16 : 0.11) : 0
        Behavior on opacity { NumberAnimation { duration: Theme.durAmbient; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeLiquid } }
        onStatusChanged: backdrop.commit(index, this)
    }
    Rectangle { anchors.fill: parent; color: backdrop.dim ? "#09090B" : "#F2F1EE" }
    AmbientImage { id: first; index: 0 }
    AmbientImage { id: second; index: 1 }

    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: Theme.alpha(Theme.realmSolid[Theme.activeRealm], backdrop.dim ? 0.18 : 0.10) }
            GradientStop { position: 0.52; color: Theme.alpha(Theme.realmSolid[Theme.activeRealm], 0) }
            GradientStop { position: 1.0; color: Theme.alpha(Theme.realmSolid[Theme.activeRealm], 0) }
        }
    }
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: Theme.alpha(backdrop.dim ? "#09090B" : "#F2F1EE", 0) }
            GradientStop { position: 0.68; color: backdrop.dim ? "#09090B" : "#F2F1EE" }
            GradientStop { position: 1.0; color: backdrop.dim ? "#09090B" : "#F2F1EE" }
        }
    }

    component SectionTitle: Label {
        required property bool collapsed
        visible: !collapsed; leftPadding: 10; topPadding: 6
        color: Theme.textMuted; font.pixelSize: 11; font.weight: Font.DemiBold
    }
    component SideNavButton: LiquidGlassButton {
        required property var host
        variant: "ghost"
        alignLeft: !host.collapsed
        Layout.fillWidth: !host.collapsed
        Layout.preferredWidth: host.collapsed ? 48 : -1
        Layout.preferredHeight: host.itemHeight
        Layout.alignment: Qt.AlignHCenter
        text: host.collapsed ? "" : accessibleName
        ink: host.activeButton === this ? Theme.accentFg : Theme.textSecondary
        ToolTip.visible: hovered && host.collapsed; ToolTip.text: accessibleName
        onYChanged: Qt.callLater(host.syncIndicator)
    }

    component Sidebar: Item {
        id: sidebar
        required property bool collapsed
        required property int currentRealm
        required property string route
        required property bool receiverOn
        required property var names
        required property var icons
        signal activated(int index)
        signal showRecords()
        signal findSources()
        signal openLocalFile()
        signal toggleSidebar()
        signal toggleTheme()
        signal showSettings()
        signal toggleReceiver()
        signal receiverMenuRequested(point position)

        implicitWidth: collapsed ? 72 : 232
        readonly property int itemHeight: collapsed ? 44 : 40
        readonly property bool isSearch: route === "search" || route === "sources"
        readonly property bool isLibrary: route === "library" || route === "records"
        readonly property bool isSettings: route === "settings"
        readonly property Item activeButton: isSearch ? sourcesBtn : isLibrary ? recordsBtn : isSettings ? settingsBtn :
            ([dramaBtn, animeBtn, liveBtn, tvBtn][currentRealm] || dramaBtn)
        property bool indicatorBooted: false

        function syncIndicator() {
            if (!activeButton || navArea.height <= 0 || activeButton.height <= 0) return
            const pt = activeButton.mapToItem(navArea, 0, 0)
            indicator.y = pt.y
            indicator.height = activeButton.height
            if (!indicatorBooted) Qt.callLater(() => { sidebar.indicatorBooted = true })
        }

        onActiveButtonChanged: Qt.callLater(syncIndicator)
        onCollapsedChanged: Qt.callLater(syncIndicator)
        Component.onCompleted: Qt.callLater(syncIndicator)
        Behavior on implicitWidth { NumberAnimation { duration: Theme.durBase; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeLiquid } }

        LiquidGlassPanel { anchors.fill: parent; tier: "slab"; radius: 26 }

        Item {
            id: navArea
            anchors.fill: parent
            anchors.leftMargin: sidebar.collapsed ? 10 : 12
            anchors.rightMargin: sidebar.collapsed ? 10 : 12
            anchors.topMargin: 14; anchors.bottomMargin: 14
            onHeightChanged: Qt.callLater(sidebar.syncIndicator)

            Rectangle {
                id: indicator
                objectName: "d-side-indicator"
                x: sidebar.collapsed ? Math.round((navArea.width - 48) / 2) : 0
                width: sidebar.collapsed ? 48 : navArea.width
                height: sidebar.itemHeight
                radius: 14
                color: Theme.accentTint; border.color: Theme.accentRim
                visible: sidebar.indicatorBooted && !!sidebar.activeButton
                Behavior on y {
                    enabled: sidebar.indicatorBooted
                    NumberAnimation {
                        duration: Theme.durLiquid
                        easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline
                        easing.bezierCurve: Theme.easeSpring
                    }
                }
                Behavior on height { enabled: sidebar.indicatorBooted; NumberAnimation { duration: Theme.durFast } }
            }

            ColumnLayout {
                anchors.fill: parent; spacing: 4
                GridLayout {
                    Layout.fillWidth: true; Layout.bottomMargin: 6
                    columns: sidebar.collapsed ? 1 : 3; rowSpacing: 6; columnSpacing: 9
                    Image {
                        Layout.alignment: Qt.AlignHCenter; Layout.leftMargin: sidebar.collapsed ? 0 : 4
                        Layout.preferredWidth: 30; Layout.preferredHeight: 30
                        source: Theme.brandIcon; Accessible.name: "Irisoptic"
                    }
                    Label {
                        Layout.fillWidth: true; visible: !sidebar.collapsed
                        text: "Irisoptic"; color: Theme.textPrimary
                        font.pixelSize: 16; font.bold: true; elide: Text.ElideRight
                    }
                    LiquidGlassButton {
                        variant: "orb"; compact: true; Layout.alignment: Qt.AlignHCenter
                        iconName: "sidebar"; accessibleName: qsTr("折叠或展开侧边栏")
                        onClicked: sidebar.toggleSidebar()
                    }
                }

                SectionTitle { collapsed: sidebar.collapsed; text: qsTr("内容分区") }
                SideNavButton { id: dramaBtn; host: sidebar; iconName: sidebar.icons[0]; accessibleName: sidebar.names[0]; onClicked: sidebar.activated(0) }
                SideNavButton { id: animeBtn; host: sidebar; iconName: sidebar.icons[1]; accessibleName: sidebar.names[1]; onClicked: sidebar.activated(1) }
                SideNavButton { id: liveBtn; host: sidebar; iconName: sidebar.icons[2]; accessibleName: sidebar.names[2]; onClicked: sidebar.activated(2) }
                SideNavButton { id: tvBtn; host: sidebar; iconName: sidebar.icons[3]; accessibleName: sidebar.names[3]; onClicked: sidebar.activated(3) }

                SectionTitle { collapsed: sidebar.collapsed; text: qsTr("媒体库") }
                SideNavButton { id: sourcesBtn; host: sidebar; iconName: "search"; accessibleName: qsTr("全站搜源"); onClicked: sidebar.findSources() }
                SideNavButton { id: recordsBtn; host: sidebar; iconName: "bookmark"; accessibleName: qsTr("收藏与历史"); onClicked: sidebar.showRecords() }
                SideNavButton { host: sidebar; iconName: "folder"; accessibleName: qsTr("本地视频"); ink: Theme.textSecondary; onClicked: sidebar.openLocalFile() }

                Item { Layout.fillHeight: true }
                Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; Layout.topMargin: 2; Layout.bottomMargin: 2; color: Theme.edge }

                SideNavButton {
                    id: receiverBtn; host: sidebar
                    iconName: "cast"; accessibleName: qsTr("桌面接收"); ink: Theme.textSecondary
                    onClicked: sidebar.toggleReceiver()
                    Rectangle {
                        visible: !sidebar.collapsed
                        anchors.right: parent.right; anchors.rightMargin: 10; anchors.verticalCenter: parent.verticalCenter
                        implicitWidth: recvBadgeLabel.implicitWidth + 14; implicitHeight: 18; radius: Theme.radiusPill
                        color: sidebar.receiverOn ? Theme.successBg : Theme.infoBg
                        Label {
                            id: recvBadgeLabel; anchors.centerIn: parent
                            text: sidebar.receiverOn ? qsTr("开") : qsTr("关")
                            color: sidebar.receiverOn ? Theme.successFg : Theme.textMuted
                            font.pixelSize: 10; font.bold: true
                        }
                    }
                    TapHandler {
                        acceptedButtons: Qt.RightButton
                        onTapped: point => sidebar.receiverMenuRequested(sidebar.mapFromItem(receiverBtn, point.position))
                    }
                }
                SideNavButton {
                    host: sidebar
                    iconName: Theme.dark ? "sun" : "moon"
                    accessibleName: Theme.dark ? qsTr("浅色主题") : qsTr("深色主题")
                    ink: Theme.textSecondary
                    onClicked: sidebar.toggleTheme()
                }
                SideNavButton { id: settingsBtn; host: sidebar; iconName: "settings"; accessibleName: qsTr("设置"); onClicked: sidebar.showSettings() }
            }
        }
    }
}
