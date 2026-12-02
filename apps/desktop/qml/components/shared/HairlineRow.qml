// Prototype unboxed hairline list row with bottom 1px divider, hover fill,
// optional leading icon/slot, title/subtitle, and trailing value/chevron/slot.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root

    property string title: ""
    property string subtitle: ""
    property string iconName: ""
    property color iconColor: Theme.tx2
    property int iconSize: 16
    property string valueText: ""
    property color valueColor: Theme.tx2
    property bool showChevron: false
    property bool showDivider: true
    property bool clickable: true
    property bool highlighted: false
    property int horizontalPadding: 8
    property int verticalPadding: 12
    property int minHeight: 52

    default property alias trailing: trailingSlot.data
    property alias leading: leadingSlot.data

    signal clicked()

    implicitWidth: 320
    implicitHeight: Math.max(minHeight, contentRow.implicitHeight + verticalPadding * 2)

    Rectangle {
        anchors.fill: parent
        radius: Theme.radiusMd
        color: (root.clickable && rowHover.hovered) || root.highlighted ? Theme.fill : "transparent"
        border.width: root.activeFocus ? 1 : 0
        border.color: Theme.accentLine

        Behavior on color {
            ColorAnimation {
                duration: Motion.reduced ? 0 : Theme.durPressMs
                easing.type: Easing.BezierSpline
                easing.bezierCurve: Theme.easeAppleCurve
            }
        }
    }

    HoverHandler {
        id: rowHover
        enabled: root.clickable && root.enabled
    }

    MouseArea {
        id: rowMouse
        anchors.fill: parent
        enabled: root.clickable && root.enabled
        cursorShape: enabled ? Qt.PointingHandCursor : Qt.ArrowCursor
        onClicked: root.clicked()
    }

    RowLayout {
        id: contentRow
        anchors {
            left: parent.left
            right: parent.right
            verticalCenter: parent.verticalCenter
            leftMargin: root.horizontalPadding
            rightMargin: root.horizontalPadding
        }
        spacing: 12

        RowLayout {
            id: leadingSlot
            visible: children.length > 0
            spacing: 8
        }

        IrisIcon {
            visible: root.iconName.length > 0
            name: root.iconName
            size: root.iconSize
            color: root.iconColor
        }

        ColumnLayout {
            Layout.fillWidth: true
            spacing: 3

            Text {
                Layout.fillWidth: true
                text: root.title
                color: Theme.tx
                font.pixelSize: Theme.fontBody
                font.weight: Font.DemiBold
                elide: Text.ElideRight
            }

            Text {
                visible: root.subtitle.length > 0
                Layout.fillWidth: true
                text: root.subtitle
                color: Theme.tx3
                font.pixelSize: Theme.fontCaption
                font.weight: Font.Normal
                font.features: ({ "tnum": 1 })
                wrapMode: Text.WordWrap
                maximumLineCount: 2
                elide: Text.ElideRight
            }
        }

        RowLayout {
            id: trailingSlot
            visible: children.length > 0
            spacing: 8
        }

        Text {
            visible: root.valueText.length > 0
            text: root.valueText
            color: root.valueColor
            font.pixelSize: Theme.fontLabel
            font.weight: Font.Medium
            font.features: ({ "tnum": 1 })
            elide: Text.ElideRight
        }

        IrisIcon {
            visible: root.showChevron
            name: "chevR"
            size: 15
            color: rowHover.hovered ? Theme.tx2 : Theme.tx3
        }
    }

    Rectangle {
        visible: root.showDivider
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        height: 1
        color: Theme.line
    }
}
