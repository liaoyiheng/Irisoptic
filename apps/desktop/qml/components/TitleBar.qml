import QtQuick
import QtQuick.Layouts
import QtQuick.Window

Rectangle {
    id: titleBar

    property bool canGoBack: false
    property bool sidebarCollapsed: false
    property string currentSourceLabel: "未导入配置"
    property bool sourceHealthy: false
    property string titleText: "Irisoptic"

    signal backRequested()
    signal toggleSidebarRequested()
    signal commandPaletteRequested()
    signal sourceModalRequested()

    implicitHeight: 46
    height: 46
    color: Theme.bg

    function toggleMaximize() {
        var win = Window.window
        if (!win) return
        if (win.visibility === Window.Maximized) {
            win.showNormal()
        } else {
            win.showMaximized()
        }
    }

    // Background drag & double-click maximize region
    MouseArea {
        id: dragArea
        anchors.fill: parent
        acceptedButtons: Qt.LeftButton
        onPressed: function(mouse) {
            if (mouse.button === Qt.LeftButton && Window.window) {
                Window.window.startSystemMove()
            }
        }
        onDoubleClicked: titleBar.toggleMaximize()
    }

    // Bottom 1px hairline border
    Rectangle {
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        height: 1
        color: Theme.line
    }

    RowLayout {
        anchors.fill: parent
        anchors.leftMargin: 14
        anchors.rightMargin: 0
        spacing: 8

        // Brand mark (transparent, no opaque box) + wordmark
        RowLayout {
            Layout.rightMargin: 4
            spacing: 8

            Image {
                source: Theme.darkMode
                    ? "qrc:/icons/brand_mark_transparent_dark.png"
                    : "qrc:/icons/brand_mark_transparent_light.png"
                width: 22
                height: 22
                sourceSize: Qt.size(44, 44)
                fillMode: Image.PreserveAspectFit
                smooth: true
                mipmap: true
            }

            Text {
                text: titleBar.titleText
                color: Theme.tx
                font.pixelSize: 14
                font.weight: Font.DemiBold
            }
        }

        // Sidebar collapse toggle (Ctrl+B)
        Rectangle {
            width: 28
            height: 28
            radius: Theme.radiusSm
            color: collapseArea.containsMouse ? Theme.fill2 : "transparent"
            scale: collapseArea.pressed ? 0.94 : 1.0

            Behavior on scale { NumberAnimation { duration: Theme.durPressMs } }

            IrisIcon {
                anchors.centerIn: parent
                name: "list"
                size: 15
                color: collapseArea.containsMouse ? Theme.tx : Theme.tx2
            }

            MouseArea {
                id: collapseArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: titleBar.toggleSidebarRequested()
            }
        }

        // Back navigation button
        Rectangle {
            id: backBtn
            width: 28
            height: 28
            radius: Theme.radiusSm
            color: backArea.containsMouse && titleBar.canGoBack ? Theme.fill2 : "transparent"
            scale: backArea.pressed && titleBar.canGoBack ? 0.94 : 1.0
            opacity: titleBar.canGoBack ? 1.0 : 0.32

            Behavior on scale { NumberAnimation { duration: Theme.durPressMs } }

            IrisIcon {
                anchors.centerIn: parent
                name: "chevL"
                size: 15
                color: backArea.containsMouse && titleBar.canGoBack ? Theme.tx : Theme.tx2
            }

            MouseArea {
                id: backArea
                anchors.fill: parent
                hoverEnabled: true
                enabled: titleBar.canGoBack
                cursorShape: titleBar.canGoBack ? Qt.PointingHandCursor : Qt.ArrowCursor
                onClicked: titleBar.backRequested()
            }
        }

        Item { Layout.fillWidth: true }

        // Center command search pill (Cinema Atelier matte)
        Rectangle {
            id: cmdBar
            Layout.preferredWidth: Math.min(360, Math.max(200, titleBar.width - 580))
            Layout.preferredHeight: 30
            radius: Theme.radiusMd
            color: cmdArea.containsMouse ? Theme.bgElev2 : Theme.bgElev
            border.width: 1
            border.color: cmdArea.containsMouse ? Theme.line2 : Theme.line
            scale: cmdArea.pressed ? 0.985 : 1.0

            Behavior on scale { NumberAnimation { duration: Theme.durPressMs } }

            RowLayout {
                anchors.fill: parent
                anchors.leftMargin: 10
                anchors.rightMargin: 8
                spacing: 8

                IrisIcon {
                    name: "search"
                    size: 14
                    color: cmdArea.containsMouse ? Theme.tx : Theme.tx2
                }

                Text {
                    Layout.fillWidth: true
                    text: "搜索影片、切站或执行命令"
                    color: cmdArea.containsMouse ? Theme.tx : Theme.tx2
                    font.pixelSize: 12
                    elide: Text.ElideRight
                }

                Rectangle {
                    implicitWidth: kbdLabel.implicitWidth + 10
                    implicitHeight: 18
                    radius: 5
                    color: Theme.bg
                    border.width: 1
                    border.color: Theme.line

                    Text {
                        id: kbdLabel
                        anchors.centerIn: parent
                        text: "Ctrl K"
                        color: Theme.tx3
                        font.pixelSize: 10
                        font.family: "Consolas"
                    }
                }
            }

            MouseArea {
                id: cmdArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: titleBar.commandPaletteRequested()
            }
        }

        Item { Layout.fillWidth: true }

        // Active source / repo pill button
        Rectangle {
            id: srcPill
            Layout.preferredHeight: 30
            implicitWidth: Math.min(250, srcRow.implicitWidth + 20)
            radius: Theme.radiusMd
            color: srcArea.containsMouse ? Theme.bgElev2 : Theme.bgElev
            border.width: 1
            border.color: srcArea.containsMouse ? Theme.line2 : Theme.line
            scale: srcArea.pressed ? 0.97 : 1.0

            Behavior on scale { NumberAnimation { duration: Theme.durPressMs } }

            RowLayout {
                id: srcRow
                anchors.fill: parent
                anchors.leftMargin: 10
                anchors.rightMargin: 10
                spacing: 8

                Rectangle {
                    width: 7
                    height: 7
                    radius: 4
                    color: titleBar.sourceHealthy ? Theme.ok : Theme.warn
                }

                Text {
                    Layout.fillWidth: true
                    text: titleBar.currentSourceLabel
                    color: Theme.tx
                    font.pixelSize: 12
                    elide: Text.ElideRight
                }
            }

            MouseArea {
                id: srcArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: titleBar.sourceModalRequested()
            }
        }

        // Dark / light theme toggle button
        Rectangle {
            id: themeBtn
            width: 30
            height: 30
            radius: Theme.radiusMd
            color: themeArea.containsMouse ? Theme.bgElev2 : "transparent"
            scale: themeArea.pressed ? 0.94 : 1.0

            Behavior on scale { NumberAnimation { duration: Theme.durPressMs } }

            IrisIcon {
                anchors.centerIn: parent
                name: Theme.darkMode ? "sun" : "moon"
                size: 15
                color: themeArea.containsMouse ? Theme.tx : Theme.tx2
            }

            MouseArea {
                id: themeArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: Theme.darkMode = !Theme.darkMode
            }
        }

        // Custom frameless window controls (3 x 44x46)
        Row {
            Layout.leftMargin: 4
            Layout.fillHeight: true
            spacing: 0

            Rectangle {
                width: 44
                height: titleBar.height
                color: minArea.containsMouse ? Theme.fill2 : "transparent"

                IrisIcon {
                    anchors.centerIn: parent
                    name: "win_min"
                    size: 12
                    color: minArea.containsMouse ? Theme.tx : Theme.tx2
                }

                MouseArea {
                    id: minArea
                    anchors.fill: parent
                    hoverEnabled: true
                    onClicked: {
                        if (Window.window) Window.window.showMinimized()
                    }
                }
            }

            Rectangle {
                width: 44
                height: titleBar.height
                color: maxArea.containsMouse ? Theme.fill2 : "transparent"

                IrisIcon {
                    anchors.centerIn: parent
                    name: "win_max"
                    size: 12
                    color: maxArea.containsMouse ? Theme.tx : Theme.tx2
                }

                MouseArea {
                    id: maxArea
                    anchors.fill: parent
                    hoverEnabled: true
                    onClicked: titleBar.toggleMaximize()
                }
            }

            Rectangle {
                width: 44
                height: titleBar.height
                color: closeArea.containsMouse ? "#C83B3B" : "transparent"

                IrisIcon {
                    anchors.centerIn: parent
                    name: "win_close"
                    size: 13
                    color: closeArea.containsMouse ? "#FFFFFF" : Theme.tx2
                }

                MouseArea {
                    id: closeArea
                    anchors.fill: parent
                    hoverEnabled: true
                    onClicked: {
                        if (Window.window) Window.window.close()
                    }
                }
            }
        }
    }
}
