pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root
    property Item backdropSource: null
    property bool compact: false
    property bool pipMode: false
    property bool danmakuEnabled: false
    property bool hasDanmaku: false
    property bool canCast: false
    property bool castPanelOpen: false
    property bool shortcutsOpen: false
    property string activeCastDevice: ""
    property bool liveStream: false
    property bool incognitoMode: false
    property string title: ""
    property string episode: ""
    property string details: ""
    readonly property alias hovered: hover.hovered

    signal backRequested()
    signal castRequested()
    signal disconnectCastRequested()
    signal shortcutsRequested()
    signal zenRequested()
    signal pipRequested()
    signal danmakuRequested()
    signal localRequested()
    signal windowMoveRequested()
    signal fullscreenRequested()

    implicitHeight: compact ? 54 : 76

    // Ultra-light top readability feather (#59000000 -> transparent) so video stays full-bleed
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: "#59000000" }
            GradientStop { position: 0.62; color: "#22000000" }
            GradientStop { position: 1.0; color: "transparent" }
        }
    }

    MouseArea {
        anchors.fill: parent
        onPressed: root.windowMoveRequested()
        onDoubleClicked: root.fullscreenRequested()
    }
    HoverHandler { id: hover }

    RowLayout {
        id: row
        anchors {
            top: parent.top
            left: parent.left
            right: parent.right
            topMargin: root.compact ? 8 : 14
            leftMargin: root.compact ? 10 : 20
            // Reserve 148px safe zone on the right for Main.qml global WindowControlsOverlay (- □ ×)
            rightMargin: root.compact ? 10 : 148
        }
        spacing: root.compact ? 10 : 12

        CinemaPillButton {
            variant: "circle"
            glassVariant: "playerDock"
            buttonHeight: root.compact ? 32 : 36
            iconName: "chevL"
            iconSize: root.compact ? 15 : 17
            backdropSource: root.backdropSource
            Accessible.name: root.compact ? "返回主窗" : "退出播放器"
            ToolTip.visible: hovered
            ToolTip.text: root.compact ? "返回主窗" : "返回"
            onClicked: root.backRequested()
        }

        ColumnLayout {
            Layout.fillWidth: true
            Layout.minimumWidth: 120
            spacing: 2

            RowLayout {
                id: titleRow
                Layout.fillWidth: true
                spacing: 8

                Text {
                    Layout.maximumWidth: Math.min(440, Math.max(140, root.width * 0.42))
                    text: root.title
                    color: "#FFFFFF"
                    font.pixelSize: root.compact ? 14 : 18
                    font.bold: true
                    elide: Text.ElideRight
                }

                Rectangle {
                    id: epTagPill
                    visible: !root.compact && (root.liveStream || root.episode.length > 0)
                    readonly property real maxEpW: 168
                    readonly property real epTextW: Math.min(epTagText.implicitWidth, maxEpW)
                    implicitWidth: epTextW + 16
                    implicitHeight: 20
                    radius: 6
                    color: Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.14)
                    border.width: 1
                    border.color: Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.34)

                    Text {
                        id: epTagText
                        anchors.centerIn: parent
                        width: epTagPill.epTextW
                        text: root.liveStream ? "LIVE" : root.episode
                        color: Theme.cinemaAccent
                        font.pixelSize: 11
                        font.weight: Font.DemiBold
                        font.features: ({ "tnum": 1 })
                        elide: Text.ElideMiddle
                        horizontalAlignment: Text.AlignHCenter
                    }
                }

                Rectangle {
                    id: incognitoPill
                    visible: !root.compact && root.incognitoMode
                    implicitWidth: incLabel.implicitWidth + 12
                    implicitHeight: 20
                    radius: 6
                    color: "#1AFFFFFF"
                    border.width: 1
                    border.color: "#2EFFFFFF"
                    Text {
                        id: incLabel
                        anchors.centerIn: parent
                        text: "无痕"
                        color: "#D9F5F7FC"
                        font.pixelSize: 11
                        font.weight: Font.Medium
                    }
                }

                Item { Layout.fillWidth: true }
            }

            Text {
                Layout.fillWidth: true
                visible: !root.compact && root.details.trim().length > 0
                text: root.details.trim()
                color: "#94F5F7FC"
                font.pixelSize: 11
                font.features: ({ "tnum": 1 })
                elide: Text.ElideRight
            }
        }

        // Connected cast status capsule
        GlassSurface {
            visible: !root.compact && root.activeCastDevice.length > 0
            variant: "playerDock"
            radius: height / 2
            backdropSource: root.backdropSource
            implicitWidth: castPillRow.implicitWidth + 20
            implicitHeight: 34

            RowLayout {
                id: castPillRow
                anchors.centerIn: parent
                spacing: 8
                IrisIcon { name: "cast"; size: 13; color: Theme.ok }
                Text {
                    text: root.activeCastDevice
                    color: "#F5F7FC"
                    font.pixelSize: 12
                    font.weight: Font.Medium
                    elide: Text.ElideRight
                    Layout.maximumWidth: 140
                }
                Button {
                    id: disconnectCastBtn
                    padding: 0
                    horizontalPadding: 6
                    implicitHeight: 22
                    hoverEnabled: true
                    Accessible.name: "断开投屏"
                    onClicked: root.disconnectCastRequested()
                    contentItem: Text {
                        text: "断开"
                        color: Theme.cinemaAccent
                        font.pixelSize: 11
                        font.weight: Font.DemiBold
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    background: Rectangle {
                        radius: height / 2
                        color: disconnectCastBtn.hovered ? "#1FFFFFFF" : "transparent"
                    }
                }
            }
        }

        // Unified floating frosted glass capsule for top-right actions
        GlassSurface {
            visible: !root.compact
            variant: "playerDock"
            backdropSource: root.backdropSource
            radius: height / 2
            implicitHeight: 38
            implicitWidth: actionsRow.implicitWidth + 12

            Row {
                id: actionsRow
                anchors.centerIn: parent
                spacing: 2

                HeaderActionButton {
                    visible: !root.liveStream
                    iconName: "danmaku"
                    label: root.width >= 760 ? "弹幕" : ""
                    active: root.danmakuEnabled
                    Accessible.name: root.danmakuEnabled ? "关闭弹幕" : "开启弹幕"
                    ToolTip.visible: hovered
                    ToolTip.text: root.danmakuEnabled ? "关闭弹幕 (D)" : "开启弹幕 (D)"
                    onClicked: root.danmakuRequested()
                }

                HeaderActionButton {
                    visible: root.canCast
                    iconName: "cast"
                    label: root.width >= 760 ? "投屏" : ""
                    active: root.castPanelOpen || root.activeCastDevice.length > 0
                    Accessible.name: "投屏"
                    ToolTip.visible: hovered
                    ToolTip.text: "DLNA 投屏"
                    onClicked: root.castRequested()
                }

                HeaderActionButton {
                    iconName: "pip"
                    active: root.pipMode
                    Accessible.name: root.pipMode ? "退出画中画" : "画中画"
                    ToolTip.visible: hovered
                    ToolTip.text: root.pipMode ? "退出画中画" : "画中画小窗"
                    onClicked: root.pipRequested()
                }

                HeaderActionButton {
                    glyphText: "?"
                    active: root.shortcutsOpen
                    Accessible.name: "快捷键速查"
                    ToolTip.visible: hovered
                    ToolTip.text: "快捷键 (?)"
                    onClicked: root.shortcutsRequested()
                }
            }
        }
    }

    component HeaderActionButton: Button {
        id: btn
        property string iconName: ""
        property string glyphText: ""
        property string label: ""
        property bool active: false

        readonly property color tintColor: active ? Theme.cinemaAccent : (hovered ? "#FFFFFF" : "#D9F5F7FC")

        padding: 0
        leftPadding: label.length > 0 ? 11 : 0
        rightPadding: label.length > 0 ? 11 : 0
        implicitWidth: label.length > 0 ? (btnRow.implicitWidth + leftPadding + rightPadding) : 32
        implicitHeight: 32
        hoverEnabled: true
        PressScale { pressed: btn.down; hoverScale: 1.03; pressScale: 0.96 }
        HoverHandler { cursorShape: Qt.PointingHandCursor }

        contentItem: Item {
            implicitWidth: btnRow.implicitWidth
            implicitHeight: btnRow.implicitHeight

            Row {
                id: btnRow
                anchors.centerIn: parent
                spacing: 5

                IrisIcon {
                    visible: btn.iconName.length > 0
                    anchors.verticalCenter: parent.verticalCenter
                    name: btn.iconName
                    size: 14
                    color: btn.tintColor
                }

                Text {
                    visible: btn.glyphText.length > 0
                    anchors.verticalCenter: parent.verticalCenter
                    text: btn.glyphText
                    color: btn.tintColor
                    font.pixelSize: 13
                    font.weight: Font.DemiBold
                    font.features: ({ "tnum": 1 })
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                }

                Text {
                    visible: btn.label.length > 0
                    anchors.verticalCenter: parent.verticalCenter
                    text: btn.label
                    color: btn.tintColor
                    font.pixelSize: 12
                    font.weight: btn.active ? Font.DemiBold : Font.Medium
                }
            }
        }

        background: Rectangle {
            radius: height / 2
            color: btn.active
                ? Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.18)
                : (btn.hovered ? "#1FFFFFFF" : "transparent")
            border.width: btn.visualFocus || btn.active ? 1 : 0
            border.color: btn.visualFocus
                ? Theme.cinemaAccent
                : Qt.rgba(Theme.cinemaAccent.r, Theme.cinemaAccent.g, Theme.cinemaAccent.b, 0.55)
        }
    }
}
