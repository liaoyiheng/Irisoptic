use super::*;
use crate::MediaDetail;
use serde_json::{from_value, json};

#[test]
fn pan_aliases_and_source_ids() {
    use PanId::*;
    for (id, wire) in [
        (Quark, "quark"),
        (Uc, "uc"),
        (Baidu, "baidu"),
        (P123, "p123"),
        (P115, "p115"),
        (P139, "p139"),
        (P189, "p189"),
        (Guangya, "guangya"),
        (Xunlei, "thunder"),
        (Aliyun, "aliyun"),
    ] {
        assert_eq!(id.source_pan_id(), wire);
        for alias in [wire, id.as_str()] {
            assert_eq!(PanId::parse_alias(&alias.to_uppercase()), Some(id));
        }
        if id.as_str().parse::<u16>().is_ok() {
            assert_eq!(PanId::parse_alias(&format!("PaN{}", id.as_str())), Some(id));
        }
    }
    for raw in ["direct", "unknown", ""] {
        assert_eq!(PanId::parse_alias(raw), None);
    }
}

#[test]
fn site_and_detail_fields() {
    let mut site = json!({"key":"s","name":"Site"});
    assert_eq!(from_value::<SourceSite>(site.clone()).unwrap().tier, None);
    site["tier"] = json!(2);
    assert_eq!(from_value::<SourceSite>(site).unwrap().tier, Some(2));
    let mut detail = json!({"card":{"media_key":{"configId":"c","siteKey":"s","itemId":"i"},"title":"Film"},"lines":[]});
    let minimal: MediaDetail = from_value(detail.clone()).unwrap();
    assert!(minimal.pan.is_none() && minimal.card.vod_pic_hd.is_none());
    detail["card"]["vod_pic_landscape"] = json!("wide");
    detail["card"]["vodPicHd"] = json!("hd");
    detail["pan"] = json!("thunder");
    detail["truncated"] = json!(true);
    detail["notes"] = json!("partial");
    let item: MediaDetail = from_value(detail).unwrap();
    assert_eq!(item.card.vod_pic_landscape.as_deref(), Some("wide"));
    assert_eq!(item.card.vod_pic_hd.as_deref(), Some("hd"));
    assert_eq!(item.pan.as_deref(), Some("thunder"));
    assert_eq!(item.truncated, Some(true));
    assert_eq!(item.notes.as_deref(), Some("partial"));
}

#[test]
fn play_fields() {
    let minimal: SourcePlayResult = from_value(json!({"url":"url"})).unwrap();
    assert!(minimal.streams.is_empty() && !minimal.needs_proxy && minimal.format.is_none());
    assert_eq!(minimal.parse, 0);
    let play:SourcePlayResult=from_value(json!({"url":"url","parse":1,"format":"mp4","needsProxy":true,
        "streams":[{"quality":"hd","label":"HD","url":"track","format":"hls","needsHeader":true,"adaptive":true}]})).unwrap();
    assert_eq!(play.parse, 1);
    assert!(play.needs_proxy);
    assert_eq!(play.format.as_deref(), Some("mp4"));
    let stream = &play.streams[0];
    assert!(stream.needs_header && stream.adaptive);
    assert_eq!(stream.format.as_deref(), Some("hls"));
}
