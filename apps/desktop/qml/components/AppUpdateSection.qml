pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Item {
    id: root

    property Item backdropSource: null
    property bool checking: false
    property bool hasChecked: false
    property var checkResult: null
    property string checkError: ""
    property var downloadStatus: ({ state: "idle", percent: 0, downloaded_bytes: 0, total_bytes: 0, speed_bytes_per_sec: 0 })
    property bool sourceSettingsOpen: false
    property string configFeedback: ""
    property color configFeedbackTone: Theme.ok
    property string installError: ""

    readonly property string dlState: String((downloadStatus && downloadStatus.state) || "idle")
    readonly property bool isDownloading: dlState === "downloading" || dlState === "verifying"
    readonly property bool showDownloadArea: dlState === "downloading" || dlState === "verifying" || dlState === "ready" || dlState === "failed" || dlState === "cancelled"
    readonly property bool hasUpdate: Boolean(checkResult && checkResult.has_update)
    readonly property var pkgInfo: (checkResult && checkResult.package) ? checkResult.package : null

    implicitHeight: cardCol.implicitHeight + 36

    function formatBytes(bytes) {
        const val = Number(bytes || 0)
        if (val <= 0) return "0 B"
        if (val < 1024) return val + " B"
        if (val < 1024 * 1024) return (val / 1024).toFixed(1) + " KB"
        if (val < 1024 * 1024 * 1024) return (val / (1024 * 1024)).toFixed(1) + " MB"
        return (val / (1024 * 1024 * 1024)).toFixed(2) + " GB"
    }

    function formatSpeed(bps) {
        const val = Number(bps || 0)
        if (val <= 0) return "--"
        if (val < 1024 * 1024) return (val / 1024).toFixed(1) + " KB/s"
        return (val / (1024 * 1024)).toFixed(2) + " MB/s"
    }

    function pkgTypeLabel(pkgType) {
        if (pkgType === "portable_zip") return "绿色便携包 (.zip)"
        if (pkgType === "installer") return "Windows 安装包"
        return String(pkgType || "安装包")
    }

    function dlStateLabel() {
        if (dlState === "downloading") return "正在下载更新包…"
        if (dlState === "verifying") return "正在校验 SHA-256 完整性…"
        if (dlState === "ready") return "安装包已就绪，校验通过"
        if (dlState === "failed") return "下载或校验失败"
        if (dlState === "cancelled") return "已取消下载"
        return ""
    }

    function loadConfigFields() {
        const cfg = CoreBridge.getAppUpdateConfig() || ({})
        manifestUrlField.text = String(cfg.manifest_url || "")
        const mirrors = Array.isArray(cfg.mirror_urls) ? cfg.mirror_urls : []
        mirrorUrlsArea.text = mirrors.join("\n")
    }

    function saveSourceConfig() {
        const rawLines = String(mirrorUrlsArea.text || "").split(/\r?\n/)
        const mirrors = []
        for (let i = 0; i < rawLines.length; ++i) {
            const line = rawLines[i].trim()
            if (line.length > 0) mirrors.push(line)
        }
        const res = CoreBridge.saveAppUpdateConfig(manifestUrlField.text.trim(), mirrors)
        if (res && res.ok) {
            configFeedbackTone = Theme.ok
            configFeedback = "更新源配置已保存"
        } else {
            configFeedbackTone = Theme.err
            configFeedback = "保存失败：" + String((res && res.error) || CoreBridge.lastError || "未知错误")
        }
    }

    Component.onCompleted: {
        loadConfigFields()
        downloadStatus = CoreBridge.getAppUpdateDownloadStatus() || downloadStatus
    }

    Connections {
        target: CoreBridge
        function onAppUpdateCheckFinished(ok, result, error) {
            root.checking = false
            root.hasChecked = true
            root.checkResult = ok ? result : null
            root.checkError = ok ? "" : String(error || "检查更新失败")
        }
        function onAppUpdateDownloadStatusChanged(status) {
            if (status) root.downloadStatus = status
        }
        function onAppUpdateDownloadFinished(ok, status, error) {
            if (status) root.downloadStatus = status
            if (!ok && error) root.installError = String(error)
        }
    }

    GlassSurface {
        anchors.fill: parent
        variant: "surface"
        radius: Theme.radiusXl
        backdropSource: root.backdropSource
    }

    ColumnLayout {
        id: cardCol
        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 20; rightMargin: 20 }
        spacing: 12

        RowLayout {
            Layout.fillWidth: true
            spacing: 10

            IrisIcon { name: "download"; size: 16; color: Theme.accent }

            Text {
                text: "应用在线更新"
                color: Theme.tx
                font.pixelSize: Theme.fontSectionTitle
                font.weight: Font.Bold
            }

            Rectangle {
                Layout.preferredWidth: verBadgeText.implicitWidth + 16
                Layout.preferredHeight: 24
                radius: 12
                color: Theme.fill
                border.width: 1
                border.color: Theme.line
                Text {
                    id: verBadgeText
                    anchors.centerIn: parent
                    text: "v" + CoreBridge.appVersion
                    color: Theme.tx2
                    font.pixelSize: Theme.fontCaption
                    font.weight: Font.DemiBold
                    font.features: ({ "tnum": 1 })
                }
            }

            Rectangle {
                visible: root.hasUpdate || (root.hasChecked && root.checkError.length === 0)
                Layout.preferredWidth: statePillText.implicitWidth + 16
                Layout.preferredHeight: 24
                radius: 12
                color: root.hasUpdate
                    ? Qt.alpha(root.checkResult.mandatory ? Theme.err : Theme.accent, 0.14)
                    : Qt.alpha(Theme.ok, 0.14)
                Text {
                    id: statePillText
                    anchors.centerIn: parent
                    text: root.hasUpdate ? (root.checkResult.mandatory ? "强制更新" : "发现新版本") : "已是最新"
                    color: root.hasUpdate ? (root.checkResult.mandatory ? Theme.err : Theme.accent) : Theme.ok
                    font.pixelSize: Theme.fontCaption
                    font.weight: Font.DemiBold
                }
            }

            Item { Layout.fillWidth: true }

            CinemaPillButton {
                variant: "primary"
                buttonHeight: 36
                fontSize: Theme.fontLabel
                iconName: "refresh"
                iconSize: 13
                enabled: !root.checking && !root.isDownloading
                text: root.checking ? "检查中…" : "检查更新"
                onClicked: {
                    root.checking = true
                    root.checkError = ""
                    root.installError = ""
                    CoreBridge.checkAppUpdateAsync(true)
                }
            }
        }

        Rectangle {
            visible: root.checkError.length > 0
            Layout.fillWidth: true
            Layout.preferredHeight: checkErrText.implicitHeight + 18
            radius: Theme.radiusMd
            color: Qt.alpha(Theme.err, Theme.darkMode ? 0.12 : 0.08)
            border.width: 1
            border.color: Qt.alpha(Theme.err, 0.30)
            Text {
                id: checkErrText
                anchors { fill: parent; margins: 10 }
                text: root.checkError
                color: Theme.err
                font.pixelSize: Theme.fontCaption
                wrapMode: Text.WordWrap
            }
        }

        Text {
            visible: root.hasChecked && root.checkError.length === 0 && !root.hasUpdate && root.checkResult !== null
            Layout.fillWidth: true
            text: "当前已是最新版本 v" + CoreBridge.appVersion
                + (root.checkResult && root.checkResult.is_ignored ? ("（已忽略 v" + String(root.checkResult.latest_version || "") + "）") : "")
            color: Theme.tx3
            font.pixelSize: Theme.fontLabel
        }

        ColumnLayout {
            visible: root.hasUpdate
            Layout.fillWidth: true
            spacing: 10

            Flow {
                Layout.fillWidth: true
                spacing: 8
                Text {
                    text: "新版本 v" + String((root.checkResult && root.checkResult.latest_version) || "")
                    color: Theme.tx
                    font.pixelSize: Theme.fontBody
                    font.weight: Font.Bold
                    font.features: ({ "tnum": 1 })
                }
                Text {
                    visible: root.checkResult && String(root.checkResult.published_at || "").length > 0
                    text: "· 发布于 " + String((root.checkResult && root.checkResult.published_at) || "").slice(0, 10)
                    color: Theme.tx3
                    font.pixelSize: Theme.fontLabel
                }
                Text {
                    visible: root.pkgInfo !== null
                    text: root.pkgInfo
                        ? ("· " + root.pkgTypeLabel(root.pkgInfo.package_type || root.pkgInfo.packageType) + " · " + root.formatBytes(root.pkgInfo.size))
                        : ""
                    color: Theme.tx2
                    font.pixelSize: Theme.fontLabel
                    font.features: ({ "tnum": 1 })
                }
            }

            Rectangle {
                Layout.fillWidth: true
                Layout.preferredHeight: notesText.implicitHeight + 20
                radius: Theme.radiusMd
                color: Theme.surfaceWell
                border.width: 1
                border.color: Theme.line
                Text {
                    id: notesText
                    anchors { left: parent.left; right: parent.right; top: parent.top; margins: 10 }
                    text: String((root.checkResult && root.checkResult.release_notes) || "暂无更新日志")
                    color: Theme.tx2
                    font.pixelSize: Theme.fontLabel
                    wrapMode: Text.WordWrap
                }
            }

            RowLayout {
                visible: !root.isDownloading && root.dlState !== "ready"
                Layout.fillWidth: true
                spacing: 8
                CinemaPillButton {
                    variant: "cinema"
                    buttonHeight: 36
                    fontSize: Theme.fontLabel
                    iconName: "download"
                    iconSize: 13
                    enabled: root.pkgInfo !== null
                    text: (root.dlState === "failed" || root.dlState === "cancelled") ? "重新下载更新" : "立即下载更新"
                    onClicked: {
                        root.installError = ""
                        CoreBridge.startAppUpdateDownloadAsync(String(root.checkResult.latest_version || ""), root.pkgInfo)
                    }
                }
                CinemaPillButton {
                    visible: root.checkResult && !root.checkResult.mandatory
                    variant: "glass"
                    buttonHeight: 36
                    fontSize: Theme.fontLabel
                    backdropSource: root.backdropSource
                    text: "忽略此版本"
                    onClicked: {
                        const ver = String((root.checkResult && root.checkResult.latest_version) || "")
                        if (CoreBridge.setIgnoredUpdateVersion(ver)) {
                            root.checkResult = null
                            root.hasChecked = false
                        }
                    }
                }
            }
        }

        ColumnLayout {
            visible: root.showDownloadArea
            Layout.fillWidth: true
            spacing: 8

            RowLayout {
                Layout.fillWidth: true
                spacing: 8
                Text {
                    Layout.fillWidth: true
                    text: root.dlStateLabel()
                    color: root.dlState === "ready" ? Theme.ok : (root.dlState === "failed" ? Theme.err : Theme.tx)
                    font.pixelSize: Theme.fontLabel
                    font.weight: Font.DemiBold
                }
                Text {
                    visible: root.dlState === "downloading" || root.dlState === "verifying" || root.dlState === "ready"
                    text: root.formatBytes(root.downloadStatus.downloaded_bytes)
                        + (Number(root.downloadStatus.total_bytes || 0) > 0 ? (" / " + root.formatBytes(root.downloadStatus.total_bytes)) : "")
                        + (root.dlState === "downloading" ? (" · " + root.formatSpeed(root.downloadStatus.speed_bytes_per_sec)) : "")
                        + " · " + Number(root.downloadStatus.percent || 0) + "%"
                    color: Theme.tx2
                    font.pixelSize: Theme.fontCaption
                    font.features: ({ "tnum": 1 })
                }
            }

            Rectangle {
                Layout.fillWidth: true
                Layout.preferredHeight: 6
                radius: 3
                color: Theme.surfaceWell
                clip: true
                Rectangle {
                    height: parent.height
                    radius: 3
                    width: Math.max(0, Math.min(1, Number(root.downloadStatus.percent || 0) / 100)) * parent.width
                    color: Theme.accent
                    Behavior on width { NumberAnimation { duration: Motion.reduced ? 0 : Theme.durProgressMs } }
                }
            }

            Text {
                visible: root.installError.length > 0 || (root.dlState === "failed" && String((root.downloadStatus && root.downloadStatus.error) || "").length > 0)
                Layout.fillWidth: true
                text: root.installError.length > 0 ? root.installError : String((root.downloadStatus && root.downloadStatus.error) || "")
                color: Theme.err
                font.pixelSize: Theme.fontCaption
                wrapMode: Text.WordWrap
            }

            RowLayout {
                Layout.fillWidth: true
                spacing: 8
                CinemaPillButton {
                    visible: root.dlState === "downloading"
                    variant: "glass"
                    buttonHeight: 34
                    fontSize: Theme.fontLabel
                    iconName: "x"
                    iconSize: 13
                    backdropSource: root.backdropSource
                    text: "取消"
                    onClicked: CoreBridge.cancelAppUpdateDownload()
                }
                CinemaPillButton {
                    visible: root.dlState === "ready"
                    variant: "cinema"
                    buttonHeight: 36
                    fontSize: Theme.fontLabel
                    iconName: "check"
                    iconSize: 14
                    text: "立即安装并重启"
                    onClicked: {
                        root.installError = ""
                        const res = CoreBridge.installDownloadedUpdate(
                            String(root.downloadStatus.local_path || ""),
                            String(root.downloadStatus.package_type || "")
                        )
                        if (!res || !res.ok) root.installError = String((res && res.error) || "启动安装失败")
                    }
                }
                CinemaPillButton {
                    visible: root.dlState === "failed" || root.dlState === "cancelled"
                    variant: "glass"
                    buttonHeight: 34
                    fontSize: Theme.fontLabel
                    backdropSource: root.backdropSource
                    text: "清除状态"
                    onClicked: {
                        root.installError = ""
                        CoreBridge.resetAppUpdateDownloadStatus()
                    }
                }
            }
        }

        Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.line }

        Button {
            id: sourceToggleBtn
            Layout.fillWidth: true
            Layout.preferredHeight: 30
            padding: 0
            hoverEnabled: true
            onClicked: root.sourceSettingsOpen = !root.sourceSettingsOpen
            HoverHandler { cursorShape: Qt.PointingHandCursor }
            background: null
            contentItem: RowLayout {
                spacing: 8
                IrisIcon { name: "globe"; size: 14; color: Theme.tx3 }
                Text {
                    Layout.fillWidth: true
                    text: "更新源设置（静态清单与镜像）"
                    color: sourceToggleBtn.hovered ? Theme.tx : Theme.tx2
                    font.pixelSize: Theme.fontLabel
                    font.weight: Font.Medium
                }
                IrisIcon { name: root.sourceSettingsOpen ? "chevU" : "chevD"; size: 14; color: Theme.tx3 }
            }
        }

        ColumnLayout {
            visible: root.sourceSettingsOpen
            Layout.fillWidth: true
            spacing: 8

            Text { text: "主清单地址 (update-manifest.json)"; color: Theme.tx2; font.pixelSize: Theme.fontCaption }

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
                    placeholderText: "https://example.com/irisoptic/update-manifest.json"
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
                    iconName: "check"
                    iconSize: 13
                    text: "保存更新源"
                    onClicked: root.saveSourceConfig()
                }
            }

            Text { text: "备用镜像地址（每行一个 URL，主源失败时按顺序回退）"; color: Theme.tx2; font.pixelSize: Theme.fontCaption }

            ScrollView {
                Layout.fillWidth: true
                Layout.preferredHeight: 84
                background: Rectangle {
                    radius: Theme.radiusMd
                    color: Theme.surfaceWell
                    border.width: 1
                    border.color: mirrorUrlsArea.activeFocus ? Theme.accentLine : Theme.line
                }
                TextArea {
                    id: mirrorUrlsArea
                    padding: 10
                    placeholderText: "https://mirror1.example.com/update-manifest.json"
                    color: Theme.tx
                    placeholderTextColor: Theme.tx3
                    font.pixelSize: Theme.fontCaption
                    wrapMode: TextEdit.Wrap
                    selectByMouse: true
                }
            }

            Text {
                visible: root.configFeedback.length > 0
                Layout.fillWidth: true
                text: root.configFeedback
                color: root.configFeedbackTone
                font.pixelSize: Theme.fontCaption
                elide: Text.ElideRight
            }
        }
    }
}
