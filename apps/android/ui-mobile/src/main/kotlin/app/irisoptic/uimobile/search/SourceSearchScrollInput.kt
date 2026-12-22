package app.irisoptic.uimobile.search

internal data class SourceSearchScrollInput(
    val querySubmission: Int,
    val siteKey: String?,
    val onlyHits: Boolean,
    val routeQuery: String = "",
)

internal fun shouldResetSourceSearchScroll(
    previous: SourceSearchScrollInput,
    current: SourceSearchScrollInput,
): Boolean = previous != current
