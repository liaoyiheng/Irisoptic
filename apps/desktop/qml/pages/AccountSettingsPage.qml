import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: accountPage
    signal backRequested()

    property int activeCheckIndex: -1
    property int qrTargetIndex: -1
    property string qrTargetName: ""

    function statusLabel(status) {
        switch (status) {
        case "valid": return "有效"
        case "checking": return "检查中"
        case "unverified": return "待确认"
        case "expired": return "已失效"
        default: return "未登录"
        }
    }

    function statusColor(status) {
        switch (status) {
        case "valid": return Theme.ok
        case "checking": return Theme.info
        case "unverified": return Theme.warn
        case "expired": return Theme.err
        default: return Theme.tx3
        }
    }

    function statusGuidance(status) {
        switch (status) {
        case "valid":
            return "凭据已安全保存至 Windows 凭据管理器，可正常访问对应资源。"
        case "checking":
            return "正在联网校验当前会话状态，请稍候…"
        case "unverified":
            return "当前因断网、超时或接口限流暂无法确认，本地凭据已保留，无需重新扫码。"
        case "expired":
            return "授权令牌已失效或被远端撤销，需要点击「重新登录」重新扫码授权。"
        default:
            return "尚未绑定账号，按需点击「重新登录」通过扫码完成授权。"
        }
    }

    function startCheck(index) {
        if (index < 0 || index >= accountsModel.count) return
        if (accountsModel.get(index).status === "logged_out") return
        var prevStatus = accountsModel.get(index).status
        accountsModel.setProperty(index, "previousStatus", prevStatus)
        accountsModel.setProperty(index, "status", "checking")
        accountPage.activeCheckIndex = index
        checkTimer.restart()
    }

    function openQrLogin(index) {
        if (index < 0 || index >= accountsModel.count) return
        accountPage.qrTargetIndex = index
        accountPage.qrTargetName = accountsModel.get(index).platformName
        qrLoginDialog.open()
    }

    function signOutAccount(index) {
        if (index < 0 || index >= accountsModel.count) return
        accountsModel.setProperty(index, "accountName", "未绑定")
        accountsModel.setProperty(index, "status", "logged_out")
        accountsModel.setProperty(index, "lastChecked", "未检查")
    }

    ListModel {
        id: accountsModel
        ListElement {
            platformId: "aliyun_drive"
            platformName: "阿里云盘"
            category: "网盘"
            accountName: "iris_cloud_01"
            status: "valid"
            previousStatus: "valid"
            lastChecked: "刚刚"
        }
        ListElement {
            platformId: "quark_drive"
            platformName: "夸克网盘"
            category: "网盘"
            accountName: "quark_media"
            status: "unverified"
            previousStatus: "unverified"
            lastChecked: "10 分钟前"
        }
        ListElement {
            platformId: "bilibili_vod"
            platformName: "哔哩哔哩影视"
            category: "影视平台"
            accountName: "bili_tv_user"
            status: "expired"
            previousStatus: "expired"
            lastChecked: "2 小时前"
        }
        ListElement {
            platformId: "drive_115"
            platformName: "115 网盘"
            category: "网盘"
            accountName: "未绑定"
            status: "logged_out"
            previousStatus: "logged_out"
            lastChecked: "未检查"
        }
    }

    Timer {
        id: checkTimer
        interval: 600
        repeat: false
        onTriggered: {
            var idx = accountPage.activeCheckIndex
            if (idx < 0 || idx >= accountsModel.count) return
            var prev = accountsModel.get(idx).previousStatus
            var nextStatus = (prev === "expired") ? "expired" : "valid"
            accountsModel.setProperty(idx, "status", nextStatus)
            accountsModel.setProperty(idx, "lastChecked", "刚刚")
            accountPage.activeCheckIndex = -1
        }
    }

    ScrollView {
        anchors.fill: parent
        clip: true
        contentWidth: availableWidth

        ColumnLayout {
            width: parent.width
            spacing: 18

            RowLayout {
                Layout.fillWidth: true
                Layout.topMargin: 28
                Layout.leftMargin: 28
                Layout.rightMargin: 28
                spacing: 12

                Button {
                    text: "← 返回设置"
                    onClicked: accountPage.backRequested()
                }

                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 2

                    Text {
                        text: "账号与授权"
                        color: Theme.tx
                        font.pixelSize: 22
                        font.weight: Font.DemiBold
                    }

                    Text {
                        text: "管理网盘与影视平台会话；凭据通过 Windows 凭据管理器隔离保存"
                        color: Theme.tx2
                        font.pixelSize: 13
                    }
                }
            }

            Rectangle {
                Layout.fillWidth: true
                Layout.maximumWidth: 760
                Layout.leftMargin: 28
                Layout.rightMargin: 28
                implicitHeight: legendRow.implicitHeight + 24
                radius: Theme.radiusMd
                color: Theme.bgElev
                border.color: Theme.line2
                border.width: 1

                RowLayout {
                    id: legendRow
                    anchors.fill: parent
                    anchors.margins: 12
                    spacing: 16

                    Text {
                        text: "状态说明："
                        color: Theme.tx2
                        font.pixelSize: 12
                        font.weight: Font.Medium
                    }

                    Text { text: "● 未登录"; color: Theme.tx3; font.pixelSize: 12 }
                    Text { text: "● 有效"; color: Theme.ok; font.pixelSize: 12 }
                    Text { text: "● 检查中"; color: Theme.info; font.pixelSize: 12 }
                    Text { text: "● 待确认（断网/限流，无需重扫）"; color: Theme.warn; font.pixelSize: 12 }
                    Text { text: "● 已失效（需重新扫码）"; color: Theme.err; font.pixelSize: 12 }
                    Item { Layout.fillWidth: true }
                }
            }

            Repeater {
                model: accountsModel

                delegate: Rectangle {
                    required property int index
                    required property string platformName
                    required property string category
                    required property string accountName
                    required property string status
                    required property string lastChecked

                    Layout.fillWidth: true
                    Layout.maximumWidth: 760
                    Layout.leftMargin: 28
                    Layout.rightMargin: 28
                    implicitHeight: cardCol.implicitHeight + 32
                    radius: Theme.radiusLg
                    color: Theme.bgElev
                    border.color: status === "expired" ? Theme.err : Theme.line2
                    border.width: 1

                    ColumnLayout {
                        id: cardCol
                        anchors.fill: parent
                        anchors.margins: 16
                        spacing: 10

                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 10

                            Text {
                                text: platformName
                                color: Theme.tx
                                font.pixelSize: 16
                                font.weight: Font.DemiBold
                            }

                            Rectangle {
                                radius: Theme.radiusSm
                                color: Theme.fill2
                                implicitWidth: catLabel.implicitWidth + 12
                                implicitHeight: catLabel.implicitHeight + 6

                                Text {
                                    id: catLabel
                                    anchors.centerIn: parent
                                    text: category
                                    color: Theme.tx2
                                    font.pixelSize: 11
                                }
                            }

                            Item { Layout.fillWidth: true }

                            Rectangle {
                                radius: Theme.radiusSm
                                color: Qt.rgba(
                                    accountPage.statusColor(status).r,
                                    accountPage.statusColor(status).g,
                                    accountPage.statusColor(status).b,
                                    0.16
                                )
                                border.color: accountPage.statusColor(status)
                                border.width: 1
                                implicitWidth: badgeText.implicitWidth + 16
                                implicitHeight: badgeText.implicitHeight + 8

                                Text {
                                    id: badgeText
                                    anchors.centerIn: parent
                                    text: accountPage.statusLabel(status)
                                    color: accountPage.statusColor(status)
                                    font.pixelSize: 12
                                    font.weight: Font.DemiBold
                                }
                            }
                        }

                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 24

                            Text {
                                text: "账号：" + accountName
                                color: Theme.tx2
                                font.pixelSize: 13
                            }

                            Text {
                                text: "上次检查：" + lastChecked
                                color: Theme.tx3
                                font.pixelSize: 12
                            }
                        }

                        Text {
                            Layout.fillWidth: true
                            wrapMode: Text.WordWrap
                            text: accountPage.statusGuidance(status)
                            color: status === "unverified"
                                   ? Theme.warn
                                   : (status === "expired" ? Theme.err : Theme.tx2)
                            font.pixelSize: 12
                        }

                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 10

                            Button {
                                text: status === "checking" ? "检查中…" : "立即检查"
                                enabled: status !== "logged_out" && status !== "checking"
                                onClicked: accountPage.startCheck(index)
                            }

                            Button {
                                text: status === "logged_out" ? "扫码登录" : "重新登录"
                                highlighted: status === "expired" || status === "logged_out"
                                onClicked: accountPage.openQrLogin(index)
                            }

                            Button {
                                text: "退出"
                                enabled: status !== "logged_out"
                                onClicked: accountPage.signOutAccount(index)
                            }

                            Item { Layout.fillWidth: true }
                        }
                    }
                }
            }

            Item { Layout.preferredHeight: 24 }
        }
    }

    Dialog {
        id: qrLoginDialog
        anchors.centerIn: parent
        modal: true
        width: 380
        title: accountPage.qrTargetName + " · 扫码授权"
        standardButtons: Dialog.Cancel

        ColumnLayout {
            width: parent.width
            spacing: 14

            Text {
                Layout.fillWidth: true
                wrapMode: Text.WordWrap
                text: "请使用「" + accountPage.qrTargetName + "」手机客户端扫描下方二维码完成按需授权。授权凭据仅写入本机 Windows 凭据管理器。"
                color: Theme.tx2
                font.pixelSize: 12
            }

            Rectangle {
                Layout.alignment: Qt.AlignHCenter
                width: 180
                height: 180
                radius: Theme.radiusMd
                color: Theme.bgElev2
                border.color: Theme.accentLine
                border.width: 1

                ColumnLayout {
                    anchors.centerIn: parent
                    spacing: 8

                    Text {
                        Layout.alignment: Qt.AlignHCenter
                        text: "QR"
                        color: Theme.accent
                        font.pixelSize: 36
                        font.weight: Font.Bold
                    }

                    Text {
                        Layout.alignment: Qt.AlignHCenter
                        text: "二维码会话骨架"
                        color: Theme.tx2
                        font.pixelSize: 12
                    }
                }
            }

            Button {
                Layout.fillWidth: true
                text: "完成扫码（骨架演示）"
                highlighted: true
                onClicked: {
                    var idx = accountPage.qrTargetIndex
                    if (idx >= 0 && idx < accountsModel.count) {
                        var currentName = accountsModel.get(idx).accountName
                        if (currentName === "未绑定") {
                            accountsModel.setProperty(idx, "accountName", "iris_user_" + (idx + 1))
                        }
                        accountsModel.setProperty(idx, "status", "valid")
                        accountsModel.setProperty(idx, "lastChecked", "刚刚")
                    }
                    qrLoginDialog.close()
                }
            }
        }
    }
}
