package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject

internal class PlaybackSniffHandoff(
    private val runtime: FeatureRuntime,
    private val mutable: PlaybackFlows,
    private val prompts: VodPrompts,
    private val showError: (CoreError) -> Unit,
    private val load: (PlaybackSniffRequest, JsonObject) -> Unit,
) {
    private val state = mutable.state
    private var sniffSubmission: PlaybackSniffRequest? = null
    private var command: Job? = null

    fun reset() {
        command?.cancel()
        command = null
        sniffSubmission = null
    }

    fun submit(request: PlaybackSniffRequest, result: PlaybackSniffResult) {
        if (state.value.sniffRequest !== request) return
        val cancelled = result == PlaybackSniffResult.Cancelled
        if (sniffSubmission === request && !cancelled) return
        if (sniffSubmission === request) command?.cancel()
        sniffSubmission = request
        if (cancelled) mutable.update { it.copy(sniffRequest = null, sniffCancelled = true) }
        command = runtime.launch {
            val reply = runtime.gateway.callJson("playback.sniff_result", result.params(request).toString())
            currentCoroutineContext().ensureActive()
            if (sniffSubmission !== request ||
                (!cancelled && state.value.sniffRequest !== request)) return@launch
            sniffSubmission = null
            prompts.reset()
            when (reply) {
                is CoreCallResult.Success -> acceptSniffReply(request, result, reply.data.asObject())
                is CoreCallResult.Failure -> {
                    showSniffHandoffError()
                    // The core validates this confirmation before consuming the pending attempt.
                    // The closed probe is being abandoned. A retry starts a fresh attempt.
                    if (result is PlaybackSniffResult.Confirmed && reply.error.code == "INVALID_INPUT" &&
                        !reply.error.retryable && state.value.sniffRequest == null
                    ) {
                        val cancellation = PlaybackSniffResult.Cancelled.params(request)
                        runtime.gateway.callJson("playback.sniff_result", cancellation.toString())
                    }
                }
            }
        }
    }

    private fun acceptSniffReply(request: PlaybackSniffRequest, result: PlaybackSniffResult, reply: JsonObject) {
        val outcome = reply.text("outcome")
        if (outcome == "ignored") return
        when (result) {
            is PlaybackSniffResult.Confirmed -> {
                val media = reply.confirmedMedia(request, result.format)
                if (media == null) showSniffHandoffError()
                else load(request, media)
            }
            is PlaybackSniffResult.Failure -> when {
                outcome != "failed" -> showSniffHandoffError()
                result == PlaybackSniffResult.Failure.PAGE_LOAD ->
                    showError(CoreError("SNIFF_PAGE_LOAD_FAILED", "嗅探网页加载失败，请重试或切换线路", true))
                else -> showError(CoreError("SNIFF_NO_MEDIA", "网页中未找到可播放的媒体，请切换线路", true))
            }
            PlaybackSniffResult.Cancelled -> if (outcome != "cancelled") showSniffHandoffError()
        }
    }

    private fun showSniffHandoffError() =
        showError(CoreError("SNIFF_HANDOFF_FAILED", "嗅探结果交接失败，请重试或切换线路", true))
}
