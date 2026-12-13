use std::{collections::BTreeMap, sync::Arc};

use iris_model::{
    CancellationToken, Clock, ErrorCode, HttpFetcher, IrisError, LiveAccountSummary, LivePlatform,
    LiveQrSession, SecureStore,
};
use parking_lot::Mutex;

use crate::{
    registry::clear_scope,
    sites::{
        business_error, cancelled, decode_json, fetch_json, i64_value, id, protocol, request, text,
    },
};

use super::wbi::{BilibiliWbiCache, NAV, web_request};

const SCOPE: &str = "live:bilibili";
const SESSION: &str = "cookie";
const QR_TTL_MS: u64 = 180_000;
const QR_API: &str = "https://passport.bilibili.com/x/passport-login/web/qrcode";

#[derive(Debug, PartialEq, Eq)]
pub enum QrLoginStatus {
    WaitingScan,
    PendingConfirm,
    Expired,
    Confirmed(LiveAccountSummary),
    Failed,
}

struct Attempt {
    session: LiveQrSession,
    expires_monotonic_ms: u64,
    confirming: bool,
}

#[derive(Default)]
struct AccountState {
    generation: u64,
    activity: CancellationToken,
    attempt: Option<Attempt>,
    verified: Option<LiveAccountSummary>,
}

impl AccountState {
    fn advance(&mut self) {
        self.activity.cancel();
        self.activity = CancellationToken::new();
        self.generation += 1;
        self.attempt = None;
    }

    fn check(&self, generation: u64) -> Result<(), IrisError> {
        if generation == self.generation {
            Ok(())
        } else {
            Err(cancelled())
        }
    }
}

pub struct BilibiliAccount {
    http: Arc<dyn HttpFetcher>,
    secure: Arc<dyn SecureStore>,
    clock: Arc<dyn Clock>,
    pub(super) wbi: BilibiliWbiCache,
    state: Mutex<AccountState>,
}

impl BilibiliAccount {
    pub fn new(
        http: Arc<dyn HttpFetcher>,
        secure: Arc<dyn SecureStore>,
        clock: Arc<dyn Clock>,
    ) -> Self {
        Self {
            http,
            secure,
            clock,
            wbi: BilibiliWbiCache::default(),
            state: Mutex::default(),
        }
    }

    pub async fn start_qr_login(&self) -> Result<LiveQrSession, IrisError> {
        let (generation, cancel) = {
            let mut state = self.state.lock();
            state.advance();
            (state.generation, state.activity.clone())
        };
        let value = fetch_json(
            &*self.http,
            web_request(&format!("{QR_API}/generate")),
            &cancel,
        )
        .await?;
        super::check_code(&value)?;
        let url = text(&value["data"]["url"]).ok_or_else(|| protocol("Missing Bilibili QR URL"))?;
        let parsed = url::Url::parse(url).map_err(|_| protocol("Invalid Bilibili QR URL"))?;
        if !allowed_https(&parsed, |host| {
            host == "b23.tv" || host.ends_with(".bilibili.com")
        }) {
            return Err(protocol("Unexpected Bilibili QR URL"));
        }
        let key = text(&value["data"]["qrcode_key"])
            .ok_or_else(|| protocol("Missing Bilibili QR key"))?;
        let mut state = self.state.lock();
        state.check(generation)?;
        let session = LiveQrSession {
            platform: LivePlatform::Bilibili,
            session_id: key.into(),
            qr_url: url.into(),
            expires_at_ms: self.clock.now_ms().saturating_add(QR_TTL_MS as i64),
        };
        state.attempt = Some(Attempt {
            session: session.clone(),
            expires_monotonic_ms: self.clock.monotonic_ms().saturating_add(QR_TTL_MS),
            confirming: false,
        });
        Ok(session)
    }

    pub async fn poll_qr_login(&self, session_id: &str) -> Result<QrLoginStatus, IrisError> {
        let (generation, cancel) = {
            let mut state = self.state.lock();
            let expires = state
                .attempt
                .as_ref()
                .filter(|attempt| attempt.session.session_id == session_id && !attempt.confirming)
                .ok_or_else(cancelled)?
                .expires_monotonic_ms;
            if self.clock.monotonic_ms() >= expires {
                state.advance();
                return Ok(QrLoginStatus::Expired);
            }
            (state.generation, state.activity.clone())
        };
        let mut poll = web_request(&format!("{QR_API}/poll"));
        poll.query.push(("qrcode_key".into(), session_id.into()));
        let response = request(&*self.http, poll, &cancel).await?;
        let value = decode_json(&response)?;
        super::check_code(&value)?;
        let code = i64_value(&value["data"]["code"])
            .ok_or_else(|| protocol("Missing Bilibili QR status"))?;
        if code == 0 {
            let cookie = extract_cookie(&response, text(&value["data"]["url"]))
                .ok_or_else(|| protocol("Bilibili QR response did not include a session"))?;
            return self.confirm_qr(generation, cookie, &cancel).await;
        }
        let mut state = self.state.lock();
        state.check(generation)?;
        let attempt = state.attempt.as_ref().ok_or_else(cancelled)?;
        if attempt.confirming {
            return Err(cancelled());
        }
        if self.clock.monotonic_ms() >= attempt.expires_monotonic_ms || code == 86038 {
            state.advance();
            return Ok(QrLoginStatus::Expired);
        }
        let status = match code {
            86101 => QrLoginStatus::WaitingScan,
            86090 => QrLoginStatus::PendingConfirm,
            _ => {
                state.advance();
                QrLoginStatus::Failed
            }
        };
        Ok(status)
    }

    async fn confirm_qr(
        &self,
        generation: u64,
        cookie: String,
        cancel: &CancellationToken,
    ) -> Result<QrLoginStatus, IrisError> {
        if cookie.is_empty() {
            return Err(protocol("Bilibili QR response did not include a session"));
        }
        {
            let mut state = self.state.lock();
            state.check(generation)?;
            let attempt = state.attempt.as_mut().ok_or_else(cancelled)?;
            if attempt.confirming {
                return Err(cancelled());
            }
            if self.clock.monotonic_ms() >= attempt.expires_monotonic_ms {
                state.advance();
                return Ok(QrLoginStatus::Expired);
            }
            attempt.confirming = true;
        }
        let identity = self.identity(&cookie, cancel).await;
        let mut state = self.state.lock();
        state.check(generation)?;
        state.advance();
        let account = identity?.ok_or_else(|| {
            IrisError::new(
                ErrorCode::UpstreamRejected,
                "Bilibili QR session is unauthenticated",
            )
        })?;
        self.secure.set(SCOPE, SESSION, &cookie)?;
        state.verified = Some(account.clone());
        Ok(QrLoginStatus::Confirmed(account))
    }

    pub fn cancel_qr_login(&self, session_id: &str) -> bool {
        let mut state = self.state.lock();
        if state
            .attempt
            .as_ref()
            .is_none_or(|attempt| attempt.session.session_id != session_id)
        {
            return false;
        }
        state.advance();
        true
    }

    pub async fn verify_session(&self) -> Result<Option<LiveAccountSummary>, IrisError> {
        let (generation, cancel, cookie) = {
            let state = self.state.lock();
            (state.generation, state.activity.clone(), self.raw_cookie()?)
        };
        let Some(cookie) = cookie else {
            return Ok(None);
        };
        let identity = self.identity(&cookie, &cancel).await;
        let mut state = self.state.lock();
        state.check(generation)?;
        let account = match identity {
            Ok(account) => account,
            Err(error) => return state.verified.clone().map(Some).ok_or(error),
        };
        if state
            .attempt
            .as_ref()
            .is_some_and(|attempt| attempt.confirming)
        {
            return Ok(account);
        }
        if account.is_none() {
            self.secure.delete(SCOPE, SESSION)?;
        }
        state.verified = account.clone();
        Ok(account)
    }

    pub fn clear_session(&self) -> Result<(), IrisError> {
        let mut state = self.state.lock();
        state.advance();
        state.verified = None;
        clear_scope(&*self.secure, SCOPE)
    }

    pub(super) fn verified_cookie(&self) -> Result<Option<(String, CancellationToken)>, IrisError> {
        let state = self.state.lock();
        Ok(self
            .raw_cookie()?
            .map(|cookie| (cookie, state.activity.clone())))
    }

    pub(crate) fn raw_cookie(&self) -> Result<Option<String>, IrisError> {
        Ok(self
            .secure
            .get(SCOPE, SESSION)?
            .filter(|cookie| !cookie.is_empty()))
    }

    async fn identity(
        &self,
        cookie: &str,
        cancel: &CancellationToken,
    ) -> Result<Option<LiveAccountSummary>, IrisError> {
        let mut req = web_request(NAV);
        let mut cookie = cookie.to_owned();
        if let Some(visitor) = self.wbi.visitor_cookie(&*self.http, cancel).await {
            cookie.push_str("; ");
            cookie.push_str(&visitor);
        }
        req.headers.insert("Cookie".into(), cookie);
        let value = fetch_json(&*self.http, req, cancel).await?;
        match i64_value(&value["code"]) {
            Some(-101) => return Ok(None),
            Some(0) => (),
            Some(code) => return Err(business_error(code)),
            None => return Err(protocol("Missing Bilibili identity response code")),
        }
        let data = &value["data"];
        match data["isLogin"].as_bool() {
            Some(false) => Ok(None),
            Some(true) => Ok(Some(LiveAccountSummary {
                platform: LivePlatform::Bilibili,
                account_ref: id(&data["mid"])
                    .ok_or_else(|| protocol("Missing Bilibili account ID"))?,
                display_name: text(&data["uname"])
                    .ok_or_else(|| protocol("Missing Bilibili account name"))?
                    .into(),
                authenticated: true,
            })),
            None => Err(protocol("Missing Bilibili identity state")),
        }
    }
}

fn allowed_https(url: &url::Url, allowed_host: impl FnOnce(&str) -> bool) -> bool {
    url.scheme() == "https"
        && url.username().is_empty()
        && url.password().is_none()
        && url.host_str().is_some_and(allowed_host)
}

fn extract_cookie(response: &iris_model::HttpResponse, redirect: Option<&str>) -> Option<String> {
    let mut cookies: BTreeMap<String, String> = response
        .headers
        .get_all("set-cookie")
        .iter()
        .filter_map(|header| {
            let (name, value) = header.to_str().ok()?.split(';').next()?.split_once('=')?;
            valid_cookie(name, value).then(|| (name.into(), value.into()))
        })
        .collect();
    if let Some(url) = redirect
        .and_then(|url| url::Url::parse(url).ok())
        .filter(|url| {
            allowed_https(url, |host| {
                host.ends_with(".bilibili.com") || host.ends_with(".biligame.com")
            })
        })
    {
        for (name, value) in url
            .query()
            .into_iter()
            .flat_map(|query| query.split('&'))
            .filter_map(|pair| pair.split_once('='))
            .filter(|(name, value)| valid_cookie(name, value))
        {
            cookies.entry(name.into()).or_insert_with(|| value.into());
        }
    }
    cookies.get("SESSDATA")?;
    Some(
        cookies
            .into_iter()
            .map(|(name, value)| format!("{name}={value}"))
            .collect::<Vec<_>>()
            .join("; "),
    )
}

fn valid_cookie(name: &str, value: &str) -> bool {
    matches!(
        name,
        "SESSDATA" | "bili_jct" | "DedeUserID" | "DedeUserID__ckMd5" | "sid"
    ) && !value.is_empty()
        && value.len() <= 4096
        && !value
            .bytes()
            .any(|byte| matches!(byte, b'\r' | b'\n' | b'\0' | b';'))
}
