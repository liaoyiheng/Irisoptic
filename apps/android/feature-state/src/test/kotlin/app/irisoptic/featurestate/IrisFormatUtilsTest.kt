package app.irisoptic.featurestate

import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.iris_ffi.FfiPanVerifyResult

class IrisFormatUtilsTest {

    @Test
    fun formatBytes_ulongAndLongBoundaries() {
        assertEquals("0 B", IrisFormatUtils.formatBytes(0uL))
        assertEquals("512 B", IrisFormatUtils.formatBytes(512uL))
        assertEquals("1.0 KB", IrisFormatUtils.formatBytes(1024uL))
        assertEquals("1.5 MB", IrisFormatUtils.formatBytes(1_572_864uL))
        assertEquals("2.00 GB", IrisFormatUtils.formatBytes(2L * 1024L * 1024L * 1024L))
        assertEquals("1.00 TB", IrisFormatUtils.formatBytes(1024uL * 1024uL * 1024uL * 1024uL))
        assertEquals("0 B", IrisFormatUtils.formatBytes(-100L))
        assertEquals("0 B", IrisFormatUtils.formatBytes(Long.MIN_VALUE))
    }

    @Test
    fun formatSpeed_handlesZeroAndNonZero() {
        assertEquals("", IrisFormatUtils.formatSpeed(0uL))
        assertEquals("512 B/s", IrisFormatUtils.formatSpeed(512uL))
        assertEquals("12.5 MB/s", IrisFormatUtils.formatSpeed(13_107_200uL))
    }

    @Test
    fun panDisplayName_coversAllNinePansAndAliases() {
        val expected = mapOf(
            "quark" to "夸克网盘",
            "QUARK" to "夸克网盘",
            "uc" to "UC 网盘",
            "aliyun" to "阿里云盘",
            "aliyundrive" to "阿里云盘",
            "baidu" to "百度网盘",
            "p115" to "115 网盘",
            "115" to "115 网盘",
            "p189" to "天翼云盘",
            "189" to "天翼云盘",
            "p123" to "123 云盘",
            "123" to "123 云盘",
            "p139" to "移动云盘",
            "139" to "移动云盘",
            "xunlei" to "迅雷云盘",
        )
        expected.forEach { (id, label) ->
            assertEquals(label, IrisFormatUtils.panDisplayName(id))
        }
        assertEquals("custom_pan", IrisFormatUtils.panDisplayName(" custom_pan "))
        assertEquals("", IrisFormatUtils.panDisplayName(null))
        assertEquals("", IrisFormatUtils.panDisplayName("  "))
    }

    @Test
    fun formatPanVerifySummary_formatsValidAndInvalidResults() {
        val vipResult = FfiPanVerifyResult(
            valid = true,
            nickname = "Alice",
            isVip = true,
            vipExpireAt = "2027-01-01",
            usedBytes = 1024uL * 1024uL * 1024uL,
            totalBytes = 10uL * 1024uL * 1024uL * 1024uL,
            errorCode = null,
            message = null,
        )
        assertEquals(
            "昵称：Alice · VIP（至 2027-01-01） · 容量：1.00 GB / 10.00 GB",
            IrisFormatUtils.formatPanVerifySummary(vipResult),
        )

        val nonVipMinimal = FfiPanVerifyResult(
            valid = true,
            nickname = null,
            isVip = false,
            vipExpireAt = null,
            usedBytes = null,
            totalBytes = 0uL,
            errorCode = null,
            message = null,
        )
        assertEquals("非 VIP", IrisFormatUtils.formatPanVerifySummary(nonVipMinimal))

        val fallbackValid = FfiPanVerifyResult(
            valid = true,
            nickname = null,
            isVip = null,
            vipExpireAt = null,
            usedBytes = null,
            totalBytes = null,
            errorCode = null,
            message = null,
        )
        assertEquals("凭证校验通过", IrisFormatUtils.formatPanVerifySummary(fallbackValid))

        val invalidWithCode = FfiPanVerifyResult(
            valid = false,
            nickname = null,
            isVip = null,
            vipExpireAt = null,
            usedBytes = null,
            totalBytes = null,
            errorCode = "EXPIRED",
            message = "",
        )
        assertEquals("校验失败（EXPIRED）", IrisFormatUtils.formatPanVerifySummary(invalidWithCode))

        val invalidWithMsg = invalidWithCode.copy(message = "Cookie 已过期")
        assertEquals("Cookie 已过期", IrisFormatUtils.formatPanVerifySummary(invalidWithMsg))
    }
}
