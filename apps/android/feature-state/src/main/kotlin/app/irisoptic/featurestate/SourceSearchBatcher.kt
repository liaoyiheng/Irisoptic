package app.irisoptic.featurestate

import app.irisoptic.corebridge.asObject
import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.number
import app.irisoptic.corebridge.text
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** One consumer per request keeps retry replacements and stream results in arrival order. */
internal class SourceSearchBatcher {
    private sealed interface Input
    private class Raw(val json: String) : Input
    private class Retry(val site: JsonObject?, val applied: CompletableDeferred<Unit>) : Input
    private class Timeout : Input

    private val queue = Channel<Input>(Channel.UNLIMITED, onUndeliveredElement = {
        if (it is Retry) it.applied.cancel()
    })

    fun offer(json: String) { queue.trySend(Raw(json)) }

    suspend fun retry(site: JsonObject?): Boolean {
        val applied = CompletableDeferred<Unit>()
        if (!queue.trySend(Retry(site, applied)).isSuccess) return false
        applied.await()
        return true
    }
    fun close() = queue.close()
    fun discard() { queue.cancel() }

    suspend fun consume(id: Long, publish: (List<JsonObject>, Boolean) -> Unit) {
        val onMain = coroutineContext[ContinuationInterceptor] is MainCoroutineDispatcher
        withContext(if (onMain) Dispatchers.Default else EmptyCoroutineContext) {
            val pending = ArrayList<JsonObject>(BATCH_SIZE)
            var timer: Job? = null
            var deadline: Timeout? = null
            var finished = false

            fun flush(terminal: Boolean = false) {
                timer?.cancel()
                deadline = null
                if (pending.isNotEmpty() || terminal) publish(pending, terminal)
                pending.clear()
            }

            try {
                for (input in queue) {
                    when (input) {
                        is Timeout -> if (deadline === input) flush()
                        is Retry -> {
                            try {
                                input.site?.let { pending.add(it) }
                                flush()
                            } finally {
                                input.applied.complete(Unit)
                            }
                        }
                        is Raw -> {
                            coroutineContext.ensureActive()
                            if (finished) continue
                            val event = Json.parseToJsonElement(input.json).asObject()
                            if (event.number("requestId") != id) continue
                            when (event.text("kind")) {
                                "search_finished" -> {
                                    // Drain already accepted retries, ignoring any late stream callbacks.
                                    finished = true
                                    close()
                                }
                                "search_site_finished" -> {
                                    if (pending.isEmpty()) {
                                        val timeout = Timeout()
                                        deadline = timeout
                                        timer = launch {
                                            delay(WINDOW_MS)
                                            queue.trySend(timeout)
                                        }
                                    }
                                    pending.add(event.child("event"))
                                    if (pending.size >= BATCH_SIZE) flush()
                                }
                            }
                        }
                    }
                }
                flush(terminal = true)
            } finally {
                timer?.cancel()
                queue.cancel()
            }
        }
    }

    private companion object {
        const val BATCH_SIZE = 16
        const val WINDOW_MS = 120L
    }
}

internal fun SourceSearchState.mergeSites(sites: List<JsonObject>, terminal: Boolean = false): SourceSearchState {
    if (sites.isEmpty()) return if (terminal) copy(searching = false) else this
    // Preserve the core's stream order and tier/group metadata. A retry keeps its original position.
    val grouped = siteResults.associateByTo(LinkedHashMap()) { it.text("siteKey") }
    for (site in sites) grouped[site.text("siteKey")] = site
    return copy(siteResults = grouped.values.toList(), searching = searching && !terminal)
}
