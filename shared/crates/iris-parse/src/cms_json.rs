use std::collections::BTreeMap;

use iris_model::{
    CategoryItem, FilterGroup, FilterOption, IrisError, MediaCard, MediaDetail, MediaKey,
    MediaPage, SiteHomeData,
};
use serde_json::{Map, Value};

use crate::play_lines::parse_play_lines;

/// Parses a CMS JSON or Type 4 HTTP home payload into categories, filters, and recommendations.
/// Missing optional fields (class, filters, list, poster, remarks, year) default to empty/None.
pub fn parse_cms_json_home(
    config_id: &str,
    site_key: &str,
    raw: &str,
) -> Result<SiteHomeData, IrisError> {
    let root = parse_json_object(raw)?;
    let categories = parse_categories(&root);
    let filters = parse_filters(&root);
    let recommendations = parse_media_cards(config_id, site_key, &root);

    Ok(SiteHomeData {
        categories,
        filters,
        recommendations,
    })
}

/// Parses a CMS JSON or Type 4 HTTP category/search list payload into a `MediaPage`.
pub fn parse_cms_json_list(
    config_id: &str,
    site_key: &str,
    raw: &str,
    fallback_page: u32,
) -> Result<MediaPage, IrisError> {
    let root = parse_json_object(raw)?;
    let page = get_u32(&root, "page").unwrap_or(fallback_page);
    let page_count = get_u32(&root, "pagecount");
    let items = parse_media_cards(config_id, site_key, &root);

    Ok(MediaPage {
        page,
        page_count,
        items,
    })
}

/// Parses a CMS JSON or Type 4 HTTP detail payload (`list[0]`) into a `MediaDetail`.
pub fn parse_cms_json_detail(
    config_id: &str,
    site_key: &str,
    raw: &str,
) -> Result<MediaDetail, IrisError> {
    let root = parse_json_object(raw)?;
    let item = root
        .get("list")
        .and_then(Value::as_array)
        .and_then(|arr| arr.first())
        .and_then(Value::as_object)
        .ok_or_else(|| IrisError::Parse("CMS JSON detail response has no list[0]".to_string()))?;

    let item_id = get_id_string(item, "vod_id").unwrap_or_default();
    let title = get_opt_string(item, "vod_name").unwrap_or_default();
    let play_from = get_opt_string(item, "vod_play_from").unwrap_or_default();
    let play_url = get_opt_string(item, "vod_play_url").unwrap_or_default();
    let lines = parse_play_lines(&play_from, &play_url);

    Ok(MediaDetail {
        media_key: MediaKey {
            config_id: config_id.to_string(),
            site_key: site_key.to_string(),
            item_id,
        },
        title,
        poster_url: get_opt_string(item, "vod_pic_hd").or_else(|| get_opt_string(item, "vod_pic")),
        remarks: get_opt_string(item, "vod_remarks"),
        year: get_opt_string(item, "vod_year"),
        area: get_opt_string(item, "vod_area"),
        actors: get_opt_string(item, "vod_actor"),
        director: get_opt_string(item, "vod_director"),
        description: get_opt_string(item, "vod_content"),
        lines,
        backdrop_url: get_opt_string(item, "vod_pic_landscape"),
    })
}

fn parse_json_object(raw: &str) -> Result<Map<String, Value>, IrisError> {
    let cleaned = raw.trim_start_matches('\u{feff}').trim();
    let value: Value = serde_json::from_str(cleaned)
        .map_err(|e| IrisError::Parse(format!("invalid CMS JSON: {e}")))?;
    value
        .as_object()
        .cloned()
        .ok_or_else(|| IrisError::Parse("CMS JSON root must be an object".to_string()))
}

fn parse_categories(root: &Map<String, Value>) -> Vec<CategoryItem> {
    let Some(classes) = root.get("class").and_then(Value::as_array) else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(classes.len());
    for entry in classes {
        let Some(obj) = entry.as_object() else {
            continue;
        };
        let Some(id) = get_id_string(obj, "type_id") else {
            continue;
        };
        let name = get_opt_string(obj, "type_name").unwrap_or_else(|| id.clone());
        out.push(CategoryItem { id, name });
    }
    out
}

fn parse_filters(root: &Map<String, Value>) -> BTreeMap<String, Vec<FilterGroup>> {
    let Some(filter_map) = root.get("filters").and_then(Value::as_object) else {
        return BTreeMap::new();
    };
    let mut out = BTreeMap::new();
    for (cat_id, groups_val) in filter_map {
        let Some(groups_arr) = groups_val.as_array() else {
            continue;
        };
        let mut groups = Vec::new();
        for group_val in groups_arr {
            let Some(g_obj) = group_val.as_object() else {
                continue;
            };
            let Some(key) = get_opt_string(g_obj, "key") else {
                continue;
            };
            let name = get_opt_string(g_obj, "name").unwrap_or_else(|| key.clone());
            let mut options = Vec::new();
            if let Some(vals) = g_obj.get("value").and_then(Value::as_array) {
                for opt_val in vals {
                    let Some(opt_obj) = opt_val.as_object() else {
                        continue;
                    };
                    let label = get_opt_string(opt_obj, "n")
                        .or_else(|| get_opt_string(opt_obj, "name"))
                        .unwrap_or_default();
                    let value = get_string_allow_empty(opt_obj, "v")
                        .or_else(|| get_string_allow_empty(opt_obj, "value"))
                        .unwrap_or_default();
                    if !label.is_empty() || !value.is_empty() {
                        options.push(FilterOption { label, value });
                    }
                }
            }
            groups.push(FilterGroup { key, name, options });
        }
        if !groups.is_empty() {
            out.insert(cat_id.clone(), groups);
        }
    }
    out
}

fn parse_media_cards(config_id: &str, site_key: &str, root: &Map<String, Value>) -> Vec<MediaCard> {
    let Some(list) = root.get("list").and_then(Value::as_array) else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(list.len());
    for entry in list {
        let Some(obj) = entry.as_object() else {
            continue;
        };
        let Some(item_id) = get_id_string(obj, "vod_id") else {
            continue;
        };
        let title = get_opt_string(obj, "vod_name").unwrap_or_default();
        let is_folder = get_opt_string(obj, "vod_tag")
            .is_some_and(|tag| tag.eq_ignore_ascii_case("folder"));

        out.push(MediaCard {
            media_key: MediaKey {
                config_id: config_id.to_string(),
                site_key: site_key.to_string(),
                item_id,
            },
            title,
            poster_url: get_opt_string(obj, "vod_pic_hd").or_else(|| get_opt_string(obj, "vod_pic")),
            remarks: get_opt_string(obj, "vod_remarks"),
            year: get_opt_string(obj, "vod_year"),
            is_folder,
            backdrop_url: get_opt_string(obj, "vod_pic_landscape"),
            synopsis: None,
        });
    }
    out
}

fn get_id_string(obj: &Map<String, Value>, key: &str) -> Option<String> {
    let val = obj.get(key)?;
    match val {
        Value::String(s) => {
            let t = s.trim();
            if t.is_empty() {
                None
            } else {
                Some(t.to_string())
            }
        }
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    }
}

fn get_opt_string(obj: &Map<String, Value>, key: &str) -> Option<String> {
    let val = obj.get(key)?;
    match val {
        Value::String(s) => {
            let t = s.trim();
            if t.is_empty() {
                None
            } else {
                Some(t.to_string())
            }
        }
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    }
}

fn get_string_allow_empty(obj: &Map<String, Value>, key: &str) -> Option<String> {
    let val = obj.get(key)?;
    match val {
        Value::String(s) => Some(s.trim().to_string()),
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    }
}

fn get_u32(obj: &Map<String, Value>, key: &str) -> Option<u32> {
    let val = obj.get(key)?;
    if let Some(n) = val.as_u64() {
        return u32::try_from(n).ok();
    }
    val.as_str().and_then(|s| s.trim().parse::<u32>().ok())
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_JSON: &str = include_str!("../../../fixtures/sample_cms_json.json");

    #[test]
    fn parses_home_list_and_detail_from_sample_fixture() {
        let home = parse_cms_json_home("cfg1", "demo_json", SAMPLE_JSON).expect("parse home");
        assert_eq!(home.categories.len(), 2);
        assert_eq!(home.categories[0].id, "11");
        assert_eq!(home.categories[0].name, "电影");
        assert_eq!(home.filters.get("11").map(|g| g.len()), Some(1));
        assert_eq!(home.recommendations.len(), 2);
        assert_eq!(home.recommendations[1].poster_url, None);
        assert_eq!(home.recommendations[1].remarks, None);
        assert_eq!(home.recommendations[1].year, None);

        let page = parse_cms_json_list("cfg1", "demo_json", SAMPLE_JSON, 1).expect("parse list");
        assert_eq!(page.page, 1);
        assert_eq!(page.page_count, Some(5));
        assert_eq!(page.items.len(), 2);
        assert_eq!(page.items[1].media_key.item_id, "102");

        let detail = parse_cms_json_detail("cfg1", "demo_json", SAMPLE_JSON).expect("parse detail");
        assert_eq!(detail.media_key.item_id, "v101");
        assert_eq!(detail.title, "星海漫游");
        assert_eq!(detail.lines.len(), 2);
        assert_eq!(detail.lines[0].key, "A");
        assert_eq!(detail.lines[1].episodes[0].token, "b02");
    }

    #[test]
    fn tolerates_minimal_empty_json_object() {
        let home = parse_cms_json_home("cfg1", "demo_json", "{}").expect("parse empty home");
        assert!(home.categories.is_empty());
        assert!(home.filters.is_empty());
        assert!(home.recommendations.is_empty());

        let page = parse_cms_json_list("cfg1", "demo_json", "{}", 2).expect("parse empty list");
        assert_eq!(page.page, 2);
        assert_eq!(page.page_count, None);
        assert!(page.items.is_empty());
    }

    #[test]
    fn prefers_vod_pic_hd_and_maps_vod_pic_landscape_for_cards_and_detail() {
        let raw = r#"{
            "page": 1,
            "pagecount": 1,
            "list": [
                {
                    "vod_id": "1",
                    "vod_name": "HD Cover",
                    "vod_pic": "https://img.example/sd.jpg",
                    "vod_pic_hd": "https://img.example/hd.jpg",
                    "vod_pic_landscape": "https://img.example/land.jpg"
                },
                {
                    "vod_id": "2",
                    "vod_name": "Empty HD Fallback",
                    "vod_pic": "https://img.example/sd2.jpg",
                    "vod_pic_hd": "   ",
                    "vod_pic_landscape": ""
                }
            ]
        }"#;

        let page = parse_cms_json_list("cfg1", "demo_json", raw, 1).expect("parse list");
        assert_eq!(page.items.len(), 2);
        assert_eq!(page.items[0].poster_url.as_deref(), Some("https://img.example/hd.jpg"));
        assert_eq!(page.items[0].backdrop_url.as_deref(), Some("https://img.example/land.jpg"));
        assert_eq!(page.items[1].poster_url.as_deref(), Some("https://img.example/sd2.jpg"));
        assert_eq!(page.items[1].backdrop_url, None);

        let detail = parse_cms_json_detail("cfg1", "demo_json", raw).expect("parse detail");
        assert_eq!(detail.poster_url.as_deref(), Some("https://img.example/hd.jpg"));
        assert_eq!(detail.backdrop_url.as_deref(), Some("https://img.example/land.jpg"));

        let fallback_detail_raw = r#"{
            "list": [
                {
                    "vod_id": "2",
                    "vod_name": "Fallback Detail",
                    "vod_pic": "https://img.example/sd2.jpg",
                    "vod_pic_hd": "",
                    "vod_pic_landscape": "https://img.example/land2.jpg"
                }
            ]
        }"#;
        let fallback_detail =
            parse_cms_json_detail("cfg1", "demo_json", fallback_detail_raw).expect("parse fallback detail");
        assert_eq!(fallback_detail.poster_url.as_deref(), Some("https://img.example/sd2.jpg"));
        assert_eq!(fallback_detail.backdrop_url.as_deref(), Some("https://img.example/land2.jpg"));
    }
}
