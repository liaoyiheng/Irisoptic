import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: centerOverlay

    property bool isBuffering: false
    property int bufferingPercent: 0
    property bool isIdleOrReady: true
    property string activeMediaTitle: ""
    property string activeMediaUrl: ""
    property string playerError: ""
    property string feedbackIcon: "play"
    property bool hasLines: false
    property string switchToastText: ""

    signal openLocalFileRequested()
    signal clearErrorRequested()
    signal retryPlaybackRequested()
    signal switchLineRequested()
    signal exitRequested()

    function showFeedback(iconName) {
        if (iconName && feedbackIcon !== iconName) {
            feedbackIcon = iconName
        }
        feedbackAnim.restart()
    }

    // Soft top auto-switch / line-change status capsule
    Rectangle {
        visible: centerOverlay.switchToastText.length > 0
        anchors.top: parent.top
        anchors.topMargin: 76
        anchors.horizontalCenter: parent.horizontalCenter
        implicitWidth: Math.min(parent.width - 48, switchToastRow.implicitWidth + 28)
        implicitHeight: 34
        radius: 17
        color: "#E0141418"
        border.width: 1
        border.color: "#4D0A84FF"
        z: 12

        RowLayout {
            id: switchToastRow
            anchors.centerIn: parent
            spacing: 8

            Rectangle {
                width: 8
                height: 8
                radius: 4
                color: Theme.accent
            }

            Text {
                text: centerOverlay.switchToastText
                color: "#F5F5F7"
                font.pixelSize: 12
                font.weight: Font.Medium
                elide: Text.ElideRight
                Layout.maximumWidth: Math.max(180, centerOverlay.width - 104)
            }
        }
    }

    // Center subtle play/pause tap feedback
    Rectangle {
        id: centerFeedbackBadge
        anchors.centerIn: parent
        width: 64
        height: 64
        radius: 32
        color: "#BA121216"
        border.width: 1
        border.color: "#29FFFFFF"
        opacity: 0.0
        scale: 0.85
        visible: opacity > 0.01

        IrisIcon {
            anchors.centerIn: parent
            anchors.horizontalCenterOffset: centerOverlay.feedbackIcon === "play" ? 2 : 0
            name: centerOverlay.feedbackIcon
            size: 24
            color: "#F5F5F7"
        }

        SequentialAnimation {
            id: feedbackAnim
            ParallelAnimation {
                NumberAnimation { target: centerFeedbackBadge; property: "opacity"; from: 0.0; to: 1.0; duration: 110; easing.type: Easing.OutCubic }
                NumberAnimation { target: centerFeedbackBadge; property: "scale"; from: 0.84; to: 1.0; duration: 130; easing.type: Easing.OutCubic }
            }
            PauseAnimation { duration: 180 }
            ParallelAnimation {
                NumberAnimation { target: centerFeedbackBadge; property: "opacity"; from: 1.0; to: 0.0; duration: 220; easing.type: Easing.OutCubic }
                NumberAnimation { target: centerFeedbackBadge; property: "scale"; from: 1.0; to: 1.12; duration: 220; easing.type: Easing.OutCubic }
            }
        }
    }

    // Restrained Buffering / Loading Indicator
    Rectangle {
        visible: centerOverlay.isBuffering
        anchors.centerIn: parent
        implicitWidth: bufRow.implicitWidth + 28
        implicitHeight: 40
        radius: 20
        color: "#CC121216"
        border.width: 1
        border.color: "#24FFFFFF"

        RowLayout {
            id: bufRow
            anchors.centerIn: parent
            spacing: 10

            Rectangle {
                width: 10
                height: 10
                radius: 5
                color: Theme.accent
                SequentialAnimation on opacity {
                    running: centerOverlay.isBuffering
                    loops: Animation.Infinite
                    NumberAnimation { from: 1.0; to: 0.3; duration: 650; easing.type: Easing.InOutSine }
                    NumberAnimation { from: 0.3; to: 1.0; duration: 650; easing.type: Easing.InOutSine }
                }
            }

            Text {
                text: centerOverlay.bufferingPercent > 0 && centerOverlay.bufferingPercent < 100
                    ? ("缓冲中 " + centerOverlay.bufferingPercent + "%")
                    : "正在加载片源..."
                color: "#F5F5F7"
                font.family: "Consolas"
                font.pixelSize: 12
            }
        }
    }

    // Idle / Ready Center Prompt
    ColumnLayout {
        anchors.centerIn: parent
        visible: centerOverlay.isIdleOrReady && centerOverlay.playerError.length === 0
        spacing: 14

        Rectangle {
            Layout.alignment: Qt.AlignHCenter
            width: 56
            height: 56
            radius: 16
            color: "#141418"
            border.width: 1
            border.color: "#24FFFFFF"
            IrisIcon { anchors.centerIn: parent; name: "film"; size: 24; color: "#F5F5F7" }
        }

        Text {
            Layout.alignment: Qt.AlignHCenter
            text: centerOverlay.activeMediaTitle.length > 0 ? centerOverlay.activeMediaTitle : "libmpv 影院播放器已就绪"
            color: "#F5F5F7"
            font.pixelSize: 18
            font.weight: Font.DemiBold
        }

        Text {
            Layout.alignment: Qt.AlignHCenter
            text: "D3D11VA 硬解 · 外挂 ASS/SRT 字幕 · 原生 HDR 输出"
            color: "#A1A1AA"
            font.pixelSize: 12
        }

        Button {
            Layout.alignment: Qt.AlignHCenter
            Layout.topMargin: 4
            scale: down ? 0.96 : 1.0
            Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
            onClicked: centerOverlay.openLocalFileRequested()
            contentItem: RowLayout {
                spacing: 8
                IrisIcon { name: "folder"; size: 14; color: "#09090B" }
                Text { text: "打开本地视频"; color: "#09090B"; font.pixelSize: 13; font.weight: Font.DemiBold }
            }
            background: Rectangle {
                implicitWidth: 144
                implicitHeight: 38
                radius: 11
                color: parent.hovered ? "#FFFFFF" : "#F5F5F7"
            }
        }
    }

    // Restrained Center-Upper Error Card (with Retry + Return)
    Rectangle {
        visible: centerOverlay.playerError.length > 0
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.verticalCenter: parent.verticalCenter
        anchors.verticalCenterOffset: -20
        width: Math.min(parent.width - 48, 460)
        implicitHeight: errCol.implicitHeight + 36
        radius: 16
        color: "#EE141418"
        border.width: 1
        border.color: "#3DFF453A"
        z: 10

        ColumnLayout {
            id: errCol
            anchors.fill: parent
            anchors.margins: 18
            spacing: 12

            RowLayout {
                Layout.fillWidth: true
                spacing: 8

                Rectangle {
                    width: 8
                    height: 8
                    radius: 4
                    color: Theme.err
                }

                Text {
                    Layout.fillWidth: true
                    text: "播放遇到问题"
                    color: "#F5F5F7"
                    font.pixelSize: 14
                    font.weight: Font.DemiBold
                }

                Button {
                    implicitWidth: 26
                    implicitHeight: 26
                    padding: 0
                    onClicked: centerOverlay.clearErrorRequested()
                    contentItem: Item {
                        IrisIcon { anchors.centerIn: parent; name: "x"; size: 13; color: "#A1A1AA" }
                    }
                    background: Rectangle {
                        radius: 7
                        color: parent.hovered ? "#22FFFFFF" : "transparent"
                    }
                }
            }

            Text {
                Layout.fillWidth: true
                text: centerOverlay.playerError
                color: "#D4D4D8"
                font.pixelSize: 12
                lineHeight: 1.45
                wrapMode: Text.Wrap
                maximumLineCount: 4
                elide: Text.ElideRight
            }

            RowLayout {
                Layout.fillWidth: true
                Layout.topMargin: 4
                spacing: 10

                Button {
                    scale: down ? 0.96 : 1.0
                    Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                    onClicked: {
                        if (centerOverlay.activeMediaUrl.length > 0) {
                            centerOverlay.retryPlaybackRequested()
                        } else {
                            centerOverlay.openLocalFileRequested()
                        }
                    }
                    contentItem: RowLayout {
                        spacing: 6
                        IrisIcon {
                            name: centerOverlay.activeMediaUrl.length > 0 ? "refresh" : "folder"
                            size: 13
                            color: "#09090B"
                        }
                        Text {
                            text: centerOverlay.activeMediaUrl.length > 0 ? "重试播放" : "打开本地文件"
                            color: "#09090B"
                            font.pixelSize: 12
                            font.weight: Font.DemiBold
                        }
                    }
                    background: Rectangle {
                        implicitWidth: parent.contentItem.implicitWidth + 24
                        implicitHeight: 34
                        radius: 9
                        color: parent.hovered ? "#FFFFFF" : "#F5F5F7"
                    }
                }

                Button {
                    visible: centerOverlay.hasLines
                    scale: down ? 0.96 : 1.0
                    Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                    onClicked: centerOverlay.switchLineRequested()
                    contentItem: RowLayout {
                        spacing: 6
                        IrisIcon { name: "layers"; size: 13; color: "#F5F5F7" }
                        Text { text: "切换线路"; color: "#F5F5F7"; font.pixelSize: 12; font.weight: Font.DemiBold }
                    }
                    background: Rectangle {
                        implicitWidth: parent.contentItem.implicitWidth + 22
                        implicitHeight: 34
                        radius: 9
                        color: parent.hovered ? "#470A84FF" : "#2E0A84FF"
                        border.width: 1
                        border.color: "#660A84FF"
                    }
                }

                Button {
                    scale: down ? 0.96 : 1.0
                    Behavior on scale { NumberAnimation { duration: Theme.durPressMs; easing.type: Easing.OutCubic } }
                    onClicked: centerOverlay.exitRequested()
                    contentItem: RowLayout {
                        spacing: 5
                        IrisIcon { name: "chevL"; size: 13; color: "#F5F5F7" }
                        Text { text: "返回"; color: "#F5F5F7"; font.pixelSize: 12; font.weight: Font.Medium }
                    }
                    background: Rectangle {
                        implicitWidth: 82
                        implicitHeight: 34
                        radius: 9
                        color: parent.hovered ? "#2BFFFFFF" : "#18FFFFFF"
                        border.width: 1
                        border.color: "#28FFFFFF"
                    }
                }

                Item { Layout.fillWidth: true }
            }
        }
    }
}
