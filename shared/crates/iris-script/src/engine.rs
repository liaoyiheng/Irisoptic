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

use crate::host::{
    base64_decode, base64_encode, console_log, html_extract_node, html_select, http_get_sync,
    md5_hex, resolve_url,
};
use crate::loader::{IrisModuleLoader, IrisModuleResolver, is_es_module};
use crate::prelude::DRPY_PRELUDE;

/// Resource limits for sandboxed QuickJS spider execution.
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

/// Sandboxed QuickJS-NG engine with drpy host bindings, memory limit, timeout/cancel interruption,
/// and a thread-safe remote module/rule cache shared across invocations.
#[derive(Clone)]
pub struct JsSpiderEngine {
    fetcher: Arc<dyn HttpFetcher>,
    config: JsRuntimeConfig,
    module_cache: Arc<RwLock<HashMap<String, String>>>,
}

impl JsSpiderEngine {
    pub fn new(fetcher: Arc<dyn HttpFetcher>, config: JsRuntimeConfig) -> Self {
        Self {
            fetcher,
            config,
            module_cache: Arc::new(RwLock::new(HashMap::new())),
        }
    }

    pub fn config(&self) -> &JsRuntimeConfig {
        &self.config
    }

    /// Evaluates `script_source` inside a fresh sandboxed QuickJS runtime and invokes the exported
    /// spider function `fn_name` (looked up on `globalThis.__iris_spider` first, then `globalThis`).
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

    /// Evaluates `script_source` (ordinary script or ES Module) with optional module `base_url`
    /// and `init_ext` (passed to `spider.init(ext)` before the first spider call).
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

    /// Invokes `home(...)` and, when `home` returns no `list` items and `homeVod` is exported,
    /// invokes `homeVod()` in the same QuickJS context (preserving `homeHtmlCache` and avoiding
    /// re-running `init(ext)`). Returns `(home_json, optional_home_vod_json)`.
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
        let config = self.config.clone();
        let script = script_source.to_string();
        let base_url_owned = base_url.map(str::to_string);
        let init_ext_owned = init_ext.map(str::to_string);
        let handle = Handle::current();

        let envelope_raw = tokio::task::spawn_blocking(move || {
            run_js_blocking(
                fetcher,
                module_cache,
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

    /// Evaluates a raw JS snippet in the sandboxed runtime and returns its string representation.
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
        let config = self.config.clone();
        let script = script_source.to_string();
        let handle = Handle::current();

        tokio::task::spawn_blocking(move || {
            run_js_blocking(
                fetcher,
                module_cache,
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

    if let Ok(default_export) = evaluated.get::<_, JsValue>("default") {
        if !default_export.is_undefined() && !default_export.is_null() {
            ctx.globals().set("__iris_spider", default_export)?;
            return Ok(());
        }
    }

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
    cacheable_ext_url: Option<String>,
) -> rquickjs::Result<()> {
    let globals = ctx.globals();

    let http_fn = Function::new(
        ctx.clone(),
        move |url: String, headers_json: String, method: String| -> String {
            http_get_sync(
                &fetcher,
                &handle,
                &cancel,
                &script_cache,
                cacheable_ext_url.as_deref(),
                &url,
                &headers_json,
                &method,
            )
        },
    )?;
    globals.set("__iris_http_get", http_fn)?;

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

    let b64_enc_fn = Function::new(ctx.clone(), |input: String| -> String {
        base64_encode(&input)
    })?;
    globals.set("__iris_base64_encode", b64_enc_fn)?;

    let b64_dec_fn = Function::new(ctx.clone(), |input: String| -> String {
        base64_decode(&input)
    })?;
    globals.set("__iris_base64_decode", b64_dec_fn)?;

    let md5_fn = Function::new(ctx.clone(), |input: String| -> String { md5_hex(&input) })?;
    globals.set("__iris_md5", md5_fn)?;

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
    ctx.json_stringify(val)
        .ok()
        .flatten()
        .and_then(|s| s.to_string().ok())
        .unwrap_or_default()
}
