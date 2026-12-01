#pragma once

#include <map>
#include <optional>
#include <string>

namespace iris {

/// Normalized media stream candidate captured from a web request or page sniff.
struct SniffCandidate {
    std::string url;
    std::map<std::string, std::string> headers;
    std::string formatHint;
    int score = 0;
};

/// Result of probing the local Windows WebView2 Runtime installation.
struct WebView2RuntimeInfo {
    bool available = false;
    std::string version;
    std::string location;
    std::string source;
};

/// Rule-based media URL/header sniffer and zero-dependency WebView2 runtime detector.
class WebSniffer {
public:
    /// Returns true if `url` is an http(s) media stream URL (`.m3u8`, `.mp4`, `.flv`,
    /// `.mpd`, `.mkv`) and not a static web asset (image/CSS/JS/font).
    static bool isMediaUrl(const std::string &url);

    /// Returns true if `url` is a non-media static asset (image/font/CSS) or known
    /// ad/analytics tracker URL that can be safely blocked during headless sniffing.
    /// Never returns true when `isMediaUrl(url)` is true.
    static bool shouldBlockAssetUrl(const std::string &url);

    /// Infers a short format hint (`hls`, `mp4`, `flv`, `dash`, `mkv`) from `url`,
    /// or returns an empty string if unknown.
    static std::string inferFormatHint(const std::string &url);

    /// Evaluates a captured request URL and optional HTTP headers against media sniff rules.
    /// Returns a scored [`SniffCandidate`] when the request matches a playable media stream.
    static std::optional<SniffCandidate> matchRequest(
        const std::string &url,
        const std::map<std::string, std::string> &headers = {});

    /// Probes the Windows registry for an installed Microsoft Edge WebView2 Runtime
    /// without requiring the WebView2 SDK or loader DLL at compile time.
    static WebView2RuntimeInfo detectWebView2Runtime();
};

} // namespace iris
