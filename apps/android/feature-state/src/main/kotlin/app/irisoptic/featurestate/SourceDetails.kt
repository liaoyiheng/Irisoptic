package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

private fun MediaKey.cacheKey() = "$configId:$siteKey:$itemId"

internal class SourceDetails(
    private val runtime: FeatureRuntime,
    private val mutable: MutableStateFlow<SourceSearchState>,
) {
    private var detailJob: Job? = null
    private var detailGen = 0L

    fun cancel() {
        detailGen++
        detailJob?.cancel()
    }

    fun load(key: MediaKey, seed: JsonObject?, force: Boolean, sharePassword: String? = null) {
        if (!force && mutable.value.detailKey == key && detailJob?.isActive == true) {
            if (seed != null) mutable.update { it.copy(detailSeed = seed) }
            return
        }
        val gen = ++detailGen
        detailJob?.cancel()
        val cached = if (force) null else mutable.value.sourceDetailFor(key.cacheKey())
        mutable.update {
            it.copy(sharePasswordRequirement = null, detail = cached, detailKey = key, detailSeed = seed, loadingDetail = cached == null, detailError = null)
        }
        if (cached != null) return
        detailJob = runtime.launch {
            try {
                val response = runtime.sourceRequest("source_pack.site_detail", obj("mediaKey" to key.toJson()), sharePassword) { error ->
                    if (gen == detailGen) {
                        mutable.update { it.copy(detailError = error) }
                        runtime.onError(error)
                    }
                } ?: return@launch
                if (gen != detailGen) return@launch
                val requirement = response.passwordRequirement("detail", key.toJson())
                if (requirement != null) {
                    mutable.update { it.copy(sharePasswordRequirement = requirement) }
                    return@launch
                }
                val value = response.child("detail")
                val detail = JsonObject(value.child("card") + value).with(
                    "mediaKey" to key.toJson(), "lines" to value.items("lines").map { it.asPlaybackLine() },
                )
                mutable.update { it.cacheDetail(key.cacheKey(), detail).copy(detailKey = key, detailSeed = it.detailSeed) }
            } finally {
                if (gen == detailGen) mutable.update { it.copy(loadingDetail = false) }
            }
        }
    }

}
