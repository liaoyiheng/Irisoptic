package app.irisoptic.uimobile.player

import app.irisoptic.player.engine.PlayerEngineKind

/**
 * Actions rendered on the persistent playback failure recovery card.
 */
enum class PlayerRecoveryAction {
    RETRY,
    SWITCH_LINE,
    SEARCH_SOURCES,
    SWITCH_ENGINE,
    PICK_LOCAL_VIDEO,
    BACK,
}

/**
 * Resolves the user-facing playback failure diagnostic copy, prioritizing Wave 1 sanitized
 * [diagnosticDetail] before falling back to core/engine error messages and a generic notice.
 */
fun resolvePlaybackErrorMessage(
    diagnosticDetail: String?,
    coreErrorMessage: String?,
    engineErrorMessage: String?,
    isLocal: Boolean,
): String {
    diagnosticDetail?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    coreErrorMessage?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    engineErrorMessage?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    return if (isLocal) {
        "此设备无法播放这个本地视频，请重试或切换解码引擎"
    } else {
        "播放流加载失败，请重试、切换线路或切换解码引擎"
    }
}

/**
 * Determines which recovery buttons should appear on [PlayerErrorRecoveryCard].
 * Local playback strictly hides remote-only "换线" ([PlayerRecoveryAction.SWITCH_LINE])
 * and "重新搜源" ([PlayerRecoveryAction.SEARCH_SOURCES]) actions.
 */
fun resolvePlayerRecoveryActions(
    isLocal: Boolean,
    canSwitchLine: Boolean = !isLocal,
    canSearchSources: Boolean = !isLocal,
    canPickLocalVideo: Boolean = isLocal,
): List<PlayerRecoveryAction> = buildList {
    add(PlayerRecoveryAction.RETRY)
    if (!isLocal && canSwitchLine) {
        add(PlayerRecoveryAction.SWITCH_LINE)
    }
    if (!isLocal && canSearchSources) {
        add(PlayerRecoveryAction.SEARCH_SOURCES)
    }
    add(PlayerRecoveryAction.SWITCH_ENGINE)
    if (isLocal && canPickLocalVideo) {
        add(PlayerRecoveryAction.PICK_LOCAL_VIDEO)
    }
    add(PlayerRecoveryAction.BACK)
}

/**
 * Returns the alternate decoding engine for one-tap recovery switching.
 */
fun alternatePlayerEngineKind(current: PlayerEngineKind): PlayerEngineKind = when (current) {
    PlayerEngineKind.EXO -> PlayerEngineKind.MPV
    PlayerEngineKind.MPV -> PlayerEngineKind.EXO
}
