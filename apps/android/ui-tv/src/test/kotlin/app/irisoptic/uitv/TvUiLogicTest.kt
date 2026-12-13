package app.irisoptic.uitv

import app.irisoptic.featurestate.MediaKey
import app.irisoptic.featurestate.PlaybackScene
import app.irisoptic.featurestate.SearchMode
import org.junit.Assert.*
import org.junit.Test

class TvUiLogicTest {
    @Test fun backClosesOverlayThenExitsFullscreenThenReturnsThroughPages() {
        assertEquals(TvBackAction.CLOSE_OVERLAY, TvBackStack.next(true, true, 2))
        assertEquals(TvBackAction.EXIT_FULLSCREEN, TvBackStack.next(false, true, 2))
        assertEquals(TvBackAction.HIDE_OSD, TvBackStack.next(false, true, 2, hud = true))
        assertEquals(TvBackAction.POP_PAGE, TvBackStack.next(false, false, 2))
        assertEquals(TvBackAction.LEAVE_SECTION, TvBackStack.next(false, false, 0))
    }

    @Test fun lateResultsWithIdenticalSiteAndItemIdsPreserveTheFullFocusedKey() {
        val state = TvFocusState<MediaKey>()
        val focused = MediaKey("pack:one", "site", "id")
        val late = MediaKey("pack:two", "site", "id")
        state.onFocus("sources", focused)
        assertEquals(focused, state.restore("sources", listOf(late, focused)))
        assertNull(state.restore("sources", listOf(late)))
        assertEquals(focused, state.restore("sources", listOf(focused, late)))
        assertNull(state.restore("history", listOf(focused)))
    }

    @Test fun qrInputOnlyAcceptsCurrentRouteAndModeAndSubmitsOnce() {
        val gate = TvSearchInputGate()
        val text = "  葬送のフリーレン / 다크 / 雨季  "
        val mode = SearchMode.BANGUMI
        assertNull(gate.accept("8", mode, "7", "bangumi", "one", text))
        assertNull(gate.accept("8", mode, "8", "sources", "one", text))
        assertNull(gate.accept("8", mode, "8", "bangumi", "", text))
        assertEquals(text, gate.accept("8", mode, "8", "bangumi", "one", text))
        assertNull(gate.accept("8", mode, "8", "bangumi", "one", text))
        assertNull(gate.accept("8", mode, "8", "bangumi", "two", text))
    }

    @Test fun hiddenIptvHudStepsChannelsAndOnlyValidDigitsProduceNumbers() {
        val scene = PlaybackScene.IPTV
        assertEquals(TvPlayerAction.SHOW_HUD, TvPlayerKeyHandler.action(scene, TvPlayerKey.CONFIRM, false, false, false))
        assertEquals(TvPlayerAction.PREVIOUS_CHANNEL, TvPlayerKeyHandler.action(scene, TvPlayerKey.UP, false, false, false))
        assertEquals(TvPlayerAction.NEXT_CHANNEL, TvPlayerKeyHandler.action(scene, TvPlayerKey.DOWN, false, false, false))
        assertEquals(TvPlayerAction.PASS, TvPlayerKeyHandler.action(scene, TvPlayerKey.UP, true, true, false))
        val digits = listOf(0, 2, 7).fold("", TvPlayerKeyHandler::appendDigit)
        assertEquals(27, TvPlayerKeyHandler.channelNumber(digits))
        assertNull(TvPlayerKeyHandler.channelNumber("0"))
        assertEquals("027", TvPlayerKeyHandler.appendDigit(digits, 10))
    }

    @Test fun vodSeeksWithFocusedTimelineOnly() {
        val scene = PlaybackScene.VOD
        assertEquals(TvPlayerAction.SHOW_HUD, TvPlayerKeyHandler.action(scene, TvPlayerKey.CONFIRM, false, false, false))
        assertEquals(TvPlayerAction.PASS, TvPlayerKeyHandler.action(scene, TvPlayerKey.LEFT, true, false, false))
        assertEquals(TvPlayerAction.PASS, TvPlayerKeyHandler.action(scene, TvPlayerKey.LEFT, true, true, true))
        assertEquals(TvPlayerAction.SEEK_BACK, TvPlayerKeyHandler.action(scene, TvPlayerKey.LEFT, true, false, true))
        assertEquals(TvPlayerAction.SEEK_FORWARD, TvPlayerKeyHandler.action(scene, TvPlayerKey.RIGHT, true, false, true))
        assertEquals(-15_000L, TvPlayerKeyHandler.seekDelta(TvPlayerAction.SEEK_BACK))
        assertEquals(15_000L, TvPlayerKeyHandler.seekDelta(TvPlayerAction.SEEK_FORWARD))
        assertEquals(0L, TvPlayerKeyHandler.seekDelta(TvPlayerAction.PASS))
    }

    @Test fun heldDirectionsAreThrottledButNewPressesAreImmediate() {
        val engine = TvFocusEngine()
        assertTrue(engine.allowDirection(100, repeated = false))
        assertFalse(engine.allowDirection(177, repeated = true))
        assertTrue(engine.allowDirection(178, repeated = true))
        assertTrue(engine.allowDirection(179, repeated = false))
        assertFalse(engine.allowDirection(256, repeated = true))
        assertTrue(engine.allowDirection(257, repeated = true))
    }

    @Test fun dockAndStageRememberIndependentPageKeys() {
        val memory = TvFocusEngine().memory
        memory.onFocus("DRAMA", "drama-11")
        memory.onFocus("IPTV", "channel-3")
        assertEquals("drama-11", memory.restore("DRAMA", listOf("late-result", "drama-11")))
        assertEquals("channel-3", memory.rememberKey("IPTV"))
        assertNull(memory.rememberKey("dock"))
    }

    @Test fun receiverExitTakesPriorityOverNormalFullscreenAndStage() {
        val engine = TvFocusEngine()
        engine.pushTrap("player")
        engine.pushTrap("receiver")
        engine.pushTrap("options")
        assertEquals(TvBackAction.CLOSE_OVERLAY, TvBackStack.next(true, true, 3, receiver = true))
        engine.popTrap("options")
        assertEquals("receiver", engine.activeTrap())
        assertEquals(TvBackAction.EXIT_RECEIVER, TvBackStack.next(false, true, 3, receiver = true, hud = true))
        engine.popTrap("receiver")
        assertEquals("player", engine.activeTrap())
        assertEquals(TvBackAction.EXIT_FULLSCREEN, TvBackStack.next(false, true, 3))
    }

    @Test fun edgeBumpUsesTheBlockedAxis() {
        assertEquals(-1f, TvDirection.LEFT.x, 0f)
        assertEquals(0f, TvDirection.LEFT.y, 0f)
        assertEquals(0f, TvDirection.DOWN.x, 0f)
        assertEquals(1f, TvDirection.DOWN.y, 0f)
    }

    @Test fun receiverRequiresTvRole() {
        assertTrue(tvReceiverAvailable(canSend = false, canReceive = true))
        assertFalse(tvReceiverAvailable(canSend = true, canReceive = false))
        assertFalse(tvReceiverAvailable(canSend = true, canReceive = true))
    }
}
