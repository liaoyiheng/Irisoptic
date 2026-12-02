//! Cross-platform plugin subprocess IPC crate for Irisoptic.
//!
//! Encapsulates NDJSON-over-stdio communication with external JAR and Python plugin hosts,
//! per-request timeout & cancellation handling, crash detection, SHA-256 artifact hashing,
//! and the [`IpcSpiderAdapter`] implementation of [`iris_source::SourceAdapter`].

mod adapter;
mod client;
mod hash;
mod protocol;

pub use adapter::{IpcSpiderAdapter, IpcSpiderConfig};
pub use async_trait::async_trait;
pub use client::{PluginInvoker, PluginProcessClient};
pub use hash::{sha256_bytes_hex, sha256_file_hex, verify_file_sha256};
pub use protocol::{PluginHostKind, PluginLaunchSpec, PluginOp, PluginRequest, PluginResponse};

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;
    use std::path::{Path, PathBuf};
    use std::sync::Arc;
    use std::time::Duration;

    use iris_model::{
        EpisodeItem, IrisError, MediaKey, ResolveOutcome, SiteDescriptor, SourceProtocol,
    };
    use iris_source::SourceAdapter;
    use serde_json::json;
    use tokio_util::sync::CancellationToken;

    use super::*;

    const PREFERRED_PYTHON: &str =
        r"D:\Dev\Envs\Python\cpython-3.13.18-windows-x86_64-none\python.exe";

    fn workspace_root() -> PathBuf {
        Path::new(env!("CARGO_MANIFEST_DIR"))
            .ancestors()
            .nth(3)
            .expect("workspace root")
            .to_path_buf()
    }

    fn resolve_python_executable() -> PathBuf {
        let preferred = PathBuf::from(PREFERRED_PYTHON);
        if preferred.is_file() {
            return preferred;
        }
        if let Ok(env_py) = std::env::var("PYTHON") {
            let trimmed = env_py.trim();
            if !trimmed.is_empty() {
                return PathBuf::from(trimmed);
            }
        }
        let candidates: &[&str] = if cfg!(windows) {
            &["python", "python3"]
        } else {
            &["python3", "python"]
        };
        for candidate in candidates {
            if std::process::Command::new(candidate)
                .arg("--version")
                .output()
                .is_ok()
            {
                return PathBuf::from(candidate);
            }
        }
        PathBuf::from(candidates[0])
    }

    fn sample_site() -> SiteDescriptor {
        SiteDescriptor {
            key: "sample_py".to_string(),
            name: "Sample Python Spider".to_string(),
            raw_type: 3,
            protocol: SourceProtocol::SpiderPython,
            api: "sample_py_spider.py".to_string(),
            play_url: None,
            ext: Some("demo-ext".to_string()),
            searchable: true,
            quick_search: true,
            filterable: true,
            changeable: true,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        }
    }

    #[test]
    fn sha256_file_matches_known_digest() {
        let sample_path = workspace_root()
            .join("apps")
            .join("desktop")
            .join("py-host")
            .join("sample_py_spider.py");
        let digest = sha256_file_hex(&sample_path).expect("hash sample spider");
        assert_eq!(digest.len(), 64);
        assert!(verify_file_sha256(&sample_path, &digest).expect("verify digest"));
        assert_eq!(
            sha256_bytes_hex(b""),
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        );
        assert_eq!(
            sha256_bytes_hex(b"abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
    }

    #[test]
    fn jar_request_populates_compat_jar_path() {
        let req = PluginRequest::new(
            7,
            PluginHostKind::Jar,
            PluginOp::Home,
            Some("C:\\plugins\\demo.jar".to_string()),
            Some("csp_Demo".to_string()),
            Some("ext".to_string()),
            json!({"filter": true}),
        );
        let value = serde_json::to_value(&req).expect("serialize request");
        assert_eq!(value["id"], 7);
        assert_eq!(value["op"], "home");
        assert_eq!(value["plugin_path"], "C:\\plugins\\demo.jar");
        assert_eq!(value["jar_path"], "C:\\plugins\\demo.jar");
    }

    #[tokio::test]
    async fn python_host_end_to_end_five_actions_and_timeout() {
        let root = workspace_root();
        let py_host = root
            .join("apps")
            .join("desktop")
            .join("py-host")
            .join("iris_py_host.py");
        let sample_spider = root
            .join("apps")
            .join("desktop")
            .join("py-host")
            .join("sample_py_spider.py");

        assert!(py_host.is_file(), "missing {}", py_host.display());
        assert!(
            sample_spider.is_file(),
            "missing {}",
            sample_spider.display()
        );

        let spec = PluginLaunchSpec::new(
            PluginHostKind::Python,
            resolve_python_executable(),
            vec!["-u".to_string(), py_host.to_string_lossy().into_owned()],
        )
        .with_timeout(Duration::from_secs(5));

        let client = Arc::new(PluginProcessClient::new(spec));
        let cancel = CancellationToken::new();

        // 1. Ping & Inspect
        client.ping(cancel.clone()).await.expect("ping py-host");
        let inspect_raw = client
            .inspect(&sample_spider.to_string_lossy(), None, Some("demo-ext"), cancel.clone())
            .await
            .expect("inspect sample spider");
        assert!(inspect_raw.contains("SamplePySpider"));

        let adapter = IpcSpiderAdapter::new(
            IpcSpiderConfig {
                config_id: "cfg-py".to_string(),
                site: sample_site(),
                plugin_path: sample_spider.to_string_lossy().into_owned(),
                class_name: None,
                request_timeout: Some(Duration::from_secs(5)),
            },
            Arc::clone(&client) as Arc<dyn PluginInvoker>,
        );

        // 2. Home
        let home = adapter.home(cancel.clone()).await.expect("home");
        assert_eq!(home.categories.len(), 2);
        assert_eq!(home.categories[0].name, "科幻");
        assert_eq!(home.recommendations.len(), 2);
        assert_eq!(home.recommendations[0].title, "星穹回响");

        // 3. List
        let mut filters = BTreeMap::new();
        filters.insert("year".to_string(), "2026".to_string());
        let list_page = adapter
            .list("1", &filters, 2, cancel.clone())
            .await
            .expect("list");
        assert_eq!(list_page.page, 2);
        assert_eq!(list_page.page_count, Some(3));
        assert_eq!(list_page.items.len(), 1);
        assert_eq!(list_page.items[0].media_key.item_id, "py-1-2-1");

        // 4. Search
        let search_page = adapter
            .search("星穹", 1, cancel.clone())
            .await
            .expect("search");
        assert_eq!(search_page.items.len(), 1);
        assert!(search_page.items[0].title.contains("星穹"));

        // 5. Detail
        let detail = adapter
            .detail("py-101", cancel.clone())
            .await
            .expect("detail");
        assert_eq!(detail.media_key.item_id, "py-101");
        assert_eq!(detail.title, "星穹回响");
        assert_eq!(detail.lines.len(), 2);
        assert_eq!(detail.lines[0].episodes.len(), 2);

        // 6. Play / Resolve (Direct + NeedsParser)
        let ep = &detail.lines[0].episodes[0];
        let outcome = adapter
            .resolve(
                detail.media_key.clone(),
                &detail.lines[0].key,
                ep,
                1,
                cancel.clone(),
            )
            .await
            .expect("resolve direct");
        match outcome {
            ResolveOutcome::Direct(play) => {
                assert!(play.url.ends_with("/master.m3u8"));
                assert_eq!(play.format_hint.as_deref(), Some("hls"));
                assert_eq!(play.headers.len(), 2);
                assert_eq!(play.subtitles.len(), 1);
            }
            other => panic!("expected Direct outcome, got {other:?}"),
        }

        let parse_ep = EpisodeItem {
            key: "ep-parse".to_string(),
            name: "解析集".to_string(),
            token: "parse:item-9".to_string(),
        };
        let parse_outcome = adapter
            .resolve(
                MediaKey {
                    config_id: "cfg-py".to_string(),
                    site_key: "sample_py".to_string(),
                    item_id: "py-101".to_string(),
                },
                "主线路",
                &parse_ep,
                2,
                cancel.clone(),
            )
            .await
            .expect("resolve needs parser");
        assert!(matches!(parse_outcome, ResolveOutcome::NeedsParser { .. }));

        // 7. Timeout protection & automatic respawn recovery
        let timeout_err = client
            .call_data(
                PluginOp::Search,
                Some(&sample_spider.to_string_lossy()),
                None,
                None,
                json!({ "key": "__sleep_timeout__", "quick": false, "pg": "1" }),
                Some(Duration::from_millis(300)),
                cancel.clone(),
            )
            .await
            .expect_err("expected timeout error");
        assert!(
            matches!(timeout_err, IrisError::Network(ref msg) if msg.contains("timed out")),
            "unexpected timeout error: {timeout_err:?}"
        );

        // Child was terminated on timeout; next ping should respawn cleanly.
        client
            .ping(cancel.clone())
            .await
            .expect("ping after timeout respawn");

        // 8. Pre-cancelled token returns IrisError::Cancelled
        let cancelled = CancellationToken::new();
        cancelled.cancel();
        let cancel_err = client
            .ping(cancelled)
            .await
            .expect_err("expected cancelled error");
        assert_eq!(cancel_err, IrisError::Cancelled);

        // 9. Graceful shutdown
        client.shutdown().await.expect("shutdown py-host");
    }
}
