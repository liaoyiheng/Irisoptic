use iris_model::{
    BundleArtifact, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError,
    SitesConfigArtifact, SourcePackManifest,
};
use serde_json::json;
use sha2::{Digest, Sha256};

pub const SUBSCRIPTION: &str = "https://fixture.example.invalid/manifest.json";
pub const SHARE: &str = "https://pan.quark.cn/s/fixture-share?pwd=demo";
pub const BUNDLE: &str = include_str!("fixture_bundle.js");
pub const ETAG: &str = "\"iris-fixture-1\"";

pub struct FixturePack {
    pub bundle: Vec<u8>,
    pub sites: Vec<u8>,
    pub manifest: SourcePackManifest,
}

impl Default for FixturePack {
    fn default() -> Self {
        let bundle = BUNDLE.as_bytes().to_vec();
        let sites = serde_json::to_vec(&json!({"sites":[
            {"key":"sample","name":"样本站","tier":1,"capabilities":{"search":true,"detail":true,"play":true}},
            {"key":"a","name":"A","searchable":true},
            {"key":"b","name":"B","searchable":true},
            {"key":"c","name":"C","searchable":true},
            {"key":"d","name":"D","searchable":true},
            {"key":"e","name":"E","searchable":true},
            {"key":"f","name":"F","searchable":true,"irisMeta":{"enabled":false}},
            {"key":"g","name":"G","searchable":false},
            {"key":"h","name":"H","searchable":true,"capabilities":{"play":false}},
            {"key":"pan","name":"网盘样本站","irisMeta":{"panDependencies":["quark"]}}
        ]}))
        .expect("fixture sites serialize");
        let manifest = SourcePackManifest {
            pack_id: "community.example".into(),
            name: "联调样本".into(),
            version: "2026.12.1".into(),
            requires: Vec::new(),
            host_api_version: None,
            published_at: None,
            release_notes: None,
            bundle: BundleArtifact {
                url: "./2026.12.1/bundle.js".into(),
                sha256: hex::encode(Sha256::digest(&bundle)),
                size: bundle.len() as u64,
                md5: None,
            },
            sites_config: SitesConfigArtifact {
                url: "./2026.12.1/sites.json".into(),
                sha256: hex::encode(Sha256::digest(&sites)),
                version: "7".into(),
                md5: None,
                size: Some(sites.len() as u64),
            },
        };
        Self {
            bundle,
            sites,
            manifest,
        }
    }
}

#[async_trait::async_trait]
impl HttpFetcher for FixturePack {
    async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError> {
        if req.cancel.is_cancelled() {
            return Err(IrisError::new(ErrorCode::Cancelled, "夹具请求已取消"));
        }
        let url = req.resolved_url()?;
        if url.host_str() != Some("fixture.example.invalid") {
            return Ok(HttpResponse::new(404, Vec::new()));
        }
        Ok(match url.path() {
            "/manifest.json" => {
                if req
                    .headers
                    .iter()
                    .any(|(key, value)| key.eq_ignore_ascii_case("if-none-match") && value == ETAG)
                {
                    HttpResponse::new(304, Vec::new())
                } else {
                    let bytes = serde_json::to_vec(&self.manifest)
                        .map_err(|_| IrisError::new(ErrorCode::Internal, "夹具清单编码失败"))?;
                    let mut response = HttpResponse::new(200, bytes);
                    response
                        .headers
                        .insert("etag", ETAG.parse().expect("constant ETag is valid"));
                    response
                }
            }
            "/2026.12.1/bundle.js" => HttpResponse::new(200, self.bundle.clone()),
            "/2026.12.1/sites.json" => HttpResponse::new(200, self.sites.clone()),
            _ => HttpResponse::new(404, Vec::new()),
        })
    }
}
