use super::*;
use crate::pan_host::auth_changed;

pub(super) fn pan_id(params: &Value) -> Result<PanId, IrisError> {
    params["panId"]
        .as_str()
        .and_then(PanId::parse_alias)
        .ok_or_else(|| IrisError::invalid_input("无效网盘标识"))
}

fn source_pan(caps: &Value, pan: PanId) -> Option<&Value> {
    caps["pans"].as_array()?.iter().find(|item| {
        item.get("panId")
            .or_else(|| item.get("id"))
            .and_then(Value::as_str)
            .and_then(PanId::parse_alias)
            == Some(pan)
    })
}

fn capability(pan: PanId, source: &Value) -> Value {
    let caps = capabilities(pan);
    let mut item = json!({"panId":pan.as_str(),"sourcePanId":caps.source_pan_id,
        "nativeLoginMethods":caps.native_login_methods,"name":caps.name,"operations":caps.operations,
        "supportsCleanup":caps.supports_cleanup,"fields":caps.fields});
    if let Some(desc) = source_pan(source, pan) {
        for key in [
            "fields",
            "supportsCleanup",
            "supportsSubs",
            "tempDirDefault",
            "proxyTokenDefaultTtlSec",
        ] {
            let valid = match key {
                "fields" => desc[key].is_array(),
                "tempDirDefault" => desc[key].is_string(),
                "proxyTokenDefaultTtlSec" => desc[key].is_u64(),
                _ => desc[key].is_boolean(),
            };
            if valid {
                item[key] = desc[key].clone();
            }
        }
    }
    item
}

impl IrisCore {
    pub(super) async fn pan_capabilities(&self) -> Result<Value, IrisError> {
        let cancel = CancellationToken::new();
        let fetch = async {
            self.packs
                .active()
                .await
                .ok()??
                .runtime
                .get_capabilities(cancel.clone())
                .await
                .ok()?
        };
        let source = tokio::time::timeout(std::time::Duration::from_secs(2), fetch)
            .await
            .ok()
            .flatten()
            .unwrap_or_default();
        cancel.cancel();
        let items: Vec<_> = ALL_PANS.into_iter().map(|pan| capability(pan, &source)).collect();
        Ok(json!({"capabilities":items}))
    }

    pub(super) async fn login_pan(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let pan = pan_id(params)?;
        let cancel = CancellationToken::new();
        let text = |key: &str| params[key].as_str();
        let required = |key: &str| text(key).ok_or_else(|| IrisError::invalid_input("缺少登录参数"));
        let engine = &self.pan.engine;
        let summary = match method {
            "pan.login_password" => {
                let account = text("account")
                    .or_else(|| text("passport"))
                    .ok_or_else(|| IrisError::invalid_input("请输入账号"))?;
                engine
                    .login_password(pan, account, required("password")?, cancel)
                    .await?
            }
            "pan.sms_send" => {
                return encode(
                    engine
                        .sms_send(
                            pan,
                            required("phone")?,
                            text("captchaToken"),
                            text("captchaCode"),
                            cancel,
                        )
                        .await?,
                );
            }
            "pan.sms_verify" => {
                engine
                    .sms_verify(
                        pan,
                        required("phone")?,
                        required("code")?,
                        text("sessionId"),
                        text("deviceId"),
                        cancel,
                    )
                    .await?
            }
            _ => return Err(unknown_method()),
        };
        auth_changed(&self.events, pan);
        let mut account = account_value(pan, Some(summary.account_ref));
        if !summary.label.is_empty() {
            account["label"] = json!(summary.label);
        }
        account["verifiedAtMs"] = json!(summary.verified_at_ms);
        Ok(json!({"account":account}))
    }

    pub(super) async fn verify_pan(&self, pan: PanId) -> Result<Value, IrisError> {
        let cancel = CancellationToken::new();
        let credentials = self.pan.engine.credentials();
        if let Ok(Some(pack)) = self.packs.active().await {
            let current = credentials.load(pan)?;
            if let Some(result) = pack
                .runtime
                .verify_pan_creds(pan.source_pan_id(), &json!(current.fields), cancel.clone())
                .await?
            {
                iris_source_pack::output_error(&result)?;
                let valid = ["ok", "valid", "success"]
                    .iter()
                    .find_map(|key| result[key].as_bool())
                    .or_else(|| result.as_bool())
                    .ok_or_else(|| IrisError::new(ErrorCode::Protocol, "源包未返回验活状态"))?;
                let refreshed = credentials.load(pan)?;
                if current.account_ref.is_some() && refreshed.account_ref != current.account_ref {
                    return Err(crate::vod::cancelled());
                }
                let mut account = account_value(pan, refreshed.account_ref);
                if !valid {
                    account["state"] = json!("expired");
                } else {
                    account["verifiedAtMs"] = json!(self.clock.now_ms());
                }
                return Ok(json!({"account":account,"sourceDelegated":true,"notices":[]}));
            }
        }
        let mut result = if self.pan.preview && pan == PanId::Quark {
            let id = credentials
                .load(pan)?
                .account_ref
                .ok_or_else(|| IrisError::new(ErrorCode::PanAuthRequired, "Cloud account requires credentials"))?;
            let mut account = account_value(pan, Some(id));
            account["verifiedAtMs"] = json!(self.clock.now_ms());
            json!({"account":account,"notices":[]})
        } else {
            encode(self.pan.engine.verify_creds(pan, cancel).await?)?
        };
        result["account"]["panId"] = json!(pan.as_str());
        result["account"]["sourcePanId"] = json!(pan.source_pan_id());
        result["sourceDelegated"] = json!(false);
        Ok(result)
    }

    pub(super) async fn delegate_cleanup(&self, pan: PanId) -> Result<Option<Value>, IrisError> {
        let Ok(Some(pack)) = self.packs.active().await else {
            return Ok(None);
        };
        let cancel = CancellationToken::new();
        let Ok(Some(caps)) = pack.runtime.get_capabilities(cancel.clone()).await else {
            return Ok(None);
        };
        if !source_pan(&caps, pan).is_some_and(|d| d["supportsCleanup"] == true) {
            return Ok(None);
        }
        let account = self.pan.engine.credentials().load(pan)?;
        let Some(result) = pack
            .runtime
            .cleanup_pan_temp(pan.source_pan_id(), &json!(account.fields), cancel)
            .await?
        else {
            return Ok(None);
        };
        iris_source_pack::output_error(&result)?;
        if result["ok"] == false || result["success"] == false {
            return Err(IrisError::new(ErrorCode::SiteUnavailable, "源包清理失败"));
        }
        Ok(Some(json!({"sourceDelegated":true,
            "deletedCount":result["deletedCount"].as_u64().or_else(||result["deleted"].as_u64()).unwrap_or(0),
            "skippedActiveCount":result["skippedActiveCount"].as_u64().unwrap_or(0),
            "failedCount":result["failedCount"].as_u64().unwrap_or(0)})))
    }
}
