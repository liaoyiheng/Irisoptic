//! Xunlei Cloud Drive authentication, device signing, and shield captcha handling.

use std::collections::BTreeMap;
use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::HeaderEntry;
use serde_json::{Value, json};
use tokio::sync::Mutex;

use crate::driver::{PanContext, PanError, cred_str, http_json_request};
use crate::drivers::crypto_util::{md5_hex, sha1_hex};

pub(crate) const PAN_ID: &str = "xunlei";
pub(crate) const DRIVE_BASE: &str = "https://api-pan.xunlei.com/drive/v1";
pub(crate) const REFERER: &str = "https://pan.xunlei.com/";
pub(crate) const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
pub(crate) const DOWNLOAD_UA: &str = "AndroidDownloadManager/13 (Linux; U; Android 13; M2004J7AC Build/SP1A.210812.016)";

const AUTH_URL: &str = "https://xluser-ssl.xunlei.com/v1/auth/token";
const SIGNIN_TOKEN_URL: &str = "https://xluser-ssl.xunlei.com/v1/auth/signin/token";
const CORE_LOGIN_URL: &str = "https://xluser-ssl.xunlei.com/xluser.core.login/v3/login";
const CAPTCHA_INIT_URL: &str = "https://xluser-ssl.xunlei.com/v1/shield/captcha/init";

const WEB_CLIENT_ID: &str = "Xqp0kJBXWhwaTPB6";
const BROWSER_CLIENT_ID: &str = "ZUBzD9J_XPXfn7f7";
const BROWSER_CLIENT_SECRET: &str = "yESVmHecEe6F0aou69vl-g";
const BROWSER_CLIENT_VERSION: &str = "1.40.0.7208";
const BROWSER_PACKAGE_NAME: &str = "com.xunlei.browser";
const BROWSER_APP_ID: &str = "22062";
const BROWSER_APP_KEY: &str = "a5d7416858147a4ab99573872ffccef8";
const CORE_LOGIN_UA: &str = "android-ok-http-client/xl-acc-sdk/version-5.0.9.509300";

const BROWSER_ALGORITHMS: &[&str] = &[
    "Cw4kArmKJ/aOiFTxnQ0ES+D4mbbrIUsFn",
    "HIGg0Qfbpm5ThZ/RJfjoao4YwgT9/M",
    "u/PUD",
    "OlAm8tPkOF1qO5bXxRN2iFttuDldrg",
    "FFIiM6sFhWhU7tIMVUKOF7CUv/KzgwwV8FE",
    "yN",
    "4m5mglrIHksI6wYdq",
    "LXEfS7",
    "T+p+C+F2yjgsUtiXWU/cMNYEtJI4pq7GofW",
    "14BrGIEMXkbvFvZ49nDUfVCRcHYFOJ1BP1Y",
    "kWIH3Row",
    "RAmRTKNCjucPWC",
];

struct AuthInner {
    access_token: Option<String>,
    refresh_token: Option<String>,
    cookie: Option<String>,
    username: Option<String>,
    password: Option<String>,
    user_id: Option<String>,
    device_id: String,
    client_id: String,
    captcha_token: Option<String>,
    nickname: Option<String>,
    refreshed: bool,
}

pub(crate) struct XunleiAuth<'a> {
    pub(crate) ctx: &'a PanContext<'a>,
    inner: Mutex<AuthInner>,
}

impl<'a> XunleiAuth<'a> {
    pub(crate) async fn init(ctx: &'a PanContext<'a>) -> Result<Self, PanError> {
        let username = cred_str(ctx.creds, &["username", "account"]).map(str::to_string);
        let password = cred_str(ctx.creds, &["password"]).map(str::to_string);
        let refresh_token = cred_str(ctx.creds, &["refresh_token"]).map(str::to_string);
        let access_token = cred_str(ctx.creds, &["access_token", "token"]).map(str::to_string);
        let cookie = cred_str(ctx.creds, &["cookie"]).map(str::to_string);
        let user_id = cred_str(ctx.creds, &["user_id"]).map(str::to_string);
        let has_pwd_creds = username.is_some() && password.is_some();

        if refresh_token.is_none() && access_token.is_none() && cookie.is_none() && !has_pwd_creds {
            return Err(PanError::AuthRequired {
                pan: PAN_ID.into(),
                message: "请先配置迅雷账号密码、refresh_token 或 Cookie".into(),
            });
        }

        let seed = username
            .as_deref()
            .or(refresh_token.as_deref())
            .or(access_token.as_deref())
            .or(cookie.as_deref())
            .unwrap_or("iris-xunlei");
        let device_id = cred_str(ctx.creds, &["device_id"])
            .map(str::to_string)
            .unwrap_or_else(|| derive_device_id(seed));
        let client_id = cred_str(ctx.creds, &["client_id"])
            .map(str::to_string)
            .unwrap_or_else(|| {
                if has_pwd_creds && refresh_token.is_none() && access_token.is_none() {
                    BROWSER_CLIENT_ID.to_string()
                } else {
                    WEB_CLIENT_ID.to_string()
                }
            });

        let need_refresh = access_token.is_none() && cookie.is_none() && refresh_token.is_some();
        let need_login = access_token.is_none() && cookie.is_none() && refresh_token.is_none() && has_pwd_creds;

        let auth = Self {
            ctx,
            inner: Mutex::new(AuthInner {
                access_token,
                refresh_token,
                cookie,
                username,
                password,
                user_id,
                device_id,
                client_id,
                captcha_token: cred_str(ctx.creds, &["captcha_token"]).map(str::to_string),
                nickname: None,
                refreshed: false,
            }),
        };

        if need_refresh {
            if let Err(err) = auth.refresh_token_once().await {
                if has_pwd_creds {
                    auth.login_with_password().await?;
                } else {
                    return Err(err);
                }
            }
        } else if need_login {
            auth.login_with_password().await?;
        }
        Ok(auth)
    }

    pub(crate) async fn headers(&self, json_body: bool) -> Vec<HeaderEntry> {
        let g = self.inner.lock().await;
        let mut h = vec![
            hdr("User-Agent", CHROME_UA),
            hdr("Referer", REFERER),
            hdr("Accept", "application/json"),
            hdr("x-device-id", &g.device_id),
            hdr("x-client-id", &g.client_id),
            hdr("x-client-version", BROWSER_CLIENT_VERSION),
        ];
        if let Some(tok) = g.access_token.as_deref() {
            h.push(hdr("Authorization", &format!("Bearer {tok}")));
        }
        if let Some(ck) = g.cookie.as_deref() {
            h.push(hdr("Cookie", ck));
        }
        if let Some(cap) = g.captcha_token.as_deref() {
            h.push(hdr("x-captcha-token", cap));
        }
        if json_body {
            h.push(hdr("Content-Type", "application/json"));
        }
        h
    }

    pub(crate) async fn request(
        &self,
        method: &str,
        url: &str,
        body: Option<Vec<u8>>,
        context: &str,
    ) -> Result<Value, PanError> {
        let has_body = body.is_some();
        let (status, _, json) =
            http_json_request(self.ctx, method, url, self.headers(has_body).await, body.clone(), PAN_ID).await?;

        if is_captcha_invalid(&json) {
            self.refresh_drive_captcha(method, url).await?;
            let (s2, _, j2) =
                http_json_request(self.ctx, method, url, self.headers(has_body).await, body, PAN_ID).await?;
            check_xunlei_resp(s2, &j2, context)?;
            return Ok(j2);
        }

        match check_xunlei_resp(status, &json, context) {
            Ok(()) => Ok(json),
            Err(err @ PanError::AuthExpired { .. }) => {
                let (can_refresh, has_pwd) = {
                    let g = self.inner.lock().await;
                    (!g.refreshed && g.refresh_token.is_some(), !g.refreshed && g.username.is_some() && g.password.is_some())
                };
                if can_refresh {
                    if let Err(re) = self.refresh_token_once().await {
                        if has_pwd {
                            self.login_with_password().await?;
                        } else {
                            return Err(re);
                        }
                    }
                } else if has_pwd {
                    self.login_with_password().await?;
                } else {
                    return Err(err);
                }
                let (s2, _, j2) =
                    http_json_request(self.ctx, method, url, self.headers(has_body).await, body, PAN_ID).await?;
                check_xunlei_resp(s2, &j2, context)?;
                Ok(j2)
            }
            Err(err) => Err(err),
        }
    }

    async fn refresh_token_once(&self) -> Result<(), PanError> {
        let (rt, cid, dev_id) = {
            let g = self.inner.lock().await;
            let rt = g.refresh_token.clone().ok_or_else(|| PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: "迅雷云盘登录已过期".into(),
            })?;
            (rt, g.client_id.clone(), g.device_id.clone())
        };
        let mut req_body = json!({
            "grant_type": "refresh_token",
            "refresh_token": rt,
            "client_id": cid,
        });
        if cid == BROWSER_CLIENT_ID {
            req_body["client_secret"] = json!(BROWSER_CLIENT_SECRET);
        }
        let headers = vec![
            hdr("User-Agent", CHROME_UA),
            hdr("Content-Type", "application/json"),
            hdr("x-device-id", &dev_id),
            hdr("x-client-id", &cid),
        ];
        let payload = serde_json::to_vec(&req_body).unwrap_or_default();
        let (status, _, resp) =
            http_json_request(self.ctx, "POST", AUTH_URL, headers, Some(payload), PAN_ID).await?;
        if matches!(status, 400 | 401 | 403) {
            return Err(PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: format!("迅雷刷新令牌失败 (HTTP {status})"),
            });
        }
        check_xunlei_resp(status, &resp, "迅雷刷新令牌失败")?;
        self.apply_token_resp(&resp, &cid).await
    }

    async fn login_with_password(&self) -> Result<(), PanError> {
        let (username, password, device_id) = {
            let g = self.inner.lock().await;
            (
                g.username.clone().unwrap_or_default(),
                g.password.clone().unwrap_or_default(),
                g.device_id.clone(),
            )
        };
        let core_body = json!({
            "protocolVersion": "301",
            "sequenceNo": "1000010",
            "platformVersion": "10",
            "isCompressed": "0",
            "appid": BROWSER_APP_ID,
            "clientVersion": BROWSER_CLIENT_VERSION,
            "peerID": "00000000000000000000000000000000",
            "appName": format!("ANDROID-{BROWSER_PACKAGE_NAME}"),
            "sdkVersion": "509300",
            "devicesign": generate_device_sign(&device_id, BROWSER_PACKAGE_NAME),
            "netWorkType": "WIFI",
            "providerName": "NONE",
            "deviceModel": "M2004J7AC",
            "deviceName": "Xiaomi_M2004j7ac",
            "OSVersion": "12",
            "creditkey": "",
            "hl": "zh-CN",
            "userName": username,
            "passWord": password,
            "verifyKey": "",
            "verifyCode": "",
            "isMd5Pwd": "0",
        });
        let headers = vec![
            hdr("User-Agent", CORE_LOGIN_UA),
            hdr("Content-Type", "application/json"),
            hdr("Accept", "application/json;charset=UTF-8"),
            hdr("x-device-id", &device_id),
            hdr("x-client-id", BROWSER_CLIENT_ID),
            hdr("x-client-version", BROWSER_CLIENT_VERSION),
        ];
        let (status, _, core_resp) = http_json_request(
            self.ctx,
            "POST",
            CORE_LOGIN_URL,
            headers,
            Some(serde_json::to_vec(&core_body).unwrap_or_default()),
            PAN_ID,
        )
        .await?;

        let err_msg = val_str(core_resp.get("errorDesc"))
            .or_else(|| val_str(core_resp.get("error_description")))
            .or_else(|| val_str(core_resp.get("error")))
            .unwrap_or("");
        if err_msg == "review_panel" || core_resp.get("reviewurl").is_some() {
            return Err(PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: "迅雷触发安全验证（需短信/滑块校验），请改用 Refresh Token 或 Cookie 登录".into(),
            });
        }
        let session_id = val_str(core_resp.get("sessionID")).ok_or_else(|| {
            let reason = if err_msg.is_empty() { format!("HTTP {status}") } else { err_msg.into() };
            PanError::AuthExpired { pan: PAN_ID.into(), message: format!("迅雷账号密码登录失败：{reason}") }
        })?;
        let core_nick = val_str(core_resp.get("nickName")).map(str::to_string);
        let core_uid = val_str(core_resp.get("userID")).map(str::to_string);

        let captcha_tok = self.init_login_captcha(&username, &device_id).await?;
        let signin_body = json!({
            "client_id": BROWSER_CLIENT_ID,
            "client_secret": BROWSER_CLIENT_SECRET,
            "provider": "access_end_point_token",
            "signin_token": session_id,
        });
        let mut signin_headers = vec![
            hdr("User-Agent", CHROME_UA),
            hdr("Content-Type", "application/json"),
            hdr("Accept", "application/json;charset=UTF-8"),
            hdr("x-device-id", &device_id),
            hdr("x-client-id", BROWSER_CLIENT_ID),
            hdr("x-client-version", BROWSER_CLIENT_VERSION),
        ];
        if !captcha_tok.is_empty() {
            signin_headers.push(hdr("x-captcha-token", &captcha_tok));
        }
        let (s2, _, token_resp) = http_json_request(
            self.ctx,
            "POST",
            SIGNIN_TOKEN_URL,
            signin_headers,
            Some(serde_json::to_vec(&signin_body).unwrap_or_default()),
            PAN_ID,
        )
        .await?;
        check_xunlei_resp(s2, &token_resp, "迅雷换取令牌失败")?;
        self.apply_token_resp(&token_resp, BROWSER_CLIENT_ID).await?;
        let mut g = self.inner.lock().await;
        if g.nickname.is_none() {
            g.nickname = core_nick;
        }
        if g.user_id.is_none() {
            g.user_id = core_uid;
        }
        if !captcha_tok.is_empty() {
            g.captcha_token = Some(captcha_tok);
        }
        Ok(())
    }

    async fn init_login_captcha(&self, username: &str, device_id: &str) -> Result<String, PanError> {
        let meta = if username.contains('@') {
            json!({ "email": username })
        } else if username.len() >= 11 && username.chars().all(|c| c.is_ascii_digit() || c == '+') {
            json!({ "phone_number": username })
        } else {
            json!({ "username": username })
        };
        let body = json!({
            "action": "POST:/v1/auth/signin/token",
            "captcha_token": "",
            "client_id": BROWSER_CLIENT_ID,
            "device_id": device_id,
            "meta": meta,
            "redirect_uri": "xlaccsdk01://xunlei.com/callback?state=harbor",
        });
        self.request_captcha_token(BROWSER_CLIENT_ID, device_id, body).await
    }

    async fn refresh_drive_captcha(&self, method: &str, url: &str) -> Result<(), PanError> {
        let (cid, dev_id, uid, prev_cap) = {
            let g = self.inner.lock().await;
            (
                g.client_id.clone(),
                g.device_id.clone(),
                g.user_id.clone().unwrap_or_default(),
                g.captcha_token.clone().unwrap_or_default(),
            )
        };
        let action = build_captcha_action(method, url);
        let (ts, sign) = get_captcha_sign(&cid, BROWSER_CLIENT_VERSION, BROWSER_PACKAGE_NAME, &dev_id, now_millis());
        let body = json!({
            "action": action,
            "captcha_token": prev_cap,
            "client_id": cid,
            "device_id": dev_id,
            "meta": {
                "client_version": BROWSER_CLIENT_VERSION,
                "package_name": BROWSER_PACKAGE_NAME,
                "user_id": uid,
                "timestamp": ts,
                "captcha_sign": sign,
            },
            "redirect_uri": "xlaccsdk01://xunlei.com/callback?state=harbor",
        });
        let tok = self.request_captcha_token(&cid, &dev_id, body).await?;
        let mut g = self.inner.lock().await;
        g.captcha_token = Some(tok);
        Ok(())
    }

    async fn request_captcha_token(&self, client_id: &str, device_id: &str, body: Value) -> Result<String, PanError> {
        let headers = vec![
            hdr("User-Agent", CHROME_UA),
            hdr("Content-Type", "application/json"),
            hdr("Accept", "application/json;charset=UTF-8"),
            hdr("x-device-id", device_id),
            hdr("x-client-id", client_id),
            hdr("x-client-version", BROWSER_CLIENT_VERSION),
        ];
        let (status, _, resp) = http_json_request(
            self.ctx,
            "POST",
            CAPTCHA_INIT_URL,
            headers,
            Some(serde_json::to_vec(&body).unwrap_or_default()),
            PAN_ID,
        )
        .await?;
        if let Some(verify_url) = val_str(resp.get("url")) {
            return Err(PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: format!("迅雷触发人机验证（{verify_url}），请改用 Refresh Token 或 Cookie 登录"),
            });
        }
        check_xunlei_resp(status, &resp, "获取迅雷验证码令牌失败")?;
        val_str(resp.get("captcha_token"))
            .map(str::to_string)
            .ok_or_else(|| PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: "迅雷未返回 captcha_token".into(),
            })
    }

    async fn apply_token_resp(&self, resp: &Value, client_id: &str) -> Result<(), PanError> {
        let new_at = val_str(resp.get("access_token"))
            .ok_or_else(|| PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: "迅雷登录/刷新未返回 access_token".into(),
            })?
            .to_string();
        let new_rt = val_str(resp.get("refresh_token")).map(str::to_string);
        let new_uid = val_str(resp.get("sub")).or_else(|| val_str(resp.get("user_id"))).map(str::to_string);
        let nick = val_str(resp.get("user_name"))
            .or_else(|| val_str(resp.get("nickname")))
            .or_else(|| val_str(resp.get("name")))
            .map(str::to_string);

        let mut g = self.inner.lock().await;
        g.access_token = Some(new_at);
        if let Some(rt_next) = new_rt {
            g.refresh_token = Some(rt_next);
        }
        if let Some(uid) = new_uid {
            g.user_id = Some(uid);
        }
        if nick.is_some() {
            g.nickname = nick;
        }
        g.client_id = client_id.to_string();
        g.refreshed = true;
        Ok(())
    }

    pub(crate) async fn nickname(&self) -> Option<String> {
        self.inner.lock().await.nickname.clone()
    }

    pub(crate) async fn updated_creds(&self) -> Option<BTreeMap<String, String>> {
        let g = self.inner.lock().await;
        if !g.refreshed {
            return None;
        }
        let mut next = self.ctx.creds.clone();
        if let Some(at) = &g.access_token {
            next.insert("access_token".into(), at.clone());
        }
        if let Some(rt) = &g.refresh_token {
            next.insert("refresh_token".into(), rt.clone());
        }
        if let Some(uid) = &g.user_id {
            next.insert("user_id".into(), uid.clone());
        }
        next.insert("device_id".into(), g.device_id.clone());
        next.insert("client_id".into(), g.client_id.clone());
        Some(next)
    }
}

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
        .and_then(|v| v.as_str().map(str::to_string).or_else(|| v.as_i64().map(|n| n.to_string())))
        .unwrap_or_default();
    let err = val_str(json.get("error")).unwrap_or("");
    code == "9" || err.eq_ignore_ascii_case("captcha_invalid")
}

pub(crate) fn check_xunlei_resp(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    if status == 401 || status == 403 {
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: format!("迅雷云盘登录已失效 (HTTP {status})"),
        });
    }
    let err_code = json
        .get("error_code")
        .and_then(|v| v.as_str().map(str::to_string).or_else(|| v.as_i64().map(|n| n.to_string())))
        .unwrap_or_default();
    let err_text = val_str(json.get("error"))
        .or_else(|| val_str(json.get("error_description")))
        .or_else(|| val_str(json.get("message")))
        .unwrap_or("");
    let code_lc = err_code.to_ascii_lowercase();
    let msg_lc = err_text.to_ascii_lowercase();

    if matches!(code_lc.as_str(), "16" | "4122" | "unauthenticated") || msg_lc == "unauthenticated" {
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
    if !(200..300).contains(&status) || (!err_code.is_empty() && err_code != "0") || !err_text.is_empty() {
        let detail = if err_text.is_empty() { format!("HTTP {status}") } else { err_text.to_string() };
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
    HeaderEntry { name: name.into(), value: value.into() }
}

pub(crate) fn val_str(val: Option<&Value>) -> Option<&str> {
    val.and_then(Value::as_str).map(str::trim).filter(|s| !s.is_empty())
}
