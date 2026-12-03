pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

RowLayout {
    id: secHeader

    property string title: ""
    property string helperText: ""
    property string actionText: ""
    default property alias extraSlot: secExtraSlot.data
    signal actionClicked()

    Layout.fillWidth: true
    spacing: 12

    Text {
        Layout.fillWidth: true
        text: secHeader.title
        color: Theme.tx
        font.pixelSize: 18
        font.weight: Font.Bold
        font.letterSpacing: -0.36
        elide: Text.ElideRight
    }

    Text {
        visible: secHeader.helperText.length > 0
        Layout.alignment: Qt.AlignBaseline | Qt.AlignVCenter
        text: secHeader.helperText
        color: Theme.tx3
        font.pixelSize: Theme.fontCaption
    }

    RowLayout {
        id: secExtraSlot
        visible: children.length > 0
        spacing: 8
    }

    Item {
        id: secActionBtn
        visible: secHeader.actionText.length > 0
        Layout.preferredWidth: secActionLabel.implicitWidth + 8
        Layout.preferredHeight: 32

        PressScale {
            target: secActionBtn
            pressed: secActionMouse.pressed
            hoverScale: 1.03
            pressScale: 0.96
        }

        HoverHandler { id: secActionHover }

        MouseArea {
            id: secActionMouse
            anchors.fill: parent
            cursorShape: Qt.PointingHandCursor
            onClicked: secHeader.actionClicked()
        }

        Text {
            id: secActionLabel
            anchors.centerIn: parent
            text: secHeader.actionText
            color: Theme.accent
            font.pixelSize: Theme.fontCaption
            font.weight: Font.DemiBold
            font.underline: secActionHover.hovered
            opacity: secActionHover.hovered ? 0.85 : 1.0
            Behavior on opacity {
                NumberAnimation {
                    duration: Motion.reduced ? 0 : Theme.durPressMs
                    easing.type: Easing.BezierSpline
                    easing.bezierCurve: Theme.easeAppleCurve
                }
            }
        }
    }
}
