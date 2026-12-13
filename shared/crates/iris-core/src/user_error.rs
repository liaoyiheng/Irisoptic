use std::sync::LazyLock;

use iris_model::ErrorCode;
use regex::Regex;

pub(crate) const CREDENTIAL_ERROR_MESSAGE: &str = "账号凭据校验失败，请重新登录或检查设置";

pub(crate) fn user_message(code: ErrorCode, raw: &str) -> String {
    let cleaned = crate::sanitize_error_message(raw);
    let lowercase = cleaned.to_ascii_lowercase();
    if let Some(message) = contextual_message(code, &lowercase) {
        return message.into();
    }
    if is_readable_chinese(&cleaned, &lowercase) {
        return cleaned;
    }
    fallback_message(code).into()
}

fn contextual_message(code: ErrorCode, message: &str) -> Option<&'static str> {
    let has = |keyword: &str| message.contains(keyword);
    let has_any = |keywords: &[&str]| keywords.iter().any(|keyword| has(keyword));
    let description = if has("tmdb") {
        if code == ErrorCode::NotConfigured || has_any(&["not configured", "api key", "missing"]) {
            "TMDB 尚未配置，请先在设置中填写 API Key"
        } else if code == ErrorCode::UpstreamRejected
            || has_any(&["401", "invalid", "credential", "token"])
        {
            "TMDB 凭据无效或已过期，请在设置中重新检查"
        } else if has("title") {
            "请输入要搜索的片名"
        } else {
            "TMDB 资料加载失败，请检查网络或代理后重试"
        }
    } else if has("bangumi") {
        if has_any(&["title", "keyword"]) {
            "请输入要搜索的番剧名称"
        } else if code == ErrorCode::UpstreamRejected || has_any(&["token", "credential", "401"]) {
            "Bangumi 凭据无效，请检查设置"
        } else {
            "Bangumi 资料加载失败，请稍后重试"
        }
    } else if code == ErrorCode::NotConfigured && has_any(&["install a source pack", "source pack"])
    {
        "尚未安装点播源包，请先前往设置安装源包"
    } else if has("source title was not found")
        || (code == ErrorCode::SiteUnavailable && has("not found"))
    {
        "该站点暂未找到对应片源，请切换其他站点"
    } else if has("source site is unavailable") {
        "当前片源站点暂时不可用，请切换其他站点"
    } else if has_any(&["unknown playback line", "unknown playback episode"]) {
        "当前线路或集数已失效，请重新选集"
    } else if has("playback was replaced") {
        "已切换至新的播放任务"
    } else if has_any(&["iptv", "channel"]) && has("unknown") {
        "未找到该电视频道，请刷新频道列表"
    } else if has_any(&["m3u", "playlist", "epg"]) {
        "电视源地址解析失败，请检查订阅链接是否正确"
    } else if has_any(&["offline", "not live", "未开播"]) {
        "当前主播未开播"
    } else if has("room") && has("not found") {
        "未找到该直播间"
    } else if message == CREDENTIAL_ERROR_MESSAGE {
        CREDENTIAL_ERROR_MESSAGE
    } else {
        return None;
    };
    Some(description)
}

fn is_readable_chinese(message: &str, lowercase: &str) -> bool {
    static ERROR_CODE: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r"\b[A-Z]{2,}(?:_[A-Z0-9]{2,})+\b").expect("error code pattern")
    });
    const TECHNICAL_MARKERS: &[&str] = &[
        "http://",
        "https://",
        "::",
        "com.",
        "org.",
        "net.",
        "io.",
        "app.irisoptic.",
        "uniffi.",
        "iris_",
        "quickjs",
        "reqwest",
        "sqlite",
        "tokio",
        "exception",
        "error:",
        "stack",
        "panicked",
        "http status",
        "status code",
        ".dll",
        ".so",
        ".rs:",
        ".kt:",
        ".cpp:",
        "traceback",
        "errno",
    ];
    !message.trim().is_empty()
        && message.chars().count() <= 80
        && message
            .chars()
            .any(|ch| matches!(ch, '\u{4E00}'..='\u{9FFF}'))
        && !TECHNICAL_MARKERS
            .iter()
            .any(|marker| lowercase.contains(marker))
        && !ERROR_CODE.is_match(message)
}

fn fallback_message(code: ErrorCode) -> &'static str {
    match code {
        ErrorCode::SiteUnavailable => "当前站点暂时不可用，请切换其他站点重试",
        ErrorCode::PanAuthRequired => "该资源需要先完成网盘账号授权",
        ErrorCode::PanAuthExpired => "网盘授权已过期，请重新授权",
        ErrorCode::PanQuotaFull => "网盘空间或转存配额不足，请清理后重试",
        ErrorCode::PackIncompatible => "当前源包与本版本不兼容，请更新源包或应用",
        ErrorCode::PackVerificationFailed => "源包校验未通过，请检查订阅地址后重试",
        ErrorCode::ProxyTaskInvalid => "媒体代理任务已失效，请重新选集播放",
        ErrorCode::UpstreamRejected => "上游服务拒绝访问，请检查账号凭据或稍后重试",
        ErrorCode::UpstreamOffline => "当前频道或直播间暂未开播",
        ErrorCode::Cancelled => "操作已取消",
        ErrorCode::Network => "网络连接失败，请检查网络或代理设置后重试",
        ErrorCode::Timeout => "请求超时，请检查网络后重试",
        ErrorCode::RateLimited => "请求过于频繁，请稍后再试",
        ErrorCode::NotConfigured => "相关服务尚未配置，请先前往设置完成配置",
        ErrorCode::Protocol => "服务返回数据异常，请稍后重试",
        ErrorCode::InvalidInput => "输入内容或参数有误，请检查后重试",
        ErrorCode::Storage => "本地数据读写失败，请检查存储空间和权限",
        ErrorCode::PlaybackUnsupported => "当前线路或格式暂不支持播放，请切换其他线路",
        ErrorCode::DecodeFailed => "视频解码失败，请切换解码器或线路重试",
        ErrorCode::FirstFrameTimeout => "视频加载首帧超时，请检查网络或切换线路",
        ErrorCode::CastFailed => "投屏失败，请确认设备在同一局域网后重试",
        ErrorCode::PanPermissionDenied => "当前网盘账号无权访问该资源",
        ErrorCode::ShareInvalid => "分享链接无效或已过期",
        ErrorCode::SharePasswordRequired => "该分享链接需要提取码，请输入后重试",
        ErrorCode::Internal => "处理请求时发生异常，请稍后重试",
    }
}

#[cfg(test)]
mod tests {
    use super::{ErrorCode, user_message};

    #[test]
    fn replaces_technical_messages_with_chinese() {
        for raw in [
            "Request timed out",
            "请求失败 com.example.App",
            "请求失败 APP.IRISOPTIC.foo",
            "请求失败 uniffi.iris_ffi.FfiException",
            "请求失败 ERROR_CODE_IO_BAD_HTTP_STATUS",
            "请求失败 SITE_UNAVAILABLE",
            "请求失败 reqwest::Error",
            "请求失败，请检查 https://example.com/path",
        ] {
            assert_eq!(
                user_message(ErrorCode::Network, raw),
                "网络连接失败，请检查网络或代理设置后重试",
                "{raw}"
            );
        }
    }

    #[test]
    fn preserves_short_chinese_messages() {
        let message = "当前线路暂不支持，请更换其他线路";
        assert_eq!(
            user_message(ErrorCode::PlaybackUnsupported, message),
            message
        );
    }

    #[test]
    fn selects_contextual_chinese_messages() {
        for (code, raw, expected) in [
            (
                ErrorCode::NotConfigured,
                "TmDb is not configured",
                "TMDB 尚未配置，请先在设置中填写 API Key",
            ),
            (
                ErrorCode::NotConfigured,
                "Install a source pack first",
                "尚未安装点播源包，请先前往设置安装源包",
            ),
            (
                ErrorCode::UpstreamOffline,
                "Room is OFFLINE",
                "当前主播未开播",
            ),
            (
                ErrorCode::UpstreamRejected,
                "Request failed: access_token=secret",
                "账号凭据校验失败，请重新登录或检查设置",
            ),
        ] {
            assert_eq!(user_message(code, raw), expected, "{raw}");
        }
    }
}
