pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

ColumnLayout {
    id: sitesTab

    property Item backdropSource: null
    property string currentRepoName: "当前配置"
    property string defaultSiteKey: ""
    property var siteLatencies: ({})
    property bool benchmarking: false
    property string statusNotice: ""
    property string localError: ""
    property bool packUpdating: false
    property string siteSearchQuery: ""
    property bool onlyEnabledSites: false
    property var allActiveSites: []
    property var filteredSites: []
    property var sourcePack: ({})
    property bool sourcePackInstalled: false

    signal openImportTabRequested()
    signal checkPackUpdateRequested()
    signal switchRepoRequested(string repoId, string repoTitle)
    signal loadSampleConfigRequested()
    signal defaultSiteClicked(string siteKey, string siteName)

    spacing: 0

    component SectionHeading: RowLayout {
        id: heading
        required property string icon
        required property string title
        spacing: 6
        IrisIcon { name: heading.icon; size: 14; color: Theme.tx3 }
        Text { text: heading.title; color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold }
    }

    ListView {
        id: siteListView
        Layout.fillWidth: true
        Layout.fillHeight: true
        Layout.leftMargin: 24
        Layout.rightMargin: 24
        clip: true
        topMargin: 16
        bottomMargin: 16
        boundsBehavior: Flickable.StopAtBounds
        model: sitesTab.filteredSites
        ScrollBar.vertical: CatalogScrollBar {}

        header: ColumnLayout {
            width: siteListView.width - 8
            spacing: 8

            RowLayout {
                Layout.fillWidth: true
                SectionHeading { title: "多仓配置源"; icon: "hdd" }
                Item { Layout.fillWidth: true }
                CinemaPillButton {
                    variant: "glass"
                    buttonHeight: 30
                    fontSize: Theme.fontCaption
                    leftPadding: 12
                    rightPadding: 12
                    text: "导入新配置"
                    backdropSource: sitesTab.backdropSource
                    onClicked: sitesTab.openImportTabRequested()
                }
            }

            Rectangle {
                visible: sitesTab.sourcePackInstalled
                Layout.fillWidth: true
                Layout.preferredHeight: packStatusRow.implicitHeight + 20
                radius: Theme.radiusLg
                color: Theme.surfaceWell
                border.width: 1
                border.color: Theme.accentLine

                RowLayout {
                    id: packStatusRow
                    anchors { fill: parent; leftMargin: 12; rightMargin: 12; topMargin: 10; bottomMargin: 10 }
                    spacing: 10

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 4

                        Flow {
                            Layout.fillWidth: true
                            spacing: 6

                            Rectangle {
                                width: packBadgeTxt.implicitWidth + 12; height: 20; radius: 10
                                color: Qt.alpha(Theme.ok, 0.14)
                                border.width: 1; border.color: Qt.alpha(Theme.ok, 0.35)
                                Text {
                                    id: packBadgeTxt; anchors.centerIn: parent
                                    text: "纯 JS 源包（已激活）"
                                    color: Theme.ok; font.pixelSize: 11; font.weight: Font.DemiBold
                                }
                            }

                            Text {
                                text: String(sitesTab.sourcePack.name || sitesTab.sourcePack.pack_id || "Irisoptic-Sources")
                                color: Theme.tx; font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold
                            }

                            Text {
                                text: (sitesTab.sourcePack.version ? ("v" + String(sitesTab.sourcePack.version) + " · ") : "")
                                    + Number(sitesTab.sourcePack.enabled_site_count || 0) + " 个启用站源"
                                color: Theme.tx2; font.pixelSize: Theme.fontMicro
                                font.features: ({ "tnum": 1 })
                            }
                        }

                        Text {
                            visible: String(sitesTab.sourcePack.manifest_url || "").length > 0
                            Layout.fillWidth: true
                            text: String(sitesTab.sourcePack.manifest_url || "")
                            color: Theme.tx3; font.pixelSize: 11; elide: Text.ElideMiddle
                        }
                    }

                    CinemaPillButton {
                        Layout.alignment: Qt.AlignVCenter
                        variant: "glass"
                        buttonHeight: 30
                        fontSize: Theme.fontCaption
                        leftPadding: 12
                        rightPadding: 12
                        iconName: "refresh"
                        iconSize: 14
                        enabled: !sitesTab.packUpdating
                        text: sitesTab.packUpdating ? "检查中…" : "检查更新"
                        backdropSource: sitesTab.backdropSource
                        onClicked: sitesTab.checkPackUpdateRequested()
                    }
                }
            }

            Column {
                Layout.fillWidth: true
                visible: (CoreBridge.configRepos || []).length > 0

                Repeater {
                    model: CoreBridge.configRepos || []
                    delegate: HairlineRow {
                        id: repoRow
                        required property int index
                        required property var modelData
                        readonly property bool isActiveRepo: Boolean(modelData.active)
                        readonly property string repoId: String(modelData.config_id || "")
                        readonly property string repoTitle: String(modelData.name || repoId || "未命名配置仓")
                        readonly property int siteCount: Number(modelData.site_count || 0)
                        readonly property string sourceUrl: String(modelData.source_url || "")

                        width: siteListView.width - 8
                        minHeight: 52
                        verticalPadding: 10
                        horizontalPadding: 8
                        title: repoTitle
                        subtitle: siteCount + " 个点播站" + (sourceUrl.length > 0 ? (" · " + sourceUrl) : "")
                        clickable: !isActiveRepo
                        showDivider: index < (CoreBridge.configRepos || []).length - 1
                        onClicked: {
                            if (repoRow.isActiveRepo || repoRow.repoId.length === 0) return
                            sitesTab.switchRepoRequested(repoRow.repoId, repoRow.repoTitle)
                        }

                        Text {
                            visible: !repoRow.isActiveRepo
                            text: "切换"
                            color: Theme.tx3
                            font.pixelSize: Theme.fontCaption
                            font.weight: Font.Medium
                        }

                        IrisIcon {
                            visible: repoRow.isActiveRepo
                            name: "check"
                            size: 16
                            color: Theme.accent
                        }
                    }
                }
            }

            HairlineRow {
                Layout.fillWidth: true
                visible: (CoreBridge.configRepos || []).length === 0
                minHeight: 48
                verticalPadding: 8
                horizontalPadding: 8
                clickable: false
                showDivider: false
                title: sitesTab.currentRepoName || "当前配置"
                subtitle: siteListView.count + " 个点播站"
                    + (sitesTab.statusNotice ? " · " + sitesTab.statusNotice : "")

                IrisIcon {
                    visible: siteListView.count > 0
                    name: "check"
                    size: 16
                    color: Theme.accent
                }
            }

            RowLayout {
                Layout.fillWidth: true
                Layout.topMargin: 12
                Layout.bottomMargin: 2
                SectionHeading {
                    title: "活跃点播站源（" + sitesTab.filteredSites.length + " / " + sitesTab.allActiveSites.length + "）"
                    icon: "globe"
                }
                Item { Layout.fillWidth: true }
                Text {
                    visible: sitesTab.localError.length > 0 || sitesTab.statusNotice.length > 0
                    text: sitesTab.localError.length > 0 ? sitesTab.localError : sitesTab.statusNotice
                    color: sitesTab.localError.length > 0 ? Theme.err : Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    font.features: ({ "tnum": 1 })
                }
            }

            RowLayout {
                visible: sitesTab.allActiveSites.length > 0
                Layout.fillWidth: true
                Layout.bottomMargin: 6
                spacing: 8

                Item {
                    Layout.fillWidth: true
                    implicitHeight: 36

                    Rectangle {
                        anchors.fill: parent
                        radius: Theme.radiusMd
                        color: Theme.surfaceWell
                        border.width: 1
                        border.color: siteSearchField.activeFocus ? Theme.accentLine : Theme.line
                    }
                    IrisIcon { x: 12; anchors.verticalCenter: parent.verticalCenter; name: "search"; size: 14; color: Theme.tx3 }
                    TextField {
                        id: siteSearchField
                        anchors.fill: parent
                        leftPadding: 34
                        rightPadding: siteSearchClear.visible ? 32 : 12
                        topPadding: 0
                        bottomPadding: 0
                        verticalAlignment: TextInput.AlignVCenter
                        text: sitesTab.siteSearchQuery
                        placeholderText: "搜索站点名称、Key 或协议…"
                        color: Theme.tx
                        placeholderTextColor: Theme.tx3
                        font.pixelSize: Theme.fontCaption
                        background: Item {}
                        onTextEdited: sitesTab.siteSearchQuery = text
                    }
                    Item {
                        id: siteSearchClear
                        anchors { right: parent.right; rightMargin: 4; verticalCenter: parent.verticalCenter }
                        width: 26; height: 26; visible: siteSearchField.text.length > 0
                        Rectangle { anchors.fill: parent; radius: 13; color: siteClearHover.hovered ? Theme.fill2 : "transparent" }
                        IrisIcon { anchors.centerIn: parent; name: "x"; size: 11; color: Theme.tx3 }
                        HoverHandler { id: siteClearHover }
                        MouseArea {
                            anchors.fill: parent; cursorShape: Qt.PointingHandCursor
                            onClicked: { sitesTab.siteSearchQuery = ""; siteSearchField.forceActiveFocus() }
                        }
                    }
                }

                Rectangle {
                    Layout.preferredHeight: 36
                    Layout.preferredWidth: siteFilterRow.implicitWidth + 6
                    radius: Theme.radiusMd
                    color: Theme.surfaceWell
                    border.width: 1
                    border.color: Theme.line

                    Row {
                        id: siteFilterRow
                        anchors.centerIn: parent
                        spacing: 2

                        Repeater {
                            model: [{ onlyOn: false, label: "全部" }, { onlyOn: true, label: "仅已启用" }]
                            delegate: Button {
                                id: sfBtn
                                required property var modelData
                                readonly property bool active: sitesTab.onlyEnabledSites === modelData.onlyOn
                                implicitHeight: 30
                                implicitWidth: sfLbl.implicitWidth + 18
                                padding: 0
                                hoverEnabled: true
                                onClicked: sitesTab.onlyEnabledSites = sfBtn.modelData.onlyOn
                                HoverHandler { cursorShape: Qt.PointingHandCursor }
                                background: Rectangle { radius: Theme.radiusSm; color: sfBtn.active ? Theme.priBg : "transparent" }
                                contentItem: Text {
                                    id: sfLbl
                                    text: sfBtn.modelData.label
                                    color: sfBtn.active ? Theme.priTx : Theme.tx3
                                    font.pixelSize: Theme.fontCaption
                                    font.weight: Font.Medium
                                    horizontalAlignment: Text.AlignHCenter
                                    verticalAlignment: Text.AlignVCenter
                                }
                            }
                        }
                    }
                }
            }
        }

        ColumnLayout {
            anchors.centerIn: parent
            visible: sitesTab.allActiveSites.length === 0
            spacing: 12

            Text {
                Layout.alignment: Qt.AlignHCenter
                text: "尚未导入任何配置仓站点"
                color: Theme.tx2
                font.pixelSize: Theme.fontLabel
            }

            RowLayout {
                Layout.alignment: Qt.AlignHCenter
                spacing: 10

                CinemaPillButton {
                    variant: "primary"
                    buttonHeight: 32
                    fontSize: Theme.fontCaption
                    text: "加载示例配置"
                    enabled: CoreBridge.sampleConfigPath.length > 0
                    onClicked: sitesTab.loadSampleConfigRequested()
                }

                CinemaPillButton {
                    variant: "glass"
                    buttonHeight: 32
                    fontSize: Theme.fontCaption
                    text: "手动导入配置"
                    backdropSource: sitesTab.backdropSource
                    onClicked: sitesTab.openImportTabRequested()
                }
            }
        }

        footer: Item {
            readonly property bool emptyMatch: sitesTab.allActiveSites.length > 0 && siteListView.count === 0
            width: siteListView.width - 8
            height: emptyMatch ? 120 : 0
            visible: emptyMatch

            ColumnLayout {
                anchors.centerIn: parent
                spacing: 10
                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: "未找到匹配的站源"
                    color: Theme.tx2
                    font.pixelSize: Theme.fontLabel
                }
                CinemaPillButton {
                    Layout.alignment: Qt.AlignHCenter
                    variant: "glass"
                    buttonHeight: 30
                    fontSize: Theme.fontCaption
                    text: "重置搜索与筛选"
                    backdropSource: sitesTab.backdropSource
                    onClicked: {
                        sitesTab.siteSearchQuery = ""
                        sitesTab.onlyEnabledSites = false
                    }
                }
            }
        }

        delegate: HairlineRow {
            id: siteRow
            required property int index
            required property var modelData
            readonly property string siteKey: String(modelData.key || "")
            readonly property string siteName: String(modelData.name || siteKey)
            readonly property bool hasUnsupported: modelData.support_reason !== undefined && modelData.support_reason !== null && String(modelData.support_reason).length > 0
            readonly property bool isDefault: sitesTab.defaultSiteKey.length > 0
                ? sitesTab.defaultSiteKey === siteKey
                : (sitesTab.allActiveSites.length > 0 && String(sitesTab.allActiveSites[0].key || "") === siteKey)
            readonly property var latencyInfo: (sitesTab.siteLatencies && siteKey.length > 0) ? (sitesTab.siteLatencies[siteKey] || null) : null
            readonly property color healthDotColor: {
                if (!Boolean(modelData.enabled)) return Theme.tx3
                if (hasUnsupported) return Theme.warn
                if (latencyInfo !== null) {
                    if (!latencyInfo.ok || latencyInfo.status === "err") return Theme.warn
                    return latencyInfo.latencyMs <= 300 ? Theme.ok : Theme.warn
                }
                return Theme.tx3
            }
            readonly property string latencyLabel: {
                if (latencyInfo !== null) {
                    return latencyInfo.ok ? (latencyInfo.latencyMs + " ms") : "超时"
                }
                return sitesTab.benchmarking ? "测速中" : "—"
            }

            width: siteListView.width - 8
            minHeight: 56
            verticalPadding: 10
            horizontalPadding: 8
            title: siteName
            subtitle: hasUnsupported
                ? String(modelData.support_reason)
                : (String(modelData.protocol || "VOD") + " · " + siteKey
                    + (Boolean(modelData.filterable) ? " · 支持筛选" : ""))
            showDivider: index < siteListView.count - 1
            onClicked: sitesTab.defaultSiteClicked(siteRow.siteKey, siteRow.siteName)

            leading: Rectangle {
                Layout.preferredWidth: 8
                Layout.preferredHeight: 8
                Layout.alignment: Qt.AlignVCenter
                radius: 4
                color: siteRow.healthDotColor
                opacity: (!Boolean(siteRow.modelData.enabled) || (siteRow.latencyInfo === null && !siteRow.hasUnsupported)) ? 0.55 : 1.0
            }

            Text {
                Layout.alignment: Qt.AlignVCenter
                text: siteRow.latencyLabel
                color: siteRow.latencyInfo !== null
                    ? (siteRow.latencyInfo.ok && siteRow.latencyInfo.latencyMs <= 300 ? Theme.ok : Theme.warn)
                    : Theme.tx3
                font.pixelSize: Theme.fontCaption
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
            }

            Item {
                Layout.preferredWidth: 56
                Layout.preferredHeight: 40
                Layout.leftMargin: 6
                Layout.rightMargin: 4
                Layout.alignment: Qt.AlignVCenter

                MouseArea {
                    anchors.fill: parent
                    hoverEnabled: true
                    cursorShape: Qt.PointingHandCursor
                    acceptedButtons: Qt.AllButtons
                    onClicked: function(mouse) {
                        mouse.accepted = true
                        const next = !siteEnableSwitch.checked
                        siteEnableSwitch.checked = next
                        CoreBridge.setSiteEnabled(siteRow.siteKey, next)
                    }
                }

                AppleSwitch {
                    id: siteEnableSwitch
                    z: 1
                    anchors.centerIn: parent
                    trackWidth: 40
                    trackHeight: 24
                    checked: Boolean(siteRow.modelData.enabled)
                    onToggled: CoreBridge.setSiteEnabled(siteRow.siteKey, checked)
                }
            }

            Item {
                Layout.preferredWidth: 44
                Layout.preferredHeight: 32
                Layout.alignment: Qt.AlignVCenter

                IrisIcon {
                    anchors.centerIn: parent
                    name: "check"
                    size: 16
                    color: Theme.accent
                    visible: siteRow.isDefault
                }

                Text {
                    anchors.centerIn: parent
                    text: "切换"
                    color: Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    font.weight: Font.Medium
                    visible: !siteRow.isDefault
                }
            }
        }
    }
}
