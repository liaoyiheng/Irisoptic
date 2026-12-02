use std::rc::Rc;
use std::sync::Arc;

use iris_model::HeaderEntry;
use iris_net::ProxyStreamSpec;
use rquickjs::function::Func;
use rquickjs::{
    Array, ArrayBuffer, Ctx, Exception, Object, Promise, Result as JsResult, TypedArray, Value,
};
use tokio::sync::oneshot;

use super::source_pack_host::HostState;
use crate::crypto::{
    AesOptions, aes_decrypt_v1, aes_encrypt_v1, base64_decode_utf8, base64_encode_utf8,
    gbk_decode_percent, gbk_encode_percent, hex_decode_utf8, hex_encode_utf8, hmac_sha1_hex,
    hmac_sha256_hex, md5_hex, sha1_hex, sha256_hex, url_encode_utf8,
};
use crate::html_v1::{HtmlNodeV1, HtmlQueryEngine};

pub(crate) fn extract_headers_from_js(val: Option<Value<'_>>) -> Vec<HeaderEntry> {
    let Some(obj) = val.and_then(|v| v.into_object()) else {
        return Vec::new();
    };
    let mut headers = Vec::new();
    for (k, v) in obj.props::<String, Value<'_>>().flatten() {
        if let Some(s) = js_scalar_to_string(&v) {
            if !k.trim().is_empty() {
                headers.push(HeaderEntry { name: k, value: s });
            }
        }
    }
    headers
}

fn js_scalar_to_string(v: &Value<'_>) -> Option<String> {
    if let Some(s) = v.as_string() {
        return s.to_string().ok();
    }
    if let Some(n) = v.as_int() {
        return Some(n.to_string());
    }
    if let Some(f) = v.as_float() {
        return Some(f.to_string());
    }
    v.as_bool().map(|b| b.to_string())
}

pub(crate) fn extract_body_from_js<'js>(
    ctx: &Ctx<'js>,
    val: Option<Value<'js>>,
) -> JsResult<Option<Vec<u8>>> {
    let Some(v) = val else {
        return Ok(None);
    };
    if v.is_undefined() || v.is_null() {
        return Ok(None);
    }
    if let Some(s) = v.as_string() {
        return Ok(Some(s.to_string()?.into_bytes()));
    }
    if let Some(ta) = v
        .as_object()
        .and_then(|o| TypedArray::<u8>::from_object(o.clone()).ok())
    {
        if let Some(bytes) = unsafe { ta.as_bytes() } {
            return Ok(Some(bytes.to_vec()));
        }
    }
    if let Some(ab) = v
        .as_object()
        .and_then(|o| ArrayBuffer::from_object(o.clone()))
    {
        if let Some(bytes) = unsafe { ab.as_bytes() } {
            return Ok(Some(bytes.to_vec()));
        }
    }
    if let Ok(Some(json_str)) = ctx.json_stringify(v) {
        return Ok(Some(json_str.to_string()?.into_bytes()));
    }
    Ok(None)
}

pub(crate) fn install_crypto_namespace<'js>(
    ctx: &Ctx<'js>,
    iris_host: &Object<'js>,
) -> JsResult<()> {
    let crypto = Object::new(ctx.clone())?;
    crypto.set("md5", Func::from(|s: String| md5_hex(&s)))?;
    crypto.set("sha1", Func::from(|s: String| sha1_hex(&s)))?;
    crypto.set("sha256", Func::from(|s: String| sha256_hex(&s)))?;
    crypto.set("hmacSha1", Func::from(|k: String, s: String| hmac_sha1_hex(&k, &s)))?;
    crypto.set("hmacSha256", Func::from(|k: String, s: String| hmac_sha256_hex(&k, &s)))?;
    crypto.set("base64Encode", Func::from(|s: String| base64_encode_utf8(&s)))?;
    crypto.set(
        "base64Decode",
        Func::from(|ctx: Ctx<'js>, input: String| -> JsResult<String> {
            base64_decode_utf8(&input).map_err(|e| Exception::throw_message(&ctx, &e))
        }),
    )?;
    crypto.set("hexEncode", Func::from(|s: String| hex_encode_utf8(&s)))?;
    crypto.set(
        "hexDecode",
        Func::from(|ctx: Ctx<'js>, input: String| -> JsResult<String> {
            hex_decode_utf8(&input).map_err(|e| Exception::throw_message(&ctx, &e))
        }),
    )?;
    crypto.set("urlEncode", Func::from(|s: String| url_encode_utf8(&s)))?;
    crypto.set("gbkEncode", Func::from(|s: String| gbk_encode_percent(&s)))?;
    crypto.set("gbkDecode", Func::from(|s: String| gbk_decode_percent(&s)))?;
    crypto.set(
        "aesEncrypt",
        Func::from(|ctx: Ctx<'js>, opts: Object<'js>| -> JsResult<String> {
            let parsed = parse_aes_options(&ctx, &opts)?;
            aes_encrypt_v1(&parsed).map_err(|e| Exception::throw_message(&ctx, &e))
        }),
    )?;
    crypto.set(
        "aesDecrypt",
        Func::from(|ctx: Ctx<'js>, opts: Object<'js>| -> JsResult<String> {
            let parsed = parse_aes_options(&ctx, &opts)?;
            aes_decrypt_v1(&parsed).map_err(|e| Exception::throw_message(&ctx, &e))
        }),
    )?;
    iris_host.set("crypto", crypto)?;
    Ok(())
}

fn parse_aes_options<'js>(ctx: &Ctx<'js>, obj: &Object<'js>) -> JsResult<AesOptions> {
    let data: String = obj
        .get("data")
        .map_err(|_| Exception::throw_type(ctx, "aes opts.data must be a string"))?;
    let key: String = obj
        .get("key")
        .map_err(|_| Exception::throw_type(ctx, "aes opts.key must be a string"))?;
    let iv = obj.get::<_, Option<String>>("iv").ok().flatten();
    let mode = obj.get::<_, Option<String>>("mode").ok().flatten().unwrap_or_default();
    let padding = obj
        .get::<_, Option<String>>("padding")
        .ok()
        .flatten()
        .unwrap_or_default();
    let key_encoding = obj
        .get::<_, Option<String>>("keyEncoding")
        .ok()
        .flatten()
        .unwrap_or_default();
    let iv_encoding = obj
        .get::<_, Option<String>>("ivEncoding")
        .ok()
        .flatten()
        .unwrap_or_default();
    let input_encoding = obj
        .get::<_, Option<String>>("input")
        .ok()
        .flatten()
        .or_else(|| obj.get::<_, Option<String>>("inputEncoding").ok().flatten())
        .unwrap_or_default();
    let output_encoding = obj
        .get::<_, Option<String>>("output")
        .ok()
        .flatten()
        .or_else(|| obj.get::<_, Option<String>>("outputEncoding").ok().flatten())
        .unwrap_or_default();

    Ok(AesOptions {
        data,
        key,
        iv,
        mode,
        padding,
        key_encoding,
        iv_encoding,
        input_encoding,
        output_encoding,
    })
}

pub(crate) fn install_html_namespace<'js>(
    ctx: &Ctx<'js>,
    iris_host: &Object<'js>,
) -> JsResult<()> {
    let html = Object::new(ctx.clone())?;
    let engine = Rc::new(HtmlQueryEngine::new());

    let eng1 = Rc::clone(&engine);
    html.set(
        "select",
        Func::from(
            move |ctx: Ctx<'js>, raw_html: String, selector: String| -> JsResult<Array<'js>> {
                let nodes = eng1.select(&raw_html, &selector);
                html_nodes_to_js_array(&ctx, &nodes)
            },
        ),
    )?;

    let eng2 = Rc::clone(&engine);
    html.set(
        "selectOne",
        Func::from(
            move |ctx: Ctx<'js>, raw_html: String, selector: String| -> JsResult<Value<'js>> {
                match eng2.select_one(&raw_html, &selector) {
                    Some(node) => Ok(html_node_to_js(&ctx, &node)?.into_value()),
                    None => Ok(Value::new_null(ctx)),
                }
            },
        ),
    )?;

    let eng3 = Rc::clone(&engine);
    html.set(
        "selectBatch",
        Func::from(
            move |ctx: Ctx<'js>,
                  raw_html: String,
                  selectors: Vec<String>|
                  -> JsResult<Array<'js>> {
                let batches = eng3.select_batch(&raw_html, &selectors);
                let outer = Array::new(ctx.clone())?;
                for (idx, nodes) in batches.iter().enumerate() {
                    outer.set(idx, html_nodes_to_js_array(&ctx, nodes)?)?;
                }
                Ok(outer)
            },
        ),
    )?;

    iris_host.set("html", html)?;
    Ok(())
}

fn html_nodes_to_js_array<'js>(ctx: &Ctx<'js>, nodes: &[HtmlNodeV1]) -> JsResult<Array<'js>> {
    let arr = Array::new(ctx.clone())?;
    for (idx, node) in nodes.iter().enumerate() {
        arr.set(idx, html_node_to_js(ctx, node)?)?;
    }
    Ok(arr)
}

fn html_node_to_js<'js>(ctx: &Ctx<'js>, node: &HtmlNodeV1) -> JsResult<Object<'js>> {
    let obj = Object::new(ctx.clone())?;
    obj.set("text", node.text.as_str())?;
    obj.set("html", node.html.as_str())?;
    let attrs = Object::new(ctx.clone())?;
    for (k, v) in &node.attrs {
        attrs.set(k.as_str(), v.as_str())?;
    }
    obj.set("attrs", attrs)?;
    Ok(obj)
}

pub(crate) fn install_proxy_and_log<'js>(
    _ctx: &Ctx<'js>,
    iris_host: &Object<'js>,
    state: &Arc<HostState>,
) -> JsResult<()> {
    let registrar = Arc::clone(&state.stream_proxy);
    iris_host.set(
        "registerProxyStream",
        Func::from(move |ctx: Ctx<'js>, req: Object<'js>| -> JsResult<Promise<'js>> {
            let url: String = req.get("url").map_err(|_| {
                Exception::throw_type(&ctx, "registerProxyStream req.url must be a string")
            })?;
            let headers = extract_headers_from_js(req.get::<_, Value>("headers").ok());
            let ttl_seconds = req
                .get::<_, Option<f64>>("ttlSeconds")
                .ok()
                .flatten()
                .filter(|v| v.is_finite() && *v > 0.0)
                .map(|v| v as u64)
                .unwrap_or(1_800);
            let preserve_headers_on_redirect = req
                .get::<_, Option<bool>>("preserveHeadersOnRedirect")
                .ok()
                .flatten()
                .unwrap_or(true);

            let spec = ProxyStreamSpec {
                url,
                headers,
                ttl_seconds,
                preserve_headers_on_redirect,
            };
            let registrar = Arc::clone(&registrar);
            let (tx, rx) = oneshot::channel();
            tokio::spawn(async move {
                let res = registrar.register_stream(spec).await;
                let _ = tx.send(res);
            });

            Promise::wrap_future(&ctx.clone(), async move {
                let res = rx
                    .await
                    .map_err(|_| "registerProxyStream worker dropped".to_string())
                    .and_then(|inner| inner.map_err(|e| e.to_string()));
                JsProxyResult(res)
            })
        }),
    )?;

    iris_host.set(
        "log",
        Func::from(move |level: String, message: String| {
            emit_host_log(&level, &message);
        }),
    )?;
    Ok(())
}

struct JsProxyResult(Result<String, String>);

impl<'js> rquickjs::IntoJs<'js> for JsProxyResult {
    fn into_js(self, ctx: &Ctx<'js>) -> JsResult<Value<'js>> {
        match self.0 {
            Ok(url) => url.into_js(ctx),
            Err(msg) => Err(Exception::throw_message(ctx, &msg)),
        }
    }
}

pub(crate) fn emit_host_log(level: &str, message: &str) {
    let norm = level.trim().to_ascii_lowercase();
    #[cfg(not(debug_assertions))]
    if !matches!(norm.as_str(), "warn" | "error") {
        return;
    }

    let safe = redact_sensitive_text(message);
    match norm.as_str() {
        "error" => tracing::error!(target: "iris_script::source_pack", "{safe}"),
        "warn" => tracing::warn!(target: "iris_script::source_pack", "{safe}"),
        "debug" => tracing::debug!(target: "iris_script::source_pack", "{safe}"),
        _ => tracing::info!(target: "iris_script::source_pack", "{safe}"),
    }
}

pub(crate) fn redact_sensitive_text(input: &str) -> String {
    const KEYS: [&str; 13] = [
        "authorization",
        "refresh_token",
        "access_token",
        "set-cookie",
        "api_key",
        "password",
        "apikey",
        "passwd",
        "secret",
        "cookie",
        "token",
        "pass",
        "auth",
    ];

    let bytes = input.as_bytes();
    let mut out = String::with_capacity(input.len());
    let mut i = 0;

    while i < bytes.len() {
        let at_boundary = i == 0 || !is_key_char(bytes[i - 1]);
        if at_boundary {
            if let Some((is_quoted, sep_end)) = match_sensitive_kv(input, i, &KEYS) {
                out.push_str(&input[i..sep_end]);
                let val_end = find_value_end(input, sep_end, is_quoted);
                out.push_str("***");
                i = val_end;
                continue;
            }
        }
        let ch = input[i..].chars().next().unwrap_or('\0');
        out.push(ch);
        i += ch.len_utf8();
    }
    out
}

fn is_key_char(b: u8) -> bool {
    b.is_ascii_alphanumeric() || b == b'_' || b == b'-'
}

fn match_sensitive_kv(input: &str, start: usize, keys: &[&str]) -> Option<(bool, usize)> {
    let rest = &input[start..];
    let lower_prefix: String = rest
        .chars()
        .take(24)
        .collect::<String>()
        .to_ascii_lowercase();

    for key in keys {
        if !lower_prefix.starts_with(key) {
            continue;
        }
        let after_key = start + key.len();
        if after_key < input.len() && is_key_char(input.as_bytes()[after_key]) {
            continue;
        }
        let mut idx = after_key;
        let bytes = input.as_bytes();
        if idx < bytes.len() && (bytes[idx] == b'"' || bytes[idx] == b'\'') {
            idx += 1;
        }
        while idx < bytes.len() && bytes[idx] == b' ' {
            idx += 1;
        }
        if idx >= bytes.len() || (bytes[idx] != b':' && bytes[idx] != b'=') {
            continue;
        }
        idx += 1;
        while idx < bytes.len() && bytes[idx] == b' ' {
            idx += 1;
        }
        if idx < bytes.len() && (bytes[idx] == b'"' || bytes[idx] == b'\'') {
            idx += 1;
            return Some((true, idx));
        }
        return Some((false, idx));
    }
    None
}

fn find_value_end(input: &str, start: usize, quoted: bool) -> usize {
    let bytes = input.as_bytes();
    if quoted {
        let mut i = start;
        while i < bytes.len() {
            if (bytes[i] == b'"' || bytes[i] == b'\'') && (i == start || bytes[i - 1] != b'\\') {
                return i;
            }
            i += 1;
        }
        return bytes.len();
    }

    let mut i = start;
    if input[i..].get(..7).map(str::to_ascii_lowercase).as_deref() == Some("bearer ")
        || input[i..].get(..6).map(str::to_ascii_lowercase).as_deref() == Some("basic ")
    {
        if let Some(space) = input[i..].find(' ') {
            i += space + 1;
            while i < bytes.len() && bytes[i] == b' ' {
                i += 1;
            }
        }
    }
    while i < bytes.len() {
        if matches!(
            bytes[i],
            b' ' | b'\t' | b'\r' | b'\n' | b';' | b',' | b'&' | b'"' | b'\'' | b')' | b']' | b'}'
        ) {
            break;
        }
        i += 1;
    }
    i
}
