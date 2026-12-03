use iris_model::{
    HeaderEntry, MediaCard, MediaDetail, MediaPage, SiteDescriptor, SiteHomeData,
    SitePlayCapability, SourcePackSiteMeta,
};

/// Parses serialized `SourcePackSiteMeta` stored in `SiteDescriptor.ext`.
pub(crate) fn parse_site_meta(site: &SiteDescriptor) -> Option<SourcePackSiteMeta> {
    let raw = site.ext.as_deref()?.trim();
    if !raw.starts_with('{') {
        return None;
    }
    serde_json::from_str::<SourcePackSiteMeta>(raw).ok()
}

/// Returns the audited `capabilities.play` level for a site, if declared.
pub(crate) fn site_play_capability(site: &SiteDescriptor) -> Option<SitePlayCapability> {
    parse_site_meta(site).and_then(|meta| meta.play_capability)
}

/// Returns `true` when the site is explicitly audited as unplayable (`capabilities.play == "none"`).
pub(crate) fn is_site_unplayable(site: &SiteDescriptor) -> bool {
    site_play_capability(site) == Some(SitePlayCapability::None)
}

/// Search aggregation rank (`m3u8` = 0, `pan` = 1, `parse` / undeclared = 2, `none` = 3).
pub(crate) fn site_search_sort_rank(site: &SiteDescriptor) -> u8 {
    site_play_capability(site)
        .map(|cap| cap.sort_rank())
        .unwrap_or(SitePlayCapability::Parse.sort_rank())
}

/// Extracts a valid HTTP(S) `irisMeta.picReferer` declared for the site.
pub(crate) fn site_pic_referer(site: &SiteDescriptor) -> Option<String> {
    let referer = parse_site_meta(site)?.pic_referer?;
    let trimmed = referer.trim();
    if starts_with_http_scheme(trimmed) {
        Some(trimmed.to_string())
    } else {
        None
    }
}

/// Injects `@referer=<picReferer>` onto all poster/backdrop URLs in a site home response.
pub(crate) fn apply_site_pic_referer_to_home(home: &mut SiteHomeData, site: &SiteDescriptor) {
    let Some(referer) = site_pic_referer(site) else {
        return;
    };
    apply_referer_to_cards(&mut home.recommendations, &referer);
}

/// Injects `@referer=<picReferer>` onto all poster/backdrop URLs in a media page.
pub(crate) fn apply_site_pic_referer_to_page(page: &mut MediaPage, site: &SiteDescriptor) {
    let Some(referer) = site_pic_referer(site) else {
        return;
    };
    apply_referer_to_cards(&mut page.items, &referer);
}

/// Injects `@referer=<picReferer>` onto poster/backdrop URLs in a media detail payload.
pub(crate) fn apply_site_pic_referer_to_detail(detail: &mut MediaDetail, site: &SiteDescriptor) {
    let Some(referer) = site_pic_referer(site) else {
        return;
    };
    apply_referer_to_url(&mut detail.poster_url, &referer);
    apply_referer_to_url(&mut detail.backdrop_url, &referer);
}

/// Ensures direct/sniffed playback requests carry a `Referer` header when the upstream omitted one.
pub(crate) fn ensure_play_referer(
    headers: &mut Vec<HeaderEntry>,
    site: &SiteDescriptor,
    fallback_page_url: Option<&str>,
    stream_url: &str,
) {
    if is_local_proxy_url(stream_url) {
        return;
    }
    let has_referer = headers
        .iter()
        .any(|h| h.name.eq_ignore_ascii_case("referer") && !h.value.trim().is_empty());
    if has_referer {
        return;
    }

    let fallback = fallback_page_url
        .and_then(extract_origin)
        .or_else(|| site_pic_referer(site).and_then(|r| extract_origin(&r)))
        .or_else(|| extract_origin(stream_url));

    if let Some(origin) = fallback {
        headers.push(HeaderEntry {
            name: "Referer".to_string(),
            value: origin,
        });
    }
}

/// Extracts `scheme://host[:port]/` from an HTTP(S) URL without external crates.
pub(crate) fn extract_origin(raw_url: &str) -> Option<String> {
    let trimmed = raw_url.trim();
    let (scheme, rest) = if let Some(r) = strip_prefix_ascii_ci(trimmed, "https://") {
        ("https", r)
    } else if let Some(r) = strip_prefix_ascii_ci(trimmed, "http://") {
        ("http", r)
    } else {
        return None;
    };

    let authority_end = rest
        .find(['/', '?', '#', '@'])
        .unwrap_or(rest.len());
    let authority = rest[..authority_end].trim();
    if authority.is_empty() || authority.chars().any(char::is_whitespace) {
        return None;
    }
    Some(format!("{scheme}://{authority}/"))
}

fn apply_referer_to_cards(cards: &mut [MediaCard], referer: &str) {
    for card in cards {
        apply_referer_to_url(&mut card.poster_url, referer);
        apply_referer_to_url(&mut card.backdrop_url, referer);
    }
}

fn apply_referer_to_url(slot: &mut Option<String>, referer: &str) {
    let Some(raw) = slot.as_deref() else {
        return;
    };
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return;
    }
    let is_remote = starts_with_http_scheme(trimmed) || trimmed.starts_with("//");
    if !is_remote || is_local_proxy_url(trimmed) {
        return;
    }
    if trimmed.to_ascii_lowercase().contains("@referer=") {
        return;
    }
    *slot = Some(format!("{trimmed}@referer={referer}"));
}

fn starts_with_http_scheme(value: &str) -> bool {
    strip_prefix_ascii_ci(value, "https://").is_some()
        || strip_prefix_ascii_ci(value, "http://").is_some()
}

fn is_local_proxy_url(value: &str) -> bool {
    let lower = value.trim().to_ascii_lowercase();
    lower.starts_with("http://127.0.0.1:")
        || lower.starts_with("http://localhost:")
        || lower.starts_with("http://[::1]:")
}

fn strip_prefix_ascii_ci<'a>(input: &'a str, prefix: &str) -> Option<&'a str> {
    input
        .get(..prefix.len())
        .filter(|head| head.eq_ignore_ascii_case(prefix))
        .map(|_| &input[prefix.len()..])
}

#[cfg(test)]
mod tests {
    use iris_model::{MediaKey, SourceProtocol};

    use super::*;

    fn sample_site(ext: Option<&str>) -> SiteDescriptor {
        SiteDescriptor {
            key: "cj-demo".to_string(),
            name: "Demo".to_string(),
            raw_type: 3,
            protocol: SourceProtocol::IrisNative,
            api: "iris_pack:cj-demo".to_string(),
            play_url: None,
            ext: ext.map(ToOwned::to_owned),
            searchable: true,
            quick_search: false,
            filterable: false,
            changeable: true,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        }
    }

    #[test]
    fn injects_pic_referer_without_duplicating_or_touching_localhost() {
        let site = sample_site(Some(
            r#"{"picReferer":"https://api.zuidapi.com/","playCapability":"m3u8"}"#,
        ));
        let mut page = MediaPage {
            page: 1,
            page_count: Some(1),
            items: vec![
                MediaCard {
                    media_key: MediaKey {
                        config_id: "source-pack".to_string(),
                        site_key: "cj-demo".to_string(),
                        item_id: "1".to_string(),
                    },
                    title: "A".to_string(),
                    poster_url: Some("https://img.cdn.test/a.jpg".to_string()),
                    remarks: None,
                    year: None,
                    is_folder: false,
                    backdrop_url: Some("https://img.cdn.test/bg.jpg@referer=https://custom/".to_string()),
                    synopsis: None,
                },
                MediaCard {
                    media_key: MediaKey {
                        config_id: "source-pack".to_string(),
                        site_key: "cj-demo".to_string(),
                        item_id: "2".to_string(),
                    },
                    title: "B".to_string(),
                    poster_url: Some("http://127.0.0.1:9978/proxy?do=img".to_string()),
                    remarks: None,
                    year: None,
                    is_folder: false,
                    backdrop_url: None,
                    synopsis: None,
                },
            ],
        };

        apply_site_pic_referer_to_page(&mut page, &site);
        assert_eq!(
            page.items[0].poster_url.as_deref(),
            Some("https://img.cdn.test/a.jpg@referer=https://api.zuidapi.com/")
        );
        assert_eq!(
            page.items[0].backdrop_url.as_deref(),
            Some("https://img.cdn.test/bg.jpg@referer=https://custom/")
        );
        assert_eq!(
            page.items[1].poster_url.as_deref(),
            Some("http://127.0.0.1:9978/proxy?do=img")
        );
    }

    #[test]
    fn resolves_play_capability_rank_and_fallback_referer() {
        let m3u8_site = sample_site(Some(r#"{"playCapability":"m3u8","picReferer":"https://site.test/path"}"#));
        let none_site = sample_site(Some(r#"{"playCapability":"none"}"#));
        assert_eq!(site_search_sort_rank(&m3u8_site), 0);
        assert!(is_site_unplayable(&none_site));
        assert_eq!(site_search_sort_rank(&none_site), 3);

        let mut headers = Vec::new();
        ensure_play_referer(
            &mut headers,
            &m3u8_site,
            Some("https://player.example.com/vod/play/1"),
            "https://cdn.example.com/index.m3u8",
        );
        assert_eq!(headers.len(), 1);
        assert_eq!(headers[0].name, "Referer");
        assert_eq!(headers[0].value, "https://player.example.com/");

        let mut local_headers = Vec::new();
        ensure_play_referer(
            &mut local_headers,
            &m3u8_site,
            None,
            "http://127.0.0.1:12345/proxy/stream/tok",
        );
        assert!(local_headers.is_empty());
    }
}
