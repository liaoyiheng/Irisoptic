pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Core 1.0
import Irisoptic.Desktop

Popup {
    id: dialog

    property Item backdropSource: null
    property string targetPanId: ""
    property string targetPanName: ""
    property string sessionId: ""
    property int qrSize: 0
    property string qrBits: ""
    property string qrTip: ""
    property int remainingSec: 0
    property string qrState: "loading"
    property string statusMessage: ""
    property string nickname: ""
    property bool pollInFlight: false
    property bool sessionFinished: false

    readonly property bool isErrorOrExpired: qrState === "expired" || qrState === "failed" || qrState === "cancelled"
    readonly property color statusTone: qrState === "confirmed" ? Theme.ok
        : qrState === "scanned" ? Theme.accent
        : qrState === "expired" ? Theme.warn
        : (qrState === "failed" || qrState === "cancelled") ? Theme.err : Theme.tx2

    signal loginSucceeded(string panId, string nickname)

    anchors.centerIn: Overlay.overlay
    width: Math.min(400, Overlay.overlay ? Overlay.overlay.width - 32 : 400)
    height: sheetContent.implicitHeight + 48
    padding: 0
    modal: true
    focus: true
    closePolicy: Popup.CloseOnEscape | Popup.CloseOnPressOutside
    background: Item {}

    function cancelActiveSession() {
        pollTimer.stop(); countdownTimer.stop(); autoCloseTimer.stop()
        if (sessionId.length > 0 && !sessionFinished) CoreBridge.cancelPanQrLogin(sessionId)
        sessionId = ""; pollInFlight = false
    }

    function finishSession(nextState, msg) {
        qrState = nextState
        sessionFinished = true
        pollTimer.stop(); countdownTimer.stop()
        statusMessage = msg
    }

    function startSession() {
        if (targetPanId.length === 0) return
        cancelActiveSession()
        qrSize = 0; qrBits = ""; qrTip = ""; remainingSec = 0
        qrState = "loading"; statusMessage = "正在生成登录二维码…"
        nickname = ""; sessionFinished = false
        qrCanvas.requestPaint()
        CoreBridge.startPanQrLoginAsync(targetPanId)
    }

    function openForPan(panId, panName) {
        targetPanId = String(panId || "")
        targetPanName = String(panName || targetPanId)
        startSession()
        if (!opened) open()
    }

    onAboutToShow: sheet.shown = true
    onAboutToHide: sheet.shown = false
    onClosed: cancelActiveSession()
    onQrBitsChanged: qrCanvas.requestPaint()
    exit: Transition { PauseAnimation { duration: Motion.reduced ? 0 : Theme.durSheetMs } }

    Overlay.modal: Rectangle {
        color: Qt.rgba(0, 0, 0, 0.55)
        Behavior on opacity {
            NumberAnimation { duration: Motion.reduced ? 0 : Theme.durOverlayMs; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeAppleCurve }
        }
    }

    Timer {
        id: countdownTimer; interval: 1000; repeat: true
        onTriggered: {
            if (dialog.remainingSec > 1) { dialog.remainingSec -= 1; return }
            dialog.remainingSec = 0
            countdownTimer.stop()
            if (dialog.qrState === "waiting" || dialog.qrState === "scanned") {
                dialog.finishSession("expired", "二维码已过期，请点击刷新二维码")
            }
        }
    }

    Timer {
        id: pollTimer; interval: 2000; repeat: true
        onTriggered: {
            if (!dialog.opened || dialog.sessionId.length === 0 || dialog.sessionFinished || dialog.pollInFlight) return
            dialog.pollInFlight = true
            CoreBridge.pollPanQrLoginAsync(dialog.sessionId)
        }
    }

    Timer { id: autoCloseTimer; interval: 700; repeat: false; onTriggered: dialog.close() }

    Connections {
        target: CoreBridge
        function onPanQrLoginStarted(ok, panId, session, error) {
            if ((!dialog.opened && !sheet.shown) || panId !== dialog.targetPanId || dialog.qrState !== "loading") return
            if (!ok || !session) { dialog.finishSession("failed", (error && error.length > 0) ? error : "获取二维码失败，请重试"); return }
            dialog.sessionId = String(session.session_id || "")
            dialog.qrSize = Number(session.qr_size || 0)
            dialog.qrBits = String(session.qr_bits || "")
            dialog.qrTip = String(session.tip || "")
            dialog.remainingSec = Math.max(0, Number(session.expires_in_sec || 0))
            if (dialog.sessionId.length === 0 || dialog.qrSize <= 0 || dialog.qrBits.length < dialog.qrSize * dialog.qrSize) {
                dialog.finishSession("failed", "二维码数据无效，请刷新重试"); return
            }
            dialog.qrState = "waiting"; dialog.statusMessage = "等待扫码…"
            qrCanvas.requestPaint()
            if (dialog.remainingSec > 0) countdownTimer.start()
            pollTimer.start()
        }
        function onPanQrLoginPolled(ok, sessionId, result, error) {
            if (sessionId !== dialog.sessionId || dialog.sessionId.length === 0) return
            dialog.pollInFlight = false
            if (!ok) { dialog.finishSession("failed", (error && error.length > 0) ? error : "轮询状态失败，请刷新二维码"); return }
            var st = String((result && result.state) || "waiting")
            var msg = (result && result.message) ? String(result.message) : ""
            var nick = (result && result.nickname) ? String(result.nickname) : ""
            if (st === "waiting") {
                if (dialog.qrState === "scanned" && msg.length === 0) return
                dialog.qrState = "waiting"; dialog.statusMessage = msg.length > 0 ? msg : "等待扫码…"
            } else if (st === "scanned") {
                dialog.qrState = "scanned"
                if (nick.length > 0) dialog.nickname = nick
                dialog.statusMessage = msg.length > 0 ? msg : "已扫码，请在手机上确认登录"
            } else if (st === "confirmed") {
                dialog.nickname = nick
                dialog.finishSession("confirmed", nick.length > 0 ? ("登录成功：" + nick) : (msg.length > 0 ? msg : "登录成功，正在保存凭证…"))
                dialog.loginSucceeded(dialog.targetPanId, dialog.nickname)
                autoCloseTimer.start()
            } else if (st === "expired") {
                dialog.remainingSec = 0
                dialog.finishSession("expired", msg.length > 0 ? msg : "二维码已过期，请点击刷新")
            } else if (st === "cancelled") {
                dialog.finishSession("cancelled", msg.length > 0 ? msg : "扫码登录已取消")
            } else {
                dialog.finishSession("failed", msg.length > 0 ? msg : "登录失败，请刷新二维码重试")
            }
        }
    }

    contentItem: SheetTransition {
        id: sheet
        GlassSurface { anchors.fill: parent; variant: "sheet"; radius: Theme.radiusCard; backdropSource: dialog.backdropSource }

        ColumnLayout {
            id: sheetContent
            anchors { left: parent.left; right: parent.right; top: parent.top; margins: 24 }
            spacing: 14

            RowLayout {
                Layout.fillWidth: true; spacing: 10
                IrisIcon { name: "qr"; size: 18; color: Theme.accent }
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 2
                    Text {
                        Layout.fillWidth: true; color: Theme.tx; font.pixelSize: 16; font.bold: true; font.letterSpacing: -0.25; elide: Text.ElideRight
                        text: dialog.targetPanName.length > 0 ? (dialog.targetPanName + " · 扫码登录") : "网盘扫码登录"
                    }
                    Text {
                        Layout.fillWidth: true; color: Theme.tx3; font.pixelSize: Theme.fontLabel; wrapMode: Text.WordWrap
                        text: dialog.qrTip.length > 0 ? dialog.qrTip : "使用手机端扫描下方二维码并确认授权"
                    }
                }
                CinemaPillButton { variant: "circle"; buttonHeight: 32; iconName: "x"; iconSize: 14; backdropSource: dialog.backdropSource; onClicked: dialog.close() }
            }

            Rectangle {
                id: qrCard
                Layout.alignment: Qt.AlignHCenter
                Layout.preferredWidth: 248
                Layout.preferredHeight: 248
                radius: Theme.radiusLg
                color: Theme.darkMode ? Theme.surfaceWell : "#FFFFFF"
                border.width: 1
                border.color: Theme.line2

                Rectangle {
                    id: qrWhitePlate
                    anchors.fill: parent
                    anchors.margins: Theme.darkMode ? 12 : 0
                    radius: Theme.darkMode ? Theme.radiusMd : qrCard.radius
                    color: "#FFFFFF"
                    border.width: Theme.darkMode ? 1 : 0
                    border.color: "#1FFFFFFF"

                    Canvas {
                        id: qrCanvas
                        anchors { fill: parent; margins: Theme.darkMode ? 12 : 16 }
                        visible: dialog.qrSize > 0 && dialog.qrBits.length >= dialog.qrSize * dialog.qrSize
                        onAvailableChanged: if (available) requestPaint()
                        onWidthChanged: requestPaint()
                        onHeightChanged: requestPaint()
                        onPaint: {
                            var ctx = getContext("2d")
                            ctx.fillStyle = "#FFFFFF"; ctx.fillRect(0, 0, width, height)
                            var n = dialog.qrSize, bits = dialog.qrBits
                            if (n <= 0 || bits.length < n * n) return
                            var cell = Math.floor(Math.min(width, height) / n)
                            if (cell < 1) cell = Math.min(width, height) / n
                            var drawSize = cell * n, ox = Math.floor((width - drawSize) / 2), oy = Math.floor((height - drawSize) / 2)
                            ctx.fillStyle = "#000000"
                            for (var r = 0; r < n; ++r) {
                                var rowOffset = r * n
                                for (var c = 0; c < n; ++c) {
                                    if (bits.charAt(rowOffset + c) === "1") ctx.fillRect(ox + c * cell, oy + r * cell, cell, cell)
                                }
                            }
                        }
                    }
                }

                Rectangle {
                    anchors.fill: parent
                    radius: qrCard.radius
                    visible: dialog.qrState !== "waiting"
                    color: Theme.darkMode
                        ? (dialog.qrState === "loading" ? "#EB131620" : "#E6131620")
                        : (dialog.qrState === "loading" ? "#F5FFFFFF" : "#F0FFFFFF")

                    ColumnLayout {
                        anchors.centerIn: parent
                        width: parent.width - 32
                        spacing: 8

                        SearchSpinner {
                            Layout.alignment: Qt.AlignHCenter
                            visible: dialog.qrState === "loading"
                            Layout.preferredWidth: 26
                            Layout.preferredHeight: 26
                        }

                        IrisIcon {
                            Layout.alignment: Qt.AlignHCenter
                            visible: dialog.qrState !== "loading"
                            size: 28
                            name: dialog.qrState === "confirmed" ? "checkCircle"
                                : (dialog.qrState === "scanned" ? "phone" : "refresh")
                            color: dialog.qrState === "confirmed" ? Theme.ok
                                : (dialog.qrState === "scanned" ? Theme.accent
                                : (dialog.qrState === "expired" ? Theme.warn : Theme.err))
                        }

                        Text {
                            Layout.fillWidth: true
                            horizontalAlignment: Text.AlignHCenter
                            wrapMode: Text.WordWrap
                            color: Theme.tx
                            font.pixelSize: Theme.fontBody
                            font.weight: Font.DemiBold
                            text: dialog.qrState === "loading" ? "正在生成二维码…"
                                : dialog.qrState === "scanned" ? "已扫码，请在手机端确认"
                                : dialog.qrState === "confirmed" ? "登录成功"
                                : dialog.qrState === "expired" ? "二维码已过期"
                                : dialog.qrState === "cancelled" ? "登录已取消" : "二维码加载失败"
                        }

                        Text {
                            Layout.fillWidth: true
                            visible: dialog.qrState === "expired" || dialog.qrState === "failed" || dialog.qrState === "cancelled"
                            horizontalAlignment: Text.AlignHCenter
                            wrapMode: Text.WordWrap
                            color: Theme.tx3
                            font.pixelSize: Theme.fontCaption
                            text: "请点击下方“刷新二维码”重试"
                        }
                    }
                }
            }

            Rectangle {
                Layout.fillWidth: true; Layout.preferredHeight: statusRow.implicitHeight + 14
                radius: Theme.radiusMd; color: Qt.alpha(dialog.statusTone, 0.12); border.width: 1; border.color: Qt.alpha(dialog.statusTone, 0.35)
                RowLayout {
                    id: statusRow
                    anchors { fill: parent; margins: 7 }
                    spacing: 8
                    Text {
                        Layout.fillWidth: true; text: dialog.statusMessage
                        color: dialog.qrState === "waiting" ? Theme.tx : dialog.statusTone
                        font.pixelSize: Theme.fontCaption; font.weight: Font.Medium; wrapMode: Text.WordWrap
                    }
                    Text {
                        visible: (dialog.qrState === "waiting" || dialog.qrState === "scanned") && dialog.remainingSec > 0
                        text: dialog.remainingSec + "s"; color: Theme.tx3; font.pixelSize: Theme.fontCaption; font.features: ({ "tnum": 1 })
                    }
                }
            }

            RowLayout {
                Layout.fillWidth: true; spacing: 8
                Item { Layout.fillWidth: true }
                CinemaPillButton {
                    visible: dialog.isErrorOrExpired; variant: "primary"; buttonHeight: 34; fontSize: Theme.fontLabel
                    iconName: "refresh"; iconSize: 13; text: "刷新二维码"; onClicked: dialog.startSession()
                }
                CinemaPillButton {
                    variant: "glass"; buttonHeight: 34; fontSize: Theme.fontLabel; backdropSource: dialog.backdropSource
                    text: dialog.qrState === "confirmed" ? "完成" : "取消"; onClicked: dialog.close()
                }
            }
        }
    }
}
