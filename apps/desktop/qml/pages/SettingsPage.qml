pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import Irisoptic.Desktop
import "../components"

Page {
    id: page
    required property var presenter
    required property var sources
    required property var telemetry
    required property var live
    required property bool preview
    property int section: 0
    property bool replaceBackup: false
    readonly property var shell: Window.window
    readonly property var sections: [
        {name: qsTr("外观与动效"), icon: "sun", color: "#E5A93C"},
        {name: qsTr("资料库"), icon: "layers", color: "#F25590"},
        {name: qsTr("点播源包"), icon: "search", color: "#1DB99C"},
        {name: qsTr("网盘与直播账号"), icon: "shield", color: "#D97706"},
        {name: qsTr("播放与本机"), icon: "play", color: "#F04A36"},
        {name: qsTr("电视源、投屏与备份"), icon: "tv", color: "#64748B"}
    ]

    function enter(targetSection) {
        select(Math.min(sections.length - 1, Math.max(0, targetSection || 0)))
        presenter.load(); sources.refresh(); telemetry.start(); live.refreshAccounts()
    }
    function select(index) { section = index; settingsScroll.contentY = 0 }
    function dismissDialog() {
        if (qr.visible) { qr.close(); return true }
        if (overwrite.visible) { overwrite.close(); return true }
        return false
    }
    function back() { return dismissDialog() }
    function nonempty(values) {
        const result = {}
        for (const key of Object.keys(values)) if (values[key].trim()) result[key] = values[key].trim()
        return result
    }
    function account(pan) { return presenter.accounts.find(row => (row.panId || row.pan) === pan) || ({}) }
    function isReady(acc) { return ["ready", "valid", "authorized"].includes(acc.status || acc.state) }
    function status(acc) {
        return ({ready: qsTr("已授权"), valid: qsTr("已授权"), authorized: qsTr("已授权"), expired: qsTr("已过期"), missing: qsTr("待授权")})[acc.status || acc.state] || qsTr("待授权")
    }
    function panSubtitle(acc, ready) {
        return ready ? (acc.accountRef || acc.label || qsTr("已授权")) : (acc.supportsQr ? qsTr("支持扫码登录 / 手动凭据") : (acc.manualHint || qsTr("需要授权后使用")))
    }
    function qrStatusText() {
        const st = live.qr.state || ""
        if (st === "failed" || st === "expired") return live.error || (st === "expired" ? qsTr("二维码已过期，请刷新") : qsTr("登录失败，请刷新二维码"))
        if (st === "waitingScan" && !!(live.qr.qrImage || "")) return qsTr("请使用哔哩哔哩 App 扫码")
        return ({pendingConfirm: qsTr("已扫码，请在手机上确认"), confirmed: qsTr("已登录"), success: qsTr("已登录"), authenticated: qsTr("已登录")})[st] || live.error || qsTr("正在获取二维码…")
    }

    background: null
    component InsetLabel: Label { color: Theme.textMuted; font.pixelSize: 12; font.bold: true; Layout.fillWidth: true; Layout.topMargin: 4 }
    component Input: LiquidGlassInput {
        property string savedValue: ""
        onSavedValueChanged: if (!activeFocus) text = savedValue
        Component.onCompleted: if (savedValue.length > 0 && !text.length) text = savedValue
        Layout.fillWidth: true; Accessible.name: placeholderText; selectByMouse: true
    }
    component StatusTag: Rectangle {
        id: tag
        property string label: ""
        property string tone: "info"
        readonly property color fg: tone === "ok" ? Theme.successFg : tone === "warn" ? Theme.warningFg : Theme.infoFg
        readonly property color bg: tone === "ok" ? Theme.successBg : tone === "warn" ? Theme.warningBg : Theme.infoBg
        implicitWidth: tagLbl.implicitWidth + 16; implicitHeight: 22; radius: 999; color: bg
        Label { id: tagLbl; anchors.centerIn: parent; text: tag.label; color: tag.fg; font.pixelSize: 11; font.bold: true }
    }
    component InsetGroup: LiquidGlassPanel {
        id: grp
        default property alias rows: grpCol.data
        tier: "inset"; radius: 16; shadow: false; clip: true
        Layout.fillWidth: true; implicitHeight: grpCol.implicitHeight
        ColumnLayout { id: grpCol; width: grp.width; spacing: 0 }
    }
    component InsetRow: Item {
        id: row
        property string iconName: ""
        property color iconColor: Theme.accentSolid
        property string title: ""
        property string subtitle: ""
        property bool showDivider: true
        property bool clickable: false
        default property alias trailing: trailBox.data
        signal clicked()
        Layout.fillWidth: true; implicitHeight: Math.max(54, rowLay.implicitHeight + 18)
        Rectangle {
            anchors.fill: parent
            color: row.clickable && rowHover.hovered ? Theme.cardHoverBg : "transparent"
            Behavior on color { ColorAnimation { duration: Theme.durFast } }
        }
        HoverHandler { id: rowHover }
        MouseArea { anchors.fill: parent; enabled: row.clickable; cursorShape: enabled ? Qt.PointingHandCursor : Qt.ArrowCursor; onClicked: row.clicked() }
        RowLayout {
            id: rowLay; anchors.fill: parent; anchors.leftMargin: 16; anchors.rightMargin: 16; spacing: 12
            Rectangle {
                visible: row.iconName.length > 0; radius: 8; color: row.iconColor; Layout.preferredWidth: 28; Layout.preferredHeight: 28; Layout.alignment: Qt.AlignVCenter
                IrisIcon { anchors.centerIn: parent; name: row.iconName; size: 14; color: "#FFFFFF" }
            }
            ColumnLayout {
                Layout.fillWidth: true; Layout.alignment: Qt.AlignVCenter; spacing: 2
                Label { Layout.fillWidth: true; text: row.title; color: Theme.textPrimary; font.pixelSize: 13; font.weight: Font.DemiBold; elide: Text.ElideRight; visible: text.length > 0 }
                Label { Layout.fillWidth: true; text: row.subtitle; color: Theme.textMuted; font.pixelSize: 12; wrapMode: Text.Wrap; visible: text.length > 0 }
            }
            RowLayout { id: trailBox; spacing: 6; Layout.alignment: Qt.AlignVCenter }
        }
        Rectangle { visible: row.showDivider; x: 54; y: parent.height - 1; width: Math.max(0, parent.width - 70); height: 1; color: Theme.borderSubtle }
    }
    component ToggleRow: InsetRow {
        id: tRow
        property alias checked: sw.checked
        property alias switchEnabled: sw.enabled
        signal switched(bool active)
        LiquidGlassSwitch { id: sw; onToggled: tRow.switched(sw.checked) }
    }

    RowLayout {
        anchors.fill: parent; spacing: 18
        LiquidGlassPanel {
            Layout.preferredWidth: 224; Layout.fillHeight: true; tier: "slab"; radius: 22
            ColumnLayout {
                anchors.fill: parent; anchors.margins: 12; spacing: 10
                RowLayout {
                    Layout.fillWidth: true; Layout.leftMargin: 4; Layout.topMargin: 2; spacing: 10
                    Image { Layout.preferredWidth: 26; Layout.preferredHeight: 26; source: Theme.brandIcon; asynchronous: true; cache: true; sourceSize: Qt.size(52, 52) }
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 1
                        Label { text: qsTr("设置中心"); color: Theme.textPrimary; font.pixelSize: 15; font.bold: true }
                        Label { text: qsTr("IRISOPTIC · WINDOWS"); color: Theme.textMuted; font.pixelSize: 10; font.bold: true }
                    }
                }
                ListView {
                    Layout.fillWidth: true; Layout.fillHeight: true; clip: true; spacing: 4
                    model: page.sections
                    delegate: AbstractButton {
                        id: navItem
                        required property int index
                        required property var modelData
                        readonly property bool active: page.section === index
                        width: ListView.view.width; height: 40; hoverEnabled: true
                        Accessible.name: modelData.name; onClicked: page.select(index)
                        background: Rectangle {
                            radius: 11; border.width: navItem.active ? 1 : 0; border.color: Theme.accentRim
                            color: navItem.active ? Theme.accentTint : (navItem.hovered ? Theme.cardHoverBg : "transparent")
                            Behavior on color { ColorAnimation { duration: Theme.durFast } }
                        }
                        contentItem: RowLayout {
                            anchors.fill: parent; anchors.leftMargin: 9; anchors.rightMargin: 9; spacing: 10
                            Rectangle {
                                Layout.preferredWidth: 24; Layout.preferredHeight: 24; radius: 7; color: navItem.modelData.color
                                IrisIcon { anchors.centerIn: parent; name: navItem.modelData.icon; size: 13; color: "#FFFFFF" }
                            }
                            Label {
                                Layout.fillWidth: true; text: navItem.modelData.name; elide: Text.ElideRight
                                font.pixelSize: 13; font.weight: navItem.active ? Font.DemiBold : Font.Medium
                                color: navItem.active ? Theme.accentFg : Theme.textPrimary
                            }
                        }
                    }
                }
            }
        }
        ColumnLayout {
            Layout.fillWidth: true; Layout.fillHeight: true; spacing: 12
            Label { Layout.fillWidth: true; text: page.sections[page.section].name; color: Theme.textPrimary; font.pixelSize: 24; font.bold: true }
            LiquidGlassPanel {
                id: feedbackPanel
                Layout.fillWidth: true; Layout.preferredHeight: feedback.implicitHeight + 16
                readonly property string problem: page.presenter.error || page.sources.error || page.telemetry.error || page.live.error
                readonly property string message: problem || page.presenter.notice
                visible: !!message && feedbackTimer.running; radius: 14; shadow: false; baseColor: problem ? Theme.errorBg : Theme.successBg
                onMessageChanged: if (message) feedbackTimer.restart(); else feedbackTimer.stop()
                function dismiss() { feedbackTimer.stop(); page.presenter.clearNotice() }
                Timer { id: feedbackTimer; interval: 4500; onTriggered: feedbackPanel.dismiss() }
                RowLayout {
                    id: feedback; anchors.fill: parent; anchors.margins: 8
                    Label { Layout.fillWidth: true; font.pixelSize: 12; wrapMode: Text.Wrap; color: feedbackPanel.problem ? Theme.errorFg : Theme.successFg; text: feedbackPanel.message }
                    LiquidGlassButton { variant: "orb"; compact: true; iconName: "close"; accessibleName: qsTr("关闭提示"); onClicked: feedbackPanel.dismiss() }
                }
            }
            Flickable {
                id: settingsScroll
                Layout.fillWidth: true; Layout.fillHeight: true; clip: true
                contentWidth: width; contentHeight: pane.height + 12
                ScrollBar.vertical: ScrollBar {}
                Loader { id: pane; width: Math.max(0, settingsScroll.width - 14); sourceComponent: [appearance, catalog, sourcePack, accounts, localPlayback, system][page.section] }
            }
        }
    }
    Component {
        id: appearance
        ColumnLayout {
            spacing: 14
            InsetLabel { text: qsTr("主题外观") }
            RowLayout {
                Layout.fillWidth: true; spacing: 12
                Repeater {
                    model: [true, false]
                    delegate: AbstractButton {
                        id: themeCard
                        required property bool modelData
                        readonly property bool isDark: modelData
                        readonly property bool selected: modelData === page.presenter.dark
                        Layout.fillWidth: true; Layout.preferredWidth: 1; Layout.preferredHeight: 126; padding: 10; hoverEnabled: true
                        scale: down && !Theme.reducedMotion ? 0.97 : 1.0
                        Behavior on scale { NumberAnimation { duration: Theme.durFast } }
                        Accessible.name: isDark ? qsTr("曜石深色") : qsTr("暖白毛玻璃")
                        onClicked: page.presenter.setDark(modelData)
                        background: Rectangle {
                            radius: 18; color: themeCard.selected ? Theme.accentTint : Theme.cardBg
                            border.width: themeCard.selected ? 2 : 1
                            border.color: themeCard.selected ? Theme.accentSolid : (themeCard.hovered ? Theme.borderDefault : Theme.borderSubtle)
                        }
                        contentItem: ColumnLayout {
                            spacing: 8
                            Rectangle {
                                Layout.fillWidth: true; Layout.preferredHeight: 76; radius: 11; color: themeCard.isDark ? "#0D0E14" : "#F4F3F0"
                                border.width: 1; border.color: themeCard.isDark ? Theme.white(0.12) : Theme.ink(0.09)
                                RowLayout {
                                    anchors.fill: parent; anchors.margins: 7; spacing: 6
                                    Rectangle { Layout.preferredWidth: 42; Layout.fillHeight: true; radius: 6; color: themeCard.isDark ? "#1C1E26" : "#E5E2DC"; Column { anchors.centerIn: parent; spacing: 5; Repeater { model: 3; delegate: Rectangle { width: 22; height: 4; radius: 2; color: themeCard.isDark ? "#525566" : "#B5AEA3" } } } }
                                    ColumnLayout {
                                        Layout.fillWidth: true; Layout.fillHeight: true; spacing: 5
                                        Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 11; radius: 4; color: themeCard.isDark ? "#232530" : "#E6E2DA" }
                                        Rectangle { Layout.fillWidth: true; Layout.fillHeight: true; radius: 6; gradient: Gradient { GradientStop { position: 0.0; color: themeCard.isDark ? "#7A5B26" : "#DFC59B" } GradientStop { position: 1.0; color: themeCard.isDark ? "#23242D" : "#E8E4DC" } } }
                                    }
                                }
                            }
                            RowLayout { Layout.fillWidth: true; Layout.leftMargin: 2; Layout.rightMargin: 2; Label { Layout.fillWidth: true; text: themeCard.isDark ? qsTr("曜石深色") : qsTr("暖白毛玻璃"); color: Theme.textPrimary; font.pixelSize: 13; font.weight: Font.DemiBold } StatusTag { label: themeCard.selected ? qsTr("使用中") : qsTr("切换"); tone: themeCard.selected ? "ok" : "info" } }
                        }
                    }
                }
            }
            InsetLabel { text: qsTr("交互与布局") }
            InsetGroup {
                ToggleRow { iconName: "sun"; iconColor: "#6366F1"; title: qsTr("减弱动态效果"); subtitle: qsTr("减弱窗口切换、抽屉与卡片弹性过渡"); checked: page.presenter.reducedMotion; onSwitched: active => page.presenter.setReducedMotion(active) }
                ToggleRow { iconName: "sidebar"; iconColor: "#E5A93C"; showDivider: false; title: qsTr("默认折叠侧边栏"); subtitle: qsTr("启动时保持左侧导航栏为紧凑图标模式"); checked: page.presenter.sideCollapsed; onSwitched: active => page.presenter.setSideCollapsed(active) }
            }
        }
    }
    Component {
        id: catalog
        ColumnLayout {
            spacing: 14
            RowLayout {
                Layout.fillWidth: true; InsetLabel { text: qsTr("TMDB 资料源（API 与图片地址独立配置）") }
                StatusTag { label: page.presenter.tmdb.configured ? qsTr("已配置凭据") : qsTr("等待配置凭据"); tone: page.presenter.tmdb.configured ? "ok" : "warn" }
            }
            InsetGroup {
                InsetRow {
                    iconName: "layers"; iconColor: "#F25590"; title: qsTr("API 与图片地址")
                    ColumnLayout { Layout.preferredWidth: 320; spacing: 6; Input { id: tmdbBase; savedValue: page.presenter.tmdb.apiBase || ""; placeholderText: page.presenter.tmdb.apiBase || qsTr("API Base") } Input { id: imageBase; savedValue: page.presenter.tmdb.imageBase || ""; placeholderText: page.presenter.tmdb.imageBase || qsTr("Image Base") } }
                }
                InsetRow {
                    iconName: "filter"; iconColor: "#8B5CF6"; title: qsTr("语言与发行地区")
                    RowLayout { Layout.preferredWidth: 320; spacing: 6; Input { id: language; savedValue: page.presenter.tmdb.language || ""; placeholderText: page.presenter.tmdb.language || qsTr("语言") } Input { id: region; savedValue: page.presenter.tmdb.region || ""; placeholderText: page.presenter.tmdb.region || qsTr("地区") } Input { id: watchRegion; savedValue: page.presenter.tmdb.watchRegion || ""; placeholderText: page.presenter.tmdb.watchRegion || qsTr("观看地区") } }
                }
                InsetRow {
                    iconName: "lock"; iconColor: "#E5A93C"; title: qsTr("API 凭据"); subtitle: qsTr("留空保持现有密钥不变")
                    ColumnLayout { Layout.preferredWidth: 320; spacing: 6; Input { id: apiKey; echoMode: TextInput.Password; placeholderText: "API Key" } Input { id: accessToken; echoMode: TextInput.Password; placeholderText: "Read Access Token" } }
                }
                InsetRow {
                    showDivider: false; title: qsTr("凭据操作")
                    BusyIndicator { running: page.presenter.tmdbBusy; visible: running; implicitWidth: 20; implicitHeight: 20 }
                    LiquidGlassButton { text: qsTr("保存 TMDB"); variant: "accent"; compact: true; enabled: !page.presenter.tmdbBusy; onClicked: { page.presenter.saveTmdb(page.nonempty({apiBase: tmdbBase.text, imageBase: imageBase.text, language: language.text, region: region.text, watchRegion: watchRegion.text, apiKey: apiKey.text, readAccessToken: accessToken.text})); apiKey.clear(); accessToken.clear() } }
                    LiquidGlassButton { text: qsTr("测试连接"); compact: true; enabled: !page.presenter.tmdbBusy; onClicked: page.presenter.testTmdb() }
                    LiquidGlassButton { text: qsTr("清除凭据"); variant: "danger"; compact: true; enabled: !page.presenter.tmdbBusy; onClicked: page.presenter.clearTmdb() }
                }
            }
            RowLayout {
                Layout.fillWidth: true; InsetLabel { text: qsTr("Bangumi 番剧资料源") }
                StatusTag { label: page.presenter.bangumi.hasToken ? qsTr("已配置令牌") : qsTr("支持匿名浏览"); tone: page.presenter.bangumi.hasToken ? "ok" : "info" }
            }
            InsetGroup {
                InsetRow {
                    iconName: "anime"; iconColor: "#F25590"; title: qsTr("镜像地址")
                    ColumnLayout { Layout.preferredWidth: 320; spacing: 6; Input { id: bangumiBase; savedValue: page.presenter.bangumi.apiBase || ""; placeholderText: page.presenter.bangumi.apiBase || qsTr("API Base") } Input { id: bangumiImage; savedValue: page.presenter.bangumi.imageBase || ""; placeholderText: page.presenter.bangumi.imageBase || qsTr("Image Base") } }
                }
                InsetRow {
                    iconName: "lock"; iconColor: "#EC4899"; showDivider: false; title: qsTr("访问令牌")
                    Input { id: bangumiToken; Layout.preferredWidth: 220; echoMode: TextInput.Password; placeholderText: qsTr("访问令牌") }
                    BusyIndicator { running: page.presenter.bangumiBusy; visible: running; implicitWidth: 20; implicitHeight: 20 }
                    LiquidGlassButton { text: qsTr("保存 Bangumi"); variant: "accent"; compact: true; enabled: !page.presenter.bangumiBusy; onClicked: { const bgm = page.nonempty({apiBase: bangumiBase.text, imageBase: bangumiImage.text, accessToken: bangumiToken.text}); if (!bangumiImage.text.trim() && page.presenter.bangumi.imageBase) bgm.imageBase = null; page.presenter.saveBangumi(bgm); bangumiToken.clear() } }
                }
            }
        }
    }
    Component {
        id: sourcePack
        ColumnLayout {
            spacing: 14
            RowLayout {
                Layout.fillWidth: true; InsetLabel { text: qsTr("单活动点播源包") }
                StatusTag { label: page.sources.pack.installed ? qsTr("版本 %1").arg(page.sources.pack.version || "—") : qsTr("未安装"); tone: page.sources.pack.installed ? "ok" : "warn" }
            }
            InsetGroup {
                InsetRow {
                    iconName: "search"; iconColor: "#1DB99C"; title: page.sources.pack.name || qsTr("暂无有效源包")
                    subtitle: page.sources.pack.installed ? qsTr("已激活 %1 个可用站点").arg((page.sources.pack.sites || []).length) : qsTr("安装订阅后可跨站找源")
                }
                InsetRow {
                    showDivider: false; title: qsTr("订阅地址")
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 8
                        Input {
                            id: packUrl; readonly property string subscriptionUrl: page.sources.pack.subscriptionUrl || ""
                            placeholderText: page.sources.pack.installed && !page.sources.pack.canCheckUpdate ? qsTr("未记录订阅地址，重填更新一次后可一键检查更新") : qsTr("源包订阅 URL")
                            function fillSubscriptionUrl() { if (subscriptionUrl && !text.trim()) text = subscriptionUrl }
                            onSubscriptionUrlChanged: fillSubscriptionUrl(); Component.onCompleted: fillSubscriptionUrl()
                        }
                        Flow {
                            Layout.fillWidth: true; spacing: 6
                            LiquidGlassButton { text: qsTr("安装或更新"); variant: "accent"; compact: true; enabled: !!packUrl.text.trim() && !page.sources.busy; onClicked: page.sources.install(packUrl.text) }
                            LiquidGlassButton { text: qsTr("检查更新"); compact: true; visible: !!page.sources.pack.installed && !!page.sources.pack.canCheckUpdate; enabled: !page.sources.busy; onClicked: page.sources.checkUpdate(false) }
                            LiquidGlassButton { text: qsTr("回滚"); compact: true; enabled: !!page.sources.pack.installed && !page.sources.busy; onClicked: page.sources.rollback() }
                            LiquidGlassButton { text: qsTr("卸载"); variant: "danger"; compact: true; enabled: !!page.sources.pack.installed && !page.sources.busy; onClicked: page.sources.uninstall() }
                            LiquidGlassButton { text: qsTr("安装离线样例"); compact: true; visible: page.preview; onClicked: page.sources.installFixture() }
                        }
                    }
                }
            }
            InsetLabel { text: qsTr("站点管理"); visible: sites.count > 0 }
            InsetGroup {
                visible: sites.count > 0
                ListView {
                    id: sites
                    Layout.fillWidth: true; Layout.preferredHeight: Math.min(count * 54, 324)
                    model: page.sources.pack.sites || []; clip: true; reuseItems: true; cacheBuffer: 130
                    ScrollBar.vertical: ScrollBar {}
                    delegate: ToggleRow {
                        id: siteRow
                        required property var modelData
                        required property int index
                        width: sites.width; showDivider: index < sites.count - 1; iconName: "drama"; iconColor: "#1DB99C"
                        title: modelData.name || modelData.siteKey || modelData.key || ""; subtitle: modelData.siteKey || modelData.key || ""
                        checked: siteRow.modelData.enabled ?? siteRow.modelData.irisMeta?.enabled ?? true
                        onSwitched: active => page.sources.setSiteEnabled(siteRow.modelData.siteKey || siteRow.modelData.key, active)
                    }
                }
            }
        }
    }

    Component {
        id: accounts
        ColumnLayout {
            spacing: 14
            InsetLabel { text: qsTr("网盘凭据与临时转存清理") }
            InsetGroup {
                Repeater {
                    model: page.presenter.pans
                    delegate: InsetRow {
                        id: panRow
                        required property var modelData
                        required property int index
                        readonly property string pan: modelData.panId || modelData.pan || modelData.id || String(modelData)
                        readonly property var accountState: page.account(pan)
                        readonly property bool ready: page.isReady(accountState)
                        showDivider: index < page.presenter.pans.length - 1; iconName: "folder"; iconColor: ready ? "#15803D" : "#475569"
                        title: modelData.name || pan; subtitle: page.panSubtitle(accountState, panRow.ready)
                        StatusTag { label: page.status(panRow.accountState); tone: panRow.ready ? "ok" : "warn" }
                        LiquidGlassButton { text: qsTr("授权"); compact: true; variant: "accent"; enabled: !page.presenter.panBusy; onClicked: page.sources.openAuth(panRow.pan) }
                        LiquidGlassButton { text: qsTr("验证"); compact: true; enabled: !page.presenter.panBusy; onClicked: page.presenter.panAction("verify", panRow.pan) }
                        LiquidGlassButton { text: qsTr("清除凭据"); compact: true; enabled: !page.presenter.panBusy; onClicked: page.presenter.panAction("delete_creds", panRow.pan) }
                        LiquidGlassButton { text: qsTr("清理临时转存"); compact: true; enabled: !!panRow.modelData.supportsCleanup && !page.presenter.panBusy; onClicked: page.presenter.panAction("cleanup_temp_copies", panRow.pan) }
                    }
                }
            }
            InsetLabel { text: qsTr("直播账号") }
            InsetGroup {
                InsetRow {
                    id: biliRow
                    readonly property var bilibili: page.live.accounts.find(row => row.platform === "bilibili")
                    showDivider: false; iconName: "live"; iconColor: "#FB7299"
                    title: bilibili?.displayName || qsTr("哔哩哔哩直播"); subtitle: qsTr("哔哩哔哩扫码登录解锁高画质；斗鱼、虎牙均已支持直播播放")
                    StatusTag { label: biliRow.bilibili ? qsTr("已登录") : qsTr("未登录"); tone: biliRow.bilibili ? "ok" : "info" }
                    LiquidGlassButton { text: qsTr("扫码登录"); variant: "accent"; compact: true; onClicked: { page.live.startQr(); qr.open() } }
                    LiquidGlassButton { text: qsTr("退出账号"); variant: "danger"; compact: true; visible: !!biliRow.bilibili; onClicked: page.live.clearAccount("bilibili") }
                }
            }
        }
    }

    Component {
        id: localPlayback
        ColumnLayout {
            spacing: 14
            InsetLabel { text: qsTr("播放引擎与行为") }
            InsetGroup {
                InsetRow { iconName: "play"; iconColor: "#F04A36"; title: qsTr("默认播放引擎"); subtitle: qsTr("硬件解码与音视频输出由桌面内核管理"); StatusTag { label: page.presenter.defaultEngine; tone: "ok" } }
                ToggleRow { iconName: "next"; iconColor: "#E5A93C"; title: qsTr("点播自动连播下一集"); subtitle: qsTr("当前集播完后自动加载并续播下一集"); switchEnabled: !!(page.shell && page.shell.playback); checked: !!(page.shell && page.shell.playback && page.shell.playback.autoNext); onSwitched: active => { if (page.shell && page.shell.playback) page.shell.playback.setAutoNext(active) } }
                ToggleRow { iconName: "stats"; iconColor: "#1DB99C"; showDivider: false; title: qsTr("常驻播放技术信息"); subtitle: qsTr("在播放器状态栏持续显示解码与网络状态"); checked: page.presenter.statsAlwaysOn; onSwitched: active => page.presenter.setStatsAlwaysOn(active) }
            }
            InsetLabel { text: qsTr("本机媒体") }
            InsetGroup {
                InsetRow { iconName: "folder"; iconColor: "#3B82F6"; showDivider: false; clickable: true; title: qsTr("打开本地视频"); subtitle: qsTr("选择本机视频或音频文件直接由桌面播放器播放"); onClicked: if (page.shell) page.shell.openLocalFileDialog(); LiquidGlassButton { text: qsTr("选择文件"); variant: "accent"; compact: true; onClicked: if (page.shell) page.shell.openLocalFileDialog() } }
            }
        }
    }

    Component {
        id: system
        ColumnLayout {
            spacing: 14
            InsetLabel { text: qsTr("IPTV 订阅源 · %1").arg(page.telemetry.sources.length) }
            InsetGroup {
                InsetRow {
                    id: tvAddRow
                    property bool pendingAdd: false
                    property string urlError: ""
                    Connections {
                        target: page.telemetry
                        function onChanged() {
                            if (!tvAddRow.pendingAdd) return
                            if (page.telemetry.error) tvAddRow.pendingAdd = false
                            else if (!page.telemetry.busy) { tvAddRow.pendingAdd = false; tvName.clear(); tvUrl.clear(); epgUrl.clear() }
                        }
                    }
                    iconName: "tv"; iconColor: "#1DB99C"; showDivider: page.telemetry.sources.length > 0; title: qsTr("添加订阅源")
                    ColumnLayout {
                        Layout.fillWidth: true; spacing: 6
                        RowLayout { Layout.fillWidth: true; spacing: 6; Input { id: tvName; Layout.preferredWidth: 140; placeholderText: qsTr("订阅名称") } Input { id: tvUrl; placeholderText: qsTr("播放列表 URL"); onTextEdited: tvAddRow.urlError = "" } }
                        RowLayout {
                            Layout.fillWidth: true; spacing: 6; Input { id: epgUrl; placeholderText: qsTr("节目单 URL（可选）"); onTextEdited: tvAddRow.urlError = "" }
                            LiquidGlassButton {
                                text: qsTr("添加并首次拉取"); variant: "accent"; compact: true; enabled: !!tvName.text.trim() && !!tvUrl.text.trim() && !page.telemetry.busy
                                onClicked: {
                                    const u = tvUrl.text.trim(), e = epgUrl.text.trim()
                                    if (!/^https?:\/\//i.test(u) || (e && !/^https?:\/\//i.test(e))) {
                                        tvAddRow.urlError = qsTr("请输入以 http:// 或 https:// 开头的有效地址")
                                        page.shell?.showToast(tvAddRow.urlError, "error"); return
                                    }
                                    tvAddRow.urlError = ""; tvAddRow.pendingAdd = true; page.telemetry.add(tvName.text, u, e)
                                }
                            }
                        }
                        Label { visible: !!tvAddRow.urlError; text: tvAddRow.urlError; color: Theme.errorFg; font.pixelSize: 11; wrapMode: Text.Wrap; Layout.fillWidth: true }
                    }
                }
                Repeater {
                    model: page.telemetry.sources
                    delegate: InsetRow {
                        id: tvRow; required property var modelData; required property int index
                        showDivider: index < page.telemetry.sources.length - 1; iconName: "tvChannel"; iconColor: "#0F9981"
                        title: modelData.name || qsTr("未命名订阅"); subtitle: modelData.url || ""
                        LiquidGlassButton { text: qsTr("刷新"); compact: true; enabled: !page.telemetry.busy; onClicked: page.telemetry.refresh(tvRow.modelData.sourceId) }
                        LiquidGlassButton { text: qsTr("移除订阅"); variant: "danger"; compact: true; onClicked: page.telemetry.remove(tvRow.modelData.sourceId) }
                    }
                }
            }
            InsetLabel { text: qsTr("桌面投屏接收") }
            InsetGroup { ToggleRow { iconName: "cast"; iconColor: "#F04A36"; showDivider: false; title: qsTr("监听局域网投屏"); subtitle: qsTr("开启后本机将作为 Irisoptic Desktop 接收端出现在局域网设备列表中"); checked: !!page.shell?.receiverOn; onSwitched: active => { if (page.shell) page.shell.cast.setReceiver(active) } } }
            InsetLabel { text: qsTr("本地 JSON 备份") }
            InsetGroup {
                ToggleRow { iconName: "shield"; iconColor: "#64748B"; title: qsTr("恢复时覆盖现有收藏与历史"); subtitle: qsTr("开启后将替换现有数据，关闭则与现有记录合并"); checked: page.replaceBackup; onSwitched: active => page.replaceBackup = active }
                InsetRow {
                    iconName: "download"; iconColor: "#3B82F6"; showDivider: false
                    title: qsTr("备份导出与恢复"); subtitle: qsTr("将收藏、观看历史与设置导出为 JSON 文件")
                    BusyIndicator { running: page.presenter.backupBusy; visible: running; implicitWidth: 20; implicitHeight: 20 }
                    LiquidGlassButton { text: qsTr("导出备份"); compact: true; enabled: !page.presenter.backupBusy; onClicked: saveFile.open() }
                    LiquidGlassButton { text: qsTr("恢复备份"); variant: "accent"; compact: true; enabled: !page.presenter.backupBusy; onClicked: readFile.open() }
                }
            }
        }
    }

    FileDialog { id: saveFile; title: qsTr("导出备份"); fileMode: FileDialog.SaveFile; defaultSuffix: "json"; nameFilters: [qsTr("JSON 备份 (*.json)")]; onAccepted: page.presenter.exportBackup(selectedFile) }
    FileDialog { id: readFile; title: qsTr("选择备份"); fileMode: FileDialog.OpenFile; nameFilters: [qsTr("JSON 备份 (*.json)")]; onAccepted: { if (page.replaceBackup) overwrite.open(); else page.presenter.restoreBackup(selectedFile, false) } }
    Dialog {
        id: overwrite; width: 390; title: qsTr("覆盖现有收藏与历史？"); anchors.centerIn: Overlay.overlay; modal: true; background: LiquidGlassPanel { tier: "slab"; radius: 22 }
        contentItem: ColumnLayout {
            spacing: 14
            Label { Layout.fillWidth: true; text: qsTr("此操作将使用备份文件替换当前收藏与观看历史。"); color: Theme.textSecondary; font.pixelSize: 13; wrapMode: Text.Wrap }
            RowLayout { Layout.alignment: Qt.AlignRight; spacing: 8; LiquidGlassButton { text: qsTr("取消"); compact: true; onClicked: overwrite.close() } LiquidGlassButton { text: qsTr("确认覆盖"); variant: "danger"; compact: true; onClicked: { overwrite.close(); page.presenter.restoreBackup(readFile.selectedFile, true) } } }
        }
    }
    Dialog {
        id: qr; title: qsTr("哔哩哔哩扫码登录"); anchors.centerIn: Overlay.overlay; modal: true; width: 335
        Overlay.modal: Rectangle { color: Qt.rgba(0.02, 0.03, 0.05, 0.68) }
        background: LiquidGlassPanel { tier: "slab"; radius: 22; baseColor: Theme.dark ? Qt.rgba(0.07, 0.08, 0.11, 0.96) : Qt.rgba(0.98, 0.98, 0.99, 0.97) }
        onClosed: page.live.cancelQr()
        Connections {
            target: page.live
            function onQrLoginSucceeded() { if (qr.visible) { qr.close(); page.shell?.showToast(qsTr("哔哩哔哩账号已登录"), "success") } }
        }
        contentItem: ColumnLayout {
            spacing: 12
            Image { source: qr.visible ? page.live.qr.qrImage || "" : ""; visible: status === Image.Ready; cache: false; smooth: false; asynchronous: true; sourceSize: Qt.size(360, 360); Layout.preferredWidth: 255; Layout.preferredHeight: 255; Layout.alignment: Qt.AlignHCenter }
            Label { Layout.fillWidth: true; font.pixelSize: 12; wrapMode: Text.Wrap; color: (["failed", "expired"].includes(page.live.qr.state || "") || !!page.live.error) ? Theme.errorFg : Theme.textMuted; text: page.qrStatusText() }
            RowLayout { Layout.alignment: Qt.AlignRight; spacing: 8; LiquidGlassButton { text: qsTr("刷新二维码"); compact: true; visible: ["expired", "failed"].includes(page.live.qr.state || "") || !!page.live.error; onClicked: page.live.startQr() } LiquidGlassButton { text: qsTr("关闭"); compact: true; onClicked: qr.close() } }
        }
    }
}
