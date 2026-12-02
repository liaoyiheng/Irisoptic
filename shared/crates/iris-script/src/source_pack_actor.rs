use std::sync::Arc;
use std::sync::Mutex as StdMutex;

use iris_model::IrisError;
use rquickjs::function::{Args, This};
use rquickjs::{AsyncContext, Ctx, Error as JsError, Function, Object, Promise, Value};
use tokio::sync::oneshot;
use tokio_util::sync::CancellationToken;

use super::source_pack_host::HostState;

pub(crate) async fn pick_reload_method(ctx: &AsyncContext) -> String {
    ctx.with(|ctx| {
        let Ok(api) = ctx.globals().get::<_, Object>("__IRIS_SOURCES__") else {
            return "init".to_string();
        };
        if api.get::<_, Function>("reloadSitesConfig").is_ok() {
            "reloadSitesConfig".to_string()
        } else {
            "init".to_string()
        }
    })
    .await
}

pub(crate) async fn dispatch_js_method(
    ctx: &AsyncContext,
    host_state: &Arc<HostState>,
    method: &str,
    args_json: &str,
    cancel: CancellationToken,
    reply: oneshot::Sender<Result<String, IrisError>>,
) {
    let method_owned = method.to_string();
    let args_owned = args_json.to_string();
    let state = Arc::clone(host_state);
    let reply_slot = Arc::new(StdMutex::new(Some(reply)));
    let reply_err = Arc::clone(&reply_slot);

    let sync_res = ctx
        .with(move |ctx| -> Result<(), IrisError> {
            let _rpc_guard = state.enter_rpc(Some(cancel));
            let api: Object = ctx
                .globals()
                .get("__IRIS_SOURCES__")
                .map_err(|e| map_js_error(&ctx, e))?;
            let func: Function = api.get(method_owned.as_str()).map_err(|_| {
                IrisError::NotSupported(format!("missing __IRIS_SOURCES__.{method_owned}"))
            })?;

            let parsed_args = ctx
                .json_parse(args_owned.as_str())
                .map_err(|e| map_js_error(&ctx, e))?;
            let mut call_args = Args::new_unsized(ctx.clone());
            call_args.this(api).map_err(|e| map_js_error(&ctx, e))?;
            if let Some(arr) = parsed_args.as_array() {
                for item in arr.iter::<Value>().flatten() {
                    call_args
                        .push_arg(item)
                        .map_err(|e| map_js_error(&ctx, e))?;
                }
            }

            let val: Value = func
                .call_arg(call_args)
                .map_err(|e| map_js_error(&ctx, e))?;

            if let Some(promise) = val.clone().into_promise() {
                attach_promise_callbacks(&ctx, promise, reply_slot)
                    .map_err(|e| map_js_error(&ctx, e))?;
            } else {
                let s = js_value_to_json_or_string(&ctx, val);
                if let Ok(mut guard) = reply_slot.lock() {
                    if let Some(tx) = guard.take() {
                        let _ = tx.send(s);
                    }
                }
            }
            Ok(())
        })
        .await;

    if let Err(err) = sync_res {
        if let Ok(mut guard) = reply_err.lock() {
            if let Some(tx) = guard.take() {
                let _ = tx.send(Err(err));
            }
        }
    }
}

fn attach_promise_callbacks<'js>(
    ctx: &Ctx<'js>,
    promise: Promise<'js>,
    reply_slot: Arc<StdMutex<Option<oneshot::Sender<Result<String, IrisError>>>>>,
) -> rquickjs::Result<()> {
    let slot_ok = Arc::clone(&reply_slot);
    let slot_err = Arc::clone(&reply_slot);

    let on_resolve = Function::new(ctx.clone(), move |ctx: Ctx<'js>, resolved: Value<'js>| {
        let s = js_value_to_json_or_string(&ctx, resolved);
        if let Ok(mut guard) = slot_ok.lock() {
            if let Some(tx) = guard.take() {
                let _ = tx.send(s);
            }
        }
    })?;

    let on_reject = Function::new(ctx.clone(), move |ctx: Ctx<'js>, rejected: Value<'js>| {
        let msg = format_js_rejection(&ctx, rejected);
        if let Ok(mut guard) = slot_err.lock() {
            if let Some(tx) = guard.take() {
                let _ = tx.send(Err(IrisError::Internal(msg)));
            }
        }
    })?;

    promise
        .then()?
        .call::<_, ()>((This(promise), on_resolve, on_reject))
}

fn js_value_to_json_or_string<'js>(ctx: &Ctx<'js>, val: Value<'js>) -> Result<String, IrisError> {
    if let Some(s) = val.as_string() {
        return s
            .to_string()
            .map_err(|e| IrisError::Internal(format!("failed to read JS string: {e}")));
    }
    if val.is_undefined() || val.is_null() {
        return Ok("null".to_string());
    }
    match ctx.json_stringify(val) {
        Ok(Some(json_str)) => json_str
            .to_string()
            .map_err(|e| IrisError::Internal(format!("failed to stringify JS value: {e}"))),
        Ok(None) => Ok("null".to_string()),
        Err(e) => Err(map_js_error(ctx, e)),
    }
}

fn format_js_rejection<'js>(ctx: &Ctx<'js>, val: Value<'js>) -> String {
    if let Some(exc) = val.as_exception() {
        let msg = exc.message().unwrap_or_else(|| exc.to_string());
        return format!("JS promise rejected: {msg}");
    }
    if let Some(obj) = val.as_object() {
        if let Ok(msg) = obj.get::<_, String>("message") {
            return format!("JS promise rejected: {msg}");
        }
    }
    if let Some(s) = val.as_string() {
        if let Ok(text) = s.to_string() {
            return format!("JS promise rejected: {text}");
        }
    }
    match ctx.json_stringify(val) {
        Ok(Some(s)) => format!("JS promise rejected: {}", s.to_string().unwrap_or_default()),
        _ => "JS promise rejected".to_string(),
    }
}

pub(crate) fn map_js_error<'js>(ctx: &Ctx<'js>, err: JsError) -> IrisError {
    if matches!(err, JsError::Exception) {
        let caught = ctx.catch();
        if let Some(exc) = caught.as_exception() {
            let msg = exc.message().unwrap_or_else(|| exc.to_string());
            return IrisError::Internal(format!("JS exception: {msg}"));
        }
        return IrisError::Internal(format!("JS exception: {caught:?}"));
    }
    IrisError::Internal(format!("JS runtime error: {err}"))
}
