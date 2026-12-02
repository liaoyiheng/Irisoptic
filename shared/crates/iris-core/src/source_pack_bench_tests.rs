use std::collections::BTreeMap;
use std::sync::Arc;
use std::time::Duration;

use iris_model::{
    EpisodeItem, MediaKey, PanErrorCode, ResolveOutcome, SiteSearchStatus, WatchHistoryRecord,
};

use super::{
    MockSourcePackFetcher, TEST_BUNDLE_JS, build_test_core, make_manifest_json, test_sites_json,
};
use crate::tests::{MemorySecureStore, TestPlatform};
use crate::IrisCore;

fn make_100_sites_json() -> Vec<u8> {
    let sites: Vec<_> = (0..100)
        .map(|i| {
            serde_json::json!({
                "key": format!("site_{i:03}"),
                "name": format!("Site {i:03}"),
                "searchable": true,
                "quickSearch": true,
                "irisMeta": { "requiredPans": [], "enabled": true }
            })
        })
        .collect();
    serde_json::json!({ "sites": sites })
        .to_string()
        .into_bytes()
}

#[tokio::test]
async fn benchmark_100_sites_and_midflight_cancellation() {
    let fetcher = MockSourcePackFetcher::new(Duration::from_millis(25));
    let (core, _dir, _store) = build_test_core(Arc::clone(&fetcher));
    let manifest_url = "https://pack.test/bench/manifest.json";
    let sites_100 = make_100_sites_json();
    let manifest = make_manifest_json(
        "2.0.0",
        1,
        "0.1.0",
        "bundle.js",
        TEST_BUNDLE_JS.as_bytes(),
        "sites.json",
        &sites_100,
        "s100",
    );
    fetcher.set_route(manifest_url, 200, None, manifest);
    fetcher.set_route(
        "https://pack.test/bench/bundle.js",
        200,
        None,
        TEST_BUNDLE_JS.as_bytes().to_vec(),
    );
    fetcher.set_route("https://pack.test/bench/sites.json", 200, None, sites_100);
    let st = core
        .install_or_update_source_pack(manifest_url)
        .await
        .expect("install 100-site pack");
    assert_eq!(st.enabled_site_count, 100);

    // 1. Full 100-site concurrent benchmark without cancellation
    let full_report = core
        .benchmark_source_pack_search("测试", 10, None)
        .await
        .expect("full 100-site benchmark");
    assert_eq!(full_report.total_sites, 100);
    assert_eq!(full_report.completed_sites, 100);
    assert_eq!(full_report.succeeded_sites, 100);
    assert_eq!(full_report.failed_sites, 0);
    assert_eq!(full_report.cancelled_sites, 0);
    assert_eq!(full_report.cancel_latency_ms, None);
    assert!(
        full_report.peak_js_memory_bytes < 64 * 1024 * 1024,
        "peak QuickJS memory exceeded 64 MiB: {}",
        full_report.peak_js_memory_bytes
    );

    // 2. Mid-flight cancellation at 60ms
    let cancel_report = core
        .benchmark_source_pack_search("测试", 10, Some(60))
        .await
        .expect("cancelled benchmark");
    assert_eq!(cancel_report.total_sites, 100);
    assert!(
        cancel_report.cancelled_sites > 0,
        "expected cancelled sites when cancelling at 60ms"
    );
    let cancel_latency = cancel_report
        .cancel_latency_ms
        .expect("cancel_latency_ms should be recorded");
    assert!(
        cancel_latency < 500,
        "cancellation took too long: {cancel_latency}ms"
    );
    eprintln!(
        "[source-pack-100-bench] full_elapsed_ms={} peak_js_bytes={} current_js_bytes={} cancel_completed={} cancel_cancelled={} cancel_latency_ms={}",
        full_report.total_elapsed_ms,
        full_report.peak_js_memory_bytes,
        full_report.current_js_memory_bytes,
        cancel_report.completed_sites,
        cancel_report.cancelled_sites,
        cancel_latency
    );
}

#[tokio::test]
async fn restore_cached_source_pack_rolls_back_when_current_dir_corrupted() {
    let fetcher = MockSourcePackFetcher::new(Duration::ZERO);
    let (core, dir, store) = build_test_core(Arc::clone(&fetcher));
    let manifest_url = "https://pack.test/manifest.json";
    let sites = serde_json::json!({
        "sites": [{ "key": "s1", "name": "S1", "searchable": true, "irisMeta": { "enabled": true } }]
    })
    .to_string()
    .into_bytes();

    let m1 = make_manifest_json("1.0.0", 1, "0.1.0", "b.js", TEST_BUNDLE_JS.as_bytes(), "s.json", &sites, "1");
    fetcher.set_route(manifest_url, 200, None, m1);
    fetcher.set_route("https://pack.test/b.js", 200, None, TEST_BUNDLE_JS.as_bytes().to_vec());
    fetcher.set_route("https://pack.test/s.json", 200, None, sites.clone());
    core.install_or_update_source_pack(manifest_url).await.unwrap();

    let m2 = make_manifest_json("1.2.0", 1, "0.1.0", "b.js", TEST_BUNDLE_JS.as_bytes(), "s.json", &sites, "2");
    fetcher.set_route(manifest_url, 200, None, m2);
    core.install_or_update_source_pack(manifest_url).await.unwrap();

    // Corrupt v1.2.0 bundle on disk -> restore should automatically roll back to v1.0.0
    std::fs::write(
        dir.path().join("source_packs/official-pack/1.2.0/bundle.js"),
        b"corrupted",
    )
    .unwrap();

    let core2 = IrisCore::with_dependencies(
        Arc::clone(&store),
        fetcher,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );
    let restored = core2.restore_cached_source_pack().await.expect("rollback restore");
    assert!(restored.installed);
    assert_eq!(restored.version, "1.0.0");
    assert!(restored.last_error.is_some());
}

#[tokio::test]
async fn pan_creds_isolation_e2e_flow_and_errors() {
    let fetcher = MockSourcePackFetcher::new(Duration::ZERO);
    let (core, _dir, store) = build_test_core(Arc::clone(&fetcher));
    let manifest_url = "https://pack.test/manifest.json";
    let sites = test_sites_json("e2e");
    let m1 = make_manifest_json("1.0.0", 1, "0.1.0", "b.js", TEST_BUNDLE_JS.as_bytes(), "s.json", &sites, "s1");
    fetcher.set_route(manifest_url, 200, None, m1);
    fetcher.set_route("https://pack.test/b.js", 200, None, TEST_BUNDLE_JS.as_bytes().to_vec());
    fetcher.set_route("https://pack.test/s.json", 200, None, sites);
    core.install_or_update_source_pack(manifest_url).await.expect("install");

    for (pan, val) in [("quark", "qk_secret_123456"), ("uc", "uc_secret_abcdef"), ("aliyun", "ali_secret_xyz999")] {
        let mut map = BTreeMap::new();
        map.insert("cookie".to_string(), val.to_string());
        let summary = core.save_pan_creds(pan, &map).expect("save pan");
        assert!(summary.configured);
        assert!(!summary.masked_hint.contains(val));
        assert!(summary.masked_hint.contains("****"));
    }

    let stored_ids = store.get_setting("pan_configured_ids").unwrap().unwrap();
    assert!(!stored_ids.contains("qk_secret"));
    assert!(!stored_ids.contains("uc_secret"));
    let summaries = core.list_pan_account_summaries().unwrap();
    assert_eq!(summaries.len(), 3);
    assert!(summaries.iter().all(|s| !s.masked_hint.contains("secret")));

    fetcher.set_route(
        "https://drive-pc.quark.cn/1/clouddrive/member?pr=ucpro&fr=pc&uc_param_str=&fetch_subscribe=true&_ch=home&fetch_identity=true",
        200,
        None,
        br#"{"code":0,"data":{"nickname":"alice","member_type":"SUPER_VIP"}}"#.to_vec(),
    );
    let caps = core.get_pan_capabilities().await.unwrap();
    assert_eq!(caps.len(), 9);
    assert_eq!(caps[0].id, "quark");
    assert!(core.verify_pan_creds("quark").await.unwrap().valid);
    let cleanup = core.cleanup_pan_temp("quark").await.unwrap();
    assert_eq!(cleanup.deleted_count, 0);
    assert!(
        cleanup
            .message
            .as_deref()
            .is_some_and(|m| m.contains("自动管理"))
    );

    assert_eq!(core.active_sites().unwrap().len(), 2);
    assert_eq!(core.site_home("quark_site").await.unwrap().categories.len(), 1);
    assert_eq!(core.site_list("quark_site", "1", &BTreeMap::new(), 1).await.unwrap().items.len(), 1);
    let search_res = core.search_active_sites("test", 1000).await.unwrap();
    assert!(matches!(search_res[0].1, SiteSearchStatus::Results(_)));

    let detail_rich = core.site_detail_rich("quark_site", "m1").await.unwrap();
    assert_eq!(detail_rich.detail.title, "Movie|");
    assert!(detail_rich.pan_notice.is_none());

    let partial = core.site_detail_rich("q2_partial", "m2").await.unwrap();
    assert_eq!(partial.detail.lines.len(), 1);
    assert_eq!(partial.pan_notice.as_ref().unwrap().error_code, PanErrorCode::PanAuthRequired);

    let ep = EpisodeItem { key: "QuarkLine#1".into(), name: "EP1".into(), token: "ok_tok".into() };
    store.upsert_watch_history(&WatchHistoryRecord {
        media_key: MediaKey { config_id: "source-pack".into(), site_key: "quark_site".into(), item_id: "m1".into() },
        title: "Movie".into(),
        poster_url: None,
        line_key: "QuarkLine".into(),
        episode_key: "QuarkLine#1".into(),
        episode_name: "EP1".into(),
        position_ms: 42_000,
        duration_ms: Some(100_000),
        updated_at_ms: 500,
    }).unwrap();
    let rich_play = core.resolve_episode_rich("quark_site", "m1", "QuarkLine", &ep).await.unwrap();
    assert_eq!(rich_play.quality_options.len(), 2);
    match rich_play.outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.start_position_ms, 42_000);
            assert_eq!(req.url, "https://cdn.test/4k.m3u8?keys=");
            assert!(!req.url.contains("quark"));
            assert!(!req.url.contains("uc"));
            assert!(!req.url.contains("aliyun"));
            assert!(!req.url.contains("@Referer="));
            assert!(req.headers.iter().any(|h| h.name == "Referer" && h.value == "https://ref.test/"));
        }
        other => panic!("expected Direct, got {other:?}"),
    }

    let expired_ep = EpisodeItem { key: "1".into(), name: "EP1".into(), token: "err_expired".into() };
    let expired_out = core.resolve_episode("quark_site", "m1", "QuarkLine", &expired_ep).await.unwrap();
    assert!(matches!(expired_out, ResolveOutcome::Unsupported { ref reason } if reason.contains("PAN_AUTH_EXPIRED")));
    let quota_ep = EpisodeItem { key: "2".into(), name: "EP2".into(), token: "err_quota".into() };
    let quota_rich = core.resolve_episode_rich("quark_site", "m1", "QuarkLine", &quota_ep).await.unwrap();
    assert_eq!(quota_rich.pan_notice.unwrap().error_code, PanErrorCode::PanQuotaFull);

    core.delete_pan_creds("uc").unwrap();
    assert_eq!(core.list_pan_account_summaries().unwrap().len(), 2);
    core.uninstall_source_pack().unwrap();
    assert!(!core.source_pack_status().installed);
    assert_eq!(core.list_pan_account_summaries().unwrap().len(), 2);
}

fn percentile_u64(sorted: &[u64], pct: usize) -> u64 {
    if sorted.is_empty() {
        return 0;
    }
    let idx = ((sorted.len() - 1) * pct) / 100;
    sorted[idx]
}

#[tokio::test]
#[ignore = "live network integration probe against local Irisoptic-Sources dist server"]
async fn live_source_pack_d1_d2_probe() {
    let manifest_url = std::env::var("IRIS_TEST_MANIFEST_URL")
        .unwrap_or_else(|_| "http://192.168.3.4:8099/manifest.json".to_string());
    let core = Arc::new(IrisCore::new(
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    ));
    let cache_dir = std::env::temp_dir().join(format!(
        "iris_live_pack_probe_{}",
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_millis()
    ));
    core.set_plugin_cache_dir(Some(cache_dir.clone()));

    for (env_key, pan_id, field) in [
        ("IRIS_TEST_QUARK_COOKIE", "quark", "cookie"),
        ("IRIS_TEST_UC_COOKIE", "uc", "cookie"),
        ("IRIS_TEST_ALIYUN_TOKEN", "aliyun", "refresh_token"),
    ] {
        if let Ok(val) = std::env::var(env_key) {
            let trimmed = val.trim();
            if !trimmed.is_empty() {
                let mut map = BTreeMap::new();
                map.insert(field.to_string(), trimmed.to_string());
                let _ = core.save_pan_creds(pan_id, &map);
            }
        }
    }

    let t0 = std::time::Instant::now();
    let status = core
        .install_or_update_source_pack(&manifest_url)
        .await
        .expect("install live source pack");
    println!(
        "[LIVE-INSTALL] ok ms={} pack_id={} version={} sites_ver={} enabled={} warn={:?}",
        t0.elapsed().as_millis(),
        status.pack_id,
        status.version,
        status.sites_version,
        status.enabled_site_count,
        status.host_version_warning
    );

    let caps = core.get_pan_capabilities().await.expect("get_pan_capabilities");
    let cap_ids: Vec<_> = caps.iter().map(|c| c.id.as_str()).collect();
    println!("[LIVE-CAPS] count={} ids={:?}", caps.len(), cap_ids);

    let sites = core.active_sites().expect("active_sites");
    let enabled_sites: Vec<_> = sites.into_iter().filter(|s| s.enabled).collect();
    println!("[LIVE-SITES] enabled={}", enabled_sites.len());

    // D1A: Concurrent home() across all enabled sites (concurrency=10, per-site timeout=20s)
    let sem = Arc::new(tokio::sync::Semaphore::new(10));
    let mut join_set = tokio::task::JoinSet::new();
    let home_start = std::time::Instant::now();
    for site in &enabled_sites {
        let sem_c = Arc::clone(&sem);
        let core_c = Arc::clone(&core);
        let key = site.key.clone();
        let name = site.name.clone();
        let ext = site.ext.clone().unwrap_or_default();
        join_set.spawn(async move {
            let _permit = sem_c.acquire_owned().await.unwrap();
            let st = std::time::Instant::now();
            let res = tokio::time::timeout(Duration::from_secs(20), core_c.site_home(&key)).await;
            let ms = st.elapsed().as_millis() as u64;
            (key, name, ext, ms, res)
        });
    }

    let mut home_latencies = Vec::new();
    let mut home_ok = 0usize;
    let mut home_empty = 0usize;
    let mut home_timeout = 0usize;
    let mut home_err = 0usize;
    let mut sample_items: Vec<(String, String, String, String, bool)> = Vec::new();
    let mut err_samples: Vec<String> = Vec::new();
    while let Some(joined) = join_set.join_next().await {
        let (key, name, ext, ms, res) = joined.unwrap();
        home_latencies.push(ms);
        match res {
            Ok(Ok(data)) => {
                if data.categories.is_empty() && data.recommendations.is_empty() {
                    home_empty += 1;
                } else {
                    home_ok += 1;
                    if let Some(first) = data.recommendations.first() {
                        let is_pan = ext.contains("quark") || ext.contains("\"uc\"") || ext.contains("aliyun");
                        sample_items.push((key, name, first.media_key.item_id.clone(), first.title.clone(), is_pan));
                    }
                }
            }
            Ok(Err(e)) => {
                let s = e.to_string();
                if s.to_ascii_lowercase().contains("timeout") || s.contains("timed out") {
                    home_timeout += 1;
                } else {
                    home_err += 1;
                }
                if err_samples.len() < 12 {
                    err_samples.push(format!("{key}({ms}ms): {s}"));
                }
            }
            Err(_) => {
                home_timeout += 1;
                if err_samples.len() < 12 {
                    err_samples.push(format!("{key}({ms}ms): outer_20s_timeout"));
                }
            }
        }
    }
    home_latencies.sort_unstable();
    println!(
        "[LIVE-D1-HOME] total={} wall_ms={} ok={} empty={} timeout={} err={} p50={}ms p95={}ms max={}ms",
        enabled_sites.len(),
        home_start.elapsed().as_millis(),
        home_ok,
        home_empty,
        home_timeout,
        home_err,
        percentile_u64(&home_latencies, 50),
        percentile_u64(&home_latencies, 95),
        home_latencies.last().copied().unwrap_or(0)
    );
    for e in &err_samples {
        println!("  [HOME-ERR] {e}");
    }

    // D1B: Built-in benchmark_source_pack_search across all searchable sites
    let bench = core
        .benchmark_source_pack_search("漫长的季节", 10, None)
        .await
        .expect("benchmark_source_pack_search");
    let mut search_ms: Vec<u64> = bench.timings.iter().map(|t| t.elapsed_ms).collect();
    search_ms.sort_unstable();
    let with_hits = bench.timings.iter().filter(|t| t.result_count > 0).count();
    let search_timeouts = bench
        .timings
        .iter()
        .filter(|t| t.status.to_ascii_lowercase().contains("timeout"))
        .count();
    println!(
        "[LIVE-D1-SEARCH] total={} completed={} ok={} with_hits={} failed={} timeouts={} wall_ms={} p50={}ms p95={}ms peak_js_bytes={} ({:.2} MB) cur_js_bytes={}",
        bench.total_sites,
        bench.completed_sites,
        bench.succeeded_sites,
        with_hits,
        bench.failed_sites,
        search_timeouts,
        bench.total_elapsed_ms,
        percentile_u64(&search_ms, 50),
        percentile_u64(&search_ms, 95),
        bench.peak_js_memory_bytes,
        bench.peak_js_memory_bytes as f64 / (1024.0 * 1024.0),
        bench.current_js_memory_bytes
    );

    // D2: Sample up to 5 pan items + 3 direct items for detail -> play
    sample_items.sort_by_key(|x| !x.4);
    let picked: Vec<_> = sample_items.into_iter().take(8).collect();
    println!("[LIVE-D2] sampling {} items (pan-first)", picked.len());
    for (site_key, site_name, item_id, title, is_pan) in picked {
        let d_start = std::time::Instant::now();
        match tokio::time::timeout(Duration::from_secs(20), core.site_detail_rich(&site_key, &item_id)).await {
            Ok(Ok(d)) => {
                let ep_count: usize = d.detail.lines.iter().map(|l| l.episodes.len()).sum();
                println!(
                    "  [D2-DETAIL] site={}({}) pan={} id={} title={} ms={} lines={} eps={} notice={:?}",
                    site_key,
                    site_name,
                    is_pan,
                    item_id,
                    title,
                    d_start.elapsed().as_millis(),
                    d.detail.lines.len(),
                    ep_count,
                    d.pan_notice
                );
                if let Some(line) = d.detail.lines.first() {
                    if let Some(ep) = line.episodes.first() {
                        let p_start = std::time::Instant::now();
                        match tokio::time::timeout(
                            Duration::from_secs(20),
                            core.resolve_episode_rich(&site_key, &item_id, &line.key, ep),
                        )
                        .await
                        {
                            Ok(Ok(p)) => {
                                let outcome_tag = match &p.outcome {
                                    ResolveOutcome::Direct(req) => format!(
                                        "Direct(url_prefix={}, headers={}, subs={})",
                                        &req.url.chars().take(60).collect::<String>(),
                                        req.headers.len(),
                                        req.subtitles.len()
                                    ),
                                    ResolveOutcome::NeedsParser { raw_url, .. } => format!(
                                        "NeedsParser({})",
                                        &raw_url.chars().take(60).collect::<String>()
                                    ),
                                    ResolveOutcome::Unsupported { reason } => {
                                        format!("Unsupported({reason})")
                                    }
                                };
                                println!(
                                    "    [D2-PLAY] line={} ep={} ms={} outcome={} qualities={} notice={:?}",
                                    line.name,
                                    ep.name,
                                    p_start.elapsed().as_millis(),
                                    outcome_tag,
                                    p.quality_options.len(),
                                    p.pan_notice
                                );
                            }
                            Ok(Err(e)) => println!("    [D2-PLAY-ERR] {e}"),
                            Err(_) => println!("    [D2-PLAY-ERR] timeout_20s"),
                        }
                    }
                }
            }
            Ok(Err(e)) => println!("  [D2-DETAIL-ERR] site={site_key} id={item_id}: {e}"),
            Err(_) => println!("  [D2-DETAIL-ERR] site={site_key} id={item_id}: timeout_20s"),
        }
    }

    let _ = std::fs::remove_dir_all(&cache_dir);
}

#[tokio::test]
#[ignore = "live Batch 4 7-item verification against local Irisoptic-Sources dist server"]
async fn live_source_pack_batch4_verify() {
    let manifest_url = std::env::var("IRIS_TEST_MANIFEST_URL")
        .unwrap_or_else(|_| "http://192.168.3.4:8099/manifest.json".to_string());
    let core = Arc::new(IrisCore::new(
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    ));
    let cache_dir = std::env::temp_dir().join(format!(
        "iris_live_b4_{}",
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_millis()
    ));
    core.set_plugin_cache_dir(Some(cache_dir.clone()));

    let status = core
        .install_or_update_source_pack(&manifest_url)
        .await
        .expect("install batch5 pack");
    let sites = core.active_sites().expect("active_sites");
    let enabled_keys: Vec<_> = sites.iter().filter(|s| s.enabled).map(|s| s.key.as_str()).collect();
    let appwl_enabled = sites.iter().any(|s| s.key == "appwl" && s.enabled);
    println!(
        "[B5-INIT] version={} sites_ver={} enabled={} appwl_enabled={} keys={:?}",
        status.version, status.sites_version, enabled_keys.len(), appwl_enabled, enabled_keys
    );

    // Item 1 & 2: wogg search("可能的爱") -> detail -> play
    let t_ws = std::time::Instant::now();
    let wogg_search = core.search_site("wogg", "可能的爱", 1).await.expect("wogg search");
    println!(
        "[B5-1-SEARCH] wogg(可能的爱) ms={} count={} first={:?}",
        t_ws.elapsed().as_millis(),
        wogg_search.items.len(),
        wogg_search.items.first().map(|i| (&i.media_key.item_id, &i.title))
    );
    if let Some(first) = wogg_search.items.first() {
        let t_wd = std::time::Instant::now();
        let wd = core
            .site_detail_rich("wogg", &first.media_key.item_id)
            .await
            .expect("wogg detail");
        let line_names: Vec<_> = wd.detail.lines.iter().map(|l| format!("{}({})", l.name, l.episodes.len())).collect();
        println!(
            "[B5-1-DETAIL] wogg ms={} title={} lines={} names={:?} notice={:?}",
            t_wd.elapsed().as_millis(),
            wd.detail.title,
            wd.detail.lines.len(),
            line_names,
            wd.pan_notice
        );
        if let Some(line) = wd.detail.lines.iter().find(|l| l.name.contains("夸克")).or_else(|| wd.detail.lines.first()) {
            if let Some(ep) = line.episodes.first() {
                let t_wp = std::time::Instant::now();
                let wp = core
                    .resolve_episode_rich("wogg", &first.media_key.item_id, &line.key, ep)
                    .await
                    .expect("wogg play");
                println!(
                    "[B5-2-PLAY] line={} ep={} ms={} outcome={:?} notice={:?}",
                    line.name,
                    ep.name,
                    t_wp.elapsed().as_millis(),
                    wp.outcome,
                    wp.pan_notice
                );
            }
        }
    }

    // Item 3: muou home / category / search
    let t_mh = std::time::Instant::now();
    let mh = core.site_home("muou").await;
    println!(
        "[B5-3-HOME] muou ms={} res={:?}",
        t_mh.elapsed().as_millis(),
        mh.as_ref().map(|h| (h.categories.len(), h.recommendations.len()))
    );
    let t_ms = std::time::Instant::now();
    let ms = core.search_site("muou", "漫长的季节", 1).await;
    println!(
        "[B5-3-SEARCH] muou(漫长的季节) ms={} res={:?}",
        t_ms.elapsed().as_millis(),
        ms.as_ref().map(|p| p.items.iter().map(|i| i.title.clone()).collect::<Vec<_>>())
    );

    // Item 4: verify failing/disabled site detail returns clean error (no internal error)
    let t_dis = std::time::Instant::now();
    let cz_res = core.site_detail_rich("czsapp", "/vod/1.html").await;
    println!(
        "[B5-4-DISABLED] czsapp ms={} res={:?}",
        t_dis.elapsed().as_millis(),
        cz_res.as_ref().err().map(|e| e.to_string())
    );

    // Item 5: appwl status
    println!("[B5-5-APPWL] appwl_enabled={appwl_enabled}");

    let _ = std::fs::remove_dir_all(&cache_dir);
}
