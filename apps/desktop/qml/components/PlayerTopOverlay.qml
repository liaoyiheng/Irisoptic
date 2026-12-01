import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Window
import Irisoptic.Player 1.0

Item {
    id: topOverlay

    property bool pipMode: false
    property bool isFullscreen: false
    property bool shown: true
    property string activeMediaTitle: ""
    property string activeEpisodeName: ""
    property string activeLineName: ""
    property string stateText: ""

    readonly property alias hovered: topBarHover.hovered

    signal exitRequested()
    signal openLocalFileRequested()
    signal togglePipRequested()
    signal toggleFullscreenRequested()
    signal lineDrawerRequested()

    height: topOverlay.pipMode ? 54 : 96
    opacity: topOverlay.shown ? 1.0 : 0.0
    visible: opacity > 0.01
    Behavior on opacity { NumberAnimation { duration: Theme.durFastMs; easing.type: Easing.OutCubic } }

    component TopIconButton: Button {
        id: topBtn
        property string iconName: "info"
        property bool active: false
        property string tipText: ""

        implicitWidth: 34
        implicitHeight: 34
        padding: 0
        hoverEnabled: true
        scale: down ? 0.94 : 1.0
        Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }

        contentItem: Item {
            IrisIcon {
                anchors.centerIn: parent
                name: topBtn.iconName
                size: 16
                color: topBtn.active ? Theme.accent : "#F5F5F7"
            }
        }

        background: Rectangle {
            radius: 10
            color: topBtn.active
                ? "#2E0A84FF"
                : (topBtn.hovered ? "#2BFFFFFF" : "#14FFFFFF")
            border.width: 1
            border.color: topBtn.active ? "#5C0A84FF" : "#22FFFFFF"
            Behavior on color { ColorAnimation { duration: 120 } }
        }

        ToolTip.visible: hovered && tipText.length > 0
        ToolTip.delay: 400
        ToolTip.text: tipText
    }

    // Soft cinema top vignette
    Rectangle {
        anchors.fill: parent
        gradient: Gradient {
            GradientStop { position: 0.0; color: "#D9000000" }
            GradientStop { position: 0.55; color: "#73000000" }
            GradientStop { position: 1.0; color: "#00000000" }
        }
    }

    // Allow dragging frameless window from top empty region
    MouseArea {
        anchors.fill: parent
        acceptedButtons: Qt.LeftButton
        onPressed: {
            if (Window.window && !topOverlay.isFullscreen) {
                Window.window.startSystemMove()
            }
        }
        onDoubleClicked: topOverlay.toggleFullscreenRequested()
    }

    HoverHandler { id: topBarHover }

    RowLayout {
        anchors.top: parent.top
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.topMargin: topOverlay.pipMode ? 10 : 18
        anchors.leftMargin: topOverlay.pipMode ? 12 : 24
        anchors.rightMargin: topOverlay.pipMode ? 12 : 24
        spacing: 12

        // Prominent Rounded-Pill Return / Exit Button
        Button {
            id: exitPillBtn
            leftPadding: topOverlay.pipMode ? 9 : 12
            rightPadding: topOverlay.pipMode ? 9 : 12
            topPadding: 0
            bottomPadding: 0
            hoverEnabled: true
            scale: down ? 0.96 : 1.0
            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
            onClicked: topOverlay.exitRequested()

            contentItem: RowLayout {
                spacing: 6

                IrisIcon { name: "chevL"; size: 15; color: "#F5F5F7" }

                Text {
                    visible: !topOverlay.pipMode
                    text: "返回"
                    color: "#F5F5F7"
                    font.pixelSize: 13
                    font.weight: Font.DemiBold
                }

                Rectangle {
                    visible: !topOverlay.pipMode
                    implicitWidth: escLabel.implicitWidth + 10
                    implicitHeight: 18
                    radius: 5
                    color: "#22FFFFFF"
                    border.width: 1
                    border.color: "#2EFFFFFF"

                    Text {
                        id: escLabel
                        anchors.centerIn: parent
                        text: "Esc"
                        color: "#D4D4D8"
                        font.family: "Consolas"
                        font.pixelSize: 10
                    }
                }
            }

            background: Rectangle {
                implicitWidth: topOverlay.pipMode ? 34 : (exitPillBtn.contentItem.implicitWidth + 24)
                implicitHeight: topOverlay.pipMode ? 32 : 36
                radius: implicitHeight / 2
                color: exitPillBtn.hovered ? "#40FFFFFF" : "#26FFFFFF"
                border.width: 1
                border.color: exitPillBtn.hovered ? "#52FFFFFF" : "#38FFFFFF"
                Behavior on color { ColorAnimation { duration: 120 } }
            }

            ToolTip.visible: hovered && topOverlay.pipMode
            ToolTip.text: "退出播放 (Esc)"
        }

        // Title + Episode Subtitle + Soft Status Tag
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 2

            Text {
                Layout.fillWidth: true
                text: topOverlay.activeMediaTitle.length > 0 ? topOverlay.activeMediaTitle : "未选择媒体"
                color: "#F5F5F7"
                font.pixelSize: topOverlay.pipMode ? 12 : 16
                font.weight: Font.DemiBold
                elide: Text.ElideRight
            }

            RowLayout {
                visible: !topOverlay.pipMode
                spacing: 8

                Rectangle {
                    visible: topOverlay.activeLineName.length > 0
                    implicitWidth: lineTagRow.implicitWidth + 14
                    implicitHeight: 20
                    radius: 6
                    color: lineTagArea.containsMouse ? "#380A84FF" : "#220A84FF"
                    border.width: 1
                    border.color: "#4D0A84FF"

                    RowLayout {
                        id: lineTagRow
                        anchors.centerIn: parent
                        spacing: 4
                        IrisIcon { name: "layers"; size: 11; color: Theme.accent }
                        Text {
                            text: topOverlay.activeLineName
                            color: "#E4E4E7"
                            font.pixelSize: 11
                            font.weight: Font.Medium
                        }
                    }

                    MouseArea {
                        id: lineTagArea
                        anchors.fill: parent
                        hoverEnabled: true
                        cursorShape: Qt.PointingHandCursor
                        onClicked: topOverlay.lineDrawerRequested()
                    }
                }

                Text {
                    visible: topOverlay.activeEpisodeName.length > 0
                    text: topOverlay.activeEpisodeName
                    color: "#A1A1AA"
                    font.pixelSize: 12
                    elide: Text.ElideRight
                    Layout.maximumWidth: 320
                }

                Rectangle {
                    implicitWidth: stateChipText.implicitWidth + 12
                    implicitHeight: 18
                    radius: 5
                    color: "#1FFFFFFF"

                    Text {
                        id: stateChipText
                        anchors.centerIn: parent
                        text: HdrPlayerController.hdrActive ? "原生 HDR" : topOverlay.stateText
                        color: HdrPlayerController.hdrActive ? Theme.accent : "#A1A1AA"
                        font.pixelSize: 10
                        font.weight: Font.Medium
                    }
                }
            }
        }

        // Top-Right Minimal Icon Actions
        RowLayout {
            spacing: 8

            TopIconButton {
                visible: !topOverlay.pipMode
                iconName: "folder"
                tipText: "打开本地视频"
                onClicked: topOverlay.openLocalFileRequested()
            }

            TopIconButton {
                iconName: "pip"
                active: topOverlay.pipMode
                tipText: topOverlay.pipMode ? "还原窗口" : "画中画小窗"
                onClicked: topOverlay.togglePipRequested()
            }

            TopIconButton {
                visible: !topOverlay.pipMode
                iconName: topOverlay.isFullscreen ? "exitfull" : "full"
                tipText: topOverlay.isFullscreen ? "退出全屏 (F)" : "全屏播放 (F)"
                onClicked: topOverlay.toggleFullscreenRequested()
            }
        }
    }
}
