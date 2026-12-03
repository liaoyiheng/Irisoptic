pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

ColumnLayout {
    id: tmdbRoot

    property Item backdropSource: null
    property bool showTmdbKey: false
    property bool tmdbTesting: false
    property string tmdbTestStatus: ""
    property string tmdbTestMessage: ""
    property int tmdbTestLatencyMs: -1

    signal toastRequested(string message)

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

    spacing: 0

    function applyConfigToForm(cfg) {
        var c = cfg || ({})
        tmdbApiKeyInput.text = String(c.api_key || "")
        var reg = String(c.region || "CN").trim().toUpperCase()
        tmdbRegionInput.text = reg.length > 0 ? reg : "CN"
        tmdbApiBaseInput.text = String(c.api_base_url || "")
        tmdbImageBaseInput.text = String(c.image_base_url || "")
    }

    function currentFormConfig() {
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

    Connections {
        target: CoreBridge
        function onTmdbConnectionTested(ok, result, error) {
            tmdbRoot.tmdbTesting = false
            var res = result || ({})
            var passed = ok && Boolean(res.ok)
            tmdbRoot.tmdbTestStatus = passed ? "ok" : "err"
            tmdbRoot.tmdbTestLatencyMs = (res.latency_ms !== undefined && res.latency_ms !== null)
                ? Number(res.latency_ms)
                : -1
            if (passed) {
                tmdbRoot.tmdbTestMessage = String(res.message || "TMDB 连接正常")
            } else {
                tmdbRoot.tmdbTestMessage = String(res.message || error || "TMDB 连接失败")
            }
        }
    }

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
                echoMode: tmdbRoot.showTmdbKey ? TextInput.Normal : TextInput.Password
                placeholderText: "粘贴 TMDB v3 API Key 或 v4 Read Access Token"
                Accessible.name: "TMDB API Key 或 Read Access Token"
            }

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 34
                fontSize: Theme.fontLabel
                backdropSource: tmdbRoot.backdropSource
                iconName: tmdbRoot.showTmdbKey ? "eyeoff" : "eye"
                iconSize: 14
                text: tmdbRoot.showTmdbKey ? "隐藏" : "显示"
                Accessible.name: tmdbRoot.showTmdbKey ? "隐藏密钥" : "显示密钥"
                onClicked: tmdbRoot.showTmdbKey = !tmdbRoot.showTmdbKey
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
                    model: tmdbRoot.tmdbRegionPresets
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
                    var cfg = tmdbRoot.currentFormConfig()
                    if (CoreBridge.setTmdbConfig(cfg)) {
                        tmdbRoot.applyConfigToForm(CoreBridge.getTmdbConfig())
                        tmdbRoot.toastRequested("TMDB 配置已保存并应用")
                    } else {
                        tmdbRoot.toastRequested("保存 TMDB 配置失败：" + (CoreBridge.lastError || "未知错误"))
                    }
                }
            }

            CinemaPillButton {
                variant: "glass"
                buttonHeight: 34
                fontSize: Theme.fontLabel
                backdropSource: tmdbRoot.backdropSource
                iconName: "globe"
                iconSize: 13
                enabled: !tmdbRoot.tmdbTesting
                text: tmdbRoot.tmdbTesting ? "正在测试连接..." : "测试连通性"
                onClicked: {
                    tmdbRoot.tmdbTesting = true
                    tmdbRoot.tmdbTestStatus = ""
                    tmdbRoot.tmdbTestMessage = ""
                    tmdbRoot.tmdbTestLatencyMs = -1
                    CoreBridge.testTmdbConnectionAsync(tmdbRoot.currentFormConfig())
                }
            }

            Rectangle {
                visible: tmdbRoot.tmdbTestStatus.length > 0
                Layout.fillWidth: true
                implicitHeight: 32
                radius: height / 2
                color: tmdbRoot.tmdbTestStatus === "ok"
                    ? Qt.alpha(Theme.ok, 0.14)
                    : Qt.alpha(Theme.err, 0.14)
                border.width: 1
                border.color: tmdbRoot.tmdbTestStatus === "ok"
                    ? Qt.alpha(Theme.ok, 0.42)
                    : Qt.alpha(Theme.err, 0.42)

                RowLayout {
                    anchors { fill: parent; leftMargin: 12; rightMargin: 12 }
                    spacing: 8

                    Rectangle {
                        width: 8
                        height: 8
                        radius: 4
                        color: tmdbRoot.tmdbTestStatus === "ok" ? Theme.ok : Theme.err
                    }

                    Text {
                        Layout.fillWidth: true
                        text: tmdbRoot.tmdbTestMessage + (tmdbRoot.tmdbTestLatencyMs >= 0
                            ? (" · " + tmdbRoot.tmdbTestLatencyMs + " ms")
                            : "")
                        color: tmdbRoot.tmdbTestStatus === "ok" ? Theme.ok : Theme.err
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.Medium
                        font.features: ({ "tnum": 1 })
                        elide: Text.ElideRight
                    }
                }
            }

            Item {
                visible: tmdbRoot.tmdbTestStatus.length === 0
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
