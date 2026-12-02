import QtQuick
import Irisoptic.Desktop

Image {
    id: iconRoot

    property string name: "info"
    property int size: 16
    property color color: Theme.tx2
    property bool isBrandMark: false

    width: size
    height: size
    sourceSize: Qt.size(Math.max(1, size) * 2, Math.max(1, size) * 2)
    fillMode: Image.PreserveAspectFit
    smooth: true
    antialiasing: true
    mipmap: true
    asynchronous: false

    readonly property var iconPaths: ({
        "home": "M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z",
        "grid": "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z",
        "search": "M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM20 20l-4-4",
        "folder": "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
        "cloud": "M7 18a4.5 4.5 0 0 1-.6-8.96A6 6 0 0 1 18 9a4.5 4.5 0 0 1-.5 9z",
        "live": "M3 7h18v12H3zM8 3l4 4 4-4",
        "user": "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0",
        "heart": "M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z",
        "star": "M12 3l2.8 5.8 6.2.9-4.5 4.4 1 6.3L12 17.5 6.5 20.4l1-6.3L3 9.7l6.2-.9z",
        "clock": "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 7v5l3 2",
        "cast": "M3 8V6a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6M3 12a8 8 0 0 1 8 8M3 16a4 4 0 0 1 4 4M3 20h.01",
        "gear": "M12 9a3 3 0 1 1 0 6 3 3 0 0 1 0-6zM12 2.5v3M12 18.5v3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M2.5 12h3M18.5 12h3M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1",
        "plus": "M12 5v14M5 12h14",
        "minus": "M5 12h14",
        "check": "M5 12.5l4.5 4.5L19 7.5",
        "x": "M6 6l12 12M18 6 6 18",
        "chevR": "M9 5l7 7-7 7",
        "chevL": "M15 5l-7 7 7 7",
        "chevD": "M5 9l7 7 7-7",
        "chevU": "M5 15l7-7 7 7",
        "back": "M15 5l-7 7 7 7",
        "arrowR": "M5 12h14M13 6l6 6-6 6",
        "more": "M5 12h.01M12 12h.01M19 12h.01",
        "layers": "M12 3 3 8l9 5 9-5zM3 13l9 5 9-5M3 17l9 5 9-5",
        "link": "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1",
        "qr": "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 18h2v2h-2zM14 18h2M18 14h2",
        "refresh": "M20 11a8 8 0 1 0-2.3 5.7M20 4v7h-7",
        "download": "M12 4v11M7 10l5 5 5-5M5 20h14",
        "upload": "M12 20V9M7 14l5-5 5 5M5 4h14",
        "trash": "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13",
        "sub": "M3 5h18v14H3zM7 13h4M13 13h4M7 16h7",
        "danmaku": "M4 5h16v11H9l-5 4zM8 9h8M8 12h5",
        "sliders": "M4 6h16M4 12h16M4 18h16M15 4v4M8 10v4M17 16v4",
        "lock": "M6 11h12v10H6zM8 11V8a4 4 0 0 1 8 0v3",
        "pip": "M3 5h18v14H3zM12 12h7v5h-7z",
        "next": "M6 5l9 7-9 7zM18 5v14",
        "prev": "M18 5l-9 7 9 7zM6 5v14",
        "vol": "M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12",
        "full": "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5",
        "exitfull": "M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5",
        "filter": "M3 5h18l-7 8v6l-4-2v-4z",
        "globe": "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM3 12h18M12 3c3 3.5 3 14.5 0 18M12 3c-3 3.5-3 14.5 0 18",
        "shield": "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z",
        "key": "M15 3a6 6 0 1 1-5.2 9L3 18.8V21h3v-2h2v-2h2l1.2-1.2A6 6 0 0 1 15 3zM16 7h.01",
        "phone": "M7 2.5h10a1 1 0 0 1 1 1v17a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-17a1 1 0 0 1 1-1zM11 18h2",
        "monitor": "M3 4h18v12H3zM8 20h8M12 16v4",
        "tv": "M3 6h18v12H3zM8 21h8",
        "info": "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 11v6M12 7.5v.5",
        "music": "M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z",
        "disc": "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 9a3 3 0 1 1 0 6 3 3 0 0 1 0-6z",
        "film": "M3 4h18v16H3zM7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4",
        "box": "M12 3l9 5v8l-9 5-9-5V8zM3 8l9 5 9-5M12 13v8",
        "hdd": "M3 13h18v6H3zM5 13l2-8h10l2 8M7 16h.01",
        "moon": "M20 14A8 8 0 1 1 10 4a6.5 6.5 0 0 0 10 10z",
        "sun": "M12 8a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4",
        "list": "M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01",
        "win_min": "M5 12h14",
        "win_max": "M5 5h14v14H5z",
        "win_close": "M6 6l12 12M18 6 6 18",
        "remote": "M8 2.5h8a1 1 0 0 1 1 1v17a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1v-17a1 1 0 0 1 1-1zM12 6.5a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM10 15h.01M14 15h.01M10 18h.01M14 18h.01",
        "send": "M4 12 20 4l-6 16-3-7z",
        "eyeoff": "M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6.5 0 10 7 10 7a17 17 0 0 1-3 3.9M6.6 6.6C3.8 8.4 2 12 2 12s3.5 7 10 7c1.6 0 3-.4 4.3-1",
        "scan": "M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4M4 12h16",
        "audio": "M3 10v4M7 7v10M11 4v16M15 8v8M19 11v2",
        "keyboard": "M4 6h16a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2zM6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10",
        "speed": "M5.64 18.36a9 9 0 1 1 12.72 0M12 13l4-4M12 5v2M5.5 12h2M16.5 12h2",
        "skipBack": "M11 17l-5-5 5-5M18 17l-5-5 5-5",
        "skipForward": "M13 17l5-5-5-5M6 17l5-5-5-5",
        "volumeMute": "M4 9h4l5-4v14l-5-4H4zM17 9l4 6M21 9l-4 6",
        "checkCircle": "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM8.5 12.5l2.5 2.5 4.5-5",
        "eye": "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7zM12 9a3 3 0 1 1 0 6 3 3 0 0 1 0-6z",
        "play": "F:M7 4.6v14.8a1 1 0 0 0 1.5.86l12.2-7.4a1 1 0 0 0 0-1.72L8.5 3.74A1 1 0 0 0 7 4.6z",
        "pause": "F:M6.5 4h3.5v16H6.5zM14 4h3.5v16H14z"
    })

    function encodeColor(c) {
        var hex = Qt.rgba(c.r, c.g, c.b, 1.0).toString()
        return hex.replace("#", "%23")
    }

    function buildSvgUri() {
        var col = encodeColor(iconRoot.color)
        var opacityAttr = iconRoot.color.a < 0.999
            ? (" opacity='" + iconRoot.color.a.toFixed(3) + "'")
            : ""

        if (iconRoot.isBrandMark) {
            return "data:image/svg+xml;utf8,"
                + "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'"
                + " fill='none' stroke='" + col + "' stroke-width='1.5'"
                + " stroke-linecap='round' stroke-linejoin='round'" + opacityAttr + ">"
                + "<circle cx='12' cy='12' r='9.5'/>"
                + "<path d='M14.3 8 20 17.8M9.7 8h11.3M7.4 12l5.7-9.8M9.7 16 4 6.2M14.3 16H3M16.6 12l-5.7 9.8'/>"
                + "</svg>"
        }

        var raw = iconPaths[iconRoot.name] || iconPaths["info"]
        var isFilled = raw.indexOf("F:") === 0
        var pathData = isFilled ? raw.slice(2) : raw
        var paintAttrs = isFilled
            ? (" fill='" + col + "'")
            : (" fill='none' stroke='" + col + "' stroke-width='1.5' stroke-linecap='round' stroke-linejoin='round'")

        return "data:image/svg+xml;utf8,"
            + "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'"
            + paintAttrs + opacityAttr + ">"
            + "<path d='" + pathData + "'/>"
            + "</svg>"
    }

    source: buildSvgUri()
}
