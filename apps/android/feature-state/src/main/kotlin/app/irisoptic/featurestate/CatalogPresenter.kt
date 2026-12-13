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

data class CatalogState(
    val drama: List<JsonObject> = emptyList(),
    val anime: List<JsonObject> = emptyList(),
    val calendar: List<JsonObject> = emptyList(),
    val weekday: Int = 1,
    val tmdbKeyMissing: Boolean = false,
    val discoverKind: String = "movie",
    val discoverFilters: Map<String, JsonObject> = emptyMap(),
    val discover: List<JsonObject> = emptyList(),
    val discoverPage: Int = 1,
    val discoverTotalPages: Int = 1,
    val detail: JsonObject? = null,
    val results: List<JsonObject> = emptyList(),
    val suggestions: List<JsonObject> = emptyList(),
    val rawQuery: String = "",
    val emptyResult: Boolean = false,
    val searching: Boolean = false,
    val loadingDrama: Boolean = false,
    val loadingAnime: Boolean = false,
    val loadingDiscover: Boolean = false,
    val loadingDetail: Boolean = false,
    val detailError: CoreError? = null,
    val pendingContinuation: PendingContinuation? = null,
    val unifiedHits: List<JsonObject> = emptyList(),
    val detailKey: JsonObject? = null,
    val detailSeed: JsonObject? = null,
    val loadingDetailSections: Set<String> = emptySet(),
    val loadingCalendar: Boolean = false,
    val loadingAnimeBrowse: Boolean = false,
    val searchingUnified: Boolean = false,
)

class CatalogPresenter internal constructor(private val runtime: FeatureRuntime) {
    private val mutable = MutableStateFlow(CatalogState())
    val state = mutable.asStateFlow()
    private var dramaJob: Job? = null
    private var animeJob: Job? = null
    private var searchJob: Job? = null
    private var unifiedJob: Job? = null
    private var suggestJob: Job? = null
    private var detailJob: Job? = null
    private var lastDetailKey: JsonObject? = null
    private val seedCache = LinkedHashMap<String, JsonObject>()
    private var discoverJob: Job? = null
    private var dramaGen = 0L
    private var animeGen = 0L
    private var discoverGen = 0L
    private var detailGen = 0L
    private var searchGen = 0L
    private var suggestGen = 0L
    private var unifiedGen = 0L

    fun loadDrama() {
        val gen = ++dramaGen
        dramaJob?.cancel()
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
        val gen = ++animeGen
        animeJob?.cancel()
        mutable.update { it.copy(loadingAnime = true, loadingCalendar = true, loadingAnimeBrowse = true) }
        animeJob = runtime.launch {
            val onFailure: (CoreError) -> Unit = { error ->
                if (!silent && gen == animeGen) runtime.onError(error)
            }
            val calendarParams = if (forceRefresh) obj("forceRefresh" to true) else obj()
            val browseParams = obj("sort" to "rank", "offset" to 0, "limit" to 20) + calendarParams
            try {
                coroutineScope {
                    val calendar = async {
                        val response = runtime.request("catalog.bangumi_calendar", calendarParams, onFailure)
                        if (gen == animeGen) mutable.update {
                            it.copy(
                                calendar = response?.items("days") ?: it.calendar,
                                weekday = response?.number("todayWeekday", 1)?.toInt() ?: it.weekday,
                                loadingCalendar = false,
                                loadingAnime = it.loadingAnimeBrowse,
                            )
                        }
                    }
                    val browse = async {
                        val response = runtime.request("catalog.bangumi_browse", JsonObject(browseParams), onFailure)
                        if (gen == animeGen) mutable.update {
                            it.copy(anime = response?.items("items") ?: it.anime,
                                loadingAnimeBrowse = false, loadingAnime = it.loadingCalendar)
                        }
                    }
                    awaitAll(calendar, browse)
                }
            } finally {
                if (gen == animeGen) mutable.update {
                    it.copy(loadingAnime = false, loadingCalendar = false, loadingAnimeBrowse = false)
                }
            }
        }
    }

    fun chooseWeekday(weekday: Int) { mutable.update { it.copy(weekday = weekday) } }

    fun browseAnime(tag: String = "", year: Int? = null, season: String? = null, sort: String = "") {
        val gen = ++animeGen
        animeJob?.cancel()
        mutable.update { it.copy(loadingAnime = true, loadingAnimeBrowse = true, loadingCalendar = false) }
        animeJob = runtime.launch {
            try {
                runtime.request("catalog.bangumi_browse", obj("tag" to tag.ifBlank { null }, "year" to year,
                    "season" to season?.ifBlank { null }, "sort" to sort.ifBlank { null }, "offset" to 0, "limit" to 20))?.let { response ->
                    if (gen == animeGen) mutable.update { it.copy(anime = response.items("items")) }
                }
            } finally {
                if (gen == animeGen) mutable.update { it.copy(loadingAnime = false, loadingAnimeBrowse = false) }
            }
        }
    }

    fun discover(kind: String, filter: JsonObject = state.value.discoverFilters[kind] ?: obj(), page: Int = 1) {
        val gen = ++discoverGen
        discoverJob?.cancel()
        mutable.update {
            it.copy(
                discoverKind = kind,
                discoverFilters = it.discoverFilters + (kind to filter),
                discoverPage = page,
                discover = if (page <= 1) emptyList() else it.discover,
                loadingDiscover = true,
            )
        }
        discoverJob = runtime.launch {
            try {
                runtime.request("catalog.tmdb_discover", obj("kind" to kind, "filter" to filter, "page" to page))?.let { response ->
                    if (gen == discoverGen) mutable.update {
                        it.copy(discover = response.items("items"), discoverPage = response.number("page", page.toLong()).toInt(),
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
        val effectiveSeed = seed ?: seedCache[catalogKeyId(key)]
        val current = state.value
        if (!force && lastDetailKey == key && current.detail != null && current.detailError == null &&
            !current.loadingDetail && current.loadingDetailSections.isEmpty()) {
            if (effectiveSeed != null && current.detailSeed == null) mutable.update { it.copy(detailSeed = effectiveSeed) }
            return
        }

        val gen = ++detailGen
        detailJob?.cancel()
        lastDetailKey = key
        val isBangumi = key.text("provider") == "bangumi"
        val kind = key.text("kind", if (isBangumi) "subject" else "tv")
        val sections = when {
            !isBangumi -> emptySet()
            kind == "subject" -> setOf("episodes", "characters", "persons", "related")
            else -> setOf("subjects", "counterparts")
        }
        mutable.update {
            it.copy(detailKey = key, detailSeed = effectiveSeed, detail = null, loadingDetail = true,
                loadingDetailSections = sections, detailError = null)
        }
        detailJob = runtime.launch {
            try {
                val id = key["id"] ?: return@launch
                val params = obj("id" to id, "kind" to kind)
                if (isBangumi) loadBangumiDetail(gen, params, sections)
                else loadDetailCore(gen, "catalog.tmdb_detail", params)
            } finally {
                if (gen == detailGen) mutable.update { it.copy(loadingDetail = false, loadingDetailSections = emptySet()) }
            }
        }
    }

    private suspend fun loadBangumiDetail(gen: Long, params: JsonObject, sections: Set<String>) {
        var legacy = false
        val cached = runtime.request("catalog.bangumi_detail_core", params.with("cacheOnly" to true)) {
            legacy = it.code == "UNKNOWN_METHOD"
        }
        if (gen != detailGen) return
        if (cached?.bool("cached") == true && cached.bool("complete")) {
            mutable.update {
                it.copy(detail = cached, loadingDetail = false, loadingDetailSections = emptySet(), detailError = null)
            }
            return
        }
        if (legacy) {
            loadDetailCore(gen, "catalog.bangumi_detail", params)
            return
        }
        coroutineScope {
            val core = async { loadDetailCore(gen, "catalog.bangumi_detail_core", params) }
            val blocks = sections.map { section -> async { loadDetailSection(gen, params, section) } }
            (blocks + core).awaitAll()
        }
    }

    private suspend fun loadDetailCore(gen: Long, method: String, params: JsonObject) {
        val response = runtime.request(method, params) { error ->
            if (gen == detailGen) {
                mutable.update { it.copy(detailError = error, loadingDetail = false) }
                runtime.onError(error)
            }
        } ?: return
        if (gen == detailGen) mutable.update {
            it.copy(detail = mergeDetailCore(it.detail, response), detailError = null, loadingDetail = false)
        }
    }

    private suspend fun loadDetailSection(gen: Long, params: JsonObject, section: String) {
        var response: JsonObject? = null
        try {
            response = runtime.request("catalog.bangumi_detail_section", params.with("section" to section), onFailure = {})
        } finally {
            if (gen == detailGen) mutable.update {
                it.copy(
                    detail = response?.let { block -> mergeDetailSection(it.detail, block, section) } ?: it.detail,
                    loadingDetailSections = it.loadingDetailSections - section,
                )
            }
        }
    }

    fun retryDetail() { lastDetailKey?.let { openDetail(it, state.value.detailSeed, force = true) } }

    fun search(mode: SearchMode, query: String, scope: String = "multi", page: Int = 1) {
        if (mode == SearchMode.SOURCES || query.isBlank()) return
        val gen = ++searchGen
        searchJob?.cancel()
        mutable.update { it.copy(rawQuery = query, searching = true, emptyResult = false, results = emptyList()) }
        searchJob = runtime.launch {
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
        val gen = ++suggestGen
        suggestJob?.cancel()
        mutable.update { it.copy(suggestions = emptyList()) }
        if (prefix.isBlank()) return
        suggestJob = runtime.launch {
            delay(150)
            runtime.request("catalog.suggest_titles", obj("mode" to mode.wireName, "prefix" to prefix, "limit" to 8))?.let { response ->
                if (gen == suggestGen) mutable.update { it.copy(suggestions = response.items("suggestions")) }
            }
        }
    }

    fun unifiedSearch(query: String, limit: Int = 8) {
        val gen = ++unifiedGen
        unifiedJob?.cancel()
        mutable.update { it.copy(unifiedHits = emptyList(), searchingUnified = query.isNotBlank()) }
        if (query.isBlank()) return
        unifiedJob = runtime.launch {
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
        searchJob?.cancel()
        suggestJob?.cancel()
        unifiedJob?.cancel()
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

private fun catalogKeyId(key: JsonObject) = "${key.text("provider")}:${key.text("kind")}:${key.text("id")}"

private val detailSectionFields = mapOf(
    "episodes" to setOf("episodes"),
    "characters" to setOf("characters"),
    "persons" to setOf("persons"),
    "related" to setOf("relatedSubjects", "related"),
    "subjects" to setOf("subjects", "related", "appearances"),
    "counterparts" to setOf("counterparts"),
)
private val detailSectionKeys = detailSectionFields.values.flatten().toSet() + "partialErrors"

private fun mergeDetailCore(current: JsonObject?, response: JsonObject): JsonObject =
    if (current == null) response else JsonObject(response + current.filterKeys { it in detailSectionKeys })

private fun mergeDetailSection(current: JsonObject?, response: JsonObject, section: String): JsonObject {
    val fields = detailSectionFields.getValue(section)
    return JsonObject(current.orEmpty() + response.filterKeys { it in fields })
}
