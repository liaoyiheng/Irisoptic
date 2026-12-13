package app.irisoptic.uimobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.irisoptic.corebridge.*
import app.irisoptic.designsystem.*
import app.irisoptic.featurestate.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private data class MobileRootSettings(
    val darkTheme: Boolean,
    val reducedMotion: Boolean,
    val coreReady: Boolean?,
    val coreError: String?,
)

private fun SettingsState.mobileRootSettings() = MobileRootSettings(darkTheme, reducedMotion, coreReady, coreError)

@Composable
fun IrisMobileRoot(model: IrisAppViewModel) {
    val section by model.section.collectAsStateWithLifecycle()
    val settings by remember(model) { model.settings.state.map { it.mobileRootSettings() }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(model.settings.state.value.mobileRootSettings())
    val remoteVisible by remember(model) { model.cast.state.map { it.remoteVisible }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(model.cast.state.value.remoteVisible)
    val playbackRoute by remember(model) { model.playback.state.map { it.fullscreen to it.scene }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(model.playback.state.value.let { it.fullscreen to it.scene })
    val historyScope = rememberCoroutineScope()
    val pendingHistory = remember { mutableStateMapOf<String, Unit>() }
    val searchState = rememberSaveable { mutableStateOf(arrayListOf("", "")) }
    val routeStack = rememberSaveable { mutableStateOf(ArrayList<String>()) }
    val vodPickerState = rememberSaveable { mutableStateOf(false) }
    val transitionState = remember { mutableStateOf(MobileRouteTransition.TAB) }
    val holder = rememberSaveableStateHolder()
    val realm = section.mobileRealm()
    val navigation = remember(model) {
        MobileNavigation(model, routeStack, searchState, vodPickerState, transitionState)
    }
    val route = navigation.route
    val openFile = rememberMobileFilePicker(model) { navigation.push("player") }
    LaunchedEffect(section, route) { navigation.load() }
    BackHandler(navigation.vodPickerOpen || remoteVisible || playbackRoute.first || route != null) {
        navigation.back()
    }
    val historyRemoval = MobileHistoryRemoval(pendingHistory) { record ->
        val key = record.mobileKey()
        if (pendingHistory.put(key, Unit) == null) {
            model.container.showToast("已移除观看记录", actionLabel = "撤销") { pendingHistory.remove(key) }
            historyScope.launch {
                delay(4_000)
                if (pendingHistory.remove(key) != null) model.library.removeHistory(MediaKey.fromJson(record.child("mediaKey")))
            }
        }
    }
    val isFullscreen = playbackRoute.first && playbackRoute.second != null
    CompositionLocalProvider(
        LocalMobileHistoryRemoval provides historyRemoval,
        LocalMobileFullscreenActive provides isFullscreen,
    ) {
        IrisTheme(darkTheme = settings.darkTheme, realm = realm, reducedMotion = settings.reducedMotion) {
            Box(Modifier.fillMaxSize().background(IrisTheme.tokens.canvas)) {
                if (settings.coreReady != true) {
                    IrisLoadingState(Modifier.align(Alignment.Center), settings.coreError ?: "正在启动 Irisoptic")
                } else {
                    MobileShell(model, section, navigation, holder, openFile)
                    if (playbackRoute.first && playbackRoute.second != null) {
                        Box(Modifier.fillMaxSize().background(IrisTheme.tokens.playerBg)) {
                            MobilePlayerScreen(model, fullscreen = true, onExit = navigation::back)
                        }
                    }
                    if (navigation.vodPickerOpen) {
                        MobileVodPickerSheet(
                            model = model,
                            scope = if (section == IrisSection.ANIME) "anime" else "drama",
                            onDismiss = { navigation.vodPickerOpen = false },
                            onPlayStarted = {
                                navigation.vodPickerOpen = false
                                navigation.push("player")
                            },
                        )
                    }
                    if (remoteVisible) MobileCastRemoteHost(model, navigation)
                }
                MobileSourceAuthHost(model.sourceSearch)
                MobileLiveLogin(model.live)
                MobileGlobalFeedback(model, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp))
            }
        }
    }
}

@Composable
private fun MobileCastRemoteHost(model: IrisAppViewModel, navigation: MobileNavigation) {
    MobileCastRemoteSheet(
        cast = model.cast,
        playback = model.playback,
        onDismiss = model.cast::leaveRemote,
        onTransfer = {
            model.cast.transferBack {
                model.cast.leaveRemote()
                if (model.playback.state.value.scene == PlaybackScene.VOD) navigation.push("player")
            }
        },
        onEnd = {
            model.cast.end {
                model.cast.leaveRemote()
                if (navigation.route == "player") navigation.pop()
            }
        },
    )
}

@Composable
private fun MobileSourceAuthHost(presenter: SourceSearchPresenter) {
    val auth by remember(presenter) { presenter.state.map { it.auth }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(presenter.state.value.auth)
    auth?.let { MobilePanAuthDialog(it, presenter::startAuth, presenter::confirmAuth, presenter::cancelAuth) }
}

@Composable
private fun MobileLiveLogin(presenter: LivePresenter) {
    val qr by remember(presenter) { presenter.state.map { it.qr }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(presenter.state.value.qr)
    qr?.let { MobileLiveQrDialog(it, presenter) }
}

internal class MobileHistoryRemoval(val pending: Map<String, Unit>, val remove: (JsonObject) -> Unit)
internal val LocalMobileHistoryRemoval = staticCompositionLocalOf { MobileHistoryRemoval(emptyMap()) {} }
internal val LocalMobileFullscreenActive = staticCompositionLocalOf { false }

private data class MobileNavTarget(val section: IrisSection, val route: String?)

@Composable
private fun MobileShell(
    model: IrisAppViewModel,
    section: IrisSection,
    navigation: MobileNavigation,
    holder: SaveableStateHolder,
    openFile: () -> Unit,
) {
    val darkTheme by remember(model) { model.settings.state.map { it.darkTheme }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(model.settings.state.value.darkTheme)
    val route = navigation.route
    val routeKind = route?.substringBefore(':')
    val studioView = routeKind in setOf("search", "library", "settings", "pan-manager", "discover", "anime-discover", "live-room", "live-platform") ||
        (routeKind == null && section in setOf(IrisSection.LIVE, IrisSection.IPTV))
    val ambient = remember(section, route) { MobileAmbientState() }
    val handleSearch = { navigation.openSearch(section.defaultSearch()) }
    val density = LocalDensity.current
    val reducedMotion = IrisTheme.reducedMotion
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tablet = isMobileTablet(maxWidth.value)
        val dock = !tablet && route != "player" && route != "live-room"
        MobileAmbientLayer(ambient, studioView)
        CompositionLocalProvider(LocalMobileTablet provides tablet, LocalMobileAmbient provides ambient) {
            Row(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()) {
                if (tablet) {
                    MobileRail(section, route, navigation::selectSection, { navigation.openToolSearch(section.defaultSearch()) }, navigation::openTool)
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    MobileHeader(
                        section,
                        route,
                        tablet,
                        navigation::back,
                        handleSearch,
                        openFile,
                        navigation::push,
                        darkTheme,
                    ) { model.settings.setDarkTheme(!darkTheme) }
                    AnimatedContent(
                        targetState = MobileNavTarget(section, route),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = {
                            if (reducedMotion) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                when (navigation.transition) {
                                    MobileRouteTransition.PUSH -> (slideInHorizontally(tween(260, easing = EaseLiquid)) {
                                        with(density) { 22.dp.roundToPx() }
                                    } + fadeIn(tween(260, easing = EaseLiquid))) togetherWith fadeOut(tween(180, easing = EaseLiquid))
                                    MobileRouteTransition.POP -> (slideInHorizontally(tween(240, easing = EaseLiquid)) {
                                        with(density) { (-20).dp.roundToPx() }
                                    } + fadeIn(tween(240, easing = EaseLiquid))) togetherWith fadeOut(tween(160, easing = EaseLiquid))
                                    MobileRouteTransition.TAB -> (slideInVertically(tween(220, easing = EaseLiquid)) {
                                        with(density) { 8.dp.roundToPx() }
                                    } + fadeIn(tween(220, easing = EaseLiquid))) togetherWith fadeOut(tween(150, easing = EaseLiquid))
                                }
                            }
                        },
                        contentKey = { "${it.section.name}:${it.route ?: "home"}" },
                        label = "mobile route",
                    ) { target ->
                        holder.SaveableStateProvider("${target.section.name}:${target.route ?: "home"}") {
                            MobileRoute(model, target.section, target.route, navigation, openFile)
                        }
                    }
                }
            }
            MobileDock(
                model.cast,
                section,
                route,
                dock,
                tablet,
                handleSearch,
                navigation::selectSection,
                Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun MobileAmbientLayer(ambient: MobileAmbientState, studio: Boolean) {
    IrisAmbientBackdrop(ambient.image, IrisTheme.realm, ambient.deepScroll, isStudioView = studio)
}

@Composable
private fun MobileRoute(
    model: IrisAppViewModel,
    section: IrisSection,
    route: String?,
    nav: MobileNavigation,
    openFile: () -> Unit,
) {
    when {
        route == "search" -> MobileSearchAndSourceScreen(
            model,
            nav.searchMode,
            nav.query,
            { nav.searchMode = it },
            { nav.query = it },
            nav::openCatalog,
            nav::openVodPicker,
        )
        route == "library" || route?.startsWith("library:") == true -> {
            val initialTab = route.substringAfter("library:", "0").toIntOrNull()?.coerceIn(0, 2) ?: 0
            MobileLibraryScreen(
                model,
                initialTab,
                nav::openCatalog,
                nav::openVodPicker,
                nav::resume,
                reSearch = { title -> nav.openSearch(SearchMode.SOURCES, title) },
            )
        }
        route == "settings" -> MobileSettingsScreen(model, openFile) { nav.push("pan-manager") }
        route == "pan-manager" -> MobilePanManagerScreen(model)
        route == "player" -> MobilePlayerScreen(model, onExit = nav::back)
        route == "discover" || route?.startsWith("discover:") == true -> {
            val preset = if (route == "discover") "" else route.substringAfter("discover:")
            MobileDiscoverScreen(model, preset, nav::openCatalog)
        }
        route == "anime-discover" -> MobileAnimeDiscoverScreen(model, nav::openCatalog)
        route?.startsWith("catalog:") == true || route?.startsWith("person:") == true -> {
            val key = remember(route) { Json.parseToJsonElement(route.substringAfter(':')).asObject() }
            MobileCatalogDetail(model, key, nav.catalogSeed(key), nav::openCatalog) { title ->
                model.catalog.rememberContinuation(route, title)
                nav.openSearch(SearchMode.SOURCES, title)
            }
        }
        route == "live-room" || route == "live-platform" || section == IrisSection.LIVE -> {
            MobileLiveScreen(
                model,
                route == "live-room",
                route == "live-platform",
                { nav.push("live-room") },
                { nav.push("live-platform") },
                nav::back,
            )
        }
        section == IrisSection.DRAMA -> MobileDramaScreen(
            model,
            nav::openCatalog,
            { nav.push("settings") },
            nav::resume,
            { nav.openSearch(SearchMode.SOURCES, it) },
            { nav.push("library:2") },
            { preset -> nav.push(if (preset.isBlank()) "discover" else "discover:$preset") },
            openFile,
        )
        section == IrisSection.ANIME -> MobileAnimeScreen(
            model,
            nav::openCatalog,
            nav::resume,
            { nav.openSearch(SearchMode.SOURCES, it) },
            { nav.push("anime-discover") },
        )
        section == IrisSection.IPTV -> MobileIptvScreen(model)
    }
}

private class MobileNavigation(
    private val model: IrisAppViewModel,
    private val stackState: MutableState<ArrayList<String>>,
    private val search: MutableState<ArrayList<String>>,
    private val vodPickerState: MutableState<Boolean>,
    private val transitionState: MutableState<MobileRouteTransition>,
) {
    private val section get() = model.section.value
    private val stack: List<String> get() = stackState.value
    private fun update(next: List<String>) { stackState.value = ArrayList(next) }
    val route get() = stack.lastOrNull()
    var vodPickerOpen by vodPickerState
    private var latestCatalogSeed by mutableStateOf<Pair<JsonObject, JsonObject>?>(null)
    fun catalogSeed(key: JsonObject) = latestCatalogSeed?.takeIf { it.first == key }?.second
    val transition get() = transitionState.value
    var searchMode: SearchMode
        get() = search.value.getOrNull(0)?.takeIf(String::isNotBlank)?.let(SearchMode::valueOf) ?: section.defaultSearch()
        set(value) { search.value = arrayListOf(value.name, query) }
    var query: String
        get() = search.value.getOrNull(1).orEmpty()
        set(value) { search.value = arrayListOf(searchMode.name, value) }

    fun selectSection(next: IrisSection) {
        vodPickerOpen = false
        if (next == section && route == null) return
        cleanupRoute(route)
        transitionState.value = MobileRouteTransition.TAB
        update(emptyList())
        if (next != section) model.openSection(next, autoplayLive = false)
    }

    fun push(nextRoute: String) {
        if (route != nextRoute) {
            transitionState.value = MobileRouteTransition.PUSH
            update(stack + nextRoute)
        }
    }

    fun pop() {
        transitionState.value = MobileRouteTransition.POP
        update(stack.dropLast(1))
    }

    fun openCatalog(entry: JsonObject) {
        val nestedKey = entry.child("key")
        val key = nestedKey.takeIf { it.isNotEmpty() } ?: entry
        if (key.isEmpty()) return
        if (nestedKey.isNotEmpty()) {
            model.catalog.rememberDetailSeed(key, entry)
            latestCatalogSeed = key to entry
        }
        val kind = key.text("kind").lowercase()
        val prefix = if (kind == "person" || kind == "character") "person" else "catalog"
        push("$prefix:$key")
    }

    fun openVodPicker(card: JsonObject) {
        val mediaJson = card.child("mediaKey").takeIf { it.isNotEmpty() } ?: card
        if (mediaJson.isEmpty()) return
        model.sourceSearch.openDetail(MediaKey.fromJson(mediaJson), seed = card)
        vodPickerOpen = true
    }

    fun resume(record: JsonObject) {
        vodPickerOpen = false
        val key = record.child("mediaKey")
        if (key.isNotEmpty()) model.sourceSearch.openDetail(MediaKey.fromJson(key), seed = record)
        model.library.resume(record)
        push("player")
    }

    fun load() {
        when (route?.substringBefore(':')) {
            "library" -> {
                model.library.refreshHistory()
                model.library.refreshFavorites()
            }
            "settings" -> {
                model.settings.refresh()
                model.live.loadAccounts()
                model.iptv.load(false)
                model.sourceSearch.loadPack()
            }
            "pan-manager" -> model.settings.refresh()
            "catalog", "person" -> model.catalog.openDetail(routeKey())
        }
    }

    fun back() {
        if (vodPickerOpen) {
            vodPickerOpen = false
            return
        }
        when (mobileBackAction(model.cast.state.value.remoteVisible, model.playback.state.value.fullscreen, route != null)) {
            MobileBackAction.LEAVE_CAST -> model.cast.leaveRemote()
            MobileBackAction.EXIT_FULLSCREEN -> model.playback.setFullscreen(false)
            MobileBackAction.POP_ROUTE -> leaveRoute()
            MobileBackAction.NONE -> Unit
        }
    }

    private fun leaveRoute() {
        if (route == "search") {
            model.sourceSearch.cancelSearch()
            val continuation = model.catalog.takeContinuation()
            if (continuation?.origin == "search" && continuation.mode != SearchMode.SOURCES) {
                searchMode = continuation.mode
                query = continuation.rawQuery
                model.catalog.search(continuation.mode, continuation.rawQuery)
                return
            }
        } else {
            cleanupRoute(route)
        }
        pop()
    }

    private fun cleanupRoute(active: String?) {
        when (active) {
            "search" -> {
                model.sourceSearch.cancelSearch()
                model.catalog.takeContinuation()
            }
            "player" -> if (!model.cast.state.value.remoteActive) model.playback.stop()
            "live-room" -> model.live.stopRoom()
        }
    }

    fun openTool(toolRoute: String) {
        vodPickerOpen = false
        val currentKind = route?.substringBefore(':')
        val targetKind = toolRoute.substringBefore(':')
        if (currentKind == targetKind || (targetKind == "settings" && currentKind == "pan-manager")) return
        cleanupRoute(route)
        transitionState.value = MobileRouteTransition.PUSH
        val base = stack.takeWhile { !isMobileUtilityRoute(it) }
        update(base + toolRoute)
    }

    fun openToolSearch(mode: SearchMode) {
        if (route == "search") return
        openSearch(mode, "")
    }

    fun openSearch(mode: SearchMode, text: String = "") {
        if (route == "search" && text.isBlank()) return
        model.catalog.resetSearch()
        model.sourceSearch.cancelSearch()
        searchMode = mode
        query = text
        val base = if (isMobileUtilityRoute(route)) stack.takeWhile { !isMobileUtilityRoute(it) } else stack
        transitionState.value = MobileRouteTransition.PUSH
        update(base + "search")
        if (text.isNotBlank() && mode == SearchMode.SOURCES) {
            model.sourceSearch.search(text)
            model.catalog.unifiedSearch(text)
        }
    }

    private fun routeKey() = Json.parseToJsonElement(checkNotNull(route).substringAfter(':')).asObject()
}

private fun IrisSection.defaultSearch() = when (this) {
    IrisSection.DRAMA -> SearchMode.TMDB
    IrisSection.ANIME -> SearchMode.BANGUMI
    else -> SearchMode.SOURCES
}
