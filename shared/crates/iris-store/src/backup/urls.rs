use url::Url;

use super::contains_credentials;

pub(super) fn sensitive_history_key(key: &str) -> bool {
    if !key.contains("://") {
        return contains_credentials(key);
    }
    let Ok(url) = Url::parse(key) else {
        return true;
    };
    !url.username().is_empty()
        || url.password().is_some()
        || contains_credentials(url.path())
        || url.fragment().is_some_and(contains_credentials)
        || url.query_pairs().any(|(name, value)| {
            sensitive_query_key(&name) || contains_credentials(&value)
        })
}

fn sensitive_query_key(name: &str) -> bool {
    matches!(
        name.to_ascii_lowercase().as_str(),
        "token" | "auth" | "key" | "cookie" | "sign" | "pass" | "secret" | "access_token"
            | "api_key" | "api-key" | "apikey" | "password" | "signature" | "sessdata" | "auth_key"
    )
}

pub(super) fn scrub_stream_url(value: &str) -> Option<String> {
    let mut url = Url::parse(value).ok()?;
    if !matches!(url.scheme(), "http" | "https" | "rtsp" | "rtmp" | "udp" | "rtp")
        || url.host().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
        || contains_credentials(url.path())
    {
        return None;
    }
    if let Some(query) = url.query() {
        let safe = query
            .split('&')
            .filter(|pair| {
                !url::form_urlencoded::parse(pair.as_bytes())
                    .any(|(name, _)| sensitive_query_key(&name))
            })
            .collect::<Vec<_>>()
            .join("&");
        url.set_query((!safe.is_empty()).then_some(safe.as_str()));
    }
    url.set_fragment(None);
    Some(url.into())
}
