use std::{
    collections::{BTreeMap, BTreeSet},
    sync::LazyLock,
};

use base64::{
    Engine as _,
    engine::general_purpose::{STANDARD, STANDARD_NO_PAD, URL_SAFE, URL_SAFE_NO_PAD},
};
use iris_model::{LiveStreamCandidate, MediaFormatHint};
use md5::{Digest, Md5};
use regex::Regex;
use serde_json::{Deserializer, Value};
use url::{Url, form_urlencoded};

use super::super::{candidate, media_url, rows, text};
use super::SITE;

const GUEST_UID: u64 = 1463993859134;

pub(super) fn candidates(stream: &Value, bitrate: &str, now_ms: u64) -> Vec<LiveStreamCandidate> {
    let mut result = Vec::new();
    let mut seen = BTreeSet::new();
    let list = stream
        .get("baseSteamInfoList")
        .or_else(|| stream.get("baseStreamInfoList"));
    for row in list.into_iter().flat_map(rows) {
        for (prefix, hint) in [("Flv", MediaFormatHint::Flv), ("Hls", MediaFormatHint::Hls)] {
            let item = stream_url(row, prefix, bitrate, now_ms)
                .and_then(|url| candidate(&url, bitrate, hint, SITE));
            if let Some(item) = item.filter(|item| seen.insert(item.url.clone())) {
                result.push(item);
            }
        }
    }
    result
}

fn stream_url(row: &Value, prefix: &str, bitrate: &str, now_ms: u64) -> Option<String> {
    let base = text(&row[format!("s{prefix}Url")])?;
    let suffix = text(&row[format!("s{prefix}UrlSuffix")])?;
    let stream = text(&row["sStreamName"])?;
    let raw = text(&row[format!("s{prefix}AntiCode")]).unwrap_or_default();
    let query = sign_anticode(raw, stream, bitrate, now_ms)?;
    let mut url = format!("{}/{stream}.{suffix}", base.trim_end_matches('/'));
    if !query.is_empty() {
        url.push('?');
        url.push_str(&query);
    }
    Some(url)
}

fn sign_anticode(raw: &str, stream: &str, bitrate: &str, now_ms: u64) -> Option<String> {
    let query = raw.trim_start_matches('?').replace("&amp;", "&");
    let fields = form_urlencoded::parse(query.as_bytes()).collect::<BTreeMap<_, _>>();
    let Some(fm) = fields.get("fm").filter(|fm| !fm.is_empty()) else {
        let add_ratio = bitrate != "0" && !fields.contains_key("ratio");
        let mut query = query;
        if add_ratio {
            if !query.is_empty() {
                query.push('&');
            }
            query.push_str("ratio=");
            query.push_str(bitrate);
        }
        return Some(query);
    };
    let ws_time = fields
        .get("wsTime")
        .filter(|value| !value.is_empty())?
        .as_ref();
    let template = decode_base64(&fm.replace(' ', "+"))?;
    let uid = fields
        .get("u")
        .and_then(|uid| uid.parse::<u64>().ok())
        .filter(|&uid| uid != 0)
        .unwrap_or(GUEST_UID);
    let seqid = uid.checked_add(now_ms)?.to_string();
    let uid = uid.to_string();
    let ctype = fields
        .get("ctype")
        .filter(|value| !value.is_empty())
        .map_or("huya_live", |value| value.as_ref());
    let t = fields
        .get("t")
        .filter(|value| !value.is_empty())
        .map_or("100", |value| value.as_ref());
    let ss = hex::encode(Md5::digest(format!("{seqid}|{ctype}|{t}")));
    let secret = hex::encode(Md5::digest(
        template
            .replace("$0", &uid)
            .replace("$1", stream)
            .replace("$2", &ss)
            .replace("$3", ws_time),
    ));
    let mut signed = form_urlencoded::Serializer::new(String::new());
    signed.extend_pairs([
        ("wsSecret", secret.as_str()),
        ("wsTime", ws_time),
        ("seqid", seqid.as_str()),
        ("ctype", ctype),
        ("ver", "1"),
        ("t", t),
        ("u", uid.as_str()),
        ("sv", "2401090219"),
    ]);
    if let Some(fs) = fields.get("fs") {
        signed.append_pair("fs", fs);
    }
    if bitrate != "0" {
        signed.append_pair("ratio", bitrate);
    }
    Some(signed.finish())
}

fn decode_base64(value: &str) -> Option<String> {
    [STANDARD, STANDARD_NO_PAD, URL_SAFE, URL_SAFE_NO_PAD]
        .iter()
        .find_map(|engine| String::from_utf8(engine.decode(value).ok()?).ok())
}

pub(super) fn html_candidates(html: &str, bitrate: &str, now_ms: u64) -> Vec<LiveStreamCandidate> {
    static INIT: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r#"\bHNF_GLOBAL_INIT\s*=\s*"#).unwrap());
    static LINE: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r#"(?:["']liveLineUrl["']\s*:|\bliveLineUrl\s*[:=])\s*("(?:[^"\\]|\\.)*")"#)
            .unwrap()
    });
    for assignment in INIT.find_iter(html) {
        let source = &html[assignment.end()..];
        let Some(Ok(init)) = Deserializer::from_str(source).into_iter::<Value>().next() else {
            continue;
        };
        for path in ["/stream", "/roomInfo/stream", "/data/stream", ""] {
            let Some(stream) = init.pointer(path) else {
                continue;
            };
            let streams = candidates(stream, bitrate, now_ms);
            if !streams.is_empty() {
                return streams;
            }
        }
    }
    LINE.captures_iter(html)
        .filter_map(|capture| {
            let raw: String = serde_json::from_str(capture.get(1)?.as_str()).ok()?;
            line_candidate(&raw, bitrate, now_ms)
        })
        .collect()
}

fn line_candidate(raw: &str, bitrate: &str, now_ms: u64) -> Option<LiveStreamCandidate> {
    let url = media_url(raw).or_else(|| media_url(&decode_base64(raw)?))?;
    let mut parsed = Url::parse(&url).ok()?;
    let (stream, suffix) = parsed.path_segments()?.next_back()?.rsplit_once('.')?;
    let hint = match suffix {
        "m3u8" => MediaFormatHint::Hls,
        "flv" => MediaFormatHint::Flv,
        _ => return None,
    };
    let query = sign_anticode(parsed.query().unwrap_or_default(), stream, bitrate, now_ms)?;
    parsed.set_query((!query.is_empty()).then_some(&query));
    candidate(parsed.as_str(), bitrate, hint, SITE)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn signs_anticode_with_upstream_template_and_selected_bitrate() {
        let raw = "fm=JDB8JDF8JDJ8JDM%3D&amp;wsTime=65a1ff01&amp;u=0&amp;fs=bgct";
        let query = sign_anticode(raw, "stream", "500", 1_700_000_000_000).unwrap();
        let fields = form_urlencoded::parse(query.as_bytes()).collect::<BTreeMap<_, _>>();
        assert!(fields["wsSecret"] == "44304f7775bbc3588b3e6262e9e776cf");
        assert_eq!(fields["wsTime"], "65a1ff01");
        assert_eq!(fields["seqid"], "3163993859134");
        assert_eq!(fields["ctype"], "huya_live");
        assert_eq!(fields["ver"], "1");
        assert_eq!(fields["fs"], "bgct");
        assert_eq!(fields["t"], "100");
        assert_eq!(fields["u"], "1463993859134");
        assert_eq!(fields["sv"], "2401090219");
        assert_eq!(fields["ratio"], "500");
        assert!(!fields.contains_key("fm"));
    }
}
