use std::{
    sync::Arc,
    time::{Duration, Instant, SystemTime, UNIX_EPOCH},
};

use async_trait::async_trait;
use iris_model::{CancellationToken, HttpFetcher, HttpMethod, HttpRequest, IrisError};
use md5::{Digest, Md5};
use rquickjs::{Context, Function, Runtime, function::Func};
use serde_json::Value;

use super::{DouyuPlayback, SITE, fetch_json, room_id};
use crate::sites::{DESKTOP_UA, business_error, cancelled, i64_value, protocol};

const DEVICE_ID: &str = "10000000000000000000000000001501";
const SIGNING_LIMIT: Duration = Duration::from_secs(3);

pub struct LiveDouyuPlayback {
    http: Arc<dyn HttpFetcher>,
}

impl LiveDouyuPlayback {
    pub fn new(http: Arc<dyn HttpFetcher>) -> Self {
        Self { http }
    }
}

#[async_trait]
impl DouyuPlayback for LiveDouyuPlayback {
    async fn fetch(
        &self,
        room: &str,
        rate: &str,
        cdn: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<Value, IrisError> {
        let room = room_id(room)?;
        let rate = room_id(if rate.is_empty() { "0" } else { rate })?;
        let mut enc = HttpRequest::get(format!("{SITE}swf_api/homeH5Enc?rids={room}"));
        set_viewer_headers(&mut enc, room);
        let enc = fetch_json(&*self.http, enc, cancel).await?;
        require_success(&enc)?;
        let source = enc["data"][format!("room{room}")]
            .as_str()
            .ok_or_else(|| protocol("Missing Douyu signing script"))?;
        let query = sign(source.to_owned(), room.to_owned(), cancel).await?;
        let cdn: String =
            url::form_urlencoded::byte_serialize(cdn.unwrap_or("").as_bytes()).collect();
        let mut request = HttpRequest::new(
            HttpMethod::Post,
            format!("{SITE}lapi/live/getH5Play/{room}"),
        );
        set_viewer_headers(&mut request, room);
        request.headers.extend([
            (
                "Content-Type".into(),
                "application/x-www-form-urlencoded".into(),
            ),
            ("Origin".into(), "https://www.douyu.com".into()),
        ]);
        request.body = Some(
            format!("{query}&cdn={cdn}&rate={rate}&ver=Douyu_223061205&iar=0&ive=1&hevc=0&fa=0")
                .into(),
        );
        let response = fetch_json(&*self.http, request, cancel).await?;
        require_success(&response)?;
        Ok(response)
    }
}

fn set_viewer_headers(request: &mut HttpRequest, room: &str) {
    request
        .headers
        .insert("Referer".into(), format!("{SITE}{room}"));
    request
        .headers
        .insert("User-Agent".into(), DESKTOP_UA.into());
}

fn require_success(response: &Value) -> Result<(), IrisError> {
    match i64_value(&response["error"]) {
        Some(0) => Ok(()),
        Some(code) => Err(business_error(code)),
        None => Err(protocol("Missing Douyu response status")),
    }
}

async fn sign(
    source: String,
    room: String,
    cancel: &CancellationToken,
) -> Result<String, IrisError> {
    let tt = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_err(|_| protocol("Invalid system time for Douyu signing"))?
        .as_secs()
        .to_string();
    let deadline = Instant::now() + SIGNING_LIMIT;
    let interrupt = cancel.child_token();
    let _stop_signing = interrupt.clone().drop_guard();
    let job = tokio::task::spawn_blocking(move || {
        execute_signer(&source, &room, &tt, interrupt, deadline)
    });
    tokio::select! {
        biased;
        _ = cancel.cancelled() => Err(cancelled()),
        result = tokio::time::timeout_at(deadline.into(), job) => {
            result.map_err(|_| signing_timeout())?
                .map_err(|_| protocol("Douyu signing task failed"))?
        }
    }
}

fn signing_timeout() -> IrisError {
    IrisError::new(iris_model::ErrorCode::Timeout, "Douyu signing timed out").retryable(true)
}

fn execute_signer(
    source: &str,
    room: &str,
    tt: &str,
    cancel: CancellationToken,
    deadline: Instant,
) -> Result<String, IrisError> {
    let runtime = Runtime::new().map_err(|_| protocol("Could not initialize Douyu signer"))?;
    runtime.set_memory_limit(16 * 1024 * 1024);
    runtime.set_max_stack_size(1024 * 1024);
    let interrupt = cancel.clone();
    runtime.set_interrupt_handler(Some(Box::new(move || {
        interrupt.is_cancelled() || Instant::now() >= deadline
    })));
    let context =
        Context::full(&runtime).map_err(|_| protocol("Could not create Douyu signing context"))?;
    let result = context.with(|ctx| -> rquickjs::Result<String> {
        ctx.globals().set(
            "__iris_md5",
            Func::from(|s: String| hex::encode(Md5::digest(s))),
        )?;
        ctx.eval::<(), _>(
            r#"
            var window = {}, document = {};
            var CryptoJS = { MD5: function(s) {
                var h = __iris_md5(String(s));
                return { toString: function() { return h; } };
            } };
        "#,
        )?;
        ctx.eval::<(), _>(source)?;
        let signer: Function = ctx.globals().get("ub98484234")?;
        signer.call((room, DEVICE_ID, tt))
    });
    let query = result.map_err(|_| {
        if cancel.is_cancelled() {
            cancelled()
        } else if Instant::now() >= deadline {
            signing_timeout()
        } else {
            protocol("Douyu signing script failed")
        }
    })?;
    if !(1..=4096).contains(&query.len())
        || !["v", "did", "tt", "sign"].iter().all(|key| {
            url::form_urlencoded::parse(query.as_bytes())
                .any(|(name, value)| name == *key && !value.is_empty())
        })
    {
        return Err(protocol("Invalid Douyu signing response"));
    }
    Ok(query)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn quickjs_calls_ub98484234_with_md5_shim() {
        let source = r#"
            function ub98484234(rid, did, tt) {
                window.room = rid;
                document.time = tt;
                return 'v=' + window.room + '&did=' + did + '&tt=' + document.time
                    + '&sign=' + CryptoJS.MD5('abc').toString();
            }
        "#;
        let query = execute_signer(
            source,
            "42",
            "123",
            CancellationToken::new(),
            Instant::now() + SIGNING_LIMIT,
        )
        .unwrap();
        assert_eq!(
            query,
            format!("v=42&did={DEVICE_ID}&tt=123&sign=900150983cd24fb0d6963f7d28e17f72")
        );
    }
}
