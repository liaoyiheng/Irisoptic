use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, RwLock};
use std::time::{Duration, Instant};

use iris_model::IrisError;
use iris_net::HttpFetcher;
use rquickjs::{Context, Ctx, Error as JsError, Function, Module, Promise, Runtime, Value as JsValue};
use serde::Deserialize;
use serde_json::Value as JsonValue;
use tokio::runtime::Handle;
use tokio_util::sync::CancellationToken;

use crate::crypto::{
    crypto_aes, crypto_hash, crypto_hmac, gbk_decode_percent, gbk_encode_percent,
};
use crate::host::{
    base64_decode, base64_encode, console_log, html_extract_node, html_select,
    html_traverse, http_request_sync, md5_hex, resolve_url,
};
use crate::loader::{IrisModuleLoader, IrisModuleResolver, is_es_module};
use crate::prelude::DRPY_PRELUDE;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct JsRuntimeConfig {
    pub timeout_ms: u64,
    pub memory_limit_bytes: usize,
}

impl Default for JsRuntimeConfig {
    fn default() -> Self {
        Self {
            timeout_ms: 5_000,
            memory_limit_bytes: 32 * 1024 * 1024,
        }
    }
}

#[derive(Clone)]
pub struct JsSpiderEngine {
    fetcher: Arc<dyn HttpFetcher>,
    config: JsRuntimeConfig,
    module_cache: Arc<RwLock<HashMap<String, String>>>,
    local_kv: Arc<RwLock<HashMap<String, String>>>,
}

impl JsSpiderEngine {
    pub fn new(fetcher: Arc<dyn HttpFetcher>, config: JsRuntimeConfig) -> Self {
        Self {
            fetcher,
            config,
            module_cache: Arc::new(RwLock::new(HashMap::new())),
            local_kv: Arc::new(RwLock::new(HashMap::new())),
        }
    }

    pub fn config(&self) -> &JsRuntimeConfig {
        &self.config
    }

    pub async fn call_spider_fn(
        &self,
        script_source: &str,
        fn_name: &str,
        args: Vec<JsonValue>,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        self.call_spider_fn_with_context(script_source, None, None, fn_name, args, cancel)
            .await
    }

    pub async fn call_spider_fn_with_context(
        &self,
        script_source: &str,
        base_url: Option<&str>,
        init_ext: Option<&str>,
        fn_name: &str,
        args: Vec<JsonValue>,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let args_json = serde_json::to_string(&args)
            .map_err(|e| IrisError::InvalidInput(format!("failed to serialize JS args: {e}")))?;

        let fetcher = Arc::clone(&self.fetcher);
        let module_cache = Arc::clone(&self.module_cache);
        let local_kv = Arc::clone(&self.local_kv);
        let config = self.config.clone();
        let script = script_source.to_string();
        let base_url_owned = base_url.map(str::to_string);
        let init_ext_owned = init_ext.map(str::to_string);
        let func_name = fn_name.to_string();
        let handle = Handle::current();

        tokio::task::spawn_blocking(move || {
            run_js_blocking(
                fetcher,
                module_cache,
                local_kv,
                handle,
                config,
                cancel,
                &script,
                base_url_owned,
                InvokeMode::Function {
                    fn_name: &func_name,
                    args_json: &args_json,
                    init_ext: init_ext_owned.as_deref(),
                },
            )
        })
        .await
        .map_err(|e| IrisError::Internal(format!("JS worker task failed: {e}")))?
    }

    pub(crate) async fn call_spider_home_with_context(
        &self,
        script_source: &str,
        base_url: Option<&str>,
        init_ext: Option<&str>,
        args: Vec<JsonValue>,
        cancel: CancellationToken,
    ) -> Result<(String, Option<String>), IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let args_json = serde_json::to_string(&args)
            .map_err(|e| IrisError::InvalidInput(format!("failed to serialize JS args: {e}")))?;

        let fetcher = Arc::clone(&self.fetcher);
        let module_cache = Arc::clone(&self.module_cache);
        let local_kv = Arc::clone(&self.local_kv);
        let config = self.config.clone();
        let script = script_source.to_string();
        let base_url_owned = base_url.map(str::to_string);
        let init_ext_owned = init_ext.map(str::to_string);
        let handle = Handle::current();

        let envelope_raw = tokio::task::spawn_blocking(move || {
            run_js_blocking(
                fetcher,
                module_cache,
                local_kv,
                handle,
                config,
                cancel,
                &script,
                base_url_owned,
                InvokeMode::Home {
                    args_json: &args_json,
                    init_ext: init_ext_owned.as_deref(),
                },
            )
        })
        .await
        .map_err(|e| IrisError::Internal(format!("JS worker task failed: {e}")))??;

        let envelope: HomeInvokeEnvelope = serde_json::from_str(&envelope_raw)
            .map_err(|e| IrisError::Parse(format!("invalid spider home envelope: {e}")))?;
        Ok((envelope.home, envelope.home_vod))
    }

    pub async fn eval_script(
        &self,
        script_source: &str,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let fetcher = Arc::clone(&self.fetcher);
        let module_cache = Arc::clone(&self.module_cache);
        let local_kv = Arc::clone(&self.local_kv);
        let config = self.config.clone();
        let script = script_source.to_string();
        let handle = Handle::current();

        tokio::task::spawn_blocking(move || {
            run_js_blocking(
                fetcher,
                module_cache,
                local_kv,
                handle,
                config,
                cancel,
                &script,
                None,
                InvokeMode::Eval,
            )
        })
        .await
        .map_err(|e| IrisError::Internal(format!("JS worker task failed: {e}")))?
    }
}

#[derive(Deserialize)]
struct HomeInvokeEnvelope {
    home: String,
    #[serde(rename = "homeVod")]
    home_vod: Option<String>,
}

enum InvokeMode<'a> {
    Eval,
    Function {
        fn_name: &'a str,
        args_json: &'a str,
        init_ext: Option<&'a str>,
    },
    Home {
        args_json: &'a str,
        init_ext: Option<&'a str>,
    },
}

#[allow(clippy::too_many_arguments)]
fn run_js_blocking(
    fetcher: Arc<dyn HttpFetcher>,
    module_cache: Arc<RwLock<HashMap<String, String>>>,
    local_kv: Arc<RwLock<HashMap<String, String>>>,
    handle: Handle,
    config: JsRuntimeConfig,
    cancel: CancellationToken,
    script_source: &str,
    base_url: Option<String>,
    mode: InvokeMode<'_>,
) -> Result<String, IrisError> {
    let runtime = Runtime::new()
        .map_err(|e| IrisError::Internal(format!("failed to initialize QuickJS runtime: {e}")))?;
    runtime.set_memory_limit(config.memory_limit_bytes);
    runtime.set_loader(
        IrisModuleResolver::new(base_url.clone()),
        IrisModuleLoader::new(
            Arc::clone(&fetcher),
            handle.clone(),
            cancel.clone(),
            Arc::clone(&module_cache),
        ),
    );

    let deadline = Instant::now() + Duration::from_millis(config.timeout_ms.max(1));
    let timed_out = Arc::new(AtomicBool::new(false));
    let cancelled_flag = Arc::new(AtomicBool::new(false));

    let cancel_interrupt = cancel.clone();
    let timed_out_interrupt = Arc::clone(&timed_out);
    let cancelled_interrupt = Arc::clone(&cancelled_flag);

    runtime.set_interrupt_handler(Some(Box::new(move || {
        if cancel_interrupt.is_cancelled() {
            cancelled_interrupt.store(true, Ordering::Relaxed);
            return true;
        }
        if Instant::now() >= deadline {
            timed_out_interrupt.store(true, Ordering::Relaxed);
            return true;
        }
        false
    })));

    let context = Context::full(&runtime)
        .map_err(|e| IrisError::Internal(format!("failed to create QuickJS context: {e}")))?;

    let cacheable_ext_url = match &mode {
        InvokeMode::Function { init_ext, .. } | InvokeMode::Home { init_ext, .. } => init_ext
            .map(str::trim)
            .filter(|s| s.starts_with("http://") || s.starts_with("https://"))
            .map(str::to_string),
        InvokeMode::Eval => None,
    };

    let result = context.with(|ctx| -> Result<String, IrisError> {
        install_host_functions(
            &ctx,
            fetcher,
            handle,
            cancel.clone(),
            module_cache,
            local_kv,
            cacheable_ext_url,
        )
        .map_err(|e| map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms))?;

        ctx.eval::<(), _>(DRPY_PRELUDE)
            .map_err(|e| map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms))?;

        match mode {
            InvokeMode::Function {
                fn_name,
                args_json,
                init_ext,
            } => {
                load_spider_script(&ctx, script_source, base_url.as_deref()).map_err(|e| {
                    map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms)
                })?;

                let invoker: Function = ctx.globals().get("__iris_invoke").map_err(|e| {
                    map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms)
                })?;

                let promise: Promise = invoker
                    .call((fn_name, args_json, init_ext.unwrap_or("")))
                    .map_err(|e| {
                        map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms)
                    })?;

                promise
                    .finish::<String>()
                    .map_err(|e| map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms))
            }
            InvokeMode::Home {
                args_json,
                init_ext,
            } => {
                load_spider_script(&ctx, script_source, base_url.as_deref()).map_err(|e| {
                    map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms)
                })?;

                let invoker: Function = ctx.globals().get("__iris_invoke_home").map_err(|e| {
                    map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms)
                })?;

                let promise: Promise = invoker
                    .call((args_json, init_ext.unwrap_or("")))
                    .map_err(|e| {
                        map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms)
                    })?;

                promise
                    .finish::<String>()
                    .map_err(|e| map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms))
            }
            InvokeMode::Eval => {
                let val: JsValue = ctx.eval(script_source).map_err(|e| {
                    map_js_error(&ctx, e, &timed_out, &cancelled_flag, config.timeout_ms)
                })?;
                Ok(js_value_to_string(&ctx, val))
            }
        }
    });

    runtime.set_interrupt_handler(None);
    result
}

fn load_spider_script<'js>(
    ctx: &Ctx<'js>,
    script_source: &str,
    base_url: Option<&str>,
) -> rquickjs::Result<()> {
    if !is_es_module(script_source) {
        return ctx.eval::<(), _>(script_source);
    }

    let cleaned = script_source.trim_start_matches('\u{feff}');
    let module_name = base_url
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("__iris_main__.js");

    let module = Module::declare(ctx.clone(), module_name, cleaned)?;
    let (evaluated, promise) = module.eval()?;
    promise.finish::<()>()?;

    let namespace = evaluated.namespace()?;
    ctx.globals().set("__iris_spider", namespace)?;
    Ok(())
}

fn install_host_functions<'js>(
    ctx: &Ctx<'js>,
    fetcher: Arc<dyn HttpFetcher>,
    handle: Handle,
    cancel: CancellationToken,
    script_cache: Arc<RwLock<HashMap<String, String>>>,
    local_kv: Arc<RwLock<HashMap<String, String>>>,
    cacheable_ext_url: Option<String>,
) -> rquickjs::Result<()> {
    let globals = ctx.globals();

    let fetcher_for_get = Arc::clone(&fetcher);
    let handle_for_get = handle.clone();
    let cancel_for_get = cancel.clone();
    let script_cache_for_get = Arc::clone(&script_cache);
    let cacheable_ext_for_get = cacheable_ext_url.clone();

    let http_get_fn = Function::new(
        ctx.clone(),
        move |url: String, headers_json: String, method: String| -> String {
            http_request_sync(
                &fetcher_for_get,
                &handle_for_get,
                &cancel_for_get,
                &script_cache_for_get,
                cacheable_ext_for_get.as_deref(),
                &url,
                &serde_json::json!({
                    "method": method,
                    "headers": serde_json::from_str::<serde_json::Value>(&headers_json).ok().and_then(|v| v.as_object().cloned()).unwrap_or_default()
                }).to_string(),
            )
        },
    )?;
    globals.set("__iris_http_get", http_get_fn)?;

    let fetcher_clone = Arc::clone(&fetcher);
    let handle_clone = handle.clone();
    let cancel_clone = cancel.clone();
    let script_cache_clone = Arc::clone(&script_cache);
    let cacheable_ext_clone = cacheable_ext_url;
    let http_req_fn = Function::new(
        ctx.clone(),
        move |url: String, opt_json: String| -> String {
            http_request_sync(
                &fetcher_clone,
                &handle_clone,
                &cancel_clone,
                &script_cache_clone,
                cacheable_ext_clone.as_deref(),
                &url,
                &opt_json,
            )
        },
    )?;
    globals.set("__iris_http_req", http_req_fn)?;

    let html_fn = Function::new(
        ctx.clone(),
        |html: String, css_selector: String, attr_or_text: String| -> String {
            html_select(&html, &css_selector, &attr_or_text)
        },
    )?;
    globals.set("__iris_html_select", html_fn)?;

    let html_extract_fn = Function::new(
        ctx.clone(),
        |fragment_html: String, mode: String| -> String {
            html_extract_node(&fragment_html, &mode)
        },
    )?;
    globals.set("__iris_html_extract", html_extract_fn)?;

    let html_traverse_fn = Function::new(
        ctx.clone(),
        |fragment_html: String, op: String, selector: String| -> String {
            html_traverse(&fragment_html, &op, &selector)
        },
    )?;
    globals.set("__iris_html_traverse", html_traverse_fn)?;

    let b64_enc_fn = Function::new(ctx.clone(), |input: String| -> String {
        base64_encode(&input)
    })?;
    globals.set("__iris_base64_encode", b64_enc_fn)?;

    let b64_dec_fn = Function::new(ctx.clone(), |input: String| -> String {
        base64_decode(&input)
    })?;
    globals.set("__iris_base64_decode", b64_dec_fn)?;

    let hex_to_b64_fn = Function::new(
        ctx.clone(),
        |hex_str: String| -> String {
            if let Ok(bytes) = crate::crypto::hex_decode(hex_str.trim()) {
                base64::Engine::encode(&base64::engine::general_purpose::STANDARD, &bytes)
            } else {
                String::new()
            }
        },
    )?;
    globals.set("__iris_hex_to_b64", hex_to_b64_fn)?;

    let b64_to_hex_fn = Function::new(
        ctx.clone(),
        |b64_str: String| -> String {
            if let Ok(bytes) = base64::Engine::decode(&base64::engine::general_purpose::STANDARD, b64_str.trim()) {
                crate::crypto::hex_encode(&bytes)
            } else {
                String::new()
            }
        },
    )?;
    globals.set("__iris_b64_to_hex", b64_to_hex_fn)?;

    let md5_fn = Function::new(ctx.clone(), |input: String| -> String { md5_hex(&input) })?;
    globals.set("__iris_md5", md5_fn)?;

    let crypto_hash_fn = Function::new(
        ctx.clone(),
        |algo: String, data_hex: String| -> String { crypto_hash(&algo, &data_hex) },
    )?;
    globals.set("__iris_crypto_hash", crypto_hash_fn)?;

    let crypto_hmac_fn = Function::new(
        ctx.clone(),
        |algo: String, data_hex: String, key_hex: String| -> String {
            crypto_hmac(&algo, &data_hex, &key_hex)
        },
    )?;
    globals.set("__iris_crypto_hmac", crypto_hmac_fn)?;

    let crypto_aes_fn = Function::new(
        ctx.clone(),
        |op: String, data_hex: String, key_hex: String, iv_hex: String, mode: String, padding: String| -> String {
            crypto_aes(&op, &data_hex, &key_hex, &iv_hex, &mode, &padding)
        },
    )?;
    globals.set("__iris_crypto_aes", crypto_aes_fn)?;

    let gbk_enc_fn = Function::new(ctx.clone(), |input: String| -> String {
        gbk_encode_percent(&input)
    })?;
    globals.set("__iris_gbk_encode", gbk_enc_fn)?;

    let gbk_dec_fn = Function::new(ctx.clone(), |input: String| -> String {
        gbk_decode_percent(&input)
    })?;
    globals.set("__iris_gbk_decode", gbk_dec_fn)?;

    let local_kv_get = Arc::clone(&local_kv);
    let kv_get_fn = Function::new(ctx.clone(), move |key: String| -> String {
        local_kv_get
            .read()
            .ok()
            .and_then(|g| g.get(&key).cloned())
            .unwrap_or_default()
    })?;
    globals.set("__iris_local_get", kv_get_fn)?;

    let local_kv_set = Arc::clone(&local_kv);
    let kv_set_fn = Function::new(ctx.clone(), move |key: String, val: String| {
        if let Ok(mut g) = local_kv_set.write() {
            g.insert(key, val);
        }
    })?;
    globals.set("__iris_local_set", kv_set_fn)?;

    let local_kv_del = Arc::clone(&local_kv);
    let kv_del_fn = Function::new(ctx.clone(), move |key: String| {
        if let Ok(mut g) = local_kv_del.write() {
            g.remove(&key);
        }
    })?;
    globals.set("__iris_local_delete", kv_del_fn)?;

    let resolve_fn = Function::new(
        ctx.clone(),
        |base_url: String, raw: String| -> String { resolve_url(&base_url, &raw) },
    )?;
    globals.set("__iris_resolve_url", resolve_fn)?;

    let log_fn = Function::new(ctx.clone(), |level: String, message: String| {
        console_log(&level, &message);
    })?;
    globals.set("__iris_console_log", log_fn)?;

    Ok(())
}

fn map_js_error(
    ctx: &Ctx<'_>,
    err: JsError,
    timed_out: &AtomicBool,
    cancelled: &AtomicBool,
    timeout_ms: u64,
) -> IrisError {
    if cancelled.load(Ordering::Relaxed) {
        return IrisError::Cancelled;
    }
    if timed_out.load(Ordering::Relaxed) {
        return IrisError::Internal(format!("JS execution timed out after {timeout_ms}ms"));
    }
    if matches!(err, JsError::Exception) {
        let caught = ctx.catch();
        if let Some(exc) = caught.as_exception() {
            let msg = exc.message().unwrap_or_else(|| exc.to_string());
            if let Some(stack) = exc.stack() {
                tracing::debug!(target: "iris_script::exception", "JS exception stack:\n{stack}");
            }
            return IrisError::Internal(format!("JS exception: {msg}"));
        }
        return IrisError::Internal(format!("JS exception: {caught:?}"));
    }
    IrisError::Internal(format!("JS runtime error: {err}"))
}

fn js_value_to_string<'js>(ctx: &Ctx<'js>, val: JsValue<'js>) -> String {
    if let Some(s) = val.as_string() {
        return s.to_string().unwrap_or_default();
    }
    if val.is_undefined() || val.is_null() {
        return String::new();
    }
    if let Ok(Some(json_val)) = ctx.json_stringify(val.clone()) {
        if let Ok(s_str) = json_val.to_string() {
            return s_str;
        }
    }
    if let Some(obj) = val.as_object() {
        if let Ok(Some(json_val)) = ctx.json_stringify(obj.clone()) {
            if let Ok(s_str) = json_val.to_string() {
                return s_str;
            }
        }
    }
    format!("{val:?}")
}
