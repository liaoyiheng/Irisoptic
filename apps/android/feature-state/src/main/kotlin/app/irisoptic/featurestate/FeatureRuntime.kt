package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

internal class FeatureRuntime(
    val gateway: IrisCoreGateway,
    val scope: CoroutineScope,
    val onError: (CoreError) -> Unit,
    val onToast: (String, String) -> Unit = { _, _ -> },
) {
    suspend fun request(method: String, params: JsonObject = obj(), onFailure: (CoreError) -> Unit = onError): JsonObject? {
        val paramsJson = params.toString()
        val startNs = System.nanoTime()
        val result = gateway.callJson(method, paramsJson)
        if (method.startsWith("catalog.")) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
            runCatching { android.util.Log.i("IrisTiming", "$method ok=${result is CoreCallResult.Success} ms=$elapsedMs") }
        }
        return when (result) {
            is CoreCallResult.Success -> offMain { result.data.asObject() }
            is CoreCallResult.Failure -> null.also {
                runCatching { android.util.Log.w("IrisFeature", "$method failed: ${result.error.code} ${result.error.message}") }
                onFailure(result.error)
            }
        }
    }

    suspend fun <T> offMain(block: () -> T): T {
        coroutineContext.ensureActive()
        return if (coroutineContext[ContinuationInterceptor] is MainCoroutineDispatcher) {
            withContext(Dispatchers.Default) { block() }
        } else {
            block()
        }
    }

    fun launch(block: suspend () -> Unit): Job = scope.launch { block() }

    fun notify(result: CoreCallResult) {
        if (result is CoreCallResult.Failure) {
            runCatching { android.util.Log.w("IrisFeature", "call failed: ${result.error.code} ${result.error.message}") }
            onError(result.error)
        }
    }

    fun toast(message: String, tone: String = "info") = onToast(message, tone)
}

data class MediaKey(val configId: String, val siteKey: String, val itemId: String) {
    fun toJson() = obj("config_id" to configId, "site_key" to siteKey, "item_id" to itemId)

    companion object {
        fun fromJson(key: JsonObject) = MediaKey(key.text("configId"), key.text("siteKey"), key.text("itemId"))
    }
}

enum class IrisSection { DRAMA, ANIME, LIVE, IPTV }
enum class SearchMode(val wireName: String) { TMDB("tmdb"), BANGUMI("bangumi"), SOURCES("sources") }
data class PendingContinuation(val origin: String, val rawQuery: String, val mode: SearchMode)

internal fun JsonObject.list(vararg keys: String): List<JsonObject> = keys.firstNotNullOfOrNull { key ->
    if (containsKey(key)) items(key) else null
}.orEmpty()

internal fun JsonObject.asPlaybackEpisode() = with(
    "episodeKey" to text("episodeKey", text("key")), "episodeName" to text("episodeName", text("name")),
    "episodeToken" to (field("episodeToken") ?: this["token"]),
)

internal fun JsonObject.asPlaybackLine() = with(
    "lineKey" to text("lineKey", text("key")), "lineName" to text("lineName", text("name")),
    "episodes" to items("episodes").map { it.asPlaybackEpisode() },
)
