pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts

GridLayout {
    id: skeletons
    required property int count
    property real blockHeight: 24
    property real blockWidth: -1
    property real aspectRatio: 0
    property real blockRadius: 12

    Layout.fillWidth: true
    Layout.minimumWidth: 0
    Layout.alignment: Qt.AlignTop
    clip: true
    columns: 1
    rowSpacing: 8
    columnSpacing: 12

    Repeater {
        model: skeletons.visible ? skeletons.count : 0
        delegate: SkeletonBlock {
            Layout.fillWidth: skeletons.blockWidth < 0
            Layout.preferredWidth: skeletons.blockWidth
            Layout.preferredHeight: skeletons.aspectRatio > 0
                ? Math.max(0, (skeletons.width - (skeletons.columns - 1) * skeletons.columnSpacing)
                    / skeletons.columns / skeletons.aspectRatio)
                : skeletons.blockHeight
            radius: skeletons.blockRadius
        }
    }
}
