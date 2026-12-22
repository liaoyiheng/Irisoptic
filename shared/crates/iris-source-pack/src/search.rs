use std::{
    collections::{HashMap, HashSet},
    sync::{Arc, Weak},
    time::{Duration, Instant},
};

use iris_model::{
    CancellationToken, ErrorCode, IrisError, MediaKey, PageResult, RankedSearchHit, SearchCard,
    SiteSearchEvent, SiteSearchItem, SiteSearchStatus, SourceSite, VodPackIdentity,
};
use parking_lot::Mutex;
use tokio::{
    sync::{Semaphore, mpsc},
    task::JoinSet,
};

use crate::{manager::ActivePack, runtime::script_error};

mod adapter;
mod ranking;
#[cfg(test)]
mod tests;

pub use adapter::SearchAdapter;
pub use ranking::title_tier;
use ranking::{site_bucket, summarize};

pub struct SearchCoordinator {
    current: Arc<Mutex<Current>>,
    parallelism: usize,
    site_timeout: Duration,
}

#[derive(Default)]
struct Current {
    generation: u64,
    job: Weak<SearchJob>,
}

#[derive(Debug, Clone)]
pub struct SiteSnapshot {
    pub site_key: String,
    pub status: Option<SiteSearchStatus>,
    pub arrival_seq: Option<u64>,
    pub items: Vec<RankedSearchHit>,
    pub page_count: Option<u32>,
    pub page: u32,
}

pub struct SearchHandle {
    job: Arc<SearchJob>,
    events: mpsc::UnboundedReceiver<SiteSearchEvent>,
}
struct SearchJob {
    current: Arc<Mutex<Current>>,
    request_id: u64,
    identity: VodPackIdentity,
    query: String,
    quick: bool,
    adapter: Arc<dyn SearchAdapter>,
    sites: Vec<SourceSite>,
    permits: Semaphore,
    timeout: Duration,
    cancel: CancellationToken,
    state: Mutex<SearchState>,
    events: mpsc::UnboundedSender<SiteSearchEvent>,
}
struct SearchState {
    next_seq: u64,
    sites: Vec<SiteState>,
}
struct SiteState {
    view: SiteSnapshot,
    seen: HashSet<MediaKey>,
    pending: bool,
    requested_page: u32,
}

impl SearchCoordinator {
    pub fn new(parallelism: usize, site_timeout: Duration) -> Self {
        Self {
            current: Arc::default(),
            parallelism: parallelism.max(1),
            site_timeout,
        }
    }

    /// Schedule on the live event stream while its receiver is owned by a collector.
    /// After SearchFinished, use the completed SearchHandle instead.
    pub fn retry_site(&self, request_id: u64, site_key: &str) -> bool {
        let job = self.current.lock().job.upgrade();
        job.is_some_and(|job| {
            job.request_id == request_id && job.retry_failed(Some(site_key), true)
        })
    }

    pub fn submit(&self, pack: Arc<ActivePack>, query: String, quick: bool) -> SearchHandle {
        self.submit_with_adapter(
            pack.identity.clone(),
            &pack.sites,
            pack.clone(),
            query,
            quick,
        )
    }

    pub fn submit_with_adapter(
        &self,
        identity: VodPackIdentity,
        sites: &[SourceSite],
        adapter: Arc<dyn SearchAdapter>,
        query: String,
        quick: bool,
    ) -> SearchHandle {
        let mut seen = HashSet::new();
        let sites: Vec<_> = sites
            .iter()
            .filter(|site| {
                site.iris_meta.enabled
                    && site.capabilities.search.unwrap_or(site.searchable)
                    && site.capabilities.play != Some(false)
                    && seen.insert(site.key.as_str())
            })
            .cloned()
            .collect();
        let state = SearchState {
            next_seq: 1,
            sites: sites
                .iter()
                .map(|site| SiteState {
                    view: SiteSnapshot {
                        site_key: site.key.clone(),
                        status: None,
                        arrival_seq: None,
                        items: Vec::new(),
                        page_count: None,
                        page: 0,
                    },
                    seen: HashSet::new(),
                    pending: true,
                    requested_page: 1,
                })
                .collect(),
        };
        let cancel = CancellationToken::new();
        let mut current = self.current.lock();
        current.generation += 1;
        if let Some(previous) = current.job.upgrade() {
            previous.cancel.cancel();
        }
        let (send, events) = mpsc::unbounded_channel();
        let job = Arc::new(SearchJob {
            current: self.current.clone(),
            request_id: current.generation,
            identity,
            query,
            quick,
            adapter,
            sites,
            permits: Semaphore::new(self.parallelism),
            timeout: self.site_timeout,
            cancel,
            state: Mutex::new(state),
            events: send,
        });
        current.job = Arc::downgrade(&job);
        drop(current);
        tokio::spawn(
            job.clone()
                .run((0..job.sites.len()).map(|index| (index, 1)).collect()),
        );
        SearchHandle { job, events }
    }
}

impl SearchHandle {
    pub fn request_id(&self) -> u64 {
        self.job.request_id
    }
    pub fn identity(&self) -> &VodPackIdentity {
        &self.job.identity
    }
    pub fn cancel(&self) {
        self.job.cancel.cancel();
    }

    pub fn is_current(&self) -> bool {
        self.job.is_current()
    }

    pub async fn recv(&mut self) -> Option<SiteSearchEvent> {
        tokio::select! {
            biased;
            _ = self.job.cancel.cancelled() => None,
            event = self.events.recv() => event.filter(|_| self.job.is_current()),
        }
    }

    pub fn sites(&self) -> Vec<SiteSnapshot> {
        let mut sites: Vec<_> = self
            .job
            .state
            .lock()
            .sites
            .iter()
            .map(|site| site.view.clone())
            .collect();
        sites.sort_by_key(|site| (site_bucket(site), site.arrival_seq.unwrap_or(u64::MAX)));
        sites
    }

    pub fn hits(&self) -> Vec<RankedSearchHit> {
        let mut hits: Vec<_> = self
            .job
            .state
            .lock()
            .sites
            .iter()
            .flat_map(|site| site.view.items.iter().cloned())
            .collect();
        hits.sort_by_key(|hit| (hit.title_tier, hit.arrival_seq, hit.item_index));
        hits
    }

    pub fn retry_site(&self, site_key: &str) -> bool {
        self.retry_failed(Some(site_key))
    }

    pub fn retry_failed(&self, site_key: Option<&str>) -> bool {
        self.job.retry_failed(site_key, false)
    }

    pub fn next_page(&self, site_key: &str) -> bool {
        self.job.schedule(false, |site| {
            (site.view.site_key == site_key
                && matches!(
                    site.view.status,
                    Some(SiteSearchStatus::Ready | SiteSearchStatus::Empty)
                )
                && site
                    .view
                    .page_count
                    .is_some_and(|count| site.view.page < count))
            .then(|| site.view.page + 1)
        })
    }
}

impl SearchJob {
    fn retry_failed(self: &Arc<Self>, site_key: Option<&str>, live_only: bool) -> bool {
        self.schedule(live_only, |site| {
            (site_key.is_none_or(|key| key == site.view.site_key)
                && matches!(
                    site.view.status,
                    Some(SiteSearchStatus::Failed { .. } | SiteSearchStatus::TimedOut)
                ))
            .then_some(site.requested_page)
        })
    }

    fn schedule(
        self: &Arc<Self>,
        live_only: bool,
        mut page: impl FnMut(&SiteState) -> Option<u32>,
    ) -> bool {
        let current = self.current.lock();
        if current.generation != self.request_id || self.cancel.is_cancelled() {
            return false;
        }
        let mut state = self.state.lock();
        if live_only && !state.sites.iter().any(|site| site.pending) {
            return false;
        }
        let tasks: Vec<_> = state
            .sites
            .iter_mut()
            .enumerate()
            .filter_map(|(index, site)| {
                if site.pending {
                    return None;
                }
                let page = page(site)?;
                site.pending = true;
                site.requested_page = page;
                Some((index, page))
            })
            .collect();
        if tasks.is_empty() {
            return false;
        }
        tokio::spawn(self.clone().run(tasks));
        true
    }
}

impl Drop for SearchHandle {
    fn drop(&mut self) {
        self.cancel();
    }
}

impl SearchJob {
    fn is_current(&self) -> bool {
        self.current.lock().generation == self.request_id
    }

    async fn run(self: Arc<Self>, tasks: Vec<(usize, u32)>) {
        if tasks.is_empty() {
            let current = self.current.lock();
            if current.generation == self.request_id {
                let outcome = summarize(&self.state.lock(), self.cancel.is_cancelled());
                let _ = self.events.send(SiteSearchEvent::SearchFinished {
                    request_id: self.request_id,
                    outcome,
                });
            }
            return;
        }
        let mut jobs = JoinSet::new();
        let mut pending = HashMap::new();
        for (index, page) in tasks {
            let job = self.clone();
            let spawned = jobs.spawn(async move { job.search_one(index, page).await });
            pending.insert(spawned.id(), (index, page));
        }
        while let Some(completed) = jobs.join_next_with_id().await {
            let (task, result) = match completed {
                Ok((task, result)) => (task, result),
                Err(error) => (
                    error.id(),
                    SiteResult::failed(script_error("站点搜索任务异常终止")),
                ),
            };
            let (index, page) = pending
                .remove(&task)
                .expect("joined search task is tracked");
            if !self.record(index, page, result) {
                return;
            }
        }
    }

    async fn search_one(&self, index: usize, page: u32) -> SiteResult {
        let permit = tokio::select! {
            biased;
            _ = self.cancel.cancelled() => return SiteResult::cancelled(None),
            permit = self.permits.acquire() => permit.expect("search semaphore remains open"),
        };
        let now = Instant::now();
        let child = self.cancel.child_token();
        let _cancel = child.clone().drop_guard();
        let response = tokio::select! {
            biased;
            _ = self.cancel.cancelled() => return SiteResult::cancelled(Some(elapsed(now))),
            response = tokio::time::timeout(self.timeout, self.adapter.search_site(&self.sites[index], &self.query, page, self.quick, child)) => response,
        };
        drop(permit);
        let outcome = match response {
            Ok(Ok(value)) => SiteResult::ready(value),
            Ok(Err(error)) if error.code == ErrorCode::Cancelled => SiteResult::cancelled(None),
            Ok(Err(error)) if error.code == ErrorCode::Timeout => SiteResult::timeout(),
            Ok(Err(error)) => SiteResult::failed(error),
            Err(_) => SiteResult::timeout(),
        };
        SiteResult {
            elapsed_ms: Some(elapsed(now)),
            ..outcome
        }
    }

    fn record(&self, index: usize, page: u32, mut result: SiteResult) -> bool {
        let current = self.current.lock();
        if current.generation != self.request_id {
            return false;
        }
        if self.cancel.is_cancelled() {
            result = SiteResult::cancelled(result.elapsed_ms);
        }
        let mut state = self.state.lock();
        let arrival_seq = state.next_seq;
        state.next_seq += 1;
        let site = &mut state.sites[index];
        site.pending = false;
        let mut items = Vec::new();
        let mut page_count = None;
        if let Some(data) = result.page {
            page_count = data.page_count;
            site.view.page = page;
            site.view.page_count = page_count;
            for (item_index, card) in data.items.into_iter().enumerate() {
                if card.media_key.config_id == self.identity.config_id
                    && card.media_key.site_key == site.view.site_key
                    && site.seen.insert(card.media_key.clone())
                {
                    let title_tier = title_tier(&self.query, &card.title);
                    site.view.items.push(RankedSearchHit {
                        title_tier,
                        card: card.clone(),
                        arrival_seq,
                        item_index,
                    });
                    items.push(SiteSearchItem { card, title_tier });
                }
            }
            items.sort_by_key(|item| item.title_tier);
            site.view.items.sort_by_key(|hit| hit.title_tier);
            result.status = if site.view.items.is_empty() {
                SiteSearchStatus::Empty
            } else {
                SiteSearchStatus::Ready
            };
        }
        site.view.status = Some(result.status.clone());
        if site.view.arrival_seq.is_none() || (page == 1 && !site.view.items.is_empty()) {
            site.view.arrival_seq = Some(arrival_seq);
        }
        let _ = self.events.send(SiteSearchEvent::SiteFinished {
            request_id: self.request_id,
            tier: self.sites[index].tier,
            site_key: site.view.site_key.clone(),
            site_group: self.sites[index]
                .iris_meta
                .group
                .clone()
                .unwrap_or_default(),
            best_tier: site.view.items.first().map_or(4, |hit| hit.title_tier),
            arrival_seq,
            status: result.status,
            elapsed_ms: result.elapsed_ms,
            items,
            page_count,
        });
        if state.sites.iter().all(|site| !site.pending) {
            let outcome = summarize(&state, self.cancel.is_cancelled());
            let _ = self.events.send(SiteSearchEvent::SearchFinished {
                request_id: self.request_id,
                outcome,
            });
        }
        true
    }
}

struct SiteResult {
    status: SiteSearchStatus,
    elapsed_ms: Option<u64>,
    page: Option<PageResult<SearchCard>>,
}
impl SiteResult {
    fn ready(page: PageResult<SearchCard>) -> Self {
        Self {
            status: SiteSearchStatus::Ready,
            elapsed_ms: None,
            page: Some(page),
        }
    }
    fn failed(error: IrisError) -> Self {
        Self {
            status: SiteSearchStatus::Failed { error },
            elapsed_ms: None,
            page: None,
        }
    }
    fn timeout() -> Self {
        Self {
            status: SiteSearchStatus::TimedOut,
            elapsed_ms: None,
            page: None,
        }
    }
    fn cancelled(elapsed_ms: Option<u64>) -> Self {
        Self {
            status: SiteSearchStatus::Cancelled,
            elapsed_ms,
            page: None,
        }
    }
}

fn elapsed(now: Instant) -> u64 {
    now.elapsed().as_millis().try_into().unwrap_or(u64::MAX)
}
