import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import Irisoptic.Core 1.0

Item {
    id: modalRoot

    property bool opened: false
    property string activeTab: "sites"
    property string currentRepoName: "当前配置"
    property string defaultSiteKey: ""
    property string selectedParserId: "direct"
    property string statusNotice: ""
    property string localError: ""
    property bool importingRemote: false

    signal defaultSiteSelected(string siteKey, string siteName)
    signal configImported(int siteCount)
    signal parserSelected(string parserId, string parserName)
    signal closed()

    readonly property var tabs: [
        { id: "sites", label: "当前仓站点" },
        { id: "import", label: "导入配置" },
        { id: "parsers", label: "解析器" }
    ]

    readonly property var parsers: [
        { id: "direct", name: "智能直链优先", type: "内置", note: "优先直连 HLS / MP4 / DASH，失败自动回退" },
        { id: "json_agg", name: "JSON 聚合解析", type: "Type 1", note: "适用于标准 TVBox JSON 解析接口" },
        { id: "webview2", name: "WebView2 媒体嗅探", type: "本地引擎", note: "通过系统 WebView2 捕获网页真实播放流" }
    ]

    anchors.fill: parent
    visible: opened
    z: 100

    function openModal(initialTab) {
        if (initialTab && initialTab.length > 0) activeTab = initialTab
        localError = ""
        opened = true
        sourceEnterAnim.restart()
        modalScope.forceActiveFocus()
    }

    function closeModal() {
        opened = false
        closed()
    }

    function finishImport(ok, repoLabel) {
        if (!ok) {
            localError = CoreBridge.lastError.length > 0 ? CoreBridge.lastError : "配置导入失败，请检查格式或路径。"
            return
        }
        localError = ""
        if (repoLabel && repoLabel.length > 0) currentRepoName = repoLabel
        var count = CoreBridge.activeSites.length
        if (count > 0 && defaultSiteKey.length === 0) {
            defaultSiteKey = String(CoreBridge.activeSites[0].key || "")
        }
        statusNotice = "已导入并激活 " + count + " 个站点"
        activeTab = "sites"
        configImported(count)
    }

    function importFromPath(rawPath) {
        var trimmed = rawPath.trim()
        if (trimmed.length === 0) {
            localError = "请先输入远程配置 URL 或选择本地配置文件路径。"
            return
        }
        var lower = trimmed.toLowerCase()
        if (lower.indexOf("http://") === 0 || lower.indexOf("https://") === 0) {
            localError = ""
            importingRemote = true
            statusNotice = "正在拉取远程配置..."
            CoreBridge.importConfigUrlAsync(trimmed)
            return
        }
        finishImport(CoreBridge.importConfigFile(trimmed), "本地文件仓")
    }

    Connections {
        target: CoreBridge
        function onConfigImportFinished(ok, siteCount, error) {
            modalRoot.importingRemote = false
            if (!ok) {
                modalRoot.localError = error && error.length > 0 ? error : "远程配置拉取或解析失败。"
                modalRoot.statusNotice = ""
                return
            }
            modalRoot.localError = ""
            modalRoot.currentRepoName = "远程配置仓"
            if (siteCount > 0 && CoreBridge.activeSites.length > 0) {
                modalRoot.defaultSiteKey = String(CoreBridge.activeSites[0].key || "")
            }
            modalRoot.statusNotice = "已拉取并激活 " + siteCount + " 个站点"
            modalRoot.activeTab = "sites"
            modalRoot.configImported(siteCount)
        }
    }

    function importFromText(rawText) {
        var trimmed = rawText.trim()
        if (trimmed.length === 0) {
            localError = "请先粘贴 TVBox JSON 配置文本。"
            return
        }
        finishImport(CoreBridge.importConfigText("local://pasted.json", trimmed), "JSON 文本仓")
    }

    component ActionBtn: Button {
        property bool primary: false
        property bool activeState: false
        property int btnHeight: 30
        property int minBtnWidth: 72

        implicitWidth: Math.max(minBtnWidth, btnLabel.implicitWidth + 20)
        implicitHeight: btnHeight
        contentItem: Text {
            id: btnLabel
            text: parent.text
            color: parent.primary ? Theme.priTx : (parent.activeState ? Theme.accent : Theme.tx)
            font.pixelSize: 12
            font.weight: (parent.primary || parent.activeState) ? Font.DemiBold : Font.Normal
            horizontalAlignment: Text.AlignHCenter
            verticalAlignment: Text.AlignVCenter
        }
        background: Rectangle {
            radius: Theme.radiusSm
            color: parent.primary
                ? Theme.priBg
                : (parent.activeState ? Theme.accentSoft : (parent.hovered ? Theme.fill2 : Theme.bgElev2))
            border.width: parent.primary ? 0 : 1
            border.color: parent.activeState ? Theme.accentLine : Theme.line2
            opacity: parent.enabled ? (parent.primary && parent.hovered ? 0.92 : 1.0) : 0.45
        }
    }

    FileDialog {
        id: configFileDialog
        title: "选择 TVBox 配置文件"
        nameFilters: ["JSON 配置文件 (*.json)", "所有文件 (*)"]
        onAccepted: {
            var path = selectedFile.toString()
            filePathField.text = path
            modalRoot.importFromPath(path)
        }
    }

    ParallelAnimation {
        id: sourceEnterAnim
        NumberAnimation {
            target: sourceBackdrop
            property: "opacity"
            from: 0.0
            to: 1.0
            duration: 180
            easing.type: Easing.OutCubic
        }
        NumberAnimation {
            target: sourceCard
            property: "opacity"
            from: 0.0
            to: 1.0
            duration: 240
            easing.type: Easing.OutCubic
        }
        NumberAnimation {
            target: sourceCard
            property: "scale"
            from: 0.96
            to: 1.0
            duration: 240
            easing.type: Easing.OutCubic
        }
    }

    FocusScope {
        id: modalScope
        anchors.fill: parent
        Keys.onEscapePressed: modalRoot.closeModal()

        // Dimmed backdrop with wheel trap
        Rectangle {
            id: sourceBackdrop
            anchors.fill: parent
            color: Theme.darkMode ? "#AA000000" : "#550B0B0E"
            MouseArea {
                anchors.fill: parent
                onClicked: modalRoot.closeModal()
                onWheel: function(wheel) { wheel.accepted = true }
            }
        }

        // Cinema Atelier matte dialog card
        Rectangle {
            id: sourceCard
            anchors.centerIn: parent
            transformOrigin: Item.Center
            width: Math.min(780, Math.max(500, modalRoot.width - 48))
            height: Math.min(620, Math.max(420, modalRoot.height - 48))
            radius: Theme.radiusXl
            color: Theme.bgElev
            border.width: 1
            border.color: Theme.line2
            clip: true

            // Fallback wheel & click shield preventing bleed-through to underlying page
            MouseArea {
                anchors.fill: parent
                onWheel: function(wheel) { wheel.accepted = true }
            }

            ColumnLayout {
                anchors.fill: parent
                spacing: 0

                // Top toolbar (54px)
                Rectangle {
                    Layout.fillWidth: true
                    height: 54
                    color: Theme.bgElev

                    Rectangle {
                        anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
                        height: 1; color: Theme.line
                    }

                    RowLayout {
                        anchors.fill: parent; anchors.leftMargin: 20; anchors.rightMargin: 14; spacing: 14

                        Text { text: "配置、多仓与站点管理"; color: Theme.tx; font.pixelSize: 16; font.weight: Font.DemiBold }

                        Rectangle {
                            height: 32; implicitWidth: segRow.implicitWidth + 6
                            radius: Theme.radiusMd; color: Theme.bgSunk; border.width: 1; border.color: Theme.line

                            Row {
                                id: segRow
                                anchors.centerIn: parent; spacing: 2

                                Repeater {
                                    model: modalRoot.tabs
                                    delegate: Rectangle {
                                        required property var modelData
                                        readonly property bool on: modalRoot.activeTab === modelData.id
                                        height: 26; implicitWidth: segLbl.implicitWidth + 22; radius: Theme.radiusSm
                                        color: on ? Theme.priBg : (segArea.containsMouse ? Theme.fill : "transparent")

                                        Text {
                                            id: segLbl
                                            anchors.centerIn: parent; text: modelData.label
                                            color: on ? Theme.priTx : Theme.tx2; font.pixelSize: 12
                                            font.weight: on ? Font.DemiBold : Font.Normal
                                        }

                                        MouseArea {
                                            id: segArea
                                            anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                                            onClicked: { modalRoot.activeTab = modelData.id; modalRoot.localError = "" }
                                        }
                                    }
                                }
                            }
                        }

                        Item { Layout.fillWidth: true }

                        Rectangle {
                            width: 28; height: 28; radius: Theme.radiusSm
                            color: closeArea.containsMouse ? Theme.fill2 : "transparent"
                            IrisIcon { anchors.centerIn: parent; name: "x"; size: 15; color: closeArea.containsMouse ? Theme.tx : Theme.tx2 }
                            MouseArea { id: closeArea; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: modalRoot.closeModal() }
                        }
                    }
                }

                // Content stack
                StackLayout {
                    Layout.fillWidth: true; Layout.fillHeight: true
                    currentIndex: modalRoot.activeTab === "sites" ? 0 : (modalRoot.activeTab === "import" ? 1 : 2)

                    // Tab 0: 当前仓站点
                    ColumnLayout {
                        spacing: 0

                        Rectangle {
                            Layout.fillWidth: true; height: 40; color: Theme.bgSunk
                            Rectangle { anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; height: 1; color: Theme.line }

                            RowLayout {
                                anchors.fill: parent; anchors.leftMargin: 20; anchors.rightMargin: 20; spacing: 10
                                Text {
                                    Layout.fillWidth: true; color: Theme.tx2; font.pixelSize: 12; elide: Text.ElideRight
                                    text: (modalRoot.currentRepoName.length > 0 ? modalRoot.currentRepoName : "当前配置")
                                        + " · " + CoreBridge.activeSites.length + " 个站点"
                                        + (modalRoot.statusNotice.length > 0 ? (" · " + modalRoot.statusNotice) : "")
                                }
                                ActionBtn { text: "导入新配置"; btnHeight: 26; minBtnWidth: 82; onClicked: modalRoot.activeTab = "import" }
                            }
                        }

                        ListView {
                            id: siteListView
                            Layout.fillWidth: true; Layout.fillHeight: true; clip: true
                            boundsBehavior: Flickable.StopAtBounds
                            model: CoreBridge.activeSites
                            ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

                            ColumnLayout {
                                anchors.centerIn: parent; visible: siteListView.count === 0; spacing: 12
                                Text { Layout.alignment: Qt.AlignHCenter; text: "尚未导入任何配置仓站点"; color: Theme.tx2; font.pixelSize: 14 }
                                RowLayout {
                                    Layout.alignment: Qt.AlignHCenter; spacing: 10
                                    ActionBtn {
                                        text: "加载示例配置"; primary: true; enabled: CoreBridge.sampleConfigPath.length > 0
                                        onClicked: modalRoot.finishImport(CoreBridge.importConfigFile(CoreBridge.sampleConfigPath), "示例配置仓")
                                    }
                                    ActionBtn { text: "手动导入配置"; onClicked: modalRoot.activeTab = "import" }
                                }
                            }

                            delegate: Rectangle {
                                id: siteRow
                                required property int index
                                required property var modelData
                                readonly property string siteKey: String(modelData.key || "")
                                readonly property string siteName: String(modelData.name || siteKey)
                                readonly property bool hasUnsupported: modelData.support_reason !== undefined && modelData.support_reason !== null && String(modelData.support_reason).length > 0
                                readonly property bool isDefault: modalRoot.defaultSiteKey.length > 0 ? modalRoot.defaultSiteKey === siteKey : index === 0

                                width: siteListView.width; height: 58
                                color: isDefault ? Theme.accentSoft : (rowHover.containsMouse ? Theme.fill : "transparent")
                                MouseArea { id: rowHover; anchors.fill: parent; hoverEnabled: true; acceptedButtons: Qt.NoButton }

                                Rectangle {
                                    visible: siteRow.isDefault
                                    anchors.left: parent.left; anchors.top: parent.top; anchors.bottom: parent.bottom
                                    anchors.topMargin: 8; anchors.bottomMargin: 8; width: 3; radius: 2; color: Theme.accent
                                }
                                Rectangle { anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; height: 1; color: Theme.line }

                                RowLayout {
                                    anchors.fill: parent; anchors.leftMargin: 20; anchors.rightMargin: 20; spacing: 12

                                    ColumnLayout {
                                        Layout.fillWidth: true; spacing: 3
                                        RowLayout {
                                            Layout.fillWidth: true; spacing: 8
                                            Text { text: siteRow.siteName; color: Theme.tx; font.pixelSize: 13; font.weight: Font.Medium; elide: Text.ElideRight; Layout.maximumWidth: 260 }
                                            Rectangle {
                                                implicitWidth: protoTxt.implicitWidth + 10; implicitHeight: 18; radius: 4; color: Theme.fill2
                                                Text { id: protoTxt; anchors.centerIn: parent; text: String(modelData.protocol || "VOD"); color: Theme.tx2; font.pixelSize: 10; font.family: "Consolas" }
                                            }
                                            Rectangle {
                                                visible: Boolean(modelData.filterable)
                                                implicitWidth: fltTxt.implicitWidth + 10; implicitHeight: 18; radius: 4; color: Theme.accentSoft
                                                Text { id: fltTxt; anchors.centerIn: parent; text: "支持筛选"; color: Theme.accent; font.pixelSize: 10 }
                                            }
                                            Text { visible: siteRow.isDefault; text: "· 当前默认"; color: Theme.ok; font.pixelSize: 11 }
                                        }
                                        Text {
                                            Layout.fillWidth: true; font.pixelSize: 11; font.family: "Consolas"; elide: Text.ElideRight
                                            text: siteRow.hasUnsupported ? String(modelData.support_reason) : ("可执行 · key: " + siteRow.siteKey)
                                            color: siteRow.hasUnsupported ? Theme.warn : Theme.tx2
                                        }
                                    }

                                    Switch {
                                        checked: Boolean(modelData.enabled)
                                        onToggled: CoreBridge.setSiteEnabled(siteRow.siteKey, checked)
                                    }

                                    ActionBtn {
                                        text: siteRow.isDefault ? "默认" : "设为默认"; activeState: siteRow.isDefault
                                        btnHeight: 26; minBtnWidth: 68
                                        onClicked: {
                                            modalRoot.defaultSiteKey = siteRow.siteKey
                                            modalRoot.defaultSiteSelected(siteRow.siteKey, siteRow.siteName)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Tab 1: 导入配置
                    Flickable {
                        clip: true
                        boundsBehavior: Flickable.StopAtBounds
                        contentWidth: width
                        contentHeight: importCol.implicitHeight + 40
                        ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded }

                        ColumnLayout {
                            id: importCol
                            anchors.left: parent.left; anchors.right: parent.right; anchors.top: parent.top
                            anchors.margins: 20; spacing: 12

                            RowLayout {
                                Layout.fillWidth: true; spacing: 10
                                ActionBtn {
                                    text: "加载示例配置"; primary: true; btnHeight: 32
                                    enabled: CoreBridge.sampleConfigPath.length > 0
                                    onClicked: modalRoot.finishImport(CoreBridge.importConfigFile(CoreBridge.sampleConfigPath), "示例配置仓")
                                }
                                ActionBtn { text: "选择本地文件..."; btnHeight: 32; onClicked: configFileDialog.open() }
                                Item { Layout.fillWidth: true }
                            }

                            Text { text: "远程配置 URL（http/https）或本地配置文件路径"; color: Theme.tx2; font.pixelSize: 12 }

                            RowLayout {
                                Layout.fillWidth: true; spacing: 8
                                TextField {
                                    id: filePathField
                                    Layout.fillWidth: true; enabled: !modalRoot.importingRemote
                                    placeholderText: "例如：https://example.com/tvbox.json 或 D:/configs/tvbox.json"
                                    color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: 12
                                    onAccepted: modalRoot.importFromPath(text)
                                    background: Rectangle {
                                        implicitHeight: 34; radius: Theme.radiusSm; color: Theme.bgSunk
                                        border.width: 1; border.color: filePathField.activeFocus ? Theme.accent : Theme.line2
                                    }
                                }
                                ActionBtn {
                                    text: modalRoot.importingRemote ? "导入中..." : "导入并激活"
                                    primary: true; enabled: !modalRoot.importingRemote
                                    btnHeight: 34; minBtnWidth: 96
                                    onClicked: modalRoot.importFromPath(filePathField.text)
                                }
                            }

                            Text { text: "或直接粘贴 TVBox JSON 配置文本"; color: Theme.tx2; font.pixelSize: 12 }

                            Rectangle {
                                Layout.fillWidth: true; Layout.preferredHeight: 170; radius: Theme.radiusSm
                                color: Theme.bgSunk; border.width: 1; border.color: jsonInput.activeFocus ? Theme.accent : Theme.line2

                                ScrollView {
                                    anchors.fill: parent; anchors.margins: 4
                                    TextArea {
                                        id: jsonInput
                                        placeholderText: "{\"sites\":[{\"key\":\"cms\",\"name\":\"示例站点\",\"type\":1,\"api\":\"https://...\"}]}"
                                        color: Theme.tx; placeholderTextColor: Theme.tx3; font.pixelSize: 12; font.family: "Consolas"
                                        wrapMode: TextEdit.WrapAnywhere; background: null
                                    }
                                }
                            }

                            RowLayout {
                                Layout.fillWidth: true; spacing: 10
                                Text {
                                    Layout.fillWidth: true; visible: modalRoot.localError.length > 0
                                    text: modalRoot.localError; color: Theme.err; font.pixelSize: 12; wrapMode: Text.WordWrap
                                }
                                Item { Layout.fillWidth: true; visible: modalRoot.localError.length === 0 }
                                ActionBtn { text: "导入 JSON 文本"; primary: true; btnHeight: 34; minBtnWidth: 120; onClicked: modalRoot.importFromText(jsonInput.text) }
                            }
                        }
                    }

                    // Tab 2: 解析器
                    ListView {
                        clip: true
                        boundsBehavior: Flickable.StopAtBounds
                        model: modalRoot.parsers
                        delegate: Rectangle {
                            required property var modelData
                            readonly property bool selected: modalRoot.selectedParserId === modelData.id

                            width: ListView.view.width; height: 62
                            color: selected ? Theme.accentSoft : (pHover.containsMouse ? Theme.fill : "transparent")
                            MouseArea { id: pHover; anchors.fill: parent; hoverEnabled: true; acceptedButtons: Qt.NoButton }

                            Rectangle {
                                visible: selected
                                anchors.left: parent.left; anchors.top: parent.top; anchors.bottom: parent.bottom
                                anchors.topMargin: 8; anchors.bottomMargin: 8; width: 3; radius: 2; color: Theme.accent
                            }
                            Rectangle { anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; height: 1; color: Theme.line }

                            RowLayout {
                                anchors.fill: parent; anchors.leftMargin: 20; anchors.rightMargin: 20; spacing: 12
                                ColumnLayout {
                                    Layout.fillWidth: true; spacing: 3
                                    Text { text: modelData.name; color: Theme.tx; font.pixelSize: 13; font.weight: Font.Medium }
                                    Text { text: modelData.type + " · " + modelData.note; color: Theme.tx2; font.pixelSize: 12; elide: Text.ElideRight; Layout.fillWidth: true }
                                }
                                ActionBtn {
                                    text: selected ? "默认" : "选用"; activeState: selected; btnHeight: 26; minBtnWidth: 64
                                    onClicked: {
                                        modalRoot.selectedParserId = modelData.id
                                        modalRoot.parserSelected(modelData.id, modelData.name)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
