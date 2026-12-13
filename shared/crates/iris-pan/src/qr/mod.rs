//! Native QR challenges. Provider tickets and credentials stay out of the local session reference.

mod aliyun_p115;
mod baidu;
mod guangya;
mod http;
mod p189;
mod quark_uc;
mod sha1;

#[cfg(test)]
mod tests;

use std::{
    collections::HashMap,
    sync::Arc,
    time::{Duration, Instant},
};

use iris_model::{CancellationToken, ErrorCode, HttpFetcher, IrisError, PanId};
use parking_lot::Mutex;
use uuid::Uuid;

use crate::{
    auth::{AuthChallenge, ProviderProgress, ProviderStart},
    credentials::CredentialFields,
};

const SESSION_TTL: Duration = Duration::from_secs(180);
const DEVICE_SESSION_TTL: Duration = Duration::from_secs(300);
const MAX_SESSIONS: usize = 32;
const RETRY: Option<Duration> = Some(Duration::from_secs(2));

pub struct PanQrService {
    http: Arc<dyn HttpFetcher>,
    sessions: Mutex<HashMap<String, QrSessionState>>,
}

struct QrSessionState {
    pan: PanId,
    expires_at: Instant,
    cancel: CancellationToken,
    data: QrSession,
}

#[derive(Clone)]
enum QrSession {
    Cas {
        token: String,
        request_id: String,
    },
    Aliyun {
        t: String,
        ck: String,
    },
    Baidu {
        sign: String,
        gid: String,
        cookies: http::CookieJar,
    },
    P115 {
        uid: String,
        time: String,
        sign: String,
    },
    P189 {
        uuid: String,
    },
    Guangya {
        device_code: String,
        interval_secs: u64,
    },
}

impl PanQrService {
    pub fn new(http: Arc<dyn HttpFetcher>) -> Self {
        Self {
            http,
            sessions: Mutex::default(),
        }
    }

    pub async fn start(
        &self,
        pan: PanId,
        cancel: CancellationToken,
    ) -> Result<ProviderStart, IrisError> {
        check_cancel(&cancel)?;
        self.reserve_check(&mut self.sessions.lock())?;
        let http = self.http.as_ref();
        let (scan_url, data) = match pan {
            PanId::Quark | PanId::Uc => quark_uc::start(http, pan, &cancel).await?,
            PanId::Aliyun => aliyun_p115::start_aliyun(http, &cancel).await?,
            PanId::Baidu => baidu::start(http, &cancel).await?,
            PanId::P115 => aliyun_p115::start_115(http, &cancel).await?,
            PanId::P189 => p189::start(http, &cancel).await?,
            _ => {
                return Err(IrisError::new(
                    ErrorCode::NotConfigured,
                    "该网盘暂不支持扫码登录",
                ));
            }
        };
        self.store_session(
            pan,
            cancel,
            data,
            AuthChallenge::Qr { scan_url },
            SESSION_TTL,
        )
    }

    pub async fn start_device(
        &self,
        pan: PanId,
        cancel: CancellationToken,
    ) -> Result<ProviderStart, IrisError> {
        check_cancel(&cancel)?;
        if pan != PanId::Guangya {
            return Err(IrisError::new(
                ErrorCode::NotConfigured,
                "该网盘暂不支持设备码登录",
            ));
        }
        self.reserve_check(&mut self.sessions.lock())?;
        let (verification_uri, user_code, device_code) =
            guangya::start(self.http.as_ref(), &cancel).await?;
        self.store_session(
            pan,
            cancel,
            QrSession::Guangya {
                device_code,
                interval_secs: guangya::INITIAL_INTERVAL_SECS,
            },
            AuthChallenge::Device {
                verification_uri,
                user_code,
            },
            DEVICE_SESSION_TTL,
        )
    }

    fn store_session(
        &self,
        pan: PanId,
        cancel: CancellationToken,
        data: QrSession,
        challenge: AuthChallenge,
        expires_in: Duration,
    ) -> Result<ProviderStart, IrisError> {
        check_cancel(&cancel)?;
        let session_ref = Uuid::new_v4().to_string();
        let mut sessions = self.sessions.lock();
        self.reserve_check(&mut sessions)?;
        sessions.insert(
            session_ref.clone(),
            QrSessionState {
                pan,
                expires_at: Instant::now() + expires_in,
                cancel,
                data,
            },
        );
        Ok(ProviderStart {
            challenge,
            session_ref,
            callback: None,
            issuer: None,
            expires_in,
        })
    }

    pub async fn poll(
        &self,
        pan: PanId,
        session_ref: &str,
        cancel: CancellationToken,
    ) -> Result<ProviderProgress, IrisError> {
        check_cancel(&cancel)?;
        let data = {
            let mut sessions = self.sessions.lock();
            prune(&mut sessions);
            let Some(session) = sessions.get(session_ref) else {
                return Ok(ProviderProgress::Expired);
            };
            if session.pan != pan {
                return Err(IrisError::invalid_input("扫码会话与网盘不匹配"));
            }
            session.data.clone()
        };
        let http = self.http.as_ref();
        let mut progress = match data {
            QrSession::Cas { token, request_id } => {
                quark_uc::poll(http, pan, &token, &request_id, &cancel).await?
            }
            QrSession::Aliyun { t, ck } => aliyun_p115::poll_aliyun(http, &t, &ck, &cancel).await?,
            QrSession::Baidu { sign, gid, cookies } => {
                baidu::poll(http, &sign, &gid, cookies, &cancel).await?
            }
            QrSession::P115 { uid, time, sign } => {
                aliyun_p115::poll_115(http, &uid, &time, &sign, &cancel).await?
            }
            QrSession::P189 { uuid } => p189::poll(http, &uuid, &cancel).await?,
            QrSession::Guangya {
                device_code,
                interval_secs,
            } => guangya::poll(http, &device_code, interval_secs, &cancel).await?,
        };
        check_cancel(&cancel)?;
        let mut sessions = self.sessions.lock();
        prune(&mut sessions);
        let Some(session) = sessions.get_mut(session_ref) else {
            return Ok(ProviderProgress::Expired);
        };
        if let (
            QrSession::Guangya { interval_secs, .. },
            ProviderProgress::Pending {
                retry_after: Some(retry),
            },
        ) = (&mut session.data, &mut progress)
        {
            *interval_secs = (*interval_secs).max(retry.as_secs());
            *retry = Duration::from_secs(*interval_secs);
        }
        if matches!(
            progress,
            ProviderProgress::Expired
                | ProviderProgress::Cancelled
                | ProviderProgress::Confirmed(_)
        ) {
            sessions.remove(session_ref);
        }
        Ok(progress)
    }

    fn reserve_check(
        &self,
        sessions: &mut HashMap<String, QrSessionState>,
    ) -> Result<(), IrisError> {
        prune(sessions);
        if sessions.len() >= MAX_SESSIONS {
            return Err(
                IrisError::new(ErrorCode::RateLimited, "同时进行的网盘扫码会话过多")
                    .retryable(true),
            );
        }
        Ok(())
    }
}

fn prune(sessions: &mut HashMap<String, QrSessionState>) {
    let now = Instant::now();
    sessions.retain(|_, session| now < session.expires_at && !session.cancel.is_cancelled());
}

fn check_cancel(cancel: &CancellationToken) -> Result<(), IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::new(ErrorCode::Cancelled, "网盘扫码请求已取消"));
    }
    Ok(())
}

fn pending() -> ProviderProgress {
    ProviderProgress::Pending { retry_after: RETRY }
}

fn scanned() -> ProviderProgress {
    ProviderProgress::Scanned { retry_after: RETRY }
}

fn confirmed(key: &str, value: String) -> ProviderProgress {
    ProviderProgress::Confirmed(CredentialFields::from([(key.into(), value)]))
}
