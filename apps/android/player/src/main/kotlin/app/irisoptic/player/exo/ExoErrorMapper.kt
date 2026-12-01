package app.irisoptic.player.exo

import androidx.media3.common.PlaybackException

enum class PlaybackErrorCategory {
    NETWORK,
    HTTP,
    FORMAT,
    DECODE,
    DRM,
    UNKNOWN,
}

data class MappedPlaybackError(
    val category: PlaybackErrorCategory,
    val errorCode: Int,
    val summary: String,
    val detail: String,
) {
    fun formatDisplay(): String = "[$category/$errorCode] $summary: $detail"
}

object ExoErrorMapper {
    fun map(exception: PlaybackException): MappedPlaybackError {
        val causeMessage = exception.cause?.message
        val message = buildString {
            append(exception.errorCodeName)
            if (!exception.message.isNullOrBlank()) {
                append(" - ")
                append(exception.message)
            }
            if (!causeMessage.isNullOrBlank() && causeMessage != exception.message) {
                append(" (")
                append(causeMessage)
                append(")")
            }
        }
        return mapErrorCode(exception.errorCode, message)
    }

    fun mapErrorCode(errorCode: Int, message: String? = null): MappedPlaybackError {
        val category = classify(errorCode)
        val summary = when (category) {
            PlaybackErrorCategory.NETWORK -> "网络连接异常"
            PlaybackErrorCategory.HTTP -> "HTTP 媒体源错误"
            PlaybackErrorCategory.FORMAT -> "媒体格式或容器不支持"
            PlaybackErrorCategory.DECODE -> "音视频解码失败"
            PlaybackErrorCategory.DRM -> "DRM 授权或解密失败"
            PlaybackErrorCategory.UNKNOWN -> "播放器未知错误"
        }
        val detail = message?.takeIf { it.isNotBlank() } ?: "code=$errorCode"
        return MappedPlaybackError(
            category = category,
            errorCode = errorCode,
            summary = summary,
            detail = detail,
        )
    }

    private fun classify(errorCode: Int): PlaybackErrorCategory = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        -> PlaybackErrorCategory.HTTP

        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        -> PlaybackErrorCategory.NETWORK

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        -> PlaybackErrorCategory.FORMAT

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        -> PlaybackErrorCategory.DECODE

        PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
        PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
        PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
        PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
        PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
        PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
        PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
        PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED,
        -> PlaybackErrorCategory.DRM

        else -> PlaybackErrorCategory.UNKNOWN
    }
}
