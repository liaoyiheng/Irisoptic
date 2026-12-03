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

    function loadPersistedSettings() {
        var savedDark = CoreBridge.getSetting("desktop_dark_mode", "")
        if (savedDark === "true" || savedDark === "false") {
            Theme.darkMode = (savedDark === "true")
        }
        hwdecEnabled = readBoolSetting("desktop_hwdec_enabled", true)
        autoSkipIntroOutro = readBoolSetting("desktop_auto_skip_intro_outro", true)
        autoPlayNext = readBoolSetting("desktop_auto_play_next", true)
        defaultDanmakuEnabled = readBoolSetting("desktop_danmaku_enabled", true)
        tmdbSection.applyConfigToForm(CoreBridge.getTmdbConfig())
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

    Component.onCompleted: loadPersistedSettings()
    onSelectedCategoryChanged: setScroll.contentY = 0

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

            // Tab 1: General + Playback + Backup/Restore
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
                TmdbSettingsSection {
                    id: tmdbSection
                    Layout.fillWidth: true
                    backdropSource: settingsPage.backdropSource
                    onToastRequested: function(msg) { settingsPage.notifyHost(msg) }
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
                BackupRestoreSection {
                    Layout.fillWidth: true
                    backdropSource: settingsPage.backdropSource
                    onToastRequested: function(msg) { settingsPage.notifyHost(msg) }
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
}
