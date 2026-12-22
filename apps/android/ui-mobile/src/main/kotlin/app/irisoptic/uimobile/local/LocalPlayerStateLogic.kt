package app.irisoptic.uimobile.local

/**
 * Resolves the active local media URI across recompositions and configuration changes (e.g. rotation).
 *
 * - If [routeUri] differs from [lastRouteUri] and is non-blank, navigation supplied a new target URI
 *   so [routeUri] takes precedence.
 * - Otherwise (same route re-entering composition after rotation/recreation), an existing user-picked
 *   [savedActiveUri] is preserved instead of being overwritten by the stale initial [routeUri].
 */
fun resolveActiveLocalMediaUri(
    routeUri: String?,
    savedActiveUri: String?,
    lastRouteUri: String?,
): String? {
    val normalizedRoute = routeUri?.trim()?.takeIf { it.isNotEmpty() }
    val normalizedSaved = savedActiveUri?.trim()?.takeIf { it.isNotEmpty() }
    val normalizedLastRoute = lastRouteUri?.trim()?.takeIf { it.isNotEmpty() }

    if (normalizedRoute != null && normalizedRoute != normalizedLastRoute) {
        return normalizedRoute
    }
    return normalizedSaved ?: normalizedRoute
}

/**
 * Returns true only when [resolvedUri] is non-blank and has not already been opened by the current
 * local player session, preventing redundant `openLocalFile` calls during rotation/recomposition.
 */
fun shouldOpenLocalMediaOnRouteEffect(
    resolvedUri: String?,
    lastOpenedUri: String?,
): Boolean {
    val target = resolvedUri?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    val opened = lastOpenedUri?.trim()?.takeIf { it.isNotEmpty() }
    return target != opened
}
