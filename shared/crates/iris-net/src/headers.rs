use iris_model::HttpHeaders;
use url::Url;

pub(crate) fn sensitive_name(name: &str) -> bool {
    let normalized = name.to_ascii_lowercase().replace('-', "_");
    matches!(
        normalized.as_str(),
        "authorization"
            | "proxy_authorization"
            | "cookie"
            | "cookie2"
            | "set_cookie"
            | "key"
            | "auth"
            | "access_key"
            | "apikey"
            | "api_key"
            | "pwd"
            | "pass"
            | "share_pwd"
            | "code"
            | "ticket"
            | "session"
            | "sid"
            | "sign"
            | "signature"
            | "sig"
            | "auth_key"
            | "authkey"
            | "wssecret"
            | "bili_jct"
            | "credential"
            | "referer"
            | "location"
            | "content_location"
            | "origin"
            | "x_csrf"
            | "x_xsrf"
    ) || [
        "token",
        "password",
        "secret",
        "credential",
        "session",
        "api_key",
        "apikey",
        "signature",
        "auth",
        "cookie",
        "csrf",
    ]
    .iter()
    .any(|part| normalized.contains(part))
}

pub fn sanitize_headers_for_log(headers: &HttpHeaders) -> HttpHeaders {
    headers
        .iter()
        .map(|(name, value)| {
            let safe = if sensitive_name(name) {
                "[REDACTED]".to_owned()
            } else if value.contains("://") {
                redact_url_secrets(value)
            } else {
                value.clone()
            };
            (name.clone(), safe)
        })
        .collect()
}

/// Redact values of credential parameters and remove userinfo and fragments.
pub fn redact_url_secrets(value: &str) -> String {
    let Ok(mut url) = Url::parse(value) else {
        return "[INVALID URL]".into();
    };
    if !matches!(url.scheme(), "http" | "https") {
        return "[REDACTED URL]".into();
    }
    let _ = url.set_password(None);
    let _ = url.set_username("");
    url.set_fragment(None);
    if url.query_pairs().any(|(key, _)| sensitive_name(&key)) {
        let pairs: Vec<_> = url
            .query_pairs()
            .map(|(key, value)| {
                let value = if sensitive_name(&key) {
                    "[REDACTED]".into()
                } else {
                    value.into_owned()
                };
                (key.into_owned(), value)
            })
            .collect();
        url.query_pairs_mut().clear().extend_pairs(pairs);
    }
    url.into()
}

fn matches_domain(host: &str, suffix: &str) -> bool {
    host.eq_ignore_ascii_case(suffix)
        || host
            .to_ascii_lowercase()
            .ends_with(&format!(".{}", suffix.to_ascii_lowercase()))
}

/// Domains allowed to receive upstream headers on HTTPS redirects.
pub fn redirect_allowed_domains(url: &Url, preserve_on_redirect: bool) -> Vec<String> {
    let Some(host) = url.host_str() else {
        return Vec::new();
    };
    for domains in [
        &["quark.cn"][..],
        &["uc.cn"],
        &["baidu.com", "baidupcs.com"],
        &["alipan.com", "aliyundrive.com", "aliyundrive.net"],
        &["115.com", "115cdn.net", "115cdn.com", "115vod.com"],
        &["189.cn", "ctyunxs.cn"],
        &["123pan.com", "123pan.cn", "cjjd19.com"],
        &["139.com"],
        &["xunlei.com"],
        &["guangyapan.com"],
    ] {
        if domains.iter().any(|suffix| matches_domain(host, suffix)) {
            return domains.iter().map(|domain| format!("*.{domain}")).collect();
        }
    }
    if !preserve_on_redirect {
        return Vec::new();
    }
    let mut domains = vec![host.to_owned()];
    if let Some(url::Host::Domain(domain)) = url.host() {
        let mut labels = domain.trim_end_matches('.').rsplit('.');
        if let (Some(tld), Some(name)) = (labels.next(), labels.next()) {
            domains.push(format!("*.{name}.{tld}"));
        }
    }
    domains
}

/// Exact and wildcard hostname exceptions apply to HTTPS destinations.
/// HTTP downgrades strip credentials and Host overrides never follow redirects.
pub fn filter_headers_for_redirect(
    from_url: &Url,
    to_url: &Url,
    headers: &HttpHeaders,
    allowed_domains: &[String],
) -> HttpHeaders {
    let same_origin = from_url.origin() == to_url.origin();
    let allowed = to_url.scheme() == "https"
        && to_url.host_str().is_some_and(|host| {
            allowed_domains
                .iter()
                .any(|domain| match domain.strip_prefix("*.") {
                    Some(suffix) => matches_domain(host, suffix),
                    None => domain.eq_ignore_ascii_case(host),
                })
        });
    headers
        .iter()
        .filter(|(name, _)| {
            !name.eq_ignore_ascii_case("host") && (same_origin || allowed || !sensitive_name(name))
        })
        .map(|(key, value)| (key.clone(), value.clone()))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn redirects_keep_ordinary_headers_and_scope_sensitive_headers() {
        let origin = Url::parse("https://a.example/start").unwrap();
        let same = origin.join("/media").unwrap();
        let other = Url::parse("https://b.example/media").unwrap();
        let downgrade = Url::parse("http://b.example/media").unwrap();
        let different_port = Url::parse("https://a.example:444/media").unwrap();
        let headers = HttpHeaders::from([
            ("Authorization".into(), "credential".into()),
            ("COOKIE".into(), "credential".into()),
            ("Proxy-Authorization".into(), "credential".into()),
            ("X-Api-Key".into(), "credential".into()),
            ("Host".into(), "a.example".into()),
            ("Range".into(), "bytes=0-9".into()),
        ]);
        let mut same_origin_headers = headers.clone();
        same_origin_headers.remove("Host");
        assert_eq!(
            filter_headers_for_redirect(&origin, &same, &headers, &[]),
            same_origin_headers
        );
        for destination in [&other, &different_port, &downgrade] {
            assert_eq!(
                filter_headers_for_redirect(&origin, destination, &headers, &[]),
                HttpHeaders::from([("Range".into(), "bytes=0-9".into())])
            );
        }
        let allowed = ["B.example".into()];
        let allowlisted = filter_headers_for_redirect(&origin, &other, &headers, &allowed);
        assert_eq!(allowlisted.get("COOKIE"), headers.get("COOKIE"));
        assert!(!allowlisted.contains_key("Host"));
        assert_eq!(
            filter_headers_for_redirect(&origin, &downgrade, &headers, &allowed).len(),
            1
        );
    }

    #[test]
    fn provider_wildcards_preserve_credentials_only_on_matching_https_redirects() {
        let origin = Url::parse("https://pan.baidu.com/start").unwrap();
        let allowed = redirect_allowed_domains(&origin, false);
        assert_eq!(allowed, ["*.baidu.com", "*.baidupcs.com"]);
        let headers = HttpHeaders::from([
            ("Cookie".into(), "fixture=value".into()),
            ("Host".into(), "pan.baidu.com".into()),
        ]);
        for destination in [
            "https://cdn.baidupcs.com/media",
            "https://baidupcs.com/media",
        ] {
            let result = filter_headers_for_redirect(
                &origin,
                &Url::parse(destination).unwrap(),
                &headers,
                &allowed,
            );
            assert!(result.contains_key("Cookie"));
            assert!(!result.contains_key("Host"));
        }
        for destination in [
            "http://cdn.baidupcs.com/media",
            "https://foreignbaidupcs.com/media",
        ] {
            let result = filter_headers_for_redirect(
                &origin,
                &Url::parse(destination).unwrap(),
                &headers,
                &allowed,
            );
            assert!(result.is_empty());
        }
    }

    #[test]
    fn sanitizes_case_insensitive_headers_and_encoded_url_parameters() {
        let header = HttpHeaders::from([
            ("CoOkIe".into(), "secret".into()),
            ("Accept".into(), "application/json".into()),
        ]);
        assert_eq!(sanitize_headers_for_log(&header)["CoOkIe"], "[REDACTED]");
        assert_eq!(
            sanitize_headers_for_log(&header)["Accept"],
            "application/json"
        );
        let result = redact_url_secrets(
            "https://user:password@example.test/path?q=public&%61pi_key=a-secret&X-Amz-Signature=signed#fragment-secret",
        );
        assert!(result.contains("q=public"));
        for secret in ["user", "password", "a-secret", "signed", "fragment-secret"] {
            assert!(!result.contains(secret));
        }
    }
}
