// API: set targetItem to a sibling or descendant of this pill's parent.
// Set inset, radius, color or border to customize the selection background.
// Stack behind the navigation items. Null targetItem hides the pill.
import QtQuick
import Irisoptic.Desktop

Rectangle {
    id: root
    property Item targetItem: null
    property real inset: 0
    property int stiffness: Theme.springPillStiffness
    property int damping: Theme.springPillDamping
    readonly property point targetOrigin: {
        if (!targetItem || !parent)
            return Qt.point(0, 0)
        for (let item = targetItem; item && item !== parent; item = item.parent) {
            const geometry = [item.x, item.y, item.width, item.height, item.scale, item.rotation]
        }
        return targetItem.mapToItem(parent, 0, 0)
    }
    readonly property bool animate: targetItem !== null && !Motion.reduced
    readonly property real springValue: Math.max(3.5, Math.min(6.0, stiffness / 85.0))
    readonly property real dampingValue: Math.max(0.18, Math.min(0.45, damping / 110.0))

    visible: targetItem !== null
    x: targetOrigin.x + inset
    y: targetOrigin.y + inset
    width: targetItem ? Math.max(0, targetItem.width - 2 * inset) : 0
    height: targetItem ? Math.max(0, targetItem.height - 2 * inset) : 0
    radius: height / 2
    color: Theme.fill2

    Behavior on x {
        enabled: root.animate
        SpringAnimation { spring: root.springValue; damping: root.dampingValue; epsilon: 0.5 }
    }
    Behavior on y {
        enabled: root.animate
        SpringAnimation { spring: root.springValue; damping: root.dampingValue; epsilon: 0.5 }
    }
    Behavior on width {
        enabled: root.animate
        SpringAnimation { spring: root.springValue; damping: root.dampingValue; epsilon: 0.5 }
    }
    Behavior on height {
        enabled: root.animate
        SpringAnimation { spring: root.springValue; damping: root.dampingValue; epsilon: 0.5 }
    }
}
