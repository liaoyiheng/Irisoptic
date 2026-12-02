pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Player 1.0
import Irisoptic.Desktop

Item {
    id: settingsPage

    property Item backdropSource: null
    property string mpvVersion: ""
    property string selectedCategory: "general"
    property bool sourceManagerAvailable: false

    // Persisted desktop settings
    property bool hwdecEnabled: true
    property bool autoSkipIntroOutro: true
    property bool autoPlayNext: true
    property bool defaultDanmakuEnabled: true

    // Backup / Restore UI state
    property bool backupDrawerOpen: false
    property bool restoreOverwrite: true
    property string backupStatusText: ""
    property color backupStatusTone: Theme.tx2

    // TMDB configuration UI state
    property bool showTmdbKey: false
    property bool tmdbTesting: false
    property string tmdbTestStatus: ""
    property string tmdbTestMessage: ""
    property int tmdbTestLatencyMs: -1

    signal sourceManagerRequested()

    readonly property int categoryIndex: {
        for (var i = 0; i < categories.length; ++i) {
            if (categories[i].key === selectedCategory) return i
        }
        return 0
    }

    readonly property int recommendationIndex: {
        var idx = recommendationModes.findIndex(function(mode) { return mode.key === activeRecMode })
        return idx >= 0 ? idx : 0
    }

    readonly property string activeRecMode: {
        var mode = String(CoreBridge.homeRecommendMode || "tmdb").toLowerCase()
        return mode === "off" ? "off" : "tmdb"
    }

    readonly property var categories: [
        { key: "general", label: "常规与播放" },
        { key: "accounts", label: "安全凭据与网盘" },
        { key: "runtime", label: "运行环境" }
    ]

    readonly property var recommendationModes: [
        { key: "tmdb", label: "TMDB 放映室", description: "放映室展示 TMDB 全球趋势、院线热映与高分片单，点击查看完整作品档案" },
        { key: "off", label: "关闭", description: "隐藏放映室推荐画册，仅保留继续观看" }
    ]

    readonly property var tmdbRegionPresets: [
        { code: "CN", label: "CN 中国大陆" },
        { code: "HK", label: "HK 中国香港" },
        { code: "TW", label: "TW 中国台湾" },
        { code: "US", label: "US 美国" },
        { code: "JP", label: "JP 日本" },
        { code: "KR", label: "KR 韩国" },
        { code: "GB", label: "GB 英国" },
        { code: "ALL", label: "ALL 全球" }
    ]

    readonly property var runtimeRows: [
        { label: "Rust 核心 (iris-core)", value: CoreBridge.coreVersion || "未知", tone: Theme.tx2 },
        { label: "播放器内核 (libmpv)", value: settingsPage.mpvVersion || "未就绪", tone: Theme.tx2 },
        { label: "平台运行时", value: "windows-desktop (JS / HTTP 站点原生执行)", tone: Theme.tx2 },
        { label: "原生 HDR 输出 (gpu-next / D3D11)",
          value: HdrPlayerController.hdrModeSupported ? "支持" : "不可用",
          tone: HdrPlayerController.hdrModeSupported ? Theme.ok : Theme.warn },
        { label: "Windows 媒体控制 (SMTC)",
          value: CoreBridge.smtcReady ? "已连接" : "未连接",
          tone: CoreBridge.smtcReady ? Theme.ok : Theme.tx3 }
    ]

    TextEdit {
        id: clipboardHelper
        visible: false
    }

    function invokeHostToast(host: var, msg: string): void {
        if (host && typeof host["showToast"] === "function") host["showToast"](msg)
    }

    function notifyHost(msg) {
        invokeHostToast(Window.window, String(msg || ""))
    }

    function readBoolSetting(key, defaultBool) {
        var defStr = defaultBool ? "true" : "false"
        var val = String(CoreBridge.getSetting(key, defStr) || defStr).toLowerCase()
        return val === "true" || val === "1"
    }

    function writeBoolSetting(key, val) {
        CoreBridge.setSetting(key, val ? "true" : "false")
    }

    function applyTmdbConfigToForm(cfg) {
        var c = cfg || ({})
        tmdbApiKeyInput.text = String(c.api_key || "")
        var reg = String(c.region || "CN").trim().toUpperCase()
        tmdbRegionInput.text = reg.length > 0 ? reg : "CN"
        tmdbApiBaseInput.text = String(c.api_base_url || "")
        tmdbImageBaseInput.text = String(c.image_base_url || "")
    }

    function currentTmdbFormConfig() {
        var reg = String(tmdbRegionInput.text || "").trim().toUpperCase()
        if (reg.length === 0) reg = "CN"
        return {
            api_key: String(tmdbApiKeyInput.text || "").trim(),
            region: reg,
            language: "zh-CN",
            api_base_url: String(tmdbApiBaseInput.text || "").trim(),
            image_base_url: String(tmdbImageBaseInput.text || "").trim()
        }
    }

    function loadPersistedSettings() {
        var savedDark = CoreBridge.getSetting("desktop_dark_mode", "")
        if (savedDark === "true" || savedDark === "false") {
            Theme.darkMode = (savedDark === "true")
        }
        hwdecEnabled = readBoolSetting("desktop_hwdec_enabled", true)
        autoSkipIntroOutro = readBoolSetting("desktop_auto_skip_intro_outro", true)
        autoPlayNext = readBoolSetting("desktop_auto_play_next", true)
        defaultDanmakuEnabled = readBoolSetting("desktop_danmaku_enabled", true)
        applyTmdbConfigToForm(CoreBridge.getTmdbConfig())
    }

    function openTmdbSection() {
        selectedCategory = "general"
        Qt.callLater(function() {
            var maxY = Math.max(0, setScroll.contentHeight - setScroll.height)
            var targetY = Math.max(0, settingsColumn.y + tmdbSection.y - 16)
            setScroll.contentY = Math.min(maxY, targetY)
        })
    }

    function openAccountsTab() {
        selectedCategory = "accounts"
    }

    function openRuntimeTab() {
        selectedCategory = "runtime"
    }

    function exportBackupToClipboard() {
        var json = CoreBridge.exportBackupJson()
        if (json && json.length > 0) {
            clipboardHelper.text = json
            clipboardHelper.selectAll()
            clipboardHelper.copy()
            backupJsonInput.text = json
            backupStatusTone = Theme.ok
            backupStatusText = "已导出脱敏备份 JSON（" + json.length + " 字节），已自动复制到剪贴板。"
            notifyHost("已导出备份 JSON 到剪贴板")
        } else {
            backupStatusTone = Theme.err
            backupStatusText = "导出失败：" + (CoreBridge.lastError || "未知错误")
        }
    }

    function restoreBackupFromText(rawText) {
        var trimmed = String(rawText || "").trim()
        if (trimmed.length === 0) {
            backupStatusTone = Theme.warn
            backupStatusText = "请先粘贴备份 JSON 内容，或点击「从剪贴板恢复」。"
            return
        }
        var res = CoreBridge.restoreBackupJson(trimmed, restoreOverwrite)
        if (res && res.ok) {
            var favs = Number(res.favorites_restored || 0)
            var hist = Number(res.history_restored || 0)
            var search = Number(res.search_history_restored || 0)
            backupStatusTone = Theme.ok
            backupStatusText = "恢复成功：收藏 " + favs + " 条 · 观看记录 " + hist + " 条 · 搜索记录 " + search + " 条。"
            notifyHost("本地备份已恢复")
        } else {
            backupStatusTone = Theme.err
            backupStatusText = "恢复失败：" + String((res && res.error) || CoreBridge.lastError || "JSON 格式无效")
        }
    }

    function restoreBackupFromClipboard() {
        clipboardHelper.text = ""
        clipboardHelper.paste()
        var pasted = String(clipboardHelper.text || "")
        if (pasted.trim().length > 0) {
            backupJsonInput.text = pasted
        }
        restoreBackupFromText(pasted)
    }

    Component.onCompleted: loadPersistedSettings()
    onSelectedCategoryChanged: setScroll.contentY = 0

    Connections {
        target: CoreBridge
        function onTmdbConnectionTested(ok, result, error) {
            settingsPage.tmdbTesting = false
            var res = result || ({})
            var passed = ok && Boolean(res.ok)
            settingsPage.tmdbTestStatus = passed ? "ok" : "err"
            settingsPage.tmdbTestLatencyMs = (res.latency_ms !== undefined && res.latency_ms !== null)
                ? Number(res.latency_ms)
                : -1
            if (passed) {
                settingsPage.tmdbTestMessage = String(res.message || "TMDB 连接正常")
            } else {
                settingsPage.tmdbTestMessage = String(res.message || error || "TMDB 连接失败")
            }
        }
    }

    Flickable {
        id: setScroll
        width: Math.min(1092, parent.width)
        anchors { horizontalCenter: parent.horizontalCenter; top: parent.top; bottom: parent.bottom }
        contentWidth: width
        contentHeight: settingsColumn.y + settingsColumn.implicitHeight + 40
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: CatalogScrollBar {}

        ColumnLayout {
            id: settingsColumn
            x: Math.max(0, Math.round((setScroll.width - width) / 2))
            y: 28
            width: Math.min(1060, setScroll.width)
            spacing: 20

            // Page Title + Top Action Pill
            RowLayout {
                Layout.fillWidth: true
                spacing: 12

                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 2

                    Text {
                        Layout.fillWidth: true
                        text: "偏好设置"
                        color: Theme.tx
                        font.pixelSize: Theme.fontPageTitle
                        font.weight: Font.Bold
                        font.letterSpacing: -0.4
                    }

                    Text {
                        Layout.fillWidth: true
                        text: "界面外观、TMDB 影库配置、播放器解码、网盘凭证与运行环境"
                        color: Theme.tx3
                        font.pixelSize: Theme.fontCaption
                        elide: Text.ElideRight
                    }
                }

                CinemaPillButton {
                    visible: settingsPage.sourceManagerAvailable
                    variant: "glass"
                    buttonHeight: 34
                    fontSize: Theme.fontLabel
                    backdropSource: settingsPage.backdropSource
                    iconName: "hdd"
                    iconSize: 14
                    text: "管理多仓与站源"
                    onClicked: settingsPage.sourceManagerRequested()
                }
            }

            // Streamlined Sub-tab Selector
            Item {
                id: subTabBar
                Layout.fillWidth: true
                Layout.preferredHeight: 36

                Rectangle {
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                    height: 1
                    color: Theme.line
                }

                Row {
                    id: segmentRow
                    anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
                    spacing: 28

                    Repeater {
                        id: segmentRepeater
                        model: settingsPage.categories
                        delegate: Button {
                            id: segment
                            required property var modelData
                            readonly property bool selected: settingsPage.selectedCategory === modelData.key

                            height: subTabBar.height
                            text: modelData.label
                            padding: 0
                            leftPadding: 2
                            rightPadding: 2
                            Accessible.checkable: true
                            Accessible.checked: selected
                            hoverEnabled: true
                            onClicked: settingsPage.selectedCategory = modelData.key
                            HoverHandler { cursorShape: Qt.PointingHandCursor }
                            PressScale { pressed: segment.down }

                            background: null
                            contentItem: Text {
                                text: segment.text
                                color: segment.selected ? Theme.tx : (segment.hovered ? Theme.tx : Theme.tx3)
                                font.pixelSize: Theme.fontBody
                                font.weight: segment.selected ? Font.DemiBold : Font.Medium
                                verticalAlignment: Text.AlignVCenter

                                Behavior on color {
                                    ColorAnimation {
                                        duration: Motion.reduced ? 0 : Theme.durFastMs
                                        easing.type: Easing.BezierSpline
                                        easing.bezierCurve: Theme.easeAppleCurve
                                    }
                                }
                            }

                            Rectangle {
                                visible: segment.modelData.key === "runtime" && CoreBridge.appUpdateAvailable
                                anchors { top: parent.top; topMargin: 7; right: parent.right; rightMargin: -8 }
                                width: 6
                                height: 6
                                radius: 3
                                color: Theme.err
                            }
                        }
                    }
                }

                PrismBar {
                    id: subTabPrism
                    readonly property Item activeTab: (settingsPage.categoryIndex >= 0 && settingsPage.categoryIndex < segmentRepeater.count)
                        ? segmentRepeater.itemAt(settingsPage.categoryIndex)
                        : null
                    visible: activeTab !== null
                    x: activeTab ? activeTab.x : 0
                    y: subTabBar.height - 2
                    width: activeTab ? activeTab.width : 0
                    height: 2
                    progress: 1.0
                    glowing: false

                    Behavior on x {
                        enabled: subTabPrism.activeTab !== null && !Motion.reduced
                        SpringAnimation { spring: 5.4; damping: 0.33; epsilon: 0.5 }
                    }
                    Behavior on width {
                        enabled: subTabPrism.activeTab !== null && !Motion.reduced
                        SpringAnimation { spring: 5.4; damping: 0.33; epsilon: 0.5 }
                    }
                }
            }

            // Tab 1: General + Playback + Backup/Restore (Hairline-grouped 1060px workbench)
            ColumnLayout {
                visible: settingsPage.selectedCategory === "general"
                Layout.fillWidth: true
                spacing: 24

                // Section 1: Appearance & Home Recommendation
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 0

                    HairlineSectionHeader {
                        Layout.fillWidth: true
                        title: "外观与放映室推荐"
                        subtitle: "主题材质与首页默认内容源"
                        showBottomLine: true
                    }

                    CompactSettingRow {
                        Layout.fillWidth: true
                        title: "外观主题"
                        subtitle: "在深色光学影院与浅色陶瓷工作台之间即时切换"
                        trailingItem: Item {
                            Layout.preferredWidth: themeSegRow.implicitWidth + 8
                            Layout.preferredHeight: themeSegRow.implicitHeight + 8

                            Rectangle {
                                anchors.fill: parent
                                radius: height / 2
                                color: Theme.surfaceWell
                                border.width: 1
                                border.color: Theme.line
                            }

                            SlidingPill {
                                targetItem: Theme.darkMode ? darkThemeSeg : lightThemeSeg
                                color: Theme.priBg
                                radius: height / 2
                            }

                            Row {
                                id: themeSegRow
                                anchors.centerIn: parent
                                spacing: 4

                                Button {
                                    id: darkThemeSeg
                                    padding: 0
                                    leftPadding: 14
                                    rightPadding: 14
                                    topPadding: 5
                                    bottomPadding: 5
                                    hoverEnabled: true
                                    Accessible.role: Accessible.RadioButton
                                    Accessible.checked: Theme.darkMode
                                    Accessible.name: "深色影院"
                                    onClicked: {
                                        if (!Theme.darkMode) {
                                            Theme.darkMode = true
                                            settingsPage.notifyHost("已切换至深色影院主题")
                                        }
                                    }
                                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                                    background: Item { implicitHeight: 26 }
                                    contentItem: Row {
                                        id: darkSegContent
                                        spacing: 6
                                        PressScale { target: darkSegContent; pressed: darkThemeSeg.down; hoverScale: 1.02; pressScale: 0.96 }
                                        IrisIcon {
                                            anchors.verticalCenter: parent.verticalCenter
                                            name: "moon"
                                            size: 13
                                            color: Theme.darkMode ? Theme.priTx : (darkThemeSeg.hovered ? Theme.tx : Theme.tx3)
                                        }
                                        Text {
                                            anchors.verticalCenter: parent.verticalCenter
                                            text: "深色影院"
                                            color: Theme.darkMode ? Theme.priTx : (darkThemeSeg.hovered ? Theme.tx : Theme.tx3)
                                            font.pixelSize: Theme.fontLabel
                                            font.weight: Font.DemiBold
                                        }
                                    }
                                }

                                Button {
                                    id: lightThemeSeg
                                    padding: 0
                                    leftPadding: 14
                                    rightPadding: 14
                                    topPadding: 5
                                    bottomPadding: 5
                                    hoverEnabled: true
                                    Accessible.role: Accessible.RadioButton
                                    Accessible.checked: !Theme.darkMode
                                    Accessible.name: "浅色陶瓷"
                                    onClicked: {
                                        if (Theme.darkMode) {
                                            Theme.darkMode = false
                                            settingsPage.notifyHost("已切换至浅色陶瓷主题")
                                        }
                                    }
                                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                                    background: Item { implicitHeight: 26 }
                                    contentItem: Row {
                                        id: lightSegContent
                                        spacing: 6
                                        PressScale { target: lightSegContent; pressed: lightThemeSeg.down; hoverScale: 1.02; pressScale: 0.96 }
                                        IrisIcon {
                                            anchors.verticalCenter: parent.verticalCenter
                                            name: "sun"
                                            size: 13
                                            color: !Theme.darkMode ? Theme.priTx : (lightThemeSeg.hovered ? Theme.tx : Theme.tx3)
                                        }
                                        Text {
                                            anchors.verticalCenter: parent.verticalCenter
                                            text: "浅色陶瓷"
                                            color: !Theme.darkMode ? Theme.priTx : (lightThemeSeg.hovered ? Theme.tx : Theme.tx3)
                                            font.pixelSize: Theme.fontLabel
                                            font.weight: Font.DemiBold
                                        }
                                    }
                                }
                            }
                        }
                    }

                    CompactSettingRow {
                        Layout.fillWidth: true
                        showDivider: true
                        title: "默认推荐源"
                        subtitle: settingsPage.recommendationModes[settingsPage.recommendationIndex].description
                        trailingItem: CinemaPillButton {
                            variant: "glass"
                            buttonHeight: 32
                            fontSize: Theme.fontLabel
                            backdropSource: settingsPage.backdropSource
                            trailingIconName: "chevR"
                            text: settingsPage.recommendationModes[settingsPage.recommendationIndex].label
                            Accessible.name: "默认推荐源：" + settingsPage.recommendationModes[settingsPage.recommendationIndex].label
                            onClicked: {
                                var modes = settingsPage.recommendationModes
                                var nextMode = modes[(settingsPage.recommendationIndex + 1) % modes.length]
                                CoreBridge.setHomeRecommendMode(nextMode.key)
                                settingsPage.notifyHost("默认推荐源已切换为「" + nextMode.label + "」")
                            }
                        }
                    }
                }

                // Section 1.5: TMDB Data Source Configuration
                ColumnLayout {
                    id: tmdbSection
                    Layout.fillWidth: true
                    spacing: 0

                    HairlineSectionHeader {
                        Layout.fillWidth: true
                        title: "TMDB 影库数据源"
                        subtitle: "配置 TMDB API Key / Read Access Token、内容地区与自定义反代地址"
                        showBottomLine: true
                    }

                    // Row 1: API Key / Read Access Token
                    Item {
                        Layout.fillWidth: true
                        implicitHeight: Math.max(58, tmdbKeyRow.implicitHeight + 22)

                        RowLayout {
                            id: tmdbKeyRow
                            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
                            spacing: 16

                            ColumnLayout {
                                Layout.preferredWidth: 260
                                Layout.maximumWidth: 280
                                spacing: 2
                                Text {
                                    Layout.fillWidth: true
                                    text: "API Key / Read Access Token"
                                    color: Theme.tx
                                    font.pixelSize: Theme.fontBody
                                    font.weight: Font.Medium
                                    elide: Text.ElideRight
                                }
                                Text {
                                    Layout.fillWidth: true
                                    text: "自动识别 v3 API Key 与 v4 Bearer Token"
                                    color: Theme.tx3
                                    font.pixelSize: Theme.fontCaption
                                    elide: Text.ElideRight
                                }
                            }

                            StandardTextField {
                                id: tmdbApiKeyInput
                                Layout.fillWidth: true
                                echoMode: settingsPage.showTmdbKey ? TextInput.Normal : TextInput.Password
                                placeholderText: "粘贴 TMDB v3 API Key 或 v4 Read Access Token"
                                Accessible.name: "TMDB API Key 或 Read Access Token"
                            }

                            CinemaPillButton {
                                variant: "glass"
                                buttonHeight: 34
                                fontSize: Theme.fontLabel
                                backdropSource: settingsPage.backdropSource
                                iconName: settingsPage.showTmdbKey ? "eyeoff" : "eye"
                                iconSize: 14
                                text: settingsPage.showTmdbKey ? "隐藏" : "显示"
                                Accessible.name: settingsPage.showTmdbKey ? "隐藏密钥" : "显示密钥"
                                onClicked: settingsPage.showTmdbKey = !settingsPage.showTmdbKey
                            }
                        }

                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: 1
                            color: Theme.line
                        }
                    }

                    // Row 2: Region presets + editable 2-letter ISO code
                    Item {
                        Layout.fillWidth: true
                        implicitHeight: tmdbRegionCol.implicitHeight + 24

                        ColumnLayout {
                            id: tmdbRegionCol
                            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
                            spacing: 10

                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 16

                                ColumnLayout {
                                    Layout.fillWidth: true
                                    spacing: 2
                                    Text {
                                        Layout.fillWidth: true
                                        text: "内容地区（Region）"
                                        color: Theme.tx
                                        font.pixelSize: Theme.fontBody
                                        font.weight: Font.Medium
                                        elide: Text.ElideRight
                                    }
                                    Text {
                                        Layout.fillWidth: true
                                        text: "影响院线热映、即将上映与发行地区分级（两位 ISO 码，ALL 代表全球）"
                                        color: Theme.tx3
                                        font.pixelSize: Theme.fontCaption
                                        elide: Text.ElideRight
                                    }
                                }

                                StandardTextField {
                                    id: tmdbRegionInput
                                    Layout.preferredWidth: 88
                                    horizontalAlignment: TextInput.AlignHCenter
                                    maximumLength: 3
                                    placeholderText: "CN"
                                    text: "CN"
                                    Accessible.name: "TMDB 内容地区代码"
                                }
                            }

                            Flow {
                                id: tmdbRegionFlow
                                Layout.fillWidth: true
                                Layout.preferredHeight: implicitHeight
                                spacing: 8

                                readonly property string activeCode: {
                                    var code = String(tmdbRegionInput.text || "").trim().toUpperCase()
                                    return code.length > 0 ? code : "CN"
                                }

                                Repeater {
                                    model: settingsPage.tmdbRegionPresets
                                    delegate: Button {
                                        id: regChip
                                        required property var modelData
                                        readonly property bool selected: tmdbRegionFlow.activeCode === String(modelData.code)

                                        hoverEnabled: true
                                        padding: 0
                                        leftPadding: 12
                                        rightPadding: 12
                                        implicitWidth: regChipText.implicitWidth + 24
                                        implicitHeight: 28
                                        text: String(modelData.label)
                                        Accessible.role: Accessible.RadioButton
                                        Accessible.checked: selected
                                        Accessible.name: String(modelData.label)
                                        onClicked: tmdbRegionInput.text = String(modelData.code)
                                        HoverHandler { cursorShape: Qt.PointingHandCursor }
                                        PressScale { pressed: regChip.down; hoverScale: 1.02; pressScale: 0.97 }

                                        background: Rectangle {
                                            radius: height / 2
                                            color: regChip.selected ? Theme.priBg : (regChip.hovered ? Theme.fill : Theme.surfaceWell)
                                            border.width: 1
                                            border.color: regChip.selected ? Theme.priBg : Theme.line
                                        }
                                        contentItem: Text {
                                            id: regChipText
                                            text: regChip.text
                                            color: regChip.selected ? Theme.priTx : (regChip.hovered ? Theme.tx : Theme.tx2)
                                            font.pixelSize: Theme.fontCaption
                                            font.weight: regChip.selected ? Font.DemiBold : Font.Medium
                                            horizontalAlignment: Text.AlignHCenter
                                            verticalAlignment: Text.AlignVCenter
                                        }
                                    }
                                }
                            }
                        }

                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: 1
                            color: Theme.line
                        }
                    }

                    // Row 3: Custom API Proxy Base URL
                    Item {
                        Layout.fillWidth: true
                        implicitHeight: Math.max(58, tmdbApiBaseRow.implicitHeight + 22)

                        RowLayout {
                            id: tmdbApiBaseRow
                            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
                            spacing: 16

                            ColumnLayout {
                                Layout.preferredWidth: 260
                                Layout.maximumWidth: 280
                                spacing: 2
                                Text {
                                    Layout.fillWidth: true
                                    text: "API 反代地址"
                                    color: Theme.tx
                                    font.pixelSize: Theme.fontBody
                                    font.weight: Font.Medium
                                    elide: Text.ElideRight
                                }
                                Text {
                                    Layout.fillWidth: true
                                    text: "可选自定义 TMDB API 反代，留空走官方地址"
                                    color: Theme.tx3
                                    font.pixelSize: Theme.fontCaption
                                    elide: Text.ElideRight
                                }
                            }

                            StandardTextField {
                                id: tmdbApiBaseInput
                                Layout.fillWidth: true
                                placeholderText: "https://api.themoviedb.org/3（留空使用官方地址）"
                                Accessible.name: "TMDB API 反代地址"
                            }
                        }

                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: 1
                            color: Theme.line
                        }
                    }

                    // Row 4: Custom Image Proxy Base URL
                    Item {
                        Layout.fillWidth: true
                        implicitHeight: Math.max(58, tmdbImageBaseRow.implicitHeight + 22)

                        RowLayout {
                            id: tmdbImageBaseRow
                            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
                            spacing: 16

                            ColumnLayout {
                                Layout.preferredWidth: 260
                                Layout.maximumWidth: 280
                                spacing: 2
                                Text {
                                    Layout.fillWidth: true
                                    text: "图片反代地址"
                                    color: Theme.tx
                                    font.pixelSize: Theme.fontBody
                                    font.weight: Font.Medium
                                    elide: Text.ElideRight
                                }
                                Text {
                                    Layout.fillWidth: true
                                    text: "可选自定义海报与剧照 CDN 反代，留空走官方地址"
                                    color: Theme.tx3
                                    font.pixelSize: Theme.fontCaption
                                    elide: Text.ElideRight
                                }
                            }

                            StandardTextField {
                                id: tmdbImageBaseInput
                                Layout.fillWidth: true
                                placeholderText: "https://image.tmdb.org/t/p（留空使用官方地址）"
                                Accessible.name: "TMDB 图片反代地址"
                            }
                        }

                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: 1
                            color: Theme.line
                        }
                    }

                    // Row 5: Save & Connectivity Test actions + Status badge
                    Item {
                        Layout.fillWidth: true
                        implicitHeight: tmdbActionsRow.implicitHeight + 24

                        RowLayout {
                            id: tmdbActionsRow
                            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
                            spacing: 10

                            CinemaPillButton {
                                variant: "primary"
                                buttonHeight: 34
                                fontSize: Theme.fontLabel
                                iconName: "check"
                                iconSize: 13
                                text: "保存 TMDB 配置"
                                onClicked: {
                                    var cfg = settingsPage.currentTmdbFormConfig()
                                    if (CoreBridge.setTmdbConfig(cfg)) {
                                        settingsPage.applyTmdbConfigToForm(CoreBridge.getTmdbConfig())
                                        settingsPage.notifyHost("TMDB 配置已保存并应用")
                                    } else {
                                        settingsPage.notifyHost("保存 TMDB 配置失败：" + (CoreBridge.lastError || "未知错误"))
                                    }
                                }
                            }

                            CinemaPillButton {
                                variant: "glass"
                                buttonHeight: 34
                                fontSize: Theme.fontLabel
                                backdropSource: settingsPage.backdropSource
                                iconName: "globe"
                                iconSize: 13
                                enabled: !settingsPage.tmdbTesting
                                text: settingsPage.tmdbTesting ? "正在测试连接..." : "测试连通性"
                                onClicked: {
                                    settingsPage.tmdbTesting = true
                                    settingsPage.tmdbTestStatus = ""
                                    settingsPage.tmdbTestMessage = ""
                                    settingsPage.tmdbTestLatencyMs = -1
                                    CoreBridge.testTmdbConnectionAsync(settingsPage.currentTmdbFormConfig())
                                }
                            }

                            Rectangle {
                                visible: settingsPage.tmdbTestStatus.length > 0
                                Layout.fillWidth: true
                                implicitHeight: 32
                                radius: height / 2
                                color: settingsPage.tmdbTestStatus === "ok"
                                    ? Qt.alpha(Theme.ok, 0.14)
                                    : Qt.alpha(Theme.err, 0.14)
                                border.width: 1
                                border.color: settingsPage.tmdbTestStatus === "ok"
                                    ? Qt.alpha(Theme.ok, 0.42)
                                    : Qt.alpha(Theme.err, 0.42)

                                RowLayout {
                                    anchors { fill: parent; leftMargin: 12; rightMargin: 12 }
                                    spacing: 8

                                    Rectangle {
                                        width: 8
                                        height: 8
                                        radius: 4
                                        color: settingsPage.tmdbTestStatus === "ok" ? Theme.ok : Theme.err
                                    }

                                    Text {
                                        Layout.fillWidth: true
                                        text: settingsPage.tmdbTestMessage + (settingsPage.tmdbTestLatencyMs >= 0
                                            ? (" · " + settingsPage.tmdbTestLatencyMs + " ms")
                                            : "")
                                        color: settingsPage.tmdbTestStatus === "ok" ? Theme.ok : Theme.err
                                        font.pixelSize: Theme.fontCaption
                                        font.weight: Font.Medium
                                        font.features: ({ "tnum": 1 })
                                        elide: Text.ElideRight
                                    }
                                }
                            }

                            Item {
                                visible: settingsPage.tmdbTestStatus.length === 0
                                Layout.fillWidth: true
                            }
                        }

                        Rectangle {
                            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                            height: 1
                            color: Theme.line
                        }
                    }
                }

                // Section 2: Playback & Decoding
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 0

                    HairlineSectionHeader {
                        Layout.fillWidth: true
                        title: "播放与解码"
                        subtitle: "硬解管线、片头片尾跳过与弹幕默认行为"
                        showBottomLine: true
                    }

                    CompactSettingRow {
                        Layout.fillWidth: true
                        title: "硬件解码加速"
                        subtitle: "优先使用 GPU D3D11 / DXVA2 硬解，降低 CPU 占用"
                        trailingItem: AppleSwitch {
                            checked: settingsPage.hwdecEnabled
                            Accessible.name: "硬件解码加速"
                            onToggled: {
                                settingsPage.hwdecEnabled = checked
                                settingsPage.writeBoolSetting("desktop_hwdec_enabled", checked)
                            }
                        }
                    }

                    CompactSettingRow {
                        Layout.fillWidth: true
                        title: "自动跳过片头片尾"
                        subtitle: "按每部剧集保存的片头片尾标记自动跳转"
                        trailingItem: AppleSwitch {
                            checked: settingsPage.autoSkipIntroOutro
                            Accessible.name: "自动跳过片头片尾"
                            onToggled: {
                                settingsPage.autoSkipIntroOutro = checked
                                settingsPage.writeBoolSetting("desktop_auto_skip_intro_outro", checked)
                            }
                        }
                    }

                    CompactSettingRow {
                        Layout.fillWidth: true
                        title: "播完自动连播下一集"
                        subtitle: "当前分集播放结束后自动衔接下一分集"
                        trailingItem: AppleSwitch {
                            checked: settingsPage.autoPlayNext
                            Accessible.name: "播完自动连播下一集"
                            onToggled: {
                                settingsPage.autoPlayNext = checked
                                settingsPage.writeBoolSetting("desktop_auto_play_next", checked)
                            }
                        }
                    }

                    CompactSettingRow {
                        Layout.fillWidth: true
                        showDivider: true
                        title: "默认开启弹幕"
                        subtitle: "起播剧集时默认启用弹幕渲染图层"
                        trailingItem: AppleSwitch {
                            checked: settingsPage.defaultDanmakuEnabled
                            Accessible.name: "默认开启弹幕"
                            onToggled: {
                                settingsPage.defaultDanmakuEnabled = checked
                                settingsPage.writeBoolSetting("desktop_danmaku_enabled", checked)
                            }
                        }
                    }
                }

                // Section 3: Local Data Backup & Restore
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 0

                    HairlineSectionHeader {
                        Layout.fillWidth: true
                        title: "本地数据备份与恢复"
                        subtitle: "导出内容仅包含配置元数据、片单与观看进度，绝不包含系统凭据"
                        showBottomLine: true
                    }

                    CompactSettingRow {
                        Layout.fillWidth: true
                        showDivider: settingsPage.backupDrawerOpen || settingsPage.backupStatusText.length > 0
                        title: "脱敏数据导出与 JSON 恢复"
                        trailingItem: RowLayout {
                            spacing: 8
                            CinemaPillButton {
                                variant: "glass"
                                buttonHeight: 32
                                fontSize: Theme.fontLabel
                                backdropSource: settingsPage.backdropSource
                                iconName: "upload"
                                iconSize: 13
                                text: "导出到剪贴板"
                                onClicked: settingsPage.exportBackupToClipboard()
                            }
                            CinemaPillButton {
                                variant: "primary"
                                buttonHeight: 32
                                fontSize: Theme.fontLabel
                                iconName: "download"
                                iconSize: 13
                                text: "从剪贴板恢复"
                                onClicked: settingsPage.restoreBackupFromClipboard()
                            }
                            CinemaPillButton {
                                variant: "glass"
                                buttonHeight: 32
                                fontSize: Theme.fontLabel
                                backdropSource: settingsPage.backdropSource
                                active: settingsPage.backupDrawerOpen
                                text: settingsPage.backupDrawerOpen ? "收起 JSON" : "粘贴 JSON"
                                onClicked: settingsPage.backupDrawerOpen = !settingsPage.backupDrawerOpen
                            }
                        }
                    }

                    // Collapsible JSON Backup/Restore editor
                    ColumnLayout {
                        visible: settingsPage.backupDrawerOpen
                        Layout.fillWidth: true
                        Layout.topMargin: 12
                        Layout.bottomMargin: 8
                        spacing: 10

                        ScrollView {
                            Layout.fillWidth: true
                            Layout.preferredHeight: 140
                            background: Rectangle {
                                radius: Theme.radiusMd
                                color: Theme.surfaceWell
                                border.width: 1
                                border.color: backupJsonInput.activeFocus ? Theme.accentLine : Theme.line
                            }
                            TextArea {
                                id: backupJsonInput
                                padding: 10
                                placeholderText: "在此粘贴导出的脱敏备份 JSON 文本..."
                                color: Theme.tx
                                placeholderTextColor: Theme.tx3
                                font.pixelSize: Theme.fontCaption
                                font.family: "Consolas"
                                wrapMode: TextEdit.Wrap
                                selectByMouse: true
                            }
                        }

                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 12
                            Text {
                                text: "覆盖已有记录"
                                color: Theme.tx2
                                font.pixelSize: Theme.fontLabel
                            }
                            AppleSwitch {
                                checked: settingsPage.restoreOverwrite
                                Accessible.name: "覆盖已有记录"
                                onToggled: settingsPage.restoreOverwrite = checked
                            }
                            Item { Layout.fillWidth: true }
                            CinemaPillButton {
                                variant: "glass"
                                buttonHeight: 32
                                fontSize: Theme.fontLabel
                                backdropSource: settingsPage.backdropSource
                                text: "清空"
                                onClicked: {
                                    backupJsonInput.text = ""
                                    settingsPage.backupStatusText = ""
                                }
                            }
                            CinemaPillButton {
                                variant: "primary"
                                buttonHeight: 32
                                fontSize: Theme.fontLabel
                                iconName: "check"
                                iconSize: 13
                                text: "确认恢复 JSON"
                                onClicked: settingsPage.restoreBackupFromText(backupJsonInput.text)
                            }
                        }
                    }

                    Text {
                        visible: settingsPage.backupStatusText.length > 0
                        Layout.fillWidth: true
                        Layout.topMargin: 8
                        Layout.bottomMargin: 6
                        text: settingsPage.backupStatusText
                        color: settingsPage.backupStatusTone
                        font.pixelSize: Theme.fontCaption
                        wrapMode: Text.Wrap
                    }
                }
            }

            // Tab 2: Secure Credentials & Pan Accordion
            AccountSettingsPage {
                visible: settingsPage.selectedCategory === "accounts"
                Layout.fillWidth: true
                backdropSource: settingsPage.backdropSource
                onBackRequested: settingsPage.selectedCategory = "general"
            }

            // Tab 3: Runtime Environment & App Online Update
            ColumnLayout {
                visible: settingsPage.selectedCategory === "runtime"
                Layout.fillWidth: true
                spacing: 20

                AppUpdateSection {
                    Layout.fillWidth: true
                    backdropSource: settingsPage.backdropSource
                }

                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 0

                    HairlineSectionHeader {
                        Layout.fillWidth: true
                        title: "解码与运行环境"
                        subtitle: "当前桌面端核心引擎与系统接口状态"
                        showBottomLine: true
                    }

                    Repeater {
                        model: settingsPage.runtimeRows
                        delegate: CompactSettingRow {
                            id: runtimeRow
                            required property int index
                            required property var modelData
                            Layout.fillWidth: true
                            showDivider: runtimeRow.index < settingsPage.runtimeRows.length - 1
                            title: String(runtimeRow.modelData.label || "")
                            trailingItem: Text {
                                text: String(runtimeRow.modelData.value || "")
                                color: runtimeRow.modelData.tone || Theme.tx2
                                font.pixelSize: Theme.fontLabel
                                font.features: ({ "tnum": 1 })
                            }
                        }
                    }
                }
            }
        }
    }

    component CompactSettingRow: Item {
        id: rowRoot
        property string title: ""
        property string subtitle: ""
        property bool showDivider: true
        default property alias trailingItem: rowTrailing.data

        implicitWidth: 320
        implicitHeight: Math.max(50, rowContent.implicitHeight + 20)

        RowLayout {
            id: rowContent
            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 4; rightMargin: 4 }
            spacing: 16

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2

                Text {
                    Layout.fillWidth: true
                    text: rowRoot.title
                    color: Theme.tx
                    font.pixelSize: Theme.fontBody
                    font.weight: Font.Medium
                    elide: Text.ElideRight
                }

                Text {
                    visible: rowRoot.subtitle.length > 0
                    Layout.fillWidth: true
                    text: rowRoot.subtitle
                    color: Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    elide: Text.ElideRight
                }
            }

            RowLayout {
                id: rowTrailing
                spacing: 8
            }
        }

        Rectangle {
            visible: rowRoot.showDivider
            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
            height: 1
            color: Theme.line
        }
    }
}
