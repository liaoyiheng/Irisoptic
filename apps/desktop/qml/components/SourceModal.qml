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

    FileDialog {
        id: configFileDialog
        title: "选择 TVBox 配置文件"
        nameFilters: ["JSON 配置文件 (*.json)", "所有文件 (*)"]
        onAccepted: {
            var path = selectedFile.toString()
            importTabView.filePathText = path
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

                    SourceSitesTab {
                        backdropSource: modalRoot.backdropSource
                        currentRepoName: modalRoot.currentRepoName
                        defaultSiteKey: modalRoot.defaultSiteKey
                        siteLatencies: modalRoot.siteLatencies
                        benchmarking: modalRoot.benchmarking
                        statusNotice: modalRoot.statusNotice
                        localError: modalRoot.localError
                        packUpdating: modalRoot.packUpdating
                        siteSearchQuery: modalRoot.siteSearchQuery
                        onlyEnabledSites: modalRoot.onlyEnabledSites
                        allActiveSites: modalRoot.allActiveSites
                        filteredSites: modalRoot.filteredSites
                        sourcePack: modalRoot.sourcePack
                        sourcePackInstalled: modalRoot.sourcePackInstalled
                        onSiteSearchQueryChanged: modalRoot.siteSearchQuery = siteSearchQuery
                        onOnlyEnabledSitesChanged: modalRoot.onlyEnabledSites = onlyEnabledSites
                        onOpenImportTabRequested: modalRoot.activeTab = "import"
                        onCheckPackUpdateRequested: {
                            modalRoot.localError = ""
                            modalRoot.packUpdating = true
                            CoreBridge.checkSourcePackUpdateAsync()
                        }
                        onSwitchRepoRequested: function(repoId, repoTitle) {
                            if (CoreBridge.switchConfigRepo(repoId)) {
                                modalRoot.localError = ""
                                modalRoot.currentRepoName = repoTitle
                                modalRoot.statusNotice = "已切换至「" + repoTitle + "」"
                                modalRoot.repoSwitched(repoId, repoTitle)
                            } else {
                                modalRoot.localError = CoreBridge.lastError.length > 0 ? CoreBridge.lastError : "切换配置仓失败"
                            }
                        }
                        onLoadSampleConfigRequested: modalRoot.finishImport(
                            CoreBridge.importConfigFile(CoreBridge.sampleConfigPath),
                            "示例配置仓"
                        )
                        onDefaultSiteClicked: function(siteKey, siteName) {
                            if (modalRoot.defaultSiteKey !== siteKey) {
                                modalRoot.defaultSiteKey = siteKey
                                modalRoot.defaultSiteSelected(siteKey, siteName)
                            }
                        }
                    }

                    SourceImportTab {
                        id: importTabView
                        backdropSource: modalRoot.backdropSource
                        importingRemote: modalRoot.importingRemote
                        localError: modalRoot.localError
                        onLoadSampleConfigRequested: modalRoot.finishImport(
                            CoreBridge.importConfigFile(CoreBridge.sampleConfigPath),
                            "示例配置仓"
                        )
                        onChooseLocalFileRequested: configFileDialog.open()
                        onImportPathRequested: function(rawPath) { modalRoot.importFromPath(rawPath) }
                        onImportTextRequested: function(rawText) { modalRoot.importFromText(rawText) }
                    }

                    SourceParsersTab {
                        Layout.leftMargin: 24
                        Layout.rightMargin: 24
                        backdropSource: modalRoot.backdropSource
                        activeParserId: modalRoot.activeParserId
                        model: modalRoot.effectiveParsers
                        onParserSelected: function(parserId, parserName) {
                            modalRoot.parserSelected(parserId, parserName)
                        }
                    }
                }
            }
        }
    }
}
