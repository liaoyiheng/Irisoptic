package app.irisoptic.uimobile.local

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.irisoptic.featurestate.IrisAppViewModel
import app.irisoptic.featurestate.PlaybackState
import app.irisoptic.player.engine.PlaybackPhase
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.uimobile.player.CinemaDarkTheme
import app.irisoptic.uimobile.player.GestureFeedbackState
import app.irisoptic.uimobile.player.enterPlayerLandscapeOrientation
import app.irisoptic.uimobile.player.findHostActivity
import app.irisoptic.uimobile.player.isActivityCurrentlyPortrait
import app.irisoptic.uimobile.player.restorePlayerPortraitOrientation
import app.irisoptic.uimobile.player.screenPlaybackState
import kotlinx.coroutines.delay

private const val HudAutoHideDelayMs: Long = 4_500L
private const val UnlockButtonAutoHideMs: Long = 3_000L

/**
 * Pure local video player screen (1:1 port of `local.mjs` + `local-controls.mjs`):
 * dark cinema theme lock, SAF video & `.vtt` subtitle picking wired directly to native `:player`
 * external subtitles, full physical gesture support, persistent failure card, and rotation-safe
 * active URI persistence via [rememberSaveable].
 */
@Composable
fun LocalPlayerScreen(
    uriString: String?,
    model: IrisAppViewModel,
    onBack: () -> Unit,
    onPickedUri: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    val initialOrientation = rememberSaveable {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    val enteredFromPortrait = rememberSaveable {
        isActivityCurrentlyPortrait(activity)
    }
    val handleBack: () -> Unit = {
        restorePlayerPortraitOrientation(activity, initialOrientation, enteredFromPortrait)
        onBack()
    }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val playbackState = model.playback.screenPlaybackState()
    val session = rememberLocalSession(model, uriString)
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        session.openMediaFile(uri.toString(), queryDisplayName(context, uri))
        onPickedUri(uri.toString())
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) session.attachSubtitle(uri)
    }

    session.OpenRoute(uriString)
    session.ControlsEffects(playbackState, handleBack)
    LocalPlayerWindowLifecycleEffect(
        activity = activity,
        initialOrientation = initialOrientation,
        enteredFromPortrait = enteredFromPortrait,
    )

    CinemaDarkTheme {
        LocalPlayerStage(
            session = session,
            playbackState = playbackState,
            isLandscape = isLandscape,
            onBack = handleBack,
            onPickVideo = {
                session.interact()
                videoPicker.launch(arrayOf("video/*"))
            },
            onPickSubtitle = { subtitlePicker.launch(arrayOf("text/vtt", "text/plain", "*/*")) },
            onToggleFullscreen = {
                if (isLandscape) {
                    restorePlayerPortraitOrientation(activity, initialOrientation, enteredFromPortrait)
                } else {
                    enterPlayerLandscapeOrientation(activity)
                }
                session.interact()
            },
            modifier = modifier,
        )
    }
}

@Composable
private fun rememberLocalSession(model: IrisAppViewModel, uriString: String?): LocalSession {
    val context = LocalContext.current
    val route = uriString?.trim()?.takeIf(String::isNotEmpty)
    val active = rememberSaveable { mutableStateOf(route) }
    val title = rememberSaveable {
        mutableStateOf(route?.let { queryDisplayName(context, Uri.parse(it)) }.orEmpty())
    }
    val lastRoute = rememberSaveable { mutableStateOf(route) }
    val lastOpened = rememberSaveable { mutableStateOf<String?>(null) }
    val subtitle = rememberSaveable { mutableStateOf<String?>(null) }
    val label = rememberSaveable { mutableStateOf("外挂字幕") }
    val visible = rememberSaveable { mutableStateOf(true) }
    val lock = rememberSaveable { mutableStateOf(false) }
    val settings = rememberSaveable { mutableStateOf(false) }
    val rate = rememberSaveable { mutableFloatStateOf(1.0f) }
    return remember(model, context) {
        LocalSession(model, context, active, title, lastRoute, lastOpened, subtitle, label, visible, lock, settings, rate)
    }
}

internal class LocalSession(
    val model: IrisAppViewModel,
    val context: Context,
    active: MutableState<String?>,
    title: MutableState<String>,
    lastRoute: MutableState<String?>,
    lastOpened: MutableState<String?>,
    subtitle: MutableState<String?>,
    label: MutableState<String>,
    visible: MutableState<Boolean>,
    lock: MutableState<Boolean>,
    settings: MutableState<Boolean>,
    rate: MutableState<Float>,
) {
    var activeUri by active
    var activeTitle by title
    var lastRouteUri by lastRoute
    var lastOpenedUri by lastOpened
    var currentSubtitleUri by subtitle
    var currentSubtitleLabel by label
    var controlsVisible by visible
    var locked by lock
    var settingsOpen by settings
    var sessionRate by rate
    var subtitleNotice by mutableStateOf<String?>(null)
    var unlockButtonVisible by mutableStateOf(true)
    var interactionTick by mutableIntStateOf(0)
    var isTouching by mutableStateOf(false)
    var scrubbing by mutableStateOf(false)
    val feedback = GestureFeedbackState()
    val hasMedia get() = !activeUri.isNullOrBlank()

    fun hasError(state: PlaybackState) = hasMedia && (state.error != null || state.engine.phase == PlaybackPhase.FAILED)

    fun interact() {
        interactionTick++
    }

    fun openMediaFile(targetUri: String, resolvedTitle: String) {
        activeUri = targetUri
        activeTitle = resolvedTitle
        lastOpenedUri = targetUri
        subtitleNotice = null
        controlsVisible = true
        interactionTick++
        model.playback.openLocalFile(
            uri = targetUri,
            title = resolvedTitle,
            audioOnly = false,
            subtitleUri = currentSubtitleUri,
            subtitleLabel = currentSubtitleLabel,
        )
    }

    fun attachSubtitle(uri: Uri) {
        val pickedName = queryDisplayName(context, uri)
        if (!isValidVttFileName(pickedName)) {
            val notice = "请选择 WebVTT 字幕（.vtt）"
            subtitleNotice = notice
            model.container.showToast(notice, "info")
            return
        }
        currentSubtitleUri = uri.toString()
        currentSubtitleLabel = pickedName
        subtitleNotice = null
        if (!activeUri.isNullOrBlank()) {
            val attached = model.playback.attachExternalSubtitle(uri.toString(), pickedName)
            if (!attached) {
                subtitleNotice = "字幕加载失败，请检查权限与 .vtt 格式"
            }
        }
        interactionTick++
    }

    fun removeSubtitle() {
        currentSubtitleUri = null
        currentSubtitleLabel = "外挂字幕"
        subtitleNotice = null
        model.playback.clearExternalSubtitles()
        interact()
    }

    fun retryCurrent() {
        val uri = activeUri
        if (uri.isNullOrBlank()) model.playback.retry()
        else openMediaFile(uri, activeTitle.ifBlank { queryDisplayName(context, Uri.parse(uri)) })
    }

    fun switchEngine(kind: PlayerEngineKind, retry: Boolean) {
        model.playback.switchEngine(kind)
        if (retry && hasMedia) retryCurrent()
        interact()
    }

    fun setScreenLocked(value: Boolean) {
        feedback.update(null)
        locked = value
        controlsVisible = !value
        unlockButtonVisible = true
        interact()
    }

    fun showSettings(value: Boolean) {
        settingsOpen = value
        controlsVisible = true
        interact()
    }
}

@Composable
private fun LocalSession.OpenRoute(uriString: String?) {
    LaunchedEffect(uriString) {
        val resolved = resolveActiveLocalMediaUri(
            routeUri = uriString,
            savedActiveUri = activeUri,
            lastRouteUri = lastRouteUri,
        )
        val normalizedRoute = uriString?.trim()?.takeIf(String::isNotEmpty)
        if (normalizedRoute != lastRouteUri) {
            lastRouteUri = normalizedRoute
        }
        if (resolved != null && shouldOpenLocalMediaOnRouteEffect(resolved, lastOpenedUri)) {
            val resolvedName = if (resolved == activeUri && activeTitle.isNotBlank()) {
                activeTitle
            } else {
                queryDisplayName(context, Uri.parse(resolved))
            }
            openMediaFile(resolved, resolvedName)
        }
    }
}

@Composable
private fun LocalSession.ControlsEffects(playbackState: PlaybackState, handleBack: () -> Unit) {
    val engine = playbackState.engine
    val canAutoHide = hasMedia && !hasError(playbackState) && !locked && engine.isPlaying &&
        engine.phase != PlaybackPhase.PAUSED && engine.phase != PlaybackPhase.ENDED &&
        !scrubbing && !settingsOpen && !isTouching

    LaunchedEffect(controlsVisible, canAutoHide, interactionTick) {
        if (controlsVisible && canAutoHide) {
            delay(HudAutoHideDelayMs)
            controlsVisible = false
        }
    }

    LaunchedEffect(locked, unlockButtonVisible, interactionTick) {
        if (locked && unlockButtonVisible) {
            delay(UnlockButtonAutoHideMs)
            unlockButtonVisible = false
        }
    }

    BackHandler {
        when {
            settingsOpen -> showSettings(false)
            locked -> setScreenLocked(false)
            else -> handleBack()
        }
    }
}

@Composable
private fun LocalPlayerWindowLifecycleEffect(
    activity: Activity?,
    initialOrientation: Int,
    enteredFromPortrait: Boolean,
) {
    DisposableEffect(activity, initialOrientation, enteredFromPortrait) {
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness ?: -1f
        onDispose {
            window?.let { win ->
                win.attributes = win.attributes.apply { screenBrightness = originalBrightness }
            }
            if (activity != null && !activity.isChangingConfigurations) {
                restorePlayerPortraitOrientation(activity, initialOrientation, enteredFromPortrait)
            }
        }
    }
}
