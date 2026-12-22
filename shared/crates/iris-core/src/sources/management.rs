use iris_model::{CancellationToken, HttpRequest, IrisError};
use iris_source_pack::{ActivePack, InstalledPackSummary, MANIFEST_TIMEOUT_MS, PackSource};
use serde_json::{Value, json};

use super::{IrisCore, PendingContinuation, SearchParams, installed, parse_search, update_status_value, SUBSCRIPTION};
use crate::{field, unknown_method};

impl IrisCore {
    pub(super) async fn sources_search(&self, params: &Value) -> Result<Value, IrisError> {
        let params: SearchParams = parse_search(params.clone())?;
        let (handle, cancel) = self.submit_search(&params).await?;
        let request_id = handle.request_id();
        let (site_results, ranked_hits, outcome) = self.collect_search(handle, cancel, true).await;
        Ok(json!({"requestId":request_id,"rawQuery":params.query,"siteResults":site_results,"rankedHits":ranked_hits,"outcome":outcome}))
    }

    pub(super) async fn sources_management_call(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let manager = self.pack_manager_for_install().await;
        match method {
            "sources.list_packs" => Ok(json!({"packs":manager.list_packs()?})),
            "sources.import_local" => {
                let path = field::<String>(params, "path")?;
                let activate = field::<Option<bool>>(params, "activate")?.unwrap_or(false);
                let pack = manager.import_local(path, activate, CancellationToken::new()).await?;
                self.store.adopt_or_register_vod_pack_identity(
                    &pack.manifest.pack_id,
                    &[0; 32],
                    &pack.manifest.name,
                    Some(&pack.identity.config_id),
                )?;
                Ok(json!({"pack":self.pack_status(&pack)?,"imported":true,"active":activate}))
            }
            "sources.switch_pack" => {
                let pack_id = field::<String>(params, "packId")?;
                match manager.switch_active(&pack_id, CancellationToken::new()).await {
                    Ok(pack) => {
                        manager.mark_verified(&pack_id)?;
                        Ok(json!({"pack":self.pack_status(&pack)?,"switched":true}))
                    }
                    Err(error) => Err(error),
                }
            }
            "sources.remove_pack" => {
                manager.remove_pack(&field::<String>(params, "packId")?)?;
                Ok(json!({"removed":true}))
            }
            "sources.check_updates" => {
                let pack_id = field::<Option<String>>(params, "packId")?;
                let auto_apply = field::<Option<bool>>(params, "autoApply")?.unwrap_or(false);
                let packs: Vec<_> = manager.list_packs()?.into_iter()
                    .filter(|pack| pack_id.as_ref().is_none_or(|id| id == &pack.pack_id))
                    .collect();
                let mut results = Vec::with_capacity(packs.len());
                for pack in packs {
                    let status = if auto_apply {
                        update_status_value(manager.check_update(&pack.pack_id, CancellationToken::new()).await)
                    } else {
                        self.check_subscription_manifest(&pack).await
                    };
                    results.push(json!({"packId":pack.pack_id,"status":status}));
                }
                Ok(json!({"results":results,"autoApply":auto_apply}))
            }
            _ => Err(unknown_method()),
        }
    }

    async fn check_subscription_manifest(&self, pack: &InstalledPackSummary) -> Value {
        let PackSource::Subscription { url, etag } = &pack.source else {
            return json!({"state":"skippedLocal"});
        };
        let mut request = HttpRequest::get(url);
        request.timeout = Some(std::time::Duration::from_millis(MANIFEST_TIMEOUT_MS));
        request.max_body_bytes = Some(256 * 1024 + 1);
        if let Some(etag) = etag {
            request.headers.insert("If-None-Match".into(), etag.clone());
        }
        let manifest_url = match request.resolved_url() {
            Ok(url) => url,
            Err(error) => return json!({"state":"failed","message":crate::error_value(error)["message"]}),
        };
        let response = match self.packs.http.send(request).await {
            Ok(response) => response,
            Err(error) => return json!({"state":"failed","message":crate::error_value(error)["message"]}),
        };
        if response.status == 304 { return json!({"state":"upToDate","notModified":true}); }
        if response.status != 200 || response.truncated || response.body.len() > 256 * 1024 {
            return json!({"state":"failed","message":"源包清单检查失败"});
        }
        let base = response.final_url.as_deref().and_then(|url| url::Url::parse(url).ok()).unwrap_or(manifest_url);
        let manifest = match iris_source_pack::manifest::PackManifest::parse(&response.body, &base, &self.packs.host.capabilities()) {
            Ok(pack) => pack.manifest,
            Err(error) => return json!({"state":"failed","message":crate::error_value(error)["message"]}),
        };
        if manifest.pack_id != pack.pack_id {
            return json!({"state":"failed","message":"源包清单 ID 与已安装源包不匹配"});
        }
        if manifest.version == pack.version {
            json!({"state":"upToDate","notModified":false})
        } else {
            json!({"state":"updateAvailable","version":manifest.version})
        }
    }

    pub(super) async fn install_pack(&self, url: &str, fixture: bool) -> Result<Value, IrisError> {
        let manager = self.pack_manager_for_install().await;
        let (pack, unchanged) = installed(manager.install(url, CancellationToken::new()).await?);
        self.store.adopt_or_register_vod_pack(
            &pack.manifest.pack_id,
            &pack.manifest.name,
            pack.subscription_url.as_deref().unwrap_or(url),
            &self.packs.fingerprint_key,
            Some(&pack.identity.config_id),
        )?;
        let pending = self.packs.pending.lock().take();
        let mut result = json!({"status":self.pack_status(&pack)?});
        if !fixture {
            result["unchanged304"] = json!(unchanged);
            result["updated"] = json!(!unchanged);
        }
        if let Some(PendingContinuation::SearchAfterPackInstall(params)) = pending {
            let (handle, cancel) = self.submit_with_pack(&params, pack)?;
            let request_id = self.spawn_search(handle, cancel);
            result["pendingContinuation"] = json!({"kind":"SearchAfterPackInstall","requestId":request_id});
        } else if !fixture {
            result["pendingContinuation"] = json!({"kind":"ReturnToCatalog"});
        }
        Ok(result)
    }

    pub(super) fn pack_status(&self, pack: &ActivePack) -> Result<Value, IrisError> {
        let sites = self.pack_sites(pack)?;
        let saved = pack.subscription_url.as_deref().filter(|url| !url.is_empty() && *url != SUBSCRIPTION);
        Ok(json!({"installed":true,"packId":pack.manifest.pack_id,"name":pack.manifest.name,"version":pack.manifest.version,"configId":pack.identity.config_id,"siteCount":sites.len(),"sites":sites,"subscriptionUrl":saved,"canCheckUpdate":saved.is_some()}))
    }
}
