use std::{
    collections::{HashMap, VecDeque},
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
    thread::{self, JoinHandle},
};

use iris_model::{
    CancellationToken, ErrorCode, IrisError, SearchOutcome, SiteSearchEvent, SiteSearchStatus,
};
use parking_lot::Mutex;
use serde_json::json;
use tokio::{runtime::Handle, sync::broadcast};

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
                loop {
                    let event = runtime.block_on(async {
                        tokio::select! {
                            biased;
                            _ = token.cancelled() => Err(broadcast::error::RecvError::Closed),
                            event = events.recv() => event,
                        }
                    });
                    let event = match event {
                        Ok(event) => event,
                        Err(broadcast::error::RecvError::Lagged(_)) => {
                            if let (Some(id), Some(outcome)) = (request_id, &outcome)
                                && let Some(status) = outcome(id)
                            {
                                callback(search_finished(id, status));
                                break;
                            }
                            continue;
                        }
                        Err(broadcast::error::RecvError::Closed) => break,
                    };
                    if let Some(id) = request_id {
                        let Ok(value) = serde_json::from_str::<serde_json::Value>(&event) else {
                            continue;
                        };
                        if value["requestId"].as_u64() != Some(id) {
                            continue;
                        }
                        let finished = value["kind"] == "search_finished";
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
