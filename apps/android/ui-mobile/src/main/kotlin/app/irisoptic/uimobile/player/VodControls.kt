package app.irisoptic.uimobile.player

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.uimobile.navigation.MobileRoute
import kotlinx.coroutines.delay

private const val HudAutoHideMs = 4_500L
private const val UnlockButtonAutoHideMs = 3_000L

internal class VodControls(
    visible: MutableState<Boolean>,
    lock: MutableState<Boolean>,
    landscape: MutableState<Boolean>,
) {
    var hudVisible by visible
    var locked by lock
    var isLandscape by landscape
    var unlockButtonVisible by mutableStateOf(true)
    var drawerTab by mutableStateOf<PlayerDrawerTab?>(null)
    var castSheetVisible by mutableStateOf(false)
    var interactionTick by mutableIntStateOf(0)
    var isTouching by mutableStateOf(false)
    var scrubbing by mutableStateOf(false)
    val gestureFeedback = GestureFeedbackState()
    var sessionRate by mutableFloatStateOf(1f)

    fun lockScreen() {
        gestureFeedback.update(null)
        locked = true
        hudVisible = false
        unlockButtonVisible = true
        interactionTick++
    }

    fun unlock() {
        locked = false
        hudVisible = true
        interactionTick++
    }
}

@Composable
internal fun VodControls.PlayerEffects(
    route: MobileRoute.Player,
    model: IrisAppViewModel,
    playbackState: PlaybackState,
    handleBack: () -> Unit,
) {
    val workSessionKey = remember(route.streamId, playbackState.target) {
        val mediaKey = playbackState.target.child("mediaKey").toString()
        val titleKey = playbackState.target.text("title", route.title)
        "${route.streamId.orEmpty()}|$mediaKey|$titleKey"
    }
    LaunchedEffect(workSessionKey) {
        sessionRate = 1.0f
        model.playback.setSpeed(1.0f)
    }
    // Auto-hide HUD during active playback after 4500ms of inactivity.
    val playingCleanly = playbackState.engine.isPlaying &&
        playbackState.engine.hasConfirmedFirstFrame &&
        playbackState.error == null
    val canHide = playingCleanly && !locked && drawerTab == null && !castSheetVisible && !isTouching && !scrubbing
    LaunchedEffect(hudVisible, canHide, interactionTick) {
        if (hudVisible && canHide) {
            delay(HudAutoHideMs)
            hudVisible = false
        }
    }
    // Auto-hide unlock orb when screen is locked.
    LaunchedEffect(locked, unlockButtonVisible, interactionTick) {
        if (locked && unlockButtonVisible) {
            delay(UnlockButtonAutoHideMs)
            unlockButtonVisible = false
        }
    }
    BackHandler(enabled = true) {
        when {
            castSheetVisible -> castSheetVisible = false
            drawerTab != null -> drawerTab = null
            locked -> unlock()
            else -> handleBack()
        }
    }
}
