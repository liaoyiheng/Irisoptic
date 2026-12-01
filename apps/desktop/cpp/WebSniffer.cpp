#include "WebSniffer.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <string_view>

#ifdef _WIN32
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#endif

namespace iris {

namespace {

constexpr std::array<std::string_view, 5> kMediaExtensions = {
    ".m3u8", ".mp4", ".flv", ".mpd", ".mkv"
};

constexpr std::array<std::string_view, 18> kIgnoredAssetExtensions = {
    ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".ico", ".bmp",
    ".css", ".js", ".mjs", ".map", ".woff", ".woff2", ".ttf", ".eot",
    ".html", ".htm"
};

constexpr std::array<std::string_view, 15> kBlockedAssetExtensions = {
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg", ".ico", ".bmp",
    ".avif", ".css", ".woff", ".woff2", ".ttf", ".otf", ".eot"
};

constexpr std::array<std::string_view, 10> kBlockedTrackerHosts = {
    "google-analytics.com",
    "googletagmanager.com",
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "cnzz.com",
    "hm.baidu.com",
    "pos.baidu.com",
    "umeng.com",
    "51.la"
};

constexpr std::array<std::string_view, 5> kPlaybackHeaderAllowList = {
    "user-agent", "referer", "origin", "cookie", "authorization"
};

std::string toLowerAscii(std::string_view input) {
    std::string out;
    out.reserve(input.size());
    for (unsigned char ch : input) {
        out.push_back(static_cast<char>(std::tolower(ch)));
    }
    return out;
}

std::string trimAscii(std::string_view input) {
    size_t start = 0;
    while (start < input.size() && std::isspace(static_cast<unsigned char>(input[start]))) {
        ++start;
    }
    size_t end = input.size();
    while (end > start && std::isspace(static_cast<unsigned char>(input[end - 1]))) {
        --end;
    }
    return std::string(input.substr(start, end - start));
}

bool startsWithHttpScheme(std::string_view lowerUrl) {
    return lowerUrl.rfind("http://", 0) == 0 || lowerUrl.rfind("https://", 0) == 0;
}

std::string extractPathLower(std::string_view url) {
    const std::string trimmed = trimAscii(url);
    const std::string lower = toLowerAscii(trimmed);
    if (!startsWithHttpScheme(lower)) {
        return {};
    }

    const size_t schemeEnd = lower.find("://");
    const size_t pathStart = lower.find('/', schemeEnd + 3);
    if (pathStart == std::string::npos) {
        return {};
    }

    size_t pathEnd = lower.find_first_of("?#", pathStart);
    if (pathEnd == std::string::npos) {
        pathEnd = lower.size();
    }
    return lower.substr(pathStart, pathEnd - pathStart);
}

std::string extractHostLower(std::string_view url) {
    const std::string lower = toLowerAscii(trimAscii(url));
    if (!startsWithHttpScheme(lower)) {
        return {};
    }
    const size_t hostStart = lower.find("://") + 3;
    const size_t authorityEnd = lower.find_first_of("/?#", hostStart);
    std::string authority = (authorityEnd == std::string::npos)
        ? lower.substr(hostStart)
        : lower.substr(hostStart, authorityEnd - hostStart);
    const size_t atPos = authority.rfind('@');
    if (atPos != std::string::npos) {
        authority = authority.substr(atPos + 1);
    }
    const size_t colonPos = authority.find(':');
    if (colonPos != std::string::npos) {
        authority.resize(colonPos);
    }
    return authority;
}

bool hostMatchesDomain(std::string_view host, std::string_view domain) {
    if (host.size() < domain.size()) {
        return false;
    }
    if (host == domain) {
        return true;
    }
    const size_t offset = host.size() - domain.size();
    return offset > 0 && host[offset - 1] == '.' &&
           host.compare(offset, domain.size(), domain) == 0;
}

template <typename Container>
bool endsWithAny(std::string_view text, const Container &suffixes) {
    for (std::string_view suffix : suffixes) {
        if (text.size() >= suffix.size() &&
            text.compare(text.size() - suffix.size(), suffix.size(), suffix) == 0) {
            return true;
        }
    }
    return false;
}

std::string formatFromContentType(std::string_view contentType) {
    const std::string lower = toLowerAscii(contentType);
    if (lower.find("application/vnd.apple.mpegurl") != std::string::npos ||
        lower.find("application/x-mpegurl") != std::string::npos) {
        return "hls";
    }
    if (lower.find("application/dash+xml") != std::string::npos) {
        return "dash";
    }
    if (lower.find("video/mp4") != std::string::npos) {
        return "mp4";
    }
    if (lower.find("video/x-flv") != std::string::npos) {
        return "flv";
    }
    if (lower.find("video/x-matroska") != std::string::npos) {
        return "mkv";
    }
    return {};
}

std::map<std::string, std::string> filterPlaybackHeaders(
    const std::map<std::string, std::string> &headers) {
    std::map<std::string, std::string> filtered;
    for (const auto &[key, value] : headers) {
        const std::string lowerKey = toLowerAscii(trimAscii(key));
        const std::string trimmedVal = trimAscii(value);
        if (lowerKey.empty() || trimmedVal.empty()) {
            continue;
        }
        const bool allowed = std::any_of(
            kPlaybackHeaderAllowList.begin(),
            kPlaybackHeaderAllowList.end(),
            [&lowerKey](std::string_view candidate) { return candidate == lowerKey; });
        if (allowed) {
            filtered[trimAscii(key)] = trimmedVal;
        }
    }
    return filtered;
}

#ifdef _WIN32
std::string wideToUtf8(const std::wstring &wide) {
    if (wide.empty()) {
        return {};
    }
    const int sizeNeeded = WideCharToMultiByte(
        CP_UTF8, 0, wide.c_str(), static_cast<int>(wide.size()), nullptr, 0, nullptr, nullptr);
    if (sizeNeeded <= 0) {
        return {};
    }
    std::string out(static_cast<size_t>(sizeNeeded), '\0');
    WideCharToMultiByte(
        CP_UTF8, 0, wide.c_str(), static_cast<int>(wide.size()), out.data(), sizeNeeded, nullptr, nullptr);
    return out;
}

std::string queryRegStringValue(HKEY hKey, const wchar_t *valueName) {
    DWORD type = 0;
    DWORD byteSize = 0;
    LONG status = RegQueryValueExW(hKey, valueName, nullptr, &type, nullptr, &byteSize);
    if (status != ERROR_SUCCESS || (type != REG_SZ && type != REG_EXPAND_SZ) || byteSize == 0) {
        return {};
    }

    std::wstring buffer(byteSize / sizeof(wchar_t), L'\0');
    status = RegQueryValueExW(
        hKey, valueName, nullptr, &type, reinterpret_cast<LPBYTE>(buffer.data()), &byteSize);
    if (status != ERROR_SUCCESS) {
        return {};
    }

    while (!buffer.empty() && buffer.back() == L'\0') {
        buffer.pop_back();
    }
    return wideToUtf8(buffer);
}

bool probeRegistryKey(
    HKEY root,
    const wchar_t *subKey,
    const char *sourceLabel,
    WebView2RuntimeInfo &outInfo) {
    HKEY hKey = nullptr;
    if (RegOpenKeyExW(root, subKey, 0, KEY_READ, &hKey) != ERROR_SUCCESS) {
        return false;
    }

    const std::string version = queryRegStringValue(hKey, L"pv");
    const std::string location = queryRegStringValue(hKey, L"location");
    RegCloseKey(hKey);

    if (version.empty() || version == "0.0.0.0") {
        return false;
    }

    outInfo.available = true;
    outInfo.version = version;
    outInfo.location = location;
    outInfo.source = sourceLabel;
    return true;
}
#endif

} // namespace

bool WebSniffer::isMediaUrl(const std::string &url) {
    const std::string pathLower = extractPathLower(url);
    if (pathLower.empty()) {
        return false;
    }
    if (endsWithAny(pathLower, kIgnoredAssetExtensions)) {
        return false;
    }
    return endsWithAny(pathLower, kMediaExtensions);
}

bool WebSniffer::shouldBlockAssetUrl(const std::string &url) {
    if (isMediaUrl(url)) {
        return false;
    }
    const std::string pathLower = extractPathLower(url);
    if (!pathLower.empty() && endsWithAny(pathLower, kBlockedAssetExtensions)) {
        return true;
    }
    const std::string host = extractHostLower(url);
    if (host.empty()) {
        return false;
    }
    for (std::string_view domain : kBlockedTrackerHosts) {
        if (hostMatchesDomain(host, domain)) {
            return true;
        }
    }
    return false;
}

std::string WebSniffer::inferFormatHint(const std::string &url) {
    const std::string pathLower = extractPathLower(url);
    if (pathLower.empty() || endsWithAny(pathLower, kIgnoredAssetExtensions)) {
        return {};
    }
    if (endsWithAny(pathLower, std::array<std::string_view, 1>{".m3u8"})) {
        return "hls";
    }
    if (endsWithAny(pathLower, std::array<std::string_view, 1>{".mp4"})) {
        return "mp4";
    }
    if (endsWithAny(pathLower, std::array<std::string_view, 1>{".flv"})) {
        return "flv";
    }
    if (endsWithAny(pathLower, std::array<std::string_view, 1>{".mpd"})) {
        return "dash";
    }
    if (endsWithAny(pathLower, std::array<std::string_view, 1>{".mkv"})) {
        return "mkv";
    }
    return {};
}

std::optional<SniffCandidate> WebSniffer::matchRequest(
    const std::string &url,
    const std::map<std::string, std::string> &headers) {
    const std::string trimmedUrl = trimAscii(url);
    const std::string pathLower = extractPathLower(trimmedUrl);
    if (pathLower.empty() || endsWithAny(pathLower, kIgnoredAssetExtensions)) {
        return std::nullopt;
    }

    std::string hint = inferFormatHint(trimmedUrl);
    int score = 0;

    if (!hint.empty()) {
        score = (hint == "hls" || hint == "dash") ? 100 : 90;
    } else {
        for (const auto &[key, value] : headers) {
            if (toLowerAscii(trimAscii(key)) == "content-type") {
                hint = formatFromContentType(value);
                if (!hint.empty()) {
                    score = 80;
                    break;
                }
            }
        }
    }

    if (score == 0) {
        return std::nullopt;
    }

    SniffCandidate candidate;
    candidate.url = trimmedUrl;
    candidate.headers = filterPlaybackHeaders(headers);
    candidate.formatHint = hint;
    candidate.score = score;
    return candidate;
}

WebView2RuntimeInfo WebSniffer::detectWebView2Runtime() {
    WebView2RuntimeInfo info;
#ifdef _WIN32
    constexpr const wchar_t *kWow64Path =
        L"SOFTWARE\\WOW6432Node\\Microsoft\\EdgeUpdate\\Clients\\"
        L"{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}";
    constexpr const wchar_t *kNativePath =
        L"SOFTWARE\\Microsoft\\EdgeUpdate\\Clients\\"
        L"{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}";
    constexpr const wchar_t *kUserPath =
        L"Software\\Microsoft\\EdgeUpdate\\Clients\\"
        L"{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}";

    if (probeRegistryKey(HKEY_LOCAL_MACHINE, kWow64Path, "HKLM_WOW6432", info)) {
        return info;
    }
    if (probeRegistryKey(HKEY_LOCAL_MACHINE, kNativePath, "HKLM", info)) {
        return info;
    }
    probeRegistryKey(HKEY_CURRENT_USER, kUserPath, "HKCU", info);
#endif
    return info;
}

} // namespace iris
