pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Desktop

ColumnLayout {
    id: root

    property Item backdropSource: null
    property bool packBusy: false
    property string packFeedback: ""
    property color packFeedbackTone: Theme.tx2
    property string lastSyncedManifestUrl: ""
    property var panCapabilities: []
    property var panAccountsMap: ({})
    property var verifyResults: ({})
    property var panMessages: ({})
    property var panBusyMap: ({})
    property bool capsLoading: false
    property string expandedPanId: ""

    readonly property var defaultPanTemplates: [
        { id: "quark", name: "夸克网盘", supportsCleanup: false, fields: [{ key: "cookie", label: "Cookie", type: "password", required: true, placeholder: "粘贴夸克网盘 Cookie", helpText: "从 pan.quark.cn 请求头复制完整 Cookie，仅写入系统凭据库" }] },
        { id: "uc", name: "UC 网盘", supportsCleanup: false, fields: [{ key: "cookie", label: "Cookie", type: "password", required: true, placeholder: "粘贴 UC 网盘 Cookie", helpText: "从 drive.uc.cn 请求头复制完整 Cookie，仅写入系统凭据库" }] },
        { id: "aliyun", name: "阿里云盘", supportsCleanup: false, fields: [{ key: "refresh_token", label: "Refresh Token", type: "password", required: true, placeholder: "粘贴阿里云盘 refresh_token", helpText: "支持扫码自动获取，或粘贴阿里云盘 Web refresh_token" }] },
        { id: "baidu", name: "百度网盘", supportsCleanup: false, fields: [{ key: "cookie", label: "Cookie", type: "password", required: true, placeholder: "粘贴包含 BDUSS 与 STOKEN 的百度网盘 Cookie", helpText: "支持扫码自动获取，或粘贴包含 BDUSS 与 STOKEN 的百度网盘 Cookie" }] },
        { id: "p115", name: "115 网盘", supportsCleanup: false, fields: [{ key: "cookie", label: "Cookie", type: "password", required: true, placeholder: "粘贴包含 UID/CID/SEID 的 115 Cookie", helpText: "支持扫码自动获取，或粘贴包含 UID/CID/SEID 的 115 Cookie" }] },
        { id: "p189", name: "天翼云盘", supportsCleanup: false, fields: [{ key: "cookie", label: "Cookie", type: "password", required: false, placeholder: "可选：粘贴 cloud.189.cn Cookie", helpText: "支持扫码登录（推荐）；公开分享免登直链，也可手动粘贴 cloud.189.cn Cookie" }] },
        { id: "p123", name: "123 云盘", supportsCleanup: false, fields: [{ key: "passport", label: "手机号 / 邮箱", type: "text", required: false, placeholder: "输入 123 云盘手机号或邮箱", helpText: "填写 123 云盘手机号或邮箱，保存时自动登录换取 Token；公开分享也可免登播放" }, { key: "password", label: "密码", type: "password", required: false, placeholder: "输入登录密码", helpText: "" }, { key: "token", label: "Access Token（风控兜底）", type: "password", required: false, placeholder: "可选：触发风控时粘贴 Bearer Token", helpText: "若账号触发风控要求短信/微信验证，可从网页端登录后复制 Bearer Token 填入" }] },
        { id: "p139", name: "移动云盘", supportsCleanup: false, fields: [{ key: "authorization", label: "Authorization / Cookie", type: "password", required: false, placeholder: "可选：粘贴 yun.139.com Authorization 或 Cookie", helpText: "公开外链支持直取；需登录时填写 yun.139.com Authorization 或 Cookie" }] },
        { id: "xunlei", name: "迅雷云盘", supportsCleanup: false, fields: [{ key: "username", label: "账号 / 手机号", type: "text", required: false, placeholder: "输入迅雷账号或手机号", helpText: "推荐填写迅雷账号或手机号与密码自动登录" }, { key: "password", label: "密码", type: "password", required: false, placeholder: "输入迅雷登录密码", helpText: "" }, { key: "refresh_token", label: "Refresh Token", type: "password", required: false, placeholder: "可选：触发风控时粘贴 refresh_token", helpText: "可选，触发风控验证时改用 refresh_token" }, { key: "cookie", label: "Cookie", type: "password", required: false, placeholder: "可选：粘贴迅雷云盘 Cookie", helpText: "可选备用凭证" }] }
    ]

    readonly property var packStatus: CoreBridge.sourcePackStatus || ({})
    readonly property bool packInstalled: Boolean(packStatus.installed)
    readonly property string hostWarning: packStatus.host_version_warning ? String(packStatus.host_version_warning) : ""
    readonly property string packError: packStatus.last_error ? String(packStatus.last_error) : ""
    readonly property var effectiveCapabilities: (panCapabilities && panCapabilities.length > 0) ? panCapabilities : defaultPanTemplates
    readonly property var qrSupportedIds: CoreBridge.supportedPanQrIds() || []

    function supportsQr(panId) {
        return qrSupportedIds.indexOf(String(panId || "")) >= 0
    }

    function notifyHost(msg) {
        var host = Window.window
        if (host && typeof host["showToast"] === "function") host["showToast"](String(msg || ""))
    }

    function readableTone(tone) {
        if (!Theme.darkMode && tone === Theme.warn) return "#9A5B00"
        return tone
    }

    function syncManifestUrl(force) {
        var url = packStatus.manifest_url ? String(packStatus.manifest_url) : ""
        if (url.length > 0 && (force || manifestUrlField.text.trim().length === 0 || manifestUrlField.text === lastSyncedManifestUrl)) {
            manifestUrlField.text = url
            lastSyncedManifestUrl = url
        }
    }

    function refreshPanAccounts() {
        var list = CoreBridge.listPanAccounts() || []
        var next = {}
        for (var i = 0; i < list.length; ++i) {
            var item = list[i] || {}
            var pid = String(item.pan_id || "")
            if (pid.length > 0) next[pid] = item
        }
        panAccountsMap = next
    }

    function refreshAll() {
        CoreBridge.refreshSourcePackStatus()
        syncManifestUrl(false)
        capsLoading = true
        CoreBridge.loadPanCapabilitiesAsync()
        refreshPanAccounts()
    }

    function setPanBusy(panId, busy) {
        var next = Object.assign({}, panBusyMap)
        next[panId] = Boolean(busy)
        panBusyMap = next
    }

    function setPanMessage(panId, text, tone) {
        var next = Object.assign({}, panMessages)
        if (!text || String(text).length === 0) {
            delete next[panId]
        } else {
            next[panId] = { text: String(text || ""), tone: tone }
        }
        panMessages = next
    }

    function formatBytes(bytesVal) {
        var b = Number(bytesVal || 0)
        if (!isFinite(b) || b <= 0) return "0 B"
        var units = ["B", "KB", "MB", "GB", "TB"]
        var idx = 0
        while (b >= 1024 && idx < units.length - 1) { b /= 1024; ++idx }
        return b.toFixed(idx === 0 ? 0 : 1) + " " + units[idx]
    }

    function formatVerifySummary(res) {
        if (!res) return ""
        var parts = []
        if (res.nickname) parts.push(String(res.nickname))
        var isVip = res.isVip !== undefined ? res.isVip : res.is_vip
        if (isVip !== undefined && isVip !== null) parts.push(isVip ? "VIP 会员" : "普通账号")
        var exp = res.vipExpireAt || res.vip_expire_at
        if (exp) parts.push("到期 " + String(exp))
        var used = res.usedBytes !== undefined ? res.usedBytes : res.used_bytes
        var total = res.totalBytes !== undefined ? res.totalBytes : res.total_bytes
        if (total !== undefined && total !== null && Number(total) > 0) parts.push("空间 " + formatBytes(used) + " / " + formatBytes(total))
        if (parts.length === 0 && res.message) parts.push(String(res.message))
        return parts.length > 0 ? parts.join(" · ") : "凭证验证通过"
    }

    spacing: 20
    Component.onCompleted: refreshAll()
    onVisibleChanged: if (visible) refreshAll()

    Connections {
        target: CoreBridge
        function onSourcePackStatusChanged() { root.syncManifestUrl(false) }
        function onSourcePackOperationFinished(ok, status, error) {
            root.packBusy = false
            root.syncManifestUrl(true)
            if (ok) {
                root.packFeedbackTone = Theme.ok
                root.packFeedback = status && status.installed
                    ? ("源包已就绪：" + String(status.name || status.pack_id || "source-pack") + " v" + String(status.version || ""))
                    : "源包检查完成"
                root.capsLoading = true
                CoreBridge.loadPanCapabilitiesAsync()
                root.refreshPanAccounts()
                root.notifyHost(root.packFeedback)
            } else {
                root.packFeedbackTone = Theme.err
                root.packFeedback = "源包操作失败：" + (error || "未知错误")
            }
        }
        function onPanCapabilitiesLoaded(ok, capabilities, error) {
            root.capsLoading = false
            root.panCapabilities = (ok && capabilities) ? capabilities : []
            root.refreshPanAccounts()
        }
        function onPanCredsVerified(ok, panId, result, error) {
            root.setPanBusy(panId, false)
            root.refreshPanAccounts()
            if (ok && result && result.valid !== false) {
                var next = Object.assign({}, root.verifyResults)
                next[panId] = result
                root.verifyResults = next
                root.setPanMessage(panId, root.formatVerifySummary(result), Theme.ok)
            } else {
                root.setPanMessage(panId, (result && result.message) ? String(result.message) : (error || "验证失败或凭证已过期"), Theme.err)
            }
        }
    }

    // Section 1: Pure JS Source Pack Hot-Update
    ColumnLayout {
        Layout.fillWidth: true
        spacing: 10

        HairlineSectionHeader {
            Layout.fillWidth: true
            title: "纯 JS 源包热更新 (Irisoptic-Sources v2)"
            subtitle: "通过 manifest.json 在线安装或更新纯 JS 影视源包，自动同步站点与网盘能力"
            showBottomLine: true

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 30
                fontSize: Theme.fontCaption
                backdropSource: root.backdropSource
                iconName: "refresh"
                iconSize: 12
                enabled: !root.packBusy && root.packInstalled
                text: root.packBusy ? "处理中…" : "检查更新"
                onClicked: {
                    root.packBusy = true
                    root.packFeedback = ""
                    CoreBridge.checkSourcePackUpdateAsync()
                }
            }

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 30
                fontSize: Theme.fontCaption
                backdropSource: root.backdropSource
                iconName: "trash"
                iconSize: 12
                enabled: !root.packBusy && root.packInstalled
                text: "卸载源包"
                onClicked: {
                    if (CoreBridge.uninstallSourcePack()) {
                        root.packFeedbackTone = Theme.ok
                        root.packFeedback = "已卸载当前源包"
                        root.refreshPanAccounts()
                        root.notifyHost("源包已卸载")
                    } else {
                        root.packFeedbackTone = Theme.err
                        root.packFeedback = "卸载失败：" + (CoreBridge.lastError || "未知错误")
                    }
                }
            }
        }

        Flow {
            Layout.fillWidth: true
            spacing: 8

            Rectangle {
                width: stText.implicitWidth + 18
                height: 24
                radius: 12
                color: Theme.fill
                Text {
                    id: stText
                    anchors.centerIn: parent
                    text: root.packInstalled ? ("已安装 · " + String(root.packStatus.name || root.packStatus.pack_id || "源包")) : "未安装源包"
                    color: root.packInstalled ? Theme.ok : Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    font.weight: Font.DemiBold
                }
            }

            Rectangle {
                visible: root.packInstalled && String(root.packStatus.version || "").length > 0
                width: verTxt.implicitWidth + 18
                height: 24
                radius: 12
                color: Theme.fill
                Text {
                    id: verTxt
                    anchors.centerIn: parent
                    text: "源包 v" + String(root.packStatus.version || "") + (root.packStatus.sites_version ? (" · 站点 " + String(root.packStatus.sites_version)) : "")
                    color: Theme.tx2
                    font.pixelSize: Theme.fontCaption
                    font.features: ({ "tnum": 1 })
                }
            }

            Rectangle {
                visible: root.packInstalled
                width: cntTxt.implicitWidth + 18
                height: 24
                radius: 12
                color: Theme.fill
                Text {
                    id: cntTxt
                    anchors.centerIn: parent
                    text: Number(root.packStatus.enabled_site_count || 0) + " 个启用站源"
                    color: Theme.accent
                    font.pixelSize: Theme.fontCaption
                    font.weight: Font.Medium
                    font.features: ({ "tnum": 1 })
                }
            }
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: 8

            TextField {
                id: manifestUrlField
                Layout.fillWidth: true
                implicitHeight: 36
                leftPadding: 12
                rightPadding: 12
                topPadding: 0
                bottomPadding: 0
                verticalAlignment: TextInput.AlignVCenter
                placeholderText: "输入源包 manifest.json 地址（如 https://.../manifest.json）"
                color: Theme.tx
                placeholderTextColor: Theme.tx3
                font.pixelSize: Theme.fontLabel
                background: Rectangle {
                    implicitHeight: 36
                    radius: Theme.radiusMd
                    color: Theme.surfaceWell
                    border.width: 1
                    border.color: manifestUrlField.activeFocus ? Theme.accentLine : Theme.line
                }
            }

            CinemaPillButton {
                variant: "primary"
                buttonHeight: 36
                fontSize: Theme.fontLabel
                iconName: "download"
                iconSize: 13
                enabled: !root.packBusy && manifestUrlField.text.trim().length > 0
                text: root.packBusy ? "安装中…" : (root.packInstalled ? "更新源包" : "安装源包")
                onClicked: {
                    root.packBusy = true
                    root.packFeedback = ""
                    CoreBridge.installOrUpdateSourcePackAsync(manifestUrlField.text.trim())
                }
            }
        }

        Rectangle {
            visible: root.hostWarning.length > 0
            Layout.fillWidth: true
            Layout.preferredHeight: warnTxt.implicitHeight + 16
            radius: Theme.radiusMd
            color: Qt.alpha(Theme.warn, Theme.darkMode ? 0.12 : 0.09)
            border.width: 1
            border.color: Qt.alpha(Theme.warn, 0.30)
            Text {
                id: warnTxt
                anchors { fill: parent; margins: 8 }
                text: "版本兼容提示：" + root.hostWarning
                color: root.readableTone(Theme.warn)
                font.pixelSize: Theme.fontCaption
                wrapMode: Text.WordWrap
            }
        }

        Rectangle {
            visible: root.packError.length > 0 || root.packFeedback.length > 0
            Layout.fillWidth: true
            Layout.preferredHeight: pfbRow.implicitHeight + 16
            radius: Theme.radiusMd
            color: Qt.alpha(root.packFeedback.length > 0 ? root.packFeedbackTone : Theme.err, Theme.darkMode ? 0.12 : 0.08)
            border.width: 1
            border.color: Qt.alpha(root.packFeedback.length > 0 ? root.packFeedbackTone : Theme.err, 0.30)

            RowLayout {
                id: pfbRow
                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 10 }
                spacing: 8

                Text {
                    Layout.fillWidth: true
                    text: root.packFeedback.length > 0 ? root.packFeedback : ("最近错误：" + root.packError)
                    color: root.readableTone(root.packFeedback.length > 0 ? root.packFeedbackTone : Theme.err)
                    font.pixelSize: Theme.fontCaption
                    wrapMode: Text.WordWrap
                }

                CinemaPillButton {
                    visible: root.packFeedback.length > 0
                    variant: "circle"
                    buttonHeight: 24
                    iconName: "x"
                    iconSize: 11
                    backdropSource: root.backdropSource
                    Accessible.name: "关闭提示"
                    onClicked: root.packFeedback = ""
                }
            }
        }
    }

    // Section 2: Compact 9-Pan Accordion List
    ColumnLayout {
        Layout.fillWidth: true
        spacing: 0

        HairlineSectionHeader {
            Layout.fillWidth: true
            Layout.bottomMargin: 2
            title: "网盘账号凭证管理（安全唯一真源）"
            subtitle: "默认折叠为紧凑行；点击「配置」展开填写，「扫码登录」自动写入 Windows 凭据管理器"
            showBottomLine: true

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 30
                fontSize: Theme.fontCaption
                backdropSource: root.backdropSource
                iconName: "refresh"
                iconSize: 12
                enabled: !root.capsLoading
                text: root.capsLoading ? "刷新中…" : "刷新网盘能力"
                onClicked: root.refreshAll()
            }
        }

        Repeater {
            model: root.effectiveCapabilities
            delegate: ColumnLayout {
                id: panRow
                required property var modelData
                required property int index

                readonly property string panId: String(modelData.id || "")
                readonly property string panName: String(modelData.name || panId)
                readonly property var fieldsList: modelData.fields || []
                readonly property var accountInfo: root.panAccountsMap[panId] || null
                readonly property bool configured: Boolean(accountInfo && accountInfo.configured)
                readonly property string maskedHint: (accountInfo && accountInfo.masked_hint) ? String(accountInfo.masked_hint) : ""
                readonly property bool isBusy: Boolean(root.panBusyMap[panId])
                readonly property var statusMsgObj: root.panMessages[panId] || null
                readonly property bool supportsQrLogin: root.supportsQr(panId)
                readonly property bool isExpanded: root.expandedPanId === panId

                property var fieldValues: ({})
                property var revealedFields: ({})
                signal clearInputsRequested()

                Layout.fillWidth: true
                spacing: 0

                // Single Compact Hairline Row
                Item {
                    Layout.fillWidth: true
                    Layout.preferredHeight: Math.max(52, summaryRow.implicitHeight + 18)

                    Rectangle {
                        anchors { fill: parent; topMargin: 2; bottomMargin: 2 }
                        radius: Theme.radiusMd
                        color: panRow.isExpanded ? Theme.fill2 : (rowHover.hovered ? Theme.fill : "transparent")
                        Behavior on color {
                            ColorAnimation {
                                duration: Motion.reduced ? 0 : Theme.durPressMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                    }

                    HoverHandler { id: rowHover }

                    RowLayout {
                        id: summaryRow
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 8; rightMargin: 8 }
                        spacing: 12

                        // Status dot
                        Rectangle {
                            Layout.preferredWidth: 7
                            Layout.preferredHeight: 7
                            radius: 4
                            color: panRow.configured ? Theme.ok : Theme.tx3
                        }

                        // Pan Name
                        Text {
                            Layout.preferredWidth: 88
                            text: panRow.panName
                            color: Theme.tx
                            font.pixelSize: Theme.fontBody
                            font.weight: Font.DemiBold
                            elide: Text.ElideRight
                        }

                        // Status Label
                        Text {
                            text: panRow.configured ? "已配置" : "未配置"
                            color: panRow.configured ? Theme.ok : Theme.tx3
                            font.pixelSize: Theme.fontCaption
                            font.weight: Font.Medium
                        }

                        // Masked Account Hint / Latest Verify Summary
                        Text {
                            Layout.fillWidth: true
                            text: {
                                if (panRow.statusMsgObj && String(panRow.statusMsgObj.text || "").length > 0) {
                                    return String(panRow.statusMsgObj.text || "")
                                }
                                if (panRow.configured && panRow.maskedHint.length > 0) return panRow.maskedHint
                                return panRow.supportsQrLogin ? "支持扫码登录或手动配置" : "按需填写凭证"
                            }
                            color: (panRow.statusMsgObj && String(panRow.statusMsgObj.text || "").length > 0)
                                ? root.readableTone(panRow.statusMsgObj.tone)
                                : Theme.tx3
                            font.pixelSize: Theme.fontCaption
                            elide: Text.ElideRight
                        }

                        // Compact Right Actions
                        RowLayout {
                            spacing: 6

                            CinemaPillButton {
                                visible: panRow.supportsQrLogin
                                variant: panRow.configured ? "glass" : "primary"
                                buttonHeight: 28
                                fontSize: Theme.fontMicro
                                backdropSource: panRow.configured ? root.backdropSource : null
                                iconName: "qr"
                                iconSize: 12
                                enabled: !panRow.isBusy
                                text: "扫码登录"
                                onClicked: qrDialog.openForPan(panRow.panId, panRow.panName)
                            }

                            CinemaPillButton {
                                variant: "glass"
                                buttonHeight: 28
                                fontSize: Theme.fontMicro
                                backdropSource: root.backdropSource
                                iconName: panRow.isExpanded ? "chevU" : "sliders"
                                iconSize: 12
                                active: panRow.isExpanded
                                text: panRow.isExpanded ? "收起" : "配置"
                                onClicked: root.expandedPanId = panRow.isExpanded ? "" : panRow.panId
                            }

                            CinemaPillButton {
                                visible: panRow.configured
                                variant: "glass"
                                buttonHeight: 28
                                fontSize: Theme.fontMicro
                                backdropSource: root.backdropSource
                                iconName: "check"
                                iconSize: 12
                                enabled: !panRow.isBusy
                                text: panRow.isBusy ? "验证中…" : "验证"
                                onClicked: {
                                    root.setPanBusy(panRow.panId, true)
                                    CoreBridge.verifyPanCredsAsync(panRow.panId)
                                }
                            }

                            CinemaPillButton {
                                visible: panRow.configured
                                variant: "glass"
                                buttonHeight: 28
                                fontSize: Theme.fontMicro
                                backdropSource: root.backdropSource
                                iconName: "trash"
                                iconSize: 12
                                enabled: !panRow.isBusy
                                text: "移除"
                                onClicked: {
                                    if (CoreBridge.deletePanCreds(panRow.panId)) {
                                        panRow.fieldValues = ({})
                                        panRow.clearInputsRequested()
                                        var nextV = Object.assign({}, root.verifyResults)
                                        delete nextV[panRow.panId]
                                        root.verifyResults = nextV
                                        root.refreshPanAccounts()
                                        root.setPanMessage(panRow.panId, "已移除该网盘凭证", Theme.tx2)
                                        root.notifyHost(panRow.panName + " 凭证已删除")
                                    } else {
                                        root.setPanMessage(panRow.panId, "删除失败：" + (CoreBridge.lastError || "未知错误"), Theme.err)
                                    }
                                }
                            }
                        }
                    }
                }

                // Expanded Accordion Drawer (only visible when expanded)
                Rectangle {
                    visible: panRow.isExpanded
                    Layout.fillWidth: true
                    Layout.topMargin: 4
                    Layout.bottomMargin: 12
                    Layout.preferredHeight: expandedCol.implicitHeight + 24
                    radius: Theme.radiusLg
                    color: Theme.surfaceWell
                    border.width: 1
                    border.color: Theme.line

                    ColumnLayout {
                        id: expandedCol
                        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 14 }
                        spacing: 10

                        Rectangle {
                            visible: panRow.fieldsList.length > 1
                            Layout.fillWidth: true
                            Layout.preferredHeight: multiHintTxt.implicitHeight + 14
                            radius: Theme.radiusMd
                            color: Qt.alpha(Theme.info, Theme.darkMode ? 0.12 : 0.08)
                            border.width: 1
                            border.color: Qt.alpha(Theme.info, 0.28)

                            Text {
                                id: multiHintTxt
                                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 8 }
                                text: "以下多种方式二选一填写即可，无需全填：优先填账号密码自动登录；仅遇风控或无密码时再改填 Token / Cookie。"
                                color: root.readableTone(Theme.info)
                                font.pixelSize: Theme.fontCaption
                                wrapMode: Text.WordWrap
                            }
                        }

                        Repeater {
                            model: panRow.fieldsList
                            delegate: ColumnLayout {
                                id: fieldCol
                                required property var modelData
                                required property int index

                                readonly property string fKey: String(modelData.key || "")
                                readonly property string fLabel: String(modelData.label || fKey)
                                readonly property string fType: String(modelData.type || modelData.field_type || "text").toLowerCase()
                                readonly property bool fReq: Boolean(modelData.required)
                                readonly property string fPlaceholder: String(modelData.placeholder || ("输入 " + fLabel))
                                readonly property string fHelp: String(modelData.helpText || modelData.help_text || "")
                                readonly property bool isSecret: fType === "password" || fType === "secret" || fType === "cookie" || fType === "token"
                                    || fKey.indexOf("cookie") >= 0 || fKey.indexOf("token") >= 0 || fKey.indexOf("secret") >= 0 || fKey.indexOf("password") >= 0
                                readonly property bool revealed: Boolean(panRow.revealedFields[fKey])

                                Layout.fillWidth: true
                                spacing: 5

                                Text {
                                    text: fieldCol.fLabel + (fieldCol.fReq ? " *" : "")
                                    color: Theme.tx
                                    font.pixelSize: Theme.fontCaption
                                    font.weight: Font.DemiBold
                                }

                                RowLayout {
                                    Layout.fillWidth: true
                                    spacing: 8

                                    TextField {
                                        id: fInput
                                        Layout.fillWidth: true
                                        implicitHeight: 36
                                        leftPadding: 12
                                        rightPadding: 12
                                        topPadding: 0
                                        bottomPadding: 0
                                        verticalAlignment: TextInput.AlignVCenter
                                        echoMode: (fieldCol.isSecret && !fieldCol.revealed) ? TextInput.Password : TextInput.Normal
                                        placeholderText: panRow.configured
                                            ? ("已保存凭证（如需覆盖请重新输入 " + fieldCol.fLabel + "）")
                                            : fieldCol.fPlaceholder
                                        color: Theme.tx
                                        placeholderTextColor: Theme.tx3
                                        font.pixelSize: Theme.fontLabel
                                        onTextChanged: {
                                            var next = Object.assign({}, panRow.fieldValues)
                                            next[fieldCol.fKey] = text
                                            panRow.fieldValues = next
                                        }
                                        background: Rectangle {
                                            implicitHeight: 36
                                            radius: Theme.radiusMd
                                            color: Theme.bgElev
                                            border.width: 1
                                            border.color: fInput.activeFocus ? Theme.accentLine : Theme.line
                                        }
                                        Connections {
                                            target: panRow
                                            function onClearInputsRequested() { fInput.text = "" }
                                        }
                                    }

                                    CinemaPillButton {
                                        visible: fieldCol.isSecret
                                        variant: "glass"
                                        buttonHeight: 36
                                        fontSize: Theme.fontCaption
                                        backdropSource: root.backdropSource
                                        text: fieldCol.revealed ? "隐藏" : "显示"
                                        onClicked: {
                                            var next = Object.assign({}, panRow.revealedFields)
                                            next[fieldCol.fKey] = !fieldCol.revealed
                                            panRow.revealedFields = next
                                        }
                                    }
                                }

                                Text {
                                    visible: fieldCol.fHelp.length > 0
                                    Layout.fillWidth: true
                                    text: fieldCol.fHelp
                                    color: Theme.tx3
                                    font.pixelSize: Theme.fontMicro
                                    wrapMode: Text.WordWrap
                                }
                            }
                        }

                        // Status banner inside expanded panel
                        Rectangle {
                            visible: panRow.statusMsgObj !== null && String(panRow.statusMsgObj.text || "").length > 0
                            Layout.fillWidth: true
                            Layout.preferredHeight: pMsgRow.implicitHeight + 14
                            radius: Theme.radiusMd
                            color: Qt.alpha(panRow.statusMsgObj ? panRow.statusMsgObj.tone : Theme.tx2, Theme.darkMode ? 0.14 : 0.08)
                            border.width: 1
                            border.color: Qt.alpha(panRow.statusMsgObj ? panRow.statusMsgObj.tone : Theme.tx2, 0.30)

                            RowLayout {
                                id: pMsgRow
                                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 8 }
                                spacing: 8

                                Text {
                                    Layout.fillWidth: true
                                    text: panRow.statusMsgObj ? String(panRow.statusMsgObj.text || "") : ""
                                    color: root.readableTone(panRow.statusMsgObj ? panRow.statusMsgObj.tone : Theme.tx2)
                                    font.pixelSize: Theme.fontCaption
                                    wrapMode: Text.WordWrap
                                }

                                CinemaPillButton {
                                    variant: "circle"
                                    buttonHeight: 22
                                    iconName: "x"
                                    iconSize: 11
                                    backdropSource: root.backdropSource
                                    Accessible.name: "关闭提示"
                                    onClicked: root.setPanMessage(panRow.panId, "", Theme.tx2)
                                }
                            }
                        }

                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 8
                            Item { Layout.fillWidth: true }

                            CinemaPillButton {
                                variant: "primary"
                                buttonHeight: 34
                                fontSize: Theme.fontLabel
                                iconName: "key"
                                iconSize: 13
                                enabled: !panRow.isBusy
                                text: panRow.isBusy ? "验证中…" : "保存并验证"
                                onClicked: {
                                    var payload = {}
                                    var hasAny = false
                                    for (var i = 0; i < panRow.fieldsList.length; ++i) {
                                        var f = panRow.fieldsList[i] || {}
                                        var k = String(f.key || "")
                                        var v = String(panRow.fieldValues[k] || "").trim()
                                        if (f.required && v.length === 0) {
                                            root.setPanMessage(panRow.panId, "请填写必填项：" + String(f.label || k), Theme.warn)
                                            return
                                        }
                                        if (v.length > 0) {
                                            payload[k] = v
                                            hasAny = true
                                        }
                                    }
                                    if (!hasAny) {
                                        root.setPanMessage(panRow.panId, "请至少填写一项凭证后再保存", Theme.warn)
                                        return
                                    }
                                    var res = CoreBridge.savePanCreds(panRow.panId, payload)
                                    if (res && res.ok) {
                                        panRow.fieldValues = ({})
                                        panRow.clearInputsRequested()
                                        root.refreshPanAccounts()
                                        root.setPanBusy(panRow.panId, true)
                                        root.setPanMessage(panRow.panId, "凭证已保存，正在自动登录校验…", Theme.info)
                                        root.notifyHost(panRow.panName + " 凭证已保存，正在自动校验")
                                        CoreBridge.verifyPanCredsAsync(panRow.panId)
                                    } else {
                                        root.setPanMessage(panRow.panId, "保存失败：" + ((res && res.error) ? String(res.error) : "未知错误"), Theme.err)
                                    }
                                }
                            }
                        }
                    }
                }

                Rectangle {
                    visible: panRow.index < root.effectiveCapabilities.length - 1
                    Layout.fillWidth: true
                    Layout.preferredHeight: 1
                    color: Theme.line
                }
            }
        }
    }

    PanQrLoginDialog {
        id: qrDialog
        backdropSource: root.backdropSource
        onLoginSucceeded: function(panId, nickname) {
            root.refreshPanAccounts()
            var msg = nickname.length > 0 ? ("扫码登录成功：" + nickname) : "扫码登录成功，凭证已安全保存"
            root.setPanMessage(panId, msg, Theme.ok)
            root.notifyHost(msg)
            root.setPanBusy(panId, true)
            CoreBridge.verifyPanCredsAsync(panId)
        }
    }
}
