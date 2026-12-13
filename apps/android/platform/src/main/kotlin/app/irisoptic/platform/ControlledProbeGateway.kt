package app.irisoptic.platform

import java.net.URI

/** The host may run only registered probe policies, scoped to the supplied request ID. */
interface ControlledProbeGateway {
    suspend fun probe(request: ControlledProbeRequest): ControlledProbeResult
}

enum class ControlledProbePurpose { Media, Authorization }

class ControlledProbeRequest(
    val requestId: String,
    val policyId: String,
    val purpose: ControlledProbePurpose,
    val entryUri: URI,
) {
    init {
        require(requestId.isNotBlank() && policyId.isNotBlank()) { "A request and policy are required" }
        require(entryUri.scheme.equals("https", ignoreCase = true) && entryUri.host != null && entryUri.userInfo == null) {
            "A valid HTTPS probe entry is required"
        }
    }
}

sealed interface ControlledProbeResult {
    data object Unavailable : ControlledProbeResult
    class MediaCandidate(val uri: URI) : ControlledProbeResult

    /** Single callback for the active policy. The host validates the redirect and state before delivery. */
    class AuthorizationCallback(val redirectUri: URI) : ControlledProbeResult
}

object DisabledControlledProbeGateway : ControlledProbeGateway {
    override suspend fun probe(request: ControlledProbeRequest): ControlledProbeResult = ControlledProbeResult.Unavailable
}
