pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root
    property bool showEpisodes: false
    property var lines: []
    property int currentLineIndex: 0
    property int currentEpisodeIndex: 0
    property bool resolving: false
    property bool reverseOrder: false
    property string lineLabel: ""
    property string latencyLabel: ""
    property string title: ""
    property var probes: ({})
    property bool probing: false
    property bool autoSelectFastest: true
    property string probeMessage: ""
    property real fixedExpandedWidth: 360

    readonly property var episodes: (lines && currentLineIndex >= 0 && currentLineIndex < lines.length && lines[currentLineIndex]?.episodes)
        ? lines[currentLineIndex].episodes : []
    readonly property int maxEpisodeNameLength: {
        var maxLen = 0
        for (var i = 0; i < episodes.length; ++i) {
            var lbl = String(episodes[i]?.name || episodes[i]?.key || "")
            if (lbl.length > maxLen) maxLen = lbl.length
        }
        return maxLen
    }
    readonly property int episodeColumns: maxEpisodeNameLength > 10 ? 1 : (maxEpisodeNameLength > 5 ? 2 : 4)
    readonly property string activeLineSubtitle: {
        if (resolving) return "正在解析并切换线路…"
        if (probeMessage.length > 0) return probeMessage
        var cleanLatency = latencyLabel.indexOf(" · ") === 0 ? latencyLabel.slice(3) : latencyLabel
        if (lineLabel.length > 0 && cleanLatency.length > 0) {
            return lineLabel + " · " + cleanLatency
        }
        return lineLabel
    }

    signal probeRequested()
    signal autoSelectFastestToggled(bool enabled)
    signal lineSelected(int lineIndex)
    signal episodeSelected(int lineIndex, int episodeIndex)
    signal closeRequested()

    onShowEpisodesChanged: scroll.contentY = 0
    onVisibleChanged: if (visible) scroll.contentY = 0

    function extractEpNumber(name: string): int {
        var m = String(name || "").match(/\d+/)
        return m ? parseInt(m[0], 10) : -1
    }

    function findEpisodeIndex(lineObj: var, targetName: string, fallbackIdx: int): int {
        var eps = lineObj?.episodes || []
        if (eps.length === 0) return -1
        var normTarget = String(targetName || "").trim().toLowerCase()
        if (normTarget.length > 0) {
            for (var i = 0; i < eps.length; ++i) {
                if (String(eps[i].name || "").trim().toLowerCase() === normTarget) return i
            }
            var targetNum = extractEpNumber(normTarget)
            if (targetNum >= 0) {
                for (var j = 0; j < eps.length; ++j) {
                    if (extractEpNumber(String(eps[j].name || eps[j].key || "")) === targetNum) return j
                }
            }
        }
        return (fallbackIdx >= 0 && fallbackIdx < eps.length) ? fallbackIdx : 0
    }

    function findNextUntriedLine(triedMap: var, targetName: string): var {
        var total = lines.length
        if (total <= 1) return null
        for (var step = 1; step < total; ++step) {
            var idx = (currentLineIndex + step) % total
            if (triedMap && triedMap[String(idx)]) continue
            var epIdx = findEpisodeIndex(lines[idx], targetName, currentEpisodeIndex)
            if (epIdx >= 0) return { lineIndex: idx, episodeIndex: epIdx }
        }
        return null
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 12

        // Clean drawer header
        RowLayout {
            Layout.fillWidth: true
            spacing: 8

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2

                Text {
                    Layout.fillWidth: true
                    text: root.showEpisodes
                        ? ("选集 · 共 " + root.episodes.length + " 集")
                        : "切换线路"
                    color: "#F5F7FC"
                    font.pixelSize: 15
                    font.bold: true
                    font.features: ({ "tnum": 1 })
                    elide: Text.ElideRight
                }

                Text {
                    Layout.fillWidth: true
                    text: root.showEpisodes ? root.title : root.activeLineSubtitle
                    visible: text.length > 0
                    color: "#8CF5F7FC"
                    font.pixelSize: 12
                    font.features: ({ "tnum": 1 })
                    elide: Text.ElideRight
                }
            }

            Button {
                id: probeBtn
                visible: !root.showEpisodes && root.lines.length > 1
                enabled: !root.probing && !root.resolving
                implicitHeight: 28
                implicitWidth: probeRow.implicitWidth + 18
                padding: 0
                hoverEnabled: true
                opacity: enabled ? 1.0 : 0.48
                onClicked: root.probeRequested()
                PressScale { enabled: probeBtn.enabled; pressed: probeBtn.down; hoverScale: 1.03; pressScale: 0.96 }
                HoverHandler { cursorShape: probeBtn.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

                contentItem: Row {
                    id: probeRow
                    anchors.centerIn: parent
                    spacing: 5
                    IrisIcon {
                        anchors.verticalCenter: parent.verticalCenter
                        name: root.probing ? "refresh" : "scan"
                        size: 12
                        color: Theme.cinemaAccent
                    }
                    Text {
                        anchors.verticalCenter: parent.verticalCenter
                        text: root.probing ? "测速中…" : "测速择优"
                        color: "#F5F7FC"
                        font.pixelSize: 12
                        font.weight: Font.Medium
                    }
                }
                background: Rectangle {
                    radius: height / 2
                    color: probeBtn.hovered ? "#24FFFFFF" : "#14FFFFFF"
                    border.width: 1
                    border.color: probeBtn.hovered ? "#4DFFFFFF" : "#24FFFFFF"
                }
            }

            Button {
                id: orderBtn
                visible: root.showEpisodes && root.episodes.length > 1
                implicitHeight: 28
                implicitWidth: orderText.implicitWidth + 18
                padding: 0
                hoverEnabled: true
                onClicked: root.reverseOrder = !root.reverseOrder
                PressScale { pressed: orderBtn.down; hoverScale: 1.03; pressScale: 0.96 }
                HoverHandler { cursorShape: Qt.PointingHandCursor }

                contentItem: Text {
                    id: orderText
                    anchors.centerIn: parent
                    text: root.reverseOrder ? "倒序" : "正序"
                    color: "#E6F5F7FC"
                    font.pixelSize: 12
                    font.weight: Font.Medium
                }
                background: Rectangle {
                    radius: height / 2
                    color: orderBtn.hovered ? "#24FFFFFF" : "#14FFFFFF"
                    border.width: 1
                    border.color: orderBtn.hovered ? "#4DFFFFFF" : "#24FFFFFF"
                }
            }

            Button {
                id: closeBtn
                implicitWidth: 28
                implicitHeight: 28
                padding: 0
                hoverEnabled: true
                Accessible.name: "关闭抽屉"
                onClicked: root.closeRequested()
                PressScale { pressed: closeBtn.down; hoverScale: 1.05; pressScale: 0.94 }
                HoverHandler { cursorShape: Qt.PointingHandCursor }

                contentItem: Item {
                    IrisIcon {
                        anchors.centerIn: parent
                        name: "x"
                        size: 14
                        color: closeBtn.hovered ? "#FFFFFF" : "#B3F5F7FC"
                    }
                }
                background: Rectangle {
                    radius: height / 2
                    color: closeBtn.hovered ? "#24FFFFFF" : "#12FFFFFF"
                }
            }
        }

        // Active probe / resolve sweep bar
        Item {
            visible: !root.showEpisodes && (root.resolving || root.probing)
            Layout.fillWidth: true
            implicitHeight: 2
            Rectangle { anchors.fill: parent; color: "#24FFFFFF" }
            PipelinePulse {
                anchors.fill: parent
                stages: []
                running: root.visible && parent.visible
                bandColor: Theme.cinemaAccent
            }
        }

        Rectangle {
            Layout.fillWidth: true
            implicitHeight: 1
            color: "#17FFFFFF"
        }

        Flickable {
            id: scroll
            Layout.fillWidth: true
            Layout.fillHeight: true
            contentWidth: width
            contentHeight: bodyCol.implicitHeight
            clip: true
            boundsBehavior: Flickable.StopAtBounds

            ScrollBar.vertical: ScrollBar {
                width: 4
                policy: scroll.contentHeight > scroll.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff
                contentItem: Rectangle { implicitWidth: 4; radius: 2; color: "#40FFFFFF" }
            }

            ColumnLayout {
                id: bodyCol
                width: Math.max(0, scroll.width - (scroll.contentHeight > scroll.height ? 8 : 0))
                spacing: 6

                // Single-column clean line rows
                Repeater {
                    model: root.showEpisodes ? [] : root.lines
                    Button {
                        id: option
                        required property int index
                        required property var modelData
                        readonly property var probe: root.probes[index]
                        readonly property int epCount: (modelData && modelData.episodes) ? modelData.episodes.length : 0
                        readonly property bool selected: index === root.currentLineIndex
                        readonly property string specText: String((modelData && (modelData.spec || modelData.quality))
                            || (epCount > 0 ? (epCount + " 集") : ""))

                        Layout.fillWidth: true
                        implicitHeight: 56
                        enabled: !root.resolving
                        hoverEnabled: true
                        padding: 0
                        leftPadding: 12
                        rightPadding: 12
                        text: String(modelData.name || modelData.key || ("线路 " + (index + 1)))
                        onClicked: if (index !== root.currentLineIndex) root.lineSelected(index)
                        PressScale { enabled: option.enabled; pressed: option.down; hoverScale: 1.01; pressScale: 0.99 }
                        HoverHandler { cursorShape: option.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

                        contentItem: RowLayout {
                            spacing: 10

                            // Selected accent bar
                            Rectangle {
                                Layout.preferredWidth: 3
                                Layout.preferredHeight: 24
                                radius: 1.5
                                color: option.selected ? Theme.cinemaAccent : "transparent"
                            }

                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 2

                                Text {
                                    Layout.fillWidth: true
                                    text: option.text
                                    color: option.selected ? "#FFFFFF" : "#E6F5F7FC"
                                    font.pixelSize: 13
                                    font.weight: option.selected ? Font.DemiBold : Font.Medium
                                    elide: Text.ElideRight
                                }

                                Text {
                                    Layout.fillWidth: true
                                    visible: option.specText.length > 0
                                    text: option.specText
                                    color: "#80F5F7FC"
                                    font.pixelSize: 11
                                    font.features: ({ "tnum": 1 })
                                    elide: Text.ElideRight
                                }
                            }

                            Text {
                                visible: text.length > 0
                                text: {
                                    if (option.probe?.status === "failed") return "不可用"
                                    if (option.probe?.latency_ms !== undefined && option.probe?.latency_ms !== null) {
                                        return option.probe.latency_ms + " ms"
                                    }
                                    return option.selected ? "当前" : ""
                                }
                                color: {
                                    if (option.probe?.status === "failed") return Theme.err
                                    if (option.probe?.latency_ms !== undefined && option.probe?.latency_ms !== null) {
                                        var ms = Number(option.probe.latency_ms)
                                        if (ms < 60) return Theme.ok
                                        if (ms < 120) return Theme.warn
                                        return "#8CF5F7FC"
                                    }
                                    return option.selected ? Theme.cinemaAccent : "#8CF5F7FC"
                                }
                                font.pixelSize: 12
                                font.weight: Font.DemiBold
                                font.features: ({ "tnum": 1 })
                            }
                        }

                        background: Rectangle {
                            radius: Theme.radiusMd
                            color: option.selected
                                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.12)
                                : (option.hovered ? "#14FFFFFF" : "#0AFFFFFF")
                            border.width: 1
                            border.color: option.selected
                                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.42)
                                : (option.hovered ? "#2EFFFFFF" : "#17FFFFFF")
                        }
                    }
                }

                // Adaptive 4-col (or 2/1-col for long names) episodes grid
                GridLayout {
                    Layout.fillWidth: true
                    visible: root.showEpisodes
                    columns: root.episodeColumns
                    columnSpacing: 8
                    rowSpacing: 8

                    Repeater {
                        model: root.showEpisodes ? root.episodes.length : 0
                        Button {
                            id: episode
                            required property int index
                            readonly property int realIndex: root.reverseOrder ? root.episodes.length - 1 - index : index
                            readonly property var item: root.episodes[realIndex]
                            readonly property bool selected: realIndex === root.currentEpisodeIndex

                            Layout.fillWidth: true
                            Layout.preferredWidth: 1
                            Layout.minimumWidth: 0
                            implicitHeight: 38
                            padding: 0
                            horizontalPadding: 8
                            enabled: !root.resolving
                            hoverEnabled: true
                            text: String(item?.name || item?.key || String(realIndex + 1).padStart(2, "0"))
                            onClicked: root.episodeSelected(root.currentLineIndex, realIndex)
                            PressScale { enabled: episode.enabled; pressed: episode.down }
                            HoverHandler { cursorShape: episode.enabled ? Qt.PointingHandCursor : Qt.ArrowCursor }

                            contentItem: Text {
                                text: episode.text
                                color: episode.selected ? "#090A0E" : "#E6F5F7FC"
                                font.pixelSize: 13
                                font.weight: episode.selected ? Font.DemiBold : Font.Medium
                                font.features: ({ "tnum": 1 })
                                horizontalAlignment: root.episodeColumns === 1 ? Text.AlignLeft : Text.AlignHCenter
                                verticalAlignment: Text.AlignVCenter
                                elide: Text.ElideRight
                            }

                            background: Rectangle {
                                radius: 9
                                color: episode.selected
                                    ? Theme.cinemaAccent
                                    : (episode.hovered ? "#24FFFFFF" : "#12FFFFFF")
                                border.width: episode.visualFocus ? 1.5 : (episode.selected ? 0 : 1)
                                border.color: episode.visualFocus
                                    ? "#FFFFFF"
                                    : (episode.hovered ? "#4DFFFFFF" : "#1FFFFFFF")
                            }
                        }
                    }
                }
            }
        }

        // Bottom auto-select fastest line toggle (lines view only)
        Rectangle {
            visible: !root.showEpisodes && root.lines.length > 1
            Layout.fillWidth: true
            implicitHeight: 1
            color: "#17FFFFFF"
        }

        RowLayout {
            visible: !root.showEpisodes && root.lines.length > 1
            Layout.fillWidth: true
            spacing: 8

            Text {
                Layout.fillWidth: true
                text: "自动优选最快线路"
                color: "#BDF5F7FC"
                font.pixelSize: 12
                elide: Text.ElideRight
            }
            AppleSwitch {
                checked: root.autoSelectFastest
                trackWidth: 38
                trackHeight: 22
                thumbInset: 2.5
                offColor: "#2EFFFFFF"
                onColor: Theme.cinemaAccent
                Accessible.name: "自动优选最快线路"
                onToggled: root.autoSelectFastestToggled(checked)
            }
        }
    }
}
