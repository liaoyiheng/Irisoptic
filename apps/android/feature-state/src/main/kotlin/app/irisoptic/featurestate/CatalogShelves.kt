package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

internal class CatalogShelves(
    private val runtime: FeatureRuntime,
    private val mutable: MutableStateFlow<CatalogState>,
) {
    private enum class RequestSlot { MOVIE_SHELVES, TV_SHELVES }
    private val flights = mutableMapOf<RequestSlot, CatalogFlight>()

    fun reload() {
        val active = flights.keys.toList()
        flights.values.forEach { it.job?.cancel() }
        flights.clear()
        if (RequestSlot.MOVIE_SHELVES in active) loadMovieShelves()
        if (RequestSlot.TV_SHELVES in active) loadTvShelves()
    }

    private fun loadLatest(slot: RequestSlot, key: Any, block: suspend () -> Unit) {
        if (flights[slot]?.active(key) == true) return
        val flight = CatalogFlight()
        flights.put(slot, flight)?.job?.cancel()
        setLoading(slot, true)
        flight.launch(runtime, key) {
            try {
                block()
            } finally {
                if (flights[slot] === flight) setLoading(slot, false)
            }
        }
    }

    private fun setLoading(slot: RequestSlot, loading: Boolean) {
        mutable.update {
            if (slot == RequestSlot.TV_SHELVES) it.copy(loadingTvShelves = loading)
            else it.copy(loadingMovieShelves = loading)
        }
    }

    fun loadMovieShelves(page: Int = 1) {
        loadShelves(RequestSlot.MOVIE_SHELVES, page) { tmdbMovieShelves(page) }
    }

    fun loadTvShelves(page: Int = 1) {
        loadShelves(RequestSlot.TV_SHELVES, page) { tmdbTvShelves(page) }
    }

    fun loadTmdbShelf(kind: String, page: Int = 1) {
        val slot = if (kind.startsWith("tv.") || kind.startsWith("tv_")) RequestSlot.TV_SHELVES else RequestSlot.MOVIE_SHELVES
        loadLatest(slot, kind to page) {
            val shelf = runtime.extensionPayload(runtime.gateway.tmdbShelf(kind, page)) as? JsonObject ?: return@loadLatest
            mutable.update { current ->
                val shelves = if (slot == RequestSlot.TV_SHELVES) current.tvShelves else current.movieShelves
                current.withShelves(slot, shelves.withShelf(shelf, page))
            }
        }
    }

    private fun loadShelves(slot: RequestSlot, page: Int, fetch: suspend IrisCoreGateway.() -> CoreCallResult) {
        loadLatest(slot, page) {
            val response = runtime.extensionPayload(runtime.gateway.fetch()) as? JsonArray ?: return@loadLatest
            mutable.update { it.withShelves(slot, response.filterIsInstance<JsonObject>()) }
        }
    }

    private fun CatalogState.withShelves(slot: RequestSlot, shelves: List<JsonObject>) =
        if (slot == RequestSlot.TV_SHELVES) copy(tvShelves = shelves) else copy(movieShelves = shelves)
}
