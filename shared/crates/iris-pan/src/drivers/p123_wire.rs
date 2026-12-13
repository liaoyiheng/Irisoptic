async fn resolve_token(
    ctx: &PanContext<'_>,
) -> Result<(String, Option<BTreeMap<String, String>>), PanError> {
    if let Some(tok) = cred_str(ctx.creds, &["token", "access_token"]) {
        return Ok((tok.into(), None));
    }
    let Some(passport) = cred_str(ctx.creds, &["passport"]) else {
        return Err(PanError::AuthRequired {
            pan: "p123".into(),
            message: "未配置 123 云盘手机号/邮箱或 Token".into(),
        });
    };
    let Some(password) = cred_str(ctx.creds, &["password"]) else {
        return Err(PanError::AuthRequired {
            pan: "p123".into(),
            message: "未配置 123 云盘密码".into(),
        });
    };
    sign_in(ctx, passport, password).await
}

async fn optional_token(
    ctx: &PanContext<'_>,
) -> (Option<String>, Option<BTreeMap<String, String>>) {
    if let Some(tok) = cred_str(ctx.creds, &["token", "access_token"]) {
        return (Some(tok.into()), None);
    }
    try_optional_sign_in(ctx).await
}

async fn try_optional_sign_in(
    ctx: &PanContext<'_>,
) -> (Option<String>, Option<BTreeMap<String, String>>) {
    let (Some(p), Some(pw)) = (
        cred_str(ctx.creds, &["passport"]),
        cred_str(ctx.creds, &["password"]),
    ) else {
        return (None, None);
    };
    match sign_in(ctx, p, pw).await {
        Ok((tok, creds)) => (Some(tok), creds),
        Err(_) => (None, None),
    }
}

async fn sign_in(
    ctx: &PanContext<'_>,
    passport: &str,
    password: &str,
) -> Result<(String, Option<BTreeMap<String, String>>), PanError> {
    let payload = if passport.contains('@') {
        json!({ "mail": passport, "password": password, "type": 2 })
    } else {
        json!({ "passport": passport, "password": password, "remember": true })
    };
    let body = serde_json::to_vec(&payload).unwrap_or_default();
    let headers = vec![
        hdr("Origin", P123_ORIGIN),
        hdr("Referer", P123_REFERER),
        hdr("User-Agent", P123_LOGIN_UA),
        hdr("Accept", "application/json"),
        hdr("Content-Type", "application/json"),
        hdr("platform", "web"),
        hdr("app-version", "3"),
    ];
    let (status, _, text) =
        http_text_request(ctx, "POST", P123_LOGIN_URL, headers, Some(body), "p123").await?;
    let json: Value = serde_json::from_str(&text).map_err(|err| PanError::Network {
        pan: "p123".into(),
        message: format!("123 登录响应解析失败 (HTTP {status}): {err}"),
    })?;
    let code = json.get("code").and_then(Value::as_i64).unwrap_or(-1);
    if code != 200 && code != 0 {
        let msg = json_str(&json, &["message", "msg"])
            .unwrap_or_else(|| format!("123 云盘登录失败 (code={code})"));
        return Err(PanError::AuthExpired {
            pan: "p123".into(),
            message: msg,
        });
    }

    let token = json_str(json.get("data").unwrap_or(&Value::Null), &["token"])
        .ok_or_else(|| auth_error(true))?;
    let updated = BTreeMap::from([
        ("token".into(), token.clone()),
        ("passport".into(), passport.into()),
        ("password".into(), password.into()),
    ]);
    Ok((token, Some(updated)))
}

async fn fetch_download_url(
    ctx: &PanContext<'_>,
    url: &str,
    token: Option<&str>,
) -> Result<(String, String), PanError> {
    let json = p123_request(ctx, "GET", url, token, None).await?;
    ensure_api_ok(&json, token.is_some())?;
    let data = json.get("data").unwrap_or(&Value::Null);
    let raw_dl =
        json_str(data, &["DownloadURL", "DownloadUrl"]).ok_or_else(|| PanError::ShareInvalid {
            pan: "p123".into(),
            message: "未获取到 123 云盘下载直链".into(),
        })?;
    resolve_redirect_download_url(ctx, &raw_dl).await
}

/// Decodes `params` base64 query parameter (if present) and resolves the final 302/JSON CDN URL.
async fn resolve_redirect_download_url(
    ctx: &PanContext<'_>,
    raw_download_url: &str,
) -> Result<(String, String), PanError> {
    let Ok(parsed) = Url::parse(raw_download_url) else {
        return Ok((raw_download_url.to_string(), P123_REFERER.to_string()));
    };
    let origin_referer = parsed
        .host_str()
        .map(|h| format!("{}://{h}/", parsed.scheme()))
        .unwrap_or_else(|| P123_REFERER.to_string());

    let encoded_params = parsed
        .query_pairs()
        .find(|(k, _)| k == "params")
        .map(|(_, v)| v.into_owned());
    let Some(params_b64) = encoded_params.filter(|s| !s.is_empty()) else {
        return Ok((raw_download_url.to_string(), origin_referer));
    };

    let Ok(decoded_bytes) = base64::engine::general_purpose::STANDARD.decode(params_b64.trim())
    else {
        return Ok((raw_download_url.to_string(), origin_referer));
    };
    let Ok(decoded_url) = String::from_utf8(decoded_bytes) else {
        return Ok((raw_download_url.to_string(), origin_referer));
    };
    let candidate = decoded_url.trim().to_string();
    if !candidate.starts_with("http://") && !candidate.starts_with("https://") {
        return Ok((raw_download_url.to_string(), origin_referer));
    }

    let mut req = HttpRequest::new(HttpMethod::Head, &candidate);
    req.cancel = ctx.cancel.clone();
    req.timeout = Some(std::time::Duration::from_secs(5));
    let Ok(resp) = ctx.fetcher.send(req).await else {
        return Ok((candidate, origin_referer));
    };
    if (300..400).contains(&resp.status) {
        if let Some(loc) = resp
            .headers
            .get("location")
            .and_then(|header| header.to_str().ok())
            .map(str::trim)
            .filter(|s| !s.is_empty())
        {
            return Ok((loc.to_string(), origin_referer));
        }
    } else if (200..300).contains(&resp.status)
        && let Ok(body_json) = serde_json::from_slice::<Value>(&resp.body)
        && let Some(redir) = json_str(
            body_json.get("data").unwrap_or(&Value::Null),
            &["redirect_url", "redirectUrl"],
        )
    {
        return Ok((redir, origin_referer));
    }
    Ok((candidate, origin_referer))
}

/// Appends 123Pan's CRC32 request signature query pair (`{timeSign}={ts}-{rand}-{dataSign}`).
fn sign_api_url(raw_url: &str) -> Result<String, PanError> {
    let mut parsed = Url::parse(raw_url).map_err(|err| PanError::Network {
        pan: "p123".into(),
        message: format!("签名 URL 无效: {err}"),
    })?;
    let (k, v) = compute_sign_pair(parsed.path(), "web", "3");
    parsed.query_pairs_mut().append_pair(&k, &v);
    Ok(parsed.to_string())
}

fn compute_sign_pair(path: &str, os: &str, version: &str) -> (String, String) {
    const TABLE: [u8; 10] = [b'a', b'd', b'e', b'f', b'g', b'h', b'l', b'm', b'y', b'i'];
    let (unix_secs, year, month, day, hour, minute) = crypto_util::now_cst_parts();
    let seq = SIGN_RAND_SEQ.fetch_add(1, Ordering::Relaxed);
    let rand_num =
        ((now_millis().wrapping_mul(1_103_515_245).wrapping_add(seq)) % 10_000_000) as u32;

    let digits = format!("{year:04}{month:02}{day:02}{hour:02}{minute:02}");
    let mapped: Vec<u8> = digits
        .bytes()
        .map(|b| TABLE[usize::from(b.saturating_sub(b'0').min(9))])
        .collect();
    let time_sign = crypto_util::crc32_ieee(&mapped).to_string();
    let data = format!("{unix_secs}|{rand_num}|{path}|{os}|{version}|{time_sign}");
    let data_sign = crypto_util::crc32_ieee(data.as_bytes()).to_string();
    (time_sign, format!("{unix_secs}-{rand_num}-{data_sign}"))
}

fn parse_info_list(json: &Value, parent_id: &str) -> Vec<PanShareFile> {
    let Some(items) = json
        .get("data")
        .and_then(|d| d.get("InfoList"))
        .and_then(Value::as_array)
    else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(items.len());
    for item in items {
        let (Some(fid), Some(name)) = (
            json_str(item, &["FileId", "fileId"]),
            json_str(item, &["FileName", "fileName"]),
        ) else {
            continue;
        };
        let is_dir = json_u64(item, "Type") == Some(1);
        let mut extra = BTreeMap::new();
        if let Some(etag) = json_str(item, &["Etag", "etag"]) {
            extra.insert("etag".into(), etag);
        }
        if let Some(s3) = json_str(item, &["S3KeyFlag", "s3KeyFlag"]) {
            extra.insert("s3_key_flag".into(), s3);
        }
        out.push(PanShareFile {
            fid,
            name,
            is_dir,
            size: if is_dir {
                0
            } else {
                json_u64(item, "Size").unwrap_or(0)
            },
            fid_token: None,
            pdir_fid: Some(parent_id.into()),
            extra,
        });
    }
    out
}

async fn p123_request(
    ctx: &PanContext<'_>,
    method: &str,
    url: &str,
    token: Option<&str>,
    body: Option<Vec<u8>>,
) -> Result<Value, PanError> {
    let headers = p123_headers(token, body.is_some());
    let (status, _, text) = http_text_request(ctx, method, url, headers, body, "p123").await?;
    if status == 403 {
        return Err(PanError::PermissionDenied {
            pan: "p123".into(),
            message: "网盘拒绝当前操作".into(),
        });
    }
    if status == 401 {
        return Err(auth_error(token.is_some()));
    }
    let json = if text.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(&text).map_err(|err| PanError::Network {
            pan: "p123".into(),
            message: format!("HTTP {status} JSON 解析失败: {err}"),
        })?
    };
    if status >= 400 {
        return Err(PanError::Network {
            pan: "p123".into(),
            message: format!("123 云盘接口 HTTP {status}"),
        });
    }
    Ok(json)
}

fn ensure_api_ok(json: &Value, has_auth: bool) -> Result<(), PanError> {
    let Some(code) = json.get("code").and_then(Value::as_i64) else {
        return Ok(());
    };
    if code == 0 || code == 200 {
        return Ok(());
    }
    if code == 401 || code == 403 {
        return Err(auth_error(has_auth));
    }
    let msg =
        json_str(json, &["message", "msg"]).unwrap_or_else(|| format!("123 云盘错误 ({code})"));
    Err(PanError::ShareInvalid {
        pan: "p123".into(),
        message: msg,
    })
}

fn auth_error(has_auth: bool) -> PanError {
    if has_auth {
        PanError::AuthExpired {
            pan: "p123".into(),
            message: "123 云盘凭证已失效，请重新登录".into(),
        }
    } else {
        PanError::AuthRequired {
            pan: "p123".into(),
            message: "该 123 云盘操作需要登录凭证".into(),
        }
    }
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}

fn p123_headers(token: Option<&str>, has_json_body: bool) -> Vec<HeaderEntry> {
    let mut headers = vec![
        hdr("User-Agent", CHROME_UA),
        hdr("Accept", "application/json"),
        hdr("Origin", P123_ORIGIN),
        hdr("Referer", P123_REFERER),
        hdr("platform", "web"),
        hdr("app-version", "3"),
    ];
    if has_json_body {
        headers.push(hdr("Content-Type", "application/json"));
    }
    if let Some(raw) = token {
        let val = if raw
            .get(..7)
            .is_some_and(|prefix| prefix.eq_ignore_ascii_case("bearer "))
        {
            raw.into()
        } else {
            format!("Bearer {raw}")
        };
        headers.push(hdr("Authorization", &val));
    }
    headers
}

fn build_url(base: &str, params: &[(&str, &str)]) -> Result<String, PanError> {
    Url::parse_with_params(base, params)
        .map(|u| u.to_string())
        .map_err(|err| PanError::Network {
            pan: "p123".into(),
            message: format!("构造请求 URL 失败: {err}"),
        })
}

fn json_str(obj: &Value, keys: &[&str]) -> Option<String> {
    for key in keys {
        match obj.get(*key) {
            Some(Value::String(s)) if !s.trim().is_empty() => return Some(s.trim().into()),
            Some(Value::Number(n)) => return Some(n.to_string()),
            _ => {}
        }
    }
    None
}

fn json_u64(obj: &Value, key: &str) -> Option<u64> {
    match obj.get(key) {
        Some(Value::Number(n)) => n.as_u64(),
        Some(Value::String(s)) => s.trim().parse::<u64>().ok(),
        _ => None,
    }
}

fn video_ext(name: &str) -> Option<String> {
    is_video_filename(name)
        .then(|| {
            name.trim()
                .rsplit_once('.')
                .map(|(_, e)| e.to_ascii_lowercase())
        })
        .flatten()
}

#[cfg(test)]
mod tests {
    use super::p123_headers;

    #[test]
    fn authorization_header_accepts_utf8_and_existing_bearer_prefix() {
        for (token, expected) in [
            ("中文令牌测试", "Bearer 中文令牌测试"),
            ("a中文测试", "Bearer a中文测试"),
            ("Bearer abc", "Bearer abc"),
        ] {
            let headers = p123_headers(Some(token), false);
            let authorization = headers
                .iter()
                .find(|header| header.name == "Authorization")
                .unwrap();
            assert_eq!(authorization.value, expected);
        }
    }
}
