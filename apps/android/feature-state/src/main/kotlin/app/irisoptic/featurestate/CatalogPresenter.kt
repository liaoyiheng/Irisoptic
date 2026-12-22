package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

class CatalogPresenter internal constructor(private val runtime: FeatureRuntime) {
    private val mutable = MutableStateFlow(CatalogState())
    val state = mutable.asStateFlow()
    private var dramaJob: Job? = null
    private val anime = CatalogFlight()
    private val calendar = CatalogFlight()
    private val person = CatalogFlight()
    private val search = CatalogFlight()
    private val unified = CatalogFlight()
    private val suggest = CatalogFlight()
    private var detailJob: Job? = null
    private var lastDetailKey: JsonObject? = null
    private val seedCache = LinkedHashMap<String, JsonObject>()
    private val discover = CatalogFlight()
    private var dramaGen = 0L
    private var animeGen = 0L
    private var calendarGen = 0L
    private var personGen = 0L
    private var discoverGen = 0L
    private var detailGen = 0L
    private var searchGen = 0L
    private var suggestGen = 0L
    private var unifiedGen = 0L
    private enum class RequestSlot { COLLECTION, EPISODE }
    private val extensionJobs = mutableMapOf<RequestSlot, CatalogFlight>()
    private val artwork = CatalogArtwork(runtime, mutable)
    private val searchHistoryLock = Mutex()

    private val shelves = CatalogShelves(runtime, mutable)
    private var animeActivated = false

    fun loadMovieShelves(page: Int = 1) = shelves.loadMovieShelves(page)
    fun loadTvShelves(page: Int = 1) = shelves.loadTvShelves(page)
    fun loadTmdbShelf(kind: String, page: Int = 1) = shelves.loadTmdbShelf(kind, page)

    @Suppress("UNUSED_PARAMETER")
    fun invalidateForConfigChange(provider: String? = null) {
        // Both providers contribute to unified results and cross-linked artwork.
        dramaGen++
        animeGen++
        calendarGen++
        personGen++
        discoverGen++
        detailGen++
        resetSearch()
        dramaJob?.cancel()
        detailJob?.cancel()
        (extensionJobs.values + listOf(anime, calendar, person, discover)).forEach { it.job?.cancel() }
        extensionJobs.clear()
        artwork.reset()
        lastDetailKey = null
        seedCache.clear()
        mutable.update {
            CatalogState(configRevision = it.configRevision + 1, searchHistory = it.searchHistory,
                pendingContinuation = it.pendingContinuation, tmdbKeyMissing = it.tmdbKeyMissing)
        }
        loadDrama()
        shelves.reload()
        if (animeActivated) loadAnime(forceRefresh = true)
    }

    fun detailFor(provider: String, kind: String, id: String): JsonObject? = state.value.detailFor(provider, kind, id)

    fun episodeFor(tvId: Long, seasonNumber: Int, episodeNumber: Int): JsonObject? =
        state.value.episodeFor(tvId, seasonNumber, episodeNumber)

    fun personFor(provider: String, kind: String, id: String): JsonObject? = state.value.personFor(provider, kind, id)

    fun openTmdbPerson(id: Long) = openPerson("tmdb", "person", id.toString())

    fun openPerson(provider: String, kind: String, id: String) {
        val key = catalogKeyId(provider, kind, id)
        if (person.active(key)) return
        val gen = ++personGen
        person.job?.cancel()
        val cached = state.value.tmdbPersonCache[key]
        mutable.update { it.copy(tmdbPerson = cached) }
        if (cached != null) return
        person.launch(runtime, key) {
            val result = when (provider.lowercase() to kind.lowercase()) {
                "tmdb" to "person" -> runtime.gateway.tmdbPerson(id.toLongOrNull() ?: return@launch)
                "bangumi" to "person", "bangumi" to "character" -> runtime.gateway.callJson(
                    "catalog.bangumi_detail", obj("id" to id, "kind" to kind.lowercase()).toString(),
                )
                else -> return@launch
            }
            if (gen != personGen) return@launch
            val person = runtime.extensionPayload(result) as? JsonObject ?: return@launch
            mutable.update { it.copy(tmdbPerson = person, tmdbPersonCache = it.tmdbPersonCache.withCachedDetail(key, person, 32)) }
        }
    }

    fun openTmdbCollection(id: Long) {
        loadLatest(RequestSlot.COLLECTION, id) {
            mutable.update { it.copy(tmdbCollection = null) }
            val result = runtime.extensionPayload(runtime.gateway.tmdbCollection(id)) as? JsonObject
            mutable.update { it.copy(tmdbCollection = result) }
        }
    }

    fun openTmdbEpisode(id: Long, seasonNumber: Int, episodeNumber: Int) {
        val key = episodeKeyId(id, seasonNumber, episodeNumber)
        val cached = state.value.tmdbEpisodeCache[key]
        mutable.update { it.copy(tmdbEpisode = cached) }
        loadLatest(RequestSlot.EPISODE, key) {
            if (cached != null) return@loadLatest
            val result = runtime.gateway.tmdbEpisode(id, seasonNumber, episodeNumber)
            val episode = runtime.extensionPayload(result) as? JsonObject ?: return@loadLatest
            mutable.update { it.copy(tmdbEpisode = episode, tmdbEpisodeCache = it.tmdbEpisodeCache.withCachedDetail(key, episode, 48)) }
        }
    }

    fun loadBangumiArt(subjectId: Long, includeEpisodeStills: Boolean = false) {
        artwork.load(subjectId, includeEpisodeStills)
    }

    fun loadBangumiArtBatch(subjectIds: List<Long>, includeEpisodeStills: Boolean = false) {
        artwork.batch(subjectIds, includeEpisodeStills)
    }

    private fun loadLatest(slot: RequestSlot, key: Any, block: suspend () -> Unit) {
        val flight = extensionJobs.getOrPut(slot) { CatalogFlight() }
        if (flight.active(key)) return
        flight.job?.cancel()
        flight.launch(runtime, key, block)
    }

    fun refreshSearchHistory(limit: Int? = null) {
        runtime.launch { searchHistoryLock.withLock { loadSearchHistory(limit) } }
    }

    fun addSearchHistory(keyword: String) { changeSearchHistory { this.addSearchHistory(keyword) } }
    fun removeSearchHistory(keyword: String) { changeSearchHistory { this.removeSearchHistory(keyword) } }
    fun clearSearchHistory() { changeSearchHistory { this.clearSearchHistory() } }

    private fun changeSearchHistory(write: suspend IrisCoreGateway.() -> CoreCallResult) {
        runtime.launch {
            searchHistoryLock.withLock {
                runtime.extensionPayload(runtime.gateway.write()) ?: return@withLock
                loadSearchHistory()
            }
        }
    }

    private suspend fun loadSearchHistory(limit: Int? = null) {
        val response = runtime.extensionPayload(runtime.gateway.searchHistory(limit)) as? JsonObject ?: return
        mutable.update { it.copy(searchHistory = response.items("items")) }
    }

    fun loadDrama() {
        if (dramaJob?.isActive == true) return
        val gen = ++dramaGen
        mutable.update { it.copy(loadingDrama = true) }
        dramaJob = runtime.launch {
            try {
                val config = runtime.request("catalog.get_tmdb_config") ?: return@launch
                if (gen != dramaGen) return@launch
                val configured = config.bool("configured")
                mutable.update { it.copy(tmdbKeyMissing = !configured) }
                if (configured) {
                    val response = runtime.request("catalog.tmdb_home") ?: return@launch
                    if (gen == dramaGen) mutable.update { it.copy(drama = response.items("items")) }
                }
            } finally {
                if (gen == dramaGen) mutable.update { it.copy(loadingDrama = false) }
            }
        }
    }

    fun loadAnime(silent: Boolean = false, forceRefresh: Boolean = false) {
        animeActivated = true
        val key = silent to forceRefresh
        if (anime.active(key) || (calendar.active(key) && anime.matches(key))) return
        val calendarParams = if (forceRefresh) obj("forceRefresh" to true) else obj()
        val browseParams = obj("sort" to "rank", "offset" to 0, "limit" to 20) + calendarParams
        if (!calendar.active(key)) loadCalendar(key, calendarParams, silent)
        loadAnimeBrowse(key) {
            val browseGen = animeGen
            runtime.request("catalog.bangumi_browse", JsonObject(browseParams)) {
                if (!silent && browseGen == animeGen) runtime.onError(it)
            }
        }
    }

    private fun loadCalendar(key: Pair<Boolean, Boolean>, calendarParams: JsonObject, silent: Boolean) {
        val gen = ++calendarGen
        calendar.job?.cancel()
        mutable.update { it.copy(loadingAnime = true, loadingCalendar = true, loadingAnimeBrowse = true) }
        calendar.launch(runtime, key) {
            try {
                val response = runtime.request("catalog.bangumi_calendar", calendarParams) {
                    if (!silent && gen == calendarGen) runtime.onError(it)
                } ?: return@launch
                if (gen == calendarGen) mutable.update {
                    it.copy(calendar = response.items("days"), weekday = response.number("todayWeekday", 1).toInt())
                }
            } finally {
                if (gen == calendarGen) mutable.update { it.copy(loadingCalendar = false, loadingAnime = it.loadingAnimeBrowse) }
            }
        }
    }

    fun chooseWeekday(weekday: Int) { mutable.update { it.copy(weekday = weekday) } }

    fun browseAnime(tag: String = "", year: Int? = null, season: String? = null, sort: String = "") {
        loadAnimeBrowse(listOf(tag, year, season, sort)) {
            runtime.request("catalog.bangumi_browse", obj("tag" to tag.ifBlank { null }, "year" to year,
                "season" to season?.ifBlank { null }, "sort" to sort.ifBlank { null }, "offset" to 0, "limit" to 20))
        }
    }

    fun filterBangumi(
        keyword: String = "",
        sort: String = "",
        tags: List<String> = emptyList(),
        metaTags: List<String> = emptyList(),
        airDate: List<String> = emptyList(),
        rating: List<String> = emptyList(),
        ratingCount: List<String> = emptyList(),
        rank: List<String> = emptyList(),
        year: Int? = null,
        month: Int? = null,
        quarter: Int? = null,
        page: Int = 1,
        limit: Int = 20,
        offset: Int? = null,
    ) {
        val key = listOf(keyword, sort, tags, metaTags, airDate, rating, ratingCount, rank, year, month, quarter, page, limit, offset)
        loadAnimeBrowse(key, append = page > 1 || (offset ?: 0) > 0) {
            runtime.extensionPayload(runtime.gateway.bangumiFilter(
                keyword, sort, tags, metaTags, airDate, rating, ratingCount, rank, year, month, quarter, page, limit, offset,
            )) as? JsonObject
        }
    }

    private fun loadAnimeBrowse(key: Any, append: Boolean = false, fetch: suspend () -> JsonObject?) {
        if (anime.active(key)) return
        val gen = ++animeGen
        anime.job?.cancel()
        mutable.update { it.copy(loadingAnime = true, loadingAnimeBrowse = true) }
        anime.launch(runtime, key) {
            try {
                val response = fetch() ?: return@launch
                if (gen == animeGen) mutable.update { it.copy(anime = it.anime.mergePage(response.items("items"), append)) }
            } finally {
                if (gen == animeGen) mutable.update { it.copy(loadingAnime = it.loadingCalendar, loadingAnimeBrowse = false) }
            }
        }
    }

    fun discover(kind: String, filter: JsonObject = state.value.discoverFilters[kind] ?: obj(), page: Int = 1) {
        loadDiscover(kind, filter, page) {
            runtime.request("catalog.tmdb_discover", obj("kind" to kind, "filter" to filter, "page" to page))
        }
    }

    fun discoverTmdb(
        kind: String,
        page: Int = 1,
        region: String? = null,
        language: String? = null,
        year: Int? = null,
        withGenres: String? = null,
        withoutGenres: String? = null,
        sortBy: String? = null,
        extra: JsonObject = obj(),
    ) {
        val filter = obj("region" to region, "language" to language, "year" to year, "withGenres" to withGenres,
            "withoutGenres" to withoutGenres, "sortBy" to sortBy, "extra" to extra)
        loadDiscover(kind, filter, page) {
            runtime.extensionPayload(runtime.gateway.tmdbDiscover(
                kind, page, region, language, year, withGenres, withoutGenres, sortBy, extra,
            )) as? JsonObject
        }
    }

    private fun loadDiscover(kind: String, filter: JsonObject, page: Int, fetch: suspend () -> JsonObject?) {
        val key = Triple(kind, filter, page)
        if (discover.active(key)) return
        val gen = ++discoverGen
        discover.job?.cancel()
        mutable.update {
            it.copy(
                discoverKind = kind,
                discoverFilters = it.discoverFilters + (kind to filter),
                discoverPage = page,
                discover = if (page <= 1 || kind != it.discoverKind) emptyList() else it.discover,
                loadingDiscover = true,
            )
        }
        discover.launch(runtime, key) {
            try {
                fetch()?.let { response ->
                    if (gen == discoverGen) mutable.update {
                        it.copy(discover = it.discover.mergePage(response.items("items"), page > 1),
                            discoverPage = response.number("page", page.toLong()).toInt(),
                            discoverTotalPages = response.number("totalPages", 1).toInt())
                    }
                }
            } finally {
                if (gen == discoverGen) mutable.update { it.copy(loadingDiscover = false) }
            }
        }
    }

    fun rememberDetailSeed(key: JsonObject, seed: JsonObject) {
        val cacheKey = catalogKeyId(key)
        seedCache.remove(cacheKey)
        seedCache[cacheKey] = seed
        if (seedCache.size > 32) seedCache.remove(seedCache.keys.first())
    }

    fun openDetail(key: JsonObject, seed: JsonObject? = null, force: Boolean = false) {
        if (seed != null) rememberDetailSeed(key, seed)
        val cacheKey = catalogKeyId(key)
        val effectiveSeed = seed ?: seedCache[cacheKey]
        val current = state.value
        val sameRequest = lastDetailKey == key && current.detailError == null
        if (sameRequest && (detailJob?.isActive == true || (!force && current.detail != null))) {
            if (effectiveSeed != null && current.detailSeed == null) mutable.update { it.copy(detailSeed = effectiveSeed, loadingDetail = false) }
            return
        }

        val gen = ++detailGen
        detailJob?.cancel()
        artwork.clearSelection()
        lastDetailKey = key
        val cached = if (force) null else current.detailCache[cacheKey]
        if (cached != null) {
            mutable.update {
                it.copy(detailKey = key, detailSeed = effectiveSeed, detail = cached, bangumiArt = cached.artwork(),
                    loadingDetail = false, detailError = null, detailLoadingCore = false,
                    loadingDetailSections = emptySet(), detailLoadingSections = emptySet())
            }
            return
        }
        val isBangumi = key.text("provider").equals("bangumi", ignoreCase = true)
        val kind = key.text("kind", if (isBangumi) "subject" else "tv").lowercase()
        val sections = when {
            !isBangumi -> emptySet()
            kind == "subject" -> setOf("episodes", "characters", "persons", "related")
            else -> setOf("subjects", "counterparts")
        }
        mutable.update {
            it.copy(
                detailKey = key, detailSeed = effectiveSeed, detail = null, bangumiArt = null,
                loadingDetail = effectiveSeed == null, detailError = null,
                loadingDetailSections = sections, detailLoadingCore = true,
                detailLoadingSections = if (isBangumi) sections else setOf("details"),
            )
        }
        detailJob = runtime.launch {
            val load = CatalogDetailLoad(runtime, mutable) { gen == detailGen }
            try {
                val id = key["id"] ?: return@launch
                val params = obj("id" to id, "kind" to kind)
                if (isBangumi) load.bangumi(params, sections) else load.tmdb(key, params)
            } finally {
                load.finish()
            }
        }
    }

    fun retryDetail() { lastDetailKey?.let { openDetail(it, state.value.detailSeed, force = true) } }

    fun search(mode: SearchMode, query: String, scope: String = "multi", page: Int = 1) {
        if (mode == SearchMode.SOURCES || query.isBlank()) return
        val key = listOf(mode, query, scope, page)
        if (search.active(key)) return
        val gen = ++searchGen
        search.job?.cancel()
        mutable.update { it.copy(rawQuery = query, searching = true, emptyResult = false, results = emptyList()) }
        search.launch(runtime, key) {
            try {
                val response = if (mode == SearchMode.TMDB) {
                    runtime.request("catalog.tmdb_search", obj("query" to query, "scope" to scope, "page" to page))
                } else runtime.request("catalog.bangumi_search", obj("keyword" to query, "offset" to (page - 1) * 20, "limit" to 20))
                if (gen == searchGen) mutable.update {
                    it.copy(results = response?.items("items").orEmpty(), emptyResult = response?.bool("empty") == true)
                }
            } finally {
                if (gen == searchGen) mutable.update { it.copy(searching = false) }
            }
        }
    }

    fun suggestTitles(mode: SearchMode, prefix: String) {
        if (suggest.active(mode to prefix)) return
        val gen = ++suggestGen
        suggest.job?.cancel()
        mutable.update { it.copy(suggestions = emptyList()) }
        if (prefix.isBlank()) return
        suggest.launch(runtime, mode to prefix) {
            delay(150)
            runtime.request("catalog.suggest_titles", obj("mode" to mode.wireName, "prefix" to prefix, "limit" to 8))?.let { response ->
                if (gen == suggestGen) mutable.update { it.copy(suggestions = response.items("suggestions")) }
            }
        }
    }

    fun unifiedSearch(query: String, limit: Int = 8) {
        if (unified.active(query to limit)) return
        val gen = ++unifiedGen
        unified.job?.cancel()
        mutable.update { it.copy(unifiedHits = emptyList(), searchingUnified = query.isNotBlank()) }
        if (query.isBlank()) return
        unified.launch(runtime, query to limit) {
            try {
                loadUnifiedHits(gen, query, limit)
            } finally {
                if (gen == unifiedGen) mutable.update { it.copy(searchingUnified = false) }
            }
        }
    }

    private suspend fun loadUnifiedHits(gen: Long, query: String, limit: Int) {
        val merge = Mutex()
        var tmdbItems = emptyList<JsonObject>()
        var bangumiItems = emptyList<JsonObject>()
        var fallbackStarted = false

        suspend fun fetch(tmdb: Boolean, method: String, params: JsonObject) {
            var unknownMethod = false
            val response = runtime.request(method, params) { unknownMethod = it.code == "UNKNOWN_METHOD" }
            val startFallback = merge.withLock {
                if (gen != unifiedGen || fallbackStarted) return@withLock false
                if (unknownMethod) {
                    fallbackStarted = true
                    return@withLock true
                }
                val items = response?.items("items").orEmpty().take(limit.coerceAtLeast(0))
                if (tmdb) tmdbItems = items else bangumiItems = items
                val hits = (tmdbItems + bangumiItems).distinctBy { catalogKeyId(it.child("key")) }
                mutable.update { it.copy(unifiedHits = hits) }
                false
            }
            if (startFallback) {
                val legacy = runtime.request("catalog.unified_search", obj("query" to query, "limit" to limit), onFailure = {})
                if (gen == unifiedGen && legacy != null) mutable.update { it.copy(unifiedHits = legacy.items("items")) }
            }
        }

        coroutineScope {
            val tmdb = async { fetch(true, "catalog.tmdb_search", obj("query" to query, "scope" to "multi", "page" to 1)) }
            val bangumi = async { fetch(false, "catalog.bangumi_search", obj("keyword" to query, "offset" to 0, "limit" to limit)) }
            awaitAll(tmdb, bangumi)
        }
    }

    fun resetSearch() {
        searchGen++
        suggestGen++
        unifiedGen++
        search.job?.cancel()
        suggest.job?.cancel()
        unified.job?.cancel()
        mutable.update {
            it.copy(rawQuery = "", results = emptyList(), suggestions = emptyList(), unifiedHits = emptyList(),
                searching = false, searchingUnified = false, emptyResult = false)
        }
    }

    fun rememberContinuation(origin: String, rawQuery: String, mode: SearchMode = SearchMode.SOURCES) {
        mutable.update { it.copy(pendingContinuation = PendingContinuation(origin, rawQuery, mode)) }
    }

    fun takeContinuation(): PendingContinuation? = state.value.pendingContinuation.also { mutable.update { it.copy(pendingContinuation = null) } }
}
