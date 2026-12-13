# 源包播放与原生代理插件 v2

## `manifest.json`

`playMode` 默认为 `"host"`，沿用宿主的播放解析与代理流程。`"pack"` 将详情展开、直链、HLS、网盘代理和嗅探决策交给源包。原生代理可通过 `proxyPlugin` 声明。

```json
{
  "contractVersion": 2,
  "hostApiVersion": 2,
  "requires": ["playMode", "panCreds", "storage", "packProxy", "sniff"],
  "playMode": "pack",
  "proxyPlugin": {
    "version": "1.0.0",
    "abi": 1,
    "artifacts": {
      "android-arm64-v8a": {
        "url": "https://example.com/1.0.0/android-arm64-v8a/libiris_pack_proxy.so",
        "sha256": "0000000000000000000000000000000000000000000000000000000000000000",
        "size": 0
      },
      "android-armeabi-v7a": {
        "url": "https://example.com/1.0.0/android-armeabi-v7a/libiris_pack_proxy.so",
        "sha256": "0000000000000000000000000000000000000000000000000000000000000000"
      },
      "android-x86_64": {
        "url": "https://example.com/1.0.0/android-x86_64/libiris_pack_proxy.so",
        "sha256": "0000000000000000000000000000000000000000000000000000000000000000"
      },
      "windows-x86_64": {
        "url": "https://example.com/1.0.0/windows-x86_64/iris_pack_proxy.dll",
        "sha256": "0000000000000000000000000000000000000000000000000000000000000000"
      }
    }
  }
}
```

- `hostApiVersion > 2` 或 `requires` 中存在宿主不支持的能力时，安装失败。
- `proxyPlugin.abi` 缺省为 `1`，非 `1` 拒绝加载。当前 ABI 未出现在 `artifacts` 中时静默降级为无插件模式，安装继续。
- `sha256` 是动态库字节的权威校验值。`size` 可省略或为 `0`，仅为正数时作为制品字节数参考。发布时用实际的 64 位十六进制摘要替换示例占位值。

## 本地 HTTP 控制面

插件必须仅绑定 `127.0.0.1`。控制端点校验 `Authorization: Bearer <controlToken>`，缺失或不匹配返回 `401`。播放端点先校验查询参数 `t=<streamToken>`，缺失或不匹配返回 `401`，然后校验任务 `id`，缺失、未知、已删除或过期返回 `403`。

| 端点 | 行为 |
| --- | --- |
| `GET /health` | 验证代理可用性。 |
| `POST /task` | 注册代理任务，提供后续播放与释放任务所需的信息。 |
| `DELETE /task/{id}` | 释放指定任务，使其播放地址失效。 |
| `GET /stream?id=&t=` | 读取有效任务的媒体流。HLS 任务提供清单与播放所需内容。 |

`POST /task` 接收 `{ url, headers, kind: "direct" | "hls" | "pan", format, ttlSeconds }`。`url` 是上游地址，`headers` 包含上游请求头，`format` 描述媒体格式，`ttlSeconds` 是任务有效期（秒）。由插件校验任务输入。源包使用注册后的播放地址，`controlToken` 留在控制请求头中，`streamToken` 只交给本地播放端点。避免在日志中记录这两种令牌、完整播放地址和凭据。

```json
{"url":"https://media.example.com/episode.mp4","headers":{},"kind":"direct","format":"mp4","ttlSeconds":600}
```

错误响应统一为 `{ "error": { "code": "BAD_REQUEST", "message": "Invalid task" } }`。

| 错误码 | 含义 |
| --- | --- |
| `UPSTREAM_403` | 上游拒绝访问。 |
| `UPSTREAM_404` | 上游资源不存在。 |
| `UPSTREAM_5XX` | 上游服务器错误。 |
| `DNS_FAIL` | 域名解析失败。 |
| `TLS_FAIL` | TLS 连接失败。 |
| `TIMEOUT` | 操作超时。 |
| `BAD_REQUEST` | 请求无效。 |
| `UNSUPPORTED` | 请求的操作或格式不受支持。 |
| `INTERNAL` | 插件内部错误。 |

## C ABI 与 JSON

前五个导出符号必选，凭据回写可选。所有导出函数内部必须使用 `catch_unwind` 拦截 panic。插件的 release profile 必须设置 `panic = "unwind"`，严禁 `panic = "abort"`。字符串参数指向以 NUL 结尾的 UTF-8 字符串，接收方需要跨调用使用时必须复制。`stop()` 在返回前退出工作线程并结束回调，宿主随后可卸载动态库。

```rust
use std::ffi::{c_char, c_void};

type IrisCredsWritebackFn = extern "C" fn(
    user_data: *mut c_void,
    pan_id: *const c_char,
    creds_json: *const c_char,
);

extern "C" {
    fn iris_pack_proxy_abi_version() -> i32;
    fn iris_pack_proxy_start(config_json: *const c_char) -> i32;
    fn iris_pack_proxy_update_creds(creds_json: *const c_char) -> i32;
    fn iris_pack_proxy_port() -> i32;
    fn iris_pack_proxy_stop();
    fn iris_pack_proxy_set_creds_callback(
        cb: Option<IrisCredsWritebackFn>, user_data: *mut c_void,
    ) -> i32;
}
```

| 函数 | 行为 |
| --- | --- |
| `iris_pack_proxy_abi_version` | 返回 `1`。 |
| `iris_pack_proxy_start` | 读取配置并启动代理，按下表返回端口或错误码。 |
| `iris_pack_proxy_update_creds` | 热更新完整的 `panCreds` 映射。返回 `0` 表示成功，非零表示失败。 |
| `iris_pack_proxy_port` | 返回当前端口，未运行返回 `0`。 |
| `iris_pack_proxy_stop` | 停止代理，释放端口并回收线程。 |
| `iris_pack_proxy_set_creds_callback`（可选） | 注册回调和宿主上下文指针，`None` 清除注册。返回 `0` 表示成功，非零表示失败。回写时原样传入 `user_data`，另传网盘 ID 及该网盘的凭据对象 JSON。 |

| `start` 返回值 | 含义 |
| --- | --- |
| `1..=65535` | 实际监听端口。 |
| `-1` | 空指针或非法 UTF-8。 |
| `-2` | JSON 无效或缺少字段。 |
| `-3` | 绑定失败。 |
| `-4` | 内部 panic。 |
| `-5` | 启动中。 |

`dataDir` 和 `cacheDir` 是宿主为插件提供的数据目录和缓存目录。`platform` 使用清单中的平台键。`panCreds` 为网盘 ID 到凭据字段对象的映射，凭据字段值为字符串。无凭据时使用 `{}`。`update_creds` 直接接收 `panCreds` 对象，省略的网盘随快照替换移除。回调仅回写插件自行刷新的单盘凭据，调用前释放凭据锁。

```json
{
  "packId": "example.pack",
  "dataDir": "/example/pack/data",
  "cacheDir": "/example/pack/cache",
  "platform": "android-arm64-v8a",
  "controlToken": "<controlToken>",
  "streamToken": "<streamToken>",
  "panCreds": {}
}
```

## `irisHost` JavaScript API

| API | v2 行为 |
| --- | --- |
| `irisHost.apiVersion` | `2`。 |
| `irisHost.capabilities` | `["playMode", "panCreds", "storage", "packProxy", "sniff"]`。 |
| `irisHost.ensurePackProxy(timeoutMs?: number) -> Promise<string>` | 等待插件就绪的推荐入口。合并并发等待，返回当前基础地址。失败或超时解析为 `""`，不抛异常。 |
| `irisHost.packProxyBaseUrl` | 当前插件基础地址快照，尚未就绪时为空字符串。 |
| `irisHost.packProxyControlToken` / `irisHost.getPackProxyControlToken()` | 实时读取最新 `controlToken`。每次发送控制请求时读取，避免长期缓存或硬编码。 |
| `irisHost.getPanCreds(panId?)` | 指定 ID 时读取单盘凭据，缺失返回 `null`。省略 ID 时返回按网盘 ID 索引的映射。 |
| `irisHost.savePanCreds(panId, credsObj)` | 由宿主持久化该网盘凭据，成功返回 `true`。 |
| `irisHost.storage.get(key)` / `set(key, value, ttlSeconds?)` / `delete(key)` | 按源包读写或删除字符串。缺失或过期时 `get` 返回 `null`，可用 `ttlSeconds` 设置有效期。 |
| `irisHost.sniff(opts)` | 异步调用宿主隐藏 WebView，返回 `Promise<{ url, headers } \| null>`。选项包括 `url`、`headers`、`timeoutMs`、`matchRegex`、`excludeRegex`、`clickJs`、`cancelToken`、`signal`。 |

`storage` 的单值上限为 256 KiB，单包最多 4096 项，总占用上限为 8 MiB。超限时 `set` 返回 `false`。过期项惰性清理，API 不提供 `keys()`。

`sniff` 支持通过 `cancelToken` 或 `signal` 取消。`matchRegex` 与 `excludeRegex` 各限 256 字符。`clickJs` 在宿主隔离的嗅探页面上下文中运行，用于操作页面 DOM，无法访问 `irisHost`、原生桥、宿主存储或网盘凭据。超时或无匹配项时返回 `null`。

### `getPanCreds` 字段

字段按客户端的 `snake_case` 原样读取。

| `panId` | 凭据字段 |
| --- | --- |
| `quark` | `cookie` |
| `uc` | `cookie` |
| `baidu` | `cookie` |
| `p115` | `cookie` |
| `aliyun` | `refresh_token` |
| `p123` | `passport` + `password`，或 `token` / `access_token` |
| `p189` | `cookie`，或 `session_key` + `session_secret` + `access_token` |
| `p139` | `authorization` 或 `cookie` |
| `xunlei` | `username` + `password`，或 `refresh_token`，或 `cookie`。可选 `access_token` / `user_id` / `device_id` / `client_id` / `captcha_token`。 |

## `play()` 返回对象

| 场景 | 返回示例 |
| --- | --- |
| 直链 | `{"parse":0,"url":"https://media.example.com/episode.mp4","format":"mp4"}` |
| HLS | `{"parse":0,"url":"https://media.example.com/live/index.m3u8","format":"hls"}` |
| 网盘代理 | `{"parse":0,"url":"http://127.0.0.1:43210/stream?id=<id>&t=<streamToken>","pan":"quark","format":"mp4"}` |
| 宿主默认 WebView 嗅探 | `{"parse":1,"url":"https://example.com/watch/episode-1"}` |
| `pan_notice` 错误引导 | `{"error_code":"PAN_AUTH_REQUIRED","pan":"quark","message":"请先配置网盘登录凭据"}` |

`parse: 0` 将 `url` 交给播放器。`header`（兼容 `headers`）可附加请求头。`streams` 和 `qualities` 均兼容，每项提供 `url`，可附加 `quality`、`label`、`format`、`adaptive`。宿主最多保留 8 项，首项为直链默认项。仍支持 `url: ["原画", "https://media.example.com/original.mp4"]`、`sub` / `subs` 字幕和 `danmaku` / `danmuku` 弹幕 URL。

网盘代理先调用 `await irisHost.ensurePackProxy()`，再读取最新控制令牌并注册任务。渐进式流应支持 `HEAD` 与字节 `Range`，部分内容返回 `206` 和 `Content-Range`，无效范围返回 `416`。Android 对回环渐进式流启用可中断读取和实时网速统计，`.m3u8` 清单使用标准 HLS 路径。

源包可主动调用 `await irisHost.sniff(opts)` 自定义嗅探。`parse: 1` 直接进入宿主默认 WebView 嗅探，跳过 4 秒 HTML 探测。

`detail()` 和 `play()` 均可通过顶层 `error_code`（兼容 `errorCode`）、可选 `pan` 与 `message` 生成宿主的 `pan_notice`。`PAN_AUTH_REQUIRED` 引导登录，`PAN_AUTH_EXPIRED` 引导重新授权，`PAN_QUOTA_FULL` 引导处理容量问题，`SITE_UNAVAILABLE` 表示站点或代理不可用。

## Rust `cdylib` 最小模板

将下面两个文件放入独立目录。模板实现本地鉴权、任务期限及释放，用 `kind: "direct"` 和 `format: "wav"` 注册任务后，可播放一秒静音 WAV。模板的 `POST /task` 成功响应为 `{ "id": "1", "url": "http://127.0.0.1:43210/stream?id=1&t=<streamToken>" }`。接入实际上游后，将源 URL、请求头和格式记录到任务，按 `kind` 转发直链、HLS 或网盘媒体，并映射上游错误。插件自行刷新凭据后可在受管工作线程上调用 `publish_refreshed_creds`。

### `Cargo.toml`

```toml
[package]
name = "iris_pack_proxy"
version = "1.0.0"
edition = "2021"

[lib]
crate-type = ["cdylib"]

[dependencies]
form_urlencoded = "1"
serde = { version = "1", features = ["derive"] }
serde_json = "1"

[profile.release]
panic = "unwind"
```

### `src/lib.rs`

```rust
use serde::Deserialize;
use serde_json::{json, Value};
use std::collections::BTreeMap;
use std::ffi::{c_char, c_void, CStr, CString};
use std::io::{self, BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, RwLock};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

type Creds = BTreeMap<String, String>;
type PanCreds = BTreeMap<String, Creds>;
pub type IrisCredsWritebackFn = extern "C" fn(*mut c_void, *const c_char, *const c_char);

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Config {
    #[serde(rename = "packId")]
    _pack_id: String,
    #[serde(rename = "dataDir")]
    _data_dir: String,
    #[serde(rename = "cacheDir")]
    _cache_dir: String,
    #[serde(rename = "platform")]
    _platform: String,
    control_token: String,
    stream_token: String,
    pan_creds: PanCreds,
}

#[derive(Deserialize)]
#[serde(rename_all = "lowercase")]
enum Kind { Direct, Hls, Pan }

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct TaskRequest {
    url: String,
    #[serde(rename = "headers")]
    _headers: BTreeMap<String, String>,
    kind: Kind,
    format: String,
    ttl_seconds: u64,
}

struct Server { port: u16, worker: JoinHandle<()> }

static SERVER: Mutex<Option<Server>> = Mutex::new(None);
static STARTING: AtomicBool = AtomicBool::new(false);
static STOP: AtomicBool = AtomicBool::new(false);
static PAN_CREDS: RwLock<PanCreds> = RwLock::new(BTreeMap::new());
static CALLBACK: RwLock<Option<(IrisCredsWritebackFn, usize)>> = RwLock::new(None);

fn ffi<T>(fallback: T, f: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(fallback)
}

// The host keeps the NUL-terminated buffer readable throughout the call.
unsafe fn parse_json<T: serde::de::DeserializeOwned>(ptr: *const c_char) -> Result<T, i32> {
    if ptr.is_null() { return Err(-1); }
    let text = unsafe { CStr::from_ptr(ptr) }.to_str().map_err(|_| -1)?;
    serde_json::from_str(text).map_err(|_| -2)
}

#[no_mangle]
pub extern "C" fn iris_pack_proxy_abi_version() -> i32 { ffi(-4, || 1) }

#[no_mangle]
pub unsafe extern "C" fn iris_pack_proxy_start(config_json: *const c_char) -> i32 {
    ffi(-4, || {
        if STARTING.swap(true, Ordering::AcqRel) { return -5; }
        struct Starting;
        impl Drop for Starting {
            fn drop(&mut self) { STARTING.store(false, Ordering::Release); }
        }
        let _starting = Starting;
        match unsafe { parse_json(config_json) }.and_then(start) {
            Ok(port) => i32::from(port),
            Err(code) => code,
        }
    })
}

fn start(config: Config) -> Result<u16, i32> {
    if config.control_token.is_empty() || config.stream_token.is_empty() { return Err(-2); }
    let mut server = SERVER.lock().map_err(|_| -4)?;
    if let Some(running) = server.as_ref().filter(|s| !s.worker.is_finished()) {
        return Ok(running.port);
    }
    let listener = TcpListener::bind("127.0.0.1:0").map_err(|_| -3)?;
    listener.set_nonblocking(true).map_err(|_| -3)?;
    let port = listener.local_addr().map_err(|_| -3)?.port();
    *PAN_CREDS.write().map_err(|_| -4)? = config.pan_creds;
    STOP.store(false, Ordering::Release);
    let worker = thread::Builder::new()
        .spawn(move || serve(listener, port, &config.control_token, &config.stream_token))
        .map_err(|_| -4)?;
    *server = Some(Server { port, worker });
    Ok(port)
}

#[no_mangle]
pub unsafe extern "C" fn iris_pack_proxy_update_creds(creds_json: *const c_char) -> i32 {
    ffi(-4, || match unsafe { parse_json::<PanCreds>(creds_json) } {
        Ok(snapshot) => { *PAN_CREDS.write().unwrap() = snapshot; 0 }
        Err(code) => code,
    })
}

#[no_mangle]
pub extern "C" fn iris_pack_proxy_port() -> i32 {
    ffi(0, || SERVER.lock().unwrap().as_ref().filter(|s| !s.worker.is_finished())
        .map_or(0, |s| i32::from(s.port)))
}

#[no_mangle]
pub extern "C" fn iris_pack_proxy_stop() {
    ffi((), || {
        let mut server = SERVER.lock().unwrap();
        if let Some(running) = server.take() {
            STOP.store(true, Ordering::Release);
            let _ = running.worker.join();
            PAN_CREDS.write().unwrap().clear();
        }
    });
}

#[no_mangle]
pub extern "C" fn iris_pack_proxy_set_creds_callback(
    cb: Option<IrisCredsWritebackFn>, user_data: *mut c_void,
) -> i32 {
    ffi(-4, || {
        *CALLBACK.write().unwrap() = cb.map(|f| (f, user_data as usize));
        0
    })
}

#[allow(dead_code)]
fn publish_refreshed_creds(pan_id: &str, creds: Creds) -> Result<(), Box<dyn std::error::Error>> {
    let id = CString::new(pan_id)?;
    let payload = CString::new(serde_json::to_vec(&creds)?)?;
    PAN_CREDS.write().unwrap().insert(pan_id.to_owned(), creds);
    let callback = *CALLBACK.read().unwrap();
    if let Some((cb, user_data)) = callback {
        cb(user_data as *mut c_void, id.as_ptr(), payload.as_ptr());
    }
    Ok(())
}

#[derive(Default)]
struct Tasks { next_id: u64, expires: BTreeMap<String, Instant> }

fn serve(listener: TcpListener, port: u16, control_token: &str, stream_token: &str) {
    let bearer = format!("Bearer {control_token}");
    let mut tasks = Tasks::default();
    let wav = silence_wav();
    while !STOP.load(Ordering::Acquire) {
        match listener.accept() {
            Ok((stream, _)) => {
                let _ = reply(stream, port, &bearer, stream_token, &mut tasks, &wav);
            }
            Err(err) if err.kind() == io::ErrorKind::WouldBlock => thread::sleep(Duration::from_millis(10)),
            Err(err) if err.kind() == io::ErrorKind::Interrupted => continue,
            Err(_) => break,
        }
    }
}

struct RequestReader { stream: TcpStream, deadline: Instant }

impl Read for RequestReader {
    fn read(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
        if STOP.load(Ordering::Acquire) || Instant::now() >= self.deadline {
            return Err(io::ErrorKind::TimedOut.into());
        }
        self.stream.read(buffer)
    }
}

fn reply(mut stream: TcpStream, port: u16, bearer: &str, token: &str, tasks: &mut Tasks, wav: &[u8]) -> io::Result<()> {
    stream.set_nonblocking(false)?;
    stream.set_read_timeout(Some(Duration::from_millis(100)))?;
    stream.set_write_timeout(Some(Duration::from_millis(100)))?;
    let input = RequestReader { stream: stream.try_clone()?, deadline: Instant::now() + Duration::from_secs(1) };
    let mut reader = BufReader::new(input).take(16 * 1024);
    let mut request_line = String::new();
    reader.read_line(&mut request_line)?;
    let mut parts = request_line.split_ascii_whitespace();
    let method = parts.next().unwrap_or_default();
    let target = parts.next().unwrap_or_default();
    let (path, query) = target.split_once('?').unwrap_or((target, ""));
    let mut headers = BTreeMap::new();
    loop {
        let mut line = String::new();
        reader.read_line(&mut line)?;
        if line == "\r\n" { break; }
        let Some((name, value)) = line.split_once(':') else {
            return error(&mut stream, "400 Bad Request", "BAD_REQUEST", "Invalid headers");
        };
        headers.insert(name.to_ascii_lowercase(), value.trim().to_owned());
    }
    tasks.expires.retain(|_, until| *until > Instant::now());
    if path == "/stream" && matches!(method, "GET" | "HEAD") {
        let query: BTreeMap<_, _> = form_urlencoded::parse(query.as_bytes()).collect();
        if query.get("t").map(|t| t.as_ref()) != Some(token) {
            return error(&mut stream, "401 Unauthorized", "BAD_REQUEST", "Invalid stream token");
        }
        if !query.get("id").is_some_and(|id| tasks.expires.contains_key(id.as_ref())) {
            return error(&mut stream, "403 Forbidden", "BAD_REQUEST", "Invalid task");
        }
        return write_media(&mut stream, method == "HEAD", headers.get("range").map(String::as_str), wav);
    }
    if headers.get("authorization").map(String::as_str) != Some(bearer) {
        return error(&mut stream, "401 Unauthorized", "BAD_REQUEST", "Invalid control token");
    }
    match (method, path) {
        ("GET", "/health") => respond(&mut stream, "200 OK", json!({"ok": true})),
        ("POST", "/task") => {
            let Some(size) = headers.get("content-length").and_then(|s| s.parse::<usize>().ok())
                .filter(|n| (*n as u64) <= reader.limit()) else {
                return error(&mut stream, "400 Bad Request", "BAD_REQUEST", "Invalid body length");
            };
            if headers.get("expect").is_some_and(|value| value.eq_ignore_ascii_case("100-continue")) {
                stream.write_all(b"HTTP/1.1 100 Continue\r\n\r\n")?;
            }
            let mut body = vec![0; size];
            reader.read_exact(&mut body)?;
            register_task(&mut stream, port, token, tasks, &body)
        }
        ("DELETE", path) if path.starts_with("/task/") => {
            tasks.expires.remove(&path[6..]);
            respond(&mut stream, "200 OK", json!({"ok": true}))
        }
        _ => error(&mut stream, "404 Not Found", "UNSUPPORTED", "Unknown endpoint"),
    }
}

fn register_task(stream: &mut TcpStream, port: u16, token: &str, tasks: &mut Tasks, body: &[u8]) -> io::Result<()> {
    let Ok(request) = serde_json::from_slice::<TaskRequest>(body) else {
        return error(stream, "400 Bad Request", "BAD_REQUEST", "Invalid task JSON");
    };
    let expiry = Instant::now().checked_add(Duration::from_secs(request.ttl_seconds));
    let Some(expiry) = expiry.filter(|_| request.ttl_seconds > 0 && !request.url.trim().is_empty()) else {
        return error(stream, "400 Bad Request", "BAD_REQUEST", "Invalid task URL or expiry");
    };
    if !matches!(request.kind, Kind::Direct) || request.format != "wav" {
        return error(stream, "400 Bad Request", "UNSUPPORTED", "Example serves direct WAV only");
    }
    tasks.next_id += 1;
    let id = tasks.next_id.to_string();
    let query = form_urlencoded::Serializer::new(String::new())
        .append_pair("id", &id).append_pair("t", token).finish();
    tasks.expires.insert(id.clone(), expiry);
    respond(stream, "200 OK", json!({"id": id, "url": format!("http://127.0.0.1:{port}/stream?{query}")}))
}

fn error(stream: &mut TcpStream, status: &str, code: &str, message: &str) -> io::Result<()> {
    respond(stream, status, json!({"error": {"code": code, "message": message}}))
}

fn respond(stream: &mut TcpStream, status: &str, value: Value) -> io::Result<()> {
    let body = value.to_string();
    write!(stream, "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len())
}

fn byte_range(range: &str, len: usize) -> Option<(usize, usize)> {
    let (first, last) = range.strip_prefix("bytes=")?.split_once('-')?;
    if first.is_empty() {
        let count = last.parse::<usize>().ok()?.min(len);
        return (count > 0).then(|| (len - count, len - 1));
    }
    let first = first.parse::<usize>().ok()?;
    let last = if last.is_empty() { len - 1 } else { last.parse::<usize>().ok()?.min(len - 1) };
    (first <= last).then_some((first, last))
}

fn write_media(stream: &mut TcpStream, head: bool, range: Option<&str>, wav: &[u8]) -> io::Result<()> {
    let len = wav.len();
    let body = if let Some(range) = range {
        let Some((first, last)) = byte_range(range, len) else {
            let body = json!({"error": {"code": "BAD_REQUEST", "message": "Invalid byte range"}}).to_string();
            write!(stream, "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */{len}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", body.len())?;
            return if head { Ok(()) } else { stream.write_all(body.as_bytes()) };
        };
        write!(stream, "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {first}-{last}/{len}\r\n")?;
        &wav[first..=last]
    } else {
        stream.write_all(b"HTTP/1.1 200 OK\r\n")?;
        wav
    };
    write!(stream, "Accept-Ranges: bytes\r\nContent-Type: audio/wav\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", body.len())?;
    if !head { stream.write_all(body)?; }
    Ok(())
}

fn silence_wav() -> Vec<u8> {
    let samples = 8_000_u32;
    let mut wav = Vec::with_capacity(44 + samples as usize);
    wav.extend(b"RIFF");
    wav.extend((36 + samples).to_le_bytes());
    wav.extend(b"WAVEfmt ");
    wav.extend(16_u32.to_le_bytes());
    wav.extend(1_u16.to_le_bytes()); // PCM
    wav.extend(1_u16.to_le_bytes()); // mono
    wav.extend(8_000_u32.to_le_bytes()); // sample rate
    wav.extend(8_000_u32.to_le_bytes()); // bytes per second
    wav.extend(1_u16.to_le_bytes()); // block align
    wav.extend(8_u16.to_le_bytes()); // bits per sample
    wav.extend(b"data");
    wav.extend(samples.to_le_bytes());
    wav.resize(44 + samples as usize, 128);
    wav
}
```

在模板目录用 Windows MSVC 工具链编译 Windows DLL。编译 Android 制品时，将 `ANDROID_NDK_HOME` 指向已安装的 NDK，并使用 `cargo-ndk`。

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android x86_64-pc-windows-msvc
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o dist/android build --release
cargo build --release --target x86_64-pc-windows-msvc --offline
```

| 清单平台键 | 制品路径 |
| --- | --- |
| `android-arm64-v8a` | `dist/android/arm64-v8a/libiris_pack_proxy.so` |
| `android-armeabi-v7a` | `dist/android/armeabi-v7a/libiris_pack_proxy.so` |
| `android-x86_64` | `dist/android/x86_64/libiris_pack_proxy.so` |
| `windows-x86_64` | `target/x86_64-pc-windows-msvc/release/iris_pack_proxy.dll` |

上传对应制品，填入实际 SHA-256 和可选大小，更新 `proxyPlugin.version`。
