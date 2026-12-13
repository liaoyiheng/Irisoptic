mod catalog;
mod iptv;
mod lan;
mod library;
mod live;
mod media_delivery;
mod pan;
mod pan_host;
mod preview_media;
mod replay;
mod source_detail;
mod sources;
mod store_sync;
mod subscriptions;
mod user_error;
mod vod;

use std::{
    path::{Path, PathBuf},
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
};

use iris_catalog::{BangumiClient, CatalogPreviewFixtures, TitleIndex, TmdbClient};
use iris_model::{
    Clock, ErrorCode, HttpFetcher, IrisError, MemorySecureStore, SecureStore, SystemClock,
};
use iris_store::IrisStore;
use serde::{Serialize, de::DeserializeOwned};
use serde_json::{Value, json};
use tokio::sync::broadcast;

pub use replay::playback_contract_replay;
pub use subscriptions::EventSubscriptions;

pub struct IrisCore {
    store: Arc<IrisStore>,
    secrets: Arc<dyn SecureStore>,
    clock: SystemClock,
    http: Arc<dyn HttpFetcher>,
    packs: sources::SourcePacks,
    playback_generation: AtomicU64,
    vod: vod::SharedVod,
    proxy: vod::SharedProxy,
    fixture_media: preview_media::FixtureMedia,
    pan: pan::PanServices,
    iptv: iptv::IptvServices,
    live: live::LiveServices,
    lan: lan::LanServices,
    _temporary_pack_root: Option<tempfile::TempDir>,
    tmdb: TmdbClient,
    bangumi: BangumiClient,
    titles: TitleIndex,
    preview: Option<CatalogPreviewFixtures>,
    file_db: bool,
    events: broadcast::Sender<String>,
}

impl IrisCore {
    pub fn open(
        db_path: &Path,
        cache_dir: PathBuf,
        secure_store: Arc<dyn SecureStore>,
        http_fetcher: Arc<dyn HttpFetcher>,
    ) -> Result<Self, IrisError> {
        Self::assemble(
            IrisStore::open(db_path)?,
            cache_dir,
            secure_store,
            http_fetcher,
            true,
            None,
        )
    }

    pub fn open_in_memory(
        cache_dir: PathBuf,
        secure_store: Arc<dyn SecureStore>,
        http_fetcher: Arc<dyn HttpFetcher>,
    ) -> Result<Self, IrisError> {
        Self::assemble(
            IrisStore::open_in_memory()?,
            cache_dir,
            secure_store,
            http_fetcher,
            false,
            None,
        )
    }

    pub fn open_preview(cache_dir: PathBuf) -> Result<Self, IrisError> {
        let secrets = Arc::new(MemorySecureStore::default());
        let _ = secrets.set("tmdb", "api_key", "preview");
        Self::assemble(
            IrisStore::open_in_memory()?,
            cache_dir,
            secrets,
            Arc::new(iptv::PreviewHttp),
            false,
            Some(CatalogPreviewFixtures::default()),
        )
    }

    fn assemble(
        store: IrisStore,
        cache_dir: PathBuf,
        secrets: Arc<dyn SecureStore>,
        http: Arc<dyn HttpFetcher>,
        file_db: bool,
        preview: Option<CatalogPreviewFixtures>,
    ) -> Result<Self, IrisError> {
        let tmdb = TmdbClient::new(
            http.clone(),
            secrets.clone(),
            load_setting(&store, "tmdb.config")?,
        )?;
        let bangumi = BangumiClient::new(
            http.clone(),
            secrets.clone(),
            load_setting(&store, "bangumi.config")?,
        )?;
        if file_db {
            bangumi.set_cache_dir(cache_dir.join("bangumi"));
        }
        let titles = if file_db {
            std::fs::create_dir_all(&cache_dir).map_err(|_| {
                IrisError::new(ErrorCode::Storage, "Cannot create core cache directory")
            })?;
            TitleIndex::open(cache_dir.join("titles.sqlite"))?
        } else {
            TitleIndex::in_memory()?
        };
        let temporary = if file_db {
            None
        } else {
            Some(tempfile::tempdir().map_err(|_| {
                IrisError::new(ErrorCode::Storage, "Cannot create temporary core directory")
            })?)
        };
        let pack_root = temporary
            .as_ref()
            .map_or(cache_dir.as_path(), |temp| temp.path())
            .join("source-packs");
        let fingerprint = if preview.is_some() {
            "irisoptic-offline-preview".to_owned()
        } else {
            fingerprint_key(secrets.as_ref())?
        };
        let proxy = Arc::new(iris_media_proxy::StreamProxyServer::with_lan(lan_ip())?);
        let pan = pan::PanServices::new(
            http.clone(),
            secrets.clone(),
            proxy.clone(),
            preview.is_some(),
        );
        let host = pan.runtime_host();
        let packs = sources::SourcePacks::new(
            pack_root,
            fingerprint.into_bytes(),
            http.clone(),
            proxy.clone(),
            host,
            preview.is_some(),
        );
        let store = Arc::new(store);
        let clock = SystemClock::default();
        let iptv = iptv::IptvServices::new(
            store.clone(),
            http.clone(),
            Arc::new(SystemClock::default()),
            preview.is_some(),
        )?;
        let live = live::LiveServices::new(
            http.clone(),
            secrets.clone(),
            Arc::new(SystemClock::default()),
        );
        let lan = lan::LanServices::new()?;
        let (events, _) = broadcast::channel(1024);
        Ok(Self {
            store,
            secrets,
            clock,
            tmdb,
            bangumi,
            titles,
            preview,
            file_db,
            events,
            http,
            packs,
            playback_generation: AtomicU64::new(0),
            vod: Default::default(),
            proxy,
            fixture_media: Default::default(),
            pan,
            iptv,
            live,
            lan,
            _temporary_pack_root: temporary,
        })
    }

    pub(crate) fn next_playback_generation(&self) -> u64 {
        self.playback_generation.fetch_add(1, Ordering::AcqRel) + 1
    }

    pub(crate) fn is_current_playback_generation(&self, generation: u64) -> bool {
        self.playback_generation.load(Ordering::Acquire) == generation
    }

    fn check_playback_generation(&self, generation: u64) -> Result<(), IrisError> {
        if self.is_current_playback_generation(generation) {
            Ok(())
        } else {
            Err(vod::cancelled())
        }
    }

    async fn stop_playback(&self, params: &Value) -> Result<(), IrisError> {
        let scene = field::<Option<String>>(params, "scene")?.map(|scene| scene.to_ascii_lowercase());
        let request_id = field::<Option<u64>>(params, "requestId")?;
        match (scene.as_deref(), request_id) {
            (None, None) => {
                let generation = Some(self.next_playback_generation());
                self.stop_vod_at(None, generation).await?;
                self.stop_live_at(None, generation).await?;
                self.stop_iptv_at(None, generation).await?;
            }
            (None, Some(_)) => {
                self.stop_vod_if(request_id).await?;
                self.stop_live_if(request_id).await?;
                self.stop_iptv(request_id).await?;
            }
            (Some("vod"), _) => self.stop_vod_if(request_id).await?,
            (Some("live" | "platform_live"), _) => self.stop_live_if(request_id).await?,
            (Some("iptv"), _) => self.stop_iptv(request_id).await?,
            _ => return Err(IrisError::invalid_input("Unknown playback scene")),
        }
        Ok(())
    }

    pub fn subscribe_events(&self) -> broadcast::Receiver<String> {
        self.events.subscribe()
    }

    pub fn search_outcome_checker(
        &self,
    ) -> impl Fn(u64) -> Option<&'static str> + Send + Sync + 'static {
        subscriptions::outcome_checker(&self.packs.finished_outcomes)
    }

    pub async fn call_json(&self, method: &str, params_json: &str) -> String {
        let result = match serde_json::from_str::<Value>(params_json) {
            Ok(params) if params.is_object() => self.dispatch(method, &params).await,
            _ => Err(IrisError::invalid_input("Expected JSON parameters object")),
        };
        envelope(result)
    }

    async fn dispatch(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let now = self.clock.now_ms();
        match method {
            "core.status" => Ok(
                json!({"coreReady":true,"dbMode":if self.file_db {"file"} else {"memory"},"appVersion":env!("CARGO_PKG_VERSION"),"activePackInstalled":self.packs.status().await?,"tmdbConfigured":self.tmdb_configured()?,"autoNextEnabled":self.auto_next()?,"darkTheme":self.store.get_setting("dark_theme")?.as_deref() != Some("false"),"platforms":["bilibili","huya","douyu"]}),
            ),
            "settings.get" => {
                let key = setting_key(params)?;
                Ok(json!({"key":key,"value":self.store.get_setting(&key)?}))
            }
            "settings.set" => {
                self.store
                    .set_setting(&setting_key(params)?, &field::<String>(params, "value")?)?;
                Ok(json!({"saved":true}))
            }
            "settings.delete" => {
                self.store.delete_setting(&setting_key(params)?)?;
                Ok(json!({"deleted":true}))
            }
            "settings.get_auto_next" => Ok(json!({"enabled":self.auto_next()?})),
            "settings.set_auto_next" => {
                let enabled: bool = field(params, "enabled")?;
                self.store.set_setting(
                    "vod_auto_next_enabled",
                    if enabled { "true" } else { "false" },
                )?;
                Ok(json!({"enabled":enabled}))
            }
            "backup.export" => encode(self.store.export_local_backup(now)?),
            "backup.restore" => self.restore_backup(params),
            "playback.contract_replay" => {
                let fixture = params
                    .get("fixture")
                    .or_else(|| params.get("fixtureJson"))
                    .unwrap_or(params);
                let capture = match fixture.as_str() {
                    Some(text) => playback_contract_replay(text)?,
                    None => playback_contract_replay(&fixture.to_string())?,
                };
                serde_json::from_str(&capture).map_err(|_| internal_error())
            }
            method if method.starts_with("catalog.") => self.catalog(method, params).await,
            method if method.starts_with("library.") => self.library(method, params),
            method if method.starts_with("source_pack.") => {
                self.source_pack_call(method, params).await
            }
            method if method.starts_with("playback.") => self.playback_call(method, params).await,
            method if method.starts_with("pan.") => self.pan_call(method, params).await,
            method if method.starts_with("iptv.") => self.iptv_call(method, params).await,
            method if method.starts_with("live.") => self.live_call(method, params).await,
            method if method.starts_with("cast.") || method.starts_with("lan.") => {
                self.lan_call(method, params).await
            }
            _ => Err(unknown_method()),
        }
    }

    fn auto_next(&self) -> Result<bool, IrisError> {
        Ok(self.store.get_setting("vod_auto_next_enabled")?.as_deref() != Some("false"))
    }

    fn emit(&self, event: Value) {
        let _ = self.events.send(event.to_string());
    }
}

pub fn envelope(result: Result<Value, IrisError>) -> String {
    match result {
        Ok(data) => json!({"ok":true,"data":data}),
        Err(error) => json!({"ok":false,"error":error_value(error)}),
    }
    .to_string()
}

pub fn error_value(error: IrisError) -> Value {
    json!({"code":error.code,"message":user_error::user_message(error.code, &error.message),"retryable":error.retryable})
}

pub fn sanitize_error_message(message: &str) -> String {
    use std::sync::LazyLock;
    static URL: LazyLock<regex::Regex> =
        LazyLock::new(|| regex::Regex::new(r#"https?://[^\s<>\"']+"#).expect("URL pattern"));
    static SECRET: LazyLock<regex::Regex> = LazyLock::new(|| {
        regex::Regex::new(r"(?i)\b(?:api[ _-]?key|authorization|cookie|refresh[ _-]?token|read[ _-]?access[ _-]?token|access[ _-]?token|qr[ _-]?token)\s*[=:]").expect("secret pattern")
    });
    if let Ok(url) = url::Url::parse(message)
        && matches!(url.scheme(), "http" | "https")
    {
        return iris_net::redact_url_secrets(message);
    }
    if SECRET.is_match(message) {
        return user_error::CREDENTIAL_ERROR_MESSAGE.into();
    }
    URL.replace_all(message, |matched: &regex::Captures<'_>| {
        iris_net::redact_url_secrets(&matched[0])
    })
    .into_owned()
}

fn fingerprint_key(secrets: &dyn SecureStore) -> Result<String, IrisError> {
    const KEY: &str = "subscription_fingerprint_key";
    if let Some(key) = secrets.get("core", KEY)? {
        return Ok(key);
    }
    let key = uuid::Uuid::new_v4().to_string();
    secrets.set("core", KEY, &key)?;
    Ok(key)
}

fn lan_ip() -> Option<std::net::IpAddr> {
    if_addrs::get_if_addrs()
        .ok()?
        .into_iter()
        .filter(|address| !address.is_loopback())
        .map(|address| address.ip())
        .find(|address| matches!(address, std::net::IpAddr::V4(ip) if !ip.is_link_local()))
}

fn field<T: DeserializeOwned>(params: &Value, key: &str) -> Result<T, IrisError> {
    serde_json::from_value(params.get(key).cloned().unwrap_or_default())
        .map_err(|_| IrisError::invalid_input(format!("Invalid '{key}' parameter")))
}

fn encode(data: impl Serialize) -> Result<Value, IrisError> {
    serde_json::to_value(data).map_err(|_| internal_error())
}

fn load_setting<T: DeserializeOwned + Default>(
    store: &IrisStore,
    key: &str,
) -> Result<T, IrisError> {
    store.get_setting(key)?.map_or_else(
        || Ok(T::default()),
        |value| {
            serde_json::from_str(&value)
                .map_err(|_| IrisError::new(ErrorCode::Storage, "Invalid stored configuration"))
        },
    )
}

fn setting_key(params: &Value) -> Result<String, IrisError> {
    let key: String = field(params, "key")?;
    if key.trim().is_empty()
        || key.starts_with("tmdb.")
        || key.starts_with("bangumi.")
        || key.starts_with("internal.")
    {
        return Err(IrisError::invalid_input("Invalid application setting key"));
    }
    Ok(key)
}

fn unknown_method() -> IrisError {
    IrisError::invalid_input("Unknown core method")
}

fn internal_error() -> IrisError {
    IrisError::new(ErrorCode::Internal, "Failed to encode core response")
}
