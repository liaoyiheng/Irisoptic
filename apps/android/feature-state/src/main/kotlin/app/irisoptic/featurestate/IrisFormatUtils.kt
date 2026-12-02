package app.irisoptic.featurestate

import java.util.Locale
import uniffi.iris_ffi.FfiPanVerifyResult

/**
 * Shared formatting helpers for file sizes, transfer speeds, pan names, and credential verification summaries.
 */
object IrisFormatUtils {
    private const val KB = 1024.0
    private const val MB = KB * 1024.0
    private const val GB = MB * 1024.0
    private const val TB = GB * 1024.0

    fun formatBytes(bytes: ULong): String {
        val value = bytes.toDouble()
        return when {
            value >= TB -> String.format(Locale.US, "%.2f TB", value / TB)
            value >= GB -> String.format(Locale.US, "%.2f GB", value / GB)
            value >= MB -> String.format(Locale.US, "%.1f MB", value / MB)
            value >= KB -> String.format(Locale.US, "%.1f KB", value / KB)
            else -> "$bytes B"
        }
    }

    fun formatBytes(bytes: Long): String =
        formatBytes(if (bytes <= 0L) 0uL else bytes.toULong())

    fun formatSpeed(bytesPerSec: ULong): String =
        if (bytesPerSec == 0uL) "" else "${formatBytes(bytesPerSec)}/s"

    fun panDisplayName(panId: String?): String {
        val trimmed = panId?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return when (trimmed.lowercase(Locale.ROOT)) {
            "quark" -> "夸克网盘"
            "uc" -> "UC 网盘"
            "aliyun", "aliyundrive" -> "阿里云盘"
            "baidu" -> "百度网盘"
            "p115", "115" -> "115 网盘"
            "p189", "189" -> "天翼云盘"
            "p123", "123" -> "123 云盘"
            "p139", "139" -> "移动云盘"
            "xunlei" -> "迅雷云盘"
            else -> trimmed
        }
    }

    fun formatPanVerifySummary(result: FfiPanVerifyResult): String {
        if (!result.valid) {
            return result.message?.takeIf { it.isNotBlank() }
                ?: "校验失败（${result.errorCode?.takeIf { it.isNotBlank() } ?: "INVALID"}）"
        }
        val parts = buildList {
            result.nickname?.takeIf { it.isNotBlank() }?.let { add("昵称：$it") }
            when (result.isVip) {
                true -> add("VIP${result.vipExpireAt?.takeIf { it.isNotBlank() }?.let { "（至 $it）" }.orEmpty()}")
                false -> add("非 VIP")
                null -> Unit
            }
            val total = result.totalBytes
            if (total != null && total > 0uL) {
                add("容量：${formatBytes(result.usedBytes ?: 0uL)} / ${formatBytes(total)}")
            }
        }
        return parts.joinToString(" · ").ifBlank {
            result.message?.takeIf { it.isNotBlank() } ?: "凭证校验通过"
        }
    }
}
