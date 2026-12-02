pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: accountPage

    signal backRequested()
    implicitHeight: accountContent.implicitHeight

    property Item backdropSource: null
    property var accountsList: []
    property var presenceMap: ({})
    property bool addFormOpen: false
    property string newKind: "AList"
    property bool showNewSecret: false
    property string editingCredKey: ""
    property string formFeedback: ""
    property color formFeedbackTone: Theme.tx2

    readonly property var credentialKinds: ["AList", "WebDAV", "网盘 Token", "站点凭据"]
    readonly property int newKindIndex: {
        var idx = credentialKinds.indexOf(newKind)
        return idx >= 0 ? idx : 0
    }
    readonly property color readableFeedbackTone: (!Theme.darkMode && formFeedbackTone === Theme.warn)
        ? "#9A5B00"
        : formFeedbackTone

    function invokeHostToast(host: var, msg: string): void {
        if (host && typeof host["showToast"] === "function") host["showToast"](msg)
    }

    function notifyHost(msg) {
        invokeHostToast(Window.window, String(msg || ""))
    }

    function setFeedback(msg, tone) {
        formFeedback = String(msg || "")
        formFeedbackTone = tone
    }

    function refreshPresenceMap(list) {
        var nextPresence = {}
        var src = list || accountsList || []
        for (var i = 0; i < src.length; ++i) {
            var item = src[i] || {}
            var ck = String(item.credKey || "")
            if (ck.length > 0) {
                var val = CoreBridge.getCredential(ck)
                nextPresence[ck] = (val && String(val).length > 0)
            }
        }
        presenceMap = nextPresence
    }

    function loadAccountsMeta() {
        var raw = CoreBridge.getSetting("desktop_accounts_meta_v1", "[]")
        var parsed = []
        try {
            var tmp = JSON.parse(raw)
            if (Array.isArray(tmp)) parsed = tmp
        } catch (e) {
            parsed = []
        }
        accountsList = parsed
        refreshPresenceMap(parsed)
    }

    function persistAccountsMeta(nextList) {
        accountsList = nextList
        CoreBridge.setSetting("desktop_accounts_meta_v1", JSON.stringify(nextList))
        refreshPresenceMap(nextList)
    }

    function createCredentialEntry(nameText, kindText, endpointText, userText, secretText) {
        var nm = String(nameText || "").trim()
        var ep = String(endpointText || "").trim()
        var usr = String(userText || "").trim()
        var sec = String(secretText || "").trim()
        if (nm.length === 0) {
            setFeedback("请输入凭据名称（如 客厅 AList / 群晖 WebDAV）", Theme.warn)
            return false
        }
        if (sec.length === 0) {
            setFeedback("请输入密钥、密码或访问 Token，以便写入 Windows 凭据管理器", Theme.warn)
            return false
        }
        var id = "cred_" + Date.now()
        var credKey = "irisoptic_" + id
        if (!CoreBridge.saveCredential(credKey, sec)) {
            setFeedback("写入 Windows 凭据管理器失败：" + (CoreBridge.lastError || "未知错误"), Theme.err)
            return false
        }
        var entry = {
            id: id,
            name: nm,
            kind: String(kindText || "AList"),
            endpoint: ep,
            username: usr,
            credKey: credKey,
            updatedAt: Qt.formatDateTime(new Date(), "yyyy-MM-dd hh:mm")
        }
        var next = [entry]
        for (var i = 0; i < accountsList.length; ++i) {
            next.push(accountsList[i])
        }
        persistAccountsMeta(next)
        addFormOpen = false
        setFeedback("凭据「" + nm + "」已加密写入 Windows 凭据管理器", Theme.ok)
        notifyHost("已保存安全凭据「" + nm + "」")
        return true
    }

    function verifyCredentialEntry(entry) {
        if (!entry || !entry.credKey) return
        var ck = String(entry.credKey)
        var secret = CoreBridge.getCredential(ck)
        var exists = Boolean(secret && String(secret).length > 0)
        var copy = Object.assign({}, presenceMap)
        copy[ck] = exists
        presenceMap = copy
        if (exists) {
            setFeedback("校验通过：「" + String(entry.name || ck) + "」的密钥已安全存在于 Windows 凭据管理器中（长度 " + String(secret).length + " 字符）", Theme.ok)
        } else {
            setFeedback("未检测到密钥：「" + String(entry.name || ck) + "」在系统凭据库中不存在，请重新写入密钥", Theme.warn)
        }
    }

    function updateCredentialSecret(entry, newSecret) {
        if (!entry || !entry.credKey) return false
        var sec = String(newSecret || "").trim()
        if (sec.length === 0) {
            setFeedback("新密钥不能为空", Theme.warn)
            return false
        }
        var ck = String(entry.credKey)
        if (!CoreBridge.saveCredential(ck, sec)) {
            setFeedback("更新凭据失败：" + (CoreBridge.lastError || "未知错误"), Theme.err)
            return false
        }
        var next = []
        var stamp = Qt.formatDateTime(new Date(), "yyyy-MM-dd hh:mm")
        for (var i = 0; i < accountsList.length; ++i) {
            var item = accountsList[i]
            if (item && item.credKey === ck) {
                var updated = Object.assign({}, item)
                updated.updatedAt = stamp
                next.push(updated)
            } else {
                next.push(item)
            }
        }
        persistAccountsMeta(next)
        editingCredKey = ""
        setFeedback("已更新「" + String(entry.name || ck) + "」的系统凭据密钥", Theme.ok)
        notifyHost("已更新安全凭据")
        return true
    }

    function deleteCredentialEntry(index) {
        if (index < 0 || index >= accountsList.length) return
        var target = accountsList[index] || {}
        var ck = String(target.credKey || "")
        if (ck.length > 0) {
            CoreBridge.deleteCredential(ck)
        }
        var next = []
        for (var i = 0; i < accountsList.length; ++i) {
            if (i !== index) next.push(accountsList[i])
        }
        if (editingCredKey === ck) editingCredKey = ""
        persistAccountsMeta(next)
        setFeedback("已从 Windows 凭据管理器移除「" + String(target.name || "凭据") + "」", Theme.tx2)
        notifyHost("已删除凭据「" + String(target.name || "") + "」")
    }

    Component.onCompleted: loadAccountsMeta()
    onVisibleChanged: if (visible) loadAccountsMeta()

    ColumnLayout {
        id: accountContent
        anchors { left: parent.left; right: parent.right; top: parent.top }
        spacing: 16

        SourcePackAndPanSection {
            Layout.fillWidth: true
            backdropSource: accountPage.backdropSource
        }

        // Section Header: AList / WebDAV & Custom Credentials
        HairlineSectionHeader {
            Layout.fillWidth: true
            title: "安全凭据与 AList / WebDAV 账号"
            subtitle: "密钥、密码与访问 Token 仅写入本机 Windows 凭据管理器，脱敏备份绝不包含敏感凭据"
            showBottomLine: true

            CinemaPillButton {
                variant: accountPage.addFormOpen ? "glass" : "primary"
                buttonHeight: 30
                fontSize: Theme.fontCaption
                backdropSource: accountPage.backdropSource
                iconName: accountPage.addFormOpen ? "x" : "plus"
                iconSize: 12
                text: accountPage.addFormOpen ? "收起表单" : "新增凭据"
                onClicked: {
                    accountPage.addFormOpen = !accountPage.addFormOpen
                    accountPage.formFeedback = ""
                }
            }

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 30
                fontSize: Theme.fontCaption
                backdropSource: accountPage.backdropSource
                iconName: "back"
                iconSize: 12
                text: "返回设置"
                onClicked: accountPage.backRequested()
            }
        }

        // Feedback banner with close button and accessible light/dark contrast
        Rectangle {
            visible: accountPage.formFeedback.length > 0
            Layout.fillWidth: true
            Layout.preferredHeight: fbRow.implicitHeight + 16
            radius: Theme.radiusMd
            color: Qt.alpha(accountPage.formFeedbackTone, Theme.darkMode ? 0.14 : 0.08)
            border.width: 1
            border.color: Qt.alpha(accountPage.formFeedbackTone, Theme.darkMode ? 0.35 : 0.28)

            RowLayout {
                id: fbRow
                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 10 }
                spacing: 8

                Text {
                    Layout.fillWidth: true
                    text: accountPage.formFeedback
                    color: accountPage.readableFeedbackTone
                    font.pixelSize: Theme.fontCaption
                    font.weight: Font.Medium
                    wrapMode: Text.Wrap
                }

                CinemaPillButton {
                    variant: "circle"
                    buttonHeight: 24
                    iconName: "x"
                    iconSize: 11
                    backdropSource: accountPage.backdropSource
                    Accessible.name: "关闭提示"
                    onClicked: accountPage.formFeedback = ""
                }
            }
        }

        // Compact Collapsible Add Credential Form
        Rectangle {
            visible: accountPage.addFormOpen
            Layout.fillWidth: true
            Layout.preferredHeight: addFormCol.implicitHeight + 28
            radius: Theme.radiusLg
            color: Theme.surfaceWell
            border.width: 1
            border.color: Theme.line2

            ColumnLayout {
                id: addFormCol
                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 14 }
                spacing: 10

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 10

                    Text {
                        text: "凭据类型"
                        color: Theme.tx2
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.DemiBold
                    }

                    Item {
                        Layout.preferredWidth: kindRow.implicitWidth + 8
                        Layout.preferredHeight: kindRow.implicitHeight + 6

                        Rectangle {
                            anchors.fill: parent
                            radius: height / 2
                            color: Theme.bgElev
                            border.width: 1
                            border.color: Theme.line
                        }

                        SlidingPill {
                            targetItem: (accountPage.newKindIndex >= 0 && accountPage.newKindIndex < kindRepeater.count)
                                ? kindRepeater.itemAt(accountPage.newKindIndex)
                                : null
                            color: Theme.priBg
                            radius: height / 2
                        }

                        RowLayout {
                            id: kindRow
                            anchors.centerIn: parent
                            spacing: 4

                            Repeater {
                                id: kindRepeater
                                model: accountPage.credentialKinds
                                delegate: Button {
                                    id: kindPill
                                    required property string modelData
                                    readonly property bool active: accountPage.newKind === modelData
                                    hoverEnabled: true
                                    padding: 0
                                    leftPadding: 12
                                    rightPadding: 12
                                    topPadding: 4
                                    bottomPadding: 4
                                    onClicked: accountPage.newKind = modelData
                                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                                    background: Item { implicitHeight: 26 }
                                    contentItem: Text {
                                        id: kindText
                                        text: kindPill.modelData
                                        color: kindPill.active ? Theme.priTx : (kindPill.hovered ? Theme.tx : Theme.tx2)
                                        font.pixelSize: Theme.fontCaption
                                        font.weight: kindPill.active ? Font.DemiBold : Font.Medium
                                        PressScale { target: kindText; pressed: kindPill.down; hoverScale: 1.02; pressScale: 0.96 }
                                    }
                                }
                            }
                        }
                    }

                    Item { Layout.fillWidth: true }
                }

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8

                    TextField {
                        id: credNameField
                        Layout.fillWidth: true
                        implicitHeight: 36
                        leftPadding: 12
                        rightPadding: 12
                        topPadding: 0
                        bottomPadding: 0
                        verticalAlignment: TextInput.AlignVCenter
                        placeholderText: "凭据名称（必填，如 客厅 AList）"
                        color: Theme.tx
                        placeholderTextColor: Theme.tx3
                        font.pixelSize: Theme.fontLabel
                        background: Rectangle {
                            implicitHeight: 36
                            radius: Theme.radiusMd
                            color: Theme.bgElev
                            border.width: 1
                            border.color: credNameField.activeFocus ? Theme.accentLine : Theme.line
                        }
                    }

                    TextField {
                        id: credUserField
                        Layout.preferredWidth: 210
                        implicitHeight: 36
                        leftPadding: 12
                        rightPadding: 12
                        topPadding: 0
                        bottomPadding: 0
                        verticalAlignment: TextInput.AlignVCenter
                        placeholderText: "用户名 / 账号标识（可选）"
                        color: Theme.tx
                        placeholderTextColor: Theme.tx3
                        font.pixelSize: Theme.fontLabel
                        background: Rectangle {
                            implicitHeight: 36
                            radius: Theme.radiusMd
                            color: Theme.bgElev
                            border.width: 1
                            border.color: credUserField.activeFocus ? Theme.accentLine : Theme.line
                        }
                    }
                }

                TextField {
                    id: credEndpointField
                    Layout.fillWidth: true
                    implicitHeight: 36
                    leftPadding: 12
                    rightPadding: 12
                    topPadding: 0
                    bottomPadding: 0
                    verticalAlignment: TextInput.AlignVCenter
                    placeholderText: "服务地址（可选，如 http://192.168.1.10:5244 或 https://nas.local/dav）"
                    color: Theme.tx
                    placeholderTextColor: Theme.tx3
                    font.pixelSize: Theme.fontLabel
                    background: Rectangle {
                        implicitHeight: 36
                        radius: Theme.radiusMd
                        color: Theme.bgElev
                        border.width: 1
                        border.color: credEndpointField.activeFocus ? Theme.accentLine : Theme.line
                    }
                }

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8

                    TextField {
                        id: credSecretField
                        Layout.fillWidth: true
                        implicitHeight: 36
                        leftPadding: 12
                        rightPadding: 12
                        topPadding: 0
                        bottomPadding: 0
                        verticalAlignment: TextInput.AlignVCenter
                        echoMode: accountPage.showNewSecret ? TextInput.Normal : TextInput.Password
                        placeholderText: "密钥 / 密码 / Access Token（必填，加密存入系统凭据库）"
                        color: Theme.tx
                        placeholderTextColor: Theme.tx3
                        font.pixelSize: Theme.fontLabel
                        background: Rectangle {
                            implicitHeight: 36
                            radius: Theme.radiusMd
                            color: Theme.bgElev
                            border.width: 1
                            border.color: credSecretField.activeFocus ? Theme.accentLine : Theme.line
                        }
                    }

                    CinemaPillButton {
                        variant: "glass"
                        buttonHeight: 36
                        fontSize: Theme.fontLabel
                        backdropSource: accountPage.backdropSource
                        text: accountPage.showNewSecret ? "隐藏" : "显示"
                        onClicked: accountPage.showNewSecret = !accountPage.showNewSecret
                    }

                    CinemaPillButton {
                        variant: "primary"
                        buttonHeight: 36
                        fontSize: Theme.fontLabel
                        iconName: "key"
                        iconSize: 13
                        text: "写入系统凭据库"
                        onClicked: {
                            if (accountPage.createCredentialEntry(
                                    credNameField.text,
                                    accountPage.newKind,
                                    credEndpointField.text,
                                    credUserField.text,
                                    credSecretField.text)) {
                                credNameField.text = ""
                                credEndpointField.text = ""
                                credUserField.text = ""
                                credSecretField.text = ""
                                accountPage.showNewSecret = false
                            }
                        }
                    }
                }
            }
        }

        // Hairline Credentials List (clean, unboxed rows)
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 0

            HairlineRow {
                visible: accountPage.accountsList.length === 0
                Layout.fillWidth: true
                clickable: false
                showDivider: false
                minHeight: 72
                iconName: "key"
                iconSize: 16
                title: "尚未保存任何安全凭据"
                subtitle: "点击「新增凭据」添加 AList、WebDAV 或站点访问 Token，密钥将安全隔离保存在 Windows 凭据管理器中。"
            }

            Repeater {
                model: accountPage.accountsList
                delegate: ColumnLayout {
                    id: credRow
                    required property var modelData
                    required property int index
                    readonly property string ck: String(modelData.credKey || "")
                    readonly property bool hasSecret: Boolean(accountPage.presenceMap[ck])
                    readonly property bool isEditing: accountPage.editingCredKey === ck

                    Layout.fillWidth: true
                    spacing: 0

                    HairlineRow {
                        Layout.fillWidth: true
                        clickable: false
                        minHeight: 62
                        showDivider: !credRow.isEditing && credRow.index < accountPage.accountsList.length - 1
                        iconName: "key"
                        iconColor: credRow.hasSecret ? Theme.ok : accountPage.readableFeedbackTone
                        title: String(credRow.modelData.name || "未命名凭据") + " · " + String(credRow.modelData.kind || "凭据")
                        subtitle: {
                            var parts = []
                            if (credRow.modelData.username) parts.push("账号：" + credRow.modelData.username)
                            if (credRow.modelData.endpoint) parts.push(credRow.modelData.endpoint)
                            if (credRow.modelData.updatedAt) parts.push("更新于 " + credRow.modelData.updatedAt)
                            return parts.length > 0 ? parts.join(" · ") : ("凭据键：" + credRow.ck)
                        }
                        valueText: credRow.hasSecret ? "已存于系统凭据库" : "凭据缺失"
                        valueColor: credRow.hasSecret ? Theme.ok : (Theme.darkMode ? Theme.warn : "#9A5B00")

                        CinemaPillButton {
                            variant: "glass"
                            buttonHeight: 30
                            fontSize: Theme.fontCaption
                            backdropSource: accountPage.backdropSource
                            iconName: "check"
                            iconSize: 12
                            text: "检测凭据"
                            onClicked: accountPage.verifyCredentialEntry(credRow.modelData)
                        }

                        CinemaPillButton {
                            variant: "glass"
                            buttonHeight: 30
                            fontSize: Theme.fontCaption
                            backdropSource: accountPage.backdropSource
                            iconName: "key"
                            iconSize: 12
                            text: credRow.isEditing ? "取消更新" : "更新密钥"
                            onClicked: accountPage.editingCredKey = credRow.isEditing ? "" : credRow.ck
                        }

                        CinemaPillButton {
                            variant: "circle"
                            buttonHeight: 30
                            iconName: "trash"
                            iconSize: 13
                            backdropSource: accountPage.backdropSource
                            ToolTip.visible: hovered
                            ToolTip.text: "删除凭据"
                            Accessible.name: "删除凭据"
                            onClicked: accountPage.deleteCredentialEntry(credRow.index)
                        }
                    }

                    // Inline secret update row
                    RowLayout {
                        visible: credRow.isEditing
                        Layout.fillWidth: true
                        Layout.leftMargin: 8
                        Layout.rightMargin: 8
                        Layout.bottomMargin: 10
                        spacing: 8

                        TextField {
                            id: updateSecretField
                            Layout.fillWidth: true
                            implicitHeight: 36
                            leftPadding: 12
                            rightPadding: 12
                            topPadding: 0
                            bottomPadding: 0
                            verticalAlignment: TextInput.AlignVCenter
                            echoMode: TextInput.Password
                            placeholderText: "输入新的密钥 / 密码 / Token..."
                            color: Theme.tx
                            placeholderTextColor: Theme.tx3
                            font.pixelSize: Theme.fontLabel
                            background: Rectangle {
                                implicitHeight: 36
                                radius: Theme.radiusMd
                                color: Theme.surfaceWell
                                border.width: 1
                                border.color: updateSecretField.activeFocus ? Theme.accentLine : Theme.line
                            }
                        }

                        CinemaPillButton {
                            variant: "primary"
                            buttonHeight: 36
                            fontSize: Theme.fontLabel
                            iconName: "check"
                            iconSize: 13
                            text: "保存新密钥"
                            onClicked: {
                                if (accountPage.updateCredentialSecret(credRow.modelData, updateSecretField.text)) {
                                    updateSecretField.text = ""
                                }
                            }
                        }
                    }

                    Rectangle {
                        visible: credRow.isEditing && credRow.index < accountPage.accountsList.length - 1
                        Layout.fillWidth: true
                        Layout.preferredHeight: 1
                        color: Theme.line
                    }
                }
            }
        }
    }
}
