use std::{
    cell::Cell,
    collections::{BTreeMap, HashSet},
    rc::Rc,
    sync::Arc,
    time::{Duration, Instant},
};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, IrisError, PanId, ProxyRegistryPort,
    ShareResolveOutcome, SourcePlayResult, SourceSite,
};
use rquickjs::{AsyncContext, AsyncRuntime, Ctx, Function, Object, Value, function::{Args, This}};
use serde::Deserialize;
use serde_json::{Value as Json, json};
use tokio::{runtime::Handle, sync::{OnceCell, mpsc, oneshot, watch}, task::LocalSet};

use crate::{host_bridge::{self, RpcContextTracker, drain_jobs, install_promise_hook}, prelude::SOURCE_PACK_PRELUDE};

const METHODS: [&str; 7] = ["init", "getSites", "home", "category", "search", "detail", "play"];
const CALL_TIMEOUT: Duration = Duration::from_secs(30);
const MEMORY_LIMIT: usize = 128 * 1024 * 1024;
const MAX_STACK_SIZE: usize = 2 * 1024 * 1024;
const MAX_OUTPUT_BYTES: usize = 8 * 1024 * 1024;

#[derive(Clone, Copy)]
pub enum HostPlatform {
    Windows,
    Android,
    AndroidTv,
}

impl HostPlatform {
    pub(super) fn as_str(self) -> &'static str {
        match self {
            Self::Windows => "windows",
            Self::Android => "android",
            Self::AndroidTv => "android_tv",
        }
    }
}

#[derive(Clone)]
pub struct RuntimeHost {
    pub version: String,
    pub platform: HostPlatform,
    pub pan: Option<Arc<dyn PanHost>>,
    pub http: Option<Arc<dyn HttpFetcher>>,
    pub proxy: Option<Arc<dyn ProxyRegistryPort>>,
}

impl RuntimeHost {
    pub fn capabilities(&self) -> Vec<&'static str> {
        let mut capabilities = vec!["hostVersion", "log", "crypto", "html"];
        if self.pan.is_some() { capabilities.extend(["pan.resolveShare", "getPanCreds", "savePanCreds"]); }
        capabilities.extend(self.http.as_ref().map(|_| "http"));
        capabilities.extend(self.proxy.as_ref().map(|_| "registerProxyStream"));
        capabilities
    }
}

/// Host implements this port using the same selected-file resolver as its native playback path.
#[async_trait::async_trait]
pub trait PanHost: Send + Sync {
    async fn resolve_share(&self, request: PanResolveRequest, cancel: CancellationToken)
        -> ShareResolveOutcome;
    fn get_pan_creds(&self, _pan: PanId) -> Option<BTreeMap<String, String>> { None }
    fn save_pan_creds(&self, _pan: PanId, _fields: BTreeMap<String, String>) {}
    fn all_pan_creds(&self) -> BTreeMap<String, BTreeMap<String, String>> { BTreeMap::new() }
}

#[async_trait::async_trait]
impl<F, Fut> PanHost for F
where
    F: Fn(PanResolveRequest, CancellationToken) -> Fut + Send + Sync,
    Fut: Future<Output = ShareResolveOutcome> + Send,
{
    async fn resolve_share(&self, request: PanResolveRequest, cancel: CancellationToken)
        -> ShareResolveOutcome
    {
        self(request, cancel).await
    }
}

#[derive(Clone, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct PanResolveRequest {
    #[serde(deserialize_with = "deserialize_pan")]
    pub pan: PanId,
    pub share_url: String,
    pub file_id: Option<String>,
    pub cursor: Option<String>,
}

fn deserialize_pan<'de, D: serde::Deserializer<'de>>(deserializer: D) -> Result<PanId, D::Error> {
    let raw = String::deserialize(deserializer)?;
    let canonical = match raw.as_str() {
        "p115" => "115",
        "p189" => "189",
        "p123" => "123",
        "p139" => "139",
        id => id,
    };
    serde_json::from_value(Json::String(canonical.into())).map_err(serde::de::Error::custom)
}

#[derive(Clone)]
pub struct PanScope {
    pub pan: PanId,
    pub share_url: String,
    pub file_id: Option<String>,
}

impl PanScope {
    pub(super) fn allows(&self, request: &PanResolveRequest) -> bool {
        self.pan == request.pan
            && self.share_url == request.share_url
            && self.file_id == request.file_id
            && request.cursor.as_ref().is_none_or(|cursor| cursor.len() <= 4096)
    }
}

#[derive(Clone)]
pub struct SourcePackRuntime(Arc<RuntimeInner>);

struct RuntimeInner {
    bundle: Arc<str>,
    sites_raw: Arc<str>,
    host: RuntimeHost,
    actor: OnceCell<Result<Actor, IrisError>>,
}

struct Actor {
    commands: mpsc::Sender<ActorCommand>,
    ready: watch::Receiver<Option<Result<(), IrisError>>>,
}

type Reply = oneshot::Sender<Result<Json, IrisError>>;
struct ActorCommand {
    method: &'static str,
    args: Vec<Json>,
    rpc: Arc<RpcContext>,
    reply: Reply,
}

pub(super) struct RpcContext {
    pub(super) cancel: CancellationToken,
    pub(super) media_cancel: CancellationToken,
    pub(super) deadline: Instant,
    pub(super) scope: Option<PanScope>,
}

impl SourcePackRuntime {
    pub fn new(bundle: &[u8], sites_raw: &[u8], host: RuntimeHost) -> Result<Self, IrisError> {
        let text = |raw: &[u8]| {
            std::str::from_utf8(raw)
                .map(Arc::<str>::from)
                .map_err(|_| script_error("源包文件编码无效"))
        };
        let sites_raw = text(sites_raw)?;
        let parsed: Json = serde_json::from_str(&sites_raw)
            .map_err(|_| script_error("站点配置格式无效"))?;
        if parsed.get("sites").and_then(Json::as_array).is_none() {
            return Err(script_error("站点配置缺少列表"));
        }
        Ok(Self(Arc::new(RuntimeInner {
            bundle: text(bundle)?, sites_raw, host, actor: OnceCell::new(),
        })))
    }

    pub async fn init(&self, cancel: CancellationToken) -> Result<(), IrisError> {
        self.execute(None, Vec::new(), None, cancel).await.map(|_| ())
    }

    pub async fn get_sites(&self, cancel: CancellationToken) -> Result<Vec<SourceSite>, IrisError> {
        let value = self
            .execute(Some("getSites"), Vec::new(), None, cancel)
            .await?;
        let sites: Vec<SourceSite> = serde_json::from_value(value)
            .map_err(|_| script_error("返回的站点列表格式无效"))?;
        let mut keys = HashSet::new();
        if sites.iter().any(|site| {
            site.key.trim().is_empty() || site.name.trim().is_empty() || !keys.insert(&site.key)
        }) {
            return Err(script_error("站点键重复或站点身份为空"));
        }
        Ok(sites)
    }

    pub async fn home(&self, site: &str, filter: bool, cancel: CancellationToken)
        -> Result<Json, IrisError>
    {
        self.execute(Some("home"), vec![json!(site), json!(filter)], None, cancel)
            .await
    }

    pub async fn category(
        &self, site: &str, tid: &str, page: u32, filter: bool,
        ext: &BTreeMap<String, String>, cancel: CancellationToken,
    ) -> Result<Json, IrisError> {
        let args = vec![json!(site), json!(tid), page_number(page)?, json!(filter), json!(ext)];
        self.execute(Some("category"), args, None, cancel).await
    }

    pub async fn search(
        &self, site: &str, query: &str, page: u32, quick: bool, cancel: CancellationToken,
    ) -> Result<Json, IrisError> {
        let args = vec![json!(site), json!(query), page_number(page)?, json!(quick)];
        self.execute(Some("search"), args, None, cancel).await
    }

    pub async fn detail(
        &self, site: &str, ids: &[String], scope: Option<PanScope>, cancel: CancellationToken,
    ) -> Result<Json, IrisError> {
        let mut args = vec![json!(site), json!(ids)];
        let creds = self.0.host.pan.as_ref().map(|p| p.all_pan_creds()).filter(|m| !m.is_empty());
        args.extend(creds.map(|map| json!(map)));
        self.execute(Some("detail"), args, scope, cancel).await
    }

    pub async fn play(
        &self, site: &str, flag: &str, episode_token: &str,
        scope: Option<PanScope>, cancel: CancellationToken,
    ) -> Result<Json, IrisError> {
        let mut args = vec![json!(site), json!(flag), json!(episode_token)];
        let creds = self.0.host.pan.as_ref().map(|p| p.all_pan_creds()).filter(|m| !m.is_empty());
        args.extend(creds.map(|map| json!(map)));
        self.execute(Some("play"), args, scope, cancel).await
    }

    async fn execute(
        &self, method: Option<&'static str>, args: Vec<Json>,
        scope: Option<PanScope>, cancel: CancellationToken,
    ) -> Result<Json, IrisError> {
        let child = cancel.child_token();
        let _cancel_guard = child.clone().drop_guard();
        let deadline = Instant::now() + CALL_TIMEOUT;
        let rpc = Arc::new(RpcContext { cancel: child, media_cancel: cancel.clone(), deadline, scope });
        let call = async {
            let actor = self.ensure_actor().await?;
            let Some(method) = method else { return Ok(Json::Null) };
            let (reply, rx) = oneshot::channel();
            actor.send(ActorCommand { method, args, rpc, reply }).await
                .map_err(|_| script_error("源包服务已停止"))?;
            rx.await.map_err(|_| script_error("源包操作未完成"))?
        };
        tokio::select! {
            biased;
            _ = cancel.cancelled() => Err(IrisError::new(ErrorCode::Cancelled, "源包操作已取消")),
            _ = tokio::time::sleep_until(deadline.into()) => Err(timeout_error()),
            result = call => result,
        }
    }

    async fn ensure_actor(&self) -> Result<&mpsc::Sender<ActorCommand>, IrisError> {
        let actor = self.0.actor.get_or_init(|| async {
            let (commands, rx) = mpsc::channel(128);
            let (ready, status) = watch::channel(None);
            let (bundle, sites, host) = (self.0.bundle.clone(), self.0.sites_raw.clone(), self.0.host.clone());
            let handle = Handle::current();
            std::thread::Builder::new().name("iris-qjs-pack".into())
                .stack_size(2 * MAX_STACK_SIZE)
                .spawn(move || actor_thread(bundle, sites, host, handle, rx, ready))
                .map_err(|_| script_error("无法启动源包服务"))?;
            Ok(Actor { commands, ready: status })
        }).await.as_ref().map_err(Clone::clone)?;
        let mut ready = actor.ready.clone();
        let status = ready.wait_for(Option::is_some).await
            .map_err(|_| script_error("源包服务启动失败"))?;
        status.as_ref().expect("ready status").clone()?;
        Ok(&actor.commands)
    }
}

#[tokio::main(flavor = "current_thread")]
async fn actor_thread(
    bundle: Arc<str>, sites: Arc<str>, host: RuntimeHost, handle: Handle,
    mut commands: mpsc::Receiver<ActorCommand>, ready: watch::Sender<Option<Result<(), IrisError>>>,
) {
    LocalSet::new().run_until(async move {
        let cancel = CancellationToken::new();
        let rpc = Arc::new(RpcContext {
            cancel: cancel.clone(), media_cancel: cancel, deadline: Instant::now() + CALL_TIMEOUT, scope: None,
        });
        let _cancel_guard = rpc.cancel.clone().drop_guard();
        let tracker = Rc::new(RpcContextTracker::default());
        let (rt, context) = match prepare_actor(bundle, host, handle, tracker.clone(), &rpc).await {
            Ok(actor) => actor,
            Err(error) => { ready.send_replace(Some(Err(error))); return; }
        };
        let drive = rt.drive();
        tokio::pin!(drive);
        let (reply, init) = oneshot::channel();
        dispatch(&context, &tracker, ActorCommand { method: "init", args: vec![json!(&*sites)], rpc: rpc.clone(), reply }).await;
        let result = tokio::select! {
            _ = &mut drive => return,
            _ = commands.recv() => return,
            _ = tokio::time::sleep_until(rpc.deadline.into()) => Err(timeout_error()),
            result = init => result.unwrap_or_else(|_| Err(script_error("源包初始化未完成")))
                .and_then(|value| output_error(&value)),
        };
        let success = result.is_ok();
        ready.send_replace(Some(result));
        drop(_cancel_guard);
        if !success { return; }
        loop {
            tokio::select! {
                _ = &mut drive => break,
                cmd = commands.recv() => {
                    let Some(cmd) = cmd else { break };
                    dispatch(&context, &tracker, cmd).await;
                }
            }
        }
    }).await;
}

async fn prepare_actor(
    bundle: Arc<str>, host: RuntimeHost, handle: Handle,
    tracker: Rc<RpcContextTracker>, rpc: &Arc<RpcContext>,
) -> Result<(AsyncRuntime, AsyncContext), IrisError> {
    let failure = |_| script_error("源包加载失败");
    let rt = AsyncRuntime::new().map_err(failure)?;
    rt.set_memory_limit(MEMORY_LIMIT).await;
    rt.set_max_stack_size(MAX_STACK_SIZE).await;
    install_promise_hook(&rt, tracker.clone()).await;
    let context = AsyncContext::full(&rt).await.map_err(failure)?;
    context.with(|ctx| tracker.run(rpc.clone(), || -> rquickjs::Result<()> {
        host_bridge::install(&ctx, host, handle, tracker.clone())?;
        ctx.eval::<(), _>(SOURCE_PACK_PRELUDE)?;
        ctx.eval::<(), _>(bundle.as_bytes())?;
        let exports: Object = ctx.globals().get("__IRIS_SOURCES__")?;
        for method in METHODS { exports.get::<_, Function>(method)?; }
        drain_jobs(&ctx);
        Ok(())
    })).await.map_err(failure)?;
    Ok((rt, context))
}

async fn dispatch(context: &AsyncContext, tracker: &RpcContextTracker, cmd: ActorCommand) {
    if cmd.rpc.cancel.is_cancelled() || cmd.reply.is_closed() { return; }
    let reply = Rc::new(Cell::new(Some(cmd.reply)));
    context.with(|ctx| tracker.run(cmd.rpc, || {
        if let Err(error) = invoke(&ctx, cmd.method, cmd.args, &reply) {
            if matches!(error, rquickjs::Error::Exception) { ctx.catch(); }
            finish(&reply, Err(script_error("源包操作失败")));
        }
        drain_jobs(&ctx);
    })).await;
}

fn invoke<'js>(ctx: &Ctx<'js>, method: &'static str, args: Vec<Json>, reply: &Rc<Cell<Option<Reply>>>) -> rquickjs::Result<()> {
    let exports: Object = ctx.globals().get("__IRIS_SOURCES__")?;
    let function: Function = exports.get(method)?;
    let mut values = Args::new(ctx.clone(), args.len());
    values.this(exports)?;
    for arg in args { values.push_arg(ctx.json_parse(arg.to_string())?)?; }
    let output: Value = function.call_arg(values)?;
    let Some(promise) = output.as_promise() else {
        finish(reply, serialize_output(ctx, method, output));
        return Ok(());
    };
    let (ok, err) = (reply.clone(), reply.clone());
    let resolve = Function::new(ctx.clone(), move |ctx: Ctx<'js>, value| finish(&ok, serialize_output(&ctx, method, value)))?;
    let reject = Function::new(ctx.clone(), move || finish(&err, Err(script_error("源包操作失败"))))?;
    promise.then()?.call((This(promise.clone()), resolve, reject))
}

fn finish(reply: &Cell<Option<Reply>>, result: Result<Json, IrisError>) {
    if let Some(reply) = reply.take() { let _ = reply.send(result); }
}

fn serialize_output<'js>(ctx: &Ctx<'js>, method: &str, value: Value<'js>) -> Result<Json, IrisError> {
    if method == "init" && value.is_undefined() { return Ok(Json::Null); }
    let failure = || script_error("源包返回的数据无效");
    let text = ctx.json_stringify(value).map_err(|error| {
        if matches!(error, rquickjs::Error::Exception) { ctx.catch(); }
        failure()
    })?.ok_or_else(failure)?.to_string().map_err(|_| failure())?;
    if text.len() > MAX_OUTPUT_BYTES { return Err(failure()); }
    serde_json::from_str(&text).map_err(|_| failure())
}

fn timeout_error() -> IrisError {
    IrisError::new(ErrorCode::Timeout, "源包操作超时").retryable(true)
}

pub fn parse_play(mut value: Json) -> Result<SourcePlayResult, IrisError> {
    output_error(&value)?;
    normalize_play_json(&mut value);
    let mut play: SourcePlayResult =
        serde_json::from_value(value).map_err(|_| script_error("返回的媒体格式无效"))?;
    if play.url.trim().is_empty() || play.parse > 1 {
        return Err(script_error("返回的媒体地址或解析模式无效"));
    }
    play.streams.truncate(8);
    Ok(play)
}

fn normalize_play_json(value: &mut Json) {
    let Some(obj) = value.as_object_mut() else { return };
    if matches!(obj.get("header"), Some(Json::Null)) { obj.remove("header"); }
    else if let Some(raw) = obj.get("header").and_then(Json::as_str).map(str::to_owned) {
        let parsed = serde_json::from_str::<BTreeMap<String, String>>(raw.trim()).unwrap_or_default();
        obj.insert("header".into(), json!(parsed));
    }
    if matches!(obj.get("streams"), Some(Json::Null)) { obj.remove("streams"); }
    if matches!(obj.get("format"), Some(Json::Null)) { obj.remove("format"); }
    else if let Some(raw) = obj.get("format").and_then(Json::as_str).map(|s| s.trim().to_ascii_lowercase()) {
        let mapped = match raw.as_str() {
            "application/dash+xml" | "dash" | "mpd" => "dash",
            "m3u8" | "hls" | "application/vnd.apple.mpegurl" | "application/x-mpegurl" => "hls",
            "mp4" | "video/mp4" => "mp4",
            "flv" | "video/x-flv" => "flv",
            "ts" | "mpegts" | "video/mp2t" => "mpegts",
            "mkv" | "video/x-matroska" => "mkv",
            "y4m" => "y4m",
            s if s == "audio" || s.starts_with("audio/") => "audio",
            _ => "auto",
        };
        obj.insert("format".into(), json!(mapped));
    }
    match obj.get("parse") {
        None | Some(Json::Null) => { obj.insert("parse".into(), json!(0)); }
        Some(Json::String(s)) => if let Ok(n) = s.trim().parse::<u8>() { obj.insert("parse".into(), json!(n)); },
        Some(Json::Bool(b)) => { obj.insert("parse".into(), json!(u8::from(*b))); }
        _ => {}
    }
    if let Some(arr) = obj.get("url").and_then(Json::as_array).cloned() {
        let mut pairs = Vec::new();
        let mut iter = arr.iter().filter_map(Json::as_str);
        while let Some(first) = iter.next() {
            if first.contains("://") {
                pairs.push((format!("线路{}", pairs.len() + 1), first.to_owned()));
            } else if let Some(url) = iter.next() {
                pairs.push((first.to_owned(), url.to_owned()));
            }
        }
        if let Some((_, first_url)) = pairs.first() {
            obj.insert("url".into(), json!(first_url));
            if !obj.contains_key("streams") && pairs.len() > 1 {
                let streams: Vec<_> = pairs.into_iter().map(|(label, url)| json!({"quality": label, "label": label, "url": url})).collect();
                obj.insert("streams".into(), json!(streams));
            }
        }
    }
}

pub(crate) fn output_error(value: &Json) -> Result<(), IrisError> {
    if let Some(wire) = value.get("error_code") {
        let code = serde_json::from_value(wire.clone()).unwrap_or(ErrorCode::SiteUnavailable);
        return Err(IrisError::new(code, "源包返回操作失败")
            .retryable(matches!(code, ErrorCode::Network | ErrorCode::Timeout)));
    }
    Ok(())
}

fn page_number(page: u32) -> Result<Json, IrisError> {
    if page == 0 {
        Err(IrisError::invalid_input("站点页码从 1 开始"))
    } else {
        Ok(json!(page))
    }
}

pub(crate) fn script_error(message: &str) -> IrisError {
    IrisError::new(ErrorCode::SiteUnavailable, message)
}
