use std::collections::BTreeMap;

use iris_model::{
    CategoryItem, IrisError, MediaCard, MediaDetail, MediaKey, MediaPage, SiteHomeData,
};
use quick_xml::Reader;
use quick_xml::events::{BytesStart, Event};

use crate::play_lines::parse_play_lines;

#[derive(Default)]
struct XmlVideo {
    id: String,
    name: String,
    pic: Option<String>,
    note: Option<String>,
    year: Option<String>,
    area: Option<String>,
    actor: Option<String>,
    director: Option<String>,
    des: Option<String>,
    dd_entries: Vec<(String, String)>,
}

#[derive(Default)]
struct ParsedCmsXml {
    categories: Vec<CategoryItem>,
    page: Option<u32>,
    page_count: Option<u32>,
    videos: Vec<XmlVideo>,
}

/// Parses a MacCMS XML home payload into categories and optional recommendations.
pub fn parse_cms_xml_home(
    config_id: &str,
    site_key: &str,
    raw: &str,
) -> Result<SiteHomeData, IrisError> {
    let parsed = parse_xml_document(raw)?;
    let recommendations = parsed
        .videos
        .into_iter()
        .filter(|v| !v.id.is_empty())
        .map(|v| video_to_card(config_id, site_key, v))
        .collect();

    Ok(SiteHomeData {
        categories: parsed.categories,
        filters: BTreeMap::new(),
        recommendations,
    })
}

/// Parses a MacCMS XML list/search payload into a `MediaPage`.
pub fn parse_cms_xml_list(
    config_id: &str,
    site_key: &str,
    raw: &str,
    fallback_page: u32,
) -> Result<MediaPage, IrisError> {
    let parsed = parse_xml_document(raw)?;
    let items = parsed
        .videos
        .into_iter()
        .filter(|v| !v.id.is_empty())
        .map(|v| video_to_card(config_id, site_key, v))
        .collect();

    Ok(MediaPage {
        page: parsed.page.unwrap_or(fallback_page),
        page_count: parsed.page_count,
        items,
    })
}

/// Parses a MacCMS XML detail payload into a `MediaDetail`.
pub fn parse_cms_xml_detail(
    config_id: &str,
    site_key: &str,
    raw: &str,
) -> Result<MediaDetail, IrisError> {
    let parsed = parse_xml_document(raw)?;
    let video = parsed
        .videos
        .into_iter()
        .find(|v| !v.id.is_empty())
        .ok_or_else(|| IrisError::Parse("CMS XML detail response has no <video>".to_string()))?;

    let play_from = video
        .dd_entries
        .iter()
        .map(|(flag, _)| flag.as_str())
        .collect::<Vec<_>>()
        .join("$$$");
    let play_url = video
        .dd_entries
        .iter()
        .map(|(_, urls)| urls.as_str())
        .collect::<Vec<_>>()
        .join("$$$");
    let lines = parse_play_lines(&play_from, &play_url);

    Ok(MediaDetail {
        media_key: MediaKey {
            config_id: config_id.to_string(),
            site_key: site_key.to_string(),
            item_id: video.id,
        },
        title: video.name,
        poster_url: video.pic,
        remarks: video.note,
        year: video.year,
        area: video.area,
        actors: video.actor,
        director: video.director,
        description: video.des,
        lines,
        backdrop_url: None,
    })
}

fn video_to_card(config_id: &str, site_key: &str, v: XmlVideo) -> MediaCard {
    MediaCard {
        media_key: MediaKey {
            config_id: config_id.to_string(),
            site_key: site_key.to_string(),
            item_id: v.id,
        },
        title: v.name,
        poster_url: v.pic,
        remarks: v.note,
        year: v.year,
        is_folder: false,
        backdrop_url: None,
        synopsis: None,
    }
}

fn parse_xml_document(raw: &str) -> Result<ParsedCmsXml, IrisError> {
    let cleaned = raw.trim_start_matches('\u{feff}').trim();
    if cleaned.is_empty() {
        return Err(IrisError::Parse("empty CMS XML document".to_string()));
    }

    let mut reader = Reader::from_str(cleaned);
    let mut parsed = ParsedCmsXml::default();
    let mut current_video: Option<XmlVideo> = None;
    let mut current_tag: Option<String> = None;
    let mut current_ty_id: Option<String> = None;
    let mut current_dd_flag: Option<String> = None;
    let mut text_buf = String::new();

    loop {
        match reader.read_event() {
            Ok(Event::Start(e)) => {
                let tag = local_name_lower(&e);
                match tag.as_str() {
                    "list" => {
                        parsed.page = get_attr(&e, b"page").and_then(|s| s.parse::<u32>().ok());
                        parsed.page_count =
                            get_attr(&e, b"pagecount").and_then(|s| s.parse::<u32>().ok());
                    }
                    "ty" => {
                        current_ty_id = get_attr(&e, b"id");
                        current_tag = Some(tag);
                        text_buf.clear();
                    }
                    "video" => {
                        current_video = Some(XmlVideo::default());
                    }
                    "dd" if current_video.is_some() => {
                        current_dd_flag = get_attr(&e, b"flag");
                        current_tag = Some(tag);
                        text_buf.clear();
                    }
                    _ if current_video.is_some() => {
                        current_tag = Some(tag);
                        text_buf.clear();
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(e)) => {
                let tag = local_name_lower(&e);
                if tag == "list" {
                    parsed.page = get_attr(&e, b"page").and_then(|s| s.parse::<u32>().ok());
                    parsed.page_count =
                        get_attr(&e, b"pagecount").and_then(|s| s.parse::<u32>().ok());
                }
            }
            Ok(Event::Text(e)) => {
                if current_tag.is_some() {
                    let unescaped = e
                        .unescape()
                        .map_err(|err| IrisError::Parse(format!("XML unescape error: {err}")))?;
                    text_buf.push_str(&unescaped);
                }
            }
            Ok(Event::CData(e)) => {
                if current_tag.is_some() {
                    text_buf.push_str(&String::from_utf8_lossy(e.as_ref()));
                }
            }
            Ok(Event::End(e)) => {
                let tag = String::from_utf8_lossy(e.local_name().as_ref()).to_ascii_lowercase();
                if tag == "ty" {
                    if let Some(id) = current_ty_id.take() {
                        let name = text_buf.trim().to_string();
                        if !id.is_empty() {
                            parsed.categories.push(CategoryItem {
                                id: id.clone(),
                                name: if name.is_empty() { id } else { name },
                            });
                        }
                    }
                    current_tag = None;
                    text_buf.clear();
                } else if tag == "video" {
                    if let Some(video) = current_video.take() {
                        parsed.videos.push(video);
                    }
                    current_tag = None;
                    text_buf.clear();
                } else if let Some(video) = current_video.as_mut() {
                    if current_tag.as_deref() == Some(tag.as_str()) {
                        let val = text_buf.trim().to_string();
                        let opt = if val.is_empty() { None } else { Some(val.clone()) };
                        match tag.as_str() {
                            "id" => video.id = val,
                            "name" => video.name = val,
                            "pic" => video.pic = opt,
                            "note" => video.note = opt,
                            "year" => video.year = opt,
                            "area" => video.area = opt,
                            "actor" => video.actor = opt,
                            "director" => video.director = opt,
                            "des" => video.des = opt,
                            "dd" => {
                                let flag = current_dd_flag.take().unwrap_or_default();
                                if !val.is_empty() {
                                    video.dd_entries.push((flag, val));
                                }
                            }
                            _ => {}
                        }
                        current_tag = None;
                        text_buf.clear();
                    }
                }
            }
            Ok(Event::Eof) => break,
            Err(err) => {
                return Err(IrisError::Parse(format!("invalid CMS XML: {err}")));
            }
            _ => {}
        }
    }

    Ok(parsed)
}

fn local_name_lower(e: &BytesStart<'_>) -> String {
    String::from_utf8_lossy(e.local_name().as_ref()).to_ascii_lowercase()
}

fn get_attr(e: &BytesStart<'_>, name: &[u8]) -> Option<String> {
    for attr in e.attributes().flatten() {
        if attr.key.local_name().as_ref().eq_ignore_ascii_case(name) {
            if let Ok(val) = attr.unescape_value() {
                let trimmed = val.trim();
                if !trimmed.is_empty() {
                    return Some(trimmed.to_string());
                }
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_XML: &str = include_str!("../../../fixtures/sample_cms_xml.xml");

    #[test]
    fn parses_cms_xml_home_list_and_detail() {
        let home = parse_cms_xml_home("cfg1", "demo_xml", SAMPLE_XML).expect("parse xml home");
        assert_eq!(home.categories.len(), 2);
        assert_eq!(home.categories[0].id, "11");
        assert_eq!(home.categories[0].name, "电影");
        assert_eq!(home.recommendations.len(), 2);
        assert_eq!(home.recommendations[1].title, "无海报示例");
        assert_eq!(home.recommendations[1].poster_url, None);
        assert_eq!(home.recommendations[1].remarks, None);
        assert_eq!(home.recommendations[1].year, None);

        let page = parse_cms_xml_list("cfg1", "demo_xml", SAMPLE_XML, 1).expect("parse xml list");
        assert_eq!(page.page, 1);
        assert_eq!(page.page_count, Some(3));
        assert_eq!(page.items.len(), 2);

        let detail =
            parse_cms_xml_detail("cfg1", "demo_xml", SAMPLE_XML).expect("parse xml detail");
        assert_eq!(detail.media_key.item_id, "v101");
        assert_eq!(detail.title, "星海漫游");
        assert_eq!(detail.lines.len(), 2);
        assert_eq!(detail.lines[0].key, "A");
        assert_eq!(detail.lines[0].episodes[1].token, "a02");
        assert_eq!(detail.lines[1].key, "B");
        assert_eq!(detail.lines[1].episodes[0].token, "b02");
    }

    #[test]
    fn handles_missing_class_and_empty_list() {
        let minimal = "<rss><list page=\"2\"></list></rss>";
        let home = parse_cms_xml_home("cfg1", "demo_xml", minimal).expect("parse minimal home");
        assert!(home.categories.is_empty());
        assert!(home.recommendations.is_empty());

        let page = parse_cms_xml_list("cfg1", "demo_xml", minimal, 1).expect("parse minimal list");
        assert_eq!(page.page, 2);
        assert_eq!(page.page_count, None);
        assert!(page.items.is_empty());
    }
}
