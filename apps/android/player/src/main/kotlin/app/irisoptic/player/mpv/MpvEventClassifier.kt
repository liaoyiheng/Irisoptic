package app.irisoptic.player.mpv

import `is`.xyz.mpv.MPVNode

internal enum class MpvEndFileOutcome {
    ENDED,
    ERROR,
    IGNORE,
}

internal data class MpvEndFileResolution(
    val outcome: MpvEndFileOutcome,
    val errorMessage: String? = null,
)

internal fun resolveMpvEndFileEvent(
    data: MPVNode,
    hasLoadedFile: Boolean,
    hasRenderedFirstFrame: Boolean,
    eofReached: Boolean?,
): MpvEndFileResolution {
    val map = data.asMap()
    val reasonNode = map?.get("reason")
    val fileError = map?.get("file_error")?.asString()
        ?: map?.get("error")?.asString()
        ?: map?.get("error")?.asInt()?.takeIf { it != 0L }?.let { "error code $it" }
    return classifyMpvEndFileEvent(
        reasonString = reasonNode?.asString(),
        reasonCode = reasonNode?.asInt(),
        fileError = fileError,
        hasLoadedFile = hasLoadedFile,
        hasRenderedFirstFrame = hasRenderedFirstFrame,
        eofReached = eofReached,
    )
}

internal fun classifyMpvEndFileEvent(
    reasonString: String?,
    reasonCode: Long?,
    fileError: String?,
    hasLoadedFile: Boolean,
    hasRenderedFirstFrame: Boolean,
    eofReached: Boolean?,
): MpvEndFileResolution {
    val normalizedReason = reasonString?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        ?: when (reasonCode) {
            0L -> "eof"
            2L -> "stop"
            3L -> "quit"
            4L -> "error"
            5L -> "redirect"
            else -> null
        }
    val cleanError = fileError
        ?.trim()
        ?.takeIf { it.isNotEmpty() && !it.equals("success", ignoreCase = true) }

    return when (normalizedReason) {
        "error" -> MpvEndFileResolution(
            outcome = MpvEndFileOutcome.ERROR,
            errorMessage = if (cleanError != null) {
                "libmpv 播放失败: $cleanError"
            } else {
                "libmpv 播放失败: 媒体加载或解码错误"
            },
        )
        "stop", "quit", "redirect" -> MpvEndFileResolution(MpvEndFileOutcome.IGNORE)
        "eof" -> {
            if (!hasLoadedFile && !hasRenderedFirstFrame) {
                MpvEndFileResolution(
                    outcome = MpvEndFileOutcome.ERROR,
                    errorMessage = if (cleanError != null) {
                        "libmpv 加载失败: $cleanError"
                    } else {
                        "libmpv 播放异常结束: 未加载首帧即终止"
                    },
                )
            } else {
                MpvEndFileResolution(MpvEndFileOutcome.ENDED)
            }
        }
        else -> when {
            cleanError != null -> MpvEndFileResolution(
                outcome = MpvEndFileOutcome.ERROR,
                errorMessage = "libmpv 播放失败: $cleanError",
            )
            !hasLoadedFile && !hasRenderedFirstFrame -> MpvEndFileResolution(
                outcome = MpvEndFileOutcome.ERROR,
                errorMessage = "libmpv 播放异常结束: 未成功加载媒体流",
            )
            eofReached == true -> MpvEndFileResolution(MpvEndFileOutcome.ENDED)
            else -> MpvEndFileResolution(
                outcome = MpvEndFileOutcome.ERROR,
                errorMessage = "libmpv 播放异常中断",
            )
        }
    }
}

internal fun resolveMpvHardwareDecodeActive(
    preferSoftware: Boolean,
    hwdecCurrent: String?,
    hasLoadedVideo: Boolean,
): Boolean {
    if (preferSoftware) return false
    val normalized = hwdecCurrent?.trim()
    if (normalized.isNullOrEmpty()) return true
    if (normalized.equals("no", ignoreCase = true)) {
        return !hasLoadedVideo
    }
    return true
}
