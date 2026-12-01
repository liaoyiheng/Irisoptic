use iris_model::{
    ConfigCandidate, ConfigDocumentKind, IrisError, LiveListEntry, ParseEntry, RepoEntry,
    SiteDescriptor, SourceProtocol,
};
use serde_json::{Map, Value};

use crate::config_helpers::{
    get_bool, get_i32, get_non_empty_str, has_extension, parse_ext_field, resolve_if_path_like,
    resolve_relative_url, resolve_spider_url, strip_json_comments,
};
use crate::live::{is_hls_media_playlist, is_iptv_m3u, is_tvbox_txt};

/// Classifies an upstream site's `(raw_type, api)` pair into a normalized protocol and optional
/// unsupported reason. Never executes any remote or local Spider.
pub fn classify_source_protocol(raw_type: i32, api: &str) -> (SourceProtocol, Option<String>) {
    let api_trimmed = api.trim();
    let api_lower = api_trimmed.to_ascii_lowercase();

    match raw_type {
        0 => (SourceProtocol::CmsXml, None),
        1 => (SourceProtocol::CmsJson, None),
        3 => {
            if has_extension(&api_lower, ".js") || api_lower.contains("drpy") {
                (
                    SourceProtocol::SpiderJs,
                    Some("JavaScript Spider runtime is not enabled yet".to_string()),
                )
            } else if has_extension(&api_lower, ".py") {
                (
                    SourceProtocol::SpiderPython,
                    Some("Python Spider runtime is not enabled yet".to_string()),
                )
            } else if api_lower.starts_with("csp_") || has_extension(&api_lower, ".jar") {
                (
                    SourceProtocol::SpiderJar,
                    Some("Android JAR/DEX Spider is not supported on this platform".to_string()),
                )
            } else {
                (
                    SourceProtocol::Unsupported,
                    Some(format!("unrecognized type 3 spider api: {api_trimmed}")),
                )
            }
        }
        4 => {
            if api_lower.starts_with("http://") || api_lower.starts_with("https://") {
                (SourceProtocol::Type4Http, None)
            } else {
                (
                    SourceProtocol::Unsupported,
                    Some(format!("type 4 site requires http(s) api: {api_trimmed}")),
                )
            }
        }
        _ => (
            SourceProtocol::Unsupported,
            Some(format!("unsupported site type: {raw_type}")),
        ),
    }
}

/// Parses a raw configuration document into a `ConfigCandidate` without network or file IO.
///
/// Detection order:
/// 1. JSON object with `urls[]` -> `SubscriptionIndex`
/// 2. JSON object with `sites[]` or `lives[]` -> `TvboxConfig`
/// 3. Text starting with `#EXTM3U` and containing `#EXTINF` (excluding HLS media/master playlists) -> `IptvM3u`
/// 4. Text containing `,#genre#` -> `TvboxTxt`
/// 5. Everything else -> `Unsupported`
pub fn parse_config_document(
    source_url: &str,
    raw_text: &str,
) -> Result<ConfigCandidate, IrisError> {
    let cleaned = raw_text.trim_start_matches('\u{feff}').trim();
    let mut candidate = ConfigCandidate {
        source_url: source_url.to_string(),
        kind: ConfigDocumentKind::Unsupported,
        repos: Vec::new(),
        sites: Vec::new(),
        parses: Vec::new(),
        lives: Vec::new(),
        spider: None,
        wallpaper: None,
        warnings: Vec::new(),
    };

    if cleaned.is_empty() {
        candidate.warnings.push("configuration document is empty".to_string());
        return Ok(candidate);
    }

    let stripped_json = strip_json_comments(cleaned);
    let json_trimmed = stripped_json.trim();
    if json_trimmed.starts_with('{') {
        match serde_json::from_str::<Value>(json_trimmed) {
            Ok(Value::Object(obj)) => {
                if let Some(urls) = obj.get("urls").and_then(Value::as_array) {
                    candidate.kind = ConfigDocumentKind::SubscriptionIndex;
                    parse_repos(source_url, urls, &mut candidate);
                    return Ok(candidate);
                }
                if obj.get("sites").and_then(Value::as_array).is_some()
                    || obj.get("lives").and_then(Value::as_array).is_some()
                {
                    candidate.kind = ConfigDocumentKind::TvboxConfig;
                    parse_tvbox_object(source_url, &obj, &mut candidate);
                    return Ok(candidate);
                }
                candidate
                    .warnings
                    .push("JSON object does not contain urls[], sites[], or lives[]".to_string());
                return Ok(candidate);
            }
            Ok(_) => {
                candidate
                    .warnings
                    .push("JSON root must be an object".to_string());
                return Ok(candidate);
            }
            Err(err) => {
                return Err(IrisError::Parse(format!(
                    "failed to parse JSON configuration: {err}"
                )));
            }
        }
    }

    if is_iptv_m3u(cleaned) {
        candidate.kind = ConfigDocumentKind::IptvM3u;
        return Ok(candidate);
    }

    if is_hls_media_playlist(cleaned) {
        candidate.warnings.push(
            "single-stream HLS playlist is not an IPTV channel list".to_string(),
        );
        return Ok(candidate);
    }

    if is_tvbox_txt(cleaned) {
        candidate.kind = ConfigDocumentKind::TvboxTxt;
        return Ok(candidate);
    }

    candidate
        .warnings
        .push("unrecognized configuration format".to_string());
    Ok(candidate)
}

fn parse_repos(source_url: &str, urls: &[Value], candidate: &mut ConfigCandidate) {
    for (idx, item) in urls.iter().enumerate() {
        let Some(obj) = item.as_object() else {
            candidate
                .warnings
                .push(format!("urls[{idx}] is not an object"));
            continue;
        };
        let Some(raw_url) = get_non_empty_str(obj, "url") else {
            candidate
                .warnings
                .push(format!("urls[{idx}] missing url"));
            continue;
        };
        let resolved = resolve_relative_url(source_url, &raw_url);
        let name = get_non_empty_str(obj, "name").unwrap_or_else(|| resolved.clone());
        candidate.repos.push(RepoEntry {
            name,
            url: resolved,
        });
    }
}

fn parse_tvbox_object(
    source_url: &str,
    obj: &Map<String, Value>,
    candidate: &mut ConfigCandidate,
) {
    candidate.spider =
        get_non_empty_str(obj, "spider").map(|s| resolve_spider_url(source_url, &s));
    candidate.wallpaper =
        get_non_empty_str(obj, "wallpaper").map(|s| resolve_relative_url(source_url, &s));

    if let Some(sites) = obj.get("sites").and_then(Value::as_array) {
        for (idx, item) in sites.iter().enumerate() {
            let Some(site_obj) = item.as_object() else {
                candidate
                    .warnings
                    .push(format!("sites[{idx}] is not an object"));
                continue;
            };
            let Some(key) = get_non_empty_str(site_obj, "key") else {
                candidate
                    .warnings
                    .push(format!("sites[{idx}] missing key"));
                continue;
            };
            let name = get_non_empty_str(site_obj, "name").unwrap_or_else(|| key.clone());
            let raw_type = get_i32(site_obj, "type").unwrap_or(-1);
            let raw_api = get_non_empty_str(site_obj, "api").unwrap_or_default();
            let api = resolve_if_path_like(source_url, &raw_api);
            let (protocol, support_reason) = classify_source_protocol(raw_type, &api);
            let play_url = get_non_empty_str(site_obj, "playUrl")
                .map(|p| resolve_if_path_like(source_url, &p));
            let ext = parse_ext_field(source_url, site_obj.get("ext"));

            candidate.sites.push(SiteDescriptor {
                key,
                name,
                raw_type,
                protocol,
                api,
                play_url,
                ext,
                searchable: get_bool(site_obj, "searchable", true),
                quick_search: get_bool(site_obj, "quickSearch", false),
                filterable: get_bool(site_obj, "filterable", true),
                changeable: get_bool(site_obj, "changeable", true),
                enabled: true,
                support_reason,
            });
        }
    }

    if let Some(parses) = obj.get("parses").and_then(Value::as_array) {
        for (idx, item) in parses.iter().enumerate() {
            let Some(p_obj) = item.as_object() else {
                candidate
                    .warnings
                    .push(format!("parses[{idx}] is not an object"));
                continue;
            };
            let Some(raw_url) = get_non_empty_str(p_obj, "url") else {
                continue;
            };
            let url = resolve_relative_url(source_url, &raw_url);
            let name = get_non_empty_str(p_obj, "name").unwrap_or_else(|| url.clone());
            let raw_type = get_i32(p_obj, "type").unwrap_or(0);
            candidate.parses.push(ParseEntry {
                name,
                raw_type,
                url,
            });
        }
    }

    if let Some(lives) = obj.get("lives").and_then(Value::as_array) {
        parse_lives_array(source_url, lives, candidate);
    }
}

fn parse_lives_array(source_url: &str, lives: &[Value], candidate: &mut ConfigCandidate) {
    for (idx, item) in lives.iter().enumerate() {
        let Some(live_obj) = item.as_object() else {
            candidate
                .warnings
                .push(format!("lives[{idx}] is not an object"));
            continue;
        };

        if let Some(raw_url) = get_non_empty_str(live_obj, "url") {
            let url = resolve_relative_url(source_url, &raw_url);
            let name = get_non_empty_str(live_obj, "name").unwrap_or_else(|| url.clone());
            let epg = get_non_empty_str(live_obj, "epg")
                .map(|e| resolve_relative_url(source_url, &e));
            candidate.lives.push(LiveListEntry { name, url, epg });
            continue;
        }

        if let Some(channels) = live_obj.get("channels").and_then(Value::as_array) {
            for ch in channels {
                let Some(ch_obj) = ch.as_object() else {
                    continue;
                };
                let ch_name = get_non_empty_str(ch_obj, "name")
                    .unwrap_or_else(|| format!("live-{}", idx + 1));
                if let Some(urls) = ch_obj.get("urls").and_then(Value::as_array) {
                    for u in urls {
                        if let Some(raw_u) = u.as_str().map(str::trim).filter(|s| !s.is_empty()) {
                            let url = resolve_relative_url(source_url, raw_u);
                            candidate.lives.push(LiveListEntry {
                                name: ch_name.clone(),
                                url,
                                epg: None,
                            });
                        }
                    }
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_TVBOX: &str = include_str!("../../../fixtures/sample_tvbox_config.json");
    const SAMPLE_REPO_INDEX: &str = include_str!("../../../fixtures/sample_repo_index.json");
    const SAMPLE_M3U: &str = include_str!("../../../fixtures/sample_iptv.m3u");
    const SAMPLE_TXT: &str = include_str!("../../../fixtures/sample_tvbox_lives.txt");

    #[test]
    fn parses_subscription_index_with_relative_url_resolution() {
        let candidate = parse_config_document(
            "https://repo.example.invalid/root/index.json",
            SAMPLE_REPO_INDEX,
        )
        .expect("parse repo index");

        assert_eq!(candidate.kind, ConfigDocumentKind::SubscriptionIndex);
        assert_eq!(candidate.repos.len(), 2);
        assert_eq!(
            candidate.repos[0].url,
            "https://cdn.example.invalid/configs/main.json"
        );
        assert_eq!(
            candidate.repos[1].url,
            "https://repo.example.invalid/root/backup/tvbox.json"
        );
    }

    #[test]
    fn parses_tvbox_config_and_classifies_all_site_protocols() {
        let candidate = parse_config_document(
            "https://cfg.example.invalid/base/config.json",
            SAMPLE_TVBOX,
        )
        .expect("parse tvbox config");

        assert_eq!(candidate.kind, ConfigDocumentKind::TvboxConfig);
        assert_eq!(candidate.sites.len(), 6);
        assert_eq!(candidate.lives.len(), 1);
        assert_eq!(candidate.sites[0].protocol, SourceProtocol::CmsXml);
        assert_eq!(candidate.sites[0].support_reason, None);
        assert_eq!(candidate.sites[1].protocol, SourceProtocol::CmsJson);
        assert_eq!(candidate.sites[2].protocol, SourceProtocol::SpiderJar);
        assert!(candidate.sites[2].support_reason.is_some());
        assert_eq!(candidate.sites[3].protocol, SourceProtocol::SpiderJs);
        assert!(candidate.sites[3].support_reason.is_some());
        assert_eq!(candidate.sites[4].protocol, SourceProtocol::SpiderPython);
        assert!(candidate.sites[4].support_reason.is_some());
        assert_eq!(candidate.sites[5].protocol, SourceProtocol::Type4Http);
        assert_eq!(candidate.sites[5].support_reason, None);
    }

    #[test]
    fn strips_line_and_block_comments_without_corrupting_urls() {
        let raw = r#"
        // leading comment
        {
          /* block comment with https://ignored.invalid */
          "spider": "./spiders/demo.jar;md5;deadbeef", // inline comment
          "sites": [
            {
              "key": "s1",
              "name": "Commented JSON",
              "type": 1,
              "api": "./api/vod.json"
            }
          ]
        }
        "#;

        let candidate =
            parse_config_document("https://cfg.example.invalid/dir/tv.json", raw)
                .expect("parse commented json");

        assert_eq!(candidate.kind, ConfigDocumentKind::TvboxConfig);
        assert_eq!(
            candidate.spider.as_deref(),
            Some("https://cfg.example.invalid/dir/spiders/demo.jar;md5;deadbeef")
        );
        assert_eq!(
            candidate.sites[0].api,
            "https://cfg.example.invalid/dir/api/vod.json"
        );
    }

    #[test]
    fn recognizes_iptv_m3u_and_rejects_single_stream_hls() {
        let m3u = parse_config_document("https://live.example.invalid/list.m3u", SAMPLE_M3U)
            .expect("parse m3u");
        assert_eq!(m3u.kind, ConfigDocumentKind::IptvM3u);

        let hls_media = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg0.ts\n";
        let media_res =
            parse_config_document("https://cdn.example.invalid/index.m3u8", hls_media)
                .expect("parse hls media");
        assert_eq!(media_res.kind, ConfigDocumentKind::Unsupported);

        let hls_master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1280000\n720p.m3u8\n";
        let master_res =
            parse_config_document("https://cdn.example.invalid/master.m3u8", hls_master)
                .expect("parse hls master");
        assert_eq!(master_res.kind, ConfigDocumentKind::Unsupported);
    }

    #[test]
    fn recognizes_tvbox_txt_and_unsupported_plain_text() {
        let txt = parse_config_document("https://live.example.invalid/lives.txt", SAMPLE_TXT)
            .expect("parse txt");
        assert_eq!(txt.kind, ConfigDocumentKind::TvboxTxt);

        let other = parse_config_document("https://example.invalid/readme.txt", "hello world")
            .expect("parse unsupported");
        assert_eq!(other.kind, ConfigDocumentKind::Unsupported);
    }
}
