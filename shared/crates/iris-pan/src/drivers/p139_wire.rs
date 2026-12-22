fn session_field(ctx: &PanContext<'_>, key: &str) -> Option<String> {
    let session: Value = serde_json::from_str(cred_str(ctx.creds, &["session"])?).ok()?;
    json_str(&session, &[key])
}

fn read_creds<'a>(ctx: &'a PanContext<'_>) -> (Option<String>, Option<&'a str>) {
    let cookie = cred_str(ctx.creds, &["cookie"]);
    let auth = session_field(ctx, "authorization")
        .or_else(|| cred_str(ctx.creds, &["authorization"]).map(str::to_owned))
        .or_else(|| {
            cookie
                .filter(|v| v.starts_with("Basic ") || v.starts_with("Bearer "))
                .map(str::to_owned)
        });
    (auth, cookie)
}

pub(crate) fn normalize_basic_auth(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.to_ascii_lowercase().starts_with("basic ")
        || trimmed.to_ascii_lowercase().starts_with("bearer ")
    {
        trimmed.to_string()
    } else {
        format!("Basic {trimmed}")
    }
}

fn decode_auth_meta(raw: &str) -> Option<DecodedAuthMeta> {
    let token = raw
        .trim()
        .strip_prefix("Basic ")
        .or_else(|| raw.trim().strip_prefix("basic "))
        .unwrap_or(raw.trim());
    let decoded = String::from_utf8(BASE64.decode(token.as_bytes()).ok()?).ok()?;
    let splits: Vec<&str> = decoded.split(':').collect();
    if splits.len() < 3 {
        return None;
    }
    let account = splits[1].trim();
    let chars: Vec<char> = account.chars().collect();
    let masked_account = if chars.len() >= 7 {
        let prefix: String = chars[..3].iter().collect();
        let suffix: String = chars[chars.len() - 4..].iter().collect();
        Some(format!("{prefix}****{suffix}"))
    } else if !account.is_empty() {
        Some(account.to_string())
    } else {
        None
    };
    let parts: Vec<&str> = splits[2].split('|').collect();
    let expired = parts
        .get(3)
        .and_then(|s| s.trim().parse::<i64>().ok())
        .is_some_and(|exp_ms| {
            let (now_secs, _, _, _, _, _) = now_cst_parts();
            exp_ms > 1_000_000_000_000 && exp_ms < now_secs * 1000
        });
    Some(DecodedAuthMeta {
        masked_account,
        expired,
    })
}

async fn p139_signed_post_json(
    ctx: &PanContext<'_>,
    url: &str,
    body: Value,
    auth: Option<&str>,
    cookie: Option<&str>,
    has_creds: bool,
) -> Result<Value, PanError> {
    let body_str = serde_json::to_string(&body).unwrap_or_else(|_| "{}".into());
    let (unix_secs, year, month, day, hour, minute) = now_cst_parts();
    let second = (unix_secs + 8 * 3600).rem_euclid(60);
    let ts = format!("{year:04}-{month:02}-{day:02} {hour:02}:{minute:02}:{second:02}");
    let rand_str = format!("iris{:012x}", unix_secs as u64);
    let sign = cal_mcloud_sign(&body_str, &ts, &rand_str);
    let mut headers = p139_headers(ctx, auth, cookie);
    if !headers.iter().any(|h| h.name == "x-DeviceInfo") {
        headers.push(hdr(
            "x-DeviceInfo",
            "||9|7.14.0|chrome|124.0.0.0|||windows 10||zh-CN|||",
        ));
    }
    headers.extend([
        hdr("CMS-DEVICE", "default"),
        hdr("mcloud-channel", "1000101"),
        hdr("mcloud-client", "10701"),
        hdr("mcloud-sign", &format!("{ts},{rand_str},{sign}")),
        hdr("mcloud-version", "7.14.0"),
        hdr("Origin", P139_ORIGIN),
        hdr("x-huawei-channelSrc", "10000034"),
        hdr("x-inner-ntwk", "2"),
        hdr("x-m4c-caller", "PC"),
        hdr("x-m4c-src", "10002"),
        hdr("x-SvcType", "1"),
        hdr("Inner-Hcy-Router-Https", "1"),
    ]);
    send_p139_json(ctx, url, headers, body_str.into_bytes(), has_creds).await
}

async fn p139_outlink_post_json(
    ctx: &PanContext<'_>,
    url: &str,
    body: Value,
    auth: Option<&str>,
    cookie: Option<&str>,
    has_creds: bool,
) -> Result<Value, PanError> {
    let payload = serde_json::to_vec(&body).unwrap_or_default();
    send_p139_json(
        ctx,
        url,
        p139_headers(ctx, auth, cookie),
        payload,
        has_creds,
    )
    .await
}

async fn send_p139_json(
    ctx: &PanContext<'_>,
    url: &str,
    headers: Vec<HeaderEntry>,
    payload: Vec<u8>,
    has_creds: bool,
) -> Result<Value, PanError> {
    let (status, _, text) =
        http_text_request(ctx, "POST", url, headers, Some(payload), "p139").await?;
    let json = super::parse_provider_response("p139", status, &text)?;
    super::check_share_password("p139", &json["result"])?;
    if status == 403 {
        return Err(PanError::PermissionDenied {
            pan: "p139".into(),
            message: "网盘拒绝当前操作".into(),
        });
    }
    if status == 401 {
        return Err(auth_error(has_creds));
    }
    if status >= 400 {
        return Err(PanError::Network {
            pan: "p139".into(),
            message: format!("移动云盘接口 HTTP {status}"),
        });
    }
    Ok(json)
}

/// Computes OpenList-compatible `mcloud-sign` digest for China Mobile 139 personal APIs.
pub(crate) fn cal_mcloud_sign(body: &str, ts: &str, rand_str: &str) -> String {
    let encoded = encode_uri_component(body);
    let mut chars: Vec<char> = encoded.chars().collect();
    chars.sort_unstable();
    let sorted: String = chars.into_iter().collect();
    let b64 = BASE64.encode(sorted.as_bytes());
    let combined = format!(
        "{}{}",
        md5_hex(b64.as_bytes()),
        md5_hex(format!("{ts}:{rand_str}").as_bytes())
    );
    md5_hex(combined.as_bytes()).to_ascii_uppercase()
}

fn encode_uri_component(input: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut out = String::with_capacity(input.len() * 2);
    for &b in input.as_bytes() {
        let keep = b.is_ascii_alphanumeric()
            || matches!(
                b,
                b'-' | b'_' | b'.' | b'!' | b'~' | b'*' | b'\'' | b'(' | b')'
            );
        if keep {
            out.push(b as char);
        } else {
            out.push('%');
            out.push(HEX[(b >> 4) as usize] as char);
            out.push(HEX[(b & 0x0f) as usize] as char);
        }
    }
    out
}

fn parse_outlink_items(json: &Value, p_ca_id: &str) -> Vec<PanShareFile> {
    let data = json.get("data").unwrap_or(&Value::Null);
    let mut out = Vec::new();
    collect_outlink(data.get("caLst"), true, p_ca_id, &mut out);
    collect_outlink(data.get("coLst"), false, p_ca_id, &mut out);
    out
}

fn collect_outlink(arr: Option<&Value>, is_dir: bool, p_ca_id: &str, out: &mut Vec<PanShareFile>) {
    let Some(items) = arr.and_then(Value::as_array) else {
        return;
    };
    let (id_keys, name_keys): (&[&str], &[&str]) = if is_dir {
        (&["caID", "path"], &["caName", "name"])
    } else {
        (&["coID", "id"], &["coName", "name"])
    };
    for item in items {
        let (Some(fid), Some(name)) = (json_str(item, id_keys), json_str(item, name_keys)) else {
            continue;
        };
        let mut extra = BTreeMap::from([("pCaID".into(), p_ca_id.into())]);
        if let Some(path) = json_str(item, &["path"]) {
            extra.insert("path".into(), path);
        }
        out.push(PanShareFile {
            fid,
            name,
            is_dir,
            size: if is_dir {
                0
            } else {
                json_u64(item, "coSize").unwrap_or(0)
            },
            fid_token: None,
            pdir_fid: Some(p_ca_id.into()),
            extra,
        });
    }
}

fn ensure_verify_ok(json: &Value) -> Result<(), PanError> {
    let code = json_str(json, &["code", "resultCode"]);
    let ok_code = code
        .as_deref()
        .is_none_or(|c| c == "0" || c == "0000" || c.is_empty());
    if json.get("success").and_then(Value::as_bool) != Some(false) && ok_code {
        return Ok(());
    }
    let msg = extract_err_msg(json, "移动云盘凭证校验失败");
    if is_auth_msg(&msg) || is_auth_code(json) {
        return Err(auth_error(true));
    }
    Err(PanError::AuthExpired {
        pan: "p139".into(),
        message: msg,
    })
}

fn ensure_outlink_ok(json: &Value, has_creds: bool) -> Result<(), PanError> {
    let success_false = json.get("success").and_then(Value::as_bool) == Some(false);
    let result_code = json
        .get("result")
        .and_then(|r| json_str(r, &["resultCode"]))
        .or_else(|| json_str(json, &["code", "resultCode"]));
    let bad_code = result_code
        .as_deref()
        .is_some_and(|c| c != "0" && c != "0000" && !c.is_empty());

    if !success_false && !bad_code {
        return Ok(());
    }
    let msg = extract_err_msg(json, "移动云盘外链请求失败");
    if is_auth_msg(&msg) || is_auth_code(json) {
        return Err(auth_error(has_creds));
    }
    Err(PanError::ShareInvalid {
        pan: "p139".into(),
        message: msg,
    })
}

fn extract_err_msg(json: &Value, fallback: &str) -> String {
    json_str(json, &["message", "msg"])
        .or_else(|| {
            json.get("result")
                .and_then(|r| json_str(r, &["resultDesc", "message"]))
        })
        .unwrap_or_else(|| fallback.into())
}

fn is_auth_code(json: &Value) -> bool {
    let code = json
        .get("result")
        .and_then(|r| json_str(r, &["resultCode"]))
        .or_else(|| json_str(json, &["code", "resultCode"]));
    matches!(code.as_deref(), Some("401" | "403" | "9100" | "0110020102"))
}

fn is_auth_msg(msg: &str) -> bool {
    let lower = msg.to_ascii_lowercase();
    lower.contains("auth")
        || lower.contains("token")
        || lower.contains("expired")
        || msg.contains("登录")
        || msg.contains("认证")
        || msg.contains("失效")
        || msg.contains("过期")
}

fn auth_error(has_creds: bool) -> PanError {
    if has_creds {
        PanError::AuthExpired {
            pan: "p139".into(),
            message: "移动云盘凭证已失效，请重新获取 Authorization".into(),
        }
    } else {
        PanError::AuthRequired {
            pan: "p139".into(),
            message: "该移动云盘操作需要登录凭证".into(),
        }
    }
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}

fn p139_headers(
    ctx: &PanContext<'_>,
    auth: Option<&str>,
    cookie: Option<&str>,
) -> Vec<HeaderEntry> {
    let device: Value = cred_str(ctx.creds, &["device"])
        .and_then(|raw| serde_json::from_str(raw).ok())
        .unwrap_or_default();
    let agent = json_str(&device, &["userAgent"]).unwrap_or_else(|| CHROME_UA.into());
    let mut headers = vec![
        hdr("Accept", "application/json, text/plain, */*"),
        hdr("Content-Type", "application/json"),
        hdr("User-Agent", &agent),
        hdr("Referer", P139_REFERER),
    ];
    if let Some(info) = json_str(&device, &["deviceInfo"]) {
        headers.push(hdr("x-DeviceInfo", &info));
    }
    if let Some(a) = auth {
        headers.push(hdr("Authorization", a));
    }
    if let Some(c) = cookie {
        headers.push(hdr("Cookie", c));
    }
    headers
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
    obj.get(key).and_then(val_u64)
}

fn val_u64(val: &Value) -> Option<u64> {
    match val {
        Value::Number(n) => n.as_u64(),
        Value::String(s) => s.trim().parse::<u64>().ok(),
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
    use super::{BASE64, decode_auth_meta};
    use base64::Engine as _;

    #[test]
    fn decode_auth_meta_masks_utf8_account_by_character() {
        for (account, expected) in [
            ("ab中间文字账号名", "ab中****字账号名"),
            ("中文号", "中文号"),
        ] {
            let token = BASE64.encode(format!("user:{account}:metadata"));
            let meta = decode_auth_meta(&format!("Basic {token}")).unwrap();
            assert_eq!(meta.masked_account.as_deref(), Some(expected));
        }
    }
}
