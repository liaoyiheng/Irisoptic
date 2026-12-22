use std::sync::LazyLock;

use iris_model::ErrorCode;
use regex::Regex;

pub(crate) const CREDENTIAL_ERROR_MESSAGE: &str = "账号凭据校验失败，请重新登录或检查设置";
pub(crate) const PAN_AUTH_GUIDANCE: &str = "请先绑定网盘账号或刷新网盘授权";

pub(crate) fn clean_source_reason(raw: &str) -> String {
    static LINKS: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r#"(?i)(?:[a-z][a-z0-9+.-]*://|//|[?&][\w.-]+=)[^\s<>"'，。；]+"#)
            .expect("source link pattern")
    });
    static SECRET: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(
            r#"(?ix)
            (?:(?-u:\b)(?:[a-z0-9_-]*token|[a-z0-9_-]*cookie|authorization|bearer|basic|api[ _-]?key|
            password|passwd|pwd|secret|credential|session[ _-]?id|username)["']?\s*(?:[=:：＝]|\bis\s+)
            |(?-u:\b)(?:bearer|basic)\s+|(?:密码|口令|凭据|提取码)\s*[=:：＝])"#,
        )
        .expect("source credential pattern")
    });
    static LABEL: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r"^\s*\[?[\w.-]+\]\([\w.-]+\)\s*[:：]?\s*").expect("source operation")
    });
    let raw = LABEL.replace(raw, "");
    let without_links = LINKS.replace_all(&raw, " ");
    // A credential header can contain multiple values, so discard its entire suffix.
    let prefix = SECRET
        .find(&without_links)
        .map_or(without_links.as_ref(), |secret| {
            &without_links[..secret.start()]
        });
    prefix
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .trim_matches(|ch: char| ch.is_whitespace() || ",，:：;；([{\"'".contains(ch))
        .chars()
        .take(160)
        .collect()
}

pub(crate) fn user_message(code: ErrorCode, raw: &str) -> String {
    if let Some(message) = crate::torrent::user_message(raw) {
        return message.into();
    }
    match code {
        ErrorCode::PanQuotaFull if raw.contains("本月存储额度不足") || raw.contains("升级VIP") => return raw.into(),
        ErrorCode::InvalidInput if raw.starts_with("移动云盘缺少上游短信") || raw.starts_with("迅雷缺少上游短信") => return raw.into(),
        ErrorCode::PanAuthRequired | ErrorCode::PanAuthExpired => {
            let reason = clean_source_reason(raw);
            let lowercase = reason.to_ascii_lowercase();
            if reason != "源包返回操作失败"
                && !lowercase.contains("cookie")
                && !lowercase.contains("token")
                && is_readable_chinese(&reason, &lowercase)
            {
                return reason;
            }
            return fallback_message(code).into();
        }
        ErrorCode::ShareInvalid => {
            let reason = clean_source_reason(raw);
            if reason != "源包返回操作失败"
                && is_readable_chinese(&reason, &reason.to_ascii_lowercase())
            {
                return format!("{reason}，请切换其他片源");
            }
            return fallback_message(code).into();
        }
        ErrorCode::SiteUnavailable => {
            let reason = clean_source_reason(raw);
            return match reason.as_str() {
                "Source title was not found" => "该站点暂未找到对应片源，请切换其他站点".into(),
                "Source site is unavailable" => "当前片源站点暂时不可用，请切换其他站点".into(),
                "" | "源包返回操作失败" => fallback_message(code).into(),
                _ => reason,
            };
        }
        _ => {}
    }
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
    } else if has_any(&["unknown playback line", "unknown playback episode"]) {
        "当前线路或集数已失效，请重新选集"
    } else if has("playback was replaced") {
        "已切换至新的播放任务"
    } else if has_any(&["iptv", "channel"]) && has("unknown") {
        "未找到该电视频道，请刷新频道列表"
    } else if has_any(&[
        "hls manifest requires direct playback",
        "single hls",
        "单路 hls",
    ]) {
        "检测到这是单路 HLS 媒体流而非频道清单，请直接播放或改填频道列表地址"
    } else if has_any(&["m3u", "playlist", "epg"]) {
        "电视源地址解析失败，请检查订阅链接是否正确"
    } else if has_any(&["offline", "not live", "未开播"]) {
        "当前主播未开播"
    } else if has("live danmaku unavailable for this room") {
        "当前直播间无法连接弹幕"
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
        ErrorCode::HistoryNotFound => "未找到播放记录",
        ErrorCode::EpisodeUnavailable => "原剧集已不可用，请重新搜源",
        ErrorCode::DetailUnavailable => "无法获取原条目详情，请重新搜源",
        ErrorCode::SiteUnavailable => "当前站点暂时不可用，请切换其他站点重试",
        ErrorCode::PanAuthRequired => PAN_AUTH_GUIDANCE,
        ErrorCode::PanAuthExpired => "网盘授权已过期，请刷新网盘授权",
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
        ErrorCode::ShareInvalid => "分享链接已失效或被封禁，请切换其他片源",
        ErrorCode::SharePasswordRequired => "该分享链接需要提取码，请输入后重试",
        ErrorCode::Internal => "处理请求时发生异常，请稍后重试",
    }
}

#[cfg(test)]
mod tests {
    use super::{ErrorCode, user_message};

    #[test]
    fn explains_share_and_pan_errors_without_credentials() {
        for suffix in [
            "https://name:private@host/s?a=private#private Cookie: sid=private; uid=private",
            "Authorization: Bearer private",
            r#"{"password":"private"}"#,
            "token=private",
            "?signature=private",
        ] {
            assert_eq!(
                user_message(
                    ErrorCode::ShareInvalid,
                    &format!("夸克分享链接失效或已取消 {suffix}")
                ),
                "夸克分享链接失效或已取消，请切换其他片源"
            );
        }
        assert_eq!(
            user_message(ErrorCode::ShareInvalid, "源包返回操作失败"),
            "分享链接已失效或被封禁，请切换其他片源"
        );
        assert_eq!(
            user_message(ErrorCode::PanAuthRequired, "请先配置夸克网盘 Cookie"),
            "请先绑定网盘账号或刷新网盘授权"
        );
        assert_eq!(
            user_message(ErrorCode::SiteUnavailable, "Provider endpoint not found"),
            "Provider endpoint not found"
        );
        assert_eq!(
            user_message(ErrorCode::SiteUnavailable, "服务器维护Cookie：sid=private"),
            "服务器维护"
        );
    }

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
    fn maps_single_hls_to_direct_playback_guidance() {
        for raw in [
            "HLS manifest requires direct playback",
            "这是单路 HLS 媒体流，不能作为频道清单导入",
            "Single HLS playlist at stream.m3u8",
        ] {
            assert_eq!(
                user_message(ErrorCode::InvalidInput, raw),
                "检测到这是单路 HLS 媒体流而非频道清单，请直接播放或改填频道列表地址",
                "{raw}"
            );
        }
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
