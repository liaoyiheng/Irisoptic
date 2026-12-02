use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use encoding_rs::Encoding;
use rquickjs::function::Func;
use rquickjs::{Ctx, Exception, Object, Promise, Result as JsResult, TypedArray, Value};
use tokio::sync::oneshot;
use tokio_util::sync::CancellationToken;
use url::Url;

/// ES2020 Web-API polyfills injected into the QuickJS `SourcePackRuntime` context.
///
/// Consumes temporary native host bridges (`__irisNative*`) and removes them from `globalThis`:
/// - `atob` / `btoa`
/// - `TextEncoder` / `TextDecoder` (UTF-8 + GBK/GB18030)
/// - `URL` / `URLSearchParams`
/// - `setTimeout` / `clearTimeout`
/// - `console.{debug,log,info,warn,error}`
pub(crate) const SOURCE_PACK_PRELUDE: &str = r#"
(function (g) {
  var nativeEncodeUtf8 = g.__irisNativeEncodeUtf8;
  var nativeDecodeText = g.__irisNativeDecodeText;
  var nativeParseUrl = g.__irisNativeParseUrl;
  var nativeTimerWait = g.__irisNativeTimerWait;
  var nativeTimerClear = g.__irisNativeTimerClear;

  delete g.__irisNativeEncodeUtf8;
  delete g.__irisNativeDecodeText;
  delete g.__irisNativeParseUrl;
  delete g.__irisNativeTimerWait;
  delete g.__irisNativeTimerClear;

  // --- console -> irisHost.log ---
  function formatArg(v) {
    if (typeof v === "string") return v;
    if (v instanceof Error) {
      return v.name + ": " + v.message + (v.stack ? "\n" + v.stack : "");
    }
    try {
      return JSON.stringify(v);
    } catch (_) {
      return String(v);
    }
  }

  function emitLog(level, args) {
    if (!g.irisHost || typeof g.irisHost.log !== "function") return;
    var parts = [];
    for (var i = 0; i < args.length; i++) {
      parts.push(formatArg(args[i]));
    }
    g.irisHost.log(level, parts.join(" "));
  }

  g.console = {
    debug: function () { emitLog("debug", arguments); },
    log: function () { emitLog("info", arguments); },
    info: function () { emitLog("info", arguments); },
    warn: function () { emitLog("warn", arguments); },
    error: function () { emitLog("error", arguments); }
  };

  // --- atob / btoa ---
  var B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  var B64_LOOKUP = {};
  for (var i = 0; i < B64_CHARS.length; i++) {
    B64_LOOKUP[B64_CHARS.charAt(i)] = i;
  }

  g.btoa = function btoa(str) {
    var s = String(str);
    var out = "";
    for (var i = 0; i < s.length; i += 3) {
      var c1 = s.charCodeAt(i);
      if (c1 > 255) throw new Error("InvalidCharacterError: btoa failed");
      var has2 = i + 1 < s.length;
      var has3 = i + 2 < s.length;
      var c2 = has2 ? s.charCodeAt(i + 1) : 0;
      var c3 = has3 ? s.charCodeAt(i + 2) : 0;
      if (c2 > 255 || c3 > 255) throw new Error("InvalidCharacterError: btoa failed");
      var trip = (c1 << 16) | (c2 << 8) | c3;
      out += B64_CHARS.charAt((trip >> 18) & 63);
      out += B64_CHARS.charAt((trip >> 12) & 63);
      out += has2 ? B64_CHARS.charAt((trip >> 6) & 63) : "=";
      out += has3 ? B64_CHARS.charAt(trip & 63) : "=";
    }
    return out;
  };

  g.atob = function atob(input) {
    var clean = String(input).replace(/[\t\n\f\r ]+/g, "");
    if (clean.length % 4 === 1) {
      throw new Error("InvalidCharacterError: atob failed");
    }
    var pad = 0;
    if (clean.endsWith("==")) { pad = 2; clean = clean.slice(0, -2); }
    else if (clean.endsWith("=")) { pad = 1; clean = clean.slice(0, -1); }
    var out = "";
    var buf = 0;
    var bits = 0;
    for (var i = 0; i < clean.length; i++) {
      var val = B64_LOOKUP[clean.charAt(i)];
      if (val === undefined) throw new Error("InvalidCharacterError: atob failed");
      buf = (buf << 6) | val;
      bits += 6;
      if (bits >= 8) {
        bits -= 8;
        out += String.fromCharCode((buf >> bits) & 255);
      }
    }
    if (pad > 0 && bits >= 8) {
      out = out.slice(0, out.length);
    }
    return out;
  };

  // --- TextEncoder / TextDecoder ---
  function TextEncoder() { this.encoding = "utf-8"; }
  TextEncoder.prototype.encode = function (input) {
    return new Uint8Array(nativeEncodeUtf8(input === undefined ? "" : String(input)));
  };
  TextEncoder.prototype.encodeInto = function (source, destination) {
    var encoded = this.encode(source);
    var written = Math.min(encoded.length, destination.length);
    destination.set(encoded.subarray(0, written));
    return { read: String(source || "").length, written: written };
  };

  function TextDecoder(label, options) {
    var enc = (label === undefined || label === null ? "utf-8" : String(label)).trim().toLowerCase();
    this.encoding = enc || "utf-8";
    this.fatal = !!(options && options.fatal);
    this.ignoreBOM = !!(options && options.ignoreBOM);
  }
  TextDecoder.prototype.decode = function (input) {
    if (input === undefined || input === null) return "";
    var bytes = input instanceof Uint8Array ? input
      : ArrayBuffer.isView(input) ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
      : new Uint8Array(input);
    return nativeDecodeText(bytes, this.encoding, this.fatal, this.ignoreBOM);
  };
  g.TextEncoder = TextEncoder;
  g.TextDecoder = TextDecoder;

  // --- URLSearchParams / URL ---
  function encodeQueryComponent(s) { return encodeURIComponent(String(s)).replace(/%20/g, "+"); }
  function decodeQueryComponent(s) { return decodeURIComponent(String(s).replace(/\+/g, " ")); }

  function URLSearchParams(init) {
    this._entries = [];
    this._onChange = null;
    if (init === undefined || init === null) return;
    if (typeof init === "string") {
      var raw = init.charAt(0) === "?" ? init.slice(1) : init;
      if (raw.length > 0) {
        var pairs = raw.split("&");
        for (var i = 0; i < pairs.length; i++) {
          var part = pairs[i];
          if (!part) continue;
          var eq = part.indexOf("=");
          if (eq === -1) this._entries.push([decodeQueryComponent(part), ""]);
          else this._entries.push([decodeQueryComponent(part.slice(0, eq)), decodeQueryComponent(part.slice(eq + 1))]);
        }
      }
    } else if (init instanceof URLSearchParams) {
      for (var i = 0; i < init._entries.length; i++) this._entries.push([init._entries[i][0], init._entries[i][1]]);
    } else if (Array.isArray(init)) {
      for (var i = 0; i < init.length; i++) {
        if (!init[i] || init[i].length !== 2) throw new TypeError("URLSearchParams pair must have length 2");
        this._entries.push([String(init[i][0]), String(init[i][1])]);
      }
    } else if (typeof init === "object") {
      var keys = Object.keys(init);
      for (var i = 0; i < keys.length; i++) this._entries.push([String(keys[i]), String(init[keys[i]])]);
    }
  }
  URLSearchParams.prototype._notify = function () {
    if (typeof this._onChange === "function") this._onChange(this.toString());
  };
  URLSearchParams.prototype.append = function (name, value) {
    this._entries.push([String(name), String(value)]);
    this._notify();
  };
  URLSearchParams.prototype.delete = function (name) {
    var k = String(name);
    this._entries = this._entries.filter(function (e) { return e[0] !== k; });
    this._notify();
  };
  URLSearchParams.prototype.get = function (name) {
    var k = String(name);
    for (var i = 0; i < this._entries.length; i++) if (this._entries[i][0] === k) return this._entries[i][1];
    return null;
  };
  URLSearchParams.prototype.getAll = function (name) {
    var k = String(name), res = [];
    for (var i = 0; i < this._entries.length; i++) if (this._entries[i][0] === k) res.push(this._entries[i][1]);
    return res;
  };
  URLSearchParams.prototype.has = function (name) { return this.get(name) !== null; };
  URLSearchParams.prototype.set = function (name, value) {
    var k = String(name), v = String(value), replaced = false, next = [];
    for (var i = 0; i < this._entries.length; i++) {
      if (this._entries[i][0] === k) {
        if (!replaced) { next.push([k, v]); replaced = true; }
      } else next.push(this._entries[i]);
    }
    if (!replaced) next.push([k, v]);
    this._entries = next;
    this._notify();
  };
  URLSearchParams.prototype.sort = function () {
    this._entries.sort(function (a, b) { return a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0; });
    this._notify();
  };
  URLSearchParams.prototype.toString = function () {
    return this._entries.map(function (e) { return encodeQueryComponent(e[0]) + "=" + encodeQueryComponent(e[1]); }).join("&");
  };
  URLSearchParams.prototype.keys = function () { return this._entries.map(function (e) { return e[0]; })[Symbol.iterator](); };
  URLSearchParams.prototype.values = function () { return this._entries.map(function (e) { return e[1]; })[Symbol.iterator](); };
  URLSearchParams.prototype.entries = function () { return this._entries.map(function (e) { return [e[0], e[1]]; })[Symbol.iterator](); };
  URLSearchParams.prototype[Symbol.iterator] = URLSearchParams.prototype.entries;
  URLSearchParams.prototype.forEach = function (cb, thisArg) {
    for (var i = 0; i < this._entries.length; i++) cb.call(thisArg, this._entries[i][1], this._entries[i][0], this);
  };
  Object.defineProperty(URLSearchParams.prototype, "size", { get: function () { return this._entries.length; } });

  function URL(url, base) {
    var parsed = nativeParseUrl(String(url), base === undefined ? null : String(base));
    this.protocol = parsed.protocol;
    this.username = parsed.username;
    this.password = parsed.password;
    this.host = parsed.host;
    this.hostname = parsed.hostname;
    this.port = parsed.port;
    this.pathname = parsed.pathname;
    this._search = parsed.search;
    this.hash = parsed.hash;
    this.origin = parsed.origin;

    var self = this;
    var sp = new URLSearchParams(parsed.search);
    sp._onChange = function (q) {
      self._search = q ? "?" + q : "";
    };
    this.searchParams = sp;
  }
  Object.defineProperty(URL.prototype, "search", {
    get: function () { return this._search; },
    set: function (val) {
      var s = String(val || "");
      if (s && s.charAt(0) !== "?") s = "?" + s;
      this._search = s === "?" ? "" : s;
      var nextSp = new URLSearchParams(this._search);
      this.searchParams._entries = nextSp._entries;
    }
  });
  Object.defineProperty(URL.prototype, "href", {
    get: function () {
      var auth = this.username ? this.username + (this.password ? ":" + this.password : "") + "@" : "";
      var authority = this.host ? "//" + auth + this.host : (this.protocol === "file:" ? "//" : "");
      return this.protocol + authority + this.pathname + this._search + this.hash;
    },
    set: function (val) {
      var next = new URL(String(val));
      this.protocol = next.protocol;
      this.username = next.username;
      this.password = next.password;
      this.host = next.host;
      this.hostname = next.hostname;
      this.port = next.port;
      this.pathname = next.pathname;
      this.search = next.search;
      this.hash = next.hash;
      this.origin = next.origin;
    }
  });
  URL.prototype.toString = function () { return this.href; };
  URL.prototype.toJSON = function () { return this.href; };

  g.URLSearchParams = URLSearchParams;
  g.URL = URL;

  // --- setTimeout / clearTimeout ---
  var nextTimerId = 1;
  var activeTimers = new Set();

  g.setTimeout = function setTimeout(fn, delay) {
    var args = Array.prototype.slice.call(arguments, 2);
    var id = nextTimerId++;
    activeTimers.add(id);
    nativeTimerWait(id, Number(delay) || 0).then(function (fired) {
      if (!fired || !activeTimers.has(id)) return;
      activeTimers.delete(id);
      if (typeof fn === "function") {
        fn.apply(undefined, args);
      }
    });
    return id;
  };

  g.clearTimeout = function clearTimeout(id) {
    var num = Number(id);
    if (activeTimers.delete(num)) {
      nativeTimerClear(num);
    }
  };
})(globalThis);
"#;

pub(crate) fn install_prelude_natives<'js>(
    ctx: &Ctx<'js>,
    active_timers: &Arc<Mutex<HashMap<u64, CancellationToken>>>,
) -> JsResult<()> {
    let globals = ctx.globals();

    globals.set(
        "__irisNativeEncodeUtf8",
        Func::from(|input: String| -> Vec<u8> { input.into_bytes() }),
    )?;

    globals.set(
        "__irisNativeDecodeText",
        Func::from(
            |ctx: Ctx<'js>,
             bytes_val: Value<'js>,
             label: String,
             fatal: bool,
             ignore_bom: bool|
             -> JsResult<String> {
                let raw: Vec<u8> = if let Some(ta) = bytes_val
                    .as_object()
                    .and_then(|o| TypedArray::<u8>::from_object(o.clone()).ok())
                {
                    unsafe { ta.as_bytes() }.map(|s| s.to_vec()).unwrap_or_default()
                } else {
                    Vec::<u8>::default()
                };
                decode_text_with_label(&ctx, &raw, &label, fatal, ignore_bom)
            },
        ),
    )?;

    globals.set(
        "__irisNativeParseUrl",
        Func::from(
            |ctx: Ctx<'js>, raw: String, base: Option<String>| -> JsResult<Object<'js>> {
                parse_url_parts(&ctx, &raw, base.as_deref())
            },
        ),
    )?;

    let timers_wait = Arc::clone(active_timers);
    globals.set(
        "__irisNativeTimerWait",
        Func::from(move |ctx: Ctx<'js>, id: u64, delay_ms: f64| -> JsResult<Promise<'js>> {
            let ms = if delay_ms.is_finite() && delay_ms > 0.0 {
                (delay_ms as u64).min(86_400_000)
            } else {
                0
            };
            let cancel = CancellationToken::new();
            if let Ok(mut guard) = timers_wait.lock() {
                guard.insert(id, cancel.clone());
            }
            let timers_done = Arc::clone(&timers_wait);
            let (tx, rx) = oneshot::channel();
            tokio::spawn(async move {
                let fired = if ms == 0 {
                    !cancel.is_cancelled()
                } else {
                    tokio::select! {
                        _ = cancel.cancelled() => false,
                        _ = tokio::time::sleep(Duration::from_millis(ms)) => true,
                    }
                };
                if let Ok(mut guard) = timers_done.lock() {
                    guard.remove(&id);
                }
                let _ = tx.send(fired);
            });
            Promise::wrap_future(&ctx.clone(), async move {
                Ok::<bool, rquickjs::Error>(rx.await.unwrap_or(false))
            })
        }),
    )?;

    let timers_clear = Arc::clone(active_timers);
    globals.set(
        "__irisNativeTimerClear",
        Func::from(move |id: u64| {
            if let Ok(mut guard) = timers_clear.lock() {
                if let Some(tok) = guard.remove(&id) {
                    tok.cancel();
                }
            }
        }),
    )?;

    Ok(())
}

fn decode_text_with_label<'js>(
    ctx: &Ctx<'js>,
    raw: &[u8],
    label: &str,
    fatal: bool,
    ignore_bom: bool,
) -> JsResult<String> {
    let enc = Encoding::for_label(label.trim().as_bytes())
        .ok_or_else(|| Exception::throw_range(ctx, &format!("unsupported encoding: {label}")))?;
    let slice = if !ignore_bom && raw.starts_with(&[0xEF, 0xBB, 0xBF]) && enc == encoding_rs::UTF_8 {
        &raw[3..]
    } else {
        raw
    };
    if fatal {
        let (cow, had_errors) = enc.decode_without_bom_handling(slice);
        if had_errors {
            return Err(Exception::throw_type(ctx, "invalid byte sequence for encoding"));
        }
        Ok(cow.into_owned())
    } else {
        let (cow, _, _) = enc.decode(raw);
        Ok(cow.into_owned())
    }
}

fn parse_url_parts<'js>(
    ctx: &Ctx<'js>,
    raw: &str,
    base: Option<&str>,
) -> JsResult<Object<'js>> {
    let parsed = match base {
        Some(base_raw) => {
            let base_url = Url::parse(base_raw)
                .map_err(|e| Exception::throw_type(ctx, &format!("Invalid base URL: {e}")))?;
            base_url
                .join(raw)
                .map_err(|e| Exception::throw_type(ctx, &format!("Invalid URL: {e}")))?
        }
        None => Url::parse(raw)
            .map_err(|e| Exception::throw_type(ctx, &format!("Invalid URL: {e}")))?,
    };

    let hostname = parsed.host_str().unwrap_or("");
    let port = parsed.port().map(|p| p.to_string()).unwrap_or_default();
    let host = if port.is_empty() {
        hostname.to_string()
    } else {
        format!("{hostname}:{port}")
    };
    let search = parsed
        .query()
        .filter(|q| !q.is_empty())
        .map(|q| format!("?{q}"))
        .unwrap_or_default();
    let hash = parsed
        .fragment()
        .filter(|f| !f.is_empty())
        .map(|f| format!("#{f}"))
        .unwrap_or_default();

    let obj = Object::new(ctx.clone())?;
    obj.set("protocol", format!("{}:", parsed.scheme()))?;
    obj.set("username", parsed.username())?;
    obj.set("password", parsed.password().unwrap_or(""))?;
    obj.set("host", host)?;
    obj.set("hostname", hostname)?;
    obj.set("port", port)?;
    obj.set("pathname", parsed.path())?;
    obj.set("search", search)?;
    obj.set("hash", hash)?;
    obj.set("origin", parsed.origin().ascii_serialization())?;
    Ok(obj)
}
