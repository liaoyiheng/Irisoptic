use std::collections::BTreeMap;

use base64::Engine as _;
use base64::engine::general_purpose::STANDARD;
use iris_model::{IrisError, SiteDescriptor, SourceProtocol};
use url::Url;

pub(crate) fn build_home_url(site: &SiteDescriptor) -> Result<String, IrisError> {
    let mut url = parse_api_url(&site.api)?;
    if site.protocol == SourceProtocol::Type4Http {
        let mut pairs = url.query_pairs_mut();
        pairs.append_pair("filter", "true");
        append_extend(&mut pairs, site.ext.as_deref());
    }
    Ok(url.to_string())
}

pub(crate) fn build_list_url(
    site: &SiteDescriptor,
    category_id: &str,
    filters: &BTreeMap<String, String>,
    page: u32,
) -> Result<String, IrisError> {
    let mut url = parse_api_url(&site.api)?;
    let page_str = page.to_string();

    match site.protocol {
        SourceProtocol::CmsXml => {
            url.query_pairs_mut()
                .append_pair("ac", "videolist")
                .append_pair("t", category_id)
                .append_pair("pg", &page_str);
        }
        SourceProtocol::CmsJson => {
            url.query_pairs_mut()
                .append_pair("ac", "detail")
                .append_pair("t", category_id)
                .append_pair("pg", &page_str);
        }
        SourceProtocol::Type4Http => {
            let filters_json = serde_json::to_string(filters)
                .map_err(|e| IrisError::Internal(format!("failed to serialize filters: {e}")))?;
            let ext_b64 = STANDARD.encode(filters_json.as_bytes());
            let mut pairs = url.query_pairs_mut();
            pairs
                .append_pair("ac", "detail")
                .append_pair("t", category_id)
                .append_pair("pg", &page_str)
                .append_pair("filter", "true")
                .append_pair("ext", &ext_b64);
            append_extend(&mut pairs, site.ext.as_deref());
        }
        other => {
            return Err(IrisError::NotSupported(format!(
                "HTTP adapter does not support protocol {other:?}"
            )));
        }
    }

    Ok(url.to_string())
}

pub(crate) fn build_search_url(
    site: &SiteDescriptor,
    keyword: &str,
    page: u32,
) -> Result<String, IrisError> {
    let mut url = parse_api_url(&site.api)?;
    let page_str = page.to_string();

    match site.protocol {
        SourceProtocol::CmsXml => {
            let mut pairs = url.query_pairs_mut();
            pairs.append_pair("wd", keyword);
            if page > 1 {
                pairs.append_pair("pg", &page_str);
            }
        }
        SourceProtocol::CmsJson => {
            let mut pairs = url.query_pairs_mut();
            pairs.append_pair("wd", keyword).append_pair("ac", "detail");
            if page > 1 {
                pairs.append_pair("pg", &page_str);
            }
        }
        SourceProtocol::Type4Http => {
            let mut pairs = url.query_pairs_mut();
            pairs
                .append_pair("wd", keyword)
                .append_pair("ac", "detail")
                .append_pair("quick", "false");
            if page > 1 {
                pairs.append_pair("pg", &page_str);
            }
            append_extend(&mut pairs, site.ext.as_deref());
        }
        other => {
            return Err(IrisError::NotSupported(format!(
                "HTTP adapter does not support protocol {other:?}"
            )));
        }
    }

    Ok(url.to_string())
}

pub(crate) fn build_detail_url(site: &SiteDescriptor, item_id: &str) -> Result<String, IrisError> {
    let mut url = parse_api_url(&site.api)?;

    match site.protocol {
        SourceProtocol::CmsXml => {
            url.query_pairs_mut()
                .append_pair("ac", "videolist")
                .append_pair("ids", item_id);
        }
        SourceProtocol::CmsJson => {
            url.query_pairs_mut()
                .append_pair("ac", "detail")
                .append_pair("ids", item_id);
        }
        SourceProtocol::Type4Http => {
            let mut pairs = url.query_pairs_mut();
            pairs
                .append_pair("ac", "detail")
                .append_pair("ids", item_id);
            append_extend(&mut pairs, site.ext.as_deref());
        }
        other => {
            return Err(IrisError::NotSupported(format!(
                "HTTP adapter does not support protocol {other:?}"
            )));
        }
    }

    Ok(url.to_string())
}

pub(crate) fn build_type4_resolve_url(
    site: &SiteDescriptor,
    token: &str,
    line_key: &str,
) -> Result<String, IrisError> {
    let mut url = parse_api_url(&site.api)?;
    let mut pairs = url.query_pairs_mut();
    pairs
        .append_pair("play", token)
        .append_pair("flag", line_key);
    append_extend(&mut pairs, site.ext.as_deref());
    drop(pairs);
    Ok(url.to_string())
}

fn parse_api_url(api: &str) -> Result<Url, IrisError> {
    Url::parse(api.trim())
        .map_err(|e| IrisError::InvalidInput(format!("invalid site api url '{api}': {e}")))
}

fn append_extend(pairs: &mut url::form_urlencoded::Serializer<'_, url::UrlQuery<'_>>, ext: Option<&str>) {
    if let Some(ext_val) = ext.map(str::trim).filter(|s| !s.is_empty()) {
        pairs.append_pair("extend", ext_val);
    }
}
