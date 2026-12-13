pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Item {
    id: layer
    property int nextId: 1
    property var actionsById: ({})

    function show(msg, type, label, action) {
        if (!msg) return
        while (toastModel.count >= 3) {
            const oldest = toastModel.get(0)
            delete actionsById[oldest.toastId]
            toastModel.remove(0)
        }
        const id = nextId++
        const hasAction = typeof action === "function"
        if (hasAction) actionsById[id] = action
        toastModel.append({
            toastId: id,
            message: String(msg),
            tone: String(type || "info"),
            actionLabel: hasAction ? String(label || qsTr("撤销")) : ""
        })
    }
    function dismiss() {
        actionsById = ({})
        toastModel.clear()
    }
    function removeById(id) {
        delete actionsById[id]
        for (let i = 0; i < toastModel.count; ++i) {
            if (toastModel.get(i).toastId === id) {
                toastModel.remove(i)
                break
            }
        }
    }
    function triggerAction(id) {
        const fn = actionsById[id]
        removeById(id)
        if (typeof fn === "function") fn()
    }

    ListModel { id: toastModel }

    Column {
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 24
        spacing: 8
        Repeater {
            model: toastModel
            delegate: Item {
                id: capsule
                required property int toastId
                required property string message
                required property string tone
                required property string actionLabel
                readonly property color toneColor: ({
                    success: Theme.successFg,
                    warning: Theme.warningFg,
                    error: Theme.errorFg,
                    info: Theme.accentSolid
                })[tone] || Theme.accentSolid
                property real slideOffset: Theme.reducedMotion ? 0 : 12

                anchors.horizontalCenter: parent ? parent.horizontalCenter : undefined
                width: Math.min(layer.width - 32, row.implicitWidth + 32)
                height: Math.max(38, row.implicitHeight + 12)
                opacity: Theme.reducedMotion ? 1 : 0
                transform: Translate { y: capsule.slideOffset }

                Component.onCompleted: {
                    if (!Theme.reducedMotion) enterAnim.start()
                }
                ParallelAnimation {
                    id: enterAnim
                    NumberAnimation { target: capsule; property: "opacity"; from: 0; to: 1; duration: 220; easing.type: Easing.OutQuad }
                    NumberAnimation {
                        target: capsule
                        property: "slideOffset"
                        from: 12
                        to: 0
                        duration: 220
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeSpring
                    }
                }
                Timer { interval: 3600; running: true; onTriggered: layer.removeById(capsule.toastId) }

                LiquidGlassPanel { anchors.fill: parent; tier: "orb"; baseColor: Theme.elevated }
                RowLayout {
                    id: row
                    anchors.fill: parent
                    anchors.leftMargin: 16
                    anchors.rightMargin: 14
                    spacing: 9
                    IrisIcon {
                        visible: capsule.tone === "success" || capsule.tone === "warning" || capsule.tone === "error"
                        name: capsule.tone === "success" ? "check" : "alert"
                        size: 15
                        color: capsule.toneColor
                    }
                    Rectangle {
                        visible: capsule.tone !== "success" && capsule.tone !== "warning" && capsule.tone !== "error"
                        Layout.preferredWidth: 3.5
                        Layout.preferredHeight: 14
                        radius: 2
                        color: capsule.toneColor
                    }
                    Label {
                        Layout.fillWidth: true
                        text: capsule.message
                        color: Theme.textPrimary
                        font.pixelSize: 13
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                        Accessible.role: Accessible.AlertMessage
                    }
                    LiquidGlassButton {
                        visible: capsule.actionLabel.length > 0
                        variant: "accent"
                        compact: true
                        text: capsule.actionLabel
                        onClicked: layer.triggerAction(capsule.toastId)
                    }
                }
            }
        }
    }
}
