use std::{cell::RefCell, collections::HashMap, future::Future, rc::Rc,
    sync::{Arc, Weak}, time::{Duration, Instant}};

use base64::{Engine, engine::general_purpose::STANDARD};
use iris_model::{CancellationToken, ErrorCode, HttpFetcher, HttpHeaders, HttpRequest,
    HttpResponse, MediaFormatHint, PanId, ProxyStreamKind, ProxyStreamSpec, ShareResolveOutcome};
use parking_lot::Mutex;
use rquickjs::{ArrayBuffer, AsyncRuntime, Ctx, Exception, Function, IntoJs, Object, Promise, TypedArray,
    Value as JsValue, function::{Func, Opt}, promise::PromiseHookType};
use scraper::{ElementRef, Html, Selector};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use tokio::runtime::Handle;

use crate::{crypto, prelude::install_prelude_natives,
    runtime::{PanHost, PanResolveRequest, RpcContext, RuntimeHost}};

#[cfg(test)]
mod tests;

const MAX_HTTP_BODY: usize = 8 * 1024 * 1024;
type TimerMap = Arc<Mutex<HashMap<u64, CancellationToken>>>;
type HttpTokens = Arc<Mutex<HashMap<String, Vec<CancellationToken>>>>;

#[derive(Default)]
pub(super) struct RpcContextTracker {
    stack: RefCell<Vec<Option<Arc<RpcContext>>>>,
    promises: RefCell<HashMap<usize, Weak<RpcContext>>>,
}

impl RpcContextTracker {
    fn current(&self) -> Option<Arc<RpcContext>> {
        self.stack.borrow().last().cloned().flatten()
    }

    pub(super) fn run<T>(&self, rpc: Arc<RpcContext>, run: impl FnOnce() -> T) -> T {
        self.stack.borrow_mut().push(Some(rpc));
        let result = run();
        self.stack.borrow_mut().pop();
        result
    }
}

pub(super) async fn install_promise_hook(rt: &AsyncRuntime, tracker: Rc<RpcContextTracker>) {
    let contexts = tracker.clone();
    rt.set_interrupt_handler(Some(Box::new(move || contexts.current().is_some_and(|rpc| {
        rpc.cancel.is_cancelled() || Instant::now() >= rpc.deadline
    })))).await;
    rt.set_promise_hook(Some(Box::new(move |_, kind, promise, parent| {
        let key = |value: &JsValue<'_>| unsafe { rquickjs::qjs::JS_VALUE_GET_PTR(value.as_raw()) as usize };
        let mut promises = tracker.promises.borrow_mut();
        match kind {
            PromiseHookType::Init => {
                let inherited = tracker.current().map(|rpc| Arc::downgrade(&rpc)).or_else(|| {
                    parent.is_object().then(|| promises.get(&key(&parent)).cloned()).flatten()
                });
                promises.remove(&key(&promise));
                if let Some(rpc) = inherited {
                    if promises.len() >= 32_768 { promises.retain(|_, rpc| rpc.strong_count() > 0); }
                    if promises.len() < 32_768 { promises.insert(key(&promise), rpc); }
                }
            }
            PromiseHookType::Before => {
                let rpc = tracker.current().or_else(|| promises.get(&key(&promise)).and_then(Weak::upgrade));
                tracker.stack.borrow_mut().push(rpc);
            }
            PromiseHookType::After => { tracker.stack.borrow_mut().pop(); }
            PromiseHookType::Resolve => {}
        }
    }))).await;
}

pub(super) fn drain_jobs(ctx: &Ctx<'_>) {
    while ctx.execute_pending_job() {}
}

pub(super) fn install<'js>(ctx: &Ctx<'js>, host: RuntimeHost, handle: Handle,
    tracker: Rc<RpcContextTracker>) -> rquickjs::Result<()> {
    let timers = TimerMap::default();
    install_prelude_natives(ctx, handle.clone(), &timers)?;
    let globals = ctx.globals();
    let timer: Function = globals.get("__irisNativeTimerWait")?;
    let wrap: Function = ctx.eval("(native, scoped) => (id, delay) => scoped(native, id, delay)")?;
    let scope = tracker.clone();
    let scoped = Func::from(move |ctx: Ctx<'js>, timer: Function<'js>, id: u64, delay: f64| {
        let rpc = current(&ctx, &scope)?;
        let timer: Promise = timer.call((id, delay))?;
        let timers = timers.clone();
        let cancel = rpc.cancel.clone();
        let deadline = rpc.deadline;
        scoped_promise(&ctx, scope.clone(), rpc, async move {
            let fired = tokio::select! {
                biased;
                _ = cancel.cancelled() => false,
                _ = tokio::time::sleep_until(deadline.into()) => false,
                fired = timer.into_future::<bool>() => fired.unwrap_or(false),
            };
            if let Some(token) = timers.lock().remove(&id) { token.cancel(); }
            Ok(fired)
        })
    });
    globals.set("__irisNativeTimerWait", wrap.call::<_, Function>((timer, scoped))?)?;
    let bridge = Object::new(ctx.clone())?;
    install_http(&bridge, host.http, &handle, &tracker)?;
    install_pan_credentials(&bridge, host.pan.clone())?;
    install_media(&bridge, host.proxy, host.pan, handle, tracker)?;
    bridge.set("crypto", crypto_namespace(ctx)?)?;
    bridge.set("select", Func::from(select))?;
    bridge.set("log", Func::from(log))?;
    let setup: Function = ctx.eval(r#"(bridge, version, platform) => {
        const parse = JSON.parse, stringify = JSON.stringify;
        const http = async ({body, ...options}) => parse(await bridge.http(stringify(options), body));
        const registerProxyStream = async options => bridge.proxy(stringify(options));
        const resolveShare = async request => parse(await bridge.pan(stringify(request)));
        const crypto = Object.freeze({...bridge.crypto,
            aesEncrypt: options => bridge.crypto.aesEncrypt(stringify(options)),
            aesDecrypt: options => bridge.crypto.aesDecrypt(stringify(options))});
        const html = Object.freeze({
            select: (html, selector) => parse(bridge.select(html, stringify([selector])))[0],
            selectOne: (html, selector) => parse(bridge.select(html, stringify([selector]), true))[0][0] ?? null,
            selectBatch: (html, selectors) => parse(bridge.select(html, stringify(selectors)))
        });
        Object.defineProperty(globalThis, "irisHost", {
            value: Object.freeze({apiVersion: 1, version, hostVersion: version, platform,
                log: bridge.log, http, cancel: bridge.cancel, crypto, html, registerProxyStream,
                getPanCreds: pan => parse(bridge.getPanCreds(pan)),
                savePanCreds: (pan, fields) => bridge.savePanCreds(pan, stringify(fields)),
                pan: Object.freeze({resolveShare})}), enumerable: true
        });
    }"#)?;
    setup.call((bridge, host.version, host.platform.as_str()))
}

fn current(ctx: &Ctx<'_>, tracker: &RpcContextTracker) -> rquickjs::Result<Arc<RpcContext>> {
    tracker.current().ok_or_else(|| Exception::throw_message(ctx, "源包操作已结束"))
}

// QuickJS omits hooks for native await. Settle the public promise and drain its
// reactions in one scoped turn, before the driver can settle another host call.
fn scoped_promise<'js, T: IntoJs<'js> + 'js>(ctx: &Ctx<'js>, tracker: Rc<RpcContextTracker>,
    rpc: Arc<RpcContext>, job: impl Future<Output = Result<T, &'static str>> + 'js,
) -> rquickjs::Result<Promise<'js>> {
    let (promise, resolve, reject) = ctx.promise()?;
    let ctx = ctx.clone();
    Promise::wrap_future(&ctx.clone(), async move {
        let result = job.await;
        tracker.run(rpc, || {
            let settlement = match result {
                Ok(value) => resolve.call::<_, ()>((value,)),
                Err(message) => reject.call::<_, ()>((message,)),
            };
            if matches!(settlement, Err(rquickjs::Error::Exception)) { ctx.catch(); }
            drain_jobs(&ctx);
        });
    })?;
    Ok(promise)
}

fn install_http<'js>(bridge: &Object<'js>, fetcher: Option<Arc<dyn HttpFetcher>>, handle: &Handle,
    tracker: &Rc<RpcContextTracker>) -> rquickjs::Result<()> {
    let tokens = HttpTokens::default();
    let named = tokens.clone();
    bridge.set("cancel", Func::from(move |name: String| {
        if let Some(requests) = named.lock().remove(&name) {
            for cancel in requests { cancel.cancel(); }
        }
    }))?;
    let (handle, tracker) = (handle.clone(), tracker.clone());
    bridge.set("http", Func::from(move |ctx: Ctx<'js>, raw: String, body: JsValue<'js>| {
        let options: HttpOptions = parse(&ctx, &raw)?;
        let body = request_body(&ctx, body)?;
        let rpc = current(&ctx, &tracker)?;
        let cancel = rpc.cancel.child_token();
        let deadline = (Instant::now() + Duration::from_millis(options.timeout_ms.unwrap_or(15_000).clamp(1, 30_000)))
            .min(rpc.deadline);
        let tokens = tokens.clone();
        if let Some(name) = &options.cancel_token {
            tokens.lock().entry(name.clone()).or_default().push(cancel.clone());
        }
        let fetcher = fetcher.clone();
        let job = handle.spawn(async move {
            let _guard = cancel.clone().drop_guard();
            let response = options.send(fetcher, body, &cancel, deadline).await;
            cancel.cancel();
            if let Some(name) = &options.cancel_token {
                let mut tokens = tokens.lock();
                if let Some(list) = tokens.get_mut(name) {
                    list.retain(|token| !token.is_cancelled());
                    if list.is_empty() { tokens.remove(name); }
                }
            }
            response.to_string()
        });
        scoped_promise(&ctx, tracker.clone(), rpc, async { job.await.map_err(|_| "网络请求失败") })
    }))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct HttpOptions {
    url: String,
    method: Option<String>,
    headers: Option<HttpHeaders>,
    timeout_ms: Option<u64>,
    charset: Option<String>,
    response_type: Option<String>,
    follow_redirect: Option<bool>,
    cancel_token: Option<String>,
}

impl HttpOptions {
    fn request(&self, body: Option<Vec<u8>>) -> Option<HttpRequest> {
        let method = self.method.as_deref().unwrap_or("GET").to_ascii_uppercase();
        let mut request = HttpRequest::new(serde_json::from_value(Value::String(method)).ok()?, &self.url);
        let resolved = request.resolved_url().ok()?;
        request.redirect_allowed_domains = redirect_allowed_domains(&resolved, false);
        request.max_body_bytes = Some(MAX_HTTP_BODY);
        request.headers = self.headers.clone().unwrap_or_default();
        request.body = body.map(Into::into);
        request.follow_redirects = self.follow_redirect.unwrap_or(true);
        Some(request)
    }

    async fn send(&self, fetcher: Option<Arc<dyn HttpFetcher>>, body: Option<Vec<u8>>,
        cancel: &CancellationToken, deadline: Instant) -> Value {
        let error = |kind| json!({"status":0,"headers":{},"body":"","setCookies":[],
            "url":self.url,"finalUrl":self.url,"truncated":false,"errorType":kind});
        let Some(fetcher) = fetcher else { return error("unavailable"); };
        let Some(mut request) = self.request(body) else { return error("invalid_url"); };
        request.cancel = cancel.clone();
        request.timeout = Some(deadline.saturating_duration_since(Instant::now()));
        tokio::select! {
            biased;
            _ = cancel.cancelled() => error("cancelled"),
            _ = tokio::time::sleep_until(deadline.into()) => error("timeout"),
            result = fetcher.send(request) => match result {
                Ok(response) => self.response(response),
                Err(failure) => error(match failure.code {
                    ErrorCode::Cancelled => "cancelled", ErrorCode::Timeout => "timeout",
                    ErrorCode::InvalidInput => "invalid_url", _ => "network",
                }),
            },
        }
    }

    fn response(&self, response: HttpResponse) -> Value {
        let mut headers = HttpHeaders::new();
        let mut set_cookies = Vec::new();
        for (name, value) in &response.headers {
            let Ok(text) = value.to_str() else { continue };
            if name.as_str() == "set-cookie" {
                set_cookies.push(text);
                continue;
            }
            headers.entry(name.as_str().to_ascii_lowercase()).and_modify(|old| {
                old.push_str(", "); old.push_str(text);
            }).or_insert_with(|| text.to_owned());
        }
        let truncated = response.truncated || response.body.len() > MAX_HTTP_BODY;
        let bytes = &response.body[..response.body.len().min(MAX_HTTP_BODY)];
        let body = if self.response_type.as_deref() == Some("base64") {
            STANDARD.encode(bytes)
        } else {
            self.decode(bytes, headers.get("content-type").map(String::as_str))
        };
        let final_url = response.final_url.as_deref().unwrap_or(&self.url);
        json!({"status":response.status,"headers":headers,"body":body,"setCookies":set_cookies,
            "url":final_url,"finalUrl":final_url,"truncated":truncated})
    }

    fn decode(&self, bytes: &[u8], content_type: Option<&str>) -> String {
        let declared = content_type.and_then(|header| header.split(';').skip(1).find_map(|part| {
            let (key, value) = part.split_once('=')?;
            key.trim().eq_ignore_ascii_case("charset").then(|| value.trim().trim_matches(['"', '\'']))
        }));
        let label = self.charset.as_deref().filter(|s| !s.eq_ignore_ascii_case("auto")).or(declared);
        if let Some(encoding) = label.and_then(|label| encoding_rs::Encoding::for_label(label.as_bytes())) {
            return encoding.decode(bytes).0.into_owned();
        }
        std::str::from_utf8(bytes).map(str::to_owned)
            .unwrap_or_else(|_| encoding_rs::GBK.decode(bytes).0.into_owned())
    }
}

fn request_body<'js>(ctx: &Ctx<'js>, body: JsValue<'js>) -> rquickjs::Result<Option<Vec<u8>>> {
    if body.is_null() || body.is_undefined() { return Ok(None); }
    if let Some(text) = body.as_string() { return Ok(Some(text.to_string()?.into_bytes())); }
    // Copy the byte slice immediately without invoking any JS that could detach the backing buffer.
    let bytes = if let Some(array) = TypedArray::<u8>::from_value(body.clone()).ok() {
        unsafe { array.as_bytes().map(<[u8]>::to_vec) }
    } else if let Some(buffer) = ArrayBuffer::from_value(body.clone()) {
        unsafe { buffer.as_bytes().map(<[u8]>::to_vec) }
    } else {
        return ctx.json_stringify(body)?.map(|text| Ok(text.to_string()?.into_bytes())).transpose();
    };
    bytes.map(Some).ok_or_else(|| Exception::throw_message(ctx, "请求数据已失效"))
}

fn parse_js_pan_id(raw: &str) -> Option<PanId> {
    Some(match raw.to_ascii_lowercase().as_str() {
        "quark" => PanId::Quark, "uc" => PanId::Uc, "baidu" => PanId::Baidu, "aliyun" => PanId::Aliyun,
        "p115" | "115" | "pan115" => PanId::P115, "p189" | "189" | "pan189" => PanId::P189,
        "p123" | "123" | "pan123" => PanId::P123, "p139" | "139" | "pan139" => PanId::P139,
        "xunlei" | "thunder" => PanId::Xunlei,
        "guangya" | "guangyapan" => PanId::Guangya,
        _ => return None,
    })
}
fn install_pan_credentials<'js>(bridge: &Object<'js>, pan: Option<Arc<dyn PanHost>>) -> rquickjs::Result<()> {
    let reader = pan.clone();
    bridge.set("getPanCreds", Func::from(move |raw: String| {
        let fields = parse_js_pan_id(&raw).and_then(|id| reader.as_ref()?.get_pan_creds(id));
        json!(fields.filter(|fields| !fields.is_empty())).to_string()
    }))?;
    bridge.set("savePanCreds", Func::from(move |ctx: Ctx<'js>, raw: String, fields: String| {
        if let (Some(id), Some(pan)) = (parse_js_pan_id(&raw), &pan) {
            pan.save_pan_creds(id, parse(&ctx, &fields)?);
        }
        Ok::<_, rquickjs::Error>(())
    }))
}
// Keep in sync with iris_net::headers::redirect_allowed_domains.
fn redirect_allowed_domains(url: &url::Url, preserve_on_redirect: bool) -> Vec<String> {
    let Some(host) = url.host_str() else { return Vec::new() };
    for domains in [
        &["quark.cn"][..], &["uc.cn"], &["baidu.com", "baidupcs.com"],
        &["alipan.com", "aliyundrive.com", "aliyundrive.net"],
        &["115.com", "115cdn.net", "115cdn.com", "115vod.com"], &["189.cn", "ctyunxs.cn"],
        &["123pan.com", "123pan.cn", "cjjd19.com"], &["139.com"], &["xunlei.com"],
        &["guangyapan.com"],
    ] {
        if domains.iter().any(|suffix| host == *suffix || host.ends_with(&format!(".{suffix}"))) {
            return domains.iter().map(|domain| format!("*.{domain}")).collect();
        }
    }
    if !preserve_on_redirect { return Vec::new() }
    let mut domains = vec![host.to_owned()];
    if let Some(url::Host::Domain(domain)) = url.host() {
        let mut labels = domain.trim_end_matches('.').rsplit('.');
        if let (Some(tld), Some(name)) = (labels.next(), labels.next()) { domains.push(format!("*.{name}.{tld}")); }
    }
    domains
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct ProxyOptions {
    url: String,
    headers: Option<HttpHeaders>,
    ttl_seconds: Option<u64>,
    preserve_headers_on_redirect: Option<bool>,
}

impl ProxyOptions {
    fn spec(self) -> Option<ProxyStreamSpec> {
        let url = HttpRequest::get(self.url).resolved_url().ok()?;
        let hls = [Some(url.path()), url.query()].into_iter().flatten().any(|part| part.to_ascii_lowercase().contains("m3u8"));
        let allowed_domains = redirect_allowed_domains(&url, self.preserve_headers_on_redirect == Some(true));
        Some(ProxyStreamSpec { upstream_url: url.into(), headers: self.headers.unwrap_or_default(),
            allowed_domains, kind: if hls { ProxyStreamKind::Hls } else { ProxyStreamKind::Direct },
            format_hint: if hls { MediaFormatHint::Hls } else { MediaFormatHint::Auto },
            ttl_ms: self.ttl_seconds.unwrap_or(0).saturating_mul(1000), request_id: 0 })
    }
}

fn install_media<'js>(bridge: &Object<'js>, proxy: Option<Arc<dyn iris_model::ProxyRegistryPort>>,
    pan: Option<Arc<dyn PanHost>>, handle: Handle, tracker: Rc<RpcContextTracker>,
) -> rquickjs::Result<()> {
    let (proxy_tracker, proxy_handle) = (tracker.clone(), handle.clone());
    bridge.set("proxy", Func::from(move |ctx: Ctx<'js>, raw: String| {
        let proxy = proxy.clone().ok_or_else(|| Exception::throw_message(&ctx, "媒体转接不可用"))?;
        let spec = parse::<ProxyOptions>(&ctx, &raw)?.spec()
            .ok_or_else(|| Exception::throw_message(&ctx, "媒体地址无效"))?;
        let rpc = current(&ctx, &proxy_tracker)?;
        let context = rpc.clone();
        let job = proxy_handle.spawn(async move {
            tokio::select! {
                biased;
                _ = context.cancel.cancelled() => Err("媒体转接已取消"),
                _ = tokio::time::sleep_until(context.deadline.into()) => Err("媒体转接超时"),
                result = proxy.register_stream(spec) => result.map(|task| task.engine_uri).map_err(|_| "媒体转接失败"),
            }
        });
        scoped_promise(&ctx, proxy_tracker.clone(), rpc, async { job.await.map_err(|_| "媒体转接失败")? })
    }))?;
    bridge.set("pan", Func::from(move |ctx: Ctx<'js>, raw: String| {
        let request: PanResolveRequest = parse(&ctx, &raw)?;
        let rpc = current(&ctx, &tracker)?;
        let (pan, context) = (pan.clone(), rpc.clone());
        let job = handle.spawn(async move { resolve_share(pan, request, context).await.to_string() });
        scoped_promise(&ctx, tracker.clone(), rpc, async { job.await.map_err(|_| "网盘解析失败") })
    }))
}

async fn resolve_share(pan: Option<Arc<dyn PanHost>>, request: PanResolveRequest,
    rpc: Arc<RpcContext>) -> Value {
    let id = request.pan;
    let error = |code, message| json!({"kind":"error", "error_code":code, "pan":id, "message":message});
    let Some(pan) = pan.filter(|_| rpc.scope.as_ref().is_some_and(|scope| scope.allows(&request))) else {
        return error(ErrorCode::PanPermissionDenied, "网盘请求超出当前分享或文件范围");
    };
    let cancel = rpc.media_cancel.child_token();
    let guard = cancel.clone().drop_guard();
    tokio::select! {
        biased;
        _ = rpc.cancel.cancelled() => error(ErrorCode::Cancelled, "网盘解析已取消"),
        _ = tokio::time::sleep_until(rpc.deadline.into()) => error(ErrorCode::Timeout, "网盘解析超时"),
        result = pan.resolve_share(request, cancel.clone()) => match result {
            ShareResolveOutcome::Media { ref play } if play.header.is_empty() => {
                guard.disarm();
                json!(result)
            }
            ShareResolveOutcome::Media { .. } =>
                error(ErrorCode::PanPermissionDenied, "网盘媒体需要宿主转接"),
            ShareResolveOutcome::Error { error_code, .. } => error(error_code, "网盘解析失败"),
            result => json!(result),
        },
    }
}

fn log(level: String, _message: String) {
    match level.as_str() {
        "error" => tracing::error!("源包日志已隐藏内容"),
        "warn" => tracing::warn!("源包日志已隐藏内容"),
        "debug" if cfg!(debug_assertions) => tracing::debug!("源包日志已隐藏内容"),
        "trace" if cfg!(debug_assertions) => tracing::trace!("源包日志已隐藏内容"),
        _ if cfg!(debug_assertions) => tracing::info!("源包日志已隐藏内容"),
        _ => {}
    }
}

fn crypto_namespace<'js>(ctx: &Ctx<'js>) -> rquickjs::Result<Object<'js>> {
    let object = Object::new(ctx.clone())?;
    for (name, encode) in [("md5", crypto::md5_hex as fn(&str) -> String), ("sha1", crypto::sha1_hex),
        ("sha256", crypto::sha256_hex), ("base64Encode", crypto::base64_encode_utf8),
        ("hexEncode", crypto::hex_encode_utf8), ("urlEncode", crypto::url_encode_utf8), ("gbkEncode", crypto::gbk_encode_percent)] {
        object.set(name, Func::from(move |text: String| encode(&text)))?;
    }
    for (name, decode) in [("base64Decode", crypto::base64_decode_utf8 as fn(&str) -> Result<String, String>),
        ("hexDecode", crypto::hex_decode_utf8), ("gbkDecode", crypto::gbk_decode_percent)] {
        object.set(name, Func::from(move |ctx: Ctx<'js>, text: String| {
            decode(&text).map_err(|error| Exception::throw_message(&ctx, &error))
        }))?;
    }
    object.set("hmacSha1", Func::from(|key: String, text: String| crypto::hmac_sha1_hex(&key, &text)))?;
    object.set("hmacSha256", Func::from(|key: String, text: String| crypto::hmac_sha256_hex(&key, &text)))?;
    object.set("aesEncrypt", Func::from(|ctx: Ctx<'js>, raw: String| aes(&ctx, &raw, crypto::aes_encrypt_v1)))?;
    object.set("aesDecrypt", Func::from(|ctx: Ctx<'js>, raw: String| aes(&ctx, &raw, crypto::aes_decrypt_v1)))?;
    Ok(object)
}

fn aes(ctx: &Ctx<'_>, raw: &str, transform: fn(&crypto::AesOptions) -> Result<String, String>) -> rquickjs::Result<String> {
    #[derive(Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct Options {
        data: String, key: String, iv: Option<String>, mode: Option<String>, padding: Option<String>,
        key_encoding: Option<String>, iv_encoding: Option<String>,
        input: Option<String>, input_encoding: Option<String>, output: Option<String>, output_encoding: Option<String>,
    }
    let options: Options = parse(ctx, raw)?;
    transform(&crypto::AesOptions {
        data: options.data, key: options.key, iv: options.iv, mode: options.mode.unwrap_or_default(),
        padding: options.padding.unwrap_or_default(), key_encoding: options.key_encoding.unwrap_or_default(),
        iv_encoding: options.iv_encoding.unwrap_or_default(),
        input_encoding: options.input_encoding.or(options.input).unwrap_or_default(),
        output_encoding: options.output_encoding.or(options.output).unwrap_or_default(),
    }).map_err(|error| Exception::throw_message(ctx, &error))
}

#[derive(Serialize)]
struct HtmlMatch { text: String, html: String, attrs: HttpHeaders }

fn select(ctx: Ctx<'_>, html: String, selectors: String, first: Opt<bool>) -> rquickjs::Result<String> {
    let selectors: Vec<String> = parse(&ctx, &selectors)?;
    let page = Html::parse_document(&html);
    let limit = if first.0 == Some(true) { 1 } else { usize::MAX };
    let matches = selectors.iter().map(|selector| {
        let selector = Selector::parse(selector).map_err(|_| Exception::throw_message(&ctx, "网页选择器无效"))?;
        Ok(page.select(&selector).take(limit).map(|element: ElementRef<'_>| HtmlMatch {
            text: element.text().collect(), html: element.html(),
            attrs: element.value().attrs().map(|(key, value)| (key.to_ascii_lowercase(), value.to_owned())).collect(),
        }).collect::<Vec<_>>())
    }).collect::<rquickjs::Result<Vec<_>>>()?;
    serde_json::to_string(&matches).map_err(|_| Exception::throw_message(&ctx, "网页选取失败"))
}

fn parse<T: serde::de::DeserializeOwned>(ctx: &Ctx<'_>, raw: &str) -> rquickjs::Result<T> {
    serde_json::from_str(raw).map_err(|_| Exception::throw_message(ctx, "请求参数无效"))
}
