use std::{collections::HashMap, sync::Arc, time::Duration};

use encoding_rs::Encoding;
use parking_lot::Mutex;
use rquickjs::{Ctx, Exception, Object, Promise, Result, TypedArray, function::{Func, Opt}};
use tokio::{runtime::Handle, sync::oneshot};
use tokio_util::sync::CancellationToken;
use url::Url;

pub(crate) const SOURCE_PACK_PRELUDE: &str = r#"
(function (g) {
  'use strict';
  const encodeUtf8 = g.__irisNativeEncodeUtf8;
  const decodeText = g.__irisNativeDecodeText;
  const parseUrl = g.__irisNativeParseUrl;
  const waitTimer = g.__irisNativeTimerWait;
  const clearTimer = g.__irisNativeTimerClear;
  for (const name of ['EncodeUtf8', 'DecodeText', 'ParseUrl', 'TimerWait', 'TimerClear']) {
    delete g['__irisNative' + name];
  }

  function formatLog(value) {
    if (typeof value === 'string') return value;
    if (value instanceof Error) return value.stack || String(value);
    try { return JSON.stringify(value) ?? String(value); }
    catch (_) { return String(value); }
  }
  g.console = Object.fromEntries(['debug', 'log', 'info', 'warn', 'error'].map(level => [
    level, (...args) => g.irisHost?.log?.(level === 'log' ? 'info' : level, args.map(formatLog).join(' '))
  ]));

  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  function invalidBase64() {
    const error = new Error('Invalid base64 data');
    error.name = 'InvalidCharacterError';
    return error;
  }
  g.btoa = function btoa(input) {
    const text = String(input);
    let out = '';
    for (let i = 0; i < text.length; i += 3) {
      const a = text.charCodeAt(i), b = text.charCodeAt(i + 1) || 0, c = text.charCodeAt(i + 2) || 0;
      if ((a | b | c) > 255) throw invalidBase64();
      out += alphabet[a >> 2] + alphabet[((a & 3) << 4) | (b >> 4)];
      out += i + 1 < text.length ? alphabet[((b & 15) << 2) | (c >> 6)] : '=';
      out += i + 2 < text.length ? alphabet[c & 63] : '=';
    }
    return out;
  };
  g.atob = function atob(input) {
    let text = String(input).replace(/[\t\n\f\r ]/g, '');
    if (text.length % 4 === 0) text = text.replace(/={1,2}$/, '');
    if (text.length % 4 === 1 || /[^A-Za-z0-9+/]/.test(text)) throw invalidBase64();
    let out = '', bits = 0, buffer = 0;
    for (const char of text) {
      buffer = (buffer << 6) | alphabet.indexOf(char);
      bits += 6;
      if (bits >= 8) {
        bits -= 8;
        out += String.fromCharCode((buffer >> bits) & 255);
      }
    }
    return out;
  };

  function scalarString(value) { return String(value).replace(/[\uD800-\uDFFF]/gu, '\uFFFD'); }
  class TextEncoder {
    get encoding() { return 'utf-8'; }
    encode(input = '') { return encodeUtf8(scalarString(input)); }
    encodeInto(source, destination) {
      if (!(destination instanceof Uint8Array)) throw new TypeError('Expected Uint8Array');
      let read = 0, written = 0;
      for (const scalar of scalarString(source)) {
        const code = scalar.codePointAt(0);
        const size = code < 0x80 ? 1 : code < 0x800 ? 2 : code < 0x10000 ? 3 : 4;
        if (written + size > destination.length) break;
        read += scalar.length;
        written += size;
      }
      destination.set(this.encode(String(source).slice(0, read)));
      return { read, written };
    }
  }
  class TextDecoder {
    constructor(label = 'utf-8', options = {}) {
      this.encoding = decodeText(null, String(label), false, false);
      this.fatal = Boolean(options.fatal);
      this.ignoreBOM = Boolean(options.ignoreBOM);
    }
    decode(input = new Uint8Array()) {
      if (input instanceof ArrayBuffer) input = new Uint8Array(input);
      else if (ArrayBuffer.isView(input) && !(input instanceof Uint8Array)) {
        input = new Uint8Array(input.buffer, input.byteOffset, input.byteLength);
      }
      if (!(input instanceof Uint8Array)) throw new TypeError('Expected a buffer or buffer view');
      return decodeText(input, this.encoding, this.fatal, this.ignoreBOM);
    }
  }
  g.TextEncoder = TextEncoder;
  g.TextDecoder = TextDecoder;

  const utf8 = new TextEncoder();
  const utf8Decoder = new TextDecoder('utf-8', { ignoreBOM: true });
  function encodeQuery(text) {
    return encodeURIComponent(text).replace(/%20/g, '+')
      .replace(/[!'()~]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase());
  }
  function decodeQuery(text) {
    const bytes = utf8.encode(text.replace(/\+/g, ' '));
    let write = 0;
    for (let read = 0; read < bytes.length; read++) {
      const byte = bytes[read];
      if (byte === 37 && read + 2 < bytes.length) {
        const pair = String.fromCharCode(bytes[read + 1], bytes[read + 2]);
        if (/^[0-9a-f]{2}$/i.test(pair)) {
          bytes[write++] = parseInt(pair, 16);
          read += 2;
          continue;
        }
      }
      bytes[write++] = byte;
    }
    return utf8Decoder.decode(bytes.subarray(0, write));
  }

  class URLSearchParams {
    constructor(init = '') {
      this._entries = [];
      if (init == null) return;
      if (typeof init === 'object') {
        const entries = typeof init[Symbol.iterator] === 'function' ? init : Object.entries(init);
        for (const entry of entries) {
          const pair = Array.from(entry, scalarString);
          if (pair.length !== 2) throw new TypeError('Expected a name and value');
          this._entries.push(pair);
        }
        return;
      }
      for (const part of String(init).replace(/^\?/, '').split('&')) {
        if (!part) continue;
        const equal = part.indexOf('=');
        const name = equal < 0 ? part : part.slice(0, equal);
        this._entries.push([decodeQuery(name), equal < 0 ? '' : decodeQuery(part.slice(equal + 1))]);
      }
    }
    get size() { return this._entries.length; }
    append(name, value) {
      this._entries.push([scalarString(name), scalarString(value)]);
      this._update?.();
    }
    delete(name, value) {
      const key = scalarString(name), match = value === undefined ? undefined : scalarString(value);
      this._entries = this._entries.filter(([k, v]) => k !== key || (match !== undefined && v !== match));
      this._update?.();
    }
    get(name) {
      const key = scalarString(name);
      return this._entries.find(([k]) => k === key)?.[1] ?? null;
    }
    getAll(name) {
      const key = scalarString(name);
      return this._entries.filter(([k]) => k === key).map(([, v]) => v);
    }
    has(name, value) {
      const key = scalarString(name), match = value === undefined ? undefined : scalarString(value);
      return this._entries.some(([k, v]) => k === key && (match === undefined || v === match));
    }
    set(name, value) {
      const key = scalarString(name), text = scalarString(value);
      let found = false;
      this._entries = this._entries.filter(entry => {
        if (entry[0] !== key) return true;
        if (found) return false;
        found = true;
        entry[1] = text;
        return true;
      });
      if (!found) this._entries.push([key, text]);
      this._update?.();
    }
    sort() {
      this._entries.sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0);
      this._update?.();
    }
    *entries() {
      for (let i = 0; i < this._entries.length; i++) yield this._entries[i].slice();
    }
    *keys() { for (const [name] of this) yield name; }
    *values() { for (const [, value] of this) yield value; }
    [Symbol.iterator]() { return this.entries(); }
    forEach(callback, thisArg) { for (const [k, v] of this) callback.call(thisArg, v, k, this); }
    toString() { return this._entries.map(([k, v]) => encodeQuery(k) + '=' + encodeQuery(v)).join('&'); }
  }

  class URL {
    constructor(input, base) {
      this._parts = parseUrl(scalarString(input), base === undefined ? null : scalarString(base));
      this._params = new URLSearchParams(this.search);
      this._params._update = () => {
        this._parts = parseUrl(this.href, null, 'search', this._params.toString());
      };
    }
    _replace(field, value) {
      this._parts = parseUrl(this.href, null, field, scalarString(value));
      if (field === 'search' || field === 'href') {
        this._params._entries = new URLSearchParams(this.search)._entries;
      }
    }
    get origin() { return this._parts.origin; }
    get searchParams() { return this._params; }
    toString() { return this.href; }
    toJSON() { return this.href; }
  }
  for (const field of ['href', 'protocol', 'username', 'password', 'host', 'hostname', 'port', 'pathname', 'search', 'hash']) {
    Object.defineProperty(URL.prototype, field, {
      get() { return this._parts[field]; },
      set(value) { this._replace(field, value); },
      enumerable: true, configurable: true
    });
  }
  g.URL = URL;
  g.URLSearchParams = URLSearchParams;

  let nextTimerId = 1;
  const activeTimers = new Set();
  g.setTimeout = function setTimeout(callback, delay = 0, ...args) {
    if (typeof callback !== 'function') throw new TypeError('Expected a timer callback');
    const id = nextTimerId++;
    const pending = waitTimer(id, Number(delay));
    activeTimers.add(id);
    pending.then(fired => {
      if (activeTimers.delete(id) && fired) callback.apply(g, args);
    });
    return id;
  };
  g.clearTimeout = function clearTimeout(id) {
    const number = Number(id);
    if (activeTimers.delete(number)) clearTimer(number);
  };
})(globalThis);
"#;

pub(crate) fn install_prelude_natives<'js>(
    ctx: &Ctx<'js>,
    tokio_handle: Handle,
    active_timers: &Arc<Mutex<HashMap<u64, CancellationToken>>>,
) -> Result<()> {
    let globals = ctx.globals();
    globals.set("__irisNativeEncodeUtf8", Func::from(|ctx: Ctx<'js>, input: String| {
        TypedArray::<u8>::new(ctx, input.into_bytes())
    }))?;
    globals.set("__irisNativeDecodeText", Func::from(decode_text))?;
    globals.set("__irisNativeParseUrl", Func::from(parse_url))?;

    let timers = Arc::clone(active_timers);
    globals.set("__irisNativeTimerWait", Func::from(move |ctx: Ctx<'js>, id: u64, delay: f64| {
        let (mut tx, rx) = oneshot::channel();
        let promise = Promise::wrap_future(&ctx.clone(), async move { rx.await.unwrap_or(false) })?;
        let cancel = CancellationToken::new();
        if let Some(previous) = timers.lock().insert(id, cancel.clone()) {
            previous.cancel();
        }
        let timers = Arc::clone(&timers);
        let delay = if delay.is_finite() { (delay as u64).min(86_400_000) } else { 0 };
        let delay = Duration::from_millis(delay);
        tokio_handle.spawn(async move {
            tokio::select! {
                _ = cancel.cancelled() => {},
                _ = tokio::time::sleep(delay) => {},
                _ = tx.closed() => {},
            }
            let fired = {
                let mut active = timers.lock();
                if cancel.is_cancelled() {
                    false
                } else {
                    active.remove(&id);
                    true
                }
            };
            let _ = tx.send(fired);
        });
        Ok::<_, rquickjs::Error>(promise)
    }))?;
    let timers = Arc::clone(active_timers);
    globals.set("__irisNativeTimerClear", Func::from(move |id: u64| {
        let mut active = timers.lock();
        if let Some(cancel) = active.remove(&id) {
            cancel.cancel();
        }
    }))
}

fn decode_text<'js>(
    ctx: Ctx<'js>, input: Option<Object<'js>>, label: String, fatal: bool, ignore_bom: bool,
) -> Result<String> {
    let encoding = Encoding::for_label_no_replacement(label.as_bytes())
        .ok_or_else(|| Exception::throw_range(&ctx, "Unsupported text encoding"))?;
    let Some(input) = input else { return Ok(encoding.name().to_ascii_lowercase()); };
    let array = TypedArray::<u8>::from_object(input)?;
    // The backing buffer is used only for decoding, with no JavaScript calls while borrowed.
    let bytes = unsafe { array.as_bytes() }
        .ok_or_else(|| Exception::throw_type(&ctx, "Detached text buffer"))?;
    let (text, errors) = if ignore_bom {
        encoding.decode_without_bom_handling(bytes)
    } else {
        encoding.decode_with_bom_removal(bytes)
    };
    if fatal && errors {
        return Err(Exception::throw_type(&ctx, "Invalid byte sequence"));
    }
    Ok(text.into_owned())
}

fn parse_url<'js>(
    ctx: Ctx<'js>, raw: String, base: Option<String>, field: Opt<String>, value: Opt<String>,
) -> Result<Object<'js>> {
    let invalid = |_| Exception::throw_type(&ctx, "Invalid URL");
    let base = base.as_deref().map(Url::parse).transpose().map_err(invalid)?;
    let mut url = Url::options().base_url(base.as_ref()).parse(&raw).map_err(invalid)?;
    if let (Some(field), Some(value)) = (field.0, value.0) {
        update_url(&mut url, &field, &value).map_err(|()| Exception::throw_type(&ctx, "Invalid URL"))?;
    }
    let parts = Object::new(ctx)?;
    let hostname = url.host_str().unwrap_or_default();
    let port = url.port().map(|port| port.to_string()).unwrap_or_default();
    let host = url.port().map_or_else(|| hostname.to_owned(), |port| format!("{hostname}:{port}"));
    parts.set("href", url.as_str())?;
    parts.set("origin", url.origin().ascii_serialization())?;
    parts.set("protocol", format!("{}:", url.scheme()))?;
    parts.set("username", url.username())?;
    parts.set("password", url.password().unwrap_or_default())?;
    parts.set("hostname", hostname)?;
    parts.set("host", host)?;
    parts.set("port", port)?;
    parts.set("pathname", url.path())?;
    parts.set("search", url_suffix('?', url.query()))?;
    parts.set("hash", url_suffix('#', url.fragment()))?;
    Ok(parts)
}

fn url_suffix(prefix: char, part: Option<&str>) -> String {
    part.filter(|text| !text.is_empty()).map(|text| format!("{prefix}{text}")).unwrap_or_default()
}

fn update_url(url: &mut Url, field: &str, value: &str) -> std::result::Result<(), ()> {
    match field {
        "href" => *url = Url::parse(value).map_err(|_| ())?,
        "protocol" => { let _ = url::quirks::set_protocol(url, value); }
        "username" => { let _ = url.set_username(value); }
        "password" => { let _ = url.set_password(Some(value)); }
        "host" => { let _ = url::quirks::set_host(url, value); }
        "hostname" => { let _ = url::quirks::set_hostname(url, value); }
        "port" => { let _ = url::quirks::set_port(url, value); }
        "pathname" => url::quirks::set_pathname(url, value),
        "search" => url::quirks::set_search(url, value),
        "hash" => url::quirks::set_hash(url, value),
        _ => return Err(()),
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use rquickjs::{AsyncContext, AsyncRuntime};

    #[tokio::test]
    async fn prelude_uses_native_codecs_urls_and_cancellable_timers() {
        let runtime = AsyncRuntime::new().unwrap();
        let context = AsyncContext::full(&runtime).await.unwrap();
        let timers = Arc::new(Mutex::new(HashMap::new()));
        context.with(|ctx| {
            install_prelude_natives(&ctx, Handle::current(), &timers).unwrap();
            ctx.eval::<(), _>(SOURCE_PACK_PRELUDE).unwrap();
            ctx.eval::<(), _>(r#"
              globalThis.results = [];
              globalThis.irisHost = { log: (...args) => results.push(args.join(':')) };
              console.log('ready');
              const bytes = new TextEncoder().encode('x中文');
              results.push(new TextDecoder().decode(bytes.subarray(1)));
              results.push(atob(btoa('café')));
              const url = new URL('../v?q=%FF', 'https://example.com/a/b');
              results.push(url.searchParams.get('q'));
              url.searchParams.set('q', 'a b~');
              results.push(url.href);
              clearTimeout(setTimeout(() => results.push('cancelled'), 60_000));
              setTimeout(value => results.push(value), 0, 'fired');
            "#).unwrap();
        }).await;
        tokio::time::timeout(Duration::from_secs(2), runtime.idle()).await.unwrap();
        let actual: String = context.with(|ctx| ctx.eval("results.join('|')").unwrap()).await;
        assert_eq!(actual, "info:ready|中文|café|�|https://example.com/v?q=a+b%7E|fired");
        assert!(timers.lock().is_empty());
    }
}
