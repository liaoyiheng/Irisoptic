package app.irisoptic.player.exo

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.ExoTimeoutException
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import app.irisoptic.player.engine.DeliveryMode
import java.net.SocketTimeoutException

internal data class ExoPlaybackFailure(val code: String, val detail: String)

@OptIn(UnstableApi::class)
internal fun exoPlaybackFailure(code: Int, cause: Throwable?, delivery: DeliveryMode): ExoPlaybackFailure {
    val causes = generateSequence(cause) { it.cause }.take(16).toList()
    causes.filterIsInstance<InvalidResponseCodeException>().firstOrNull()?.let {
        return httpPlaybackFailure(it.responseCode, it.headerFields, delivery)
    }
    val timeout = causes.filterIsInstance<ExoTimeoutException>().firstOrNull()
    return when {
        timeout != null || code == PlaybackException.ERROR_CODE_TIMEOUT -> ExoPlaybackFailure(
            "TIMEOUT", if (timeout?.timeoutOperation == ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE)
                "EXO 等待视频输出表面释放超时" else "EXO 等待播放器操作完成超时",
        )
        code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT || causes.any { it is SocketTimeoutException } ->
            ExoPlaybackFailure("NETWORK_TIMEOUT", "连接或读取视频源超时，请检查网络或切换线路")
        code in 6000..6999 -> ExoPlaybackFailure("DRM_UNSUPPORTED", "无法获取 DRM 许可或初始化受保护的视频输出")
        code == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
            code == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED || causes.any { it.hasUnsupportedCodec() } ->
            ExoPlaybackFailure("PLAYBACK_UNSUPPORTED", "设备硬解不支持当前视频编码、分辨率或配置（如 4K Dolby Vision / HEVC）")
        code == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED || code == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ->
            ExoPlaybackFailure("DECODE_FAILED", "EXO 无法初始化当前媒体的解码器")
        code in 4000..4999 || causes.any { it.javaClass.name.contains("MediaCodec", true) || it.message.orEmpty().contains("MediaCodec", true) } ->
            ExoPlaybackFailure("DECODE_FAILED", "EXO 解码媒体时失败，请切换解码器或线路")
        code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
            ExoPlaybackFailure("PARSING_CONTAINER_MALFORMED", "EXO 无法解析当前媒体封装格式，请切换解码器或线路")
        code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
            ExoPlaybackFailure("PARSING_CONTAINER_UNSUPPORTED", "EXO 不支持当前媒体封装格式，请切换解码器或线路")
        code in 3000..3999 || code == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
            code == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE || causes.any { it is UnrecognizedInputFormatException } ->
            ExoPlaybackFailure("INVALID_INPUT", "媒体源无效、已失效或封装格式无法识别，请切换线路")
        code == PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
            ExoPlaybackFailure("INVALID_INPUT", "无权读取媒体文件，请检查文件权限")
        code in 2000..2999 -> ExoPlaybackFailure("NETWORK", "读取视频源失败，请检查网络或切换线路")
        else -> ExoPlaybackFailure("INTERNAL", "EXO 播放失败（错误码 $code），请重试或切换线路")
    }
}

private fun Throwable.hasUnsupportedCodec(): Boolean =
    listOf("NoSupport", "dvhe", "dolby-vision", "dolby vision").any { message.orEmpty().contains(it, true) }

internal fun httpPlaybackFailure(
    status: Int,
    headers: Map<String, List<String>>,
    delivery: DeliveryMode,
): ExoPlaybackFailure {
    val diagnostic = if (delivery == DeliveryMode.LOOPBACK_PROXY) headers.entries
        .firstOrNull { it.key.equals("X-Iris-Proxy-Diagnostic", true) }?.value?.firstOrNull()
        ?.substringBefore(';')?.trim()?.lowercase() else null
    val (code, detail) = when (status) {
        401, 403 -> "AUTH_REQUIRED" to "视频源拒绝访问，授权可能已失效"
        404, 410 -> "INVALID_INPUT" to "视频源不存在或已失效"
        416 -> "INVALID_INPUT" to "视频源无法提供请求的字节范围，请重新加载或切换线路"
        424 -> when (diagnostic) {
            "upstream_unauthorized", "upstream_forbidden" -> "AUTH_REQUIRED" to "视频源拒绝访问，授权可能已失效"
            "upstream_not_found" -> "INVALID_INPUT" to "原视频已删除或链接已失效"
            else -> "SITE_UNAVAILABLE" to "代理无法获取上游视频，请重试或切换线路"
        }
        502 -> "SITE_UNAVAILABLE" to "网关未能从上游取得有效的视频响应"
        504 -> "NETWORK_TIMEOUT" to "网关等待上游视频源响应超时"
        else -> "NETWORK" to "视频源返回 HTTP 错误，请重试或切换线路"
    }
    val proxyDetail = diagnostic?.let(::proxyDiagnostic)
    return ExoPlaybackFailure(code, "$detail（HTTP $status）" + (proxyDetail?.let { " · $it" } ?: ""))
}

private fun proxyDiagnostic(value: String): String {
    // Response headers are untrusted. Only render known diagnostic IDs as fixed text.
    return when (value) {
        "upstream_non_media" -> "上游返回了网页或非视频数据（可能防盗链拦截或链接已失效）"
        "hls_non_m3u8" -> "上游未返回有效的播放列表（M3U8）"
        "upstream_timeout" -> "代理读取上游超时"
        "upstream_connection_failed" -> "代理无法连接上游"
        "upstream_unauthorized", "upstream_forbidden" -> "上游拒绝代理请求"
        "upstream_not_found" -> "上游媒体资源不存在"
        "upstream_bad_gateway", "upstream_invalid_response" -> "代理收到无效的上游响应"
        "upstream_range_not_satisfiable", "range_not_satisfiable" -> "上游不支持请求的字节范围"
        else -> "代理提供了未识别的诊断信息"
    }
}
