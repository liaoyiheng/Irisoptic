use super::*;
use std::any::{Any, TypeId};
use std::collections::VecDeque;
use tokio::sync::watch;

/// Each validated ConfigVersion owns a separate cache and flight namespace.
/// The request key only needs the remaining inputs and the parsed output type.
#[derive(Clone, PartialEq, Eq, Hash)]
pub(super) struct RequestKey {
    path: String,
    query: BTreeMap<String, String>,
    credential_hash: [u8; 32],
}

impl RequestKey {
    pub(super) fn new(
        path: &str,
        query: &BTreeMap<String, String>,
        credential: &(&str, String),
    ) -> Self {
        let mut hash = Sha256::new();
        hash.update(credential.0);
        hash.update(credential.1.as_bytes());
        Self {
            path: path.into(),
            query: query.clone(),
            credential_hash: hash.finalize().into(),
        }
    }
}

type Key = (TypeId, RequestKey);
type Value = Arc<dyn Any + Send + Sync>;
type Response = Result<Value, IrisError>;

enum Flight<'a> {
    Leader(Leader<'a>),
    Waiter(watch::Receiver<Option<Response>>),
}

struct Pending {
    receiver: watch::Receiver<Option<Response>>,
    preview: Option<Value>,
}

#[derive(Default)]
struct Entries {
    ready: VecDeque<(Key, Instant, Value)>,
    pending: HashMap<Key, Pending>,
}

pub(super) struct Memory {
    capacity: usize,
    ttl: Duration,
    entries: Mutex<Entries>,
}

impl Default for Memory {
    fn default() -> Self {
        Self::new(128, CACHE_TTL)
    }
}

impl Memory {
    fn new(capacity: usize, ttl: Duration) -> Self {
        Self {
            capacity,
            ttl,
            entries: Mutex::default(),
        }
    }

    fn lookup(&self, entries: &mut Entries, key: &Key) -> Option<Value> {
        let index = entries.ready.iter().position(|(k, _, _)| k == key)?;
        let entry = entries.ready.remove(index)?;
        if entry.1.elapsed() >= self.ttl {
            return None;
        }
        let value = entry.2.clone();
        entries.ready.push_back(entry);
        Some(value)
    }

    pub(super) fn get<T: Clone + 'static>(&self, key: RequestKey) -> Option<T> {
        let key = (TypeId::of::<T>(), key);
        let mut entries = self.entries.lock();
        let value = self
            .lookup(&mut entries, &key)
            .or_else(|| entries.pending.get(&key)?.preview.clone())?;
        drop(entries);
        value.downcast_ref::<T>().cloned()
    }

    /// Only core reads can see a preview. Full requests keep waiting for the final result.
    pub(super) fn preview<T: Send + Sync + 'static>(&self, request: RequestKey, value: T) {
        if let Some(pending) = self
            .entries
            .lock()
            .pending
            .get_mut(&(TypeId::of::<T>(), request))
        {
            pending.preview = Some(Arc::new(value));
        }
    }

    pub(super) async fn run<T: Clone + Send + Sync + 'static>(
        &self,
        request: RequestKey,
        fetch: impl Future<Output = Result<T, IrisError>>,
    ) -> Result<T, IrisError> {
        let key = (TypeId::of::<T>(), request);
        let role = {
            let mut entries = self.entries.lock();
            if let Some(hit) = self.lookup(&mut entries, &key) {
                drop(entries);
                return Ok(unpack::<T>(&hit));
            }
            if let Some(pending) = entries.pending.get(&key) {
                Flight::Waiter(pending.receiver.clone())
            } else {
                let (sender, receiver) = watch::channel(None);
                entries.pending.insert(
                    key.clone(),
                    Pending {
                        receiver,
                        preview: None,
                    },
                );
                Flight::Leader(Leader {
                    memory: self,
                    key,
                    sender,
                })
            }
        };
        let response = match role {
            Flight::Waiter(mut waiter) => {
                waiter.changed().await.map_err(|_| http::cancelled())?;
                waiter
                    .borrow_and_update()
                    .clone()
                    .ok_or_else(http::cancelled)?
            }
            Flight::Leader(leader) => {
                let result = fetch.await.map(|value| Arc::new(value) as Value);
                if let Ok(value) = &result
                    && self.capacity > 0
                    && !self.ttl.is_zero()
                {
                    let mut entries = self.entries.lock();
                    if entries.ready.len() == self.capacity {
                        entries.ready.pop_front();
                    }
                    entries
                        .ready
                        .push_back((leader.key.clone(), Instant::now(), value.clone()));
                }
                // Remove the flight before notifying so an immediate retry starts fresh.
                let sender = leader.sender.clone();
                drop(leader);
                sender.send_replace(Some(result.clone()));
                result
            }
        };
        response.map(|value| unpack::<T>(&value))
    }
}

fn unpack<T: Clone + 'static>(value: &Value) -> T {
    value
        .downcast_ref::<T>()
        .expect("cache key includes TypeId")
        .clone()
}

struct Leader<'a> {
    memory: &'a Memory,
    key: Key,
    sender: watch::Sender<Option<Response>>,
}

impl Drop for Leader<'_> {
    fn drop(&mut self) {
        // Dropping the last sender wakes all waiters even if the fetch was aborted.
        self.memory.entries.lock().pending.remove(&self.key);
    }
}

impl TmdbClient {
    /// Resets all in-memory results and cancels outstanding requests for the old version.
    pub fn clear_memory_cache(&self) {
        self.state.lock().reset(None, None);
    }

    /// Defaults to 128 results for five minutes. Zero disables retention, keeping singleflight.
    pub fn set_memory_cache_limits(&self, capacity: usize, ttl: Duration) {
        self.state
            .lock()
            .reset(None, Some(Memory::new(capacity, ttl)));
    }
}

impl State {
    pub(super) fn reset(&mut self, config: Option<TmdbConfig>, memory: Option<Memory>) {
        self.config.cancel.cancel();
        let previous = &self.config.memory;
        self.config.memory =
            Arc::new(memory.unwrap_or_else(|| Memory::new(previous.capacity, previous.ttl)));
        self.config.cancel = CancellationToken::new();
        if let Some(config) = config {
            self.config.config = config;
        }
        self.search.clear();
        self.seasons.clear();
        self.art.clear();
    }
}
