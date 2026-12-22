package app.irisoptic.featurestate

import app.irisoptic.corebridge.CoreCallResult
import app.irisoptic.corebridge.CoreError
import app.irisoptic.corebridge.bangumiArt
import app.irisoptic.corebridge.bangumiArtBatch
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.corebridge.with
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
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
    val movieShelves: List<JsonObject> = emptyList(),
    val tvShelves: List<JsonObject> = emptyList(),
    val tmdbPerson: JsonObject? = null,
    val tmdbCollection: JsonObject? = null,
    val tmdbEpisode: JsonObject? = null,
    val bangumiArt: JsonObject? = null,
    val searchHistory: List<JsonObject> = emptyList(),
    val detailLoadingCore: Boolean = false,
    val detailLoadingSections: Set<String> = emptySet(),
    val detailCache: Map<String, JsonObject> = emptyMap(),
    val tmdbEpisodeCache: Map<String, JsonObject> = emptyMap(),
    val tmdbPersonCache: Map<String, JsonObject> = emptyMap(),
    val bangumiArtMap: Map<Long, JsonObject> = emptyMap(),
    val configRevision: Long = 0L,
    val loadingMovieShelves: Boolean = false,
    val loadingTvShelves: Boolean = false,
) {
    fun detailFor(provider: String, kind: String, id: String): JsonObject? {
        val key = catalogKeyId(provider, kind, id)
        if (detailKey != null && catalogKeyId(detailKey) == key && detail != null) return detail
        return detailCache[key]
    }

    fun episodeFor(tvId: Long, seasonNumber: Int, episodeNumber: Int): JsonObject? =
        tmdbEpisodeCache[episodeKeyId(tvId, seasonNumber, episodeNumber)]

    fun personFor(provider: String, kind: String, id: String): JsonObject? =
        tmdbPersonCache[catalogKeyId(provider, kind, id)]
}

internal class CatalogDetailLoad(
    private val runtime: FeatureRuntime,
    private val state: MutableStateFlow<CatalogState>,
    private val isCurrent: () -> Boolean,
) {
    suspend fun tmdb(key: JsonObject, params: JsonObject): Unit = coroutineScope {
        val coreJob = launch {
            val core = requestOptional("catalog.tmdb_detail_core", obj("key" to key)) ?: return@launch
            update {
                if (!it.detailLoadingCore) it
                else it.copy(detail = core, loadingDetail = false, detailLoadingCore = false)
            }
        }
        launch {
            var failure: CoreError? = null
            val full = runtime.request("catalog.tmdb_detail", params) { failure = it }
            if (full == null) {
                coreJob.join()
                if (state.value.detail == null) failure?.let(::reportError)
            }
            update {
                it.copy(
                    detail = full?.let { result -> JsonObject(it.detail.orEmpty() + result) } ?: it.detail,
                    detailError = if (full != null) null else it.detailError,
                    loadingDetail = false,
                    detailLoadingCore = full == null && it.detailLoadingCore,
                    detailLoadingSections = it.detailLoadingSections - "details",
                )
            }
        }
    }

    suspend fun bangumi(params: JsonObject, sections: Set<String>) {
        val coreMethod = "catalog.bangumi_detail_core"
        var legacy = false
        val cached = runtime.request(coreMethod, params.with("cacheOnly" to true)) {
            legacy = it.code == "UNKNOWN_METHOD"
        }
        if (!isCurrent()) return
        if (cached?.bool("cached") == true && cached.bool("complete")) {
            // Current complete-cache responses include tmdbArt, even when no match is cached.
            publishBangumiCore(params, cached, complete = true, fetchArt = "tmdbArt" in cached)
            return
        }
        if (legacy) {
            requestBangumiCore("catalog.bangumi_detail", params)?.let {
                publishBangumiCore(params, it, complete = true, fetchArt = false)
            }
            return
        }
        coroutineScope {
            launch {
                requestBangumiCore(coreMethod, params)?.let { publishBangumiCore(params, it) }
            }
            sections.forEach { section -> launch { loadBangumiSection(params, section) } }
        }
    }

    private suspend fun requestBangumiCore(method: String, params: JsonObject): JsonObject? =
        runtime.request(method, params, onFailure = ::reportError)

    private suspend fun publishBangumiCore(
        params: JsonObject,
        core: JsonObject,
        complete: Boolean = false,
        fetchArt: Boolean = true,
    ) {
        val art = core.artwork()
        val needsArt = fetchArt && !core.bool("tmdbArtChecked") && params.text("kind") == "subject" && art == null
        update {
            val pendingSections = if (complete) emptySet() else it.loadingDetailSections
            it.copy(
                detail = JsonObject(core + it.detail.orEmpty().filterKeys { field -> field in detailSectionKeys }),
                bangumiArt = art ?: it.bangumiArt,
                detailError = null,
                loadingDetail = false,
                detailLoadingCore = false,
                loadingDetailSections = pendingSections,
                detailLoadingSections = if (needsArt) pendingSections + "tmdbArt" else pendingSections,
            )
        }
        if (needsArt && isCurrent()) loadBangumiArt(params)
    }

    private suspend fun loadBangumiArt(params: JsonObject) {
        val art = requestOptional("catalog.bangumi_detail_section", params.with("section" to "tmdbArt"))?.artwork()
        update {
            it.copy(
                detail = art?.let { match -> JsonObject(it.detail.orEmpty() + ("tmdbArt" to match)) } ?: it.detail,
                bangumiArt = art ?: it.bangumiArt,
                detailLoadingSections = it.detailLoadingSections - "tmdbArt",
            )
        }
    }

    private suspend fun loadBangumiSection(params: JsonObject, section: String) {
        var response: JsonObject? = null
        try {
            response = runtime.request("catalog.bangumi_detail_section", params.with("section" to section), onFailure = {})
        } finally {
            val fields = detailSectionFields.getValue(section)
            update {
                it.copy(
                    detail = response?.let { block ->
                        JsonObject(it.detail.orEmpty() + block.filterKeys { field -> field in fields })
                    } ?: it.detail,
                    loadingDetailSections = it.loadingDetailSections - section,
                    detailLoadingSections = it.detailLoadingSections - section,
                )
            }
        }
    }

    private suspend fun requestOptional(method: String, params: JsonObject): JsonObject? {
        val result = runCatching { runtime.gateway.callJson(method, params.toString()) }.getOrElse {
            // Older gateways may reject an unknown method or lack an entry for an optional section.
            when (it) {
                is CancellationException -> throw it
                is IllegalStateException, is NoSuchElementException -> null
                else -> throw it
            }
        }
        coroutineContext.ensureActive()
        return (result as? CoreCallResult.Success)?.data as? JsonObject
    }

    private fun reportError(error: CoreError) {
        if (!isCurrent()) return
        update { it.copy(detailError = error, loadingDetail = false, detailLoadingCore = false) }
        runtime.onError(error)
    }

    fun finish() = update {
        it.copy(
            loadingDetail = false, detailLoadingCore = false,
            loadingDetailSections = emptySet(), detailLoadingSections = emptySet(),
        )
    }

    private fun update(transform: (CatalogState) -> CatalogState) {
        state.update publish@{ previous ->
            if (!isCurrent()) return@publish previous
            val next = transform(previous)
            val detail = next.detail ?: return@publish next
            val key = next.detailKey ?: return@publish next
            if (next.detail === previous.detail && next.detailLoadingSections == previous.detailLoadingSections) return@publish next
            if (next.detailError != null || next.detailLoadingCore || next.detailLoadingSections.isNotEmpty()) next
            else next.copy(detailCache = next.detailCache.withCachedDetail(catalogKeyId(key), detail, 32))
        }
    }
}

internal fun JsonObject.artwork(): JsonObject? = (get("tmdbArt") as? JsonObject)
    ?.takeIf { it.isNotEmpty() && it.text("status") != "rejected" }

private val detailSectionFields = mapOf(
    "episodes" to setOf("episodes"),
    "characters" to setOf("characters"),
    "persons" to setOf("persons"),
    "related" to setOf("relatedSubjects", "related"),
    "subjects" to setOf("subjects", "related", "appearances"),
    "counterparts" to setOf("counterparts"),
)
private val detailSectionKeys = detailSectionFields.values.flatten().toSet() + "partialErrors"

internal suspend fun FeatureRuntime.extensionPayload(result: CoreCallResult): JsonElement? {
    coroutineContext.ensureActive()
    return when (result) {
        is CoreCallResult.Success -> result.data
        is CoreCallResult.Failure -> null.also { notify(result) }
    }
}

internal class CatalogFlight {
    private var key: Any? = null
    var job: Job? = null
        private set

    fun matches(request: Any) = key == request
    fun active(request: Any) = matches(request) && job?.isActive == true

    fun launch(runtime: FeatureRuntime, request: Any, block: suspend () -> Unit) {
        key = request
        job = runtime.launch(block)
    }
}

internal class CatalogArtwork(
    private val runtime: FeatureRuntime,
    private val state: MutableStateFlow<CatalogState>,
) {
    private val singles = mutableMapOf<Pair<Long, Boolean>, Job>()
    private val batches = mutableMapOf<Pair<Long, Boolean>, Job>()
    private var selected: Pair<Long, Boolean>? = null

    fun reset() {
        (singles.values + batches.values).forEach { it.cancel() }
        singles.clear()
        batches.clear()
        clearSelection()
    }

    fun clearSelection() { selected = null }

    fun load(id: Long, stills: Boolean) {
        val key = id to stills
        selected = key
        state.update { it.copy(bangumiArt = null) }
        if (singles[key]?.isActive == true) return
        val job = runtime.launch {
            val art = runtime.extensionPayload(runtime.gateway.bangumiArt(id, stills)) as? JsonObject ?: return@launch
            state.update {
                it.copy(
                    bangumiArt = if (selected == key) art else it.bangumiArt,
                    bangumiArtMap = it.bangumiArtMap + (id to art),
                )
            }
        }
        singles[key] = job
        job.invokeOnCompletion { singles.remove(key, job) }
    }

    fun batch(ids: List<Long>, stills: Boolean) {
        val cached = state.value.bangumiArtMap
        val missing = ids.distinct().filter { it !in cached && batches[it to stills]?.isActive != true }
        if (missing.isEmpty()) return
        val job = runtime.launch {
            val result = runtime.gateway.bangumiArtBatch(missing, stills)
            val items = (runtime.extensionPayload(result) as? JsonObject)?.child("items") ?: return@launch
            val matches = missing.mapNotNull { id ->
                (items[id.toString()] as? JsonObject)?.let { id to it }
            }.toMap()
            if (matches.isNotEmpty()) state.update { it.copy(bangumiArtMap = it.bangumiArtMap + matches) }
        }
        missing.forEach { batches[it to stills] = job }
        job.invokeOnCompletion { missing.forEach { batches.remove(it to stills, job) } }
    }
}
