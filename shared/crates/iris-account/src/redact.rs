//! Credential and log redaction utilities.
//!
//! Ensures secrets such as Bearer tokens, cookies, and query/JSON credentials
//! never leak into logs, diagnostics, or error summaries.

use iris_model::HeaderEntry;

/// Replacement string used for all redacted sensitive values.
pub const REDACTED_PLACEHOLDER: &str = "***REDACTED***";

const SENSITIVE_KV_KEYS: &[&str] = &[
    "refresh_token",
    "access_token",
    "client_secret",
    "password",
    "passwd",
    "token",
    "api_key",
    "apikey",
];

const SENSITIVE_HEADER_NAMES: &[&str] = &[
    "authorization",
    "cookie",
    "set-cookie",
    "x-auth-token",
    "x-api-key",
    "token",
];

/// Redacts common credential patterns from arbitrary text (logs, URLs, error details).
///
/// Covers:
/// - `Authorization: Bearer <token>` and `Authorization: <value>`
/// - `Cookie: <value>` and `Set-Cookie: <value>`
/// - Key-value parameters (`token=...`, `refresh_token=...`, `access_token=...`, `password=...`, etc.)
/// - JSON string fields (`"token": "..."`, `"access_token": "..."`, `"refresh_token": "..."`, `"password": "..."`)
pub fn redact_sensitive_text(input: &str) -> String {
    let pass1 = redact_headers_in_text(input);
    let pass2 = redact_json_fields(&pass1);
    redact_kv_pairs(&pass2)
}

/// Returns a copy of `headers` with sensitive header values replaced by `REDACTED_PLACEHOLDER`.
pub fn redact_headers(headers: &[HeaderEntry]) -> Vec<HeaderEntry> {
    headers
        .iter()
        .map(|entry| {
            let lower = entry.name.trim().to_ascii_lowercase();
            let is_sensitive = SENSITIVE_HEADER_NAMES.iter().any(|k| *k == lower);
            if is_sensitive {
                HeaderEntry {
                    name: entry.name.clone(),
                    value: REDACTED_PLACEHOLDER.to_string(),
                }
            } else {
                entry.clone()
            }
        })
        .collect()
}

fn redact_headers_in_text(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut pos = 0;

    while pos < input.len() {
        let rest = &input[pos..];
        if let Some((prefix_len, keep_scheme)) = match_header_prefix(rest) {
            out.push_str(&rest[..prefix_len]);
            let mut val_start = pos + prefix_len;
            while val_start < input.len() && matches!(input.as_bytes()[val_start], b' ' | b'\t') {
                out.push(input.as_bytes()[val_start] as char);
                val_start += 1;
            }

            if keep_scheme {
                if let Some(scheme_len) = match_auth_scheme(&input[val_start..]) {
                    out.push_str(&input[val_start..val_start + scheme_len]);
                    val_start += scheme_len;
                    while val_start < input.len()
                        && matches!(input.as_bytes()[val_start], b' ' | b'\t')
                    {
                        out.push(input.as_bytes()[val_start] as char);
                        val_start += 1;
                    }
                }
            }

            let val_end = find_header_value_end(input, val_start, !keep_scheme);
            out.push_str(REDACTED_PLACEHOLDER);
            pos = val_end;
            continue;
        }

        let ch = rest.chars().next().expect("non-empty slice");
        out.push(ch);
        pos += ch.len_utf8();
    }

    out
}

fn match_header_prefix(rest: &str) -> Option<(usize, bool)> {
    const PREFIXES: &[(&[u8], bool)] = &[
        (b"authorization:", true),
        (b"set-cookie:", false),
        (b"cookie:", false),
    ];
    let bytes = rest.as_bytes();
    for &(prefix, keep_scheme) in PREFIXES {
        if bytes.len() >= prefix.len() && bytes[..prefix.len()].eq_ignore_ascii_case(prefix) {
            return Some((prefix.len(), keep_scheme));
        }
    }
    None
}

fn match_auth_scheme(rest: &str) -> Option<usize> {
    let bytes = rest.as_bytes();
    for scheme in [b"bearer".as_slice(), b"basic", b"token"] {
        if bytes.len() > scheme.len()
            && bytes[..scheme.len()].eq_ignore_ascii_case(scheme)
            && matches!(bytes[scheme.len()], b' ' | b'\t')
        {
            return Some(scheme.len());
        }
    }
    None
}

fn find_header_value_end(input: &str, start: usize, allow_semicolon_and_space: bool) -> usize {
    let bytes = input.as_bytes();
    let mut i = start;
    while i < bytes.len() {
        let b = bytes[i];
        if b == b'\r' || b == b'\n' {
            break;
        }
        if !allow_semicolon_and_space && matches!(b, b' ' | b'\t' | b',' | b';' | b'"' | b'\'') {
            break;
        }
        i += 1;
    }
    i
}

fn redact_kv_pairs(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut pos = 0;

    while pos < input.len() {
        let rest = &input[pos..];
        let at_boundary = pos == 0 || is_key_boundary(input.as_bytes()[pos - 1]);
        if at_boundary {
            if let Some(key_len) = match_kv_key(rest) {
                out.push_str(&rest[..key_len + 1]); // key + '='
                let val_start = pos + key_len + 1;
                let val_end = find_kv_value_end(input, val_start);
                out.push_str(REDACTED_PLACEHOLDER);
                pos = val_end;
                continue;
            }
        }

        let ch = rest.chars().next().expect("non-empty slice");
        out.push(ch);
        pos += ch.len_utf8();
    }

    out
}

fn is_key_boundary(prev: u8) -> bool {
    !(prev.is_ascii_alphanumeric() || prev == b'_')
}

fn match_kv_key(rest: &str) -> Option<usize> {
    let bytes = rest.as_bytes();
    for &key in SENSITIVE_KV_KEYS {
        let key_bytes = key.as_bytes();
        let needed = key_bytes.len() + 1;
        if bytes.len() >= needed
            && bytes[..key_bytes.len()].eq_ignore_ascii_case(key_bytes)
            && bytes[key_bytes.len()] == b'='
        {
            return Some(key_bytes.len());
        }
    }
    None
}

fn find_kv_value_end(input: &str, start: usize) -> usize {
    let bytes = input.as_bytes();
    let mut i = start;
    while i < bytes.len() {
        if matches!(
            bytes[i],
            b'&' | b' ' | b'\t' | b'\r' | b'\n' | b'"' | b'\'' | b',' | b';' | b')' | b'}' | b']'
        ) {
            break;
        }
        i += 1;
    }
    i
}

fn redact_json_fields(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut pos = 0;

    while pos < input.len() {
        let rest = &input[pos..];
        if rest.starts_with('"') {
            if let Some((prefix_end, val_end)) = match_json_sensitive_field(rest) {
                out.push_str(&rest[..prefix_end]);
                out.push_str(REDACTED_PLACEHOLDER);
                out.push('"');
                pos += val_end;
                continue;
            }
        }

        let ch = rest.chars().next().expect("non-empty slice");
        out.push(ch);
        pos += ch.len_utf8();
    }

    out
}

fn match_json_sensitive_field(rest: &str) -> Option<(usize, usize)> {
    let bytes = rest.as_bytes();
    for &key in SENSITIVE_KV_KEYS {
        let key_bytes = key.as_bytes();
        let key_end = 1 + key_bytes.len();
        if bytes.len() <= key_end + 2 {
            continue;
        }
        if !bytes[1..key_end].eq_ignore_ascii_case(key_bytes) || bytes[key_end] != b'"' {
            continue;
        }

        let mut i = key_end + 1;
        while i < bytes.len() && matches!(bytes[i], b' ' | b'\t') {
            i += 1;
        }
        if i >= bytes.len() || bytes[i] != b':' {
            continue;
        }
        i += 1;
        while i < bytes.len() && matches!(bytes[i], b' ' | b'\t') {
            i += 1;
        }
        if i >= bytes.len() || bytes[i] != b'"' {
            continue;
        }
        let val_start = i + 1;
        let mut j = val_start;
        while j < bytes.len() {
            if bytes[j] == b'\\' && j + 1 < bytes.len() {
                j += 2;
                continue;
            }
            if bytes[j] == b'"' {
                return Some((val_start, j + 1));
            }
            j += 1;
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn redacts_authorization_and_cookie_headers() {
        let raw = "GET /api\nAuthorization: Bearer eyJhbGciOiJIUzI1NiJ9.secret\nCookie: sid=abc; uid=123\nHost: example.invalid";
        let redacted = redact_sensitive_text(raw);
        assert!(redacted.contains("Authorization: Bearer ***REDACTED***"));
        assert!(redacted.contains("Cookie: ***REDACTED***"));
        assert!(redacted.contains("Host: example.invalid"));
        assert!(!redacted.contains("eyJhbGciOiJIUzI1NiJ9"));
        assert!(!redacted.contains("sid=abc"));
    }

    #[test]
    fn redacts_query_and_form_tokens_and_passwords() {
        let raw = "https://pan.example.invalid/dl?access_token=atk_123&refresh_token=rtk_456&token=tk_789&password=p@ss&page=1";
        let redacted = redact_sensitive_text(raw);
        assert_eq!(
            redacted,
            "https://pan.example.invalid/dl?access_token=***REDACTED***&refresh_token=***REDACTED***&token=***REDACTED***&password=***REDACTED***&page=1"
        );
    }

    #[test]
    fn redacts_json_credential_fields_without_breaking_utf8() {
        let raw = r#"{"user":"张三","access_token":"secret-1","refresh_token": "secret-2","password":"pw"}"#;
        let redacted = redact_sensitive_text(raw);
        assert!(redacted.contains(r#""user":"张三""#));
        assert!(redacted.contains(r#""access_token":"***REDACTED***""#));
        assert!(redacted.contains(r#""refresh_token": "***REDACTED***""#));
        assert!(redacted.contains(r#""password":"***REDACTED***""#));
        assert!(!redacted.contains("secret-1"));
        assert!(!redacted.contains("secret-2"));
    }

    #[test]
    fn redacts_header_entries_slice() {
        let headers = vec![
            HeaderEntry {
                name: "Authorization".to_string(),
                value: "Bearer super-secret".to_string(),
            },
            HeaderEntry {
                name: "User-Agent".to_string(),
                value: "Irisoptic/0.1".to_string(),
            },
        ];
        let cleaned = redact_headers(&headers);
        assert_eq!(cleaned[0].value, REDACTED_PLACEHOLDER);
        assert_eq!(cleaned[1].value, "Irisoptic/0.1");
    }
}
