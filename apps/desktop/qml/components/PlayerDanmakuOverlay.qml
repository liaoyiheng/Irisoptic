pragma ComponentBehavior: Bound
import QtQuick
import Irisoptic.Desktop

Item {
    id: overlay

    property var items: []
    property double positionSec: 0
    property bool playing: false
    property real playbackSpeed: 1

    readonly property int maxSlots: 24
    readonly property int laneCount: 6
    readonly property int bottomLaneCount: 4
    readonly property int maxScrollDurationMs: 22000
    function scrollDurationMs(id) { return 16000 + id % 3 * 3000 }
    readonly property int fixedDurationMs: 4200
    readonly property int laneHeight: Math.max(18, height * 0.28 / laneCount)
    readonly property int topSafeMargin: height * 0.14
    readonly property int bottomSafeMargin: 96

    property var sortedItems: []
    property double lastSyncPosMs: 0
    property int seekEpoch: 0

    visible: enabled && sortedItems.length > 0
    clip: true

    function currentPosMs() {
        return Math.max(0, Math.round(positionSec * 1000))
    }

    function parseColor(raw) {
        var c = raw.color
        if (typeof c === "string") {
            var s = c.trim()
            if (/^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$/.test(s)) return s
            if (/^[0-9a-fA-F]{6}$/.test(s)) return "#" + s
        }
        var num = (raw.color_rgb !== undefined && raw.color_rgb !== null) ? Number(raw.color_rgb) : Number(c)
        if (isFinite(num) && num > 0) {
            var hex = (Math.floor(num) & 0xFFFFFF).toString(16)
            while (hex.length < 6) hex = "0" + hex
            return "#" + hex
        }
        return "#FFFFFF"
    }

    function parseMode(rawMode) {
        if (rawMode === 5) return "top"
        if (rawMode === 4) return "bottom"
        var s = String(rawMode || "scroll").toLowerCase()
        return (s === "top" || s === "bottom") ? s : "scroll"
    }

    function clearSlots() {
        for (var i = 0; i < slotModel.count; ++i) {
            if (slotModel.get(i).dmActive) {
                slotModel.setProperty(i, "dmActive", false)
                slotModel.setProperty(i, "itemId", -1)
            }
        }
    }

    function rebuildItems() {
        clearSlots()
        var src = items || []
        var list = []
        for (var i = 0; i < src.length; ++i) {
            var it = src[i]
            if (!it) continue
            var txt = String(it.text || "").trim()
            if (txt.length === 0) continue
            var tMs = Math.max(0, Number(it.time_ms || 0))
            if (!isFinite(tMs)) continue
            list.push({ id: i, timeMs: tMs, text: txt, mode: parseMode(it.mode), dmColor: parseColor(it) })
        }
        list.sort(function(a, b) { return a.timeMs - b.timeMs })
        sortedItems = list
        seekEpoch += 1
        refreshWindow()
    }

    function findFirstIndex(minTimeMs) {
        var lo = 0, hi = sortedItems.length
        while (lo < hi) {
            var mid = (lo + hi) >> 1
            if (sortedItems[mid].timeMs < minTimeMs) lo = mid + 1
            else hi = mid
        }
        return lo
    }

    function pickLane(usedCounts, limit, seed) {
        var best = seed % limit
        var minUsed = usedCounts[best] || 0
        for (var k = 0; k < limit; ++k) {
            var lane = (seed + k) % limit
            var u = usedCounts[lane] || 0
            if (u < minUsed) {
                minUsed = u
                best = lane
                if (u === 0) break
            }
        }
        usedCounts[best] = (usedCounts[best] || 0) + 1
        return best
    }

    function refreshWindow() {
        if (!overlay.visible || slotModel.count === 0) {
            clearSlots()
            return
        }
        var posMs = currentPosMs()
        var startIdx = findFirstIndex(posMs - (Motion.reduced ? fixedDurationMs : maxScrollDurationMs))
        var desired = [], desiredMap = {}
        for (var i = startIdx; i < sortedItems.length && desired.length < maxSlots; ++i) {
            var it = sortedItems[i]
            if (it.timeMs > posMs) break
            var dur = it.mode === "scroll" && !Motion.reduced ? scrollDurationMs(it.id) : fixedDurationMs
            if (posMs - it.timeMs <= dur) {
                desired.push(it)
                desiredMap[it.id] = true
            }
        }

        var placed = {}, topUsed = {}, bottomUsed = {}
        for (var s = 0; s < slotModel.count; ++s) {
            var slot = slotModel.get(s)
            if (!slot.dmActive) continue
            if (desiredMap[slot.itemId]) {
                placed[slot.itemId] = true
                if (slot.dmMode === "bottom") bottomUsed[slot.dmLane] = (bottomUsed[slot.dmLane] || 0) + 1
                else topUsed[slot.dmLane] = (topUsed[slot.dmLane] || 0) + 1
            } else {
                slotModel.setProperty(s, "dmActive", false)
                slotModel.setProperty(s, "itemId", -1)
            }
        }

        var freeCursor = 0
        for (var d = 0; d < desired.length; ++d) {
            var cand = desired[d]
            if (placed[cand.id]) continue
            while (freeCursor < slotModel.count && slotModel.get(freeCursor).dmActive) freeCursor++
            if (freeCursor >= slotModel.count) break
            var lane = cand.mode === "bottom"
                ? pickLane(bottomUsed, bottomLaneCount, cand.id)
                : pickLane(topUsed, laneCount, cand.id)
            slotModel.set(freeCursor, {
                dmActive: true, itemId: cand.id, dmText: cand.text,
                dmColor: cand.dmColor, dmMode: cand.mode, dmLane: lane, dmTimeMs: cand.timeMs
            })
            freeCursor++
        }
    }

    Component.onCompleted: {
        for (var i = 0; i < maxSlots; ++i) {
            slotModel.append({ dmActive: false, itemId: -1, dmText: "", dmColor: "#FFFFFF", dmMode: "scroll", dmLane: 0, dmTimeMs: 0 })
        }
        rebuildItems()
    }

    onItemsChanged: rebuildItems()
    onEnabledChanged: refreshWindow()
    onPlayingChanged: refreshWindow()
    onPositionSecChanged: {
        if (!enabled || items.length === 0) return
        var ms = Math.max(0, positionSec * 1000)
        var jumped = Math.abs(ms - lastSyncPosMs) > 900
        lastSyncPosMs = ms
        if (jumped) {
            seekEpoch += 1
            refreshWindow()
        }
    }

    ListModel { id: slotModel }

    Timer {
        interval: 150
        repeat: true
        running: overlay.visible && overlay.playing
        onTriggered: overlay.refreshWindow()
    }

    Repeater {
        model: slotModel
        delegate: Text {
            id: dmItem
            required property bool dmActive
            required property int itemId
            required property string dmText
            required property string dmColor
            required property string dmMode
            required property int dmLane
            required property double dmTimeMs

            readonly property int syncEpoch: overlay.seekEpoch
            readonly property bool reduced: Motion.reduced
            property bool syncQueued: false

            function scheduleSyncMotion() {
                if (syncQueued) return
                syncQueued = true
                Qt.callLater(dmItem.runQueuedSyncMotion)
            }

            function runQueuedSyncMotion() {
                syncQueued = false
                syncMotion()
            }

            function syncMotion() {
                scrollAnim.stop()
                if (!dmActive || overlay.width <= 0) return
                if (dmMode !== "scroll" || reduced) {
                    x = (overlay.width - implicitWidth) / 2
                    return
                }
                var elapsed = Math.max(0, overlay.currentPosMs() - dmTimeMs)
                var duration = overlay.scrollDurationMs(itemId)
                var progress = Math.min(1, elapsed / duration)
                var startX = overlay.width * 1.05
                var endX = -implicitWidth * 1.30
                x = startX + (endX - startX) * progress
                scrollAnim.from = x
                scrollAnim.to = endX
                scrollAnim.duration = Math.round(duration * (1 - progress) / overlay.playbackSpeed)
                if (overlay.playing) {
                    scrollAnim.start()
                }
            }

            visible: dmActive
            text: dmText
            color: dmColor
            font.pixelSize: 15
            font.weight: Font.Medium
            style: Text.Raised
            styleColor: "#D9000000"
            opacity: 0.85
            y: dmMode === "bottom"
                ? Math.max(overlay.topSafeMargin, overlay.height - overlay.bottomSafeMargin - (dmLane + 1) * overlay.laneHeight)
                : (overlay.topSafeMargin + dmLane * overlay.laneHeight)

            NumberAnimation {
                id: scrollAnim
                target: dmItem
                property: "x"
                easing.type: Easing.Linear
            }

            onDmActiveChanged: {
                if (!dmActive) scrollAnim.stop()
                else scheduleSyncMotion()
            }
            onItemIdChanged: if (dmActive) scheduleSyncMotion()
            onSyncEpochChanged: if (dmActive) scheduleSyncMotion()
            onReducedChanged: if (dmActive) scheduleSyncMotion()
            onImplicitWidthChanged: if (dmActive) scheduleSyncMotion()

            Connections {
                target: overlay
                function onPlayingChanged() {
                    if (!dmItem.dmActive || dmItem.dmMode !== "scroll") return
                    if (overlay.playing) {
                        if (scrollAnim.paused && !dmItem.syncQueued) scrollAnim.resume()
                        else dmItem.scheduleSyncMotion()
                    } else if (scrollAnim.running) {
                        scrollAnim.pause()
                    }
                }
                function onPlaybackSpeedChanged() { if (dmItem.dmActive) dmItem.scheduleSyncMotion() }
                function onWidthChanged() {
                    if (dmItem.dmActive) dmItem.scheduleSyncMotion()
                }
            }
        }
    }
}
