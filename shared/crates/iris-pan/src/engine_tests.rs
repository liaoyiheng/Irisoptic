use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use iris_model::{HeaderEntry, IrisError, PanCapability, PanErrorCode, PanVerifyResult};
use iris_net::{BoxFuture, HttpFetcher, ProxyStreamSpec, StreamProxyRegistrar};
use tokio_util::sync::CancellationToken;

use crate::driver::{
    ALL_PAN_IDS, PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved,
    PanResolvedStream, PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome,
    decode_pan_token,
};
use crate::{PanEngine, drivers};

struct NoopFetcher;

impl HttpFetcher for NoopFetcher {
    fn get_text<'a>(
        &'a self,
        _url: &'a str,
        _headers: &'a [HeaderEntry],
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        Box::pin(async { Ok(String::new()) })
    }
}

struct MockProxy {
    registered: Mutex<Vec<ProxyStreamSpec>>,
}

impl MockProxy {
    fn new() -> Self {
        Self {
            registered: Mutex::new(Vec::new()),
        }
    }
}

impl StreamProxyRegistrar for MockProxy {
    fn register_stream(&self, spec: ProxyStreamSpec) -> BoxFuture<'_, Result<String, IrisError>> {
        let mut guard = self.registered.lock().unwrap();
        let idx = guard.len();
        guard.push(spec);
        Box::pin(async move { Ok(format!("http://127.0.0.1:41234/proxy/{idx}")) })
    }
}

struct MockQuarkDriver;

#[async_trait::async_trait]
impl PanDriver for MockQuarkDriver {
    fn id(&self) -> &'static str {
        "quark"
    }

    fn display_name(&self) -> &'static str {
        "夸克网盘"
    }

    fn capability(&self) -> PanCapability {
        drivers::quark::QuarkDriver.capability()
    }

    async fn verify(&self, _ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true,
                nickname: Some("tester".into()),
                is_vip: Some(true),
                vip_expire_at: None,
                used_bytes: None,
                total_bytes: None,
                error_code: None,
                message: None,
            },
            updated_creds: None,
        })
    }

    async fn list_share(
        &self,
        _ctx: &PanContext<'_>,
        _share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let files = match dir_fid {
            None => vec![
                PanShareFile {
                    fid: "d1".into(),
                    name: "第一季".into(),
                    is_dir: true,
                    size: 0,
                    fid_token: None,
                    pdir_fid: None,
                    extra: BTreeMap::new(),
                },
                PanShareFile {
                    fid: "f0".into(),
                    name: "trailer.mp4".into(),
                    is_dir: false,
                    size: 500,
                    fid_token: None,
                    pdir_fid: None,
                    extra: BTreeMap::new(),
                },
                PanShareFile {
                    fid: "sub".into(),
                    name: "notes.txt".into(),
                    is_dir: false,
                    size: 10,
                    fid_token: None,
                    pdir_fid: None,
                    extra: BTreeMap::new(),
                },
            ],
            Some("d1") => vec![
                PanShareFile {
                    fid: "f10".into(),
                    name: "E10.mkv".into(),
                    is_dir: false,
                    size: 1000,
                    fid_token: Some("ft10".into()),
                    pdir_fid: Some("d1".into()),
                    extra: BTreeMap::new(),
                },
                PanShareFile {
                    fid: "f2".into(),
                    name: "E2.mkv".into(),
                    is_dir: false,
                    size: 900,
                    fid_token: Some("ft2".into()),
                    pdir_fid: Some("d1".into()),
                    extra: BTreeMap::new(),
                },
            ],
            _ => Vec::new(),
        };
        Ok(PanShareListOutcome {
            files,
            updated_creds: None,
        })
    }

    async fn resolve_play(
        &self,
        _ctx: &PanContext<'_>,
        _token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        Ok(PanPlayResolved {
            pan: "quark".into(),
            streams: vec![
                PanResolvedStream {
                    quality: "original".into(),
                    label: "原画".into(),
                    url: "https://cdn.example/raw.mkv".into(),
                    headers: vec![HeaderEntry {
                        name: "Cookie".into(),
                        value: "k=v".into(),
                    }],
                    format: Some("mkv".into()),
                    adaptive: false,
                    needs_proxy: true,
                    ttl_seconds: 300,
                },
                PanResolvedStream {
                    quality: "1080p".into(),
                    label: "超清 1080P".into(),
                    url: "https://cdn.example/1080.m3u8".into(),
                    headers: vec![HeaderEntry {
                        name: "Referer".into(),
                        value: "https://pan.quark.cn/".into(),
                    }],
                    format: Some("hls".into()),
                    adaptive: true,
                    needs_proxy: false,
                    ttl_seconds: 300,
                },
            ],
            updated_creds: Some(BTreeMap::from([("cookie".into(), "updated=1".into())])),
        })
    }
}

#[test]
fn all_capabilities_contains_all_nine_without_cleanup() {
    let engine = PanEngine::new();
    let caps = engine.all_capabilities();
    let ids: Vec<&str> = caps.iter().map(|c| c.id.as_str()).collect();
    assert_eq!(ids, ALL_PAN_IDS);
    assert_eq!(caps.len(), 9);
    assert!(caps.iter().all(|c| !c.supports_cleanup));
}

#[tokio::test]
async fn expand_share_returns_placeholder_when_auth_missing_and_expands_with_creds() {
    let engine = PanEngine::with_drivers(vec![Arc::new(MockQuarkDriver)]);
    let fetcher = NoopFetcher;
    let share = PanShareRef {
        pan: "quark".into(),
        share_id: "s123".into(),
        pwd: Some("8888".into()),
        raw_url: "https://pan.quark.cn/s/s123?pwd=8888".into(),
    };

    let no_auth = engine
        .expand_share(&fetcher, &share, &BTreeMap::new(), CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(no_auth.lines.len(), 1);
    assert_eq!(no_auth.lines[0].episodes[0].0, "整季");
    assert_eq!(
        no_auth.notice.as_ref().map(|n| &n.error_code),
        Some(&PanErrorCode::PanAuthRequired)
    );
    let decoded = decode_pan_token(&no_auth.lines[0].episodes[0].1).unwrap();
    assert_eq!(decoded.share_id, "s123");
    assert_eq!(decoded.fid, None);

    let creds = BTreeMap::from([("cookie".to_string(), "ok=1".to_string())]);
    let expanded = engine
        .expand_share(&fetcher, &share, &creds, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(expanded.notice, None);
    assert_eq!(expanded.lines.len(), 2);
    assert_eq!(expanded.lines[0].line_name, "夸克网盘");
    assert_eq!(expanded.lines[0].episodes[0].0, "trailer");
    assert_eq!(expanded.lines[1].line_name, "夸克网盘 / 第一季");
    let ep_names: Vec<_> = expanded.lines[1]
        .episodes
        .iter()
        .map(|(n, _)| n.as_str())
        .collect();
    assert_eq!(ep_names, vec!["E2", "E10"]);
}

#[tokio::test]
async fn resolve_play_with_proxy_registers_proxied_streams_and_maps_qualities() {
    let engine = PanEngine::with_drivers(vec![Arc::new(MockQuarkDriver)]);
    let fetcher = NoopFetcher;
    let proxy = MockProxy::new();
    let token = PanEpisodeToken {
        pan: "quark".into(),
        share_id: "s123".into(),
        pwd: None,
        fid: Some("f2".into()),
        name: Some("E2.mkv".into()),
        size: 900,
        fid_token: None,
        pdir_fid: None,
        extra: BTreeMap::new(),
    };

    let out = engine
        .resolve_play_with_proxy(
            &fetcher,
            &proxy,
            &token,
            &BTreeMap::new(),
            CancellationToken::new(),
        )
        .await
        .unwrap();

    assert_eq!(out.pan, "quark");
    assert_eq!(out.primary_url, "http://127.0.0.1:41234/proxy/0");
    assert!(out.primary_headers.is_empty());
    assert_eq!(out.primary_format.as_deref(), Some("mkv"));
    assert_eq!(out.quality_options.len(), 2);
    assert_eq!(out.quality_options[0].quality, "original");
    assert_eq!(out.quality_options[0].url, "http://127.0.0.1:41234/proxy/0");
    assert_eq!(out.quality_options[1].quality, "1080p");
    assert_eq!(out.quality_options[1].url, "https://cdn.example/1080.m3u8");
    assert_eq!(
        out.updated_creds
            .as_ref()
            .and_then(|c| c.get("cookie"))
            .map(String::as_str),
        Some("updated=1")
    );

    let registered = proxy.registered.lock().unwrap();
    assert_eq!(registered.len(), 1);
    assert!(registered[0].preserve_headers_on_redirect);
    assert_eq!(registered[0].ttl_seconds, 300);
}
