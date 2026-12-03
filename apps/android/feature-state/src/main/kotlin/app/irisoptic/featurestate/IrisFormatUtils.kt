package app.irisoptic.featurestate

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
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

    fun formatNextEpisodeCountdown(
        airDate: String?,
        label: String?,
        fallbackToLabelWhenNoDate: Boolean = false,
    ): String? {
        val cleanDate = airDate?.trim()?.takeIf { it.isNotEmpty() }
            ?: return if (fallbackToLabelWhenNoDate) label?.trim()?.takeIf { it.isNotEmpty() } else null
        val parsedMillis = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(cleanDate)?.time
        }.getOrNull()
        val countdown = if (parsedMillis != null) {
            val todayCal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val diffDays = TimeUnit.MILLISECONDS.toDays(parsedMillis - todayCal.timeInMillis)
            when {
                diffDays > 0L -> "还有 $diffDays 天 ($cleanDate)"
                diffDays == 0L -> "今日播出 ($cleanDate)"
                else -> cleanDate
            }
        } else {
            cleanDate
        }
        val prefix = label?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it · " }.orEmpty()
        return "$prefix$countdown"
    }
}
