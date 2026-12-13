pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQml.Models
import Irisoptic.Desktop
import "../components"

ColumnLayout {
    id: picker
    required property var presenter
    property bool switchSource: false
    property bool forceDark: true
    property string group: ""
    property var rows: []
    property int lastRevision: -1
    readonly property var shell: Window.window
    readonly property color ink: forceDark ? Theme.darkRealmFg[3] : Theme.realmFg[3]
    readonly property color words: forceDark ? "#F5F5F8" : Theme.textPrimary
    readonly property color muted: forceDark ? "#B6B6C2" : Theme.textSecondary
    property real pulse
    signal chosen()
    spacing: 8

    function updateSnapshot() {
        const rev = presenter.channelsRevision
        if (rev === lastRevision) return
        lastRevision = rev
        rows = presenter.channels.map((channel, index) => {
            const name = channel.name || ""
            const abbr = name.replace(/\s+/g, "").slice(0, 2).toUpperCase() || "TV"
            return {
                index, number: channel.number || index + 1, name, abbr,
                group: channel.key?.groupName || channel.key?.group_name || "",
                logo: channel.logoUrl || "", lines: (channel.lines || []).length
            }
        })
        Qt.callLater(applyFilter)
    }
    function applyFilter() {
        const query = filter.text.trim().toLowerCase()
        for (let i = 0; i < channelModel.items.count; ++i) {
            const row = rows[i]
            if (!row) break
            const matches = (!group || row.group === group) && (!query ||
                (row.number + " " + row.name + " " + row.group).toLowerCase().includes(query))
            if (channelModel.items.get(i).inMatching !== matches)
                channelModel.items.setGroups(i, 1, matches ? ["items", "matching"] : ["items"])
        }
        if (channels.currentIndex < 0 && channels.count > 0) channels.currentIndex = 0
    }
    function choose(row, line) {
        presenter.select(row.index, line)
        chosen()
    }
    function chooseCurrent() {
        if (channels.currentIndex < 0 || channels.currentIndex >= matches.count) return
        choose(matches.get(channels.currentIndex).model.modelData, 0)
    }
    function lineMenu(row, position) {
        if (!shell || row.lines === 0) return
        const items = Array.from({length: row.lines}, (_, line) => ({
            text: qsTr("线路 %1").arg(line + 1), icon: "layers", action: () => picker.choose(row, line)
        }))
        shell.showContextMenu(position.x, position.y, items)
    }
    Component.onCompleted: updateSnapshot()
    onGroupChanged: Qt.callLater(applyFilter)
    Connections { target: picker.presenter; function onChanged() { picker.updateSnapshot() } }
    SequentialAnimation on pulse {
        running: picker.visible && picker.presenter.channelIndex >= 0 && !Theme.reducedMotion
        loops: Animation.Infinite
        NumberAnimation { from: 1; to: 0.45; duration: 1000; easing.type: Easing.InOutSine }
        NumberAnimation { from: 0.45; to: 1; duration: 1000; easing.type: Easing.InOutSine }
    }

    ComboBox {
        id: source
        Layout.fillWidth: true; visible: picker.switchSource
        model: picker.presenter.sources; textRole: "name"; valueRole: "sourceId"
        currentIndex: indexOfValue(picker.presenter.sourceId)
        palette.text: picker.words; palette.buttonText: picker.words
        palette.base: picker.forceDark ? "#17171E" : Theme.surface
        background: LiquidGlassPanel { forceDark: picker.forceDark; shadow: false; radius: Theme.radiusSm }
        onActivated: picker.presenter.source(currentValue)
    }
    LiquidGlassInput {
        id: filter
        Layout.fillWidth: true; iconName: "search"; compact: true; clearable: true; forceDark: picker.forceDark
        placeholderText: qsTr("搜索台名、编号或分组")
        onTextChanged: Qt.callLater(picker.applyFilter)
        onAccepted: picker.chooseCurrent()
    }
    Label {
        Layout.fillWidth: true
        text: qsTr("%1 个频道 · 右键切换线路").arg(channels.count)
        color: picker.muted; font.pixelSize: 11
    }
    DelegateModel {
        id: channelModel
        model: picker.rows
        groups: DelegateModelGroup { id: matches; name: "matching"; includeByDefault: true }
        filterOnGroup: "matching"
        delegate: LiquidGlassButton {
            id: rowButton
            required property var modelData
            width: Math.max(0, channels.width - 6); height: 50
            text: modelData.number + " " + modelData.name
            accessibleName: text + ", " + qsTr("%1 条线路").arg(modelData.lines)
            variant: "ghost"; forceDark: picker.forceDark
            selected: modelData.index === picker.presenter.channelIndex
            onClicked: picker.choose(modelData, 0)
            contentItem: RowLayout {
                spacing: 8
                Label {
                    Layout.preferredWidth: 26
                    text: String(rowButton.modelData.number).padStart(2, "0")
                    color: rowButton.selected ? picker.ink : picker.muted
                    font.family: "Consolas"; font.pixelSize: 12; font.bold: true
                    horizontalAlignment: Text.AlignHCenter
                }
                Rectangle {
                    Layout.preferredWidth: 30; Layout.preferredHeight: 24; radius: 6
                    color: rowButton.selected ? Theme.alpha(picker.ink, 0.16) : (picker.forceDark ? Theme.white(0.08) : Theme.infoBg)
                    clip: true
                    Image {
                        id: logoImg; anchors.fill: parent; anchors.margins: 2
                        visible: status === Image.Ready; source: rowButton.modelData.logo
                        asynchronous: true; cache: true; sourceSize: Qt.size(60, 48); fillMode: Image.PreserveAspectFit
                    }
                    Label {
                        anchors.centerIn: parent; visible: logoImg.status !== Image.Ready
                        text: rowButton.modelData.abbr; color: rowButton.selected ? picker.ink : picker.words
                        font.pixelSize: 10; font.weight: Font.ExtraBold
                    }
                }
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 1
                    Label {
                        Layout.fillWidth: true; text: rowButton.modelData.name; textFormat: Text.PlainText; elide: Text.ElideRight
                        color: rowButton.selected ? picker.ink : picker.words; font.pixelSize: 13; font.weight: Font.DemiBold
                    }
                    Label {
                        Layout.fillWidth: true; text: rowButton.modelData.group || qsTr("直播频道"); textFormat: Text.PlainText; elide: Text.ElideRight
                        color: picker.muted; font.pixelSize: 11
                    }
                }
                Rectangle {
                    visible: rowButton.selected
                    Layout.preferredWidth: 7; Layout.preferredHeight: 7; radius: 4
                    color: picker.ink; opacity: Theme.reducedMotion ? 1 : picker.pulse
                }
                Rectangle {
                    Layout.preferredWidth: lineCount.implicitWidth + 10; Layout.preferredHeight: 20; radius: 999
                    color: rowButton.selected ? Theme.alpha(picker.ink, 0.16) : (picker.forceDark ? Theme.white(0.08) : Theme.infoBg)
                    Label {
                        id: lineCount; anchors.centerIn: parent
                        text: qsTr("%1 线").arg(rowButton.modelData.lines)
                        color: rowButton.selected ? picker.ink : picker.muted; font.pixelSize: 11; font.weight: Font.Medium
                    }
                }
            }
            TapHandler {
                acceptedButtons: Qt.RightButton
                onTapped: point => {
                    const shell = picker.shell
                    if (shell) picker.lineMenu(rowButton.modelData, rowButton.mapToItem(shell.contentItem, point.position))
                }
            }
        }
    }
    ListView {
        id: channels
        Layout.fillWidth: true; Layout.fillHeight: true
        clip: true; reuseItems: true; spacing: 3; keyNavigationEnabled: true; activeFocusOnTab: true
        model: channelModel
        highlight: Rectangle { radius: Theme.radiusSm; color: channels.activeFocus ? Theme.alpha(picker.ink, 0.16) : "transparent" }
        highlightMoveDuration: Theme.durFast
        Keys.onReturnPressed: picker.chooseCurrent()
        ScrollBar.vertical: ScrollBar {}
    }
}
