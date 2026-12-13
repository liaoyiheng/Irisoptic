package app.irisoptic.uitv

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent as NativeKey
import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal class TvFocusScope(
    val route: String,
    val memory: TvFocusState<Any>,
    preferred: Any?,
    private val railMemory: TvFocusState<Any>? = null,
) {
    private val initial = preferred
    private val targets = linkedMapOf<Any, FocusRequester>()
    private var targetsVersion by mutableIntStateOf(0)
    var pending by mutableStateOf(memory.rememberKey(route) ?: preferred)
        private set
    var current by mutableStateOf<Any?>(null)
        private set
    var bump by mutableStateOf<TvFocusBump?>(null)
    var scrollToTopRequest by mutableIntStateOf(0)
        private set
    var currentRailId: String? = null
        private set
    var lastMoveDirection: TvDirection? = null
    var lastMovedFromRail: String? = null

    fun focused(key: Any, railId: String? = null) {
        current = key
        currentRailId = railId
        if (!key.isDockKey()) memory.onFocus(route, key)
        if (railId != null) railMemory?.onFocus("$route:$railId", key)
        pending = null
    }

    fun request(key: Any?) { pending = key }
    fun requestRestore() { request(memory.rememberKey(route) ?: initial) }
    fun hasRememberedTarget(): Boolean {
        targetsVersion
        return memory.rememberKey(route) in targets
    }

    fun hasTarget(key: Any?): Boolean {
        targetsVersion
        return key != null && key in targets
    }

    fun firstTarget(): Any? {
        targetsVersion
        return initial?.takeIf { it in targets } ?: targets.keys.firstOrNull { !it.isDockKey() }
    }

    fun requestRestoreOrFirst(): Boolean {
        val target = if (hasRememberedTarget()) memory.rememberKey(route) else firstTarget()
        if (target == null) return false
        request(target)
        return true
    }

    fun rememberedForRail(railId: String): Any? {
        targetsVersion
        return railMemory?.rememberKey("$route:$railId")?.takeIf { it in targets }
    }

    fun register(key: Any, requester: FocusRequester) {
        targets[key] = requester
        targetsVersion++
    }

    fun unregister(key: Any, requester: FocusRequester) {
        if (targets[key] !== requester) return
        targets.remove(key)
        targetsVersion++
        if (current == key) {
            current = null
            currentRailId = null
        }
    }

    fun requestScrollToTop() { scrollToTopRequest++ }
}

internal fun Any?.isDockKey() = this in tvSections || this is String && startsWith("dock-")

internal class TvOverlayHostState {
    data class Entry(
        val id: Any,
        val overPlayer: Boolean,
        val onDismiss: () -> Unit,
        val content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
    )

    private val entries = mutableStateListOf<Entry>()
    val active: List<Entry> get() = entries
    val hasOverlay: Boolean get() = entries.isNotEmpty()

    fun register(id: Any, overPlayer: Boolean, onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
        val index = entries.indexOfFirst { it.id == id }
        val entry = Entry(id, overPlayer, onDismiss, content)
        if (index >= 0) entries[index] = entry else entries.add(entry)
    }

    fun unregister(id: Any) {
        entries.removeAll { it.id == id }
    }

    fun dismissTop(): Boolean {
        val top = entries.lastOrNull() ?: return false
        top.onDismiss()
        return true
    }
}

internal val LocalTvFocus = compositionLocalOf<TvFocusScope?> { null }
internal val LocalTvFocusEngine = compositionLocalOf<TvFocusEngine?> { null }
internal val LocalTvSoundEffects = compositionLocalOf { false }
internal val LocalTvAmbient = compositionLocalOf<(String?) -> Unit> { {} }
internal val LocalTvDeepScroll = compositionLocalOf<(Boolean) -> Unit> { {} }
internal val LocalTvOverlayHost = compositionLocalOf<TvOverlayHostState?> { null }
internal val LocalTvOverPlayer = compositionLocalOf { false }

internal class TvFocusHandle(val focus: State<Boolean>, val modifier: Modifier)
internal class TvFocusBump(val key: Any?, val direction: TvDirection)
internal data class TvFieldFocus(val label: String)
internal enum class TvSoundKind { OK, BACK, BUMP }

internal fun View.playTvSound(enabled: Boolean, kind: TvSoundKind) {
    if (!enabled) return
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    when (kind) {
        TvSoundKind.OK -> playSoundEffect(SoundEffectConstants.CLICK)
        TvSoundKind.BACK -> runCatching { audio?.playSoundEffect(AudioManager.FX_KEYPRESS_RETURN, 0.45f) }
            .onFailure { playSoundEffect(SoundEffectConstants.CLICK) }
        TvSoundKind.BUMP -> runCatching { audio?.playSoundEffect(AudioManager.FX_KEYPRESS_INVALID, 0.35f) }
    }
}

@Composable
internal fun rememberTvFocusHandle(
    id: Any?,
    ambient: String? = null,
    onFocus: (Boolean) -> Unit = {},
    railId: String? = null,
): TvFocusHandle {
    val scope = LocalTvFocus.current
    val setAmbient = LocalTvAmbient.current
    val requester = remember { FocusRequester() }
    val focused = remember { mutableStateOf(false) }
    val x = remember { Animatable(0f) }
    val y = remember { Animatable(0f) }
    val motion = IrisTheme.motion
    if (id != null && scope != null) {
        DisposableEffect(scope, id, requester) {
            scope.register(id, requester)
            onDispose { scope.unregister(id, requester) }
        }
        LaunchedEffect(scope, id) {
            snapshotFlow { scope.pending }.collect { target ->
                if (target == id) {
                    withFrameNanos { }
                    runCatching { requester.requestFocus() }
                }
            }
        }
        LaunchedEffect(scope, id, motion.reduced) {
            if (motion.reduced) return@LaunchedEffect
            snapshotFlow { scope.bump.takeIf { focused.value && it?.key == id } }.collectLatest { bump ->
                val direction = bump?.direction ?: return@collectLatest
                if (direction.x != 0f) {
                    x.snapTo(0f)
                    x.animateTo(direction.x * 5f, tween(65))
                    x.animateTo(0f, motion.springOrFast())
                } else {
                    y.snapTo(0f)
                    y.animateTo(direction.y * 5f, tween(65))
                    y.animateTo(0f, motion.springOrFast())
                }
                if (scope.bump === bump) scope.bump = null
            }
        }
    }
    val modifier = Modifier.graphicsLayer {
        translationX = x.value.dp.toPx()
        translationY = y.value.dp.toPx()
    }.focusRequester(requester).onFocusChanged { state ->
        focused.value = state.isFocused
        if (state.isFocused) {
            if (id != null) {
                val enteringRail = railId != null &&
                    (scope?.lastMoveDirection == TvDirection.UP || scope?.lastMoveDirection == TvDirection.DOWN) &&
                    scope.lastMovedFromRail != railId
                val remembered = if (enteringRail) scope?.rememberedForRail(railId!!) else null
                scope?.lastMoveDirection = null
                scope?.lastMovedFromRail = null
                if (remembered != null && remembered != id) {
                    scope?.request(remembered)
                } else {
                    scope?.focused(id, railId)
                }
            }
            if (ambient != null) setAmbient(ambient)
        }
        onFocus(state.isFocused)
    }
    return TvFocusHandle(focused, modifier)
}

@Composable
internal fun tvDirectionalInput(
    scope: TvFocusScope,
    engine: TvFocusEngine,
    afterMove: (TvDirection, Boolean) -> Boolean = { _, moved -> moved },
    dockTransfer: (TvDirection) -> Boolean = { false },
): Modifier {
    val manager = LocalFocusManager.current
    val view = LocalView.current
    val sound = LocalTvSoundEffects.current
    return Modifier.onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        val direction = native.tvDirection() ?: return@onPreviewKeyEvent false
        if (native.action != NativeKey.ACTION_DOWN || scope.current is TvFieldFocus && direction.x != 0f) return@onPreviewKeyEvent false
        if (!engine.allowDirection(native.eventTime, native.repeatCount > 0)) return@onPreviewKeyEvent true
        scope.lastMoveDirection = direction
        scope.lastMovedFromRail = scope.currentRailId
        val moved = dockTransfer(direction) || afterMove(direction, manager.moveFocus(direction.composeDirection()))
        if (!moved) {
            scope.lastMoveDirection = null
            scope.lastMovedFromRail = null
        }
        scope.bump = if (moved) null else TvFocusBump(scope.current, direction)
        if (sound) {
            if (moved) view.playSoundEffect(direction.soundEffect())
            else view.playTvSound(true, TvSoundKind.BUMP)
        }
        true
    }
}

private fun TvDirection.composeDirection() = when (this) {
    TvDirection.LEFT -> FocusDirection.Left
    TvDirection.RIGHT -> FocusDirection.Right
    TvDirection.UP -> FocusDirection.Up
    TvDirection.DOWN -> FocusDirection.Down
}

private fun TvDirection.soundEffect() = when (this) {
    TvDirection.LEFT -> SoundEffectConstants.NAVIGATION_LEFT
    TvDirection.RIGHT -> SoundEffectConstants.NAVIGATION_RIGHT
    TvDirection.UP -> SoundEffectConstants.NAVIGATION_UP
    TvDirection.DOWN -> SoundEffectConstants.NAVIGATION_DOWN
}

internal fun NativeKey.tvDirection() = when (keyCode) {
    NativeKey.KEYCODE_DPAD_LEFT -> TvDirection.LEFT
    NativeKey.KEYCODE_DPAD_RIGHT -> TvDirection.RIGHT
    NativeKey.KEYCODE_DPAD_UP -> TvDirection.UP
    NativeKey.KEYCODE_DPAD_DOWN -> TvDirection.DOWN
    else -> null
}

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.tvHorizontalRailLock(): Modifier = focusProperties {
    exit = { direction ->
        if (direction == FocusDirection.Left || direction == FocusDirection.Right) FocusRequester.Cancel
        else FocusRequester.Default
    }
}

@Composable
internal fun rememberTvFocusTrap(route: String, initial: Any): TvFocusScope {
    val engine = LocalTvFocusEngine.current
    val parent = LocalTvFocus.current
    val memory = remember(engine) { engine?.memory ?: TvFocusState() }
    val scope = remember(route, initial, memory, engine) { TvFocusScope(route, memory, initial, engine?.railMemory) }
    DisposableEffect(engine, scope, parent) {
        engine?.pushTrap(route)
        onDispose {
            engine?.popTrap(route)
            memory.forget(route)
            parent?.requestRestore()
        }
    }
    LaunchedEffect(scope, initial) {
        delay(60)
        if (scope.current == null && !scope.hasTarget(initial)) {
            scope.requestRestoreOrFirst()
        }
    }
    return scope
}

@Composable
internal fun TvFocusDwell(focused: Boolean, selected: Boolean, millis: Long, onSelect: () -> Unit) {
    val select by rememberUpdatedState(onSelect)
    LaunchedEffect(focused, selected, millis) {
        if (focused && !selected) {
            delay(millis)
            select()
        }
    }
}

@Composable
internal fun TvCenterRail(state: LazyListState, index: Int, focused: Boolean) {
    val reduced = IrisTheme.motion.reduced
    LaunchedEffect(state, index, focused, reduced) {
        if (!focused) return@LaunchedEffect
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return@LaunchedEffect
        val viewportWidth = info.viewportEndOffset - info.viewportStartOffset
        val targetOffset = -(viewportWidth - item.size) / 2
        if (reduced) state.scrollToItem(index, targetOffset)
        else state.animateScrollToItem(index, targetOffset)
    }
}
