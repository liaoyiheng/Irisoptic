use std::collections::BTreeMap;
use std::sync::Arc;

use iris_model::{
    IrisError, MediaPage, SiteHomeData, SourcePackDetailOutcome, SourcePackPlayOutcome,
    SourcePackSiteDescriptor,
};
use iris_net::{HttpFetcher, StreamProxyRegistrar};
use rquickjs::{AsyncContext, AsyncRuntime, Value};
use serde_json::{Value as JsonValue, json};
use tokio::sync::{mpsc, oneshot};
use tokio_util::sync::CancellationToken;

#[path = "source_pack_actor.rs"]
mod source_pack_actor;
#[path = "source_pack_host.rs"]
mod source_pack_host;
#[path = "source_pack_host_ext.rs"]
mod source_pack_host_ext;
#[path = "source_pack_parse.rs"]
mod source_pack_parse;
#[path = "source_pack_prelude.rs"]
mod source_pack_prelude;

#[cfg(test)]
#[path = "source_pack_tests.rs"]
mod source_pack_tests;

use source_pack_actor::{dispatch_js_method, map_js_error, pick_reload_method};
use source_pack_host::{HostState, install_iris_host, install_promise_hook};
use source_pack_parse::{
    parse_detail_outcome_json, parse_home_json, parse_page_json, parse_play_outcome_json,
    parse_sites_json, serialize_creds_map,
};
use source_pack_prelude::{SOURCE_PACK_PRELUDE, install_prelude_natives};

const DEFAULT_MEMORY_LIMIT_BYTES: usize = 64 * 1024 * 1024;
const DEFAULT_MAX_STACK_SIZE_BYTES: usize = 2 * 1024 * 1024;
const DEFAULT_HTTP_TIMEOUT_MS: u64 = 15_000;
const ACTOR_CHANNEL_CAPACITY: usize = 256;

/// Runtime configuration for `SourcePackRuntime`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SourcePackHostConfig {
    pub host_version: String,
    pub platform: String,
    pub memory_limit_bytes: usize,
    pub default_http_timeout_ms: u64,
}

impl Default for SourcePackHostConfig {
    fn default() -> Self {
        Self {
            host_version: env!("CARGO_PKG_VERSION").to_string(),
            platform: "windows".to_string(),
            memory_limit_bytes: DEFAULT_MEMORY_LIMIT_BYTES,
            default_http_timeout_ms: DEFAULT_HTTP_TIMEOUT_MS,
        }
    }
}

/// Snapshot of QuickJS memory usage for a loaded source pack runtime.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SourcePackMemoryUsage {
    pub memory_used_bytes: u64,
    pub malloc_size_bytes: u64,
}

enum ActorCommand {
    CallMethod {
        method: String,
        args_json: String,
        cancel: CancellationToken,
        reply: oneshot::Sender<Result<String, IrisError>>,
    },
    ReloadSitesConfig {
        sites_config_json: String,
        reply: oneshot::Sender<Result<(), IrisError>>,
    },
    MemoryUsage {
        reply: oneshot::Sender<SourcePackMemoryUsage>,
    },
}

/// Persistent QuickJS `AsyncRuntime` host executing `Irisoptic-Sources` v2 bundles.
#[derive(Clone)]
pub struct SourcePackRuntime {
    cmd_tx: mpsc::Sender<ActorCommand>,
    host_state: Arc<HostState>,
}

impl SourcePackRuntime {
    /// Boots a persistent `AsyncRuntime` + `AsyncContext`, injects `irisHost` v1 & ES2020
    /// polyfills, evaluates `bundle_js`, verifies `globalThis.__IRIS_SOURCES__`, and calls `init`.
    pub async fn load(
        bundle_js: &str,
        sites_config_json: &str,
        config: SourcePackHostConfig,
        fetcher: Arc<dyn HttpFetcher>,
        stream_proxy: Arc<dyn StreamProxyRegistrar>,
    ) -> Result<Self, IrisError> {
        let rt = AsyncRuntime::new()
            .map_err(|e| IrisError::Internal(format!("failed to create AsyncRuntime: {e}")))?;
        rt.set_memory_limit(config.memory_limit_bytes).await;
        rt.set_max_stack_size(DEFAULT_MAX_STACK_SIZE_BYTES).await;

        let host_state = Arc::new(HostState::new(&config, fetcher, stream_proxy));
        install_promise_hook(&rt, Arc::clone(&host_state)).await;

        let context = AsyncContext::full(&rt)
            .await
            .map_err(|e| IrisError::Internal(format!("failed to create AsyncContext: {e}")))?;

        let bundle_owned = bundle_js.to_string();
        let state_for_init = Arc::clone(&host_state);
        context
            .with(move |ctx| -> Result<(), IrisError> {
                install_iris_host(&ctx, &state_for_init)
                    .map_err(|e| map_js_error(&ctx, e))?;
                install_prelude_natives(&ctx, &state_for_init.active_timers)
                    .map_err(|e| map_js_error(&ctx, e))?;
                ctx.eval::<(), _>(SOURCE_PACK_PRELUDE)
                    .map_err(|e| map_js_error(&ctx, e))?;
                ctx.eval::<(), _>(bundle_owned.as_str())
                    .map_err(|e| map_js_error(&ctx, e))?;

                let globals = ctx.globals();
                let api_val: Value = globals
                    .get("__IRIS_SOURCES__")
                    .map_err(|e| map_js_error(&ctx, e))?;
                if !api_val.is_object() || api_val.is_null() {
                    return Err(IrisError::Parse(
                        "globalThis.__IRIS_SOURCES__ is missing or not an object".to_string(),
                    ));
                }
                Ok(())
            })
            .await?;

        let (cmd_tx, cmd_rx) = mpsc::channel(ACTOR_CHANNEL_CAPACITY);
        let actor_state = Arc::clone(&host_state);
        tokio::spawn(async move {
            run_actor(rt, context, actor_state, cmd_rx).await;
        });

        let runtime = Self { cmd_tx, host_state };
        runtime
            .call_raw("init", json!([sites_config_json]), CancellationToken::new())
            .await?;
        Ok(runtime)
    }

    pub async fn reload_sites_config(&self, sites_config_json: &str) -> Result<(), IrisError> {
        let (tx, rx) = oneshot::channel();
        self.cmd_tx
            .send(ActorCommand::ReloadSitesConfig {
                sites_config_json: sites_config_json.to_string(),
                reply: tx,
            })
            .await
            .map_err(|_| IrisError::Internal("source pack runtime actor stopped".to_string()))?;

        rx.await
            .map_err(|_| IrisError::Internal("source pack runtime actor dropped reply".to_string()))?
    }

    pub async fn get_sites(
        &self,
        cancel: CancellationToken,
    ) -> Result<Vec<SourcePackSiteDescriptor>, IrisError> {
        let raw = self.call_raw("getSites", json!([]), cancel).await?;
        parse_sites_json(&raw)
    }

    pub async fn home(
        &self,
        site_key: &str,
        filter: bool,
        cancel: CancellationToken,
    ) -> Result<SiteHomeData, IrisError> {
        let raw = self
            .call_raw("home", json!([site_key, filter]), cancel)
            .await?;
        parse_home_json(site_key, &raw)
    }

    pub async fn category(
        &self,
        site_key: &str,
        tid: &str,
        pg: u32,
        filter: bool,
        ext: &BTreeMap<String, String>,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let raw = self
            .call_raw("category", json!([site_key, tid, pg, filter, ext]), cancel)
            .await?;
        parse_page_json(site_key, &raw, pg)
    }

    pub async fn search(
        &self,
        site_key: &str,
        wd: &str,
        pg: u32,
        quick: bool,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let raw = self
            .call_raw("search", json!([site_key, wd, pg, quick]), cancel)
            .await?;
        parse_page_json(site_key, &raw, pg)
    }

    pub async fn detail(
        &self,
        site_key: &str,
        ids: &[String],
        creds: &BTreeMap<String, BTreeMap<String, String>>,
        cancel: CancellationToken,
    ) -> Result<SourcePackDetailOutcome, IrisError> {
        let creds_val = serialize_creds_map(creds)?;
        let raw = self
            .call_raw("detail", json!([site_key, ids, creds_val]), cancel)
            .await?;
        parse_detail_outcome_json(site_key, ids, &raw)
    }

    pub async fn play(
        &self,
        site_key: &str,
        flag: &str,
        episode_token: &str,
        creds: &BTreeMap<String, BTreeMap<String, String>>,
        cancel: CancellationToken,
    ) -> Result<SourcePackPlayOutcome, IrisError> {
        let creds_val = serialize_creds_map(creds)?;
        let raw = self
            .call_raw(
                "play",
                json!([site_key, flag, episode_token, creds_val]),
                cancel,
            )
            .await?;
        parse_play_outcome_json(site_key, flag, episode_token, &raw)
    }

    pub async fn memory_usage(&self) -> SourcePackMemoryUsage {
        let (tx, rx) = oneshot::channel();
        if self
            .cmd_tx
            .send(ActorCommand::MemoryUsage { reply: tx })
            .await
            .is_err()
        {
            return SourcePackMemoryUsage {
                memory_used_bytes: 0,
                malloc_size_bytes: 0,
            };
        }
        rx.await.unwrap_or(SourcePackMemoryUsage {
            memory_used_bytes: 0,
            malloc_size_bytes: 0,
        })
    }

    pub fn cancel_token(&self, token: &str) {
        self.host_state.cancel_http_token(token);
    }

    async fn call_raw(
        &self,
        method: &str,
        args: JsonValue,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }
        let args_json = serde_json::to_string(&args)
            .map_err(|e| IrisError::InvalidInput(format!("failed to serialize RPC args: {e}")))?;

        let (tx, rx) = oneshot::channel();
        self.cmd_tx
            .send(ActorCommand::CallMethod {
                method: method.to_string(),
                args_json,
                cancel: cancel.clone(),
                reply: tx,
            })
            .await
            .map_err(|_| IrisError::Internal("source pack runtime actor stopped".to_string()))?;

        tokio::select! {
            _ = cancel.cancelled() => Err(IrisError::Cancelled),
            res = rx => res.map_err(|_| IrisError::Internal("source pack actor dropped reply".to_string()))?,
        }
    }
}

async fn run_actor(
    rt: AsyncRuntime,
    ctx: AsyncContext,
    host_state: Arc<HostState>,
    mut cmd_rx: mpsc::Receiver<ActorCommand>,
) {
    let drive_fut = rt.drive();
    tokio::pin!(drive_fut);

    loop {
        tokio::select! {
            _ = &mut drive_fut => break,
            maybe_cmd = cmd_rx.recv() => {
                let Some(cmd) = maybe_cmd else {
                    break;
                };
                match cmd {
                    ActorCommand::CallMethod { method, args_json, cancel, reply } => {
                        if cancel.is_cancelled() {
                            let _ = reply.send(Err(IrisError::Cancelled));
                            continue;
                        }
                        dispatch_js_method(&ctx, &host_state, &method, &args_json, cancel, reply).await;
                    }
                    ActorCommand::ReloadSitesConfig { sites_config_json, reply } => {
                        let method = pick_reload_method(&ctx).await;
                        let args_json = serde_json::to_string(&json!([sites_config_json]))
                            .unwrap_or_else(|_| "[]".to_string());
                        let (raw_tx, raw_rx) = oneshot::channel();
                        dispatch_js_method(
                            &ctx,
                            &host_state,
                            &method,
                            &args_json,
                            CancellationToken::new(),
                            raw_tx,
                        )
                        .await;
                        tokio::spawn(async move {
                            let res = raw_rx
                                .await
                                .map_err(|_| IrisError::Internal("source pack actor dropped reload".into()))
                                .and_then(|inner| inner.map(|_| ()));
                            let _ = reply.send(res);
                        });
                    }
                    ActorCommand::MemoryUsage { reply } => {
                        let usage = rt.memory_usage().await;
                        let _ = reply.send(SourcePackMemoryUsage {
                            memory_used_bytes: usage.memory_used_size.max(0) as u64,
                            malloc_size_bytes: usage.malloc_size.max(0) as u64,
                        });
                    }
                }
            }
        }
    }
}
