pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Dialog {
    id: dialog
    required property var presenter
    readonly property var auth: presenter.auth
    readonly property var challenge: auth.challenge || ({})
    readonly property var fields: challenge.fields || auth.fields || auth.method?.fields || []
    readonly property string verificationUrl: auth.verificationUrl || challenge.launchUrl || challenge.scanUrl || challenge.verificationUri || ""
    readonly property string webLoginUrl: auth.webLoginUrl || ""
    readonly property string qrSource: auth.qrImage || challenge.qrImage || ""
    readonly property bool isQr: challenge.type === "qr"
    readonly property bool isDevice: challenge.type === "device"
    readonly property bool isManual: challenge.type === "manual"
    property string method: ""
    property double timestamp: Date.now()
    readonly property bool expired: auth.state === "expired" || (auth.state !== "authorized" && !!auth.expiresAtMs && timestamp >= auth.expiresAtMs)
    readonly property bool complete: auth.state === "authorized"
    readonly property string statusText: complete ? qsTr("授权成功") : expired ? qsTr("二维码已过期") : presenter.busy ? qsTr("处理中…")
        : ({
            awaitingUser: (isQr || isDevice) ? qsTr("等待扫码 / 授权 · 自动检测中") : qsTr("等待操作"),
            awaitingConfirmation: qsTr("已扫码 · 请在手机确认"),
            verifying: qsTr("正在验证"),
            cancelled: qsTr("已取消")
        })[auth.state] || qsTr("请选择授权方式")

    title: qsTr("网盘授权") + ((auth.providerName || auth.panId) ? " · " + (auth.providerName || auth.panId) : "")
    modal: true
    width: Math.min(720, (parent?.width || 780) - 32)
    anchors.centerIn: Overlay.overlay
    Overlay.modal: Rectangle { color: Qt.rgba(0.02, 0.03, 0.05, 0.68) }
    background: LiquidGlassPanel {
        tier: "slab"; radius: Theme.radiusLg
        baseColor: Theme.dark ? Qt.rgba(0.07, 0.08, 0.11, 0.96) : Qt.rgba(0.98, 0.98, 0.99, 0.97)
    }
    signal authorized()
    onOpened: { timestamp = Date.now(); startPreferred() }
    onAuthChanged: if (opened) startPreferred()
    onCompleteChanged: if (visible && complete) { authorized(); closeAfterSuccess.restart() }
    onClosed: { closeAfterSuccess.stop(); clearInputs(); method = ""; presenter.cancelAuth() }

    function clearInputs() {
        callback.clear()
        for (let i = 0; i < fieldList.count; ++i) {
            const entry = fieldList.itemAt(i) as LiquidGlassInput
            if (entry) entry.clear()
        }
    }
    function startPreferred() {
        const available = auth.methods || []
        if (method || auth.authAttemptId || !available.length) return
        const preferred = available.find(entry => methodId(entry) === "provider_qr")
            || available.find(entry => ["qr", "device", "device_code"].includes(entry.kind || methodId(entry)))
            || available[0]
        const id = methodId(preferred)
        if (id) start(id)
    }
    function methodId(entry) { return typeof entry === "string" ? entry : entry.methodId || entry.id || entry.kind }
    function start(id) { clearInputs(); timestamp = Date.now(); method = id; presenter.startAuth(id) }
    function send() {
        if (!auth.authAttemptId || presenter.busy || expired || complete) return
        const input = {}
        for (let i = 0; i < fieldList.count; ++i) {
            const entry = fieldList.itemAt(i) as LiquidGlassInput
            if (entry && entry.modelData.required && !entry.text.trim()) { entry.forceActiveFocus(); return }
            if (entry) input[entry.modelData.key] = entry.text
        }
        if (challenge.type === "browser" && callback.text.trim())
            presenter.advanceAuth({type: "browserCallback", panId: auth.panId, url: callback.text.trim()})
        else
            presenter.advanceAuth(fields.length ? {type: "manual", fields: input} : {type: "poll"})
        clearInputs()
    }

    Timer { id: closeAfterSuccess; interval: 600; onTriggered: if (dialog.complete) dialog.close() }
    Timer { running: dialog.visible && !!dialog.auth.expiresAtMs; repeat: true; interval: 1000; onTriggered: dialog.timestamp = Date.now() }
    component Note: Label { Layout.fillWidth: true; color: Theme.textMuted; font.pixelSize: Theme.small; wrapMode: Text.Wrap }
    component Head: Label { color: Theme.textPrimary; font.pixelSize: Theme.heading; font.bold: true }

    contentItem: RowLayout {
        spacing: 16
        LiquidGlassPanel {
            Layout.preferredWidth: Math.round(dialog.width * 0.40); Layout.fillHeight: true
            implicitHeight: methods.implicitHeight + 28; shadow: false; tier: "slab"; radius: Theme.radiusMd
            baseColor: Theme.dark ? Qt.rgba(0.10, 0.11, 0.15, 0.90) : Qt.rgba(0.96, 0.96, 0.97, 0.94)
            ColumnLayout {
                id: methods
                anchors.fill: parent; anchors.margins: 14; spacing: 10
                Head { text: qsTr("授权方式"); font.pixelSize: Theme.body }
                ListView {
                    Layout.fillWidth: true; Layout.preferredHeight: Math.min(count * 36, 120)
                    clip: true; reuseItems: true; spacing: 5; cacheBuffer: 80
                    model: dialog.auth.methods || []
                    delegate: LiquidGlassButton {
                        required property var modelData
                        readonly property string methodId: dialog.methodId(modelData)
                        width: ListView.view.width; compact: true; text: modelData.label || modelData.name || methodId
                        selected: dialog.method === methodId; enabled: !dialog.presenter.busy && !dialog.complete
                        onClicked: dialog.start(methodId)
                    }
                }
                Rectangle {
                    Layout.alignment: Qt.AlignHCenter; Layout.preferredWidth: 196; Layout.preferredHeight: visible ? 196 : 0
                    visible: dialog.isQr || dialog.isDevice || code.status === Image.Ready || !!dialog.auth.qrError
                    color: (code.status === Image.Ready || dialog.expired) ? "#FFFFFF" : Theme.cardBg
                    radius: 14; border.width: 1; border.color: Theme.borderDefault
                    Image {
                        id: code
                        anchors.fill: parent; anchors.margins: 12; source: dialog.visible ? dialog.qrSource : ""
                        visible: status === Image.Ready; fillMode: Image.PreserveAspectFit
                        asynchronous: true; cache: false; smooth: false; sourceSize: Qt.size(480, 480)
                    }
                    Label {
                        anchors.fill: parent; anchors.margins: 12; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter
                        visible: !code.visible && !dialog.expired; wrapMode: Text.Wrap; font.pixelSize: Theme.small
                        color: dialog.auth.qrError ? Theme.errorFg : Theme.textSecondary
                        text: dialog.auth.qrError ? dialog.auth.qrError : ((dialog.isQr || dialog.isDevice) ? qsTr("正在生成二维码…") : qsTr("二维码未就绪"))
                    }
                    Rectangle {
                        anchors.fill: parent; radius: 14; visible: dialog.expired
                        color: Theme.dark ? Qt.rgba(0.05, 0.05, 0.08, 0.88) : Qt.rgba(0.96, 0.96, 0.97, 0.92)
                        LiquidGlassButton {
                            anchors.centerIn: parent; width: parent.width - 28; variant: "accent"; compact: true; iconName: "refresh"
                            text: qsTr("刷新二维码"); enabled: !!dialog.method && !dialog.presenter.busy
                            onClicked: dialog.start(dialog.method)
                        }
                    }
                }
                LiquidGlassButton {
                    Layout.fillWidth: true; compact: true; iconName: "refresh"
                    text: (dialog.isQr || dialog.isDevice || !!dialog.auth.qrError) ? qsTr("刷新二维码") : qsTr("重试当前授权")
                    visible: !dialog.expired && !!dialog.method && (!!dialog.auth.qrError || !!dialog.presenter.error)
                    enabled: !dialog.presenter.busy
                    onClicked: dialog.start(dialog.method)
                }
                Item { Layout.fillHeight: true }
            }
        }
        ColumnLayout {
            Layout.fillWidth: true; Layout.fillHeight: true; spacing: 10
            RowLayout {
                Layout.fillWidth: true; spacing: 8
                Head { text: qsTr("操作指引"); Layout.fillWidth: true }
                Label {
                    text: dialog.statusText; leftPadding: 10; rightPadding: 10; topPadding: 5; bottomPadding: 5
                    font.pixelSize: Theme.small; font.bold: true
                    color: dialog.complete ? Theme.successFg : dialog.expired ? Theme.warningFg : Theme.accentFg
                    background: LiquidGlassPanel { tier: "orb"; shadow: false; baseColor: dialog.complete ? Theme.successBg : dialog.expired ? Theme.warningBg : Theme.accentTint }
                }
            }
            Note {
                text: dialog.isQr ? qsTr("1. 打开对应网盘 App 扫描左侧二维码。\n2. 在手机上确认登录，桌面端会自动检测并完成授权。\n3. 也可点击下方在浏览器打开官方登录页，或切换到手动填写 Cookie / 凭据。")
                    : dialog.isDevice ? qsTr("1. 扫描左侧二维码，或点击下方按钮在浏览器打开授权链接。\n2. 在页面中确认登录后，桌面端会自动检测并完成授权。\n3. 也可切换到手动凭据填写 Access Token / Refresh Token。")
                    : dialog.challenge.type === "browser" ? qsTr("1. 在浏览器打开授权链接。\n2. 按页面提示输入验证码或粘贴回调地址。\n3. 点击提交或检查授权状态。")
                    : dialog.isManual ? (dialog.auth.manualHint || qsTr("当前版本采用本机手动凭据方式（Cookie / Refresh Token），仅加密保存于本机安全存储。"))
                    : (dialog.auth.manualHint || qsTr("选择左侧可用授权方式并按要求完成验证。凭据将仅保存在本地安全存储中。"))
            }
            Note { text: dialog.presenter.error; visible: !!text; color: Theme.errorFg }
            RowLayout {
                visible: !!dialog.webLoginUrl && !dialog.complete && (dialog.isManual || dialog.isQr); Layout.fillWidth: true; spacing: 6
                LiquidGlassButton {
                    text: dialog.isManual ? qsTr("在浏览器打开官方登录页") : qsTr("打开官方登录页")
                    compact: true; iconName: "external"
                    onClicked: Qt.openUrlExternally(dialog.webLoginUrl)
                }
            }
            ColumnLayout {
                visible: !!dialog.verificationUrl && !dialog.isQr && !dialog.expired && !dialog.complete; Layout.fillWidth: true; spacing: 6
                LiquidGlassInput { id: link; Layout.fillWidth: true; compact: true; iconName: "external"; text: parent.visible ? dialog.verificationUrl : ""; readOnly: true; selectByMouse: true; Accessible.name: qsTr("授权链接") }
                RowLayout {
                    spacing: 6
                    LiquidGlassButton { text: qsTr("打开链接"); compact: true; iconName: "external"; onClicked: Qt.openUrlExternally(dialog.verificationUrl) }
                    LiquidGlassButton { text: qsTr("复制链接"); compact: true; onClicked: { link.selectAll(); link.copy(); link.deselect() } }
                }
            }
            RowLayout {
                visible: !!dialog.challenge.userCode && !dialog.expired && !dialog.complete; Layout.fillWidth: true; spacing: 6
                LiquidGlassInput { id: userCode; Layout.fillWidth: true; compact: true; iconName: "lock"; readOnly: true; text: parent.visible ? dialog.challenge.userCode || "" : ""; Accessible.name: qsTr("设备验证码") }
                LiquidGlassButton { text: qsTr("复制验证码"); compact: true; onClicked: { userCode.selectAll(); userCode.copy(); userCode.deselect() } }
            }
            Repeater {
                id: fieldList
                model: dialog.expired || dialog.complete ? [] : dialog.fields
                delegate: LiquidGlassInput {
                    required property var modelData
                    Layout.fillWidth: true; compact: true; placeholderText: modelData.label || modelData.key
                    Accessible.name: placeholderText; echoMode: modelData.secret ? TextInput.Password : TextInput.Normal
                    onAccepted: dialog.send()
                }
            }
            LiquidGlassInput {
                id: callback
                Layout.fillWidth: true; compact: true; iconName: "lock"; clearable: true
                visible: dialog.challenge.type === "browser" && !dialog.expired && !dialog.complete
                echoMode: TextInput.Password; placeholderText: qsTr("粘贴授权回调地址"); Accessible.name: placeholderText
                onAccepted: dialog.send()
            }
            Item { Layout.fillHeight: true }
            RowLayout {
                Layout.alignment: Qt.AlignRight; spacing: 8
                LiquidGlassButton { text: qsTr("关闭"); variant: "secondary"; onClicked: dialog.close() }
                LiquidGlassButton {
                    text: dialog.fields.length ? qsTr("提交授权") : qsTr("立即检查状态"); variant: "primary"
                    visible: !!dialog.auth.authAttemptId && !dialog.complete; enabled: !dialog.presenter.busy && !dialog.expired
                    onClicked: dialog.send()
                }
            }
        }
    }
}
