use std::collections::{BTreeMap, HashMap, VecDeque};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

use base64::Engine as _;
use base64::engine::general_purpose::STANDARD as BASE64_STANDARD;
use encoding_rs::GBK;
use iris_model::HeaderEntry;
use iris_net::{
    DEFAULT_RICH_HTTP_MAX_BYTES, HttpErrorKind, HttpFetcher, RichHttpRequest, RichHttpResponse,
    StreamProxyRegistrar,
};
use rquickjs::function::Func;
use rquickjs::promise::PromiseHookType;
use rquickjs::{Array, AsyncRuntime, Ctx, Exception, Object, Promise, Result as JsResult, Value};
use tokio::sync::oneshot;
use tokio_util::sync::CancellationToken;

use super::source_pack_host_ext::{
    extract_body_from_js, extract_headers_from_js, install_crypto_namespace,
    install_html_namespace, install_proxy_and_log,
};
use crate::source_pack::SourcePackHostConfig;

const MAX_PROMISE_TRACK_ENTRIES: usize = 4096;

#[derive(Default)]
struct RpcCancelTracker {
    current_stack: Vec<Option<CancellationToken>>,
    promise_tokens: HashMap<usize, CancellationToken>,
    promise_order: VecDeque<usize>,
}

impl RpcCancelTracker {
    fn current(&self) -> Option<CancellationToken> {
        self.current_stack.last().cloned().flatten()
    }

    fn insert_promise(&mut self, key: usize, token: CancellationToken) {
        if !self.promise_tokens.contains_key(&key) {
            if self.promise_order.len() >= MAX_PROMISE_TRACK_ENTRIES {
                if let Some(evicted) = self.promise_order.pop_front() {
                    self.promise_tokens.remove(&evicted);
                }
            }
            self.promise_order.push_back(key);
        }
        self.promise_tokens.insert(key, token);
    }
}

pub(crate) struct RpcCancelGuard {
    state: Arc<HostState>,
}

impl Drop for RpcCancelGuard {
    fn drop(&mut self) {
        if let Ok(mut guard) = self.state.rpc_context.lock() {
            guard.current_stack.pop();
        }
    }
}

pub(crate) struct HostState {
    pub(crate) fetcher: Arc<dyn HttpFetcher>,
    pub(crate) stream_proxy: Arc<dyn StreamProxyRegistrar>,
    pub(crate) host_version: String,
    pub(crate) platform: String,
    pub(crate) default_http_timeout_ms: u64,
    next_req_id: AtomicU64,
    active_http_tokens: Mutex<HashMap<String, Vec<(u64, CancellationToken)>>>,
    pub(crate) active_timers: Arc<Mutex<HashMap<u64, CancellationToken>>>,
    rpc_context: Mutex<RpcCancelTracker>,
}

impl HostState {
    pub(crate) fn new(
        config: &SourcePackHostConfig,
        fetcher: Arc<dyn HttpFetcher>,
        stream_proxy: Arc<dyn StreamProxyRegistrar>,
    ) -> Self {
        Self {
            fetcher,
            stream_proxy,
            host_version: config.host_version.clone(),
            platform: config.platform.clone(),
            default_http_timeout_ms: config.default_http_timeout_ms,
            next_req_id: AtomicU64::new(1),
            active_http_tokens: Mutex::new(HashMap::new()),
            active_timers: Arc::new(Mutex::new(HashMap::new())),
            rpc_context: Mutex::new(RpcCancelTracker::default()),
        }
    }

    pub(crate) fn enter_rpc(self: &Arc<Self>, cancel: Option<CancellationToken>) -> RpcCancelGuard {
        if let Ok(mut guard) = self.rpc_context.lock() {
            guard.current_stack.push(cancel);
        }
        RpcCancelGuard {
            state: Arc::clone(self),
        }
    }

    fn current_rpc_cancel(&self) -> Option<CancellationToken> {
        self.rpc_context.lock().ok().and_then(|g| g.current())
    }

    fn register_http_token(&self, token_name: &str, cancel: CancellationToken) -> u64 {
        let id = self.next_req_id.fetch_add(1, Ordering::Relaxed);
        if let Ok(mut guard) = self.active_http_tokens.lock() {
            guard
                .entry(token_name.to_string())
                .or_default()
                .push((id, cancel));
        }
        id
    }

    fn unregister_http_token(&self, token_name: Option<&str>, req_id: u64) {
        let Some(name) = token_name else {
            return;
        };
        if let Ok(mut guard) = self.active_http_tokens.lock() {
            if let Some(list) = guard.get_mut(name) {
                list.retain(|(id, _)| *id != req_id);
                if list.is_empty() {
                    guard.remove(name);
                }
            }
        }
    }

    pub(crate) fn cancel_http_token(&self, token_name: &str) {
        let trimmed = token_name.trim();
        if trimmed.is_empty() {
            return;
        }
        let entries = self
            .active_http_tokens
            .lock()
            .ok()
            .and_then(|mut guard| guard.remove(trimmed));
        if let Some(list) = entries {
            for (_, cancel) in list {
                cancel.cancel();
            }
        }
    }
}

pub(crate) async fn install_promise_hook(rt: &AsyncRuntime, state: Arc<HostState>) {
    rt.set_promise_hook(Some(Box::new(move |_ctx, kind, promise, parent| {
        let Ok(mut tracker) = state.rpc_context.lock() else {
            return;
        };
        let Some(pkey) = js_object_key(&promise) else {
            return;
        };
        match kind {
            PromiseHookType::Init => {
                let inherited = js_object_key(&parent)
                    .and_then(|parent_key| tracker.promise_tokens.get(&parent_key).cloned())
                    .or_else(|| tracker.current());
                if let Some(tok) = inherited {
                    tracker.insert_promise(pkey, tok);
                }
            }
            PromiseHookType::Before => {
                let tok = tracker.promise_tokens.get(&pkey).cloned();
                tracker.current_stack.push(tok);
            }
            PromiseHookType::After => {
                tracker.current_stack.pop();
            }
            PromiseHookType::Resolve => {}
        }
    })))
    .await;
}

fn js_object_key(val: &Value<'_>) -> Option<usize> {
    if !val.is_object() {
        return None;
    }
    let ptr = unsafe { rquickjs::qjs::JS_VALUE_GET_PTR(val.as_raw()) };
    if ptr.is_null() {
        None
    } else {
        Some(ptr as usize)
    }
}

pub(crate) fn install_iris_host<'js>(ctx: &Ctx<'js>, state: &Arc<HostState>) -> JsResult<()> {
    let iris_host = Object::new(ctx.clone())?;
    iris_host.set("apiVersion", 1i32)?;
    iris_host.set("hostVersion", state.host_version.as_str())?;
    iris_host.set("platform", state.platform.as_str())?;

    install_http_methods(ctx, &iris_host, state)?;
    install_crypto_namespace(ctx, &iris_host)?;
    install_html_namespace(ctx, &iris_host)?;
    install_proxy_and_log(ctx, &iris_host, state)?;

    ctx.globals().set("irisHost", iris_host)?;
    Ok(())
}

fn install_http_methods<'js>(
    _ctx: &Ctx<'js>,
    iris_host: &Object<'js>,
    state: &Arc<HostState>,
) -> JsResult<()> {
    let state_http = Arc::clone(state);
    iris_host.set(
        "http",
        Func::from(move |ctx: Ctx<'js>, req: Value<'js>| -> JsResult<Promise<'js>> {
            let parsed = parse_http_request(&ctx, req, state_http.default_http_timeout_ms)?;
            let http_cancel = state_http
                .current_rpc_cancel()
                .map(|c| c.child_token())
                .unwrap_or_default();
            let reg_id = parsed
                .cancel_token
                .as_deref()
                .map(|name| state_http.register_http_token(name, http_cancel.clone()))
                .unwrap_or(0);

            let fetcher = Arc::clone(&state_http.fetcher);
            let state_done = Arc::clone(&state_http);
            let cancel_name = parsed.cancel_token.clone();
            let rich_req = parsed.rich_req;
            let url_copy = rich_req.url.clone();

            let (tx, rx) = oneshot::channel();
            tokio::spawn(async move {
                let resp = tokio::select! {
                    _ = http_cancel.cancelled() => RichHttpResponse {
                        status: 0,
                        url: url_copy,
                        headers: Vec::new(),
                        set_cookies: Vec::new(),
                        body: Vec::new(),
                        truncated: false,
                        error_kind: Some(HttpErrorKind::Cancelled),
                        error_message: Some("request cancelled".to_string()),
                    },
                    r = fetcher.send_rich_request(rich_req, http_cancel.clone()) => r,
                };
                state_done.unregister_http_token(cancel_name.as_deref(), reg_id);
                let _ = tx.send(resp);
            });

            let response_type = parsed.response_type;
            let charset = parsed.charset;
            let fallback_url = parsed.fallback_url;
            Promise::wrap_future(&ctx.clone(), async move {
                let resp = rx.await.unwrap_or_else(|_| RichHttpResponse {
                    status: 0,
                    url: fallback_url,
                    headers: Vec::new(),
                    set_cookies: Vec::new(),
                    body: Vec::new(),
                    truncated: false,
                    error_kind: Some(HttpErrorKind::Unknown),
                    error_message: Some("http worker dropped".to_string()),
                });
                Ok::<_, rquickjs::Error>(JsHttpResponsePayload {
                    resp,
                    response_type,
                    charset,
                })
            })
        }),
    )?;

    let state_cancel = Arc::clone(state);
    iris_host.set(
        "cancel",
        Func::from(move |token: String| {
            state_cancel.cancel_http_token(&token);
        }),
    )?;
    Ok(())
}

struct ParsedHttpRequest {
    rich_req: RichHttpRequest,
    response_type: ResponseType,
    charset: CharsetMode,
    cancel_token: Option<String>,
    fallback_url: String,
}

#[derive(Clone, Copy)]
enum ResponseType {
    Text,
    Base64,
}

#[derive(Clone, Copy)]
enum CharsetMode {
    Auto,
    Utf8,
    Gbk,
}

struct JsHttpResponsePayload {
    resp: RichHttpResponse,
    response_type: ResponseType,
    charset: CharsetMode,
}

impl<'js> rquickjs::IntoJs<'js> for JsHttpResponsePayload {
    fn into_js(self, ctx: &Ctx<'js>) -> JsResult<Value<'js>> {
        let obj = Object::new(ctx.clone())?;
        obj.set("status", self.resp.status)?;
        obj.set("url", self.resp.url.as_str())?;

        let headers_obj = Object::new(ctx.clone())?;
        let mut folded: BTreeMap<String, String> = BTreeMap::new();
        for entry in &self.resp.headers {
            let key = entry.name.to_ascii_lowercase();
            folded
                .entry(key)
                .and_modify(|existing| {
                    existing.push_str(", ");
                    existing.push_str(&entry.value);
                })
                .or_insert_with(|| entry.value.clone());
        }
        for (k, v) in folded {
            headers_obj.set(k.as_str(), v.as_str())?;
        }
        obj.set("headers", headers_obj)?;

        let cookies_arr = Array::new(ctx.clone())?;
        for (idx, c) in self.resp.set_cookies.iter().enumerate() {
            cookies_arr.set(idx, c.as_str())?;
        }
        obj.set("setCookies", cookies_arr)?;

        let body_str = match self.response_type {
            ResponseType::Base64 => BASE64_STANDARD.encode(&self.resp.body),
            ResponseType::Text => decode_http_body(&self.resp.body, &self.resp.headers, self.charset),
        };
        obj.set("body", body_str)?;
        obj.set("truncated", self.resp.truncated)?;

        if let Some(kind) = self.resp.error_kind {
            obj.set("errorType", kind.as_str())?;
        }
        if let Some(msg) = &self.resp.error_message {
            obj.set("errorMessage", msg.as_str())?;
        }

        Ok(obj.into_value())
    }
}

fn decode_http_body(body: &[u8], headers: &[HeaderEntry], charset: CharsetMode) -> String {
    match charset {
        CharsetMode::Gbk => GBK.decode(body).0.into_owned(),
        CharsetMode::Utf8 => String::from_utf8_lossy(body).into_owned(),
        CharsetMode::Auto => {
            if let Some(ct_charset) = detect_charset_from_headers(headers) {
                if ct_charset.contains("gbk")
                    || ct_charset.contains("gb2312")
                    || ct_charset.contains("gb18030")
                {
                    return GBK.decode(body).0.into_owned();
                }
                if ct_charset.contains("utf-8") || ct_charset.contains("utf8") {
                    return String::from_utf8_lossy(body).into_owned();
                }
            }
            match std::str::from_utf8(body) {
                Ok(valid) => valid.to_string(),
                Err(_) => GBK.decode(body).0.into_owned(),
            }
        }
    }
}

fn detect_charset_from_headers(headers: &[HeaderEntry]) -> Option<String> {
    let ct = headers
        .iter()
        .find(|h| h.name.eq_ignore_ascii_case("content-type"))?
        .value
        .to_ascii_lowercase();
    let idx = ct.find("charset=")?;
    let raw = ct[idx + 8..].trim();
    let token = raw
        .split(';')
        .next()
        .unwrap_or("")
        .trim()
        .trim_matches('"')
        .trim_matches('\'');
    (!token.is_empty()).then(|| token.to_string())
}

fn parse_http_request<'js>(
    ctx: &Ctx<'js>,
    val: Value<'js>,
    default_timeout_ms: u64,
) -> JsResult<ParsedHttpRequest> {
    let Some(obj) = val.as_object() else {
        return Err(Exception::throw_type(
            ctx,
            "irisHost.http(req) expects an object",
        ));
    };

    let url: String = obj
        .get("url")
        .map_err(|_| Exception::throw_type(ctx, "irisHost.http req.url must be a string"))?;
    let method = obj
        .get::<_, Option<String>>("method")
        .ok()
        .flatten()
        .map(|m| m.trim().to_ascii_uppercase())
        .filter(|m| !m.is_empty())
        .unwrap_or_else(|| "GET".to_string());

    let headers = extract_headers_from_js(obj.get::<_, Value>("headers").ok());
    let body = extract_body_from_js(ctx, obj.get::<_, Value>("body").ok())?;

    let timeout_ms = obj
        .get::<_, Option<f64>>("timeoutMs")
        .ok()
        .flatten()
        .filter(|v| v.is_finite() && *v > 0.0)
        .map(|v| v as u64)
        .unwrap_or(default_timeout_ms)
        .clamp(1_000, 30_000);

    let follow_redirects = obj
        .get::<_, Option<bool>>("followRedirect")
        .ok()
        .flatten()
        .unwrap_or(true);

    let response_type = match obj
        .get::<_, Option<String>>("responseType")
        .ok()
        .flatten()
        .as_deref()
        .map(str::trim)
    {
        Some(s) if s.eq_ignore_ascii_case("base64") => ResponseType::Base64,
        _ => ResponseType::Text,
    };

    let charset = match obj
        .get::<_, Option<String>>("charset")
        .ok()
        .flatten()
        .as_deref()
        .map(str::trim)
    {
        Some(s) if s.eq_ignore_ascii_case("gbk") => CharsetMode::Gbk,
        Some(s) if s.eq_ignore_ascii_case("utf-8") || s.eq_ignore_ascii_case("utf8") => {
            CharsetMode::Utf8
        }
        _ => CharsetMode::Auto,
    };

    let cancel_token = obj
        .get::<_, Option<String>>("cancelToken")
        .ok()
        .flatten()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());

    let fallback_url = url.clone();
    Ok(ParsedHttpRequest {
        rich_req: RichHttpRequest {
            method,
            url,
            headers,
            body,
            follow_redirects,
            timeout_ms: Some(timeout_ms),
            max_bytes: Some(DEFAULT_RICH_HTTP_MAX_BYTES),
        },
        response_type,
        charset,
        cancel_token,
        fallback_url,
    })
}
