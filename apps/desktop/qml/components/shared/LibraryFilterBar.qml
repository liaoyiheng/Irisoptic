// 1:1 LibraryFilterBar.tsx: left SlidingPill category capsule + right glass filter
// dropdowns (160ms scale/fade GlassSurface strong popover, active blue dot, circular
// reset button, tabular total count) + bottom hairline.
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import Irisoptic.Desktop

Item {
    id: root

    property var categories: []
    property string selectedCategory: ""
    property var filterGroups: []
    property var selectedFilters: ({})
    property int totalCount: 0
    property string countText: ""
    property bool showBottomLine: true
    property Item backdropSource: null

    signal categorySelected(string categoryId)
    signal filterSelected(string groupKey, string value)
    signal resetFiltersRequested()

    readonly property real naturalRightWidth: {
        let total = 0
        let count = 0
        const kids = rightArea.children
        for (let i = 0; i < kids.length; ++i) {
            const c = kids[i]
            if (c && c.visible && c.implicitWidth > 0) {
                total += c.implicitWidth
                count++
            }
        }
        return total + Math.max(0, count - 1) * rightArea.spacing
    }
    readonly property bool wrapped: categoryPill.visible && (categoryPill.width + naturalRightWidth + 16 > root.width)
    readonly property bool hasActiveFilter: {
        const groups = filterGroups || []
        const sel = selectedFilters || ({})
        for (let i = 0; i < groups.length; ++i) {
            const g = groups[i]
            const key = String(g.key || "")
            const defVal = String(g.defaultValue !== undefined ? g.defaultValue : "")
            const curVal = String(sel[key] !== undefined ? sel[key] : defVal)
            if (curVal !== defVal) return true
        }
        return false
    }

    implicitWidth: 720
    implicitHeight: (wrapped ? categoryPill.height + 10 + rightArea.implicitHeight : Math.max(categoryPill.visible ? categoryPill.height : 0, rightArea.implicitHeight)) + (showBottomLine ? 14 : 0)

    function categoryIdOf(item: var): string {
        if (typeof item === "string") return item
        return String((item && (item.id !== undefined ? item.id : item.name)) || "")
    }

    function categoryLabelOf(item: var): string {
        if (typeof item === "string") return item
        return String((item && (item.name || item.label || item.id)) || "")
    }

    // Left: Connected Category Segmented Control with SlidingPill (34px capsule height)
    GlassSurface {
        id: categoryPill
        visible: root.categories && root.categories.length > 0
        x: 0
        y: 0
        variant: "surface"
        implicitWidth: catRow.implicitWidth
        implicitHeight: 34
        width: implicitWidth
        height: implicitHeight
        radius: height / 2
        backdropSource: root.backdropSource

        SlidingPill {
            id: catSelectionPill
            color: Theme.priBg
            targetItem: {
                const readyCount = catRepeater.count
                if (readyCount === 0) return null
                const list = root.categories || []
                for (let i = 0; i < list.length && i < readyCount; ++i) {
                    if (root.categoryIdOf(list[i]) === root.selectedCategory)
                        return catRepeater.itemAt(i)
                }
                return null
            }
        }

        Row {
            id: catRow
            anchors.centerIn: parent
            spacing: 2

            Repeater {
                id: catRepeater
                model: root.categories || []
                delegate: Button {
                    id: catBtn
                    required property var modelData
                    readonly property string catId: root.categoryIdOf(modelData)
                    readonly property bool selected: catId === root.selectedCategory

                    hoverEnabled: true
                    padding: 0
                    horizontalPadding: 16
                    implicitWidth: catLabel.implicitWidth + 32
                    implicitHeight: 34
                    width: implicitWidth
                    height: implicitHeight
                    text: root.categoryLabelOf(modelData)
                    onClicked: root.categorySelected(catId)

                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                    PressScale { pressed: catBtn.down; hoverScale: 1.02; pressScale: 0.96 }

                    contentItem: Text {
                        id: catLabel
                        text: catBtn.text
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                        font.pixelSize: Theme.fontLabel
                        font.weight: Font.Medium
                        color: catBtn.selected ? Theme.priTx : (catBtn.hovered ? Theme.tx : Theme.tx2)
                        Behavior on color {
                            ColorAnimation {
                                duration: Motion.reduced ? 0 : Theme.durFastMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                    }

                    background: Rectangle {
                        radius: height / 2
                        color: !catBtn.selected && catBtn.hovered ? Theme.fill : "transparent"
                        border.width: catBtn.activeFocus ? 1 : 0
                        border.color: Theme.accentLine
                        Behavior on color {
                            ColorAnimation {
                                duration: Motion.reduced ? 0 : Theme.durPressMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                    }
                }
            }
        }
    }

    // Right: Compact Flow Filter Controls (6px gap) + Reset + Tabular Result Count
    Flow {
        id: rightArea
        readonly property real maxRowWidth: root.wrapped ? root.width : Math.max(0, root.width - (categoryPill.visible ? categoryPill.width + 16 : 0))
        width: Math.min(maxRowWidth, root.naturalRightWidth)
        x: root.wrapped ? 0 : Math.max(0, root.width - width)
        y: (root.wrapped && categoryPill.visible) ? (categoryPill.height + 10) : 0
        spacing: 6

        Repeater {
            model: root.filterGroups || []
            delegate: Button {
                id: filterBtn
                required property var modelData
                required property int index

                readonly property string groupKey: String(modelData.key || "")
                readonly property string groupName: String(modelData.name || groupKey)
                readonly property string defaultVal: String(modelData.defaultValue !== undefined ? modelData.defaultValue : "")
                readonly property var selMap: root.selectedFilters || ({})
                readonly property string currentVal: String(selMap[groupKey] !== undefined ? selMap[groupKey] : defaultVal)
                readonly property bool isFiltered: currentVal !== defaultVal
                readonly property var opts: modelData.options || []
                readonly property string currentLabel: {
                    for (let i = 0; i < opts.length; ++i) {
                        const o = opts[i]
                        const v = typeof o === "string" ? o : String(o.value !== undefined ? o.value : "")
                        if (v === currentVal)
                            return typeof o === "string" ? o : String(o.label || v)
                    }
                    return currentVal
                }
                readonly property bool alignRight: index >= ((root.filterGroups ? root.filterGroups.length : 1) - 2)

                hoverEnabled: true
                padding: 0
                horizontalPadding: 10
                implicitWidth: filterBtnRow.implicitWidth + 20
                implicitHeight: 30
                width: implicitWidth
                height: implicitHeight
                onClicked: filterPopover.shown ? filterMenu.close() : filterMenu.open()

                HoverHandler { cursorShape: Qt.PointingHandCursor }
                PressScale { pressed: filterBtn.down; hoverScale: 1.02; pressScale: 0.96 }

                contentItem: Row {
                    id: filterBtnRow
                    spacing: 5

                    Rectangle {
                        visible: filterBtn.isFiltered
                        anchors.verticalCenter: parent.verticalCenter
                        width: 5
                        height: 5
                        radius: 2.5
                        color: Theme.accent
                    }

                    Text {
                        anchors.verticalCenter: parent.verticalCenter
                        text: filterBtn.isFiltered
                            ? (filterBtn.groupKey === "sort" ? filterBtn.currentLabel : (filterBtn.groupName + " · " + filterBtn.currentLabel))
                            : filterBtn.groupName
                        color: (filterBtn.isFiltered || filterPopover.shown) ? Theme.accent : (filterBtn.hovered ? Theme.tx : Theme.tx2)
                        font.pixelSize: Theme.fontCaption
                        font.weight: Font.Medium
                        font.features: ({ "tnum": 1 })
                        Behavior on color {
                            ColorAnimation {
                                duration: Motion.reduced ? 0 : Theme.durPressMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                    }

                    IrisIcon {
                        anchors.verticalCenter: parent.verticalCenter
                        name: "chevD"
                        size: 13
                        color: (filterBtn.isFiltered || filterPopover.shown) ? Theme.accent : (filterBtn.hovered ? Theme.tx : Theme.tx2)
                        opacity: 0.72
                        rotation: filterPopover.shown ? 180 : 0
                        Behavior on color {
                            ColorAnimation {
                                duration: Motion.reduced ? 0 : Theme.durPressMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                        Behavior on rotation {
                            NumberAnimation {
                                duration: Motion.reduced ? 0 : Theme.durFastMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                    }
                }

                background: Rectangle {
                    radius: Theme.radiusSm
                    color: (filterBtn.isFiltered || filterPopover.shown) ? Theme.accentSoft : (filterBtn.hovered ? Theme.fill2 : Theme.fill)
                    border.width: (filterBtn.activeFocus || filterBtn.isFiltered || filterPopover.shown) ? 1 : 0
                    border.color: (filterBtn.activeFocus || filterBtn.isFiltered || filterPopover.shown) ? Theme.accentLine : "transparent"
                    Behavior on color {
                        ColorAnimation {
                            duration: Motion.reduced ? 0 : Theme.durPressMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }
                    Behavior on border.color {
                        ColorAnimation {
                            duration: Motion.reduced ? 0 : Theme.durPressMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }
                }

                Popup {
                    id: filterMenu
                    x: filterBtn.alignRight ? filterBtn.width - width : 0
                    y: filterBtn.height + 8
                    margins: 12
                    width: Math.max(156, filterBtn.width)
                    height: Math.min(filterBtn.opts.length * 34 + 12, 284)
                    padding: 0
                    focus: true
                    closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutsideParent
                    background: Item {}
                    onAboutToShow: filterPopover.shown = true
                    onAboutToHide: filterPopover.shown = false
                    exit: Transition { PauseAnimation { duration: Motion.reduced ? 0 : Theme.durFilterPopoverMs } }

                    contentItem: PopoverTransition {
                        id: filterPopover
                        durationMs: Theme.durFilterPopoverMs
                        enterScale: 0.96
                        exitScale: 0.97

                        GlassSurface {
                            anchors.fill: parent
                            variant: "strong"
                            radius: 14
                            backdropSource: root.backdropSource
                        }

                        ListView {
                            id: optList
                            anchors.fill: parent
                            anchors.margins: 6
                            clip: true
                            model: filterBtn.opts
                            ScrollBar.vertical: ScrollBar { policy: ScrollBar.AsNeeded; width: 4 }
                            delegate: Button {
                                id: optItem
                                required property var modelData
                                readonly property string val: typeof modelData === "string" ? modelData : String(modelData.value !== undefined ? modelData.value : "")
                                readonly property string lbl: typeof modelData === "string" ? modelData : String(modelData.label || val)
                                readonly property bool isRestricted: typeof modelData !== "string" && Boolean(modelData && modelData.restricted)
                                readonly property bool selected: val === filterBtn.currentVal

                                width: optList.width
                                height: 34
                                horizontalPadding: 10
                                hoverEnabled: true
                                onClicked: {
                                    filterMenu.close()
                                    root.filterSelected(filterBtn.groupKey, val)
                                }

                                HoverHandler { cursorShape: Qt.PointingHandCursor }
                                PressScale { pressed: optItem.down; hoverScale: 1.01; pressScale: 0.98 }

                                contentItem: Item {
                                    Text {
                                        anchors {
                                            left: parent.left
                                            right: restrictedIcon.visible ? restrictedIcon.left : (checkIcon.visible ? checkIcon.left : parent.right)
                                            rightMargin: 8
                                            verticalCenter: parent.verticalCenter
                                        }
                                        text: optItem.lbl
                                        color: optItem.selected ? Theme.accent : Theme.tx
                                        font.pixelSize: Theme.fontLabel
                                        font.weight: optItem.selected ? Font.DemiBold : Font.Medium
                                        font.features: ({ "tnum": 1 })
                                        elide: Text.ElideRight
                                        Behavior on color {
                                            ColorAnimation {
                                                duration: Motion.reduced ? 0 : Theme.durPressMs
                                                easing.type: Easing.BezierSpline
                                                easing.bezierCurve: Theme.easeAppleCurve
                                            }
                                        }
                                    }
                                    IrisIcon {
                                        id: restrictedIcon
                                        visible: optItem.isRestricted
                                        anchors {
                                            right: checkIcon.visible ? checkIcon.left : parent.right
                                            rightMargin: checkIcon.visible ? 6 : 0
                                            verticalCenter: parent.verticalCenter
                                        }
                                        name: "info"
                                        size: 13
                                        color: Theme.warn
                                    }
                                    IrisIcon {
                                        id: checkIcon
                                        visible: optItem.selected
                                        anchors { right: parent.right; verticalCenter: parent.verticalCenter }
                                        name: "check"
                                        size: 14
                                        color: Theme.accent
                                    }
                                }

                                background: Rectangle {
                                    radius: 9
                                    color: optItem.selected ? Theme.accentSoft : (optItem.hovered ? Theme.fill : "transparent")
                                    Behavior on color {
                                        ColorAnimation {
                                            duration: Motion.reduced ? 0 : Theme.durPressMs
                                            easing.type: Easing.BezierSpline
                                            easing.bezierCurve: Theme.easeAppleCurve
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact 30px reset button
        Button {
            id: resetBtn
            visible: root.hasActiveFilter
            implicitWidth: 30
            implicitHeight: 30
            width: 30
            height: 30
            padding: 0
            hoverEnabled: true
            Accessible.name: "重置筛选条件"
            onClicked: root.resetFiltersRequested()

            HoverHandler { cursorShape: Qt.PointingHandCursor }
            PressScale { pressed: resetBtn.down; hoverScale: 1.05; pressScale: 0.94 }

            contentItem: Item {
                IrisIcon {
                    anchors.centerIn: parent
                    name: "refresh"
                    size: 13
                    color: resetBtn.hovered ? Theme.tx : Theme.tx2
                    Behavior on color {
                        ColorAnimation {
                            duration: Motion.reduced ? 0 : Theme.durPressMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }
                }
            }

            background: Rectangle {
                radius: Theme.radiusSm
                color: resetBtn.hovered ? Theme.fill2 : Theme.fill
                border.width: resetBtn.activeFocus ? 1 : 0
                border.color: resetBtn.activeFocus ? Theme.accentLine : "transparent"
                Behavior on color {
                    ColorAnimation {
                        duration: Motion.reduced ? 0 : Theme.durPressMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }
            }
        }

        Text {
            height: 30
            verticalAlignment: Text.AlignVCenter
            leftPadding: 4
            text: root.countText.length > 0 ? root.countText : ("共 " + root.totalCount + " 部")
            color: Theme.tx3
            font.pixelSize: Theme.fontCaption
            font.features: ({ "tnum": 1 })
        }
    }

    Rectangle {
        visible: root.showBottomLine
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
        height: 1
        color: Theme.line
    }
}
