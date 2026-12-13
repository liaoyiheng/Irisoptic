import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

TextField {
    id: field
    property string iconName: ""
    property bool compact: false
    property bool pill: false
    property bool clearable: false
    property bool forceDark: false

    readonly property bool dim: forceDark || Theme.dark
    readonly property real cornerRadius: pill ? Theme.radiusPill : 12

    implicitWidth: 220
    implicitHeight: compact ? 32 : 36
    leftPadding: iconName.length > 0 ? 34 : 12
    rightPadding: (clearable && text.length > 0 && !readOnly) ? 30 : 12
    topPadding: 0
    bottomPadding: 0
    verticalAlignment: TextInput.AlignVCenter
    font.pixelSize: compact ? Theme.small : 13
    color: dim ? Theme.white(0.96) : Theme.textPrimary
    placeholderTextColor: dim ? Theme.white(0.48) : Theme.textMuted
    selectionColor: Theme.accentTint
    selectedTextColor: color
    opacity: enabled ? 1.0 : 0.45

    background: Item {
        // Outer 3px soft focus halo
        Rectangle {
            anchors.fill: parent
            anchors.margins: -3
            radius: field.pill ? Theme.radiusPill : field.cornerRadius + 3
            color: "transparent"
            border.width: 3
            border.color: Theme.accentTint
            visible: field.activeFocus
        }

        // Main input surface
        Rectangle {
            anchors.fill: parent
            radius: field.cornerRadius
            color: field.activeFocus
                ? (field.dim ? Theme.white(0.10) : Theme.white(0.96))
                : (field.dim ? Theme.white(0.065) : Theme.ink(0.045))
            border.width: field.activeFocus ? 1.5 : 1
            border.color: field.activeFocus
                ? Theme.accentSolid
                : (field.dim ? Theme.white(0.11) : Theme.ink(0.11))
            Behavior on color { ColorAnimation { duration: Theme.durFast } }
            Behavior on border.color { ColorAnimation { duration: Theme.durFast } }
        }
    }

    IrisIcon {
        visible: field.iconName.length > 0
        name: field.iconName
        size: 15
        color: field.activeFocus ? Theme.accentFg : (field.dim ? Theme.white(0.48) : Theme.textMuted)
        x: 11
        anchors.verticalCenter: parent.verticalCenter
    }

    Rectangle {
        visible: field.clearable && field.text.length > 0 && !field.readOnly
        x: field.width - width - 6
        anchors.verticalCenter: parent.verticalCenter
        width: 20
        height: 20
        radius: 10
        color: clearMouse.containsMouse ? (field.dim ? Theme.white(0.14) : Theme.ink(0.10)) : "transparent"

        IrisIcon {
            anchors.centerIn: parent
            name: "close"
            size: 11
            color: field.dim ? Theme.white(0.72) : Theme.textSecondary
        }

        MouseArea {
            id: clearMouse
            anchors.fill: parent
            hoverEnabled: true
            cursorShape: Qt.PointingHandCursor
            onClicked: {
                field.clear()
                field.textEdited()
                field.forceActiveFocus()
            }
        }
    }
}
