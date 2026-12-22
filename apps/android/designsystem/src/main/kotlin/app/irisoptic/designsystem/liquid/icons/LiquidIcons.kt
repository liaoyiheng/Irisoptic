package app.irisoptic.designsystem.liquid.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Pure Compose vector icon set ported 1:1 from `public/mobile/ui.mjs` and `brand.svg`.
 * All glyphs use a `24dp` viewport with `Color.White` strokes/fills so `Icon(tint = ...)` tints cleanly.
 */
object LiquidIcons {
    private val Ink = SolidColor(Color.White)

    val BrandMark: ImageVector by lazy {
        ImageVector.Builder(
            name = "LiquidIcons.BrandMark",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = parse("M3.62,12.76 A8.0,8.0 0 1,1 17.35,17.76"),
                stroke = Ink,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            addPath(
                pathData = parse(
                    "M7.2,10.95 C7.2,9.85 8.39,9.16 9.34,9.71 L13.25,11.98 " +
                        "C14.20,12.53 14.20,13.90 13.25,14.45 L9.34,16.72 " +
                        "C8.39,17.27 7.2,16.58 7.2,15.48 Z",
                ),
                fill = Ink,
            )
            addPath(
                pathData = parse("M15.83,10.45 A5.1,5.1 0 0,1 15.62,16.44"),
                stroke = Ink,
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
    }

    // --- Navigation outline & active-filled glyphs (ui.mjs `navigation`) ---
    val Movie: ImageVector by lazy {
        strokeIcon(
            "Movie",
            "M3.5 10h17v8.2a2.3 2.3 0 0 1-2.3 2.3H5.8a2.3 2.3 0 0 1-2.3-2.3V10l-.4-3a1.8 1.8 0 0 1 1.5-2l13.6-1.9a1.8 1.8 0 0 1 2 1.5l.4 2.8L3.5 10m4-5.3 2.3 3.6m3.1-4.4L15.2 7m-5 6.2 4.6 2.2-4.6 2.4z",
            strokeWidth = 1.8f,
        )
    }
    val MovieFilled: ImageVector by lazy {
        fillIcon(
            "MovieFilled",
            "m3.2 9.7-.5-3.1a1.9 1.9 0 0 1 1.7-2.2L6.6 4l2 3.3 2-.3-2-3.2 3.5-.5 2 3.2 2-.3-2-3.2 3.7-.6a2 2 0 0 1 2.3 1.7l.5 3.4zM3.2 11h17.6v7.2a2.6 2.6 0 0 1-2.6 2.6H5.8a2.6 2.6 0 0 1-2.6-2.6zm7 1.8v5.7l5.5-2.9z",
            evenOdd = true,
        )
    }

    val Tv: ImageVector by lazy {
        strokeIcon(
            "Tv",
            "M7 3.7h10M5 6.3h14M6.2 9h11.6a2.5 2.5 0 0 1 2.5 2.5v6.3a2.5 2.5 0 0 1-2.5 2.5H6.2a2.5 2.5 0 0 1-2.5-2.5v-6.3A2.5 2.5 0 0 1 6.2 9Zm4.2 3 4.5 2.7-4.5 2.7z",
            strokeWidth = 1.8f,
        )
    }
    val TvFilled: ImageVector by lazy {
        fillIcon(
            "TvFilled",
            "M7.2 2.9h9.6a.8.8 0 1 1 0 1.6H7.2a.8.8 0 1 1 0-1.6zm-2 2.7h13.6a.8.8 0 1 1 0 1.6H5.2a.8.8 0 1 1 0-1.6zM6 8.6h12a3 3 0 0 1 3 3v6a3.3 3.3 0 0 1-3.3 3.3H6.3A3.3 3.3 0 0 1 3 17.6v-6a3 3 0 0 1 3-3zm4.1 3v6.2l5.7-3.1z",
            evenOdd = true,
        )
    }

    val Anime: ImageVector by lazy {
        strokeIcon(
            "Anime",
            "M4.2 13.4 5.4 4l4.3 3.4a11.6 11.6 0 0 1 4.6 0L18.6 4l1.2 9.4c.7 4.3-3.2 6.5-7.8 6.5s-8.5-2.2-7.8-6.5ZM8.2 12.8v1.1m7.6-1.1v1.1m-5.3 2.1 1.5.8 1.5-.8",
            strokeWidth = 1.8f,
        )
    }
    val AnimeFilled: ImageVector by lazy {
        fillIcon(
            "AnimeFilled",
            "M3.4 13.3 4.8 3.5a.8.8 0 0 1 1.3-.5l3.9 3.4a12 12 0 0 1 4 0L17.9 3a.8.8 0 0 1 1.3.5l1.4 9.8c.8 4.9-3.3 7.6-8.6 7.6s-9.4-2.7-8.6-7.6zm5.7-1.4a1 1 0 0 0-1.9 0v1.9a1 1 0 0 0 1.9 0zm7.7 0a1 1 0 0 0-1.9 0v1.9a1 1 0 0 0 1.9 0zm-6.3 4a.7.7 0 0 0-.5 1.2l1.4 1a1 1 0 0 0 1.2 0l1.4-1a.7.7 0 0 0-.5-1.2z",
            evenOdd = true,
        )
    }

    val Live: ImageVector by lazy {
        strokeIcon(
            "Live",
            "M8.1 8.1a5.5 5.5 0 0 0 0 7.8m7.8-7.8a5.5 5.5 0 0 1 0 7.8M5.1 5.1a9.75 9.75 0 0 0 0 13.8M18.9 5.1a9.75 9.75 0 0 1 0 13.8M14 12a2 2 0 1 1-4 0 2 2 0 0 1 4 0Z",
            strokeWidth = 1.8f,
        )
    }
    val LiveFilled: ImageVector by lazy {
        fillIcon(
            "LiveFilled",
            "M12 8.8a3.2 3.2 0 1 0 0 6.4 3.2 3.2 0 0 0 0-6.4Zm-4.4-2a1 1 0 0 1 .1 1.4 5.2 5.2 0 0 0 0 7.6 1 1 0 0 1-1.4 1.4 7.2 7.2 0 0 1 0-10.4 1 1 0 0 1 1.3 0Zm8.8 0a1 1 0 0 1 1.3 0 7.2 7.2 0 0 1 0 10.4 1 1 0 0 1-1.4-1.4 5.2 5.2 0 0 0 0-7.6 1 1 0 0 1 .1-1.4ZM4.5 4.3a1 1 0 0 1 .1 1.4 9 9 0 0 0 0 12.6 1 1 0 0 1-1.4 1.4 11 11 0 0 1 0-15.4 1 1 0 0 1 1.3 0Zm15 0a1 1 0 0 1 1.3 0 11 11 0 0 1 0 15.4 1 1 0 0 1-1.4-1.4 9 9 0 0 0 0-12.6 1 1 0 0 1 .1-1.4Z",
            evenOdd = true,
        )
    }

    val Channel: ImageVector get() = Live

    val Film: ImageVector by lazy {
        strokeIcon(
            "Film",
            roundedRect(3.5f, 4.8f, 17f, 14.4f, 2f),
            "M8 5v14m8-14v14M3.5 9.6H8m-4.5 4.8H8m8-4.8h4.5M16 14.4h4.5",
            strokeWidth = 1.75f,
        )
    }

    val Iptv: ImageVector by lazy {
        strokeIcon(
            "Iptv",
            "M5.5 4.5h13a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 15V7a2.5 2.5 0 0 1 2.5-2.5ZM8.5 21h7",
            strokeWidth = 1.8f,
        )
    }
    val IptvFilled: ImageVector by lazy {
        fillIcon(
            "IptvFilled",
            "M5.5 3.8h13A3.4 3.4 0 0 1 22 7.2v7.6a3.4 3.4 0 0 1-3.5 3.4h-13A3.4 3.4 0 0 1 2 14.8V7.2a3.4 3.4 0 0 1 3.5-3.4zm.8 10.6h2.8a.8.8 0 1 0 0-1.6H6.3a.8.8 0 1 0 0 1.6zm2 5.5h7.4a.9.9 0 0 1 0 1.8H8.3a.9.9 0 0 1 0-1.8z",
            evenOdd = true,
        )
    }

    val Library: ImageVector by lazy {
        strokeIcon(
            "Library",
            "M4.3 5.5h12.8a2.6 2.6 0 0 1 2.6 2.6v9.8a2.8 2.8 0 0 1-2.8 2.8H5.5A2.1 2.1 0 0 1 3.4 18.6v-11a2.1 2.1 0 0 1 .9-2.1ZM7.4 5.7v14.5m2.5-10h6.7m-6.7 4.2h5M7 2.9h9",
            strokeWidth = 1.8f,
        )
    }
    val LibraryFilled: ImageVector by lazy {
        fillIcon(
            "LibraryFilled",
            "M7.1 2.2h9.3a.8.8 0 1 1 0 1.6H7.1a.8.8 0 1 1 0-1.6zM5.7 4.8h11.7a3.2 3.2 0 0 1 3.2 3.2v10a3.3 3.3 0 0 1-3.3 3.3H5.7a2.8 2.8 0 0 1-2.8-2.8V7.6a2.8 2.8 0 0 1 2.8-2.8zm.9 2.5a.7.7 0 0 0-.7.7v10a.7.7 0 0 0 1.4 0V8a.7.7 0 0 0-.7-.7zm3.5 2.1a.8.8 0 0 0 0 1.6h6.3a.8.8 0 0 0 0-1.6zm0 4.2a.8.8 0 0 0 0 1.6h4.7a.8.8 0 0 0 0-1.6z",
            evenOdd = true,
        )
    }

    val Search: ImageVector by lazy {
        strokeIcon(
            "Search",
            "M17.3 10.5a6.8 6.8 0 1 1-13.6 0 6.8 6.8 0 0 1 13.6 0Zm-1.9 5 4.9 4.8",
            strokeWidth = 1.8f,
        )
    }
    val SearchFilled: ImageVector by lazy {
        fillIcon(
            "SearchFilled",
            "M11 2.7a8.3 8.3 0 1 0 4.7 15.1l3.6 3.6a1.4 1.4 0 1 0 2-2l-3.6-3.6A8.3 8.3 0 0 0 11 2.7zm0 2.8a5.5 5.5 0 1 1 0 11 5.5 5.5 0 0 1 0-11z",
            evenOdd = true,
        )
    }

    // --- Core UI & media glyphs ---
    val Filter: ImageVector by lazy { strokeIcon("Filter", "M4 6h16M7 12h10M10 18h4") }
    val Calendar: ImageVector by lazy {
        strokeIcon(
            "Calendar",
            roundedRect(3.5f, 5f, 17f, 15.5f, 2.5f),
            "M3.5 9.5h17M8 3.5v3m8-3v3M8 13h.01m4 0h.01m4 0h.01M8 16.5h.01m4 0h.01m4 0h.01",
            strokeWidth = 1.75f,
        )
    }
    val Collection: ImageVector by lazy {
        strokeIcon(
            "Collection",
            "M3.2 8 12 3.5 20.8 8 12 12.5 3.2 8Zm0 4.1 8.8 4.5 8.8-4.5m-17.6 4.1 8.8 4.5 8.8-4.5",
            strokeWidth = 1.75f,
        )
    }
    val Play: ImageVector by lazy { fillIcon("Play", "m8 5 11 7-11 7Z") }
    val Pause: ImageVector by lazy { strokeIcon("Pause", "M8 5v14M16 5v14") }
    val Plus: ImageVector by lazy { strokeIcon("Plus", "M12 5v14M5 12h14") }
    val Heart: ImageVector by lazy {
        strokeIcon("Heart", "M12 19.5S5 15.4 5 10.2A3.7 3.7 0 0 1 12 8a3.7 3.7 0 0 1 7 2.2c0 5.2-7 9.3-7 9.3Z")
    }
    val HeartFilled: ImageVector by lazy {
        fillIcon("HeartFilled", "M12 19.5S5 15.4 5 10.2A3.7 3.7 0 0 1 12 8a3.7 3.7 0 0 1 7 2.2c0 5.2-7 9.3-7 9.3Z")
    }
    val Back: ImageVector by lazy { strokeIcon("Back", "m14.5 5.5-6.5 6.5 6.5 6.5") }
    val ChevronRight: ImageVector by lazy { strokeIcon("ChevronRight", "m9.5 5.5 6.5 6.5-6.5 6.5") }
    val ChevronDown: ImageVector by lazy { strokeIcon("ChevronDown", "m6 9.5 6 6 6-6") }
    val Close: ImageVector by lazy { strokeIcon("Close", "m6 6 12 12M18 6 6 18") }
    val Sidebar: ImageVector by lazy {
        strokeIcon(
            "Sidebar",
            "M5.6 4.5h12.8a2.4 2.4 0 0 1 2.4 2.4v10.2a2.4 2.4 0 0 1-2.4 2.4H5.6a2.4 2.4 0 0 1-2.4-2.4V6.9a2.4 2.4 0 0 1 2.4-2.4ZM9.4 5v14M5.6 8.5h1.5m-1.5 3h1.5",
            strokeWidth = 1.8f,
        )
    }
    val SidebarClose: ImageVector by lazy {
        strokeIcon(
            "SidebarClose",
            roundedRect(3.3f, 4.5f, 17.4f, 15f, 2.4f),
            "M9.2 5v14m6.8-10-3 3 3 3",
            strokeWidth = 1.75f,
        )
    }
    val TvLive: ImageVector by lazy {
        strokeIcon(
            "TvLive",
            roundedRect(3f, 4.5f, 18f, 13f, 2.5f),
            "M8.5 20.5h7M10.5 8.4l4.45 2.6-4.45 2.6Z",
            strokeWidth = 1.75f,
        )
    }
    val TvGuide: ImageVector by lazy {
        strokeIcon(
            "TvGuide",
            roundedRect(3.5f, 4f, 17f, 13.5f, 2.3f),
            "M8.5 20.5h7M7 8h.01M7 11h.01M7 14h.01M10 8h6.8M10 11h6.8M10 14h4.6",
            strokeWidth = 1.75f,
        )
    }
    val Settings: ImageVector by lazy {
        strokeIcon(
            "Settings",
            "M12 8.5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7Z",
            "m19.4 15 .1.1-1.7 2.9-.2-.1a2 2 0 0 0-2.1.1l-.2.1a2 2 0 0 0-1 1.8v.2h-3.4v-.2a2 2 0 0 0-1-1.8l-.2-.1a2 2 0 0 0-2.1-.1l-.2.1-1.7-2.9.1-.1a2 2 0 0 0 1.1-1.8v-.3a2 2 0 0 0-1.1-1.8l-.1-.1 1.7-2.9.2.1a2 2 0 0 0 2.1-.1l.2-.1a2 2 0 0 0 1-1.8V6h3.4v.2a2 2 0 0 0 1 1.8l.2.1a2 2 0 0 0 2.1.1l.2-.1 1.7 2.9-.1.1a2 2 0 0 0-1.1 1.8v.3a2 2 0 0 0 1.1 1.8Z",
        )
    }
    val Star: ImageVector by lazy {
        strokeIcon("Star", "m12 4 2.4 4.8 5.3.8-3.8 3.7.9 5.2-4.8-2.5-4.8 2.5.9-5.2-3.8-3.7 5.3-.8L12 4Z")
    }
    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh", "M20.4 4.7v5.2h-5.2m5.1-.1A8.6 8.6 0 1 0 19.75 16", strokeWidth = 1.75f)
    }
    val Cast: ImageVector by lazy {
        strokeIcon(
            "Cast",
            "M3.4 8V6.5A2 2 0 0 1 5.4 4.5h13.2a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H14m-10.6-6a8 8 0 0 1 8 8m-8-4a4 4 0 0 1 4 4m-4 0h.01",
            strokeWidth = 1.75f,
        )
    }
    val Folder: ImageVector by lazy {
        strokeIcon(
            "Folder",
            "M3.5 7.5A2 2 0 0 1 5.5 5.5h4.2l2 2.2h6.8a2 2 0 0 1 2 2v7.8a2 2 0 0 1-2 2H5.5a2 2 0 0 1-2-2V7.5Z",
            strokeWidth = 1.75f,
        )
    }
    val Check: ImageVector by lazy { strokeIcon("Check", "m5 12.2 4.2 4.2L19.5 6") }
    val More: ImageVector by lazy {
        fillIcon("More", circle(5f, 12f, 1.3f), circle(12f, 12f, 1.3f), circle(19f, 12f, 1.3f))
    }
    val History: ImageVector by lazy {
        strokeIcon(
            "History",
            "M3.6 11.5a8.65 8.65 0 1 1 1.7 5.66M3.3 6.5l.3 5 4.9-.3M12 7.5v4.8l3.2 1.8",
            strokeWidth = 1.75f,
        )
    }
    val Bookmark: ImageVector by lazy {
        strokeIcon(
            "Bookmark",
            "M7.7 3.7h8.6A1.7 1.7 0 0 1 18 5.4v14.9l-6-4.25-6 4.25V5.4a1.7 1.7 0 0 1 1.7-1.7Z",
            strokeWidth = 1.75f,
        )
    }
    val Clock: ImageVector by lazy {
        strokeIcon("Clock", circle(12f, 12f, 8.75f), "M12 7v5.25l3.5 2.1", strokeWidth = 1.75f)
    }
    val Sparkles: ImageVector by lazy {
        strokeIcon(
            "Sparkles",
            "M10.7 4.4 12.5 9l4.6 1.8-4.6 1.8-1.8 4.6-1.8-4.6-4.6-1.8L8.9 9zM18.3 3.2v4.3m-2.15-2.15h4.3m-2 9.65v5.5m-2.75-2.75h5.5",
            strokeWidth = 1.75f,
        )
    }
    val Sun: ImageVector by lazy {
        strokeIcon(
            "Sun",
            circle(12f, 12f, 4f),
            "M12 2.5v2m0 15v2m9.5-9.5h-2m-15 0h-2m16.22-6.72-1.42 1.42M6.7 17.3l-1.42 1.42m13.44 0L17.3 17.3M6.7 6.7 5.28 5.28",
            strokeWidth = 1.75f,
        )
    }
    val Moon: ImageVector by lazy {
        strokeIcon("Moon", "M20.9 15.05A8.95 8.95 0 0 1 8.95 3.1 9.1 9.1 0 1 0 20.9 15.05Z", strokeWidth = 1.75f)
    }
    val Trash: ImageVector by lazy {
        strokeIcon(
            "Trash",
            "M4 7h16",
            "M9 7V5a1.5 1.5 0 0 1 1.5-1.5h3A1.5 1.5 0 0 1 15 5v2",
            "M6.5 7l.9 12a2 2 0 0 0 2 1.8h5.2a2 2 0 0 0 2-1.8l.9-12",
            "M10 11v5.5",
            "M14 11v5.5",
            strokeWidth = 1.75f,
        )
    }
    val Layers: ImageVector by lazy {
        strokeIcon(
            "Layers",
            "M12 3.5 3.5 8 12 12.5 20.5 8 12 3.5Z",
            "M3.5 12l8.5 4.5 8.5-4.5",
            "M3.5 16l8.5 4.5 8.5-4.5",
            strokeWidth = 1.75f,
        )
    }
    val Sliders: ImageVector by lazy {
        strokeIcon(
            "Sliders",
            "M4 6h5m4 0h7M4 12h11m4 0h1M4 18h3m4 0h9",
            circle(11f, 6f, 2f),
            circle(17f, 12f, 2f),
            circle(9f, 18f, 2f),
            strokeWidth = 1.75f,
        )
    }
    val Volume: ImageVector by lazy {
        strokeIcon(
            "Volume",
            "M4.5 9.5h3.5l5-4v13l-5-4H4.5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1Z",
            "M16.2 9.2a4 4 0 0 1 0 5.6",
            "M18.8 6.8a7.4 7.4 0 0 1 0 10.4",
            strokeWidth = 1.75f,
        )
    }
    val VolumeOff: ImageVector by lazy {
        strokeIcon(
            "VolumeOff",
            "M4.5 9.5h3.5l5-4v13l-5-4H4.5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1Z",
            "M16.5 9.5l4.5 5",
            "M21 9.5l-4.5 5",
            strokeWidth = 1.75f,
        )
    }
    val Fullscreen: ImageVector by lazy {
        strokeIcon(
            "Fullscreen",
            "M4 9V5.5A1.5 1.5 0 0 1 5.5 4H9",
            "M15 4h3.5A1.5 1.5 0 0 1 20 5.5V9",
            "M20 15v3.5a1.5 1.5 0 0 1-1.5 1.5H15",
            "M9 20H5.5A1.5 1.5 0 0 1 4 18.5V15",
            strokeWidth = 1.75f,
        )
    }
    val ExitFullscreen: ImageVector by lazy {
        strokeIcon(
            "ExitFullscreen",
            "M9 4v3.5A1.5 1.5 0 0 1 7.5 9H4",
            "M20 9h-3.5A1.5 1.5 0 0 1 15 7.5V4",
            "M15 20v-3.5a1.5 1.5 0 0 1 1.5-1.5H20",
            "M4 15h3.5A1.5 1.5 0 0 1 9 16.5V20",
            strokeWidth = 1.75f,
        )
    }
    val Lock: ImageVector by lazy {
        strokeIcon(
            "Lock",
            roundedRect(5f, 10.5f, 14f, 9.5f, 2.2f),
            "M8 10.5V7.8a4 4 0 0 1 8 0v2.7",
            "M12 14.2v2.2",
            strokeWidth = 1.75f,
        )
    }
    val Unlock: ImageVector by lazy {
        strokeIcon(
            "Unlock",
            roundedRect(5f, 10.5f, 14f, 9.5f, 2.2f),
            "M8 10.5V7.8a4 4 0 0 1 7.6-1.7",
            "M12 14.2v2.2",
            strokeWidth = 1.75f,
        )
    }
    val ExternalLink: ImageVector by lazy {
        strokeIcon(
            "ExternalLink",
            "M14 4.5h5.5V10",
            "M10.5 13.5 19.5 4.5",
            "M18 13.5v4a2 2 0 0 1-2 2H6.5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4",
            strokeWidth = 1.75f,
        )
    }
    val Send: ImageVector by lazy {
        strokeIcon(
            "Send",
            "M20.5 4.2 10.2 14.5",
            "M20.5 4.2 14 20.2l-3.8-5.7-5.7-3.8 16-6.5Z",
            strokeWidth = 1.75f,
        )
    }
    val Rewind10: ImageVector by lazy {
        strokeIcon(
            "Rewind10",
            "M5.2 9.4A7.6 7.6 0 1 0 12 4.4a7.5 7.5 0 0 0-5.4 2.3L4.5 8.8",
            "M4.5 4.5v4.3h4.3",
            "M9.4 10.8v4.4",
            "M13.2 10.8h1a1.5 1.5 0 0 1 1.5 1.5v1.4a1.5 1.5 0 0 1-1.5 1.5h-1a1.5 1.5 0 0 1-1.5-1.5v-1.4a1.5 1.5 0 0 1 1.5-1.5Z",
            strokeWidth = 1.65f,
        )
    }
    val Forward10: ImageVector by lazy {
        strokeIcon(
            "Forward10",
            "M18.8 9.4A7.6 7.6 0 1 1 12 4.4a7.5 7.5 0 0 1 5.4 2.3l2.1 2.1",
            "M19.5 4.5v4.3h-4.3",
            "M9.4 10.8v4.4",
            "M13.2 10.8h1a1.5 1.5 0 0 1 1.5 1.5v1.4a1.5 1.5 0 0 1-1.5 1.5h-1a1.5 1.5 0 0 1-1.5-1.5v-1.4a1.5 1.5 0 0 1 1.5-1.5Z",
            strokeWidth = 1.65f,
        )
    }

    private fun parse(d: String) = PathParser().parsePathString(d).toNodes()

    private fun strokeIcon(
        name: String,
        vararg paths: String,
        strokeWidth: Float = 1.65f,
    ): ImageVector = ImageVector.Builder(
        name = "LiquidIcons.$name",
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

    private fun fillIcon(
        name: String,
        vararg paths: String,
        evenOdd: Boolean = false,
    ): ImageVector = ImageVector.Builder(
        name = "LiquidIcons.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        val fillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero
        paths.forEach { d ->
            addPath(pathData = parse(d), fill = Ink, pathFillType = fillType)
        }
    }.build()

    private fun circle(cx: Float, cy: Float, r: Float): String =
        "M${cx - r},$cy a$r,$r 0 1,0 ${r * 2f},0 a$r,$r 0 1,0 ${-r * 2f},0"

    private fun roundedRect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
        "M${x + r},$y h${w - 2 * r} a$r,$r 0 0 1 $r,$r v${h - 2 * r} " +
            "a$r,$r 0 0 1 -$r,$r h-${w - 2 * r} a$r,$r 0 0 1 -$r,-$r v-${h - 2 * r} a$r,$r 0 0 1 $r,-$r Z"
}
