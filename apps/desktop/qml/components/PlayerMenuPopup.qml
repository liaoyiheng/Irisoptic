pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root
    required property var player
    property string aspectPreset: "fit"
    property bool canMarkSkip: false
    property real savedIntroSec: 0
    property real savedOutroSec: 0
    property bool hwdecEnabled: true
    property bool adaptiveSingleStream: false
    property bool nativeHdrSupported: false
    property bool nativeHdrActive: false
    property bool demoMode: false
    property var demoSubtitles: []
    property var demoAudioTracks: []
    property real fixedExpandedWidth: 360

    property int activeTab: 0
    property int demoSelectedSubId: -1
    property int demoSelectedAudioId: -1

    signal aspectPresetSelected(string preset)
    signal markIntroRequested()
    signal markOutroRequested()
    signal clearSkipMarksRequested()
    signal hwdecToggled(bool enabled)
    signal nativeHdrRequested()
    signal closeRequested()

    readonly property var tabLabels: ["画面", "音轨与字幕", "跳过标记"]
    readonly property var aspectPresets: ["fit", "cinema", "fill"]
    readonly property var aspectLabels: ["原始比例", "2.39:1 影院", "铺满银幕"]
    readonly property var subtitles: root.demoMode && root.demoSubtitles.length > 0
        ? root.demoSubtitles
        : [{ id: 0, label: "关闭字幕" }].concat(player.subtitleTracks || [])
    readonly property var audio: root.demoMode && root.demoAudioTracks.length > 0
        ? root.demoAudioTracks
        : [{ id: 0, label: "关闭音频" }].concat(player.audioTracks || [])

    onDemoModeChanged: {
        demoSelectedSubId = -1
        demoSelectedAudioId = -1
    }
    onVisibleChanged: if (visible) scroll.contentY = 0
    onActiveTabChanged: scroll.contentY = 0

    function formatShortTime(sec: real): string {
        var total = Math.max(0, Math.floor(sec))
        var m = Math.floor(total / 60)
        var s = String(total % 60).padStart(2, "0")
        return String(m).padStart(2, "0") + ":" + s
    }

    function isTrackSelected(track: var, demoOverrideId: int): bool {
        if (!track) return false
        if (root.demoMode && demoOverrideId >= 0) return Number(track.id) === demoOverrideId
        return Boolean(track.selected)
    }

    FileDialog {
        id: subtitleFileDialog
        title: "选择外挂字幕文件"
        nameFilters: ["字幕文件 (*.srt *.ass *.ssa *.vtt *.sub)", "所有文件 (*)"]
        onAccepted: root.player.loadExternalSubtitle(selectedFile.toString())
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 12

        // Clean drawer header
        RowLayout {
            Layout.fillWidth: true
            spacing: 8

            Text {
                Layout.fillWidth: true
                text: "音画与字幕"
                color: "#F5F7FC"
                font.pixelSize: 15
                font.bold: true
                elide: Text.ElideRight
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

        // 3-segment top Tab switcher
        Rectangle {
            Layout.fillWidth: true
            implicitHeight: 36
            radius: 10
            color: "#12FFFFFF"
            border.width: 1
            border.color: "#1FFFFFFF"

            SlidingPill {
                color: "#26FFFFFF"
                targetItem: tabRepeater.count > 0 && root.activeTab >= 0 && root.activeTab < tabRepeater.count
                    ? tabRepeater.itemAt(root.activeTab) : null
            }

            RowLayout {
                anchors.fill: parent
                anchors.margins: 3
                spacing: 2

                Repeater {
                    id: tabRepeater
                    model: root.tabLabels
                    Button {
                        id: tabBtn
                        required property int index
                        required property string modelData
                        readonly property bool isSelected: index === root.activeTab

                        Layout.fillWidth: true
                        Layout.preferredWidth: 1
                        Layout.fillHeight: true
                        padding: 0
                        hoverEnabled: true
                        onClicked: root.activeTab = tabBtn.index
                        HoverHandler { cursorShape: Qt.PointingHandCursor }

                        contentItem: Text {
                            text: tabBtn.modelData
                            color: tabBtn.isSelected ? Theme.cinemaAccent : (tabBtn.hovered ? "#FFFFFF" : "#99F5F7FC")
                            font.pixelSize: 12
                            font.weight: tabBtn.isSelected ? Font.DemiBold : Font.Medium
                            horizontalAlignment: Text.AlignHCenter
                            verticalAlignment: Text.AlignVCenter
                            elide: Text.ElideRight
                        }
                        background: Rectangle {
                            radius: 7
                            color: !tabBtn.isSelected && tabBtn.hovered ? "#0DFFFFFF" : "transparent"
                        }
                    }
                }
            }
        }

        Flickable {
            id: scroll
            Layout.fillWidth: true
            Layout.fillHeight: true
            contentWidth: width
            contentHeight: tabBody.implicitHeight
            clip: true
            boundsBehavior: Flickable.StopAtBounds

            ScrollBar.vertical: ScrollBar {
                width: 4
                policy: scroll.contentHeight > scroll.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff
                contentItem: Rectangle { implicitWidth: 4; radius: 2; color: "#40FFFFFF" }
            }

            ColumnLayout {
                id: tabBody
                width: Math.max(0, scroll.width - (scroll.contentHeight > scroll.height ? 8 : 0))
                spacing: 14

                // TAB 0: 画面 (Aspect, Hardware Decode, Native HDR, ABR notice, Color filters)
                ColumnLayout {
                    visible: root.activeTab === 0
                    Layout.fillWidth: true
                    spacing: 14

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 8

                        SectionHeader { title: "画幅比例" }

                        SegmentedThree {
                            Layout.fillWidth: true
                            labels: root.aspectLabels
                            selectedIndex: Math.max(0, root.aspectPresets.indexOf(root.aspectPreset))
                            onSelected: function(idx) { root.aspectPresetSelected(root.aspectPresets[idx]) }
                        }
                    }

                    Rectangle { Layout.fillWidth: true; implicitHeight: 1; color: "#17FFFFFF" }

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 10

                        // Hardware decode switch
                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 10
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 2
                                Text {
                                    Layout.fillWidth: true
                                    text: "硬件解码"
                                    color: "#F5F7FC"
                                    font.pixelSize: 13
                                    font.weight: Font.Medium
                                }
                                Text {
                                    Layout.fillWidth: true
                                    text: root.hwdecEnabled ? "D3D11VA GPU 加速已开启" : "当前使用 CPU 软件解码"
                                    color: "#80F5F7FC"
                                    font.pixelSize: 11
                                }
                            }
                            AppleSwitch {
                                checked: root.hwdecEnabled
                                trackWidth: 38
                                trackHeight: 22
                                thumbInset: 2.5
                                offColor: "#2EFFFFFF"
                                onColor: Theme.cinemaAccent
                                Accessible.name: "硬件解码开关"
                                onToggled: root.hwdecToggled(checked)
                            }
                        }

                        // Native HDR switch (visible when supported)
                        RowLayout {
                            visible: root.nativeHdrSupported
                            Layout.fillWidth: true
                            spacing: 10
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 2
                                Text {
                                    Layout.fillWidth: true
                                    text: "原生 HDR 输出"
                                    color: "#F5F7FC"
                                    font.pixelSize: 13
                                    font.weight: Font.Medium
                                }
                                Text {
                                    Layout.fillWidth: true
                                    text: root.nativeHdrActive ? "已启用原生 HDR 直通输出" : "检测到显示器支持原生 HDR"
                                    color: root.nativeHdrActive ? Theme.cinemaAccent : "#80F5F7FC"
                                    font.pixelSize: 11
                                }
                            }
                            AppleSwitch {
                                checked: root.nativeHdrActive
                                trackWidth: 38
                                trackHeight: 22
                                thumbInset: 2.5
                                offColor: "#2EFFFFFF"
                                onColor: Theme.cinemaAccent
                                Accessible.name: "原生 HDR 输出开关"
                                onToggled: root.nativeHdrRequested()
                            }
                        }

                        // Adaptive bitrate notice (only when active)
                        Rectangle {
                            visible: root.adaptiveSingleStream
                            Layout.fillWidth: true
                            implicitHeight: 34
                            radius: 8
                            color: "#12FFFFFF"
                            border.width: 1
                            border.color: "#1FFFFFFF"
                            RowLayout {
                                anchors.fill: parent
                                anchors.leftMargin: 10
                                anchors.rightMargin: 10
                                spacing: 8
                                IrisIcon { name: "sliders"; size: 13; color: Theme.cinemaAccent }
                                Text {
                                    Layout.fillWidth: true
                                    text: "自适应码率流 · 自动匹配网络带宽"
                                    color: "#D9F5F7FC"
                                    font.pixelSize: 12
                                    elide: Text.ElideRight
                                }
                            }
                        }
                    }

                    Rectangle { Layout.fillWidth: true; implicitHeight: 1; color: "#17FFFFFF" }

                    // Color adjustments
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 10

                        RowLayout {
                            Layout.fillWidth: true
                            SectionHeader { Layout.fillWidth: true; title: "色彩调节" }
                            SubtleOutlineButton {
                                label: "恢复默认"
                                buttonHeight: 26
                                onClicked: root.player.resetVideoFilters()
                            }
                        }

                        Repeater {
                            model: ["brightness", "contrast", "saturation"]
                            RowLayout {
                                id: filterRow
                                required property int index
                                required property string modelData
                                Layout.fillWidth: true
                                spacing: 8
                                Text {
                                    Layout.preferredWidth: 34
                                    text: ["亮度", "对比", "饱和"][filterRow.index]
                                    color: "#BDF5F7FC"
                                    font.pixelSize: 12
                                }
                                CinemaRange {
                                    Layout.fillWidth: true
                                    from: -100
                                    to: 100
                                    stepSize: 1
                                    value: root.player[filterRow.modelData]
                                    timePreviewEnabled: false
                                    onMoved: root.player[filterRow.modelData] = Math.round(value)
                                }
                                Text {
                                    Layout.preferredWidth: 30
                                    horizontalAlignment: Text.AlignRight
                                    text: String(root.player[filterRow.modelData])
                                    color: "#8CF5F7FC"
                                    font.pixelSize: 12
                                    font.features: ({ "tnum": 1 })
                                }
                            }
                        }
                    }
                }

                // TAB 1: 音轨与字幕
                ColumnLayout {
                    visible: root.activeTab === 1
                    Layout.fillWidth: true
                    spacing: 14

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 6

                        SectionHeader { title: "音轨" }

                        Repeater {
                            model: root.audio
                            TrackRadioRow {
                                id: audioRow
                                required property var modelData
                                Layout.fillWidth: true
                                label: String(modelData.label || ("音轨 #" + modelData.id))
                                selected: root.isTrackSelected(modelData, root.demoSelectedAudioId)
                                onClicked: {
                                    if (root.demoMode) root.demoSelectedAudioId = Number(audioRow.modelData.id)
                                    else root.player.selectAudioTrack(audioRow.modelData.id)
                                }
                            }
                        }
                    }

                    Rectangle { Layout.fillWidth: true; implicitHeight: 1; color: "#17FFFFFF" }

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 6

                        SectionHeader { title: "字幕轨" }

                        Repeater {
                            model: root.subtitles
                            TrackRadioRow {
                                id: subRow
                                required property var modelData
                                Layout.fillWidth: true
                                label: String(modelData.label || ("字幕 #" + modelData.id))
                                selected: root.isTrackSelected(modelData, root.demoSelectedSubId)
                                onClicked: {
                                    if (root.demoMode) root.demoSelectedSubId = Number(subRow.modelData.id)
                                    else root.player.selectSubtitleTrack(subRow.modelData.id)
                                }
                            }
                        }
                    }

                    Rectangle { Layout.fillWidth: true; implicitHeight: 1; color: "#17FFFFFF" }

                    // Subtitle delay stepper
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 8

                        SectionHeader { title: "字幕延迟" }

                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 8

                            SubtleOutlineButton {
                                label: "−0.5s"
                                buttonHeight: 32
                                Layout.preferredWidth: 68
                                onClicked: root.player.setSubtitleDelay(root.player.subtitleDelay - 0.5)
                            }

                            Button {
                                id: delayResetBtn
                                Layout.fillWidth: true
                                implicitHeight: 32
                                padding: 0
                                hoverEnabled: true
                                ToolTip.visible: hovered
                                ToolTip.text: "点击重置为 0.0s"
                                onClicked: root.player.setSubtitleDelay(0)
                                HoverHandler { cursorShape: Qt.PointingHandCursor }

                                contentItem: Text {
                                    text: (root.player.subtitleDelay >= 0 ? "+" : "") + root.player.subtitleDelay.toFixed(1) + " s"
                                    color: Math.abs(root.player.subtitleDelay) > 0.01 ? Theme.cinemaAccent : "#E6F5F7FC"
                                    font.pixelSize: 13
                                    font.weight: Font.DemiBold
                                    font.features: ({ "tnum": 1 })
                                    horizontalAlignment: Text.AlignHCenter
                                    verticalAlignment: Text.AlignVCenter
                                }
                                background: Rectangle {
                                    radius: 8
                                    color: delayResetBtn.hovered ? "#1AFFFFFF" : "#0DFFFFFF"
                                    border.width: 1
                                    border.color: Math.abs(root.player.subtitleDelay) > 0.01
                                        ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.45)
                                        : "#24FFFFFF"
                                }
                            }

                            SubtleOutlineButton {
                                label: "+0.5s"
                                buttonHeight: 32
                                Layout.preferredWidth: 68
                                onClicked: root.player.setSubtitleDelay(root.player.subtitleDelay + 0.5)
                            }
                        }
                    }

                    // External subtitle row button
                    Button {
                        id: extSubBtn
                        Layout.fillWidth: true
                        implicitHeight: 40
                        padding: 0
                        hoverEnabled: true
                        onClicked: subtitleFileDialog.open()
                        PressScale { pressed: extSubBtn.down; hoverScale: 1.01; pressScale: 0.99 }
                        HoverHandler { cursorShape: Qt.PointingHandCursor }

                        contentItem: RowLayout {
                            anchors.fill: parent
                            anchors.leftMargin: 12
                            anchors.rightMargin: 12
                            spacing: 10
                            IrisIcon { name: "folder"; size: 14; color: Theme.cinemaAccent }
                            Text {
                                Layout.fillWidth: true
                                text: "加载外挂字幕"
                                color: "#F5F7FC"
                                font.pixelSize: 13
                                font.weight: Font.Medium
                            }
                            IrisIcon { name: "chevR"; size: 13; color: "#80F5F7FC" }
                        }
                        background: Rectangle {
                            radius: Theme.radiusMd
                            color: extSubBtn.hovered ? "#1AFFFFFF" : "#0DFFFFFF"
                            border.width: 1
                            border.color: extSubBtn.hovered ? "#3DFFFFFF" : "#24FFFFFF"
                        }
                    }
                }

                // TAB 2: 跳过标记
                ColumnLayout {
                    visible: root.activeTab === 2
                    Layout.fillWidth: true
                    spacing: 12

                    Text {
                        visible: !root.canMarkSkip
                        Layout.fillWidth: true
                        text: "当前片源暂不支持片头片尾标记（如直播或无剧集索引流）。"
                        color: "#8CF5F7FC"
                        font.pixelSize: 12
                        wrapMode: Text.Wrap
                    }

                    ColumnLayout {
                        visible: root.canMarkSkip
                        Layout.fillWidth: true
                        spacing: 12

                        // Intro status & action row
                        Rectangle {
                            Layout.fillWidth: true
                            implicitHeight: introCol.implicitHeight + 24
                            radius: Theme.radiusMd
                            color: "#0DFFFFFF"
                            border.width: 1
                            border.color: "#1FFFFFFF"

                            ColumnLayout {
                                id: introCol
                                anchors.fill: parent
                                anchors.margins: 12
                                spacing: 10

                                RowLayout {
                                    Layout.fillWidth: true
                                    Text {
                                        Layout.fillWidth: true
                                        text: "片头跳过点"
                                        color: "#BDF5F7FC"
                                        font.pixelSize: 13
                                    }
                                    Text {
                                        text: root.savedIntroSec > 0 ? root.formatShortTime(root.savedIntroSec) : "未设置"
                                        color: root.savedIntroSec > 0 ? Theme.cinemaAccent : "#66F5F7FC"
                                        font.pixelSize: 13
                                        font.weight: root.savedIntroSec > 0 ? Font.DemiBold : Font.Normal
                                        font.features: ({ "tnum": 1 })
                                    }
                                }

                                SubtleOutlineButton {
                                    Layout.fillWidth: true
                                    buttonHeight: 34
                                    label: "将当前位置设为片头"
                                    onClicked: root.markIntroRequested()
                                }
                            }
                        }

                        // Outro status & action row
                        Rectangle {
                            Layout.fillWidth: true
                            implicitHeight: outroCol.implicitHeight + 24
                            radius: Theme.radiusMd
                            color: "#0DFFFFFF"
                            border.width: 1
                            border.color: "#1FFFFFFF"

                            ColumnLayout {
                                id: outroCol
                                anchors.fill: parent
                                anchors.margins: 12
                                spacing: 10

                                RowLayout {
                                    Layout.fillWidth: true
                                    Text {
                                        Layout.fillWidth: true
                                        text: "片尾提前切集"
                                        color: "#BDF5F7FC"
                                        font.pixelSize: 13
                                    }
                                    Text {
                                        text: root.savedOutroSec > 0 ? ("剩余 " + root.formatShortTime(root.savedOutroSec)) : "未设置"
                                        color: root.savedOutroSec > 0 ? Theme.cinemaAccent : "#66F5F7FC"
                                        font.pixelSize: 13
                                        font.weight: root.savedOutroSec > 0 ? Font.DemiBold : Font.Normal
                                        font.features: ({ "tnum": 1 })
                                    }
                                }

                                SubtleOutlineButton {
                                    Layout.fillWidth: true
                                    buttonHeight: 34
                                    label: "将当前剩余时长设为片尾"
                                    onClicked: root.markOutroRequested()
                                }
                            }
                        }

                        SubtleOutlineButton {
                            visible: root.savedIntroSec > 0 || root.savedOutroSec > 0
                            Layout.fillWidth: true
                            buttonHeight: 32
                            label: "清除片头片尾标记"
                            onClicked: root.clearSkipMarksRequested()
                        }
                    }
                }
            }
        }
    }

    component SectionHeader: Text {
        property string title: ""
        text: title
        color: "#8CF5F7FC"
        font.pixelSize: 12
        font.weight: Font.DemiBold
    }

    component SegmentedThree: Item {
        id: segRoot
        property var labels: []
        property int selectedIndex: 0
        signal selected(int index)

        implicitHeight: 34

        Rectangle {
            anchors.fill: parent
            radius: 9
            color: "#12FFFFFF"
            border.width: 1
            border.color: "#24FFFFFF"
        }

        SlidingPill {
            color: Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.20)
            targetItem: segChoices.count > 0 && segRoot.selectedIndex >= 0 && segRoot.selectedIndex < segChoices.count
                ? segChoices.itemAt(segRoot.selectedIndex) : null
        }

        RowLayout {
            anchors.fill: parent
            anchors.margins: 3
            spacing: 2

            Repeater {
                id: segChoices
                model: segRoot.labels
                Button {
                    id: segBtn
                    required property int index
                    required property string modelData
                    readonly property bool isSelected: index === segRoot.selectedIndex

                    Layout.fillWidth: true
                    Layout.preferredWidth: 1
                    Layout.fillHeight: true
                    padding: 0
                    hoverEnabled: true
                    onClicked: segRoot.selected(segBtn.index)
                    HoverHandler { cursorShape: Qt.PointingHandCursor }

                    contentItem: Text {
                        text: segBtn.modelData
                        color: segBtn.isSelected ? Theme.cinemaAccent : (segBtn.hovered ? "#FFFFFF" : "#B3F5F7FC")
                        font.pixelSize: 12
                        font.weight: segBtn.isSelected ? Font.DemiBold : Font.Medium
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                        elide: Text.ElideRight
                    }
                    background: Rectangle {
                        radius: 6
                        color: !segBtn.isSelected && segBtn.hovered ? "#0DFFFFFF" : "transparent"
                        border.width: segBtn.isSelected ? 1 : 0
                        border.color: Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.45)
                    }
                }
            }
        }
    }

    component TrackRadioRow: Button {
        id: trRow
        property string label: ""
        property bool selected: false

        implicitHeight: 38
        padding: 0
        leftPadding: 12
        rightPadding: 12
        hoverEnabled: true
        PressScale { pressed: trRow.down; hoverScale: 1.01; pressScale: 0.99 }
        HoverHandler { cursorShape: Qt.PointingHandCursor }

        contentItem: RowLayout {
            spacing: 10

            Text {
                Layout.fillWidth: true
                text: trRow.label
                color: trRow.selected ? "#FFFFFF" : "#CCF5F7FC"
                font.pixelSize: 13
                font.weight: trRow.selected ? Font.DemiBold : Font.Medium
                elide: Text.ElideRight
            }

            IrisIcon {
                visible: trRow.selected
                name: "check"
                size: 14
                color: Theme.cinemaAccent
            }
        }

        background: Rectangle {
            radius: 9
            color: trRow.selected
                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.14)
                : (trRow.hovered ? "#14FFFFFF" : "#08FFFFFF")
            border.width: 1
            border.color: trRow.selected
                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.45)
                : (trRow.hovered ? "#2EFFFFFF" : "#14FFFFFF")
        }
    }

    component SubtleOutlineButton: Button {
        id: outBtn
        property string label: ""
        property int buttonHeight: 32

        implicitHeight: buttonHeight
        implicitWidth: outTxt.implicitWidth + 24
        padding: 0
        hoverEnabled: true
        PressScale { pressed: outBtn.down; hoverScale: 1.01; pressScale: 0.98 }
        HoverHandler { cursorShape: Qt.PointingHandCursor }

        contentItem: Text {
            id: outTxt
            text: outBtn.label
            color: outBtn.hovered ? "#FFFFFF" : "#E6F5F7FC"
            font.pixelSize: 12
            font.weight: Font.Medium
            font.features: ({ "tnum": 1 })
            horizontalAlignment: Text.AlignHCenter
            verticalAlignment: Text.AlignVCenter
        }

        background: Rectangle {
            radius: 8
            color: outBtn.hovered ? "#22FFFFFF" : "#14FFFFFF"
            border.width: 1
            border.color: outBtn.hovered ? "#47FFFFFF" : "#2EFFFFFF"
        }
    }
}
