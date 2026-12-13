package app.irisoptic.uitv

import android.view.KeyEvent as NativeKey
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

private sealed interface TvPage {
    data class Search(val mode: SearchMode, val query: String) : TvPage
    data class Discover(val preset: String) : TvPage
    data object AnimeDiscover : TvPage
    data object LivePlatform : TvPage
    data class Catalog(val key: JsonObject, val isPerson: Boolean = false) : TvPage
    data object Library : TvPage
    data object Settings : TvPage
    data object Player : TvPage
}

private data class TvEntry(val id: String, val page: TvPage)

private class TvNavigation(
    val model: IrisAppViewModel,
    val savedPages: SaveableStateHolder,
    val focusEngine: TvFocusEngine,
) {
    private val stack = mutableStateListOf<TvEntry>()
    val entry get() = stack.lastOrNull()
    val depth get() = stack.size

    fun push(page: TvPage) {
        load(page)
        stack.add(TvEntry(nextTvRouteId(), page))
    }

    fun updateSearch(mode: SearchMode? = null, query: String? = null) {
        val current = entry ?: return
        val search = current.page as? TvPage.Search ?: return
        stack[stack.lastIndex] = current.copy(page = TvPage.Search(mode ?: search.mode, query ?: search.query))
    }

    fun pop(reload: Boolean = true) {
        if (stack.isEmpty()) return
        val removed = stack.removeAt(stack.lastIndex)
        focusEngine.memory.forget(removed.id)
        focusEngine.memory.forget("fullscreen:${removed.id}")
        focusEngine.scrollMemory.remove(removed.id)
        savedPages.removeState(removed.id)
        when (removed.page) {
            is TvPage.Search -> {
                model.cast.stopSearchInput()
                model.sourceSearch.cancelSearch()
                model.catalog.resetSearch()
            }
            TvPage.Player -> {
                model.library.cancelResume()
                model.playback.stop()
            }
            TvPage.AnimeDiscover -> if (reload) model.catalog.loadAnime()
            TvPage.Settings -> if (reload && model.section.value == IrisSection.DRAMA) model.catalog.loadDrama()
            else -> Unit
        }
        if (reload) {
            val top = entry?.page
            if (top is TvPage.Catalog) load(top)
            else if (top == null) ensureEmbeddedSectionPlayback(model.section.value)
        }
    }

    fun openSection(section: IrisSection) {
        if (section == model.section.value && stack.isEmpty()) return
        while (stack.isNotEmpty()) pop(reload = false)
        focusEngine.memory.forget(section.name)
        focusEngine.scrollMemory.remove(section.name)
        if (section != model.section.value) {
            model.playback.stop()
            model.openSection(section)
            if (section == IrisSection.LIVE) ensureEmbeddedSectionPlayback(section)
        } else {
            if (model.playback.state.value.scene == PlaybackScene.VOD) model.playback.stop()
            when (section) {
                IrisSection.DRAMA -> model.catalog.loadDrama()
                IrisSection.ANIME -> model.catalog.loadAnime()
                IrisSection.LIVE, IrisSection.IPTV -> ensureEmbeddedSectionPlayback(section)
            }
        }
    }

    fun openSearch(mode: SearchMode = model.section.value.searchMode(), query: String = "") {
        model.catalog.resetSearch()
        model.sourceSearch.cancelSearch()
        push(TvPage.Search(mode, query))
    }

    fun openCatalog(item: JsonObject) {
        val key = item.catalogKey()
        if (key.text("id").isNotBlank()) {
            val isPerson = key.text("kind") in setOf("person", "character")
            model.catalog.rememberDetailSeed(key, item)
            push(TvPage.Catalog(key, isPerson))
        }
    }

    fun openDiscover(section: IrisSection, preset: String) {
        if (section == IrisSection.ANIME || preset.equals("anime", ignoreCase = true)) {
            push(TvPage.AnimeDiscover)
        } else {
            push(TvPage.Discover(preset))
        }
    }

    fun resume(record: JsonObject) {
        model.sourceSearch.openDetail(record.mediaKey(), seed = record)
        model.library.resume(record)
        push(TvPage.Player)
    }

    private fun ensureEmbeddedSectionPlayback(section: IrisSection) {
        when (section) {
            IrisSection.LIVE -> if (model.playback.state.value.scene != PlaybackScene.LIVE && !model.live.state.value.loadingRooms) model.live.loadHome(autoplay = true)
            IrisSection.IPTV -> if (model.playback.state.value.scene != PlaybackScene.IPTV) model.iptv.load(restore = true)
            else -> Unit
        }
    }

    private fun load(page: TvPage?) {
        when (page) {
            is TvPage.Catalog -> model.catalog.openDetail(page.key)
            TvPage.Settings -> model.settings.refresh()
            TvPage.Library -> { model.library.refreshFavorites(); model.library.refreshHistory() }
            else -> Unit
        }
    }
}

private data class TvPlaybackShellState(
    val scene: PlaybackScene?,
    val fullscreen: Boolean,
    val requestId: Long,
    val target: JsonObject,
)

private fun PlaybackState.toTvShellState() = TvPlaybackShellState(
    scene = scene,
    fullscreen = fullscreen,
    requestId = coreState.number("requestId"),
    target = target,
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun IrisTvRoot(model: IrisAppViewModel) {
    val section by model.section.collectAsStateWithLifecycle()
    val settings by model.settings.state.collectAsStateWithLifecycle()
    val playbackFlow = remember(model) {
        model.playback.state.map { it.toTvShellState() }.distinctUntilChanged()
    }
    val initialPlayback = remember(model) { model.playback.state.value.toTvShellState() }
    val playback by playbackFlow.collectAsStateWithLifecycle(initialValue = initialPlayback)
    val source by model.sourceSearch.state.collectAsStateWithLifecycle()
    val live by model.live.state.collectAsStateWithLifecycle()
    val toast by model.container.toast.collectAsStateWithLifecycle()
    val savedPages = rememberSaveableStateHolder()
    val nav = remember(model, savedPages) { TvNavigation(model, savedPages, TvFocusEngine()) }
    val overlayHost = remember { TvOverlayHostState() }
    val page = nav.entry?.page
    val route = nav.entry?.id ?: section.name
    val receiver = playback.scene == PlaybackScene.RECEIVER
    val vod = page == TvPage.Player
    val liveFullscreen = playback.fullscreen && (playback.scene == PlaybackScene.LIVE || live.connecting)
    val iptvFullscreen = playback.fullscreen && playback.scene == PlaybackScene.IPTV
    val fullscreen = vod || liveFullscreen || iptvFullscreen
    val covered = receiver || fullscreen
    var vodPickerScope by remember { mutableStateOf<String?>(null) }
    val auth = source.auth.takeIf { !receiver }
    var dismissedFiles by remember(vod, playback.requestId) { mutableStateOf(false) }
    val files = source.files.takeIf { vod && !receiver && !dismissedFiles && source.selection == playback.target }.orEmpty()
    val hasOverlay = overlayHost.hasOverlay || vodPickerScope != null || auth != null || live.qr != null || files.isNotEmpty()
    val view = LocalView.current

    fun cancelAuth() {
        model.sourceSearch.cancelAuth()
        if (vod) nav.pop()
    }
    fun exitFullscreen() {
        when {
            vod -> nav.pop()
            page is TvPage.LivePlatform -> {
                model.playback.setFullscreen(false)
                model.live.stopRoom()
            }
            else -> model.playback.setFullscreen(false)
        }
    }
    fun exitReceiver() {
        model.playback.stop()
        model.cast.publishReceiverFeedback()
    }
    fun back() {
        view.playTvSound(settings.soundFxEnabled, TvSoundKind.BACK)
        when {
            overlayHost.dismissTop() -> Unit
            auth != null -> cancelAuth()
            live.qr != null -> model.live.cancelQrLogin()
            vodPickerScope != null -> vodPickerScope = null
            files.isNotEmpty() -> dismissedFiles = true
            receiver -> exitReceiver()
            fullscreen -> exitFullscreen()
            nav.depth > 0 -> nav.pop()
            section != IrisSection.DRAMA -> nav.openSection(IrisSection.DRAMA)
        }
    }

    BackHandler(enabled = covered || nav.depth > 0 || section != IrisSection.DRAMA || hasOverlay, onBack = ::back)

    val engine = nav.focusEngine
    val focus = remember(route, engine) { TvFocusScope(route, engine.memory, null, engine.railMemory) }
    val dock = remember(engine) { TvFocusScope("dock", engine.memory, section) }
    var dockFocused by remember { mutableStateOf(false) }
    var ambient by remember(route) { mutableStateOf<String?>(null) }
    var deepScroll by remember(route) { mutableStateOf(false) }

    LaunchedEffect(route, covered, hasOverlay) {
        if (covered || hasOverlay) return@LaunchedEffect
        val shouldFocusStage = page != null || !dockFocused
        if (shouldFocusStage && focus.current == null && focus.pending == null) {
            snapshotFlow { focus.firstTarget() }.filterNotNull().first()
            if (focus.current == null && focus.pending == null && (page != null || !dockFocused)) {
                focus.requestRestoreOrFirst()
            }
        }
    }

    val isStudio = page is TvPage.Search || page is TvPage.Library || page is TvPage.Settings ||
        page is TvPage.Discover || page is TvPage.AnimeDiscover || page is TvPage.LivePlatform ||
        (page == null && (section == IrisSection.LIVE || section == IrisSection.IPTV))
    val activeUtility = when (page) {
        is TvPage.Search -> "dock-search"
        TvPage.Library -> "dock-library"
        TvPage.Settings -> "dock-settings"
        else -> null
    }

    IrisTheme(darkTheme = settings.darkTheme, realm = section.tvRealm(), reducedMotion = settings.reducedMotion) {
        CompositionLocalProvider(
            LocalTvFocusEngine provides engine,
            LocalTvSoundEffects provides settings.soundFxEnabled,
            LocalTvAmbient provides { ambient = it },
            LocalTvDeepScroll provides { deepScroll = it },
            LocalTvFocus provides focus,
            LocalTvOverlayHost provides overlayHost,
            LocalContentColor provides IrisTheme.tokens.textPrimary,
        ) {
            val shortcutModifier = Modifier.onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == NativeKey.ACTION_DOWN && native.keyCode == NativeKey.KEYCODE_U) {
                    val action = toast?.onAction
                    if (action != null) {
                        model.container.dismissToast()
                        action()
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
            Box(Modifier.fillMaxSize().then(shortcutModifier)) {
                // L1 (z=0): Ambient Backdrop
                IrisAmbientBackdrop(
                    imageUrl = irisUpgradeTmdbImageUrl(ambient),
                    realm = section.tvRealm(),
                    isDeepScroll = deepScroll,
                    modifier = Modifier.zIndex(0f),
                    isStudioView = isStudio,
                    highRes = true,
                )

                // L2 + L3: Stage (z=10) & Top Floating Dock (z=30)
                val inputScope = if (dockFocused) dock else focus
                val stageDockInput = tvDirectionalInput(
                    scope = inputScope,
                    engine = engine,
                    afterMove = { direction, moved ->
                        if (inputScope === focus && direction == TvDirection.UP && !moved) {
                            focus.requestScrollToTop()
                            dock.request(activeUtility ?: section)
                            true
                        } else moved
                    },
                    dockTransfer = { direction ->
                        if (dockFocused && direction == TvDirection.DOWN) focus.requestRestoreOrFirst() else false
                    },
                )
                Box(Modifier.fillMaxSize().then(stageDockInput)) {
                    if (!covered) {
                        TvStage(
                            nav = nav,
                            page = page,
                            section = section,
                            route = route,
                            settings = settings,
                            hasOverlay = hasOverlay,
                            openVodPicker = { item ->
                                model.sourceSearch.openDetail(item.mediaKey(), seed = item)
                                vodPickerScope = item.text("historyScope").ifBlank {
                                    if (section == IrisSection.ANIME) "anime" else "drama"
                                }
                            },
                        )
                    }
                    CompositionLocalProvider(LocalTvFocus provides dock) {
                        TvDock(
                            section = section,
                            visible = !covered,
                            onTab = nav::openSection,
                            search = { nav.openSearch() },
                            library = { nav.push(TvPage.Library) },
                            settings = { nav.push(TvPage.Settings) },
                            modifier = Modifier
                                .zIndex(30f)
                                .onFocusChanged { dockFocused = it.hasFocus }
                                .focusProperties { canFocus = !hasOverlay }
                                .focusGroup(),
                            isHomeRoute = page == null,
                            activeUtility = activeUtility,
                            deepScroll = deepScroll,
                            forceDark = page == null && (section == IrisSection.LIVE || section == IrisSection.IPTV) && !deepScroll,
                        )
                    }
                }

                // L4 (z=60): Fullscreen Cinema Player
                val playerFocus = if (fullscreen && !receiver) rememberTvFocusTrap("fullscreen:$route", "player") else null
                if (playerFocus != null) {
                    IrisTheme(darkTheme = true, realm = section.tvRealm(), reducedMotion = settings.reducedMotion) {
                        CompositionLocalProvider(
                            LocalTvFocus provides playerFocus,
                            LocalTvOverPlayer provides true,
                            LocalContentColor provides IrisTheme.tokens.textPrimary,
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .zIndex(60f)
                                    .focusProperties { canFocus = !hasOverlay; exit = { FocusRequester.Cancel } }
                                    .focusGroup(),
                            ) {
                                TvPlayerScreen(
                                    model = model,
                                    fullscreen = true,
                                    hasExternalOverlay = auth != null || live.qr != null || files.isNotEmpty() || vodPickerScope != null,
                                    onExit = ::exitFullscreen,
                                )
                            }
                        }
                    }
                }

                // L5 (z=80): In-Tree Overlay Host (Modals, Drawers, Lightbox, Pan Auth, Live Login)
                CompositionLocalProvider(LocalTvFocus provides (playerFocus ?: focus)) {
                    Box(Modifier.fillMaxSize().zIndex(80f)) {
                        overlayHost.active.forEach { entry ->
                            key(entry.id) {
                                TvOverlayScrim(entry.overPlayer || fullscreen, entry.onDismiss, entry.content)
                            }
                        }
                        CompositionLocalProvider(LocalTvOverlayHost provides null, LocalTvOverPlayer provides fullscreen) {
                            vodPickerScope?.let { pickerScope ->
                                TvVodPickerDrawer(
                                    model = model,
                                    scope = pickerScope,
                                    onDismiss = { vodPickerScope = null },
                                    onPlayStarted = {
                                        vodPickerScope = null
                                        nav.push(TvPage.Player)
                                    },
                                )
                            }
                            auth?.let { TvPanAuthDialog(it, model.sourceSearch::startAuth, model.sourceSearch::confirmAuth, ::cancelAuth) }
                            live.qr?.let { TvLiveLogin(it, model.live) }
                            if (files.isNotEmpty() && auth == null) {
                                TvPanFileDialog(model.sourceSearch, files) { dismissedFiles = true }
                            }
                        }
                    }
                }

                // L6 (z=90): Independent Cast Receiver Takeover
                if (receiver) {
                    Box(Modifier.fillMaxSize().zIndex(90f).background(Color.Black)) {
                        TvVideoSurface(model)
                        TvCastTakeover(model, onExit = ::exitReceiver)
                    }
                }

                // L7 (z=95): Top-Right Floating Toast (isolated from stage focus scope)
                CompositionLocalProvider(LocalTvFocus provides null) {
                    TvGlobalToast(model, Modifier.align(Alignment.TopEnd).padding(top = 96.dp, end = 56.dp).zIndex(95f))
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvStage(
    nav: TvNavigation,
    page: TvPage?,
    section: IrisSection,
    route: String,
    settings: SettingsState,
    hasOverlay: Boolean,
    openVodPicker: (JsonObject) -> Unit,
) {
    val model = nav.model
    val error by model.container.error.collectAsStateWithLifecycle()
    nav.savedPages.SaveableStateProvider(route) {
        Box(
            Modifier
                .fillMaxSize()
                .zIndex(10f)
                .focusProperties { canFocus = !hasOverlay }
                .focusGroup(),
        ) {
            val find = { title: String -> nav.openSearch(SearchMode.SOURCES, title) }
            val openSettings = { nav.push(TvPage.Settings) }
            val openDiscover = { preset: String -> nav.openDiscover(section, preset) }
            when (page) {
                null -> when (section) {
                    IrisSection.DRAMA, IrisSection.ANIME ->
                        TvDramaAnimeScreen(model, section, nav::openCatalog, find, openDiscover, nav::resume, openSettings)
                    IrisSection.LIVE -> TvLiveScreen(model) { nav.push(TvPage.LivePlatform) }
                    IrisSection.IPTV -> TvIptvScreen(model)
                }
                is TvPage.Discover -> TvDiscoverScreen(model, page.preset, nav::openCatalog)
                TvPage.AnimeDiscover -> TvAnimeDiscoverScreen(model, nav::openCatalog)
                TvPage.LivePlatform -> TvLivePlatformScreen(model)
                is TvPage.Search -> TvSearchScreen(
                    model = model,
                    mode = page.mode,
                    query = page.query,
                    onMode = { nav.updateSearch(mode = it) },
                    onQuery = { nav.updateSearch(query = it) },
                    openCatalog = nav::openCatalog,
                    openVodPicker = openVodPicker,
                )
                is TvPage.Catalog -> TvCatalogDetail(model, nav::openCatalog, find, isPersonPage = page.isPerson, key = page.key)
                TvPage.Library -> TvLibraryScreen(model, nav::openCatalog, openVodPicker, find, nav::resume)
                TvPage.Settings -> TvSettingsScreen(model)
                TvPage.Player -> Unit
            }
            (settings.coreError ?: error?.message)?.let { message ->
                IrisToastBanner(
                    message = message,
                    tone = IrisStatusTone.Error,
                    onDismiss = model.container::clearError,
                    modifier = Modifier.align(Alignment.TopStart).padding(top = 92.dp, start = 56.dp, end = 56.dp).zIndex(2f),
                )
            }
        }
    }
}

private fun IrisSection.searchMode() = when (this) {
    IrisSection.DRAMA -> SearchMode.TMDB
    IrisSection.ANIME -> SearchMode.BANGUMI
    else -> SearchMode.SOURCES
}
