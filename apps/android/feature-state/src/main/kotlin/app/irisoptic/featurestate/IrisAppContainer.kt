package app.irisoptic.featurestate

import androidx.lifecycle.ViewModel
import app.irisoptic.corebridge.*
import app.irisoptic.player.engine.UnifiedIrisPlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

data class IrisToast(
    val id: Long,
    val message: String,
    val tone: String = "info",
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

class IrisAppContainer(
    private val core: IrisCoreGateway,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    controllerFactory: (CoroutineScope) -> UnifiedIrisPlayerController? = { null },
    canSend: Boolean = true,
    canReceive: Boolean = false,
    simulatePreview: Boolean = true,
    thumbnailCaptureFactory: (UnifiedIrisPlayerController) -> PlaybackThumbnailCapture? = { null },
) : AutoCloseable {
    private val mutableError = MutableStateFlow<CoreError?>(null)
    val error = mutableError.asStateFlow()
    private var errorTimer: Job? = null
    private val mutableToast = MutableStateFlow<IrisToast?>(null)
    val toast: StateFlow<IrisToast?> = mutableToast.asStateFlow()
    private var toastTimer: Job? = null
    private var toastId = 0L
    private val runtime = FeatureRuntime(core, scope, ::reportError) { message, tone -> showToast(message, tone) }
    private val controller = controllerFactory(scope)
    val playback = PlaybackPresenter(runtime, controller, simulatePreview, controller?.let(thumbnailCaptureFactory))
    val catalog = CatalogPresenter(runtime)
    val settings = SettingsPresenter(runtime, playback)
    val sourceSearch = SourceSearchPresenter(runtime, playback) { settings.refresh() }
    val library = LibraryPresenter(runtime, playback)
    val live = LivePresenter(runtime, playback)
    val iptv = IptvPresenter(runtime, playback)
    val cast = CastPresenter(runtime, playback, canSend, canReceive, onTakeover = {
        iptv.cancelPendingSelection()
        library.cancelResume()
        live.stopRoom()
    })
    private val incoming = Channel<String>(Channel.UNLIMITED)
    private var subscription: Long? = null
    private var initialized = false
    private var closed = false

    init { playback.onThumbnailBound = library::refreshHistory }

    fun initialize() {
        if (initialized) return
        initialized = true
        runtime.launch {
            if (!settings.refreshCore()) return@launch
            subscription = core.subscribeEvents { incoming.trySend(it) }
            playback.loadPreferences()
            catalog.loadDrama()
            catalog.loadAnime(silent = true)
            library.refreshHistory()
            library.refreshFavorites()
            sourceSearch.loadPack(autoCheckUpdate = true)
            live.refreshAccounts()
            for (raw in incoming) {
                val event = try {
                    runtime.offMain { Json.parseToJsonElement(raw).asObject() }
                } catch (_: IllegalArgumentException) {
                    continue
                }
                routeEvent(event)
            }
        }
    }

    private fun routeEvent(event: JsonObject) {
        when (event.text("kind")) {
            "library_changed" -> if (event.text("collection") == "watch_history") library.refreshHistory() else library.refreshFavorites()
            "live_danmaku" -> live.acceptDanmaku(event)
            "lan_cast_command" -> cast.handleIncomingCastCommand(event)
            "search_input_accepted" -> cast.handleSearchInputAccepted(event)
        }
    }

    private fun reportError(error: CoreError) {
        if (closed) return
        errorTimer?.cancel()
        mutableError.value = error
        errorTimer = runtime.launch {
            delay(4_500)
            mutableError.compareAndSet(error, null)
        }
    }

    fun clearError() {
        errorTimer?.cancel()
        errorTimer = null
        mutableError.value = null
    }

    fun showToast(message: String, tone: String = "info", actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        if (closed) return
        toastTimer?.cancel()
        val shown = IrisToast(++toastId, message, tone, actionLabel, onAction)
        mutableToast.value = shown
        toastTimer = runtime.launch {
            delay(3_800)
            mutableToast.compareAndSet(shown, null)
        }
    }

    fun dismissToast() {
        toastTimer?.cancel()
        toastTimer = null
        mutableToast.value = null
    }

    override fun close() {
        if (closed) return
        closed = true
        clearError()
        dismissToast()
        sourceSearch.cancelSearch()
        library.cancelResume()
        iptv.cancelPendingSelection()
        subscription?.let(core::unsubscribeEvents)
        incoming.cancel()
        scope.cancel()
        controller?.release()
        core.close()
    }
}

class IrisAppViewModel(val container: IrisAppContainer) : ViewModel() {
    private val mutableSection = MutableStateFlow(IrisSection.DRAMA)
    val section = mutableSection.asStateFlow()
    val catalog get() = container.catalog
    val sourceSearch get() = container.sourceSearch
    val library get() = container.library
    val live get() = container.live
    val iptv get() = container.iptv
    val playback get() = container.playback
    val cast get() = container.cast
    val settings get() = container.settings

    init { container.initialize() }

    fun openSection(section: IrisSection, autoplayLive: Boolean = true) {
        val previous = mutableSection.value
        if (previous == IrisSection.LIVE && section != previous) live.stopRoom()
        if (previous == IrisSection.IPTV && section != previous) iptv.leave()
        mutableSection.value = section
        when (section) {
            IrisSection.DRAMA -> catalog.state.value.let {
                if (!it.loadingDrama && it.drama.isEmpty()) catalog.loadDrama()
            }
            IrisSection.ANIME -> catalog.state.value.let {
                if (!it.loadingAnime && it.anime.isEmpty() && it.calendar.isEmpty()) catalog.loadAnime()
            }
            IrisSection.LIVE -> live.state.value.let {
                if (!it.loadingRooms && it.rooms.isEmpty() && it.platforms.isEmpty()) live.loadHome(autoplay = autoplayLive)
            }
            IrisSection.IPTV -> iptv.state.value.let {
                if (!it.loading && it.sources.isEmpty() && it.snapshots.isEmpty()) iptv.load()
            }
        }
    }

    override fun onCleared() { container.close() }
}
