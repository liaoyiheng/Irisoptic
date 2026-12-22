mod catalog;
mod iptv;
mod lan;
mod library;
#[cfg(test)]
mod library_tests;
mod live;
#[cfg(test)]
mod live_tests;
mod media_delivery;
mod pan;
mod pan_host;
mod pan_proxy;
mod preview_media;
mod replay;
mod settings;
mod source_detail;
mod sources;
mod store_sync;
mod subscriptions;
mod torrent;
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

use crate::settings::{normalize_setting, setting_default};

pub use replay::playback_contract_replay;
pub use subscriptions::EventSubscriptions;

pub struct IrisCore {
    store: Arc<IrisStore>,
    secrets: Arc<dyn SecureStore>,
    clock: SystemClock,
    http: Arc<dyn HttpFetcher>,
    packs: sources::SourcePacks,
    playback_generation: AtomicU64,
    torrent: torrent::TorrentServices,
    #[cfg(feature = "qa-observe")]
    observations: iris_torrent::qa::Store,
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
            IrisStore::open(db_path)?, cache_dir, secure_store, http_fetcher, Some(db_path), None,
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
            None,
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
            None,
            Some(CatalogPreviewFixtures::default()),
        )
    }

    fn assemble(
        store: IrisStore,
        cache_dir: PathBuf,
        secrets: Arc<dyn SecureStore>,
        http: Arc<dyn HttpFetcher>,
        db_path: Option<&Path>,
        preview: Option<CatalogPreviewFixtures>,
    ) -> Result<Self, IrisError> {
        let file_db = db_path.is_some();
        let (tmdb, bangumi, titles) =
            catalog_clients(&store, &cache_dir, &secrets, &http, file_db)?;
        let (pack_root, temporary) = pack_directory(db_path, &cache_dir)?;
        let fingerprint = if preview.is_some() {
            "irisoptic-offline-preview".to_owned()
        } else {
            fingerprint_key(secrets.as_ref())?
        };
        let proxy = Arc::new(iris_media_proxy::StreamProxyServer::with_lan(lan_ip())?);
        let vod = vod::SharedVod::default();
        let pan = pan::PanServices::new(
            Arc::downgrade(&vod),
            http.clone(),
            secrets.clone(),
            proxy.clone(),
            preview.is_some(),
        );
        let (events, _) = broadcast::channel(4096);
        let host = pan.runtime_host(events.clone());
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
        let core = Self {
            torrent: torrent::TorrentServices::new(&store, cache_dir)?,
            #[cfg(feature = "qa-observe")]
            observations: Default::default(),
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
            vod,
            proxy,
            fixture_media: Default::default(),
            pan,
            iptv,
            live,
            lan,
            _temporary_pack_root: temporary,
        };
        core.packs.prewarm();
        Ok(core)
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
            "core.status" => Ok(json!({
                "coreReady": true,
                "dbMode": if self.file_db {"file"} else {"memory"},
                "appVersion": env!("CARGO_PKG_VERSION"),
                "activePackInstalled": self.packs.has_registered_pack_fast()?,
                "tmdbConfigured": self.tmdb_configured()?,
                "autoNextEnabled": self.auto_next()?,
                "darkTheme": self.store.get_setting("dark_theme")?.as_deref() != Some("false"),
                "reducedMotion": self.store.get_setting("reduced_motion")?.as_deref() == Some("true"),
                "tvSoundFxEnabled": self.store.get_setting("tv_sound_fx_enabled")?.as_deref() != Some("false"),
                "platforms": ["bilibili","huya","douyu"],
            })),
            "settings.get" => {
                let key = setting_key(params)?;
                let value = if matches!(key.as_str(), "playbackSpeed" | "playback_speed") {
                    None
                } else {
                    self.store.get_setting(&key)?.or_else(|| setting_default(&key))
                };
                Ok(json!({"key":key,"value":value}))
            }
            "settings.set" => {
                let key = setting_key(params)?;
                let value = normalize_setting(&key, field::<String>(params, "value")?)?;
                if key != "playbackSpeed" && key != "playback_speed" {
                    self.store.set_setting(&key, &value)?;
                }
                if key == "liveDanmakuBlocklist" {
                    Box::pin(self.refresh_live_blocklist()).await?;
                }
                if matches!(key.as_str(), "catalogPreferences" | "tmdb.config") {
                    self.sync_tmdb_preferences()?;
                }
                Ok(json!({"saved":true,"value":value}))
            }
            "settings.delete" => {
                let key = setting_key(params)?;
                self.store.delete_setting(&key)?;
                if matches!(key.as_str(), "catalogPreferences" | "tmdb.config") {
                    self.sync_tmdb_preferences()?;
                }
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
            "backup.export" => self.export_backup(now),
            "backup.restore" | "backup.import" => self.restore_backup(params),
            method if method.starts_with("torrent.") => self.torrent_call(method, params).await,
            "playback.contract_replay" => replay_contract(params),
            method if method.starts_with("catalog.") => {
                Box::pin(self.catalog(method, params)).await
            }
            method if method.starts_with("library.") => self.library(method, params),
            method if method.starts_with("source_pack.") || method.starts_with("sources.") => {
                Box::pin(self.source_pack_call(method, params)).await
            }
            method if method.starts_with("playback.") => {
                Box::pin(self.playback_call(method, params)).await
            }
            method if method.starts_with("pan.") => Box::pin(self.pan_call(method, params)).await,
            method if method.starts_with("iptv.") => {
                Box::pin(self.iptv_call(method, params)).await
            }
            method if method.starts_with("live.") => Box::pin(self.live_call(method, params)).await,
            method if method.starts_with("cast.") || method.starts_with("lan.") => {
                Box::pin(self.lan_call(method, params)).await
            }
            _ => Err(unknown_method()),
        }
    }

    fn export_backup(&self, now: i64) -> Result<Value, IrisError> {
        let raw = self.store.export_local_backup_json(now)?;
        serde_json::from_str(&raw).map_err(|_| internal_error())
    }

    fn auto_next(&self) -> Result<bool, IrisError> {
        Ok(self.store.get_setting("vod_auto_next_enabled")?.as_deref() != Some("false"))
    }

    fn emit(&self, event: Value) {
        let _ = self.events.send(event.to_string());
    }
}

fn replay_contract(params: &Value) -> Result<Value, IrisError> {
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

pub fn envelope(result: Result<Value, IrisError>) -> String {
    match result {
        Ok(data) => json!({"ok":true,"data":data}),
        Err(error) => json!({"ok":false,"error":error_value(error)}),
    }
    .to_string()
}

pub fn error_value(error: IrisError) -> Value {
    let code = torrent::wire_code(&error);
    json!({"code":code,"message":user_error::user_message(error.code, &error.message),"retryable":error.retryable})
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

fn catalog_clients(
    store: &IrisStore,
    cache_dir: &Path,
    secrets: &Arc<dyn SecureStore>,
    http: &Arc<dyn HttpFetcher>,
    file_db: bool,
) -> Result<(TmdbClient, BangumiClient, TitleIndex), IrisError> {
    let tmdb = TmdbClient::new(
        http.clone(),
        secrets.clone(),
        catalog::effective_tmdb_config(store, load_setting(store, "tmdb.config")?)?,
    )?;
    let bangumi = BangumiClient::new(
        http.clone(),
        secrets.clone(),
        load_setting(store, "bangumi.config")?,
    )?;
    if file_db {
        bangumi.set_cache_dir(cache_dir.join("bangumi"));
    }
    let titles = if file_db {
        std::fs::create_dir_all(cache_dir).map_err(|_| {
            IrisError::new(ErrorCode::Storage, "Cannot create core cache directory")
        })?;
        TitleIndex::open(cache_dir.join("titles.sqlite"))?
    } else {
        TitleIndex::in_memory()?
    };
    Ok((tmdb, bangumi, titles))
}

fn pack_directory(
    db_path: Option<&Path>,
    cache_dir: &Path,
) -> Result<(PathBuf, Option<tempfile::TempDir>), IrisError> {
    let temporary = if db_path.is_some() {
        None
    } else {
        Some(tempfile::tempdir().map_err(|_| {
            IrisError::new(ErrorCode::Storage, "Cannot create temporary core directory")
        })?)
    };
    let pack_root = if let Some(temp) = &temporary {
        temp.path().join("source-packs")
    } else {
        let data_dir = db_path
            .and_then(Path::parent)
            .filter(|path| !path.as_os_str().is_empty())
            .unwrap_or(cache_dir);
        let pack_root = data_dir.join("source-packs");
        iris_source_pack::migrate_legacy_root(&cache_dir.join("source-packs"), &pack_root)?;
        pack_root
    };
    Ok((pack_root, temporary))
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
        || key == torrent::LIMIT_KEY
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
