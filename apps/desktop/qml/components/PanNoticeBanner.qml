pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Rectangle {
    id: bannerRoot

    property var notice: null
    property bool busy: false
    property Item backdropSource: null

    signal openSettingsRequested(string panId)
    signal retryRequested()

    readonly property string errorCode: (notice && notice.error_code) ? String(notice.error_code) : ""
    readonly property string panId: (notice && notice.pan) ? String(notice.pan) : ""
    readonly property string messageText: (notice && notice.message) ? String(notice.message) : ""
    readonly property bool isAuthError: errorCode === "PAN_AUTH_REQUIRED" || errorCode === "PAN_AUTH_EXPIRED"
    readonly property bool isQuotaFull: errorCode === "PAN_QUOTA_FULL"
    readonly property bool isSiteUnavailable: errorCode === "SITE_UNAVAILABLE"
    readonly property color toneColor: isQuotaFull ? Theme.err : (isSiteUnavailable ? Theme.tx2 : Theme.warn)

    function panLabel(id) {
        var labels = {
            "quark": "夸克网盘",
            "uc": "UC 网盘",
            "aliyun": "阿里云盘",
            "baidu": "百度网盘",
            "p115": "115 网盘",
            "115": "115 网盘",
            "p189": "天翼云盘",
            "189": "天翼云盘",
            "p123": "123 云盘",
            "123": "123 云盘",
            "p139": "移动云盘",
            "139": "移动云盘",
            "xunlei": "迅雷云盘"
        }
        var key = String(id || "").trim().toLowerCase()
        return labels[key] || (id ? String(id) : "")
    }

    readonly property string titleText: {
        var label = panLabel(panId)
        var suffix = label.length > 0 ? (" · " + label) : ""
        if (errorCode === "PAN_AUTH_REQUIRED") return "需要配置网盘凭证" + suffix
        if (errorCode === "PAN_AUTH_EXPIRED") return "网盘凭证已失效" + suffix
        if (errorCode === "PAN_QUOTA_FULL") return "网盘空间已满" + suffix
        if (errorCode === "SITE_UNAVAILABLE") return "站源暂时不可用"
        return "网盘 / 站源提示" + suffix
    }

    visible: notice !== null && errorCode.length > 0
    implicitHeight: bannerCol.implicitHeight + 24
    radius: Theme.radiusLg
    color: Theme.surfaceWell
    border.width: 1
    border.color: Qt.alpha(toneColor, 0.38)

    Rectangle {
        anchors.fill: parent
        radius: bannerRoot.radius
        color: Qt.alpha(bannerRoot.toneColor, 0.10)
    }

    ColumnLayout {
        id: bannerCol
        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; margins: 12 }
        spacing: 10

        RowLayout {
            Layout.fillWidth: true
            spacing: 10

            IrisIcon {
                name: bannerRoot.isQuotaFull ? "hdd" : (bannerRoot.isSiteUnavailable ? "info" : "shield")
                size: 16
                color: bannerRoot.toneColor
                Layout.alignment: Qt.AlignTop
                Layout.topMargin: 2
            }

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 3

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8

                    Text {
                        Layout.fillWidth: true
                        text: bannerRoot.titleText
                        color: bannerRoot.toneColor
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                    }

                    Text {
                        visible: bannerRoot.errorCode.length > 0
                        text: bannerRoot.errorCode
                        color: Qt.alpha(bannerRoot.toneColor, 0.85)
                        font.pixelSize: 11
                        font.features: ({ "tnum": 1 })
                    }
                }

                Text {
                    visible: bannerRoot.messageText.length > 0
                    Layout.fillWidth: true
                    text: bannerRoot.messageText
                    color: Theme.tx
                    font.pixelSize: Theme.fontMicro
                    lineHeight: 1.45
                    wrapMode: Text.WordWrap
                }
            }
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: 8

            Item { Layout.fillWidth: true }

            CinemaPillButton {
                visible: bannerRoot.isAuthError || bannerRoot.isQuotaFull
                variant: "primary"
                buttonHeight: 30
                fontSize: Theme.fontMicro
                iconName: "key"
                iconSize: 12
                enabled: !bannerRoot.busy
                text: "前往网盘设置"
                onClicked: bannerRoot.openSettingsRequested(bannerRoot.panId)
            }

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 30
                fontSize: Theme.fontMicro
                backdropSource: bannerRoot.backdropSource
                iconName: "refresh"
                iconSize: 12
                enabled: !bannerRoot.busy
                text: "重试"
                onClicked: bannerRoot.retryRequested()
            }
        }
    }
}
