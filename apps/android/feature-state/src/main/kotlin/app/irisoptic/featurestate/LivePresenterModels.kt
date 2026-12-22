package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject

internal data class RoomBrowse(
    val platform: String?,
    val page: Int,
    val append: Boolean,
    val categoryId: String? = null,
    val home: Boolean = false,
    val autoplay: Boolean = false,
    val loadCategories: Boolean = false,
)

internal fun List<JsonObject>.appendRooms(page: List<JsonObject>) =
    (this + page).distinctBy { it.text("platform") to it.text("roomId") }

internal class LibraryCollection(
    private val runtime: FeatureRuntime,
    private val list: suspend IrisCoreGateway.() -> CoreCallResult,
    private val publish: (List<JsonObject>) -> Unit,
) {
    private var refreshJob: Job? = null

    private var notifyFailure = false

    fun refresh(reportFailure: Boolean = true, force: Boolean = false) {
        if (!force && refreshJob?.isActive == true) {
            notifyFailure = notifyFailure || reportFailure
            return
        }
        notifyFailure = reportFailure
        refreshJob?.cancel()
        refreshJob = runtime.launch {
            val result = list(runtime.gateway)
            currentCoroutineContext().ensureActive()
            when (result) {
                is CoreCallResult.Success -> publish(runtime.offMain { result.data.asObject().items("items") })
                is CoreCallResult.Failure -> if (notifyFailure) runtime.notify(result)
            }
        }
    }

    fun mutate(operation: suspend IrisCoreGateway.() -> CoreCallResult) {
        runtime.launch {
            when (val result = operation(runtime.gateway)) {
                is CoreCallResult.Success -> refresh(force = true)
                is CoreCallResult.Failure -> runtime.notify(result)
            }
        }
    }
}
