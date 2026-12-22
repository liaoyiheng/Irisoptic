use std::{
    collections::{HashMap, VecDeque},
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
    thread::{self, JoinHandle},
};

use iris_model::{
    CancellationToken, ErrorCode, IrisError, RankedSearchHit, SearchOutcome, SiteSearchEvent,
    SiteSearchStatus,
};
use iris_source_pack::SearchHandle;
use parking_lot::Mutex;
use serde_json::{Value, json};
use tokio::{
    runtime::Handle,
    sync::{Mutex as AsyncMutex, broadcast},
};

pub(crate) struct SearchDelivery {
    pub events: broadcast::Sender<String>,
    pub completed: Arc<AsyncMutex<Option<SearchHandle>>>,
    pub active: Arc<Mutex<Option<(u64, CancellationToken)>>>,
    pub outcomes: SearchOutcomes,
}

impl SearchDelivery {
    pub async fn collect(
        self,
        mut handle: SearchHandle,
        cancel: CancellationToken,
        include_hits: bool,
    ) -> (Vec<Value>, Vec<RankedSearchHit>, SearchOutcome) {
        let Self {
            events,
            completed,
            active,
            outcomes,
        } = self;
        let id = handle.request_id();
        let mut results = Vec::new();
        let outcome = loop {
            tokio::select! {
                biased;
                _ = cancel.cancelled() => { handle.cancel(); break SearchOutcome::Cancelled; }
                event = handle.recv() => match event {
                    Some(SiteSearchEvent::SearchFinished { outcome, .. }) => break outcome,
                    Some(event) => if let Ok(event) = site_event(event) {
                        let _ = events.send(json!({"kind":"search_site_finished","requestId":id,"event":event}).to_string());
                        if include_hits {
                            results.push(event);
                        }
                    },
                    None => break SearchOutcome::Cancelled,
                },
            }
        };
        let hits = if include_hits {
            handle.hits()
        } else {
            Vec::new()
        };
        record_completed(&completed, &active, handle, false).await;
        publish_search_outcome(&events, &outcomes, id, &outcome);
        (results, hits, outcome)
    }
}

pub(crate) async fn record_completed(
    completed: &AsyncMutex<Option<SearchHandle>>,
    active: &Mutex<Option<(u64, CancellationToken)>>,
    handle: SearchHandle,
    retry: bool,
) {
    let mut completed = completed.lock().await;
    let mut active = active.lock();
    if active
        .as_ref()
        .is_some_and(|(id, _)| *id == handle.request_id())
    {
        active.take();
        if !retry || (completed.is_none() && handle.is_current()) {
            *completed = Some(handle);
        }
    }
}

#[derive(serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct EventHeader {
    request_id: u64,
    kind: Option<String>,
}

type OutcomeChecker = dyn Fn(u64) -> Option<&'static str> + Send;

pub(crate) type SearchOutcomes = Arc<Mutex<VecDeque<(u64, &'static str)>>>;

pub(crate) fn record_outcome(outcomes: &SearchOutcomes, id: u64, status: &'static str) {
    let mut outcomes = outcomes.lock();
    if outcomes.len() == 64 {
        outcomes.pop_front();
    }
    outcomes.push_back((id, status));
}

pub(crate) fn outcome_checker(
    outcomes: &SearchOutcomes,
) -> impl Fn(u64) -> Option<&'static str> + Send + Sync + 'static + use<> {
    let outcomes = outcomes.clone();
    move |id| {
        outcomes
            .lock()
            .iter()
            .find_map(|&(request, status)| (request == id).then_some(status))
    }
}

pub(crate) fn publish_search_outcome(
    events: &broadcast::Sender<String>,
    outcomes: &SearchOutcomes,
    id: u64,
    outcome: &SearchOutcome,
) {
    let status = if *outcome == SearchOutcome::Cancelled {
        "cancelled"
    } else {
        "completed"
    };
    record_outcome(outcomes, id, status);
    let _ = events.send(search_finished(id, status));
}

fn search_finished(id: u64, status: &'static str) -> String {
    json!({"kind":"search_finished","requestId":id,"outcome":status}).to_string()
}

pub(crate) fn site_event(mut event: SiteSearchEvent) -> Result<serde_json::Value, IrisError> {
    if let SiteSearchEvent::SiteFinished {
        status: SiteSearchStatus::Failed { error },
        ..
    } = &mut event
    {
        error.message = crate::user_error::user_message(error.code, &error.message);
        error.details = None;
    }
    crate::encode(event)
}

#[derive(Default)]
pub struct EventSubscriptions {
    next_id: AtomicU64,
    workers: Mutex<HashMap<u64, Worker>>,
}

struct Worker {
    cancel: CancellationToken,
    thread: JoinHandle<()>,
}

impl EventSubscriptions {
    pub fn subscribe(
        &self,
        runtime: Handle,
        events: broadcast::Receiver<String>,
        request_id: Option<u64>,
        callback: impl Fn(String) + Send + 'static,
    ) -> Result<u64, IrisError> {
        self.subscribe_inner(runtime, events, request_id, None, callback)
    }

    pub fn subscribe_search(
        &self,
        runtime: Handle,
        events: broadcast::Receiver<String>,
        request_id: u64,
        outcome: impl Fn(u64) -> Option<&'static str> + Send + 'static,
        callback: impl Fn(String) + Send + 'static,
    ) -> Result<u64, IrisError> {
        self.subscribe_inner(
            runtime,
            events,
            Some(request_id),
            Some(Box::new(outcome)),
            callback,
        )
    }

    fn subscribe_inner(
        &self,
        runtime: Handle,
        mut events: broadcast::Receiver<String>,
        request_id: Option<u64>,
        outcome: Option<Box<OutcomeChecker>>,
        callback: impl Fn(String) + Send + 'static,
    ) -> Result<u64, IrisError> {
        let id = self.next_id.fetch_add(1, Ordering::Relaxed) + 1;
        let cancel = CancellationToken::new();
        let token = cancel.clone();
        let thread = thread::Builder::new()
            .name("iris-events".into())
            .spawn(move || {
                let mut fallback: Option<String> = None;
                let mut remaining: usize = 0;
                loop {
                    if token.is_cancelled() {
                        break;
                    }
                    if let Some(ref terminal) = fallback {
                        if remaining == 0 {
                            callback(terminal.clone());
                            break;
                        }
                    }
                    let event = runtime.block_on(async {
                        tokio::select! {
                            biased;
                            _ = token.cancelled() => Err(broadcast::error::RecvError::Closed),
                            event = events.recv() => event,
                        }
                    });
                    let event = match event {
                        Ok(event) => {
                            remaining = remaining.saturating_sub(1);
                            event
                        }
                        Err(broadcast::error::RecvError::Lagged(skipped)) => {
                            eprintln!("iris-events: skipped {skipped} broadcast events");
                            if fallback.is_some() {
                                remaining = remaining.saturating_sub(skipped.try_into().unwrap_or(usize::MAX));
                            } else if let (Some(id), Some(outcome)) = (request_id, &outcome)
                                && let Some(status) = outcome(id)
                            {
                                // Deliver retained site results before synthesizing a lost terminal.
                                fallback = Some(search_finished(id, status));
                                remaining = events.len();
                            }
                            continue;
                        }
                        Err(broadcast::error::RecvError::Closed) => break,
                    };
                    if let Some(id) = request_id {
                        let Ok(value) = serde_json::from_str::<EventHeader>(&event) else {
                            continue;
                        };
                        if value.request_id != id {
                            continue;
                        }
                        let finished = value.kind.as_deref() == Some("search_finished");
                        callback(event);
                        if finished {
                            break;
                        }
                    } else {
                        callback(event);
                    }
                }
            })
            .map_err(|_| IrisError::new(ErrorCode::Internal, "Cannot start event listener"))?;
        let mut workers = self.workers.lock();
        workers.retain(|_, worker| !worker.thread.is_finished());
        workers.insert(id, Worker { cancel, thread });
        Ok(id)
    }

    pub fn unsubscribe(&self, id: u64) {
        let worker = self.workers.lock().remove(&id);
        if let Some(worker) = worker {
            worker.stop();
        }
    }
}

impl Drop for EventSubscriptions {
    fn drop(&mut self) {
        let workers = self.workers.get_mut();
        for worker in workers.values() {
            worker.cancel.cancel();
        }
        for (_, worker) in workers.drain() {
            worker.stop();
        }
    }
}

impl Worker {
    fn stop(self) {
        self.cancel.cancel();
        if self.thread.thread().id() != thread::current().id() {
            let _ = self.thread.join();
        }
    }
}

#[cfg(test)]
mod tests {
    use std::{sync::mpsc, time::Duration};

    use super::*;

    #[tokio::test]
    async fn lagged_subscription_drains_retained_sites_before_terminal_event() {
        let subscriptions = EventSubscriptions::default();
        let (events, receiver) = broadcast::channel(2);
        let site = json!({"kind":"search_site_finished","requestId":42}).to_string();
        let finished = search_finished(42, "completed");
        events.send("{}".into()).unwrap();
        events.send(site.clone()).unwrap();
        events.send(finished.clone()).unwrap();
        let (send, received) = mpsc::channel();
        subscriptions
            .subscribe_search(
                Handle::current(),
                receiver,
                42,
                |_| Some("completed"),
                move |event| send.send(event).unwrap(),
            )
            .unwrap();
        let timeout = Duration::from_secs(1);
        assert_eq!(received.recv_timeout(timeout).unwrap(), site);
        assert_eq!(received.recv_timeout(timeout).unwrap(), finished);
        assert_eq!(
            received.recv_timeout(timeout),
            Err(mpsc::RecvTimeoutError::Disconnected)
        );
    }

    #[tokio::test]
    async fn lagged_search_subscription_recovers_terminal_event_and_exits() {
        let subscriptions = EventSubscriptions::default();
        let (events, receiver) = broadcast::channel(1);
        let outcomes = SearchOutcomes::default();
        record_outcome(&outcomes, 42, "cancelled");
        let finished = json!({"kind":"search_finished","requestId":42,"outcome":"cancelled"});
        events.send(finished.to_string()).unwrap();
        events.send(json!({"kind":"other"}).to_string()).unwrap();
        let (send, received) = mpsc::channel();
        subscriptions
            .subscribe_search(
                Handle::current(),
                receiver,
                42,
                outcome_checker(&outcomes),
                move |event| {
                    send.send(event).unwrap();
                },
            )
            .unwrap();

        let timeout = Duration::from_secs(1);
        let event = received.recv_timeout(timeout).unwrap();
        assert_eq!(
            serde_json::from_str::<serde_json::Value>(&event).unwrap(),
            finished
        );
        assert_eq!(
            received.recv_timeout(timeout),
            Err(mpsc::RecvTimeoutError::Disconnected)
        );
    }
}
