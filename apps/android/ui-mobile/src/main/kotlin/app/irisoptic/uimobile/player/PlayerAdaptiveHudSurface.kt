package app.irisoptic.uimobile.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.liquid.optics.DarkFrostedHudSurface
import app.irisoptic.designsystem.liquid.optics.LiquidGlassCircle
import app.irisoptic.designsystem.liquid.optics.LiquidGlassPill
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSheet
import app.irisoptic.designsystem.liquid.optics.LiquidGlassSurface
import app.irisoptic.designsystem.liquid.theme.IrisLiquidTheme
import app.irisoptic.player.engine.PlayerEngineKind
import app.irisoptic.player.engine.PlayerStats
import app.irisoptic.player.engine.VideoAspectMode
import java.util.Locale

internal val PlayerSessionSpeeds: List<Float> = listOf(
    0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f,
)

/**
 * Locks cinema playback screens, drawers, and recovery overlays to [DarkLiquidColors]
 * (`darkTheme = true`) even when the system or app shell is in Light mode.
 */
@Composable
internal fun CinemaDarkTheme(content: @Composable () -> Unit) {
    val currentConfig = IrisLiquidTheme.config
    val darkConfig = remember(currentConfig) {
        if (currentConfig.darkTheme) currentConfig else currentConfig.copy(darkTheme = true)
    }
    IrisLiquidTheme(config = darkConfig, content = content)
}

/**
 * Adaptive player HUD container switching seamlessly between Liquid Glass (SDR `TextureView`)
 * and `DarkFrostedHudSurface` (HDR10 / DRM / `SurfaceView`) to avoid hole-punch black artifacts.
 */
@Composable
fun PlayerAdaptiveHudSurface(
    isHardwareProtectedSurface: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    isSheet: Boolean = false,
    isHardwareProtectedSurfaceOverride: Boolean? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val useProtectedSurface = isHardwareProtectedSurfaceOverride ?: isHardwareProtectedSurface
    if (useProtectedSurface) {
        DarkFrostedHudSurface(
            modifier = modifier,
            shape = shape,
            content = content,
        )
    } else if (isSheet) {
        LiquidGlassSheet(
            modifier = modifier,
            shape = shape,
            adaptiveDarkOnLight = true,
            content = content,
        )
    } else {
        LiquidGlassSurface(
            modifier = modifier,
            shape = shape,
            adaptiveDarkOnLight = true,
            content = content,
        )
    }
}

@Composable
internal fun PlayerAdaptiveHudPill(
    isHardwareProtectedSurface: Boolean,
    modifier: Modifier = Modifier,
    isHardwareProtectedSurfaceOverride: Boolean? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val useProtectedSurface = isHardwareProtectedSurfaceOverride ?: isHardwareProtectedSurface
    if (useProtectedSurface) {
        DarkFrostedHudSurface(
            modifier = modifier,
            shape = RoundedCornerShape(percent = 50),
            content = content,
        )
    } else {
        LiquidGlassPill(
            modifier = modifier,
            adaptiveDarkOnLight = true,
            content = content,
        )
    }
}

@Composable
internal fun PlayerAdaptiveHudCircle(
    isHardwareProtectedSurface: Boolean,
    modifier: Modifier = Modifier,
    isHardwareProtectedSurfaceOverride: Boolean? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val useProtectedSurface = isHardwareProtectedSurfaceOverride ?: isHardwareProtectedSurface
    if (useProtectedSurface) {
        DarkFrostedHudSurface(
            modifier = modifier,
            shape = CircleShape,
            content = content,
        )
    } else {
        LiquidGlassCircle(
            modifier = modifier,
            adaptiveDarkOnLight = true,
            content = content,
        )
    }
}

internal fun formatPlayerTime(ms: Long): String {
    val safeSec = (ms.coerceAtLeast(0L) / 1000L)
    val hours = safeSec / 3600L
    val minutes = (safeSec % 3600L) / 60L
    val seconds = safeSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

internal fun formatSpeedLabel(speed: Float): String {
    val text = when {
        speed == 1f -> "1.0"
        speed == 2f -> "2.0"
        speed == 3f -> "3.0"
        speed == 0.5f -> "0.5"
        speed == 1.5f -> "1.5"
        speed == 2.5f -> "2.5"
        else -> String.format(Locale.US, "%.2f", speed)
    }
    return "${text}×"
}

internal fun aspectModeLabel(mode: VideoAspectMode): String = when (mode) {
    VideoAspectMode.FIT -> "适应"
    VideoAspectMode.FILL -> "填充"
    VideoAspectMode.RATIO_16_9 -> "16:9"
    VideoAspectMode.RATIO_4_3 -> "4:3"
    VideoAspectMode.RATIO_239 -> "2.39:1"
}

internal fun engineKindLabel(kind: PlayerEngineKind): String = when (kind) {
    PlayerEngineKind.EXO -> "Media3"
    PlayerEngineKind.MPV -> "mpv"
}

internal fun formatTransferRate(bytesPerSec: Long?): String? {
    val rate = bytesPerSec?.takeIf { it > 0L } ?: return null
    val kb = rate / 1024.0
    return if (kb >= 1024.0) {
        String.format(Locale.US, "%.1f MB/s", kb / 1024.0)
    } else {
        String.format(Locale.US, "%.0f KB/s", kb)
    }
}

internal fun formatBitrate(bps: Long?): String? {
    val rate = bps?.takeIf { it > 0L } ?: return null
    val mbps = rate / 1_000_000.0
    return if (mbps >= 1.0) {
        String.format(Locale.US, "%.2f Mbps", mbps)
    } else {
        String.format(Locale.US, "%.0f kbps", rate / 1_000.0)
    }
}

internal data class PlayerStatRow(
    val label: String,
    val value: String,
)

internal fun buildPlayerStatsRows(
    stats: PlayerStats,
    engineKind: PlayerEngineKind,
    isProtectedSurface: Boolean = false,
    protectionReason: String? = null,
): List<PlayerStatRow> {
    val rows = mutableListOf(PlayerStatRow("引擎", engineKindLabel(engineKind)))
    val w = stats.videoWidth
    val h = stats.videoHeight
    val resolution = if (w != null && h != null && w > 0 && h > 0) "${w}×${h}" else "—"
    rows += PlayerStatRow("分辨率", resolution)
    rows += PlayerStatRow("帧率", stats.fps?.takeIf { it > 0f }?.let { String.format(Locale.US, "%.0f fps", it) } ?: "—")
    rows += PlayerStatRow("解码", stats.hwDecode?.let { if (it) "硬解" else "软解" } ?: "—")
    rows += PlayerStatRow("编码", stats.videoCodec?.takeIf { it.isNotBlank() }?.uppercase(Locale.US) ?: "—")
    val rate = formatTransferRate(stats.downloadBytesPerSec) ?: "—"
    rows += PlayerStatRow("传输", rate)
    rows += PlayerStatRow("缓冲", stats.bufferedDurationMs?.takeIf { it >= 0L }?.let { "${it / 1000L}s" } ?: "—")
    if (isProtectedSurface) {
        rows += PlayerStatRow("输出", protectionReason?.takeIf(String::isNotBlank) ?: "保护表面")
    }
    return rows
}

internal fun formatPlayerStatsCompact(
    stats: PlayerStats,
    engineKind: PlayerEngineKind,
    isProtectedSurface: Boolean = false,
    protectionReason: String? = null,
): String {
    val parts = mutableListOf(engineKindLabel(engineKind))
    val w = stats.videoWidth
    val h = stats.videoHeight
    if (w != null && h != null && w > 0 && h > 0) parts += "${w}×${h}"
    stats.fps?.takeIf { it > 0f }?.let { parts += String.format(Locale.US, "%.0ffps", it) }
    stats.hwDecode?.let { parts += if (it) "硬解" else "软解" }
    stats.videoCodec?.takeIf { it.isNotBlank() }?.let { parts += it.uppercase(Locale.US) }
    if (isProtectedSurface) {
        parts += protectionReason?.takeIf(String::isNotBlank) ?: "保护表面"
    }
    formatTransferRate(stats.downloadBytesPerSec)?.let { parts += it }
    stats.bufferedDurationMs?.takeIf { it >= 0L }?.let { parts += "缓冲 ${it / 1000L}s" }
    return parts.joinToString(" · ")
}

internal object PlayerIcons {
    private val Ink = SolidColor(Color.White)

    val Lock: ImageVector by lazy {
        strokeIcon("Lock", "M7 11V8a5 5 0 0 1 10 0v3", "M6 11h12a1.8 1.8 0 0 1 1.8 1.8v6.4A1.8 1.8 0 0 1 18 21H6a1.8 1.8 0 0 1-1.8-1.8v-6.4A1.8 1.8 0 0 1 6 11Z")
    }
    val Unlock: ImageVector by lazy {
        strokeIcon("Unlock", "M7 11V8a5 5 0 0 1 9.5-2.2", "M6 11h12a1.8 1.8 0 0 1 1.8 1.8v6.4A1.8 1.8 0 0 1 18 21H6a1.8 1.8 0 0 1-1.8-1.8v-6.4A1.8 1.8 0 0 1 6 11Z")
    }
    val Info: ImageVector by lazy {
        strokeIcon("Info", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18Z", "M12 11v5", "M12 8h.01")
    }
    val Pip: ImageVector by lazy {
        strokeIcon("Pip", "M3.5 6.5A2 2 0 0 1 5.5 4.5h13a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-11Z", "M12.5 11.5h5.5v4.5h-5.5z")
    }
    val Rewind10: ImageVector by lazy {
        strokeIcon("Rewind10", "M11.5 5.5 7 9l4.5 3.5", "M7.5 9h5a5.5 5.5 0 1 1-4.8 8.2")
    }
    val Forward10: ImageVector by lazy {
        strokeIcon("Forward10", "M12.5 5.5 17 9l-4.5 3.5", "M16.5 9h-5a5.5 5.5 0 1 0 4.8 8.2")
    }
    val Prev: ImageVector by lazy {
        strokeIcon("Prev", "M6 6v12", "M18 6.5 10 12l8 5.5V6.5Z")
    }
    val Next: ImageVector by lazy {
        strokeIcon("Next", "M18 6v12", "M6 6.5 14 12l-8 5.5V6.5Z")
    }
    val Volume: ImageVector by lazy {
        strokeIcon("Volume", "M4.5 9.5h3.5l4.8-4v13l-4.8-4H4.5v-5Z", "M16.2 9.2a4.2 4.2 0 0 1 0 5.6", "M18.8 6.8a7.4 7.4 0 0 1 0 10.4")
    }
    val VolumeMute: ImageVector by lazy {
        strokeIcon("VolumeMute", "M4.5 9.5h3.5l4.8-4v13l-4.8-4H4.5v-5Z", "m16 9.5 5 5m0-5-5 5")
    }
    val FullscreenEnter: ImageVector by lazy {
        strokeIcon("FullscreenEnter", "M4.5 9V5.5A1 1 0 0 1 5.5 4.5H9", "M15 4.5h3.5a1 1 0 0 1 1 1V9", "M19.5 15v3.5a1 1 0 0 1-1 1H15", "M9 19.5H5.5a1 1 0 0 1-1-1V15")
    }
    val FullscreenExit: ImageVector by lazy {
        strokeIcon("FullscreenExit", "M9 4.5V8a1 1 0 0 1-1 1H4.5", "M15 4.5V8a1 1 0 0 0 1 1h3.5", "M15 19.5V16a1 1 0 0 1 1-1h3.5", "M9 19.5V16a1 1 0 0 0-1-1H4.5")
    }
    val Episodes: ImageVector by lazy {
        strokeIcon("Episodes", "M4.5 7h15M4.5 12h15M4.5 17h10")
    }
    val Bolt: ImageVector by lazy {
        fillIcon("Bolt", "M13.2 2.8 5.5 13.2h5.4l-1.1 8 7.7-10.4h-5.4l1.1-8Z")
    }
    val Sliders: ImageVector by lazy {
        strokeIcon("Sliders", "M4 7h16M4 12h16M4 17h16", "M9 5v4M15 10v4M10 15v4")
    }

    private fun parse(d: String) = PathParser().parsePathString(d).toNodes()

    private fun strokeIcon(name: String, vararg paths: String, strokeWidth: Float = 1.8f): ImageVector =
        ImageVector.Builder(
            name = "PlayerIcons.$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            paths.forEach { d ->
                addPath(
                    pathData = parse(d),
                    stroke = Ink,
                    strokeLineWidth = strokeWidth,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun fillIcon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(
            name = "PlayerIcons.$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            paths.forEach { d ->
                addPath(pathData = parse(d), fill = Ink, pathFillType = PathFillType.NonZero)
            }
        }.build()
}
