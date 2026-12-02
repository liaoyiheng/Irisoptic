import QtQuick
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: root
    property bool leftEdge: false
    property bool shown: false
    property int value: 0
    property Item backdropSource: null
    implicitWidth: 46
    implicitHeight: 176
    opacity: shown ? 1 : 0
    visible: opacity > 0
    transform: Translate {
        x: root.shown ? 0 : root.leftEdge ? -12 : 12
        Behavior on x {
            NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve }
        }
    }
    Behavior on opacity {
        NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve }
    }
    GlassSurface {
        anchors.fill: parent
        variant: "cinema"
        radius: width / 2
        backdropSource: root.backdropSource
    }
    ColumnLayout {
        anchors.centerIn: parent
        spacing: 10
        IrisIcon { name: root.leftEdge ? "sun" : "vol"; size: 16; color: "white"; Layout.alignment: Qt.AlignHCenter }
        Rectangle {
            Layout.alignment: Qt.AlignHCenter
            implicitWidth: 6; implicitHeight: 112; radius: 3
            color: "#33FFFFFF"
            Rectangle {
                anchors.bottom: parent.bottom
                width: parent.width
                height: parent.height * root.value / 100
                radius: 3
                color: "white"
                Behavior on height {
                    NumberAnimation { duration: Motion.reduced ? 0 : Theme.durFastMs / 2; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve }
                }
            }
        }
        Text { Layout.alignment: Qt.AlignHCenter; text: root.value; color: "#CCFFFFFF"; font.pixelSize: 12 }
    }
}
