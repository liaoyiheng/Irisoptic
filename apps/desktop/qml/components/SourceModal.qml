pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import Irisoptic.Desktop
import Irisoptic.Core 1.0

Item {
    id: modalRoot

    property bool opened: false
    property Item backdropSource: null
    readonly property int tabIndex: activeTab === "sites" ? 0 : activeTab === "import" ? 1 : 2
    property string activeTab: "sites"
    property string currentRepoName: "当前配置"
    property string defaultSiteKey: ""
    property var siteLatencies: ({})
    property bool benchmarking: false
    property string statusNotice: ""
    property string localError: ""
    property bool importingRemote: false
    property bool packUpdating: false
    property string siteSearchQuery: ""
    property bool onlyEnabledSites: false

    readonly property var allActiveSites: CoreBridge.activeSites || []
    readonly property var filteredSites: {
        var list = allActiveSites || []
        var q = String(siteSearchQuery || "").trim().toLowerCase()
        var onlyOn = onlyEnabledSites
        if (q.length === 0 && !onlyOn) return list
        var out = []
        for (var i = 0; i < list.length; ++i) {
            var s = list[i] || {}
            if (onlyOn && !Boolean(s.enabled)) continue
            if (q.length > 0) {
                var nm = String(s.name || "").toLowerCase()
                var ky = String(s.key || "").toLowerCase()
                var pr = String(s.protocol || "").toLowerCase()
                if (nm.indexOf(q) < 0 && ky.indexOf(q) < 0 && pr.indexOf(q) < 0) continue
            }
            out.push(s)
        }
        return out
    }
    readonly property var sourcePack: CoreBridge.sourcePackStatus || ({})
    readonly property bool sourcePackInstalled: Boolean(sourcePack.installed)

    signal defaultSiteSelected(string siteKey, string siteName)
    signal configImported(int siteCount)
    signal repoSwitched(string configId, string repoName)
    signal benchmarkRequested()
    signal parserSelected(string parserId, string parserName)
    signal closed()

    readonly property var tabs: [
        { id: "sites", label: "当前仓站点" },
        { id: "import", label: "导入配置" },
        { id: "parsers", label: "解析器" }
    ]

    readonly property string activeParserId: String(CoreBridge.selectedParserId || "")

    readonly property var effectiveParsers: {
        var list = [{
            id: "",
            name: "自动优选（直链 + 内置嗅探）",
            type: "默认策略",
            note: "优先直连 HLS / MP4 / DASH，必要时依次尝试配置仓解析器与 WebView2 嗅探"
        }]
        var raw = CoreBridge.activeParsers || []
        for (var i = 0; i < raw.length; ++i) {
            var p = raw[i] || {}
            var pUrl = String(p.url || "")
            var pName = String(p.name || ("解析器 " + (i + 1)))
            var pId = String(p.id || pUrl || pName || ("parser_" + i))
            var rawType = (p.raw_type !== undefined && p.raw_type !== null) ? Number(p.raw_type)
                : ((p.type !== undefined && p.type !== null) ? Number(p.type) : -1)
            var typeLabel = rawType === 1 ? "Type 1 · JSON"
                : rawType === 0 ? "Type 0 · Web"
                : (rawType >= 0 ? ("Type " + rawType) : "配置仓解析")
            list.push({
                id: pId,
                name: pName,
                type: typeLabel,
                note: pUrl.length > 0 ? pUrl : "配置仓内置解析节点"
            })
        }
        return list
    }

    anchors.fill: parent
    visible: opened || sourceCard.visible || scrim.visible
    z: 100

    function openModal(initialTab) {
        if (initialTab && initialTab.length > 0) activeTab = initialTab
        localError = ""
        opened = true
        modalScope.forceActiveFocus()
    }

    function closeModal() {
        if (!opened) return
        opened = false
        closed()
    }

    function finishImport(ok, repoLabel) {
        if (!ok) {
            localError = CoreBridge.lastError.length > 0 ? CoreBridge.lastError : "配置导入失败，请检查格式或路径。"
            return
        }
        localError = ""
        if (repoLabel && repoLabel.length > 0) currentRepoName = repoLabel
        var count = CoreBridge.activeSites.length
        if (count > 0 && defaultSiteKey.length === 0) {
            defaultSiteKey = String(CoreBridge.activeSites[0].key || "")
        }
        statusNotice = "已导入并激活 " + count + " 个站点"
        activeTab = "sites"
        configImported(count)
    }

    function importFromPath(rawPath) {
        var trimmed = rawPath.trim()
        if (trimmed.length === 0) {
            localError = "请先输入远程配置 URL 或选择本地配置文件路径。"
            return
        }
        var lower = trimmed.toLowerCase()
        if (lower.indexOf("http://") === 0 || lower.indexOf("https://") === 0) {
            localError = ""
            importingRemote = true
            statusNotice = "正在拉取远程配置..."
            CoreBridge.importConfigUrlAsync(trimmed)
            return
        }
        finishImport(CoreBridge.importConfigFile(trimmed), "本地文件仓")
    }

    function importFromText(rawText) {
        var trimmed = rawText.trim()
        if (trimmed.length === 0) {
            localError = "请先粘贴 TVBox JSON 配置文本。"
            return
        }
        finishImport(CoreBridge.importConfigText("local://pasted.json", trimmed), "JSON 文本仓")
    }

    Connections {
        target: CoreBridge
        function onConfigImportFinished(ok, siteCount, error) {
            modalRoot.importingRemote = false
            if (!ok) {
                modalRoot.localError = error && error.length > 0 ? error : "远程配置拉取或解析失败。"
                modalRoot.statusNotice = ""
                return
            }
            modalRoot.localError = ""
            modalRoot.currentRepoName = modalRoot.sourcePackInstalled
                ? String(modalRoot.sourcePack.name || modalRoot.sourcePack.pack_id || "纯 JS 源包")
                : "远程配置仓"
            if (siteCount > 0 && CoreBridge.activeSites.length > 0) {
                modalRoot.defaultSiteKey = String(CoreBridge.activeSites[0].key || "")
            }
            modalRoot.statusNotice = "已拉取并激活 " + siteCount + " 个站点"
            modalRoot.activeTab = "sites"
            modalRoot.configImported(siteCount)
        }
        function onSourcePackOperationFinished(ok, status, error) {
            if (!modalRoot.packUpdating) return
            modalRoot.packUpdating = false
            if (ok) {
                modalRoot.localError = ""
                var name = String((status && (status.name || status.pack_id)) || "纯 JS 源包")
                var ver = (status && status.version) ? (" v" + String(status.version)) : ""
                var cnt = Number((status && status.enabled_site_count) || 0)
                modalRoot.statusNotice = "源包已就绪：" + name + ver + "（" + cnt + " 站点）"
            } else {
                modalRoot.localError = (error && error.length > 0) ? ("源包更新检查失败：" + error) : "源包更新检查失败"
            }
        }
        function onSitesBenchmarked(ok, results, error) {
            if (!ok) {
                modalRoot.localError = error && error.length > 0 ? ("测速失败：" + error) : "全站测速失败"
                return
            }
            modalRoot.localError = ""
            var okCount = 0
            var total = results ? results.length : 0
            for (var i = 0; i < total; ++i) {
                if (results[i] && results[i].ok) okCount++
            }
            modalRoot.statusNotice = "测速完成：" + okCount + " / " + total + " 可用"
        }
    }

    component SectionHeading: RowLayout {
        id: heading
        required property string icon
        required property string title
        spacing: 6
        IrisIcon { name: heading.icon; size: 14; color: Theme.tx3 }
        Text { text: heading.title; color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold }
    }

    FileDialog {
        id: configFileDialog
        title: "选择 TVBox 配置文件"
        nameFilters: ["JSON 配置文件 (*.json)", "所有文件 (*)"]
        onAccepted: {
            var path = selectedFile.toString()
            filePathField.text = path
            modalRoot.importFromPath(path)
        }
    }

    FocusScope {
        id: modalScope
        anchors.fill: parent
        Keys.onEscapePressed: modalRoot.closeModal()

        ModalScrim {
            id: scrim
            anchors.fill: parent
            shown: modalRoot.opened
            backdropSource: modalRoot.backdropSource
            onDismissed: modalRoot.closeModal()
        }

        SheetTransition {
            id: sourceCard
            anchors.centerIn: parent
            shown: modalRoot.opened
            width: Math.min(640, modalRoot.width * 0.92)
            height: Math.min(640, modalRoot.height * 0.82)

            GlassSurface {
                anchors.fill: parent
                backdropSource: modalRoot.backdropSource
                variant: "sheet"
                radius: Theme.radiusCard
            }

            MouseArea {
                anchors.fill: parent
                onWheel: function(wheel) { wheel.accepted = true }
            }

            ColumnLayout {
                anchors.fill: parent
                spacing: 0

                Item {
                    Layout.fillWidth: true
                    implicitHeight: headerCol.implicitHeight + 30

                    Rectangle {
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                        height: 1
                        color: Theme.line
                    }

                    ColumnLayout {
                        id: headerCol
                        anchors {
                            left: parent.left
                            right: parent.right
                            verticalCenter: parent.verticalCenter
                            leftMargin: 24
                            rightMargin: 24
                        }
                        spacing: 12

                        // Row 1: Title + Full Subtitle + Close Button
                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 12

                            ColumnLayout {
                                id: headerText
                                Layout.fillWidth: true
                                spacing: 3

                                Text {
                                    Layout.fillWidth: true
                                    text: "多仓与站源调度"
                                    color: Theme.tx
                                    font.pixelSize: Theme.fontModalTitle
                                    font.bold: true
                                    font.letterSpacing: -0.25
                                    elide: Text.ElideRight
                                }

                                Text {
                                    Layout.fillWidth: true
                                    text: "TVBoxOSC 多仓订阅 · 实时站源测速与智能切换"
                                    color: Theme.tx3
                                    font.pixelSize: Theme.fontCaption
                                    elide: Text.ElideRight
                                }
                            }

                            CinemaPillButton {
                                Layout.alignment: Qt.AlignTop
                                Accessible.name: "关闭多仓面板"
                                variant: "circle"
                                buttonHeight: 32
                                iconName: "x"
                                iconSize: 14
                                backdropSource: modalRoot.backdropSource
                                onClicked: modalRoot.closeModal()
                            }
                        }

                        // Row 2: Left 3-Segment Tabs + Right Benchmark Button
                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 10

                            Rectangle {
                                implicitHeight: 32
                                implicitWidth: segRow.implicitWidth + 6
                                radius: height / 2
                                color: Theme.surfaceWell
                                border.width: 1
                                border.color: Theme.line

                                SlidingPill {
                                    targetItem: tabButtons.count > modalRoot.tabIndex ? tabButtons.itemAt(modalRoot.tabIndex) : null
                                    color: Theme.priBg
                                }

                                Row {
                                    id: segRow
                                    anchors.centerIn: parent
                                    spacing: 2

                                    Repeater {
                                        id: tabButtons
                                        model: modalRoot.tabs
                                        delegate: Item {
                                            id: tabEntry
                                            required property var modelData
                                            readonly property bool on: modalRoot.activeTab === modelData.id
                                            height: 26
                                            width: segLbl.implicitWidth + 18

                                            Text {
                                                id: segLbl
                                                anchors.centerIn: parent
                                                text: tabEntry.modelData.label
                                                color: tabEntry.on ? Theme.priTx : (segArea.containsMouse ? Theme.tx : Theme.tx2)
                                                font.pixelSize: Theme.fontCaption
                                                font.weight: Font.Medium
                                            }

                                            MouseArea {
                                                id: segArea
                                                anchors.fill: parent
                                                hoverEnabled: true
                                                cursorShape: Qt.PointingHandCursor
                                                onClicked: {
                                                    modalRoot.activeTab = tabEntry.modelData.id
                                                    modalRoot.localError = ""
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Item { Layout.fillWidth: true }

                            CinemaPillButton {
                                id: benchmarkBtn
                                Accessible.name: "全站测速"
                                variant: "glass"
                                buttonHeight: 32
                                fontSize: Theme.fontCaption
                                leftPadding: 14
                                rightPadding: 14
                                iconName: "refresh"
                                iconSize: 14
                                text: modalRoot.benchmarking ? "测速中…" : "全站测速"
                                enabled: !modalRoot.benchmarking && modalRoot.allActiveSites.length > 0
                                backdropSource: modalRoot.backdropSource
                                onClicked: {
                                    modalRoot.localError = ""
                                    modalRoot.benchmarkRequested()
                                }
                            }
                        }
                    }
                }

                StackLayout {
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    currentIndex: modalRoot.tabIndex

                    // Tab 0: 当前仓站点
                    ColumnLayout {
                        spacing: 0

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
                            model: modalRoot.filteredSites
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
                                        backdropSource: modalRoot.backdropSource
                                        onClicked: modalRoot.activeTab = "import"
                                    }
                                }

                                Rectangle {
                                    visible: modalRoot.sourcePackInstalled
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
                                                    text: String(modalRoot.sourcePack.name || modalRoot.sourcePack.pack_id || "Irisoptic-Sources")
                                                    color: Theme.tx; font.pixelSize: Theme.fontCaption; font.weight: Font.DemiBold
                                                }

                                                Text {
                                                    text: (modalRoot.sourcePack.version ? ("v" + String(modalRoot.sourcePack.version) + " · ") : "")
                                                        + Number(modalRoot.sourcePack.enabled_site_count || 0) + " 个启用站源"
                                                    color: Theme.tx2; font.pixelSize: Theme.fontMicro
                                                    font.features: ({ "tnum": 1 })
                                                }
                                            }

                                            Text {
                                                visible: String(modalRoot.sourcePack.manifest_url || "").length > 0
                                                Layout.fillWidth: true
                                                text: String(modalRoot.sourcePack.manifest_url || "")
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
                                            enabled: !modalRoot.packUpdating
                                            text: modalRoot.packUpdating ? "检查中…" : "检查更新"
                                            backdropSource: modalRoot.backdropSource
                                            onClicked: {
                                                modalRoot.localError = ""
                                                modalRoot.packUpdating = true
                                                CoreBridge.checkSourcePackUpdateAsync()
                                            }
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
                                                if (CoreBridge.switchConfigRepo(repoRow.repoId)) {
                                                    modalRoot.localError = ""
                                                    modalRoot.currentRepoName = repoRow.repoTitle
                                                    modalRoot.statusNotice = "已切换至「" + repoRow.repoTitle + "」"
                                                    modalRoot.repoSwitched(repoRow.repoId, repoRow.repoTitle)
                                                } else {
                                                    modalRoot.localError = CoreBridge.lastError.length > 0 ? CoreBridge.lastError : "切换配置仓失败"
                                                }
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
                                    title: modalRoot.currentRepoName || "当前配置"
                                    subtitle: siteListView.count + " 个点播站"
                                        + (modalRoot.statusNotice ? " · " + modalRoot.statusNotice : "")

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
                                    SectionHeading { title: "活跃点播站源（" + modalRoot.filteredSites.length + " / " + modalRoot.allActiveSites.length + "）"; icon: "globe" }
                                    Item { Layout.fillWidth: true }
                                    Text {
                                        visible: modalRoot.localError.length > 0 || modalRoot.statusNotice.length > 0
                                        text: modalRoot.localError.length > 0 ? modalRoot.localError : modalRoot.statusNotice
                                        color: modalRoot.localError.length > 0 ? Theme.err : Theme.tx3
                                        font.pixelSize: Theme.fontCaption
                                        font.features: ({ "tnum": 1 })
                                    }
                                }

                                RowLayout {
                                    visible: modalRoot.allActiveSites.length > 0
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
                                            text: modalRoot.siteSearchQuery
                                            placeholderText: "搜索站点名称、Key 或协议…"
                                            color: Theme.tx
                                            placeholderTextColor: Theme.tx3
                                            font.pixelSize: Theme.fontCaption
                                            background: Item {}
                                            onTextEdited: modalRoot.siteSearchQuery = text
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
                                                onClicked: { modalRoot.siteSearchQuery = ""; siteSearchField.forceActiveFocus() }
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
                                                    readonly property bool active: modalRoot.onlyEnabledSites === modelData.onlyOn
                                                    implicitHeight: 30
                                                    implicitWidth: sfLbl.implicitWidth + 18
                                                    padding: 0
                                                    hoverEnabled: true
                                                    onClicked: modalRoot.onlyEnabledSites = sfBtn.modelData.onlyOn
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
                                visible: modalRoot.allActiveSites.length === 0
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
                                        onClicked: modalRoot.finishImport(CoreBridge.importConfigFile(CoreBridge.sampleConfigPath), "示例配置仓")
                                    }

                                    CinemaPillButton {
                                        variant: "glass"
                                        buttonHeight: 32
                                        fontSize: Theme.fontCaption
                                        text: "手动导入配置"
                                        backdropSource: modalRoot.backdropSource
                                        onClicked: modalRoot.activeTab = "import"
                                    }
                                }
                            }

                            footer: Item {
                                readonly property bool emptyMatch: modalRoot.allActiveSites.length > 0 && siteListView.count === 0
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
                                        backdropSource: modalRoot.backdropSource
                                        onClicked: {
                                            modalRoot.siteSearchQuery = ""
                                            modalRoot.onlyEnabledSites = false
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
                                readonly property bool isDefault: modalRoot.defaultSiteKey.length > 0
                                    ? modalRoot.defaultSiteKey === siteKey
                                    : (modalRoot.allActiveSites.length > 0 && String(modalRoot.allActiveSites[0].key || "") === siteKey)
                                readonly property var latencyInfo: (modalRoot.siteLatencies && siteKey.length > 0) ? (modalRoot.siteLatencies[siteKey] || null) : null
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
                                    return modalRoot.benchmarking ? "测速中" : "—"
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
                                onClicked: {
                                    if (modalRoot.defaultSiteKey !== siteRow.siteKey) {
                                        modalRoot.defaultSiteKey = siteRow.siteKey
                                        modalRoot.defaultSiteSelected(siteRow.siteKey, siteRow.siteName)
                                    }
                                }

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

                                // Isolated hotzone around AppleSwitch so toggling never triggers default-site switch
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

                    // Tab 1: 导入配置
                    Flickable {
                        clip: true
                        boundsBehavior: Flickable.StopAtBounds
                        contentWidth: width
                        contentHeight: importCol.implicitHeight + 40
                        ScrollBar.vertical: CatalogScrollBar {}

                        ColumnLayout {
                            id: importCol
                            anchors {
                                left: parent.left
                                right: parent.right
                                top: parent.top
                                margins: 24
                            }
                            spacing: 12

                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10

                                CinemaPillButton {
                                    variant: "primary"
                                    buttonHeight: 32
                                    fontSize: Theme.fontCaption
                                    leftPadding: 16
                                    rightPadding: 16
                                    text: "加载示例配置"
                                    enabled: CoreBridge.sampleConfigPath.length > 0
                                    onClicked: modalRoot.finishImport(CoreBridge.importConfigFile(CoreBridge.sampleConfigPath), "示例配置仓")
                                }

                                CinemaPillButton {
                                    variant: "glass"
                                    buttonHeight: 32
                                    fontSize: Theme.fontCaption
                                    leftPadding: 16
                                    rightPadding: 16
                                    text: "选择本地文件..."
                                    backdropSource: modalRoot.backdropSource
                                    onClicked: configFileDialog.open()
                                }

                                Item { Layout.fillWidth: true }
                            }

                            Text {
                                text: "远程配置 URL（支持 TVBox 配置或纯 JS 源包 manifest.json）或本地配置文件路径"
                                color: Theme.tx2
                                font.pixelSize: Theme.fontCaption
                            }

                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 8

                                TextField {
                                    id: filePathField
                                    Layout.fillWidth: true
                                    Layout.preferredHeight: 36
                                    leftPadding: 12
                                    rightPadding: 12
                                    topPadding: 0
                                    bottomPadding: 0
                                    verticalAlignment: TextInput.AlignVCenter
                                    enabled: !modalRoot.importingRemote
                                    placeholderText: "支持 TVBox 配置地址或纯 JS 源包 manifest.json 地址"
                                    color: Theme.tx
                                    placeholderTextColor: Theme.tx3
                                    font.pixelSize: Theme.fontCaption
                                    onAccepted: modalRoot.importFromPath(text)
                                    background: Rectangle {
                                        implicitHeight: 36
                                        radius: Theme.radiusMd
                                        color: Theme.surfaceWell
                                        border.width: 1
                                        border.color: filePathField.activeFocus ? Theme.accentLine : Theme.line
                                    }
                                }

                                CinemaPillButton {
                                    variant: "primary"
                                    buttonHeight: 36
                                    fontSize: Theme.fontCaption
                                    leftPadding: 18
                                    rightPadding: 18
                                    text: modalRoot.importingRemote ? "导入中..." : "导入并激活"
                                    enabled: !modalRoot.importingRemote
                                    onClicked: modalRoot.importFromPath(filePathField.text)
                                }
                            }

                            Text {
                                text: "或直接粘贴 TVBox JSON 配置文本"
                                color: Theme.tx2
                                font.pixelSize: Theme.fontCaption
                            }

                            Rectangle {
                                Layout.fillWidth: true
                                Layout.preferredHeight: 170
                                radius: Theme.radiusMd
                                color: Theme.surfaceWell
                                border.width: 1
                                border.color: jsonInput.activeFocus ? Theme.accentLine : Theme.line

                                ScrollView {
                                    anchors { fill: parent; margins: 4 }
                                    TextArea {
                                        id: jsonInput
                                        placeholderText: "{\"sites\":[{\"key\":\"cms\",\"name\":\"示例站点\",\"type\":1,\"api\":\"https://...\"}]}"
                                        color: Theme.tx
                                        placeholderTextColor: Theme.tx3
                                        font.pixelSize: Theme.fontCaption
                                        font.family: "Consolas"
                                        wrapMode: TextEdit.WrapAnywhere
                                        background: null
                                    }
                                }
                            }

                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10

                                Text {
                                    Layout.fillWidth: true
                                    visible: modalRoot.localError.length > 0
                                    text: modalRoot.localError
                                    color: Theme.err
                                    font.pixelSize: Theme.fontCaption
                                    wrapMode: Text.WordWrap
                                }

                                Item {
                                    Layout.fillWidth: true
                                    visible: modalRoot.localError.length === 0
                                }

                                CinemaPillButton {
                                    variant: "primary"
                                    buttonHeight: 36
                                    fontSize: Theme.fontCaption
                                    leftPadding: 20
                                    rightPadding: 20
                                    text: "导入 JSON 文本"
                                    onClicked: modalRoot.importFromText(jsonInput.text)
                                }
                            }
                        }
                    }

                    // Tab 2: 解析器
                    ListView {
                        id: parserListView
                        Layout.leftMargin: 24
                        Layout.rightMargin: 24
                        topMargin: 12
                        bottomMargin: 12
                        clip: true
                        boundsBehavior: Flickable.StopAtBounds
                        model: modalRoot.effectiveParsers
                        ScrollBar.vertical: CatalogScrollBar {}

                        delegate: HairlineRow {
                            id: parserRow
                            required property int index
                            required property var modelData
                            readonly property bool selected: modalRoot.activeParserId === String(modelData.id || "")

                            width: parserListView.width - 8
                            minHeight: 60
                            verticalPadding: 10
                            horizontalPadding: 10
                            highlighted: selected
                            title: String(modelData.name || "")
                            subtitle: String(modelData.type || "") + " · " + String(modelData.note || "")
                            showDivider: index < parserListView.count - 1
                            onClicked: modalRoot.parserSelected(String(parserRow.modelData.id || ""), String(parserRow.modelData.name || ""))

                            CinemaPillButton {
                                Layout.alignment: Qt.AlignVCenter
                                variant: parserRow.selected ? "primary" : "glass"
                                buttonHeight: 30
                                fontSize: Theme.fontCaption
                                leftPadding: 14
                                rightPadding: 14
                                text: parserRow.selected ? "默认" : "选用"
                                backdropSource: modalRoot.backdropSource
                                onClicked: modalRoot.parserSelected(String(parserRow.modelData.id || ""), String(parserRow.modelData.name || ""))
                            }
                        }
                    }
                }
            }
        }
    }
}
