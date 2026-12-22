use std::sync::{Arc, Mutex, MutexGuard};

use iris_model::{Clock, SystemClock};
use iris_store::{CatalogCacheLookup, IrisStore};

use super::*;

const MINUTE: i64 = 60_000;
const HOUR: i64 = 60 * MINUTE;

pub(super) enum Request {
    Movies(u32),
    Tv(u32),
    Home(u32),
    Detail { key: CatalogKey, core: bool },
}

impl Request {
    pub(super) fn cache_key(&self, config: &TmdbConfig) -> String {
        let (endpoint, args) = match self {
            Self::Movies(page) => ("movie_shelves", json!(page)),
            Self::Tv(page) => ("tv_shelves", json!(page)),
            Self::Home(page) => ("home", json!(page)),
            Self::Detail { key, core } => (
                if *core { "detail_core" } else { "detail" },
                json!([key.kind, key.id]),
            ),
        };
        let signature = json!([
            config.language,
            config.region,
            config.watch_region,
            config.certification,
            config.include_adult,
            config.api_base,
            config.image_base
        ]);
        format!("tmdb:{endpoint}:{args}:{signature}")
    }

    fn ttl(&self) -> (i64, i64) {
        match self {
            Self::Detail { .. } => (30 * MINUTE, 24 * HOUR),
            _ => (5 * MINUTE, 12 * HOUR),
        }
    }

    async fn fetch(&self, client: &TmdbClient) -> Result<Value, IrisError> {
        match self {
            Self::Movies(page) => encode(Box::pin(client.movie_shelves(*page)).await?),
            Self::Tv(page) => encode(Box::pin(client.tv_shelves(*page)).await?),
            Self::Home(page) => encode(Box::pin(client.trending(*page)).await?),
            Self::Detail { key, core: true } => {
                encode_detail(Box::pin(client.detail_core(key)).await?)
            }
            Self::Detail { key, core: false } => {
                encode_detail(Box::pin(client.detail(key)).await?)
            }
        }
    }
}

// Track foreground writes too, so an API key change can fence off late responses
// even when every visible preference stays the same.
struct Flight {
    store: Arc<IrisStore>,
    key: String,
    cancel: CancellationToken,
}

pub(super) struct Flights(Vec<Arc<Flight>>);

pub(super) fn lock_flights() -> MutexGuard<'static, Flights> {
    static FLIGHTS: Mutex<Flights> = Mutex::new(Flights(Vec::new()));
    FLIGHTS.lock().unwrap_or_else(|err| err.into_inner())
}

impl Flights {
    pub(super) fn invalidate(&self, core: &IrisCore) -> Result<(), IrisError> {
        for flight in &self.0 {
            if Arc::ptr_eq(&flight.store, &core.store) {
                flight.cancel.cancel();
            }
        }
        core.tmdb.clear_memory_cache();
        core.store.delete_catalog_cache_prefix("tmdb:")?;
        Ok(())
    }

    fn begin(&mut self, store: &Arc<IrisStore>, key: String) -> Guard {
        let flight = Arc::new(Flight {
            store: store.clone(),
            key,
            cancel: CancellationToken::new(),
        });
        self.0.push(flight.clone());
        Guard(flight)
    }
}

struct Guard(Arc<Flight>);

impl Drop for Guard {
    fn drop(&mut self) {
        lock_flights()
            .0
            .retain(|other| !Arc::ptr_eq(other, &self.0));
    }
}

impl Guard {
    async fn load(&self, client: &TmdbClient, request: Request) -> Result<Value, IrisError> {
        let data = Box::pin(request.fetch(client)).await?;
        let payload = data.to_string();
        let (soft, hard) = request.ttl();
        let _lock = lock_flights();
        if !self.0.cancel.is_cancelled() {
            // A failed cache write should not hide a successful provider response.
            let _ = self.0.store.put_catalog_cache(
                &self.0.key,
                &payload,
                SystemClock::default().now_ms(),
                soft,
                hard,
            );
        }
        Ok(data)
    }
}

impl IrisCore {
    pub(super) async fn tmdb_cached(&self, request: Request) -> Result<Value, IrisError> {
        let (guard, stale, config, expired) = {
            let mut flights = lock_flights();
            let config = self.tmdb.config();
            let key = request.cache_key(&config);
            let lookup = self.store.get_catalog_cache(&key, self.clock.now_ms())?;
            let expired = matches!(lookup, CatalogCacheLookup::Expired);
            let stale: Option<Value> = match lookup {
                CatalogCacheLookup::Fresh(entry) => {
                    if let Ok(value) = serde_json::from_str(&entry.payload_json) {
                        return Ok(value);
                    }
                    None
                }
                CatalogCacheLookup::Stale(entry) => serde_json::from_str(&entry.payload_json).ok(),
                CatalogCacheLookup::Expired | CatalogCacheLookup::Miss => None,
            };
            if let Some(value) = stale.as_ref()
                && flights.0.iter().any(|f| {
                    Arc::ptr_eq(&self.store, &f.store) && f.key == key && !f.cancel.is_cancelled()
                })
            {
                return Ok(value.clone());
            }
            (flights.begin(&self.store, key), stale, config, expired)
        };
        if let Some(value) = stale {
            if let Ok(handle) = tokio::runtime::Handle::try_current() {
                // An independent client bypasses the warm provider memory cache.
                let http = self.http.clone();
                let secrets = self.secrets.clone();
                handle.spawn(async move {
                    if let Ok(client) = TmdbClient::new(http, secrets, config) {
                        tokio::select! {
                            biased;
                            _ = guard.0.cancel.cancelled() => {},
                            _ = Box::pin(guard.load(&client, request)) => {},
                        }
                    }
                });
            }
            return Ok(value);
        }
        if expired {
            let client = TmdbClient::new(self.http.clone(), self.secrets.clone(), config)?;
            return Box::pin(guard.load(&client, request)).await;
        }
        Box::pin(guard.load(&self.tmdb, request)).await
    }
}
