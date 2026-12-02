use std::cmp::Ordering;

use url::Url;

use crate::driver::{PanShareFile, PanShareRef};

const VIDEO_EXTENSIONS: &[&str] = &[
    "mp4", "mkv", "avi", "mov", "flv", "wmv", "ts", "m2ts", "m4v", "webm", "rmvb", "mpg", "mpeg",
    "3gp", "iso",
];

/// Returns the Chinese display name for a canonical cloud-drive ID.
pub fn pan_display_name(pan_id: &str) -> &'static str {
    match pan_id {
        "quark" => "夸克网盘",
        "uc" => "UC 网盘",
        "aliyun" => "阿里云盘",
        "baidu" => "百度网盘",
        "p115" => "115 网盘",
        "p189" => "天翼云盘",
        "p123" => "123 云盘",
        "p139" => "移动云盘",
        "xunlei" => "迅雷云盘",
        _ => "未知网盘",
    }
}

/// Parses a single cloud-drive share URL (optionally followed by an extraction code).
pub fn parse_share_url(raw: &str) -> Option<PanShareRef> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    let start = find_next_scheme(trimmed, 0)?;
    let (url_str, end) = slice_url_token(trimmed, start);
    let tail = &trimmed[end..];
    parse_url_with_tail(url_str, tail)
}

/// Extracts and deduplicates all cloud-drive share links from free-form text.
pub fn extract_share_links(text: &str) -> Vec<PanShareRef> {
    let mut results: Vec<PanShareRef> = Vec::new();
    let mut cursor = 0;

    while let Some(start) = find_next_scheme(text, cursor) {
        let (url_str, end) = slice_url_token(text, start);
        let next_start = find_next_scheme(text, end).unwrap_or(text.len());
        let tail = &text[end..next_start];

        if let Some(parsed) = parse_url_with_tail(url_str, tail) {
            if let Some(existing) = results
                .iter_mut()
                .find(|item| item.pan == parsed.pan && item.share_id == parsed.share_id)
            {
                if existing.pwd.is_none() && parsed.pwd.is_some() {
                    existing.pwd = parsed.pwd;
                }
            } else {
                results.push(parsed);
            }
        }
        cursor = end.max(start + 1);
    }

    results
}

/// Returns `true` if `name` has a supported video file extension (case-insensitive).
pub fn is_video_filename(name: &str) -> bool {
    let trimmed = name.trim();
    let Some((stem, ext)) = trimmed.rsplit_once('.') else {
        return false;
    };
    if stem.is_empty() {
        return false;
    }
    let lower = ext.to_ascii_lowercase();
    VIDEO_EXTENSIONS.contains(&lower.as_str())
}

/// Strips a known video file extension from `name` for episode display.
pub fn clean_episode_label(name: &str) -> String {
    let trimmed = name.trim();
    if is_video_filename(trimmed)
        && let Some((stem, _)) = trimmed.rsplit_once('.')
    {
        return stem.trim().to_string();
    }
    trimmed.to_string()
}

/// Sorts share entries with directories first and natural numeric ordering by name.
pub fn sort_share_files(files: &mut [PanShareFile]) {
    files.sort_by(|a, b| {
        (!a.is_dir)
            .cmp(&(!b.is_dir))
            .then_with(|| natural_cmp(&a.name, &b.name))
            .then_with(|| a.fid.cmp(&b.fid))
    });
}

fn find_next_scheme(text: &str, from: usize) -> Option<usize> {
    let slice = text.get(from..)?;
    let lower = slice.to_ascii_lowercase();
    ["https://", "http://", "pan://"]
        .into_iter()
        .filter_map(|scheme| lower.find(scheme).map(|idx| from + idx))
        .min()
}

fn slice_url_token(text: &str, start: usize) -> (&str, usize) {
    let rest = &text[start..];
    let len = rest
        .char_indices()
        .find(|(_, ch)| {
            ch.is_whitespace()
                || matches!(
                    ch,
                    '<' | '>' | '"' | '\'' | ')' | ']' | '}' | '，' | '。' | '；' | '！' | '）' | '】'
                )
        })
        .map(|(idx, _)| idx)
        .unwrap_or(rest.len());
    (&text[start..start + len], start + len)
}

fn parse_url_with_tail(url_str: &str, tail: &str) -> Option<PanShareRef> {
    let parsed = Url::parse(url_str).ok()?;
    let (pan, share_id, code_as_id) = match_pan_and_share_id(&parsed)?;
    let mut pwd = extract_pwd_from_url(&parsed, code_as_id);
    if pwd.is_none() {
        pwd = extract_pwd_from_tail(tail);
    }

    Some(PanShareRef {
        pan: pan.to_string(),
        share_id,
        pwd,
        raw_url: url_str.to_string(),
    })
}

fn match_pan_and_share_id(url: &Url) -> Option<(&'static str, String, bool)> {
    if url.scheme().eq_ignore_ascii_case("pan") {
        let host = url.host_str()?.to_ascii_lowercase();
        let pan = normalize_pan_id(&host)?;
        let seg = first_share_id_segment(url.path())?;
        return Some((pan, seg, false));
    }

    let host = url.host_str()?.to_ascii_lowercase();
    let path = url.path();

    if host == "pan.quark.cn" {
        return extract_s_path(path).map(|id| ("quark", id, false));
    }
    if host == "drive.uc.cn" {
        return extract_s_path(path).map(|id| ("uc", id, false));
    }
    if matches!(
        host.as_str(),
        "aliyundrive.com" | "www.aliyundrive.com" | "alipan.com" | "www.alipan.com"
    ) {
        return extract_s_path(path).map(|id| ("aliyun", id, false));
    }
    if host == "pan.baidu.com" || host == "yun.baidu.com" {
        return extract_s_path(path).map(|id| ("baidu", id, false));
    }
    if matches!(
        host.as_str(),
        "115.com" | "www.115.com" | "anxia.com" | "www.anxia.com" | "115cdn.com" | "www.115cdn.com"
    ) {
        return extract_s_path(path).map(|id| ("p115", id, false));
    }
    if host == "cloud.189.cn" {
        return match_p189(url);
    }
    if is_p123_host(&host) {
        return extract_s_path(path).map(|id| ("p123", id, false));
    }
    if host == "yun.139.com" || host == "caiyun.139.com" {
        return match_p139(url);
    }
    if host == "pan.xunlei.com" {
        return extract_s_path(path).map(|id| ("xunlei", id, false));
    }
    None
}

fn normalize_pan_id(host: &str) -> Option<&'static str> {
    match host {
        "quark" => Some("quark"),
        "uc" => Some("uc"),
        "aliyun" => Some("aliyun"),
        "baidu" => Some("baidu"),
        "p115" | "115" => Some("p115"),
        "p189" | "189" => Some("p189"),
        "p123" | "123" => Some("p123"),
        "p139" | "139" => Some("p139"),
        "xunlei" => Some("xunlei"),
        _ => None,
    }
}

fn is_p123_host(host: &str) -> bool {
    let bare = host.strip_prefix("www.").unwrap_or(host);
    matches!(
        bare,
        "123pan.com"
            | "123pan.cn"
            | "123684.com"
            | "123684.cn"
            | "123865.com"
            | "123865.cn"
            | "123592.com"
            | "123592.cn"
    )
}

fn match_p189(url: &Url) -> Option<(&'static str, String, bool)> {
    let path = url.path();
    if let Some(rest) = path.strip_prefix("/t/").or_else(|| path.strip_prefix("/share/"))
        && let Some(id) = first_share_id_segment(rest)
    {
        return Some(("p189", id, false));
    }
    if path.starts_with("/web/share")
        && let Some(code) = query_param(url.query(), "code")
        && is_valid_share_id(&code)
    {
        return Some(("p189", code, true));
    }
    if let Some(frag) = url.fragment()
        && let Some(rest) = frag.strip_prefix("/t/").or_else(|| frag.strip_prefix("t/"))
        && let Some(id) = first_share_id_segment(rest)
    {
        return Some(("p189", id, false));
    }
    None
}

fn match_p139(url: &Url) -> Option<(&'static str, String, bool)> {
    let path = url.path();
    if let Some(rest) = path.strip_prefix("/w/i/")
        && let Some(id) = first_share_id_segment(rest)
    {
        return Some(("p139", id, false));
    }
    if path == "/m/i"
        && let Some(query) = url.query()
    {
        if let Some(id) = query_param(Some(query), "linkID")
            && is_valid_share_id(&id)
        {
            return Some(("p139", id, false));
        }
        let first = query.split('&').next().unwrap_or("");
        if !first.contains('=') && is_valid_share_id(first) {
            return Some(("p139", first.to_string(), false));
        }
    }
    if let Some(link_id) = query_param(url.query(), "linkID")
        && is_valid_share_id(&link_id)
    {
        return Some(("p139", link_id, false));
    }
    if let Some(frag) = url.fragment() {
        let frag_path = frag.split('?').next().unwrap_or(frag);
        if let Some(rest) = frag_path
            .strip_prefix("/w/i/")
            .or_else(|| frag_path.strip_prefix("w/i/"))
            && let Some(id) = first_share_id_segment(rest)
        {
            return Some(("p139", id, false));
        }
        if let Some((_, frag_query)) = frag.split_once('?')
            && let Some(link_id) = query_param(Some(frag_query), "linkID")
            && is_valid_share_id(&link_id)
        {
            return Some(("p139", link_id, false));
        }
    }
    None
}

fn extract_s_path(path: &str) -> Option<String> {
    let rest = path.strip_prefix("/s/")?;
    first_share_id_segment(rest)
}

fn first_share_id_segment(rest: &str) -> Option<String> {
    let trimmed = rest.trim_start_matches('/');
    let seg = trimmed.split(['/', '?', '#']).next()?;
    if is_valid_share_id(seg) {
        Some(seg.to_string())
    } else {
        None
    }
}

fn is_valid_share_id(seg: &str) -> bool {
    !seg.is_empty()
        && seg
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}

fn extract_pwd_from_url(url: &Url, code_as_id: bool) -> Option<String> {
    let keys: &[&str] = if code_as_id {
        &["pwd", "password", "p"]
    } else {
        &["pwd", "code", "password", "p"]
    };
    for key in keys {
        if let Some(val) = query_param(url.query(), key)
            && is_valid_pwd(&val)
        {
            return Some(val);
        }
    }
    if let Some(frag) = url.fragment() {
        let frag_query = frag.split_once('?').map(|(_, q)| q).unwrap_or(frag);
        for key in keys {
            if let Some(val) = query_param(Some(frag_query), key)
                && is_valid_pwd(&val)
            {
                return Some(val);
            }
        }
    }
    None
}

fn query_param(query: Option<&str>, target: &str) -> Option<String> {
    let q = query?;
    for pair in q.split('&') {
        let Some((k, v)) = pair.split_once('=') else {
            continue;
        };
        if k.eq_ignore_ascii_case(target) && !v.is_empty() {
            return Some(v.to_string());
        }
    }
    None
}

fn extract_pwd_from_tail(tail: &str) -> Option<String> {
    let window = tail.chars().take(64).collect::<String>();
    for marker in ["提取码", "访问码", "密码"] {
        if let Some(idx) = window.find(marker) {
            let after = &window[idx + marker.len()..];
            let cleaned = after.trim_start_matches(|c: char| c == ':' || c == '：' || c.is_whitespace());
            let code: String = cleaned
                .chars()
                .take_while(|c| c.is_ascii_alphanumeric())
                .collect();
            if is_valid_pwd(&code) {
                return Some(code);
            }
        }
    }
    None
}

fn is_valid_pwd(val: &str) -> bool {
    (4..=8).contains(&val.len()) && val.bytes().all(|b| b.is_ascii_alphanumeric())
}

fn natural_cmp(a: &str, b: &str) -> Ordering {
    let mut ia = a.char_indices().peekable();
    let mut ib = b.char_indices().peekable();

    while let (Some(&(_, ca)), Some(&(_, cb))) = (ia.peek(), ib.peek()) {
        if ca.is_ascii_digit() && cb.is_ascii_digit() {
            let na = consume_digits(a, &mut ia);
            let nb = consume_digits(b, &mut ib);
            let ord = compare_numeric_slices(na, nb);
            if ord != Ordering::Equal {
                return ord;
            }
            continue;
        }
        let ord = ca.to_ascii_lowercase().cmp(&cb.to_ascii_lowercase());
        if ord != Ordering::Equal {
            return ord;
        }
        ia.next();
        ib.next();
    }

    a.len().cmp(&b.len()).then_with(|| a.cmp(b))
}

fn consume_digits<'a>(
    src: &'a str,
    iter: &mut std::iter::Peekable<std::str::CharIndices<'a>>,
) -> &'a str {
    let start = iter.peek().map(|&(idx, _)| idx).unwrap_or(src.len());
    let mut end = start;
    while let Some(&(idx, ch)) = iter.peek() {
        if !ch.is_ascii_digit() {
            break;
        }
        end = idx + ch.len_utf8();
        iter.next();
    }
    &src[start..end]
}

fn compare_numeric_slices(a: &str, b: &str) -> Ordering {
    let ta = a.trim_start_matches('0');
    let tb = b.trim_start_matches('0');
    ta.len()
        .cmp(&tb.len())
        .then_with(|| ta.cmp(tb))
        .then_with(|| a.len().cmp(&b.len()))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::BTreeMap;

    #[test]
    fn parses_all_nine_pans_and_pan_scheme() {
        let cases = [
            ("https://pan.quark.cn/s/abc123DEF?pwd=8888", "quark", "abc123DEF", Some("8888")),
            ("https://drive.uc.cn/s/uc9988#pwd=ab12", "uc", "uc9988", Some("ab12")),
            ("https://www.alipan.com/s/ali7766?code=4321", "aliyun", "ali7766", Some("4321")),
            ("https://aliyundrive.com/s/ali5544", "aliyun", "ali5544", None),
            ("https://pan.baidu.com/s/1XyZ_90-a?pwd=qwer", "baidu", "1XyZ_90-a", Some("qwer")),
            ("https://yun.baidu.com/s/1BaiduOld", "baidu", "1BaiduOld", None),
            ("https://115cdn.com/s/sw3abc?password=1234", "p115", "sw3abc", Some("1234")),
            ("https://anxia.com/s/sw9xyz", "p115", "sw9xyz", None),
            ("https://cloud.189.cn/t/Y77n2q?pwd=9900", "p189", "Y77n2q", Some("9900")),
            ("https://cloud.189.cn/web/share?code=Q77b1z&pwd=4567", "p189", "Q77b1z", Some("4567")),
            ("https://cloud.189.cn/share/S99a1b", "p189", "S99a1b", None),
            ("https://www.123865.com/s/123panId?pwd=mnop", "p123", "123panId", Some("mnop")),
            ("https://123pan.cn/s/abc987", "p123", "abc987", None),
            ("https://yun.139.com/w/i/2i5abcDEF", "p139", "2i5abcDEF", None),
            ("https://caiyun.139.com/m/i?2i5mQuery", "p139", "2i5mQuery", None),
            ("https://yun.139.com/#/w/i/2i5hashId?pwd=7788", "p139", "2i5hashId", Some("7788")),
            ("https://yun.139.com/w/i/?linkID=2i5linkId", "p139", "2i5linkId", None),
            ("https://pan.xunlei.com/s/VNxunlei1?pwd=6666", "xunlei", "VNxunlei1", Some("6666")),
            ("pan://quark/customShare1?pwd=z1x2", "quark", "customShare1", Some("z1x2")),
        ];

        for (raw, expected_pan, expected_id, expected_pwd) in cases {
            let parsed = parse_share_url(raw).unwrap_or_else(|| panic!("failed to parse {raw}"));
            assert_eq!(parsed.pan, expected_pan, "url={raw}");
            assert_eq!(parsed.share_id, expected_id, "url={raw}");
            assert_eq!(parsed.pwd.as_deref(), expected_pwd, "url={raw}");
        }
    }

    #[test]
    fn parses_inline_extraction_codes_and_deduplicates_links() {
        let text = "夸克：https://pan.quark.cn/s/q111 提取码：ab12 \
                    重复：https://pan.quark.cn/s/q111 \
                    百度：https://pan.baidu.com/s/b222 提取码: 9x8y";
        let links = extract_share_links(text);
        assert_eq!(links.len(), 2);
        assert_eq!(links[0].pan, "quark");
        assert_eq!(links[0].share_id, "q111");
        assert_eq!(links[0].pwd.as_deref(), Some("ab12"));
        assert_eq!(links[1].pan, "baidu");
        assert_eq!(links[1].share_id, "b222");
        assert_eq!(links[1].pwd.as_deref(), Some("9x8y"));
    }

    #[test]
    fn video_filename_and_natural_sort() {
        assert!(is_video_filename("S01E01.MKV"));
        assert!(is_video_filename("movie.iso"));
        assert!(!is_video_filename("subtitle.srt"));
        assert!(!is_video_filename(".mp4"));
        assert_eq!(clean_episode_label("第02集.mp4"), "第02集");
        assert_eq!(clean_episode_label("Movie.2024"), "Movie.2024");

        let make_file = |fid: &str, name: &str| PanShareFile {
            fid: fid.into(),
            name: name.into(),
            is_dir: false,
            size: 0,
            fid_token: None,
            pdir_fid: None,
            extra: BTreeMap::new(),
        };
        let mut files = vec![
            make_file("3", "E10.mp4"),
            make_file("1", "E2.mp4"),
            make_file("2", "E1.mp4"),
        ];
        sort_share_files(&mut files);
        let names: Vec<_> = files.iter().map(|f| f.name.as_str()).collect();
        assert_eq!(names, vec!["E1.mp4", "E2.mp4", "E10.mp4"]);
    }

    #[test]
    fn parses_p_alias_and_pan_links() {
        let cases = [
            ("pan://quark/abc123?p=9z8y", "quark", "abc123", Some("9z8y")),
            ("https://115.com/s/sw123?password=ab12", "p115", "sw123", Some("ab12")),
            ("https://caiyun.139.com/w/i/xyz789", "p139", "xyz789", None),
        ];

        for (raw, expected_pan, expected_id, expected_pwd) in cases {
            let parsed = parse_share_url(raw).unwrap_or_else(|| panic!("failed to parse {raw}"));
            assert_eq!(parsed.pan, expected_pan, "url={raw}");
            assert_eq!(parsed.share_id, expected_id, "url={raw}");
            assert_eq!(parsed.pwd.as_deref(), expected_pwd, "url={raw}");
        }
    }
}
