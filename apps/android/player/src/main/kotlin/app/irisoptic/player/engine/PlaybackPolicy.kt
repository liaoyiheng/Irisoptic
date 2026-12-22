package app.irisoptic.player.engine

import androidx.media3.common.MimeTypes
import java.net.URI

internal fun surfaceReason(requireProtected: Boolean = false, drm: Boolean = false): String? = when {
    drm -> "DRM"
    requireProtected -> "REQUIRED"
    else -> null
}

internal fun PlayerSnapshot.withSurface(reason: String?) = copy(
    isHardwareProtectedSurface = reason == "DRM" || reason == "REQUIRED",
    surfaceProtectionReason = reason.takeIf { it == "DRM" || it == "REQUIRED" },
)

internal fun String.isLocalUri(): Boolean = startsWith("content://") || startsWith("file:/")

internal fun PlaybackMediaSpec.forPlayback(): PlaybackMediaSpec {
    if (!uri.isLocalUri()) return this
    return copy(delivery = DeliveryMode.LOCAL_FILE, headers = emptyMap(), subtitles = subtitles.filter { it.uri.isLocalUri() })
}

internal fun SubtitleSpec.asLocalVtt(): SubtitleSpec? {
    if (!uri.isLocalUri() || (mimeType != null && !mimeType.equals(MimeTypes.TEXT_VTT, true))) return null
    val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
    if (parsed.path.isNullOrBlank() || (parsed.scheme == "content") != !parsed.authority.isNullOrEmpty()) return null
    if (parsed.scheme == "file" && !parsed.path.endsWith(".vtt", ignoreCase = true)) return null
    // SAF document IDs often contain no filename. Validate their WebVTT header while parsing.
    return copy(mimeType = MimeTypes.TEXT_VTT)
}
