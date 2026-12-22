package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

// Keep the password out of playback targets, history and cached details.
internal suspend fun FeatureRuntime.sourceRequest(
    method: String, params: JsonObject, password: String?, onFailure: (CoreError) -> Unit,
): JsonObject? {
    val payload = if (password.isNullOrBlank()) params else params.with("sharePassword" to password)
    val result = gateway.callJson(method, payload.toString())
    currentCoroutineContext().ensureActive()
    return when (result) {
        is CoreCallResult.Success -> result.data.asObject()
        is CoreCallResult.Failure -> {
            val error = result.error
            if (error.code == "SHARE_PASSWORD_REQUIRED") {
                obj("status" to "sharePasswordRequired", "message" to error.message,
                    "sharePasswordRequirement" to error.sharePasswordRequirement)
            } else null.also { onFailure(error) }
        }
    }
}

internal fun JsonObject.passwordRequirement(action: String, key: JsonObject): JsonObject? {
    val error = child("error")
    val requirement = child("sharePasswordRequirement").ifEmpty { error.child("sharePasswordRequirement") }
    if (requirement.isNotEmpty()) return requirement
    if (text("status") != "sharePasswordRequired" && text("outcome") != "sharePasswordRequired" &&
        text("code") != "SHARE_PASSWORD_REQUIRED" && error.text("code") != "SHARE_PASSWORD_REQUIRED") return null
    return obj("action" to action, "siteKey" to key.text("siteKey"), "itemId" to key.text("itemId"),
        "message" to error.text("message", text("message", "请输入提取码")))
}

internal fun JsonObject.sniffPayload(): JsonObject? {
    val payload = listOf(this, child("playRequest"), child("sniffRequest")).firstOrNull {
        it.bool("needsSniff") || it.text("status") == "needsSniff" || it.text("outcome") == "needsSniff"
    } ?: return null
    return payload.child("sniffRequest").ifEmpty { payload }
}

internal class VodPrompts(private val flows: PlaybackFlows) {
    fun reset() {
        flows.update { it.copy(sharePasswordRequirement = null, sniffRequest = null) }
    }

    fun handle(result: JsonObject, selection: JsonObject, target: JsonObject, resumePosition: Long?): LibraryResumeOutcome? {
        result.passwordRequirement("play", target.child("mediaKey"))?.let { requirement ->
            flows.update { it.copy(sharePasswordRequirement = requirement, error = null) }
            return LibraryResumeOutcome.NeedsAuth(requirement)
        }
        val sniff = result.sniffPayload() ?: return null
        val requestId = (selection.child("state")["requestId"] as? JsonPrimitive)
            ?.takeUnless { it.isString }?.longOrNull?.takeIf { it > 0 }
        val token = (selection["loadToken"] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }
        if (requestId == null || token == null) {
            val error = CoreError("SNIFF_CONTEXT_MISSING", "网页嗅探请求已失效，请重试", true)
            flows.update { it.copy(error = error) }
            return LibraryResumeOutcome.Failed(error.message)
        }
        val request = PlaybackSniffRequest(sniff.text("sniffUrl"), sniff.child("headers"), requestId, token, resumePosition)
        flows.update { it.copy(sniffRequest = request, error = null) }
        return LibraryResumeOutcome.Started(target)
    }
}
