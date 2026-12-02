use iris_model::{EpisodeItem, HeaderEntry, MediaKey, ResolveOutcome};

use super::*;

fn sample_key() -> MediaKey {
    MediaKey {
        config_id: "cfg-1".to_string(),
        site_key: "site-1".to_string(),
        item_id: "item-1".to_string(),
    }
}

fn sample_ep() -> EpisodeItem {
    EpisodeItem {
        key: "L1#1".to_string(),
        name: "第1集".to_string(),
        token: "ep-1".to_string(),
    }
}

#[test]
fn split_tvbox_inline_headers_handles_protocol_relative_and_case_insensitive_keys() {
    let raw = "//cdn.test.local/hls/master.m3u8@referer=https://ref.test.local/@USER-AGENT=DemoUA/1.0@Cookie=sid=1; mail=a@b.com@origin=https://orig.test.local@Authorization=Bearer tok=123==";
    let (clean, headers) = split_tvbox_inline_headers(raw);

    assert_eq!(clean, "https://cdn.test.local/hls/master.m3u8");
    assert_eq!(
        headers,
        vec![
            HeaderEntry {
                name: "Referer".to_string(),
                value: "https://ref.test.local/".to_string(),
            },
            HeaderEntry {
                name: "User-Agent".to_string(),
                value: "DemoUA/1.0".to_string(),
            },
            HeaderEntry {
                name: "Cookie".to_string(),
                value: "sid=1; mail=a@b.com".to_string(),
            },
            HeaderEntry {
                name: "Origin".to_string(),
                value: "https://orig.test.local".to_string(),
            },
            HeaderEntry {
                name: "Authorization".to_string(),
                value: "Bearer tok=123==".to_string(),
            },
        ]
    );
}

#[test]
fn split_tvbox_inline_headers_preserves_plain_and_userinfo_urls() {
    let raw = "https://user:pass@cdn.test.local/video.mp4?a=1";
    let (clean, headers) = split_tvbox_inline_headers(raw);
    assert_eq!(clean, raw);
    assert!(headers.is_empty());
}

#[test]
fn merge_headers_deduplicates_case_insensitively_preserving_existing() {
    let mut base = vec![HeaderEntry {
        name: "Referer".to_string(),
        value: "https://explicit.test/".to_string(),
    }];
    merge_headers(
        &mut base,
        vec![
            HeaderEntry {
                name: "referer".to_string(),
                value: "https://inline.test/".to_string(),
            },
            HeaderEntry {
                name: "User-Agent".to_string(),
                value: "UA/1.0".to_string(),
            },
            HeaderEntry {
                name: "user-agent".to_string(),
                value: "UA/2.0".to_string(),
            },
        ],
    );

    assert_eq!(base.len(), 2);
    assert_eq!(base[0].name, "Referer");
    assert_eq!(base[0].value, "https://explicit.test/");
    assert_eq!(base[1].name, "User-Agent");
    assert_eq!(base[1].value, "UA/1.0");
}

#[test]
fn parse_tvbox_player_content_merges_inline_headers_and_supports_fongmi_array() {
    let raw = r#"{
        "parse": 0,
        "url": ["4K", "//cdn.test.local/4k.m3u8@Referer=https://inline.test/@User-Agent=InlineUA"],
        "headers": {"Referer": "https://explicit.test/", "Cookie": "k=v"},
        "subs": [{"url": "https://cdn.test.local/zh.vtt", "title": "中文", "language": "zh"}]
    }"#;

    let outcome =
        parse_tvbox_player_content(raw, "test", sample_key(), "L1", &sample_ep(), 5).expect("ok");
    match outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test.local/4k.m3u8");
            assert_eq!(req.format_hint.as_deref(), Some("hls"));
            assert_eq!(req.headers.len(), 3);
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "Referer" && h.value == "https://explicit.test/")
            );
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "User-Agent" && h.value == "InlineUA")
            );
            assert_eq!(req.subtitles.len(), 1);
            assert_eq!(req.subtitles[0].title.as_deref(), Some("中文"));
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}

#[test]
fn parse_tvbox_player_content_handles_play_url_and_jx_flag() {
    // 1. playUrl ending with '=' encodes target url and routes non-direct URL to NeedsParser
    let raw_encoded = r#"{
        "parse": 0,
        "playUrl": "https://jx.test.local/parse?url=",
        "url": "https://v.qq.com/x/cover/abc.html?a=1&b=2"
    }"#;
    let outcome = parse_tvbox_player_content(
        raw_encoded,
        "test",
        sample_key(),
        "L1",
        &sample_ep(),
        1,
    )
    .expect("ok");
    match outcome {
        ResolveOutcome::NeedsParser { raw_url, .. } => {
            assert_eq!(
                raw_url,
                "https://jx.test.local/parse?url=https%3A%2F%2Fv.qq.com%2Fx%2Fcover%2Fabc.html%3Fa%3D1%26b%3D2"
            );
        }
        other => panic!("expected NeedsParser, got {other:?}"),
    }

    // 2. playUrl direct prefix forming a direct media URL remains Direct
    let raw_direct_prefix = r#"{
        "parse": 0,
        "play_url": "https://cdn.test.local/hls/",
        "url": "ep1.m3u8"
    }"#;
    let outcome = parse_tvbox_player_content(
        raw_direct_prefix,
        "test",
        sample_key(),
        "L1",
        &sample_ep(),
        2,
    )
    .expect("ok");
    match outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test.local/hls/ep1.m3u8");
        }
        other => panic!("expected Direct, got {other:?}"),
    }

    // 3. jx == 1 forces NeedsParser even when parse == 0
    let raw_jx = r#"{
        "parse": 0,
        "jx": 1,
        "url": "https://v.youku.com/v_show/id_123.html"
    }"#;
    let outcome =
        parse_tvbox_player_content(raw_jx, "test", sample_key(), "L1", &sample_ep(), 3)
            .expect("ok");
    assert!(matches!(
        outcome,
        ResolveOutcome::NeedsParser { ref raw_url, .. }
            if raw_url == "https://v.youku.com/v_show/id_123.html"
    ));
}

#[test]
fn parse_tvbox_player_content_normalizes_danmaku_format_video_and_proxy_prefixes() {
    // 1. danmaku / danmuku + format override when URL extension is unknown
    let raw_meta = r#"{
        "parse": 0,
        "url": "https://cdn.test.local/play?id=42",
        "danmuku": "https://dm.test.local/42.xml",
        "format": "application/x-mpegURL"
    }"#;
    match parse_tvbox_player_content(raw_meta, "test", sample_key(), "L1", &sample_ep(), 7)
        .expect("ok")
    {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.format_hint, None);
            assert_eq!(
                req.format_hint_override.as_deref(),
                Some("application/x-mpegURL")
            );
            assert_eq!(
                req.danmaku_url.as_deref(),
                Some("https://dm.test.local/42.xml")
            );
        }
        other => panic!("expected Direct, got {other:?}"),
    }

    // 2. video:// prefix strips prefix and forces NeedsParser even when parse == 0
    let raw_video = r#"{
        "parse": 0,
        "url": "video://https://v.qq.com/x/page/abc.html"
    }"#;
    match parse_tvbox_player_content(raw_video, "test", sample_key(), "L1", &sample_ep(), 8)
        .expect("ok")
    {
        ResolveOutcome::NeedsParser { raw_url, .. } => {
            assert_eq!(raw_url, "https://v.qq.com/x/page/abc.html");
        }
        other => panic!("expected NeedsParser, got {other:?}"),
    }

    // 3. proxy:// prefix preserves URL and forces Direct even when parse == 1
    let raw_proxy = r#"{
        "parse": 1,
        "url": "proxy://do=ali&type=m3u8",
        "danmaku": "https://dm.test.local/proxy.json"
    }"#;
    match parse_tvbox_player_content(raw_proxy, "test", sample_key(), "L1", &sample_ep(), 9)
        .expect("ok")
    {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "proxy://do=ali&type=m3u8");
            assert_eq!(
                req.danmaku_url.as_deref(),
                Some("https://dm.test.local/proxy.json")
            );
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}
