import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Popup {
    id: root
    property var commands: []
    property var suggestions: []
    property var quickItems: []
    readonly property string query: field.text.trim()
    readonly property int baseY: parent ? Math.round(parent.height * 0.11) : 72
    readonly property var items: {
        const needle = query.toLowerCase()
        const matchEntry = entry => ((entry.text || entry.title || "") + " " + (entry.keywords || "") + " " + (entry.subtitle || "")).toLowerCase().includes(needle)
        const mappedQuick = (quickItems || []).filter(matchEntry).map(entry => ({
            text: entry.text || entry.title || "", subtitle: entry.subtitle || "",
            icon: entry.icon || "drama", section: entry.section || qsTr("快速直达"),
            shortcut: entry.shortcut || "", query: entry.query, action: entry.action
        }))
        const matches = (commands || []).filter(matchEntry)
        if (!needle) return matches.concat(mappedQuick)
        const sugRows = (suggestions || []).map(entry => {
            const isObj = typeof entry === "object" && entry !== null
            const t = isObj ? (entry.title || entry.text || "") : String(entry)
            return { text: t, subtitle: isObj ? (entry.subtitle || entry.tag || "") : "", icon: "search", section: qsTr("搜索联想"), query: t }
        })
        return sugRows.concat([{ text: qsTr("搜索 ‘%1’ 的片源").arg(query), subtitle: "Enter", icon: "search", section: qsTr("全网片源搜索"), query: query }], matches, mappedQuick)
    }
    signal suggest(string text)
    signal search(string text)

    modal: true; focus: true
    closePolicy: Popup.CloseOnPressOutside | Popup.CloseOnEscape
    width: Math.min(610, parent ? parent.width - 32 : 610)
    x: Math.round(((parent ? parent.width : 800) - width) / 2); y: baseY; padding: 0
    onOpened: { field.clear(); field.forceActiveFocus(); results.currentIndex = 0 }
    onClosed: debounce.stop()
    onItemsChanged: if (results.currentIndex >= items.length) results.currentIndex = 0

    function run(index) {
        const command = items[index]
        if (!command) return
        close()
        if (command.query !== undefined) search(command.query)
        else if (typeof command.action === "function") command.action()
    }
    function move(step) { const count = results.count; if (count) results.currentIndex = (results.currentIndex + step + count) % count }

    enter: Transition {
        ParallelAnimation {
            NumberAnimation { property: "opacity"; from: 0; to: 1; duration: Theme.reducedMotion ? 0 : 180; easing.type: Easing.OutQuad }
            NumberAnimation { property: "y"; from: root.baseY - (Theme.reducedMotion ? 0 : 12); to: root.baseY; duration: Theme.reducedMotion ? 0 : 220; easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline; easing.bezierCurve: Theme.easeSpring }
            NumberAnimation { property: "scale"; from: Theme.reducedMotion ? 1 : 0.96; to: 1; duration: Theme.reducedMotion ? 0 : 220; easing.type: Theme.reducedMotion ? Easing.OutQuad : Easing.BezierSpline; easing.bezierCurve: Theme.easeSpring }
        }
    }
    Overlay.modal: Rectangle { color: "#8506070A" }
    background: LiquidGlassPanel { tier: "slab"; radius: Theme.radiusLg; baseColor: Theme.elevated }

    contentItem: ColumnLayout {
        spacing: 0
        RowLayout {
            Layout.fillWidth: true; Layout.leftMargin: 18; Layout.rightMargin: 16; Layout.topMargin: 14; Layout.bottomMargin: 14; spacing: 10
            IrisIcon { name: "search"; color: Theme.accentFg; size: 18 }
            TextField {
                id: field
                Layout.fillWidth: true; padding: 2; placeholderText: qsTr("输入片名、番剧、直播主播或桌面命令…")
                color: Theme.textPrimary; placeholderTextColor: Theme.textMuted; font.pixelSize: 15; font.weight: Font.Medium
                background: Item {}
                onTextChanged: { results.currentIndex = 0; if (root.opened) debounce.restart() }
                onAccepted: root.run(results.currentIndex)
                Keys.onUpPressed: event => { root.move(-1); event.accepted = true }
                Keys.onDownPressed: event => { root.move(1); event.accepted = true }
            }
            AbstractButton {
                id: escCap
                implicitWidth: escText.implicitWidth + 14; implicitHeight: 22; hoverEnabled: true; onClicked: root.close()
                background: Rectangle { radius: 6; color: escCap.hovered ? Theme.accentTint : Theme.infoBg; border.width: 1; border.color: escCap.hovered ? Theme.accentRim : Theme.edge }
                Label { id: escText; anchors.centerIn: parent; text: "Esc"; color: escCap.hovered ? Theme.accentFg : Theme.textMuted; font.family: "Consolas"; font.pixelSize: 11; font.weight: Font.DemiBold }
            }
        }
        Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.edge }
        ListView {
            id: results
            Layout.fillWidth: true; Layout.preferredHeight: Math.min(410, Math.max(44, contentHeight)); Layout.margins: 8
            clip: true; spacing: 2; model: root.items; currentIndex: 0
            onCurrentIndexChanged: if (currentIndex >= 0) positionViewAtIndex(currentIndex, ListView.Contain)
            delegate: Column {
                id: result
                required property int index
                required property var modelData
                width: results.width
                Label {
                    topPadding: 8; bottomPadding: 4; leftPadding: 10
                    visible: result.index === 0 || result.modelData.section !== root.items[result.index - 1].section
                    text: result.modelData.section || ""; color: Theme.textMuted; font.pixelSize: 11; font.bold: true
                }
                AbstractButton {
                    id: rowBtn
                    width: parent.width; implicitHeight: 38; hoverEnabled: true
                    readonly property bool active: result.index === results.currentIndex || hovered
                    onClicked: root.run(result.index)
                    background: Rectangle { radius: 12; color: rowBtn.active ? Theme.accentTint : "transparent"; border.width: rowBtn.active ? 1 : 0; border.color: Theme.accentRim }
                    contentItem: RowLayout {
                        anchors.fill: parent; anchors.leftMargin: 12; anchors.rightMargin: 12; spacing: 11
                        IrisIcon { name: result.modelData.icon || "search"; size: 16; color: rowBtn.active ? Theme.accentFg : Theme.textSecondary }
                        Label { Layout.fillWidth: true; text: result.modelData.text || ""; color: rowBtn.active ? Theme.accentFg : Theme.textPrimary; font.pixelSize: 14; font.weight: Font.DemiBold; elide: Text.ElideRight }
                        Label { visible: (result.modelData.subtitle || "").length > 0; text: result.modelData.subtitle || ""; color: Theme.textMuted; font.pixelSize: 12 }
                        Rectangle {
                            visible: (result.modelData.shortcut || "").length > 0
                            implicitWidth: kbdCap.implicitWidth + 12; implicitHeight: 22; radius: 6; color: Theme.infoBg; border.width: 1; border.color: Theme.edge
                            Label { id: kbdCap; anchors.centerIn: parent; text: result.modelData.shortcut || ""; color: rowBtn.active ? Theme.accentFg : Theme.textMuted; font.family: "Consolas"; font.pixelSize: 11; font.weight: Font.DemiBold }
                        }
                    }
                }
            }
        }
        Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: Theme.edge }
        RowLayout {
            Layout.fillWidth: true; Layout.leftMargin: 16; Layout.rightMargin: 16; Layout.topMargin: 8; Layout.bottomMargin: 8
            Label { Layout.fillWidth: true; text: qsTr("↑↓ 选择 · ↵ 执行 / 全站搜源 · Esc 关闭"); color: Theme.textMuted; font.pixelSize: 11 }
            Label { text: "Irisoptic"; color: Theme.textMuted; font.pixelSize: 11 }
        }
    }
    Timer { id: debounce; interval: 150; onTriggered: root.suggest(root.query) }

    component Omnibox: Item {
        id: omni
        objectName: "d-omnibox"
        anchors.verticalCenter: parent ? parent.verticalCenter : undefined
        height: 38
        property var results: []
        property string placeholder: qsTr("搜索片名、番剧与片源…")
        readonly property string query: omniInput.text.trim()
        signal suggest(string text)
        signal search(string text)
        signal commandRequested()
        property int selection: -1

        function labelOf(entry) { return typeof entry === "object" && entry !== null ? (entry.title || entry.text || "") : String(entry) }
        function move(delta) {
            if (!omni.results.length) return
            omni.selection = omni.selection < 0 ? (delta < 0 ? omni.results.length - 1 : 0) : (omni.selection + delta + omni.results.length) % omni.results.length
        }

        Rectangle { anchors.fill: parent; anchors.margins: -3; radius: 999; color: "transparent"; border.width: 3; border.color: Theme.alpha(Theme.accentSolid, 0.22); visible: omniInput.activeFocus }
        Rectangle {
            anchors.fill: parent; radius: 999
            color: omniInput.activeFocus ? Theme.elevated : (Theme.dark ? Theme.white(0.065) : Theme.white(0.78))
            border.width: omniInput.activeFocus ? 1.5 : 1; border.color: omniInput.activeFocus ? Theme.accentSolid : Theme.edge
            Behavior on border.color { ColorAnimation { duration: Theme.durFast } }
        }
        RowLayout {
            anchors.fill: parent; anchors.leftMargin: 14; anchors.rightMargin: 10; spacing: 8
            IrisIcon { name: "search"; color: omniInput.activeFocus ? Theme.accentFg : Theme.textMuted; size: 15 }
            TextField {
                id: omniInput
                Layout.fillWidth: true; padding: 0; font.pixelSize: 13; background: Item {}
                color: Theme.textPrimary; placeholderTextColor: Theme.textMuted; placeholderText: omni.placeholder
                onTextEdited: { omni.selection = -1; omni.suggest(""); omniTimer.restart() }
                onAccepted: omni.search(omni.selection >= 0 && omni.selection < omni.results.length ? omni.labelOf(omni.results[omni.selection]) : text)
                Keys.onUpPressed: event => { omni.move(-1); event.accepted = true }
                Keys.onDownPressed: event => { omni.move(1); event.accepted = true }
                Keys.onEscapePressed: event => { omni.selection = -1; omniInput.focus = false; event.accepted = true }
            }
            AbstractButton {
                id: clearBtn
                visible: omniInput.text.length > 0; implicitWidth: 20; implicitHeight: 20; hoverEnabled: true; Accessible.name: qsTr("清除")
                onClicked: { omniInput.clear(); omni.selection = -1; omni.suggest(""); omniInput.forceActiveFocus() }
                background: Rectangle { radius: 10; color: clearBtn.hovered ? Theme.infoBg : "transparent" }
                IrisIcon { anchors.centerIn: parent; name: "close"; size: 11; color: Theme.textMuted }
            }
            AbstractButton {
                id: kbdBtn
                implicitWidth: kbdBtnLabel.implicitWidth + 12; implicitHeight: 22; hoverEnabled: true
                Accessible.name: qsTr("打开命令面板"); onClicked: omni.commandRequested()
                background: Rectangle { radius: 6; color: kbdBtn.hovered ? Theme.accentTint : Theme.infoBg; border.width: 1; border.color: kbdBtn.hovered ? Theme.accentRim : Theme.edge }
                Label { id: kbdBtnLabel; anchors.centerIn: parent; text: "Ctrl K"; color: kbdBtn.hovered ? Theme.accentFg : Theme.textMuted; font.family: "Consolas"; font.pixelSize: 11; font.weight: Font.DemiBold }
            }
        }
        LiquidGlassPanel {
            y: 44; width: parent.width; height: options.implicitHeight + 16
            visible: omniInput.activeFocus && omni.results.length > 0; radius: 18; baseColor: Theme.elevated
            Column {
                id: options
                x: 8; y: 8; width: parent.width - 16; spacing: 2
                Repeater {
                    model: omni.results
                    delegate: AbstractButton {
                        id: optBtn
                        required property var modelData
                        required property int index
                        readonly property bool isObj: typeof modelData === "object" && modelData !== null
                        readonly property string itemTitle: isObj ? (modelData.title || modelData.text || "") : String(modelData)
                        readonly property string itemSub: isObj ? (modelData.subtitle || modelData.tag || "") : ""
                        readonly property bool active: index === omni.selection || hovered
                        width: options.width; implicitHeight: 34; hoverEnabled: true; focusPolicy: Qt.NoFocus
                        onClicked: omni.search(itemTitle)
                        background: Rectangle { radius: 11; color: optBtn.active ? Theme.infoBg : "transparent" }
                        contentItem: RowLayout {
                            anchors.fill: parent; anchors.leftMargin: 10; anchors.rightMargin: 10; spacing: 8
                            IrisIcon { name: "search"; size: 13; color: optBtn.active ? Theme.accentFg : Theme.textMuted }
                            Label { Layout.fillWidth: true; text: optBtn.itemTitle; color: Theme.textPrimary; font.pixelSize: 13; elide: Text.ElideRight }
                            Label { visible: optBtn.itemSub.length > 0; text: optBtn.itemSub; color: Theme.textMuted; font.pixelSize: 11 }
                        }
                    }
                }
            }
        }
        Timer { id: omniTimer; interval: 150; onTriggered: if (omniInput.activeFocus) omni.suggest(omniInput.text.trim()) }
    }
}
