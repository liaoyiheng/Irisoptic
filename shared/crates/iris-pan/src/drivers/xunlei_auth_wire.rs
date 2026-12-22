pub(crate) fn derive_device_id(seed: &str) -> String {
    md5_hex(seed.as_bytes())
}

pub(crate) fn generate_device_sign(device_id: &str, package_name: &str) -> String {
    let base = format!("{device_id}{package_name}{BROWSER_APP_ID}{BROWSER_APP_KEY}");
    let sha1_str = sha1_hex(base.as_bytes());
    let md5_str = md5_hex(sha1_str.as_bytes());
    format!("div101.{device_id}{md5_str}")
}

pub(crate) fn get_captcha_sign(
    client_id: &str,
    client_version: &str,
    package_name: &str,
    device_id: &str,
    timestamp_ms: u128,
) -> (String, String) {
    let ts = timestamp_ms.to_string();
    let mut acc = format!("{client_id}{client_version}{package_name}{device_id}{ts}");
    for alg in BROWSER_ALGORITHMS {
        acc.push_str(alg);
        acc = md5_hex(acc.as_bytes());
    }
    (ts, format!("1.{acc}"))
}

fn build_captcha_action(method: &str, url: &str) -> String {
    let path = url::Url::parse(url)
        .map(|u| u.path().to_string())
        .unwrap_or_else(|_| "/drive/v1/about".to_string());
    format!("{}:{path}", method.to_ascii_uppercase())
}

fn is_captcha_invalid(json: &Value) -> bool {
    let code = json
        .get("error_code")
        .and_then(|v| {
            v.as_str()
                .map(str::to_string)
                .or_else(|| v.as_i64().map(|n| n.to_string()))
        })
        .unwrap_or_default();
    let err = val_str(json.get("error")).unwrap_or("");
    code == "9" || err.eq_ignore_ascii_case("captcha_invalid")
}

pub(crate) fn check_xunlei_resp(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    if status == 403 {
        return Err(PanError::PermissionDenied {
            pan: "xunlei".into(),
            message: "网盘拒绝当前操作".into(),
        });
    }
    if status == 401 {
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: format!("迅雷云盘登录已失效 (HTTP {status})"),
        });
    }
    let err_code = json
        .get("error_code")
        .and_then(|v| {
            v.as_str()
                .map(str::to_string)
                .or_else(|| v.as_i64().map(|n| n.to_string()))
        })
        .unwrap_or_default();
    let err_text = val_str(json.get("error"))
        .or_else(|| val_str(json.get("error_description")))
        .or_else(|| val_str(json.get("message")))
        .unwrap_or("");
    let code_lc = err_code.to_ascii_lowercase();
    let msg_lc = err_text.to_ascii_lowercase();

    if matches!(code_lc.as_str(), "16" | "4122" | "unauthenticated") || msg_lc == "unauthenticated"
    {
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: "迅雷云盘登录已过期，请重新登录".into(),
        });
    }
    if code_lc == "10"
        || msg_lc.contains("quota")
        || msg_lc.contains("space")
        || msg_lc.contains("storage")
        || err_text.contains("空间")
        || err_text.contains("容量")
    {
        return Err(PanError::QuotaFull {
            pan: PAN_ID.into(),
            message: "迅雷云盘存储空间不足".into(),
        });
    }
    if !(200..300).contains(&status)
        || (!err_code.is_empty() && err_code != "0")
        || !err_text.is_empty()
    {
        let detail = if err_text.is_empty() {
            format!("HTTP {status}")
        } else {
            err_text.to_string()
        };
        return Err(PanError::ShareInvalid {
            pan: PAN_ID.into(),
            message: format!("{context} ({detail})"),
        });
    }
    Ok(())
}

fn now_millis() -> u128 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0)
}

pub(crate) fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}

pub(crate) fn val_str(val: Option<&Value>) -> Option<&str> {
    val.and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
}

fn check_drive_response(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    super::check_share_password(PAN_ID, json)?;
    check_xunlei_resp(status, json, context)
}
