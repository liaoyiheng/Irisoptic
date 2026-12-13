package app.irisoptic.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Optical icons from designv2/shared/core/icons.js. */
object IrisIcons {
    val Drama by lazy { icon("drama") {
        outline("M5.5 5H18.5a2.5 2.5 0 0 1 2.5 2.5V16.5a2.5 2.5 0 0 1 -2.5 2.5H5.5a2.5 2.5 0 0 1 -2.5 -2.5V7.5a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M7 5v14M17 5v14M3 9.5h4M17 9.5h4M3 14.5h4M17 14.5h4")
    } }

    val Anime by lazy { icon("anime") {
        outline("M12 3l2.1 5.4L20 10.5l-5.9 2.1L12 18l-2.1-5.4L4 10.5l5.9-2.1L12 3z")
        solid("M17.3 5.5a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0z")
    } }

    val Live by lazy { icon("live") {
        solid("M9.8 12a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0z")
        outline("M8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7M5.6 5.6a9 9 0 0 0 0 12.8M18.4 5.6a9 9 0 0 1 0 12.8")
    } }

    val Tv by lazy { icon("tv") {
        outline("M5.5 6.5H18.5a2.5 2.5 0 0 1 2.5 2.5V16a2.5 2.5 0 0 1 -2.5 2.5H5.5a2.5 2.5 0 0 1 -2.5 -2.5V9a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M8.5 3.5L12 6.5l3.5-3M8 21h8")
    } }

    val Search by lazy { icon("search") {
        outline("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0z")
        outline("M16 16l4.5 4.5")
    } }

    val Heart by lazy { icon("heart") {
        outline("M12 20s-7-4.4-8.8-8.6C1.8 8.2 3.8 5 7.2 5c2 0 3.6 1 4.8 2.6C13.2 6 14.8 5 16.8 5c3.4 0 5.4 3.2 4 6.4C19 15.6 12 20 12 20z")
    } }

    val HeartFilled by lazy { icon("heartFilled") {
        filledOutline("M12 20s-7-4.4-8.8-8.6C1.8 8.2 3.8 5 7.2 5c2 0 3.6 1 4.8 2.6C13.2 6 14.8 5 16.8 5c3.4 0 5.4 3.2 4 6.4C19 15.6 12 20 12 20z")
    } }

    val History by lazy { icon("history") {
        outline("M4 12a8 8 0 1 0 2.3-5.6L4 8.8")
        outline("M4 4v4.8h4.8M12 7.5v4.7l3.2 1.9")
    } }

    val Settings by lazy { icon("settings") {
        outline("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z")
        outline("M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.6 1.6 0 0 0-1-1.5 1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.6 1.6 0 0 0 1.5-1 1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.6 1.6 0 0 0 1.8.3h.1a1.6 1.6 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 1 1.5 1.6 1.6 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0-.3 1.8v.1a1.6 1.6 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1z")
    } }

    val Play by lazy { icon("play") {
        solid("M7 5.6c0-1 1.1-1.6 1.9-1.1l10.2 6.4c.8.5.8 1.7 0 2.2L8.9 19.5c-.8.5-1.9-.1-1.9-1.1V5.6z")
    } }

    val Pause by lazy { icon("pause") {
        solid("M7.7 5H9.3a1.2 1.2 0 0 1 1.2 1.2V17.8a1.2 1.2 0 0 1 -1.2 1.2H7.7a1.2 1.2 0 0 1 -1.2 -1.2V6.2a1.2 1.2 0 0 1 1.2 -1.2z")
        solid("M14.7 5H16.3a1.2 1.2 0 0 1 1.2 1.2V17.8a1.2 1.2 0 0 1 -1.2 1.2H14.7a1.2 1.2 0 0 1 -1.2 -1.2V6.2a1.2 1.2 0 0 1 1.2 -1.2z")
    } }

    val Prev by lazy { icon("prev") {
        outline("M6 5.5v13")
        solid("M18 6.4c0-.9-1-1.4-1.8-.9L8.6 11.1c-.7.5-.7 1.4 0 1.9l7.6 5.6c.8.5 1.8 0 1.8-.9V6.4z")
    } }

    val Next by lazy { icon("next") {
        outline("M18 5.5v13")
        solid("M6 6.4c0-.9 1-1.4 1.8-.9l7.6 5.6c.7.5.7 1.4 0 1.9l-7.6 5.6c-.8.5-1.8 0-1.8-.9V6.4z")
    } }

    val Volume by lazy { icon("volume") {
        outline("M5 9.5h3.5L13 5.5v13l-4.5-4H5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z")
        outline("M16.5 9a4.2 4.2 0 0 1 0 6M19 6.5a7.8 7.8 0 0 1 0 11")
    } }

    val Mute by lazy { icon("mute") {
        outline("M5 9.5h3.5L13 5.5v13l-4.5-4H5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z")
        outline("M16.5 9.5l4.5 4.5M21 9.5l-4.5 4.5")
    } }

    val Fullscreen by lazy { icon("fullscreen") {
        outline("M4 9V5.5A1.5 1.5 0 0 1 5.5 4H9M15 4h3.5A1.5 1.5 0 0 1 20 5.5V9M20 15v3.5a1.5 1.5 0 0 1-1.5 1.5H15M9 20H5.5A1.5 1.5 0 0 1 4 18.5V15")
    } }

    val ExitFullscreen by lazy { icon("exitFullscreen") {
        outline("M9 4v3.5A1.5 1.5 0 0 1 7.5 9H4M20 9h-3.5A1.5 1.5 0 0 1 15 7.5V4M15 20v-3.5a1.5 1.5 0 0 1 1.5-1.5H20M4 15h3.5A1.5 1.5 0 0 1 9 16.5V20")
    } }

    val Cast by lazy { icon("cast") {
        outline("M3 16.5a4.5 4.5 0 0 1 4.5 4.5M3 12.5A8.5 8.5 0 0 1 11.5 21M3 20.5h.01")
        outline("M3 8.5V6.5A2.5 2.5 0 0 1 5.5 4h13A2.5 2.5 0 0 1 21 6.5v11a2.5 2.5 0 0 1-2.5 2.5H15")
    } }

    val Back by lazy { icon("back") {
        outline("M15 5l-7 7 7 7")
    } }

    val Close by lazy { icon("close") {
        outline("M6 6l12 12M18 6L6 18")
    } }

    val Refresh by lazy { icon("refresh") {
        outline("M20 12a8 8 0 1 1-2.3-5.6L20 8.5")
        outline("M20 4v4.5h-4.5")
    } }

    val Lock by lazy { icon("lock") {
        outline("M7.5 10.5H16.5a2.5 2.5 0 0 1 2.5 2.5V18a2.5 2.5 0 0 1 -2.5 2.5H7.5a2.5 2.5 0 0 1 -2.5 -2.5V13a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M8.5 10.5V7.5a3.5 3.5 0 0 1 7 0v3")
    } }

    val Unlock by lazy { icon("unlock") {
        outline("M7.5 10.5H16.5a2.5 2.5 0 0 1 2.5 2.5V18a2.5 2.5 0 0 1 -2.5 2.5H7.5a2.5 2.5 0 0 1 -2.5 -2.5V13a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M8.5 10.5V7.5a3.5 3.5 0 0 1 6.4-2")
    } }

    val Sun by lazy { icon("sun") {
        outline("M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z")
        outline("M12 2.5v2M12 19.5v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2.5 12h2M19.5 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4")
    } }

    val Moon by lazy { icon("moon") {
        outline("M19.5 14.5A7.5 7.5 0 0 1 9.5 4.5a7.5 7.5 0 1 0 10 10z")
    } }

    val Qr by lazy { icon("qr") {
        outline("M5 4H9a1 1 0 0 1 1 1V9a1 1 0 0 1 -1 1H5a1 1 0 0 1 -1 -1V5a1 1 0 0 1 1 -1z")
        outline("M15 4H19a1 1 0 0 1 1 1V9a1 1 0 0 1 -1 1H15a1 1 0 0 1 -1 -1V5a1 1 0 0 1 1 -1z")
        outline("M5 14H9a1 1 0 0 1 1 1V19a1 1 0 0 1 -1 1H5a1 1 0 0 1 -1 -1V15a1 1 0 0 1 1 -1z")
        outline("M14 14h2.5v2.5M19 14h1v6h-6v-1M16.5 19h.5")
    } }

    val Cloud by lazy { icon("cloud") {
        outline("M7 18h10.5a4 4 0 0 0 .8-7.9A5.5 5.5 0 0 0 7.7 8.4 4.2 4.2 0 0 0 7 18z")
    } }

    val Trash by lazy { icon("trash") {
        outline("M4 7h16M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2M6.5 7l1 12.5A1.5 1.5 0 0 0 9 21h6a1.5 1.5 0 0 0 1.5-1.5L17.5 7")
    } }

    val Check by lazy { icon("check") {
        outline("M5 12.5l4.5 4.5L19 7.5")
    } }

    val Alert by lazy { icon("alert") {
        outline("M12 4L3.2 19.2A1 1 0 0 0 4.1 20.7h15.8a1 1 0 0 0 .9-1.5L12 4z")
        outline("M12 10v4.2M12 17.2h.01")
    } }

    val Stats by lazy { icon("stats") {
        outline("M4 18V12M9.5 18V8M15 18v-5M20 18V6")
    } }

    val ChevronRight by lazy { icon("chevronRight") {
        outline("M9 6l6 6-6 6")
    } }

    val Filter by lazy { icon("filter") {
        outline("M4 6h16M7 12h10M10 18h4")
    } }

    val Layers by lazy { icon("layers") {
        outline("M12 4l8 4.5-8 4.5-8-4.5L12 4zM4 13l8 4.5 8-4.5M4 17l8 4.5 8-4.5")
    } }

    val Bookmark by lazy { icon("bookmark") {
        outline("M6.5 4h11A1.5 1.5 0 0 1 19 5.5V20l-7-4-7 4V5.5A1.5 1.5 0 0 1 6.5 4z")
    } }

    val Rotate by lazy { icon("rotate") {
        outline("M7.5 4H16.5a2.5 2.5 0 0 1 2.5 2.5V17.5a2.5 2.5 0 0 1 -2.5 2.5H7.5a2.5 2.5 0 0 1 -2.5 -2.5V6.5a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M10 17h4")
    } }

    val Subtitles by lazy { icon("subtitles") {
        outline("M5 5.5H19a2 2 0 0 1 2 2V16.5a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2 -2V7.5a2 2 0 0 1 2 -2z")
        outline("M7 13h4M13 13h4M7 16h6")
    } }

    val Grid by lazy { icon("grid") {
        outline("M5.5 4H9a1.5 1.5 0 0 1 1.5 1.5V9a1.5 1.5 0 0 1 -1.5 1.5H5.5a1.5 1.5 0 0 1 -1.5 -1.5V5.5a1.5 1.5 0 0 1 1.5 -1.5z")
        outline("M15 4H18.5a1.5 1.5 0 0 1 1.5 1.5V9a1.5 1.5 0 0 1 -1.5 1.5H15a1.5 1.5 0 0 1 -1.5 -1.5V5.5a1.5 1.5 0 0 1 1.5 -1.5z")
        outline("M5.5 13.5H9a1.5 1.5 0 0 1 1.5 1.5V18.5a1.5 1.5 0 0 1 -1.5 1.5H5.5a1.5 1.5 0 0 1 -1.5 -1.5V15a1.5 1.5 0 0 1 1.5 -1.5z")
        outline("M15 13.5H18.5a1.5 1.5 0 0 1 1.5 1.5V18.5a1.5 1.5 0 0 1 -1.5 1.5H15a1.5 1.5 0 0 1 -1.5 -1.5V15a1.5 1.5 0 0 1 1.5 -1.5z")
    } }

    val Sidebar by lazy { icon("sidebar") {
        outline("M6 4.5H18a2.5 2.5 0 0 1 2.5 2.5V17a2.5 2.5 0 0 1 -2.5 2.5H6a2.5 2.5 0 0 1 -2.5 -2.5V7a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M9 4.5v15")
    } }

    val Send by lazy { icon("send") {
        outline("M21 3L10 14")
        outline("M21 3l-7 18-4-7-7-4 18-7z")
    } }

    val Folder by lazy { icon("folder") {
        outline("M3.5 6.5A2 2 0 0 1 5.5 4.5h4l2 2h7a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-11z")
    } }

    val Phone by lazy { icon("phone") {
        outline("M9.5 2.5H14.5a2.5 2.5 0 0 1 2.5 2.5V19a2.5 2.5 0 0 1 -2.5 2.5H9.5a2.5 2.5 0 0 1 -2.5 -2.5V5a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M10.5 18h3")
    } }

    val Tablet by lazy { icon("tablet") {
        outline("M5.5 4.5H18.5a2.5 2.5 0 0 1 2.5 2.5V17a2.5 2.5 0 0 1 -2.5 2.5H5.5a2.5 2.5 0 0 1 -2.5 -2.5V7a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M18 11v2")
    } }

    val Monitor by lazy { icon("monitor") {
        outline("M5.2 4H18.8a2.2 2.2 0 0 1 2.2 2.2V14.8a2.2 2.2 0 0 1 -2.2 2.2H5.2a2.2 2.2 0 0 1 -2.2 -2.2V6.2a2.2 2.2 0 0 1 2.2 -2.2z")
        outline("M8 20.5h8M12 17v3.5")
    } }

    val Forward by lazy { icon("forward") {
        outline("M9 5l7 7-7 7")
    } }

    val Danmaku by lazy { icon("danmaku") {
        outline("M5.5 5H18.5a2.5 2.5 0 0 1 2.5 2.5V16.5a2.5 2.5 0 0 1 -2.5 2.5H5.5a2.5 2.5 0 0 1 -2.5 -2.5V7.5a2.5 2.5 0 0 1 2.5 -2.5z")
        outline("M6.5 9.5h7M15.5 9.5h2M6.5 14h4M12.5 14h5")
    } }

    val SkipBack by lazy { icon("skipBack") {
        outline("M11 7l-5.5 5L11 17V7z")
        outline("M18.5 7L13 12l5.5 5V7z")
    } }

    val SkipForward by lazy { icon("skipForward") {
        outline("M13 7l5.5 5L13 17V7z")
        outline("M5.5 7L11 12l-5.5 5V7z")
    } }

    val ChevronDown by lazy { icon("chevronDown") {
        outline("M6 9l6 6 6-6")
    } }

    val ChevronUp by lazy { icon("chevronUp") {
        outline("M6 15l6-6 6 6")
    } }

    val ChevronLeft by lazy { icon("chevronLeft") {
        outline("M15 6l-6 6 6 6")
    } }

    val Sliders by lazy { icon("sliders") {
        outline("M4 7h16M4 12h16M4 17h16")
        solid("M7.5 7a1.7 1.7 0 1 0 3.4 0a1.7 1.7 0 1 0 -3.4 0z")
        solid("M13.5 12a1.7 1.7 0 1 0 3.4 0a1.7 1.7 0 1 0 -3.4 0z")
        solid("M8.5 17a1.7 1.7 0 1 0 3.4 0a1.7 1.7 0 1 0 -3.4 0z")
    } }

    val Shield by lazy { icon("shield") {
        outline("M12 3.5l7 3v5.5c0 4.4-3 7.8-7 9-4-1.2-7-4.6-7-9V6.5l7-3z")
    } }

    val Sparkles by lazy { icon("sparkles") {
        outline("M12 3l1.6 4.4L18 9l-4.4 1.6L12 15l-1.6-4.4L6 9l4.4-1.6L12 3z")
        outline("M18.5 14.5l.8 2.2 2.2.8-2.2.8-.8 2.2-.8-2.2-2.2-.8 2.2-.8.8-2.2z")
    } }

    val TvChannel by lazy { icon("tvChannel") {
        outline("M5 7h14a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2 -2V9a2 2 0 0 1 2 -2z")
        outline("M8 11.5h4M8 14.5h6M16.5 11.5h.01M16.5 14.5h.01")
    } }

    val Plus by lazy { icon("plus") {
        outline("M12 5v14M5 12h14")
    } }

    val Minus by lazy { icon("minus") {
        outline("M5 12h14")
    } }

    val List by lazy { icon("list") {
        outline("M8 6.5h12M8 12h12M8 17.5h12")
        solid("M3.5 6.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z")
        solid("M3.5 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z")
        solid("M3.5 17.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z")
    } }

    val Info by lazy { icon("info") {
        outline("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0z")
        outline("M12 11v5M12 8h.01")
    } }

    val Eye by lazy { icon("eye") {
        outline("M2.5 12s3.5-6 9.5-6 9.5 6 9.5 6-3.5 6-9.5 6-9.5-6-9.5-6z")
        outline("M9.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0z")
    } }

    val EyeOff by lazy { icon("eyeOff") {
        outline("M3 3l18 18")
        outline("M10.6 6.2A9.8 9.8 0 0 1 12 6c6 0 9.5 6 9.5 6a16 16 0 0 1 -3.3 4.2M6.6 6.6C4 8.4 2.5 12 2.5 12s3.5 6 9.5 6c1.5 0 2.9-.4 4.1-1")
    } }

    val HeartFill get() = HeartFilled
}

private val ink = SolidColor(Color.Black)

private fun icon(name: String, content: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(content).build()

private fun ImageVector.Builder.outline(data: String) = opticalPath(data, fill = false, stroke = true)
private fun ImageVector.Builder.solid(data: String) = opticalPath(data, fill = true, stroke = false)
private fun ImageVector.Builder.filledOutline(data: String) = opticalPath(data, fill = true, stroke = true)

private fun ImageVector.Builder.opticalPath(data: String, fill: Boolean, stroke: Boolean) {
    addPath(
        pathData = PathParser().parsePathString(data).toNodes(),
        fill = if (fill) ink else null,
        stroke = if (stroke) ink else null,
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}
