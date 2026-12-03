package app.irisoptic.featurestate

import java.util.Locale
import uniffi.iris_ffi.FfiSiteDescriptor

/** Measured playback capability declared by `capabilities.play` in `sites.json`. */
enum class SitePlayCapability(val wire: String, val sortRank: Int) {
    M3U8("m3u8", 0),
    PAN("pan", 1),
    PARSE("parse", 2),
    NONE("none", 3),
    ;

    companion object {
        fun fromWire(raw: String?): SitePlayCapability? {
            return when (raw?.trim()?.lowercase(Locale.ROOT)) {
                "m3u8" -> M3U8
                "pan" -> PAN
                "parse" -> PARSE
                "none" -> NONE
                else -> null
            }
        }
    }
}

private val PLAY_CAP_REGEX = Regex(""""playCapability"\s*:\s*"([^"]+)"""")
private val PIC_REFERER_REGEX = Regex(""""picReferer"\s*:\s*"([^"]+)"""")

fun parseSitePlayCapability(ext: String?): SitePlayCapability? {
    val raw = ext?.trim().orEmpty()
    if (!raw.startsWith("{")) return null
    val match = PLAY_CAP_REGEX.find(raw) ?: return null
    return SitePlayCapability.fromWire(match.groupValues.getOrNull(1))
}

fun parseSitePicReferer(ext: String?): String? {
    val raw = ext?.trim().orEmpty()
    if (!raw.startsWith("{")) return null
    val value = PIC_REFERER_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) {
        return value.replace("\\/", "/")
    }
    return null
}

fun FfiSiteDescriptor.playCapability(): SitePlayCapability? = parseSitePlayCapability(ext)

fun FfiSiteDescriptor.isUnplayableSite(): Boolean = playCapability() == SitePlayCapability.NONE

fun FfiSiteDescriptor.searchSortRank(): Int =
    playCapability()?.sortRank ?: SitePlayCapability.PARSE.sortRank

fun extractUrlOrigin(rawUrl: String?): String? {
    val trimmed = rawUrl?.trim().orEmpty()
    val scheme: String
    val rest: String
    when {
        trimmed.startsWith("https://", ignoreCase = true) -> {
            scheme = "https"
            rest = trimmed.substring(8)
        }
        trimmed.startsWith("http://", ignoreCase = true) -> {
            scheme = "http"
            rest = trimmed.substring(7)
        }
        else -> return null
    }
    val endIdx = rest.indexOfAny(charArrayOf('/', '?', '#', '@')).let { if (it < 0) rest.length else it }
    val authority = rest.substring(0, endIdx).trim()
    if (authority.isEmpty() || authority.any { it.isWhitespace() }) return null
    return "$scheme://$authority/"
}

fun isLocalStreamProxyUrl(url: String?): Boolean {
    val lower = url?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return lower.startsWith("http://127.0.0.1:") ||
        lower.startsWith("http://localhost:") ||
        lower.startsWith("http://[::1]:")
}

fun ensurePlayRefererHeader(
    headers: Map<String, String>,
    fallbackPageUrl: String?,
    siteExt: String?,
    streamUrl: String,
): Map<String, String> {
    if (isLocalStreamProxyUrl(streamUrl)) return headers
    val hasReferer = headers.entries.any { (k, v) ->
        k.equals("Referer", ignoreCase = true) && v.isNotBlank()
    }
    if (hasReferer) return headers

    val fallbackOrigin = extractUrlOrigin(fallbackPageUrl)
        ?: extractUrlOrigin(parseSitePicReferer(siteExt))
        ?: extractUrlOrigin(streamUrl)
        ?: return headers

    return headers + ("Referer" to fallbackOrigin)
}
