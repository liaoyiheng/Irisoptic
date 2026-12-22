package app.irisoptic.uimobile.local

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Cinema player icons used exclusively by the local video player HUD,
 * matching the 24dp stroke vector grammar of `LiquidIcons`.
 */
internal object LocalPlayerIcons {
    private val Ink = SolidColor(Color.White)

    val Sliders: ImageVector by lazy {
        strokeIcon(
            "Sliders",
            "M4 7h16M4 12h16M4 17h16",
            "M9 5v4M15 10v4M10 15v4",
        )
    }

    val Rewind10: ImageVector by lazy {
        strokeIcon(
            "Rewind10",
            "M12 5a7.5 7.5 0 1 1-7.2 9.6",
            "M12 5 9 2.8M12 5 9.2 7.6",
            "M9.4 10.5v4.5M14.3 10.5a1.5 1.5 0 0 1 1.5 1.5v1.5a1.5 1.5 0 0 1-3 0V12a1.5 1.5 0 0 1 1.5-1.5Z",
        )
    }

    val Forward10: ImageVector by lazy {
        strokeIcon(
            "Forward10",
            "M12 5a7.5 7.5 0 1 0 7.2 9.6",
            "M12 5l3-2.2M12 5l2.8 2.6",
            "M9.4 10.5v4.5M14.3 10.5a1.5 1.5 0 0 1 1.5 1.5v1.5a1.5 1.5 0 0 1-3 0V12a1.5 1.5 0 0 1 1.5-1.5Z",
        )
    }

    val VolumeOn: ImageVector by lazy {
        strokeIcon(
            "VolumeOn",
            "M4 10v4h4l5 4V6L8 10H4Z",
            "M16.5 9.2a4.2 4.2 0 0 1 0 5.6M19 6.8a7.4 7.4 0 0 1 0 10.4",
        )
    }

    val VolumeOff: ImageVector by lazy {
        strokeIcon(
            "VolumeOff",
            "M4 10v4h4l5 4V6L8 10H4Z",
            "m16.5 9.5 4.5 5m0-5-4.5 5",
        )
    }

    val Captions: ImageVector by lazy {
        strokeIcon(
            "Captions",
            "M4.5 5.5h15a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2Z",
            "M10.5 10.2a2 2 0 1 0 0 3.6M16.5 10.2a2 2 0 1 0 0 3.6",
        )
    }

    val FullscreenEnter: ImageVector by lazy {
        strokeIcon(
            "FullscreenEnter",
            "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5",
        )
    }

    val FullscreenExit: ImageVector by lazy {
        strokeIcon(
            "FullscreenExit",
            "M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5",
        )
    }

    private fun strokeIcon(
        name: String,
        vararg paths: String,
        strokeWidth: Float = 1.8f,
    ): ImageVector = ImageVector.Builder(
        name = "LocalPlayerIcons.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        paths.forEach { d ->
            addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                stroke = Ink,
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}
