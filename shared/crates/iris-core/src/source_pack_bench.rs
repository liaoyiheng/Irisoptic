use std::sync::Arc;
use std::time::{Duration, Instant};

use iris_model::{IrisError, SourcePackBenchmarkReport, SourcePackSiteTiming};
use iris_script::source_pack::SourcePackRuntime;
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

const BENCHMARK_MAX_CONCURRENCY_CAP: usize = 32;
const MEMORY_SAMPLE_INTERVAL_MS: u64 = 20;

enum BenchOutcomeKind {
    Succeeded,
    Failed,
    Cancelled,
}

impl IrisCore {
    pub(crate) async fn benchmark_source_pack_search_impl(
        &self,
        keyword: &str,
        max_concurrency: usize,
        cancel_after_ms: Option<u64>,
    ) -> Result<SourcePackBenchmarkReport, IrisError> {
        let trimmed = keyword.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "benchmark keyword cannot be empty".to_string(),
            ));
        }

        let runtime = self.current_source_pack_runtime()?;
        let sites: Vec<_> = self
            .active_source_pack_sites()?
            .into_iter()
            .filter(|s| s.enabled && s.searchable)
            .collect();
        let total_sites = sites.len() as u32;

        let initial_mem = runtime.memory_usage().await;
        let mut peak_js_memory_bytes = initial_mem.memory_used_bytes;

        if sites.is_empty() {
            return Ok(SourcePackBenchmarkReport {
                keyword: trimmed.to_string(),
                total_sites: 0,
                completed_sites: 0,
                succeeded_sites: 0,
                failed_sites: 0,
                cancelled_sites: 0,
                total_elapsed_ms: 0,
                cancel_latency_ms: None,
                peak_js_memory_bytes,
                current_js_memory_bytes: initial_mem.memory_used_bytes,
                timings: Vec::new(),
            });
        }

        let started_all = Instant::now();
        let concurrency = max_concurrency.clamp(1, BENCHMARK_MAX_CONCURRENCY_CAP);
        let semaphore = Arc::new(Semaphore::new(concurrency));
        let cancel = CancellationToken::new();
        let mut join_set = JoinSet::new();

        for (idx, site) in sites.into_iter().enumerate() {
            let rt = runtime.clone();
            let sem = Arc::clone(&semaphore);
            let tok = cancel.clone();
            let kw = trimmed.to_string();
            let quick = site.quick_search;
            join_set.spawn(async move {
                run_benchmark_site_task(idx, rt, site.key, kw, quick, sem, tok).await
            });
        }

        let mut slots: Vec<Option<SourcePackSiteTiming>> = vec![None; total_sites as usize];
        let mut succeeded_sites: u32 = 0;
        let mut failed_sites: u32 = 0;
        let mut cancelled_sites: u32 = 0;

        let mut mem_interval = tokio::time::interval(Duration::from_millis(MEMORY_SAMPLE_INTERVAL_MS));
        mem_interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);
        let cancel_sleep = cancel_after_ms.map(|ms| tokio::time::sleep(Duration::from_millis(ms)));
        tokio::pin!(cancel_sleep);
        let mut cancel_started_at: Option<Instant> = None;

        while !join_set.is_empty() {
            tokio::select! {
                biased;
                _ = async {
                    if let Some(sleep_fut) = cancel_sleep.as_mut().as_pin_mut() {
                        sleep_fut.await;
                    } else {
                        std::future::pending::<()>().await;
                    }
                }, if cancel_started_at.is_none() && cancel_after_ms.is_some() => {
                    cancel_started_at = Some(Instant::now());
                    cancel.cancel();
                }
                joined = join_set.join_next() => {
                    if let Some(Ok((idx, timing, outcome_kind))) = joined {
                        match outcome_kind {
                            BenchOutcomeKind::Succeeded => succeeded_sites += 1,
                            BenchOutcomeKind::Failed => failed_sites += 1,
                            BenchOutcomeKind::Cancelled => cancelled_sites += 1,
                        }
                        slots[idx] = Some(timing);
                    }
                }
                _ = mem_interval.tick() => {
                    let usage = runtime.memory_usage().await;
                    peak_js_memory_bytes = peak_js_memory_bytes.max(usage.memory_used_bytes);
                }
            }
        }

        let cancel_latency_ms = cancel_started_at.map(|t| t.elapsed().as_millis() as u64);
        let final_mem = runtime.memory_usage().await;
        peak_js_memory_bytes = peak_js_memory_bytes.max(final_mem.memory_used_bytes);

        Ok(SourcePackBenchmarkReport {
            keyword: trimmed.to_string(),
            total_sites,
            completed_sites: succeeded_sites + failed_sites,
            succeeded_sites,
            failed_sites,
            cancelled_sites,
            total_elapsed_ms: started_all.elapsed().as_millis() as u64,
            cancel_latency_ms,
            peak_js_memory_bytes,
            current_js_memory_bytes: final_mem.memory_used_bytes,
            timings: slots.into_iter().flatten().collect(),
        })
    }
}

async fn run_benchmark_site_task(
    idx: usize,
    runtime: SourcePackRuntime,
    site_key: String,
    keyword: String,
    quick_search: bool,
    semaphore: Arc<Semaphore>,
    cancel: CancellationToken,
) -> (usize, SourcePackSiteTiming, BenchOutcomeKind) {
    if cancel.is_cancelled() {
        return (
            idx,
            cancelled_timing(site_key, 0),
            BenchOutcomeKind::Cancelled,
        );
    }

    let _permit = tokio::select! {
        biased;
        _ = cancel.cancelled() => {
            return (
                idx,
                cancelled_timing(site_key, 0),
                BenchOutcomeKind::Cancelled,
            );
        }
        permit = semaphore.acquire_owned() => match permit {
            Ok(p) => p,
            Err(_) => {
                return (
                    idx,
                    cancelled_timing(site_key, 0),
                    BenchOutcomeKind::Cancelled,
                );
            }
        }
    };

    let started = Instant::now();
    match runtime.search(&site_key, &keyword, 1, quick_search, cancel).await {
        Ok(page) => {
            let count = page.items.len() as u32;
            let status = if count == 0 { "empty" } else { "ok" }.to_string();
            (
                idx,
                SourcePackSiteTiming {
                    site_key,
                    status,
                    elapsed_ms: started.elapsed().as_millis() as u64,
                    result_count: count,
                },
                BenchOutcomeKind::Succeeded,
            )
        }
        Err(IrisError::Cancelled) => (
            idx,
            cancelled_timing(site_key, started.elapsed().as_millis() as u64),
            BenchOutcomeKind::Cancelled,
        ),
        Err(err) => (
            idx,
            SourcePackSiteTiming {
                site_key,
                status: format!("failed: {err}"),
                elapsed_ms: started.elapsed().as_millis() as u64,
                result_count: 0,
            },
            BenchOutcomeKind::Failed,
        ),
    }
}

fn cancelled_timing(site_key: String, elapsed_ms: u64) -> SourcePackSiteTiming {
    SourcePackSiteTiming {
        site_key,
        status: "cancelled".to_string(),
        elapsed_ms,
        result_count: 0,
    }
}
