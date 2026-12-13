package app.irisoptic.uitv

import app.irisoptic.featurestate.SearchMode

internal enum class TvBackAction { CLOSE_OVERLAY, EXIT_RECEIVER, HIDE_OSD, EXIT_FULLSCREEN, POP_PAGE, LEAVE_SECTION }

internal object TvBackStack {
    fun next(hasOverlay: Boolean, fullscreen: Boolean, pageDepth: Int, receiver: Boolean = false, hud: Boolean = false): TvBackAction = when {
        hasOverlay -> TvBackAction.CLOSE_OVERLAY
        receiver -> TvBackAction.EXIT_RECEIVER
        fullscreen && hud -> TvBackAction.HIDE_OSD
        fullscreen -> TvBackAction.EXIT_FULLSCREEN
        pageDepth > 0 -> TvBackAction.POP_PAGE
        else -> TvBackAction.LEAVE_SECTION
    }
}

internal class TvFocusState<K> {
    private val remembered = mutableMapOf<String, K>()

    fun onFocus(route: String, key: K) { remembered[route] = key }
    fun rememberKey(route: String): K? = remembered[route]
    fun restore(route: String, available: Collection<K>): K? = remembered[route]?.takeIf { it in available }
    fun forget(route: String) { remembered.remove(route) }
}

internal class TvFocusEngine {
    val memory = TvFocusState<Any>()
    val railMemory = TvFocusState<Any>()
    val scrollMemory = mutableMapOf<String, Int>()
    private val trapStack = mutableListOf<String>()
    private var lastDirectionalMs: Long? = null

    fun pushTrap(route: String) {
        trapStack.remove(route)
        trapStack.add(route)
    }

    fun popTrap(route: String) {
        val index = trapStack.lastIndexOf(route)
        if (index >= 0) trapStack.removeAt(index)
    }

    fun activeTrap(): String? = trapStack.lastOrNull()

    fun allowDirection(timeMs: Long, repeated: Boolean): Boolean {
        if (repeated && lastDirectionalMs?.let { timeMs - it < 78 } == true) return false
        lastDirectionalMs = timeMs
        return true
    }
}

internal enum class TvDirection(val x: Float, val y: Float) {
    LEFT(-1f, 0f), RIGHT(1f, 0f), UP(0f, -1f), DOWN(0f, 1f)
}

internal class TvSearchInputGate {
    private var consumed = false

    fun accept(route: String, mode: SearchMode, eventRoute: String, eventMode: String, submission: String, text: String): String? {
        if (consumed || route != eventRoute || mode.wireName != eventMode || submission.isBlank() || text.isBlank()) return null
        consumed = true
        return text
    }
}

internal fun tvReceiverAvailable(canSend: Boolean, canReceive: Boolean): Boolean = canReceive && !canSend
